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
import java.text.Normalizer
import java.util.zip.ZipInputStream
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.zip.UnicodePathExtraField
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipFile as CommonsZipFile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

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
            if (!dir.isDirectory || dir.name.startsWith("_") || dir.name.startsWith(".")) return@forEach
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
        // Unwrap nested wrapper folders (even when install.txt / readme.txt sit at archive root)
        val actualRoot = resolveEffectiveRoot(dir)
        val charYaml = loadCharacterYaml(actualRoot)
        val charFile = File(actualRoot, "character.txt").takeIf { it.isFile }
            ?: findFileRecursive(actualRoot, "character.txt", maxDepth = 3)
        val charMeta = if (charFile != null && charFile.isFile) {
            OpenUtauOtoParser.parseCharacterTxt(readTextSmartEncoding(charFile, charYaml.textFileEncoding))
        } else emptyMap()

        val dsConfig = findFileRecursive(actualRoot, "dsconfig.yaml", maxDepth = 8)
        val hasOnnx = actualRoot.walkTopDown().maxDepth(8).any { it.isFile && it.extension.equals("onnx", ignoreCase = true) }
        val otoFiles = actualRoot.walkTopDown().maxDepth(8)
            .filter { it.isFile && it.name.equals("oto.ini", ignoreCase = true) && !it.path.contains("__MACOSX") }
            .toList()

        val backend = when {
            dsConfig != null || hasOnnx -> VocalBackendKind.OPENUTAU_DIFFSINGER
            otoFiles.isNotEmpty() -> VocalBackendKind.OPENUTAU_UTAU
            else -> return null
        }

        var totalOto = 0
        var hasKanaAlias = false
        if (backend == VocalBackendKind.OPENUTAU_UTAU) {
            val entries = loadOtoEntries(actualRoot)
            totalOto = entries.size
            hasKanaAlias = entries.asSequence().take(64).any { e ->
                e.alias.any { ch -> ch in '\u3040'..'\u30FF' }
            }
        }

        val name = charMeta["name"] ?: charYaml.name ?: actualRoot.name
        val author = charMeta["author"] ?: if (backend == VocalBackendKind.OPENUTAU_DIFFSINGER) "OpenUtau DiffSinger" else "OpenUtau UTAU"
        val lang = detectLanguageHint(charMeta, charYaml, dsConfig, totalOto, hasKanaAlias)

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
        fun depthOf(target: File): Int {
            val rel = runCatching { target.relativeTo(dir).path }.getOrDefault("")
            if (rel.isEmpty()) return 0
            return rel.count { it == '/' || it == '\\' } + 1
        }

        // 1. Prefer shallowest directory containing dsconfig.yaml (DiffSinger)
        val dsDir = dir.walkTopDown().maxDepth(8)
            .filter { it.isFile && it.name.equals("dsconfig.yaml", ignoreCase = true) && !it.path.contains("__MACOSX") }
            .mapNotNull { it.parentFile }
            .minByOrNull { depthOf(it) }
        if (dsDir != null) {
            // If dsconfig.yaml is inside a sub-folder next to character.yaml/character.txt in parent, prefer the voicebank root
            val parent = dsDir.parentFile
            if (parent != null && parent.canonicalPath.startsWith(dir.canonicalPath) &&
                (File(parent, "character.yaml").isFile || File(parent, "character.txt").isFile)
            ) {
                return parent
            }
            return dsDir
        }

        // 2. Prefer shallowest directory containing character.txt or character.yaml
        val charRootCandidates = dir.walkTopDown().maxDepth(8)
            .filter {
                it.isFile &&
                    (it.name.equals("character.txt", ignoreCase = true) || it.name.equals("character.yaml", ignoreCase = true)) &&
                    !it.path.contains("__MACOSX")
            }
            .mapNotNull { it.parentFile }
            .distinctBy { it.absolutePath }
            .sortedBy { depthOf(it) }
        val charWithBank = charRootCandidates.firstOrNull { cand ->
            cand.walkTopDown().maxDepth(8).any {
                it.isFile && (it.name.equals("oto.ini", ignoreCase = true) || it.extension.equals("onnx", ignoreCase = true))
            }
        }
        if (charWithBank != null) return charWithBank
        charRootCandidates.firstOrNull()?.let { return it }

        // 3. Fallback: unwrap single wrapper directories (ignoring install.txt / readme.txt / __MACOSX)
        var cur = dir
        repeat(4) {
            if (File(cur, "oto.ini").isFile) return cur
            val subDirs = cur.listFiles()?.filter { it.isDirectory && !it.name.startsWith("__MACOSX") && !it.name.startsWith(".") }.orEmpty()
            val significantFiles = cur.listFiles()?.filter {
                it.isFile &&
                    !it.name.equals("install.txt", ignoreCase = true) &&
                    !it.name.startsWith("readme", ignoreCase = true) &&
                    !it.name.startsWith(".")
            }.orEmpty()
            if (subDirs.size == 1 && significantFiles.isEmpty()) {
                cur = subDirs.first()
            } else {
                return cur
            }
        }
        return cur
    }

    private fun detectLanguageHint(
        charMeta: Map<String, String>,
        charYaml: OpenUtauCharacterYaml,
        dsConfig: File?,
        otoCount: Int,
        hasKanaAlias: Boolean
    ): String {
        val desc = (charMeta["description"].orEmpty() + " " + charMeta["name"].orEmpty() + " " + charYaml.defaultPhonemizer.orEmpty()).lowercase()
        if (dsConfig != null) {
            val txt = runCatching { dsConfig.readText(Charsets.UTF_8).lowercase() }.getOrDefault("")
            if (txt.contains("zh") || txt.contains("mandarin") || txt.contains("pinyin")) return "DiffSinger · ZH"
            if (txt.contains("ja") || txt.contains("jp") || desc.contains("japanese")) return "DiffSinger · JA"
            if (txt.contains("en")) return "DiffSinger · EN"
            return "DiffSinger · ONNX"
        }
        return when {
            desc.contains("zh") || desc.contains("中文") || desc.contains("cvvc") -> "UTAU · ZH ($otoCount)"
            hasKanaAlias || desc.contains("jp") || desc.contains("ja") || desc.contains("japanese") ||
                desc.contains("vcv") || desc.contains("連続音") || desc.contains("単独音") -> "UTAU · JA ($otoCount)"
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
            .replace(Regex("[^A-Za-z0-9_\\-\\u3040-\\u30FF\\u4E00-\\u9FFF]"), "_")
            .take(48)
            .ifBlank { "pkg_${System.currentTimeMillis()}" }

        val stageDir = File(voicebanksRoot, "_stage_${System.nanoTime()}").apply { mkdirs() }
        try {
            val extracted = extractArchiveSmart(zipFile, stageDir, originalFileName)
            if (!extracted) return null

            val hasVocoderYaml = findFileRecursive(stageDir, "vocoder.yaml", maxDepth = 8) != null
            val hasDsConfig = findFileRecursive(stageDir, "dsconfig.yaml", maxDepth = 8) != null
            val hasOto = findFileRecursive(stageDir, "oto.ini", maxDepth = 8) != null

            if (forceVocoder || (hasVocoderYaml && !hasDsConfig && !hasOto)) {
                val targetVocDir = File(sharedVocodersDir, base)
                if (targetVocDir.exists()) targetVocDir.deleteRecursively()
                if (!stageDir.renameTo(targetVocDir)) {
                    stageDir.copyRecursively(targetVocDir, overwrite = true)
                }
                diffSingerEngine.closeAllSessions()
                return null
            }

            val targetDir = File(voicebanksRoot, base)
            if (targetDir.exists()) targetDir.deleteRecursively()
            if (!stageDir.renameTo(targetDir)) {
                stageDir.copyRecursively(targetDir, overwrite = true)
            }
            // Clear any stale cached oto/prefix/yaml metadata for this path
            val targetPrefix = targetDir.absolutePath
            otoCache.keys.removeAll { it.startsWith(targetPrefix) }
            prefixMapCache.keys.removeAll { it.startsWith(targetPrefix) }
            charYamlCache.keys.removeAll { it.startsWith(targetPrefix) }
            val vb = inspectVoicebankDirectory(targetDir)
            if (vb == null) {
                // Check if it was actually a bare vocoder onnx inside an archive
                val bareOnnx = targetDir.walkTopDown().maxDepth(4).firstOrNull {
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

    private fun isSevenZipMagic(file: File): Boolean {
        if (!file.isFile || file.length() < 6L) return false
        val hdr = ByteArray(6)
        val n = runCatching { FileInputStream(file).use { it.read(hdr) } }.getOrDefault(0)
        return n == 6 &&
            hdr[0] == 0x37.toByte() && hdr[1] == 0x7A.toByte() &&
            hdr[2] == 0xBC.toByte() && hdr[3] == 0xAF.toByte() &&
            hdr[4] == 0x27.toByte() && hdr[5] == 0x1C.toByte()
    }

    private fun isStrictUtf8(bytes: ByteArray): Boolean = runCatching {
        val dec = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        dec.decode(ByteBuffer.wrap(bytes))
        true
    }.getOrDefault(false)

    private fun scoreZipEntryDecodedName(s: String, preferKanaBonus: Boolean): Int {
        var score = 0
        for (ch in s) {
            when {
                ch == '\uFFFD' -> score -= 60
                ch in '\u3040'..'\u30FF' -> score += if (preferKanaBonus) 12 else 8 // Hiragana / Katakana
                ch in '\u4E00'..'\u9FFF' -> score += 4 // CJK Unified
                ch in '\uAC00'..'\uD7A3' -> score += 4 // Hangul
                ch.code in 0x20..0x7E -> score += 1
                ch.code < 0x20 || ch.code in 0x7F..0x9F -> score -= 25
            }
        }
        return score
    }

    private fun detectBestZipCharset(rawNonAsciiNames: List<ByteArray>): Charset {
        if (rawNonAsciiNames.isEmpty()) return Charsets.UTF_8
        if (rawNonAsciiNames.all { isStrictUtf8(it) }) return Charsets.UTF_8

        val candidates = listOfNotNull(
            runCatching { Charset.forName("MS932") }.getOrNull(),
            runCatching { Charset.forName("Shift_JIS") }.getOrNull(),
            runCatching { Charset.forName("GBK") }.getOrNull(),
            runCatching { Charset.forName("GB18030") }.getOrNull(),
            runCatching { Charset.forName("EUC-KR") }.getOrNull()
        ).distinctBy { it.name() }

        var bestCharset = candidates.firstOrNull() ?: Charsets.UTF_8
        var bestScore = Int.MIN_VALUE
        for (cs in candidates) {
            val isJp = cs.name().contains("932", true) || cs.name().contains("SJIS", true) || cs.name().contains("Shift", true)
            var total = 0
            for (raw in rawNonAsciiNames) {
                val decoded = runCatching { String(raw, cs) }.getOrDefault("\uFFFD")
                total += scoreZipEntryDecodedName(decoded, preferKanaBonus = isJp)
            }
            if (total > bestScore) {
                bestScore = total
                bestCharset = cs
            }
        }
        Log.i(TAG, "Detected OpenUtau ZIP filename charset: ${bestCharset.name()} (score=$bestScore, samples=${rawNonAsciiNames.size})")
        return bestCharset
    }

    private fun normalizeArchiveEntryPath(rawPath: String): String {
        val nfc = Normalizer.normalize(rawPath, Normalizer.Form.NFC)
        return nfc.replace('\\', '/').trimStart('/')
    }

    private fun clearDirectoryContents(dir: File) {
        dir.listFiles()?.forEach { child ->
            runCatching { child.deleteRecursively() }
        }
    }

    private fun extractArchiveSmart(archiveFile: File, targetDir: File, originalFileName: String): Boolean {
        // 1. 7-Zip (.7z) archives (common for Kasane Teto & OpenUtau Japanese voicebanks)
        if (isSevenZipMagic(archiveFile) || originalFileName.endsWith(".7z", ignoreCase = true)) {
            clearDirectoryContents(targetDir)
            if (extractSevenZipSafe(archiveFile, targetDir)) return true
        }

        // 2. Smart ZIP / UAR / OUDEP extraction with Shift_JIS/MS932/GBK/UTF-8 raw-name & Unicode extra field detection
        clearDirectoryContents(targetDir)
        if (extractZipCommonsSmart(archiveFile, targetDir)) return true

        // 3. Commons ZipArchiveInputStream fallback (supports Deflate64, BZip2, LZMA, Zip64 & data-descriptor ZIPs)
        val fallbackCharsets = listOfNotNull(
            runCatching { Charset.forName("MS932") }.getOrNull(),
            runCatching { Charset.forName("Shift_JIS") }.getOrNull(),
            Charsets.UTF_8,
            runCatching { Charset.forName("GBK") }.getOrNull()
        ).distinctBy { it.name() }
        for (cs in fallbackCharsets) {
            clearDirectoryContents(targetDir)
            if (extractZipCommonsStreamFallback(archiveFile, targetDir, cs)) return true
        }

        // 4. JDK ZipInputStream streaming fallback
        for (cs in fallbackCharsets) {
            clearDirectoryContents(targetDir)
            if (extractZipFileSafe(archiveFile, targetDir, cs, rejectReplacementChars = true)) return true
        }
        clearDirectoryContents(targetDir)
        return extractZipFileSafe(archiveFile, targetDir, Charsets.UTF_8, rejectReplacementChars = false)
    }

    private fun extractSevenZipSafe(archiveFile: File, targetDir: File): Boolean {
        return runCatching {
            val canonicalRoot = targetDir.canonicalPath
            var count = 0
            SevenZFile.Builder()
                .setFile(archiveFile)
                .setTryToRecoverBrokenArchives(true)
                .get().use { sz ->
                    val buf = ByteArray(32768)
                    while (true) {
                        val entry = sz.nextEntry ?: break
                        val rawName = entry.name ?: continue
                        val name = normalizeArchiveEntryPath(rawName)
                        if (name.isEmpty() || name.contains("..") || name.startsWith("__MACOSX/")) continue
                        val isDir = entry.isDirectory || name.endsWith("/")
                        val cleanRel = name.trimEnd('/')
                        if (cleanRel.isEmpty()) continue
                        val outFile = File(targetDir, cleanRel)
                        if (!outFile.canonicalPath.startsWith(canonicalRoot)) continue
                        runCatching {
                            if (isDir) {
                                if (outFile.isFile) outFile.delete()
                                outFile.mkdirs()
                            } else {
                                val parent = outFile.parentFile
                                if (parent != null) {
                                    if (parent.isFile) parent.delete()
                                    parent.mkdirs()
                                }
                                if (outFile.isDirectory) return@runCatching
                                outFile.outputStream().use { fos ->
                                    while (true) {
                                        val read = sz.read(buf)
                                        if (read <= 0) break
                                        fos.write(buf, 0, read)
                                    }
                                }
                                count++
                            }
                        }.onFailure {
                            Log.w(TAG, "Skipped 7z entry '$cleanRel': ${it.message}")
                        }
                    }
                }
            count > 0
        }.onFailure {
            Log.w(TAG, "7z extraction failed: ${it.message}")
        }.getOrDefault(false)
    }

    private fun extractZipCommonsSmart(zipFile: File, targetDir: File): Boolean {
        return runCatching {
            val canonicalRoot = targetDir.canonicalPath
            var count = 0
            CommonsZipFile.builder()
                .setFile(zipFile)
                .setCharset(Charsets.ISO_8859_1)
                .setUseUnicodeExtraFields(true)
                .get().use { zf ->
                    val allEntries = zf.entries.toList()
                    val nonAsciiNonUtf8Raw = ArrayList<ByteArray>()
                    for (entry in allEntries) {
                        if (entry.generalPurposeBit.usesUTF8ForNames()) continue
                        if (entry.getExtraField(UnicodePathExtraField.UPATH_ID) != null) continue
                        val raw = entry.rawName ?: continue
                        val hasNonAscii = raw.any { (it.toInt() and 0x80) != 0 }
                        if (hasNonAscii) {
                            nonAsciiNonUtf8Raw.add(raw)
                            if (nonAsciiNonUtf8Raw.size >= 256) break
                        }
                    }
                    val detectedCharset = detectBestZipCharset(nonAsciiNonUtf8Raw)

                    for (entry in allEntries) {
                        val raw = entry.rawName
                        val hasUnicodeExtra = entry.getExtraField(UnicodePathExtraField.UPATH_ID) != null
                        val decodedName = when {
                            hasUnicodeExtra -> entry.name
                            raw == null -> entry.name
                            entry.generalPurposeBit.usesUTF8ForNames() -> String(raw, Charsets.UTF_8)
                            else -> String(raw, detectedCharset)
                        }
                        val name = normalizeArchiveEntryPath(decodedName)
                        if (name.isEmpty() || name.contains("..") || name.startsWith("__MACOSX/")) continue
                        val isDir = entry.isDirectory || name.endsWith("/")
                        val cleanRel = name.trimEnd('/')
                        if (cleanRel.isEmpty()) continue
                        val outFile = File(targetDir, cleanRel)
                        if (!outFile.canonicalPath.startsWith(canonicalRoot)) continue
                        runCatching {
                            if (isDir) {
                                if (outFile.isFile) outFile.delete()
                                outFile.mkdirs()
                            } else {
                                if (!zf.canReadEntryData(entry)) return@runCatching
                                val parent = outFile.parentFile
                                if (parent != null) {
                                    if (parent.isFile) parent.delete()
                                    parent.mkdirs()
                                }
                                if (outFile.isDirectory) return@runCatching
                                zf.getInputStream(entry).use { inp ->
                                    outFile.outputStream().use { fos -> inp.copyTo(fos, bufferSize = 32768) }
                                }
                                count++
                            }
                        }.onFailure {
                            Log.w(TAG, "Skipped ZIP entry '$cleanRel': ${it.message}")
                        }
                    }
                }
            count > 0
        }.onFailure {
            Log.w(TAG, "Smart ZIP extraction failed: ${it.message}")
        }.getOrDefault(false)
    }

    private fun extractZipCommonsStreamFallback(zipFile: File, targetDir: File, charset: Charset): Boolean {
        return runCatching {
            val canonicalRoot = targetDir.canonicalPath
            var count = 0
            ZipArchiveInputStream(
                BufferedInputStream(FileInputStream(zipFile), 65536),
                charset.name(),
                true,
                true
            ).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val rawName = entry.name ?: continue
                    val name = normalizeArchiveEntryPath(rawName)
                    if (name.isEmpty() || name.contains("..") || name.startsWith("__MACOSX/")) continue
                    val isDir = entry.isDirectory || name.endsWith("/")
                    val cleanRel = name.trimEnd('/')
                    if (cleanRel.isEmpty()) continue
                    val outFile = File(targetDir, cleanRel)
                    if (!outFile.canonicalPath.startsWith(canonicalRoot)) continue
                    runCatching {
                        if (isDir) {
                            if (outFile.isFile) outFile.delete()
                            outFile.mkdirs()
                        } else {
                            if (!zis.canReadEntryData(entry)) return@runCatching
                            val parent = outFile.parentFile
                            if (parent != null) {
                                if (parent.isFile) parent.delete()
                                parent.mkdirs()
                            }
                            if (outFile.isDirectory) return@runCatching
                            outFile.outputStream().use { fos -> zis.copyTo(fos, bufferSize = 32768) }
                            count++
                        }
                    }.onFailure {
                        Log.w(TAG, "Skipped stream ZIP entry '$cleanRel': ${it.message}")
                    }
                }
            }
            count > 0
        }.onFailure {
            Log.w(TAG, "Commons ZipArchiveInputStream fallback (${charset.name()}) failed: ${it.message}")
        }.getOrDefault(false)
    }

    private fun extractZipFileSafe(
        zipFile: File,
        targetDir: File,
        charset: Charset,
        rejectReplacementChars: Boolean = false
    ): Boolean {
        return runCatching {
            val canonicalRoot = targetDir.canonicalPath
            var count = 0
            ZipInputStream(BufferedInputStream(FileInputStream(zipFile), 65536), charset).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (rejectReplacementChars && entry.name.contains('\uFFFD')) {
                        return false
                    }
                    val name = normalizeArchiveEntryPath(entry.name)
                    if (name.isEmpty() || name.contains("..") || name.startsWith("__MACOSX/")) {
                        zis.closeEntry()
                        continue
                    }
                    val isDir = entry.isDirectory || name.endsWith("/")
                    val cleanRel = name.trimEnd('/')
                    if (cleanRel.isEmpty()) {
                        zis.closeEntry()
                        continue
                    }
                    val outFile = File(targetDir, cleanRel)
                    if (!outFile.canonicalPath.startsWith(canonicalRoot)) {
                        zis.closeEntry()
                        continue
                    }
                    runCatching {
                        if (isDir) {
                            if (outFile.isFile) outFile.delete()
                            outFile.mkdirs()
                        } else {
                            val parent = outFile.parentFile
                            if (parent != null) {
                                if (parent.isFile) parent.delete()
                                parent.mkdirs()
                            }
                            if (!outFile.isDirectory) {
                                outFile.outputStream().use { fos -> zis.copyTo(fos, bufferSize = 32768) }
                                count++
                            }
                        }
                    }.onFailure {
                        Log.w(TAG, "Skipped JDK ZIP entry '$cleanRel': ${it.message}")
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
        rootDir.walkTopDown().maxDepth(8)
            .filter { it.isFile && it.name.equals("oto.ini", ignoreCase = true) && !it.path.contains("__MACOSX") }
            .forEach { otoFile ->
                val relDir = otoFile.parentFile?.relativeTo(rootDir)?.path?.replace('\\', '/').orEmpty()
                val text = readTextSmartEncoding(otoFile, charYaml.textFileEncoding)
                all.addAll(OpenUtauOtoParser.parseOtoIni(text, relDir))
            }
        otoCache[key] = all
        return all
    }

    private fun resolvePreferredJpCharset(): Charset? =
        runCatching { Charset.forName("MS932") }.getOrNull()
            ?: runCatching { Charset.forName("Windows-31J") }.getOrNull()
            ?: runCatching { Charset.forName("Shift_JIS") }.getOrNull()

    /**
     * T17: Auto-detects UTF-8 (with/without BOM), UTF-16, `character.yaml` `text_file_encoding`,
     * MS932/Shift-JIS (Japanese UTAU banks), and GBK/GB18030 (Chinese UTAU banks).
     */
    private fun readTextSmartEncoding(file: File, preferredEncoding: String? = null): String {
        val bytes = file.readBytes()
        if (bytes.isEmpty()) return ""
        // 1. Explicit BOM checks
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return Normalizer.normalize(String(bytes, 3, bytes.size - 3, Charsets.UTF_8), Normalizer.Form.NFC)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return Normalizer.normalize(String(bytes, Charsets.UTF_16LE), Normalizer.Form.NFC)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return Normalizer.normalize(String(bytes, Charsets.UTF_16BE), Normalizer.Form.NFC)
        }
        // 2. Strict UTF-8 validation (zero malformed sequences)
        val strictUtf8 = runCatching {
            val dec = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            dec.decode(ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
        if (strictUtf8 != null) return Normalizer.normalize(strictUtf8, Normalizer.Form.NFC)

        // 3. Explicit encoding hint from character.yaml (e.g. shift_jis, gbk, cp932)
        if (!preferredEncoding.isNullOrBlank()) {
            val mappedCharset = when (preferredEncoding.trim().lowercase()) {
                "shift_jis", "shift-jis", "sjis", "cp932", "ms932", "windows-31j" -> resolvePreferredJpCharset()
                "gbk", "gb2312", "cp936" -> runCatching { Charset.forName("GBK") }.getOrNull()
                "gb18030" -> runCatching { Charset.forName("GB18030") }.getOrNull()
                "euc-kr", "cp949" -> runCatching { Charset.forName("EUC-KR") }.getOrNull()
                else -> runCatching { Charset.forName(preferredEncoding.trim()) }.getOrNull()
            }
            val hinted = mappedCharset?.let { cs -> runCatching { String(bytes, cs) }.getOrNull() }
            if (hinted != null && !hinted.contains('\uFFFD')) return Normalizer.normalize(hinted, Normalizer.Form.NFC)
        }

        // 4. Heuristic scoring between MS932/Shift_JIS (Japanese Kana+Kanji) and GBK (Chinese Hanzi)
        fun scoreDecoded(s: String, preferKanaBonus: Boolean): Int {
            var score = 0
            for (ch in s) {
                when {
                    ch == '\uFFFD' -> score -= 45
                    ch in '\u3040'..'\u30FF' -> score += if (preferKanaBonus) 12 else 6 // Hiragana/Katakana
                    ch in '\u4E00'..'\u9FFF' -> score += 3 // CJK Unified
                    ch.code in 0x20..0x7E || ch == '\n' || ch == '\r' || ch == '\t' -> score += 1
                    ch.code < 0x20 -> score -= 12
                }
            }
            return score
        }

        val sjis = resolvePreferredJpCharset()?.let { cs -> runCatching { String(bytes, cs) }.getOrNull() }
        val gbk = runCatching { Charset.forName("GBK") }.getOrNull()?.let { cs -> runCatching { String(bytes, cs) }.getOrNull() }
        val chosen = if (sjis != null && gbk != null) {
            if (scoreDecoded(sjis, true) >= scoreDecoded(gbk, false)) sjis else gbk
        } else {
            sjis ?: gbk ?: String(bytes, Charsets.UTF_8)
        }
        return Normalizer.normalize(chosen, Normalizer.Form.NFC)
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

    private class WavDiskIndex(rootDir: File) {
        val byNormalizedRelPath = HashMap<String, File>()
        val byBaseNameLower = HashMap<String, File>()
        val allWavFiles = ArrayList<File>()
        private val jpCharset: Charset? =
            runCatching { Charset.forName("MS932") }.getOrNull()
                ?: runCatching { Charset.forName("Shift_JIS") }.getOrNull()
        private val gbkCharset: Charset? = runCatching { Charset.forName("GBK") }.getOrNull()

        init {
            rootDir.walkTopDown().maxDepth(8)
                .filter { it.isFile && it.extension.equals("wav", ignoreCase = true) && !it.path.contains("__MACOSX") }
                .forEach { f ->
                    allWavFiles.add(f)
                    val rel = runCatching { f.relativeTo(rootDir).path.replace('\\', '/') }.getOrDefault(f.name)
                    val relNorm = Normalizer.normalize(rel, Normalizer.Form.NFC).lowercase()
                    byNormalizedRelPath.putIfAbsent(relNorm, f)
                    val baseNorm = Normalizer.normalize(f.name, Normalizer.Form.NFC).lowercase()
                    byBaseNameLower.putIfAbsent(baseNorm, f)
                    // Also index mojibake recovery keys in case an existing voicebank was extracted with wrong charset
                    val relNfd = Normalizer.normalize(rel, Normalizer.Form.NFD).lowercase()
                    byNormalizedRelPath.putIfAbsent(relNfd, f)
                }
        }

        fun resolve(rootDir: File, wavRelativePath: String): File? {
            val clean = wavRelativePath.replace('\\', '/').trimStart('/')
            val direct = File(rootDir, clean)
            if (direct.isFile) return direct

            val normRel = Normalizer.normalize(clean, Normalizer.Form.NFC).lowercase()
            byNormalizedRelPath[normRel]?.let { return it }
            val nfdRel = Normalizer.normalize(clean, Normalizer.Form.NFD).lowercase()
            byNormalizedRelPath[nfdRel]?.let { return it }

            val base = clean.substringAfterLast('/')
            val normBase = Normalizer.normalize(base, Normalizer.Form.NFC).lowercase()
            byBaseNameLower[normBase]?.let { return it }

            // Cross-encoding recovery for legacy already-imported Shift-JIS/GBK ZIPs
            val jp = jpCharset
            if (jp != null) {
                val sjisBytes = runCatching { clean.toByteArray(jp) }.getOrNull()
                if (sjisBytes != null) {
                    val asUtf8 = runCatching { Normalizer.normalize(String(sjisBytes, Charsets.UTF_8), Normalizer.Form.NFC).lowercase() }.getOrNull()
                    if (asUtf8 != null) {
                        byNormalizedRelPath[asUtf8]?.let { return it }
                        byBaseNameLower[asUtf8.substringAfterLast('/')]?.let { return it }
                    }
                    val asLatin1 = runCatching { String(sjisBytes, Charsets.ISO_8859_1).lowercase() }.getOrNull()
                    if (asLatin1 != null) {
                        byNormalizedRelPath[asLatin1]?.let { return it }
                        byBaseNameLower[asLatin1.substringAfterLast('/')]?.let { return it }
                    }
                    val gbk = gbkCharset
                    if (gbk != null) {
                        val asGbk = runCatching { Normalizer.normalize(String(sjisBytes, gbk), Normalizer.Form.NFC).lowercase() }.getOrNull()
                        if (asGbk != null) {
                            byNormalizedRelPath[asGbk]?.let { return it }
                            byBaseNameLower[asGbk.substringAfterLast('/')]?.let { return it }
                        }
                    }
                }
            }
            return null
        }
    }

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
        val wavIndex = WavDiskIndex(rootDir)
        val prefixMap = loadPrefixMap(rootDir)
        val byAlias = LinkedHashMap<String, OpenUtauOtoEntry>(otoEntries.size * 2)
        val byNormalizedPrefix = LinkedHashMap<String, OpenUtauOtoEntry>(otoEntries.size * 2)
        var firstExistingEntry: OpenUtauOtoEntry? = null
        for (entry in otoEntries) {
            val k = Normalizer.normalize(entry.alias.trim(), Normalizer.Form.NFC).lowercase()
            val resolvedFile = wavIndex.resolve(rootDir, entry.wavRelativePath)
            if (resolvedFile != null && firstExistingEntry == null) {
                firstExistingEntry = entry
            }
            if (k.isNotEmpty()) {
                // Prefer entries whose wav file actually exists on disk over broken references
                val existing = byAlias[k]
                if (existing == null || (resolvedFile != null && wavIndex.resolve(rootDir, existing.wavRelativePath) == null)) {
                    byAlias[k] = entry
                }
                // Also index stripped pitch/color suffix base (e.g. "a あA3" -> "a あ", "あ_C4" -> "あ")
                val stripped = k.replace(Regex("[_\\-\\s]?([a-g][#b]?[0-9]|↑|↓|强|弱|soft|power|whisper|falsetto|edge)+$", RegexOption.IGNORE_CASE), "").trim()
                if (stripped.isNotEmpty() && stripped != k && !byNormalizedPrefix.containsKey(stripped) && resolvedFile != null) {
                    byNormalizedPrefix[stripped] = entry
                }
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

        // Monophonic vocal note sanitization: prevent overlapping notes from double-triggering
        // or shifting timing out of bounds, while keeping all distinct non-simultaneous notes.
        val sortedNotes = notes.sortedWith(compareBy<AbsVocalNote> { it.startBeat }.thenByDescending { it.pitch })
        val cleanNotes = ArrayList<AbsVocalNote>(sortedNotes.size)
        for (i in sortedNotes.indices) {
            val cur = sortedNotes[i]
            val next = sortedNotes.getOrNull(i + 1)
            if (next != null && abs(next.startBeat - cur.startBeat) < 1e-4) {
                // Keep the highest-pitch melody note when two notes share the exact same onset
                continue
            }
            val effectiveEnd = if (next != null && next.startBeat < cur.startBeat + cur.durationBeats) {
                max(cur.startBeat + 0.0625, next.startBeat)
            } else {
                cur.startBeat + cur.durationBeats
            }
            cleanNotes.add(cur.copy(durationBeats = (effectiveEnd - cur.startBeat).coerceAtLeast(0.0625)))
        }
        if (cleanNotes.isEmpty()) return null

        data class PreparedUtauNote(
            val note: AbsVocalNote,
            val ph: com.irideswave.model.VocalPhonemeAnalysis,
            val matched: OpenUtauOtoEntry,
            val wavFile: File,
            val srcSr: Int,
            val rawSamples: FloatArray,
            val offsetSrc: Int,
            val endSrc: Int,
            val consonantSrc: Int,
            val preuttSec: Double,
            val overlapSec: Double,
            val gapFromPrevBeats: Double
        )

        fun tryPrepareCandidate(entry: OpenUtauOtoEntry): Triple<File, Pair<Int, FloatArray>, Triple<Int, Int, Int>>? {
            val wf = wavIndex.resolve(rootDir, entry.wavRelativePath) ?: return null
            val pcm = wavCache.getOrPut(wf.absolutePath) { readWavMonoNormalized(wf) } ?: return null
            val srcSr = pcm.first
            val rawSamples = pcm.second
            if (rawSamples.size < 64) return null
            val maxOffsetSrc = (rawSamples.size - 48).coerceAtLeast(0)
            val offsetSrc = ((entry.offsetMs / 1000.0) * srcSr).toInt().coerceIn(0, maxOffsetSrc)
            val endMin = min(rawSamples.size, offsetSrc + 48)
            val endSrc = if (entry.cutoffMs < 0.0) {
                (offsetSrc + ((-entry.cutoffMs) / 1000.0) * srcSr).toInt().coerceIn(endMin, rawSamples.size)
            } else {
                (rawSamples.size - (entry.cutoffMs / 1000.0) * srcSr).toInt().coerceIn(endMin, rawSamples.size)
            }
            if (endSrc - offsetSrc < 48) return null
            // Verify the oto slice actually contains audible audio so a corrupt/silent VCV entry
            // never silences a note when a clean fallback alias (e.g. "- か" or "か") exists!
            var slicePeak = 0f
            val step = max(1, (endSrc - offsetSrc) / 256)
            var idx = offsetSrc
            while (idx < endSrc) {
                val a = abs(rawSamples[idx])
                if (a > slicePeak) slicePeak = a
                idx += step
            }
            if (slicePeak < 4e-4f) return null
            val consonantSrc = ((entry.consonantMs / 1000.0) * srcSr).toInt().coerceIn(0, max(0, (endSrc - offsetSrc) * 3 / 4))
            return Triple(wf, pcm, Triple(offsetSrc, endSrc, consonantSrc))
        }

        val preparedNotes = ArrayList<PreparedUtauNote>(cleanNotes.size)
        var prevVowelChar = "-"
        var prevEndBeat = Double.NEGATIVE_INFINITY

        for (note in cleanNotes) {
            val gapFromPrevBeats = if (prevEndBeat.isFinite()) note.startBeat - prevEndBeat else Double.POSITIVE_INFINITY
            val effectivePrevVowel = if (gapFromPrevBeats > 0.25) "-" else prevVowelChar

            val rawTrim = Normalizer.normalize(note.lyric.trim(), Normalizer.Form.NFC)
            val isContinuation = rawTrim.isEmpty() || rawTrim == "-" || rawTrim == "+" || rawTrim == "ー"
            val ph = OpenUtauPhonemizer.analyze(
                if (isContinuation) effectivePrevVowel.takeIf { it != "-" } ?: "a" else rawTrim
            )
            val candidates = OpenUtauPhonemizer.resolveUtauAliasCandidates(
                lyric = rawTrim,
                prevVowelChar = effectivePrevVowel,
                midiPitch = note.pitch,
                prefixMap = prefixMap
            ).map { Normalizer.normalize(it, Normalizer.Form.NFC).lowercase() }

            var matched: OpenUtauOtoEntry? = null
            var prepared: Triple<File, Pair<Int, FloatArray>, Triple<Int, Int, Int>>? = null

            // Search candidates in priority order, requiring BOTH existing wav AND a valid audible slice
            for (cand in candidates) {
                val entry = byAlias[cand] ?: byNormalizedPrefix[cand] ?: continue
                val prep = tryPrepareCandidate(entry)
                if (prep != null) {
                    matched = entry
                    prepared = prep
                    break
                }
            }
            if (matched == null || prepared == null) {
                val fallbackEntry = firstExistingEntry ?: otoEntries.firstOrNull()
                if (fallbackEntry != null) {
                    val prep = tryPrepareCandidate(fallbackEntry)
                    if (prep != null) {
                        matched = fallbackEntry
                        prepared = prep
                    }
                }
            }
            if (matched == null || prepared == null) {
                // Ultimate fallback: first audible wav on disk
                val anyWav = wavIndex.allWavFiles.firstOrNull()
                if (anyWav != null) {
                    val pcm = wavCache.getOrPut(anyWav.absolutePath) { readWavMonoNormalized(anyWav) }
                    if (pcm != null && pcm.second.size >= 64) {
                        val synthEntry = OpenUtauOtoEntry(wavRelativePath = anyWav.name, alias = rawTrim)
                        matched = synthEntry
                        prepared = Triple(anyWav, pcm, Triple(0, pcm.second.size, min(pcm.second.size / 4, (pcm.first * 0.05).toInt())))
                    }
                }
            }
            prevVowelChar = vowelIdToChar(ph.vowelEndId)
            prevEndBeat = note.startBeat + note.durationBeats
            if (matched == null || prepared == null) continue

            val (wavFile, pcm, bounds) = prepared
            val preuttSec = (matched.preutteranceMs / 1000.0).coerceIn(0.0, 0.25)
            val overlapSec = (matched.overlapMs / 1000.0).coerceIn(0.0, 0.16)
            preparedNotes.add(
                PreparedUtauNote(
                    note = note,
                    ph = ph,
                    matched = matched,
                    wavFile = wavFile,
                    srcSr = pcm.first,
                    rawSamples = pcm.second,
                    offsetSrc = bounds.first,
                    endSrc = bounds.second,
                    consonantSrc = bounds.third,
                    preuttSec = preuttSec,
                    overlapSec = overlapSec,
                    gapFromPrevBeats = gapFromPrevBeats
                )
            )
        }

        var renderedCount = 0
        for (noteIdx in preparedNotes.indices) {
            val item = preparedNotes[noteIdx]
            val note = item.note
            val srcSr = item.srcSr
            val rawSamples = item.rawSamples
            val offsetSrc = item.offsetSrc
            val endSrc = item.endSrc
            val consonantSrc = item.consonantSrc
            val preuttSec = item.preuttSec
            val overlapSec = item.overlapSec
            val gapFromPrevBeats = item.gapFromPrevBeats

            // Determine source fundamental frequency: prefer UTAU .frq file, fall back to octave-safe YIN estimator
            val wavKey = item.wavFile.absolutePath
            val frqData = frqCache.getOrPut(wavKey) { readUtauFrqFile(item.wavFile) }
            val srcF0 = resolveFrqPitchHz(frqData, offsetSrc + consonantSrc, endSrc)
                ?: estimateSamplePitchYinHz(rawSamples, offsetSrc + consonantSrc, endSrc, srcSr)

            // Extract active [offsetSrc, endSrc) region and resample to target sampleRate once
            val sliceSrc = rawSamples.copyOfRange(offsetSrc, endSrc)
            val clipBuf = if (srcSr == sampleRate) sliceSrc else resampleLinear(sliceSrc, srcSr, sampleRate)
            if (clipBuf.size < 48) continue
            val consonantLen = ((consonantSrc.toDouble() / srcSr) * sampleRate).roundToInt()
                .coerceIn(0, max(0, clipBuf.size - 32))

            // Compute note timing honoring preutterance and clean VCV crossfade with the next note
            val nextItem = preparedNotes.getOrNull(noteIdx + 1)
            val nextGapSec = if (nextItem != null) {
                (nextItem.note.startBeat - (note.startBeat + note.durationBeats)) * secPerBeat
            } else 1.0
            val nextIsLegato = nextItem != null && nextGapSec < 0.08
            val effectivePreuttSec = if (noteIdx == 0) {
                min(preuttSec, ((note.startBeat - firstBeat) * secPerBeat).coerceAtLeast(0.0))
            } else {
                // Clamp VCV preutterance so it never eats more than 65% of the previous note
                val prevDurSec = preparedNotes.getOrNull(noteIdx - 1)?.let { it.note.durationBeats * secPerBeat } ?: 0.5
                preuttSec.coerceAtMost(max(0.035, prevDurSec * 0.65))
            }
            val noteStartSec = ((note.startBeat - firstBeat) * secPerBeat - effectivePreuttSec).coerceAtLeast(0.0)
            // For VCV legato transitions, end this note cleanly across the next note's overlap window
            // instead of double-layering full-volume Note N-1 underneath Note N's entire preutterance!
            val rawEndSec = (note.startBeat + note.durationBeats - firstBeat) * secPerBeat
            val noteEndSec = if (nextIsLegato && nextItem != null) {
                val nextStartSec = ((nextItem.note.startBeat - firstBeat) * secPerBeat -
                    nextItem.preuttSec.coerceAtMost(max(0.035, note.durationBeats * secPerBeat * 0.65))).coerceAtLeast(0.0)
                val xfadeSec = max(0.020, nextItem.overlapSec.coerceIn(0.015, 0.085))
                max(noteStartSec + 0.045, min(rawEndSec + 0.030, nextStartSec + xfadeSec))
            } else {
                rawEndSec + 0.045
            }
            val noteDurSec = (noteEndSec - noteStartSec).coerceIn(0.045, 20.0)
            val outStart = (noteStartSec * sampleRate).roundToInt().coerceIn(0, totalFrames - 1)
            val outLen = (noteDurSec * sampleRate).roundToInt().coerceAtMost(totalFrames - outStart)
            if (outLen <= 24) continue

            // Pure vowel / VCV vowel-only entries have no unvoiced consonant transient to preserve,
            // so TD-PSOLA should pitch-shift 100% of their onset to eliminate raw-pitch/G5 buzz leakage.
            val isPureVowelOnset = (item.ph.consonantKind == 0 || item.ph.consonantKind == 3 || item.ph.consonantKind == 4)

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
                envGender = envGender,
                forceVoicedOnset = isPureVowelOnset
            )

            // Crossfade / overlap envelope honoring oto.ini overlapMs
            val isLegatoEntry = gapFromPrevBeats <= 0.12 && noteIdx > 0
            val fadeInSec = if (isLegatoEntry && overlapSec > 0.006) overlapSec.coerceIn(0.012, 0.085) else max(0.012, overlapSec * 0.5)
            val fadeInLen = min(outLen / 3, (fadeInSec * sampleRate).roundToInt()).coerceAtLeast(16)
            val fadeOutSec = if (nextIsLegato && nextItem != null) {
                max(0.020, nextItem.overlapSec.coerceIn(0.015, 0.085))
            } else {
                0.042
            }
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
        envGender: List<Pair<Double, Float>>,
        forceVoicedOnset: Boolean = false
    ): FloatArray {
        val out = FloatArray(outLen)
        val safeSrcF0 = srcF0Hz.coerceIn(70.0, 900.0)
        val srcPeriod = (sampleRate.toDouble() / safeSrcF0).coerceIn(sampleRate / 900.0, sampleRate / 65.0)
        val vowelStart = consonantLen.coerceIn(0, max(0, clipBuf.size - 32))
        val vowelLen = clipBuf.size - vowelStart

        if (clipBuf.size < 32 || vowelLen < 32) {
            val n = min(clipBuf.size, outLen)
            for (i in 0 until n) out[i] = clipBuf[i]
            return out
        }

        // 1. Locate phase-locked pitch marks anchored inside the steady vowel [vowelStart, end)
        //    and tracked BOTH forward to end AND backward across [0, vowelStart).
        //    Anchoring in the steady vowel prevents leading silence/breath in VCV samples from
        //    desynchronizing onset pitch marks (which otherwise causes metallic G5-like onset buzz!).
        val marks = findPitchMarksAnchored(clipBuf, vowelStart, clipBuf.size, srcPeriod)
        if (marks.isEmpty()) {
            val n = min(clipBuf.size, outLen)
            for (i in 0 until n) out[i] = clipBuf[i]
            return out
        }

        // Compute sustain loop bounds strictly inside the stretchable vowel region [vowelStart, end)
        val vowelFirstMarkIdx = marks.indexOfFirst { it >= vowelStart }.let { idx ->
            if (idx >= 0) idx else marks.lastIndex
        }
        val vowelMarkCount = (marks.size - vowelFirstMarkIdx).coerceAtLeast(1)
        val loopStartIdx = (vowelFirstMarkIdx + (vowelMarkCount * 0.15).toInt()).coerceIn(vowelFirstMarkIdx, marks.lastIndex)
        val loopEndIdx = (vowelFirstMarkIdx + (vowelMarkCount * 0.85).toInt()).coerceIn(loopStartIdx, marks.lastIndex)
        val loopSpan = max(1, loopEndIdx - loopStartIdx)

        // Precompute smooth voicing confidence across [0, onsetEnd):
        //  - Pure vowel / nasal / liquid onsets (VCV "- あ", "a あ", "a ま") stay fully TD-PSOLA pitch-shifted (1.0f)
        //    so raw recording pitch never leaks or comb-filters at the onset!
        //  - Unvoiced consonant onsets (k/t/p/s/sh/f/h) search autocorrelation across a ±16% lag tolerance
        //    (handling natural VCV onset pitch scoop) so preceding VCV vowels stay voiced (~1.0) while
        //    high-ZCR fricatives/plosives stay crisp (~0.0).
        val onsetEnd = min(vowelStart, min(clipBuf.size, outLen))
        val voicedMask = if (onsetEnd > 0) FloatArray(onsetEnd) else FloatArray(0)
        if (onsetEnd > 0) {
            if (forceVoicedOnset) {
                voicedMask.fill(1f)
            } else {
                val baseLag = srcPeriod.roundToInt().coerceIn(16, max(16, (sampleRate / 65)))
                val lagMin = max(16, (baseLag * 0.84).roundToInt())
                val lagMax = min(max(lagMin + 1, sampleRate / 65), (baseLag * 1.18).roundToInt())
                val lagStep = max(1, (lagMax - lagMin) / 8)
                val step = max(16, (0.004 * sampleRate).roundToInt())
                val blockCount = (onsetEnd + step - 1) / step
                val blockVoiced = FloatArray(blockCount)
                for (b in 0 until blockCount) {
                    val center = min(onsetEnd - 1, b * step + step / 2)
                    val winStart = (center - baseLag).coerceAtLeast(0)
                    val winEnd = (center + baseLag).coerceAtMost(clipBuf.size - lagMax - 1)
                    if (winEnd - winStart < 16) {
                        blockVoiced[b] = 1f
                        continue
                    }
                    var bestCorr = -1f
                    var zcCount = 0
                    var prevSign = clipBuf[winStart] >= 0f
                    var rmsSum = 0.0
                    for (j in winStart until winEnd) {
                        val s = clipBuf[j]
                        rmsSum += s * s
                        val curSign = s >= 0f
                        if (curSign != prevSign) {
                            zcCount++
                            prevSign = curSign
                        }
                    }
                    val rms = sqrt(rmsSum / (winEnd - winStart))
                    val zcrHz = (zcCount * 0.5 * sampleRate) / (winEnd - winStart).toDouble()
                    if (rms < 1e-3) {
                        blockVoiced[b] = 1f
                        continue
                    }
                    var lag = lagMin
                    while (lag <= lagMax) {
                        var dot = 0.0
                        var e0 = 0.0
                        var e1 = 0.0
                        var j = winStart
                        while (j < winEnd) {
                            val a = clipBuf[j].toDouble()
                            val c = clipBuf[j + lag].toDouble()
                            dot += a * c
                            e0 += a * a
                            e1 += c * c
                            j += 2
                        }
                        val corr = (dot / (sqrt(e0 * e1) + 1e-12)).toFloat()
                        if (corr > bestCorr) bestCorr = corr
                        lag += lagStep
                    }
                    val corrVoiced = ((bestCorr - 0.25f) / 0.25f).coerceIn(0f, 1f)
                    // Strong high-frequency fricative noise (ZCR > 3200 Hz) stays unvoiced
                    val zcrPenalty = if (zcrHz > 3200.0) ((zcrHz - 3200.0) / 1800.0).toFloat().coerceIn(0f, 1f) else 0f
                    blockVoiced[b] = (corrVoiced * (1f - zcrPenalty * 0.85f)).coerceIn(0f, 1f)
                }
                val edgeFade = (0.012 * sampleRate).roundToInt().coerceAtLeast(1)
                for (i in 0 until onsetEnd) {
                    val pos = i.toFloat() / step.toFloat()
                    val b0 = pos.toInt().coerceIn(0, blockCount - 1)
                    val b1 = (b0 + 1).coerceIn(0, blockCount - 1)
                    val frac = (pos - b0).coerceIn(0f, 1f)
                    var vm = blockVoiced[b0] * (1f - frac) + blockVoiced[b1] * frac
                    val distToVowel = onsetEnd - i
                    if (distToVowel < edgeFade) {
                        val ramp = 1f - (distToVowel.toFloat() / edgeFade.toFloat())
                        vm = vm + (1f - vm) * ramp
                    }
                    voicedMask[i] = vm.coerceIn(0f, 1f)
                }
            }
        }

        val psolaOut = FloatArray(outLen)
        val weightOut = FloatArray(outLen)
        val halfWin = srcPeriod.roundToInt().coerceIn(20, (sampleRate / 45).coerceAtLeast(32))

        // 2. Synthesize from sample 0 across the entire note (1:1 timing in [0, vowelStart), looped in [vowelStart, end))
        var synPos = 0.0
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

            // Map continuous analysisMarkPos to pitch mark index: 1:1 through onset + vowel, then ping-pong vowel loop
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
            val kMin = max(-halfWin, -centerOut)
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
                psolaOut[outIdx] += sample * win
                weightOut[outIdx] += win
            }

            // Advance synthesis by 1 target pitch period, and analysis proportionally to real time (1:1 timing!)
            synPos += synPeriod
            analysisMarkPos += synPeriod / srcPeriod
        }

        // 3. Normalize overlap-add output; blend natural unvoiced consonants in [0, onsetEnd) via voicedMask
        for (i in 0 until outLen) {
            val w = weightOut[i]
            val pSample = if (w > 1e-4f) psolaOut[i] / max(w, 0.55f) else 0f
            out[i] = if (i < onsetEnd) {
                val vm = voicedMask[i]
                clipBuf[i] * (1f - vm) + pSample * vm
            } else {
                pSample
            }
        }
        return out
    }

    /**
     * Locates phase-consistent pitch marks anchored inside the steady vowel `[anchorStart, end)`
     * and marched BOTH forward to `end` and backward to `0` so leading silence/breath in VCV samples
     * never desynchronizes glottal epochs across the vowel onset.
     */
    private fun findPitchMarksAnchored(samples: FloatArray, anchorStart: Int, end: Int, period: Double): IntArray {
        val safeEnd = min(samples.size, end)
        if (safeEnd < 16 || period < 8.0) return intArrayOf(0)
        val anchorLo = anchorStart.coerceIn(0, max(0, safeEnd - 16))
        val anchorHi = min(safeEnd - 1, anchorLo + max(8, (period * 1.15).roundToInt()))
        var anchorPos = anchorLo
        var bestVal = Float.NEGATIVE_INFINITY
        for (i in anchorLo..anchorHi) {
            if (samples[i] > bestVal) {
                bestVal = samples[i]
                anchorPos = i
            }
        }

        val searchRadius = max(4, (period * 0.24).roundToInt())
        val minStep = max(4, (period * 0.65).roundToInt())

        // Backward march from anchorPos to 0
        val backward = ArrayList<Int>((anchorPos / period).toInt() + 4)
        var backCursor = anchorPos.toDouble() - period
        var lastBack = anchorPos
        while (backCursor >= 0.0) {
            val lo = max(0, (backCursor - searchRadius).roundToInt())
            val hi = min(lastBack - minStep, (backCursor + searchRadius).roundToInt())
            if (lo > hi) {
                val fixed = (lastBack - period.roundToInt()).coerceAtLeast(0)
                if (fixed >= lastBack) break
                backward.add(fixed)
                lastBack = fixed
                backCursor = fixed.toDouble() - period
                continue
            }
            var peakPos = backCursor.roundToInt().coerceIn(lo, hi)
            var peakVal = Float.NEGATIVE_INFINITY
            var maxAbs = 0f
            for (i in lo..hi) {
                val v = samples[i]
                val av = abs(v)
                if (av > maxAbs) maxAbs = av
                if (v > peakVal) {
                    peakVal = v
                    peakPos = i
                }
            }
            // In near-silent regions, keep rigid period spacing so phase stays locked across pauses/stops
            val chosen = if (maxAbs < 0.008f) backCursor.roundToInt().coerceIn(lo, hi) else peakPos
            backward.add(chosen)
            lastBack = chosen
            backCursor = chosen.toDouble() - period
        }

        // Forward march from anchorPos to safeEnd
        val forward = ArrayList<Int>(((safeEnd - anchorPos) / period).toInt() + 4)
        forward.add(anchorPos)
        var fwdCursor = anchorPos.toDouble() + period
        while (fwdCursor < safeEnd - 4) {
            val lo = max(forward.last() + minStep, (fwdCursor - searchRadius).roundToInt())
            val hi = min(safeEnd - 1, (fwdCursor + searchRadius).roundToInt())
            if (lo > hi) break
            var peakPos = fwdCursor.roundToInt().coerceIn(lo, hi)
            var peakVal = Float.NEGATIVE_INFINITY
            var maxAbs = 0f
            for (i in lo..hi) {
                val v = samples[i]
                val av = abs(v)
                if (av > maxAbs) maxAbs = av
                if (v > peakVal) {
                    peakVal = v
                    peakPos = i
                }
            }
            val chosen = if (maxAbs < 0.008f) fwdCursor.roundToInt().coerceIn(lo, hi) else peakPos
            forward.add(chosen)
            fwdCursor = chosen.toDouble() + period
        }

        val combined = IntArray(backward.size + forward.size)
        for (i in backward.indices) {
            combined[i] = backward[backward.size - 1 - i]
        }
        for (i in forward.indices) {
            combined[backward.size + i] = forward[i]
        }
        return combined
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
            var maxAmp = 0.0
            for (i in fStart..fEnd) {
                val amp = frq.frameAmp.getOrElse(i) { 0.0 }
                if (amp.isFinite() && amp > maxAmp) maxAmp = amp
            }
            val ampFloor = maxAmp * 0.18
            val voiced = ArrayList<Double>(fEnd - fStart + 1)
            for (i in fStart..fEnd) {
                val f0 = frq.frameF0Hz[i]
                val amp = frq.frameAmp.getOrElse(i) { maxAmp }
                if (f0.isFinite() && f0 in 70.0..700.0 && (maxAmp <= 0.0 || amp >= ampFloor)) {
                    voiced.add(f0)
                }
            }
            if (voiced.size >= 3) {
                voiced.sort()
                return voiced[voiced.size / 2]
            }
        }
        return frq.avgFrqHz.takeIf { it in 70.0..700.0 }
    }

    /**
     * YIN fundamental frequency estimator (de Cheveigné & Kawahara 2002) with cumulative mean
     * normalized difference function + subharmonic/formant octave guard + parabolic interpolation.
     * Prevents F1 formants (~750-800 Hz ≈ G5 on vowel "あ") from fooling YIN into 2x/3x pitch!
     */
    private fun estimateSamplePitchYinHz(samples: FloatArray, start: Int, end: Int, sr: Int): Double {
        val avail = min(samples.size, end) - start.coerceAtLeast(0)
        if (avail < 256) return 261.63
        val winLen = min(2048, avail)
        val winStart = (start + max(0, (avail - winLen) / 3)).coerceIn(0, samples.size - winLen)
        val halfWin = winLen / 2
        val minLag = (sr / 660).coerceAtLeast(20)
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

        // Guard against F1 formant / upper-harmonic false lock (e.g. ~784 Hz G5 on "a"):
        // if an integer multiple lag (2x or 3x period) has an equally strong or deeper YIN dip, prefer the true fundamental.
        val candFreq = sr.toDouble() / bestTau.toDouble()
        if (candFreq > 390.0) {
            for (mult in listOf(2, 3)) {
                val center = bestTau * mult
                if (center < maxLag - 2) {
                    var bestSub = -1
                    var bestSubVal = cmndf[bestTau] + 0.06
                    for (t in max(minLag, center - 4)..min(maxLag, center + 4)) {
                        if (cmndf[t] < bestSubVal) {
                            bestSubVal = cmndf[t]
                            bestSub = t
                        }
                    }
                    if (bestSub > 0 && bestSubVal < 0.25) {
                        bestTau = bestSub
                        break
                    }
                }
            }
        }

        // Parabolic interpolation around bestTau for sub-sample precision
        val refinedTau = if (bestTau in (minLag + 1) until maxLag) {
            val s0 = cmndf[bestTau - 1]
            val s1 = cmndf[bestTau]
            val s2 = cmndf[bestTau + 1]
            val denom = 2.0 * (s0 - 2.0 * s1 + s2)
            if (abs(denom) > 1e-9) bestTau + ((s0 - s2) / denom).coerceIn(-0.5, 0.5) else bestTau.toDouble()
        } else bestTau.toDouble()

        return (sr.toDouble() / refinedTau).coerceIn(75.0, 660.0)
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
     * Lightweight RIFF PCM WAV reader (8/16/24/32-bit PCM & 32-bit float, including WAVE_FORMAT_EXTENSIBLE).
     */
    private fun readWavMonoNormalized(file: File): Pair<Int, FloatArray>? {
        if (!file.exists() || file.length() < 44L || file.length() > 35_000_000L) return null
        val bytes = file.readBytes()
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (bytes.size < 44) return null
        if (String(bytes, 0, 4) != "RIFF" || String(bytes, 8, 4) != "WAVE") return null

        var pos = 12
        var audioFmt = 1
        var isFloatFmt = false
        var channels = 1
        var sr = 44100
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0

        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4)
            val sz = bb.getInt(pos + 4)
            if (sz < 0) break
            val body = pos + 8
            if (id == "fmt " && body + 16 <= bytes.size) {
                audioFmt = bb.getShort(body).toInt() and 0xFFFF
                channels = (bb.getShort(body + 2).toInt() and 0xFFFF).coerceAtLeast(1)
                sr = bb.getInt(body + 4).coerceIn(8000, 192000)
                bitsPerSample = bb.getShort(body + 14).toInt() and 0xFFFF
                isFloatFmt = (audioFmt == 3)
                if (audioFmt == 0xFFFE && body + 26 <= bytes.size) {
                    val subFmt = bb.getShort(body + 24).toInt() and 0xFFFF
                    isFloatFmt = (subFmt == 3)
                }
            } else if (id == "data") {
                dataOffset = body
                dataSize = min(sz, bytes.size - body)
                break
            }
            val step = sz.toLong() + (sz and 1).toLong()
            if (body + step > bytes.size) break
            pos = (body + step).toInt()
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
                    isFloatFmt && bitsPerSample == 32 && p + 4 <= bytes.size -> bb.getFloat(p)
                    !isFloatFmt && bitsPerSample == 32 && p + 4 <= bytes.size -> bb.getInt(p) / 2147483648f
                    bitsPerSample == 16 && p + 2 <= bytes.size -> bb.getShort(p) / 32768f
                    bitsPerSample == 24 && p + 3 <= bytes.size -> {
                        val b0 = bytes[p].toInt() and 0xFF
                        val b1 = bytes[p + 1].toInt() and 0xFF
                        val b2 = bytes[p + 2].toInt()
                        ((b2 shl 16) or (b1 shl 8) or b0) / 8388608f
                    }
                    bitsPerSample == 8 && p < bytes.size -> ((bytes[p].toInt() and 0xFF) - 128) / 128f
                    else -> 0f
                }
                acc += if (v.isFinite()) v else 0f
            }
            mono[f] = (acc / channels).coerceIn(-1f, 1f)
        }
        return sr to mono
    }
}
