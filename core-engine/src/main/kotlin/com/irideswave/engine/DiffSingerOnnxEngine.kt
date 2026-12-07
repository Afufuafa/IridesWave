package com.irideswave.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.os.Process
import android.util.Log
import com.irideswave.model.ClipArrangementOps
import com.irideswave.model.DiffSingerConfig
import com.irideswave.model.DiffSingerDict
import com.irideswave.model.DiffSingerG2p
import com.irideswave.model.DiffSingerVocoderConfig
import com.irideswave.model.DiffSingerYamlParser
import com.irideswave.model.EnvelopeParamType
import com.irideswave.model.InstalledDiffSingerVocoder
import com.irideswave.model.MidiClipModel
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

data class VocalExpressionParams(
    val breath: Float = 0.20f,
    val gender: Float = 0.0f,       // -1..+1
    val tension: Float = 0.45f,
    val vibratoDepth: Float = 0.30f,
    val vibratoRateHz: Float = 5.4f,
    val gain: Float = 1.10f,
    val diffSingerSteps: Int = 10
)

sealed class DiffSingerRenderOutcome {
    data class Success(val result: RenderedVocalPhraseResult) : DiffSingerRenderOutcome()
    data class MissingVocoder(val requiredVocoder: String, val bankName: String) : DiffSingerRenderOutcome()
    object Cancelled : DiffSingerRenderOutcome()
    data class Failed(val reason: String) : DiffSingerRenderOutcome()
}

/**
 * Full Spec-Accurate OpenUtau DiffSinger Multi-Stage ONNX Runtime Mobile Inference Engine.
 *
 * Implements the official OpenUtau DiffSinger ONNX specification
 * (https://github.com/stakira/OpenUtau, MIT License; https://github.com/openvpi/DiffSinger, Apache-2.0):
 *  - Stage 1: Linguistic Encoder (`linguistic.onnx`)
 *  - Stage 2: Neural Pitch Predictor (`pitch.onnx`, blended cleanly with user Piano Roll Pitch Bend & Vibrato)
 *  - Stage 3: Neural Variance Predictor (`variance.onnx` -> energy, breathiness, voicing, tension)
 *  - Stage 4: Diffusion Acoustic Model (`acoustic.onnx` -> 128-bin Mel Spectrogram, continuous & discrete acceleration)
 *  - Stage 5: Neural Vocoder (`nsf_hifigan` / `pc_nsf_hifigan` `.oudep` / `.onnx` -> 44.1 kHz studio singing audio)
 *
 * All 6 Piano Roll vocal expression curves (`VOCAL_DYNAMICS`, `VOCAL_BREATH`, `VOCAL_GENDER`,
 * `VOCAL_TENSION`, `VOCAL_VIBRATO`, `VOCAL_VIB_RATE`) + `PITCH_BEND` directly condition the ONNX models!
 */
class DiffSingerOnnxEngine {

    companion object {
        private const val TAG = "DiffSingerOnnx"
        private const val HEAD_FRAMES = 8
        private const val TAIL_FRAMES = 8
    }

    private data class CachedSession(val path: String, val lastModified: Long, val session: OrtSession)
    private data class CachedBankMeta(
        val rootPath: String,
        val acousticDir: File,
        val dsCfg: DiffSingerConfig,
        val acousticFile: File,
        val phonemeTokens: Map<String, Int>,
        val langIds: Map<String, Int>,
        val dict: DiffSingerDict,
        val dictsByLang: Map<String, DiffSingerDict>
    )

    /**
     * Global serialization lock guarding ALL OrtSession creation, Run(), and Close().
     * Prevents concurrent ORT runs or Android onTrimMemory() from closing an active OrtSession
     * during playback+rendering (eliminates native SIGSEGV and memory-arena OOM spikes!).
     */
    private val inferenceLock = ReentrantLock(true)
    private var activeBankDirPath: String = ""
    private var cachedAcoustic: CachedSession? = null
    private var cachedVocoder: CachedSession? = null
    private var cachedBankMeta: CachedBankMeta? = null

    fun closeAllSessions() {
        inferenceLock.withLock {
            closeAllSessionsLocked()
        }
    }

    /**
     * Safe for Android `onTrimMemory()` while playback/rendering may be active:
     * only releases ONNX sessions if no inference is currently running!
     */
    fun closeAllSessionsIfIdle(): Boolean {
        if (!inferenceLock.tryLock()) return false
        return try {
            closeAllSessionsLocked()
            true
        } finally {
            inferenceLock.unlock()
        }
    }

    private fun closeAllSessionsLocked() {
        cachedAcoustic?.let { runCatching { it.session.close() } }
        cachedAcoustic = null
        activeBankDirPath = ""
        cachedVocoder?.let { runCatching { it.session.close() } }
        cachedVocoder = null
        cachedBankMeta = null
    }

    private fun createSafeSessionOptions(): OrtSession.SessionOptions = OrtSession.SessionOptions().apply {
        // BASIC_OPT prevents ORT aggressive Loop/Subgraph graph-fusion crashes on DiffSinger diffusion models.
        // Disable CPU arena & memory-pattern retention so ORT returns intermediate diffusion/vocoder
        // tensor buffers immediately after each run() instead of hoarding hundreds of MBs of native PSS!
        // 2 intra-op threads keeps Oboe real-time audio & UI smooth during concurrent playback + rendering!
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
        setCPUArenaAllocator(false)
        setMemoryPatternOptimization(false)
        setIntraOpNumThreads(2)
        setInterOpNumThreads(1)
    }

    private fun createTransientSession(env: OrtEnvironment, file: File): OrtSession {
        return createSafeSessionOptions().use { opts ->
            env.createSession(file.absolutePath, opts)
        }
    }

    private fun getOrCreateSessionLocked(env: OrtEnvironment, file: File, isVocoder: Boolean, bankRootPath: String): OrtSession {
        val path = file.absolutePath
        val mod = file.lastModified()
        if (isVocoder) {
            val cur = cachedVocoder
            if (cur != null && cur.path == path && cur.lastModified == mod) return cur.session
            cur?.let { runCatching { it.session.close() } }
            val s = createSafeSessionOptions().use { opts -> env.createSession(path, opts) }
            cachedVocoder = CachedSession(path, mod, s)
            return s
        }
        if (activeBankDirPath != bankRootPath) {
            cachedAcoustic?.let { runCatching { it.session.close() } }
            cachedAcoustic = null
            activeBankDirPath = bankRootPath
        }
        val existing = cachedAcoustic
        if (existing != null && existing.path == path && existing.lastModified == mod) return existing.session
        existing?.let { runCatching { it.session.close() } }
        val s = createSafeSessionOptions().use { opts -> env.createSession(path, opts) }
        cachedAcoustic = CachedSession(path, mod, s)
        return s
    }

    /**
     * Scans `_shared_vocoders/` for all installed OpenUtau `.oudep` / `.zip` / `.onnx` neural vocoders.
     */
    fun listInstalledVocoders(sharedVocodersDir: File): List<InstalledDiffSingerVocoder> {
        if (!sharedVocodersDir.exists()) return emptyList()
        val out = mutableListOf<InstalledDiffSingerVocoder>()

        // 1. Subdirectories with vocoder.yaml (standard OpenUtau .oudep layout)
        sharedVocodersDir.listFiles()?.sortedBy { it.name.lowercase() }?.forEach { entry ->
            if (entry.isDirectory) {
                val yamlFile = findFileRecursive(entry, "vocoder.yaml", maxDepth = 3)
                if (yamlFile != null) {
                    val vDir = yamlFile.parentFile ?: entry
                    val cfg = DiffSingerYamlParser.parseVocoderConfig(runCatching { yamlFile.readText(Charsets.UTF_8) }.getOrDefault(""))
                    val onnx = File(vDir, cfg.model).takeIf { it.isFile }
                        ?: vDir.listFiles()?.firstOrNull { it.isFile && it.extension.equals("onnx", true) }
                    if (onnx != null) {
                        out.add(
                            InstalledDiffSingerVocoder(
                                id = entry.name,
                                name = cfg.name.ifBlank { entry.name },
                                dirPath = vDir.absolutePath,
                                onnxPath = onnx.absolutePath,
                                config = cfg,
                                fileSizeMb = onnx.length() / (1024f * 1024f)
                            )
                        )
                    }
                } else {
                    val onnx = entry.walkTopDown().maxDepth(3).firstOrNull { it.isFile && it.extension.equals("onnx", true) }
                    if (onnx != null) {
                        out.add(
                            InstalledDiffSingerVocoder(
                                id = entry.name,
                                name = entry.name,
                                dirPath = onnx.parentFile?.absolutePath ?: entry.absolutePath,
                                onnxPath = onnx.absolutePath,
                                config = DiffSingerVocoderConfig(name = entry.name, model = onnx.name),
                                fileSizeMb = onnx.length() / (1024f * 1024f)
                            )
                        )
                    }
                }
            } else if (entry.isFile && entry.extension.equals("onnx", true)) {
                out.add(
                    InstalledDiffSingerVocoder(
                        id = entry.nameWithoutExtension,
                        name = entry.nameWithoutExtension,
                        dirPath = sharedVocodersDir.absolutePath,
                        onnxPath = entry.absolutePath,
                        config = DiffSingerVocoderConfig(name = entry.nameWithoutExtension, model = entry.name),
                        fileSizeMb = entry.length() / (1024f * 1024f)
                    )
                )
            }
        }
        return out
    }

    fun renderTrackPhrase(
        rootDir: File,
        bankName: String,
        sharedVocodersDir: File,
        clips: List<MidiClipModel>,
        bpm: Double,
        targetSampleRate: Int,
        params: VocalExpressionParams,
        isCancelled: () -> Boolean = { false },
        onStageProgress: (String) -> Unit = {},
        onStageProgressFraction: (String, Float) -> Unit = { _, _ -> }
    ): DiffSingerRenderOutcome {
        if (isCancelled()) return DiffSingerRenderOutcome.Cancelled
        val activeClips = clips.filterNot { it.muted || it.isAudioClip }
        val absNotes = activeClips.flatMap { clip ->
            ClipArrangementOps.unrollClipNotes(clip).map { n ->
                AbsNote(
                    startBeat = clip.startBeat + n.startBeat,
                    durationBeats = n.durationBeats.coerceAtLeast(0.0625),
                    pitch = n.pitch,
                    velocity = n.velocity,
                    lyric = n.lyric.ifBlank { "a" }
                )
            }
        }.sortedBy { it.startBeat }
        if (absNotes.isEmpty()) return DiffSingerRenderOutcome.Failed("No notes")

        val prevPriority = runCatching { Process.getThreadPriority(Process.myTid()) }.getOrNull()
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
        try {
            return inferenceLock.withLock {
                if (isCancelled()) return@withLock DiffSingerRenderOutcome.Cancelled
                renderTrackPhraseLocked(
                    rootDir = rootDir,
                    bankName = bankName,
                    sharedVocodersDir = sharedVocodersDir,
                    activeClips = activeClips,
                    absNotes = absNotes,
                    bpm = bpm,
                    targetSampleRate = targetSampleRate,
                    params = params,
                    isCancelled = isCancelled,
                    onStageProgress = onStageProgress,
                    onStageProgressFraction = onStageProgressFraction
                )
            }
        } finally {
            if (prevPriority != null) {
                runCatching { Process.setThreadPriority(prevPriority) }
            }
        }
    }

    private fun getOrLoadBankMetaLocked(rootDir: File): CachedBankMeta? {
        val rootPath = rootDir.absolutePath
        cachedBankMeta?.takeIf { it.rootPath == rootPath && it.acousticFile.isFile }?.let { return it }

        val acousticConfigFile = findAcousticDsConfig(rootDir)
        val acousticDir = acousticConfigFile?.parentFile ?: rootDir
        val dsCfg = acousticConfigFile?.let {
            DiffSingerYamlParser.parseDsConfig(runCatching { it.readText(Charsets.UTF_8) }.getOrDefault(""))
        } ?: DiffSingerConfig()

        val acousticFile = File(acousticDir, dsCfg.acoustic).takeIf { it.isFile }
            ?: findFileRecursive(rootDir, "acoustic.onnx", maxDepth = 4)
            ?: rootDir.walkTopDown().maxDepth(4).firstOrNull {
                it.isFile && it.extension.equals("onnx", true) &&
                    !it.name.contains("vocoder", true) && !it.name.contains("hifigan", true) &&
                    !it.name.contains("nsf", true) && !it.name.contains("dur", true) &&
                    !it.name.contains("pitch", true) && !it.name.contains("variance", true) &&
                    !it.name.contains("linguistic", true)
            }
            ?: return null

        val phonemesFile = File(acousticDir, dsCfg.phonemes).takeIf { it.isFile }
            ?: findFileRecursive(rootDir, "phonemes.txt", maxDepth = 3)
            ?: findFileRecursive(rootDir, "phonemes.json", maxDepth = 3)
        val phonemeTokens = phonemesFile?.let {
            DiffSingerYamlParser.parsePhonemesTxt(runCatching { it.readText(Charsets.UTF_8) }.getOrDefault(""))
        }?.takeIf { it.isNotEmpty() } ?: mapOf("SP" to 0, "AP" to 1, "a" to 2, "e" to 3, "i" to 4, "o" to 5, "u" to 6)

        val langIds = if (dsCfg.useLangId && dsCfg.languages.isNotBlank()) {
            val lf = File(acousticDir, dsCfg.languages).takeIf { it.isFile }
                ?: findFileRecursive(rootDir, "languages.json", maxDepth = 3)
            lf?.let { DiffSingerYamlParser.parseLanguagesJson(runCatching { it.readText(Charsets.UTF_8) }.getOrDefault("")) }
                ?: emptyMap()
        } else emptyMap()

        val (dict, dictsByLang) = loadLanguageDicts(rootDir, acousticDir)
        val meta = CachedBankMeta(
            rootPath = rootPath,
            acousticDir = acousticDir,
            dsCfg = dsCfg,
            acousticFile = acousticFile,
            phonemeTokens = phonemeTokens,
            langIds = langIds,
            dict = dict,
            dictsByLang = dictsByLang
        )
        cachedBankMeta = meta
        return meta
    }

    private fun renderTrackPhraseLocked(
        rootDir: File,
        bankName: String,
        sharedVocodersDir: File,
        activeClips: List<MidiClipModel>,
        absNotes: List<AbsNote>,
        bpm: Double,
        targetSampleRate: Int,
        params: VocalExpressionParams,
        isCancelled: () -> Boolean,
        onStageProgress: (String) -> Unit,
        onStageProgressFraction: (String, Float) -> Unit
    ): DiffSingerRenderOutcome {
        fun reportStage(label: String, frac: Float) {
            onStageProgress(label)
            onStageProgressFraction(label, frac)
        }

        if (isCancelled()) return DiffSingerRenderOutcome.Cancelled

        // 1. Load cached bank metadata (`dsconfig.yaml`, `phonemes.txt`, `languages.json`, `dsdict*.yaml`)
        val meta = getOrLoadBankMetaLocked(rootDir)
            ?: return DiffSingerRenderOutcome.Failed("acoustic.onnx not found in ${rootDir.name}")
        val acousticDir = meta.acousticDir
        val dsCfg = meta.dsCfg
        val acousticFile = meta.acousticFile
        val phonemeTokens = meta.phonemeTokens
        val langIds = meta.langIds
        val dict = meta.dict
        val dictsByLang = meta.dictsByLang

        // 2. Resolve matching Neural Vocoder (.oudep / vocoder.yaml / .onnx)
        val resolvedVocoder = resolveVocoder(rootDir, sharedVocodersDir, dsCfg)
            ?: return DiffSingerRenderOutcome.MissingVocoder(
                requiredVocoder = dsCfg.vocoder.ifBlank { "nsf_hifigan_44.1k_hop512_128bin_2024.02" },
                bankName = bankName
            )
        if (isCancelled()) return DiffSingerRenderOutcome.Cancelled
        reportStage("音素与时序解析…", 0.06f)

        // 4. Build phoneme timeline with head/tail SP padding and OpenUtau cumulative frame durations
        val safeBpm = bpm.coerceIn(40.0, 240.0)
        val msPerBeat = 60_000.0 / safeBpm
        val frameMs = dsCfg.frameMs
        val firstBeat = absNotes.first().startBeat

        val firstPitch = absNotes.first().pitch
        val segments = mutableListOf<PhonemeSegment>()
        segments.add(PhonemeSegment("SP", HEAD_FRAMES * frameMs, -1, firstPitch))

        // Build per-note phoneme breakdown with explicit phoneme-to-note grouping for exact frame alignment
        val noteTimelineEntries = mutableListOf<NoteEntry>()
        val notePhonemeCounts = mutableListOf<Int>()
        noteTimelineEntries.add(NoteEntry(HEAD_FRAMES * frameMs, firstPitch.toFloat(), isRest = true))
        notePhonemeCounts.add(1)

        // Monophonic vocal sanitization: ensure overlapping notes never push subsequent notes
        // off the timeline or past clip bounds (fixing adjacent notes failing to render!).
        val cleanAbsNotes = ArrayList<AbsNote>(absNotes.size)
        val sortedForMono = absNotes.sortedWith(compareBy<AbsNote> { it.startBeat }.thenByDescending { it.pitch })
        for (i in sortedForMono.indices) {
            val cur = sortedForMono[i]
            val next = sortedForMono.getOrNull(i + 1)
            if (next != null && abs(next.startBeat - cur.startBeat) < 1e-4) {
                continue
            }
            val effectiveEnd = if (next != null && next.startBeat < cur.startBeat + cur.durationBeats) {
                max(cur.startBeat + 0.0625, next.startBeat)
            } else {
                cur.startBeat + cur.durationBeats
            }
            cleanAbsNotes.add(cur.copy(durationBeats = (effectiveEnd - cur.startBeat).coerceAtLeast(0.0625)))
        }
        if (cleanAbsNotes.isEmpty()) return DiffSingerRenderOutcome.Failed("No notes")

        var cursorBeat = firstBeat
        var lastVowelPhoneme = phonemeTokens.keys.firstOrNull { DiffSingerG2p.isVowel(it, dict.vowels) && it != "SP" && it != "AP" }
            ?: phonemeTokens.keys.firstOrNull { it != "SP" && it != "AP" }
            ?: "SP"
        for ((noteIdx, n) in cleanAbsNotes.withIndex()) {
            val gapBeats = n.startBeat - cursorBeat
            val gapMs = gapBeats * msPerBeat
            if (gapBeats > 0.005 && gapMs >= frameMs * 1.5) {
                segments.add(PhonemeSegment("SP", gapMs, -1, n.pitch))
                noteTimelineEntries.add(NoteEntry(gapMs, n.pitch.toFloat(), isRest = true))
                notePhonemeCounts.add(1)
            } else if (gapBeats > 0.0 && segments.isNotEmpty()) {
                // Absorb sub-frame micro-gap into preceding segment so cumulative phrase timing never drifts!
                val prevSeg = segments[segments.lastIndex]
                segments[segments.lastIndex] = prevSeg.copy(durationMs = prevSeg.durationMs + gapMs)
                val prevNote = noteTimelineEntries[noteTimelineEntries.lastIndex]
                noteTimelineEntries[noteTimelineEntries.lastIndex] = prevNote.copy(durationMs = prevNote.durationMs + gapMs)
            }
            val noteMs = (n.durationBeats * msPerBeat).coerceAtLeast(frameMs * 2.0)
            noteTimelineEntries.add(NoteEntry(noteMs, n.pitch.toFloat(), isRest = false))

            val rawLyric = n.lyric.trim()
            val isSlurCont = rawLyric.isEmpty() || rawLyric == "-" || rawLyric == "+" || rawLyric == "ー"
            val phones = if (isSlurCont) {
                listOf(lastVowelPhoneme)
            } else {
                DiffSingerG2p.lyricToDiffSingerPhonemes(
                    lyric = rawLyric,
                    phonemeTokens = phonemeTokens,
                    dict = dict,
                    dictsByLang = dictsByLang
                ).ifEmpty { listOf(lastVowelPhoneme) }
            }

            val vowelIdx = phones.indexOfFirst { DiffSingerG2p.isVowel(it, dict.vowels) }
                .let { if (it < 0) phones.lastIndex else it }
            lastVowelPhoneme = phones[vowelIdx]

            if (phones.size == 1) {
                segments.add(PhonemeSegment(phones[0], noteMs, noteIdx, n.pitch))
                notePhonemeCounts.add(1)
            } else {
                // Split initial consonant(s) (~60-95ms each, capped to 38% of note) vs sustained vowel nucleus
                val nonVowelCount = (phones.size - 1).coerceAtLeast(1)
                val consMs = min(82.0, (noteMs * 0.36) / nonVowelCount).coerceAtLeast(frameMs)
                val vowelMs = (noteMs - consMs * nonVowelCount).coerceAtLeast(frameMs * 2.0)
                phones.forEachIndexed { pi, ph ->
                    segments.add(PhonemeSegment(ph, if (pi == vowelIdx) vowelMs else consMs, noteIdx, n.pitch))
                }
                notePhonemeCounts.add(phones.size)
            }
            cursorBeat = n.startBeat + n.durationBeats
        }
        segments.add(PhonemeSegment("SP", TAIL_FRAMES * frameMs, -1, cleanAbsNotes.last().pitch))
        noteTimelineEntries.add(NoteEntry(TAIL_FRAMES * frameMs, cleanAbsNotes.last().pitch.toFloat(), isRest = true))
        notePhonemeCounts.add(1)

        val spId = (phonemeTokens["SP"] ?: 0).toLong()
        val tokenIds = LongArray(segments.size) { i ->
            (phonemeTokens[segments[i].phoneme] ?: spId.toInt()).toLong()
        }
        val phDurations = DiffSingerG2p.durationsMsToFrames(segments.map { it.durationMs }, frameMs)
        val phDurLong = LongArray(phDurations.size) { phDurations[it].toLong() }
        val totalFrames = phDurations.sum().coerceAtLeast(HEAD_FRAMES + TAIL_FRAMES + 4)

        // Build per-phoneme language IDs for multilingual models (e.g. Chiaki: "zh/j" -> langIds["zh"])
        val langIdByPhone = LongArray(segments.size) { i ->
            val ph = segments[i].phoneme
            val prefix = if ('/' in ph) ph.substringBefore('/') else ""
            (langIds[prefix] ?: 0).toLong()
        }

        // 5. Build frame-by-frame base MIDI pitch + user Piano Roll expression curves
        val headOffsetBeats = (HEAD_FRAMES * frameMs) / msPerBeat
        val phraseStartBeatPadded = firstBeat - headOffsetBeats

        val envPitchBend = collectUnrolledEnvelope(activeClips, EnvelopeParamType.PITCH_BEND)
        val envDynamics = collectUnrolledEnvelope(activeClips, EnvelopeParamType.VOCAL_DYNAMICS)
        val envBreath = collectUnrolledEnvelope(activeClips, EnvelopeParamType.VOCAL_BREATH)
        val envGender = collectUnrolledEnvelope(activeClips, EnvelopeParamType.VOCAL_GENDER)
        val envTension = collectUnrolledEnvelope(activeClips, EnvelopeParamType.VOCAL_TENSION)
        val envVibrato = collectUnrolledEnvelope(activeClips, EnvelopeParamType.VOCAL_VIBRATO)
        val envVibRate = collectUnrolledEnvelope(activeClips, EnvelopeParamType.VOCAL_VIB_RATE)

        val baseMidiCurve = FloatArray(totalFrames)
        var frameCursor = 0
        for (i in segments.indices) {
            val len = phDurations[i]
            val p = segments[i].midiPitch.toFloat()
            for (k in 0 until len) {
                if (frameCursor + k < totalFrames) baseMidiCurve[frameCursor + k] = p
            }
            frameCursor += len
        }
        // Smooth 3-frame portamento on base MIDI pitch so note jumps sound vocal & natural
        val smoothedMidi = baseMidiCurve.copyOf()
        for (t in 2 until totalFrames - 2) {
            smoothedMidi[t] = (baseMidiCurve[t - 2] + baseMidiCurve[t - 1] * 2f + baseMidiCurve[t] * 4f +
                baseMidiCurve[t + 1] * 2f + baseMidiCurve[t + 2]) / 10f
        }

        val env = OrtEnvironment.getEnvironment()
        val steps = params.diffSingerSteps.coerceIn(4, 50)

        return try {
            if (isCancelled()) return DiffSingerRenderOutcome.Cancelled
            // Derive exact frame-locked note_dur from phDurations so note boundaries never drift from phoneme frames!
            val alignedNoteDurLong = LongArray(notePhonemeCounts.size)
            run {
                var phCursor = 0
                for (ni in notePhonemeCounts.indices) {
                    val cnt = notePhonemeCounts[ni]
                    var sumFrames = 0L
                    for (k in 0 until cnt) {
                        if (phCursor < phDurLong.size) {
                            sumFrames += phDurLong[phCursor]
                            phCursor++
                        }
                    }
                    alignedNoteDurLong[ni] = sumFrames.coerceAtLeast(1L)
                }
            }

            // 6. Optional Pitch Predictor (`dspitch/dsconfig.yaml` or `dsCfg.pitch`)
            val predictedMidiCurve = runPitchPredictorIfAvailable(
                env = env,
                rootDir = rootDir,
                acousticDir = acousticDir,
                dsCfg = dsCfg,
                segments = segments,
                phDurLong = phDurLong,
                noteTimelineEntries = noteTimelineEntries,
                alignedNoteDurLong = alignedNoteDurLong,
                initPitchMidi = smoothedMidi,
                totalFrames = totalFrames,
                steps = steps.coerceAtMost(12),
                onStageProgress = { label -> reportStage(label, 0.14f) }
            )
            if (isCancelled()) return DiffSingerRenderOutcome.Cancelled

            // Conservative Pitch Guardrail:
            // Detect note-pitch transition frames (within +/- 4 frames of a pitch step) so legitimate portamento
            // is preserved while wild diffusion pitch dips/collapses in sustained vowels are safely clamped.
            val isTransitionFrame = BooleanArray(totalFrames)
            for (t in 1 until totalFrames) {
                if (kotlin.math.abs(baseMidiCurve[t] - baseMidiCurve[t - 1]) > 0.25f) {
                    val lo = (t - 4).coerceAtLeast(0)
                    val hi = (t + 4).coerceAtMost(totalFrames - 1)
                    for (j in lo..hi) isTransitionFrame[j] = true
                }
            }
            val pitchAutoBlend = 0.45f

            // Combine conservatively guarded base/predicted pitch + user Piano Roll Pitch Bend + Vibrato into final MIDI & F0 Hz!
            val finalMidiCurve = FloatArray(totalFrames)
            val f0Hz = FloatArray(totalFrames)
            var vibPhase = 0.0
            val dtSec = frameMs / 1000.0
            for (t in 0 until totalFrames) {
                val songBeat = phraseStartBeatPadded + (t * frameMs) / msPerBeat
                val bendSemis = sampleCurve(envPitchBend, songBeat)?.let { (it - 0.5f) * 24f } ?: 0f
                val vibDepth = sampleCurve(envVibrato, songBeat) ?: params.vibratoDepth
                val vibRate = sampleCurve(envVibRate, songBeat)?.let { 3.5f + it * 4.0f } ?: params.vibratoRateHz
                vibPhase += 2.0 * PI * vibRate * dtSec
                val vibSemis = (sin(vibPhase) * vibDepth * 0.42).toFloat()
                val refP = smoothedMidi[t]
                val rawPred = predictedMidiCurve?.getOrNull(t)
                val baseP = if (rawPred != null && rawPred.isFinite()) {
                    val rawDelta = rawPred - baseMidiCurve[t]
                    if (kotlin.math.abs(rawDelta) > 5.5f) {
                        // Reject severe octave/collapse outlier completely
                        refP
                    } else {
                        val maxDev = if (isTransitionFrame[t]) 3.2f else 1.8f
                        val clampedPred = baseMidiCurve[t] + rawDelta.coerceIn(-maxDev, maxDev)
                        refP + (clampedPred - refP) * pitchAutoBlend
                    }
                } else {
                    refP
                }
                val midi = (baseP + bendSemis + vibSemis).coerceIn(24f, 108f)
                finalMidiCurve[t] = midi
                f0Hz[t] = (440.0 * 2.0.pow((midi - 69.0) / 12.0)).toFloat()
            }

            if (isCancelled()) return DiffSingerRenderOutcome.Cancelled
            // 7. Optional Variance Predictor (`dsvariance/dsconfig.yaml` or `dsCfg.variance`)
            val needsVariance = dsCfg.useEnergyEmbed || dsCfg.useBreathinessEmbed || dsCfg.useVoicingEmbed || dsCfg.useTensionEmbed
            val variancePred = if (needsVariance) {
                runVariancePredictorIfAvailable(
                    env = env,
                    rootDir = rootDir,
                    acousticDir = acousticDir,
                    dsCfg = dsCfg,
                    segments = segments,
                    phDurLong = phDurLong,
                    pitchMidi = finalMidiCurve,
                    totalFrames = totalFrames,
                    steps = steps.coerceAtMost(10),
                    onStageProgress = { label -> reportStage(label, 0.28f) }
                )
            } else null

            if (isCancelled()) return DiffSingerRenderOutcome.Cancelled
            // 8. Acoustic Model Inference (`acoustic.onnx`) -> Mel Spectrogram [1, T, melBins]
            reportStage("DiffSinger 声学推理 (${steps}步)…", 0.42f)
            val acousticSession = getOrCreateSessionLocked(env, acousticFile, isVocoder = false, bankRootPath = rootDir.absolutePath)
            val inputNames = acousticSession.inputNames
            val acousticInputs = LinkedHashMap<String, OnnxTensor>()

            try {
                if ("tokens" in inputNames) {
                    acousticInputs["tokens"] = OnnxTensor.createTensor(env, LongBuffer.wrap(tokenIds), longArrayOf(1, tokenIds.size.toLong()))
                }
                if ("durations" in inputNames) {
                    acousticInputs["durations"] = OnnxTensor.createTensor(env, LongBuffer.wrap(phDurLong), longArrayOf(1, phDurLong.size.toLong()))
                }
                if ("f0" in inputNames) {
                    acousticInputs["f0"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(f0Hz), longArrayOf(1, f0Hz.size.toLong()))
                }
                if ("languages" in inputNames) {
                    acousticInputs["languages"] = OnnxTensor.createTensor(env, LongBuffer.wrap(langIdByPhone), longArrayOf(1, langIdByPhone.size.toLong()))
                }

                // Continuous acceleration vs discrete speedup/depth
                if (dsCfg.useContinuousAcceleration || ("steps" in inputNames && "speedup" !in inputNames)) {
                    if ("depth" in inputNames) {
                        val depthF = dsCfg.effectiveMaxDepth.toFloat().coerceIn(0.1f, 1.0f)
                        acousticInputs["depth"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(depthF)), longArrayOf(1))
                    }
                    if ("steps" in inputNames) {
                        acousticInputs["steps"] = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(steps.toLong())), longArrayOf(1))
                    }
                } else {
                    var speedup: Long
                    if (dsCfg.useVariableDepth && "depth" in inputNames) {
                        var intDepth = (dsCfg.effectiveMaxDepth * 1000.0).roundToInt().toLong().coerceIn(100L, 1000L)
                        speedup = max(1L, intDepth / steps.toLong())
                        intDepth = (intDepth / speedup) * speedup
                        acousticInputs["depth"] = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(intDepth)), longArrayOf(1))
                    } else {
                        speedup = max(1L, 1000L / steps.toLong())
                        while (1000L % speedup != 0L && speedup > 1L) speedup--
                    }
                    if ("speedup" in inputNames) {
                        acousticInputs["speedup"] = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(speedup)), longArrayOf(1))
                    }
                }

                // Optional multi-speaker embedding (`spk_embed` [1, T, hiddenSize])
                if ("spk_embed" in inputNames) {
                    val spkTensor = loadSpeakerEmbedTensor(env, rootDir, acousticDir, dsCfg, totalFrames)
                    acousticInputs["spk_embed"] = spkTensor
                }

                // Gender / Key shift (`gender` [1, T])
                if ("gender" in inputNames) {
                    val genderArr = FloatArray(totalFrames) { t ->
                        val songBeat = phraseStartBeatPadded + (t * frameMs) / msPerBeat
                        val gNorm = sampleCurve(envGender, songBeat)?.let { it * 2f - 1f } ?: params.gender
                        val semis = (-gNorm * 5f).coerceIn(dsCfg.keyShiftMin, dsCfg.keyShiftMax)
                        semis
                    }
                    acousticInputs["gender"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(genderArr), longArrayOf(1, totalFrames.toLong()))
                }

                // Velocity (`velocity` [1, T], 1.0 = neutral)
                if ("velocity" in inputNames) {
                    val velArr = FloatArray(totalFrames) { 1.0f }
                    acousticInputs["velocity"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(velArr), longArrayOf(1, totalFrames.toLong()))
                }

                // Energy (`energy` [1, T], dB in [-96..0])
                if ("energy" in inputNames) {
                    val predE = variancePred?.energy
                    val arr = FloatArray(totalFrames) { t ->
                        val songBeat = phraseStartBeatPadded + (t * frameMs) / msPerBeat
                        val userDyn = sampleCurve(envDynamics, songBeat) ?: 0.5f
                        val base = predE?.getOrNull(t) ?: -14f
                        DiffSingerG2p.applyVarianceDelta("energy", base, userDyn)
                    }
                    acousticInputs["energy"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(arr), longArrayOf(1, totalFrames.toLong()))
                }

                // Breathiness (`breathiness` [1, T], dB in [-96..0])
                if ("breathiness" in inputNames) {
                    val predB = variancePred?.breathiness
                    val arr = FloatArray(totalFrames) { t ->
                        val songBeat = phraseStartBeatPadded + (t * frameMs) / msPerBeat
                        val userBre = sampleCurve(envBreath, songBeat) ?: (params.breath * 0.5f + 0.25f)
                        val base = predB?.getOrNull(t) ?: -26f
                        DiffSingerG2p.applyVarianceDelta("breathiness", base, userBre)
                    }
                    acousticInputs["breathiness"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(arr), longArrayOf(1, totalFrames.toLong()))
                }

                // Voicing (`voicing` [1, T], dB in [-96..0])
                if ("voicing" in inputNames) {
                    val predV = variancePred?.voicing
                    val arr = FloatArray(totalFrames) { t ->
                        val base = predV?.getOrNull(t) ?: -6f
                        base.coerceIn(-96f, 0f)
                    }
                    acousticInputs["voicing"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(arr), longArrayOf(1, totalFrames.toLong()))
                }

                // Tension (`tension` [1, T], [-10..+10])
                if ("tension" in inputNames) {
                    val predT = variancePred?.tension
                    val arr = FloatArray(totalFrames) { t ->
                        val songBeat = phraseStartBeatPadded + (t * frameMs) / msPerBeat
                        val userTen = sampleCurve(envTension, songBeat) ?: params.tension
                        val base = predT?.getOrNull(t) ?: 0f
                        DiffSingerG2p.applyVarianceDelta("tension", base, userTen)
                    }
                    acousticInputs["tension"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(arr), longArrayOf(1, totalFrames.toLong()))
                }

                val melData: Pair<FloatArray, LongArray>
                acousticSession.run(acousticInputs).use { acOut ->
                    val melTensor = acOut[0] as OnnxTensor
                    val shape = melTensor.info.shape
                    val fb = melTensor.floatBuffer
                    val arr = FloatArray(fb.remaining())
                    fb.get(arr)

                    // Apply mel_base log conversion if acoustic & vocoder differ (OpenUtau spec!)
                    val vBase = resolvedVocoder.config.melBase
                    val aBase = dsCfg.melBase
                    if (vBase != aBase) {
                        val k = if (vBase == "e" && aBase == "10") 2.302585f else if (vBase == "10" && aBase == "e") 0.43429448f else 1f
                        if (k != 1f) {
                            for (idx in arr.indices) arr[idx] *= k
                        }
                    }
                    melData = arr to shape
                }

                if (isCancelled()) return DiffSingerRenderOutcome.Cancelled
                // 9. Neural Vocoder Inference (`nsf_hifigan` / `pc_nsf_hifigan`) -> 44.1 kHz studio audio!
                reportStage("NSF-HiFiGAN 神经声码器合成…", 0.78f)
                val vocoderSession = getOrCreateSessionLocked(env, File(resolvedVocoder.onnxPath), isVocoder = true, bankRootPath = rootDir.absolutePath)
                val vocInputs = LinkedHashMap<String, OnnxTensor>()
                try {
                    val vocInNames = vocoderSession.inputNames
                    val melKey = vocInNames.firstOrNull { it.contains("mel", true) } ?: vocInNames.first()
                    val f0Key = vocInNames.firstOrNull { it.contains("f0", true) || it.contains("pitch", true) }
                    vocInputs[melKey] = OnnxTensor.createTensor(env, FloatBuffer.wrap(melData.first), melData.second)
                    if (f0Key != null) {
                        vocInputs[f0Key] = OnnxTensor.createTensor(env, FloatBuffer.wrap(f0Hz), longArrayOf(1, f0Hz.size.toLong()))
                    }

                    val rawAudio = vocoderSession.run(vocInputs).use { vOut ->
                        val wt = vOut[0] as OnnxTensor
                        val fb = wt.floatBuffer
                        FloatArray(fb.remaining()).also { fb.get(it) }
                    }

                    // Trim exact HEAD_FRAMES padding so audio aligns sample-accurately to `firstBeat`!
                    val vocSr = resolvedVocoder.config.sampleRate
                    val vocHop = resolvedVocoder.config.hopSize
                    val headSamples = (HEAD_FRAMES * vocHop).coerceIn(0, max(0, rawAudio.size - 64))
                    val trimmed = if (headSamples > 0 && headSamples < rawAudio.size) {
                        rawAudio.copyOfRange(headSamples, rawAudio.size)
                    } else rawAudio

                    val resampled = if (vocSr != targetSampleRate) {
                        resampleLinear(trimmed, vocSr, targetSampleRate)
                    } else trimmed

                    // Gentle vocal normalization + soft limiting to match IridesWave mix loudness
                    var peak = 0.001f
                    for (s in resampled) {
                        val a = abs(s)
                        if (a > peak) peak = a
                    }
                    val normGain = (0.88f / peak).coerceIn(0.6f, 2.2f)
                    val left = FloatArray(resampled.size) { i ->
                        tanh((resampled[i] * normGain).toDouble()).toFloat()
                    }
                    // Share mono buffer reference instead of duplicating RAM!
                    val right = left

                    if (isCancelled()) return DiffSingerRenderOutcome.Cancelled
                    reportStage("完成", 1.0f)
                    DiffSingerRenderOutcome.Success(
                        RenderedVocalPhraseResult(
                            startBeat = firstBeat,
                            bpm = safeBpm,
                            sampleRate = targetSampleRate,
                            left = left,
                            right = right,
                            engineSummary = "DiffSinger ONNX (${resolvedVocoder.name}, ${absNotes.size} notes, ${steps} steps)"
                        )
                    )
                } finally {
                    vocInputs.values.forEach { runCatching { it.close() } }
                }
            } finally {
                acousticInputs.values.forEach { runCatching { it.close() } }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "DiffSinger ONNX inference failed for $bankName: ${t.message}", t)
            DiffSingerRenderOutcome.Failed(t.message ?: "ONNX inference error")
        }
    }

    private data class VariancePrediction(
        val energy: FloatArray?,
        val breathiness: FloatArray?,
        val voicing: FloatArray?,
        val tension: FloatArray?
    )

    private fun runPitchPredictorIfAvailable(
        env: OrtEnvironment,
        rootDir: File,
        acousticDir: File,
        dsCfg: DiffSingerConfig,
        segments: List<PhonemeSegment>,
        phDurLong: LongArray,
        noteTimelineEntries: List<NoteEntry>,
        alignedNoteDurLong: LongArray,
        initPitchMidi: FloatArray,
        totalFrames: Int,
        steps: Int,
        onStageProgress: (String) -> Unit
    ): FloatArray? {
        val pitchCfgFile = findModuleDsConfig(rootDir, "dspitch")
            ?: if (dsCfg.pitch.isNotBlank()) File(acousticDir, "dsconfig.yaml").takeIf { it.isFile } else null
        if (pitchCfgFile == null) return null
        val pDir = pitchCfgFile.parentFile ?: return null
        val pCfg = DiffSingerYamlParser.parseDsConfig(runCatching { pitchCfgFile.readText(Charsets.UTF_8) }.getOrDefault(""))
        if (pCfg.pitch.isBlank() || pCfg.linguistic.isBlank()) return null

        val lingFile = File(pDir, pCfg.linguistic).takeIf { it.isFile } ?: return null
        val pitchFile = File(pDir, pCfg.pitch).takeIf { it.isFile } ?: return null

        return runCatching {
            onStageProgress("DiffSinger 音高预测…")
            val lingOut = runLinguisticEncoder(env, rootDir, pDir, pCfg, lingFile, segments, phDurLong) ?: return null
            createTransientSession(env, pitchFile).use { pitchSession ->
                val pInNames = pitchSession.inputNames
                val inputs = LinkedHashMap<String, OnnxTensor>()
                try {
                    if ("encoder_out" in pInNames) {
                        inputs["encoder_out"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(lingOut.first), lingOut.second)
                    }
                    if ("ph_dur" in pInNames) {
                        inputs["ph_dur"] = OnnxTensor.createTensor(env, LongBuffer.wrap(phDurLong), longArrayOf(1, phDurLong.size.toLong()))
                    }
                    val noteDurLong = alignedNoteDurLong
                    val noteMidi = FloatArray(noteTimelineEntries.size) { noteTimelineEntries[it].midiPitch }
                    val noteRest = BooleanArray(noteTimelineEntries.size) { noteTimelineEntries[it].isRest }

                    if ("note_midi" in pInNames) {
                        inputs["note_midi"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(noteMidi), longArrayOf(1, noteMidi.size.toLong()))
                    }
                    if ("note_dur" in pInNames) {
                        inputs["note_dur"] = OnnxTensor.createTensor(env, LongBuffer.wrap(noteDurLong), longArrayOf(1, noteDurLong.size.toLong()))
                    }
                    if ("note_rest" in pInNames) {
                        inputs["note_rest"] = OnnxTensor.createTensor(env, arrayOf(noteRest))
                    }
                    if ("pitch" in pInNames) {
                        val initP = FloatArray(totalFrames) { t -> initPitchMidi.getOrElse(t) { 60f } }
                        inputs["pitch"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(initP), longArrayOf(1, totalFrames.toLong()))
                    }
                    if ("expr" in pInNames) {
                        val expr = FloatArray(totalFrames) { 0.72f }
                        inputs["expr"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(expr), longArrayOf(1, totalFrames.toLong()))
                    }
                    if ("retake" in pInNames) {
                        inputs["retake"] = OnnxTensor.createTensor(env, arrayOf(BooleanArray(totalFrames) { true }))
                    }
                    if ("depth" in pInNames) {
                        inputs["depth"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(1.0f)), longArrayOf(1))
                    }
                    if ("steps" in pInNames) {
                        inputs["steps"] = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(steps.toLong())), longArrayOf(1))
                    } else if ("speedup" in pInNames) {
                        var sp = max(1L, 1000L / steps.toLong())
                        while (1000L % sp != 0L && sp > 1L) sp--
                        inputs["speedup"] = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(sp)), longArrayOf(1))
                    }
                    if ("spk_embed" in pInNames) {
                        inputs["spk_embed"] = loadSpeakerEmbedTensor(env, rootDir, pDir, pCfg, totalFrames)
                    }

                    pitchSession.run(inputs).use { out ->
                        val t = out[0] as OnnxTensor
                        val fb = t.floatBuffer
                        FloatArray(fb.remaining()).also { fb.get(it) }
                    }
                } finally {
                    inputs.values.forEach { runCatching { it.close() } }
                }
            }
        }.onFailure {
            Log.w(TAG, "Optional pitch predictor skipped: ${it.message}")
        }.getOrNull()
    }

    private fun runVariancePredictorIfAvailable(
        env: OrtEnvironment,
        rootDir: File,
        acousticDir: File,
        dsCfg: DiffSingerConfig,
        segments: List<PhonemeSegment>,
        phDurLong: LongArray,
        pitchMidi: FloatArray,
        totalFrames: Int,
        steps: Int,
        onStageProgress: (String) -> Unit
    ): VariancePrediction? {
        val varCfgFile = findModuleDsConfig(rootDir, "dsvariance")
            ?: if (dsCfg.variance.isNotBlank()) File(acousticDir, "dsconfig.yaml").takeIf { it.isFile } else null
        if (varCfgFile == null) return null
        val vDir = varCfgFile.parentFile ?: return null
        val vCfg = DiffSingerYamlParser.parseDsConfig(runCatching { varCfgFile.readText(Charsets.UTF_8) }.getOrDefault(""))
        if (vCfg.variance.isBlank() || vCfg.linguistic.isBlank()) return null

        val lingFile = File(vDir, vCfg.linguistic).takeIf { it.isFile } ?: return null
        val varFile = File(vDir, vCfg.variance).takeIf { it.isFile } ?: return null

        return runCatching {
            onStageProgress("DiffSinger 气声/张力参数预测…")
            val lingOut = runLinguisticEncoder(env, rootDir, vDir, vCfg, lingFile, segments, phDurLong) ?: return null
            createTransientSession(env, varFile).use { varSession ->
                val vInNames = varSession.inputNames
                val inputs = LinkedHashMap<String, OnnxTensor>()
                try {
                    if ("encoder_out" in vInNames) {
                        inputs["encoder_out"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(lingOut.first), lingOut.second)
                    }
                    if ("ph_dur" in vInNames) {
                        inputs["ph_dur"] = OnnxTensor.createTensor(env, LongBuffer.wrap(phDurLong), longArrayOf(1, phDurLong.size.toLong()))
                    }
                    if ("pitch" in vInNames) {
                        inputs["pitch"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(pitchMidi), longArrayOf(1, totalFrames.toLong()))
                    }
                    val zeros = FloatArray(totalFrames)
                    var numVar = 0
                    if (vCfg.predictEnergy && "energy" in vInNames) {
                        inputs["energy"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(zeros.copyOf()), longArrayOf(1, totalFrames.toLong()))
                        numVar++
                    }
                    if (vCfg.predictBreathiness && "breathiness" in vInNames) {
                        inputs["breathiness"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(zeros.copyOf()), longArrayOf(1, totalFrames.toLong()))
                        numVar++
                    }
                    if (vCfg.predictVoicing && "voicing" in vInNames) {
                        inputs["voicing"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(zeros.copyOf()), longArrayOf(1, totalFrames.toLong()))
                        numVar++
                    }
                    if (vCfg.predictTension && "tension" in vInNames) {
                        inputs["tension"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(zeros.copyOf()), longArrayOf(1, totalFrames.toLong()))
                        numVar++
                    }
                    if ("retake" in vInNames && numVar > 0) {
                        val retake3d = Array(1) { Array(totalFrames) { BooleanArray(numVar) { true } } }
                        inputs["retake"] = OnnxTensor.createTensor(env, retake3d)
                    }
                    if ("depth" in vInNames) {
                        inputs["depth"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(1.0f)), longArrayOf(1))
                    }
                    if ("steps" in vInNames) {
                        inputs["steps"] = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(steps.toLong())), longArrayOf(1))
                    } else if ("speedup" in vInNames) {
                        var sp = max(1L, 1000L / steps.toLong())
                        while (1000L % sp != 0L && sp > 1L) sp--
                        inputs["speedup"] = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(sp)), longArrayOf(1))
                    }
                    if ("spk_embed" in vInNames) {
                        inputs["spk_embed"] = loadSpeakerEmbedTensor(env, rootDir, vDir, vCfg, totalFrames)
                    }

                    varSession.run(inputs).use { out ->
                        fun readOpt(name: String): FloatArray? {
                            val opt = out.get(name)
                            if (!opt.isPresent) return null
                            val fb = (opt.get() as OnnxTensor).floatBuffer
                            return FloatArray(fb.remaining()).also { fb.get(it) }
                        }
                        VariancePrediction(
                            energy = readOpt("energy_pred"),
                            breathiness = readOpt("breathiness_pred"),
                            voicing = readOpt("voicing_pred"),
                            tension = readOpt("tension_pred")
                        )
                    }
                } finally {
                    inputs.values.forEach { runCatching { it.close() } }
                }
            }
        }.onFailure {
            Log.w(TAG, "Optional variance predictor skipped: ${it.message}")
        }.getOrNull()
    }

    private fun runLinguisticEncoder(
        env: OrtEnvironment,
        rootDir: File,
        moduleDir: File,
        cfg: DiffSingerConfig,
        lingFile: File,
        segments: List<PhonemeSegment>,
        phDurLong: LongArray
    ): Pair<FloatArray, LongArray>? {
        val phFile = File(moduleDir, cfg.phonemes).takeIf { it.isFile }
            ?: findFileRecursive(rootDir, "phonemes.txt", maxDepth = 3)
            ?: return null
        val phTokens = DiffSingerYamlParser.parsePhonemesTxt(runCatching { phFile.readText(Charsets.UTF_8) }.getOrDefault(""))
        val spId = (phTokens["SP"] ?: 0).toLong()
        val tokenIds = LongArray(segments.size) { i -> (phTokens[segments[i].phoneme] ?: spId.toInt()).toLong() }

        val langIds = if (cfg.useLangId && cfg.languages.isNotBlank()) {
            File(moduleDir, cfg.languages).takeIf { it.isFile }?.let {
                DiffSingerYamlParser.parseLanguagesJson(runCatching { it.readText(Charsets.UTF_8) }.getOrDefault(""))
            } ?: emptyMap()
        } else emptyMap()
        val langByPh = LongArray(segments.size) { i ->
            val ph = segments[i].phoneme
            val pref = if ('/' in ph) ph.substringBefore('/') else ""
            (langIds[pref] ?: 0).toLong()
        }

        return createTransientSession(env, lingFile).use { lingSession ->
            val lInNames = lingSession.inputNames
            val inputs = LinkedHashMap<String, OnnxTensor>()
            try {
                if ("tokens" in lInNames) {
                    inputs["tokens"] = OnnxTensor.createTensor(env, LongBuffer.wrap(tokenIds), longArrayOf(1, tokenIds.size.toLong()))
                }
                if ("word_div" in lInNames && "word_dur" in lInNames) {
                    val wordDiv = mutableListOf<Long>()
                    val wordDur = mutableListOf<Long>()
                    var idx = 0
                    while (idx < segments.size) {
                        val nIdx = segments[idx].noteIndex
                        var cnt = 0L
                        var dur = 0L
                        while (idx < segments.size && segments[idx].noteIndex == nIdx) {
                            cnt++
                            dur += phDurLong[idx]
                            idx++
                            if (nIdx < 0) break
                        }
                        wordDiv.add(cnt)
                        wordDur.add(dur)
                    }
                    inputs["word_div"] = OnnxTensor.createTensor(env, LongBuffer.wrap(wordDiv.toLongArray()), longArrayOf(1, wordDiv.size.toLong()))
                    inputs["word_dur"] = OnnxTensor.createTensor(env, LongBuffer.wrap(wordDur.toLongArray()), longArrayOf(1, wordDur.size.toLong()))
                } else if ("ph_dur" in lInNames) {
                    inputs["ph_dur"] = OnnxTensor.createTensor(env, LongBuffer.wrap(phDurLong), longArrayOf(1, phDurLong.size.toLong()))
                }
                if ("languages" in lInNames) {
                    inputs["languages"] = OnnxTensor.createTensor(env, LongBuffer.wrap(langByPh), longArrayOf(1, langByPh.size.toLong()))
                }

                lingSession.run(inputs).use { out ->
                    val encOpt = out.get("encoder_out")
                    val encTensor = if (encOpt.isPresent) encOpt.get() as OnnxTensor else out[0] as OnnxTensor
                    val fb = encTensor.floatBuffer
                    val arr = FloatArray(fb.remaining()).also { fb.get(it) }
                    arr to encTensor.info.shape
                }
            } finally {
                inputs.values.forEach { runCatching { it.close() } }
            }
        }
    }

    private fun loadSpeakerEmbedTensor(
        env: OrtEnvironment,
        rootDir: File,
        moduleDir: File,
        cfg: DiffSingerConfig,
        totalFrames: Int
    ): OnnxTensor {
        val h = cfg.hiddenSize.coerceIn(16, 1024)
        val singleEmbed = FloatArray(h)
        val spkName = cfg.speakers.firstOrNull()
        if (!spkName.isNullOrBlank()) {
            val candidates = listOfNotNull(
                File(moduleDir, "$spkName.emb"),
                File(moduleDir, spkName),
                File(rootDir, "$spkName.emb"),
                File(rootDir, spkName),
                moduleDir.parentFile?.let { File(it, "$spkName.emb") },
                moduleDir.parentFile?.let { File(it, spkName) }
            )
            val embFile = candidates.firstOrNull { it.isFile }
            if (embFile != null) {
                runCatching {
                    val bytes = embFile.readBytes()
                    val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                    val cnt = min(h, bytes.size / 4)
                    for (i in 0 until cnt) singleEmbed[i] = bb.getFloat(i * 4)
                }
            }
        }
        val tiled = FloatArray(totalFrames * h)
        for (t in 0 until totalFrames) {
            System.arraycopy(singleEmbed, 0, tiled, t * h, h)
        }
        return OnnxTensor.createTensor(env, FloatBuffer.wrap(tiled), longArrayOf(1, totalFrames.toLong(), h.toLong()))
    }

    private fun resolveVocoder(
        bankRootDir: File,
        sharedVocodersDir: File,
        dsCfg: DiffSingerConfig
    ): InstalledDiffSingerVocoder? {
        // 1. Embedded vocoder inside the voicebank directory itself
        val localYaml = findFileRecursive(bankRootDir, "vocoder.yaml", maxDepth = 4)
        if (localYaml != null) {
            val vDir = localYaml.parentFile ?: bankRootDir
            val vCfg = DiffSingerYamlParser.parseVocoderConfig(runCatching { localYaml.readText(Charsets.UTF_8) }.getOrDefault(""))
            val onnx = File(vDir, vCfg.model).takeIf { it.isFile }
                ?: vDir.listFiles()?.firstOrNull { it.isFile && it.extension.equals("onnx", true) }
            if (onnx != null) {
                return InstalledDiffSingerVocoder(vDir.name, vCfg.name, vDir.absolutePath, onnx.absolutePath, vCfg, onnx.length() / (1024f * 1024f))
            }
        }
        val localOnnx = bankRootDir.walkTopDown().maxDepth(4).firstOrNull {
            it.isFile && it.extension.equals("onnx", true) &&
                (it.name.contains("vocoder", true) || it.name.contains("hifigan", true) || it.name.contains("nsf", true))
        }
        if (localOnnx != null) {
            return InstalledDiffSingerVocoder(
                localOnnx.nameWithoutExtension,
                localOnnx.nameWithoutExtension,
                localOnnx.parentFile?.absolutePath ?: bankRootDir.absolutePath,
                localOnnx.absolutePath,
                DiffSingerVocoderConfig(name = localOnnx.nameWithoutExtension, model = localOnnx.name),
                localOnnx.length() / (1024f * 1024f)
            )
        }

        // 2. Installed shared vocoders in voicebanks/_shared_vocoders/
        val installed = listInstalledVocoders(sharedVocodersDir)
        if (installed.isEmpty()) return null

        val wanted = dsCfg.vocoder.trim()
        if (wanted.isNotEmpty()) {
            // Exact or partial name match first
            installed.firstOrNull { it.name.equals(wanted, true) || it.id.equals(wanted, true) }?.let { return it }
            installed.firstOrNull { it.name.contains(wanted, true) || wanted.contains(it.name, true) }?.let { return it }
        }
        // Compatible spec match (sample_rate, hop_size, num_mel_bins)
        installed.firstOrNull {
            it.config.sampleRate == dsCfg.sampleRate &&
                it.config.hopSize == dsCfg.hopSize &&
                it.config.numMelBins == dsCfg.numMelBins
        }?.let { return it }

        return installed.firstOrNull()
    }

    private fun findAcousticDsConfig(rootDir: File): File? {
        val rootCfg = File(rootDir, "dsconfig.yaml")
        if (rootCfg.isFile) {
            val txt = runCatching { rootCfg.readText(Charsets.UTF_8) }.getOrDefault("")
            if (txt.contains("acoustic", true)) return rootCfg
        }
        return rootDir.walkTopDown().maxDepth(4).firstOrNull { f ->
            f.isFile && f.name.equals("dsconfig.yaml", true) &&
                runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("").contains("acoustic", true)
        } ?: findFileRecursive(rootDir, "dsconfig.yaml", maxDepth = 3)
    }

    private fun findModuleDsConfig(rootDir: File, folderHint: String): File? {
        return rootDir.walkTopDown().maxDepth(3).firstOrNull { f ->
            f.isFile && f.name.equals("dsconfig.yaml", true) &&
                f.parentFile?.name?.contains(folderHint, true) == true
        }
    }

    private fun loadLanguageDicts(rootDir: File, acousticDir: File): Pair<DiffSingerDict, Map<String, DiffSingerDict>> {
        val allVowels = HashSet<String>(listOf("SP", "AP"))
        val defaultEntries = HashMap<String, List<String>>()
        val byLang = HashMap<String, DiffSingerDict>()

        val dictFiles = buildList {
            acousticDir.listFiles()?.filter { it.isFile && it.name.startsWith("dsdict", true) && it.extension.equals("yaml", true) }?.let { addAll(it) }
            rootDir.walkTopDown().maxDepth(3).filter { it.isFile && it.name.startsWith("dsdict", true) && it.extension.equals("yaml", true) }.forEach {
                if (it !in this) add(it)
            }
        }
        for (f in dictFiles) {
            val parsed = DiffSingerYamlParser.parseDsDict(runCatching { f.readText(Charsets.UTF_8) }.getOrDefault(""))
            allVowels.addAll(parsed.vowels)
            val stem = f.nameWithoutExtension.lowercase()
            if (stem == "dsdict") {
                defaultEntries.putAll(parsed.entries)
            } else if (stem.startsWith("dsdict-")) {
                val langKey = stem.removePrefix("dsdict-").substringBefore('-')
                val prev = byLang[langKey]
                if (prev == null) {
                    byLang[langKey] = parsed
                } else {
                    byLang[langKey] = DiffSingerDict(
                        vowels = prev.vowels + parsed.vowels,
                        entries = prev.entries + parsed.entries
                    )
                }
            }
        }
        return DiffSingerDict(allVowels, defaultEntries) to byLang
    }

    private fun collectUnrolledEnvelope(clips: List<MidiClipModel>, param: EnvelopeParamType): List<Pair<Double, Float>> {
        val pts = mutableListOf<Pair<Double, Float>>()
        for (clip in clips.sortedBy { it.startBeat }) {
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

    private fun sampleCurve(pts: List<Pair<Double, Float>>, beat: Double): Float? {
        if (pts.isEmpty()) return null
        if (beat < pts.first().first - 1e-6) return null
        if (beat >= pts.last().first) return pts.last().second
        for (i in 1 until pts.size) {
            val a = pts[i - 1]
            val b = pts[i]
            if (beat >= a.first && beat <= b.first) {
                val span = b.first - a.first
                if (span <= 1e-6) return b.second
                val t = ((beat - a.first) / span).toFloat()
                return a.second + (b.second - a.second) * t
            }
        }
        return pts.last().second
    }

    private fun resampleLinear(input: FloatArray, srcSr: Int, dstSr: Int): FloatArray {
        val ratio = srcSr.toDouble() / dstSr.toDouble()
        val outLen = (input.size / ratio).toInt().coerceAtLeast(1)
        return FloatArray(outLen) { i ->
            val pos = i * ratio
            val i0 = pos.toInt().coerceIn(0, input.lastIndex)
            val i1 = (i0 + 1).coerceAtMost(input.lastIndex)
            val frac = (pos - i0).toFloat()
            input[i0] * (1f - frac) + input[i1] * frac
        }
    }

    private fun findFileRecursive(root: File, exactName: String, maxDepth: Int): File? =
        root.walkTopDown().maxDepth(maxDepth).firstOrNull { it.isFile && it.name.equals(exactName, ignoreCase = true) }

    private data class AbsNote(
        val startBeat: Double,
        val durationBeats: Double,
        val pitch: Int,
        val velocity: Float,
        val lyric: String
    )

    private data class PhonemeSegment(
        val phoneme: String,
        val durationMs: Double,
        val noteIndex: Int,
        val midiPitch: Int
    )

    private data class NoteEntry(
        val durationMs: Double,
        val midiPitch: Float,
        val isRest: Boolean
    )
}
