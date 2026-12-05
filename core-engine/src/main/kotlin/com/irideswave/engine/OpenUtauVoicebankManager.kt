package com.irideswave.engine

import android.content.Context
import android.util.Log
import com.irideswave.model.ClipArrangementOps
import com.irideswave.model.EnvelopeParamType
import com.irideswave.model.InstalledDiffSingerVocoder
import com.irideswave.model.MidiClipModel
import com.irideswave.model.OpenUtauBuiltinVoicebanks
import com.irideswave.model.OpenUtauCharacterYaml
import com.irideswave.model.OpenUtauOtoEntry
import com.irideswave.model.OpenUtauOtoParser
import com.irideswave.model.OpenUtauPhonemizer
import com.irideswave.model.OpenUtauPrefixMap
import com.irideswave.model.OpenUtauVoicebank
import com.irideswave.model.VocalBackendKind
import com.irideswave.model.VocalSegmentSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipInputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

data class RenderedVocalPhraseResult(
    val startBeat: Double,
    val bpm: Double,
    val sampleRate: Int,
    val left: FloatArray,
    val right: FloatArray,
    val engineSummary: String
)

/**
 * OpenUtau-Compatible Dual-Backend Vocal Manager & Phrase Renderer:
 *  - Backend A (UTAU): Parses `character.txt` + `oto.ini` + `.wav` from imported `.zip` voicebanks
 *    and renders lyric phrases with Hann-windowed overlap-add pitch-shifting, consonant preservation,
 *    and smooth crossfades.
 *  - Backend B (DiffSinger): Parses `dsconfig.yaml` + `phonemes.txt` + `.onnx` acoustic & vocoder
 *    models and runs real on-device neural inference via ONNX Runtime Mobile (`ai.onnxruntime`, MIT).
 *  - Built-in Fallback: Ships 3 zero-download copyright-free voicebanks (`Sora`, `Ren`, `Kana`)
 *    powered directly by C++17 `OpenUtauVocalNode` for instant live keyboard & timeline singing.
 *
 * Open-source attribution:
 *  - OpenUtau voicebank standard: https://github.com/stakira/OpenUtau (MIT License)
 *  - DiffSinger acoustic/vocoder ecosystem: https://github.com/MoonInTheRiver/DiffSinger (Apache-2.0)
 *  - ONNX Runtime Mobile: https://github.com/microsoft/onnxruntime (MIT License)
 */
class OpenUtauVoicebankManager(context: Context) {

    companion object {
        private const val TAG = "OpenUtauEngine"
        private const val DISK_CACHE_MAGIC = "IWV1"
        private const val DISK_CACHE_HEADER_BYTES = 20 // 4B magic + 4B sampleRate + 8B bpm + 4B frameCount
        private const val MAX_DISK_CACHE_BYTES = 200L * 1024L * 1024L // 200 MB persistent vocal LRU cap
    }

    private val appCacheDir: File by lazy {
        File(context.applicationContext.cacheDir, "openutau_dl").apply { mkdirs() }
    }
    private val vocalDiskCacheDir: File by lazy {
        File(context.applicationContext.cacheDir, "vocal_cache").apply { mkdirs() }
    }
    private val voicebanksRoot: File by lazy {
        File(context.applicationContext.filesDir, "voicebanks").apply { mkdirs() }
    }
    private val sharedVocodersDir: File by lazy {
        File(voicebanksRoot, "_shared_vocoders").apply { mkdirs() }
    }

    private val otoCache = HashMap<String, List<OpenUtauOtoEntry>>()
    private val prefixMapCache = HashMap<String, OpenUtauPrefixMap>()
    private val charYamlCache = HashMap<String, OpenUtauCharacterYaml>()
    private val diffSingerEngine = DiffSingerOnnxEngine()
    private val diskCacheLock = Any()

    @Volatile
    private var remoteVocalEnabled: Boolean = false
    @Volatile
    private var remoteVocalHost: String = ""
    @Volatile
    private var remoteVocalPort: Int = LanBridgeManager.DEFAULT_CONTROL_PORT
    @Volatile
    private var discoveredRemoteHost: String = ""
    @Volatile
    private var discoveredRemotePort: Int = LanBridgeManager.DEFAULT_CONTROL_PORT
    @Volatile
    private var remotePcVoicebanks: List<OpenUtauVoicebank> = emptyList()

    fun setRemoteVocalServer(
        enabled: Boolean,
        host: String,
        port: Int = LanBridgeManager.DEFAULT_CONTROL_PORT
    ) {
        remoteVocalEnabled = enabled
        remoteVocalHost = host.trim()
        remoteVocalPort = port.coerceIn(1, 65535)
    }

    fun updateRemotePcVoicebanks(
        names: List<String>,
        providerLabel: String = "PC",
        host: String = "",
        controlPort: Int = LanBridgeManager.DEFAULT_CONTROL_PORT
    ) {
        val cleanHost = host.trim()
        if (cleanHost.isNotEmpty()) {
            discoveredRemoteHost = cleanHost
            discoveredRemotePort = controlPort.coerceIn(1, 65535)
        }
        val cleanProvider = providerLabel.trim().ifBlank { "PC" }
        val seen = HashSet<String>()
        val built = ArrayList<OpenUtauVoicebank>(names.size)
        for (raw in names) {
            val cleanName = raw.trim()
            if (cleanName.isEmpty()) continue
            val key = cleanName.lowercase()
            if (!seen.add(key)) continue
            val slug = key
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
                .ifBlank { cleanName.hashCode().toString() }
            built.add(
                OpenUtauVoicebank(
                    id = "remote_pc_$slug",
                    name = cleanName,
                    author = "PC StudioLink ($cleanProvider)",
                    language = "PC Cloud DiffSinger ($cleanProvider)",
                    backend = VocalBackendKind.OPENUTAU_DIFFSINGER,
                    rootDir = "",
                    otoCount = 0,
                    builtInProfileIndex = 0,
                    accentHex = 0xFF7FA8C9L,
                    isBundled = false
                )
            )
        }
        remotePcVoicebanks = built
    }

    fun getVocalDiskCacheStats(): Pair<Int, Long> = synchronized(diskCacheLock) {
        val files = vocalDiskCacheDir.listFiles { f -> f.isFile && f.name.endsWith(".pcm16") }.orEmpty()
        var total = 0L
        for (f in files) total += f.length()
        files.size to total
    }

    fun clearVocalDiskCache(): Boolean {
        synchronized(segmentCacheLock) {
            segmentCache.clear()
            segmentCacheBytes = 0L
        }
        return synchronized(diskCacheLock) {
            runCatching {
                val files = vocalDiskCacheDir.listFiles().orEmpty()
                var allOk = true
                for (f in files) {
                    if (f.isFile && (f.name.endsWith(".pcm16") || f.name.endsWith(".tmp"))) {
                        if (!f.delete()) allOk = false
                    }
                }
                allOk
            }.getOrDefault(false)
        }
    }

    private fun diskCacheFileFor(synthHash: String): File {
        val safeName = synthHash.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(vocalDiskCacheDir, "$safeName.pcm16")
    }

    private fun readDiskCachedSegment(segment: VocalSegmentSpec): RenderedVocalPhraseResult? {
        val file = diskCacheFileFor(segment.synthHash)
        val decoded = synchronized(diskCacheLock) {
            if (!file.exists() || !file.isFile) return@synchronized null
            val fileLen = file.length()
            if (fileLen < DISK_CACHE_HEADER_BYTES || fileLen > 64L * 1024L * 1024L) {
                runCatching { file.delete() }
                return@synchronized null
            }
            runCatching {
                val bytes = file.readBytes()
                if (bytes.size < DISK_CACHE_HEADER_BYTES) return@runCatching null
                if (bytes[0] != 'I'.code.toByte() || bytes[1] != 'W'.code.toByte() ||
                    bytes[2] != 'V'.code.toByte() || bytes[3] != '1'.code.toByte()
                ) {
                    return@runCatching null
                }
                val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                val sr = bb.getInt(4)
                val bpm = bb.getDouble(8)
                val frameCount = bb.getInt(16)
                if (sr !in 8000..192000 || !bpm.isFinite() || bpm <= 0.0 || frameCount <= 0) {
                    return@runCatching null
                }
                val expectedBytes = DISK_CACHE_HEADER_BYTES.toLong() + frameCount.toLong() * 2L
                if (bytes.size.toLong() < expectedBytes) {
                    return@runCatching null
                }
                val left = FloatArray(frameCount)
                var pos = DISK_CACHE_HEADER_BYTES
                for (i in 0 until frameCount) {
                    left[i] = bb.getShort(pos) / 32768f
                    pos += 2
                }
                runCatching { file.setLastModified(System.currentTimeMillis()) }
                RenderedVocalPhraseResult(
                    startBeat = segment.startBeat,
                    bpm = bpm,
                    sampleRate = sr,
                    left = left,
                    right = left,
                    engineSummary = "Disk Cache"
                )
            }.onFailure {
                runCatching { file.delete() }
            }.getOrNull()
        } ?: return null
        putCachedSegment(segment.synthHash, decoded)
        return decoded
    }

    private fun writeDiskCachedSegment(synthHash: String, result: RenderedVocalPhraseResult) {
        val frameCount = result.left.size
        if (frameCount <= 0) return
        val target = diskCacheFileFor(synthHash)
        val tmp = File(vocalDiskCacheDir, "${target.name}.${System.nanoTime()}.tmp")
        synchronized(diskCacheLock) {
            runCatching {
                val totalBytes = DISK_CACHE_HEADER_BYTES + frameCount * 2
                val buf = ByteArray(totalBytes)
                val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
                bb.put('I'.code.toByte())
                bb.put('W'.code.toByte())
                bb.put('V'.code.toByte())
                bb.put('1'.code.toByte())
                bb.putInt(result.sampleRate)
                bb.putDouble(result.bpm)
                bb.putInt(frameCount)
                val right = result.right
                val hasStereo = right.size == frameCount
                for (i in 0 until frameCount) {
                    val mono = if (hasStereo) 0.5f * (result.left[i] + right[i]) else result.left[i]
                    val s16 = (mono.coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
                    bb.putShort(s16)
                }
                tmp.outputStream().use { os ->
                    os.write(buf)
                    os.flush()
                }
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                runCatching { target.setLastModified(System.currentTimeMillis()) }
                enforceDiskCacheCapLocked(keepFileName = target.name)
            }.onFailure {
                runCatching { tmp.delete() }
            }
        }
    }

    private fun enforceDiskCacheCapLocked(keepFileName: String) {
        val files = vocalDiskCacheDir.listFiles { f -> f.isFile && f.name.endsWith(".pcm16") }.orEmpty()
        var totalBytes = 0L
        for (f in files) totalBytes += f.length()
        if (totalBytes <= MAX_DISK_CACHE_BYTES) return
        val sortedOldest = files.sortedBy { it.lastModified() }
        for (f in sortedOldest) {
            if (totalBytes <= MAX_DISK_CACHE_BYTES) break
            if (f.name == keepFileName) continue
            val len = f.length()
            if (f.delete()) {
                totalBytes -= len
            }
        }
    }

    /**
     * Thread-safe bounded LRU PCM cache keyed by `VocalSegmentSpec.synthHash`.
     * Enables:
     *  - Instant 0ms reuse when unchanged phrases/clips are re-synced, moved, or duplicated;
     *  - Instant 0ms Undo restoration after accidentally editing a note/lyric/envelope;
     *  - Bounded ~48 MB RAM cap so mobile memory never grows unbounded!
     */
    private data class CachedSegmentPcm(
        val bpm: Double,
        val sampleRate: Int,
        val left: FloatArray,
        val right: FloatArray,
        val engineSummary: String
    ) {
        val approxBytes: Long
            get() = if (left === right) left.size.toLong() * 4L
            else (left.size.toLong() + right.size.toLong()) * 4L
    }

    private val segmentCacheLock = Any()
    private val segmentCache = LinkedHashMap<String, CachedSegmentPcm>(64, 0.75f, true)
    private var segmentCacheBytes: Long = 0L
    private val maxSegmentCacheBytes: Long = 24L * 1024L * 1024L

    fun getCachedSegment(segment: VocalSegmentSpec): RenderedVocalPhraseResult? {
        val memHit = synchronized(segmentCacheLock) {
            segmentCache[segment.synthHash]?.let { hit ->
                RenderedVocalPhraseResult(
                    startBeat = segment.startBeat,
                    bpm = hit.bpm,
                    sampleRate = hit.sampleRate,
                    left = hit.left,
                    right = hit.right,
                    engineSummary = hit.engineSummary
                )
            }
        }
        if (memHit != null) return memHit
        return readDiskCachedSegment(segment)
    }

    private fun putCachedSegment(synthHash: String, result: RenderedVocalPhraseResult) {
        val entry = CachedSegmentPcm(
            bpm = result.bpm,
            sampleRate = result.sampleRate,
            left = result.left,
            right = result.right,
            engineSummary = result.engineSummary
        )
        synchronized(segmentCacheLock) {
            segmentCache.remove(synthHash)?.let { segmentCacheBytes -= it.approxBytes }
            segmentCache[synthHash] = entry
            segmentCacheBytes += entry.approxBytes
            val it = segmentCache.entries.iterator()
            while (segmentCacheBytes > maxSegmentCacheBytes && it.hasNext()) {
                val oldest = it.next()
                if (oldest.key == synthHash) break
                segmentCacheBytes -= oldest.value.approxBytes
                it.remove()
            }
        }
    }

    fun trimSegmentCache(targetMaxBytes: Long = 16L * 1024L * 1024L) {
        synchronized(segmentCacheLock) {
            val it = segmentCache.entries.iterator()
            while (segmentCacheBytes > targetMaxBytes && it.hasNext()) {
                val oldest = it.next()
                segmentCacheBytes -= oldest.value.approxBytes
                it.remove()
            }
        }
    }

    fun listInstalledVocoders(): List<InstalledDiffSingerVocoder> =
        diffSingerEngine.listInstalledVocoders(sharedVocodersDir)

    fun deleteVocoder(vocoderId: String): Boolean {
        val target = File(sharedVocodersDir, vocoderId)
        val onnxFile = File(sharedVocodersDir, "$vocoderId.onnx")
        diffSingerEngine.closeAllSessions()
        return when {
            target.exists() -> target.deleteRecursively()
            onnxFile.exists() -> onnxFile.delete()
            else -> false
        }
    }

    fun closeOnnxSessions() {
        diffSingerEngine.closeAllSessions()
    }

    fun closeOnnxSessionsIfIdle(): Boolean = diffSingerEngine.closeAllSessionsIfIdle()

    suspend fun scanVoicebanks(): List<OpenUtauVoicebank> = withContext(Dispatchers.IO) {
        val localDiffSinger = mutableListOf<OpenUtauVoicebank>()
        val localOther = mutableListOf<OpenUtauVoicebank>()

        voicebanksRoot.listFiles()?.sortedBy { it.name.lowercase() }?.forEach { dir ->
            if (!dir.isDirectory || dir.name.startsWith("_")) return@forEach
            val vb = inspectVoicebankDirectory(dir) ?: return@forEach
            if (vb.backend == VocalBackendKind.OPENUTAU_DIFFSINGER) {
                localDiffSinger.add(vb)
            } else {
                localOther.add(vb)
            }
        }

        val localDiffNames = localDiffSinger.map { it.name.trim().lowercase() }.toSet()
        val remoteOnly = remotePcVoicebanks.filter { rvb ->
            rvb.name.trim().lowercase() !in localDiffNames
        }

        buildList(localDiffSinger.size + remoteOnly.size + localOther.size + OpenUtauBuiltinVoicebanks.bundled.size) {
            addAll(localDiffSinger)
            addAll(remoteOnly)
            addAll(localOther)
            addAll(OpenUtauBuiltinVoicebanks.bundled)
        }
    }

    suspend fun listAllVoicebanks(): List<OpenUtauVoicebank> = scanVoicebanks()

    private fun inspectVoicebankDirectory(dir: File): OpenUtauVoicebank? {
        // Unwrap single nested folder if zip had a wrapper directory
        val actualRoot = resolveEffectiveRoot(dir)
        val charYaml = loadCharacterYaml(actualRoot)
        val charFile = File(actualRoot, "character.txt")
        val charMeta = if (charFile.exists()) {
            OpenUtauOtoParser.parseCharacterTxt(readTextSmartEncoding(charFile, charYaml.textFileEncoding))
        } else emptyMap()

        val dsConfig = findFileRecursive(actualRoot, "dsconfig.yaml", maxDepth = 3)
        val hasOnnx = actualRoot.walkTopDown().maxDepth(4).any { it.isFile && it.extension.equals("onnx", ignoreCase = true) }
        val otoFiles = actualRoot.walkTopDown().maxDepth(4).filter { it.isFile && it.name.equals("oto.ini", ignoreCase = true) }.toList()

        val backend = when {
            dsConfig != null || hasOnnx -> VocalBackendKind.OPENUTAU_DIFFSINGER
            otoFiles.isNotEmpty() -> VocalBackendKind.OPENUTAU_UTAU
            else -> return null
        }

        var totalOto = 0
        if (backend == VocalBackendKind.OPENUTAU_UTAU) {
            val entries = loadOtoEntries(actualRoot)
            totalOto = entries.size
        }

        val name = charMeta["name"] ?: charYaml.name ?: actualRoot.name
        val author = charMeta["author"] ?: if (backend == VocalBackendKind.OPENUTAU_DIFFSINGER) "OpenUtau DiffSinger" else "OpenUtau UTAU"
        val lang = detectLanguageHint(charMeta, dsConfig, totalOto)

        return OpenUtauVoicebank(
            id = "vb_${dir.name}",
            name = name,
            author = author,
            language = lang,
            backend = backend,
            rootDir = actualRoot.absolutePath,
            otoCount = totalOto,
            builtInProfileIndex = 0,
            accentHex = if (backend == VocalBackendKind.OPENUTAU_DIFFSINGER) 0xFFA596C4L else 0xFFD492B4L,
            isBundled = false
        )
    }

    private fun resolveEffectiveRoot(dir: File): File {
        var cur = dir
        repeat(2) {
            val hasMarker = File(cur, "character.txt").exists() ||
                File(cur, "oto.ini").exists() ||
                File(cur, "dsconfig.yaml").exists()
            if (hasMarker) return cur
            val subDirs = cur.listFiles()?.filter { it.isDirectory && !it.name.startsWith("__MACOSX") }.orEmpty()
            val files = cur.listFiles()?.filter { it.isFile }.orEmpty()
            if (subDirs.size == 1 && files.isEmpty()) {
                cur = subDirs.first()
            } else {
                return cur
            }
        }
        return cur
    }

    private fun detectLanguageHint(charMeta: Map<String, String>, dsConfig: File?, otoCount: Int): String {
        val desc = (charMeta["description"].orEmpty() + " " + charMeta["name"].orEmpty()).lowercase()
        if (dsConfig != null) {
            val txt = runCatching { dsConfig.readText(Charsets.UTF_8).lowercase() }.getOrDefault("")
            if (txt.contains("zh") || txt.contains("mandarin") || txt.contains("pinyin")) return "DiffSinger · ZH"
            if (txt.contains("ja") || txt.contains("jp")) return "DiffSinger · JA"
            if (txt.contains("en")) return "DiffSinger · EN"
            return "DiffSinger · ONNX"
        }
        return when {
            desc.contains("zh") || desc.contains("中文") || desc.contains("cvvc") -> "UTAU · ZH ($otoCount)"
            desc.contains("jp") || desc.contains("vcv") || desc.contains("連続音") -> "UTAU · JA ($otoCount)"
            else -> "UTAU ($otoCount oto)"
        }
    }

    /**
     * Imports a standard OpenUtau / UTAU `.zip` voicebank, an OpenUtau `.oudep` / `.zip` neural vocoder
     * (`vocoder.yaml` + `model.onnx`), OR a standalone shared vocoder `.onnx` file.
     * Streams directly through disk so 300–500 MB DiffSinger voicebanks NEVER OOM Java heap!
     */
    suspend fun importVoicebankOrVocoder(inputStream: InputStream, originalFileName: String): OpenUtauVoicebank? =
        withContext(Dispatchers.IO) {
            if (originalFileName.endsWith(".onnx", ignoreCase = true)) {
                val cleanName = originalFileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val dst = File(sharedVocodersDir, cleanName)
                dst.outputStream().use { out -> inputStream.copyTo(out, bufferSize = 32768) }
                return@withContext null
            }

            val tmpZip = File(appCacheDir, "import_${System.nanoTime()}.zip")
            try {
                tmpZip.outputStream().use { out -> inputStream.copyTo(out, bufferSize = 65536) }
                installArchiveFile(tmpZip, originalFileName, forceVocoder = originalFileName.endsWith(".oudep", true))
            } finally {
                runCatching { tmpZip.delete() }
            }
        }

    /**
     * Downloads an OpenUtau DiffSinger voicebank (`.zip`) or neural vocoder (`.oudep` / `.zip` / `.onnx`)
     * with automatic multi-hop redirect handling, optional mirror fallback, and streaming disk extraction.
     */
    suspend fun downloadAndInstallPackage(
        primaryUrl: String,
        mirrorUrl: String = "",
        fileName: String,
        isVocoder: Boolean,
        onProgress: (downloadedBytes: Long, totalBytes: Long, stage: String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        val urls = listOf(primaryUrl, mirrorUrl).filter { it.isNotBlank() }
        if (urls.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Empty URL"))

        var lastError: Throwable? = null
        for ((idx, urlStr) in urls.withIndex()) {
            val tmpFile = File(appCacheDir, "dl_${System.nanoTime()}_${fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")}")
            try {
                onProgress(0L, -1L, if (idx == 0) "正在连接服务器…" else "切换镜像下载…")
                downloadFileWithRedirects(urlStr, tmpFile) { dl, tot ->
                    onProgress(dl, tot, "正在下载…")
                }
                if (fileName.endsWith(".onnx", true)) {
                    onProgress(tmpFile.length(), tmpFile.length(), "正在安装声码器…")
                    val dst = File(sharedVocodersDir, fileName.replace(Regex("[^A-Za-z0-9._-]"), "_"))
                    tmpFile.copyTo(dst, overwrite = true)
                    return@withContext Result.success(dst.nameWithoutExtension)
                }
                onProgress(tmpFile.length(), tmpFile.length(), "正在解压安装…")
                val vb = installArchiveFile(tmpFile, fileName, forceVocoder = isVocoder || fileName.endsWith(".oudep", true))
                if (isVocoder || fileName.endsWith(".oudep", true)) {
                    return@withContext Result.success(fileName.substringBeforeLast('.'))
                }
                if (vb != null) {
                    return@withContext Result.success(vb.name)
                }
                lastError = IllegalStateException("Archive is not a valid OpenUtau DiffSinger/UTAU voicebank or vocoder")
            } catch (t: Throwable) {
                Log.w(TAG, "Download attempt failed ($urlStr): ${t.message}")
                lastError = t
            } finally {
                runCatching { tmpFile.delete() }
            }
        }
        Result.failure(lastError ?: IllegalStateException("Download failed"))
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
                readTimeout = 45_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "IridesWave-DAW/0.4.0 (OpenUtau-Compatible)")
                setRequestProperty("Accept", "*/*")
            }
            val code = conn.responseCode
            if (code in 301..308 && code != 304) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IllegalStateException("HTTP $code without Location")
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

    private fun installArchiveFile(zipFile: File, originalFileName: String, forceVocoder: Boolean): OpenUtauVoicebank? {
        val base = originalFileName.substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9_\\-\\u4E00-\\u9FFF]"), "_")
            .take(48)
            .ifBlank { "pkg_${System.currentTimeMillis()}" }

        val stageDir = File(appCacheDir, "stage_${System.nanoTime()}").apply { mkdirs() }
        try {
            val extracted = extractZipFileSafe(zipFile, stageDir, Charsets.UTF_8) ||
                extractZipFileSafe(zipFile, stageDir, Charset.forName("Shift_JIS")) ||
                runCatching { extractZipFileSafe(zipFile, stageDir, Charset.forName("GBK")) }.getOrDefault(false)
            if (!extracted) return null

            val hasVocoderYaml = findFileRecursive(stageDir, "vocoder.yaml", maxDepth = 4) != null
            val hasDsConfig = findFileRecursive(stageDir, "dsconfig.yaml", maxDepth = 4) != null
            val hasOto = findFileRecursive(stageDir, "oto.ini", maxDepth = 4) != null

            if (forceVocoder || (hasVocoderYaml && !hasDsConfig && !hasOto)) {
                val targetVocDir = File(sharedVocodersDir, base)
                if (targetVocDir.exists()) targetVocDir.deleteRecursively()
                stageDir.copyRecursively(targetVocDir, overwrite = true)
                diffSingerEngine.closeAllSessions()
                return null
            }

            val targetDir = File(voicebanksRoot, base)
            if (targetDir.exists()) targetDir.deleteRecursively()
            stageDir.copyRecursively(targetDir, overwrite = true)
            val vb = inspectVoicebankDirectory(targetDir)
            if (vb == null) {
                // Check if it was actually a bare vocoder onnx inside a zip
                val bareOnnx = targetDir.walkTopDown().maxDepth(3).firstOrNull {
                    it.isFile && it.extension.equals("onnx", true) &&
                        (it.name.contains("hifigan", true) || it.name.contains("vocoder", true) || it.name.contains("nsf", true))
                }
                if (bareOnnx != null) {
                    val vDir = File(sharedVocodersDir, base)
                    if (vDir.exists()) vDir.deleteRecursively()
                    targetDir.copyRecursively(vDir, overwrite = true)
                }
                targetDir.deleteRecursively()
            }
            return vb
        } finally {
            runCatching { stageDir.deleteRecursively() }
        }
    }

    private fun extractZipFileSafe(zipFile: File, targetDir: File, charset: Charset): Boolean {
        return runCatching {
            val canonicalRoot = targetDir.canonicalPath
            var count = 0
            ZipInputStream(BufferedInputStream(FileInputStream(zipFile), 65536), charset).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val name = entry.name.replace('\\', '/').trimStart('/')
                    if (name.isEmpty() || name.contains("..") || name.startsWith("__MACOSX/")) {
                        zis.closeEntry()
                        continue
                    }
                    val outFile = File(targetDir, name)
                    if (!outFile.canonicalPath.startsWith(canonicalRoot)) {
                        zis.closeEntry()
                        continue
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        outFile.outputStream().use { fos -> zis.copyTo(fos, bufferSize = 32768) }
                        count++
                    }
                    zis.closeEntry()
                }
            }
            count > 0
        }.getOrDefault(false)
    }

    fun deleteVoicebank(vb: OpenUtauVoicebank): Boolean {
        if (vb.isBundled || vb.rootDir.isBlank()) return false
        val dir = File(vb.rootDir)
        val rootPath = voicebanksRoot.canonicalPath
        // Delete top-level directory inside voicebanksRoot
        var cur: File? = dir
        while (cur?.parentFile != null && cur.parentFile?.canonicalPath != rootPath) {
            cur = cur.parentFile
        }
        val toDelete = cur ?: return false
        if (toDelete.parentFile?.canonicalPath != rootPath) return false
        otoCache.remove(vb.rootDir)
        prefixMapCache.remove(vb.rootDir)
        charYamlCache.remove(vb.rootDir)
        return toDelete.deleteRecursively()
    }

    private fun loadCharacterYaml(rootDir: File): OpenUtauCharacterYaml {
        val key = rootDir.absolutePath
        charYamlCache[key]?.let { return it }
        val f = File(rootDir, "character.yaml")
        val parsed = if (f.isFile) {
            runCatching { OpenUtauOtoParser.parseCharacterYaml(readTextSmartEncoding(f)) }
                .getOrDefault(OpenUtauCharacterYaml())
        } else {
            OpenUtauCharacterYaml()
        }
        charYamlCache[key] = parsed
        return parsed
    }

    private fun loadPrefixMap(rootDir: File): OpenUtauPrefixMap {
        val key = rootDir.absolutePath
        prefixMapCache[key]?.let { return it }
        val charYaml = loadCharacterYaml(rootDir)
        val merged = LinkedHashMap<Int, com.irideswave.model.OpenUtauPrefixRule>()
        // 1. Base overlay from character.yaml subbanks (if present)
        merged.putAll(charYaml.toPrefixMapOverlay().byMidiPitch)
        // 2. Explicit prefix.map takes precedence over default subbank map
        val pmFile = File(rootDir, "prefix.map")
        if (pmFile.isFile) {
            val parsed = runCatching {
                OpenUtauOtoParser.parsePrefixMap(readTextSmartEncoding(pmFile, charYaml.textFileEncoding))
            }.getOrDefault(OpenUtauPrefixMap())
            merged.putAll(parsed.byMidiPitch)
        }
        val result = OpenUtauPrefixMap(merged)
        prefixMapCache[key] = result
        return result
    }

    private fun loadOtoEntries(rootDir: File): List<OpenUtauOtoEntry> {
        val key = rootDir.absolutePath
        otoCache[key]?.let { return it }
        val charYaml = loadCharacterYaml(rootDir)
        val all = mutableListOf<OpenUtauOtoEntry>()
        rootDir.walkTopDown().maxDepth(4)
            .filter { it.isFile && it.name.equals("oto.ini", ignoreCase = true) }
            .forEach { otoFile ->
                val relDir = otoFile.parentFile?.relativeTo(rootDir)?.path?.replace('\\', '/').orEmpty()
                val text = readTextSmartEncoding(otoFile, charYaml.textFileEncoding)
                all.addAll(OpenUtauOtoParser.parseOtoIni(text, relDir))
            }
        otoCache[key] = all
        return all
    }

    /**
     * T17: Auto-detects UTF-8 (with/without BOM), UTF-16, `character.yaml` `text_file_encoding`,
     * Shift-JIS (Japanese UTAU banks), and GBK/GB18030 (Chinese UTAU banks).
     */
    private fun readTextSmartEncoding(file: File, preferredEncoding: String? = null): String {
        val bytes = file.readBytes()
        if (bytes.isEmpty()) return ""
        // 1. Explicit BOM checks
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, Charsets.UTF_16BE)
        }
        // 2. Strict UTF-8 validation (zero malformed sequences)
        val strictUtf8 = runCatching {
            val dec = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            dec.decode(ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
        if (strictUtf8 != null) return strictUtf8

        // 3. Explicit encoding hint from character.yaml (e.g. shift_jis, gbk, cp932)
        if (!preferredEncoding.isNullOrBlank()) {
            val mappedName = when (preferredEncoding.trim().lowercase()) {
                "shift_jis", "shift-jis", "sjis", "cp932", "ms932" -> "Shift_JIS"
                "gbk", "gb2312", "cp936" -> "GBK"
                "gb18030" -> "GB18030"
                "euc-kr", "cp949" -> "EUC-KR"
                else -> preferredEncoding.trim()
            }
            val hinted = runCatching { String(bytes, Charset.forName(mappedName)) }.getOrNull()
            if (hinted != null && !hinted.contains('\uFFFD')) return hinted
        }

        // 4. Heuristic scoring between Shift_JIS (Japanese Kana+Kanji) and GBK (Chinese Hanzi)
        fun scoreDecoded(s: String, preferKanaBonus: Boolean): Int {
            var score = 0
            for (ch in s) {
                when {
                    ch == '\uFFFD' -> score -= 40
                    ch in '\u3040'..'\u30FF' -> score += if (preferKanaBonus) 8 else 6 // Hiragana/Katakana
                    ch in '\u4E00'..'\u9FFF' -> score += 3 // CJK Unified
                    ch.code in 0x20..0x7E || ch == '\n' || ch == '\r' || ch == '\t' -> score += 1
                    ch.code < 0x20 -> score -= 12
                }
            }
            return score
        }

        val sjis = runCatching { String(bytes, Charset.forName("Shift_JIS")) }.getOrNull()
        val gbk = runCatching { String(bytes, Charset.forName("GBK")) }.getOrNull()
        if (sjis != null && gbk != null) {
            return if (scoreDecoded(sjis, true) >= scoreDecoded(gbk, false)) sjis else gbk
        }
        return sjis ?: gbk ?: String(bytes, Charsets.UTF_8)
    }

    private fun findFileRecursive(root: File, fileName: String, maxDepth: Int = 3): File? =
        root.walkTopDown().maxDepth(maxDepth).firstOrNull { it.isFile && it.name.equals(fileName, ignoreCase = true) }

    /**
     * Renders a single independent phrase segment (checking bounded LRU PCM cache first!)
     * with cooperative cancellation and stage-level progress reporting.
     */
    suspend fun renderSegmentOutcome(
        voicebank: OpenUtauVoicebank,
        segment: VocalSegmentSpec,
        bpm: Double,
        sampleRate: Int = 48000,
        params: VocalExpressionParams = VocalExpressionParams(),
        isCancelled: () -> Boolean = { false },
        onStageProgressFraction: (String, Float) -> Unit = { _, _ -> }
    ): DiffSingerRenderOutcome = withContext(Dispatchers.IO) {
        if (isCancelled()) return@withContext DiffSingerRenderOutcome.Cancelled
        if (voicebank.backend == VocalBackendKind.BUILTIN_FORMANT) {
            return@withContext DiffSingerRenderOutcome.Failed("builtin")
        }
        getCachedSegment(segment)?.let { hit ->
            onStageProgressFraction("缓存命中", 1.0f)
            return@withContext DiffSingerRenderOutcome.Success(hit)
        }

        // Try remote PC Studio DiffSinger offload first when enabled (or mandatory for PC-only cloud voicebanks with empty rootDir)
        val effectiveRemoteHost = remoteVocalHost.ifBlank { discoveredRemoteHost }
        val effectiveRemotePort = if (remoteVocalHost.isNotBlank()) remoteVocalPort else discoveredRemotePort
        val isRemoteOnlyVoicebank = voicebank.rootDir.isEmpty()
        val useRemote = effectiveRemoteHost.isNotBlank() &&
            voicebank.backend == VocalBackendKind.OPENUTAU_DIFFSINGER &&
            (remoteVocalEnabled || isRemoteOnlyVoicebank)
        if (useRemote) {
            if (isCancelled()) return@withContext DiffSingerRenderOutcome.Cancelled
            onStageProgressFraction("云端渲染…", 0.35f)
            val remoteRes = LanBridgeManager.renderVocalSegmentRemote(
                host = effectiveRemoteHost,
                bridgePort = effectiveRemotePort,
                voicebankName = voicebank.name,
                segment = segment,
                bpm = bpm,
                sampleRate = sampleRate,
                params = params
            )
            if (isCancelled()) return@withContext DiffSingerRenderOutcome.Cancelled
            if (remoteRes != null) {
                val aligned = remoteRes.copy(startBeat = segment.startBeat)
                putCachedSegment(segment.synthHash, aligned)
                writeDiskCachedSegment(segment.synthHash, aligned)
                onStageProgressFraction("完成", 1.0f)
                return@withContext DiffSingerRenderOutcome.Success(aligned)
            }
        }
        if (isRemoteOnlyVoicebank) {
            return@withContext DiffSingerRenderOutcome.Failed("PC 云端渲染不可用，请确认电脑已启动 IridesStudioLink")
        }

        val rootDir = File(voicebank.rootDir)
        if (!rootDir.exists()) return@withContext DiffSingerRenderOutcome.Failed("Voicebank directory missing")

        val singleClip = listOf(segment.syntheticClip)
        val outcome = when (voicebank.backend) {
            VocalBackendKind.OPENUTAU_UTAU -> {
                if (isCancelled()) return@withContext DiffSingerRenderOutcome.Cancelled
                val absNotes = collectAbsoluteNotes(singleClip)
                if (absNotes.isEmpty()) return@withContext DiffSingerRenderOutcome.Failed("No notes")
                onStageProgressFraction("UTAU TD-PSOLA 合成渲染…", 0.45f)
                val res = renderUtauPhrase(
                    rootDir = rootDir,
                    clips = singleClip,
                    notes = absNotes,
                    bpm = bpm,
                    sampleRate = sampleRate,
                    params = params
                )
                if (isCancelled()) DiffSingerRenderOutcome.Cancelled
                else if (res != null) {
                    onStageProgressFraction("完成", 1.0f)
                    DiffSingerRenderOutcome.Success(res.copy(startBeat = segment.startBeat))
                } else DiffSingerRenderOutcome.Failed("UTAU render empty")
            }
            VocalBackendKind.OPENUTAU_DIFFSINGER -> {
                diffSingerEngine.renderTrackPhrase(
                    rootDir = rootDir,
                    bankName = voicebank.name,
                    sharedVocodersDir = sharedVocodersDir,
                    clips = singleClip,
                    bpm = bpm,
                    targetSampleRate = sampleRate,
                    params = params,
                    isCancelled = isCancelled,
                    onStageProgressFraction = onStageProgressFraction
                )
            }
            VocalBackendKind.BUILTIN_FORMANT -> DiffSingerRenderOutcome.Failed("builtin")
        }
        if (outcome is DiffSingerRenderOutcome.Success) {
            val aligned = outcome.result.copy(startBeat = segment.startBeat)
            putCachedSegment(segment.synthHash, aligned)
            writeDiskCachedSegment(segment.synthHash, aligned)
            DiffSingerRenderOutcome.Success(aligned)
        } else {
            outcome
        }
    }

    /**
     * Unified Dual-Backend Phrase Renderer:
     *  - Routes `OPENUTAU_UTAU` to the concatenative `oto.ini` + `.wav` Hann-PSOLA resampler.
     *  - Routes `OPENUTAU_DIFFSINGER` to ONNX Runtime Mobile (`acoustic.onnx` + `vocoder.onnx`).
     *  - Returns `null` for `BUILTIN_FORMANT` (which synthesizes directly in real-time C++17)
     *    or if an imported DiffSinger bank is missing its vocoder model (graceful fallback to real-time formant!).
     */
    suspend fun renderTrackPhraseOutcome(
        voicebank: OpenUtauVoicebank,
        clips: List<MidiClipModel>,
        bpm: Double,
        sampleRate: Int = 48000,
        params: VocalExpressionParams = VocalExpressionParams(),
        onStageProgress: (String) -> Unit = {}
    ): DiffSingerRenderOutcome = withContext(Dispatchers.IO) {
        if (voicebank.backend == VocalBackendKind.BUILTIN_FORMANT) {
            return@withContext DiffSingerRenderOutcome.Failed("builtin")
        }
        if (voicebank.rootDir.isEmpty()) {
            return@withContext DiffSingerRenderOutcome.Failed("PC 云端渲染不可用，请确认电脑已启动 IridesStudioLink")
        }
        val rootDir = File(voicebank.rootDir)
        if (!rootDir.exists()) return@withContext DiffSingerRenderOutcome.Failed("Voicebank directory missing")

        when (voicebank.backend) {
            VocalBackendKind.OPENUTAU_UTAU -> {
                val absNotes = collectAbsoluteNotes(clips)
                if (absNotes.isEmpty()) return@withContext DiffSingerRenderOutcome.Failed("No notes")
                onStageProgress("UTAU TD-PSOLA 合成渲染…")
                val res = renderUtauPhrase(
                    rootDir = rootDir,
                    clips = clips,
                    notes = absNotes,
                    bpm = bpm,
                    sampleRate = sampleRate,
                    params = params
                )
                if (res != null) DiffSingerRenderOutcome.Success(res) else DiffSingerRenderOutcome.Failed("UTAU render empty")
            }
            VocalBackendKind.OPENUTAU_DIFFSINGER -> {
                diffSingerEngine.renderTrackPhrase(
                    rootDir = rootDir,
                    bankName = voicebank.name,
                    sharedVocodersDir = sharedVocodersDir,
                    clips = clips,
                    bpm = bpm,
                    targetSampleRate = sampleRate,
                    params = params,
                    onStageProgress = onStageProgress
                )
            }
            VocalBackendKind.BUILTIN_FORMANT -> DiffSingerRenderOutcome.Failed("builtin")
        }
    }

    suspend fun renderTrackPhrase(
        voicebank: OpenUtauVoicebank,
        clips: List<MidiClipModel>,
        bpm: Double,
        sampleRate: Int = 48000,
        vibratoDepth: Float = 0.3f,
        vibratoRateHz: Float = 5.4f,
        genderShift: Float = 0f,
        params: VocalExpressionParams = VocalExpressionParams(
            gender = genderShift,
            vibratoDepth = vibratoDepth,
            vibratoRateHz = vibratoRateHz
        ),
        onStageProgress: (String) -> Unit = {}
    ): RenderedVocalPhraseResult? {
        return when (val out = renderTrackPhraseOutcome(voicebank, clips, bpm, sampleRate, params, onStageProgress)) {
            is DiffSingerRenderOutcome.Success -> out.result
            else -> null
        }
    }

    private data class AbsVocalNote(
        val startBeat: Double,
        val durationBeats: Double,
        val pitch: Int,
        val velocity: Float,
        val lyric: String
    )

    private fun collectAbsoluteNotes(clips: List<MidiClipModel>): List<AbsVocalNote> {
        val out = mutableListOf<AbsVocalNote>()
        for (clip in clips) {
            if (clip.muted || clip.isAudioClip) continue
            for (n in ClipArrangementOps.unrollClipNotes(clip)) {
                out.add(
                    AbsVocalNote(
                        startBeat = clip.startBeat + n.startBeat,
                        durationBeats = n.durationBeats,
                        pitch = n.pitch,
                        velocity = n.velocity,
                        lyric = n.lyric
                    )
                )
            }
        }
        return out.sortedBy { it.startBeat }
    }

    // =========================================================================
    // Backend A: OpenUtau / UTAU Concatenative oto.ini + .frq + Formant-Preserving TD-PSOLA
    // =========================================================================
    private data class UtauFrqData(
        val samplesPerFrq: Int,
        val avgFrqHz: Double,
        val frameF0Hz: DoubleArray,
        val frameAmp: DoubleArray
    )

    private fun renderUtauPhrase(
        rootDir: File,
        clips: List<MidiClipModel>,
        notes: List<AbsVocalNote>,
        bpm: Double,
        sampleRate: Int,
        params: VocalExpressionParams
    ): RenderedVocalPhraseResult? {
        val otoEntries = loadOtoEntries(rootDir)
        if (otoEntries.isEmpty()) return null
        val prefixMap = loadPrefixMap(rootDir)
        val byAlias = LinkedHashMap<String, OpenUtauOtoEntry>(otoEntries.size * 2)
        for (entry in otoEntries) {
            val k = entry.alias.lowercase()
            if (k.isNotEmpty() && !byAlias.containsKey(k)) {
                byAlias[k] = entry
            }
        }

        val safeBpm = bpm.coerceIn(40.0, 240.0)
        val secPerBeat = 60.0 / safeBpm
        val firstBeat = notes.minOf { it.startBeat }
        val lastEndBeat = notes.maxOf { it.startBeat + it.durationBeats }
        val totalSec = ((lastEndBeat - firstBeat) * secPerBeat + 0.45).coerceIn(0.2, 300.0)
        val totalFrames = (totalSec * sampleRate).toInt().coerceAtLeast(1)
        val outMono = FloatArray(totalFrames)

        // Collect Piano Roll expression lanes for UTAU pitch bend, dynamics, vibrato, and gender/formant
        val envPitchBend = collectUnrolledEnvelope(clips, EnvelopeParamType.PITCH_BEND)
        val envDynamics = collectUnrolledEnvelope(clips, EnvelopeParamType.VOCAL_DYNAMICS)
        val envVibrato = collectUnrolledEnvelope(clips, EnvelopeParamType.VOCAL_VIBRATO)
        val envVibRate = collectUnrolledEnvelope(clips, EnvelopeParamType.VOCAL_VIB_RATE)
        val envGender = collectUnrolledEnvelope(clips, EnvelopeParamType.VOCAL_GENDER)

        val wavCache = HashMap<String, Pair<Int, FloatArray>?>()
        val frqCache = HashMap<String, UtauFrqData?>()

        var prevVowelChar = "-"
        var prevEndBeat = Double.NEGATIVE_INFINITY
        var renderedCount = 0

        for (noteIdx in notes.indices) {
            val note = notes[noteIdx]
            val gapFromPrevBeats = if (prevEndBeat.isFinite()) note.startBeat - prevEndBeat else Double.POSITIVE_INFINITY
            val effectivePrevVowel = if (gapFromPrevBeats > 0.25) "-" else prevVowelChar

            val rawTrim = note.lyric.trim()
            val isContinuation = rawTrim.isEmpty() || rawTrim == "-" || rawTrim == "+" || rawTrim == "ー"
            val ph = OpenUtauPhonemizer.analyze(
                if (isContinuation) effectivePrevVowel.takeIf { it != "-" } ?: "a" else rawTrim
            )
            val candidates = OpenUtauPhonemizer.resolveUtauAliasCandidates(
                lyric = note.lyric,
                prevVowelChar = effectivePrevVowel,
                midiPitch = note.pitch,
                prefixMap = prefixMap
            )
            val matched = candidates.firstNotNullOfOrNull { byAlias[it] }
                ?: otoEntries.firstOrNull()
                ?: continue

            prevVowelChar = vowelIdToChar(ph.vowelEndId)
            prevEndBeat = note.startBeat + note.durationBeats

            val wavFile = File(rootDir, matched.wavRelativePath)
            val wavKey = wavFile.absolutePath
            val pcm = wavCache.getOrPut(wavKey) { readWavMonoNormalized(wavFile) } ?: continue
            val srcSr = pcm.first
            val rawSamples = pcm.second
            if (rawSamples.size < 64) continue

            // Parse UTAU oto.ini regions in source sample rate
            val offsetSrc = ((matched.offsetMs / 1000.0) * srcSr).toInt().coerceIn(0, rawSamples.lastIndex)
            val endSrc = if (matched.cutoffMs < 0.0) {
                (offsetSrc + ((-matched.cutoffMs) / 1000.0) * srcSr).toInt().coerceIn(offsetSrc + 32, rawSamples.size)
            } else {
                (rawSamples.size - (matched.cutoffMs / 1000.0) * srcSr).toInt().coerceIn(offsetSrc + 32, rawSamples.size)
            }
            val consonantSrc = ((matched.consonantMs / 1000.0) * srcSr).toInt().coerceIn(0, max(0, (endSrc - offsetSrc) * 3 / 4))
            val preuttSec = (matched.preutteranceMs / 1000.0).coerceIn(0.0, 0.25)
            val overlapSec = (matched.overlapMs / 1000.0).coerceIn(0.0, 0.16)

            // Determine source fundamental frequency: prefer UTAU .frq file, fall back to YIN estimator
            val frqData = frqCache.getOrPut(wavKey) { readUtauFrqFile(wavFile) }
            val srcF0 = resolveFrqPitchHz(frqData, offsetSrc + consonantSrc, endSrc)
                ?: estimateSamplePitchYinHz(rawSamples, offsetSrc + consonantSrc, endSrc, srcSr)

            // Extract active [offsetSrc, endSrc) region and resample to target sampleRate once
            val sliceSrc = rawSamples.copyOfRange(offsetSrc, endSrc)
            val clipBuf = if (srcSr == sampleRate) sliceSrc else resampleLinear(sliceSrc, srcSr, sampleRate)
            if (clipBuf.size < 48) continue
            val consonantLen = ((consonantSrc.toDouble() / srcSr) * sampleRate).roundToInt()
                .coerceIn(0, max(0, clipBuf.size - 32))

            // Compute note timing in output buffer honoring preutterance and next-note overlap
            val nextNote = notes.getOrNull(noteIdx + 1)
            val nextGapSec = if (nextNote != null) ((nextNote.startBeat - (note.startBeat + note.durationBeats)) * secPerBeat) else 1.0
            val tailExtendSec = if (nextGapSec < 0.05) 0.035 else 0.045

            val noteStartSec = ((note.startBeat - firstBeat) * secPerBeat - preuttSec).coerceAtLeast(0.0)
            val noteDurSec = (note.durationBeats * secPerBeat + preuttSec + tailExtendSec).coerceIn(0.045, 20.0)
            val outStart = (noteStartSec * sampleRate).roundToInt().coerceIn(0, totalFrames - 1)
            val outLen = (noteDurSec * sampleRate).roundToInt().coerceAtMost(totalFrames - outStart)
            if (outLen <= 24) continue

            val noteMono = renderUtauNoteTdPsola(
                clipBuf = clipBuf,
                consonantLen = consonantLen,
                srcF0Hz = srcF0,
                outLen = outLen,
                outStartSample = outStart,
                firstBeat = firstBeat,
                secPerBeat = secPerBeat,
                sampleRate = sampleRate,
                baseMidiPitch = note.pitch,
                params = params,
                envPitchBend = envPitchBend,
                envVibrato = envVibrato,
                envVibRate = envVibRate,
                envGender = envGender
            )

            // Crossfade / overlap envelope honoring oto.ini overlapMs
            val isLegatoEntry = gapFromPrevBeats <= 0.12 && noteIdx > 0
            val fadeInSec = if (isLegatoEntry && overlapSec > 0.004) overlapSec else max(0.010, overlapSec * 0.5)
            val fadeInLen = min(outLen / 3, (fadeInSec * sampleRate).roundToInt()).coerceAtLeast(12)
            val fadeOutSec = if (nextGapSec < 0.05) 0.032 else 0.042
            val fadeOutLen = min(outLen / 3, (fadeOutSec * sampleRate).roundToInt()).coerceAtLeast(16)
            val gainBase = (note.velocity.coerceIn(0.15f, 1.0f) * params.gain.coerceIn(0.25f, 2.0f) * 0.85f)

            for (i in 0 until outLen) {
                val envIn = if (i < fadeInLen) (0.5f - 0.5f * cos(PI * i / fadeInLen).toFloat()) else 1f
                val envOut = if (i >= outLen - fadeOutLen) {
                    (0.5f - 0.5f * cos(PI * (outLen - 1 - i) / fadeOutLen).toFloat())
                } else 1f
                val dynScale = if (envDynamics.isNotEmpty()) {
                    val songBeat = firstBeat + (outStart + i).toDouble() / (sampleRate * secPerBeat)
                    val d = sampleUtauCurve(envDynamics, songBeat) ?: 0.72f
                    (0.25f + d * 1.15f).coerceIn(0.15f, 1.55f)
                } else 1f
                outMono[outStart + i] += noteMono[i] * envIn * envOut * gainBase * dynScale
            }
            renderedCount++
        }

        if (renderedCount == 0) return null
        val left = FloatArray(totalFrames) { kotlin.math.tanh(outMono[it].toDouble()).toFloat() }
        val right = left
        return RenderedVocalPhraseResult(
            startBeat = firstBeat,
            bpm = safeBpm,
            sampleRate = sampleRate,
            left = left,
            right = right,
            engineSummary = "OpenUtau UTAU TD-PSOLA ($renderedCount notes)"
        )
    }

    /**
     * Formant-preserving TD-PSOLA synthesis for a single UTAU note:
     *  - Preserves unvoiced/transient consonant region `[0, consonantLen)` at natural speed.
     *  - Extracts pitch-synchronous Hann grains across voiced vowel region `[consonantLen, clipBuf.size)`.
     *  - Shifts pitch via synthesis epoch spacing (`synPeriod`) while independently scaling vocal-tract
     *    formants via `gender` (`grainStep`) without altering pitch!
     *  - Smoothly ping-pong loops interior vowel pitch marks for arbitrary sustained note durations.
     */
    private fun renderUtauNoteTdPsola(
        clipBuf: FloatArray,
        consonantLen: Int,
        srcF0Hz: Double,
        outLen: Int,
        outStartSample: Int,
        firstBeat: Double,
        secPerBeat: Double,
        sampleRate: Int,
        baseMidiPitch: Int,
        params: VocalExpressionParams,
        envPitchBend: List<Pair<Double, Float>>,
        envVibrato: List<Pair<Double, Float>>,
        envVibRate: List<Pair<Double, Float>>,
        envGender: List<Pair<Double, Float>>
    ): FloatArray {
        val out = FloatArray(outLen)
        val safeSrcF0 = srcF0Hz.coerceIn(70.0, 900.0)
        val srcPeriod = (sampleRate.toDouble() / safeSrcF0).coerceIn(sampleRate / 900.0, sampleRate / 65.0)
        val vowelStart = consonantLen.coerceIn(0, max(0, clipBuf.size - 32))
        val vowelLen = clipBuf.size - vowelStart

        // 1. Copy natural consonant onset up to vowelStart (with short blend tail into vowel)
        val blendLen = min(min(consonantLen, outLen - consonantLen), (0.012 * sampleRate).roundToInt()).coerceAtLeast(0)
        val consCopyEnd = min(consonantLen + blendLen, min(clipBuf.size, outLen))
        for (i in 0 until consCopyEnd) {
            val w = if (i >= consonantLen && blendLen > 0) {
                0.5f + 0.5f * cos(PI * (i - consonantLen) / blendLen).toFloat()
            } else 1f
            out[i] = clipBuf[i] * w
        }
        if (consonantLen >= outLen - 4 || vowelLen < 32) return out

        // 2. Locate pitch-synchronous analysis marks across the voiced vowel region
        val marks = findPitchMarks(clipBuf, vowelStart, clipBuf.size, srcPeriod)
        if (marks.isEmpty()) return out

        // Compute interior loop bounds for sustained vowels (skip edges to avoid boundary clicks)
        val loopStartIdx = min(marks.size - 1, max(0, (marks.size * 0.15).toInt()))
        val loopEndIdx = max(loopStartIdx, min(marks.size - 1, (marks.size * 0.85).toInt()))
        val loopSpan = max(1, loopEndIdx - loopStartIdx)

        val vowelOut = FloatArray(outLen)
        val weightOut = FloatArray(outLen)
        val halfWin = srcPeriod.roundToInt().coerceIn(20, (sampleRate / 45).coerceAtLeast(32))

        var synPos = vowelStart.toDouble()
        var analysisMarkPos = 0.0
        var vibPhase = 0.0
        var prevSynPos = synPos

        val invSampleRate = 1.0 / sampleRate.toDouble()
        val invSamplesPerBeat = 1.0 / (sampleRate.toDouble() * secPerBeat)

        while (synPos < outLen + halfWin * 0.5) {
            val centerOut = synPos.roundToInt()
            val tSec = (synPos - vowelStart).coerceAtLeast(0.0) * invSampleRate
            val songBeat = firstBeat + (outStartSample + synPos) * invSamplesPerBeat

            val bendSemis = if (envPitchBend.isNotEmpty()) {
                sampleUtauCurve(envPitchBend, songBeat)?.let { (it - 0.5f) * 24f } ?: 0f
            } else 0f
            val vibDepth = if (envVibrato.isNotEmpty()) {
                sampleUtauCurve(envVibrato, songBeat) ?: params.vibratoDepth
            } else params.vibratoDepth
            val vibRate = if (envVibRate.isNotEmpty()) {
                sampleUtauCurve(envVibRate, songBeat)?.let { 3.5f + it * 4.0f } ?: params.vibratoRateHz
            } else params.vibratoRateHz
            val genderVal = if (envGender.isNotEmpty()) {
                sampleUtauCurve(envGender, songBeat)?.let { (it - 0.5f) * 2f } ?: params.gender
            } else params.gender

            val dtSec = (synPos - prevSynPos).coerceAtLeast(0.0) * invSampleRate
            vibPhase += 2.0 * PI * vibRate * dtSec
            prevSynPos = synPos

            val vibRamp = ((tSec - 0.18) / 0.28).coerceIn(0.0, 1.0)
            val vibSemis = sin(vibPhase) * vibDepth * 0.44 * vibRamp
            val targetMidi = (baseMidiPitch + bendSemis + vibSemis).coerceIn(28.0, 104.0)
            val targetF0 = 440.0 * 2.0.pow((targetMidi - 69.0) / 12.0)
            val synPeriod = (sampleRate.toDouble() / targetF0).coerceIn(sampleRate / 1200.0, sampleRate / 55.0)

            // Gender controls formant scaling independently of pitch (+gender -> deeper formants, -gender -> brighter)
            val formantStep = 2.0.pow(-genderVal.coerceIn(-1f, 1f) * 0.22)

            // Map continuous analysisMarkPos to pitch mark index with smooth ping-pong sustain
            val markIdx = if (analysisMarkPos < marks.size) {
                analysisMarkPos.toInt().coerceIn(0, marks.lastIndex)
            } else if (loopSpan <= 1) {
                loopStartIdx
            } else {
                val over = (analysisMarkPos - loopStartIdx) % (loopSpan * 2.0)
                val rel = if (over < loopSpan) over else (2.0 * loopSpan - over)
                (loopStartIdx + rel.roundToInt()).coerceIn(loopStartIdx, loopEndIdx)
            }
            val srcCenter = marks[markIdx].toDouble()

            // Overlap-add Hann-windowed grain centered at centerOut
            val kMin = max(-halfWin, consonantLen - centerOut)
            val kMax = min(halfWin, outLen - 1 - centerOut)
            val invHalfWin = PI / halfWin.toDouble()
            for (k in kMin..kMax) {
                val win = (0.5 * (1.0 + cos(k * invHalfWin))).toFloat()
                if (win <= 1e-4f) continue
                val srcPos = srcCenter + k * formantStep
                val sIdx = srcPos.toInt()
                if (sIdx < 0 || sIdx >= clipBuf.lastIndex) continue
                val frac = (srcPos - sIdx).toFloat()
                val sample = clipBuf[sIdx] * (1f - frac) + clipBuf[sIdx + 1] * frac
                val outIdx = centerOut + k
                vowelOut[outIdx] += sample * win
                weightOut[outIdx] += win
            }

            // Advance synthesis by 1 target pitch period, and analysis proportionally to real time
            synPos += synPeriod
            analysisMarkPos += synPeriod / srcPeriod
        }

        // Normalize overlap-add vowel region and crossfade seamlessly from consonant tail
        for (i in consonantLen until outLen) {
            val w = weightOut[i]
            val vSample = if (w > 1e-4f) vowelOut[i] / max(w, 0.55f) else 0f
            val blendIn = if (blendLen > 0 && i < consonantLen + blendLen) {
                0.5f - 0.5f * cos(PI * (i - consonantLen) / blendLen).toFloat()
            } else 1f
            out[i] += vSample * blendIn
        }
        return out
    }

    /**
     * Locates phase-consistent pitch marks across `[start, end)` spaced approximately by `period`.
     */
    private fun findPitchMarks(samples: FloatArray, start: Int, end: Int, period: Double): IntArray {
        val len = end - start
        if (len < 16 || period < 8.0) return intArrayOf(start)
        val marks = ArrayList<Int>((len / period).toInt() + 4)
        val searchRadius = max(4, (period * 0.28).roundToInt())

        // Anchor first mark to strongest positive peak inside first period
        val firstEnd = min(end - 1, start + period.roundToInt())
        var bestPos = start
        var bestVal = Float.NEGATIVE_INFINITY
        for (i in start..firstEnd) {
            if (samples[i] > bestVal) {
                bestVal = samples[i]
                bestPos = i
            }
        }
        marks.add(bestPos)

        var cursor = bestPos.toDouble() + period
        while (cursor < end - 4) {
            val lo = max(marks.last() + max(4, (period * 0.55).roundToInt()), (cursor - searchRadius).roundToInt())
            val hi = min(end - 1, (cursor + searchRadius).roundToInt())
            if (lo > hi) break
            var peakPos = cursor.roundToInt().coerceIn(lo, hi)
            var peakVal = Float.NEGATIVE_INFINITY
            for (i in lo..hi) {
                if (samples[i] > peakVal) {
                    peakVal = samples[i]
                    peakPos = i
                }
            }
            marks.add(peakPos)
            cursor = peakPos.toDouble() + period
        }
        return marks.toIntArray()
    }

    /**
     * Reads standard UTAU `.frq` (`FREQ0003`) fundamental frequency analysis files alongside `.wav`
     * (e.g. `a.wav` -> `a_wav.frq`).
     */
    private fun readUtauFrqFile(wavFile: File): UtauFrqData? {
        val parent = wavFile.parentFile ?: return null
        val nameNoExt = wavFile.nameWithoutExtension
        val ext = wavFile.extension
        val candidates = listOf(
            File(parent, "${nameNoExt}_${ext}.frq"),
            File(parent, "${nameNoExt}_wav.frq"),
            File(parent, "${nameNoExt}.frq")
        )
        val frqFile = candidates.firstOrNull { it.isFile && it.length() >= 40L && it.length() <= 4_000_000L }
            ?: return null
        return runCatching {
            val bytes = frqFile.readBytes()
            if (bytes.size < 40) return null
            val magic = String(bytes, 0, 8, Charsets.US_ASCII)
            if (magic != "FREQ0003") return null
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val samplesPerFrq = bb.getInt(8).coerceIn(32, 4096)
            val avgFrq = bb.getDouble(12)
            val frameCount = bb.getInt(36).coerceIn(0, (bytes.size - 40) / 16)
            val f0s = DoubleArray(frameCount)
            val amps = DoubleArray(frameCount)
            var offset = 40
            for (i in 0 until frameCount) {
                f0s[i] = bb.getDouble(offset)
                amps[i] = bb.getDouble(offset + 8)
                offset += 16
            }
            UtauFrqData(
                samplesPerFrq = samplesPerFrq,
                avgFrqHz = if (avgFrq.isFinite() && avgFrq in 65.0..1100.0) avgFrq else 0.0,
                frameF0Hz = f0s,
                frameAmp = amps
            )
        }.getOrNull()
    }

    private fun resolveFrqPitchHz(frq: UtauFrqData?, startSample: Int, endSample: Int): Double? {
        if (frq == null) return null
        if (frq.frameF0Hz.isNotEmpty()) {
            val fStart = (startSample / frq.samplesPerFrq).coerceIn(0, frq.frameF0Hz.lastIndex)
            val fEnd = (endSample / frq.samplesPerFrq).coerceIn(fStart, frq.frameF0Hz.lastIndex)
            val voiced = ArrayList<Double>(fEnd - fStart + 1)
            for (i in fStart..fEnd) {
                val f0 = frq.frameF0Hz[i]
                if (f0.isFinite() && f0 in 70.0..1050.0) {
                    voiced.add(f0)
                }
            }
            if (voiced.size >= 3) {
                voiced.sort()
                return voiced[voiced.size / 2]
            }
        }
        return frq.avgFrqHz.takeIf { it in 70.0..1050.0 }
    }

    /**
     * YIN fundamental frequency estimator (de Cheveigné & Kawahara 2002) with cumulative mean
     * normalized difference function + parabolic interpolation — eliminates octave errors when
     * `.frq` files are absent.
     */
    private fun estimateSamplePitchYinHz(samples: FloatArray, start: Int, end: Int, sr: Int): Double {
        val avail = min(samples.size, end) - start.coerceAtLeast(0)
        if (avail < 256) return 261.63
        // Analyze from the steady middle of the vowel slice
        val winLen = min(2048, avail)
        val winStart = (start + max(0, (avail - winLen) / 3)).coerceIn(0, samples.size - winLen)
        val halfWin = winLen / 2
        val minLag = (sr / 880).coerceAtLeast(16)
        val maxLag = (sr / 75).coerceAtMost(halfWin - 2)
        if (maxLag <= minLag + 2) return 261.63

        val diff = DoubleArray(maxLag + 1)
        val cmndf = DoubleArray(maxLag + 1)
        cmndf[0] = 1.0
        var runningSum = 0.0

        for (tau in 1..maxLag) {
            var sum = 0.0
            val n = halfWin
            var i = 0
            while (i < n) {
                val d = samples[winStart + i] - samples[winStart + i + tau]
                sum += d * d
                i += 2
            }
            diff[tau] = sum
            runningSum += sum
            cmndf[tau] = if (runningSum > 1e-12) (sum * tau) / runningSum else 1.0
        }

        // First local minimum below strict YIN threshold (0.15)
        var bestTau = -1
        for (tau in minLag until maxLag) {
            if (cmndf[tau] < 0.15 && cmndf[tau] <= cmndf[tau - 1] && cmndf[tau] <= cmndf[tau + 1]) {
                bestTau = tau
                break
            }
        }
        // Fallback: lowest global minimum below relaxed threshold (0.40)
        if (bestTau < 0) {
            var bestVal = 0.40
            for (tau in minLag..maxLag) {
                if (cmndf[tau] < bestVal) {
                    bestVal = cmndf[tau]
                    bestTau = tau
                }
            }
        }
        if (bestTau <= 0) return 261.63

        // Parabolic interpolation around bestTau for sub-sample precision
        val refinedTau = if (bestTau in (minLag + 1) until maxLag) {
            val s0 = cmndf[bestTau - 1]
            val s1 = cmndf[bestTau]
            val s2 = cmndf[bestTau + 1]
            val denom = 2.0 * (s0 - 2.0 * s1 + s2)
            if (abs(denom) > 1e-9) bestTau + ((s0 - s2) / denom).coerceIn(-0.5, 0.5) else bestTau.toDouble()
        } else bestTau.toDouble()

        return (sr.toDouble() / refinedTau).coerceIn(75.0, 880.0)
    }

    private fun collectUnrolledEnvelope(clips: List<MidiClipModel>, param: EnvelopeParamType): List<Pair<Double, Float>> {
        val pts = mutableListOf<Pair<Double, Float>>()
        for (clip in clips.sortedBy { it.startBeat }) {
            if (clip.muted || clip.isAudioClip) continue
            val env = clip.envelopes.firstOrNull { it.param == param } ?: continue
            if (env.points.isEmpty()) continue
            val loopLen = clip.loopLengthBeats.coerceAtLeast(0.25)
            val reps = if (clip.lengthBeats > loopLen + 1e-4) ceil(clip.lengthBeats / loopLen).toInt().coerceIn(1, 64) else 1
            val sorted = env.points.sortedBy { it.beat }
            for (r in 0 until reps) {
                val off = r * loopLen
                for (pt in sorted) {
                    val lb = off + pt.beat
                    if (lb <= clip.lengthBeats + 1e-4) {
                        pts.add((clip.startBeat + lb) to pt.value.coerceIn(0f, 1f))
                    }
                }
            }
        }
        pts.sortBy { it.first }
        return pts
    }

    private fun sampleUtauCurve(pts: List<Pair<Double, Float>>, beat: Double): Float? {
        if (pts.isEmpty()) return null
        if (beat < pts.first().first - 1e-6) return null
        if (beat >= pts.last().first) return pts.last().second
        var lo = 0
        var hi = pts.lastIndex
        while (lo + 1 < hi) {
            val mid = (lo + hi) ushr 1
            if (pts[mid].first <= beat) lo = mid else hi = mid
        }
        val a = pts[lo]
        val b = pts[hi]
        val span = b.first - a.first
        if (span <= 1e-6) return b.second
        val t = ((beat - a.first) / span).toFloat()
        return a.second + (b.second - a.second) * t
    }

    private fun vowelIdToChar(vowelId: Int): String = when (vowelId) {
        1 -> "e"
        2 -> "i"
        3 -> "o"
        4 -> "u"
        5 -> "n"
        6 -> "v"
        7 -> "er"
        else -> "a"
    }

    private fun resampleLinear(input: FloatArray, srcSr: Int, dstSr: Int): FloatArray {
        val ratio = srcSr.toDouble() / dstSr.toDouble()
        val outLen = (input.size / ratio).toInt().coerceAtLeast(1)
        val out = FloatArray(outLen)
        for (i in 0 until outLen) {
            val pos = i * ratio
            val i0 = pos.toInt().coerceIn(0, input.lastIndex)
            val i1 = (i0 + 1).coerceAtMost(input.lastIndex)
            val frac = (pos - i0).toFloat()
            out[i] = input[i0] * (1f - frac) + input[i1] * frac
        }
        return out
    }

    /**
     * Lightweight RIFF PCM WAV reader (16-bit/24-bit/32-bit float mono or stereo -> mono float32).
     */
    private fun readWavMonoNormalized(file: File): Pair<Int, FloatArray>? {
        if (!file.exists() || file.length() < 44L || file.length() > 25_000_000L) return null
        val bytes = file.readBytes()
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (bytes.size < 44) return null
        if (String(bytes, 0, 4) != "RIFF" || String(bytes, 8, 4) != "WAVE") return null

        var pos = 12
        var audioFmt = 1
        var channels = 1
        var sr = 44100
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0

        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4)
            val sz = bb.getInt(pos + 4)
            val body = pos + 8
            if (id == "fmt " && body + 16 <= bytes.size) {
                audioFmt = bb.getShort(body).toInt() and 0xFFFF
                channels = (bb.getShort(body + 2).toInt() and 0xFFFF).coerceAtLeast(1)
                sr = bb.getInt(body + 4).coerceIn(8000, 192000)
                bitsPerSample = bb.getShort(body + 14).toInt() and 0xFFFF
            } else if (id == "data") {
                dataOffset = body
                dataSize = min(sz, bytes.size - body)
                break
            }
            pos = body + sz + (sz and 1)
        }
        if (dataOffset < 0 || dataSize <= 0) return null

        val bytesPerSample = (bitsPerSample / 8).coerceAtLeast(1)
        val frameBytes = bytesPerSample * channels
        val frames = dataSize / frameBytes
        if (frames <= 0) return null
        val mono = FloatArray(frames)

        for (f in 0 until frames) {
            var acc = 0f
            val base = dataOffset + f * frameBytes
            for (ch in 0 until channels) {
                val p = base + ch * bytesPerSample
                val v = when {
                    audioFmt == 3 && bitsPerSample == 32 && p + 4 <= bytes.size -> bb.getFloat(p)
                    bitsPerSample == 16 && p + 2 <= bytes.size -> bb.getShort(p) / 32768f
                    bitsPerSample == 24 && p + 3 <= bytes.size -> {
                        val b0 = bytes[p].toInt() and 0xFF
                        val b1 = bytes[p + 1].toInt() and 0xFF
                        val b2 = bytes[p + 2].toInt()
                        ((b2 shl 16) or (b1 shl 8) or b0) / 8388608f
                    }
                    else -> 0f
                }
                acc += v
            }
            mono[f] = (acc / channels).coerceIn(-1f, 1f)
        }
        return sr to mono
    }
}
