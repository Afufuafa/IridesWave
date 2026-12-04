package com.irideswave.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.irideswave.model.AiApiConfig
import com.irideswave.model.AiAttachmentKind
import com.irideswave.model.AiMediaAttachment
import com.irideswave.model.AiSkillModel
import com.irideswave.model.AiThinkingMode
import com.irideswave.model.AiUsageStats
import com.irideswave.model.AppLanguage
import com.irideswave.model.DawAiPlan
import com.irideswave.model.DawAiProtocol
import com.irideswave.model.DiscoveredAapPlugin
import com.irideswave.model.DiscoveredClapPlugin
import com.irideswave.model.DiscoveredLanPlugin
import com.irideswave.model.LlmApiProtocol
import com.irideswave.model.LlmEndpointResolver
import com.irideswave.model.LlmPricingCatalog
import com.irideswave.model.LlmProviderProfile
import com.irideswave.model.OpenUtauVoicebank
import com.irideswave.model.ProviderBalanceInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class VocalNoteTimingHint(
    val index: Int,
    val startSec: Double,
    val durationSec: Double,
    val midiPitch: Int
)

data class VocalLyricsTranscriptionResult(
    val lyrics: List<String>?,
    val diagnosticNote: String? = null
)

data class AiChatTurn(
    val role: String, // "user" or "assistant"
    val content: String
)

data class AiStreamProgress(
    val thinkingText: String,
    val contentText: String,
    val approxOutputTokens: Int,
    val elapsedMs: Long,
    val tokensPerSec: Double
)

sealed class AiRequestResult {
    data class Success(
        val plan: DawAiPlan,
        val rawText: String,
        val thinkingText: String = "",
        val usage: AiUsageStats = AiUsageStats()
    ) : AiRequestResult()

    data class Error(
        val message: String,
        val thinkingText: String = "",
        val elapsedMs: Long = 0L
    ) : AiRequestResult()
}

/**
 * Multi-protocol OkHttp LLM client (DSH-inspired BYOK):
 *  - Supports OpenAI Chat Completions, OpenAI Responses, Anthropic Messages, and Google Gemini API.
 *  - Real-time SSE streaming with live CoT (reasoning_content / thinking_delta / thought / <think>),
 *    live token speed (tok/s), token usage & estimated cost, automatic 400 retry fallback,
 *    /models discovery, and account balance/quota lookup.
 */
object DawAiApiClient {

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private const val USER_AGENT = "IridesWave/0.2.2 (Android; OkHttp)"

    private val testClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val chatClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun fetchModels(profile: LlmProviderProfile): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val url = LlmEndpointResolver.resolveModelsListUrl(profile.baseUrl, profile.protocol)
            if (url.isBlank()) error("Base URL is empty")
            val reqBuilder = Request.Builder()
                .url(url)
                .get()
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
            applyAuthHeaders(reqBuilder, profile.protocol, profile.cleanApiKey)

            val responseBody = executeSimpleRequest(testClient, reqBuilder.build(), url)
            val parsed = parseModelsList(responseBody, profile.protocol)
            if (parsed.isEmpty()) error("No models returned from $url")
            parsed
        }
    }

    suspend fun testConnection(
        profile: LlmProviderProfile,
        modelId: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanModel = modelId.trim().ifBlank { profile.models.firstOrNull().orEmpty() }
            if (cleanModel.isBlank()) error("Please add or select a model ID first")
            val url = LlmEndpointResolver.resolveRequestUrl(profile.baseUrl, profile.protocol, cleanModel)
            if (url.isBlank()) error("Base URL is empty")
            val key = profile.cleanApiKey
            if (profile.requiresApiKey && key.isBlank()) error("API Key is empty")

            val startMs = System.currentTimeMillis()
            val payload = buildTestPayload(profile.protocol, cleanModel)
            val reqBuilder = Request.Builder()
                .url(url)
                .post(payload.toRequestBody(JSON_MEDIA))
                .header("Content-Type", "application/json; charset=utf-8")
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
            applyAuthHeaders(reqBuilder, profile.protocol, key)

            val respText = executeSimpleRequest(testClient, reqBuilder.build(), url)
            val (reply, _) = extractFullAssistantAndThinking(respText, profile.protocol, allowReasoningFallback = true)
            val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            if (reply.isBlank()) error("Empty reply from $url")
            "${reply.replace('\n', ' ').take(28)} (${elapsedMs}ms)"
        }
    }

    /**
     * Best-effort provider balance / quota lookup:
     *  - DeepSeek official: GET /user/balance
     *  - OpenRouter: GET /api/v1/credits
     *  - SiliconFlow: GET /v1/user/info
     *  - Standard OneAPI / NewAPI / Relay: GET /v1/dashboard/billing/subscription + /usage
     */
    suspend fun fetchProviderBalance(profile: LlmProviderProfile): Result<ProviderBalanceInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val key = profile.cleanApiKey
            if (!profile.requiresApiKey) {
                return@runCatching ProviderBalanceInfo("Local Free")
            }
            if (key.isBlank()) error("API Key missing")
            val normBase = LlmEndpointResolver.normalizeBaseUrl(profile.baseUrl)
            val uri = URI(normBase)
            val origin = "${uri.scheme}://${uri.authority}"
            val host = (uri.host ?: "").lowercase()

            when {
                host.contains("deepseek.com") -> {
                    val body = getJsonWithBearer("$origin/user/balance", key)
                    val root = JSONObject(body)
                    val infos = root.optJSONArray("balance_infos")
                    if (infos != null && infos.length() > 0) {
                        val first = infos.optJSONObject(0)
                        val currency = first?.optString("currency", "CNY") ?: "CNY"
                        val total = first?.optString("total_balance", "0") ?: "0"
                        val sym = if (currency == "CNY") "¥" else "$"
                        ProviderBalanceInfo("$sym$total", "$currency total=$total")
                    } else {
                        error("No balance_infos")
                    }
                }

                host.contains("openrouter.ai") -> {
                    val body = getJsonWithBearer("https://openrouter.ai/api/v1/credits", key)
                    val data = JSONObject(body).optJSONObject("data") ?: error("No credits data")
                    val total = data.optDouble("total_credits", 0.0)
                    val used = data.optDouble("total_usage", 0.0)
                    val rem = (total - used).coerceAtLeast(0.0)
                    ProviderBalanceInfo("$${"%.2f".format(rem)}", "used $${"%.2f".format(used)} / $${"%.2f".format(total)}")
                }

                host.contains("siliconflow.cn") -> {
                    val body = getJsonWithBearer("https://api.siliconflow.cn/v1/user/info", key)
                    val data = JSONObject(body).optJSONObject("data") ?: error("No user data")
                    val bal = data.optString("totalBalance", "").ifBlank { data.optString("balance", "") }
                    if (bal.isBlank()) error("No balance field")
                    ProviderBalanceInfo("¥$bal")
                }

                else -> {
                    // Standard OpenAI-compatible relay billing endpoints (OneAPI / NewAPI)
                    val subBody = getJsonWithBearer("$origin/v1/dashboard/billing/subscription", key)
                    val subObj = JSONObject(subBody)
                    val hardLimit = subObj.optDouble("hard_limit_usd", -1.0)
                    if (hardLimit < 0.0) error("Quota endpoint unsupported")
                    val usedUsd = runCatching {
                        val uBody = getJsonWithBearer("$origin/v1/dashboard/billing/usage?start_date=2020-01-01&end_date=2030-01-01", key)
                        JSONObject(uBody).optDouble("total_usage", 0.0) / 100.0
                    }.getOrDefault(0.0)
                    val remaining = (hardLimit - usedUsd).coerceAtLeast(0.0)
                    ProviderBalanceInfo(
                        displayText = "$${"%.2f".format(remaining)}",
                        detail = "limit $${"%.2f".format(hardLimit)}, used $${"%.2f".format(usedUsd)}"
                    )
                }
            }
        }
    }

    /**
     * Downsample any standard PCM16/PCM24/Float32 WAV file slice into a compact 16kHz mono PCM16 WAV Base64
     * (starting at `startSec`, capped at `maxSeconds`) for multimodal LLM audio listening (Gemini / OpenAI audio).
     */
    fun encodeCompactMono16kWavBase64(
        wavFile: File,
        maxSeconds: Double = 12.0,
        startSec: Double = 0.0
    ): Pair<String, Double>? {
        return runCatching {
            if (!wavFile.exists() || wavFile.length() < 44L) return null
            val bytes = wavFile.readBytes()
            if (bytes.size < 44) return null
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            if (String(bytes, 0, 4) != "RIFF" || String(bytes, 8, 4) != "WAVE") return null

            var audioFormat = 1
            var numChannels = 2
            var sampleRate = 48000
            var bitsPerSample = 16
            var dataOffset = -1
            var dataSize = 0
            var pos = 12
            while (pos + 8 <= bytes.size) {
                val id = String(bytes, pos, 4)
                val sz = bb.getInt(pos + 4).coerceAtLeast(0)
                val bodyPos = pos + 8
                if (id == "fmt " && bodyPos + 16 <= bytes.size) {
                    audioFormat = bb.getShort(bodyPos).toInt() and 0xFFFF
                    numChannels = (bb.getShort(bodyPos + 2).toInt() and 0xFFFF).coerceAtLeast(1)
                    sampleRate = bb.getInt(bodyPos + 4).coerceIn(8000, 192000)
                    bitsPerSample = (bb.getShort(bodyPos + 14).toInt() and 0xFFFF).coerceAtLeast(8)
                } else if (id == "data") {
                    dataOffset = bodyPos
                    dataSize = sz.coerceAtMost(bytes.size - bodyPos)
                    break
                }
                pos = bodyPos + sz + (sz and 1)
            }
            if (dataOffset < 0 || dataSize <= 0) return null

            val bytesPerSample = (bitsPerSample / 8).coerceAtLeast(1)
            val frameSize = bytesPerSample * numChannels
            val totalFrames = dataSize / frameSize
            if (totalFrames <= 0) return null

            val safeStartSec = startSec.coerceAtLeast(0.0)
            val safeMaxSec = maxSeconds.coerceIn(0.5, 60.0)
            val startSrcFrame = (sampleRate * safeStartSec).toInt().coerceIn(0, totalFrames)
            val remainingFrames = totalFrames - startSrcFrame
            if (remainingFrames <= 0) return null

            val targetSr = 16000
            val sliceSrcFrames = (sampleRate * safeMaxSec).toInt().coerceAtMost(remainingFrames).coerceAtLeast(1)
            val outFrames = ((sliceSrcFrames.toLong() * targetSr) / sampleRate).toInt().coerceAtLeast(1)
            val pcmOut = ByteArray(outFrames * 2)
            val outBb = ByteBuffer.wrap(pcmOut).order(ByteOrder.LITTLE_ENDIAN)

            for (i in 0 until outFrames) {
                val relFrame = ((i.toLong() * sampleRate) / targetSr).toInt().coerceIn(0, sliceSrcFrames - 1)
                val srcFrame = startSrcFrame + relFrame
                val frameBytePos = dataOffset + srcFrame * frameSize
                var mono = 0f
                for (ch in 0 until numChannels) {
                    val sPos = frameBytePos + ch * bytesPerSample
                    val sample = when {
                        audioFormat == 3 && bitsPerSample == 32 && sPos + 4 <= bytes.size -> bb.getFloat(sPos)
                        bitsPerSample == 16 && sPos + 2 <= bytes.size -> bb.getShort(sPos) / 32768f
                        bitsPerSample == 24 && sPos + 3 <= bytes.size -> {
                            val b0 = bytes[sPos].toInt() and 0xFF
                            val b1 = bytes[sPos + 1].toInt() and 0xFF
                            val b2 = bytes[sPos + 2].toInt()
                            ((b2 shl 16) or (b1 shl 8) or b0) / 8388608f
                        }
                        else -> 0f
                    }
                    mono += sample
                }
                val avg = (mono / numChannels).coerceIn(-1f, 1f)
                outBb.putShort(i * 2, (avg * 32767f).toInt().coerceIn(-32768, 32767).toShort())
            }

            val wavOut = ByteArrayOutputStream(44 + pcmOut.size)
            val hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            hdr.put("RIFF".toByteArray())
            hdr.putInt(36 + pcmOut.size)
            hdr.put("WAVE".toByteArray())
            hdr.put("fmt ".toByteArray())
            hdr.putInt(16)
            hdr.putShort(1) // PCM
            hdr.putShort(1) // Mono
            hdr.putInt(targetSr)
            hdr.putInt(targetSr * 2)
            hdr.putShort(2)
            hdr.putShort(16)
            hdr.put("data".toByteArray())
            hdr.putInt(pcmOut.size)
            wavOut.write(hdr.array())
            wavOut.write(pcmOut)

            val b64 = Base64.encodeToString(wavOut.toByteArray(), Base64.NO_WRAP)
            val durSec = outFrames.toDouble() / targetSr
            b64 to durSec
        }.getOrNull()
    }

    /**
     * Decode a time-bounded slice `[startSec, startSec + maxSeconds]` of ANY audio file (WAV, MP3, M4A,
     * FLAC, OGG) into a compact 16kHz mono PCM16 WAV Base64 on `Dispatchers.IO`.
     */
    suspend fun encodeAudioSliceToMono16kWavBase64(
        file: File,
        startSec: Double = 0.0,
        maxSeconds: Double = 18.0
    ): Pair<String, Double>? = withContext(Dispatchers.IO) {
        encodeAudioSliceSync(file, startSec = startSec, maxSeconds = maxSeconds)
    }

    /**
     * Decode ANY audio file (WAV, MP3, M4A, FLAC, OGG) from 0.0s into a compact 16kHz mono PCM16 WAV Base64
     * for multimodal LLM audio input.
     */
    fun encodeAnyAudioFileToMono16kWavBase64(audioFile: File, maxSeconds: Double = 15.0): Pair<String, Double>? {
        return encodeAudioSliceSync(audioFile, startSec = 0.0, maxSeconds = maxSeconds)
    }

    private fun encodeAudioSliceSync(
        audioFile: File,
        startSec: Double = 0.0,
        maxSeconds: Double = 18.0
    ): Pair<String, Double>? {
        val safeStartSec = startSec.coerceAtLeast(0.0)
        val safeMaxSec = maxSeconds.coerceIn(0.5, 60.0)
        if (audioFile.extension.equals("wav", ignoreCase = true)) {
            encodeCompactMono16kWavBase64(audioFile, maxSeconds = safeMaxSec, startSec = safeStartSec)?.let { return it }
        }
        return runCatching {
            val targetSr = 16000
            val maxOutFrames = (targetSr * safeMaxSec).toInt().coerceAtLeast(8000)
            val collected = ShortArray(maxOutFrames)
            var outIdx = 0
            var srcSr = 48000
            var startSrcFrame = 0L
            var srcFramesSeen = 0L
            var fracAcc = 0.0

            val sink = object : NativePcmSink {
                override fun begin(filePath: String, sampleRate: Int, estimatedFrames: Int): Long {
                    srcSr = sampleRate.coerceIn(8000, 192000)
                    startSrcFrame = (safeStartSec * srcSr).toLong().coerceAtLeast(0L)
                    return 1L
                }
                override fun append(sessionId: Long, left: ShortArray, right: ShortArray, count: Int) {
                    if (outIdx >= maxOutFrames || count <= 0) {
                        srcFramesSeen += count.coerceAtLeast(0)
                        return
                    }
                    if (srcFramesSeen + count <= startSrcFrame) {
                        srcFramesSeen += count
                        return
                    }
                    val startI = (startSrcFrame - srcFramesSeen).coerceAtLeast(0L).toInt()
                    val ratio = targetSr.toDouble() / srcSr.toDouble()
                    for (i in startI until count) {
                        if (outIdx >= maxOutFrames) break
                        fracAcc += ratio
                        while (fracAcc >= 1.0 && outIdx < maxOutFrames) {
                            val mono = ((left[i].toInt() + right[i].toInt()) / 2).coerceIn(-32768, 32767).toShort()
                            collected[outIdx++] = mono
                            fracAcc -= 1.0
                        }
                    }
                    srcFramesSeen += count
                }
                override fun finish(sessionId: Long, filePath: String, sampleRate: Int): Long = outIdx.toLong()
                override fun abort(sessionId: Long) {}
            }
            AudioFileImporter.decodeFile(audioFile, sink = sink)
            if (outIdx <= 0) return null

            val pcmBytes = ByteArray(outIdx * 2)
            val outBb = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until outIdx) outBb.putShort(i * 2, collected[i])

            val wavOut = ByteArrayOutputStream(44 + pcmBytes.size)
            val hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            hdr.put("RIFF".toByteArray())
            hdr.putInt(36 + pcmBytes.size)
            hdr.put("WAVE".toByteArray())
            hdr.put("fmt ".toByteArray())
            hdr.putInt(16)
            hdr.putShort(1)
            hdr.putShort(1)
            hdr.putInt(targetSr)
            hdr.putInt(targetSr * 2)
            hdr.putShort(2)
            hdr.putShort(16)
            hdr.put("data".toByteArray())
            hdr.putInt(pcmBytes.size)
            wavOut.write(hdr.array())
            wavOut.write(pcmBytes)

            val b64 = Base64.encodeToString(wavOut.toByteArray(), Base64.NO_WRAP)
            b64 to (outIdx.toDouble() / targetSr)
        }.getOrNull()
    }

    /**
     * Downscale any image (sheet music, chord chart, screenshot) cleanly to <=1280px JPEG Base64.
     */
    fun encodeImageBytesToJpegBase64(rawBytes: ByteArray, maxEdge: Int = 1280): String? {
        return runCatching {
            val optsBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, optsBounds)
            val srcW = optsBounds.outWidth
            val srcH = optsBounds.outHeight
            if (srcW <= 0 || srcH <= 0) return null
            var inSample = 1
            while ((srcW / inSample) > maxEdge * 2 || (srcH / inSample) > maxEdge * 2) {
                inSample *= 2
            }
            val decoded = BitmapFactory.decodeByteArray(
                rawBytes, 0, rawBytes.size,
                BitmapFactory.Options().apply { inSampleSize = inSample }
            ) ?: return null
            val scale = minOf(1f, maxEdge.toFloat() / maxOf(decoded.width, decoded.height).toFloat())
            val finalBmp = if (scale < 0.99f) {
                Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * scale).toInt().coerceAtLeast(1),
                    (decoded.height * scale).toInt().coerceAtLeast(1),
                    true
                ).also { if (it !== decoded) decoded.recycle() }
            } else decoded
            val baos = ByteArrayOutputStream()
            finalBmp.compress(Bitmap.CompressFormat.JPEG, 82, baos)
            finalBmp.recycle()
            Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        }.getOrNull()
    }

    /**
     * DSH-inspired epoch-aligned history windowing:
     * Never slides by 1 turn (which invalidates KV-cache prefix on every single request).
     * Keeps an immutable prefix up to `maxWindow` turns and evicts in fixed `evictBlock` chunks.
     */
    fun selectCacheFriendlyHistory(
        history: List<AiChatTurn>,
        maxWindow: Int = 16,
        evictBlock: Int = 8
    ): List<AiChatTurn> {
        if (history.size <= maxWindow) return history
        val block = evictBlock.coerceAtLeast(2)
        val overflow = history.size - maxWindow
        val drop = ((overflow + block - 1) / block) * block
        return history.drop(drop.coerceAtMost(history.size))
    }

    suspend fun requestDawPlan(
        config: AiApiConfig,
        language: AppLanguage,
        projectContext: String,
        history: List<AiChatTurn>,
        userPrompt: String,
        audioWavBase64: String? = null,
        attachments: List<AiMediaAttachment> = emptyList(),
        cacheSessionKey: String? = null,
        generatorToolsEnabled: Boolean = true,
        activeSkills: List<AiSkillModel> = emptyList(),
        installedVoicebanks: List<OpenUtauVoicebank> = emptyList(),
        discoveredClapPlugins: List<DiscoveredClapPlugin> = emptyList(),
        discoveredAapPlugins: List<DiscoveredAapPlugin> = emptyList(),
        discoveredLanPlugins: List<DiscoveredLanPlugin> = emptyList(),
        pluginNotes: Map<String, String> = emptyMap(),
        preferredVocalVoicebankId: String? = null,
        onProgress: (AiStreamProgress) -> Unit = {}
    ): AiRequestResult = withContext(Dispatchers.IO) {
        val profile = config.activeProvider
        val modelId = config.resolvedModelId.trim()
        if (profile == null || !profile.isReady || modelId.isBlank()) {
            return@withContext AiRequestResult.Error(
                if (language == AppLanguage.ZH_CN) "请先在「设置 → 模型服务」配置提供商密钥与模型"
                else "Please configure a provider API key & model in Settings → Models"
            )
        }
        val baseRequestUrl = LlmEndpointResolver.resolveRequestUrl(profile.baseUrl, profile.protocol, modelId)
        if (baseRequestUrl.isBlank()) {
            return@withContext AiRequestResult.Error("Invalid Base URL")
        }

        val allAttachments = buildList {
            addAll(attachments)
            if (!audioWavBase64.isNullOrBlank()) {
                add(
                    AiMediaAttachment(
                        kind = AiAttachmentKind.AUDIO,
                        displayName = "Project Mix",
                        mimeType = "audio/wav",
                        base64Data = audioWavBase64
                    )
                )
            }
        }
        val startMs = System.currentTimeMillis()
        val systemPrompt = DawAiProtocol.buildSystemPrompt(
            language = language,
            generatorToolsEnabled = generatorToolsEnabled,
            activeSkills = activeSkills,
            installedVoicebanks = installedVoicebanks,
            discoveredClapPlugins = discoveredClapPlugins,
            discoveredAapPlugins = discoveredAapPlugins,
            discoveredLanPlugins = discoveredLanPlugins,
            pluginNotes = pluginNotes,
            preferredVocalVoicebankId = preferredVocalVoicebankId
        )
        val extraHints = buildString {
            if (config.thinkingMode == AiThinkingMode.ECONOMY) append("\n[Economy: minimal notes, prefer loopLen]")
            if (config.autoNameProject) append("\n[AutoName: include a fitting poetic \"projectName\" string in root JSON (no AI suffix)]")
            allAttachments.forEach { att ->
                if (!att.textSummary.isNullOrBlank()) {
                    append("\n").append(att.textSummary)
                } else if (att.base64Data != null) {
                    append("\n[Attached ${att.kind.name}: ${att.displayName}]")
                }
            }
        }
        val fullUserMsg = "$projectContext\nREQ:$userPrompt$extraHints"
        val stableHistory = selectCacheFriendlyHistory(history)
        val normalizedCacheKey = cacheSessionKey?.takeIf { it.isNotBlank() }?.let { raw ->
            "irides_" + raw.hashCode().toUInt().toString(16)
        }
        val estimatedPromptTokens = LlmPricingCatalog.estimateTokens(systemPrompt) +
            stableHistory.sumOf { LlmPricingCatalog.estimateTokens(it.content) } +
            LlmPricingCatalog.estimateTokens(fullUserMsg)

        try {
            val streamOutcome = try {
                executeStreamingCall(
                    profile = profile,
                    modelId = modelId,
                    baseRequestUrl = baseRequestUrl,
                    systemPrompt = systemPrompt,
                    history = stableHistory,
                    userMessage = fullUserMsg,
                    temperature = config.temperature.coerceIn(0f, 1.4f),
                    thinkingMode = config.thinkingMode,
                    attachments = allAttachments,
                    includeOptionalThinkingParams = true,
                    cacheSessionKey = normalizedCacheKey,
                    startMs = startMs,
                    onProgress = onProgress
                )
            } catch (badReq: Http400Exception) {
                // Automatic graceful fallback if a relay/model rejects reasoning_effort / stream_options / cache_control / media payloads
                executeStreamingCall(
                    profile = profile,
                    modelId = modelId,
                    baseRequestUrl = baseRequestUrl,
                    systemPrompt = systemPrompt,
                    history = stableHistory,
                    userMessage = fullUserMsg,
                    temperature = config.temperature.coerceIn(0f, 1.4f),
                    thinkingMode = config.thinkingMode,
                    attachments = emptyList(),
                    includeOptionalThinkingParams = false,
                    cacheSessionKey = null,
                    startMs = startMs,
                    onProgress = onProgress
                )
            }

            val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            val rawContent = streamOutcome.contentText.trim()
            val thinking = streamOutcome.thinkingText.trim()
            if (rawContent.isBlank()) {
                return@withContext AiRequestResult.Error(
                    message = "Empty response from $modelId",
                    thinkingText = thinking,
                    elapsedMs = elapsedMs
                )
            }

            val estCompletion = LlmPricingCatalog.estimateTokens(rawContent) + LlmPricingCatalog.estimateTokens(thinking)
            val isEst = streamOutcome.promptTokens <= 0 && streamOutcome.completionTokens <= 0
            val pTok = if (streamOutcome.promptTokens > 0) streamOutcome.promptTokens else estimatedPromptTokens
            val cTok = if (streamOutcome.completionTokens > 0) streamOutcome.completionTokens else estCompletion
            val rTok = if (streamOutcome.reasoningTokens > 0) {
                streamOutcome.reasoningTokens
            } else if (thinking.isNotEmpty()) {
                LlmPricingCatalog.estimateTokens(thinking)
            } else 0
            val cachedTok = streamOutcome.cachedTokens.coerceIn(0, pTok)
            val totalTok = if (streamOutcome.totalTokens > 0) streamOutcome.totalTokens else (pTok + cTok)
            val tokSec = if (elapsedMs > 0) (cTok * 1000.0 / elapsedMs) else 0.0
            val costUsd = LlmPricingCatalog.computeCostUsd(modelId, pTok, cTok, profile, cachedTokens = cachedTok)
            val costCny = costUsd?.let { it * LlmPricingCatalog.USD_TO_CNY }

            val usage = AiUsageStats(
                promptTokens = pTok,
                completionTokens = cTok,
                reasoningTokens = rTok,
                cachedTokens = cachedTok,
                totalTokens = totalTok,
                isEstimated = isEst,
                elapsedMs = elapsedMs,
                tokensPerSec = tokSec,
                costUsd = costUsd,
                costCny = costCny
            )

            val plan = DawAiProtocol.parsePlanFromLlmText(rawContent)
            if (plan != null) {
                AiRequestResult.Success(plan = plan, rawText = rawContent, thinkingText = thinking, usage = usage)
            } else {
                AiRequestResult.Success(
                    plan = DawAiPlan(
                        summary = if (language == AppLanguage.ZH_CN) "编曲建议" else "Arrangement Advice",
                        explanation = rawContent.take(800),
                        actions = emptyList()
                    ),
                    rawText = rawContent,
                    thinkingText = thinking,
                    usage = usage
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            val detail = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
            AiRequestResult.Error(detail, elapsedMs = elapsedMs)
        }
    }

    private val PITCH_NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    private fun midiPitchToNoteName(midi: Int): String {
        val m = midi.coerceIn(0, 127)
        return "${PITCH_NOTE_NAMES[m % 12]}${(m / 12) - 1}"
    }

    private fun isAudioCapableProvider(profile: LlmProviderProfile): Boolean {
        if (!profile.isReady) return false
        return when (profile.protocol) {
            LlmApiProtocol.GOOGLE_GEMINI -> true
            LlmApiProtocol.OPENAI_COMPLETIONS -> {
                val idLow = profile.id.lowercase()
                val urlLow = profile.baseUrl.lowercase()
                !idLow.contains("deepseek") && !urlLow.contains("deepseek.com") && !urlLow.contains("api.deepseek")
            }
            LlmApiProtocol.ANTHROPIC_MESSAGES, LlmApiProtocol.OPENAI_RESPONSES -> false
        }
    }

    private fun pickAudioModelForProvider(profile: LlmProviderProfile, preferredModelId: String? = null): String {
        val pref = preferredModelId?.trim().orEmpty()
        if (pref.isNotBlank() && !pref.lowercase().contains("deepseek") &&
            (profile.models.isEmpty() || pref in profile.models)
        ) {
            return pref
        }
        val preferredAudio = profile.models.firstOrNull { m ->
            val low = m.lowercase()
            low.contains("gemini") || low.contains("audio") || low.contains("gpt-4o") || low.contains("omni")
        }
        return preferredAudio
            ?: profile.models.firstOrNull { !it.lowercase().contains("deepseek") }
            ?: profile.models.firstOrNull()
            ?: pref
    }

    private fun resolveAudioCapableProvider(config: AiApiConfig): Pair<LlmProviderProfile, String>? {
        val active = config.activeProvider
        if (active != null && isAudioCapableProvider(active)) {
            val activeModel = pickAudioModelForProvider(active, config.resolvedModelId)
            if (activeModel.isNotBlank()) return active to activeModel
        }
        // Fallback: prefer Google Gemini first, then any ready non-DeepSeek OpenAI-Completions provider
        val geminiCandidate = config.providers
            .filter { it.protocol == LlmApiProtocol.GOOGLE_GEMINI && isAudioCapableProvider(it) }
            .firstNotNullOfOrNull { prov ->
                val m = pickAudioModelForProvider(prov)
                if (m.isNotBlank()) prov to m else null
            }
        if (geminiCandidate != null) return geminiCandidate

        return config.providers
            .filter { it.protocol == LlmApiProtocol.OPENAI_COMPLETIONS && isAudioCapableProvider(it) }
            .firstNotNullOfOrNull { prov ->
                val m = pickAudioModelForProvider(prov)
                if (m.isNotBlank()) prov to m else null
            }
    }

    /**
     * Backward-compatible lyric transcription wrapper returning only the aligned syllable list.
     */
    suspend fun transcribeVocalLyrics(
        config: AiApiConfig,
        audioBase64Wav: String,
        noteCount: Int,
        language: AppLanguage
    ): List<String>? = transcribeVocalLyricsDetailed(
        config = config,
        audioBase64Wav = audioBase64Wav,
        noteCount = noteCount,
        language = language,
        noteTimings = emptyList()
    ).lyrics

    /**
     * Timestamp-aware multimodal singing lyric transcription returning lyrics + diagnostic details.
     */
    suspend fun transcribeVocalLyrics(
        config: AiApiConfig,
        audioBase64Wav: String,
        noteCount: Int,
        language: AppLanguage,
        noteTimings: List<VocalNoteTimingHint>
    ): VocalLyricsTranscriptionResult = transcribeVocalLyricsDetailed(
        config = config,
        audioBase64Wav = audioBase64Wav,
        noteCount = noteCount,
        language = language,
        noteTimings = noteTimings
    )

    /**
     * Asks an audio-capable multimodal LLM (auto-falling back from DeepSeek/Anthropic to a configured
     * Gemini or OpenAI-compatible audio provider when available) to transcribe the EXACT audio slice
     * and align every sung syllable to the detected note indices by timestamp.
     * Supports both `["红","豆","-",""]` and `[{"i":0,"t":"红"}, ...]` JSON outputs.
     */
    suspend fun transcribeVocalLyricsDetailed(
        config: AiApiConfig,
        audioBase64Wav: String,
        noteCount: Int,
        language: AppLanguage,
        noteTimings: List<VocalNoteTimingHint> = emptyList()
    ): VocalLyricsTranscriptionResult = withContext(Dispatchers.IO) {
        if (audioBase64Wav.isBlank() || noteCount <= 0) {
            return@withContext VocalLyricsTranscriptionResult(
                lyrics = null,
                diagnosticNote = if (language == AppLanguage.ZH_CN) "音频切片或音符为空，已跳过歌词转写" else "Empty audio slice or notes"
            )
        }

        val resolved = resolveAudioCapableProvider(config)
        if (resolved == null) {
            val activeName = config.activeProvider?.displayName?.ifBlank { config.activeProviderId } ?: "None"
            val note = if (language == AppLanguage.ZH_CN) {
                "当前模型服务（$activeName）不支持音频输入，且未配置可用的 Gemini / OpenAI 音频模型，已跳过 AI 歌词转写"
            } else {
                "Active provider ($activeName) does not support audio input and no ready Gemini / OpenAI audio model is configured; skipped AI lyrics"
            }
            return@withContext VocalLyricsTranscriptionResult(lyrics = null, diagnosticNote = note)
        }
        val (profile, modelId) = resolved
        val requestUrl = LlmEndpointResolver.resolveRequestUrl(profile.baseUrl, profile.protocol, modelId)
        if (requestUrl.isBlank()) {
            return@withContext VocalLyricsTranscriptionResult(
                lyrics = null,
                diagnosticNote = "Invalid audio provider Base URL (${profile.displayName})"
            )
        }

        val targetCount = noteCount.coerceIn(1, 256)
        val langHint = if (language == AppLanguage.ZH_CN) {
            "Prefer single Chinese characters (e.g. \"红\",\"豆\") for Mandarin, or single kana/English syllables matching the exact sung language."
        } else {
            "Use single syllables or characters matching the actual sung language (English syllables, single Chinese characters, or Japanese kana)."
        }

        val timingSpec = if (noteTimings.isNotEmpty()) {
            noteTimings.take(targetCount).joinToString("; ") { hint ->
                val s = String.format(Locale.US, "%.2f", hint.startSec.coerceAtLeast(0.0))
                val d = String.format(Locale.US, "%.2f", hint.durationSec.coerceAtLeast(0.01))
                "${hint.index}: ${s}s (${d}s) ${midiPitchToNoteName(hint.midiPitch)}"
            }
        } else ""

        val sysPrompt = buildString {
            append("You are an expert singing lyric transcription and note-alignment engine. ")
            append("Listen carefully to the EXACT attached singing audio slice and transcribe the real sung lyrics word-by-word / character-by-character. ")
            append("Map each sung syllable to the matching detected note index by its timestamp and pitch. ")
            append("Rules: ")
            append("1) Put one sung character/syllable per note onset. ")
            append("2) Use \"-\" ONLY when a note is a sustained melisma continuation of the previous syllable. ")
            append("3) Use \"\" (empty string) if a detected note slot is clearly instrumental bleed or non-vocal breathy noise. ")
            append("4) Never invent placeholder vowels like \"a\"/\"la\" if real words are sung. ")
            append(langHint)
            append(" Output ONLY a compact JSON array of length $targetCount, either as strings [\"红\",\"豆\",\"-\",\"\"] or index objects [{\"i\":0,\"t\":\"红\"},...]. No markdown, no explanation.")
        }

        val userMsg = if (timingSpec.isNotEmpty()) {
            "Detected vocal notes ($targetCount total, timestamps relative to this audio slice start):\n" +
                "$timingSpec\n" +
                "Listen to the attached audio slice and output ONLY the JSON array aligned to indices 0..${targetCount - 1}."
        } else {
            "Listen to the attached singing audio slice and output ONLY a JSON array of $targetCount note-aligned syllables: [\"...\", ...]"
        }

        val audioAtt = AiMediaAttachment(
            kind = AiAttachmentKind.AUDIO,
            displayName = "Vocal Slice",
            mimeType = "audio/wav",
            base64Data = audioBase64Wav
        )

        try {
            val payload = buildChatPayload(
                protocol = profile.protocol,
                modelId = modelId,
                systemPrompt = sysPrompt,
                history = emptyList(),
                userMessage = userMsg,
                temperature = 0.1f,
                thinkingMode = AiThinkingMode.ECONOMY,
                attachments = listOf(audioAtt),
                stream = false,
                includeOptionalThinkingParams = false
            )
            val reqBuilder = Request.Builder()
                .url(requestUrl)
                .post(payload.toRequestBody(JSON_MEDIA))
                .header("Content-Type", "application/json; charset=utf-8")
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
            applyAuthHeaders(reqBuilder, profile.protocol, profile.cleanApiKey)

            val respText = executeSimpleRequest(chatClient, reqBuilder.build(), requestUrl)
            val (rawReply, _) = extractFullAssistantAndThinking(
                respText,
                profile.protocol,
                allowReasoningFallback = false
            )
            val parsed = parseTranscribedLyricsJson(rawReply, expectedCount = targetCount)
            if (parsed != null) {
                val diag = if (profile.id != config.activeProviderId) {
                    if (language == AppLanguage.ZH_CN) "已自动使用 ${profile.displayName} ($modelId) 完成歌词转写"
                    else "Transcribed lyrics via fallback provider ${profile.displayName} ($modelId)"
                } else null
                VocalLyricsTranscriptionResult(lyrics = parsed, diagnosticNote = diag)
            } else {
                VocalLyricsTranscriptionResult(
                    lyrics = null,
                    diagnosticNote = if (language == AppLanguage.ZH_CN) {
                        "AI (${profile.displayName}/$modelId) 未返回可解析的歌词 JSON"
                    } else {
                        "AI (${profile.displayName}/$modelId) returned unparseable lyrics JSON"
                    }
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val err = t.message?.take(140)?.ifBlank { t.javaClass.simpleName } ?: t.javaClass.simpleName
            VocalLyricsTranscriptionResult(
                lyrics = null,
                diagnosticNote = if (language == AppLanguage.ZH_CN) {
                    "AI 歌词转写失败 (${profile.displayName}/$modelId): $err"
                } else {
                    "AI lyric transcription failed (${profile.displayName}/$modelId): $err"
                }
            )
        }
    }

    private fun parseTranscribedLyricsJson(rawText: String, expectedCount: Int = 0): List<String>? {
        val cleaned = rawText.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        if (cleaned.isEmpty()) return null

        val arr = runCatching {
            when {
                cleaned.startsWith("[") -> JSONArray(cleaned)
                cleaned.startsWith("{") -> {
                    val obj = JSONObject(cleaned)
                    obj.optJSONArray("lyrics")
                        ?: obj.optJSONArray("syllables")
                        ?: obj.optJSONArray("notes")
                        ?: obj.optJSONArray("items")
                }
                else -> {
                    val start = cleaned.indexOf('[')
                    val end = cleaned.lastIndexOf(']')
                    if (start >= 0 && end > start) JSONArray(cleaned.substring(start, end + 1)) else null
                }
            }
        }.getOrNull() ?: return null

        if (arr.length() == 0) return null

        var hasObjectItems = false
        for (i in 0 until arr.length()) {
            if (arr.opt(i) is JSONObject) {
                hasObjectItems = true
                break
            }
        }

        if (hasObjectItems) {
            var maxIdx = (expectedCount - 1).coerceAtLeast(arr.length() - 1)
            for (k in 0 until arr.length()) {
                val o = arr.optJSONObject(k) ?: continue
                val idx = when {
                    o.has("i") -> o.optInt("i", k)
                    o.has("index") -> o.optInt("index", k)
                    o.has("idx") -> o.optInt("idx", k)
                    else -> k
                }
                if (idx in 0..512 && idx > maxIdx) maxIdx = idx
            }
            val size = (maxIdx + 1).coerceAtLeast(1)
            val out = MutableList(size) { "" }
            for (k in 0 until arr.length()) {
                val item = arr.opt(k)
                when (item) {
                    is JSONObject -> {
                        val idx = when {
                            item.has("i") -> item.optInt("i", k)
                            item.has("index") -> item.optInt("index", k)
                            item.has("idx") -> item.optInt("idx", k)
                            else -> k
                        }
                        val text = when {
                            item.has("t") -> item.optString("t", "")
                            item.has("text") -> item.optString("text", "")
                            item.has("lyric") -> item.optString("lyric", "")
                            item.has("syllable") -> item.optString("syllable", "")
                            item.has("w") -> item.optString("w", "")
                            else -> ""
                        }.trim()
                        if (idx in out.indices) {
                            out[idx] = text
                        }
                    }
                    is String -> if (k in out.indices) out[k] = item.trim()
                }
            }
            return out.takeIf { list -> list.any { it.isNotEmpty() } }
        }

        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val raw = arr.opt(i)
            val s = if (raw == null || raw == JSONObject.NULL) "" else raw.toString().trim()
            out.add(s)
        }
        return out.takeIf { list -> list.isNotEmpty() && list.any { it.isNotEmpty() } }
    }

    private class Http400Exception(msg: String) : IllegalStateException(msg)

    private data class StreamOutcome(
        val contentText: String,
        val thinkingText: String,
        val promptTokens: Int,
        val completionTokens: Int,
        val reasoningTokens: Int,
        val totalTokens: Int,
        val cachedTokens: Int = 0
    )

    private suspend fun executeStreamingCall(
        profile: LlmProviderProfile,
        modelId: String,
        baseRequestUrl: String,
        systemPrompt: String,
        history: List<AiChatTurn>,
        userMessage: String,
        temperature: Float,
        thinkingMode: AiThinkingMode,
        attachments: List<AiMediaAttachment>,
        includeOptionalThinkingParams: Boolean,
        cacheSessionKey: String? = null,
        startMs: Long,
        onProgress: (AiStreamProgress) -> Unit
    ): StreamOutcome {
        val streamUrl = if (profile.protocol == LlmApiProtocol.GOOGLE_GEMINI && baseRequestUrl.contains(":generateContent", ignoreCase = true)) {
            baseRequestUrl.replace(":generateContent", ":streamGenerateContent", ignoreCase = true) +
                if (baseRequestUrl.contains("?")) "&alt=sse" else "?alt=sse"
        } else {
            baseRequestUrl
        }

        val payload = buildChatPayload(
            protocol = profile.protocol,
            modelId = modelId,
            systemPrompt = systemPrompt,
            history = history,
            userMessage = userMessage,
            temperature = temperature,
            thinkingMode = thinkingMode,
            attachments = attachments,
            stream = true,
            includeOptionalThinkingParams = includeOptionalThinkingParams,
            cacheSessionKey = cacheSessionKey,
            isOfficialOpenAiHost = streamUrl.contains("api.openai.com", ignoreCase = true)
        )

        val reqBuilder = Request.Builder()
            .url(streamUrl)
            .post(payload.toRequestBody(JSON_MEDIA))
            .header("Content-Type", "application/json; charset=utf-8")
            .header("Accept", "text/event-stream, application/json")
            .header("User-Agent", USER_AGENT)
        if (profile.protocol == LlmApiProtocol.ANTHROPIC_MESSAGES && includeOptionalThinkingParams) {
            reqBuilder.header("anthropic-beta", "prompt-caching-2024-07-31")
        }
        applyAuthHeaders(reqBuilder, profile.protocol, profile.cleanApiKey)

        val call = chatClient.newCall(reqBuilder.build())
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty()
                    val msg = "HTTP ${resp.code} ($streamUrl): ${extractErrorMessage(errBody)}"
                    if (resp.code == 400) throw Http400Exception(msg)
                    throw IllegalStateException(msg)
                }

                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                val body = resp.body ?: throw IllegalStateException("Empty body from $streamUrl")

                // Graceful fallback if endpoint returned standard JSON instead of SSE
                if (!contentType.contains("event-stream") && contentType.contains("json")) {
                    val fullJson = body.string()
                    val (txt, think) = extractFullAssistantAndThinking(fullJson, profile.protocol, allowReasoningFallback = false)
                    val usageArr = extractFullUsage(fullJson, profile.protocol)
                    val pTok = usageArr[0]
                    val cTok = usageArr[1]
                    val rTok = usageArr[2]
                    val tTok = usageArr[3]
                    val chTok = usageArr[4]
                    val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                    val approxOut = if (cTok > 0) cTok else LlmPricingCatalog.estimateTokens(txt + think)
                    onProgress(AiStreamProgress(think, txt, approxOut, elapsed, approxOut * 1000.0 / elapsed))
                    return StreamOutcome(txt, think, pTok, cTok, rTok, tTok, chTok)
                }

                val contentSb = StringBuilder()
                val thinkingSb = StringBuilder()
                val rawTagBuffer = StringBuilder()
                var insideInlineThink = false
                var promptTokens = 0
                var completionTokens = 0
                var reasoningTokens = 0
                var totalTokens = 0
                var cachedTokens = 0
                var lastEmitMs = 0L

                fun appendContentWithThinkFilter(chunk: String) {
                    if (chunk.isEmpty()) return
                    rawTagBuffer.append(chunk)
                    while (rawTagBuffer.isNotEmpty()) {
                        if (!insideInlineThink) {
                            val openIdx = rawTagBuffer.indexOf("<think>")
                            if (openIdx >= 0) {
                                if (openIdx > 0) contentSb.append(rawTagBuffer.substring(0, openIdx))
                                rawTagBuffer.delete(0, openIdx + 7)
                                insideInlineThink = true
                            } else {
                                // Keep last 6 chars in case "<think>" is split across SSE chunks
                                val safeLen = (rawTagBuffer.length - 6).coerceAtLeast(0)
                                if (safeLen > 0) {
                                    contentSb.append(rawTagBuffer.substring(0, safeLen))
                                    rawTagBuffer.delete(0, safeLen)
                                }
                                break
                            }
                        } else {
                            val closeIdx = rawTagBuffer.indexOf("</think>")
                            if (closeIdx >= 0) {
                                if (closeIdx > 0) thinkingSb.append(rawTagBuffer.substring(0, closeIdx))
                                rawTagBuffer.delete(0, closeIdx + 8)
                                insideInlineThink = false
                            } else {
                                val safeLen = (rawTagBuffer.length - 7).coerceAtLeast(0)
                                if (safeLen > 0) {
                                    thinkingSb.append(rawTagBuffer.substring(0, safeLen))
                                    rawTagBuffer.delete(0, safeLen)
                                }
                                break
                            }
                        }
                    }
                }

                val reader = BufferedReader(body.charStream())
                while (true) {
                    if (!coroutineContext.isActive) {
                        call.cancel()
                        throw CancellationException("Cancelled by user")
                    }
                    val line = reader.readLine() ?: break
                    val trimmed = line.trim()
                    if (trimmed.isEmpty() || trimmed.startsWith(":") || trimmed.startsWith("event:")) continue
                    val jsonPayload = if (trimmed.startsWith("data:")) {
                        trimmed.removePrefix("data:").trim()
                    } else if (trimmed.startsWith("{")) {
                        // Some non-SSE relays stream raw NDJSON lines
                        trimmed
                    } else continue

                    if (jsonPayload.isEmpty() || jsonPayload == "[DONE]") continue

                    val obj = runCatching { JSONObject(jsonPayload) }.getOrNull() ?: continue
                    when (profile.protocol) {
                        LlmApiProtocol.OPENAI_COMPLETIONS -> {
                            val choices = obj.optJSONArray("choices")
                            if (choices != null && choices.length() > 0) {
                                val first = choices.optJSONObject(0)
                                val delta = first?.optJSONObject("delta") ?: first?.optJSONObject("message")
                                if (delta != null) {
                                    val rChunk = delta.optString("reasoning_content", "")
                                        .ifEmpty { delta.optString("reasoning", "") }
                                    if (rChunk.isNotEmpty()) thinkingSb.append(rChunk)
                                    val cChunk = delta.optString("content", "")
                                    if (cChunk.isNotEmpty()) appendContentWithThinkFilter(cChunk)
                                }
                            }
                            obj.optJSONObject("usage")?.let { u ->
                                val pt = u.optInt("prompt_tokens", 0)
                                val ct = u.optInt("completion_tokens", 0)
                                val tt = u.optInt("total_tokens", 0)
                                val rt = u.optJSONObject("completion_tokens_details")?.optInt("reasoning_tokens", 0) ?: 0
                                val ch = maxOf(
                                    u.optInt("prompt_cache_hit_tokens", 0),
                                    u.optJSONObject("prompt_tokens_details")?.optInt("cached_tokens", 0) ?: 0
                                )
                                if (pt > 0) promptTokens = pt
                                if (ct > 0) completionTokens = ct
                                if (rt > 0) reasoningTokens = rt
                                if (ch > 0) cachedTokens = ch
                                if (tt > 0) totalTokens = tt
                            }
                        }

                        LlmApiProtocol.OPENAI_RESPONSES -> {
                            val type = obj.optString("type", "")
                            when (type) {
                                "response.output_text.delta" -> appendContentWithThinkFilter(obj.optString("delta", ""))
                                "response.reasoning_summary_text.delta", "response.reasoning_text.delta" -> {
                                    thinkingSb.append(obj.optString("delta", ""))
                                }
                                "response.completed" -> {
                                    val u = obj.optJSONObject("response")?.optJSONObject("usage")
                                    if (u != null) {
                                        promptTokens = u.optInt("input_tokens", promptTokens)
                                        completionTokens = u.optInt("output_tokens", completionTokens)
                                        totalTokens = u.optInt("total_tokens", totalTokens)
                                        val ch = u.optJSONObject("input_tokens_details")?.optInt("cached_tokens", 0) ?: 0
                                        if (ch > 0) cachedTokens = ch
                                    }
                                }
                            }
                        }

                        LlmApiProtocol.ANTHROPIC_MESSAGES -> {
                            val type = obj.optString("type", "")
                            when (type) {
                                "message_start" -> {
                                    val u = obj.optJSONObject("message")?.optJSONObject("usage")
                                    if (u != null) {
                                        val rawIn = u.optInt("input_tokens", 0)
                                        val cacheRead = u.optInt("cache_read_input_tokens", 0)
                                        val cacheWrite = u.optInt("cache_creation_input_tokens", 0)
                                        val fullPrompt = rawIn + cacheRead + cacheWrite
                                        if (fullPrompt > 0) promptTokens = fullPrompt
                                        if (cacheRead > 0) cachedTokens = cacheRead
                                    }
                                }
                                "content_block_delta" -> {
                                    val delta = obj.optJSONObject("delta")
                                    val dType = delta?.optString("type", "")
                                    if (dType == "thinking_delta") {
                                        thinkingSb.append(delta.optString("thinking", ""))
                                    } else if (dType == "text_delta") {
                                        appendContentWithThinkFilter(delta.optString("text", ""))
                                    }
                                }
                                "message_delta" -> {
                                    val u = obj.optJSONObject("usage")
                                    if (u != null) completionTokens = u.optInt("output_tokens", completionTokens)
                                }
                            }
                        }

                        LlmApiProtocol.GOOGLE_GEMINI -> {
                            val candidates = obj.optJSONArray("candidates")
                            if (candidates != null && candidates.length() > 0) {
                                val parts = candidates.optJSONObject(0)
                                    ?.optJSONObject("content")
                                    ?.optJSONArray("parts")
                                if (parts != null) {
                                    for (i in 0 until parts.length()) {
                                        val part = parts.optJSONObject(i) ?: continue
                                        val text = part.optString("text", "")
                                        if (text.isEmpty()) continue
                                        if (part.optBoolean("thought", false)) {
                                            thinkingSb.append(text)
                                        } else {
                                            appendContentWithThinkFilter(text)
                                        }
                                    }
                                }
                            }
                            obj.optJSONObject("usageMetadata")?.let { u ->
                                val pt = u.optInt("promptTokenCount", 0)
                                val ct = u.optInt("candidatesTokenCount", 0)
                                val rt = u.optInt("thoughtsTokenCount", 0)
                                val ch = u.optInt("cachedContentTokenCount", 0)
                                val tt = u.optInt("totalTokenCount", 0)
                                if (pt > 0) promptTokens = pt
                                if (ct > 0) completionTokens = ct + rt
                                if (rt > 0) reasoningTokens = rt
                                if (ch > 0) cachedTokens = ch
                                if (tt > 0) totalTokens = tt
                            }
                        }
                    }

                    val now = System.currentTimeMillis()
                    if (now - lastEmitMs >= 80L) {
                        lastEmitMs = now
                        val elapsed = (now - startMs).coerceAtLeast(1L)
                        val curThink = thinkingSb.toString()
                        val curContent = contentSb.toString()
                        val approxOut = LlmPricingCatalog.estimateTokens(curThink) + LlmPricingCatalog.estimateTokens(curContent)
                        onProgress(
                            AiStreamProgress(
                                thinkingText = curThink,
                                contentText = curContent,
                                approxOutputTokens = approxOut,
                                elapsedMs = elapsed,
                                tokensPerSec = approxOut * 1000.0 / elapsed
                            )
                        )
                    }
                }

                // Flush remaining buffered chars
                if (rawTagBuffer.isNotEmpty()) {
                    if (insideInlineThink) thinkingSb.append(rawTagBuffer) else contentSb.append(rawTagBuffer)
                    rawTagBuffer.clear()
                }

                val finalElapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val finalThink = thinkingSb.toString()
                val finalContent = contentSb.toString()
                val finalApprox = LlmPricingCatalog.estimateTokens(finalThink) + LlmPricingCatalog.estimateTokens(finalContent)
                onProgress(
                    AiStreamProgress(
                        thinkingText = finalThink,
                        contentText = finalContent,
                        approxOutputTokens = finalApprox,
                        elapsedMs = finalElapsed,
                        tokensPerSec = finalApprox * 1000.0 / finalElapsed
                    )
                )

                return StreamOutcome(
                    contentText = finalContent,
                    thinkingText = finalThink,
                    promptTokens = promptTokens,
                    completionTokens = completionTokens,
                    reasoningTokens = reasoningTokens,
                    totalTokens = totalTokens,
                    cachedTokens = cachedTokens
                )
            }
        } catch (ce: CancellationException) {
            call.cancel()
            throw ce
        }
    }

    private fun getJsonWithBearer(url: String, cleanKey: String): String {
        val req = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .header("Authorization", "Bearer $cleanKey")
            .build()
        return executeSimpleRequest(testClient, req, url)
    }

    private fun applyAuthHeaders(builder: Request.Builder, protocol: LlmApiProtocol, cleanKey: String) {
        when (protocol) {
            LlmApiProtocol.OPENAI_COMPLETIONS, LlmApiProtocol.OPENAI_RESPONSES -> {
                if (cleanKey.isNotBlank()) builder.header("Authorization", "Bearer $cleanKey")
            }
            LlmApiProtocol.ANTHROPIC_MESSAGES -> {
                builder.header("anthropic-version", "2023-06-01")
                if (cleanKey.isNotBlank()) builder.header("x-api-key", cleanKey)
            }
            LlmApiProtocol.GOOGLE_GEMINI -> {
                if (cleanKey.isNotBlank()) builder.header("x-goog-api-key", cleanKey)
            }
        }
    }

    private fun executeSimpleRequest(client: OkHttpClient, request: Request, resolvedUrl: String): String {
        client.newCall(request).execute().use { resp ->
            val bodyText = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val parsedErr = extractErrorMessage(bodyText)
                throw IllegalStateException("HTTP ${resp.code} ($resolvedUrl): $parsedErr")
            }
            return bodyText
        }
    }

    private fun isNoTempModel(modelId: String): Boolean {
        val m = modelId.lowercase()
        return m.startsWith("o1") || m.startsWith("o3") || m.startsWith("o4") ||
            m.contains("/o1") || m.contains("/o3") || m.contains("/o4")
    }

    private fun supportsReasoningEffortParam(modelId: String): Boolean {
        val m = modelId.lowercase()
        return m.contains("gemini-2.5") || m.contains("gemini-3") || m.contains("hydrogen") ||
            m.contains("o1") || m.contains("o3") || m.contains("o4") || m.contains("gpt-5") ||
            m.contains("thinking")
    }

    private fun buildTestPayload(protocol: LlmApiProtocol, modelId: String): String = when (protocol) {
        LlmApiProtocol.OPENAI_COMPLETIONS -> JSONObject().apply {
            put("model", modelId)
            put("stream", false)
            if (!isNoTempModel(modelId)) put("max_tokens", 128)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", "Reply with OK")
                })
            })
        }.toString()

        LlmApiProtocol.OPENAI_RESPONSES -> JSONObject().apply {
            put("model", modelId)
            put("input", "Reply with OK")
            put("max_output_tokens", 64)
        }.toString()

        LlmApiProtocol.ANTHROPIC_MESSAGES -> JSONObject().apply {
            put("model", modelId)
            put("max_tokens", 64)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", "Reply with OK")
                })
            })
        }.toString()

        LlmApiProtocol.GOOGLE_GEMINI -> JSONObject().apply {
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", "Reply with OK") })
                    })
                })
            })
            put("generationConfig", JSONObject().apply {
                put("maxOutputTokens", 128)
            })
        }.toString()
    }

    private fun buildChatPayload(
        protocol: LlmApiProtocol,
        modelId: String,
        systemPrompt: String,
        history: List<AiChatTurn>,
        userMessage: String,
        temperature: Float,
        thinkingMode: AiThinkingMode,
        attachments: List<AiMediaAttachment>,
        stream: Boolean,
        includeOptionalThinkingParams: Boolean,
        cacheSessionKey: String? = null,
        isOfficialOpenAiHost: Boolean = false
    ): String {
        val imageAtts = attachments.filter { it.kind == AiAttachmentKind.IMAGE && !it.base64Data.isNullOrBlank() }
        val audioAtts = attachments.filter {
            it.kind in listOf(AiAttachmentKind.AUDIO, AiAttachmentKind.PATCH_AUDITION, AiAttachmentKind.HUM_RECORDING) &&
                !it.base64Data.isNullOrBlank()
        }
        return when (protocol) {
        LlmApiProtocol.OPENAI_COMPLETIONS -> JSONObject().apply {
            put("model", modelId)
            put("stream", stream)
            if (stream && includeOptionalThinkingParams) {
                put("stream_options", JSONObject().apply { put("include_usage", true) })
            }
            if (includeOptionalThinkingParams && isOfficialOpenAiHost && !cacheSessionKey.isNullOrBlank()) {
                put("prompt_cache_key", cacheSessionKey)
            }
            if (!isNoTempModel(modelId)) {
                put("temperature", temperature.toDouble())
            }
            if (includeOptionalThinkingParams && supportsReasoningEffortParam(modelId)) {
                put("reasoning_effort", thinkingMode.openAiEffort)
            }
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", systemPrompt)
                })
                history.forEach { t ->
                    put(JSONObject().apply {
                        put("role", t.role)
                        put("content", t.content.take(900))
                    })
                }
                put(JSONObject().apply {
                    put("role", "user")
                    if (imageAtts.isNotEmpty() || audioAtts.isNotEmpty()) {
                        put("content", JSONArray().apply {
                            put(JSONObject().apply {
                                put("type", "text")
                                put("text", userMessage)
                            })
                            imageAtts.forEach { img ->
                                put(JSONObject().apply {
                                    put("type", "image_url")
                                    put("image_url", JSONObject().apply {
                                        put("url", "data:${img.mimeType};base64,${img.base64Data}")
                                    })
                                })
                            }
                            audioAtts.forEach { aud ->
                                put(JSONObject().apply {
                                    put("type", "input_audio")
                                    put("input_audio", JSONObject().apply {
                                        put("data", aud.base64Data)
                                        put("format", "wav")
                                    })
                                })
                            }
                        })
                    } else {
                        put("content", userMessage)
                    }
                })
            })
        }.toString()

        LlmApiProtocol.OPENAI_RESPONSES -> JSONObject().apply {
            put("model", modelId)
            put("stream", stream)
            put("instructions", systemPrompt)
            if (includeOptionalThinkingParams && !cacheSessionKey.isNullOrBlank()) {
                put("prompt_cache_key", cacheSessionKey)
            }
            if (includeOptionalThinkingParams && supportsReasoningEffortParam(modelId)) {
                put("reasoning", JSONObject().apply { put("effort", thinkingMode.openAiEffort) })
            }
            put("input", JSONArray().apply {
                history.forEach { t ->
                    put(JSONObject().apply {
                        put("role", t.role)
                        put("content", t.content.take(900))
                    })
                }
                put(JSONObject().apply {
                    put("role", "user")
                    if (imageAtts.isNotEmpty()) {
                        put("content", JSONArray().apply {
                            put(JSONObject().apply {
                                put("type", "input_text")
                                put("text", userMessage)
                            })
                            imageAtts.forEach { img ->
                                put(JSONObject().apply {
                                    put("type", "input_image")
                                    put("image_url", "data:${img.mimeType};base64,${img.base64Data}")
                                })
                            }
                        })
                    } else {
                        put("content", userMessage)
                    }
                })
            })
        }.toString()

        LlmApiProtocol.ANTHROPIC_MESSAGES -> JSONObject().apply {
            put("model", modelId)
            put("stream", stream)
            put("max_tokens", 4096)
            if (includeOptionalThinkingParams) {
                // DSH-style explicit ephemeral cache breakpoint on the static system prompt
                put("system", JSONArray().apply {
                    put(JSONObject().apply {
                        put("type", "text")
                        put("text", systemPrompt)
                        put("cache_control", JSONObject().apply { put("type", "ephemeral") })
                    })
                })
            } else {
                put("system", systemPrompt)
            }
            if (includeOptionalThinkingParams && thinkingMode != AiThinkingMode.ECONOMY && modelId.lowercase().contains("3-7").or(modelId.lowercase().contains("sonnet-4")).or(modelId.lowercase().contains("opus-4"))) {
                put("thinking", JSONObject().apply {
                    put("type", "enabled")
                    put("budget_tokens", thinkingMode.budgetTokens.coerceAtLeast(1024))
                })
            } else {
                put("temperature", temperature.coerceAtMost(1.0f).toDouble())
            }
            put("messages", JSONArray().apply {
                history.forEachIndexed { idx, t ->
                    val isLastHistory = includeOptionalThinkingParams && idx == history.lastIndex
                    put(JSONObject().apply {
                        put("role", if (t.role == "assistant") "assistant" else "user")
                        if (isLastHistory) {
                            // Rolling cache breakpoint at the end of prior conversation turns
                            put("content", JSONArray().apply {
                                put(JSONObject().apply {
                                    put("type", "text")
                                    put("text", t.content.take(900))
                                    put("cache_control", JSONObject().apply { put("type", "ephemeral") })
                                })
                            })
                        } else {
                            put("content", t.content.take(900))
                        }
                    })
                }
                put(JSONObject().apply {
                    put("role", "user")
                    if (imageAtts.isNotEmpty()) {
                        put("content", JSONArray().apply {
                            imageAtts.forEach { img ->
                                put(JSONObject().apply {
                                    put("type", "image")
                                    put("source", JSONObject().apply {
                                        put("type", "base64")
                                        put("media_type", img.mimeType)
                                        put("data", img.base64Data)
                                    })
                                })
                            }
                            put(JSONObject().apply {
                                put("type", "text")
                                put("text", userMessage)
                            })
                        })
                    } else {
                        put("content", userMessage)
                    }
                })
            })
        }.toString()

        LlmApiProtocol.GOOGLE_GEMINI -> JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().apply {
                    put(JSONObject().apply { put("text", systemPrompt) })
                })
            })
            put("contents", JSONArray().apply {
                history.forEach { t ->
                    put(JSONObject().apply {
                        put("role", if (t.role == "assistant") "model" else "user")
                        put("parts", JSONArray().apply {
                            put(JSONObject().apply { put("text", t.content.take(900)) })
                        })
                    })
                }
                put(JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", userMessage) })
                        imageAtts.forEach { img ->
                            put(JSONObject().apply {
                                put("inlineData", JSONObject().apply {
                                    put("mimeType", img.mimeType)
                                    put("data", img.base64Data)
                                })
                            })
                        }
                        audioAtts.forEach { aud ->
                            put(JSONObject().apply {
                                put("inlineData", JSONObject().apply {
                                    put("mimeType", aud.mimeType)
                                    put("data", aud.base64Data)
                                })
                            })
                        }
                    })
                })
            })
            put("generationConfig", JSONObject().apply {
                put("temperature", temperature.toDouble())
                if (includeOptionalThinkingParams) {
                    put("thinkingConfig", JSONObject().apply {
                        put("thinkingBudget", thinkingMode.budgetTokens)
                        put("includeThoughts", thinkingMode != AiThinkingMode.ECONOMY)
                    })
                }
            })
        }.toString()
        }
    }

    private fun extractFullAssistantAndThinking(
        responseBody: String,
        protocol: LlmApiProtocol,
        allowReasoningFallback: Boolean
    ): Pair<String, String> {
        val trimmed = responseBody.trim()
        if (trimmed.isEmpty()) return "" to ""
        val root = JSONObject(trimmed)
        return when (protocol) {
            LlmApiProtocol.OPENAI_COMPLETIONS -> {
                val choices = root.optJSONArray("choices") ?: return "" to ""
                if (choices.length() == 0) return "" to ""
                val first = choices.optJSONObject(0) ?: return "" to ""
                val msg = first.optJSONObject("message")
                val think = msg?.optString("reasoning_content", "")?.ifEmpty { msg.optString("reasoning", "") }?.trim().orEmpty()
                val content = msg?.optString("content", "")?.trim().orEmpty()
                if (content.isNotEmpty()) content to think
                else if (allowReasoningFallback && think.isNotEmpty()) "OK (reasoning)" to think
                else first.optString("text", "").trim() to think
            }
            LlmApiProtocol.OPENAI_RESPONSES -> {
                val direct = root.optString("output_text", "").trim()
                if (direct.isNotEmpty()) return direct to ""
                val output = root.optJSONArray("output") ?: return "" to ""
                val sb = StringBuilder()
                for (i in 0 until output.length()) {
                    val contents = output.optJSONObject(i)?.optJSONArray("content") ?: continue
                    for (j in 0 until contents.length()) {
                        sb.append(contents.optJSONObject(j)?.optString("text", "").orEmpty())
                    }
                }
                sb.toString().trim() to ""
            }
            LlmApiProtocol.ANTHROPIC_MESSAGES -> {
                val arr = root.optJSONArray("content") ?: return "" to ""
                val textSb = StringBuilder()
                val thinkSb = StringBuilder()
                for (i in 0 until arr.length()) {
                    val b = arr.optJSONObject(i) ?: continue
                    when (b.optString("type")) {
                        "thinking" -> thinkSb.append(b.optString("thinking", ""))
                        "text" -> textSb.append(b.optString("text", ""))
                    }
                }
                val tOut = textSb.toString().trim()
                val kOut = thinkSb.toString().trim()
                if (tOut.isNotEmpty()) tOut to kOut
                else if (allowReasoningFallback && arr.length() > 0) "OK" to kOut else "" to kOut
            }
            LlmApiProtocol.GOOGLE_GEMINI -> {
                val candidates = root.optJSONArray("candidates") ?: return "" to ""
                if (candidates.length() == 0) return "" to ""
                val parts = candidates.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: return "" to ""
                val textSb = StringBuilder()
                val thinkSb = StringBuilder()
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    if (part.optBoolean("thought", false)) thinkSb.append(part.optString("text", ""))
                    else textSb.append(part.optString("text", ""))
                }
                val tOut = textSb.toString().trim()
                val kOut = thinkSb.toString().trim()
                if (tOut.isNotEmpty()) tOut to kOut
                else if (allowReasoningFallback && parts.length() > 0) "OK" to kOut else "" to kOut
            }
        }
    }

    private fun extractFullUsage(responseBody: String, protocol: LlmApiProtocol): IntArray {
        val root = runCatching { JSONObject(responseBody) }.getOrNull() ?: return intArrayOf(0, 0, 0, 0, 0)
        return when (protocol) {
            LlmApiProtocol.OPENAI_COMPLETIONS -> {
                val u = root.optJSONObject("usage") ?: return intArrayOf(0, 0, 0, 0, 0)
                val p = u.optInt("prompt_tokens", 0)
                val c = u.optInt("completion_tokens", 0)
                val r = u.optJSONObject("completion_tokens_details")?.optInt("reasoning_tokens", 0) ?: 0
                val ch = maxOf(
                    u.optInt("prompt_cache_hit_tokens", 0),
                    u.optJSONObject("prompt_tokens_details")?.optInt("cached_tokens", 0) ?: 0
                )
                val t = u.optInt("total_tokens", p + c)
                intArrayOf(p, c, r, t, ch)
            }
            LlmApiProtocol.OPENAI_RESPONSES -> {
                val u = root.optJSONObject("usage") ?: return intArrayOf(0, 0, 0, 0, 0)
                val p = u.optInt("input_tokens", 0)
                val c = u.optInt("output_tokens", 0)
                val ch = u.optJSONObject("input_tokens_details")?.optInt("cached_tokens", 0) ?: 0
                intArrayOf(p, c, 0, u.optInt("total_tokens", p + c), ch)
            }
            LlmApiProtocol.ANTHROPIC_MESSAGES -> {
                val u = root.optJSONObject("usage") ?: return intArrayOf(0, 0, 0, 0, 0)
                val rawIn = u.optInt("input_tokens", 0)
                val ch = u.optInt("cache_read_input_tokens", 0)
                val cw = u.optInt("cache_creation_input_tokens", 0)
                val p = rawIn + ch + cw
                val c = u.optInt("output_tokens", 0)
                intArrayOf(p, c, 0, p + c, ch)
            }
            LlmApiProtocol.GOOGLE_GEMINI -> {
                val u = root.optJSONObject("usageMetadata") ?: return intArrayOf(0, 0, 0, 0, 0)
                val p = u.optInt("promptTokenCount", 0)
                val c = u.optInt("candidatesTokenCount", 0)
                val r = u.optInt("thoughtsTokenCount", 0)
                val ch = u.optInt("cachedContentTokenCount", 0)
                val t = u.optInt("totalTokenCount", p + c + r)
                intArrayOf(p, c + r, r, t, ch)
            }
        }
    }

    private fun parseModelsList(bodyText: String, protocol: LlmApiProtocol): List<String> {
        val trimmed = bodyText.trim()
        if (trimmed.isEmpty()) return emptyList()
        val ids = LinkedHashSet<String>()
        if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            for (i in 0 until arr.length()) {
                val item = arr.opt(i)
                when (item) {
                    is String -> if (item.isNotBlank()) ids.add(item.trim())
                    is JSONObject -> {
                        val id = item.optString("id").ifBlank { item.optString("name") }.removePrefix("models/").trim()
                        if (id.isNotBlank()) ids.add(id)
                    }
                }
            }
            return ids.sorted()
        }
        val root = JSONObject(trimmed)
        if (protocol == LlmApiProtocol.GOOGLE_GEMINI) {
            val models = root.optJSONArray("models")
            if (models != null) {
                for (i in 0 until models.length()) {
                    val m = models.optJSONObject(i) ?: continue
                    val methods = m.optJSONArray("supportedGenerationMethods")
                    var supportsGen = methods == null || methods.length() == 0
                    if (methods != null) {
                        for (j in 0 until methods.length()) {
                            if (methods.optString(j) == "generateContent") supportsGen = true
                        }
                    }
                    if (supportsGen) {
                        val name = m.optString("name", "").removePrefix("models/").trim()
                        if (name.isNotBlank()) ids.add(name)
                    }
                }
            }
        }
        val data = root.optJSONArray("data") ?: root.optJSONArray("models")
        if (data != null && ids.isEmpty()) {
            for (i in 0 until data.length()) {
                val item = data.opt(i)
                when (item) {
                    is String -> if (item.isNotBlank()) ids.add(item.trim())
                    is JSONObject -> {
                        val id = item.optString("id").ifBlank { item.optString("name") }.removePrefix("models/").trim()
                        if (id.isNotBlank()) ids.add(id)
                    }
                }
            }
        }
        return ids.sorted()
    }

    private fun extractErrorMessage(bodyText: String): String {
        val trimmed = bodyText.trim()
        if (trimmed.isEmpty()) return "Empty error response"
        val fromJson = runCatching {
            val root = JSONObject(trimmed)
            val errObj = root.optJSONObject("error")
            errObj?.optString("message")?.takeIf { it.isNotBlank() }
                ?: root.optString("message").takeIf { it.isNotBlank() }
                ?: root.optString("detail").takeIf { it.isNotBlank() }
                ?: root.optString("error").takeIf { it.isNotBlank() }
        }.getOrNull()
        return (fromJson ?: trimmed.replace('\n', ' ')).take(240)
    }
}
