package com.irideswave.engine

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.util.Log
import com.irideswave.model.InstalledRecognitionModel
import com.irideswave.model.MidiNoteModel
import com.irideswave.model.RecognitionDownloadProgress
import com.irideswave.model.RecognitionModelCatalog
import com.irideswave.model.RecognitionModelKind
import com.irideswave.model.RecognitionModelSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.DoubleBuffer
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class SwiftF0Output(
    val f0Midi: DoubleArray,
    val confidence: FloatArray,
    val frameDurSec: Double = 256.0 / 16000.0
) {
    val voicedCount: Int
        get() {
            var count = 0
            for (v in f0Midi) {
                if (v > 0.0) count++
            }
            return count
        }
}

/**
 * On-Device Open-Source ONNX Audio Recognition Model Manager & Inference Engine:
 *  - SwiftF0 (135KB MIT ONNX): High-accuracy monophonic vocal/lead F0 extraction
 *    (https://github.com/lars76/swift-f0)
 *  - Spotify Basic Pitch (225KB Apache-2.0 ONNX): Polyphonic audio-to-MIDI transcription
 *    (https://github.com/spotify/basic-pitch)
 *  - SenseVoice-Small INT8 (Apache-2.0 ONNX via sherpa-onnx): Offline multilingual lyrics ASR + CTC timestamps
 *    (https://github.com/k2-fsa/sherpa-onnx)
 */
class AudioRecognitionManager(context: Context) {

    companion object {
        private const val TAG = "AudioRecognitionMgr"

        // SwiftF0 constants (swift_f0/core.py)
        private const val SWIFTF0_SR = 16000
        private const val SWIFTF0_HOP = 256
        private const val SWIFTF0_LEFT_FRAMES = 11
        private const val SWIFTF0_LOOKAHEAD_FRAMES = 10
        private const val SWIFTF0_WINDOW_FRAMES = 1875
        private const val SWIFTF0_SILENCE_PEAK = 1e-3f
        private const val SWIFTF0_CONF_THRESH = 0.48f
        private const val SWIFTF0_NATIVE_FMIN = 46.875f
        private const val SWIFTF0_NATIVE_FMAX = 2093.75f

        // CREPE-Tiny constants (16kHz, 1024 window, 160 hop = 10ms)
        private const val CREPE_SR = 16000
        private const val CREPE_WIN = 1024
        private const val CREPE_HOP = 160
        private const val CREPE_BATCH = 256
        private const val CREPE_BINS = 360
        private const val CREPE_CONF_THRESH = 0.45f
        private const val CREPE_CENTS_BASE = 1997.3794084376191
        private const val CREPE_CENTS_STEP = 20.0

        // PESTO & FCPE constants (16kHz, 10ms hop, 20s chunks + 0.5s overlap)
        private const val NEURAL_F0_SR = 16000
        private const val NEURAL_F0_HOP = 160
        private const val NEURAL_F0_CHUNK_FRAMES = 2000 // 20.0s
        private const val NEURAL_F0_OVERLAP_FRAMES = 50 // 0.5s
        private const val PESTO_CONF_THRESH = 0.12f
        private const val FCPE_CONF_THRESH = 0.33f
        private const val FCPE_BINS = 360

        // Spotify Basic Pitch constants (basic_pitch/constants.py & inference.py)
        private const val BP_SR = 22050
        private const val BP_FFT_HOP = 256
        private const val BP_AUDIO_N_SAMPLES = 43844
        private const val BP_OVERLAP_FRAMES = 30
        private const val BP_OVERLAP_LEN = BP_OVERLAP_FRAMES * BP_FFT_HOP // 7680
        private const val BP_HOP_SAMPLES = BP_AUDIO_N_SAMPLES - BP_OVERLAP_LEN // 36164
        private const val BP_TRIM_HALF = BP_OVERLAP_FRAMES / 2 // 15
        private const val BP_NUM_PITCHES = 88
        private const val BP_MIDI_OFFSET = 21 // A0

        // SenseVoice Fbank constants (sherpa-onnx/scripts/sense-voice/test.py)
        private const val SV_SR = 16000
        private const val SV_FRAME_LEN = 400 // 25ms
        private const val SV_FRAME_SHIFT = 160 // 10ms
        private const val SV_FFT_SIZE = 512
        private const val SV_NUM_MELS = 80
        private const val SV_LOW_FREQ = 20.0
        private const val SV_HIGH_FREQ = 7600.0
        private const val SV_MAX_WINDOW_SEC = 22.0
    }

    private val appContext = context.applicationContext
    private val modelsRoot: File by lazy {
        File(appContext.filesDir, "recognition_models").apply { mkdirs() }
    }
    private val cacheDir: File by lazy {
        File(appContext.cacheDir, "recognition_dl").apply { mkdirs() }
    }

    private fun createSessionOptions(): OrtSession.SessionOptions = OrtSession.SessionOptions().apply {
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
        setCPUArenaAllocator(false)
        setMemoryPatternOptimization(false)
        setIntraOpNumThreads(2)
        setInterOpNumThreads(1)
    }

    private fun modelDirFor(modelId: String): File {
        val safeId = modelId.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "model" }
        return File(modelsRoot, safeId)
    }

    private fun computeDirectorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        var sum = 0L
        dir.walkTopDown().forEach { f ->
            if (f.isFile) sum += f.length()
        }
        return sum
    }

    private fun findOnnxFile(dir: File, preferInt8: Boolean = false): File? {
        if (!dir.exists() || !dir.isDirectory) return null
        val candidates = dir.walkTopDown().maxDepth(4)
            .filter { it.isFile && it.extension.equals("onnx", ignoreCase = true) && it.length() > 1024L }
            .toList()
        if (candidates.isEmpty()) return null
        if (preferInt8) {
            candidates.firstOrNull { it.name.equals("model.int8.onnx", ignoreCase = true) }?.let { return it }
            candidates.firstOrNull { it.name.contains("int8", ignoreCase = true) }?.let { return it }
            candidates.firstOrNull { it.name.equals("model.onnx", ignoreCase = true) }?.let { return it }
        }
        return candidates.maxByOrNull { it.length() }
    }

    private fun findTokensFile(dir: File): File? {
        if (!dir.exists() || !dir.isDirectory) return null
        return dir.walkTopDown().maxDepth(4)
            .firstOrNull { it.isFile && it.name.equals("tokens.txt", ignoreCase = true) && it.length() > 64L }
    }

    private fun requiresTokensFile(kind: RecognitionModelKind): Boolean =
        kind == RecognitionModelKind.LYRICS_SENSEVOICE || kind == RecognitionModelKind.LYRICS_PARAFORMER_ZH

    private fun isValidInstallation(dir: File, kind: RecognitionModelKind): Boolean {
        if (!dir.exists() || !dir.isDirectory) return false
        val needsTokens = requiresTokensFile(kind)
        val onnx = findOnnxFile(dir, preferInt8 = needsTokens) ?: return false
        if (needsTokens) {
            val tokens = findTokensFile(dir) ?: return false
            return onnx.length() > 100_000L && tokens.length() > 64L
        }
        return onnx.length() > 8_192L
    }

    fun scanInstalledModels(): List<InstalledRecognitionModel> {
        val result = ArrayList<InstalledRecognitionModel>()
        for (spec in RecognitionModelCatalog.allModels) {
            val dir = modelDirFor(spec.id)
            if (isValidInstallation(dir, spec.kind)) {
                result.add(
                    InstalledRecognitionModel(
                        id = spec.id,
                        kind = spec.kind,
                        displayName = spec.titleEn,
                        dirPath = dir.absolutePath,
                        sizeBytes = computeDirectorySizeBytes(dir)
                    )
                )
            }
        }
        return result
    }

    fun isModelInstalled(kind: RecognitionModelKind): Boolean {
        val spec = RecognitionModelCatalog.specForKind(kind)
        return isValidInstallation(modelDirFor(spec.id), kind)
    }

    fun deleteModel(id: String): Boolean {
        val safeId = id.replace(Regex("[^A-Za-z0-9._-]"), "_")
        if (safeId.isBlank() || safeId != id) return false
        val dir = File(modelsRoot, safeId)
        val canonicalRoot = modelsRoot.canonicalPath
        val canonicalDir = dir.canonicalPath
        if (!canonicalDir.startsWith(canonicalRoot + File.separator)) return false
        return if (dir.exists()) dir.deleteRecursively() else false
    }

    suspend fun downloadModel(
        spec: RecognitionModelSpec,
        onProgress: (RecognitionDownloadProgress) -> Unit
    ): Result<InstalledRecognitionModel> = withContext(Dispatchers.IO) {
        val urls = listOf(spec.primaryUrl, spec.mirrorUrl).map { it.trim() }.filter { it.isNotEmpty() }
        if (urls.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("No download URL configured for ${spec.id}"))
        }
        var lastErr: Throwable? = null
        for ((idx, urlStr) in urls.withIndex()) {
            val safeFile = spec.fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "${spec.id}.bin" }
            val tmpFile = File(cacheDir, "dl_${System.nanoTime()}_$safeFile")
            try {
                onProgress(
                    RecognitionDownloadProgress(
                        modelId = spec.id,
                        title = spec.titleZh,
                        downloadedBytes = 0L,
                        totalBytes = -1L,
                        statusText = if (idx == 0) "正在连接下载服务器…" else "正在切换镜像源…"
                    )
                )
                downloadFileWithRedirects(urlStr, tmpFile) { dl, tot ->
                    onProgress(
                        RecognitionDownloadProgress(
                            modelId = spec.id,
                            title = spec.titleZh,
                            downloadedBytes = dl,
                            totalBytes = tot,
                            statusText = "正在下载模型…"
                        )
                    )
                }
                val fileLen = tmpFile.length()
                onProgress(
                    RecognitionDownloadProgress(
                        modelId = spec.id,
                        title = spec.titleZh,
                        downloadedBytes = fileLen,
                        totalBytes = fileLen,
                        statusText = "正在校验与解压模型…"
                    )
                )
                val installed = installDownloadedFile(tmpFile, spec.fileName, spec)
                return@withContext Result.success(installed)
            } catch (t: Throwable) {
                Log.w(TAG, "Download attempt failed ($urlStr): ${t.message}")
                lastErr = t
            } finally {
                runCatching { tmpFile.delete() }
            }
        }
        Result.failure(lastErr ?: IllegalStateException("Download failed for ${spec.id}"))
    }

    suspend fun downloadCustomUrl(
        url: String,
        kind: RecognitionModelKind,
        onProgress: (RecognitionDownloadProgress) -> Unit
    ): Result<InstalledRecognitionModel> {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Empty model URL"))
        }
        val baseSpec = RecognitionModelCatalog.specForKind(kind)
        val guessName = trimmed.substringAfterLast('/').substringBefore('?').ifBlank { baseSpec.fileName }
        val customSpec = baseSpec.copy(
            primaryUrl = trimmed,
            mirrorUrl = "",
            fileName = guessName
        )
        return downloadModel(customSpec, onProgress)
    }

    suspend fun importLocalFile(
        inputStream: InputStream,
        fileName: String,
        kind: RecognitionModelKind
    ): Result<InstalledRecognitionModel> = withContext(Dispatchers.IO) {
        val spec = RecognitionModelCatalog.specForKind(kind)
        val cleanName = fileName.trim().ifBlank { spec.fileName }
        val safeName = cleanName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val tmpFile = File(cacheDir, "import_${System.nanoTime()}_$safeName")
        try {
            tmpFile.outputStream().use { out ->
                inputStream.copyTo(out, bufferSize = 65536)
            }
            val installed = installDownloadedFile(tmpFile, cleanName, spec)
            Result.success(installed)
        } catch (t: Throwable) {
            Log.e(TAG, "Local import failed for $cleanName: ${t.message}")
            Result.failure(t)
        } finally {
            runCatching { tmpFile.delete() }
        }
    }

    private fun installDownloadedFile(
        sourceFile: File,
        originalFileName: String,
        spec: RecognitionModelSpec
    ): InstalledRecognitionModel {
        val stageDir = File(cacheDir, "stage_${spec.id}_${System.nanoTime()}").apply { mkdirs() }
        try {
            val lower = originalFileName.lowercase()
            when {
                lower.endsWith(".onnx") -> {
                    val dstName = if (requiresTokensFile(spec.kind)) {
                        "model.int8.onnx"
                    } else {
                        originalFileName.substringAfterLast('/').substringAfterLast('\\')
                            .replace(Regex("[^A-Za-z0-9._-]"), "_")
                            .ifBlank { "model.onnx" }
                    }
                    sourceFile.copyTo(File(stageDir, dstName), overwrite = true)
                    // If an existing installation already had tokens.txt for ASR models, preserve it!
                    if (requiresTokensFile(spec.kind)) {
                        findTokensFile(modelDirFor(spec.id))?.copyTo(File(stageDir, "tokens.txt"), overwrite = true)
                    }
                }
                lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2") || lower.endsWith(".tbz") -> {
                    extractTarBz2Safe(sourceFile, stageDir)
                }
                lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> {
                    extractTarGzSafe(sourceFile, stageDir)
                }
                lower.endsWith(".zip") -> {
                    extractZipSafe(sourceFile, stageDir)
                }
                else -> {
                    // Sniff magic bytes (PK zip, BZh bzip2, 0x1F 0x8B gzip, else treat as raw .onnx)
                    val magic = ByteArray(4)
                    FileInputStream(sourceFile).use { it.read(magic) }
                    when {
                        magic[0] == 'P'.code.toByte() && magic[1] == 'K'.code.toByte() ->
                            extractZipSafe(sourceFile, stageDir)
                        magic[0] == 'B'.code.toByte() && magic[1] == 'Z'.code.toByte() && magic[2] == 'h'.code.toByte() ->
                            extractTarBz2Safe(sourceFile, stageDir)
                        (magic[0].toInt() and 0xFF) == 0x1F && (magic[1].toInt() and 0xFF) == 0x8B ->
                            extractTarGzSafe(sourceFile, stageDir)
                        else ->
                            sourceFile.copyTo(File(stageDir, "model.onnx"), overwrite = true)
                    }
                }
            }

            if (!isValidInstallation(stageDir, spec.kind)) {
                val hint = if (requiresTokensFile(spec.kind)) {
                    "Archive must contain model.int8.onnx (or model.onnx) and tokens.txt"
                } else {
                    "File does not contain a valid ONNX model"
                }
                throw IllegalStateException(hint)
            }

            val targetDir = modelDirFor(spec.id)
            if (targetDir.exists()) targetDir.deleteRecursively()
            targetDir.mkdirs()
            stageDir.copyRecursively(targetDir, overwrite = true)

            return InstalledRecognitionModel(
                id = spec.id,
                kind = spec.kind,
                displayName = spec.titleEn,
                dirPath = targetDir.absolutePath,
                sizeBytes = computeDirectorySizeBytes(targetDir)
            )
        } finally {
            runCatching { stageDir.deleteRecursively() }
        }
    }

    private fun downloadFileWithRedirects(
        startUrl: String,
        destFile: File,
        onBytes: (Long, Long) -> Unit
    ) {
        var currentUrl = startUrl
        var redirects = 0
        while (redirects < 8) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "IridesWave-DAW/0.5.0 (ONNX-Audio-Recognition)")
                setRequestProperty("Accept", "*/*")
            }
            val code = conn.responseCode
            if (code in 301..308 && code != 304) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IllegalStateException("HTTP $code without Location header")
                currentUrl = URL(URL(currentUrl), loc).toString()
                redirects++
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                throw IllegalStateException("HTTP $code")
            }
            val total = conn.contentLengthLong
            var downloaded = 0L
            var lastReportMs = 0L
            conn.inputStream.use { inp ->
                destFile.outputStream().use { out ->
                    val buf = ByteArray(65536)
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        downloaded += n
                        val now = System.currentTimeMillis()
                        if (now - lastReportMs >= 160L) {
                            lastReportMs = now
                            onBytes(downloaded, total)
                        }
                    }
                }
            }
            onBytes(downloaded, total)
            conn.disconnect()
            return
        }
        throw IllegalStateException("Too many HTTP redirects")
    }

    private fun resolveSafeTarget(targetDir: File, canonicalRoot: String, entryName: String): File? {
        val clean = entryName.replace('\\', '/').trimStart('/')
        if (clean.isEmpty() || clean.startsWith("__MACOSX/") || clean.contains("../")) return null
        val outFile = File(targetDir, clean)
        val canonicalOut = outFile.canonicalPath
        if (canonicalOut != canonicalRoot && !canonicalOut.startsWith(canonicalRoot + File.separator)) {
            throw SecurityException("Path traversal blocked in archive entry: $entryName")
        }
        return outFile
    }

    private fun extractZipSafe(zipFile: File, targetDir: File) {
        val canonicalRoot = targetDir.canonicalPath
        val buf = ByteArray(65536)
        ZipInputStream(BufferedInputStream(FileInputStream(zipFile), 65536)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val outFile = resolveSafeTarget(targetDir, canonicalRoot, entry.name)
                if (outFile != null) {
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        outFile.outputStream().use { fos ->
                            while (true) {
                                val n = zis.read(buf)
                                if (n <= 0) break
                                fos.write(buf, 0, n)
                            }
                        }
                    }
                }
                zis.closeEntry()
            }
        }
    }

    private fun extractTarStreamSafe(tarIn: TarArchiveInputStream, targetDir: File) {
        val canonicalRoot = targetDir.canonicalPath
        val buf = ByteArray(65536)
        while (true) {
            val entry = tarIn.nextEntry ?: break
            val outFile = resolveSafeTarget(targetDir, canonicalRoot, entry.name) ?: continue
            if (entry.isDirectory) {
                outFile.mkdirs()
            } else if (entry.isFile) {
                outFile.parentFile?.mkdirs()
                outFile.outputStream().use { fos ->
                    while (true) {
                        val n = tarIn.read(buf)
                        if (n <= 0) break
                        fos.write(buf, 0, n)
                    }
                }
            }
        }
    }

    private fun extractTarBz2Safe(archiveFile: File, targetDir: File) {
        BufferedInputStream(FileInputStream(archiveFile), 65536).use { bis ->
            BZip2CompressorInputStream(bis, true).use { bzIn ->
                TarArchiveInputStream(bzIn).use { tarIn ->
                    extractTarStreamSafe(tarIn, targetDir)
                }
            }
        }
    }

    private fun extractTarGzSafe(archiveFile: File, targetDir: File) {
        BufferedInputStream(FileInputStream(archiveFile), 65536).use { bis ->
            GZIPInputStream(bis, 65536).use { gzIn ->
                TarArchiveInputStream(gzIn).use { tarIn ->
                    extractTarStreamSafe(tarIn, targetDir)
                }
            }
        }
    }

    // =========================================================================
    // Real ONNX Inference 1 — SwiftF0 (135KB MIT Monophonic Vocal Pitch)
    // =========================================================================

    suspend fun runSwiftF0(
        mono16k: FloatArray,
        fminHz: Float = 50f,
        fmaxHz: Float = 1200f,
        onProgress: ((Float) -> Unit)? = null
    ): SwiftF0Output? = withContext(Dispatchers.Default) {
        if (mono16k.size < SWIFTF0_HOP * 2) {
            Log.w(TAG, "SwiftF0 skipped: audio too short (${mono16k.size} samples)")
            return@withContext null
        }
        val onnxFile = findOnnxFile(modelDirFor(RecognitionModelCatalog.SWIFT_F0_ID))
        if (onnxFile == null) {
            Log.w(TAG, "SwiftF0 skipped: model file not installed")
            return@withContext null
        }

        val safeFmin = fminHz.coerceIn(SWIFTF0_NATIVE_FMIN, SWIFTF0_NATIVE_FMAX - 10f)
        val safeFmax = fmaxHz.coerceIn(safeFmin + 10f, SWIFTF0_NATIVE_FMAX)
        val inputPeak = computePeakAmplitude(mono16k)
        Log.i(TAG, "SwiftF0 start: samples=${mono16k.size} (${"%.2f".format(mono16k.size / SWIFTF0_SR.toDouble())}s), peak=${"%.4f".format(inputPeak)}, range=${safeFmin}..${safeFmax}Hz")

        val env = OrtEnvironment.getEnvironment()
        var session: OrtSession? = null
        try {
            session = createSessionOptions().use { opts ->
                env.createSession(onnxFile.absolutePath, opts)
            }
            val inputInfo = session.inputInfo
            val outputInfo = session.outputInfo
            Log.i(TAG, "SwiftF0 ONNX IO: inputs=${describeNodeMap(inputInfo)}, outputs=${describeNodeMap(outputInfo)}")

            val audioInputName = inputInfo.keys.firstOrNull { it.equals("audio", ignoreCase = true) }
                ?: inputInfo.keys.first()
            val fminName = inputInfo.keys.firstOrNull { it.equals("fmin", ignoreCase = true) }
            val fmaxName = inputInfo.keys.firstOrNull { it.equals("fmax", ignoreCase = true) }

            // Aligned 100% with upstream swift_f0/core.py detect()
            val totalFrames = max(1, mono16k.size / SWIFTF0_HOP)
            val f0Midi = DoubleArray(totalFrames) { -1.0 }
            val confOut = FloatArray(totalFrames) { 0f }
            val invLn2 = 1.0 / ln(2.0)

            var voicedFrames = 0
            var minHz = Double.POSITIVE_INFINITY
            var maxHz = Double.NEGATIVE_INFINITY
            var loggedFirstWindow = false

            var start = 0
            while (start < totalFrames) {
                val end = min(start + SWIFTF0_WINDOW_FRAMES, totalFrames)
                val left = max(0, start - SWIFTF0_LEFT_FRAMES)
                val winStart = left * SWIFTF0_HOP
                val winEnd = if (end < totalFrames) {
                    min(mono16k.size, (end + SWIFTF0_LOOKAHEAD_FRAMES) * SWIFTF0_HOP)
                } else {
                    mono16k.size
                }
                val winLen = max(1, winEnd - winStart)
                val winBuf = FloatArray(winLen)
                System.arraycopy(mono16k, winStart, winBuf, 0, winLen)

                val tensors = LinkedHashMap<String, OnnxTensor>(3)
                try {
                    tensors[audioInputName] = OnnxTensor.createTensor(
                        env,
                        FloatBuffer.wrap(winBuf),
                        longArrayOf(1L, winLen.toLong())
                    )
                    if (fminName != null) {
                        val shape = scalarOr1DShape(inputInfo[fminName]?.info as? TensorInfo)
                        tensors[fminName] = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(safeFmin)), shape)
                    }
                    if (fmaxName != null) {
                        val shape = scalarOr1DShape(inputInfo[fmaxName]?.info as? TensorInfo)
                        tensors[fmaxName] = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(safeFmax)), shape)
                    }

                    session.run(tensors).use { res ->
                        val pitchTensor = (res.get("pitch").orElse(null) ?: res[0]) as OnnxTensor
                        val confTensor = (res.get("confidence").orElse(null) ?: res[1]) as OnnxTensor
                        val pitchVals = flattenDoubleTensor(pitchTensor)
                        val confVals = flattenFloatTensor(confTensor)
                        val outT = min(pitchVals.size, confVals.size)

                        if (!loggedFirstWindow) {
                            loggedFirstWindow = true
                            Log.i(
                                TAG,
                                "SwiftF0 win0: winLen=$winLen, pitch=${tensorSummary(pitchTensor)} (len=${pitchVals.size}), conf=${tensorSummary(confTensor)} (len=${confVals.size})"
                            )
                        }

                        val sliceStart = start - left
                        val sliceCount = end - start
                        val copyFrames = min(sliceCount, max(0, outT - sliceStart))
                        for (k in 0 until copyFrames) {
                            val globalFrame = start + k
                            val hopStart = globalFrame * SWIFTF0_HOP
                            val hopEnd = min(mono16k.size, hopStart + SWIFTF0_HOP)
                            var hopPeak = 0f
                            for (s in hopStart until hopEnd) {
                                val a = abs(mono16k[s])
                                if (a > hopPeak) hopPeak = a
                            }
                            val hz = pitchVals[sliceStart + k]
                            val c = confVals[sliceStart + k].coerceIn(0f, 1f)
                            if (hopPeak >= SWIFTF0_SILENCE_PEAK &&
                                c >= SWIFTF0_CONF_THRESH &&
                                hz.isFinite() && hz >= safeFmin.toDouble() && hz <= safeFmax.toDouble()
                            ) {
                                f0Midi[globalFrame] = 69.0 + 12.0 * ln(hz / 440.0) * invLn2
                                confOut[globalFrame] = c
                                voicedFrames++
                                if (hz < minHz) minHz = hz
                                if (hz > maxHz) maxHz = hz
                            } else {
                                f0Midi[globalFrame] = -1.0
                                confOut[globalFrame] = 0f
                            }
                        }
                    }
                } finally {
                    tensors.values.forEach { runCatching { it.close() } }
                }

                start = end
                onProgress?.invoke((start.toFloat() / totalFrames.toFloat()).coerceIn(0f, 1f))
            }

            if (voicedFrames == 0) {
                Log.w(TAG, "SwiftF0 done: 0/$totalFrames voiced frames (inputPeak=${"%.4f".format(inputPeak)})")
            } else {
                Log.i(TAG, "SwiftF0 done: voiced=$voicedFrames/$totalFrames, hzRange=${"%.1f".format(minHz)}..${"%.1f".format(maxHz)}Hz")
            }

            SwiftF0Output(
                f0Midi = f0Midi,
                confidence = confOut,
                frameDurSec = SWIFTF0_HOP.toDouble() / SWIFTF0_SR.toDouble()
            )
        } catch (t: Throwable) {
            Log.e(TAG, "SwiftF0 ONNX inference failed: ${t.message}", t)
            null
        } finally {
            runCatching { session?.close() }
        }
    }

    // =========================================================================
    // Real ONNX Inference 1b — CREPE-Tiny (1.87MB MIT CNN 10ms F0)
    // =========================================================================

    suspend fun runCrepeTiny(
        mono16k: FloatArray,
        fminHz: Float = 50f,
        fmaxHz: Float = 1200f,
        onProgress: ((Float) -> Unit)? = null
    ): SwiftF0Output? = withContext(Dispatchers.Default) {
        if (mono16k.size < CREPE_HOP * 2) {
            Log.w(TAG, "CREPE-Tiny skipped: audio too short (${mono16k.size} samples)")
            return@withContext null
        }
        val onnxFile = findOnnxFile(modelDirFor(RecognitionModelCatalog.CREPE_TINY_ID))
        if (onnxFile == null) {
            Log.w(TAG, "CREPE-Tiny skipped: model file not installed")
            return@withContext null
        }

        val inputPeak = computePeakAmplitude(mono16k)
        Log.i(TAG, "CREPE-Tiny start: samples=${mono16k.size} (${"%.2f".format(mono16k.size / CREPE_SR.toDouble())}s), peak=${"%.4f".format(inputPeak)}")

        val env = OrtEnvironment.getEnvironment()
        var session: OrtSession? = null
        try {
            session = createSessionOptions().use { opts ->
                env.createSession(onnxFile.absolutePath, opts)
            }
            val inputInfo = session.inputInfo
            val outputInfo = session.outputInfo
            Log.i(TAG, "CREPE-Tiny ONNX IO: inputs=${describeNodeMap(inputInfo)}, outputs=${describeNodeMap(outputInfo)}")

            val inName = inputInfo.keys.firstOrNull { it.equals("frames", ignoreCase = true) }
                ?: inputInfo.keys.first()
            val halfWin = CREPE_WIN / 2 // 512
            val padded = FloatArray(mono16k.size + CREPE_WIN)
            System.arraycopy(mono16k, 0, padded, halfWin, mono16k.size)

            val totalFrames = max(1, 1 + mono16k.size / CREPE_HOP)
            val f0Midi = DoubleArray(totalFrames) { -1.0 }
            val confOut = FloatArray(totalFrames) { 0f }
            val centsTable = DoubleArray(CREPE_BINS) { i -> CREPE_CENTS_BASE + CREPE_CENTS_STEP * i }
            val invLn2 = 1.0 / ln(2.0)

            var voicedFrames = 0
            var minHz = Double.POSITIVE_INFINITY
            var maxHz = Double.NEGATIVE_INFINITY
            var loggedFirstBatch = false

            var cursor = 0
            while (cursor < totalFrames) {
                val batch = min(CREPE_BATCH, totalFrames - cursor)
                val batchBuf = FloatArray(batch * CREPE_WIN)
                val framePeaks = FloatArray(batch)

                for (b in 0 until batch) {
                    val fIdx = cursor + b
                    val srcOff = fIdx * CREPE_HOP
                    val dstOff = b * CREPE_WIN
                    var sum = 0.0
                    var peak = 0f
                    for (i in 0 until CREPE_WIN) {
                        val s = padded[srcOff + i]
                        sum += s.toDouble()
                        val a = abs(s)
                        if (a > peak) peak = a
                    }
                    framePeaks[b] = peak
                    val mean = sum / CREPE_WIN.toDouble()
                    var varSum = 0.0
                    for (i in 0 until CREPE_WIN) {
                        val d = padded[srcOff + i].toDouble() - mean
                        varSum += d * d
                    }
                    val std = max(sqrt(varSum / CREPE_WIN.toDouble()).toFloat(), 1e-8f)
                    val invStd = 1.0f / std
                    val meanF = mean.toFloat()
                    for (i in 0 until CREPE_WIN) {
                        batchBuf[dstOff + i] = (padded[srcOff + i] - meanF) * invStd
                    }
                }

                val tensor = OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(batchBuf),
                    longArrayOf(batch.toLong(), CREPE_WIN.toLong())
                )
                try {
                    session.run(mapOf(inName to tensor)).use { res ->
                        val probTensor = (res.get("probabilities").orElse(null) ?: res[0]) as OnnxTensor
                        val probs = flattenFloatTensor(probTensor)
                        if (!loggedFirstBatch) {
                            loggedFirstBatch = true
                            Log.i(TAG, "CREPE-Tiny batch0: batch=$batch, out=${tensorSummary(probTensor)} (len=${probs.size})")
                        }
                        for (b in 0 until batch) {
                            val base = b * CREPE_BINS
                            if (base + CREPE_BINS > probs.size) break
                            var bestBin = 0
                            var bestVal = probs[base]
                            for (k in 1 until CREPE_BINS) {
                                val v = probs[base + k]
                                if (v > bestVal) {
                                    bestVal = v
                                    bestBin = k
                                }
                            }
                            val globalFrame = cursor + b
                            val conf = bestVal.coerceIn(0f, 1f)
                            if (framePeaks[b] >= SWIFTF0_SILENCE_PEAK && conf >= CREPE_CONF_THRESH) {
                                val lo = max(0, bestBin - 4)
                                val hi = min(CREPE_BINS - 1, bestBin + 4)
                                var num = 0.0
                                var den = 0.0
                                for (k in lo..hi) {
                                    val w = max(0f, probs[base + k]).toDouble()
                                    num += w * centsTable[k]
                                    den += w
                                }
                                val cents = if (den > 1e-9) (num / den) else centsTable[bestBin]
                                val hz = 10.0 * 2.0.pow(cents / 1200.0)
                                if (hz.isFinite() && hz >= fminHz.toDouble() && hz <= fmaxHz.toDouble()) {
                                    f0Midi[globalFrame] = 69.0 + 12.0 * ln(hz / 440.0) * invLn2
                                    confOut[globalFrame] = conf
                                    voicedFrames++
                                    if (hz < minHz) minHz = hz
                                    if (hz > maxHz) maxHz = hz
                                }
                            }
                        }
                    }
                } finally {
                    runCatching { tensor.close() }
                }

                cursor += batch
                onProgress?.invoke((cursor.toFloat() / totalFrames.toFloat()).coerceIn(0f, 1f))
            }

            if (voicedFrames == 0) {
                Log.w(TAG, "CREPE-Tiny done: 0/$totalFrames voiced frames (inputPeak=${"%.4f".format(inputPeak)})")
            } else {
                Log.i(TAG, "CREPE-Tiny done: voiced=$voicedFrames/$totalFrames, hzRange=${"%.1f".format(minHz)}..${"%.1f".format(maxHz)}Hz")
            }

            SwiftF0Output(
                f0Midi = f0Midi,
                confidence = confOut,
                frameDurSec = CREPE_HOP.toDouble() / CREPE_SR.toDouble()
            )
        } catch (t: Throwable) {
            Log.e(TAG, "CREPE-Tiny ONNX inference failed: ${t.message}", t)
            null
        } finally {
            runCatching { session?.close() }
        }
    }

    // =========================================================================
    // Real ONNX Inference 1c — PESTO (8.37MB LGPL-3.0 Self-Supervised F0)
    // =========================================================================

    suspend fun runPesto(
        mono16k: FloatArray,
        fminHz: Float = 50f,
        fmaxHz: Float = 1200f,
        onProgress: ((Float) -> Unit)? = null
    ): SwiftF0Output? = withContext(Dispatchers.Default) {
        if (mono16k.size < NEURAL_F0_HOP * 4) {
            Log.w(TAG, "PESTO skipped: audio too short (${mono16k.size} samples)")
            return@withContext null
        }
        val onnxFile = findOnnxFile(modelDirFor(RecognitionModelCatalog.PESTO_ID))
        if (onnxFile == null) {
            Log.w(TAG, "PESTO skipped: model file not installed")
            return@withContext null
        }

        val inputPeak = computePeakAmplitude(mono16k)
        Log.i(TAG, "PESTO start: samples=${mono16k.size} (${"%.2f".format(mono16k.size / NEURAL_F0_SR.toDouble())}s), peak=${"%.4f".format(inputPeak)}")

        val env = OrtEnvironment.getEnvironment()
        var session: OrtSession? = null
        try {
            session = createSessionOptions().use { opts ->
                env.createSession(onnxFile.absolutePath, opts)
            }
            val inputInfo = session.inputInfo
            val outputInfo = session.outputInfo
            Log.i(TAG, "PESTO ONNX IO: inputs=${describeNodeMap(inputInfo)}, outputs=${describeNodeMap(outputInfo)}")

            val inName = inputInfo.keys.firstOrNull { it.equals("audio", ignoreCase = true) }
                ?: inputInfo.keys.first()
            val inRank = (inputInfo[inName]?.info as? TensorInfo)?.shape?.size ?: 2

            val totalFrames = max(1, mono16k.size / NEURAL_F0_HOP)
            val f0Midi = DoubleArray(totalFrames) { -1.0 }
            val confOut = FloatArray(totalFrames) { 0f }
            val invLn2 = 1.0 / ln(2.0)

            var voicedFrames = 0
            var minHz = Double.POSITIVE_INFINITY
            var maxHz = Double.NEGATIVE_INFINITY
            var loggedFirstWin = false

            var start = 0
            while (start < totalFrames) {
                val end = min(start + NEURAL_F0_CHUNK_FRAMES, totalFrames)
                val left = max(0, start - NEURAL_F0_OVERLAP_FRAMES)
                val winStart = left * NEURAL_F0_HOP
                val winEnd = if (end < totalFrames) {
                    min(mono16k.size, (end + NEURAL_F0_OVERLAP_FRAMES) * NEURAL_F0_HOP)
                } else {
                    mono16k.size
                }
                val winLen = max(NEURAL_F0_HOP * 2, winEnd - winStart)
                val winBuf = FloatArray(winLen)
                System.arraycopy(mono16k, winStart, winBuf, 0, min(winLen, mono16k.size - winStart))

                val shape = when (inRank) {
                    1 -> longArrayOf(winLen.toLong())
                    3 -> longArrayOf(1L, winLen.toLong(), 1L)
                    else -> longArrayOf(1L, winLen.toLong())
                }
                val inTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(winBuf), shape)
                try {
                    session.run(mapOf(inName to inTensor)).use { res ->
                        val pitchTensor = (res.get("pitch_hz").orElse(null)
                            ?: res.get("pitch").orElse(null)
                            ?: res.get("f0").orElse(null)
                            ?: res[0]) as OnnxTensor
                        val confTensor = (res.get("confidence").orElse(null)
                            ?: res.get("voicing").orElse(null)
                            ?: if (res.size() > 1) res[1] else null) as? OnnxTensor

                        val pitchVals = flattenDoubleTensor(pitchTensor)
                        val confVals = if (confTensor != null) flattenFloatTensor(confTensor) else FloatArray(pitchVals.size) { 1f }
                        val outT = min(pitchVals.size, confVals.size)

                        if (!loggedFirstWin) {
                            loggedFirstWin = true
                            Log.i(
                                TAG,
                                "PESTO win0: winLen=$winLen, pitch=${tensorSummary(pitchTensor)} (len=${pitchVals.size}), conf=${confTensor?.let { tensorSummary(it) } ?: "none"}"
                            )
                        }

                        val expectedWinFrames = max(1, winLen / NEURAL_F0_HOP)
                        val sliceStart = if (expectedWinFrames > 0) {
                            ((start - left).toDouble() * outT.toDouble() / expectedWinFrames.toDouble()).roundToInt()
                                .coerceIn(0, max(0, outT - 1))
                        } else 0
                        val sliceCount = end - start
                        val copyFrames = min(sliceCount, max(0, outT - sliceStart))
                        for (k in 0 until copyFrames) {
                            val globalFrame = start + k
                            val hopStart = globalFrame * NEURAL_F0_HOP
                            val hopEnd = min(mono16k.size, hopStart + NEURAL_F0_HOP)
                            var hopPeak = 0f
                            for (s in hopStart until hopEnd) {
                                val a = abs(mono16k[s])
                                if (a > hopPeak) hopPeak = a
                            }
                            val hz = pitchVals[sliceStart + k]
                            val c = confVals[sliceStart + k].coerceIn(0f, 1f)
                            if (hopPeak >= SWIFTF0_SILENCE_PEAK &&
                                c >= PESTO_CONF_THRESH &&
                                hz.isFinite() && hz >= fminHz.toDouble() && hz <= fmaxHz.toDouble()
                            ) {
                                f0Midi[globalFrame] = 69.0 + 12.0 * ln(hz / 440.0) * invLn2
                                confOut[globalFrame] = c
                                voicedFrames++
                                if (hz < minHz) minHz = hz
                                if (hz > maxHz) maxHz = hz
                            }
                        }
                    }
                } finally {
                    runCatching { inTensor.close() }
                }

                start = end
                onProgress?.invoke((start.toFloat() / totalFrames.toFloat()).coerceIn(0f, 1f))
            }

            if (voicedFrames == 0) {
                Log.w(TAG, "PESTO done: 0/$totalFrames voiced frames (inputPeak=${"%.4f".format(inputPeak)})")
            } else {
                Log.i(TAG, "PESTO done: voiced=$voicedFrames/$totalFrames, hzRange=${"%.1f".format(minHz)}..${"%.1f".format(maxHz)}Hz")
            }

            SwiftF0Output(
                f0Midi = f0Midi,
                confidence = confOut,
                frameDurSec = NEURAL_F0_HOP.toDouble() / NEURAL_F0_SR.toDouble()
            )
        } catch (t: Throwable) {
            Log.e(TAG, "PESTO ONNX inference failed: ${t.message}", t)
            null
        } finally {
            runCatching { session?.close() }
        }
    }

    // =========================================================================
    // Real ONNX Inference 1d — FCPE (45.6MB MIT Context-Aware Singing F0)
    // =========================================================================

    suspend fun runFcpe(
        mono16k: FloatArray,
        fminHz: Float = 50f,
        fmaxHz: Float = 1200f,
        onProgress: ((Float) -> Unit)? = null
    ): SwiftF0Output? = withContext(Dispatchers.Default) {
        if (mono16k.size < NEURAL_F0_HOP * 4) {
            Log.w(TAG, "FCPE skipped: audio too short (${mono16k.size} samples)")
            return@withContext null
        }
        val onnxFile = findOnnxFile(modelDirFor(RecognitionModelCatalog.FCPE_ID))
        if (onnxFile == null) {
            Log.w(TAG, "FCPE skipped: model file not installed")
            return@withContext null
        }

        val inputPeak = computePeakAmplitude(mono16k)
        Log.i(TAG, "FCPE start: samples=${mono16k.size} (${"%.2f".format(mono16k.size / NEURAL_F0_SR.toDouble())}s), peak=${"%.4f".format(inputPeak)}")

        val env = OrtEnvironment.getEnvironment()
        var session: OrtSession? = null
        try {
            session = createSessionOptions().use { opts ->
                env.createSession(onnxFile.absolutePath, opts)
            }
            val inputInfo = session.inputInfo
            val outputInfo = session.outputInfo
            Log.i(TAG, "FCPE ONNX IO: inputs=${describeNodeMap(inputInfo)}, outputs=${describeNodeMap(outputInfo)}")

            val inName = inputInfo.keys.firstOrNull { it.equals("audio", ignoreCase = true) }
                ?: inputInfo.keys.first()
            val inRank = (inputInfo[inName]?.info as? TensorInfo)?.shape?.size ?: 2

            val invLn2 = 1.0 / ln(2.0)
            val cMin = 1200.0 * ln(32.7 / 10.0) * invLn2
            val cMax = 1200.0 * ln(1975.5 / 10.0) * invLn2
            val cStep = (cMax - cMin) / (FCPE_BINS - 1).toDouble()
            val fcpeCents = DoubleArray(FCPE_BINS) { i -> cMin + i * cStep }

            val totalFrames = max(1, mono16k.size / NEURAL_F0_HOP)
            val f0Midi = DoubleArray(totalFrames) { -1.0 }
            val confOut = FloatArray(totalFrames) { 0f }

            var voicedFrames = 0
            var minHz = Double.POSITIVE_INFINITY
            var maxHz = Double.NEGATIVE_INFINITY
            var loggedFirstWin = false

            var start = 0
            while (start < totalFrames) {
                val end = min(start + NEURAL_F0_CHUNK_FRAMES, totalFrames)
                val left = max(0, start - NEURAL_F0_OVERLAP_FRAMES)
                val winStart = left * NEURAL_F0_HOP
                val winEnd = if (end < totalFrames) {
                    min(mono16k.size, (end + NEURAL_F0_OVERLAP_FRAMES) * NEURAL_F0_HOP)
                } else {
                    mono16k.size
                }
                val winLen = max(NEURAL_F0_HOP * 4, winEnd - winStart)
                val winBuf = FloatArray(winLen)
                System.arraycopy(mono16k, winStart, winBuf, 0, min(winLen, mono16k.size - winStart))

                val shape = when (inRank) {
                    1 -> longArrayOf(winLen.toLong())
                    3 -> longArrayOf(1L, winLen.toLong(), 1L)
                    else -> longArrayOf(1L, winLen.toLong())
                }
                val inTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(winBuf), shape)
                try {
                    session.run(mapOf(inName to inTensor)).use { res ->
                        val salTensor = (res.get("salience").orElse(null) ?: res[0]) as OnnxTensor
                        val salShape = (salTensor.info as? TensorInfo)?.shape
                        val salFlat = flattenFloatTensor(salTensor)
                        val bins = if (salShape != null && salShape.isNotEmpty() && salShape.last() > 0L) {
                            salShape.last().toInt()
                        } else {
                            FCPE_BINS
                        }
                        val outT = if (bins > 0) salFlat.size / bins else 0

                        if (!loggedFirstWin) {
                            loggedFirstWin = true
                            Log.i(TAG, "FCPE win0: winLen=$winLen, out=${tensorSummary(salTensor)} (outT=$outT, bins=$bins)")
                        }

                        if (outT > 0 && bins == FCPE_BINS) {
                            val expectedWinFrames = max(1, winLen / NEURAL_F0_HOP)
                            val sliceStart = ((start - left).toDouble() * outT.toDouble() / expectedWinFrames.toDouble())
                                .roundToInt().coerceIn(0, max(0, outT - 1))
                            val sliceCount = end - start
                            val copyFrames = min(sliceCount, max(0, outT - sliceStart))
                            for (k in 0 until copyFrames) {
                                val globalFrame = start + k
                                val hopStart = globalFrame * NEURAL_F0_HOP
                                val hopEnd = min(mono16k.size, hopStart + NEURAL_F0_HOP)
                                var hopPeak = 0f
                                for (s in hopStart until hopEnd) {
                                    val a = abs(mono16k[s])
                                    if (a > hopPeak) hopPeak = a
                                }
                                if (hopPeak < SWIFTF0_SILENCE_PEAK) continue

                                val base = (sliceStart + k) * FCPE_BINS
                                var bestBin = 0
                                var bestVal = salFlat[base]
                                for (b in 1 until FCPE_BINS) {
                                    val v = salFlat[base + b]
                                    if (v > bestVal) {
                                        bestVal = v
                                        bestBin = b
                                    }
                                }
                                val conf = bestVal.coerceIn(0f, 1f)
                                if (conf >= FCPE_CONF_THRESH) {
                                    val lo = max(0, bestBin - 4)
                                    val hi = min(FCPE_BINS - 1, bestBin + 4)
                                    var num = 0.0
                                    var den = 0.0
                                    for (b in lo..hi) {
                                        val w = max(0f, salFlat[base + b]).toDouble()
                                        num += w * fcpeCents[b]
                                        den += w
                                    }
                                    val cents = if (den > 1e-9) (num / den) else fcpeCents[bestBin]
                                    val hz = 10.0 * 2.0.pow(cents / 1200.0)
                                    if (hz.isFinite() && hz >= fminHz.toDouble() && hz <= fmaxHz.toDouble()) {
                                        f0Midi[globalFrame] = 69.0 + 12.0 * ln(hz / 440.0) * invLn2
                                        confOut[globalFrame] = conf
                                        voicedFrames++
                                        if (hz < minHz) minHz = hz
                                        if (hz > maxHz) maxHz = hz
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    runCatching { inTensor.close() }
                }

                start = end
                onProgress?.invoke((start.toFloat() / totalFrames.toFloat()).coerceIn(0f, 1f))
            }

            if (voicedFrames == 0) {
                Log.w(TAG, "FCPE done: 0/$totalFrames voiced frames (inputPeak=${"%.4f".format(inputPeak)})")
            } else {
                Log.i(TAG, "FCPE done: voiced=$voicedFrames/$totalFrames, hzRange=${"%.1f".format(minHz)}..${"%.1f".format(maxHz)}Hz")
            }

            SwiftF0Output(
                f0Midi = f0Midi,
                confidence = confOut,
                frameDurSec = NEURAL_F0_HOP.toDouble() / NEURAL_F0_SR.toDouble()
            )
        } catch (t: Throwable) {
            Log.e(TAG, "FCPE ONNX inference failed: ${t.message}", t)
            null
        } finally {
            runCatching { session?.close() }
        }
    }

    // =========================================================================
    // Real ONNX Inference 2 — Spotify Basic Pitch (225KB Apache-2.0 Polyphonic)
    // =========================================================================

    suspend fun runBasicPitch(
        mono22k: FloatArray,
        bpm: Double,
        maxClipBeats: Double,
        onProgress: ((Float) -> Unit)? = null
    ): List<MidiNoteModel> = withContext(Dispatchers.Default) {
        if (mono22k.size < BP_FFT_HOP * 4) {
            Log.w(TAG, "BasicPitch skipped: audio too short (${mono22k.size} samples)")
            return@withContext emptyList()
        }
        val onnxFile = findOnnxFile(modelDirFor(RecognitionModelCatalog.BASIC_PITCH_ID))
        if (onnxFile == null) {
            Log.w(TAG, "BasicPitch skipped: model file not installed")
            return@withContext emptyList()
        }

        val inputPeak = computePeakAmplitude(mono22k)
        Log.i(TAG, "BasicPitch start: samples=${mono22k.size} (${"%.2f".format(mono22k.size / BP_SR.toDouble())}s), peak=${"%.4f".format(inputPeak)}, bpm=$bpm")

        val env = OrtEnvironment.getEnvironment()
        var session: OrtSession? = null
        try {
            session = createSessionOptions().use { opts ->
                env.createSession(onnxFile.absolutePath, opts)
            }
            Log.i(TAG, "BasicPitch ONNX IO: inputs=${describeNodeMap(session.inputInfo)}, outputs=${describeNodeMap(session.outputInfo)}")
            val inputName = if ("serving_default_input_2:0" in session.inputNames) {
                "serving_default_input_2:0"
            } else {
                session.inputNames.first()
            }

            val halfOverlapSamples = BP_OVERLAP_LEN / 2 // 3840
            val paddedLen = halfOverlapSamples + mono22k.size
            val numWindows = max(1, ceil(paddedLen.toDouble() / BP_HOP_SAMPLES.toDouble()).toInt())
            val noteFrames = ArrayList<FloatArray>(numWindows * 144)
            val onsetFrames = ArrayList<FloatArray>(numWindows * 144)
            var unwrappedPerWin = 142
            var loggedFirstWin = false

            val winBuf = FloatArray(BP_AUDIO_N_SAMPLES)
            for (w in 0 until numWindows) {
                winBuf.fill(0f)
                val paddedStart = w * BP_HOP_SAMPLES
                // padded[p] = 0 for p < halfOverlapSamples, mono22k[p - halfOverlapSamples] otherwise
                val srcStart = max(0, paddedStart - halfOverlapSamples)
                val dstStart = max(0, halfOverlapSamples - paddedStart)
                val maxCopy = min(BP_AUDIO_N_SAMPLES - dstStart, mono22k.size - srcStart)
                if (maxCopy > 0) {
                    System.arraycopy(mono22k, srcStart, winBuf, dstStart, maxCopy)
                }

                val inputTensor = OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(winBuf),
                    longArrayOf(1L, BP_AUDIO_N_SAMPLES.toLong(), 1L)
                )
                try {
                    session.run(mapOf(inputName to inputTensor)).use { res ->
                        val noteTensor = resolveBasicPitchTensor(res, "StatefulPartitionedCall:1", fallbackIdx = 1)
                        val onsetTensor = resolveBasicPitchTensor(res, "StatefulPartitionedCall:2", fallbackIdx = 2)
                        val noteFlat = flattenFloatTensor(noteTensor)
                        val onsetFlat = flattenFloatTensor(onsetTensor)
                        if (!loggedFirstWin) {
                            loggedFirstWin = true
                            Log.i(TAG, "BasicPitch win0: note=${tensorSummary(noteTensor)} (len=${noteFlat.size}), onset=${tensorSummary(onsetTensor)} (len=${onsetFlat.size})")
                        }
                        val noteShape = (noteTensor.info as? TensorInfo)?.shape
                        val tWin = if (noteShape != null && noteShape.size >= 3) {
                            noteShape[1].toInt()
                        } else {
                            noteFlat.size / BP_NUM_PITCHES
                        }
                        val trimStart = min(BP_TRIM_HALF, max(0, (tWin - 1) / 2))
                        val trimEnd = max(trimStart + 1, tWin - trimStart)
                        if (w == 0) {
                            unwrappedPerWin = max(1, trimEnd - trimStart)
                        }
                        for (t in trimStart until trimEnd) {
                            val base = t * BP_NUM_PITCHES
                            if (base + BP_NUM_PITCHES > noteFlat.size || base + BP_NUM_PITCHES > onsetFlat.size) break
                            val nRow = FloatArray(BP_NUM_PITCHES)
                            val oRow = FloatArray(BP_NUM_PITCHES)
                            System.arraycopy(noteFlat, base, nRow, 0, BP_NUM_PITCHES)
                            System.arraycopy(onsetFlat, base, oRow, 0, BP_NUM_PITCHES)
                            noteFrames.add(nRow)
                            onsetFrames.add(oRow)
                        }
                    }
                } finally {
                    runCatching { inputTensor.close() }
                }
                onProgress?.invoke(((w + 1).toFloat() / numWindows.toFloat() * 0.90f).coerceIn(0f, 0.90f))
            }

            if (noteFrames.isEmpty()) {
                Log.w(TAG, "BasicPitch done: 0 note frames produced")
                return@withContext emptyList()
            }
            val frameDurSec = BP_HOP_SAMPLES.toDouble() / (BP_SR.toDouble() * unwrappedPerWin.toDouble())
            val origDurSec = mono22k.size.toDouble() / BP_SR.toDouble()
            val validFrames = min(noteFrames.size, max(1, ceil(origDurSec / frameDurSec).toInt()))

            val decoded = decodeBasicPitchNotes(
                noteFrames = noteFrames,
                onsetFrames = onsetFrames,
                totalFrames = validFrames,
                frameDurSec = frameDurSec,
                bpm = bpm.coerceIn(40.0, 240.0),
                maxClipBeats = maxClipBeats.coerceAtLeast(0.25)
            )
            if (decoded.isEmpty()) {
                Log.w(TAG, "BasicPitch done: 0 notes decoded across $validFrames frames (inputPeak=${"%.4f".format(inputPeak)})")
            } else {
                Log.i(TAG, "BasicPitch done: ${decoded.size} notes decoded across $validFrames frames")
            }
            onProgress?.invoke(1.0f)
            decoded
        } catch (t: Throwable) {
            Log.e(TAG, "Basic Pitch ONNX inference failed: ${t.message}", t)
            emptyList()
        } finally {
            runCatching { session?.close() }
        }
    }

    private fun resolveBasicPitchTensor(
        res: OrtSession.Result,
        preferredName: String,
        fallbackIdx: Int
    ): OnnxTensor {
        res.get(preferredName).orElse(null)?.let { if (it is OnnxTensor) return it }
        if (fallbackIdx < res.size()) {
            val v = res[fallbackIdx]
            if (v is OnnxTensor) return v
        }
        return res[0] as OnnxTensor
    }

    private fun decodeBasicPitchNotes(
        noteFrames: List<FloatArray>,
        onsetFrames: List<FloatArray>,
        totalFrames: Int,
        frameDurSec: Double,
        bpm: Double,
        maxClipBeats: Double
    ): List<MidiNoteModel> {
        val onsetThresh = 0.50f
        val frameThresh = 0.30f
        val dipTolerance = 2
        val minNoteFrames = max(2, ceil(0.110 / frameDurSec).toInt())
        val beatsPerSec = bpm / 60.0

        data class RawPolyNote(
            val pitch: Int,
            var startFrame: Int,
            var endFrame: Int,
            var peakPost: Float,
            val onsetTriggered: Boolean
        )

        val allRaw = ArrayList<RawPolyNote>()
        for (b in 0 until BP_NUM_PITCHES) {
            val midiPitch = BP_MIDI_OFFSET + b
            val binNotes = ArrayList<RawPolyNote>()

            // Detect local onset peaks in this pitch bin
            val onsetPeaks = ArrayList<Int>()
            for (t in 0 until totalFrames) {
                val cur = onsetFrames[t][b]
                if (cur < onsetThresh) continue
                val prev = if (t > 0) onsetFrames[t - 1][b] else 0f
                val next = if (t + 1 < totalFrames) onsetFrames[t + 1][b] else 0f
                if (cur >= prev && cur > next) {
                    if (onsetPeaks.isEmpty() || t - onsetPeaks.last() >= 2) {
                        onsetPeaks.add(t)
                    }
                }
            }

            // Trace each onset forward while note posterior >= frameThresh (tolerating 2-frame dips)
            val covered = BooleanArray(totalFrames)
            for (pIdx in onsetPeaks.indices) {
                val t0 = onsetPeaks[pIdx]
                val nextOnset = if (pIdx + 1 < onsetPeaks.size) onsetPeaks[pIdx + 1] else totalFrames
                var lastActive = t0
                var dipCount = 0
                var peak = max(noteFrames[t0][b], onsetFrames[t0][b])

                var t = t0
                while (t < nextOnset && t < totalFrames) {
                    val nv = noteFrames[t][b]
                    if (nv >= frameThresh || t == t0) {
                        dipCount = 0
                        lastActive = t
                        if (nv > peak) peak = nv
                    } else {
                        dipCount++
                        if (dipCount > dipTolerance) break
                    }
                    t++
                }
                val endF = min(totalFrames, lastActive + 1)
                if (endF > t0) {
                    binNotes.add(RawPolyNote(midiPitch, t0, endF, peak, onsetTriggered = true))
                    for (k in t0 until endF) covered[k] = true
                }
            }

            // Catch strong sustained notes lacking a sharp onset transient (e.g. soft strings/pads)
            var t = 0
            while (t < totalFrames) {
                if (!covered[t] && noteFrames[t][b] >= 0.52f) {
                    val s = t
                    var lastActive = t
                    var dipCount = 0
                    var peak = noteFrames[t][b]
                    while (t < totalFrames && !covered[t]) {
                        val nv = noteFrames[t][b]
                        if (nv >= frameThresh) {
                            dipCount = 0
                            lastActive = t
                            if (nv > peak) peak = nv
                        } else {
                            dipCount++
                            if (dipCount > dipTolerance) break
                        }
                        t++
                    }
                    val endF = min(totalFrames, lastActive + 1)
                    if (endF - s >= minNoteFrames) {
                        binNotes.add(RawPolyNote(midiPitch, s, endF, peak, onsetTriggered = false))
                    }
                } else {
                    t++
                }
            }

            if (binNotes.isEmpty()) continue
            binNotes.sortBy { it.startFrame }

            // Merge tiny gaps (<= 2 frames) between same-pitch non-rearticulated notes
            val merged = ArrayList<RawPolyNote>(binNotes.size)
            for (n in binNotes) {
                if (merged.isNotEmpty()) {
                    val prev = merged.last()
                    val gap = n.startFrame - prev.endFrame
                    if (gap in 0..2 && !n.onsetTriggered) {
                        prev.endFrame = max(prev.endFrame, n.endFrame)
                        prev.peakPost = max(prev.peakPost, n.peakPost)
                        continue
                    }
                    if (n.startFrame < prev.endFrame) {
                        prev.endFrame = max(prev.startFrame + 1, n.startFrame)
                    }
                }
                merged.add(n)
            }

            for (n in merged) {
                if (n.endFrame - n.startFrame >= minNoteFrames) {
                    allRaw.add(n)
                }
            }
        }

        fun snapLightBeat(b: Double): Double {
            val q16 = round(b * 4.0) / 4.0
            if (abs(b - q16) <= 0.065) return max(0.0, q16)
            return max(0.0, round(b * 8.0) / 8.0)
        }

        val notes = ArrayList<MidiNoteModel>(allRaw.size)
        for (rn in allRaw) {
            val rawStartBeat = rn.startFrame * frameDurSec * beatsPerSec
            val rawEndBeat = rn.endFrame * frameDurSec * beatsPerSec
            if (rawStartBeat >= maxClipBeats) continue
            val qStart = snapLightBeat(rawStartBeat).coerceIn(0.0, max(0.0, maxClipBeats - 0.125))
            val qEnd = max(qStart + 0.125, snapLightBeat(rawEndBeat)).coerceAtMost(maxClipBeats)
            val qDur = (qEnd - qStart).coerceAtLeast(0.125)
            val velocity = (0.35f + 0.65f * rn.peakPost.coerceIn(0f, 1f)).coerceIn(0.25f, 1.0f)
            notes.add(
                MidiNoteModel(
                    pitch = rn.pitch.coerceIn(21, 108),
                    startBeat = qStart,
                    durationBeats = qDur,
                    velocity = velocity
                )
            )
        }
        notes.sortWith(compareBy<MidiNoteModel> { it.startBeat }.thenBy { it.pitch })
        return notes
    }

    // =========================================================================
    // Real ONNX Inference 3 — SenseVoice-Small INT8 (Offline Singing Lyrics)
    // =========================================================================

    private data class TimedLyricUnit(
        val timeSec: Double,
        val text: String
    )

    suspend fun transcribeLyricsLocal(
        mono16k: FloatArray,
        notes: List<MidiNoteModel>,
        bpm: Double,
        languageHint: String = "auto",
        onProgress: ((Float) -> Unit)? = null
    ): List<MidiNoteModel> = withContext(Dispatchers.Default) {
        if (mono16k.size < SV_FRAME_LEN || notes.isEmpty()) return@withContext notes
        val dir = modelDirFor(RecognitionModelCatalog.SENSEVOICE_SMALL_INT8_ID)
        val onnxFile = findOnnxFile(dir, preferInt8 = true) ?: return@withContext notes
        val tokensFile = findTokensFile(dir) ?: return@withContext notes
        val idToToken = loadSenseVoiceTokens(tokensFile)
        if (idToToken.isEmpty()) return@withContext notes

        val safeBpm = bpm.coerceIn(40.0, 240.0)
        val secPerBeat = 60.0 / safeBpm
        val sortedIdx = notes.indices.sortedBy { notes[it].startBeat }
        val sortedNotes = sortedIdx.map { notes[it] }

        // Partition audio into <= 22s phrase windows aligned to note groups
        val windows = buildPhraseWindows(sortedNotes, secPerBeat, mono16k.size.toDouble() / SV_SR.toDouble())
        if (windows.isEmpty()) return@withContext notes

        val env = OrtEnvironment.getEnvironment()
        var session: OrtSession? = null
        val allUnits = ArrayList<TimedLyricUnit>()
        try {
            session = createSessionOptions().use { opts ->
                env.createSession(onnxFile.absolutePath, opts)
            }
            val meta = session.metadata.customMetadata
            val lfrM = meta["lfr_window_size"]?.toIntOrNull()?.coerceIn(1, 15) ?: 7
            val lfrN = meta["lfr_window_shift"]?.toIntOrNull()?.coerceIn(1, 15) ?: 6
            val negMean = parseFloatCsv(meta["neg_mean"])
            val invStddev = parseFloatCsv(meta["inv_stddev"])
            val langId = resolveSenseVoiceLangId(meta, languageHint)
            val textNormId = meta["without_itn"]?.toIntOrNull() ?: 15

            val melFilters = buildKaldiMelFilterbank(SV_SR, SV_FFT_SIZE, SV_NUM_MELS, SV_LOW_FREQ, SV_HIGH_FREQ)
            val hammingWin = FloatArray(SV_FRAME_LEN) { n ->
                (0.54 - 0.46 * cos(2.0 * PI * n / (SV_FRAME_LEN - 1))).toFloat()
            }

            val inputInfo = session.inputInfo
            val xName = inputInfo.keys.firstOrNull { it == "x" } ?: inputInfo.keys.first()
            val xLenName = inputInfo.keys.firstOrNull { it == "x_length" }
            val langName = inputInfo.keys.firstOrNull { it == "language" }
            val normName = inputInfo.keys.firstOrNull { it == "text_norm" }

            for ((wIdx, win) in windows.withIndex()) {
                val startSample = (win.first * SV_SR).roundToInt().coerceIn(0, mono16k.size - 1)
                val endSample = (win.second * SV_SR).roundToInt().coerceIn(startSample + 1, mono16k.size)
                if (endSample - startSample < SV_FRAME_LEN) continue

                val fbank = computeKaldiFbank(mono16k, startSample, endSample, melFilters, hammingWin)
                if (fbank.isEmpty()) continue
                val lfr = applyLfrAndCmvn(fbank, lfrM, lfrN, negMean, invStddev)
                val tLfr = lfr.size
                val featDim = SV_NUM_MELS * lfrM
                val flatX = FloatArray(tLfr * featDim)
                for (t in 0 until tLfr) {
                    System.arraycopy(lfr[t], 0, flatX, t * featDim, featDim)
                }

                val tensors = LinkedHashMap<String, OnnxTensor>(4)
                try {
                    tensors[xName] = OnnxTensor.createTensor(
                        env,
                        FloatBuffer.wrap(flatX),
                        longArrayOf(1L, tLfr.toLong(), featDim.toLong())
                    )
                    if (xLenName != null) {
                        tensors[xLenName] = createIntLike1DTensor(env, inputInfo[xLenName]?.info as? TensorInfo, tLfr)
                    }
                    if (langName != null) {
                        tensors[langName] = createIntLike1DTensor(env, inputInfo[langName]?.info as? TensorInfo, langId)
                    }
                    if (normName != null) {
                        tensors[normName] = createIntLike1DTensor(env, inputInfo[normName]?.info as? TensorInfo, textNormId)
                    }

                    session.run(tensors).use { res ->
                        val logitsTensor = (res.get("logits").orElse(null) ?: res[0]) as OnnxTensor
                        val shape = (logitsTensor.info as? TensorInfo)?.shape
                        val flatLogits = flattenFloatTensor(logitsTensor)
                        val tOut: Int
                        val vocabSize: Int
                        if (shape != null && shape.size >= 3) {
                            tOut = shape[1].toInt()
                            vocabSize = shape[2].toInt()
                        } else {
                            vocabSize = (idToToken.keys.maxOrNull() ?: 0) + 1
                            tOut = if (vocabSize > 0) flatLogits.size / vocabSize else 0
                        }
                        if (tOut > 0 && vocabSize > 0) {
                            val promptOffset = (tOut - tLfr).coerceAtLeast(0)
                            val winUnits = decodeSenseVoiceCtcTokens(
                                flatLogits = flatLogits,
                                tOut = tOut,
                                vocabSize = vocabSize,
                                promptOffset = promptOffset,
                                lfrShift = lfrN,
                                windowStartSec = startSample.toDouble() / SV_SR.toDouble(),
                                idToToken = idToToken
                            )
                            allUnits.addAll(winUnits)
                        }
                    }
                } finally {
                    tensors.values.forEach { runCatching { it.close() } }
                }

                onProgress?.invoke(((wIdx + 1).toFloat() / windows.size.toFloat() * 0.92f).coerceIn(0f, 0.92f))
            }
        } catch (t: Throwable) {
            Log.e(TAG, "SenseVoice ONNX lyrics inference failed: ${t.message}", t)
            return@withContext notes
        } finally {
            runCatching { session?.close() }
        }

        if (allUnits.isEmpty()) {
            onProgress?.invoke(1.0f)
            return@withContext notes
        }

        val alignedSorted = alignUnitsToNotes(sortedNotes, allUnits, secPerBeat)
        val out = notes.toMutableList()
        for (k in sortedIdx.indices) {
            out[sortedIdx[k]] = alignedSorted[k]
        }
        onProgress?.invoke(1.0f)
        out
    }

    private fun buildPhraseWindows(
        sortedNotes: List<MidiNoteModel>,
        secPerBeat: Double,
        audioDurSec: Double
    ): List<Pair<Double, Double>> {
        val windows = ArrayList<Pair<Double, Double>>()
        var wStart = max(0.0, sortedNotes.first().startBeat * secPerBeat - 0.25)
        var lastEnd = min(audioDurSec, (sortedNotes.first().startBeat + sortedNotes.first().durationBeats) * secPerBeat + 0.25)

        for (i in 1 until sortedNotes.size) {
            val nStart = sortedNotes[i].startBeat * secPerBeat
            val nEnd = (sortedNotes[i].startBeat + sortedNotes[i].durationBeats) * secPerBeat
            val proposedEnd = min(audioDurSec, nEnd + 0.25)
            val gap = nStart - (sortedNotes[i - 1].startBeat + sortedNotes[i - 1].durationBeats) * secPerBeat

            if ((proposedEnd - wStart) > SV_MAX_WINDOW_SEC || (gap >= 1.5 && (lastEnd - wStart) >= 8.0)) {
                windows.add(wStart to min(audioDurSec, max(lastEnd, wStart + 0.5)))
                wStart = max(0.0, nStart - 0.25)
            }
            lastEnd = max(lastEnd, proposedEnd)
        }
        windows.add(wStart to min(audioDurSec, max(lastEnd, wStart + 0.5)))
        return windows
    }

    private fun loadSenseVoiceTokens(tokensFile: File): Map<Int, String> {
        val map = HashMap<Int, String>(26000)
        tokensFile.bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (raw in lines) {
                val line = raw.trimEnd('\r', '\n')
                if (line.isBlank()) continue
                val lastSpace = line.lastIndexOf(' ')
                if (lastSpace > 0) {
                    val maybeId = line.substring(lastSpace + 1).trim().toIntOrNull()
                    if (maybeId != null) {
                        map[maybeId] = line.substring(0, lastSpace)
                        continue
                    }
                }
                val firstSpace = line.indexOf(' ')
                if (firstSpace > 0) {
                    val maybeId = line.substring(0, firstSpace).trim().toIntOrNull()
                    if (maybeId != null) {
                        map[maybeId] = line.substring(firstSpace + 1).trim()
                    }
                }
            }
        }
        return map
    }

    private fun parseFloatCsv(raw: String?): FloatArray {
        if (raw.isNullOrBlank()) return FloatArray(0)
        val parts = raw.split(',', ' ', '\t', '\n').filter { it.isNotBlank() }
        val out = FloatArray(parts.size)
        var count = 0
        for (p in parts) {
            val v = p.toFloatOrNull()
            if (v != null && v.isFinite()) {
                out[count++] = v
            }
        }
        return if (count == out.size) out else out.copyOf(count)
    }

    private fun resolveSenseVoiceLangId(meta: Map<String, String>, hint: String): Int {
        val key = when (hint.trim().lowercase()) {
            "zh", "zh-cn", "zh_cn", "mandarin", "chinese" -> "lang_zh"
            "en", "english" -> "lang_en"
            "ja", "jp", "japanese" -> "lang_ja"
            "ko", "kr", "korean" -> "lang_ko"
            "yue", "cantonese" -> "lang_yue"
            else -> "lang_auto"
        }
        meta[key]?.toIntOrNull()?.let { return it }
        return when (key) {
            "lang_zh" -> 3
            "lang_en" -> 4
            "lang_yue" -> 7
            "lang_ja" -> 11
            "lang_ko" -> 12
            else -> 0
        }
    }

    private fun buildKaldiMelFilterbank(
        sr: Int,
        fftSize: Int,
        numMels: Int,
        lowFreq: Double,
        highFreq: Double
    ): Array<FloatArray> {
        fun hzToMel(hz: Double): Double = 1127.0 * ln(1.0 + hz / 700.0)
        fun melToHz(mel: Double): Double = 700.0 * (exp(mel / 1127.0) - 1.0)

        val numBins = fftSize / 2 + 1
        val lowMel = hzToMel(lowFreq)
        val highMel = hzToMel(highFreq)
        val melStep = (highMel - lowMel) / (numMels + 1).toDouble()
        val binFreqStep = sr.toDouble() / fftSize.toDouble()

        val filters = Array(numMels) { FloatArray(numBins) }
        for (m in 0 until numMels) {
            val leftHz = melToHz(lowMel + m * melStep)
            val centerHz = melToHz(lowMel + (m + 1) * melStep)
            val rightHz = melToHz(lowMel + (m + 2) * melStep)
            for (k in 0 until numBins) {
                val f = k * binFreqStep
                val w = when {
                    f < leftHz || f > rightHz -> 0.0
                    f <= centerHz -> (f - leftHz) / max(1e-9, centerHz - leftHz)
                    else -> (rightHz - f) / max(1e-9, rightHz - centerHz)
                }
                filters[m][k] = w.toFloat()
            }
        }
        return filters
    }

    private fun computeKaldiFbank(
        audio: FloatArray,
        startSample: Int,
        endSample: Int,
        melFilters: Array<FloatArray>,
        hammingWin: FloatArray
    ): Array<FloatArray> {
        val len = endSample - startSample
        if (len < SV_FRAME_LEN) return emptyArray()
        val numFrames = (len - SV_FRAME_LEN) / SV_FRAME_SHIFT + 1
        val out = Array(numFrames) { FloatArray(SV_NUM_MELS) }
        val re = FloatArray(SV_FFT_SIZE)
        val im = FloatArray(SV_FFT_SIZE)
        val power = FloatArray(SV_FFT_SIZE / 2 + 1)

        for (f in 0 until numFrames) {
            val base = startSample + f * SV_FRAME_SHIFT
            var mean = 0.0
            for (n in 0 until SV_FRAME_LEN) {
                mean += audio[base + n] * 32768.0
            }
            mean /= SV_FRAME_LEN.toDouble()

            re.fill(0f)
            im.fill(0f)
            var prev = 0f
            for (n in 0 until SV_FRAME_LEN) {
                val cur = (audio[base + n] * 32768.0 - mean).toFloat()
                val preEmph = if (n == 0) cur * 0.03f else (cur - 0.97f * prev)
                prev = cur
                re[n] = preEmph * hammingWin[n]
            }

            fftRadix2(re, im)
            val halfBins = SV_FFT_SIZE / 2 + 1
            for (k in 0 until halfBins) {
                power[k] = re[k] * re[k] + im[k] * im[k]
            }
            val row = out[f]
            for (m in 0 until SV_NUM_MELS) {
                val filt = melFilters[m]
                var e = 0.0
                for (k in 0 until halfBins) {
                    val w = filt[k]
                    if (w > 0f) e += power[k] * w
                }
                row[m] = ln(max(e, 1e-10)).toFloat()
            }
        }
        return out
    }

    private fun fftRadix2(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val half = len shr 1
            val ang = -2.0 * PI / len.toDouble()
            val wLenRe = cos(ang).toFloat()
            val wLenIm = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var wRe = 1f
                var wIm = 0f
                for (k in 0 until half) {
                    val uRe = re[i + k]
                    val uIm = im[i + k]
                    val vRe = re[i + k + half] * wRe - im[i + k + half] * wIm
                    val vIm = re[i + k + half] * wIm + im[i + k + half] * wRe
                    re[i + k] = uRe + vRe
                    im[i + k] = uIm + vIm
                    re[i + k + half] = uRe - vRe
                    im[i + k + half] = uIm - vIm
                    val nextWRe = wRe * wLenRe - wIm * wLenIm
                    wIm = wRe * wLenIm + wIm * wLenRe
                    wRe = nextWRe
                }
                i += len
            }
            len = len shl 1
        }
    }

    private fun applyLfrAndCmvn(
        fbank: Array<FloatArray>,
        m: Int,
        n: Int,
        negMean: FloatArray,
        invStddev: FloatArray
    ): Array<FloatArray> {
        val t = fbank.size
        val leftPad = (m - 1) / 2
        val padded = Array(t + leftPad) { idx ->
            if (idx < leftPad) fbank[0] else fbank[idx - leftPad]
        }
        val tLfr = max(1, ceil(t.toDouble() / n.toDouble()).toInt())
        val featDim = SV_NUM_MELS * m
        val applyCmvn = (negMean.size == featDim && invStddev.size == featDim)
        val out = Array(tLfr) { FloatArray(featDim) }

        for (i in 0 until tLfr) {
            val dst = out[i]
            val baseFrame = i * n
            for (k in 0 until m) {
                val src = padded[min(baseFrame + k, padded.lastIndex)]
                System.arraycopy(src, 0, dst, k * SV_NUM_MELS, SV_NUM_MELS)
            }
            if (applyCmvn) {
                for (d in 0 until featDim) {
                    dst[d] = (dst[d] + negMean[d]) * invStddev[d]
                }
            }
        }
        return out
    }

    private fun decodeSenseVoiceCtcTokens(
        flatLogits: FloatArray,
        tOut: Int,
        vocabSize: Int,
        promptOffset: Int,
        lfrShift: Int,
        windowStartSec: Double,
        idToToken: Map<Int, String>
    ): List<TimedLyricUnit> {
        data class RawPiece(val timeSec: Double, val token: String)
        val pieces = ArrayList<RawPiece>()
        var prevId = -1
        val frameStepSec = lfrShift * 0.010

        for (t in 0 until tOut) {
            val base = t * vocabSize
            if (base + vocabSize > flatLogits.size) break
            var bestId = 0
            var bestVal = flatLogits[base]
            for (v in 1 until vocabSize) {
                val score = flatLogits[base + v]
                if (score > bestVal) {
                    bestVal = score
                    bestId = v
                }
            }
            if (bestId != 0 && bestId != prevId) {
                val tok = idToToken[bestId]
                if (!tok.isNullOrEmpty() &&
                    !(tok.startsWith("<|") && tok.endsWith("|>")) &&
                    tok != "<blank>" && tok != "<unk>" && tok != "<s>" && tok != "</s>"
                ) {
                    val acousticFrame = (t - promptOffset).coerceAtLeast(0)
                    val ts = windowStartSec + acousticFrame * frameStepSec
                    pieces.add(RawPiece(ts, tok))
                }
            }
            prevId = bestId
        }

        // Convert SentencePiece tokens into singable lyric units:
        //  - CJK / Kana / Hangul characters -> individual single-character units
        //  - Latin words (▁ prefix starts a new word; continuation pieces merge into current word)
        val units = ArrayList<TimedLyricUnit>()
        var pendingLatinWord = StringBuilder()
        var pendingLatinTime = 0.0

        fun flushLatinWord() {
            if (pendingLatinWord.isNotEmpty()) {
                val word = pendingLatinWord.toString().trim()
                if (word.any { it.isLetterOrDigit() }) {
                    val syllables = splitLatinWordToSyllables(word)
                    if (syllables.size <= 1) {
                        units.add(TimedLyricUnit(pendingLatinTime, word))
                    } else {
                        for ((idx, syl) in syllables.withIndex()) {
                            units.add(TimedLyricUnit(pendingLatinTime + idx * 0.08, syl))
                        }
                    }
                }
                pendingLatinWord = StringBuilder()
            }
        }

        for (p in pieces) {
            val startsNewWord = p.token.startsWith('\u2581') || p.token.startsWith(' ')
            val cleaned = p.token.replace('\u2581', ' ').trim()
            if (cleaned.isEmpty()) continue
            val stripped = cleaned.filter { it.isLetterOrDigit() || it == '\'' || it == '-' }
            if (stripped.isEmpty()) continue

            val hasCjk = stripped.any { isCjkOrKanaOrHangul(it) }
            if (hasCjk) {
                flushLatinWord()
                val chars = stripped.filter { it.isLetterOrDigit() }
                if (chars.length == 1) {
                    units.add(TimedLyricUnit(p.timeSec, chars))
                } else {
                    for (ci in chars.indices) {
                        units.add(TimedLyricUnit(p.timeSec + ci * 0.06, chars[ci].toString()))
                    }
                }
            } else {
                if (startsNewWord && pendingLatinWord.isNotEmpty()) {
                    flushLatinWord()
                }
                if (pendingLatinWord.isEmpty()) {
                    pendingLatinTime = p.timeSec
                }
                pendingLatinWord.append(stripped.lowercase())
            }
        }
        flushLatinWord()
        return units
    }

    private fun isCjkOrKanaOrHangul(ch: Char): Boolean {
        val code = ch.code
        return (code in 0x4E00..0x9FFF) || // CJK Unified Ideographs
            (code in 0x3400..0x4DBF) ||    // CJK Ext A
            (code in 0x3040..0x30FF) ||    // Hiragana + Katakana
            (code in 0xAC00..0xD7AF)       // Hangul Syllables
    }

    private fun splitLatinWordToSyllables(word: String): List<String> {
        if (word.length <= 4) return listOf(word)
        val vowels = setOf('a', 'e', 'i', 'o', 'u', 'y')
        val out = ArrayList<String>()
        var start = 0
        var i = 1
        while (i < word.length - 1) {
            val prevV = word[i - 1] in vowels
            val curV = word[i] in vowels
            val nextV = word[i + 1] in vowels
            if (prevV && !curV && nextV && (i - start) >= 2) {
                out.add(word.substring(start, i))
                start = i
                i += 2
                continue
            }
            i++
        }
        if (start < word.length) {
            val tail = word.substring(start)
            if (out.isNotEmpty() && (tail.length == 1 || (tail == "e" && word.length > 3))) {
                out[out.lastIndex] = out.last() + tail
            } else {
                out.add(tail)
            }
        }
        return if (out.isEmpty()) listOf(word) else out
    }

    private fun alignUnitsToNotes(
        sortedNotes: List<MidiNoteModel>,
        units: List<TimedLyricUnit>,
        secPerBeat: Double
    ): List<MidiNoteModel> {
        val nCount = sortedNotes.size
        val assigned = arrayOfNulls<String>(nCount)
        var minNextNote = 0

        for (u in units) {
            if (minNextNote >= nCount) break
            var bestIdx = -1
            var bestDist = Double.MAX_VALUE

            for (i in minNextNote until nCount) {
                val n = sortedNotes[i]
                val s = n.startBeat * secPerBeat
                val e = (n.startBeat + n.durationBeats) * secPerBeat
                val dist = when {
                    u.timeSec in (s - 0.08)..(e + 0.06) -> abs(u.timeSec - s) * 0.5
                    u.timeSec < s -> s - u.timeSec
                    else -> u.timeSec - e
                }
                if (dist < bestDist) {
                    bestDist = dist
                    bestIdx = i
                }
                // Early exit once notes are well past this timestamp
                if (s > u.timeSec + 0.75 && bestIdx >= 0) break
            }

            if (bestIdx >= 0 && bestDist <= 0.65) {
                assigned[bestIdx] = u.text
                minNextNote = bestIdx + 1
            }
        }

        val out = ArrayList<MidiNoteModel>(nCount)
        var hasPhraseLyric = false
        for (i in 0 until nCount) {
            val n = sortedNotes[i]
            val gapSec = if (i > 0) {
                val prevEnd = (sortedNotes[i - 1].startBeat + sortedNotes[i - 1].durationBeats) * secPerBeat
                max(0.0, n.startBeat * secPerBeat - prevEnd)
            } else {
                Double.MAX_VALUE
            }
            if (gapSec >= 0.25) hasPhraseLyric = false

            val rawLyr = assigned[i]
            val lyric = when {
                !rawLyr.isNullOrBlank() -> {
                    hasPhraseLyric = true
                    rawLyr
                }
                hasPhraseLyric && gapSec < 0.22 -> "-"
                else -> n.lyric.ifBlank { "a" }
            }
            out.add(n.copy(lyric = lyric))
        }
        return out
    }

    // =========================================================================
    // Real ONNX Inference 3b — Paraformer-ZH-Small (74.3MB Lite Chinese Lyrics)
    // =========================================================================

    suspend fun transcribeLyricsParaformer(
        mono16k: FloatArray,
        notes: List<MidiNoteModel>,
        bpm: Double,
        onProgress: ((Float) -> Unit)? = null
    ): List<MidiNoteModel> = withContext(Dispatchers.Default) {
        if (mono16k.size < SV_FRAME_LEN || notes.isEmpty()) return@withContext notes
        val dir = modelDirFor(RecognitionModelCatalog.PARAFORMER_ZH_SMALL_ID)
        val onnxFile = findOnnxFile(dir, preferInt8 = true) ?: return@withContext notes
        val tokensFile = findTokensFile(dir) ?: return@withContext notes
        val idToToken = loadSenseVoiceTokens(tokensFile)
        if (idToToken.isEmpty()) return@withContext notes

        val eosId = idToToken.entries.firstOrNull { it.value == "</s>" }?.key ?: 2
        val safeBpm = bpm.coerceIn(40.0, 240.0)
        val secPerBeat = 60.0 / safeBpm
        val sortedIdx = notes.indices.sortedBy { notes[it].startBeat }
        val sortedNotes = sortedIdx.map { notes[it] }

        val windows = buildPhraseWindows(sortedNotes, secPerBeat, mono16k.size.toDouble() / SV_SR.toDouble())
        if (windows.isEmpty()) return@withContext notes

        Log.i(TAG, "Paraformer-ZH start: samples=${mono16k.size}, notes=${notes.size}, windows=${windows.size}, eosId=$eosId")

        val env = OrtEnvironment.getEnvironment()
        var session: OrtSession? = null
        val allUnits = ArrayList<TimedLyricUnit>()
        try {
            session = createSessionOptions().use { opts ->
                env.createSession(onnxFile.absolutePath, opts)
            }
            val meta = session.metadata.customMetadata
            val lfrM = meta["lfr_window_size"]?.toIntOrNull()?.coerceIn(1, 15) ?: 7
            val lfrN = meta["lfr_window_shift"]?.toIntOrNull()?.coerceIn(1, 15) ?: 6
            val negMean = parseFloatCsv(meta["neg_mean"])
            val invStddev = parseFloatCsv(meta["inv_stddev"])

            Log.i(TAG, "Paraformer-ZH ONNX IO: inputs=${describeNodeMap(session.inputInfo)}, outputs=${describeNodeMap(session.outputInfo)}, lfr=$lfrM/$lfrN")

            val melFilters = buildKaldiMelFilterbank(SV_SR, SV_FFT_SIZE, SV_NUM_MELS, SV_LOW_FREQ, 8000.0)
            val hammingWin = FloatArray(SV_FRAME_LEN) { n ->
                (0.54 - 0.46 * cos(2.0 * PI * n / (SV_FRAME_LEN - 1))).toFloat()
            }

            val inputInfo = session.inputInfo
            val speechName = inputInfo.keys.firstOrNull { it.equals("speech", ignoreCase = true) || it == "x" }
                ?: inputInfo.keys.first()
            val lenName = inputInfo.keys.firstOrNull { it.contains("length", ignoreCase = true) }
                ?: inputInfo.keys.elementAtOrNull(1)

            for ((wIdx, win) in windows.withIndex()) {
                val startSample = (win.first * SV_SR).roundToInt().coerceIn(0, mono16k.size - 1)
                val endSample = (win.second * SV_SR).roundToInt().coerceIn(startSample + 1, mono16k.size)
                if (endSample - startSample < SV_FRAME_LEN) continue

                val fbank = computeKaldiFbank(mono16k, startSample, endSample, melFilters, hammingWin)
                if (fbank.isEmpty()) continue
                val lfr = applyLfrAndCmvn(fbank, lfrM, lfrN, negMean, invStddev)
                val tLfr = lfr.size
                val featDim = SV_NUM_MELS * lfrM
                val flatX = FloatArray(tLfr * featDim)
                for (t in 0 until tLfr) {
                    System.arraycopy(lfr[t], 0, flatX, t * featDim, featDim)
                }

                val tensors = LinkedHashMap<String, OnnxTensor>(2)
                try {
                    tensors[speechName] = OnnxTensor.createTensor(
                        env,
                        FloatBuffer.wrap(flatX),
                        longArrayOf(1L, tLfr.toLong(), featDim.toLong())
                    )
                    if (lenName != null) {
                        tensors[lenName] = createIntLike1DTensor(env, inputInfo[lenName]?.info as? TensorInfo, tLfr)
                    }

                    session.run(tensors).use { res ->
                        val logProbsTensor = (res.get("log_probs").orElse(null)
                            ?: res.get("logits").orElse(null)
                            ?: res[0]) as OnnxTensor
                        val shape = (logProbsTensor.info as? TensorInfo)?.shape
                        val flatLogProbs = flattenFloatTensor(logProbsTensor)
                        val numTokens: Int
                        val vocabSize: Int
                        if (shape != null && shape.size >= 3) {
                            numTokens = shape[1].toInt()
                            vocabSize = shape[2].toInt()
                        } else {
                            vocabSize = (idToToken.keys.maxOrNull() ?: 0) + 1
                            numTokens = if (vocabSize > 0) flatLogProbs.size / vocabSize else 0
                        }

                        val rawTokenIds = ArrayList<Int>(numTokens)
                        if (numTokens > 0 && vocabSize > 0) {
                            for (k in 0 until numTokens) {
                                val base = k * vocabSize
                                if (base + vocabSize > flatLogProbs.size) break
                                var bestId = 0
                                var bestVal = flatLogProbs[base]
                                for (v in 1 until vocabSize) {
                                    val sc = flatLogProbs[base + v]
                                    if (sc > bestVal) {
                                        bestVal = sc
                                        bestId = v
                                    }
                                }
                                if (bestId == eosId) break
                                rawTokenIds.add(bestId)
                            }
                        }

                        if (rawTokenIds.isNotEmpty()) {
                            val peakTensor = (res.get("us_cif_peak").orElse(null)
                                ?: if (res.size() >= 4) res[3] else null) as? OnnxTensor
                            val peakTimes = ArrayList<Double>(rawTokenIds.size + 2)
                            if (peakTensor != null) {
                                val peaks = flattenFloatTensor(peakTensor)
                                val scaleSec = (0.010 * lfrN.toDouble()) / 3.0 // 0.02s for lfrN=6
                                for (k in peaks.indices) {
                                    if (peaks[k] > 0.9999f) {
                                        peakTimes.add(k * scaleSec)
                                    }
                                }
                                if (peakTimes.isNotEmpty()) {
                                    peakTimes.removeAt(peakTimes.lastIndex)
                                }
                            }

                            val winStartSec = startSample.toDouble() / SV_SR.toDouble()
                            val winDurSec = max(0.05, (endSample - startSample).toDouble() / SV_SR.toDouble())
                            val usePeaks = peakTimes.size == rawTokenIds.size

                            val units = decodeParaformerTokens(
                                tokenIds = rawTokenIds,
                                peakOffsetsSec = if (usePeaks) peakTimes else null,
                                windowStartSec = winStartSec,
                                windowDurSec = winDurSec,
                                idToToken = idToToken
                            )
                            allUnits.addAll(units)
                        }
                    }
                } finally {
                    tensors.values.forEach { runCatching { it.close() } }
                }

                onProgress?.invoke(((wIdx + 1).toFloat() / windows.size.toFloat() * 0.92f).coerceIn(0f, 0.92f))
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Paraformer-ZH ONNX lyrics inference failed: ${t.message}", t)
            return@withContext notes
        } finally {
            runCatching { session?.close() }
        }

        Log.i(TAG, "Paraformer-ZH done: recognized ${allUnits.size} timed lyric units")
        if (allUnits.isEmpty()) {
            onProgress?.invoke(1.0f)
            return@withContext notes
        }

        val alignedSorted = alignUnitsToNotes(sortedNotes, allUnits, secPerBeat)
        val out = notes.toMutableList()
        for (k in sortedIdx.indices) {
            out[sortedIdx[k]] = alignedSorted[k]
        }
        onProgress?.invoke(1.0f)
        out
    }

    private fun decodeParaformerTokens(
        tokenIds: List<Int>,
        peakOffsetsSec: List<Double>?,
        windowStartSec: Double,
        windowDurSec: Double,
        idToToken: Map<Int, String>
    ): List<TimedLyricUnit> {
        val units = ArrayList<TimedLyricUnit>(tokenIds.size)
        var pendingLatin = StringBuilder()
        var pendingTime = windowStartSec
        val denom = max(1, tokenIds.size).toDouble()

        fun flushLatin() {
            if (pendingLatin.isNotEmpty()) {
                val word = pendingLatin.toString().trim()
                if (word.any { it.isLetterOrDigit() }) {
                    val syllables = splitLatinWordToSyllables(word)
                    if (syllables.size <= 1) {
                        units.add(TimedLyricUnit(pendingTime, word))
                    } else {
                        for ((idx, syl) in syllables.withIndex()) {
                            units.add(TimedLyricUnit(pendingTime + idx * 0.08, syl))
                        }
                    }
                }
                pendingLatin = StringBuilder()
            }
        }

        for (i in tokenIds.indices) {
            val tok = idToToken[tokenIds[i]] ?: continue
            if (tok.isEmpty() || tok == "<blank>" || tok == "<unk>" || tok == "<s>" || tok == "</s>" ||
                (tok.startsWith("<|") && tok.endsWith("|>"))
            ) {
                continue
            }
            val ts = if (peakOffsetsSec != null && i < peakOffsetsSec.size) {
                windowStartSec + peakOffsetsSec[i]
            } else {
                windowStartSec + ((i + 0.5) / denom) * windowDurSec
            }

            val continuesNext = tok.endsWith("@@")
            val body = (if (continuesNext) tok.dropLast(2) else tok).replace('\u2581', ' ').trim()
            val stripped = body.filter { it.isLetterOrDigit() || it == '\'' || it == '-' }
            if (stripped.isEmpty()) continue

            if (stripped.any { isCjkOrKanaOrHangul(it) }) {
                flushLatin()
                val chars = stripped.filter { it.isLetterOrDigit() }
                if (chars.length == 1) {
                    units.add(TimedLyricUnit(ts, chars))
                } else {
                    for (ci in chars.indices) {
                        units.add(TimedLyricUnit(ts + ci * 0.06, chars[ci].toString()))
                    }
                }
            } else {
                if (pendingLatin.isEmpty()) {
                    pendingTime = ts
                }
                pendingLatin.append(stripped.lowercase())
                if (!continuesNext) {
                    flushLatin()
                }
            }
        }
        flushLatin()
        return units
    }

    // =========================================================================
    // Real ONNX Inference 4 — GTCRN-Simple 16kHz Neural Denoise (0.51MB)
    // =========================================================================

    suspend fun runGtcrnDenoise(
        mono16k: FloatArray,
        stftFn: (FloatArray, Int, Int, Int, Boolean) -> FloatArray,
        istftFn: (FloatArray, Int, Int, Int, Int, Boolean, Int) -> FloatArray,
        onProgress: ((Float) -> Unit)? = null
    ): FloatArray? = withContext(Dispatchers.Default) {
        if (mono16k.size < 512) return@withContext null
        val onnxFile = findOnnxFile(modelDirFor(RecognitionModelCatalog.GTCRN_SIMPLE_ID))
            ?: return@withContext null

        Log.i(TAG, "GTCRN denoise start: samples=${mono16k.size}, peak=${"%.4f".format(computePeakAmplitude(mono16k))}")

        val env = OrtEnvironment.getEnvironment()
        var session: OrtSession? = null
        try {
            session = createSessionOptions().use { opts ->
                env.createSession(onnxFile.absolutePath, opts)
            }
            val meta = session.metadata.customMetadata
            val nFft = meta["n_fft"]?.toIntOrNull()?.takeIf { it > 0 } ?: 512
            val hop = meta["hop_length"]?.toIntOrNull()?.takeIf { it > 0 } ?: 256
            val winType = if (meta["window_type"]?.contains("sqrt", ignoreCase = true) != false) 1 else 0
            val numBins = nFft / 2 + 1

            val inNames = session.inputNames.toList()
            val outNames = session.outputNames.toList()
            Log.i(TAG, "GTCRN ONNX IO: inputs=${describeNodeMap(session.inputInfo)}, outputs=${describeNodeMap(session.outputInfo)}, nFft=$nFft, hop=$hop")
            if (inNames.size < 4 || outNames.size < 4) {
                Log.e(TAG, "GTCRN unexpected IO count: in=${inNames.size}, out=${outNames.size}")
                return@withContext null
            }

            fun resolveCacheShape(idx: Int, metaKey: String, fallback: LongArray): LongArray {
                val fromMeta = parseLongCsv(meta[metaKey])
                if (fromMeta.isNotEmpty() && fromMeta.all { it > 0L }) return fromMeta
                val fromGraph = (session.inputInfo[inNames[idx]]?.info as? TensorInfo)?.shape
                if (fromGraph != null && fromGraph.isNotEmpty() && fromGraph.all { it > 0L }) return fromGraph
                return fallback
            }

            val convShape = resolveCacheShape(1, "conv_cache_shape", longArrayOf(2L, 1L, 16L, 16L, 33L))
            val traShape = resolveCacheShape(2, "tra_cache_shape", longArrayOf(2L, 3L, 1L, 1L, 16L))
            val interShape = resolveCacheShape(3, "inter_cache_shape", longArrayOf(2L, 1L, 33L, 16L))

            var convCache = FloatArray(shapeProduct(convShape))
            var traCache = FloatArray(shapeProduct(traShape))
            var interCache = FloatArray(shapeProduct(interShape))

            onProgress?.invoke(0.04f)
            val spec = stftFn(mono16k, nFft, hop, winType, true)
            val frameStride = numBins * 2
            val numFrames = if (frameStride > 0) spec.size / frameStride else 0
            if (numFrames <= 0) return@withContext null

            val enhSpec = FloatArray(numFrames * frameStride)
            val frameBuf = FloatArray(frameStride)
            val xShape = longArrayOf(1L, numBins.toLong(), 1L, 2L)

            for (f in 0 until numFrames) {
                val offset = f * frameStride
                System.arraycopy(spec, offset, frameBuf, 0, frameStride)
                val tensors = LinkedHashMap<String, OnnxTensor>(4)
                try {
                    tensors[inNames[0]] = OnnxTensor.createTensor(env, FloatBuffer.wrap(frameBuf), xShape)
                    tensors[inNames[1]] = OnnxTensor.createTensor(env, FloatBuffer.wrap(convCache), convShape)
                    tensors[inNames[2]] = OnnxTensor.createTensor(env, FloatBuffer.wrap(traCache), traShape)
                    tensors[inNames[3]] = OnnxTensor.createTensor(env, FloatBuffer.wrap(interCache), interShape)

                    session.run(tensors).use { res ->
                        val outSpec = flattenFloatTensor(res[0] as OnnxTensor)
                        val copyLen = min(frameStride, outSpec.size)
                        System.arraycopy(outSpec, 0, enhSpec, offset, copyLen)
                        val nextConv = flattenFloatTensor(res[1] as OnnxTensor)
                        val nextTra = flattenFloatTensor(res[2] as OnnxTensor)
                        val nextInter = flattenFloatTensor(res[3] as OnnxTensor)
                        if (nextConv.size == convCache.size) convCache = nextConv
                        if (nextTra.size == traCache.size) traCache = nextTra
                        if (nextInter.size == interCache.size) interCache = nextInter
                    }
                } finally {
                    tensors.values.forEach { runCatching { it.close() } }
                }

                if ((f and 15) == 0 || f + 1 == numFrames) {
                    onProgress?.invoke((0.06f + 0.86f * (f + 1).toFloat() / numFrames.toFloat()).coerceIn(0f, 0.92f))
                }
            }

            val outWave = istftFn(enhSpec, numFrames, nFft, hop, winType, true, mono16k.size)
            onProgress?.invoke(1.0f)
            Log.i(TAG, "GTCRN denoise done: frames=$numFrames, outSamples=${outWave.size}, outPeak=${"%.4f".format(computePeakAmplitude(outWave))}")
            outWave
        } catch (t: Throwable) {
            Log.e(TAG, "GTCRN ONNX denoise failed: ${t.message}", t)
            null
        } finally {
            runCatching { session?.close() }
        }
    }

    // =========================================================================
    // Real ONNX Inference 5 — DPDFNet2 48kHz High-Res Denoise (10.1MB)
    // =========================================================================

    suspend fun runDpdfNet48Denoise(
        mono48k: FloatArray,
        stftFn: (FloatArray, Int, Int, Int, Boolean) -> FloatArray,
        istftFn: (FloatArray, Int, Int, Int, Int, Boolean, Int) -> FloatArray,
        onProgress: ((Float) -> Unit)? = null
    ): FloatArray? = withContext(Dispatchers.Default) {
        if (mono48k.size < 960) return@withContext null
        val onnxFile = findOnnxFile(modelDirFor(RecognitionModelCatalog.DPDFNET2_48KHZ_HR_ID))
            ?: return@withContext null

        Log.i(TAG, "DPDFNet48 denoise start: samples=${mono48k.size}, peak=${"%.4f".format(computePeakAmplitude(mono48k))}")

        val env = OrtEnvironment.getEnvironment()
        var session: OrtSession? = null
        try {
            session = createSessionOptions().use { opts ->
                env.createSession(onnxFile.absolutePath, opts)
            }
            val meta = session.metadata.customMetadata
            val nFft = meta["n_fft"]?.toIntOrNull()?.takeIf { it > 0 } ?: 960
            val hop = meta["hop_length"]?.toIntOrNull()?.takeIf { it > 0 } ?: 480
            val winLen = meta["window_length"]?.toIntOrNull()?.takeIf { it > 0 } ?: nFft
            val center = (meta["center"]?.toIntOrNull() ?: 1) != 0
            val normalized = (meta["normalized"]?.toIntOrNull() ?: 0) != 0
            val numBins = nFft / 2 + 1

            val inNames = session.inputNames.toList()
            val outNames = session.outputNames.toList()
            Log.i(TAG, "DPDFNet48 ONNX IO: inputs=${describeNodeMap(session.inputInfo)}, outputs=${describeNodeMap(session.outputInfo)}, nFft=$nFft, hop=$hop, center=$center, norm=$normalized")
            if (inNames.size < 2 || outNames.size < 2) {
                Log.e(TAG, "DPDFNet48 unexpected IO count: in=${inNames.size}, out=${outNames.size}")
                return@withContext null
            }

            val graphStateSize = (session.inputInfo[inNames[1]]?.info as? TensorInfo)?.shape?.firstOrNull()?.toInt()
            val stateSize = meta["state_size"]?.toIntOrNull()?.takeIf { it > 0 }
                ?: graphStateSize?.takeIf { it > 0 }
                ?: 56436
            val erbNormInit = parseFloatCsv(meta["erb_norm_init"])
            val specNormInit = parseFloatCsv(meta["spec_norm_init"])
            val erbNormStateSize = meta["erb_norm_state_size"]?.toIntOrNull()?.takeIf { it > 0 } ?: erbNormInit.size

            var state = FloatArray(stateSize)
            if (erbNormInit.isNotEmpty()) {
                val c1 = min(erbNormInit.size, stateSize)
                System.arraycopy(erbNormInit, 0, state, 0, c1)
            }
            if (specNormInit.isNotEmpty() && erbNormStateSize < stateSize) {
                val c2 = min(specNormInit.size, stateSize - erbNormStateSize)
                System.arraycopy(specNormInit, 0, state, erbNormStateSize, c2)
            }

            onProgress?.invoke(0.04f)
            // windowType = 2 -> Vorbis window sin(pi/2 * sin^2(pi * (i + 0.5) / N))
            val spec = stftFn(mono48k, nFft, hop, 2, center)
            val frameStride = numBins * 2
            val numFrames = if (frameStride > 0) spec.size / frameStride else 0
            if (numFrames <= 0) return@withContext null

            if (normalized) {
                val invSqrtN = 1.0f / sqrt(nFft.toFloat())
                for (i in spec.indices) spec[i] *= invSqrtN
            }

            val enhSpec = FloatArray(numFrames * frameStride)
            val frameBuf = FloatArray(frameStride)
            val specShape = longArrayOf(1L, 1L, numBins.toLong(), 2L)
            val stateShape = longArrayOf(stateSize.toLong())

            for (f in 0 until numFrames) {
                val offset = f * frameStride
                System.arraycopy(spec, offset, frameBuf, 0, frameStride)
                val tensors = LinkedHashMap<String, OnnxTensor>(2)
                try {
                    tensors[inNames[0]] = OnnxTensor.createTensor(env, FloatBuffer.wrap(frameBuf), specShape)
                    tensors[inNames[1]] = OnnxTensor.createTensor(env, FloatBuffer.wrap(state), stateShape)

                    session.run(tensors).use { res ->
                        val outSpec = flattenFloatTensor(res[0] as OnnxTensor)
                        val copyLen = min(frameStride, outSpec.size)
                        System.arraycopy(outSpec, 0, enhSpec, offset, copyLen)
                        val nextState = flattenFloatTensor(res[1] as OnnxTensor)
                        if (nextState.size == state.size) {
                            state = nextState
                        }
                    }
                } finally {
                    tensors.values.forEach { runCatching { it.close() } }
                }

                if ((f and 15) == 0 || f + 1 == numFrames) {
                    onProgress?.invoke((0.06f + 0.86f * (f + 1).toFloat() / numFrames.toFloat()).coerceIn(0f, 0.92f))
                }
            }

            if (normalized) {
                val sqrtN = sqrt(nFft.toFloat())
                for (i in enhSpec.indices) enhSpec[i] *= sqrtN
            }

            val rawWave = istftFn(enhSpec, numFrames, nFft, hop, 2, center, mono48k.size)
            // Shift waveform left by window_length * 2 (matching sherpa-onnx ShiftWaveform)
            val shift = winLen * 2
            val shifted = FloatArray(rawWave.size)
            if (rawWave.size > shift) {
                System.arraycopy(rawWave, shift, shifted, 0, rawWave.size - shift)
            }
            onProgress?.invoke(1.0f)
            Log.i(TAG, "DPDFNet48 denoise done: frames=$numFrames, outSamples=${shifted.size}, shift=$shift, outPeak=${"%.4f".format(computePeakAmplitude(shifted))}")
            shifted
        } catch (t: Throwable) {
            Log.e(TAG, "DPDFNet48 ONNX denoise failed: ${t.message}", t)
            null
        } finally {
            runCatching { session?.close() }
        }
    }

    // =========================================================================
    // Real ONNX Inference 6 — UVR MDX-Net Stereo De-Reverb & Vocal Extraction
    // =========================================================================

    suspend fun runMdxNetProcess(
        stereoInterleaved44k: FloatArray,
        spec: RecognitionModelSpec,
        nFft: Int,
        compensate: Float,
        invertToResidual: Boolean,
        stftFn: (FloatArray, Int, Int, Int, Boolean) -> FloatArray,
        istftFn: (FloatArray, Int, Int, Int, Int, Boolean, Int) -> FloatArray,
        onProgress: ((Float) -> Unit)? = null
    ): FloatArray? = withContext(Dispatchers.Default) {
        val totalFrames = stereoInterleaved44k.size / 2
        if (totalFrames < 1024) return@withContext null
        val onnxFile = findOnnxFile(modelDirFor(spec.id)) ?: return@withContext null

        Log.i(TAG, "MDX-Net [${spec.id}] start: stereoFrames=$totalFrames (${"%.2f".format(totalFrames / 44100.0)}s), nFft=$nFft, comp=$compensate, invert=$invertToResidual")

        val env = OrtEnvironment.getEnvironment()
        var session: OrtSession? = null
        try {
            session = createSessionOptions().use { opts ->
                env.createSession(onnxFile.absolutePath, opts)
            }
            val inName = session.inputNames.first()
            val inShape = (session.inputInfo[inName]?.info as? TensorInfo)?.shape
            Log.i(TAG, "MDX-Net [${spec.id}] ONNX IO: inputs=${describeNodeMap(session.inputInfo)}, outputs=${describeNodeMap(session.outputInfo)}")

            val dimF = if (inShape != null && inShape.size >= 4 && inShape[2] > 0L) {
                inShape[2].toInt()
            } else {
                if (nFft >= 7680) 3072 else 2048
            }
            val dimT = if (inShape != null && inShape.size >= 4 && inShape[3] > 0L) {
                inShape[3].toInt()
            } else {
                256
            }

            // Ensure nFft has enough frequency bins for dimF
            val effNFft = if (nFft / 2 + 1 >= dimF) nFft else max(nFft, dimF * 2)
            val numBins = effNFft / 2 + 1
            val hop = 1024
            val trim = effNFft / 2
            val chunkSize = hop * (dimT - 1)
            val genSize = chunkSize - 2 * trim
            if (genSize <= 0) {
                Log.e(TAG, "MDX-Net [${spec.id}] invalid genSize=$genSize (chunkSize=$chunkSize, trim=$trim)")
                return@withContext null
            }

            val mixL = FloatArray(totalFrames)
            val mixR = FloatArray(totalFrames)
            for (i in 0 until totalFrames) {
                mixL[i] = stereoInterleaved44k[i * 2]
                mixR[i] = stereoInterleaved44k[i * 2 + 1]
            }

            val paddedLen = trim + totalFrames + trim + genSize
            val padL = FloatArray(paddedLen)
            val padR = FloatArray(paddedLen)
            System.arraycopy(mixL, 0, padL, trim, totalFrames)
            System.arraycopy(mixR, 0, padR, trim, totalFrames)

            val outL = FloatArray(totalFrames)
            val outR = FloatArray(totalFrames)

            val numChunks = max(1, ceil(totalFrames.toDouble() / genSize.toDouble()).toInt())
            val chunkL = FloatArray(chunkSize)
            val chunkR = FloatArray(chunkSize)
            val plane = dimF * dimT
            val inBuf = FloatArray(4 * plane)
            val outSpecL = FloatArray(dimT * numBins * 2)
            val outSpecR = FloatArray(dimT * numBins * 2)
            val tensorShape = longArrayOf(1L, 4L, dimF.toLong(), dimT.toLong())

            for (c in 0 until numChunks) {
                val pos = c * genSize
                chunkL.fill(0f)
                chunkR.fill(0f)
                val avail = min(chunkSize, max(0, paddedLen - pos))
                if (avail > 0) {
                    System.arraycopy(padL, pos, chunkL, 0, avail)
                    System.arraycopy(padR, pos, chunkR, 0, avail)
                }

                // Periodic Hann (windowType=0), center=true
                val specL = stftFn(chunkL, effNFft, hop, 0, true)
                val specR = stftFn(chunkR, effNFft, hop, 0, true)
                val frameStride = numBins * 2
                val framesAvailable = min(dimT, min(specL.size, specR.size) / frameStride)

                inBuf.fill(0f)
                val p0 = 0
                val p1 = plane
                val p2 = plane * 2
                val p3 = plane * 3
                // Zero first 3 bins (f < 3) per UVR MDX-Net specification
                for (f in 3 until dimF) {
                    val rowOff = f * dimT
                    for (t in 0 until framesAvailable) {
                        val sIdx = t * frameStride + f * 2
                        inBuf[p0 + rowOff + t] = specL[sIdx]
                        inBuf[p1 + rowOff + t] = specL[sIdx + 1]
                        inBuf[p2 + rowOff + t] = specR[sIdx]
                        inBuf[p3 + rowOff + t] = specR[sIdx + 1]
                    }
                }

                val inTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(inBuf), tensorShape)
                val predFlat: FloatArray
                try {
                    predFlat = session.run(mapOf(inName to inTensor)).use { res ->
                        flattenFloatTensor(res[0] as OnnxTensor)
                    }
                } finally {
                    runCatching { inTensor.close() }
                }

                // Zero bins dimF..nFft/2 (and DC..bin 2) before ISTFT
                outSpecL.fill(0f)
                outSpecR.fill(0f)
                if (predFlat.size >= 4 * plane) {
                    for (f in 0 until dimF) {
                        val rowOff = f * dimT
                        for (t in 0 until dimT) {
                            val dIdx = t * frameStride + f * 2
                            outSpecL[dIdx] = predFlat[p0 + rowOff + t]
                            outSpecL[dIdx + 1] = predFlat[p1 + rowOff + t]
                            outSpecR[dIdx] = predFlat[p2 + rowOff + t]
                            outSpecR[dIdx + 1] = predFlat[p3 + rowOff + t]
                        }
                    }
                }

                val recL = istftFn(outSpecL, dimT, effNFft, hop, 0, true, chunkSize)
                val recR = istftFn(outSpecR, dimT, effNFft, hop, 0, true, chunkSize)

                val writeCount = min(genSize, totalFrames - pos)
                val maxRec = min(recL.size, recR.size)
                for (i in 0 until writeCount) {
                    val srcIdx = trim + i
                    if (srcIdx < maxRec) {
                        outL[pos + i] = recL[srcIdx] * compensate
                        outR[pos + i] = recR[srcIdx] * compensate
                    }
                }

                onProgress?.invoke(((c + 1).toFloat() / numChunks.toFloat()).coerceIn(0f, 1f))
            }

            val interleavedOut = FloatArray(totalFrames * 2)
            if (invertToResidual) {
                for (i in 0 until totalFrames) {
                    interleavedOut[i * 2] = (mixL[i] - outL[i]).coerceIn(-1f, 1f)
                    interleavedOut[i * 2 + 1] = (mixR[i] - outR[i]).coerceIn(-1f, 1f)
                }
            } else {
                for (i in 0 until totalFrames) {
                    interleavedOut[i * 2] = outL[i].coerceIn(-1f, 1f)
                    interleavedOut[i * 2 + 1] = outR[i].coerceIn(-1f, 1f)
                }
            }
            Log.i(TAG, "MDX-Net [${spec.id}] done: chunks=$numChunks, outPeak=${"%.4f".format(computePeakAmplitude(interleavedOut))}")
            interleavedOut
        } catch (t: Throwable) {
            Log.e(TAG, "MDX-Net [${spec.id}] ONNX processing failed: ${t.message}", t)
            null
        } finally {
            runCatching { session?.close() }
        }
    }

    // =========================================================================
    // ONNX Tensor & Diagnostic Helpers
    // =========================================================================

    private fun computePeakAmplitude(samples: FloatArray): Float {
        var peak = 0f
        for (s in samples) {
            val a = abs(s)
            if (a > peak) peak = a
        }
        return peak
    }

    private fun describeNodeMap(nodes: Map<String, ai.onnxruntime.NodeInfo>): String =
        nodes.entries.joinToString(", ") { (name, node) ->
            val ti = node.info as? TensorInfo
            if (ti != null) "$name:${ti.type}${ti.shape.contentToString()}" else name
        }

    private fun tensorSummary(tensor: OnnxTensor): String {
        val ti = tensor.info as? TensorInfo
        return if (ti != null) "${ti.type}${ti.shape.contentToString()}" else tensor.info.toString()
    }

    private fun parseLongCsv(raw: String?): LongArray {
        if (raw.isNullOrBlank()) return LongArray(0)
        val parts = raw.split(',', ' ', '\t', '\n', '[', ']').filter { it.isNotBlank() }
        val out = ArrayList<Long>(parts.size)
        for (p in parts) {
            p.toLongOrNull()?.let { out.add(it) }
        }
        return out.toLongArray()
    }

    private fun shapeProduct(shape: LongArray): Int {
        var prod = 1L
        for (d in shape) {
            prod *= max(1L, d)
        }
        return prod.coerceIn(1L, 16_000_000L).toInt()
    }

    private fun scalarOr1DShape(info: TensorInfo?): LongArray {
        val rank = info?.shape?.size ?: 0
        return if (rank == 0) longArrayOf() else longArrayOf(1L)
    }

    private fun createIntLike1DTensor(env: OrtEnvironment, info: TensorInfo?, value: Int): OnnxTensor {
        val shape = if ((info?.shape?.size ?: 1) == 0) longArrayOf() else longArrayOf(1L)
        return if (info?.type == OnnxJavaType.INT64) {
            OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(value.toLong())), shape)
        } else {
            OnnxTensor.createTensor(env, IntBuffer.wrap(intArrayOf(value)), shape)
        }
    }

    private fun halfToFloat(hbits: Int): Float {
        val sign = (hbits and 0x8000) shl 16
        val exp = (hbits ushr 10) and 0x1F
        val mant = hbits and 0x03FF
        return when (exp) {
            0 -> {
                if (mant == 0) {
                    java.lang.Float.intBitsToFloat(sign)
                } else {
                    var m = mant
                    var e = 127 - 14
                    while ((m and 0x0400) == 0) {
                        m = m shl 1
                        e--
                    }
                    java.lang.Float.intBitsToFloat(sign or (e shl 23) or ((m and 0x03FF) shl 13))
                }
            }
            31 -> java.lang.Float.intBitsToFloat(sign or 0x7F800000 or (mant shl 13))
            else -> java.lang.Float.intBitsToFloat(sign or ((exp + 112) shl 23) or (mant shl 13))
        }
    }

    private fun flattenDoubleTensor(tensor: OnnxTensor): DoubleArray {
        tensor.doubleBuffer?.let { db ->
            val dup = db.duplicate()
            dup.rewind()
            val arr = DoubleArray(dup.remaining())
            dup.get(arr)
            return arr
        }
        tensor.floatBuffer?.let { fb ->
            val dup = fb.duplicate()
            dup.rewind()
            val n = dup.remaining()
            val arr = DoubleArray(n)
            for (i in 0 until n) arr[i] = dup.get().toDouble()
            return arr
        }
        if ((tensor.info as? TensorInfo)?.type == OnnxJavaType.FLOAT16) {
            tensor.shortBuffer?.let { sb ->
                val dup = sb.duplicate()
                dup.rewind()
                val n = dup.remaining()
                val arr = DoubleArray(n)
                for (i in 0 until n) arr[i] = halfToFloat(dup.get().toInt() and 0xFFFF).toDouble()
                return arr
            }
        }
        return when (val v = tensor.value) {
            is DoubleArray -> v
            is FloatArray -> DoubleArray(v.size) { v[it].toDouble() }
            is Number -> doubleArrayOf(v.toDouble())
            is Array<*> -> {
                val list = ArrayList<Double>(1024)
                fun collect(obj: Any?) {
                    when (obj) {
                        is DoubleArray -> for (x in obj) list.add(x)
                        is FloatArray -> for (x in obj) list.add(x.toDouble())
                        is Double -> list.add(obj)
                        is Float -> list.add(obj.toDouble())
                        is Number -> list.add(obj.toDouble())
                        is Array<*> -> for (el in obj) collect(el)
                    }
                }
                collect(v)
                list.toDoubleArray()
            }
            else -> DoubleArray(0)
        }
    }

    private fun flattenFloatTensor(tensor: OnnxTensor): FloatArray {
        tensor.floatBuffer?.let { fb ->
            val dup = fb.duplicate()
            dup.rewind()
            val arr = FloatArray(dup.remaining())
            dup.get(arr)
            return arr
        }
        tensor.doubleBuffer?.let { db ->
            val dup = db.duplicate()
            dup.rewind()
            val n = dup.remaining()
            val arr = FloatArray(n)
            for (i in 0 until n) arr[i] = dup.get().toFloat()
            return arr
        }
        if ((tensor.info as? TensorInfo)?.type == OnnxJavaType.FLOAT16) {
            tensor.shortBuffer?.let { sb ->
                val dup = sb.duplicate()
                dup.rewind()
                val n = dup.remaining()
                val arr = FloatArray(n)
                for (i in 0 until n) arr[i] = halfToFloat(dup.get().toInt() and 0xFFFF)
                return arr
            }
        }
        return when (val v = tensor.value) {
            is FloatArray -> v
            is DoubleArray -> FloatArray(v.size) { v[it].toFloat() }
            is Number -> floatArrayOf(v.toFloat())
            is Array<*> -> {
                val list = ArrayList<Float>(1024)
                fun collect(obj: Any?) {
                    when (obj) {
                        is FloatArray -> for (x in obj) list.add(x)
                        is DoubleArray -> for (x in obj) list.add(x.toFloat())
                        is Float -> list.add(obj)
                        is Double -> list.add(obj.toFloat())
                        is Number -> list.add(obj.toFloat())
                        is Array<*> -> for (el in obj) collect(el)
                    }
                }
                collect(v)
                list.toFloatArray()
            }
            else -> FloatArray(0)
        }
    }
}
