package com.irideswave.engine

import android.content.Context
import android.util.Log
import com.irideswave.model.ClipArrangementOps
import com.irideswave.model.InstalledDiffSingerVocoder
import com.irideswave.model.MidiClipModel
import com.irideswave.model.OpenUtauBuiltinVoicebanks
import com.irideswave.model.OpenUtauOtoEntry
import com.irideswave.model.OpenUtauOtoParser
import com.irideswave.model.OpenUtauPhonemizer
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
import java.util.zip.ZipInputStream
import kotlin.math.PI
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
                    right = left.copyOf(),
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
        val approxBytes: Long get() = (left.size.toLong() + right.size.toLong()) * 4L
    }

    private val segmentCacheLock = Any()
    private val segmentCache = LinkedHashMap<String, CachedSegmentPcm>(64, 0.75f, true)
    private var segmentCacheBytes: Long = 0L
    private val maxSegmentCacheBytes: Long = 48L * 1024L * 1024L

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
        val charFile = File(actualRoot, "character.txt")
        val charMeta = if (charFile.exists()) {
            OpenUtauOtoParser.parseCharacterTxt(readTextSmartEncoding(charFile))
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

        val name = charMeta["name"] ?: actualRoot.name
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
                extractZipFileSafe(zipFile, stageDir, Charset.forName("Shift_JIS"))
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
        return toDelete.deleteRecursively()
    }

    private fun loadOtoEntries(rootDir: File): List<OpenUtauOtoEntry> {
        val key = rootDir.absolutePath
        otoCache[key]?.let { return it }
        val all = mutableListOf<OpenUtauOtoEntry>()
        rootDir.walkTopDown().maxDepth(4)
            .filter { it.isFile && it.name.equals("oto.ini", ignoreCase = true) }
            .forEach { otoFile ->
                val relDir = otoFile.parentFile?.relativeTo(rootDir)?.path?.replace('\\', '/').orEmpty()
                val text = readTextSmartEncoding(otoFile)
                all.addAll(OpenUtauOtoParser.parseOtoIni(text, relDir))
            }
        otoCache[key] = all
        return all
    }

    private fun readTextSmartEncoding(file: File): String {
        val bytes = file.readBytes()
        val utf8 = String(bytes, Charsets.UTF_8)
        // If UTF-8 produced replacement chars (common in Japanese Shift-JIS UTAU voicebanks), decode as Shift_JIS
        return if (utf8.contains('\uFFFD')) {
            runCatching { String(bytes, Charset.forName("Shift_JIS")) }.getOrDefault(utf8)
        } else utf8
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
                onStageProgressFraction("UTAU 采样拼接渲染…", 0.45f)
                val res = renderUtauPhrase(
                    rootDir, absNotes, bpm, sampleRate, params.vibratoDepth, params.vibratoRateHz, params.gender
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
                onStageProgress("UTAU 采样拼接渲染…")
                val res = renderUtauPhrase(
                    rootDir, absNotes, bpm, sampleRate, params.vibratoDepth, params.vibratoRateHz, params.gender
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
    // Backend A: OpenUtau / UTAU Concatenative oto.ini + .wav PSOLA Resampler
    // =========================================================================
    private fun renderUtauPhrase(
        rootDir: File,
        notes: List<AbsVocalNote>,
        bpm: Double,
        sampleRate: Int,
        vibratoDepth: Float,
        vibratoRateHz: Float,
        genderShift: Float
    ): RenderedVocalPhraseResult? {
        val otoEntries = loadOtoEntries(rootDir)
        if (otoEntries.isEmpty()) return null
        val byAlias = otoEntries.associateBy { it.alias.lowercase() }

        val safeBpm = bpm.coerceIn(40.0, 240.0)
        val secPerBeat = 60.0 / safeBpm
        val firstBeat = notes.minOf { it.startBeat }
        val lastEndBeat = notes.maxOf { it.startBeat + it.durationBeats }
        val totalSec = ((lastEndBeat - firstBeat) * secPerBeat + 0.35).coerceIn(0.2, 300.0)
        val totalFrames = (totalSec * sampleRate).toInt().coerceAtLeast(1)
        val outMono = FloatArray(totalFrames)

        var prevVowelChar = "-"
        var renderedCount = 0

        for (note in notes) {
            val ph = OpenUtauPhonemizer.analyze(note.lyric)
            val rawLower = note.lyric.trim().lowercase()
            // UTAU lookup priority: VCV ("a ka") -> exact raw lyric -> normalized romaji/pinyin -> fallback vowel -> first oto
            val matched = byAlias["$prevVowelChar $rawLower"]
                ?: byAlias["$prevVowelChar ${ph.normalizedAlias}"]
                ?: byAlias[rawLower]
                ?: byAlias[ph.normalizedAlias]
                ?: byAlias[vowelIdToChar(ph.vowelId)]
                ?: otoEntries.firstOrNull()
                ?: continue

            prevVowelChar = vowelIdToChar(ph.vowelId)
            val wavFile = File(rootDir, matched.wavRelativePath)
            val pcm = readWavMonoNormalized(wavFile) ?: continue
            val srcSr = pcm.first
            val samples = pcm.second
            if (samples.size < 64) continue

            // Parse UTAU oto.ini regions (in samples)
            val offsetSamp = ((matched.offsetMs / 1000.0) * srcSr).toInt().coerceIn(0, samples.lastIndex)
            val endSamp = if (matched.cutoffMs < 0.0) {
                (offsetSamp + ((-matched.cutoffMs) / 1000.0) * srcSr).toInt().coerceIn(offsetSamp + 32, samples.size)
            } else {
                (samples.size - (matched.cutoffMs / 1000.0) * srcSr).toInt().coerceIn(offsetSamp + 32, samples.size)
            }
            val consonantLenSamp = ((matched.consonantMs / 1000.0) * srcSr).toInt().coerceIn(0, (endSamp - offsetSamp) / 2)
            val preuttSec = (matched.preutteranceMs / 1000.0).coerceIn(0.0, 0.18)

            // Estimate source recording fundamental (Hz) via lightweight autocorrelation around 100..650 Hz
            val srcF0 = estimateSamplePitchHz(samples, offsetSamp + consonantLenSamp, endSamp, srcSr)
            val targetF0 = 440.0 * 2.0.pow((note.pitch - 69.0) / 12.0)
            val baseRatio = (targetF0 / srcF0).coerceIn(0.45, 2.4) * 2.0.pow(-genderShift * 0.12)

            val noteStartSec = ((note.startBeat - firstBeat) * secPerBeat - preuttSec).coerceAtLeast(0.0)
            val noteDurSec = (note.durationBeats * secPerBeat + preuttSec + 0.04).coerceIn(0.05, 16.0)
            val outStart = (noteStartSec * sampleRate).toInt().coerceIn(0, totalFrames - 1)
            val outLen = (noteDurSec * sampleRate).toInt().coerceAtMost(totalFrames - outStart)
            if (outLen <= 16) continue

            val vowelStart = (offsetSamp + consonantLenSamp).coerceIn(offsetSamp, endSamp - 16)
            val vowelLen = (endSamp - vowelStart).coerceAtLeast(32)
            val srRatio = srcSr.toDouble() / sampleRate.toDouble()

            var srcPos = offsetSamp.toDouble()
            val fadeInLen = min(outLen / 5, (0.018 * sampleRate).toInt()).coerceAtLeast(8)
            val fadeOutLen = min(outLen / 4, (0.045 * sampleRate).toInt()).coerceAtLeast(16)

            for (i in 0 until outLen) {
                val tSec = i.toDouble() / sampleRate
                val vibRamp = ((tSec - 0.20) / 0.30).coerceIn(0.0, 1.0)
                val vibMult = 2.0.pow((sin(2.0 * PI * vibratoRateHz * tSec) * vibratoDepth * 0.45 * vibRamp) / 12.0)
                val step = if (srcPos < vowelStart) srRatio else (srRatio * baseRatio * vibMult)

                // Ping-pong / smooth loop inside steady vowel region for sustained notes
                if (srcPos >= endSamp - 2) {
                    val loopSpan = max(32, vowelLen - 8)
                    val over = (srcPos - vowelStart) % (loopSpan * 2.0)
                    srcPos = if (over < loopSpan) vowelStart + over else (vowelStart + 2.0 * loopSpan - over)
                }
                val idx0 = srcPos.toInt().coerceIn(0, samples.lastIndex - 1)
                val frac = (srcPos - idx0).toFloat()
                val s = samples[idx0] * (1f - frac) + samples[idx0 + 1] * frac

                val envIn = if (i < fadeInLen) (0.5f - 0.5f * cos(PI * i / fadeInLen).toFloat()) else 1f
                val envOut = if (i >= outLen - fadeOutLen) {
                    (0.5f - 0.5f * cos(PI * (outLen - 1 - i) / fadeOutLen).toFloat())
                } else 1f

                outMono[outStart + i] += s * envIn * envOut * note.velocity * 0.85f
                srcPos += step
            }
            renderedCount++
        }

        if (renderedCount == 0) return null
        // Soft-limit stereo mirror
        val left = FloatArray(totalFrames) { kotlin.math.tanh(outMono[it].toDouble()).toFloat() }
        val right = left.copyOf()
        return RenderedVocalPhraseResult(
            startBeat = firstBeat,
            bpm = safeBpm,
            sampleRate = sampleRate,
            left = left,
            right = right,
            engineSummary = "OpenUtau UTAU ($renderedCount notes)"
        )
    }

    private fun vowelIdToChar(vowelId: Int): String = when (vowelId) {
        1 -> "e"
        2 -> "i"
        3 -> "o"
        4 -> "u"
        5 -> "n"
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

    private fun estimateSamplePitchHz(samples: FloatArray, start: Int, end: Int, sr: Int): Double {
        val winStart = start.coerceIn(0, max(0, samples.size - 1024))
        val winLen = min(1024, end - winStart).coerceAtMost(samples.size - winStart)
        if (winLen < 256) return 261.63
        val minLag = (sr / 620).coerceAtLeast(24)
        val maxLag = (sr / 95).coerceAtMost(winLen / 2)
        var bestLag = (sr / 262)
        var bestCorr = -1.0
        for (lag in minLag..maxLag) {
            var corr = 0.0
            val n = winLen - lag
            for (i in 0 until n step 2) {
                corr += samples[winStart + i] * samples[winStart + i + lag]
            }
            if (corr > bestCorr) {
                bestCorr = corr
                bestLag = lag
            }
        }
        return if (bestLag > 0) (sr.toDouble() / bestLag.toDouble()).coerceIn(95.0, 620.0) else 261.63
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
