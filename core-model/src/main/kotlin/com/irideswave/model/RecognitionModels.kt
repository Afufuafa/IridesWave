package com.irideswave.model

/**
 * High-level functional categories for downloadable on-device ONNX models.
 */
enum class RecognitionModelCategory {
    MIDI,
    VOCAL_PITCH,
    LYRICS,
    AUDIO_PROCESS
}

/**
 * Local ONNX model identifiers managed by AudioRecognitionManager.
 */
enum class RecognitionModelKind {
    PITCH_SWIFT_F0,
    PITCH_CREPE_TINY,
    PITCH_PESTO,
    PITCH_FCPE,
    MIDI_BASIC_PITCH,
    LYRICS_SENSEVOICE,
    LYRICS_PARAFORMER_ZH,
    PROCESS_DENOISE_GTCRN,
    PROCESS_DENOISE_DPDFNET48,
    PROCESS_DEREVERB_MDX,
    PROCESS_VOCAL_MDX_LITE,
    PROCESS_VOCAL_MDX_KIM2
}

/**
 * Algorithms available for Audio-to-MIDI transcription.
 */
enum class AudioToMidiAlgorithm(val requiredModelKind: RecognitionModelKind?) {
    BUILTIN_YIN_VITERBI(null),
    ONNX_BASIC_PITCH(RecognitionModelKind.MIDI_BASIC_PITCH),
    ONNX_SWIFT_F0(RecognitionModelKind.PITCH_SWIFT_F0),
    ONNX_CREPE_TINY(RecognitionModelKind.PITCH_CREPE_TINY),
    ONNX_PESTO(RecognitionModelKind.PITCH_PESTO),
    ONNX_FCPE(RecognitionModelKind.PITCH_FCPE)
}

/**
 * Pitch extraction algorithms available for Audio-to-Vocal conversion.
 */
enum class AudioToVocalPitchAlgorithm(val requiredModelKind: RecognitionModelKind?) {
    BUILTIN_YIN_VITERBI(null),
    ONNX_SWIFT_F0(RecognitionModelKind.PITCH_SWIFT_F0),
    ONNX_CREPE_TINY(RecognitionModelKind.PITCH_CREPE_TINY),
    ONNX_PESTO(RecognitionModelKind.PITCH_PESTO),
    ONNX_FCPE(RecognitionModelKind.PITCH_FCPE)
}

/**
 * Lyrics recognition / alignment modes available for Audio-to-Vocal conversion.
 */
enum class VocalLyricsAlgorithm(val requiredModelKind: RecognitionModelKind?) {
    NONE(null),
    LOCAL_SENSEVOICE_ONNX(RecognitionModelKind.LYRICS_SENSEVOICE),
    LOCAL_PARAFORMER_ZH_ONNX(RecognitionModelKind.LYRICS_PARAFORMER_ZH),
    CLOUD_AI_MULTIMODAL(null)
}

/**
 * Categories of on-device neural audio processing tasks.
 */
enum class AudioProcessTask {
    DENOISE,
    DEREVERB,
    VOCAL_EXTRACT
}

/**
 * Algorithms available for on-device neural audio processing (denoise, de-reverb, vocal extraction).
 */
enum class AudioProcessAlgorithm(
    val task: AudioProcessTask,
    val requiredModelKind: RecognitionModelKind
) {
    DENOISE_GTCRN(AudioProcessTask.DENOISE, RecognitionModelKind.PROCESS_DENOISE_GTCRN),
    DENOISE_DPDFNET48(AudioProcessTask.DENOISE, RecognitionModelKind.PROCESS_DENOISE_DPDFNET48),
    DEREVERB_MDX_HQ(AudioProcessTask.DEREVERB, RecognitionModelKind.PROCESS_DEREVERB_MDX),
    VOCAL_EXTRACT_KUIELAB(AudioProcessTask.VOCAL_EXTRACT, RecognitionModelKind.PROCESS_VOCAL_MDX_LITE),
    VOCAL_EXTRACT_KIM2(AudioProcessTask.VOCAL_EXTRACT, RecognitionModelKind.PROCESS_VOCAL_MDX_KIM2)
}

/**
 * Metadata and download coordinates for an open-source local ONNX audio model.
 */
data class RecognitionModelSpec(
    val id: String,
    val kind: RecognitionModelKind,
    val categories: Set<RecognitionModelCategory>,
    val titleZh: String,
    val titleEn: String,
    val specialtyZh: String,
    val specialtyEn: String,
    val sizeLabel: String,
    val licenseLabel: String,
    val primaryUrl: String,
    val mirrorUrl: String = "",
    val fileName: String,
    val recommended: Boolean = false
) {
    fun title(isZh: Boolean): String = if (isZh) titleZh else titleEn
    fun specialty(isZh: Boolean): String = if (isZh) specialtyZh else specialtyEn
}

/**
 * Represents a locally installed ONNX recognition / processing model on disk.
 */
data class InstalledRecognitionModel(
    val id: String,
    val kind: RecognitionModelKind,
    val displayName: String,
    val dirPath: String,
    val sizeBytes: Long
)

/**
 * Live download / extraction progress state for a recognition model.
 */
data class RecognitionDownloadProgress(
    val modelId: String,
    val title: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val statusText: String
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else -1f
}

/**
 * Bilingual description bundle for any recognition or audio processing algorithm.
 */
data class RecognitionAlgorithmInfo(
    val titleZh: String,
    val titleEn: String,
    val specialtyZh: String,
    val specialtyEn: String,
    val badgeZh: String,
    val badgeEn: String,
    val requiredModelKind: RecognitionModelKind? = null
) {
    fun title(isZh: Boolean): String = if (isZh) titleZh else titleEn
    fun specialty(isZh: Boolean): String = if (isZh) specialtyZh else specialtyEn
    fun badge(isZh: Boolean): String = if (isZh) badgeZh else badgeEn
}

/**
 * Curated Open-Source On-Device Audio Recognition & Processing Models Catalog.
 *
 * Open-source attribution:
 *  - SwiftF0: https://github.com/lars76/swift-f0 (MIT)
 *  - CREPE ONNX: https://huggingface.co/UAI-Software/crepe-onnx (MIT)
 *  - PESTO ONNX: https://huggingface.co/Scicom-intl/pesto-onnx (LGPL-3.0)
 *  - FCPE ONNX: https://huggingface.co/Scicom-intl/fcpe-onnx (MIT)
 *  - Spotify Basic Pitch: https://github.com/spotify/basic-pitch (Apache-2.0)
 *  - SenseVoice-Small / Paraformer-ZH / GTCRN / DPDFNet2 via k2-fsa/sherpa-onnx (Apache-2.0)
 *  - UVR MDX-Net (Reverb_HQ_By_FoxJoy, kuielab_a_vocals, Kim_Vocal_2): https://github.com/TRvlvr/model_repo (MIT)
 */
object RecognitionModelCatalog {
    const val SWIFT_F0_ID = "swift_f0"
    const val CREPE_TINY_ID = "crepe_tiny"
    const val PESTO_ID = "pesto"
    const val FCPE_ID = "fcpe"
    const val BASIC_PITCH_ID = "basic_pitch"
    const val SENSEVOICE_SMALL_INT8_ID = "sensevoice_small_int8"
    const val PARAFORMER_ZH_SMALL_ID = "paraformer_zh_small"
    const val GTCRN_SIMPLE_ID = "gtcrn_simple"
    const val DPDFNET2_48KHZ_HR_ID = "dpdfnet2_48khz_hr"
    const val UVR_REVERB_HQ_ID = "uvr_reverb_hq"
    const val UVR_KUIELAB_VOCALS_ID = "uvr_kuielab_vocals"
    const val UVR_KIM_VOCAL_2_ID = "uvr_kim_vocal_2"

    val swiftF0 = RecognitionModelSpec(
        id = SWIFT_F0_ID,
        kind = RecognitionModelKind.PITCH_SWIFT_F0,
        categories = setOf(RecognitionModelCategory.MIDI, RecognitionModelCategory.VOCAL_PITCH),
        titleZh = "SwiftF0 神经人声基频模型",
        titleEn = "SwiftF0 Neural Vocal Pitch",
        specialtyZh = "超轻量 135KB 神经网络单音 F0 提取 · 极强抗八度跳变与胸/假声切换稳定度，专精清唱人声与独奏旋律",
        specialtyEn = "Ultra-light 135KB neural monophonic F0 · Resistant to octave flips across chest/falsetto transitions, ideal for vocals & solo leads",
        sizeLabel = "135 KB",
        licenseLabel = "MIT",
        primaryUrl = "https://raw.githubusercontent.com/lars76/swift-f0/main/swift_f0/model.onnx",
        mirrorUrl = "https://cdn.jsdelivr.net/gh/lars76/swift-f0@main/swift_f0/model.onnx",
        fileName = "swift_f0.onnx",
        recommended = true
    )

    val crepeTiny = RecognitionModelSpec(
        id = CREPE_TINY_ID,
        kind = RecognitionModelKind.PITCH_CREPE_TINY,
        categories = setOf(RecognitionModelCategory.MIDI, RecognitionModelCategory.VOCAL_PITCH),
        titleZh = "CREPE-Tiny 经典卷积基频模型",
        titleEn = "CREPE-Tiny Convolutional Pitch",
        specialtyZh = "1.87MB 时域深度卷积基频追踪（10ms 帧精度）· 对强颤音、滑音与干净清唱具有极佳音分细腻度",
        specialtyEn = "1.87MB time-domain CNN pitch tracker (10ms hop) · High cent-level precision on vibrato, glides & clean vocals",
        sizeLabel = "1.87 MB",
        licenseLabel = "MIT",
        primaryUrl = "https://huggingface.co/UAI-Software/crepe-onnx/resolve/main/crepe_onnx_tiny.onnx",
        mirrorUrl = "https://hf-mirror.com/UAI-Software/crepe-onnx/resolve/main/crepe_onnx_tiny.onnx",
        fileName = "crepe_onnx_tiny.onnx",
        recommended = false
    )

    val pesto = RecognitionModelSpec(
        id = PESTO_ID,
        kind = RecognitionModelKind.PITCH_PESTO,
        categories = setOf(RecognitionModelCategory.MIDI, RecognitionModelCategory.VOCAL_PITCH),
        titleZh = "PESTO 自监督高抗噪基频模型",
        titleEn = "PESTO Self-Supervised Pitch",
        specialtyZh = "8.37MB 等变自监督神经基频模型 · 对气声、混响、轻微伴奏残留与复杂音色抗干扰能力出色",
        specialtyEn = "8.37MB equivariant self-supervised F0 model · Strong robustness to breathiness, reverb & light accompaniment bleed",
        sizeLabel = "8.37 MB",
        licenseLabel = "LGPL-3.0",
        primaryUrl = "https://huggingface.co/Scicom-intl/pesto-onnx/resolve/main/pesto.onnx",
        mirrorUrl = "https://hf-mirror.com/Scicom-intl/pesto-onnx/resolve/main/pesto.onnx",
        fileName = "pesto.onnx",
        recommended = false
    )

    val fcpe = RecognitionModelSpec(
        id = FCPE_ID,
        kind = RecognitionModelKind.PITCH_FCPE,
        categories = setOf(RecognitionModelCategory.MIDI, RecognitionModelCategory.VOCAL_PITCH),
        titleZh = "FCPE 快速语境歌声基频模型",
        titleEn = "FCPE Fast Context-Aware Vocal F0",
        specialtyZh = "45.6MB DiffSinger/SVC 生态主力歌声 F0 提取器 · 结合上下文 Transformer 建模，极适合转歌声与复杂转音",
        specialtyEn = "45.6MB flagship singing F0 extractor from DiffSinger/SVC · Context-aware Transformer tracking for expressive vocal runs",
        sizeLabel = "45.6 MB",
        licenseLabel = "MIT",
        primaryUrl = "https://huggingface.co/Scicom-intl/fcpe-onnx/resolve/main/fcpe.onnx",
        mirrorUrl = "https://hf-mirror.com/Scicom-intl/fcpe-onnx/resolve/main/fcpe.onnx",
        fileName = "fcpe.onnx",
        recommended = false
    )

    val basicPitch = RecognitionModelSpec(
        id = BASIC_PITCH_ID,
        kind = RecognitionModelKind.MIDI_BASIC_PITCH,
        categories = setOf(RecognitionModelCategory.MIDI),
        titleZh = "Spotify Basic Pitch 复音转 MIDI",
        titleEn = "Spotify Basic Pitch Polyphonic MIDI",
        specialtyZh = "225KB 轻量复音神经转录模型 · 原生支持钢琴和弦、吉他扫弦与多声部乐器音频转 MIDI",
        specialtyEn = "225KB lightweight polyphonic neural transcriber · Supports piano chords, guitar strums & multi-instrument audio-to-MIDI",
        sizeLabel = "225 KB",
        licenseLabel = "Apache-2.0",
        primaryUrl = "https://raw.githubusercontent.com/spotify/basic-pitch/main/basic_pitch/saved_models/icassp_2022/nmp.onnx",
        mirrorUrl = "https://cdn.jsdelivr.net/gh/spotify/basic-pitch@main/basic_pitch/saved_models/icassp_2022/nmp.onnx",
        fileName = "basic_pitch.onnx",
        recommended = true
    )

    val senseVoiceSmallInt8 = RecognitionModelSpec(
        id = SENSEVOICE_SMALL_INT8_ID,
        kind = RecognitionModelKind.LYRICS_SENSEVOICE,
        categories = setOf(RecognitionModelCategory.LYRICS),
        titleZh = "SenseVoice-Small INT8 离线多语种歌词",
        titleEn = "SenseVoice-Small INT8 Offline Lyrics",
        specialtyZh = "完全离线端侧多语种 ASR + CTC 帧级时间戳对齐 · 支持中/英/日/韩/粤语歌声填词，无需 API Key",
        specialtyEn = "Fully offline multilingual ASR + CTC frame timestamp alignment · ZH/EN/JA/KO/YUE singing lyrics without API keys",
        sizeLabel = "155 MB",
        licenseLabel = "Apache-2.0",
        primaryUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2",
        mirrorUrl = "",
        fileName = "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2",
        recommended = true
    )

    val paraformerZhSmall = RecognitionModelSpec(
        id = PARAFORMER_ZH_SMALL_ID,
        kind = RecognitionModelKind.LYRICS_PARAFORMER_ZH,
        categories = setOf(RecognitionModelCategory.LYRICS),
        titleZh = "Paraformer-ZH-Small 轻量中文歌词识别",
        titleEn = "Paraformer-ZH-Small Lite Chinese Lyrics",
        specialtyZh = "74.3MB 轻量非自回归中文/中英混合 ASR + CIF 逐字时间戳 · 体积减半，专精国语流行歌声离线填词",
        specialtyEn = "74.3MB lightweight non-autoregressive ZH/EN ASR + CIF timestamps · Half the size, tuned for Mandarin singing lyrics",
        sizeLabel = "74.3 MB",
        licenseLabel = "Apache-2.0",
        primaryUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-paraformer-zh-small-2024-03-09.tar.bz2",
        mirrorUrl = "",
        fileName = "sherpa-onnx-paraformer-zh-small-2024-03-09.tar.bz2",
        recommended = false
    )

    val gtcrnSimple = RecognitionModelSpec(
        id = GTCRN_SIMPLE_ID,
        kind = RecognitionModelKind.PROCESS_DENOISE_GTCRN,
        categories = setOf(RecognitionModelCategory.AUDIO_PROCESS),
        titleZh = "GTCRN-Simple 极速轻量人声去噪",
        titleEn = "GTCRN-Simple Ultra-Fast Denoise",
        specialtyZh = "仅 510KB 超轻量 16kHz 流式神经降噪 · 秒级清除环境底噪、电流声与风声，极低内存占用",
        specialtyEn = "510KB ultra-light 16kHz streaming neural denoiser · Rapidly removes ambient hiss, hum & room noise with minimal RAM",
        sizeLabel = "0.51 MB",
        licenseLabel = "Apache-2.0",
        primaryUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/speech-enhancement-models/gtcrn_simple.onnx",
        mirrorUrl = "",
        fileName = "gtcrn_simple.onnx",
        recommended = true
    )

    val dpdfNet48Hr = RecognitionModelSpec(
        id = DPDFNET2_48KHZ_HR_ID,
        kind = RecognitionModelKind.PROCESS_DENOISE_DPDFNET48,
        categories = setOf(RecognitionModelCategory.AUDIO_PROCESS),
        titleZh = "DPDFNet2 48kHz 全频高解析降噪",
        titleEn = "DPDFNet2 48kHz High-Res Denoise",
        specialtyZh = "10.1MB 原生 48kHz 全频带深度滤波降噪 · 保留人声唇齿空气感与高频细节，适合录音室干声清理",
        specialtyEn = "10.1MB native 48kHz full-band deep filtering denoiser · Preserves vocal air & crisp highs for studio dry tracks",
        sizeLabel = "10.1 MB",
        licenseLabel = "Apache-2.0",
        primaryUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/speech-enhancement-models/dpdfnet2_48khz_hr.onnx",
        mirrorUrl = "",
        fileName = "dpdfnet2_48khz_hr.onnx",
        recommended = true
    )

    val uvrReverbHq = RecognitionModelSpec(
        id = UVR_REVERB_HQ_ID,
        kind = RecognitionModelKind.PROCESS_DEREVERB_MDX,
        categories = setOf(RecognitionModelCategory.AUDIO_PROCESS),
        titleZh = "UVR Reverb HQ (FoxJoy) 立体声去混响",
        titleEn = "UVR Reverb HQ (FoxJoy) Stereo De-Reverb",
        specialtyZh = "63.7MB 44.1kHz 立体声 MDX-Net 去混响模型 · 高精度剥离房间反射与大厅残响，还原近场清晰干声",
        specialtyEn = "63.7MB 44.1kHz stereo MDX-Net de-reverberation · Strips room reflections & hall tails for clean dry stems",
        sizeLabel = "63.7 MB",
        licenseLabel = "MIT",
        primaryUrl = "https://github.com/TRvlvr/model_repo/releases/download/all_public_uvr_models/Reverb_HQ_By_FoxJoy.onnx",
        mirrorUrl = "",
        fileName = "Reverb_HQ_By_FoxJoy.onnx",
        recommended = false
    )

    val uvrKuielabVocals = RecognitionModelSpec(
        id = UVR_KUIELAB_VOCALS_ID,
        kind = RecognitionModelKind.PROCESS_VOCAL_MDX_LITE,
        categories = setOf(RecognitionModelCategory.AUDIO_PROCESS),
        titleZh = "UVR KUIELab-A 轻量人声提取",
        titleEn = "UVR KUIELab-A Lite Vocal Extract",
        specialtyZh = "28.3MB 轻量 44.1kHz 立体声 MDX-Net 人声分离 · 推理更快更省内存，适合从伴奏混音中快速提取人声",
        specialtyEn = "28.3MB lightweight 44.1kHz stereo MDX-Net vocal extractor · Faster inference & lower RAM for quick vocal isolation",
        sizeLabel = "28.3 MB",
        licenseLabel = "MIT",
        primaryUrl = "https://github.com/TRvlvr/model_repo/releases/download/all_public_uvr_models/kuielab_a_vocals.onnx",
        mirrorUrl = "",
        fileName = "kuielab_a_vocals.onnx",
        recommended = true
    )

    val uvrKimVocal2 = RecognitionModelSpec(
        id = UVR_KIM_VOCAL_2_ID,
        kind = RecognitionModelKind.PROCESS_VOCAL_MDX_KIM2,
        categories = setOf(RecognitionModelCategory.AUDIO_PROCESS),
        titleZh = "UVR Kim Vocal 2 高清人声提取",
        titleEn = "UVR Kim Vocal 2 Pro Vocal Extract",
        specialtyZh = "63.7MB 经典旗舰 44.1kHz 立体声人声分离 · 更高频宽与更低伴奏渗漏，适合母带级清唱提取与后续转歌声",
        specialtyEn = "63.7MB flagship 44.1kHz stereo vocal separator · Higher bandwidth & lower bleed for studio-grade acapella extraction",
        sizeLabel = "63.7 MB",
        licenseLabel = "MIT",
        primaryUrl = "https://github.com/TRvlvr/model_repo/releases/download/all_public_uvr_models/Kim_Vocal_2.onnx",
        mirrorUrl = "",
        fileName = "Kim_Vocal_2.onnx",
        recommended = false
    )

    val allModels: List<RecognitionModelSpec> = listOf(
        swiftF0,
        basicPitch,
        crepeTiny,
        pesto,
        fcpe,
        senseVoiceSmallInt8,
        paraformerZhSmall,
        gtcrnSimple,
        dpdfNet48Hr,
        uvrReverbHq,
        uvrKuielabVocals,
        uvrKimVocal2
    )

    fun specFor(id: String): RecognitionModelSpec? =
        allModels.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) }

    fun specForKind(kind: RecognitionModelKind): RecognitionModelSpec =
        allModels.first { it.kind == kind }

    fun modelsForCategory(category: RecognitionModelCategory?): List<RecognitionModelSpec> =
        if (category == null) allModels else allModels.filter { category in it.categories }

    fun categoryTitle(category: RecognitionModelCategory, isZh: Boolean): String = when (category) {
        RecognitionModelCategory.MIDI -> if (isZh) "转 MIDI" else "Audio-to-MIDI"
        RecognitionModelCategory.VOCAL_PITCH -> if (isZh) "人声音高" else "Vocal Pitch"
        RecognitionModelCategory.LYRICS -> if (isZh) "离线歌词" else "Offline Lyrics"
        RecognitionModelCategory.AUDIO_PROCESS -> if (isZh) "音频处理" else "Audio Process"
    }

    fun taskTitle(task: AudioProcessTask, isZh: Boolean): String = when (task) {
        AudioProcessTask.DENOISE -> if (isZh) "神经降噪" else "Neural Denoise"
        AudioProcessTask.DEREVERB -> if (isZh) "立体声去混响" else "Stereo De-Reverb"
        AudioProcessTask.VOCAL_EXTRACT -> if (isZh) "人声提取" else "Vocal Extraction"
    }

    fun describeMidiAlgorithm(algorithm: AudioToMidiAlgorithm): RecognitionAlgorithmInfo = when (algorithm) {
        AudioToMidiAlgorithm.BUILTIN_YIN_VITERBI -> RecognitionAlgorithmInfo(
            titleZh = "内置 YIN + Viterbi（零下载）",
            titleEn = "Built-in YIN + Viterbi (Zero-Download)",
            specialtyZh = "纯 C++ 实时 DSP 基频追踪 · 零下载瞬间启动，适合清唱人声、笛子、提琴等单音旋律，带连音与防八度跳变保护",
            specialtyEn = "Pure C++ DSP pitch tracker · Instant zero-download startup for monophonic vocals & solo leads with legato & octave guard",
            badgeZh = "内置 · 单音",
            badgeEn = "Built-in · Mono",
            requiredModelKind = null
        )
        AudioToMidiAlgorithm.ONNX_BASIC_PITCH -> RecognitionAlgorithmInfo(
            titleZh = "Spotify Basic Pitch（225KB 复音）",
            titleEn = "Spotify Basic Pitch (225KB Poly)",
            specialtyZh = "Apache-2.0 复音神经转录模型 · 可同时识别多声部和弦（钢琴、吉他、弦乐、合成器垫音），单音与复音通吃",
            specialtyEn = "Apache-2.0 polyphonic neural transcriber · Captures chords & multi-voice instruments (piano, guitar, strings, synths)",
            badgeZh = "本地 ONNX · 复音和弦",
            badgeEn = "Local ONNX · Polyphonic",
            requiredModelKind = RecognitionModelKind.MIDI_BASIC_PITCH
        )
        AudioToMidiAlgorithm.ONNX_SWIFT_F0 -> RecognitionAlgorithmInfo(
            titleZh = "SwiftF0 神经网络（135KB）",
            titleEn = "SwiftF0 Neural F0 (135KB)",
            specialtyZh = "MIT 开源神经基频模型 · 面对气声、假声、弱混响与音色切换时抗八度翻转能力显著优于传统 DSP，推荐用于人声与单音主奏",
            specialtyEn = "MIT open-source neural F0 · Far stronger octave stability on breathy/falsetto/reverb singing & solo leads",
            badgeZh = "本地 ONNX · 高精单音",
            badgeEn = "Local ONNX · Pro Mono",
            requiredModelKind = RecognitionModelKind.PITCH_SWIFT_F0
        )
        AudioToMidiAlgorithm.ONNX_CREPE_TINY -> RecognitionAlgorithmInfo(
            titleZh = "CREPE-Tiny 卷积基频（1.87MB）",
            titleEn = "CREPE-Tiny CNN Pitch (1.87MB)",
            specialtyZh = "经典时域 CNN 10ms 细粒度基频追踪 · 音分分辨率极高，适合精准还原颤音、滑音与干净独奏旋律",
            specialtyEn = "Classic time-domain CNN 10ms pitch tracker · Fine cent resolution for clean vocals, vibrato & solo instruments",
            badgeZh = "本地 ONNX · 10ms 精追",
            badgeEn = "Local ONNX · 10ms CNN",
            requiredModelKind = RecognitionModelKind.PITCH_CREPE_TINY
        )
        AudioToMidiAlgorithm.ONNX_PESTO -> RecognitionAlgorithmInfo(
            titleZh = "PESTO 自监督抗噪基频（8.37MB）",
            titleEn = "PESTO Self-Supervised Pitch (8.37MB)",
            specialtyZh = "等变自监督神经基频模型 · 对气声、混响、轻微伴奏残留抗干扰更强，音高轨迹平滑稳定",
            specialtyEn = "Equivariant self-supervised neural F0 · Stronger resistance to reverb, breathiness & light backing bleed",
            badgeZh = "本地 ONNX · 抗混响",
            badgeEn = "Local ONNX · Reverb-Safe",
            requiredModelKind = RecognitionModelKind.PITCH_PESTO
        )
        AudioToMidiAlgorithm.ONNX_FCPE -> RecognitionAlgorithmInfo(
            titleZh = "FCPE 歌声语境基频（45.6MB）",
            titleEn = "FCPE Context-Aware F0 (45.6MB)",
            specialtyZh = "DiffSinger 生态旗舰歌声基频模型 · Transformer 上下文建模，应对复杂转音、弱声与戏剧性音域跨越表现顶尖",
            specialtyEn = "Flagship DiffSinger/SVC context-aware F0 · Transformer sequence tracking for complex runs & wide vocal ranges",
            badgeZh = "本地 ONNX · 旗舰单音",
            badgeEn = "Local ONNX · Flagship",
            requiredModelKind = RecognitionModelKind.PITCH_FCPE
        )
    }

    fun describeVocalPitchAlgorithm(algorithm: AudioToVocalPitchAlgorithm): RecognitionAlgorithmInfo = when (algorithm) {
        AudioToVocalPitchAlgorithm.BUILTIN_YIN_VITERBI -> RecognitionAlgorithmInfo(
            titleZh = "内置 YIN + Viterbi（零下载）",
            titleEn = "Built-in YIN + Viterbi (Zero-Download)",
            specialtyZh = "纯 C++ 歌声基频与 5 维表情分析 · 零下载极速运行，支持同句连音不断裂与胸/假声八度保护",
            specialtyEn = "Pure C++ vocal pitch & 5-lane expression · Instant offline analysis with phrase legato & register octave stability",
            badgeZh = "内置 · 极速",
            badgeEn = "Built-in · Fast",
            requiredModelKind = null
        )
        AudioToVocalPitchAlgorithm.ONNX_SWIFT_F0 -> RecognitionAlgorithmInfo(
            titleZh = "SwiftF0 神经基频 + 5维表情（推荐）",
            titleEn = "SwiftF0 Neural F0 + Expression (Rec.)",
            specialtyZh = "SwiftF0 神经网络高精度音高 + C++ 多频段连音切分与 5 维表情提取 · 显著减少真假声、气声切换错八度问题",
            specialtyEn = "SwiftF0 neural F0 + C++ multi-band legato segmentation & 5-lane expression · Eliminates chest/falsetto octave jumps",
            badgeZh = "本地 ONNX · 抗跳八度",
            badgeEn = "Local ONNX · Octave-Safe",
            requiredModelKind = RecognitionModelKind.PITCH_SWIFT_F0
        )
        AudioToVocalPitchAlgorithm.ONNX_CREPE_TINY -> RecognitionAlgorithmInfo(
            titleZh = "CREPE-Tiny 10ms 基频 + 5维表情",
            titleEn = "CREPE-Tiny 10ms F0 + Expression",
            specialtyZh = "1.87MB 时域 CNN 10ms 帧率精准捕捉颤音与弯音细节，结合 C++ 连音切分输出平滑人声曲线",
            specialtyEn = "1.87MB CNN at 10ms resolution capturing fine vibrato & pitch bends paired with C++ legato segmentation",
            badgeZh = "本地 ONNX · 细腻颤音",
            badgeEn = "Local ONNX · Fine Vibrato",
            requiredModelKind = RecognitionModelKind.PITCH_CREPE_TINY
        )
        AudioToVocalPitchAlgorithm.ONNX_PESTO -> RecognitionAlgorithmInfo(
            titleZh = "PESTO 抗混响基频 + 5维表情",
            titleEn = "PESTO Noise-Robust F0 + Expression",
            specialtyZh = "8.37MB 自监督神经基频模型 · 适合含轻微混响、气声或人声提取后存在少量伴奏残留的歌声片段",
            specialtyEn = "8.37MB self-supervised F0 · Ideal for vocals with mild reverb, breathiness or residual backing bleed",
            badgeZh = "本地 ONNX · 抗干扰",
            badgeEn = "Local ONNX · Robust",
            requiredModelKind = RecognitionModelKind.PITCH_PESTO
        )
        AudioToVocalPitchAlgorithm.ONNX_FCPE -> RecognitionAlgorithmInfo(
            titleZh = "FCPE 旗舰歌声基频 + 5维表情",
            titleEn = "FCPE Flagship Vocal F0 + Expression",
            specialtyZh = "45.6MB 歌声专用 Transformer 基频提取 · 对高音假声、连续转音与长句滑音还原度最高",
            specialtyEn = "45.6MB singing-specialized Transformer F0 · Top accuracy on high falsetto, melisma runs & expressive phrases",
            badgeZh = "本地 ONNX · 歌声旗舰",
            badgeEn = "Local ONNX · Singing Pro",
            requiredModelKind = RecognitionModelKind.PITCH_FCPE
        )
    }

    fun describeLyricsAlgorithm(algorithm: VocalLyricsAlgorithm): RecognitionAlgorithmInfo = when (algorithm) {
        VocalLyricsAlgorithm.NONE -> RecognitionAlgorithmInfo(
            titleZh = "不识别歌词（填充默认 \"a\"）",
            titleEn = "No Lyrics (Fill Default \"a\")",
            specialtyZh = "跳过歌词识别，所有音符填入默认元音 \"a\"，最省耗时，适合后续手动填词或纯哼唱轨",
            specialtyEn = "Skips lyrics recognition and fills \"a\" on every note; fastest mode for manual lyric entry or vocalize tracks",
            badgeZh = "跳过",
            badgeEn = "Off",
            requiredModelKind = null
        )
        VocalLyricsAlgorithm.LOCAL_SENSEVOICE_ONNX -> RecognitionAlgorithmInfo(
            titleZh = "本地 SenseVoice-Small（多语种离线）",
            titleEn = "Local SenseVoice-Small (Multilingual)",
            specialtyZh = "端侧 ONNX INT8 多语种歌词识别（中/英/日/韩/粤）+ CTC 帧级时间戳精准贴合音符，完全离线免 API 费用",
            specialtyEn = "On-device INT8 multilingual lyrics (ZH/EN/JA/KO/YUE) + CTC frame timestamp note alignment, 100% offline & free",
            badgeZh = "本地 ONNX · 多语种",
            badgeEn = "Local ONNX · Multi",
            requiredModelKind = RecognitionModelKind.LYRICS_SENSEVOICE
        )
        VocalLyricsAlgorithm.LOCAL_PARAFORMER_ZH_ONNX -> RecognitionAlgorithmInfo(
            titleZh = "本地 Paraformer-ZH（轻量中文离线）",
            titleEn = "Local Paraformer-ZH (Lite Chinese)",
            specialtyZh = "74.3MB 轻量非自回归中文/中英混合 ASR + CIF 逐字时间戳对齐，体积仅为 SenseVoice 一半，离线极速填词",
            specialtyEn = "74.3MB lite non-autoregressive Chinese/EN ASR + CIF timestamps, half the download size & fast offline alignment",
            badgeZh = "本地 ONNX · 轻量中文",
            badgeEn = "Local ONNX · Lite ZH",
            requiredModelKind = RecognitionModelKind.LYRICS_PARAFORMER_ZH
        )
        VocalLyricsAlgorithm.CLOUD_AI_MULTIMODAL -> RecognitionAlgorithmInfo(
            titleZh = "云端多模态 AI 听歌填词（BYOK）",
            titleEn = "Cloud Multimodal AI Lyrics (BYOK)",
            specialtyZh = "调用已配置的云端多模态大模型直接听音识词，对强伴奏、模糊吐字和复杂歌词语义纠错更强（需配置 API Key）",
            specialtyEn = "Uses your configured multimodal LLM API for lyric transcription with stronger semantic correction on dense mixes",
            badgeZh = "云端 API",
            badgeEn = "Cloud API",
            requiredModelKind = null
        )
    }

    fun describeAudioProcessAlgorithm(algorithm: AudioProcessAlgorithm): RecognitionAlgorithmInfo = when (algorithm) {
        AudioProcessAlgorithm.DENOISE_GTCRN -> RecognitionAlgorithmInfo(
            titleZh = "GTCRN 极速去噪（0.51MB · 16kHz）",
            titleEn = "GTCRN Fast Denoise (0.51MB · 16kHz)",
            specialtyZh = "超轻量流式人声降噪 · 快速消除环境底噪、风扇声与电流干扰，输出 48kHz WAV（适合语音与清唱预处理）",
            specialtyEn = "Ultra-light streaming denoiser · Quickly removes ambient noise, fans & hum, outputs 48kHz WAV for vocal prep",
            badgeZh = "降噪 · 极速",
            badgeEn = "Denoise · Fast",
            requiredModelKind = RecognitionModelKind.PROCESS_DENOISE_GTCRN
        )
        AudioProcessAlgorithm.DENOISE_DPDFNET48 -> RecognitionAlgorithmInfo(
            titleZh = "DPDFNet2 高清降噪（10.1MB · 48kHz）",
            titleEn = "DPDFNet2 Hi-Res Denoise (10.1MB · 48kHz)",
            specialtyZh = "原生 48kHz 全频带深度滤波降噪 · 完整保留人声高频空气感与泛音质感，适合高质量人声干声净化",
            specialtyEn = "Native 48kHz full-band deep filtering denoiser · Preserves vocal air & upper harmonics for studio-grade cleanup",
            badgeZh = "降噪 · 48kHz 高清",
            badgeEn = "Denoise · 48kHz HR",
            requiredModelKind = RecognitionModelKind.PROCESS_DENOISE_DPDFNET48
        )
        AudioProcessAlgorithm.DEREVERB_MDX_HQ -> RecognitionAlgorithmInfo(
            titleZh = "UVR Reverb HQ 去混响（63.7MB · 44.1kHz）",
            titleEn = "UVR Reverb HQ De-Reverb (63.7MB · 44.1kHz)",
            specialtyZh = "立体声 MDX-Net 高品质去混响 · 剥离房间反射与长混响尾音，输出清晰干声立体声 WAV",
            specialtyEn = "Stereo MDX-Net high-quality de-reverb · Strips room reflections & reverb tails into a dry stereo WAV",
            badgeZh = "去混响 · 立体声",
            badgeEn = "De-Reverb · Stereo",
            requiredModelKind = RecognitionModelKind.PROCESS_DEREVERB_MDX
        )
        AudioProcessAlgorithm.VOCAL_EXTRACT_KUIELAB -> RecognitionAlgorithmInfo(
            titleZh = "UVR KUIELab 轻量人声提取（28.3MB）",
            titleEn = "UVR KUIELab Lite Vocal Extract (28.3MB)",
            specialtyZh = "轻量 44.1kHz 立体声 MDX-Net 人声分离 · 速度更快、内存更友好，从完整混音中快速分离人声轨",
            specialtyEn = "Lite 44.1kHz stereo MDX-Net vocal separation · Faster & memory-friendly vocal isolation from full mixes",
            badgeZh = "提取人声 · 轻量",
            badgeEn = "Vocals · Lite",
            requiredModelKind = RecognitionModelKind.PROCESS_VOCAL_MDX_LITE
        )
        AudioProcessAlgorithm.VOCAL_EXTRACT_KIM2 -> RecognitionAlgorithmInfo(
            titleZh = "UVR Kim Vocal 2 旗舰人声提取（63.7MB）",
            titleEn = "UVR Kim Vocal 2 Pro Vocal Extract (63.7MB)",
            specialtyZh = "旗舰 44.1kHz 立体声人声分离 · 更宽高频响应与更低伴奏残留，提取高质量清唱用于转 MIDI / 转歌声",
            specialtyEn = "Flagship 44.1kHz stereo vocal extractor · Wider bandwidth & cleaner isolation ideal for Audio-to-Vocal prep",
            badgeZh = "提取人声 · 旗舰",
            badgeEn = "Vocals · Pro",
            requiredModelKind = RecognitionModelKind.PROCESS_VOCAL_MDX_KIM2
        )
    }

    fun midiAlgorithmTitle(algorithm: AudioToMidiAlgorithm, isZh: Boolean): String =
        describeMidiAlgorithm(algorithm).title(isZh)

    fun midiAlgorithmSpecialty(algorithm: AudioToMidiAlgorithm, isZh: Boolean): String =
        describeMidiAlgorithm(algorithm).specialty(isZh)

    fun vocalPitchAlgorithmTitle(algorithm: AudioToVocalPitchAlgorithm, isZh: Boolean): String =
        describeVocalPitchAlgorithm(algorithm).title(isZh)

    fun vocalPitchAlgorithmSpecialty(algorithm: AudioToVocalPitchAlgorithm, isZh: Boolean): String =
        describeVocalPitchAlgorithm(algorithm).specialty(isZh)

    fun lyricsAlgorithmTitle(algorithm: VocalLyricsAlgorithm, isZh: Boolean): String =
        describeLyricsAlgorithm(algorithm).title(isZh)

    fun lyricsAlgorithmSpecialty(algorithm: VocalLyricsAlgorithm, isZh: Boolean): String =
        describeLyricsAlgorithm(algorithm).specialty(isZh)

    fun audioProcessAlgorithmTitle(algorithm: AudioProcessAlgorithm, isZh: Boolean): String =
        describeAudioProcessAlgorithm(algorithm).title(isZh)

    fun audioProcessAlgorithmSpecialty(algorithm: AudioProcessAlgorithm, isZh: Boolean): String =
        describeAudioProcessAlgorithm(algorithm).specialty(isZh)
}
