package com.irideswave.model

import kotlin.random.Random

/**
 * Pure Kotlin domain schema for IridesWave DAW (Arrangement-first desktop architecture).
 */

enum class AppLanguage {
    ZH_CN,
    EN
}

enum class SurfaceSkin {
    MORANDI_DARK,      // ReveriePaint-inspired deep neutral graphite (#141416 / #1E1E22)
    MORANDI_LIGHT,     // ReveriePaint-inspired soft light studio (#F2F2F7 / #F7F7F9)
    MONET_DARK,        // Android 12+ Material You Wallpaper Dynamic Dark
    MONET_LIGHT,       // Android 12+ Material You Wallpaper Dynamic Light
    MIDNIGHT_OBSIDIAN, // Pure OLED obsidian dark
    WARM_ANALOG,       // Warm vintage studio bronze-grey
    WARM_PAPER         // Warm off-white atelier paper light
}

enum class AccentPreset(val primaryHex: Long, val secondaryHex: Long) {
    MORANDI_BLUE(0xFF879ED1, 0xFFA5B8E2),
    MORANDI_SAGE(0xFF86A89B, 0xFFA6C4B8),
    MORANDI_ROSE(0xFFC9909A, 0xFFE0B0B8),
    IRIDESCENT_TEAL(0xFF4BB8AC, 0xFF9F8FEF),
    ABLETON_AMBER(0xFFE8A44A, 0xFF6BAED6),
    CYBER_VIOLET(0xFFA78BFA, 0xFFE582B5)
}

/** Full-bleed workspace backdrop rendered beneath Liquid Glass surfaces. */
enum class WorkspaceBackdropPreset {
    NONE,            // 纯净实底
    AURORA_SOFT,     // 柔和极光
    STUDIO_MESH,     // 声学微栅
    MIDNIGHT_SILK,   // 静谧深海
    WARM_DUSK,       // 暖调余晖
    CUSTOM_GRADIENT, // 自定义双色渐变
    CUSTOM_IMAGE     // 自定义背景图
}

enum class TrackColorMode {
    FIXED,
    RANDOM_PALETTE
}

enum class TrackColorPalette(val swatches: List<Long>) {
    MORANDI(
        listOf(
            0xFF879ED1, // Periwinkle Blue
            0xFF88A89B, // Mist Sage
            0xFFC8929A, // Dusty Rose
            0xFFCBB590, // Warm Oat
            0xFFA596C4, // Fog Lavender
            0xFF7FA8B4, // Glacier Teal
            0xFFC99B84, // Terracotta Clay
            0xFF94A1B2  // Pewter Slate
        )
    ),
    VIVID_STUDIO(
        listOf(
            0xFFE06C75, 0xFF56B6C2, 0xFF98C379, 0xFFE5C07B,
            0xFFC678DD, 0xFF61AFEF, 0xFFD19A66, 0xFF2DD4BF
        )
    ),
    NORDIC_COOL(
        listOf(
            0xFF60A5FA, 0xFF818CF8, 0xFF38BDF8, 0xFF34D399,
            0xFF2DD4BF, 0xFF93C5FD, 0xFFA5B4FC, 0xFF6EE7B7
        )
    ),
    WARM_SUNSET(
        listOf(
            0xFFF08A7B, 0xFFE9A96B, 0xFFD9829D, 0xFFF2C57C,
            0xFFC784A9, 0xFFE27D60, 0xFFD49A89, 0xFFE5B887
        )
    ),
    NEON_CYBER(
        listOf(
            0xFF38BDF8, 0xFFA855F7, 0xFFEC4899, 0xFF2DD4BF,
            0xFFF59E0B, 0xFF6366F1, 0xFF10B981, 0xFFF43F5E
        )
    )
}

enum class GridSnap(val beats: Double, val label: String) {
    BEAT_1(1.0, "1/4"),
    EIGHTH_1_8(0.5, "1/8"),
    SIXTEENTH_1_16(0.25, "1/16"),
    THIRTY_SECOND_1_32(0.125, "1/32"),
    FREE(0.0, "∞")
}

enum class ClipGridSnap(val beats: Double, val label: String) {
    BAR_1(4.0, "1B"),
    BEAT_1(1.0, "1/4"),
    EIGHTH_1_8(0.5, "1/8"),
    SIXTEENTH_1_16(0.25, "1/16"),
    THIRTY_SECOND_1_32(0.125, "1/32"),
    FREE(0.0, "∞")
}

enum class TrackHeightMode(val rowDp: Int) {
    MICRO(28),
    COMPACT(68),
    STANDARD(92),
    LARGE(118)
}

enum class AnimationSpeed(val durationScale: Float) {
    SLOW(1.45f),
    NORMAL(1.0f),
    FAST(0.55f),
    OFF(0.0f)
}

enum class PianoSustainMode {
    HOLD,
    TOGGLE
}

enum class PianoAftertouchYTarget {
    CHANNEL_PRESSURE,
    POLY_AFTERTOUCH,
    CC1_MODULATION,
    CC74_BRIGHTNESS,
    OFF
}

enum class PianoAftertouchXTarget {
    PITCH_BEND_VIBRATO,
    CC1_VIBRATO,
    OFF
}

enum class ClipDoubleTapAction {
    TOGGLE_SELECT,
    CONTEXT_MENU,
    OPEN_PIANO_ROLL
}

enum class PlayheadFollowMode {
    PAGE_TURN,
    SMOOTH_FOLLOW,
    OFF
}

private val HEPTATONIC_WHITE_KEY_PCS = intArrayOf(0, 2, 4, 5, 7, 9, 11)
private val HEPTATONIC_WHITE_KEY_INDEX_BY_PC = intArrayOf(0, -1, 1, -1, 2, 3, -1, 4, -1, 5, -1, 6)

enum class ScaleType(val intervals: Set<Int>) {
    // 7-note Diatonic, Church Modes & Harmonic/Melodic scales
    MAJOR(setOf(0, 2, 4, 5, 7, 9, 11)),
    MINOR(setOf(0, 2, 3, 5, 7, 8, 10)),
    DORIAN(setOf(0, 2, 3, 5, 7, 9, 10)),
    PHRYGIAN(setOf(0, 1, 3, 5, 7, 8, 10)),
    LYDIAN(setOf(0, 2, 4, 6, 7, 9, 11)),
    MIXOLYDIAN(setOf(0, 2, 4, 5, 7, 9, 10)),
    LOCRIAN(setOf(0, 1, 3, 5, 6, 8, 10)),
    HARMONIC_MINOR(setOf(0, 2, 3, 5, 7, 8, 11)),
    MELODIC_MINOR(setOf(0, 2, 3, 5, 7, 9, 11)),
    HARMONIC_MAJOR(setOf(0, 2, 4, 5, 7, 8, 11)),
    PHRYGIAN_DOMINANT(setOf(0, 1, 4, 5, 7, 8, 10)),
    DOUBLE_HARMONIC(setOf(0, 1, 4, 5, 7, 8, 11)),

    // 5-note Pentatonic & East-Asian modes
    PENTATONIC_MAJOR(setOf(0, 2, 4, 7, 9)),
    PENTATONIC_MINOR(setOf(0, 3, 5, 7, 10)),
    PENTATONIC_SHANG(setOf(0, 2, 5, 7, 10)),
    PENTATONIC_JUE(setOf(0, 3, 5, 8, 10)),
    PENTATONIC_ZHI(setOf(0, 2, 5, 7, 9)),
    HIRAJOSHI(setOf(0, 2, 3, 7, 8)),
    IN_SEN(setOf(0, 1, 5, 7, 10)),

    // Blues, Symmetric & Chromatic
    BLUES(setOf(0, 3, 5, 6, 7, 10)),
    WHOLE_TONE(setOf(0, 2, 4, 6, 8, 10)),
    DIMINISHED_HW(setOf(0, 1, 3, 4, 6, 7, 9, 10)),
    CHROMATIC(setOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11));

    val orderedIntervals: List<Int> = intervals.sorted()
    val noteCount: Int get() = orderedIntervals.size
    val isMinorFlavor: Boolean
        get() = (3 in intervals && 4 !in intervals) || this == PHRYGIAN_DOMINANT || this == IN_SEN

    /**
     * Precomputed semitone offsets for the 7 piano white keys (C, D, E, F, G, A, B) for every root (0..11)
     * on 7-note (heptatonic) scales. Uses the minimum-travel order-preserving bijection so playing all
     * 7 white keys in any octave always produces all 7 distinct scale degrees in strictly ascending order.
     */
    private val heptatonicWhiteKeyOffsetsByRoot: Array<IntArray>? = if (orderedIntervals.size == 7) {
        Array(12) { root ->
            val scalePcs = orderedIntervals.map { (root + it) % 12 }.sorted()
            var bestShift = 0
            var bestSumAbs = Int.MAX_VALUE
            var bestMaxAbs = Int.MAX_VALUE
            var bestSumSq = Int.MAX_VALUE
            var bestMovedInScale = Int.MAX_VALUE
            val scaleSet = scalePcs.toHashSet()
            for (shift in -7..7) {
                var sumAbs = 0
                var maxAbs = 0
                var sumSq = 0
                var movedInScale = 0
                for (wi in 0 until 7) {
                    val m = wi + shift
                    val idx = Math.floorMod(m, 7)
                    val oct = Math.floorDiv(m, 7)
                    val target = scalePcs[idx] + oct * 12
                    val diff = target - HEPTATONIC_WHITE_KEY_PCS[wi]
                    val a = kotlin.math.abs(diff)
                    sumAbs += a
                    if (a > maxAbs) maxAbs = a
                    sumSq += diff * diff
                    if (diff != 0 && HEPTATONIC_WHITE_KEY_PCS[wi] in scaleSet) movedInScale++
                }
                val isBetter = when {
                    sumAbs != bestSumAbs -> sumAbs < bestSumAbs
                    maxAbs != bestMaxAbs -> maxAbs < bestMaxAbs
                    sumSq != bestSumSq -> sumSq < bestSumSq
                    movedInScale != bestMovedInScale -> movedInScale < bestMovedInScale
                    kotlin.math.abs(shift) != kotlin.math.abs(bestShift) -> kotlin.math.abs(shift) < kotlin.math.abs(bestShift)
                    else -> shift > bestShift
                }
                if (isBetter) {
                    bestShift = shift
                    bestSumAbs = sumAbs
                    bestMaxAbs = maxAbs
                    bestSumSq = sumSq
                    bestMovedInScale = movedInScale
                }
            }
            IntArray(7) { wi ->
                val m = wi + bestShift
                val idx = Math.floorMod(m, 7)
                val oct = Math.floorDiv(m, 7)
                (scalePcs[idx] + oct * 12) - HEPTATONIC_WHITE_KEY_PCS[wi]
            }
        }
    } else null

    fun containsPitch(pitch: Int, rootSemitone: Int): Boolean {
        val rel = ((pitch % 12) - (rootSemitone % 12) + 12) % 12
        return rel in intervals
    }

    /**
     * Quantizes any MIDI pitch to the nearest pitch belonging to this scale.
     * For all 7-note (heptatonic) scales, the 7 white keys (C, D, E, F, G, A, B) map monotonically
     * 1-to-1 onto the 7 scale degrees in ascending order so every scale degree is reachable on the
     * white keys with no duplicates. Black keys and non-heptatonic scales snap to the nearest in-scale
     * pitch (preserving Lydian's characteristic natural 4th -> #4 upward snap).
     */
    fun snapToNearestInScale(pitch: Int, rootSemitone: Int): Int {
        val clamped = pitch.coerceIn(0, 127)
        val normRoot = ((rootSemitone % 12) + 12) % 12
        val pc = clamped % 12

        val whiteOffsets = heptatonicWhiteKeyOffsetsByRoot
        if (whiteOffsets != null) {
            val whiteIdx = HEPTATONIC_WHITE_KEY_INDEX_BY_PC[pc]
            if (whiteIdx >= 0) {
                val mapped = clamped + whiteOffsets[normRoot][whiteIdx]
                if (mapped in 0..127) return mapped
            }
        }

        if (containsPitch(clamped, normRoot)) return clamped
        val rel = (pc - normRoot + 12) % 12
        if (this == LYDIAN && rel == 5) {
            return if (clamped + 1 <= 127) clamped + 1 else clamped - 1
        }
        for (delta in 1..6) {
            val down = clamped - delta
            if (down >= 0 && containsPitch(down, normRoot)) return down
            val up = clamped + delta
            if (up <= 127 && containsPitch(up, normRoot)) return up
        }
        return clamped
    }
}

enum class GestureAction {
    NONE,
    UNDO,
    REDO,
    PLAY_STOP,
    TOGGLE_RECORD,
    TOGGLE_PIANO,
    TOGGLE_BOTTOM_DOCK,
    TOGGLE_BROWSER,
    TOGGLE_AI_ASSISTANT
}

enum class CountInSoundType {
    CLASSIC_CLICK,
    WOODBLOCK,
    SOFT_SINE,
    DIGITAL_BEEP
}

enum class EnvelopeParamType {
    PITCH_BEND,
    CLIP_GAIN,
    PAN,
    FILTER_CUTOFF,
    FILTER_RESO,
    WAVETABLE_MORPH,
    SEND_DELAY,
    SEND_REVERB,
    VOCAL_BREATH,
    VOCAL_GENDER,
    VOCAL_TENSION,
    VOCAL_VIBRATO,
    VOCAL_VIB_RATE,
    VOCAL_DYNAMICS
}

data class EnvelopePoint(
    val beat: Double,
    val value: Float // normalized 0.0..1.0
)

data class ClipEnvelopeLane(
    val param: EnvelopeParamType,
    val points: List<EnvelopePoint> = emptyList()
) {
    fun sampleAt(beat: Double): Float? {
        if (points.isEmpty()) return null
        val sorted = points.sortedBy { it.beat }
        if (beat < sorted.first().beat - 1e-6) return null
        if (beat >= sorted.last().beat) return sorted.last().value
        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (beat >= a.beat && beat <= b.beat) {
                val span = b.beat - a.beat
                if (span <= 1e-6) return b.value
                val t = ((beat - a.beat) / span).toFloat().coerceIn(0f, 1f)
                return a.value + (b.value - a.value) * t
            }
        }
        return sorted.last().value
    }
}

enum class TrackType {
    MIDI,
    AUDIO,
    VOCAL,
    GROUP
}

enum class AppScreenOrientation {
    AUTO,
    LANDSCAPE,
    PORTRAIT
}

enum class RackLayoutOrientation {
    AUTO,
    HORIZONTAL,
    VERTICAL
}

enum class ClipNotePreviewColorMode {
    FOLLOW_CLIP,
    WHITE
}

enum class DeviceBackend {
    BUILTIN_WAVETABLE_AAP,
    BUILTIN_INSTRUMENT,
    REMOTE_AAP_PLUGIN,
    BUILTIN_FX,
    LOCAL_CLAP_PLUGIN,
    REMOTE_LAN_BRIDGE,
    OPENUTAU_VOCAL
}

enum class AudioInputChannelMode {
    MONO_SUM,
    LEFT_ONLY,
    RIGHT_ONLY,
    STEREO
}

data class AudioDeviceOption(
    val id: Int,
    val name: String,
    val typeLabel: String,
    val maxChannels: Int,
    val isInput: Boolean
)

data class WorkspaceLayoutConfig(
    val trackHeaderWidthDp: Float = 246f,     // Drag-resizable 140..420 dp
    val trackHeaderCollapsed: Boolean = false, // Collapses track header rail inward for portrait phones
    val resourceBrowserWidthDp: Float = 216f, // Drag-resizable 160..340 dp
    val bottomPanelRatio: Float = 0.38f,      // Drag-resizable 0.15..1.00 of workspace height (1.0 covers tracks!)
    val deviceRackPanelRatio: Float = 0.36f,  // Independent saved height ratio for Device Rack tab
    val pianoRollPanelRatio: Float = 0.48f,   // Independent saved height ratio for Piano Roll / Audio Editor tab
    val velocityLaneHeightDp: Float = 56f,    // Drag-resizable 28..180 dp inside Piano Roll
    val pianoHeightDp: Float = 210f,          // Drag-resizable 120..760 dp bottom sheet keyboard
    val pianoWhiteKeyCount: Int = 16,         // Adjustable 10..28 visible white keys
    val pianoDualRow: Boolean = false,        // Dual stacked piano rows (independent octaves!)
    val showResourceBrowser: Boolean = true,
    val showAiAssistant: Boolean = false,
    val showBottomDock: Boolean = true,
    val showKeyboardDock: Boolean = false,
    val showInfoBar: Boolean = true,
    val showMixerPanSliders: Boolean = true,
    val showStereoMeters: Boolean = true
)

enum class WaveformStyle {
    IRIDES_GLOW,
    CLASSIC_FILL,
    BARS,
    HOLLOW_LINE
}

enum class WaveformDetail(val maxPoints: Int) {
    LOW(512),
    MEDIUM(1536),
    HIGH(4096),
    ULTRA(12288)
}

/**
 * Trademark-safe Elastic Time-Stretch & Pitch Processing Mode ("FlexSync / 弹性时值"):
 *  - BEAT_SLICE: Rhythmic short-grain Hanning overlap-add preserving pitch & drum transients.
 *  - TONAL_SMOOTH: Long-grain cross-correlated WSOLA time-stretch for pads, chords & melodic instruments.
 *  - VOCAL_STUDIO: Pitch-synchronous WSOLA phase-coherent vocal time-stretch (zero stutter / phase-cancel on singing).
 *  - REPITCH: Classic analog tape/vinyl speed-coupled pitch & tempo sync (zero granular artifacts).
 */
enum class FlexSyncMode {
    BEAT_SLICE,
    TONAL_SMOOTH,
    VOCAL_STUDIO,
    REPITCH
}

data class FlexMarker(
    val sourceSec: Double,
    val targetBeat: Double // Beat offset relative to clip.startBeat
)

enum class LlmApiProtocol(val displayName: String, val shortBadge: String) {
    OPENAI_COMPLETIONS("OpenAI Chat Completions", "OpenAI"),
    OPENAI_RESPONSES("OpenAI Responses", "Responses"),
    ANTHROPIC_MESSAGES("Anthropic Messages", "Anthropic"),
    GOOGLE_GEMINI("Google Gemini API", "Gemini")
}

/**
 * Controls reasoning token budget & prompt verbosity to keep per-turn API cost low.
 */
enum class AiThinkingMode(val budgetTokens: Int, val openAiEffort: String) {
    ECONOMY(0, "minimal"),
    BALANCED(1024, "low"),
    DEEP(4096, "high")
}

data class AiUsageStats(
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val reasoningTokens: Int = 0,
    val cachedTokens: Int = 0,
    val totalTokens: Int = promptTokens + completionTokens,
    val isEstimated: Boolean = false,
    val elapsedMs: Long = 0L,
    val tokensPerSec: Double = 0.0,
    val costUsd: Double? = null,
    val costCny: Double? = null
)

data class ProviderBalanceInfo(
    val displayText: String,
    val detail: String? = null,
    val fetchedAtMs: Long = System.currentTimeMillis()
)

/**
 * Compact serializable representation of an Irides Assistant plan version (persisted inside `.irides`
 * and standalone session backup without heavy binary media blobs or redundant project snapshots).
 */
data class SavedAiPlanVersion(
    val id: Long = 0L,
    val timestampMs: Long = 0L,
    val providerName: String = "",
    val modelId: String = "",
    val thinkingText: String = "",
    val rawText: String = "",
    val error: String? = null,
    val usage: AiUsageStats = AiUsageStats(),
    val isApplied: Boolean = false
)

data class SavedAiChatMessage(
    val id: Long = 0L,
    val isUser: Boolean = false,
    val timestampMs: Long = 0L,
    val text: String = "",
    val audioAttachedSec: Double? = null,
    val attachmentLabels: List<String> = emptyList(),
    val versions: List<SavedAiPlanVersion> = emptyList(),
    val activeVersionIndex: Int = 0
)

/**
 * Complete `.irides` project file payload combining the live DawProjectModel with
 * optional persisted AI chat history and compact Undo/Redo edit history.
 */
data class ProjectBundle(
    val project: DawProjectModel,
    val aiChatHistory: List<SavedAiChatMessage> = emptyList(),
    val editHistory: List<HistoryEntry> = emptyList(),
    val editHistoryCursor: Int = 0
)

/**
 * Reference per-1M token pricing table (USD, converted to CNY at 7.25 for display)
 * plus optional user-configured overrides on LlmProviderProfile.
 */
object LlmPricingCatalog {
    const val USD_TO_CNY = 7.25

    data class ModelRate(val inputPer1MUsd: Double, val outputPer1MUsd: Double)

    fun resolveRate(modelId: String, profile: LlmProviderProfile? = null): ModelRate? {
        if (profile != null && !profile.requiresApiKey) {
            return ModelRate(0.0, 0.0)
        }
        val m = modelId.lowercase()
        return when {
            m.contains("deepseek-reasoner") || m.contains("deepseek-r1") -> ModelRate(0.55, 2.19)
            m.contains("deepseek-chat") || m.contains("deepseek-v3") -> ModelRate(0.27, 1.10)
            m.contains("gemini-2.5-flash-lite") || m.contains("flash-lite") -> ModelRate(0.10, 0.40)
            m.contains("gemini-2.5-flash") || m.contains("gemini-2.0-flash") -> ModelRate(0.30, 2.50)
            m.contains("gemini-2.5-pro") || m.contains("gemini-3") || m.contains("hydrogen") || m.contains("gemini-pro") -> ModelRate(1.25, 10.0)
            m.contains("gpt-4.1-nano") -> ModelRate(0.10, 0.40)
            m.contains("gpt-4.1-mini") || m.contains("gpt-4o-mini") -> ModelRate(0.40, 1.60)
            m.contains("gpt-4.1") || m.contains("gpt-4o") -> ModelRate(2.00, 8.00)
            m.contains("o4-mini") || m.contains("o3-mini") -> ModelRate(1.10, 4.40)
            m.contains("o3") || m.contains("o1") -> ModelRate(2.00, 8.00)
            m.contains("claude-3-5-haiku") || m.contains("claude-haiku") -> ModelRate(0.80, 4.00)
            m.contains("claude-opus") -> ModelRate(15.0, 75.0)
            m.contains("claude-sonnet") || m.contains("claude-3-7") || m.contains("claude-3-5") -> ModelRate(3.00, 15.0)
            m.contains("kimi") || m.contains("moonshot") -> ModelRate(0.60, 2.50)
            m.contains("qwen") -> ModelRate(0.35, 1.20)
            else -> null
        }
    }

    fun computeCostUsd(
        modelId: String,
        promptTokens: Int,
        completionTokens: Int,
        profile: LlmProviderProfile? = null,
        cachedTokens: Int = 0
    ): Double? {
        val rate = resolveRate(modelId, profile) ?: return null
        val safeCached = cachedTokens.coerceIn(0, promptTokens.coerceAtLeast(0))
        val uncachedPrompt = (promptTokens - safeCached).coerceAtLeast(0)
        val m = modelId.lowercase()
        val cacheMultiplier = when {
            m.contains("deepseek") || m.contains("claude") || m.contains("gemini") -> 0.10
            else -> 0.25
        }
        return (uncachedPrompt / 1_000_000.0) * rate.inputPer1MUsd +
            (safeCached / 1_000_000.0) * rate.inputPer1MUsd * cacheMultiplier +
            (completionTokens / 1_000_000.0) * rate.outputPer1MUsd
    }

    fun estimateTokens(text: String): Int {
        if (text.isEmpty()) return 0
        var cjk = 0
        var other = 0
        for (ch in text) {
            if (ch.code >= 0x2E80) cjk++ else other++
        }
        return ((cjk / 1.5) + (other / 3.8)).toInt().coerceAtLeast(1)
    }
}

/**
 * One independent LLM Provider profile (DSH-style isolated credentials, base URL, protocol, and model list).
 * Switching providers NEVER shares or leaks API keys or overwrites another provider's settings.
 */
data class LlmProviderProfile(
    val id: String,
    val displayName: String,
    val protocol: LlmApiProtocol = LlmApiProtocol.OPENAI_COMPLETIONS,
    val baseUrl: String,
    val apiKey: String = "",
    val models: List<String> = emptyList(),
    val isCustom: Boolean = false,
    val requiresApiKey: Boolean = true
) {
    val cleanApiKey: String
        get() = apiKey
            .replace("\r", "")
            .replace("\n", "")
            .trim()
            .removePrefix("Bearer ")
            .removePrefix("bearer ")
            .trim()

    val isReady: Boolean
        get() = baseUrl.isNotBlank() && (!requiresApiKey || cleanApiKey.isNotBlank())
}

object LlmProviderCatalog {
    val builtInTemplates: List<LlmProviderProfile> = listOf(
        LlmProviderProfile(
            id = "deepseek",
            displayName = "DeepSeek",
            protocol = LlmApiProtocol.OPENAI_COMPLETIONS,
            baseUrl = "https://api.deepseek.com",
            models = listOf("deepseek-chat", "deepseek-reasoner")
        ),
        LlmProviderProfile(
            id = "openai",
            displayName = "OpenAI",
            protocol = LlmApiProtocol.OPENAI_COMPLETIONS,
            baseUrl = "https://api.openai.com/v1",
            models = listOf("gpt-4.1-mini", "gpt-4.1", "o4-mini")
        ),
        LlmProviderProfile(
            id = "anthropic",
            displayName = "Anthropic",
            protocol = LlmApiProtocol.ANTHROPIC_MESSAGES,
            baseUrl = "https://api.anthropic.com",
            models = listOf("claude-sonnet-4-20250514", "claude-3-7-sonnet-20250219")
        ),
        LlmProviderProfile(
            id = "gemini",
            displayName = "Google Gemini",
            protocol = LlmApiProtocol.GOOGLE_GEMINI,
            baseUrl = "https://generativelanguage.googleapis.com/v1beta",
            models = listOf("gemini-2.5-flash", "gemini-2.5-pro")
        ),
        LlmProviderProfile(
            id = "openrouter",
            displayName = "OpenRouter",
            protocol = LlmApiProtocol.OPENAI_COMPLETIONS,
            baseUrl = "https://openrouter.ai/api/v1",
            models = listOf("anthropic/claude-sonnet-4", "google/gemini-2.5-pro", "deepseek/deepseek-chat-v3-0324")
        ),
        LlmProviderProfile(
            id = "siliconflow",
            displayName = "SiliconFlow",
            protocol = LlmApiProtocol.OPENAI_COMPLETIONS,
            baseUrl = "https://api.siliconflow.cn/v1",
            models = listOf("deepseek-ai/DeepSeek-V3", "deepseek-ai/DeepSeek-R1", "Qwen/Qwen2.5-72B-Instruct")
        ),
        LlmProviderProfile(
            id = "moonshot",
            displayName = "Kimi (Moonshot)",
            protocol = LlmApiProtocol.OPENAI_COMPLETIONS,
            baseUrl = "https://api.moonshot.cn/v1",
            models = listOf("kimi-k2-0711-preview", "moonshot-v1-8k")
        ),
        LlmProviderProfile(
            id = "ollama",
            displayName = "Ollama Local",
            protocol = LlmApiProtocol.OPENAI_COMPLETIONS,
            baseUrl = "http://192.168.1.2:11434/v1",
            models = listOf("qwen2.5:14b", "deepseek-r1:14b"),
            requiresApiKey = false
        )
    )

    fun defaultInitialProviders(): List<LlmProviderProfile> = listOf(
        builtInTemplates.first { it.id == "deepseek" }
    )
}

/**
 * Pure URL resolver shared by both Settings live endpoint preview and the OkHttp client.
 * Handles bare relay domains (e.g. https://relay.example.com -> /v1/chat/completions),
 * versioned paths (/v1, /v1beta/openai, /api/v3, /compatible-mode/v1), and exact-URL `#` override.
 */
object LlmEndpointResolver {
    fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.replace("\r", "").replace("\n", "").trim()
        if (trimmed.isEmpty()) return ""
        val withScheme = when {
            trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("localhost", ignoreCase = true) ||
                trimmed.startsWith("127.") ||
                trimmed.startsWith("192.168.") ||
                trimmed.startsWith("10.") -> "http://$trimmed"
            else -> "https://$trimmed"
        }
        return withScheme
    }

    private fun extractPath(url: String): String {
        val schemeIdx = url.indexOf("://")
        val afterHost = if (schemeIdx >= 0) url.indexOf('/', schemeIdx + 3) else url.indexOf('/')
        return if (afterHost < 0) "" else url.substring(afterHost).trimEnd('/')
    }

    private fun hasExplicitApiVersionOrSuffix(path: String): Boolean {
        val lower = path.lowercase()
        if (lower.isEmpty()) return false
        return lower.endsWith("/v1") ||
            lower.endsWith("/v2") ||
            lower.endsWith("/v3") ||
            lower.endsWith("/v4") ||
            lower.endsWith("/v1beta") ||
            lower.endsWith("/openai") ||
            lower.contains("/v1/") ||
            lower.contains("/v1beta/") ||
            lower.contains("/api/v") ||
            lower.contains("/compatible-mode")
    }

    fun resolveRequestUrl(baseUrl: String, protocol: LlmApiProtocol, modelId: String): String {
        val norm = normalizeBaseUrl(baseUrl)
        if (norm.isBlank()) return ""
        // Trailing '#' forces exact verbatim endpoint (OpenAI-client / Cherry Studio convention)
        if (norm.endsWith("#")) return norm.dropLast(1).trimEnd('/')
        val clean = norm.trimEnd('/')
        val path = extractPath(clean)
        val lower = clean.lowercase()

        return when (protocol) {
            LlmApiProtocol.OPENAI_COMPLETIONS -> when {
                lower.endsWith("/chat/completions") -> clean
                hasExplicitApiVersionOrSuffix(path) -> "$clean/chat/completions"
                path.isEmpty() -> "$clean/v1/chat/completions"
                else -> "$clean/v1/chat/completions"
            }
            LlmApiProtocol.OPENAI_RESPONSES -> when {
                lower.endsWith("/responses") -> clean
                hasExplicitApiVersionOrSuffix(path) -> "$clean/responses"
                else -> "$clean/v1/responses"
            }
            LlmApiProtocol.ANTHROPIC_MESSAGES -> when {
                lower.endsWith("/messages") -> clean
                lower.endsWith("/v1") -> "$clean/messages"
                else -> "$clean/v1/messages"
            }
            LlmApiProtocol.GOOGLE_GEMINI -> {
                val safeModel = modelId.trim().removePrefix("models/").ifBlank { "gemini-2.5-flash" }
                when {
                    lower.contains(":generatecontent") -> clean
                    lower.endsWith("/models") -> "$clean/$safeModel:generateContent"
                    hasExplicitApiVersionOrSuffix(path) -> "$clean/models/$safeModel:generateContent"
                    else -> "$clean/v1beta/models/$safeModel:generateContent"
                }
            }
        }
    }

    fun resolveModelsListUrl(baseUrl: String, protocol: LlmApiProtocol): String {
        val norm = normalizeBaseUrl(baseUrl)
        if (norm.isBlank()) return ""
        val clean = norm.removeSuffix("#").trimEnd('/')
        val lower = clean.lowercase()
        val stripped = clean
            .replace(Regex("/chat/completions$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("/responses$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("/messages$", RegexOption.IGNORE_CASE), "")
            .trimEnd('/')
        val path = extractPath(stripped)
        return when (protocol) {
            LlmApiProtocol.OPENAI_COMPLETIONS, LlmApiProtocol.OPENAI_RESPONSES -> when {
                lower.endsWith("/models") -> clean
                hasExplicitApiVersionOrSuffix(path) -> "$stripped/models"
                else -> "$stripped/v1/models"
            }
            LlmApiProtocol.ANTHROPIC_MESSAGES -> when {
                lower.endsWith("/models") -> clean
                stripped.lowercase().endsWith("/v1") -> "$stripped/models"
                else -> "$stripped/v1/models"
            }
            LlmApiProtocol.GOOGLE_GEMINI -> when {
                lower.endsWith("/models") -> clean
                hasExplicitApiVersionOrSuffix(path) -> "$stripped/models"
                else -> "$stripped/v1beta/models"
            }
        }
    }
}

data class AiApiConfig(
    val enabled: Boolean = true,
    val activeProviderId: String = "deepseek",
    val activeModelId: String = "deepseek-chat",
    val temperature: Float = 0.7f,
    val thinkingMode: AiThinkingMode = AiThinkingMode.BALANCED,
    val autoNameProject: Boolean = false,
    val enableAudioInput: Boolean = false,
    val providers: List<LlmProviderProfile> = LlmProviderCatalog.defaultInitialProviders()
) {
    val activeProvider: LlmProviderProfile?
        get() = providers.firstOrNull { it.id == activeProviderId }
            ?: providers.firstOrNull { it.isReady }
            ?: providers.firstOrNull()

    val resolvedModelId: String
        get() {
            val prov = activeProvider ?: return activeModelId
            return when {
                activeModelId.isNotBlank() && (prov.models.isEmpty() || activeModelId in prov.models) -> activeModelId
                prov.models.isNotEmpty() -> prov.models.first()
                else -> activeModelId
            }
        }

    val isConfigured: Boolean
        get() {
            val p = activeProvider ?: return false
            return p.isReady && resolvedModelId.isNotBlank()
        }

    val readyProviders: List<LlmProviderProfile>
        get() = providers.filter { it.isReady && it.models.isNotEmpty() }
}

/**
 * Reusable AI arrangement skill (built-in preset or user-authored custom skill)
 * injected on demand into Irides Assistant's system prompt when toggled on.
 */
data class AiSkillModel(
    val id: String,
    val nameZh: String,
    val nameEn: String,
    val summaryZh: String = "",
    val summaryEn: String = "",
    val prompt: String = "",
    val isBuiltIn: Boolean = false
)

object DefaultAiSkills {
    val presets: List<AiSkillModel> = listOf(
        AiSkillModel(
            id = "skill_cpop_vocal",
            nameZh = "国风流行人声",
            nameEn = "C-Pop Vocal",
            summaryZh = "五声/流行和声 + 分段中文填词 + 细腻气声",
            summaryEn = "Pentatonic C-Pop chords + segmented Chinese lyrics + vocal breath",
            prompt = "Style Skill [C-Pop Vocal]: Favor emotional pentatonic / 4-5-3-6 / 6-4-5-1 progressions, poetic Chinese lyrics split into 2-4 bar vocal clips with natural breath rests, warm acoustic/guzheng/piano accompaniment, and subtle VOCAL_DYNAMICS & VOCAL_BREATH envelopes.",
            isBuiltIn = true
        ),
        AiSkillModel(
            id = "skill_anime_vocaloid",
            nameZh = "日系二次元 / VOCALOID",
            nameEn = "J-Pop / Anime",
            summaryZh = "王道 4-5-3-6 进行 + 高能摇滚鼓组 + 抓耳副歌",
            summaryEn = "Royal road 4-5-3-6 chords + energetic J-Rock drums + catchy chorus",
            prompt = "Style Skill [J-Pop / Anime]: Use energetic 140-175 BPM tempo, bright royal-road (IV-V-iii-vi) or IV-V-vi progressions, driving 8th-note bass, crisp rock drums with pre-chorus fills, and lively segmented vocal melodies with clear syllable phrasing.",
            isBuiltIn = true
        ),
        AiSkillModel(
            id = "skill_lofi_chill",
            nameZh = "Lo-Fi Chill 节拍",
            nameEn = "Lo-Fi Chill",
            summaryZh = "75-92 BPM 爵士七和弦 + 慵懒摇摆鼓组",
            summaryEn = "75-92 BPM jazzy 7th/9th chords + swung dusty groove",
            prompt = "Style Skill [Lo-Fi Chill]: Keep BPM 76-90, use lush maj7/min9/dom9 jazz voicings (ii-V-I-vi), mellow electric piano or nylon guitar, soft low-passed drums with subtle swing, and sparse warm sub bass.",
            isBuiltIn = true
        ),
        AiSkillModel(
            id = "skill_edm_future",
            nameZh = "现代电音 / Future Bass",
            nameEn = "EDM / Future Bass",
            summaryZh = "宽阔锯齿和弦 + 强冲击底鼓 + 滤波扫频",
            summaryEn = "Wide supersaw chords + punchy drums + filter sweep automation",
            prompt = "Style Skill [EDM / Future Bass]: Use 124-150 BPM, lush 7th/9th supersaw chord stacks, punchy kick/snare/hi-hat builds, sub-808 bass following chord roots, and expressive FILTER_CUTOFF / SEND_REVERB clip automation.",
            isBuiltIn = true
        ),
        AiSkillModel(
            id = "skill_vocal_tuning",
            nameZh = "歌声精修调教",
            nameEn = "Vocal Tuning Pro",
            summaryZh = "专注弯音滑音、强弱动态、气声与颤音包络",
            summaryEn = "Focus on expressive Pitch Bend, Dynamics, Breath & Vibrato",
            prompt = "Style Skill [Vocal Tuning Pro]: When editing vocal tracks, keep notes clean and musical, add subtle pitch scoops/slides via PITCH_BEND, phrase swells via VOCAL_DYNAMICS, gentle phrase-end air via VOCAL_BREATH, and sustained-note vibrato via VOCAL_VIBRATO.",
            isBuiltIn = true
        ),
        AiSkillModel(
            id = "skill_cinematic_orch",
            nameZh = "影视交响配乐",
            nameEn = "Cinematic Orch",
            summaryZh = "大动态弦乐铺底 + 铜管高潮 + 电影和声",
            summaryEn = "Wide cinematic strings + brass swells + modal harmony",
            prompt = "Style Skill [Cinematic Orchestra]: Use rich modal interchange progressions (i-bVI-bVII-i or I-bVI-bVII), layered strings/cello/piano/brass, wide voice-leading across octaves, and gradual dynamic builds.",
            isBuiltIn = true
        )
    )
}

data class DawSettingsModel(
    val language: AppLanguage = AppLanguage.ZH_CN,
    val surfaceSkin: SurfaceSkin = SurfaceSkin.MORANDI_DARK,
    val accentPreset: AccentPreset = AccentPreset.MORANDI_BLUE,
    val useDynamicMonetColor: Boolean = false,
    val customAccentColorHex: Long? = null,
    val glassOpacity: Float = 0.88f,          // 0.55..1.00 frosted glass surface translucency
    val glassGlowIntensity: Float = 0.38f,    // 0.0..1.0 liquid glass edge iridescent glow intensity
    val cornerRadiusScale: Float = 1.0f,      // 0.00..1.50 sharp 0dp square -> liquid pill
    val surfaceContrast: Float = 1.0f,        // 0.80..1.25 hairline border & panel separation
    val surfaceTintHue: Float = -1f,          // -1 = follow skin default; 0..360 custom base hue
    val surfaceTintStrength: Float = 0.0f,    // 0.0..1.0 custom base tint intensity
    val surfaceWarmth: Float = 0.0f,          // -1.0 cool .. 0.0 neutral .. +1.0 warm
    val surfaceBrightness: Float = 0.0f,      // -0.25 deeper OLED .. +0.25 brighter airy
    val accentSaturation: Float = 1.0f,       // 0.35 Morandi muted .. 1.0 studio .. 1.45 vivid neon
    val customSecondaryAccentHex: Long? = null,
    // Workspace backdrop (full-bleed studio backdrop beneath Liquid Glass surfaces)
    val backdropPreset: WorkspaceBackdropPreset = WorkspaceBackdropPreset.AURORA_SOFT,
    val customBackdropColor1Hex: Long = 0xFF1D2842L,
    val customBackdropColor2Hex: Long = 0xFF13151FL,
    val customBackdropImagePath: String = "",
    val backdropDimOpacity: Float = 0.45f,   // 0.0..0.85 backdrop dimming over gradient / image
    val backdropBlurDp: Float = 0f,          // 0f..36f direct gaussian blur radius for the backdrop
    val backdropSaturation: Float = 1.0f,    // 0.0..1.6 backdrop colour saturation
    val backdropScale: Float = 1.0f,         // 1.0..1.4 backdrop zoom / crop factor
    val paneGlassOpacity: Float = 0.84f,     // 0.25..1.0 interior base fill opacity of workspace panes
    val paneGlassBlurDp: Float = 16f,        // 0..32 interior frosted blur radius of workspace panes
    val uiScale: Float = 1.0f,                // 0.60..1.25 global UI zoom (density multiplier, popovers & dialogs included)
    val uiButtonScale: Float = 1.0f,          // 0.70..1.20 button size coefficient
    val uiSpacingScale: Float = 1.0f,         // 0.60..1.20 spacing / padding coefficient
    val animationSpeed: AnimationSpeed = AnimationSpeed.NORMAL,
    val trackColorMode: TrackColorMode = TrackColorMode.RANDOM_PALETTE,
    val fixedTrackColorHex: Long = 0xFF879ED1,
    val trackColorPalette: TrackColorPalette = TrackColorPalette.MORANDI,
    val clipNotePreviewColorMode: ClipNotePreviewColorMode = ClipNotePreviewColorMode.FOLLOW_CLIP,
    val pianoRollShowVocalWaveform: Boolean = true,
    val bufferMultiplier: Int = 2,
    val defaultGridSnap: GridSnap = GridSnap.SIXTEENTH_1_16,
    val clipGridSnap: ClipGridSnap = ClipGridSnap.BEAT_1,
    val clipSnapEnabled: Boolean = true,
    val noteSnapEnabled: Boolean = true,
    val snapSensitivity: Float = 0.75f,
    val trackHeightMode: TrackHeightMode = TrackHeightMode.STANDARD,
    val trackHeightDp: Float = 92f,           // Continuous free track height 24..150 dp (<=38dp = single-strip overview!)
    val playheadFollowMode: PlayheadFollowMode = PlayheadFollowMode.PAGE_TURN,
    val auditionNotesInPianoRoll: Boolean = true,
    val showKeyLabelsOnPiano: Boolean = true,
    val pianoSustainMode: PianoSustainMode = PianoSustainMode.HOLD,
    val pianoAftertouchEnabled: Boolean = false,
    val pianoAftertouchYTarget: PianoAftertouchYTarget = PianoAftertouchYTarget.CHANNEL_PRESSURE,
    val pianoAftertouchXTarget: PianoAftertouchXTarget = PianoAftertouchXTarget.PITCH_BEND_VIBRATO,
    val pianoVibratoRangeSemitones: Float = 0.75f,
    val pianoAftertouchSensitivity: Float = 1.0f,
    val clipDoubleTapAction: ClipDoubleTapAction = ClipDoubleTapAction.TOGGLE_SELECT,
    val trackDoubleTapAction: ClipDoubleTapAction = ClipDoubleTapAction.TOGGLE_SELECT,
    val pluginDoubleTapAction: ClipDoubleTapAction = ClipDoubleTapAction.TOGGLE_SELECT,
    val newClipLoopByDefault: Boolean = true,
    val showLyricsOnMidiClips: Boolean = true,
    val autoPauseAfterLastClip: Boolean = false,
    val twoFingerTapAction: GestureAction = GestureAction.UNDO,
    val threeFingerTapAction: GestureAction = GestureAction.REDO,
    val multiFingerSwipeAction: GestureAction = GestureAction.TOGGLE_PIANO,
    val fourFingerSwipeAction: GestureAction = GestureAction.TOGGLE_BOTTOM_DOCK,
    val audioOutputDeviceId: Int = 0, // 0 = System Default
    val audioInputDeviceId: Int = 0,  // 0 = System Default
    val audioInputChannelMode: AudioInputChannelMode = AudioInputChannelMode.MONO_SUM,
    val midiInputDeviceId: Int = -1,  // -1 = All MIDI Input Devices
    val midiInputChannel: Int = 0,    // 0 = Omni (All Channels 1-16), 1..16 = Specific Ch
    val countInBeats: Int = 4,
    val countInSoundType: CountInSoundType = CountInSoundType.CLASSIC_CLICK,
    val recordOverdub: Boolean = false,
    /** Metronome "only while recording" mode (linked to metronomeEnabled by the UI). */
    val recordOnlyMetronome: Boolean = false,
    /** When entering record while already playing, skip the count-in and start recording immediately. */
    val skipCountInWhenPlaying: Boolean = false,
    val maxUndoSteps: Int = 64,
    val maxProjectSnapshots: Int = 20,        // Git-style persistent project snapshots cap (5..100)
    val autoSaveEnabled: Boolean = true,
    val autoSaveIntervalSec: Int = 60,
    val launchDirectlyToStudio: Boolean = true,
    val lastOpenedProjectFileName: String = "",
    val includeSnapshotsInIrsp: Boolean = true,
    val defaultExportArtist: String = "",
    val defaultExportAlbum: String = "",
    val defaultExportCopyright: String = "",
    val waveformStyle: WaveformStyle = WaveformStyle.IRIDES_GLOW,
    val waveformDetail: WaveformDetail = WaveformDetail.HIGH,
    val resourceGroups: List<String> = listOf("Favorites", "Leads & Pads", "FX Rack"),
    val resourceGroupAssignments: Map<String, String> = emptyMap(),
    val resourceFavorites: Set<String> = emptySet(),
    val resourceCustomColors: Map<String, Long> = emptyMap(),
    val audioFolders: List<ProjectFolder> = emptyList(),
    val audioFolderAssignments: Map<String, String> = emptyMap(),
    val pluginNotes: Map<String, String> = emptyMap(),
    val lanBridgeHost: String = "",
    val lanBridgePort: Int = 24860,
    val remoteVocalServerEnabled: Boolean = false,
    val remoteVocalServerHost: String = "",
    val remoteVocalServerPort: Int = 24861,
    val diffSingerSteps: Int = 10,
    val audioToVocalExtractExpression: Boolean = true,
    val audioToVocalAutoLyrics: Boolean = false,
    val audioToVocalSplitClips: Boolean = true,
    val customStorageTreeUri: String = "",
    val customStorageDisplayLabel: String = "",
    val aiGeneratorToolsEnabled: Boolean = true,
    val aiSkills: List<AiSkillModel> = DefaultAiSkills.presets,
    val enabledAiSkillIds: Set<String> = emptySet(),
    val aiConfig: AiApiConfig = AiApiConfig(),
    val layout: WorkspaceLayoutConfig = WorkspaceLayoutConfig(),
    val autoEmbedAapGuiInRack: Boolean = false,
    val aapFreeWindowAllowOutsideTouch: Boolean = true,
    val aapMultiWindowEnabled: Boolean = true,
    val smoothReturnAndLoopScrollAnimation: Boolean = true,
    val independentDockHeights: Boolean = true,
    val unlimitedTrackLimit: Boolean = false,
    val defaultVocalVoicebankId: String = "",
    val defaultBlankProjectTrackType: TrackType = TrackType.MIDI,
    val screenOrientation: AppScreenOrientation = AppScreenOrientation.AUTO,
    val recordAudioMonitorEnabled: Boolean = false,
    // IDE-style dockable workspace (panel drag-out to floating windows, edge docking, tab groups)
    val enableDockingWorkspace: Boolean = true,
    val dockLayoutEncoded: String = "",
    val dockPresets: List<DockLayoutPreset> = emptyList(),
    val rackLayoutOrientation: RackLayoutOrientation = RackLayoutOrientation.AUTO
)

data class HardwareTrackLimitSpec(
    val recommendedMaxTracks: Int,
    val cpuCores: Int,
    val totalRamMb: Long,
    val tierLabelZh: String,
    val tierLabelEn: String
)

/**
 * Computes a hardware-adaptive recommended track count limit based on device CPU cores and RAM.
 * Users can override this protection via [DawSettingsModel.unlimitedTrackLimit] (with warning).
 */
object TrackLimitAdvisor {
    fun evaluate(cpuCores: Int, totalRamMb: Long): HardwareTrackLimitSpec {
        val cores = cpuCores.coerceAtLeast(1)
        val ramMb = totalRamMb.coerceAtLeast(0L)
        return when {
            cores >= 8 && ramMb >= 10_000L -> HardwareTrackLimitSpec(
                recommendedMaxTracks = 64,
                cpuCores = cores,
                totalRamMb = ramMb,
                tierLabelZh = "旗舰性能",
                tierLabelEn = "Flagship"
            )
            (cores >= 8 && ramMb >= 7_000L) || (cores >= 6 && ramMb >= 10_000L) -> HardwareTrackLimitSpec(
                recommendedMaxTracks = 48,
                cpuCores = cores,
                totalRamMb = ramMb,
                tierLabelZh = "高性能",
                tierLabelEn = "High Performance"
            )
            (cores >= 6 && ramMb >= 5_000L) || (cores >= 4 && ramMb >= 7_000L) -> HardwareTrackLimitSpec(
                recommendedMaxTracks = 32,
                cpuCores = cores,
                totalRamMb = ramMb,
                tierLabelZh = "均衡性能",
                tierLabelEn = "Balanced"
            )
            else -> HardwareTrackLimitSpec(
                recommendedMaxTracks = 24,
                cpuCores = cores,
                totalRamMb = ramMb,
                tierLabelZh = "轻量设备",
                tierLabelEn = "Compact Device"
            )
        }
    }

    /** Returns null when unlimited mode is enabled, or the active recommended track cap. */
    fun effectiveMaxTracks(settings: DawSettingsModel, recommendedMaxTracks: Int): Int? =
        if (settings.unlimitedTrackLimit) null else recommendedMaxTracks.coerceAtLeast(16)
}

object TrackColorResolver {
    fun resolveNewTrackColor(
        settings: DawSettingsModel,
        existingTrackColors: List<Long> = emptyList(),
        rng: Random = Random.Default
    ): Long {
        if (settings.trackColorMode == TrackColorMode.FIXED) {
            return settings.fixedTrackColorHex
        }
        val pool = settings.trackColorPalette.swatches
        val unused = pool.filterNot { it in existingTrackColors }
        val candidates = unused.ifEmpty { pool }
        return candidates[rng.nextInt(candidates.size)]
    }
}

object MidiNoteIdGenerator {
    private val counter = java.util.concurrent.atomic.AtomicLong(System.nanoTime().coerceAtLeast(1000L))
    fun next(): Long = counter.incrementAndGet()

    /**
     * Ensures every note in a clip has a unique non-zero id (healing legacy saved projects
     * or imported/AI clips that previously received id = 0L).
     */
    fun ensureUnique(notes: List<MidiNoteModel>): List<MidiNoteModel> {
        if (notes.isEmpty()) return notes
        val seen = HashSet<Long>(notes.size * 2)
        var needsFix = false
        for (n in notes) {
            if (n.id <= 0L || !seen.add(n.id)) {
                needsFix = true
                break
            }
        }
        if (!needsFix) return notes
        seen.clear()
        return notes.map { n ->
            if (n.id > 0L && seen.add(n.id)) {
                n
            } else {
                var fresh = next()
                while (!seen.add(fresh)) fresh = next()
                n.copy(id = fresh)
            }
        }
    }
}

data class MidiNoteModel(
    val id: Long = MidiNoteIdGenerator.next(),
    val pitch: Int,
    val startBeat: Double,
    val durationBeats: Double,
    val velocity: Float = 0.85f,
    val channel: Int = 0,
    val lyric: String = ""
) {
    init {
        require(pitch in 0..127) { "MIDI pitch out of range: $pitch" }
        require(startBeat >= 0.0) { "startBeat must be non-negative" }
        require(durationBeats > 0.0) { "durationBeats must be positive" }
    }
}

/**
 * A MIDI or Imported Audio Clip placed on the Arrangement Timeline at [startBeat, startBeat + lengthBeats).
 * Clips on the same track are mutually exclusive; muted clips are deactivated during playback/export.
 */
data class MidiClipModel(
    val id: String,
    val name: String,
    val colorHex: Long,
    val startBeat: Double = 0.0,
    val lengthBeats: Double = 4.0,
    val loopLengthBeats: Double = 4.0,
    val looping: Boolean = true,
    val muted: Boolean = false,
    val clipGain: Float = 1.0f,
    val fadeInBeats: Double = 0.0,
    val fadeOutBeats: Double = 0.0,
    val fadeInCurve: Float = 0.0f,
    val fadeOutCurve: Float = 0.0f,
    val scaleEnabled: Boolean = false,
    val scaleRoot: Int = 0,
    val scaleType: ScaleType = ScaleType.MAJOR,
    val timeSigNumerator: Int = 4,
    val timeSigDenominator: Int = 4,
    val envelopes: List<ClipEnvelopeLane> = emptyList(),
    val audioFilePath: String? = null,
    val audioOffsetSec: Double = 0.0,
    val audioDurationSec: Double = 0.0,
    val flexEnabled: Boolean = false,
    val flexMode: FlexSyncMode = FlexSyncMode.BEAT_SLICE,
    val flexOriginalBpm: Double = 120.0,
    val flexPitchSemitones: Float = 0.0f,
    val flexMarkers: List<FlexMarker> = emptyList(),
    val waveformPeaks: List<Float> = emptyList(),
    val notes: List<MidiNoteModel> = emptyList()
) {
    val isAudioClip: Boolean get() = !audioFilePath.isNullOrBlank()
    val endBeat: Double get() = startBeat + lengthBeats
    val clipBeatsPerBar: Double get() = (timeSigNumerator.coerceIn(1, 16) * (4.0 / timeSigDenominator.coerceIn(1, 16))).coerceAtLeast(0.5)
}

data class ParameterModel(
    val id: Int,
    val name: String,
    val group: String,
    val minValue: Float,
    val maxValue: Float,
    val value: Float,
    val unit: String = ""
) {
    fun normalized(): Float {
        val span = maxValue - minValue
        return if (span <= 1e-6f) 0f else ((value - minValue) / span).coerceIn(0f, 1f)
    }

    fun withNormalized(norm: Float): ParameterModel {
        val clamped = norm.coerceIn(0f, 1f)
        return copy(value = minValue + clamped * (maxValue - minValue))
    }
}

data class DeviceModel(
    val slotIndex: Int,
    val pluginId: String,
    val packageName: String = "",
    val sourcePath: String = "", // Local .clap/.so file path for LOCAL_CLAP_PLUGIN, or "host:port" for REMOTE_LAN_BRIDGE
    val displayName: String,
    val isInstrument: Boolean,
    val backend: DeviceBackend,
    val bypassed: Boolean = false,
    val hasNativeGui: Boolean = false,
    val parameters: List<ParameterModel> = emptyList(),
    val aapStateBase64: String = "",
    val aapPresetIndex: Int = -1,
    val aapPresetName: String = ""
)

/**
 * Canonical key builder & lookup for user-authored instrument / FX / external plugin / voicebank remarks.
 * Shared across ResourceBrowserPanel, DeviceRack, Settings persistence, and Irides AI system prompts.
 */
object PluginNoteKeys {
    fun forBuiltin(pluginId: String): String = "builtin:$pluginId"
    fun forSynthPreset(presetId: String): String = "preset:$presetId"
    fun forSf2(bank: Int, program: Int): String = "sf2:$bank:$program"
    fun forVoicebank(voicebankId: String): String = "vocal:$voicebankId"
    fun forClap(pluginId: String): String = "clap:$pluginId"
    fun forAap(pluginId: String): String = "aap:$pluginId"
    fun forLan(pluginId: String): String = "lan:$pluginId"

    fun forDevice(device: DeviceModel): String = when (device.backend) {
        DeviceBackend.OPENUTAU_VOCAL -> forVoicebank(
            device.packageName.ifBlank { device.sourcePath.ifBlank { device.pluginId.removePrefix("openutau:") } }
        )
        DeviceBackend.LOCAL_CLAP_PLUGIN -> forClap(device.pluginId)
        DeviceBackend.REMOTE_AAP_PLUGIN -> forAap(device.pluginId)
        DeviceBackend.REMOTE_LAN_BRIDGE -> forLan(device.pluginId)
        DeviceBackend.BUILTIN_INSTRUMENT -> {
            if (device.pluginId == DemoProjectFactory.BUILTIN_SOUNDFONT_PLUGIN_ID) {
                val bank = device.parameters.firstOrNull { it.id == 0 }?.value?.toInt() ?: 0
                val prog = device.parameters.firstOrNull { it.id == 1 }?.value?.toInt() ?: 0
                forSf2(bank, prog)
            } else {
                forBuiltin(device.pluginId)
            }
        }
        DeviceBackend.BUILTIN_WAVETABLE_AAP,
        DeviceBackend.BUILTIN_FX -> forBuiltin(device.pluginId)
    }

    fun resolveForDevice(notes: Map<String, String>, device: DeviceModel): String? {
        if (notes.isEmpty()) return null
        val primary = forDevice(device)
        notes[primary]?.takeIf { it.isNotBlank() }?.let { return it }
        if (device.backend == DeviceBackend.OPENUTAU_VOCAL) {
            notes[forVoicebank(device.displayName)]?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return notes[forBuiltin(device.pluginId)]?.takeIf { it.isNotBlank() }
    }
}

data class TrackModel(
    val index: Int,
    val name: String,
    val colorHex: Long,
    val trackUid: String = "trk_$index",
    val trackType: TrackType = TrackType.MIDI,
    val groupId: String? = null,
    val groupCollapsed: Boolean = false,
    val volume: Float = 0.85f,
    val pan: Float = 0.0f,
    val muted: Boolean = false,
    val solo: Boolean = false,
    val armed: Boolean = false,
    val sendDelay: Float = 0.0f,
    val sendReverb: Float = 0.0f,
    val clips: List<MidiClipModel> = emptyList(),
    val devices: List<DeviceModel> = emptyList(),
    val mixRoute: MixRoute = MixRoute()
) {
    val isMidiTrack: Boolean get() = trackType == TrackType.MIDI
    val isVocalTrack: Boolean get() = trackType == TrackType.VOCAL
    val isGroupTrack: Boolean get() = trackType == TrackType.GROUP
    val isAudioTrack: Boolean get() = trackType == TrackType.AUDIO
    val acceptsNoteClips: Boolean get() = trackType == TrackType.MIDI || trackType == TrackType.VOCAL
}

data class DawProjectModel(
    val name: String,
    val bpm: Double = 124.0,
    val timeSigNumerator: Int = 4,
    val timeSigDenominator: Int = 4,
    val scaleEnabled: Boolean = false,
    val scaleRoot: Int = 0,
    val scaleType: ScaleType = ScaleType.MAJOR,
    val totalBars: Int = 16,
    val loopEnabled: Boolean = true,
    val loopStartBeat: Double = 0.0,
    val loopEndBeat: Double = 32.0,
    val metronomeEnabled: Boolean = false,
    val masterVolume: Float = 0.90f,
    val workTimeSeconds: Long = 0L,
    val editCount: Int = 0,
    val createdAtMs: Long = 0L,
    val schemaVersion: Int = ProjectSerializer.CURRENT_SCHEMA_VERSION,
    val minReaderVersion: Int = 1,
    val appVersion: String = ProjectSerializer.APP_VERSION_TAG,
    val unknownExtensionsJson: Map<String, String> = emptyMap(),
    val tracks: List<TrackModel>,
    val mixBuses: List<MixBus> = emptyList(),
    val masterInserts: List<DeviceModel> = emptyList()
) {
    val beatsPerBar: Double
        get() = (timeSigNumerator.coerceIn(1, 16) * (4.0 / timeSigDenominator.coerceIn(1, 16))).coerceAtLeast(0.5)
}

data class TrackPeakStereo(
    val left: Float = 0f,
    val right: Float = 0f
)

data class TransportTelemetry(
    val playing: Boolean = false,
    val bpm: Double = 124.0,
    val beatPosition: Double = 0.0,
    val bar: Int = 1,
    val beatInBar: Int = 1,
    val beatPhase: Float = 0f,
    val masterPeakL: Float = 0f,
    val masterPeakR: Float = 0f,
    val loopEnabled: Boolean = true,
    val metronomeEnabled: Boolean = false,
    val cpuLoadPercent: Float = 0f,
    val trackMeters: List<TrackPeakStereo> = emptyList()
)

data class AudioEngineStats(
    val sampleRate: Int = 48000,
    val framesPerBurst: Int = 192,
    val bufferSizeFrames: Int = 384,
    val bufferMultiplier: Int = 2
) {
    val estimatedLatencyMs: Float
        get() = if (sampleRate > 0) (bufferSizeFrames * 1000f) / sampleRate else 0f
}

data class DiscoveredAapPlugin(
    val pluginId: String,
    val packageName: String,
    val displayName: String,
    val developer: String,
    val isInstrument: Boolean,
    val hasGui: Boolean
)

data class DiscoveredClapPlugin(
    val pluginId: String,
    val filePath: String,
    val displayName: String,
    val vendor: String,
    val version: String = "1.0",
    val isInstrument: Boolean,
    val isBundled: Boolean = false
)

data class LanBridgeServerInfo(
    val host: String,
    val port: Int = 24860,
    val hostName: String = "",
    val osName: String = "",
    val pluginCount: Int = 0,
    val rttMs: Int = -1
)

data class DiscoveredLanPlugin(
    val pluginId: String,
    val displayName: String,
    val vendor: String,
    val isInstrument: Boolean,
    val hasGui: Boolean,
    val formatLabel: String = "CLAP",
    val serverHost: String,
    val serverPort: Int = 24860,
    val serverName: String = ""
)

data class ProjectFolder(
    val id: String,
    val name: String,
    val colorHex: Long = 0xFF879ED1,
    val parentId: String? = null
)

enum class M4aAudioCodec(val label: String) {
    AAC_LC("AAC-LC"),
    HE_AAC("HE-AAC"),
    ALAC("ALAC")
}

data class AudioExportMetadata(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val year: String = "",
    val genre: String = "",
    val bpm: Int = 0,
    val copyright: String = "",
    val comment: String = ""
)

data class AudioExportConfig(
    val sampleRate: Int = 48000,
    val bitDepth: Int = 16,
    val bitrateKbps: Int = 320,
    val m4aCodec: M4aAudioCodec = M4aAudioCodec.AAC_LC,
    val metadata: AudioExportMetadata = AudioExportMetadata()
)

data class ProjectFolderEntry(
    val relativePath: String,
    val displayName: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val itemCount: Int = 0
)

data class ProjectStructureSnapshot(
    val projectDirName: String,
    val totalSizeBytes: Long,
    val projectFileBytes: Long,
    val sampleFiles: List<ProjectFolderEntry>,
    val externalAudioPaths: List<String>,
    val snapshotCount: Int,
    val snapshotTotalBytes: Long,
    val hasPreviewAudio: Boolean,
    val previewBytes: Long
)

data class ProjectSnapshotMeta(
    val id: String,
    val label: String,
    val timestampMs: Long,
    val bpm: Double = 124.0,
    val trackCount: Int = 0,
    val clipCount: Int = 0,
    val noteCount: Int = 0,
    val isAuto: Boolean = false
)

data class SavedProjectMeta(
    val fileName: String,
    val projectName: String,
    val lastModifiedMs: Long,
    val sizeBytes: Long,
    val bpm: Double = 124.0,
    val trackCount: Int = 0,
    val clipCount: Int = 0,
    val trackColors: List<Long> = emptyList(),
    val hasPreviewAudio: Boolean = false,
    val folderId: String? = null,
    val workTimeSeconds: Long = 0L
)

enum class ResourceCategory {
    PROJECTS,
    INSTRUMENTS,
    EFFECTS,
    AAP_PLUGINS,
    AUDIO_SAMPLES
}

data class ResourceItem(
    val id: String,
    val name: String,
    val subtitle: String,
    val category: ResourceCategory,
    val accentHex: Long,
    val synthPresetIndex: Int? = null,
    val synthPresetId: String? = null,
    val builtinInstrumentId: String? = null,
    val soundFontBank: Int? = null,
    val soundFontProgram: Int? = null,
    /** Set for presets of a user-imported .sf2 file; null means the bundled GeneralUser GS bank. */
    val soundFontPath: String? = null,
    val fxPluginId: String? = null,
    val fxPresetParams: Map<Int, Float>? = null,
    val fxPresetName: String? = null,
    val fxDelayAmount: Float? = null,
    val fxReverbAmount: Float? = null,
    val aapPlugin: DiscoveredAapPlugin? = null,
    val clapPlugin: DiscoveredClapPlugin? = null,
    val lanPlugin: DiscoveredLanPlugin? = null,
    val vocalVoicebank: OpenUtauVoicebank? = null,
    val audioFilePath: String? = null
)

data class ConnectedMidiDevice(
    val id: Int,
    val name: String,
    val manufacturer: String,
    val outputPortCount: Int
)

data class ActiveRecordingPreview(
    val trackIndex: Int,
    val startBeat: Double,
    val currentEndBeat: Double,
    val notes: List<MidiNoteModel>,
    val isAudioRecording: Boolean = false,
    val waveformPeaks: List<Float> = emptyList(),
    /** Seconds covered by one waveform peak; keeps the live preview time-accurate while recording. */
    val waveformPeakBucketSec: Double = 0.0
)

data class GhostNoteItem(
    val pitch: Int,
    val startBeat: Double,
    val durationBeats: Double,
    val colorHex: Long,
    val trackIndex: Int = -1,
    val clipId: String = ""
)
