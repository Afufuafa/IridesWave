package com.irideswave.engine

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.util.Log
import com.irideswave.model.AudioEngineStats
import com.irideswave.model.AudioProcessAlgorithm
import com.irideswave.model.AudioToMidiAlgorithm
import com.irideswave.model.AudioToVocalPitchAlgorithm
import com.irideswave.model.ClipArrangementOps
import com.irideswave.model.ClipEnvelopeLane
import com.irideswave.model.CountInSoundType
import com.irideswave.model.DawProjectModel
import com.irideswave.model.DemoProjectFactory
import com.irideswave.model.DeviceBackend
import com.irideswave.model.DeviceModel
import com.irideswave.model.DiscoveredAapPlugin
import com.irideswave.model.DiscoveredClapPlugin
import com.irideswave.model.DiscoveredLanPlugin
import com.irideswave.model.EnvelopeParamType
import com.irideswave.model.EnvelopePoint
import com.irideswave.model.InstalledDiffSingerVocoder
import com.irideswave.model.InstalledRecognitionModel
import com.irideswave.model.LanBridgeServerInfo
import com.irideswave.model.MidiClipModel
import com.irideswave.model.MidiNoteModel
import com.irideswave.model.OpenUtauBuiltinVoicebanks
import com.irideswave.model.OpenUtauPhonemizer
import com.irideswave.model.OpenUtauVoicebank
import com.irideswave.model.ParameterModel
import com.irideswave.model.RecognitionDownloadProgress
import com.irideswave.model.RecognitionModelCatalog
import com.irideswave.model.RecognitionModelKind
import com.irideswave.model.RecognitionModelSpec
import com.irideswave.model.TrackModel
import com.irideswave.model.VocalBackendKind
import com.irideswave.model.VocalDownloadItem
import com.irideswave.model.VocalDownloadProgress
import com.irideswave.model.VocalLyricsAlgorithm
import com.irideswave.model.VocalPhraseSegmenter
import com.irideswave.model.VocalSegmentSpec
import com.irideswave.model.VocalSynthFingerprintParams
import com.irideswave.model.TrackPeakStereo
import com.irideswave.model.TrackType
import com.irideswave.model.TransportTelemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

data class VocalAudioAnalysisResult(
    val notes: List<MidiNoteModel>,
    val envelopes: List<ClipEnvelopeLane>
)

/**
 * High-level Kotlin facade over the native C++ DawEngine + OboeAudioDriver + AapHostManager.
 * Supports atomic full-project reload, imported audio clip playback, muted/deactivated clips,
 * and isolated offline WAV bouncing (for Audio Export & Home Screen preview playback!).
 */
class IridesAudioEngine(context: Context) : AutoCloseable {

    companion object {
        init {
            System.loadLibrary("irides_android_engine")
        }

        fun installNativeCrashHandler(crashMarkerFilePath: String) {
            runCatching { nativeInstallCrashHandler(crashMarkerFilePath) }
        }

        @JvmStatic
        private external fun nativeInstallCrashHandler(crashMarkerFilePath: String)
    }

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var nativeHandle: Long = nativeCreate()
    private var telemetryJob: Job? = null
    private val audioCache = ConcurrentHashMap<String, DecodedAudioBuffer>()
    private val decodeLocks = ConcurrentHashMap<String, Any>()
    @Volatile
    private var defaultSf2Loaded = false
    // User-imported .sf2 banks live in slots 1..15 of the native pool, keyed by their file path.
    // Access-order map so the oldest untouched imported bank is the first eviction candidate.
    private val soundFontSlots = java.util.LinkedHashMap<String, Int>(16, 0.75f, true)
    private val kMaxSoundFontSlots = 64
    /** Approximate resident size of each loaded bank slot (the pool keeps the whole .sf2 in memory). */
    private val soundFontSlotBytes = HashMap<Int, Long>()
    /** Soft budget derived from the process heap; eviction starts once loaded banks exceed it. */
    private val soundFontBudgetBytes: Long by lazy {
        (Runtime.getRuntime().maxMemory() / 8).coerceIn(64L * 1024 * 1024, 512L * 1024 * 1024)
    }
    /** Path of the last imported bank that could not be loaded and fell back to the bundled slot. */
    @Volatile
    var lastSoundFontFallbackPath: String? = null
        private set

    /**
     * Lazily extracts bundled GeneralUser-GS.sf2 once to app filesDir and loads it into the
     * shared native SoundFontBankPool ONLY when a SoundFont instrument is actually attached.
     * Saves ~65–95 MB RAM on sessions that don't use SoundFont instruments.
     */
    fun ensureDefaultSoundFontLoaded(): Boolean {
        if (defaultSf2Loaded && nativeIsSoundFontBankLoadedAt(0)) return true
        synchronized(this) {
            if (defaultSf2Loaded && nativeIsSoundFontBankLoadedAt(0)) return true
            val ok = runCatching {
                val sfDir = File(appContext.filesDir, "soundfonts").apply { mkdirs() }
                val target = File(sfDir, "GeneralUser-GS.sf2")
                if (!target.exists() || target.length() < 10_000_000L) {
                    appContext.assets.open("soundfonts/GeneralUser-GS.sf2").use { input ->
                        val tmp = File(sfDir, "GeneralUser-GS.sf2.tmp")
                        tmp.outputStream().use { output -> input.copyTo(output, bufferSize = 65536) }
                        if (!tmp.renameTo(target)) {
                            tmp.copyTo(target, overwrite = true)
                            tmp.delete()
                        }
                    }
                }
                nativeLoadSoundFontBank(target.absolutePath)
            }.getOrDefault(false)
            defaultSf2Loaded = ok && nativeIsSoundFontBankLoadedAt(0)
            return defaultSf2Loaded
        }
    }

    /**
     * Slot for [path]. Slots 1..63 hold user banks; newest use is kept at the tail (access order).
     * When every slot is taken by a loaded or mapped bank, the least recently used bank whose slot
     * has no live node clone is evicted and its slot reused. Returns 0 when nothing can be freed.
     */
    private fun soundFontSlotFor(path: String): Int = synchronized(soundFontSlots) {
        soundFontSlots[path]?.let { return it }
        val need = File(path).length().coerceAtLeast(0L)
        // 1) Evict least-recently-used banks (nothing cloned by a live node) until the new bank fits.
        val lru = soundFontSlots.entries.iterator()
        while (lru.hasNext() && soundFontSlotBytes.values.sum() + need > soundFontBudgetBytes) {
            val e = lru.next()
            if (nativeUnloadSoundFontBankAt(e.value)) {
                lru.remove()
                soundFontSlotBytes.remove(e.value)
            }
        }
        // 2) Take the first slot not mapped and not loaded, else recycle an evicted slot.
        val mapped = soundFontSlots.values.toSet()
        var free = (1 until kMaxSoundFontSlots).firstOrNull { it !in mapped && !nativeIsSoundFontBankLoadedAt(it) }
        if (free == null) {
            val lru2 = soundFontSlots.entries.iterator()
            while (lru2.hasNext()) {
                val e = lru2.next()
                if (nativeUnloadSoundFontBankAt(e.value)) {
                    lru2.remove()
                    soundFontSlotBytes.remove(e.value)
                    free = e.value
                    break
                }
            }
        }
        val slot = free ?: 0
        if (slot != 0) soundFontSlots[path] = slot
        slot
    }

    /** (banks currently resident, bytes they occupy) for the SoundFont manager UI. */
    fun soundFontPoolStatus(): Pair<Int, Long> = synchronized(soundFontSlots) {
        val loaded = soundFontSlots.values.count { slot -> slot != 0 && nativeIsSoundFontBankLoadedAt(slot) }
        loaded to soundFontSlotBytes.values.sum()
    }

    fun soundFontPoolBudgetBytes(): Long = soundFontBudgetBytes

    /**
     * Makes sure [path] is loaded into its native slot and returns that slot. Blank/missing paths
     * fall back to the bundled bank (slot 0), so a deleted import never silences a track.
     */
    fun ensureSoundFontBankForPath(path: String?): Int {
        if (path.isNullOrBlank() || !File(path).isFile) {
            ensureDefaultSoundFontLoaded()
            return 0
        }
        if (defaultSf2Loaded && path == bundledSoundFontPath) return 0
        val slot = soundFontSlotFor(path)
        if (slot == 0) {
            lastSoundFontFallbackPath = path
            ensureDefaultSoundFontLoaded()
            return 0
        }
        if (nativeIsSoundFontBankLoadedAt(slot)) {
            soundFontSlotBytes[slot] = File(path).length().coerceAtLeast(0L)
            return slot
        }
        return if (nativeLoadSoundFontBankAt(slot, path)) {
            soundFontSlotBytes[slot] = File(path).length().coerceAtLeast(0L)
            lastSoundFontFallbackPath = null
            slot
        } else {
            lastSoundFontFallbackPath = path
            ensureDefaultSoundFontLoaded()
            0
        }
    }

    private val bundledSoundFontPath: String
        get() = File(File(appContext.filesDir, "soundfonts"), "GeneralUser-GS.sf2").absolutePath

    fun releaseUnusedSoundFontIfIdle() {
        synchronized(this) {
            if (defaultSf2Loaded && nativeUnloadSoundFontBankIfUnused()) {
                defaultSf2Loaded = false
            }
        }
    }

    fun trimMemory(activeAudioPaths: Set<String>? = null, releaseOnnxIfIdle: Boolean = true) {
        if (activeAudioPaths != null) {
            val stale = audioCache.keys.filterNot { it in activeAudioPaths }
            for (p in stale) {
                audioCache.remove(p)
                nativeAudioPoolRemove(p)
            }
        }
        releaseUnusedSoundFontIfIdle()
        if (releaseOnnxIfIdle) {
            // Idle-safe: NEVER closes an OrtSession while DiffSinger inference is actively running!
            vocalManager.closeOnnxSessionsIfIdle()
        }
        if (activeAudioPaths == null) {
            // System memory pressure (onTrimMemory): shrink cached vocal PCM gently without killing active sessions
            vocalManager.trimSegmentCache(targetMaxBytes = 16L * 1024L * 1024L)
        }
        nativePurgeAllocator()
    }

    val aapHost = AapHostManager(context) { trackIndex, slotIndex, pluginId ->
        android.util.Log.w("IridesAudioEngine", "Slot ($trackIndex,$slotIndex) plugin crashed: $pluginId")
    }

    val clapHost = ClapHostManager(context) { path -> nativeScanClapFile(path) }
    val vocalManager = OpenUtauVoicebankManager(context)
    val recognitionManager = AudioRecognitionManager(appContext)

    private val _telemetry = MutableStateFlow(TransportTelemetry())
    val telemetry: StateFlow<TransportTelemetry> = _telemetry.asStateFlow()

    private val _audioStats = MutableStateFlow(AudioEngineStats())
    val audioStats: StateFlow<AudioEngineStats> = _audioStats.asStateFlow()

    private val _discoveredAapPlugins = MutableStateFlow<List<DiscoveredAapPlugin>>(emptyList())
    val discoveredAapPlugins: StateFlow<List<DiscoveredAapPlugin>> = _discoveredAapPlugins.asStateFlow()

    private val _discoveredClapPlugins = MutableStateFlow<List<DiscoveredClapPlugin>>(emptyList())
    val discoveredClapPlugins: StateFlow<List<DiscoveredClapPlugin>> = _discoveredClapPlugins.asStateFlow()

    private val _discoveredLanServers = MutableStateFlow<List<LanBridgeServerInfo>>(emptyList())
    val discoveredLanServers: StateFlow<List<LanBridgeServerInfo>> = _discoveredLanServers.asStateFlow()

    private val _connectedLanServer = MutableStateFlow<LanBridgeServerInfo?>(null)
    val connectedLanServer: StateFlow<LanBridgeServerInfo?> = _connectedLanServer.asStateFlow()

    private val _discoveredLanPlugins = MutableStateFlow<List<DiscoveredLanPlugin>>(emptyList())
    val discoveredLanPlugins: StateFlow<List<DiscoveredLanPlugin>> = _discoveredLanPlugins.asStateFlow()

    private val _vocalVoicebanks = MutableStateFlow<List<OpenUtauVoicebank>>(OpenUtauBuiltinVoicebanks.bundled)
    val vocalVoicebanks: StateFlow<List<OpenUtauVoicebank>> = _vocalVoicebanks.asStateFlow()

    private val _installedVocoders = MutableStateFlow<List<InstalledDiffSingerVocoder>>(emptyList())
    val installedVocoders: StateFlow<List<InstalledDiffSingerVocoder>> = _installedVocoders.asStateFlow()

    private val _vocalBusyMessage = MutableStateFlow<String?>(null)
    val vocalBusyMessage: StateFlow<String?> = _vocalBusyMessage.asStateFlow()

    /**
     * Per-clip vocal render completion progress (`(trackIndex to clipId) -> 0f..1f`).
     * Absent entries mean either 100% rendered or non-external-voicebank clips.
     * Drives the Vocaloid-style bottom-to-top progress fill directly inside Arrangement clips!
     */
    private val _vocalClipRenderProgress = MutableStateFlow<Map<Pair<Int, String>, Float>>(emptyMap())
    val vocalClipRenderProgress: StateFlow<Map<Pair<Int, String>, Float>> = _vocalClipRenderProgress.asStateFlow()

    /**
     * Per-clip rendered vocal mono waveform peaks (`(trackIndex to clipId) -> ~240 normalized peaks 0f..1f`),
     * aligned to `[clip.startBeat, clip.endBeat)` for direct Arrangement / Piano Roll waveform overlays!
     */
    private val _vocalClipWaveforms = MutableStateFlow<Map<Pair<Int, String>, List<Float>>>(emptyMap())
    val vocalClipWaveforms: StateFlow<Map<Pair<Int, String>, List<Float>>> = _vocalClipWaveforms.asStateFlow()

    private val _vocalMissingVocoder = MutableStateFlow<String?>(null)
    val vocalMissingVocoder: StateFlow<String?> = _vocalMissingVocoder.asStateFlow()

    private val _vocalDownloadProgress = MutableStateFlow<VocalDownloadProgress?>(null)
    val vocalDownloadProgress: StateFlow<VocalDownloadProgress?> = _vocalDownloadProgress.asStateFlow()

    private val _installedRecognitionModels = MutableStateFlow<List<InstalledRecognitionModel>>(emptyList())
    val installedRecognitionModels: StateFlow<List<InstalledRecognitionModel>> = _installedRecognitionModels.asStateFlow()

    private val _recognitionDownloadProgress = MutableStateFlow<RecognitionDownloadProgress?>(null)
    val recognitionDownloadProgress: StateFlow<RecognitionDownloadProgress?> = _recognitionDownloadProgress.asStateFlow()

    private val _lastRecognitionDiagnostic = MutableStateFlow<String?>(null)
    val lastRecognitionDiagnostic: StateFlow<String?> = _lastRecognitionDiagnostic.asStateFlow()

    @Volatile
    private var diffSingerSteps: Int = 10

    @Volatile
    private var isClosed: Boolean = false

    @Volatile
    private var audioPausedForBackground: Boolean = false

    private val engineGeneration = AtomicLong(0L)
    private val latestTrackClips = ConcurrentHashMap<Int, List<MidiClipModel>>()
    private val pendingAudioReloadJobs = ConcurrentHashMap<Int, Job>()
    private val aapPresetFeedbackBaseline = ConcurrentHashMap<Pair<Int, Int>, Long>()
    private val aapUndoRestoreLocks = ConcurrentHashMap<Pair<Int, Int>, kotlinx.coroutines.sync.Mutex>()
    private val aapUndoRestoreEpoch = ConcurrentHashMap<Pair<Int, Int>, AtomicLong>()
    private val vocalRenderJobs = ConcurrentHashMap<Int, Job>()
    private val vocalRenderCancelFlags = ConcurrentHashMap<Int, AtomicBoolean>()
    private val vocalTrackMountedSignature = ConcurrentHashMap<Int, String>()
    private var onnxIdleReleaseJob: Job? = null

    private fun scheduleOnnxIdleRelease(delayMs: Long = 8_000L) {
        onnxIdleReleaseJob?.cancel()
        onnxIdleReleaseJob = scope.launch(Dispatchers.IO) {
            delay(delayMs)
            if (!isClosed && vocalRenderCancelFlags.isEmpty() && vocalRenderJobs.values.none { it.isActive }) {
                if (vocalManager.closeOnnxSessionsIfIdle()) {
                    nativePurgeAllocator()
                }
            }
        }
    }

    fun cancelVocalRenderJob(trackIdx: Int) {
        vocalRenderCancelFlags.remove(trackIdx)?.set(true)
        vocalRenderJobs.remove(trackIdx)?.cancel()
        clearTrackVocalProgress(trackIdx)
        refreshVocalBusyMessageIfIdle()
    }

    fun cancelAllVocalRenderJobs() {
        vocalRenderCancelFlags.values.forEach { it.set(true) }
        vocalRenderCancelFlags.clear()
        vocalRenderJobs.values.forEach { it.cancel() }
        vocalRenderJobs.clear()
        vocalTrackMountedSignature.clear()
        _vocalClipRenderProgress.value = emptyMap()
        _vocalClipWaveforms.value = emptyMap()
        _vocalBusyMessage.value = null
    }

    private fun clearTrackVocalWaveforms(trackIdx: Int) {
        _vocalClipWaveforms.update { cur ->
            if (cur.keys.none { it.first == trackIdx }) cur
            else cur.filterKeys { it.first != trackIdx }
        }
    }

    private fun publishVocalClipWaveforms(
        trackIdx: Int,
        activeClips: List<MidiClipModel>,
        segments: Collection<RenderedVocalPhraseResult>
    ) {
        val bucketCount = 240
        val trackMap = LinkedHashMap<String, List<Float>>(activeClips.size)
        for (clip in activeClips) {
            val clipLen = clip.lengthBeats
            if (clipLen <= 1e-4) continue
            val clipStart = clip.startBeat
            val clipEnd = clip.endBeat
            val raw = FloatArray(bucketCount)
            var maxPeak = 0f
            var anyOverlap = false
            for (seg in segments) {
                val left = seg.left
                val sr = seg.sampleRate
                if (left.isEmpty() || sr <= 0) continue
                val secPerBeat = 60.0 / seg.bpm.coerceIn(40.0, 240.0)
                val segStart = seg.startBeat
                val segDurBeats = (left.size.toDouble() / sr.toDouble()) / secPerBeat
                val segEnd = segStart + segDurBeats
                if (segEnd <= clipStart || segStart >= clipEnd) continue
                anyOverlap = true

                val b0 = (((kotlin.math.max(clipStart, segStart) - clipStart) / clipLen) * bucketCount)
                    .toInt().coerceIn(0, bucketCount - 1)
                val b1 = (kotlin.math.ceil(((kotlin.math.min(clipEnd, segEnd) - clipStart) / clipLen) * bucketCount))
                    .toInt().coerceIn(b0 + 1, bucketCount)
                val right = seg.right
                val hasRight = right.size == left.size

                for (b in b0 until b1) {
                    val bStartBeat = clipStart + (b.toDouble() / bucketCount) * clipLen
                    val bEndBeat = clipStart + ((b + 1).toDouble() / bucketCount) * clipLen
                    val s0 = (((bStartBeat - segStart) * secPerBeat) * sr).toInt().coerceIn(0, left.lastIndex)
                    val s1 = (((bEndBeat - segStart) * secPerBeat) * sr).toInt().coerceIn(s0 + 1, left.size)
                    val span = s1 - s0
                    val step = if (span > 256) (span / 128).coerceAtLeast(1) else 1
                    var peak = raw[b]
                    var idx = s0
                    while (idx < s1) {
                        val v = if (hasRight) {
                            kotlin.math.abs(0.5f * (left[idx] + right[idx]))
                        } else {
                            kotlin.math.abs(left[idx])
                        }
                        if (v > peak) peak = v
                        idx += step
                    }
                    raw[b] = peak
                    if (peak > maxPeak) maxPeak = peak
                }
            }
            if (anyOverlap) {
                val norm = if (maxPeak > 1e-4f) (1f / maxPeak) else 0f
                trackMap[clip.id] = List(bucketCount) { i -> (raw[i] * norm).coerceIn(0f, 1f) }
            }
        }

        _vocalClipWaveforms.update { cur ->
            val next = LinkedHashMap<Pair<Int, String>, List<Float>>(cur.size + trackMap.size)
            for ((k, v) in cur) {
                if (k.first != trackIdx) next[k] = v
            }
            for ((cid, peaks) in trackMap) {
                next[trackIdx to cid] = peaks
            }
            next
        }
    }

    fun setRemoteVocalServer(enabled: Boolean, host: String, port: Int = LanBridgeManager.DEFAULT_CONTROL_PORT) {
        vocalManager.setRemoteVocalServer(enabled, host, port)
        val cleanHost = host.trim()
        if (enabled && cleanHost.isNotEmpty()) {
            scope.launch {
                runCatching { probeRemoteStudioStatus(cleanHost, port) }
            }
        }
    }

    fun configureRemoteVocalServer(enabled: Boolean, host: String, port: Int = LanBridgeManager.DEFAULT_CONTROL_PORT) {
        setRemoteVocalServer(enabled, host, port)
    }

    suspend fun probeRemoteStudioStatus(host: String, port: Int = LanBridgeManager.DEFAULT_CONTROL_PORT): RemoteStudioStatus? {
        val status = LanBridgeManager.probeRemoteStudioStatus(host, port)
        if (status != null) {
            vocalManager.updateRemotePcVoicebanks(
                names = status.voicebanks,
                providerLabel = status.vocalProvider.ifBlank { "PC" },
                host = status.host,
                controlPort = status.controlPort
            )
            _vocalVoicebanks.value = vocalManager.scanVoicebanks()
        }
        return status
    }

    fun getVocalDiskCacheStats(): Pair<Int, Long> = vocalManager.getVocalDiskCacheStats()

    fun clearVocalDiskCache(): Boolean {
        vocalTrackMountedSignature.clear()
        _vocalClipWaveforms.value = emptyMap()
        return vocalManager.clearVocalDiskCache()
    }

    private fun clearTrackVocalProgress(trackIdx: Int) {
        _vocalClipRenderProgress.update { cur ->
            if (cur.keys.none { it.first == trackIdx }) cur
            else cur.filterKeys { it.first != trackIdx }
        }
    }

    private fun updateTrackVocalProgress(trackIdx: Int, byClipId: Map<String, Float>) {
        _vocalClipRenderProgress.update { cur ->
            val next = LinkedHashMap<Pair<Int, String>, Float>(cur.size + byClipId.size)
            for ((k, v) in cur) {
                if (k.first != trackIdx) next[k] = v
            }
            for ((cid, prog) in byClipId) {
                if (prog < 0.999f) {
                    next[trackIdx to cid] = prog.coerceIn(0f, 1f)
                }
            }
            next
        }
    }

    private fun refreshVocalBusyMessageIfIdle() {
        if (vocalRenderCancelFlags.isEmpty() || vocalRenderJobs.values.none { it.isActive }) {
            _vocalBusyMessage.value = null
            // Release heavy DiffSinger ONNX sessions & purge native allocator shortly after rendering finishes
            // so post-render playback stays lean and never triggers Android LMK / GC stutters!
            scheduleOnnxIdleRelease(delayMs = 8_000L)
        }
    }

    fun setDiffSingerSteps(steps: Int) {
        diffSingerSteps = steps.coerceIn(4, 50)
    }

    fun dismissMissingVocoderHint() {
        _vocalMissingVocoder.value = null
    }

    init {
        installAndroidIcuHanziPinyinResolver()
        scanClapPlugins()
        scanVocalVoicebanks()
        scanRecognitionModels()
    }

    /**
     * Installs Android API 29+ built-in ICU4J `Han-Latin` transliterator covering all 20,992+
     * CJK Unified Ideographs so NO Chinese lyric character ever falls back to a random vowel!
     */
    private fun installAndroidIcuHanziPinyinResolver() {
        if (OpenUtauPhonemizer.externalHanziPinyinResolver != null) return
        val transliterator = runCatching {
            android.icu.text.Transliterator.getInstance("Han-Latin")
        }.getOrNull() ?: return
        val icuLock = Any()
        OpenUtauPhonemizer.externalHanziPinyinResolver = { ch ->
            runCatching {
                val rawLatin = synchronized(icuLock) { transliterator.transliterate(ch.toString()) }
                // Preserve ü (lv/nv/lve/nve) as 'v' BEFORE stripping NFD tone diacritics!
                val withV = rawLatin.lowercase()
                    .replace('ǖ', 'v').replace('ǘ', 'v').replace('ǚ', 'v').replace('ǜ', 'v').replace('ü', 'v')
                val nfd = java.text.Normalizer.normalize(withV, java.text.Normalizer.Form.NFD)
                val ascii = nfd.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
                    .replace(Regex("[^a-z]"), "")
                ascii.takeIf { it.isNotEmpty() }
            }.getOrNull()
        }
    }

    fun start(): Boolean {
        if (isClosed || nativeHandle == 0L) return false
        val ok = nativeStartAudio(nativeHandle)
        refreshAudioStats()
        if (ok && telemetryJob == null) {
            telemetryJob = scope.launch {
                var idleZeroTicks = 0
                var nextLatencyCheck = 0L
                while (isActive) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    if(now>=nextLatencyCheck){ nativeRefreshPdc(nativeHandle); nextLatencyCheck=now+1000 }

                    val raw = nativePollTelemetry(nativeHandle)
                    var playingNow = false
                    if (raw.size >= 11) {
                        playingNow = raw[0] > 0.5f
                        val masterL = raw[6]
                        val masterR = raw[7]
                        val cpuPct = raw[10].coerceIn(0f, 100f)
                        val stereoCount = (raw.size - 11) / 2
                        var maxPeak = maxOf(masterL, masterR)
                        for (idx in 0 until stereoCount) {
                            val pl = raw[11 + idx * 2]
                            val pr = raw[11 + idx * 2 + 1]
                            if (pl > maxPeak) maxPeak = pl
                            if (pr > maxPeak) maxPeak = pr
                        }
                        val prev = _telemetry.value
                        val cpuChanged = kotlin.math.abs(cpuPct - prev.cpuLoadPercent) >= 0.5f
                        val posChanged = kotlin.math.abs(raw[2].toDouble() - prev.beatPosition) > 1e-4 ||
                            kotlin.math.abs(raw[1].toDouble() - prev.bpm) > 1e-3 ||
                            playingNow != prev.playing ||
                            (raw[8] > 0.5f) != prev.loopEnabled ||
                            (raw[9] > 0.5f) != prev.metronomeEnabled ||
                            cpuChanged ||
                            stereoCount != prev.trackMeters.size
                        val activeSignal = playingNow || maxPeak > 0.002f
                        if (activeSignal || posChanged || idleZeroTicks < 2) {
                            idleZeroTicks = if (activeSignal || posChanged) 0 else (idleZeroTicks + 1)
                            val meters = List(stereoCount) { idx ->
                                TrackPeakStereo(
                                    left = raw[11 + idx * 2],
                                    right = raw[11 + idx * 2 + 1]
                                )
                            }
                            _telemetry.value = TransportTelemetry(
                                playing = playingNow,
                                bpm = raw[1].toDouble(),
                                beatPosition = raw[2].toDouble(),
                                bar = raw[3].toInt().coerceAtLeast(1),
                                beatInBar = raw[4].toInt().coerceAtLeast(1),
                                beatPhase = raw[5],
                                masterPeakL = masterL,
                                masterPeakR = masterR,
                                loopEnabled = raw[8] > 0.5f,
                                metronomeEnabled = raw[9] > 0.5f,
                                cpuLoadPercent = cpuPct,
                                trackMeters = meters
                            )
                        }
                    }
                    delay(if (playingNow) 16L else 80L)
                }
            }
        }
        return ok
    }

    fun pauseAudio() {
        if (isClosed || nativeHandle == 0L) return
        audioPausedForBackground = true
        nativeStop(nativeHandle)
        telemetryJob?.cancel()
        telemetryJob = null
        nativeStopAudio(nativeHandle)
        _telemetry.update { it.copy(playing = false, cpuLoadPercent = 0f) }
    }

    fun resumeAudio() {
        if (isClosed || nativeHandle == 0L || !audioPausedForBackground) return
        audioPausedForBackground = false
        start()
    }

    fun restartAudio(): Boolean {
        val ok = nativeRestartAudio(nativeHandle)
        refreshAudioStats()
        return ok
    }

    fun setBufferMultiplier(multiplier: Int) {
        nativeSetBufferMultiplier(nativeHandle, multiplier)
        refreshAudioStats()
    }

    fun setOutputDeviceId(deviceId: Int): Boolean {
        val ok = nativeSetOutputDeviceId(nativeHandle, deviceId)
        refreshAudioStats()
        return ok
    }

    fun refreshAudioStats() {
        val s = nativeGetAudioStats(nativeHandle)
        if (s.size >= 4) {
            _audioStats.value = AudioEngineStats(
                sampleRate = s[0],
                framesPerBurst = s[1],
                bufferSizeFrames = s[2],
                bufferMultiplier = s[3]
            )
        }
    }

    private val nativePcmSink = object : NativePcmSink {
        override fun begin(filePath: String, sampleRate: Int, estimatedFrames: Int): Long {
            return nativeAudioPoolBegin(sampleRate, estimatedFrames)
        }
        override fun append(sessionId: Long, left: ShortArray, right: ShortArray, count: Int) {
            nativeAudioPoolAppend(sessionId, left, right, count)
        }
        override fun finish(sessionId: Long, filePath: String, sampleRate: Int): Long {
            return nativeAudioPoolFinish(sessionId, filePath, sampleRate)
        }
        override fun abort(sessionId: Long) {
            nativeAudioPoolAbort(sessionId)
        }
    }

    fun probeAudioDurationSec(file: File): Double? = AudioFileImporter.probeDurationSec(file)

    fun probeAudioUriDurationSec(uri: Uri): Double? = AudioFileImporter.probeUriDurationSec(appContext, uri)

    fun cacheDecodedAudio(buffer: DecodedAudioBuffer) {
        audioCache[buffer.filePath] = buffer
    }

    fun decodeAndCacheAudio(file: File, onProgress: ((Float) -> Unit)? = null): DecodedAudioBuffer? {
        return getOrDecodeAudio(file.absolutePath, onProgress)
    }

    fun getOrDecodeAudio(path: String, onProgress: ((Float) -> Unit)? = null): DecodedAudioBuffer? {
        val fastCached = audioCache[path]
        if (fastCached != null && nativeAudioPoolHas(path)) {
            onProgress?.invoke(1f)
            return fastCached
        }
        // Never decode on the UI thread: MediaCodec.dequeueOutputBuffer blocks and previously caused
        // "Input dispatching timed out" ANRs. Callers must dispatch to Dispatchers.IO.
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            android.util.Log.e(
                "IridesAudioEngine",
                "getOrDecodeAudio() must not run on the main thread (would block in MediaCodec): $path"
            )
            return null
        }
        val lock = decodeLocks.computeIfAbsent(path) { Any() }
        synchronized(lock) {
            val cached = audioCache[path]
            if (cached != null && nativeAudioPoolHas(path)) {
                onProgress?.invoke(1f)
                return cached
            }
            val decoded = AudioFileImporter.decodeFile(File(path), nativePcmSink, onProgress) ?: return null
            audioCache[path] = decoded
            return decoded
        }
    }

    fun renameCachedAudio(oldPath: String, newPath: String) {
        val oldBuf = audioCache.remove(oldPath)
        if (oldBuf != null) {
            audioCache[newPath] = oldBuf.copy(filePath = newPath)
        }
        nativeAudioPoolRename(oldPath, newPath)
    }

    fun removeCachedAudio(path: String) {
        audioCache.remove(path)
        nativeAudioPoolRemove(path)
    }

    private fun cancelPendingAudioReloadJobs() {
        val jobs = pendingAudioReloadJobs.values.toList()
        pendingAudioReloadJobs.clear()
        jobs.forEach { it.cancel() }
    }

    /**
     * Resolves an audio clip file path with safe fallbacks for app updates or project restores
     * where files may have moved under filesDir/audio or filesDir/projects/<proj>/samples.
     */
    private fun resolveAudioFilePath(rawPath: String): String {
        if (rawPath.isBlank()) return rawPath
        val direct = File(rawPath)
        if (direct.isFile) return rawPath
        val name = direct.name
        if (name.isBlank()) return rawPath
        val audioFallback = File(appContext.filesDir, "audio/$name")
        if (audioFallback.isFile) return audioFallback.absolutePath
        val projectsDir = File(appContext.filesDir, "projects")
        val projDirs = projectsDir.listFiles()
        if (projDirs != null) {
            for (projDir in projDirs) {
                if (!projDir.isDirectory) continue
                val sampleFallback = File(projDir, "samples/$name")
                if (sampleFallback.isFile) return sampleFallback.absolutePath
            }
        }
        return rawPath
    }

    fun loadProject(project: DawProjectModel, resetTransport: Boolean = false) {
        engineGeneration.incrementAndGet()
        cancelPendingAudioReloadJobs()
        latestTrackClips.clear()
        cancelAllVocalRenderJobs()
        if (resetTransport) {
            nativeResetTransport(nativeHandle)
        }
        loadProjectIntoHandle(nativeHandle, project, offlineSync = false)
        if (resetTransport) {
            nativeStop(nativeHandle)
            nativeSeekBeat(nativeHandle, 0.0)
            _telemetry.value = _telemetry.value.copy(
                playing = false,
                bpm = project.bpm,
                beatPosition = 0.0,
                bar = 1,
                beatInBar = 1,
                beatPhase = 0f,
                masterPeakL = 0f,
                masterPeakR = 0f
            )
        }
        val referencedAudio = project.tracks.flatMap { t ->
            t.clips.flatMap { clip ->
                val raw = clip.audioFilePath ?: return@flatMap emptyList()
                val resolved = resolveAudioFilePath(raw)
                if (resolved != raw) listOf(raw, resolved) else listOf(raw)
            }
        }.toSet()
        val hasExternalVocal = project.tracks.any { t ->
            t.devices.any { it.backend == DeviceBackend.OPENUTAU_VOCAL && resolveVoicebankForDevice(it).backend != VocalBackendKind.BUILTIN_FORMANT }
        }
        // Keep warm ONNX sessions alive when the project actively uses DiffSinger/UTAU; only close when idle & unused!
        trimMemory(referencedAudio, releaseOnnxIfIdle = !hasExternalVocal)
    }

    fun unloadProjectForHome() {
        engineGeneration.incrementAndGet()
        cancelPendingAudioReloadJobs()
        latestTrackClips.clear()
        cancelAllVocalRenderJobs()
        nativeResetTransport(nativeHandle)
        nativeClearTracks(nativeHandle)
        aapHost.releaseAllSlots()
        aapPresetFeedbackBaseline.clear()
        _telemetry.value = _telemetry.value.copy(
            playing = false,
            beatPosition = 0.0,
            bar = 1,
            beatInBar = 1,
            beatPhase = 0f,
            masterPeakL = 0f,
            masterPeakR = 0f,
            trackMeters = emptyList()
        )
        trimMemory(emptySet(), releaseOnnxIfIdle = true)
    }

    private fun loadProjectIntoHandle(handle: Long, project: DawProjectModel, offlineSync: Boolean = false) {
        nativeClearTracks(handle)
        if (!offlineSync && handle == nativeHandle) {
            aapHost.releaseAllSlots()
            aapPresetFeedbackBaseline.clear()
        }
        nativeSetBpm(handle, project.bpm)
        nativeSetLoop(handle, project.loopEnabled, project.loopStartBeat, project.loopEndBeat)
        nativeSetMetronome(handle, project.metronomeEnabled)
        nativeSetMasterVolume(handle, project.masterVolume)
        val groupByUid = project.tracks.filter { it.isGroupTrack }.associateBy { it.trackUid }
        project.tracks.forEach { track ->
            val parentGroup = track.groupId?.let { groupByUid[it] }
            addTrackToHandle(handle, track, parentGroup, bpm = project.bpm, offlineSync = offlineSync)
        }
        val packet = MixGraphPacket.encode(project)
        check(nativeSetMixGraph(handle, packet)) { "Engine rejected project mixer routing" }
        if (!offlineSync && handle == nativeHandle) { liveMixPacket = packet; liveMixProject = project }
    }

    private var liveMixProject: DawProjectModel? = null
    fun previewMixerGain(project: DawProjectModel, id: String?, gain: Float) {
        if (id == null) { setMasterVolume(gain); return }
        val track = project.tracks.find { it.trackUid == id }
        if (track != null) {
            applyEffectiveMixer(nativeHandle, track.index, track.copy(volume=gain), project.tracks.find { it.isGroupTrack && it.trackUid == track.groupId }); return
        }
        val ordered = com.irideswave.model.MixerRouting.orderedBuses(project.mixBuses, emptyList()) ?: return
        val index = ordered.indexOfFirst { it.id == id }; if(index < 0) return
        val b = ordered[index]; nativeSetBusControls(nativeHandle,index,gain,b.pan,b.route.trim,b.muted,b.solo)
    }

    fun previewMixerPan(project: DawProjectModel, id: String, pan: Float) {
        val track = project.tracks.find { it.trackUid == id }
        if (track != null) {
            applyEffectiveMixer(nativeHandle, track.index, track.copy(pan = pan), project.tracks.find { it.isGroupTrack && it.trackUid == track.groupId }); return
        }
        val ordered = com.irideswave.model.MixerRouting.orderedBuses(project.mixBuses, emptyList()) ?: return
        val index = ordered.indexOfFirst { it.id == id }; if(index < 0) return
        val b = ordered[index]; nativeSetBusControls(nativeHandle,index,b.volume,pan,b.route.trim,b.muted,b.solo)
    }

    /** Live send level/balance while dragging; false when the cached topology no longer matches. */
    fun previewMixSend(project: DawProjectModel, id: String, sendBusId: String, level: Float, pan: Float): Boolean {
        val track = project.tracks.find { it.trackUid == id }
        if (track != null) {
            val index = track.mixRoute.sends.indexOfFirst { it.busId == sendBusId }
            return index >= 0 && nativeSetSendControls(nativeHandle, track.index, true, index, level, pan)
        }
        val ordered = com.irideswave.model.MixerRouting.orderedBuses(project.mixBuses, project.tracks.map { it.mixRoute }) ?: return false
        val bus = ordered.indexOfFirst { it.id == id }; if (bus < 0) return false
        val index = ordered[bus].route.sends.indexOfFirst { it.busId == sendBusId }
        return index >= 0 && nativeSetSendControls(nativeHandle, bus, false, index, level, pan)
    }
    fun readMixerMeters(): FloatArray = nativeMixerMeters(nativeHandle) ?: floatArrayOf()
    fun readBusGainReductionDb(busId:String,slot:Int):Float? {
        val p=liveMixProject ?: return null
        val order=com.irideswave.model.MixerRouting.orderedBuses(p.mixBuses,emptyList()) ?: return null
        val bus=order.indexOfFirst { it.id==busId }; if(bus<0)return null
        val insert=order[bus].devices.indexOfFirst { it.slotIndex==slot }
        return nativeBusReduction(nativeHandle,bus,insert).takeIf { it>=0f }
    }
    private external fun nativeBusReduction(handle:Long,bus:Int,slot:Int):Float
    fun refreshMixerLatency(): Boolean = nativeRefreshPdc(nativeHandle)
    private external fun nativeRefreshPdc(handle:Long):Boolean
    private external fun nativeMixerMeters(handle: Long): FloatArray?
    private external fun nativeSetBusControls(handle: Long, bus: Int, gain: Float, pan: Float, trim: Float, mute: Boolean, solo: Boolean): Boolean
    private external fun nativeSetSendControls(handle: Long, source: Int, fromTrack: Boolean, index: Int, gain: Float, pan: Float): Boolean
    private external fun nativeSetMixTrackTrim(handle: Long, track: Int, trim: Float): Boolean
    private external fun nativeSetBusDeviceParam(handle: Long, bus: Int, slot: Int, paramId: Int, value: Float): Boolean
    private external fun nativeSetBusDeviceBypass(handle: Long, bus: Int, slot: Int, bypassed: Boolean): Boolean
    private external fun nativeSetDetectorListen(handle: Long, bus: Int, slot: Int, on: Boolean): Boolean

    /** Live insert-parameter edit on a bus (no graph rebuild, so tails and PDC stay intact). */
    fun setBusDeviceParameter(project: DawProjectModel, busId: String, slot: Int, paramId: Int, value: Float): Boolean {
        val ordered = com.irideswave.model.MixerRouting.orderedBuses(project.mixBuses, project.tracks.map { it.mixRoute }) ?: return false
        val index = ordered.indexOfFirst { it.id == busId }; if (index < 0) return false
        return nativeSetBusDeviceParam(nativeHandle, index, slot, paramId, value)
    }

    fun setBusDeviceBypass(project: DawProjectModel, busId: String, slot: Int, bypassed: Boolean): Boolean {
        val ordered = com.irideswave.model.MixerRouting.orderedBuses(project.mixBuses, project.tracks.map { it.mixRoute }) ?: return false
        val index = ordered.indexOfFirst { it.id == busId }; if (index < 0) return false
        return nativeSetBusDeviceBypass(nativeHandle, index, slot, bypassed)
    }

    /** Monitor the detector key of a bus insert (sidechain listen); pass on=false to stop. */
    fun setDetectorListen(project: DawProjectModel, busId: String, slot: Int, on: Boolean): Boolean {
        val ordered = com.irideswave.model.MixerRouting.orderedBuses(project.mixBuses, project.tracks.map { it.mixRoute }) ?: return false
        val index = ordered.indexOfFirst { it.id == busId }; if (index < 0) return false
        return nativeSetDetectorListen(nativeHandle, index, slot, on)
    }
    private var liveMixPacket: IntArray? = null
    fun syncMixGraph(project: DawProjectModel): Boolean {
        // Reject invalid edits before touching the active render graph (e.g. a detector's
        // compressor was removed without disconnecting its key, or a dependency is cyclic).
        val packet = try { MixGraphPacket.encode(project) } catch (_: IllegalArgumentException) { return false }
        if (liveMixPacket?.contentEquals(packet) == true) return true
        val prev = liveMixProject
        // Edits that only move a control value must not rebuild the graph: a rebuild reallocates
        // every delay line and (before insert adoption) cut delay/reverb tails. Topology — output,
        // send targets/order, pre/post, detectors, lanes, insert chains — still needs a rebuild.
        fun com.irideswave.model.MixRoute.topology() = copy(trim = 1f, sends = sends.map { it.copy(level = 0f, pan = 0f) })
        fun com.irideswave.model.MixBus.topology() = copy(
            name = "", volume = 1f, pan = 0f, muted = false, solo = false,
            route = route.copy(trim = 1f, sends = route.sends.map { it.copy(level = 0f, pan = 0f) })
        )
        // An empty packet means the engine holds no graph at all (or must drop it), so every
        // change on that boundary needs the rebuild path.
        val controlsOnly = prev != null && packet.isNotEmpty() && liveMixPacket?.isNotEmpty() == true &&
            prev.tracks.map { Triple(it.trackUid, it.index, it.mixRoute.topology()) } == project.tracks.map { Triple(it.trackUid, it.index, it.mixRoute.topology()) } &&
            prev.masterInserts == project.masterInserts &&
            prev.mixBuses.map { it.topology() } == project.mixBuses.map { it.topology() }
        if (controlsOnly) {
            val buses = com.irideswave.model.MixerRouting.orderedBuses(project.mixBuses, project.tracks.map { it.mixRoute }) ?: return false
            for ((i, b) in buses.withIndex()) {
                if (!nativeSetBusControls(nativeHandle, i, b.volume, b.pan, b.route.trim, b.muted, b.solo)) return false
                b.route.sends.forEachIndexed { s, send -> if (!nativeSetSendControls(nativeHandle, i, false, s, send.level, send.pan)) return false }
            }
            for (t in project.tracks) {
                if (!nativeSetMixTrackTrim(nativeHandle, t.index, t.mixRoute.trim)) return false
                t.mixRoute.sends.forEachIndexed { s, send -> if (!nativeSetSendControls(nativeHandle, t.index, true, s, send.level, send.pan)) return false }
            }
        } else if (!nativeSetMixGraph(nativeHandle, packet)) return false
        liveMixProject = project
        liveMixPacket = packet
        return true
    }

    fun addTrack(track: TrackModel, parentGroup: TrackModel? = null, bpm: Double = 124.0): Int =
        addTrackToHandle(nativeHandle, track, parentGroup, bpm = bpm, offlineSync = false)

    /**
     * Re-applies effective mixer gains (volume * groupVolume, pan + groupPan, mute || groupMute,
     * sends + groupSends) for all tracks in real time without resetting DSP voices!
     */
    fun syncAllTrackMixers(project: DawProjectModel) {
        val groupByUid = project.tracks.filter { it.isGroupTrack }.associateBy { it.trackUid }
        project.tracks.forEach { t ->
            if (t.isGroupTrack) {
                nativeSetTrackMixer(nativeHandle, t.index, 0f, 0f, true, false, 0f, 0f)
            } else {
                val grp = t.groupId?.let { groupByUid[it] }
                applyEffectiveMixer(nativeHandle, t.index, t, grp)
            }
        }
    }

    /**
     * Updates a device parameter on a track — OR if targeting a Group track, propagates
     * that FX parameter to every member track inside the group!
     */
    fun setDeviceParameterWithGroups(project: DawProjectModel, trackIndex: Int, deviceSlot: Int, paramId: Int, value: Float) {
        val trk = project.tracks.getOrNull(trackIndex) ?: return
        if (!trk.isGroupTrack) {
            setDeviceParameter(trackIndex, deviceSlot, paramId, value)
            return
        }
        val groupFxIdx = trk.devices.indexOfFirst { it.slotIndex == deviceSlot }
        if (groupFxIdx < 0) return
        project.tracks.forEach { child ->
            if (child.groupId == trk.trackUid && !child.isGroupTrack) {
                val childSlot = computeChildGroupFxSlot(child, groupFxIdx)
                if (childSlot in 0..7) {
                    setDeviceParameter(child.index, childSlot, paramId, value)
                }
            }
        }
    }

    fun setDeviceBypassWithGroups(project: DawProjectModel, trackIndex: Int, deviceSlot: Int, bypassed: Boolean) {
        val trk = project.tracks.getOrNull(trackIndex) ?: return
        if (!trk.isGroupTrack) {
            nativeSetDeviceBypass(nativeHandle, trackIndex, deviceSlot, bypassed)
            return
        }
        val groupFxIdx = trk.devices.indexOfFirst { it.slotIndex == deviceSlot }
        if (groupFxIdx < 0) return
        project.tracks.forEach { child ->
            if (child.groupId == trk.trackUid && !child.isGroupTrack) {
                val childSlot = computeChildGroupFxSlot(child, groupFxIdx)
                if (childSlot in 0..7) {
                    nativeSetDeviceBypass(nativeHandle, child.index, childSlot, bypassed)
                }
            }
        }
    }

    private fun computeChildGroupFxSlot(child: TrackModel, groupFxIndex: Int): Int {
        val base = (child.devices.maxOfOrNull { it.slotIndex } ?: -1) + 1
        return (base + groupFxIndex).coerceAtMost(7)
    }

    private fun applyEffectiveMixer(handle: Long, idx: Int, track: TrackModel, grp: TrackModel?) {
        val effVol = if (grp != null) (track.volume * grp.volume).coerceIn(0f, 1.5f) else track.volume
        val effPan = if (grp != null) (track.pan + grp.pan).coerceIn(-1f, 1f) else track.pan
        val effMuted = track.muted || (grp?.muted == true)
        val effSolo = track.solo || (grp?.solo == true)
        val effDelay = if (grp != null) (track.sendDelay + grp.sendDelay).coerceIn(0f, 1f) else track.sendDelay
        val effReverb = if (grp != null) (track.sendReverb + grp.sendReverb).coerceIn(0f, 1f) else track.sendReverb
        nativeSetTrackMixer(handle, idx, effVol, effPan, effMuted, effSolo, effDelay, effReverb)
    }

    private fun resolveClapPathForDevice(dev: DeviceModel): String {
        val raw = dev.sourcePath.trim()
        if (raw.isNotEmpty() && File(raw).exists()) return raw
        val matched = _discoveredClapPlugins.value.firstOrNull { it.pluginId == dev.pluginId }
        if (matched != null && File(matched.filePath).exists()) return matched.filePath
        val bundled = appContext.applicationInfo?.nativeLibraryDir?.let { File(it, "libirides_clap_pack.so") }
        if (bundled != null && bundled.exists() && dev.pluginId.startsWith("com.irideswave.clap.")) {
            return bundled.absolutePath
        }
        return raw
    }

    private fun parseHostPort(spec: String): Pair<String, Int>? {
        val clean = spec.trim()
        if (clean.isEmpty()) return null
        val idx = clean.lastIndexOf(':')
        return if (idx > 0) {
            val h = clean.substring(0, idx).trim()
            val p = clean.substring(idx + 1).trim().toIntOrNull() ?: LanBridgeManager.DEFAULT_TCP_PORT
            if (h.isEmpty()) null else (h to p)
        } else {
            clean to LanBridgeManager.DEFAULT_TCP_PORT
        }
    }

    private fun parseNativeParamDescriptors(rows: Array<String>?): List<ParameterModel> {
        if (rows == null) return emptyList()
        return rows.mapNotNull { row ->
            val cols = row.split('\t')
            if (cols.size < 6) null else {
                val id = cols[0].toIntOrNull() ?: return@mapNotNull null
                val minV = cols[1].toFloatOrNull() ?: 0f
                val rawMax = cols[2].toFloatOrNull() ?: 1f
                val maxV = if (rawMax > minV) rawMax else minV + 1f
                val curV = (cols[3].toFloatOrNull() ?: minV).coerceIn(minV, maxV)
                ParameterModel(
                    id = id,
                    name = cols[5].ifBlank { "Param $id" },
                    group = cols[4].ifBlank { "Plugin" },
                    minValue = minV,
                    maxValue = maxV,
                    value = curV
                )
            }
        }
    }

    private fun attachDeviceToSlot(
        handle: Long,
        trackIdx: Int,
        slotIdx: Int,
        dev: DeviceModel,
        offlineSync: Boolean = false
    ) {
        when (dev.backend) {
            DeviceBackend.BUILTIN_WAVETABLE_AAP -> {
                val presetParam = dev.parameters.firstOrNull { it.id == 27 }?.value?.toInt() ?: 0
                nativeAttachBuiltinWavetable(handle, trackIdx, slotIdx, presetParam)
                dev.parameters.forEach { p ->
                    if (p.id != 27) nativeSetDeviceParam(handle, trackIdx, slotIdx, p.id, p.value)
                }
            }
            DeviceBackend.BUILTIN_INSTRUMENT -> {
                val instType = when (dev.pluginId) {
                    DemoProjectFactory.BUILTIN_PIANO_PLUGIN_ID -> 0
                    DemoProjectFactory.BUILTIN_DRUMS_PLUGIN_ID -> 1
                    DemoProjectFactory.BUILTIN_ORCHESTRA_PLUGIN_ID -> 2
                    DemoProjectFactory.BUILTIN_FM_PLUGIN_ID -> 3
                    DemoProjectFactory.BUILTIN_PAD_PLUGIN_ID -> 4
                    DemoProjectFactory.BUILTIN_GUITAR_PLUGIN_ID -> 5
                    DemoProjectFactory.BUILTIN_KEYS_PLUGIN_ID -> 6
                    DemoProjectFactory.BUILTIN_WORLD_PLUGIN_ID -> 7
                    DemoProjectFactory.BUILTIN_SUB808_PLUGIN_ID -> 8
                    DemoProjectFactory.BUILTIN_SOUNDFONT_PLUGIN_ID -> 9
                    else -> 0
                }
                nativeAttachBuiltinInstrument(handle, trackIdx, slotIdx, instType)
                dev.parameters.forEach { p ->
                    nativeSetDeviceParam(handle, trackIdx, slotIdx, p.id, p.value)
                }
                if (dev.backend == DeviceBackend.BUILTIN_INSTRUMENT &&
                    dev.pluginId == DemoProjectFactory.BUILTIN_SOUNDFONT_PLUGIN_ID
                ) {
                    // Hidden parameter 6 selects which .sf2 bank the node clones from.
                    val sfSlot = ensureSoundFontBankForPath(dev.sourcePath)
                    android.util.Log.d("Sf2Import", "attach track=$trackIdx slot=$slotIdx bankSlot=$sfSlot path=${dev.sourcePath}")
                    nativeSetDeviceParam(handle, trackIdx, slotIdx, 6, sfSlot.toFloat())
                }
            }
            DeviceBackend.BUILTIN_FX -> {
                val fxType = when (dev.pluginId) {
                    DemoProjectFactory.BUILTIN_FILTER_PLUGIN_ID -> 0
                    DemoProjectFactory.BUILTIN_REVERB_PLUGIN_ID -> 1
                    DemoProjectFactory.BUILTIN_DELAY_PLUGIN_ID -> 2
                    DemoProjectFactory.BUILTIN_EQ3_PLUGIN_ID -> 3
                    DemoProjectFactory.BUILTIN_COMP_PLUGIN_ID -> 4
                    DemoProjectFactory.BUILTIN_CHORUS_PLUGIN_ID -> 5
                    DemoProjectFactory.BUILTIN_DRIVE_PLUGIN_ID -> 6
                    DemoProjectFactory.BUILTIN_PHASER_PLUGIN_ID -> 7
                    DemoProjectFactory.BUILTIN_FLANGER_PLUGIN_ID -> 8
                    DemoProjectFactory.BUILTIN_TREMOLO_PLUGIN_ID -> 9
                    DemoProjectFactory.BUILTIN_SHIMMER_PLUGIN_ID -> 10
                    DemoProjectFactory.BUILTIN_WIDENER_PLUGIN_ID -> 11
                    DemoProjectFactory.BUILTIN_EQ8_PLUGIN_ID -> 12
                    DemoProjectFactory.BUILTIN_AUTOFILTER_PLUGIN_ID -> 13
                    DemoProjectFactory.BUILTIN_GATE_PLUGIN_ID -> 14
                    DemoProjectFactory.BUILTIN_LIMITER_PLUGIN_ID -> 15
                    DemoProjectFactory.BUILTIN_VINYL_PLUGIN_ID -> 16
                    DemoProjectFactory.BUILTIN_OTT_PLUGIN_ID -> 17
                    DemoProjectFactory.BUILTIN_PLATE_REVERB_PLUGIN_ID -> 18
                    DemoProjectFactory.BUILTIN_SPRING_REVERB_PLUGIN_ID -> 19
                    DemoProjectFactory.BUILTIN_FDN_REVERB_PLUGIN_ID -> 20
                    else -> 2
                }
                nativeAttachBuiltinFx(handle, trackIdx, slotIdx, fxType)
                dev.parameters.forEach { p ->
                    nativeSetDeviceParam(handle, trackIdx, slotIdx, p.id, p.value)
                }
            }
            DeviceBackend.LOCAL_CLAP_PLUGIN -> {
                val path = resolveClapPathForDevice(dev)
                if (path.isNotEmpty()) {
                    val res = nativeAttachClapPlugin(handle, trackIdx, slotIdx, path, dev.pluginId)
                    if (res != null) {
                        dev.parameters.forEach { p ->
                            nativeSetDeviceParam(handle, trackIdx, slotIdx, p.id, p.value)
                        }
                    }
                }
            }
            DeviceBackend.REMOTE_LAN_BRIDGE -> {
                val hp = parseHostPort(dev.sourcePath)
                    ?: _connectedLanServer.value?.let { it.host to it.port }
                if (hp != null) {
                    val (host, port) = hp
                    if (offlineSync) {
                        val res = nativeAttachRemoteBridgePlugin(
                            handle, trackIdx, slotIdx, host, port, dev.pluginId, dev.isInstrument, true
                        )
                        if (res != null) {
                            dev.parameters.forEach { p ->
                                nativeSetDeviceParam(handle, trackIdx, slotIdx, p.id, p.value)
                            }
                        }
                    } else {
                        scope.launch(Dispatchers.IO) {
                            val res = nativeAttachRemoteBridgePlugin(
                                handle, trackIdx, slotIdx, host, port, dev.pluginId, dev.isInstrument, false
                            )
                            if (res != null) {
                                dev.parameters.forEach { p ->
                                    nativeSetDeviceParam(handle, trackIdx, slotIdx, p.id, p.value)
                                }
                                nativeSetDeviceBypass(handle, trackIdx, slotIdx, dev.bypassed)
                            }
                        }
                    }
                }
            }
            DeviceBackend.OPENUTAU_VOCAL -> {
                val prof = dev.parameters.firstOrNull { it.id == 0 }?.value?.toInt() ?: 0
                nativeAttachOpenUtauVocal(handle, trackIdx, slotIdx, prof)
                dev.parameters.forEach { p ->
                    nativeSetDeviceParam(handle, trackIdx, slotIdx, p.id, p.value)
                }
            }
            DeviceBackend.REMOTE_AAP_PLUGIN -> {
                // Re-attach saved AAP v0.12.2 plugins asynchronously when loading into live engine
                if (!offlineSync && handle == nativeHandle) {
                    val capturedGen = engineGeneration.get()
                    scope.launch(Dispatchers.IO) {
                        if (isClosed || capturedGen != engineGeneration.get()) return@launch
                        val plugin = DiscoveredAapPlugin(
                            pluginId = dev.pluginId,
                            packageName = dev.packageName,
                            displayName = dev.displayName,
                            developer = "",
                            isInstrument = dev.isInstrument,
                            hasGui = dev.hasNativeGui
                        )
                        val mounted = mountRemoteAapPlugin(trackIdx, slotIdx, plugin)
                        if (mounted != null && !isClosed && capturedGen == engineGeneration.get()) {
                            nativeSetAapControlMute(handle, trackIdx, slotIdx, true)
                            try {
                                if (dev.aapPresetIndex >= 0) {
                                    aapHost.selectPreset(trackIdx, slotIdx, dev.aapPresetIndex)
                                }
                                val decodedState = if (dev.aapStateBase64.isNotBlank()) {
                                    runCatching { Base64.decode(dev.aapStateBase64, Base64.DEFAULT) }.getOrNull()
                                } else null
                                if (decodedState != null && decodedState.isNotEmpty()) {
                                    aapHost.restoreState(trackIdx, slotIdx, decodedState)
                                }
                                dev.parameters.forEach { p ->
                                    nativeSetDeviceParam(handle, trackIdx, slotIdx, p.id, p.value)
                                    aapHost.notifyParameterChanged(trackIdx, slotIdx, p.id, p.value)
                                }
                                aapPresetFeedbackBaseline[trackIdx to slotIdx] =
                                    getRemoteAapParamFeedbackSeq(trackIdx, slotIdx)
                                nativeSetDeviceBypass(handle, trackIdx, slotIdx, dev.bypassed)
                            } finally {
                                if (!isClosed && capturedGen == engineGeneration.get()) {
                                    nativeSetAapControlMute(handle, trackIdx, slotIdx, false)
                                }
                            }
                        }
                    }
                }
            }
        }
        nativeSetDeviceBypass(handle, trackIdx, slotIdx, dev.bypassed)
    }

    private fun addTrackToHandle(
        handle: Long,
        track: TrackModel,
        parentGroup: TrackModel?,
        bpm: Double = 124.0,
        offlineSync: Boolean = false
    ): Int {
        val idx = nativeAddTrack(handle, track.name, track.colorHex.toInt())
        if (idx < 0) return idx

        // Group tracks act as virtual group buses whose mixer & FX cascade to all child tracks
        if (track.isGroupTrack) {
            nativeSetTrackMixer(handle, idx, 0f, 0f, true, false, 0f, 0f)
            return idx
        }

        // Attach track's own devices (MIDI tracks get synth + FX; Audio tracks get pure FX chain!)
        track.devices.forEach { dev ->
            if (dev.slotIndex in 0..7) {
                attachDeviceToSlot(handle, idx, dev.slotIndex, dev, offlineSync)
            }
        }

        // Append parent Group Track's FX chain onto this child track so group FX/plugins process all members!
        parentGroup?.devices?.forEachIndexed { gIdx, gDev ->
            val targetSlot = computeChildGroupFxSlot(track, gIdx)
            if (targetSlot in 0..7 && !gDev.isInstrument) {
                attachDeviceToSlot(handle, idx, targetSlot, gDev, offlineSync)
            }
        }

        applyEffectiveMixer(handle, idx, track, parentGroup)
        syncTrackClipsToHandle(handle, idx, track.clips)
        syncVocalTrackToHandle(handle, idx, track, bpm = bpm, offlineSync = offlineSync)
        return idx
    }

    private fun resolveVoicebankForDevice(dev: DeviceModel): OpenUtauVoicebank {
        val all = _vocalVoicebanks.value
        val pkgId = dev.packageName.trim()
        val src = dev.sourcePath.trim()
        val pluginSuffix = dev.pluginId.trim()
            .removePrefix("openutau:")
            .removePrefix("vocal:")
            .trim()
        val dispName = dev.displayName.trim()

        return all.firstOrNull { pkgId.isNotEmpty() && it.id.equals(pkgId, ignoreCase = true) }
            ?: all.firstOrNull { src.isNotEmpty() && it.id.equals(src, ignoreCase = true) }
            ?: all.firstOrNull { src.isNotEmpty() && it.rootDir.isNotEmpty() && it.rootDir == src }
            ?: all.firstOrNull { pluginSuffix.isNotEmpty() && it.id.equals(pluginSuffix, ignoreCase = true) }
            ?: all.firstOrNull { dispName.isNotEmpty() && it.name.equals(dispName, ignoreCase = true) }
            ?: OpenUtauBuiltinVoicebanks.bundled.getOrElse(
                (dev.parameters.firstOrNull { it.id == 0 }?.value?.toInt() ?: 0).coerceIn(0, 2)
            ) { OpenUtauBuiltinVoicebanks.bundled.first() }
    }

    private fun syncVocalTrackToHandle(
        handle: Long,
        trackIdx: Int,
        track: TrackModel,
        bpm: Double,
        offlineSync: Boolean,
        debounceMs: Long = 0L,
        forceReuploadToNative: Boolean = false
    ) {
        val vocalDev = track.devices.firstOrNull { it.backend == DeviceBackend.OPENUTAU_VOCAL } ?: return
        val slot = vocalDev.slotIndex
        val activeClips = track.clips.filterNot { it.muted || it.isAudioClip }
        val absNotes = activeClips.flatMap { clip ->
            ClipArrangementOps.unrollClipNotes(clip).map { n ->
                Triple(clip.startBeat + n.startBeat, clip.startBeat + n.startBeat + n.durationBeats, n)
            }
        }.sortedBy { it.first }

        val sb = DoubleArray(absNotes.size)
        val eb = DoubleArray(absNotes.size)
        val pt = IntArray(absNotes.size)
        val vStart = IntArray(absNotes.size)
        val vEnd = IntArray(absNotes.size)
        val cs = IntArray(absNotes.size)
        val cf = FloatArray(absNotes.size)
        absNotes.forEachIndexed { i, (s, e, n) ->
            sb[i] = s
            eb[i] = e
            pt[i] = n.pitch
            val ph = OpenUtauPhonemizer.analyze(n.lyric)
            vStart[i] = ph.vowelId
            vEnd[i] = ph.vowelEndId
            cs[i] = ph.consonantKind
            cf[i] = ph.consonantFreqHz
        }
        nativeSetVocalNoteCues(handle, trackIdx, slot, sb, eb, pt, vStart, vEnd, cs, cf)

        // Pack all 6 vocal expression automation lanes (unrolled across looped clips)
        val vocalParams = listOf(
            EnvelopeParamType.VOCAL_BREATH,
            EnvelopeParamType.VOCAL_GENDER,
            EnvelopeParamType.VOCAL_TENSION,
            EnvelopeParamType.VOCAL_VIBRATO,
            EnvelopeParamType.VOCAL_VIB_RATE,
            EnvelopeParamType.VOCAL_DYNAMICS
        )
        val laneCounts = IntArray(vocalParams.size)
        val allEnvBeats = mutableListOf<Double>()
        val allEnvVals = mutableListOf<Float>()
        vocalParams.forEachIndexed { laneIdx, pType ->
            val lanePts = mutableListOf<Pair<Double, Float>>()
            for (clip in activeClips.sortedBy { it.startBeat }) {
                val env = clip.envelopes.firstOrNull { it.param == pType } ?: continue
                if (env.points.isEmpty()) continue
                val loopLen = clip.loopLengthBeats.coerceAtLeast(0.25)
                val reps = if (clip.lengthBeats > loopLen + 1e-4) {
                    kotlin.math.ceil(clip.lengthBeats / loopLen).toInt().coerceIn(1, 64)
                } else 1
                val sortedPts = env.points.sortedBy { it.beat }
                for (r in 0 until reps) {
                    val repOffset = r * loopLen
                    for (point in sortedPts) {
                        val localB = repOffset + point.beat
                        if (localB <= clip.lengthBeats + 1e-4) {
                            lanePts.add((clip.startBeat + localB) to point.value.coerceIn(0f, 1f))
                        }
                    }
                }
            }
            lanePts.sortBy { it.first }
            laneCounts[laneIdx] = lanePts.size
            lanePts.forEach { (b, v) ->
                allEnvBeats.add(b)
                allEnvVals.add(v)
            }
        }
        nativeSetVocalAutomation(
            handle, trackIdx, slot,
            laneCounts,
            allEnvBeats.toDoubleArray(),
            allEnvVals.toFloatArray()
        )
        pushVocalClipGainsToHandle(handle, trackIdx, slot, activeClips)

        val vb = resolveVoicebankForDevice(vocalDev)
        if (vb.backend == VocalBackendKind.BUILTIN_FORMANT) {
            if (!offlineSync && handle == nativeHandle) {
                cancelVocalRenderJob(trackIdx)
                vocalTrackMountedSignature.remove(trackIdx)
                clearTrackVocalWaveforms(trackIdx)
            }
            pushVocalSegmentsToHandle(handle, trackIdx, slot, externalMode = false, segments = emptyList())
            return
        }

        val exprParams = VocalExpressionParams(
            breath = vocalDev.parameters.firstOrNull { it.id == 1 }?.value ?: 0.20f,
            gender = vocalDev.parameters.firstOrNull { it.id == 2 }?.value ?: 0f,
            tension = vocalDev.parameters.firstOrNull { it.id == 3 }?.value ?: 0.45f,
            vibratoDepth = vocalDev.parameters.firstOrNull { it.id == 4 }?.value ?: 0.30f,
            vibratoRateHz = vocalDev.parameters.firstOrNull { it.id == 5 }?.value ?: 5.4f,
            gain = vocalDev.parameters.firstOrNull { it.id == 6 }?.value ?: 1.10f,
            diffSingerSteps = diffSingerSteps
        )
        val fpParams = VocalSynthFingerprintParams(
            voicebankId = vb.id,
            voicebankRootDir = vb.rootDir,
            bpm = bpm,
            breath = exprParams.breath,
            gender = exprParams.gender,
            tension = exprParams.tension,
            vibratoDepth = exprParams.vibratoDepth,
            vibratoRateHz = exprParams.vibratoRateHz,
            diffSingerSteps = exprParams.diffSingerSteps
        )

        // Split vocal clips into independent silence-gap phrase segments with content hashes!
        val segmentSpecs = VocalPhraseSegmenter.segmentClips(activeClips, bpm, fpParams)
        if (segmentSpecs.isEmpty()) {
            if (!offlineSync && handle == nativeHandle) {
                cancelVocalRenderJob(trackIdx)
                vocalTrackMountedSignature[trackIdx] = ""
                clearTrackVocalWaveforms(trackIdx)
            }
            pushVocalSegmentsToHandle(handle, trackIdx, slot, externalMode = true, segments = emptyList())
            return
        }

        val desiredSignature = segmentSpecs.joinToString("|") {
            "${it.segmentKey}@${(it.startBeat * 100.0).roundToInt()}:${it.synthHash}"
        }

        // Fast no-op exit: if nothing synthesis-relevant changed (e.g. Gain, ClipGain, Pan, Scale,
        // Color, Note Velocity, or unrelated clips), NEVER cancel or re-trigger rendering!
        if (!offlineSync && !forceReuploadToNative && handle == nativeHandle &&
            vocalTrackMountedSignature[trackIdx] == desiredSignature &&
            vocalRenderJobs[trackIdx]?.isActive != true
        ) {
            return
        }

        // Check LRU segment cache synchronously for instant reuse (including Undo / clip move / duplicate!)
        val readyByKey = LinkedHashMap<String, RenderedVocalPhraseResult>(segmentSpecs.size)
        val segProgress = LinkedHashMap<String, Float>(segmentSpecs.size)
        val missingSegments = mutableListOf<VocalSegmentSpec>()
        for (spec in segmentSpecs) {
            val cached = vocalManager.getCachedSegment(spec)
            if (cached != null) {
                readyByKey[spec.segmentKey] = cached
                segProgress[spec.segmentKey] = 1.0f
            } else {
                segProgress[spec.segmentKey] = 0.0f
                missingSegments.add(spec)
            }
        }

        if (offlineSync) {
            // Offline WAV bounce: render every missing segment cleanly on IO thread
            kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                for (spec in missingSegments) {
                    val outcome = vocalManager.renderSegmentOutcome(
                        voicebank = vb,
                        segment = spec,
                        bpm = bpm,
                        sampleRate = 48000,
                        params = exprParams
                    )
                    if (outcome is DiffSingerRenderOutcome.Success) {
                        readyByKey[spec.segmentKey] = outcome.result
                    }
                }
            }
            pushVocalSegmentsToHandle(handle, trackIdx, slot, externalMode = true, segments = readyByKey.values.toList())
            return
        }

        // 100% cache hit (e.g. Undo back to previous notes, moving clips, duplicating clips, toggling mute):
        // IMMEDIATELY cancel any in-flight render job and hot-swap cached audio in <2ms!
        if (missingSegments.isEmpty()) {
            cancelVocalRenderJob(trackIdx)
            val readyList = readyByKey.values.toList()
            pushVocalSegmentsToHandle(handle, trackIdx, slot, externalMode = true, segments = readyList)
            if (handle == nativeHandle) {
                publishVocalClipWaveforms(trackIdx, activeClips, readyList)
            }
            vocalTrackMountedSignature[trackIdx] = desiredSignature
            clearTrackVocalProgress(trackIdx)
            refreshVocalBusyMessageIfIdle()
            return
        }

        // Cancel any superseded job for this track before scheduling incremental segment rendering
        onnxIdleReleaseJob?.cancel()
        vocalRenderCancelFlags.remove(trackIdx)?.set(true)
        vocalRenderJobs.remove(trackIdx)?.cancel()

        // Immediately push all already-cached segments so unchanged parts of the song play right away!
        val initialReady = readyByKey.values.toList()
        pushVocalSegmentsToHandle(handle, trackIdx, slot, externalMode = true, segments = initialReady)
        if (handle == nativeHandle) {
            publishVocalClipWaveforms(trackIdx, activeClips, initialReady)
        }
        // Immediately publish initial clip progress (cached portions colored, dirty portions gray)
        updateTrackVocalProgress(trackIdx, VocalPhraseSegmenter.computeClipProgress(segmentSpecs, segProgress))

        val cancelFlag = AtomicBoolean(false)
        vocalRenderCancelFlags[trackIdx] = cancelFlag
        val capturedGen = engineGeneration.get()

        val job = scope.launch(Dispatchers.IO) {
            fun isStale(): Boolean = cancelFlag.get() || !isActive || isClosed || capturedGen != engineGeneration.get()
            try {
                if (debounceMs > 0L) {
                    delay(debounceMs)
                }
                if (isStale()) return@launch

                val remaining = missingSegments.toMutableList()
                var missingVocoderHit = false

                while (remaining.isNotEmpty() && !isStale()) {
                    // Dynamically pick the segment at or right ahead of the live playhead!
                    val liveTel = _telemetry.value
                    val nextSpec = VocalPhraseSegmenter.orderByPlayheadPriority(
                        remaining, liveTel.beatPosition, liveTel.playing
                    ).first()
                    remaining.remove(nextSpec)

                    val outcome = vocalManager.renderSegmentOutcome(
                        voicebank = vb,
                        segment = nextSpec,
                        bpm = bpm,
                        sampleRate = 48000,
                        params = exprParams,
                        isCancelled = { isStale() },
                        onStageProgressFraction = { stage, frac ->
                            if (!isStale()) {
                                segProgress[nextSpec.segmentKey] = frac.coerceIn(0f, 0.99f)
                                val clipProg = VocalPhraseSegmenter.computeClipProgress(segmentSpecs, segProgress)
                                updateTrackVocalProgress(trackIdx, clipProg)
                                val overallPct = ((segProgress.values.sum() / segmentSpecs.size.coerceAtLeast(1)) * 100f)
                                    .roundToInt().coerceIn(0, 99)
                                _vocalBusyMessage.value = "${vb.name} · ${overallPct}% · $stage"
                            }
                        }
                    )

                    if (isStale()) break

                    when (outcome) {
                        is DiffSingerRenderOutcome.Success -> {
                            _vocalMissingVocoder.value = null
                            readyByKey[nextSpec.segmentKey] = outcome.result
                            segProgress[nextSpec.segmentKey] = 1.0f
                            // Stream this finished segment straight into C++ immediately!
                            if (!isStale() && handle == nativeHandle) {
                                val readyList = readyByKey.values.toList()
                                pushVocalSegmentsToHandle(
                                    handle, trackIdx, slot,
                                    externalMode = true,
                                    segments = readyList
                                )
                                publishVocalClipWaveforms(trackIdx, activeClips, readyList)
                            }
                            updateTrackVocalProgress(trackIdx, VocalPhraseSegmenter.computeClipProgress(segmentSpecs, segProgress))
                        }
                        is DiffSingerRenderOutcome.MissingVocoder -> {
                            _vocalMissingVocoder.value = outcome.requiredVocoder
                            missingVocoderHit = true
                            break
                        }
                        is DiffSingerRenderOutcome.Cancelled -> {
                            break
                        }
                        is DiffSingerRenderOutcome.Failed -> {
                            // Don't leave clip stuck gray forever on a bad lyric/empty segment
                            segProgress[nextSpec.segmentKey] = 1.0f
                            updateTrackVocalProgress(trackIdx, VocalPhraseSegmenter.computeClipProgress(segmentSpecs, segProgress))
                        }
                    }
                }

                if (!isStale()) {
                    if (!missingVocoderHit) {
                        vocalTrackMountedSignature[trackIdx] = desiredSignature
                    }
                    clearTrackVocalProgress(trackIdx)
                }
            } finally {
                if (vocalRenderCancelFlags[trackIdx] === cancelFlag) {
                    vocalRenderCancelFlags.remove(trackIdx)
                    vocalRenderJobs.remove(trackIdx)
                }
                refreshVocalBusyMessageIfIdle()
            }
        }
        vocalRenderJobs[trackIdx] = job
    }

    private fun pushVocalSegmentsToHandle(
        handle: Long,
        trackIdx: Int,
        slot: Int,
        externalMode: Boolean,
        segments: List<RenderedVocalPhraseResult>
    ) {
        if (handle == 0L || (handle == nativeHandle && isClosed)) return
        if (segments.isEmpty()) {
            nativeSetVocalRenderedSegments(
                handle, trackIdx, slot, externalMode,
                DoubleArray(0), DoubleArray(0), IntArray(0),
                emptyArray(), emptyArray()
            )
            return
        }
        val n = segments.size
        val starts = DoubleArray(n) { segments[it].startBeat }
        val bpms = DoubleArray(n) { segments[it].bpm }
        val srs = IntArray(n) { segments[it].sampleRate }
        val lefts = Array(n) { segments[it].left }
        val rights = Array(n) { segments[it].right }
        nativeSetVocalRenderedSegments(handle, trackIdx, slot, externalMode, starts, bpms, srs, lefts, rights)
    }

    private fun pushVocalClipGainsToHandle(
        handle: Long,
        trackIdx: Int,
        slot: Int,
        activeClips: List<MidiClipModel>
    ) {
        if (handle == 0L || (handle == nativeHandle && isClosed)) return
        val n = activeClips.size
        val starts = DoubleArray(n) { activeClips[it].startBeat }
        val ends = DoubleArray(n) { activeClips[it].endBeat }
        val gains = FloatArray(n) { activeClips[it].clipGain.coerceIn(0.05f, 4.0f) }
        val fadeIns = DoubleArray(n) { activeClips[it].fadeInBeats.coerceIn(0.0, activeClips[it].lengthBeats) }
        val fadeOuts = DoubleArray(n) { activeClips[it].fadeOutBeats.coerceIn(0.0, activeClips[it].lengthBeats) }
        val fadeInCurves = FloatArray(n) { activeClips[it].fadeInCurve.coerceIn(-1f, 1f) }
        val fadeOutCurves = FloatArray(n) { activeClips[it].fadeOutCurve.coerceIn(-1f, 1f) }
        nativeSetVocalClipGains(handle, trackIdx, slot, starts, ends, gains, fadeIns, fadeOuts, fadeInCurves, fadeOutCurves)
    }

    /**
     * Real-time zero-copy clip gain update in C++ (0ms, NEVER triggers DiffSinger re-rendering!).
     */
    fun syncVocalClipGains(project: DawProjectModel, trackIndex: Int) {
        val trk = project.tracks.getOrNull(trackIndex) ?: return
        val vocalDev = trk.devices.firstOrNull { it.backend == DeviceBackend.OPENUTAU_VOCAL } ?: return
        val activeClips = trk.clips.filterNot { it.muted || it.isAudioClip }
        pushVocalClipGainsToHandle(nativeHandle, trackIndex, vocalDev.slotIndex, activeClips)
    }

    fun syncVocalTrackLyrics(project: DawProjectModel, trackIndex: Int, debounceMs: Long = 380L) {
        val trk = project.tracks.getOrNull(trackIndex) ?: return
        syncVocalTrackToHandle(
            handle = nativeHandle,
            trackIdx = trackIndex,
            track = trk,
            bpm = project.bpm,
            offlineSync = false,
            debounceMs = debounceMs
        )
    }

    fun scanVocalVoicebanks() {
        scope.launch {
            _vocalVoicebanks.value = vocalManager.scanVoicebanks()
            _installedVocoders.value = vocalManager.listInstalledVocoders()
        }
    }

    suspend fun importVocalVoicebank(inputStream: java.io.InputStream, fileName: String): OpenUtauVoicebank? {
        val vb = vocalManager.importVoicebankOrVocoder(inputStream, fileName)
        _vocalVoicebanks.value = vocalManager.scanVoicebanks()
        _installedVocoders.value = vocalManager.listInstalledVocoders()
        if (_installedVocoders.value.isNotEmpty()) {
            _vocalMissingVocoder.value = null
        }
        return vb
    }

    suspend fun downloadVocalPackage(item: VocalDownloadItem, displayTitle: String): Result<String> {
        if (_vocalDownloadProgress.value != null) {
            return Result.failure(IllegalStateException("Another download is in progress"))
        }
        _vocalDownloadProgress.value = VocalDownloadProgress(item.id, displayTitle, 0L, -1L, "准备下载…")
        return try {
            val res = vocalManager.downloadAndInstallPackage(
                primaryUrl = item.primaryUrl,
                mirrorUrl = item.mirrorUrl,
                fileName = item.fileName,
                isVocoder = item.isVocoder
            ) { dl, tot, stage ->
                _vocalDownloadProgress.value = VocalDownloadProgress(item.id, displayTitle, dl, tot, stage)
            }
            _vocalVoicebanks.value = vocalManager.scanVoicebanks()
            _installedVocoders.value = vocalManager.listInstalledVocoders()
            if (res.isSuccess && item.isVocoder) {
                _vocalMissingVocoder.value = null
            }
            res
        } finally {
            _vocalDownloadProgress.value = null
        }
    }

    suspend fun downloadCustomVocalUrl(url: String, isVocoder: Boolean): Result<String> {
        val trimmed = url.trim()
        val guessName = trimmed.substringAfterLast('/').substringBefore('?').ifBlank {
            if (isVocoder) "custom_vocoder.oudep" else "custom_voicebank.zip"
        }
        val item = VocalDownloadItem(
            id = "custom_${System.currentTimeMillis()}",
            titleZh = guessName,
            titleEn = guessName,
            subtitleZh = trimmed,
            subtitleEn = trimmed,
            isVocoder = isVocoder,
            sizeLabel = "",
            licenseLabel = "Custom",
            primaryUrl = trimmed,
            fileName = guessName
        )
        return downloadVocalPackage(item, guessName)
    }

    fun deleteVocoder(vocoderId: String): Boolean {
        val ok = vocalManager.deleteVocoder(vocoderId)
        if (ok) scanVocalVoicebanks()
        return ok
    }

    fun deleteVocalVoicebank(vb: OpenUtauVoicebank): Boolean {
        val ok = vocalManager.deleteVoicebank(vb)
        if (ok) scanVocalVoicebanks()
        return ok
    }

    fun scanRecognitionModels() {
        scope.launch(Dispatchers.IO) {
            _installedRecognitionModels.value = recognitionManager.scanInstalledModels()
        }
    }

    suspend fun downloadRecognitionModel(spec: RecognitionModelSpec): Result<InstalledRecognitionModel> {
        if (_recognitionDownloadProgress.value != null) {
            return Result.failure(IllegalStateException("Another recognition model download is in progress"))
        }
        _recognitionDownloadProgress.value = RecognitionDownloadProgress(
            modelId = spec.id,
            title = spec.titleZh,
            downloadedBytes = 0L,
            totalBytes = -1L,
            statusText = "准备下载…"
        )
        return try {
            val res = recognitionManager.downloadModel(spec) { prog ->
                _recognitionDownloadProgress.value = prog
            }
            _installedRecognitionModels.value = recognitionManager.scanInstalledModels()
            res
        } finally {
            _recognitionDownloadProgress.value = null
        }
    }

    suspend fun downloadCustomRecognitionUrl(
        url: String,
        kind: RecognitionModelKind
    ): Result<InstalledRecognitionModel> {
        if (_recognitionDownloadProgress.value != null) {
            return Result.failure(IllegalStateException("Another recognition model download is in progress"))
        }
        val spec = com.irideswave.model.RecognitionModelCatalog.specForKind(kind)
        _recognitionDownloadProgress.value = RecognitionDownloadProgress(
            modelId = spec.id,
            title = spec.titleZh,
            downloadedBytes = 0L,
            totalBytes = -1L,
            statusText = "准备下载自定义链接…"
        )
        return try {
            val res = recognitionManager.downloadCustomUrl(url, kind) { prog ->
                _recognitionDownloadProgress.value = prog
            }
            _installedRecognitionModels.value = recognitionManager.scanInstalledModels()
            res
        } finally {
            _recognitionDownloadProgress.value = null
        }
    }

    suspend fun importRecognitionModelFile(
        inputStream: InputStream,
        fileName: String,
        kind: RecognitionModelKind
    ): Result<InstalledRecognitionModel> {
        val res = recognitionManager.importLocalFile(inputStream, fileName, kind)
        _installedRecognitionModels.value = recognitionManager.scanInstalledModels()
        return res
    }

    fun deleteRecognitionModel(id: String): Boolean {
        val ok = recognitionManager.deleteModel(id)
        if (ok) {
            _installedRecognitionModels.value = recognitionManager.scanInstalledModels()
        }
        return ok
    }

    /**
     * In-place lock-free update of a single track's (or Group track's children's) FX/device chain!
     * Never calls clearTracks() and NEVER re-uploads heavy audio PCM buffers -> zero glitch, zero OOM!
     */
    fun syncTrackDevicesInPlace(project: DawProjectModel, trackIndex: Int) {
        val groupByUid = project.tracks.filter { it.isGroupTrack }.associateBy { it.trackUid }
        val target = project.tracks.getOrNull(trackIndex) ?: return
        val tracksToSync = if (target.isGroupTrack) {
            project.tracks.filter { !it.isGroupTrack && it.groupId == target.trackUid }
        } else {
            listOf(target)
        }
        fun syncSlotDevice(trackIdx: Int, slotIdx: Int, dev: DeviceModel) {
            if (dev.backend == DeviceBackend.REMOTE_AAP_PLUGIN) {
                val aliveMatch = aapHost.hasMatchingAliveSlot(trackIdx, slotIdx, dev.pluginId) &&
                    nativeGetDevicePluginId(nativeHandle, trackIdx, slotIdx) == dev.pluginId
                if (aliveMatch) {
                    // Preserve live AAP instance, active preset, and tweaked parameters!
                    nativeSetDeviceBypass(nativeHandle, trackIdx, slotIdx, dev.bypassed)
                    return
                }
            }
            val hadAap = aapHost.getSlot(trackIdx, slotIdx) != null
            if (hadAap) {
                // Always detach native node before releasing AAP host client so the RT thread stops accessing it first
                nativeRemoveDevice(nativeHandle, trackIdx, slotIdx)
                aapHost.releaseSlot(trackIdx, slotIdx)
                aapPresetFeedbackBaseline.remove(trackIdx to slotIdx)
            }
            attachDeviceToSlot(nativeHandle, trackIdx, slotIdx, dev)
        }
        for (trk in tracksToSync) {
            val parentGroup = trk.groupId?.let { groupByUid[it] }
            val occupiedSlots = mutableSetOf<Int>()
            trk.devices.sortedBy { it.slotIndex }.forEach { dev ->
                if (dev.slotIndex in 0..7) {
                    syncSlotDevice(trk.index, dev.slotIndex, dev)
                    occupiedSlots.add(dev.slotIndex)
                }
            }
            parentGroup?.devices?.sortedBy { it.slotIndex }?.forEachIndexed { gIdx, gDev ->
                val targetSlot = computeChildGroupFxSlot(trk, gIdx)
                if (targetSlot in 0..7 && !gDev.isInstrument) {
                    syncSlotDevice(trk.index, targetSlot, gDev)
                    occupiedSlots.add(targetSlot)
                }
            }
            for (slot in 0..7) {
                if (slot !in occupiedSlots) {
                    val hadAap = aapHost.getSlot(trk.index, slot) != null
                    nativeRemoveDevice(nativeHandle, trk.index, slot)
                    if (hadAap) {
                        aapHost.releaseSlot(trk.index, slot)
                        aapPresetFeedbackBaseline.remove(trk.index to slot)
                    }
                }
            }
            if (trk.devices.any { it.backend == DeviceBackend.OPENUTAU_VOCAL }) {
                syncVocalTrackToHandle(
                    nativeHandle, trk.index, trk, project.bpm,
                    offlineSync = false,
                    debounceMs = 0L,
                    forceReuploadToNative = true
                )
            }
        }
        releaseUnusedSoundFontIfIdle()
    }

    /**
     * In-place Undo/Redo synchronization that preserves live AAP plugin instances and native GUIs
     * whenever the track structure matches, avoiding destructive teardown/re-instantiation crashes.
     * Returns `true` if applied in-place, or `false` if track topology changed and full reload is needed.
     */
    fun syncProjectForUndoRedo(previous: DawProjectModel, restored: DawProjectModel): Boolean {
        if (nativeHandle == 0L || isClosed) return true
        if (previous.tracks.size != restored.tracks.size) return false
        for (i in restored.tracks.indices) {
            val a = previous.tracks[i]
            val b = restored.tracks[i]
            if (a.index != b.index || a.trackType != b.trackType || a.trackUid != b.trackUid || a.groupId != b.groupId) {
                return false
            }
        }

        nativeSetBpm(nativeHandle, restored.bpm)
        nativeSetLoop(nativeHandle, restored.loopEnabled, restored.loopStartBeat, restored.loopEndBeat)
        nativeSetMetronome(nativeHandle, restored.metronomeEnabled)
        nativeSetMasterVolume(nativeHandle, restored.masterVolume)

        val prevGroupByUid = previous.tracks.filter { it.isGroupTrack }.associateBy { it.trackUid }
        val nextGroupByUid = restored.tracks.filter { it.isGroupTrack }.associateBy { it.trackUid }
        val capturedGen = engineGeneration.get()

        for (i in restored.tracks.indices) {
            val prevTrk = previous.tracks[i]
            val trk = restored.tracks[i]
            if (trk.isGroupTrack) continue

            val prevGroup = prevTrk.groupId?.let { prevGroupByUid[it] }
            val nextGroup = trk.groupId?.let { nextGroupByUid[it] }
            val devicesChanged = (trk.devices != prevTrk.devices) || (nextGroup?.devices != prevGroup?.devices)

            if (devicesChanged) {
                val prevBySlot = prevTrk.devices.associateBy { it.slotIndex }
                val nextBySlot = trk.devices.associateBy { it.slotIndex }
                val groupFxChanged = nextGroup?.devices != prevGroup?.devices

                val topologyMatches = !groupFxChanged &&
                    prevBySlot.keys == nextBySlot.keys &&
                    nextBySlot.all { (slot, nextDev) ->
                        val prevDev = prevBySlot[slot]
                        prevDev != null &&
                            prevDev.backend == nextDev.backend &&
                            prevDev.pluginId == nextDev.pluginId &&
                            prevDev.sourcePath == nextDev.sourcePath
                    }

                if (topologyMatches) {
                    for ((slot, nextDev) in nextBySlot) {
                        val prevDev = prevBySlot[slot]
                        if (nextDev.bypassed != prevDev?.bypassed) {
                            nativeSetDeviceBypass(nativeHandle, trk.index, slot, nextDev.bypassed)
                        }
                        if (nextDev.backend == DeviceBackend.REMOTE_AAP_PLUGIN) {
                            restoreLiveAapSlotFromUndoRedo(trk.index, slot, prevDev, nextDev, capturedGen)
                        } else {
                            val prevParamsById = prevDev?.parameters?.associateBy { it.id }.orEmpty()
                            for (pm in nextDev.parameters) {
                                val oldVal = prevParamsById[pm.id]?.value
                                if (oldVal == null || kotlin.math.abs(oldVal - pm.value) > 1e-5f) {
                                    nativeSetDeviceParam(nativeHandle, trk.index, slot, pm.id, pm.value)
                                }
                            }
                        }
                    }
                } else {
                    syncTrackDevicesInPlace(restored, trk.index)
                    for (nextDev in trk.devices) {
                        if (nextDev.backend == DeviceBackend.REMOTE_AAP_PLUGIN) {
                            val prevDev = prevBySlot[nextDev.slotIndex]
                            restoreLiveAapSlotFromUndoRedo(trk.index, nextDev.slotIndex, prevDev, nextDev, capturedGen)
                        }
                    }
                }
            }

            if (trk.clips != prevTrk.clips) {
                syncTrackClipsToHandle(nativeHandle, trk.index, trk.clips)
            }

            if (trk.devices.any { it.backend == DeviceBackend.OPENUTAU_VOCAL } &&
                (trk.clips != prevTrk.clips || devicesChanged || restored.bpm != previous.bpm)
            ) {
                syncVocalTrackToHandle(
                    nativeHandle,
                    trk.index,
                    trk,
                    bpm = restored.bpm,
                    offlineSync = false,
                    debounceMs = 0L,
                    forceReuploadToNative = false
                )
            }
        }

        if (!syncMixGraph(restored)) return false
        syncAllTrackMixers(restored)
        return true
    }

    private fun restoreLiveAapSlotFromUndoRedo(
        trackIndex: Int,
        slotIndex: Int,
        prevDev: DeviceModel?,
        restoredDev: DeviceModel,
        capturedGen: Long
    ) {
        if (!aapHost.hasMatchingAliveSlot(trackIndex, slotIndex, restoredDev.pluginId)) return
        val liveParamsById = readLiveRemoteAapParameters(trackIndex, slotIndex, forceHostRead = false)
            .associateBy { it.id }
        val prevParamsById = prevDev?.parameters?.associateBy { it.id }.orEmpty()
        val changedParams = restoredDev.parameters.filter { pm ->
            val liveVal = liveParamsById[pm.id]?.value
            val prevVal = prevParamsById[pm.id]?.value
            (liveVal != null && kotlin.math.abs(liveVal - pm.value) > 1e-4f) ||
                (prevVal != null && kotlin.math.abs(prevVal - pm.value) > 1e-4f)
        }
        val stateChanged = restoredDev.aapStateBase64.isNotBlank() &&
            restoredDev.aapStateBase64 != (prevDev?.aapStateBase64 ?: "")
        val presetChanged = restoredDev.aapPresetIndex >= 0 &&
            restoredDev.aapPresetIndex != (prevDev?.aapPresetIndex ?: -1)

        if (!stateChanged && !presetChanged && changedParams.isEmpty()) return

        val slotKey = trackIndex to slotIndex
        val epoch = aapUndoRestoreEpoch.computeIfAbsent(slotKey) { AtomicLong(0L) }.incrementAndGet()
        val slotMutex = aapUndoRestoreLocks.computeIfAbsent(slotKey) { kotlinx.coroutines.sync.Mutex() }

        scope.launch(Dispatchers.IO) {
            slotMutex.withLock {
                if (aapUndoRestoreEpoch[slotKey]?.get() != epoch) return@withLock
                if (isClosed || nativeHandle == 0L || capturedGen != engineGeneration.get()) return@withLock
                if (!aapHost.hasMatchingAliveSlot(trackIndex, slotIndex, restoredDev.pluginId)) return@withLock
                nativeSetAapControlMute(nativeHandle, trackIndex, slotIndex, true)
                try {
                    if (presetChanged) {
                        val (_, presetParams) = aapHost.selectPreset(trackIndex, slotIndex, restoredDev.aapPresetIndex)
                        for (pp in presetParams) {
                            nativeSyncAapCachedParam(nativeHandle, trackIndex, slotIndex, pp.id, pp.value)
                        }
                    }

                    val restoredBinary = if (stateChanged) {
                        val bytes = runCatching {
                            Base64.decode(restoredDev.aapStateBase64, Base64.DEFAULT)
                        }.getOrNull()
                        if (bytes != null && bytes.isNotEmpty()) {
                            aapHost.restoreState(trackIndex, slotIndex, bytes)
                        } else false
                    } else false

                    // Always push parameter deltas cleanly via RT UMP + cached host state
                    val paramsToPush = if (restoredBinary || presetChanged) restoredDev.parameters else changedParams
                    for (pm in paramsToPush) {
                        if (isClosed || nativeHandle == 0L || capturedGen != engineGeneration.get()) break
                        if (aapUndoRestoreEpoch[slotKey]?.get() != epoch) break
                        nativeSetDeviceParam(nativeHandle, trackIndex, slotIndex, pm.id, pm.value)
                        aapHost.notifyParameterChanged(trackIndex, slotIndex, pm.id, pm.value)
                    }
                    aapPresetFeedbackBaseline[slotKey] = getRemoteAapParamFeedbackSeq(trackIndex, slotIndex)
                    delay(28L)
                } finally {
                    if (!isClosed && nativeHandle != 0L && capturedGen == engineGeneration.get()) {
                        nativeSetAapControlMute(nativeHandle, trackIndex, slotIndex, false)
                    }
                }
            }
        }
    }

    fun setMetronomeSoundType(soundType: CountInSoundType) {
        nativeSetMetronomeSound(nativeHandle, soundType.ordinal)
    }

    fun removeTrack(trackIndex: Int) {
        cancelVocalRenderJob(trackIndex)
        pendingAudioReloadJobs.remove(trackIndex)?.cancel()
        latestTrackClips.remove(trackIndex)
        val shiftedKeys = latestTrackClips.keys.toList()
            .filter { it > trackIndex }
            .sorted()
        shiftedKeys.forEach { oldKey ->
            latestTrackClips.remove(oldKey)?.let { v ->
                latestTrackClips[oldKey - 1] = v
            }
        }
        val shiftedJobOldKeys = pendingAudioReloadJobs.keys.toList()
            .filter { it > trackIndex }
            .sorted()
        shiftedJobOldKeys.forEach { oldKey ->
            pendingAudioReloadJobs.remove(oldKey)?.cancel()
        }
        clearTrackVocalWaveforms(trackIndex)
        nativeRemoveTrack(nativeHandle, trackIndex)
        aapHost.onTrackRemoved(trackIndex)
        aapPresetFeedbackBaseline.keys.toList().filter { it.first == trackIndex }.forEach {
            aapPresetFeedbackBaseline.remove(it)
        }
        aapPresetFeedbackBaseline.keys.toList()
            .filter { it.first > trackIndex }
            .sortedBy { it.first }
            .forEach { oldKey ->
                aapPresetFeedbackBaseline.remove(oldKey)?.let { v ->
                    aapPresetFeedbackBaseline[(oldKey.first - 1) to oldKey.second] = v
                }
            }
        shiftedJobOldKeys.forEach { oldKey ->
            val newKey = oldKey - 1
            val shiftedClips = latestTrackClips[newKey]
            if (!shiftedClips.isNullOrEmpty() && !isClosed && nativeHandle != 0L) {
                syncTrackClipsToHandle(nativeHandle, newKey, shiftedClips)
            }
        }
        releaseUnusedSoundFontIfIdle()
    }

    fun syncTrackClips(trackIndex: Int, clips: List<MidiClipModel>) {
        syncTrackClipsToHandle(nativeHandle, trackIndex, clips)
    }

    /**
     * Packs FlexSync metadata and markers for a list of active audio clips into flat JNI arrays.
     */
    private class PackedFlexArrays(
        val enabled: BooleanArray,
        val mode: IntArray,
        val origBpm: DoubleArray,
        val pitch: FloatArray,
        val markerCounts: IntArray,
        val markerSrcSecs: DoubleArray,
        val markerDstBeats: DoubleArray
    )

    private fun packFlexArrays(clips: List<MidiClipModel>): PackedFlexArrays {
        val enabled = BooleanArray(clips.size) { clips[it].flexEnabled }
        val mode = IntArray(clips.size) { clips[it].flexMode.ordinal }
        val origBpm = DoubleArray(clips.size) { clips[it].flexOriginalBpm.coerceIn(40.0, 240.0) }
        val pitch = FloatArray(clips.size) { clips[it].flexPitchSemitones.coerceIn(-12f, 12f) }
        val sortedMarkersList = clips.map { c -> c.flexMarkers.sortedBy { it.targetBeat } }
        val counts = IntArray(clips.size) { sortedMarkersList[it].size }
        val total = counts.sum()
        val srcSecs = DoubleArray(total)
        val dstBeats = DoubleArray(total)
        var k = 0
        for (ml in sortedMarkersList) {
            for (m in ml) {
                srcSecs[k] = m.sourceSec
                dstBeats[k] = m.targetBeat
                k++
            }
        }
        return PackedFlexArrays(enabled, mode, origBpm, pitch, counts, srcSecs, dstBeats)
    }

    /**
     * Fast zero-copy audio clip metadata update (gain, startBeat, lengthBeats, offsetSec, FlexSync).
     * Falls back to full background sync on Dispatchers.IO if clip count changed.
     */
    suspend fun syncAudioClipMetaOrReload(trackIndex: Int, clips: List<MidiClipModel>) = withContext(Dispatchers.IO) {
        if (!isClosed && nativeHandle != 0L) {
            latestTrackClips[trackIndex] = clips
        }
        val activeAudio = clips.filter { !it.muted && it.isAudioClip }
        val hasUnpooledAudio = activeAudio.any { clip ->
            val raw = clip.audioFilePath ?: return@any false
            if (raw.isBlank()) return@any false
            !nativeAudioPoolHas(raw) && !nativeAudioPoolHas(resolveAudioFilePath(raw))
        }
        if (hasUnpooledAudio) {
            syncTrackClipsToHandle(nativeHandle, trackIndex, clips)
            return@withContext
        }
        val starts = DoubleArray(activeAudio.size) { activeAudio[it].startBeat }
        val lengths = DoubleArray(activeAudio.size) { activeAudio[it].lengthBeats }
        val offsets = DoubleArray(activeAudio.size) { activeAudio[it].audioOffsetSec }
        val gains = FloatArray(activeAudio.size) { activeAudio[it].clipGain.coerceIn(0f, 4f) }
        val fadeIns = DoubleArray(activeAudio.size) { activeAudio[it].fadeInBeats.coerceIn(0.0, activeAudio[it].lengthBeats) }
        val fadeOuts = DoubleArray(activeAudio.size) { activeAudio[it].fadeOutBeats.coerceIn(0.0, activeAudio[it].lengthBeats) }
        val fadeInCurves = FloatArray(activeAudio.size) { activeAudio[it].fadeInCurve.coerceIn(-1f, 1f) }
        val fadeOutCurves = FloatArray(activeAudio.size) { activeAudio[it].fadeOutCurve.coerceIn(-1f, 1f) }
        val flex = packFlexArrays(activeAudio)
        val fastOk = nativeUpdateAudioClipMeta(
            nativeHandle, trackIndex, starts, lengths, offsets, gains,
            fadeIns, fadeOuts, fadeInCurves, fadeOutCurves,
            flex.enabled, flex.mode, flex.origBpm, flex.pitch,
            flex.markerCounts, flex.markerSrcSecs, flex.markerDstBeats
        )
        if (!fastOk) {
            syncTrackClipsToHandle(nativeHandle, trackIndex, clips)
        } else {
            syncTrackOrdinaryAutomationToHandle(nativeHandle, trackIndex, clips.filterNot { it.muted })
        }
    }

    suspend fun syncTrackClipsAsync(trackIndex: Int, clips: List<MidiClipModel>) = withContext(Dispatchers.IO) {
        syncTrackClipsToHandle(nativeHandle, trackIndex, clips)
    }

    private fun syncTrackOrdinaryAutomationToHandle(
        handle: Long,
        trackIndex: Int,
        activeClips: List<MidiClipModel>
    ) {
        val ordinaryParams = listOf(
            EnvelopeParamType.CLIP_GAIN,
            EnvelopeParamType.PAN,
            EnvelopeParamType.FILTER_CUTOFF,
            EnvelopeParamType.FILTER_RESO,
            EnvelopeParamType.WAVETABLE_MORPH,
            EnvelopeParamType.SEND_DELAY,
            EnvelopeParamType.SEND_REVERB
        )
        val ordLaneCounts = IntArray(ordinaryParams.size)
        val ordBeats = mutableListOf<Double>()
        val ordVals = mutableListOf<Float>()
        ordinaryParams.forEachIndexed { laneIdx, pType ->
            // Triple: (songBeat, encodedValue, isEndBoundary) — sentinel -1f encodes clip end boundary in JNI
            val lanePts = mutableListOf<Triple<Double, Float, Boolean>>()
            for (clip in activeClips.sortedBy { it.startBeat }) {
                val env = clip.envelopes.firstOrNull { it.param == pType } ?: continue
                if (env.points.isEmpty()) continue
                val loopLen = clip.loopLengthBeats.coerceAtLeast(0.25)
                val reps = if (clip.looping && clip.lengthBeats > loopLen + 1e-4) {
                    kotlin.math.ceil(clip.lengthBeats / loopLen).toInt().coerceIn(1, 64)
                } else 1
                val sortedPts = env.points.sortedBy { it.beat }
                val clipPts = mutableListOf<Pair<Double, Float>>()
                for (r in 0 until reps) {
                    val repOff = r * loopLen
                    for (pt in sortedPts) {
                        val localB = repOff + pt.beat
                        if (localB <= clip.lengthBeats + 1e-4) {
                            clipPts.add((clip.startBeat + localB.coerceIn(0.0, clip.lengthBeats)) to pt.value.coerceIn(0f, 1f))
                        }
                    }
                }
                if (clipPts.isNotEmpty()) {
                    // Hold last drawn value up to clip.endBeat (if last point was before clip end), then emit end-boundary sentinel!
                    val clipEnd = clip.startBeat + clip.lengthBeats
                    val lastPt = clipPts.last()
                    for ((b, v) in clipPts) {
                        lanePts.add(Triple(b, v, false))
                    }
                    if (lastPt.first < clipEnd - 1e-4) {
                        lanePts.add(Triple(clipEnd - 1e-5, lastPt.second, false))
                    }
                    lanePts.add(Triple(clipEnd, -1.0f, true))
                }
            }
            lanePts.sortWith(compareBy<Triple<Double, Float, Boolean>> { it.first }.thenBy { !it.third })
            ordLaneCounts[laneIdx] = lanePts.size
            lanePts.forEach { (b, v, _) ->
                ordBeats.add(b)
                ordVals.add(v)
            }
        }
        nativeSetTrackAutomation(
            handle,
            trackIndex,
            ordLaneCounts,
            ordBeats.toDoubleArray(),
            ordVals.toFloatArray()
        )
    }

    private fun syncTrackClipsToHandle(handle: Long, trackIndex: Int, clips: List<MidiClipModel>) {
        val isLiveHandle = (handle == nativeHandle && !isClosed && handle != 0L)
        if (isLiveHandle) {
            latestTrackClips[trackIndex] = clips
        }
        // Deactivated (muted) clips are excluded from both MIDI & Audio playback!
        val activeClips = clips.filterNot { it.muted }
        val midiClips = activeClips.filterNot { it.isAudioClip }
        val audioClips = activeClips.filter { it.isAudioClip }

        // 1. Sync MIDI clips
        val clipStarts = DoubleArray(midiClips.size) { midiClips[it].startBeat }
        val clipLengths = DoubleArray(midiClips.size) { midiClips[it].lengthBeats }
        val clipLoopLengths = DoubleArray(midiClips.size) { midiClips[it].loopLengthBeats }
        val clipLooping = BooleanArray(midiClips.size) { midiClips[it].looping }
        val clipNoteCounts = IntArray(midiClips.size) { midiClips[it].notes.size }

        val totalNotes = midiClips.sumOf { it.notes.size }
        val notePitches = IntArray(totalNotes)
        val noteStarts = DoubleArray(totalNotes)
        val noteDurations = DoubleArray(totalNotes)
        val noteVelocities = FloatArray(totalNotes)

        var cursor = 0
        for (clip in midiClips) {
            val gainScale = clip.clipGain.coerceIn(0.05f, 4.0f)
            for (n in clip.notes) {
                notePitches[cursor] = n.pitch
                noteStarts[cursor] = n.startBeat
                noteDurations[cursor] = n.durationBeats
                noteVelocities[cursor] = (n.velocity * gainScale).coerceIn(0.05f, 1.0f)
                cursor++
            }
        }

        nativeSetArrangementClips(
            handle, trackIndex,
            clipStarts, clipLengths, clipLoopLengths, clipLooping, clipNoteCounts,
            notePitches, noteStarts, noteDurations, noteVelocities
        )

        // 1b. Sync Pitch Bend Automation Envelopes across all active MIDI clips on this track (unrolled across loops)
        // Triple: (songBeat, encodedBipolarOrSentinel, isEndBoundary) — sentinel -2.0f marks clip end boundary
        val pitchPoints = mutableListOf<Triple<Double, Float, Boolean>>()
        for (clip in midiClips.sortedBy { it.startBeat }) {
            val env = clip.envelopes.firstOrNull { it.param == EnvelopeParamType.PITCH_BEND } ?: continue
            if (env.points.isEmpty()) continue
            val loopLen = clip.loopLengthBeats.coerceAtLeast(0.25)
            val reps = if (clip.looping && clip.lengthBeats > loopLen + 1e-4) {
                kotlin.math.ceil(clip.lengthBeats / loopLen).toInt().coerceIn(1, 64)
            } else 1
            val sortedPts = env.points.sortedBy { it.beat }
            val clipPitchPts = mutableListOf<Pair<Double, Float>>()
            for (r in 0 until reps) {
                val repOff = r * loopLen
                for (pt in sortedPts) {
                    val localB = repOff + pt.beat
                    if (localB <= clip.lengthBeats + 1e-4) {
                        val songBeat = clip.startBeat + localB.coerceIn(0.0, clip.lengthBeats)
                        val bipolar = ((pt.value.coerceIn(0f, 1f) - 0.5f) * 2f).coerceIn(-1f, 1f)
                        clipPitchPts.add(songBeat to bipolar)
                    }
                }
            }
            if (clipPitchPts.isNotEmpty()) {
                val clipEnd = clip.startBeat + clip.lengthBeats
                val lastPt = clipPitchPts.last()
                for ((b, v) in clipPitchPts) {
                    pitchPoints.add(Triple(b, v, false))
                }
                if (lastPt.first < clipEnd - 1e-4) {
                    pitchPoints.add(Triple(clipEnd - 1e-5, lastPt.second, false))
                }
                pitchPoints.add(Triple(clipEnd, -2.0f, true))
            }
        }
        if (pitchPoints.isEmpty()) {
            nativeSetTrackPitchEnvelope(handle, trackIndex, DoubleArray(0), FloatArray(0))
        } else {
            val sorted = pitchPoints.sortedWith(compareBy<Triple<Double, Float, Boolean>> { it.first }.thenBy { !it.third })
            nativeSetTrackPitchEnvelope(
                handle,
                trackIndex,
                DoubleArray(sorted.size) { sorted[it].first },
                FloatArray(sorted.size) { sorted[it].second }
            )
        }

        // 1c. Sync ALL 7 Ordinary Parameter Automation Envelopes (Clip Gain, Pan, Cutoff, Reso, Morph, Delay/Reverb Sends)
        syncTrackOrdinaryAutomationToHandle(handle, trackIndex, activeClips)

        // 2. Sync Audio clips via zero-copy Native C++ Audio Pool (no Java heap float arrays!)
        if (audioClips.isEmpty()) {
            if (isLiveHandle) {
                pendingAudioReloadJobs.remove(trackIndex)?.cancel()
            }
            nativeSetTrackAudioClipsByPath(
                handle, trackIndex,
                emptyArray(), DoubleArray(0), DoubleArray(0), DoubleArray(0), FloatArray(0),
                DoubleArray(0), DoubleArray(0), FloatArray(0), FloatArray(0),
                BooleanArray(0), IntArray(0), DoubleArray(0), FloatArray(0),
                IntArray(0), DoubleArray(0), DoubleArray(0)
            )
            return
        }

        val isMainThread = android.os.Looper.myLooper() == android.os.Looper.getMainLooper()
        val resolved = ArrayList<Pair<MidiClipModel, String>>(audioClips.size)
        val missingPaths = LinkedHashSet<String>()
        for (clip in audioClips) {
            val rawPath = clip.audioFilePath ?: continue
            if (nativeAudioPoolHas(rawPath)) {
                resolved.add(clip to rawPath)
                continue
            }
            val resolvedPath = resolveAudioFilePath(rawPath)
            if (nativeAudioPoolHas(resolvedPath)) {
                resolved.add(clip to resolvedPath)
                continue
            }
            if (!isMainThread) {
                if (getOrDecodeAudio(resolvedPath) != null) {
                    resolved.add(clip to resolvedPath)
                }
            } else {
                missingPaths.add(resolvedPath)
            }
        }
        val aPaths = Array(resolved.size) { resolved[it].second }
        val aStarts = DoubleArray(resolved.size) { resolved[it].first.startBeat }
        val aLengths = DoubleArray(resolved.size) { resolved[it].first.lengthBeats }
        val aOffsets = DoubleArray(resolved.size) { resolved[it].first.audioOffsetSec }
        val aGains = FloatArray(resolved.size) { resolved[it].first.clipGain.coerceIn(0f, 4f) }
        val aFadeIns = DoubleArray(resolved.size) { resolved[it].first.fadeInBeats.coerceIn(0.0, resolved[it].first.lengthBeats) }
        val aFadeOuts = DoubleArray(resolved.size) { resolved[it].first.fadeOutBeats.coerceIn(0.0, resolved[it].first.lengthBeats) }
        val aFadeInCurves = FloatArray(resolved.size) { resolved[it].first.fadeInCurve.coerceIn(-1f, 1f) }
        val aFadeOutCurves = FloatArray(resolved.size) { resolved[it].first.fadeOutCurve.coerceIn(-1f, 1f) }
        val flex = packFlexArrays(resolved.map { it.first })

        nativeSetTrackAudioClipsByPath(
            handle, trackIndex,
            aPaths, aStarts, aLengths, aOffsets, aGains,
            aFadeIns, aFadeOuts, aFadeInCurves, aFadeOutCurves,
            flex.enabled, flex.mode, flex.origBpm, flex.pitch,
            flex.markerCounts, flex.markerSrcSecs, flex.markerDstBeats
        )

        // On main thread, decode any unpooled audio files on Dispatchers.IO and re-sync the latest
        // clip list so entering/restoring a project never drops audio clips silently or ANRs.
        if (isMainThread && missingPaths.isNotEmpty() && isLiveHandle) {
            val capturedGen = engineGeneration.get()
            val toDecode = missingPaths.toList()
            pendingAudioReloadJobs.remove(trackIndex)?.cancel()
            val job = scope.launch(Dispatchers.IO) {
                var decodedAny = false
                for (p in toDecode) {
                    if (isClosed || engineGeneration.get() != capturedGen || !isActive) return@launch
                    if (nativeAudioPoolHas(p) || getOrDecodeAudio(p) != null) {
                        decodedAny = true
                    }
                }
                if (!decodedAny || isClosed || engineGeneration.get() != capturedGen || !isActive) {
                    return@launch
                }
                val targetHandle = nativeHandle
                if (targetHandle == 0L) return@launch
                val latestClips = latestTrackClips[trackIndex] ?: return@launch
                syncTrackClipsToHandle(targetHandle, trackIndex, latestClips)
            }
            pendingAudioReloadJobs[trackIndex] = job
            job.invokeOnCompletion {
                pendingAudioReloadJobs.remove(trackIndex, job)
            }
        } else if (isLiveHandle && missingPaths.isEmpty()) {
            pendingAudioReloadJobs.remove(trackIndex)?.cancel()
        }
    }

    /**
     * Estimates tempo (BPM) of an audio clip using C++ onset-flux autocorrelation.
     */
    suspend fun estimateAudioBpm(
        filePath: String,
        offsetSec: Double = 0.0,
        durationSec: Double = 30.0
    ): Double = withContext(Dispatchers.IO) {
        val resolvedPath = if (nativeAudioPoolHas(filePath)) filePath else resolveAudioFilePath(filePath)
        if (!nativeAudioPoolHas(resolvedPath)) {
            getOrDecodeAudio(resolvedPath) ?: return@withContext 120.0
        }
        nativeEstimateAudioBpm(resolvedPath, offsetSec.coerceAtLeast(0.0), durationSec).coerceIn(40.0, 240.0)
    }

    /**
     * Analyzes an Audio Clip with C++ YIN pitch & onset segmentation and returns quantized MidiNoteModels.
     */
    suspend fun analyzeAudioClipToMidi(
        clip: MidiClipModel,
        projectBpm: Double
    ): List<MidiNoteModel> = withContext(Dispatchers.IO) {
        val rawPath = clip.audioFilePath ?: return@withContext emptyList()
        val path = if (nativeAudioPoolHas(rawPath)) rawPath else resolveAudioFilePath(rawPath)
        if (!nativeAudioPoolHas(path)) {
            getOrDecodeAudio(path) ?: return@withContext emptyList()
        }
        val effectiveBpm = if (clip.flexEnabled) clip.flexOriginalBpm.coerceIn(40.0, 240.0) else projectBpm.coerceIn(40.0, 240.0)
        val clipDurationSec = (clip.lengthBeats * 60.0 / effectiveBpm).coerceAtLeast(0.25)
        val packed = nativeAnalyzeAudioToMidi(path, clip.audioOffsetSec, clipDurationSec, effectiveBpm)
        val count = packed.size / 4
        val notes = ArrayList<MidiNoteModel>(count)
        val pitchShift = if (clip.flexEnabled) clip.flexPitchSemitones.toInt() else 0
        for (i in 0 until count) {
            val base = i * 4
            val startBeat = packed[base].coerceIn(0.0, (clip.lengthBeats - 0.125).coerceAtLeast(0.0))
            val durBeat = packed[base + 1].coerceIn(0.125, (clip.lengthBeats - startBeat).coerceAtLeast(0.125))
            val pitch = (packed[base + 2].toInt() + pitchShift).coerceIn(24, 108)
            val velocity = packed[base + 3].toFloat().coerceIn(0.15f, 1.0f)
            notes.add(
                MidiNoteModel(
                    pitch = pitch,
                    startBeat = startBeat,
                    durationBeats = durBeat,
                    velocity = velocity
                )
            )
        }
        notes
    }

    private fun unpackVocalAnalysis(
        packed: DoubleArray,
        clip: MidiClipModel,
        extractExpression: Boolean
    ): VocalAudioAnalysisResult {
        if (packed.size < 6) return VocalAudioAnalysisResult(emptyList(), emptyList())

        val noteCount = packed[0].toInt().coerceAtLeast(0)
        val pbCount = packed[1].toInt().coerceAtLeast(0)
        val dynCount = packed[2].toInt().coerceAtLeast(0)
        val breCount = packed[3].toInt().coerceAtLeast(0)
        val tenCount = packed[4].toInt().coerceAtLeast(0)
        val vibCount = packed[5].toInt().coerceAtLeast(0)

        var cursor = 6
        val pitchShift = if (clip.flexEnabled) clip.flexPitchSemitones.toInt() else 0
        val notes = ArrayList<MidiNoteModel>(noteCount)
        for (i in 0 until noteCount) {
            if (cursor + 3 >= packed.size) break
            val pitch = (packed[cursor].toInt() + pitchShift).coerceIn(24, 108)
            val startBeat = packed[cursor + 1].coerceIn(0.0, (clip.lengthBeats - 0.125).coerceAtLeast(0.0))
            val durBeat = packed[cursor + 2].coerceIn(0.125, (clip.lengthBeats - startBeat).coerceAtLeast(0.125))
            val velocity = packed[cursor + 3].toFloat().coerceIn(0.15f, 1.0f)
            cursor += 4
            notes.add(
                MidiNoteModel(
                    pitch = pitch,
                    startBeat = startBeat,
                    durationBeats = durBeat,
                    velocity = velocity
                )
            )
        }

        if (!extractExpression) {
            return VocalAudioAnalysisResult(notes = notes, envelopes = emptyList())
        }

        fun unpackLane(param: EnvelopeParamType, count: Int): ClipEnvelopeLane? {
            if (count <= 0) return null
            val pts = ArrayList<EnvelopePoint>(count)
            for (i in 0 until count) {
                if (cursor + 1 >= packed.size) break
                val beat = packed[cursor].coerceIn(0.0, clip.lengthBeats)
                val value = packed[cursor + 1].toFloat().coerceIn(0f, 1f)
                cursor += 2
                pts.add(EnvelopePoint(beat = beat, value = value))
            }
            return if (pts.isEmpty()) null else ClipEnvelopeLane(param = param, points = pts)
        }

        val lanes = mutableListOf<ClipEnvelopeLane>()
        unpackLane(EnvelopeParamType.PITCH_BEND, pbCount)?.let { lanes.add(it) }
        unpackLane(EnvelopeParamType.VOCAL_DYNAMICS, dynCount)?.let { lanes.add(it) }
        unpackLane(EnvelopeParamType.VOCAL_BREATH, breCount)?.let { lanes.add(it) }
        unpackLane(EnvelopeParamType.VOCAL_TENSION, tenCount)?.let { lanes.add(it) }
        unpackLane(EnvelopeParamType.VOCAL_VIBRATO, vibCount)?.let { lanes.add(it) }

        return VocalAudioAnalysisResult(notes = notes, envelopes = lanes)
    }

    /**
     * Analyzes an Audio Clip to MIDI using the selected algorithm:
     *  - BUILTIN_YIN_VITERBI: C++ DSP monophonic YIN + Viterbi with legato & octave guards
     *  - ONNX_BASIC_PITCH: Local Spotify Basic Pitch 225KB polyphonic chord/instrument transcriber
     *  - ONNX_SWIFT_F0 / ONNX_CREPE_TINY / ONNX_PESTO / ONNX_FCPE: Local neural F0 + C++ legato segmentation
     */
    suspend fun analyzeAudioClipToMidiWithAlgorithm(
        clip: MidiClipModel,
        projectBpm: Double,
        algorithm: AudioToMidiAlgorithm,
        onProgress: ((Float) -> Unit)? = null
    ): List<MidiNoteModel> = withContext(Dispatchers.IO) {
        _lastRecognitionDiagnostic.value = null
        val rawPath = clip.audioFilePath ?: run {
            _lastRecognitionDiagnostic.value = "音频文件路径缺失 / Missing audio file path"
            return@withContext emptyList()
        }
        val path = if (nativeAudioPoolHas(rawPath)) rawPath else resolveAudioFilePath(rawPath)
        onProgress?.invoke(0.02f)
        if (!nativeAudioPoolHas(path)) {
            getOrDecodeAudio(path) { p -> onProgress?.invoke(0.02f + p * 0.13f) }
                ?: run {
                    _lastRecognitionDiagnostic.value = "音频解码失败 / Failed to decode audio file"
                    return@withContext emptyList()
                }
        }
        onProgress?.invoke(0.15f)
        val effectiveBpm = if (clip.flexEnabled) {
            clip.flexOriginalBpm.coerceIn(40.0, 240.0)
        } else {
            projectBpm.coerceIn(40.0, 240.0)
        }
        val clipDurationSec = (clip.lengthBeats * 60.0 / effectiveBpm).coerceAtLeast(0.25)
        val pitchShift = if (clip.flexEnabled) clip.flexPitchSemitones.toInt() else 0

        Log.i("IridesAudioEngine", "Audio-to-MIDI start: algo=$algorithm, dur=${"%.2f".format(clipDurationSec)}s, bpm=$effectiveBpm")

        when (algorithm) {
            AudioToMidiAlgorithm.ONNX_BASIC_PITCH -> {
                if (recognitionManager.isModelInstalled(RecognitionModelKind.MIDI_BASIC_PITCH)) {
                    val mono22k = nativeReadMonoFloatSegment(path, clip.audioOffsetSec, clipDurationSec, 22050)
                    if (mono22k.isNotEmpty()) {
                        val rawNotes = recognitionManager.runBasicPitch(
                            mono22k = mono22k,
                            bpm = effectiveBpm,
                            maxClipBeats = clip.lengthBeats
                        ) { p -> onProgress?.invoke(0.18f + p * 0.80f) }
                        if (rawNotes.isEmpty()) {
                            val msg = "音频音量过低或未检测到有效音符 / Basic Pitch produced 0 notes"
                            Log.w("IridesAudioEngine", msg)
                            _lastRecognitionDiagnostic.value = msg
                        } else {
                            Log.i("IridesAudioEngine", "Audio-to-MIDI BasicPitch produced ${rawNotes.size} notes")
                        }
                        onProgress?.invoke(1.0f)
                        return@withContext if (pitchShift == 0) {
                            rawNotes
                        } else {
                            rawNotes.map { it.copy(pitch = (it.pitch + pitchShift).coerceIn(21, 108)) }
                        }
                    } else {
                        Log.w("IridesAudioEngine", "Audio-to-MIDI BasicPitch: empty 22kHz segment, falling back to YIN")
                    }
                } else {
                    Log.w("IridesAudioEngine", "Audio-to-MIDI BasicPitch model not installed, falling back to YIN")
                }
            }
            AudioToMidiAlgorithm.ONNX_SWIFT_F0,
            AudioToMidiAlgorithm.ONNX_CREPE_TINY,
            AudioToMidiAlgorithm.ONNX_PESTO,
            AudioToMidiAlgorithm.ONNX_FCPE -> {
                val reqKind = algorithm.requiredModelKind
                val modelLabel = when (algorithm) {
                    AudioToMidiAlgorithm.ONNX_SWIFT_F0 -> "SwiftF0"
                    AudioToMidiAlgorithm.ONNX_CREPE_TINY -> "CREPE-Tiny"
                    AudioToMidiAlgorithm.ONNX_PESTO -> "PESTO"
                    AudioToMidiAlgorithm.ONNX_FCPE -> "FCPE"
                    else -> algorithm.name
                }
                if (reqKind != null && recognitionManager.isModelInstalled(reqKind)) {
                    val mono16k = nativeReadMonoFloatSegment(path, clip.audioOffsetSec, clipDurationSec, 16000)
                    if (mono16k.isNotEmpty()) {
                        val f0 = runOnnxPitchModel(reqKind, mono16k) { p ->
                            onProgress?.invoke(0.18f + p * 0.68f)
                        }
                        if (f0 != null) {
                            val voiced = f0.voicedCount
                            if (voiced == 0) {
                                val msg = "音频音量过低或无人声 / $modelLabel 0 voiced frames"
                                Log.w("IridesAudioEngine", "Audio-to-MIDI: $msg")
                                _lastRecognitionDiagnostic.value = msg
                                onProgress?.invoke(1.0f)
                                return@withContext emptyList()
                            }
                            val packed = nativeSegmentVocalFromExternalF0(
                                path, clip.audioOffsetSec, clipDurationSec, effectiveBpm,
                                f0.f0Midi, f0.confidence, f0.frameDurSec, false
                            )
                            val res = unpackVocalAnalysis(packed, clip, extractExpression = false)
                            Log.i("IridesAudioEngine", "Audio-to-MIDI $modelLabel: voiced=$voiced/${f0.f0Midi.size}, notes=${res.notes.size}")
                            if (res.notes.isEmpty()) {
                                _lastRecognitionDiagnostic.value = "有效音高片段过短或能量不足 / $modelLabel voiced=$voiced -> 0 notes"
                            }
                            onProgress?.invoke(1.0f)
                            return@withContext res.notes
                        } else {
                            val msg = "$modelLabel 推理异常，已自动回退至内置 YIN / $modelLabel runtime error, fell back to YIN"
                            Log.w("IridesAudioEngine", "Audio-to-MIDI: $msg")
                            _lastRecognitionDiagnostic.value = msg
                        }
                    } else {
                        Log.w("IridesAudioEngine", "Audio-to-MIDI $modelLabel: empty 16kHz segment, falling back to YIN")
                    }
                } else {
                    Log.w("IridesAudioEngine", "Audio-to-MIDI $modelLabel not installed, falling back to YIN")
                }
            }
            AudioToMidiAlgorithm.BUILTIN_YIN_VITERBI -> Unit
        }

        onProgress?.invoke(0.35f)
        val fallbackNotes = analyzeAudioClipToMidi(clip, projectBpm)
        Log.i("IridesAudioEngine", "Audio-to-MIDI YIN produced ${fallbackNotes.size} notes")
        if (fallbackNotes.isEmpty() && _lastRecognitionDiagnostic.value == null) {
            _lastRecognitionDiagnostic.value = "音频音量过低或未检测到明确音高 / Built-in YIN produced 0 notes"
        }
        onProgress?.invoke(1.0f)
        fallbackNotes
    }

    /**
     * Analyzes a singing Audio Clip with selectable pitch backend (Built-in YIN, SwiftF0, CREPE-Tiny,
     * PESTO, or FCPE), C++ multi-band legato segmentation + 5 vocal expression curves, and optional
     * local offline lyrics recognition (SenseVoice-Small or Paraformer-ZH).
     */
    suspend fun analyzeAudioClipToVocalWithAlgorithm(
        clip: MidiClipModel,
        bpm: Double,
        pitchAlgorithm: AudioToVocalPitchAlgorithm,
        lyricsAlgorithm: VocalLyricsAlgorithm,
        extractExpression: Boolean,
        languageHint: String = "auto",
        onProgress: ((Float) -> Unit)? = null
    ): VocalAudioAnalysisResult = withContext(Dispatchers.IO) {
        _lastRecognitionDiagnostic.value = null
        val rawPath = clip.audioFilePath ?: run {
            _lastRecognitionDiagnostic.value = "音频文件路径缺失 / Missing audio file path"
            return@withContext VocalAudioAnalysisResult(emptyList(), emptyList())
        }
        val path = if (nativeAudioPoolHas(rawPath)) rawPath else resolveAudioFilePath(rawPath)
        onProgress?.invoke(0.02f)
        if (!nativeAudioPoolHas(path)) {
            getOrDecodeAudio(path) { p -> onProgress?.invoke(0.02f + p * 0.08f) }
                ?: run {
                    _lastRecognitionDiagnostic.value = "音频解码失败 / Failed to decode audio file"
                    return@withContext VocalAudioAnalysisResult(emptyList(), emptyList())
                }
        }
        onProgress?.invoke(0.10f)

        val effectiveBpm = if (clip.flexEnabled) {
            clip.flexOriginalBpm.coerceIn(40.0, 240.0)
        } else {
            bpm.coerceIn(40.0, 240.0)
        }
        val clipDurationSec = (clip.lengthBeats * 60.0 / effectiveBpm).coerceAtLeast(0.25)

        val pitchModelKind = pitchAlgorithm.requiredModelKind
        val useOnnxPitch = pitchModelKind != null && recognitionManager.isModelInstalled(pitchModelKind)
        val useSenseVoice = lyricsAlgorithm == VocalLyricsAlgorithm.LOCAL_SENSEVOICE_ONNX &&
            recognitionManager.isModelInstalled(RecognitionModelKind.LYRICS_SENSEVOICE)
        val useParaformer = lyricsAlgorithm == VocalLyricsAlgorithm.LOCAL_PARAFORMER_ZH_ONNX &&
            recognitionManager.isModelInstalled(RecognitionModelKind.LYRICS_PARAFORMER_ZH)
        val useLocalLyrics = useSenseVoice || useParaformer

        Log.i(
            "IridesAudioEngine",
            "Audio-to-Vocal start: pitchAlgo=$pitchAlgorithm (installed=$useOnnxPitch), lyricsAlgo=$lyricsAlgorithm (local=$useLocalLyrics), dur=${"%.2f".format(clipDurationSec)}s"
        )

        val mono16k: FloatArray? = if (useOnnxPitch || useLocalLyrics) {
            nativeReadMonoFloatSegment(path, clip.audioOffsetSec, clipDurationSec, 16000)
                .takeIf { it.isNotEmpty() }
        } else {
            null
        }

        val pitchEndProg = if (useLocalLyrics) 0.58f else 0.96f
        var analysis: VocalAudioAnalysisResult? = null

        if (useOnnxPitch && mono16k != null) {
            val modelLabel = when (pitchModelKind) {
                RecognitionModelKind.PITCH_SWIFT_F0 -> "SwiftF0"
                RecognitionModelKind.PITCH_CREPE_TINY -> "CREPE-Tiny"
                RecognitionModelKind.PITCH_PESTO -> "PESTO"
                RecognitionModelKind.PITCH_FCPE -> "FCPE"
                else -> pitchModelKind.name
            }
            val f0 = runOnnxPitchModel(pitchModelKind, mono16k) { p ->
                onProgress?.invoke(0.12f + p * (pitchEndProg - 0.16f))
            }
            if (f0 != null) {
                val voiced = f0.voicedCount
                if (voiced == 0) {
                    val msg = "音频音量过低或无人声 / $modelLabel 0 voiced frames"
                    Log.w("IridesAudioEngine", "Audio-to-Vocal: $msg")
                    _lastRecognitionDiagnostic.value = msg
                    analysis = VocalAudioAnalysisResult(emptyList(), emptyList())
                } else {
                    val packed = nativeSegmentVocalFromExternalF0(
                        path, clip.audioOffsetSec, clipDurationSec, effectiveBpm,
                        f0.f0Midi, f0.confidence, f0.frameDurSec, extractExpression
                    )
                    analysis = unpackVocalAnalysis(packed, clip, extractExpression)
                    Log.i("IridesAudioEngine", "Audio-to-Vocal $modelLabel: voiced=$voiced/${f0.f0Midi.size}, notes=${analysis.notes.size}")
                    if (analysis.notes.isEmpty()) {
                        _lastRecognitionDiagnostic.value = "有效人声片段过短或能量不足 / $modelLabel voiced=$voiced -> 0 notes"
                    }
                }
            } else {
                val msg = "$modelLabel 推理异常，已自动回退至内置 YIN / $modelLabel runtime error, fell back to YIN"
                Log.w("IridesAudioEngine", "Audio-to-Vocal: $msg")
                _lastRecognitionDiagnostic.value = msg
            }
        }

        if (analysis == null) {
            val packed = nativeAnalyzeAudioToVocal(path, clip.audioOffsetSec, clipDurationSec, effectiveBpm)
            analysis = unpackVocalAnalysis(packed, clip, extractExpression)
            Log.i("IridesAudioEngine", "Audio-to-Vocal YIN produced ${analysis.notes.size} notes")
            if (analysis.notes.isEmpty() && _lastRecognitionDiagnostic.value == null) {
                _lastRecognitionDiagnostic.value = "音频音量过低或无人声 / Built-in YIN produced 0 notes"
            }
        }
        onProgress?.invoke(pitchEndProg)

        var finalNotes = analysis.notes
        if (useLocalLyrics && mono16k != null && finalNotes.isNotEmpty()) {
            finalNotes = if (useParaformer) {
                recognitionManager.transcribeLyricsParaformer(
                    mono16k = mono16k,
                    notes = finalNotes,
                    bpm = effectiveBpm
                ) { p ->
                    onProgress?.invoke(pitchEndProg + p * (0.98f - pitchEndProg))
                }
            } else {
                recognitionManager.transcribeLyricsLocal(
                    mono16k = mono16k,
                    notes = finalNotes,
                    bpm = effectiveBpm,
                    languageHint = languageHint
                ) { p ->
                    onProgress?.invoke(pitchEndProg + p * (0.98f - pitchEndProg))
                }
            }
        } else if (lyricsAlgorithm == VocalLyricsAlgorithm.NONE && finalNotes.isNotEmpty()) {
            finalNotes = finalNotes.map { n ->
                if (n.lyric.isBlank()) n.copy(lyric = "a") else n
            }
        }

        onProgress?.invoke(1.0f)
        analysis.copy(notes = finalNotes)
    }

    private suspend fun runOnnxPitchModel(
        kind: RecognitionModelKind,
        mono16k: FloatArray,
        onProgress: ((Float) -> Unit)? = null
    ): SwiftF0Output? = when (kind) {
        RecognitionModelKind.PITCH_SWIFT_F0 -> recognitionManager.runSwiftF0(mono16k, onProgress = onProgress)
        RecognitionModelKind.PITCH_CREPE_TINY -> recognitionManager.runCrepeTiny(mono16k, onProgress = onProgress)
        RecognitionModelKind.PITCH_PESTO -> recognitionManager.runPesto(mono16k, onProgress = onProgress)
        RecognitionModelKind.PITCH_FCPE -> recognitionManager.runFcpe(mono16k, onProgress = onProgress)
        else -> null
    }

    /**
     * Runs an on-device neural audio processor (Denoise, De-reverb, or Vocal Extraction) on an
     * audio clip, writes a clean stereo 16-bit PCM WAV file to [outputWavFile], decodes & caches it
     * into [audioCache] and the native PCM pool, and returns [Result.success] with [outputWavFile].
     */
    suspend fun processAudioClipWithAlgorithm(
        clip: MidiClipModel,
        bpm: Double,
        algorithm: AudioProcessAlgorithm,
        outputWavFile: File,
        onProgress: ((Float) -> Unit)? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        _lastRecognitionDiagnostic.value = null
        val rawPath = clip.audioFilePath
        if (rawPath.isNullOrBlank()) {
            val err = "音频文件路径缺失 / Missing audio file path"
            _lastRecognitionDiagnostic.value = err
            return@withContext Result.failure(IllegalArgumentException(err))
        }
        val path = if (nativeAudioPoolHas(rawPath)) rawPath else resolveAudioFilePath(rawPath)
        val spec = RecognitionModelCatalog.specForKind(algorithm.requiredModelKind)
        if (!recognitionManager.isModelInstalled(algorithm.requiredModelKind)) {
            val err = "模型未安装: ${spec.titleZh} / Model not installed: ${spec.titleEn}"
            _lastRecognitionDiagnostic.value = err
            return@withContext Result.failure(IllegalStateException(err))
        }

        onProgress?.invoke(0.02f)
        if (!nativeAudioPoolHas(path)) {
            getOrDecodeAudio(path) { p -> onProgress?.invoke(0.02f + p * 0.08f) }
                ?: run {
                    val err = "音频解码失败 / Failed to decode source audio"
                    _lastRecognitionDiagnostic.value = err
                    return@withContext Result.failure(IllegalStateException(err))
                }
        }
        onProgress?.invoke(0.10f)

        val effectiveBpm = if (clip.flexEnabled) {
            clip.flexOriginalBpm.coerceIn(40.0, 240.0)
        } else {
            bpm.coerceIn(40.0, 240.0)
        }
        val clipDurationSec = (clip.lengthBeats * 60.0 / effectiveBpm).coerceAtLeast(0.25)
        Log.i("IridesAudioEngine", "AudioProcess start: algo=$algorithm, dur=${"%.2f".format(clipDurationSec)}s, out=${outputWavFile.name}")

        try {
            val outSampleRate: Int
            val stereoInterleaved: FloatArray

            when (algorithm) {
                AudioProcessAlgorithm.DENOISE_GTCRN -> {
                    val mono16k = nativeReadMonoFloatSegment(path, clip.audioOffsetSec, clipDurationSec, 16000)
                    if (mono16k.isEmpty()) {
                        val err = "读取音频片段失败 / Empty 16kHz audio segment"
                        _lastRecognitionDiagnostic.value = err
                        return@withContext Result.failure(IllegalStateException(err))
                    }
                    val denoised16k = recognitionManager.runGtcrnDenoise(
                        mono16k = mono16k,
                        stftFn = ::nativeComputeStft,
                        istftFn = ::nativeComputeIstft
                    ) { p -> onProgress?.invoke(0.12f + p * 0.78f) }
                        ?: run {
                            val err = "GTCRN 去噪推理失败 / GTCRN denoise inference failed"
                            _lastRecognitionDiagnostic.value = err
                            return@withContext Result.failure(IllegalStateException(err))
                        }
                    outSampleRate = 48000
                    stereoInterleaved = upsampleMonoToStereoInterleaved(denoised16k, 16000, 48000)
                }
                AudioProcessAlgorithm.DENOISE_DPDFNET48 -> {
                    val mono48k = nativeReadMonoFloatSegment(path, clip.audioOffsetSec, clipDurationSec, 48000)
                    if (mono48k.isEmpty()) {
                        val err = "读取音频片段失败 / Empty 48kHz audio segment"
                        _lastRecognitionDiagnostic.value = err
                        return@withContext Result.failure(IllegalStateException(err))
                    }
                    val denoised48k = recognitionManager.runDpdfNet48Denoise(
                        mono48k = mono48k,
                        stftFn = ::nativeComputeStft,
                        istftFn = ::nativeComputeIstft
                    ) { p -> onProgress?.invoke(0.12f + p * 0.78f) }
                        ?: run {
                            val err = "DPDFNet2 48kHz 去噪推理失败 / DPDFNet2 48kHz denoise inference failed"
                            _lastRecognitionDiagnostic.value = err
                            return@withContext Result.failure(IllegalStateException(err))
                        }
                    outSampleRate = 48000
                    stereoInterleaved = monoToStereoInterleaved(denoised48k)
                }
                AudioProcessAlgorithm.DEREVERB_MDX_HQ,
                AudioProcessAlgorithm.VOCAL_EXTRACT_KUIELAB,
                AudioProcessAlgorithm.VOCAL_EXTRACT_KIM2 -> {
                    val stereo44k = nativeReadStereoFloatSegment(path, clip.audioOffsetSec, clipDurationSec, 44100)
                    if (stereo44k.size < 2048) {
                        val err = "读取立体声音频片段失败 / Empty 44.1kHz stereo segment"
                        _lastRecognitionDiagnostic.value = err
                        return@withContext Result.failure(IllegalStateException(err))
                    }
                    val nFft: Int
                    val compensate: Float
                    val invertToResidual: Boolean
                    when (algorithm) {
                        AudioProcessAlgorithm.DEREVERB_MDX_HQ -> {
                            nFft = 6144
                            compensate = 1.035f
                            invertToResidual = true
                        }
                        AudioProcessAlgorithm.VOCAL_EXTRACT_KUIELAB -> {
                            nFft = 6144
                            compensate = 1.035f
                            invertToResidual = false
                        }
                        AudioProcessAlgorithm.VOCAL_EXTRACT_KIM2 -> {
                            nFft = 7680
                            compensate = 1.009f
                            invertToResidual = false
                        }
                        else -> {
                            nFft = 6144
                            compensate = 1.035f
                            invertToResidual = false
                        }
                    }
                    val processed = recognitionManager.runMdxNetProcess(
                        stereoInterleaved44k = stereo44k,
                        spec = spec,
                        nFft = nFft,
                        compensate = compensate,
                        invertToResidual = invertToResidual,
                        stftFn = ::nativeComputeStft,
                        istftFn = ::nativeComputeIstft
                    ) { p -> onProgress?.invoke(0.12f + p * 0.78f) }
                        ?: run {
                            val err = "${spec.titleZh} 处理失败 / ${spec.titleEn} processing failed"
                            _lastRecognitionDiagnostic.value = err
                            return@withContext Result.failure(IllegalStateException(err))
                        }
                    outSampleRate = 44100
                    stereoInterleaved = processed
                }
            }

            onProgress?.invoke(0.92f)
            outputWavFile.parentFile?.mkdirs()
            writeStereoPcm16Wav(outputWavFile, stereoInterleaved, outSampleRate)

            // Evict any prior cache entry at outputWavFile path and decode into native pool + audioCache
            removeCachedAudio(outputWavFile.absolutePath)
            val decoded = decodeAndCacheAudio(outputWavFile)
            if (decoded == null) {
                val err = "已写出 WAV 但解码缓存失败 / Failed to decode processed WAV"
                _lastRecognitionDiagnostic.value = err
                return@withContext Result.failure(IllegalStateException(err))
            }

            onProgress?.invoke(1.0f)
            Log.i("IridesAudioEngine", "AudioProcess complete: algo=$algorithm, sr=$outSampleRate, frames=${stereoInterleaved.size / 2}, file=${outputWavFile.absolutePath}")
            Result.success(outputWavFile)
        } catch (t: Throwable) {
            val err = "音频处理异常: ${t.message ?: t.javaClass.simpleName}"
            Log.e("IridesAudioEngine", "AudioProcess failed ($algorithm): ${t.message}", t)
            _lastRecognitionDiagnostic.value = err
            Result.failure(t)
        }
    }

    private fun monoToStereoInterleaved(mono: FloatArray): FloatArray {
        val out = FloatArray(mono.size * 2)
        for (i in mono.indices) {
            val v = mono[i]
            out[i * 2] = v
            out[i * 2 + 1] = v
        }
        return out
    }

    private fun upsampleMonoToStereoInterleaved(mono: FloatArray, srcSr: Int, dstSr: Int): FloatArray {
        if (mono.isEmpty()) return FloatArray(0)
        if (srcSr == dstSr) return monoToStereoInterleaved(mono)
        val outFrames = ((mono.size.toDouble() * dstSr.toDouble()) / srcSr.toDouble()).roundToInt().coerceAtLeast(1)
        val out = FloatArray(outFrames * 2)
        val ratio = srcSr.toDouble() / dstSr.toDouble()
        val lastIdx = mono.lastIndex
        for (i in 0 until outFrames) {
            val pos = i * ratio
            val i0 = pos.toInt().coerceIn(0, lastIdx)
            val i1 = (i0 + 1).coerceAtMost(lastIdx)
            val frac = (pos - i0).toFloat()
            val v = mono[i0] * (1f - frac) + mono[i1] * frac
            out[i * 2] = v
            out[i * 2 + 1] = v
        }
        return out
    }

    private fun writeStereoPcm16Wav(file: File, stereoInterleaved: FloatArray, sampleRate: Int) {
        val numFrames = stereoInterleaved.size / 2
        val numChannels = 2
        val bitsPerSample = 16
        val byteRate = sampleRate * numChannels * (bitsPerSample / 8)
        val blockAlign = numChannels * (bitsPerSample / 8)
        val dataBytes = numFrames * blockAlign
        val riffSize = 36 + dataBytes

        fun writeLeInt(buf: ByteArray, off: Int, v: Int) {
            buf[off] = (v and 0xFF).toByte()
            buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
            buf[off + 2] = ((v ushr 16) and 0xFF).toByte()
            buf[off + 3] = ((v ushr 24) and 0xFF).toByte()
        }

        fun writeLeShort(buf: ByteArray, off: Int, v: Int) {
            buf[off] = (v and 0xFF).toByte()
            buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
        }

        val header = ByteArray(44)
        header[0] = 'R'.code.toByte(); header[1] = 'I'.code.toByte(); header[2] = 'F'.code.toByte(); header[3] = 'F'.code.toByte()
        writeLeInt(header, 4, riffSize)
        header[8] = 'W'.code.toByte(); header[9] = 'A'.code.toByte(); header[10] = 'V'.code.toByte(); header[11] = 'E'.code.toByte()
        header[12] = 'f'.code.toByte(); header[13] = 'm'.code.toByte(); header[14] = 't'.code.toByte(); header[15] = ' '.code.toByte()
        writeLeInt(header, 16, 16)
        writeLeShort(header, 20, 1) // PCM
        writeLeShort(header, 22, numChannels)
        writeLeInt(header, 24, sampleRate)
        writeLeInt(header, 28, byteRate)
        writeLeShort(header, 32, blockAlign)
        writeLeShort(header, 34, bitsPerSample)
        header[36] = 'd'.code.toByte(); header[37] = 'a'.code.toByte(); header[38] = 't'.code.toByte(); header[39] = 'a'.code.toByte()
        writeLeInt(header, 40, dataBytes)

        file.outputStream().buffered(65536).use { out ->
            out.write(header)
            val chunkSamples = 16384
            val byteChunk = ByteArray(chunkSamples * 2)
            var idx = 0
            val totalSamples = numFrames * 2
            while (idx < totalSamples) {
                val n = minOf(chunkSamples, totalSamples - idx)
                for (k in 0 until n) {
                    val s = stereoInterleaved[idx + k].coerceIn(-1f, 1f)
                    val q = (s * 32767f).roundToInt().coerceIn(-32768, 32767)
                    byteChunk[k * 2] = (q and 0xFF).toByte()
                    byteChunk[k * 2 + 1] = ((q ushr 8) and 0xFF).toByte()
                }
                out.write(byteChunk, 0, n * 2)
                idx += n
            }
            out.flush()
        }
    }

    /**
     * Analyzes a singing Audio Clip with continuous vibrato/ornament-tolerant YIN + Viterbi note
     * segmentation and optionally extracts 5 vocal expression automation lanes:
     * PITCH_BEND, VOCAL_DYNAMICS, VOCAL_BREATH, VOCAL_TENSION, and VOCAL_VIBRATO.
     */
    suspend fun analyzeAudioClipToVocal(
        clip: MidiClipModel,
        bpm: Double,
        extractExpression: Boolean = true
    ): VocalAudioAnalysisResult = withContext(Dispatchers.IO) {
        val rawPath = clip.audioFilePath ?: return@withContext VocalAudioAnalysisResult(emptyList(), emptyList())
        val path = if (nativeAudioPoolHas(rawPath)) rawPath else resolveAudioFilePath(rawPath)
        if (!nativeAudioPoolHas(path)) {
            getOrDecodeAudio(path) ?: return@withContext VocalAudioAnalysisResult(emptyList(), emptyList())
        }
        val effectiveBpm = if (clip.flexEnabled) {
            clip.flexOriginalBpm.coerceIn(40.0, 240.0)
        } else {
            bpm.coerceIn(40.0, 240.0)
        }
        val clipDurationSec = (clip.lengthBeats * 60.0 / effectiveBpm).coerceAtLeast(0.25)
        val packed = nativeAnalyzeAudioToVocal(path, clip.audioOffsetSec, clipDurationSec, effectiveBpm)
        unpackVocalAnalysis(packed, clip, extractExpression)
    }

    /**
     * Offline bounces a single MIDI clip through its source track's full instrument + FX chain into a stereo 16-bit WAV file.
     * Uses an isolated C++ DawEngine instance so live audio playback is never interrupted.
     */
    suspend fun renderMidiClipToWav(
        project: DawProjectModel,
        sourceTrack: TrackModel,
        clip: MidiClipModel,
        outputFile: File,
        sampleRate: Int = 48000
    ): Boolean = withContext(Dispatchers.IO) {
        val bounceClip = clip.copy(
            startBeat = 0.0,
            muted = false
        )
        val bounceTrack = sourceTrack.copy(
            index = 0,
            muted = false,
            solo = false,
            volume = 1.0f,
            pan = 0.0f,
            clips = listOf(bounceClip),
            groupId = null
        )
        val bounceProject = project.copy(
            tracks = listOf(bounceTrack),
            masterVolume = 1.0f,
            metronomeEnabled = false,
            loopEnabled = false
        )
        val durationBeats = bounceClip.lengthBeats.coerceIn(0.5, 1024.0)
        val offlineHandle = nativeCreate()
        try {
            outputFile.parentFile?.mkdirs()
            loadProjectIntoHandle(offlineHandle, bounceProject, offlineSync = true)
            nativeBounceOfflineWav(offlineHandle, outputFile.absolutePath, project.bpm, durationBeats, sampleRate)
        } finally {
            nativeDestroy(offlineHandle)
        }
    }

    /**
     * Renders any DawProjectModel offline into a stereo WAV file (16 / 24-bit PCM or 32-bit float)
     * using an isolated temporary C++ DawEngine instance — never disturbs live Oboe playback!
     */
    suspend fun exportMixWav(project: DawProjectModel, output: File, options: MixExportOptions = MixExportOptions()): Boolean = withContext(Dispatchers.IO) {
        val ordered = com.irideswave.model.MixerRouting.orderedBuses(project.mixBuses,project.tracks.map { it.mixRoute }) ?: return@withContext false
        val tap = when(val target=options.target){
            MixExportTarget.Master -> -1
            MixExportTarget.ReturnA -> -2
            MixExportTarget.ReturnB -> -3
            is MixExportTarget.Bus -> ordered.indexOfFirst { it.id==target.id }.takeIf { it>=0 } ?: return@withContext false
        }
        val clean=project.copy(metronomeEnabled=false,loopEnabled=false,tracks=project.tracks.map { it.copy(solo=false) },mixBuses=project.mixBuses.map { it.copy(solo=false) })
        val beats=ClipArrangementOps.computeProjectLengthBeats(clean).coerceIn(1.0,options.maxBeats)
        val destination=output.absoluteFile;val dir=destination.parentFile ?: return@withContext false
        dir.mkdirs();val tmp=File.createTempFile(".mix-", ".wav",dir);val handle=nativeCreate()
        try {
            loadProjectIntoHandle(handle,clean,offlineSync=true)
            if(!nativeBounceMixTap(handle,tmp.absolutePath,project.bpm,beats,options.sampleRate,options.bitDepth,tap,options.tailSeconds)) return@withContext false
            java.nio.file.Files.move(tmp.toPath(),destination.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING);true
        } finally { nativeDestroy(handle);tmp.delete() }
    }

    private external fun nativeBounceMixTap(handle:Long,path:String,bpm:Double,beats:Double,rate:Int,depth:Int,tap:Int,tail:Double):Boolean
    private external fun nativeBounceOfflineWavExAuto(handle: Long, path: String, bpm: Double, beats: Double, sampleRate: Int, bitDepth: Int, automation: DoubleArray): Boolean

    /**
     * Device-parameter automation for the offline bounce: repeated
     * [trackIndex, slotIndex, paramId, n, (beat, value) * n] using the parameter's real range.
     * Dormant lanes (device replaced / param name changed) are skipped, matching live playback.
     */
    private fun buildOfflineDeviceAutomation(project: DawProjectModel): DoubleArray {
        val out = ArrayList<Double>()
        project.tracks.forEach { t ->
            t.mixRoute.deviceLanes.forEach { lane ->
                if (!lane.enabled || lane.points.isEmpty()) return@forEach
                val dev = t.devices.firstOrNull { it.slotIndex == lane.slotIndex } ?: return@forEach
                if (lane.deviceKey.isNotEmpty() && "${dev.pluginId}|${dev.packageName}|${dev.sourcePath}" != lane.deviceKey) return@forEach
                val pm = dev.parameters.firstOrNull { it.id == lane.paramId } ?: return@forEach
                if (lane.paramName.isNotEmpty() && pm.name != lane.paramName) return@forEach
                val span = pm.maxValue - pm.minValue
                out.add(t.index.toDouble()); out.add(lane.slotIndex.toDouble()); out.add(lane.paramId.toDouble())
                out.add(lane.points.size.toDouble())
                lane.points.forEach { pt -> out.add(pt.beat); out.add((pm.minValue + pt.value * span).toDouble()) }
            }
        }
        return out.toDoubleArray()
    }

    suspend fun renderProjectToWav(
        project: DawProjectModel,
        outputFile: File,
        maxBeatsCap: Double = 2400.0,
        sampleRate: Int = 48000,
        bitDepth: Int = 16
    ): Boolean = withContext(Dispatchers.IO) {
        val durationBeats = ClipArrangementOps.computeProjectLengthBeats(project)
            .coerceIn(4.0, maxBeatsCap)
        val offlineHandle = nativeCreate()
        try {
            outputFile.parentFile?.mkdirs()
            loadProjectIntoHandle(offlineHandle, project, offlineSync = true)
            val offlineAuto = buildOfflineDeviceAutomation(project)
            if (offlineAuto.isNotEmpty()) {
                nativeBounceOfflineWavExAuto(offlineHandle, outputFile.absolutePath, project.bpm, durationBeats, sampleRate, bitDepth, offlineAuto)
            } else {
                nativeBounceOfflineWavEx(offlineHandle, outputFile.absolutePath, project.bpm, durationBeats, sampleRate, bitDepth)
            }
        } finally {
            nativeDestroy(offlineHandle)
        }
    }

    /**
     * Renders any DawProjectModel (or isolated single-track project) to WAV / MP3 / M4A / FLAC
     * with full sample-rate, bit-depth / bitrate, M4A codec (AAC-LC / HE-AAC / ALAC), and UTF-8 metadata support.
     */
    suspend fun renderProjectToFormat(
        project: DawProjectModel,
        outputFile: File,
        format: AudioExportFormat,
        maxBeatsCap: Double = 2400.0,
        config: com.irideswave.model.AudioExportConfig = com.irideswave.model.AudioExportConfig()
    ): Boolean = withContext(Dispatchers.IO) {
        val effectiveSr = when (format) {
            AudioExportFormat.MP3 -> config.sampleRate.coerceIn(22050, 48000)
            AudioExportFormat.M4A -> if (config.m4aCodec == com.irideswave.model.M4aAudioCodec.ALAC) {
                config.sampleRate.coerceIn(44100, 96000)
            } else {
                config.sampleRate.coerceIn(22050, 48000)
            }
            AudioExportFormat.WAV, AudioExportFormat.FLAC -> config.sampleRate.coerceIn(22050, 96000)
        }
        val effectiveBitDepth = when (format) {
            AudioExportFormat.WAV -> if (config.bitDepth in listOf(16, 24, 32)) config.bitDepth else 16
            AudioExportFormat.FLAC -> if (config.bitDepth == 24) 24 else 16
            AudioExportFormat.M4A -> if (config.m4aCodec == com.irideswave.model.M4aAudioCodec.ALAC && config.bitDepth == 24) 24 else 16
            AudioExportFormat.MP3 -> 16
        }
        val tempWav = File(outputFile.parentFile ?: appContext.cacheDir, ".bounce_tmp_${System.nanoTime()}.wav")
        try {
            val rendered = renderProjectToWav(project, tempWav, maxBeatsCap, effectiveSr, effectiveBitDepth)
            if (!rendered) return@withContext false
            AudioFormatExporter.transcodeWav(
                tempWav,
                outputFile,
                format,
                config.copy(sampleRate = effectiveSr, bitDepth = effectiveBitDepth)
            )
        } finally {
            tempWav.delete()
        }
    }

    fun scanAapPlugins() {
        scope.launch {
            _discoveredAapPlugins.value = aapHost.scanInstalledPlugins()
        }
    }

    fun scanClapPlugins() {
        scope.launch {
            _discoveredClapPlugins.value = clapHost.scanInstalledClapPlugins()
        }
    }

    suspend fun importClapPlugin(inputStream: java.io.InputStream, fileName: String): List<DiscoveredClapPlugin> {
        val imported = clapHost.importClapFile(inputStream, fileName)?.second.orEmpty()
        _discoveredClapPlugins.value = clapHost.scanInstalledClapPlugins()
        return imported
    }

    suspend fun mountLocalClapPlugin(
        trackIndex: Int,
        deviceSlot: Int,
        plugin: DiscoveredClapPlugin
    ): List<ParameterModel>? = withContext(Dispatchers.IO) {
        val rows = nativeAttachClapPlugin(nativeHandle, trackIndex, deviceSlot, plugin.filePath, plugin.pluginId)
            ?: return@withContext null
        parseNativeParamDescriptors(rows)
    }

    suspend fun discoverLanBridgeServers(): List<LanBridgeServerInfo> {
        val servers = LanBridgeManager.discoverLanServers()
        _discoveredLanServers.value = servers
        return servers
    }

    suspend fun connectLanBridgeServer(host: String, port: Int = LanBridgeManager.DEFAULT_TCP_PORT): Pair<LanBridgeServerInfo, List<DiscoveredLanPlugin>>? {
        val result = LanBridgeManager.fetchRemotePlugins(host, port)
        if (result != null) {
            _connectedLanServer.value = result.first
            _discoveredLanPlugins.value = result.second
            val existing = _discoveredLanServers.value.filterNot { it.host == result.first.host && it.port == result.first.port }
            _discoveredLanServers.value = listOf(result.first) + existing
            // Also probe PC StudioLink HTTP status so PC Cloud DiffSinger voicebanks (e.g. Chiaki) sync automatically
            scope.launch {
                runCatching { probeRemoteStudioStatus(result.first.host, result.first.port) }
            }
        }
        return result
    }

    fun disconnectLanBridge() {
        _connectedLanServer.value = null
        _discoveredLanPlugins.value = emptyList()
    }

    suspend fun mountRemoteLanPlugin(
        trackIndex: Int,
        deviceSlot: Int,
        plugin: DiscoveredLanPlugin
    ): List<ParameterModel>? = withContext(Dispatchers.IO) {
        val rows = nativeAttachRemoteBridgePlugin(
            nativeHandle,
            trackIndex,
            deviceSlot,
            plugin.serverHost,
            plugin.serverPort,
            plugin.pluginId,
            plugin.isInstrument,
            false
        ) ?: return@withContext null
        parseNativeParamDescriptors(rows)
    }

    fun openRemoteBridgeGui(trackIndex: Int, deviceSlot: Int): Boolean =
        nativeOpenRemoteBridgeGui(nativeHandle, trackIndex, deviceSlot)

    fun getRemoteBridgeRttMs(trackIndex: Int, deviceSlot: Int): Int {
        val us = nativeGetRemoteBridgeRttUs(nativeHandle, trackIndex, deviceSlot)
        return if (us < 0) -1 else (us / 1000).coerceAtLeast(1)
    }

    fun getRemoteAapGuiTarget(trackIndex: Int, deviceSlot: Int): AapHostManager.AapGuiTarget? =
        aapHost.getGuiTarget(trackIndex, deviceSlot)

    fun launchRemoteAapActivityGui(
        launchContext: Context,
        trackIndex: Int,
        deviceSlot: Int,
        allowFallbackMainActivity: Boolean = false
    ): Boolean = aapHost.launchActivityGui(launchContext, trackIndex, deviceSlot, allowFallbackMainActivity)

    fun readRemoteAapParameters(trackIndex: Int, deviceSlot: Int): List<ParameterModel> =
        aapHost.readParametersForSlot(trackIndex, deviceSlot)

    data class AapPresetFeedback(
        val presetLoadedSeq: Long = 0L,
        val presetsUpdatedSeq: Long = 0L,
        val reportedPresetIndex: Int = -1
    )

    fun getRemoteAapParamFeedbackSeq(trackIndex: Int, deviceSlot: Int): Long {
        if (nativeHandle == 0L || isClosed) return 0L
        return nativeGetAapParamFeedbackSeq(nativeHandle, trackIndex, deviceSlot)
    }

    fun getRemoteAapPresetFeedback(trackIndex: Int, deviceSlot: Int): AapPresetFeedback {
        if (nativeHandle == 0L || isClosed) return AapPresetFeedback()
        val raw = nativeGetAapPresetFeedback(nativeHandle, trackIndex, deviceSlot)
        if (raw.size < 3) return AapPresetFeedback()
        return AapPresetFeedback(
            presetLoadedSeq = raw[0],
            presetsUpdatedSeq = raw[1],
            reportedPresetIndex = raw[2].toInt()
        )
    }

    fun clearRemoteAapReportedPresetIndex(trackIndex: Int, deviceSlot: Int) {
        if (nativeHandle == 0L || isClosed) return
        nativeClearAapReportedPresetIndex(nativeHandle, trackIndex, deviceSlot)
    }

    suspend fun detectRemoteAapActivePreset(
        trackIndex: Int,
        deviceSlot: Int,
        knownPresets: List<AapHostManager.AapPresetInfo>,
        captureState: Boolean = true
    ): Pair<AapHostManager.AapPresetInfo?, String> {
        val fb = getRemoteAapPresetFeedback(trackIndex, deviceSlot)
        if (fb.reportedPresetIndex >= 0) {
            clearRemoteAapReportedPresetIndex(trackIndex, deviceSlot)
            val byIdx = knownPresets.firstOrNull { it.index == fb.reportedPresetIndex }
                ?: knownPresets.getOrNull(fb.reportedPresetIndex)
                ?: AapHostManager.AapPresetInfo(fb.reportedPresetIndex, "Preset ${fb.reportedPresetIndex + 1}")
            val stateBytes = if (captureState) aapHost.captureState(trackIndex, deviceSlot) else null
            val stateB64 = if (stateBytes != null && stateBytes.isNotEmpty()) {
                runCatching { Base64.encodeToString(stateBytes, Base64.NO_WRAP) }.getOrDefault("")
            } else ""
            return byIdx to stateB64
        }

        if (!captureState) return null to ""
        val stateBytes = aapHost.captureState(trackIndex, deviceSlot)
        val stateB64 = if (stateBytes != null && stateBytes.isNotEmpty()) {
            runCatching { Base64.encodeToString(stateBytes, Base64.NO_WRAP) }.getOrDefault("")
        } else ""
        val inferred = AapHostManager.inferPresetFromStateBytes(stateBytes, knownPresets)
        return inferred to stateB64
    }

    fun readLiveRemoteAapParameters(
        trackIndex: Int,
        deviceSlot: Int,
        forceHostRead: Boolean = false
    ): List<ParameterModel> {
        val nativeParams = if (nativeHandle != 0L && !isClosed) {
            parseNativeParamDescriptors(nativeGetDeviceParamDescriptors(nativeHandle, trackIndex, deviceSlot))
        } else {
            emptyList()
        }
        if (nativeParams.isNotEmpty() && !forceHostRead) {
            return nativeParams
        }
        val hostParams = aapHost.readParametersForSlot(trackIndex, deviceSlot)
        if (nativeParams.isEmpty()) return hostParams
        if (hostParams.isEmpty()) return nativeParams

        val curSeq = getRemoteAapParamFeedbackSeq(trackIndex, deviceSlot)
        val presetBaselineSeq = aapPresetFeedbackBaseline[trackIndex to deviceSlot] ?: 0L
        val hasNativeFeedback = curSeq > presetBaselineSeq
        val hostById = hostParams.associateBy { it.id }
        val seenIds = HashSet<Int>(nativeParams.size + hostParams.size)
        val merged = ArrayList<ParameterModel>(nativeParams.size + hostParams.size)

        for (np in nativeParams) {
            seenIds.add(np.id)
            val hp = hostById[np.id]
            val liveHostVal = hp?.value
            val chosenVal = when {
                hasNativeFeedback -> np.value
                liveHostVal != null && liveHostVal.isFinite() -> liveHostVal.coerceIn(np.minValue, np.maxValue)
                else -> np.value
            }
            merged.add(
                np.copy(
                    name = hp?.name?.takeIf { it.isNotBlank() } ?: np.name,
                    value = chosenVal.coerceIn(np.minValue, np.maxValue)
                )
            )
        }
        for (hp in hostParams) {
            if (hp.id !in seenIds) {
                merged.add(hp)
            }
        }
        return merged
    }

    suspend fun listRemoteAapPresets(trackIndex: Int, deviceSlot: Int): List<AapHostManager.AapPresetInfo> =
        aapHost.listPresets(trackIndex, deviceSlot)

    suspend fun selectRemoteAapPreset(
        trackIndex: Int,
        deviceSlot: Int,
        presetIndex: Int
    ): Pair<String?, List<ParameterModel>> {
        if (nativeHandle == 0L || isClosed) return null to emptyList()
        nativeSetAapControlMute(nativeHandle, trackIndex, deviceSlot, true)
        return try {
            val res = aapHost.selectPreset(trackIndex, deviceSlot, presetIndex)
            for (pm in res.second) {
                nativeSyncAapCachedParam(nativeHandle, trackIndex, deviceSlot, pm.id, pm.value)
            }
            aapPresetFeedbackBaseline[trackIndex to deviceSlot] =
                getRemoteAapParamFeedbackSeq(trackIndex, deviceSlot)
            res
        } finally {
            if (nativeHandle != 0L && !isClosed) {
                nativeSetAapControlMute(nativeHandle, trackIndex, deviceSlot, false)
            }
        }
    }

    suspend fun captureRemoteAapStateBase64(trackIndex: Int, deviceSlot: Int): String {
        val bytes = aapHost.captureState(trackIndex, deviceSlot) ?: return ""
        if (bytes.isEmpty()) return ""
        return runCatching { Base64.encodeToString(bytes, Base64.NO_WRAP) }.getOrDefault("")
    }

    suspend fun reloadRemoteAapPluginKeepingParams(
        trackIndex: Int,
        deviceSlot: Int,
        device: DeviceModel
    ): Pair<List<ParameterModel>, String>? = withContext(Dispatchers.IO) {
        if (nativeHandle == 0L || isClosed) return@withContext null
        val capturedGen = engineGeneration.get()

        // 1. Mute slot to guarantee glitch-free state snapshot and teardown
        nativeSetAapControlMute(nativeHandle, trackIndex, deviceSlot, true)

        // 2. Capture live binary state (or fallback to saved Base64 state)
        val capturedStateBytes = aapHost.captureState(trackIndex, deviceSlot)?.takeIf { it.isNotEmpty() }
            ?: device.aapStateBase64.takeIf { it.isNotBlank() }?.let { b64 ->
                runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()?.takeIf { it.isNotEmpty() }
            }

        // 3. Capture latest live parameter values (falling back to model parameters)
        val savedParams = readLiveRemoteAapParameters(trackIndex, deviceSlot).ifEmpty { device.parameters }

        // 4. Detach native node BEFORE releasing host slot, then remount cleanly
        nativeRemoveDevice(nativeHandle, trackIndex, deviceSlot)
        aapHost.releaseSlot(trackIndex, deviceSlot)

        if (isClosed || capturedGen != engineGeneration.get()) return@withContext null

        val plugin = DiscoveredAapPlugin(
            pluginId = device.pluginId,
            packageName = device.packageName,
            displayName = device.displayName,
            developer = "",
            isInstrument = device.isInstrument,
            hasGui = device.hasNativeGui
        )
        val mountedParams = mountRemoteAapPlugin(trackIndex, deviceSlot, plugin) ?: return@withContext null
        if (isClosed || capturedGen != engineGeneration.get()) return@withContext null

        // 5. Mute new slot briefly while syncing host-saved preset FIRST, then binary state, then exact params
        nativeSetAapControlMute(nativeHandle, trackIndex, deviceSlot, true)
        var stateBase64 = device.aapStateBase64
        try {
            if (device.aapPresetIndex >= 0) {
                aapHost.selectPreset(trackIndex, deviceSlot, device.aapPresetIndex)
            }
            if (capturedStateBytes != null && capturedStateBytes.isNotEmpty()) {
                aapHost.restoreState(trackIndex, deviceSlot, capturedStateBytes)
                stateBase64 = runCatching { Base64.encodeToString(capturedStateBytes, Base64.NO_WRAP) }
                    .getOrDefault(device.aapStateBase64)
            }
            savedParams.forEach { p ->
                nativeSetDeviceParam(nativeHandle, trackIndex, deviceSlot, p.id, p.value)
                aapHost.notifyParameterChanged(trackIndex, deviceSlot, p.id, p.value)
            }
            aapPresetFeedbackBaseline[trackIndex to deviceSlot] =
                getRemoteAapParamFeedbackSeq(trackIndex, deviceSlot)
            nativeSetDeviceBypass(nativeHandle, trackIndex, deviceSlot, device.bypassed)
        } finally {
            if (nativeHandle != 0L && !isClosed && capturedGen == engineGeneration.get()) {
                nativeSetAapControlMute(nativeHandle, trackIndex, deviceSlot, false)
            }
        }

        // 6. Build updated parameter snapshot and Base64 state string
        val savedById = savedParams.associateBy { it.id }
        val updatedParams = if (mountedParams.isNotEmpty()) {
            mountedParams.map { mp ->
                val saved = savedById[mp.id]
                if (saved != null) mp.copy(value = saved.value.coerceIn(mp.minValue, mp.maxValue)) else mp
            }
        } else {
            readLiveRemoteAapParameters(trackIndex, deviceSlot).ifEmpty { savedParams }
        }
        if (stateBase64.isBlank()) {
            stateBase64 = captureRemoteAapStateBase64(trackIndex, deviceSlot)
        }
        updatedParams to stateBase64
    }

    fun openRemoteAapGui(trackIndex: Int, deviceSlot: Int): Boolean =
        aapHost.openPluginGui(trackIndex, deviceSlot)

    suspend fun mountRemoteAapPlugin(
        trackIndex: Int,
        deviceSlot: Int,
        plugin: DiscoveredAapPlugin
    ): List<ParameterModel>? {
        val sr = nativeGetSampleRate(nativeHandle)
        if (aapHost.getSlot(trackIndex, deviceSlot) != null) {
            nativeRemoveDevice(nativeHandle, trackIndex, deviceSlot)
        }
        aapPresetFeedbackBaseline.remove(trackIndex to deviceSlot)
        val bound = aapHost.instantiateForSlot(trackIndex, deviceSlot, plugin.pluginId, sr) ?: return null
        val rows = nativeAttachRemoteAapPlugin(
            nativeHandle,
            trackIndex,
            deviceSlot,
            bound.instance.client,
            plugin.pluginId,
            plugin.displayName,
            bound.instance.instanceId,
            plugin.isInstrument
        )
        if (rows == null) {
            aapHost.releaseSlot(trackIndex, deviceSlot)
            return null
        }
        val nativeParams = parseNativeParamDescriptors(rows)
        return if (nativeParams.isNotEmpty()) nativeParams else aapHost.readParameters(bound)
    }

    fun play() = nativePlay(nativeHandle)
    fun stop() = nativeStop(nativeHandle)
    fun seekToBeat(beat: Double) = nativeSeekBeat(nativeHandle, beat)
    fun setLoop(enabled: Boolean, startBeat: Double, endBeat: Double) =
        nativeSetLoop(nativeHandle, enabled, startBeat, endBeat)
    fun setRecordingActive(active: Boolean) = nativeSetRecordingActive(nativeHandle, active)
    fun getLiveBeatPosition(): Double =
        if (nativeHandle != 0L && !isClosed) nativeGetLiveBeatPosition(nativeHandle) else _telemetry.value.beatPosition
    fun setMetronome(enabled: Boolean) = nativeSetMetronome(nativeHandle, enabled)
    fun setBpm(bpm: Double) = nativeSetBpm(nativeHandle, bpm)
    fun setMasterVolume(gain: Float) = nativeSetMasterVolume(nativeHandle, gain)

    fun noteOn(trackIndex: Int, pitch: Int, velocity: Float = 0.85f) =
        nativeSendNote(nativeHandle, trackIndex, pitch, velocity, true)

    fun noteOff(trackIndex: Int, pitch: Int) =
        nativeSendNote(nativeHandle, trackIndex, pitch, 0f, false)

    fun sendCc(trackIndex: Int, ccNumber: Int, normValue: Float) =
        nativeSendCc(nativeHandle, trackIndex, ccNumber, normValue)

    fun sendPitchBend(trackIndex: Int, bipolarValue: Float) =
        nativeSendPitchBend(nativeHandle, trackIndex, bipolarValue)

    fun sendPolyAftertouch(trackIndex: Int, pitch: Int, pressure01: Float) =
        nativeSendPolyAftertouch(nativeHandle, trackIndex, pitch, pressure01)

    fun sendChannelPressure(trackIndex: Int, pressure01: Float) =
        nativeSendChannelPressure(nativeHandle, trackIndex, pressure01)

    fun setTrackMixer(
        trackIndex: Int,
        volume: Float,
        pan: Float,
        muted: Boolean,
        solo: Boolean,
        sendA: Float,
        sendB: Float
    ) = nativeSetTrackMixer(nativeHandle, trackIndex, volume, pan, muted, solo, sendA, sendB)

    fun setDeviceParameter(trackIndex: Int, deviceSlot: Int, paramId: Int, value: Float) {
        nativeSetDeviceParam(nativeHandle, trackIndex, deviceSlot, paramId, value)
        if (aapHost.getSlot(trackIndex, deviceSlot) != null) {
            aapHost.notifyParameterChanged(trackIndex, deviceSlot, paramId, value)
        }
    }

    fun getWavetablePreview(tableIndex: Int, morph: Float): FloatArray =
        nativeGetWavetablePreview(tableIndex, morph)

    override fun close() {
        isClosed = true
        engineGeneration.incrementAndGet()
        cancelPendingAudioReloadJobs()
        latestTrackClips.clear()
        onnxIdleReleaseJob?.cancel()
        cancelAllVocalRenderJobs()
        telemetryJob?.cancel()
        scope.cancel()
        vocalManager.closeOnnxSessions()
        if (nativeHandle != 0L) {
            nativeStopAudio(nativeHandle)
            nativeDestroy(nativeHandle)
            nativeHandle = 0L
        }
        aapHost.close()
    }

    // JNI bindings
    private external fun nativeSetMixGraph(handle: Long, words: IntArray): Boolean
    private external fun nativeCreate(): Long
    private external fun nativeDestroy(handle: Long)
    private external fun nativeStartAudio(handle: Long): Boolean
    private external fun nativeRestartAudio(handle: Long): Boolean
    private external fun nativeStopAudio(handle: Long)
    private external fun nativeSetBufferMultiplier(handle: Long, multiplier: Int)
    private external fun nativeSetOutputDeviceId(handle: Long, deviceId: Int): Boolean
    private external fun nativeGetAudioStats(handle: Long): IntArray
    private external fun nativeGetSampleRate(handle: Long): Int
    private external fun nativeAddTrack(handle: Long, name: String, colorArgb: Int): Int
    private external fun nativeRemoveTrack(handle: Long, trackIndex: Int)
    private external fun nativeClearTracks(handle: Long)
    private external fun nativeAttachBuiltinWavetable(handle: Long, trackIndex: Int, deviceSlot: Int, preset: Int)
    private external fun nativeAttachBuiltinInstrument(handle: Long, trackIndex: Int, deviceSlot: Int, instType: Int)
    private external fun nativeLoadSoundFontBank(sf2Path: String): Boolean
    private external fun nativeLoadSoundFontBankAt(slot: Int, sf2Path: String): Boolean
    private external fun nativeIsSoundFontBankLoadedAt(slot: Int): Boolean
    private external fun nativeUnloadSoundFontBankAt(slot: Int): Boolean
    private external fun nativeUnloadSoundFontBankIfUnused(): Boolean
    private external fun nativeIsSoundFontBankLoaded(): Boolean
    private external fun nativePurgeAllocator()
    private external fun nativeAttachBuiltinFx(handle: Long, trackIndex: Int, deviceSlot: Int, fxType: Int)
    private external fun nativeRemoveDevice(handle: Long, trackIndex: Int, deviceSlot: Int)
    private external fun nativeAttachRemoteAapPlugin(
        handle: Long, trackIndex: Int, deviceSlot: Int,
        clientPtr: Long, pluginId: String, displayName: String,
        instanceId: Int, isInstrument: Boolean
    ): Array<String>?
    private external fun nativeScanClapFile(filePath: String): Array<String>
    private external fun nativeAttachClapPlugin(
        handle: Long, trackIndex: Int, deviceSlot: Int,
        filePath: String, pluginId: String
    ): Array<String>?
    private external fun nativeAttachRemoteBridgePlugin(
        handle: Long, trackIndex: Int, deviceSlot: Int,
        host: String, port: Int, remotePluginId: String,
        isInstrument: Boolean, offlineSync: Boolean
    ): Array<String>?
    private external fun nativeOpenRemoteBridgeGui(handle: Long, trackIndex: Int, deviceSlot: Int): Boolean
    private external fun nativeGetRemoteBridgeRttUs(handle: Long, trackIndex: Int, deviceSlot: Int): Int
    private external fun nativeAttachOpenUtauVocal(handle: Long, trackIndex: Int, deviceSlot: Int, voiceProfile: Int): Boolean
    private external fun nativeSetVocalNoteCues(
        handle: Long, trackIndex: Int, deviceSlot: Int,
        startBeats: DoubleArray, endBeats: DoubleArray, pitches: IntArray,
        vowelStartIds: IntArray, vowelEndIds: IntArray,
        consonantKinds: IntArray, consonantFreqs: FloatArray
    )
    private external fun nativeSetVocalAutomation(
        handle: Long, trackIndex: Int, deviceSlot: Int,
        laneCounts: IntArray, songBeats: DoubleArray, values: FloatArray
    )
    private external fun nativeSetVocalRenderedPhrase(
        handle: Long, trackIndex: Int, deviceSlot: Int,
        startBeat: Double, bpm: Double, sampleRate: Int,
        left: FloatArray?, right: FloatArray?
    )
    private external fun nativeSetVocalRenderedSegments(
        handle: Long, trackIndex: Int, deviceSlot: Int,
        externalMode: Boolean,
        startBeats: DoubleArray, bpms: DoubleArray, sampleRates: IntArray,
        leftArrays: Array<FloatArray>, rightArrays: Array<FloatArray>
    )
    private external fun nativeSetVocalClipGains(
        handle: Long, trackIndex: Int, deviceSlot: Int,
        startBeats: DoubleArray, endBeats: DoubleArray, gains: FloatArray,
        fadeInBeats: DoubleArray, fadeOutBeats: DoubleArray,
        fadeInCurves: FloatArray, fadeOutCurves: FloatArray
    )
    private external fun nativeSetArrangementClips(
        handle: Long, trackIndex: Int,
        clipStarts: DoubleArray, clipLengths: DoubleArray,
        clipLoopLengths: DoubleArray, clipLooping: BooleanArray, clipNoteCounts: IntArray,
        notePitches: IntArray, noteStarts: DoubleArray,
        noteDurations: DoubleArray, noteVelocities: FloatArray
    )
    private external fun nativeAudioPoolBegin(sampleRate: Int, reserveFrames: Int): Long
    private external fun nativeAudioPoolAppend(sessionId: Long, leftChunk: ShortArray, rightChunk: ShortArray, count: Int)
    private external fun nativeAudioPoolFinish(sessionId: Long, path: String, sampleRate: Int): Long
    private external fun nativeAudioPoolAbort(sessionId: Long)
    private external fun nativeAudioPoolRename(oldPath: String, newPath: String)
    private external fun nativeAudioPoolRemove(path: String)
    private external fun nativeAudioPoolHas(path: String): Boolean
    private external fun nativeSetTrackAudioClipsByPath(
        handle: Long, trackIndex: Int,
        clipPaths: Array<String>, clipStarts: DoubleArray, clipLengths: DoubleArray,
        clipOffsetsSec: DoubleArray, clipGains: FloatArray,
        fadeInBeats: DoubleArray, fadeOutBeats: DoubleArray,
        fadeInCurves: FloatArray, fadeOutCurves: FloatArray,
        flexEnabled: BooleanArray, flexMode: IntArray,
        flexOriginalBpm: DoubleArray, flexPitchSemitones: FloatArray,
        flexMarkerCounts: IntArray, flexMarkerSrcSecs: DoubleArray, flexMarkerDstBeats: DoubleArray
    )
    private external fun nativeUpdateAudioClipMeta(
        handle: Long, trackIndex: Int,
        clipStarts: DoubleArray, clipLengths: DoubleArray,
        clipOffsetsSec: DoubleArray, clipGains: FloatArray,
        fadeInBeats: DoubleArray, fadeOutBeats: DoubleArray,
        fadeInCurves: FloatArray, fadeOutCurves: FloatArray,
        flexEnabled: BooleanArray, flexMode: IntArray,
        flexOriginalBpm: DoubleArray, flexPitchSemitones: FloatArray,
        flexMarkerCounts: IntArray, flexMarkerSrcSecs: DoubleArray, flexMarkerDstBeats: DoubleArray
    ): Boolean
    private external fun nativeEstimateAudioBpm(path: String, offsetSec: Double, durationSec: Double): Double
    private external fun nativeAnalyzeAudioToMidi(path: String, offsetSec: Double, durationSec: Double, bpm: Double): DoubleArray
    private external fun nativeAnalyzeAudioToVocal(path: String, offsetSec: Double, durationSec: Double, bpm: Double): DoubleArray
    private external fun nativeReadMonoFloatSegment(
        path: String, offsetSec: Double, durationSec: Double, targetSampleRate: Int
    ): FloatArray
    private external fun nativeReadStereoFloatSegment(
        path: String, offsetSec: Double, durationSec: Double, targetSampleRate: Int
    ): FloatArray
    private external fun nativeComputeStft(
        samples: FloatArray, nFft: Int, hop: Int, windowType: Int, center: Boolean
    ): FloatArray
    private external fun nativeComputeIstft(
        specInterleaved: FloatArray, numFrames: Int, nFft: Int, hop: Int,
        windowType: Int, center: Boolean, targetLen: Int
    ): FloatArray
    private external fun nativeSegmentVocalFromExternalF0(
        path: String, offsetSec: Double, durationSec: Double, bpm: Double,
        f0MidiArr: DoubleArray, confArr: FloatArray, frameDurSec: Double, extractExpression: Boolean
    ): DoubleArray
    private external fun nativeSetTrackPitchEnvelope(
        handle: Long, trackIndex: Int,
        songBeats: DoubleArray, bipolarBends: FloatArray
    )
    private external fun nativeSetTrackAutomation(
        handle: Long, trackIndex: Int,
        laneCounts: IntArray, songBeats: DoubleArray, values: FloatArray
    )
    private external fun nativeSetMetronomeSound(handle: Long, soundType: Int)
    private external fun nativeBounceOfflineWav(
        handle: Long, outputPath: String, bpm: Double, durationBeats: Double, sampleRate: Int
    ): Boolean
    private external fun nativeBounceOfflineWavEx(
        handle: Long, outputPath: String, bpm: Double, durationBeats: Double, sampleRate: Int, bitDepth: Int
    ): Boolean
    private external fun nativePlay(handle: Long)
    private external fun nativeStop(handle: Long)
    private external fun nativeResetTransport(handle: Long)
    private external fun nativeSeekBeat(handle: Long, beat: Double)
    private external fun nativeSetLoop(handle: Long, enabled: Boolean, startBeat: Double, endBeat: Double)
    private external fun nativeSetRecordingActive(handle: Long, active: Boolean)
    private external fun nativeGetLiveBeatPosition(handle: Long): Double
    private external fun nativeSetMetronome(handle: Long, enabled: Boolean)
    private external fun nativeSetBpm(handle: Long, bpm: Double)
    private external fun nativeSetMasterVolume(handle: Long, gain: Float)
    private external fun nativeSendNote(handle: Long, trackIndex: Int, pitch: Int, velocity: Float, isNoteOn: Boolean)
    private external fun nativeSendCc(handle: Long, trackIndex: Int, ccNumber: Int, normValue: Float)
    private external fun nativeSendPitchBend(handle: Long, trackIndex: Int, bipolarValue: Float)
    private external fun nativeSendPolyAftertouch(handle: Long, trackIndex: Int, pitch: Int, pressure: Float)
    private external fun nativeSendChannelPressure(handle: Long, trackIndex: Int, pressure: Float)
    private external fun nativeSetTrackMixer(
        handle: Long, trackIndex: Int,
        volume: Float, pan: Float, muted: Boolean, solo: Boolean, sendA: Float, sendB: Float
    )
    private external fun nativeSetDeviceParam(handle: Long, trackIndex: Int, deviceSlot: Int, paramId: Int, value: Float)
    private external fun nativeSetDeviceBypass(handle: Long, trackIndex: Int, deviceSlot: Int, bypassed: Boolean)
    private external fun nativeGetDevicePluginId(handle: Long, trackIndex: Int, deviceSlot: Int): String?
    private external fun nativeGetDeviceParamDescriptors(handle: Long, trackIndex: Int, deviceSlot: Int): Array<String>?
    private external fun nativeGetAapParamFeedbackSeq(handle: Long, trackIndex: Int, deviceSlot: Int): Long
    private external fun nativeGetAapPresetFeedback(handle: Long, trackIndex: Int, deviceSlot: Int): LongArray
    private external fun nativeClearAapReportedPresetIndex(handle: Long, trackIndex: Int, deviceSlot: Int)
    private external fun nativeSetAapControlMute(handle: Long, trackIndex: Int, deviceSlot: Int, muted: Boolean)
    private external fun nativeSyncAapCachedParam(handle: Long, trackIndex: Int, deviceSlot: Int, paramId: Int, value: Float)
    private external fun nativePollTelemetry(handle: Long): FloatArray
    private external fun nativeGetWavetablePreview(tableIndex: Int, morph: Float): FloatArray
}
