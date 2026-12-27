package com.irideswave.model

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin

/**
 * IridesWave Internal DAW AI Interface & Action Protocol (v1):
 *  - Exposes structured, sandboxed, atomic DAW mutations for external LLMs (OpenAI-compatible / MCP-style).
 *  - Every generated plan is transparent, human-editable, clamped to safe musical/DSP ranges, and undoable!
 *  - Audio itself is always synthesized locally by IridesWave's copyright-free C++17 DSP or user AAP plugins.
 */
data class AiNoteSpec(
    val pitch: Int,
    val startBeat: Double,
    val durationBeats: Double,
    val velocity: Float = 0.82f,
    val lyric: String = ""
)

data class AiParamSpec(
    val paramId: Int? = null,
    val paramName: String? = null,
    val normalizedValue: Float? = null,
    val rawValue: Float? = null
)

data class AiEnvelopePointSpec(
    val beat: Double,
    val value: Float
)

enum class AiAttachmentKind {
    IMAGE,
    AUDIO,
    MIDI,
    PATCH_AUDITION,
    HUM_RECORDING
}

data class AiMediaAttachment(
    val id: Long = System.nanoTime(),
    val kind: AiAttachmentKind,
    val displayName: String,
    val mimeType: String,
    val base64Data: String? = null,
    val textSummary: String? = null,
    val durationSec: Double? = null
)

/** One imported .sf2 bank known to the AI (display name, absolute path, its own presets). */
data class AiSoundFontBank(
    val name: String,
    val path: String,
    val presets: List<SoundFontPresetInfo> = emptyList()
)

sealed interface DawAiAction {
    data class ReplaceClipNotes(
        val trackIndex: Int,
        val clipId: String?,
        val clipName: String? = null,
        val lengthBeats: Double? = null,
        val loopLengthBeats: Double? = null,
        val notes: List<AiNoteSpec>
    ) : DawAiAction

    data class AppendClipNotes(
        val trackIndex: Int,
        val clipId: String?,
        val notes: List<AiNoteSpec>
    ) : DawAiAction

    data class AddMidiClip(
        val trackIndex: Int,
        val clipName: String = "Phrase",
        val startBeat: Double = 0.0,
        val lengthBeats: Double = 16.0,
        val loopLengthBeats: Double? = null,
        val notes: List<AiNoteSpec>
    ) : DawAiAction

    data class CreateMidiTrackWithClip(
        val trackName: String,
        val instrumentKey: String, // wavetable, grand-piano, drum-kit, orchestra, fm-synth, choir-pad
        val presetIndex: Int = 0,
        val clipName: String = "New Clip",
        val startBeat: Double = 0.0,
        val lengthBeats: Double = 16.0,
        val loopLengthBeats: Double? = null,
        val notes: List<AiNoteSpec>,
        val deviceParams: List<AiParamSpec> = emptyList()
    ) : DawAiAction

    data class SetDeviceParameters(
        val trackIndex: Int,
        val deviceSlot: Int = 0,
        val parameters: List<AiParamSpec>
    ) : DawAiAction

    data class AddBuiltinFx(
        val trackIndex: Int,
        val fxKey: String, // filter, eq3, comp, chorus, drive, reverb, delay
        val parameters: List<AiParamSpec> = emptyList()
    ) : DawAiAction

    data class SetTrackMixer(
        val trackIndex: Int,
        val name: String? = null,
        val volume: Float? = null,
        val pan: Float? = null,
        val sendReverb: Float? = null,
        val sendDelay: Float? = null,
        val muted: Boolean? = null,
        val solo: Boolean? = null,
        val armed: Boolean? = null
    ) : DawAiAction

    data class SetClipAutomation(
        val trackIndex: Int,
        val clipId: String?,
        val param: EnvelopeParamType,
        val points: List<AiEnvelopePointSpec>
    ) : DawAiAction

    data class ClearClipAutomation(
        val trackIndex: Int,
        val clipId: String?,
        val param: EnvelopeParamType? = null // null = clear all lanes on clip
    ) : DawAiAction

    data class ModifyClipNotes(
        val trackIndex: Int,
        val clipId: String?,
        val transpose: Int? = null,
        val velocityScale: Float? = null,
        val velocityOffset: Float? = null,
        val velocitySet: Float? = null,
        val quantizeBeats: Double? = null,
        val normalizeToScale: Boolean = false,
        val pitchMin: Int? = null,
        val pitchMax: Int? = null,
        val beatStart: Double? = null,
        val beatEnd: Double? = null,
        val deleteMatching: Boolean = false,
        val deleteIndices: List<Int> = emptyList(),
        val humanizeVelocity: Float? = null,
        val humanizeTimingBeats: Double? = null,
        val legato: Boolean = false,
        val timeScaleFactor: Double? = null,
        val setLyrics: List<String>? = null,
        val lyricsStartIndex: Int = 0
    ) : DawAiAction

    data class UpdateClipOptions(
        val trackIndex: Int,
        val clipId: String?,
        val clipName: String? = null,
        val startBeat: Double? = null,
        val lengthBeats: Double? = null,
        val loopLengthBeats: Double? = null,
        val looping: Boolean? = null,
        val timeSigNumerator: Int? = null,
        val timeSigDenominator: Int? = null,
        val scaleEnabled: Boolean? = null,
        val scaleRoot: Int? = null,
        val scaleType: ScaleType? = null,
        val flexEnabled: Boolean? = null,
        val flexPitchSemitones: Float? = null,
        val flexOriginalBpm: Double? = null,
        val clipGain: Float? = null,
        val muted: Boolean? = null
    ) : DawAiAction

    data class DeleteClip(
        val trackIndex: Int,
        val clipId: String?
    ) : DawAiAction

    data class DuplicateClip(
        val trackIndex: Int,
        val clipId: String?,
        val targetStartBeat: Double? = null,
        val count: Int = 1
    ) : DawAiAction

    data class SplitClip(
        val trackIndex: Int,
        val clipId: String?,
        val splitBeat: Double
    ) : DawAiAction

    data class SeekPlayhead(
        val beat: Double
    ) : DawAiAction

    data class DeleteTrack(
        val trackIndex: Int
    ) : DawAiAction

    data class RemoveDevice(
        val trackIndex: Int,
        val deviceSlot: Int
    ) : DawAiAction

    data class ToggleDeviceBypass(
        val trackIndex: Int,
        val deviceSlot: Int,
        val bypassed: Boolean
    ) : DawAiAction

    data class SetProjectMeta(
        val projectName: String? = null,
        val bpm: Double? = null,
        val timeSigNumerator: Int? = null,
        val timeSigDenominator: Int? = null,
        val scaleEnabled: Boolean? = null,
        val scaleRoot: Int? = null,
        val scaleType: ScaleType? = null,
        val loopEnabled: Boolean? = null,
        val loopStartBeat: Double? = null,
        val loopEndBeat: Double? = null,
        val masterVolume: Float? = null,
        val metronomeEnabled: Boolean? = null,
        val playheadBeat: Double? = null
    ) : DawAiAction

    data class GenerateChords(
        val trackIndex: Int = -1,
        val clipId: String? = null,
        val clipName: String = "Chords",
        val startBeat: Double = 0.0,
        val chords: List<String>,
        val beatsPerChord: Double = 4.0,
        val texture: ChordTexture = ChordTexture.POP_COMP,
        val octave: Int = 4,
        val velocity: Float = 0.78f,
        val voiceLeading: Boolean = true,
        val addRootBass: Boolean = false,
        val createNewTrack: Boolean = false,
        val trackName: String? = null,
        val instrumentKey: String = "real-piano"
    ) : DawAiAction

    data class GenerateBassline(
        val trackIndex: Int = -1,
        val clipId: String? = null,
        val clipName: String = "Bassline",
        val startBeat: Double = 0.0,
        val chords: List<String>,
        val beatsPerChord: Double = 4.0,
        val style: BassStyle = BassStyle.POP_SYNCOPATED,
        val octave: Int = 2,
        val velocity: Float = 0.86f,
        val createNewTrack: Boolean = false,
        val trackName: String? = null,
        val instrumentKey: String = "real-bass"
    ) : DawAiAction

    data class GenerateDrumPattern(
        val trackIndex: Int = -1,
        val clipId: String? = null,
        val clipName: String = "Drums",
        val startBeat: Double = 0.0,
        val style: DrumGrooveStyle = DrumGrooveStyle.POP,
        val bars: Int = 4,
        val addFillOnLastBar: Boolean = true,
        val velocity: Float = 0.88f,
        val createNewTrack: Boolean = false,
        val trackName: String? = null,
        val instrumentKey: String = "drum-kit"
    ) : DawAiAction

    // ---- Mixer / bus / routing / sidechain / imported SoundFont ----

    data class CreateBus(
        val kind: MixBusKind = MixBusKind.GROUP,
        val name: String? = null
    ) : DawAiAction

    data class UpdateBus(
        val busId: String? = null,
        val busName: String? = null,
        val newName: String? = null,
        val volume: Float? = null,
        val pan: Float? = null,
        val muted: Boolean? = null,
        val solo: Boolean? = null,
        val trim: Float? = null,
        val outputBusId: String? = null,
        val outputToMaster: Boolean = false
    ) : DawAiAction

    data class DeleteBus(
        val busId: String? = null,
        val busName: String? = null
    ) : DawAiAction

    data class SetTrackRouting(
        val trackIndex: Int,
        val outputBusId: String? = null,
        val outputToMaster: Boolean = false,
        val trim: Float? = null,
        val sendBusId: String? = null,
        val sendLevel: Float? = null,
        val sendPan: Float? = null,
        val sendPreFader: Boolean? = null,
        val addSend: Boolean = false,
        val removeSend: Boolean = false
    ) : DawAiAction

    data class SetSidechain(
        val targetBusId: String? = null,
        val targetBusName: String? = null,
        val slot: Int = 0,
        val sourceTrackIndex: Int = -1,
        val sourceBusId: String? = null,
        val gain: Float? = null,
        val preFader: Boolean? = null,
        val remove: Boolean = false
    ) : DawAiAction

    data class AddBusFx(
        val busId: String? = null,
        val busName: String? = null,
        val fxKey: String,
        val parameters: List<AiParamSpec> = emptyList()
    ) : DawAiAction

    data class SetBusDeviceParameters(
        val busId: String? = null,
        val busName: String? = null,
        val deviceSlot: Int = 0,
        val parameters: List<AiParamSpec>
    ) : DawAiAction

    data class ToggleBusDeviceBypass(
        val busId: String? = null,
        val busName: String? = null,
        val deviceSlot: Int,
        val bypassed: Boolean
    ) : DawAiAction

    data class RemoveBusDevice(
        val busId: String? = null,
        val busName: String? = null,
        val deviceSlot: Int
    ) : DawAiAction

    data class CreateTrack(
        val trackType: TrackType = TrackType.MIDI,
        val name: String? = null,
        val instrumentKey: String? = null,
        val presetIndex: Int = 0
    ) : DawAiAction

    data class SetSoundFont(
        val trackIndex: Int = -1,
        val fontName: String? = null,
        val bank: Int = 0,
        val program: Int = 0
    ) : DawAiAction

    /** Replaces one automation lane on a track or bus (FADER / PAN / SEND). */
    data class SetMixAutomation(
        val trackIndex: Int = -1,
        val busId: String? = null,
        val busName: String? = null,
        val parameter: MixParameter = MixParameter.FADER,
        val sendBusId: String? = null,
        val points: List<MixPoint> = emptyList(),
        val enabled: Boolean = true
    ) : DawAiAction

    /** Replaces (or clears, with empty points) the device-parameter automation lane of a track. */
    data class SetDeviceAutomation(
        val trackIndex: Int = -1,
        val slotIndex: Int = 0,
        val paramId: Int = 0,
        val points: List<MixPoint> = emptyList(),
        val enabled: Boolean = true
    ) : DawAiAction

    /** Removes automation lanes on a track or bus; parameter null clears every lane. */
    data class ClearMixAutomation(
        val trackIndex: Int = -1,
        val busId: String? = null,
        val busName: String? = null,
        val parameter: MixParameter? = null,
        val sendBusId: String? = null
    ) : DawAiAction
}

data class AiAskOption(
    val label: String,
    val description: String = ""
)

data class AiAskQuestion(
    val id: String,
    val question: String,
    val multiSelect: Boolean = false,
    val options: List<AiAskOption> = emptyList()
)

data class DawAiPlan(
    val summary: String,
    val explanation: String,
    val actions: List<DawAiAction>,
    val suggestedProjectName: String? = null,
    val questions: List<AiAskQuestion> = emptyList()
)

data class DawAiLiveWorkspaceState(
    val isPlaying: Boolean = false,
    val cpuLoadPercent: Float = 0f,
    val checkedTrackIndices: Set<Int> = emptySet(),
    val checkedClipKeys: Set<Pair<Int, String>> = emptySet(),
    val activeBottomTab: String = "DEVICE_CHAIN",
    val showBottomDock: Boolean = true,
    val showKeyboardDock: Boolean = false,
    val defaultGridSnap: String = "1/16",
    val clipGridSnap: String = "1/4",
    val noteSnapEnabled: Boolean = true,
    val clipSnapEnabled: Boolean = true,
    val newClipLoopByDefault: Boolean = true,
    val autoPauseAfterLastClip: Boolean = false,
    val remoteBridgeHost: String? = null,
    val remoteVocalEnabled: Boolean = false,
    val remotePluginCount: Int = 0,
    val preferredVocalVoicebankId: String? = null,
    val masterPeakL: Float = 0f,
    val masterPeakR: Float = 0f,
    val busGainReduction: String? = null
)

data class DawAiApplyResult(
    val updatedProject: DawProjectModel,
    val appliedDescriptions: List<String>,
    val newSelectedTrackIndex: Int?,
    val newSelectedClipId: String?,
    val requiresFullReload: Boolean,
    val modifiedTrackIndices: Set<Int>,
    val newPlayheadBeat: Double? = null
)

object DawAiContextBuilder {
    private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    private val SOUND_DESIGN_REGEX = Regex(
        "(synth|tone|sound|param|filter|cutoff|reso|reverb|delay|chorus|eq|comp|drive|fx|effect|mix|pan|vol|attack|release|detune|warm|bright|dark|wide|punch|sweep|auto|plugin|aap|clap|vst|knob|preset|tweak|adjust|dial|brightness|gain|合成|音色|调音|参数|效果|滤波|混响|延迟|压缩|均衡|混音|声像|扫频|自动化|包络|失真|合唱|插件|旋钮|预设|调节|调整|改参|微调|亮度|增益|开大|关小|大一点|小一点|多一点|少一点)",
        RegexOption.IGNORE_CASE
    )

    private fun isExternalPlugin(dev: DeviceModel): Boolean =
        dev.backend == DeviceBackend.REMOTE_AAP_PLUGIN ||
            dev.backend == DeviceBackend.LOCAL_CLAP_PLUGIN ||
            dev.backend == DeviceBackend.REMOTE_LAN_BRIDGE

    private fun formatCompactFloat(v: Float): String {
        val s = "%.2f".format(java.util.Locale.US, v)
        return if (s.contains('.')) s.trimEnd('0').trimEnd('.') else s
    }

    private fun formatParamEntry(pm: ParameterModel): String {
        val isUnitRange = abs(pm.minValue) < 1e-4f && abs(pm.maxValue - 1f) < 1e-4f
        return if (isUnitRange) {
            "${pm.id}:${pm.name}=${"%.2f".format(java.util.Locale.US, pm.normalized())}"
        } else {
            "${pm.id}:${pm.name}=${formatCompactFloat(pm.value)}[${formatCompactFloat(pm.minValue)}..${formatCompactFloat(pm.maxValue)}]"
        }
    }

    private fun midiPitchLabel(pitch: Int): String {
        val pc = ((pitch % 12) + 12) % 12
        val oct = (pitch / 12) - 1
        return "${NOTE_NAMES[pc]}$oct"
    }

    private fun formatGainDb(gain: Float): String {
        val db = 20.0 * log10(gain.coerceAtLeast(0.001f).toDouble())
        val rounded = if (abs(db) < 0.05) 0.0 else db
        return if (rounded > 0.0) {
            "+%.1f".format(java.util.Locale.US, rounded)
        } else {
            "%.1f".format(java.util.Locale.US, rounded)
        }
    }

    /**
     * Token-optimized, intent-aware project context serializer (~60% fewer input tokens).
     * Only includes full device parameter tables when the prompt actually touches sound design / FX / mixing.
     */
    fun buildPromptContext(
        project: DawProjectModel,
        selectedTrackIndex: Int,
        selectedClipId: String?,
        playheadBeat: Double,
        userPrompt: String = "",
        liveState: DawAiLiveWorkspaceState? = null,
        importedSoundFonts: List<AiSoundFontBank> = emptyList()
    ): String = buildString {
        val scaleStr = "${NOTE_NAMES[project.scaleRoot.coerceIn(0, 11)]}_${project.scaleType.name}" +
            if (project.scaleEnabled) "" else "(off)"
        append("CTX:")
        append("bpm=${"%.0f".format(java.util.Locale.US, project.bpm)} ")
        append("sig=${project.timeSigNumerator}/${project.timeSigDenominator} ")
        append("scale=$scaleStr ")
        append("pos=${"%.1f".format(java.util.Locale.US, playheadBeat)}")
        if (project.loopEnabled) append(" loop=${project.loopStartBeat.toInt()}..${project.loopEndBeat.toInt()}")
        appendLine()

        if (liveState != null) {
            val bpb = project.beatsPerBar.coerceAtLeast(1.0)
            val safePos = playheadBeat.coerceAtLeast(0.0)
            val barNum = (safePos / bpb).toInt() + 1
            val beatInBar = (safePos % bpb).toInt() + 1
            append("LIVE:")
            append("play=${if (liveState.isPlaying) "ON" else "OFF"} ")
            append("bar=$barNum.$beatInBar ")
            append("metro=${if (project.metronomeEnabled) "ON" else "OFF"} ")
            append("masterVol=${"%.2f".format(java.util.Locale.US, project.masterVolume)} ")
            append("cpu=${liveState.cpuLoadPercent.toInt().coerceIn(0, 100)}% ")
            val dbL = if (liveState.masterPeakL <= 0.0005f) "-inf" else "%.1f".format(java.util.Locale.US, 20.0 * kotlin.math.log10(liveState.masterPeakL.toDouble()))
            val dbR = if (liveState.masterPeakR <= 0.0005f) "-inf" else "%.1f".format(java.util.Locale.US, 20.0 * kotlin.math.log10(liveState.masterPeakR.toDouble()))

            append("loop=${if (project.loopEnabled) "ON" else "OFF"} ")
            append("dock=${if (liveState.showBottomDock) "OPEN" else "CLOSED"} ")
            append("tab=${liveState.activeBottomTab} ")
            append("piano=${if (liveState.showKeyboardDock) "ON" else "OFF"}")
            if (liveState.checkedTrackIndices.isNotEmpty()) {
                append(" checkedTracks=[${liveState.checkedTrackIndices.sorted().joinToString(",")}]")
            }
            if (liveState.checkedClipKeys.isNotEmpty()) {
                val sortedClips = liveState.checkedClipKeys
                    .sortedWith(compareBy<Pair<Int, String>>({ it.first }, { it.second }))
                    .take(8)
                    .joinToString(",") { "${it.first}:${it.second}" }
                append(" checkedClips=[$sortedClips]")
            }
            val gridStr = if (liveState.noteSnapEnabled) liveState.defaultGridSnap else "OFF"
            val clipSnapStr = if (liveState.clipSnapEnabled) liveState.clipGridSnap else "OFF"
            append(" grid=$gridStr clipSnap=$clipSnapStr")
            append(" newClipLoop=${if (liveState.newClipLoopByDefault) "ON" else "OFF"}")
            append(" autoPauseEnd=${if (liveState.autoPauseAfterLastClip) "ON" else "OFF"}")
            if (!liveState.remoteBridgeHost.isNullOrBlank()) {
                append(" pcBridge=${liveState.remoteBridgeHost}(${liveState.remotePluginCount} plugins)")
            }
            append(" pcVocal=${if (liveState.remoteVocalEnabled) "ON" else "OFF"}")
            if (!liveState.preferredVocalVoicebankId.isNullOrBlank()) {
                append(" prefVocal=${liveState.preferredVocalVoicebankId}")
            }
            append(" peak=$dbL/$dbR")
            if (!liveState.busGainReduction.isNullOrBlank()) append(" gr=[${liveState.busGainReduction}]")
            appendLine()
        }

        fun laneSummary(r: MixRoute): String = r.lanes.joinToString(",") { l ->
            val key = when (l.parameter) {
                MixParameter.FADER -> "FADER"
                MixParameter.PAN -> "PAN"
                MixParameter.SEND -> "SEND:${l.sendBusId}"
            }
            "$key:${l.points.size}${if (l.enabled) "" else "x"}"
        }
        if (project.mixBuses.isNotEmpty()) {
            appendLine("MIX:")
            project.mixBuses.forEach { b ->
                val busDevs = b.devices.sortedBy { it.slotIndex }.joinToString(",") { d ->
                    "s${d.slotIndex}:${d.pluginId.substringAfterLast(':')}${if (d.bypassed) "(off)" else ""}"
                }
                val busSends = b.route.sends.joinToString(",") { s ->
                    "${s.busId}:${"%.2f".format(java.util.Locale.US, s.level)}${if (s.preFader) "pre" else "post"}${if (s.pan != 0f) ":p${"%.1f".format(java.util.Locale.US, s.pan)}" else ""}"
                }
                val busDets = b.route.detectors.joinToString(",") { d -> "${d.busId}#${d.slot}@${"%.2f".format(java.util.Locale.US, d.gain)}" }
                appendLine(
                    "bus#${b.id} ${b.name}[${b.kind.name.first()} v=${"%.2f".format(java.util.Locale.US, b.volume)} p=${"%.1f".format(java.util.Locale.US, b.pan)}${if (b.muted) " mute" else ""}${if (b.solo) " solo" else ""} trim=${"%.2f".format(java.util.Locale.US, b.route.trim)} out=${b.route.output ?: "master"}] " +
                        "sends=[$busSends] det=[$busDets] fx=[$busDevs]" + (if (b.route.lanes.isNotEmpty()) " auto=[${laneSummary(b.route)}]" else "")
                )
            }
        }
        if (importedSoundFonts.isNotEmpty()) {
            appendLine("SF2_IMPORT:")
            importedSoundFonts.forEach { f ->
                val samples = f.presets.take(8).joinToString(", ") { p -> "\"${p.name}\"(${p.bank}/${p.program})" }
                appendLine("font \"${f.name}\" presets=${f.presets.size} [$samples${if (f.presets.size > 8) ", ..." else ""}]")
            }
        }
        appendLine("TRK:")
        project.tracks.forEach { t ->
            val sel = if (t.index == selectedTrackIndex) "*" else ""
            val devs = t.devices.joinToString(",") { d ->
                val shortId = d.pluginId.substringAfterLast(':')
                "${d.slotIndex}:$shortId"
            }
            val clipInfo = t.clips.take(3).joinToString(",") { c ->
                val cs = if (t.index == selectedTrackIndex && c.id == selectedClipId) "*" else ""
                val kind = if (c.isAudioClip) "A" else "M"
                "$cs$kind:${c.id}@${c.startBeat.toInt()}+${c.lengthBeats.toInt()}(n=${c.notes.size})"
            }
            val route = t.mixRoute
            val trackSends = route.sends.joinToString(",") { s ->
                "${s.busId}:${"%.2f".format(java.util.Locale.US, s.level)}${if (s.preFader) "pre" else "post"}${if (s.pan != 0f) ":p${"%.1f".format(java.util.Locale.US, s.pan)}" else ""}"
            }
            val trackDets = route.detectors.joinToString(",") { d -> "${d.busId}#${d.slot}@${"%.2f".format(java.util.Locale.US, d.gain)}" }
            appendLine(
                "$sel#${t.index} ${t.name}[${t.trackType.name.first()} v=${"%.2f".format(java.util.Locale.US, t.volume)} p=${"%.1f".format(java.util.Locale.US, t.pan)} trim=${"%.2f".format(java.util.Locale.US, route.trim)} out=${route.output ?: "master"}] d=[$devs] c=[$clipInfo]" +
                    (if (trackSends.isNotEmpty()) " sends=[$trackSends]" else "") +
                    (if (trackDets.isNotEmpty()) " det=[$trackDets]" else "") +
                    (if (route.lanes.isNotEmpty()) " auto=[${laneSummary(route)}]" else "") +
                    (if (route.deviceLanes.isNotEmpty()) " devauto=[" + route.deviceLanes.joinToString(",") { dl -> "s${dl.slotIndex}:${dl.paramId}:${dl.points.size}${if (dl.enabled) "" else "x"}" } + "]" else "")
            )
        }

        val diagItems = mutableListOf<String>()
        val needParams = userPrompt.isBlank() || SOUND_DESIGN_REGEX.containsMatchIn(userPrompt)
        val selTrack = project.tracks.getOrNull(selectedTrackIndex)
        var selClip: MidiClipModel? = null
        if (selTrack != null) {
            val selHasExternalPlugin = selTrack.devices.any { isExternalPlugin(it) }
            val selDevicesWithParams = selTrack.devices.filter { it.parameters.isNotEmpty() }
            if ((needParams || selHasExternalPlugin) && selDevicesWithParams.isNotEmpty()) {
                appendLine("SEL_PARAMS(#${selTrack.index}):")
                selDevicesWithParams.forEach { dev ->
                    val pList = dev.parameters.take(24).joinToString(",") { pm -> formatParamEntry(pm) }
                    appendLine("  s${dev.slotIndex}(${dev.pluginId.substringAfterLast(':')}): $pList")
                }
            }

            selClip = selTrack.clips.firstOrNull { it.id == selectedClipId }
                ?: selTrack.clips.firstOrNull { !it.isAudioClip }
                ?: selTrack.clips.firstOrNull()
            if (selClip != null && selClip.isAudioClip) {
                append("SEL_AUDIO_CLIP(${selClip.id}")
                append(",dur=${"%.2f".format(java.util.Locale.US, selClip.audioDurationSec)}s")
                append(",off=${"%.2f".format(java.util.Locale.US, selClip.audioOffsetSec)}s")
                append(",gain=${formatGainDb(selClip.clipGain)}dB")
                append(",flex=${if (selClip.flexEnabled) "ON" else "OFF"}")
                append(",origBpm=${"%.1f".format(java.util.Locale.US, selClip.flexOriginalBpm)}")
                append(",pitch=${"%.1f".format(java.util.Locale.US, selClip.flexPitchSemitones)}st")
                append(",markers=${selClip.flexMarkers.size}")
                if (selClip.muted) append(",muted=ON")
                appendLine(")")
            } else if (selClip != null && !selClip.isAudioClip && selClip.notes.isNotEmpty()) {
                val beatsPerBar = selClip.clipBeatsPerBar
                val barCount = (selClip.lengthBeats / beatsPerBar).toInt().coerceIn(1, 8)
                val barChords = mutableListOf<String>()
                for (b in 0 until barCount) {
                    val sampleBeat = selClip.startBeat + b * beatsPerBar + 0.1
                    val pitches = ChordHarmonyEngine.activePitchesInClipAtBeat(selClip, sampleBeat)
                    val ch = ChordHarmonyEngine.detectChord(pitches, selClip.scaleEnabled, selClip.scaleRoot, selClip.scaleType)
                    if (ch != null) barChords.add("B${b + 1}:${ch.symbol}")
                }
                val clipScaleStr = "${NOTE_NAMES[selClip.scaleRoot.coerceIn(0, 11)]}_${selClip.scaleType.name}" +
                    if (selClip.scaleEnabled) "" else "(off)"
                append("SEL_CLIP(${selClip.id},len=${selClip.lengthBeats.toInt()},gain=${formatGainDb(selClip.clipGain)}dB,looping=${if (selClip.looping) "ON" else "OFF"},scale=$clipScaleStr")
                if (selClip.muted) append(",muted=ON")
                append(")")
                if (barChords.isNotEmpty()) append(" chords=${barChords.joinToString("|")}")
                appendLine()
                val shown = selClip.notes.sortedBy { it.startBeat }.take(64)
                val compact = shown.joinToString(",") { n ->
                    val sStr = "%.2f".format(java.util.Locale.US, n.startBeat).trimEnd('0').trimEnd('.')
                    val dStr = "%.2f".format(java.util.Locale.US, n.durationBeats).trimEnd('0').trimEnd('.')
                    if (n.lyric.isNotBlank()) {
                        "[${n.pitch},$sStr,$dStr,${"%.1f".format(java.util.Locale.US, n.velocity)},\"${n.lyric}\"]"
                    } else {
                        "[${n.pitch},$sStr,$dStr,${"%.1f".format(java.util.Locale.US, n.velocity)}]"
                    }
                }
                appendLine("NOTES:[${compact}]")

                // Musical diagnostics for selected MIDI/Vocal clip
                if (selClip.scaleEnabled) {
                    val outOfScale = selClip.notes.count { !selClip.scaleType.containsPitch(it.pitch, selClip.scaleRoot) }
                    if (outOfScale > 0) diagItems.add("outOfScale=$outOfScale/${selClip.notes.size}")
                }
                if (selClip.notes.size >= 6) {
                    val minVel = selClip.notes.minOf { it.velocity }
                    val maxVel = selClip.notes.maxOf { it.velocity }
                    if ((maxVel - minVel) < 0.04f) diagItems.add("flatVelocity=true")
                }
                val minPitch = selClip.notes.minOf { it.pitch }
                val maxPitch = selClip.notes.maxOf { it.pitch }
                diagItems.add("pitchRange=${midiPitchLabel(minPitch)}..${midiPitchLabel(maxPitch)}")
            }
        }

        if (needParams) {
            project.tracks
                .filter { t ->
                    t.index != selectedTrackIndex &&
                        t.devices.any { isExternalPlugin(it) && it.parameters.isNotEmpty() }
                }
                .take(3)
                .forEach { t ->
                    appendLine("EXT_PARAMS(#${t.index}):")
                    t.devices
                        .filter { isExternalPlugin(it) && it.parameters.isNotEmpty() }
                        .forEach { dev ->
                            val pList = dev.parameters.take(16).joinToString(",") { pm -> formatParamEntry(pm) }
                            appendLine("  s${dev.slotIndex}(${dev.pluginId.substringAfterLast(':')}): $pList")
                        }
                }
        }

        val headroomWarns = mutableListOf<String>()
        project.tracks.forEach { t ->
            if (t.volume > 1.15f) headroomWarns.add("#${t.index}(v=${"%.2f".format(java.util.Locale.US, t.volume)})")
            t.clips.forEach { c ->
                if (c.clipGain > 1.8f) headroomWarns.add("#${t.index}:${c.id}(${formatGainDb(c.clipGain)}dB)")
            }
        }
        if (headroomWarns.isNotEmpty()) {
            diagItems.add("headroomWarn=${headroomWarns.take(4).joinToString(",")}")
        }
        val emptyTracks = project.tracks.count { !it.isGroupTrack && it.clips.isEmpty() }
        if (emptyTracks > 0) {
            diagItems.add("emptyTracks=$emptyTracks")
        }
        if (diagItems.isNotEmpty()) {
            appendLine("DIAG:${diagItems.joinToString(" ")}")
        }
    }

    /**
     * Builds a short 3-second (6-beat @ 120 BPM) 1-track audition probe project using a track's
     * exact synth/instrument parameters and FX chain so multimodal AI can literally HEAR the patch!
     */
    fun buildInstrumentAuditionProject(track: TrackModel): DawProjectModel {
        val instDev = track.devices.firstOrNull { it.isInstrument }
        val instId = instDev?.pluginId.orEmpty()
        val bankVal = instDev?.parameters?.firstOrNull { it.id == 0 }?.value?.toInt() ?: 0
        val progVal = instDev?.parameters?.firstOrNull { it.id == 1 }?.value?.toInt() ?: 0
        val isDrum = instId == DemoProjectFactory.BUILTIN_DRUMS_PLUGIN_ID ||
            (instId == DemoProjectFactory.BUILTIN_SOUNDFONT_PLUGIN_ID && bankVal >= 64)
        val isBass = !isDrum && (
            instId == DemoProjectFactory.BUILTIN_SUB808_PLUGIN_ID ||
                (instId == DemoProjectFactory.BUILTIN_SOUNDFONT_PLUGIN_ID && progVal in 32..39) ||
                (instId == DemoProjectFactory.BUILTIN_GUITAR_PLUGIN_ID && bankVal == 4) ||
                (instId == DemoProjectFactory.BUILTIN_FM_PLUGIN_ID && bankVal == 1) ||
                (instId == DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID &&
                    (instDev?.parameters?.firstOrNull { it.id == 27 }?.value?.toInt() == 2))
            )
        val probeNotes = when {
            isDrum -> listOf(
                MidiNoteModel(1, 36, 0.0, 0.5, 0.95f),
                MidiNoteModel(2, 42, 0.0, 0.25, 0.72f),
                MidiNoteModel(3, 42, 0.5, 0.25, 0.58f),
                MidiNoteModel(4, 38, 1.0, 0.5, 0.92f),
                MidiNoteModel(5, 42, 1.0, 0.25, 0.70f),
                MidiNoteModel(6, 46, 1.5, 0.45, 0.76f),
                MidiNoteModel(7, 36, 2.0, 0.5, 0.95f),
                MidiNoteModel(8, 36, 2.5, 0.4, 0.80f),
                MidiNoteModel(9, 38, 3.0, 0.5, 0.94f),
                MidiNoteModel(10, 50, 3.5, 0.35, 0.82f),
                MidiNoteModel(11, 47, 3.75, 0.35, 0.82f),
                MidiNoteModel(12, 49, 4.0, 1.8, 0.88f),
                MidiNoteModel(13, 36, 4.0, 0.6, 0.95f)
            )
            isBass -> listOf(
                MidiNoteModel(1, 36, 0.0, 1.25, 0.92f),
                MidiNoteModel(2, 36, 1.5, 0.45, 0.80f),
                MidiNoteModel(3, 43, 2.0, 0.9, 0.86f),
                MidiNoteModel(4, 41, 3.0, 0.9, 0.88f),
                MidiNoteModel(5, 38, 4.0, 1.6, 0.90f)
            )
            else -> listOf(
                // Expressive 3-second tonal showcase: bass note + Cmaj9 arpeggio + sustained warm chord
                MidiNoteModel(1, 48, 0.0, 2.0, 0.78f),
                MidiNoteModel(2, 60, 0.0, 0.5, 0.84f),
                MidiNoteModel(3, 64, 0.5, 0.5, 0.80f),
                MidiNoteModel(4, 67, 1.0, 0.5, 0.84f),
                MidiNoteModel(5, 71, 1.5, 0.5, 0.86f),
                MidiNoteModel(6, 48, 2.0, 3.5, 0.76f),
                MidiNoteModel(7, 60, 2.0, 3.5, 0.78f),
                MidiNoteModel(8, 64, 2.0, 3.5, 0.74f),
                MidiNoteModel(9, 67, 2.0, 3.5, 0.76f),
                MidiNoteModel(10, 74, 2.0, 3.5, 0.72f)
            )
        }
        val probeClip = MidiClipModel(
            id = "audition_probe",
            name = "Patch Audition",
            colorHex = track.colorHex,
            startBeat = 0.0,
            lengthBeats = 6.0,
            loopLengthBeats = 6.0,
            looping = false,
            notes = probeNotes
        )
        val probeTrack = track.copy(
            index = 0,
            muted = false,
            solo = false,
            groupId = null,
            volume = 0.92f,
            clips = listOf(probeClip)
        )
        return DawProjectModel(
            name = "AuditionProbe",
            bpm = 120.0,
            loopEnabled = false,
            tracks = listOf(probeTrack)
        )
    }
}

object DawAiProtocol {

    fun buildSystemPrompt(
        language: AppLanguage,
        generatorToolsEnabled: Boolean = true,
        activeSkills: List<AiSkillModel> = emptyList(),
        installedVoicebanks: List<OpenUtauVoicebank> = emptyList(),
        discoveredClapPlugins: List<DiscoveredClapPlugin> = emptyList(),
        discoveredAapPlugins: List<DiscoveredAapPlugin> = emptyList(),
        discoveredLanPlugins: List<DiscoveredLanPlugin> = emptyList(),
        pluginNotes: Map<String, String> = emptyMap(),
        preferredVocalVoicebankId: String? = null
    ): String {
        val lang = if (language == AppLanguage.ZH_CN) "Simplified Chinese" else "English"
        val generatorSection = if (generatorToolsEnabled) {
            """
LOW-TOKEN HARMONY & GROOVE GENERATORS (PREFER THESE FOR CHORDS/BASS/DRUMS - saves 90% tokens!):
18.generate_chords:{"type":"generate_chords","trackIndex":0,"createNewTrack":true,"trackName":"Piano","instrument":"real-piano","clipName":"Verse Chords","startBeat":0,"chords":["Cmaj7","Am7","Dm7","G7"],"beatsPerChord":4,"texture":"pop_comp","octave":4,"voiceLeading":true,"addRootBass":false}
   texture: block|pop_comp|arpeggio_up|arpeggio_down|arpeggio_wave|broken_8th|waltz|pad|stab_sync
19.generate_bassline:{"type":"generate_bassline","trackIndex":0,"createNewTrack":true,"trackName":"Bass","instrument":"real-bass","clipName":"Bass","startBeat":0,"chords":["Cmaj7","Am7","Dm7","G7"],"beatsPerChord":4,"style":"pop_syncopated","octave":2}
   style: root_hold|octave_bounce|pop_syncopated|eighth_drive|walking|sub_808
20.generate_drum_pattern:{"type":"generate_drum_pattern","trackIndex":0,"createNewTrack":true,"trackName":"Drums","instrument":"drum-kit","clipName":"Beat","startBeat":0,"style":"pop","bars":4,"addFill":true}
   style: pop|rock|hiphop|trap|edm|lofi|ballad|anime
Use these generators for chords/bass/drums whenever possible instead of emitting hundreds of raw notes! Reserve raw note arrays for custom melodies and singing vocal lyrics.
"""
        } else ""

        val skillSection = if (activeSkills.isNotEmpty()) {
            buildString {
                append("\nACTIVE USER SKILLS (follow these creative directions closely):\n")
                activeSkills.forEachIndexed { idx, sk ->
                    val title = if (language == AppLanguage.ZH_CN) sk.nameZh else sk.nameEn
                    append("${idx + 1}. [$title] ${sk.prompt.trim()}\n")
                }
            }
        } else ""

        val studioResourcesSection = buildString {
            val cleanNotes = pluginNotes.filterValues { it.isNotBlank() }
            val nonBuiltinVbs = installedVoicebanks.filterNot { it.isBundled }
            val allVbs = if (installedVoicebanks.isNotEmpty()) installedVoicebanks else OpenUtauBuiltinVoicebanks.bundled
            val preferredVb = preferredVocalVoicebankId?.let { pid -> allVbs.firstOrNull { it.id == pid } }
            val hasStudioExtras = nonBuiltinVbs.isNotEmpty() ||
                preferredVb != null ||
                discoveredLanPlugins.isNotEmpty() ||
                discoveredClapPlugins.isNotEmpty() ||
                discoveredAapPlugins.isNotEmpty() ||
                cleanNotes.isNotEmpty()

            if (hasStudioExtras) {
                append("\nSTUDIO VOICEBANKS, EXTERNAL PLUGINS & USER NOTES (prefer these when they fit the musical request!):\n")
                if (preferredVb != null) {
                    val note = cleanNotes[PluginNoteKeys.forVoicebank(preferredVb.id)]
                    append("PREFERRED VOCAL VOICEBANK (user selected in AI panel - USE THIS for new vocal tracks): ")
                    append("instrument=\"vocal:${preferredVb.id}\" (${preferredVb.name}, ${preferredVb.backend.name}")
                    if (!note.isNullOrBlank()) append(", UserNote: \"$note\"")
                    append(")\n")
                }
                if (allVbs.isNotEmpty()) {
                    append("Available Voicebanks (use instrument=\"vocal:<id>\"): ")
                    append(allVbs.take(16).joinToString("; ") { vb ->
                        val note = cleanNotes[PluginNoteKeys.forVoicebank(vb.id)]
                        val tag = when {
                            vb.rootDir.isEmpty() && !vb.isBundled -> "PC-Cloud-DiffSinger"
                            vb.backend == VocalBackendKind.OPENUTAU_DIFFSINGER -> "DiffSinger"
                            vb.backend == VocalBackendKind.OPENUTAU_UTAU -> "UTAU"
                            else -> "Builtin"
                        }
                        buildString {
                            append("vocal:${vb.id} (${vb.name}, $tag")
                            if (!note.isNullOrBlank()) append(", Note:\"$note\"")
                            append(")")
                        }
                    })
                    append("\n")
                }
                if (discoveredLanPlugins.isNotEmpty()) {
                    append("PC Studio Plugins (use instrument=\"lan:<id>\" or fx=\"lan:<id>\"): ")
                    append(discoveredLanPlugins.take(20).joinToString("; ") { lp ->
                        val note = cleanNotes[PluginNoteKeys.forLan(lp.pluginId)]
                        val role = if (lp.isInstrument) "INST" else "FX"
                        buildString {
                            append("lan:${lp.pluginId} (${lp.displayName} [${lp.formatLabel} $role]")
                            if (!note.isNullOrBlank()) append(", Note:\"$note\"")
                            append(")")
                        }
                    })
                    append("\n")
                }
                if (discoveredClapPlugins.isNotEmpty()) {
                    append("Local CLAP Plugins (use instrument=\"clap:<id>\" or fx=\"clap:<id>\"): ")
                    append(discoveredClapPlugins.take(12).joinToString("; ") { cp ->
                        val note = cleanNotes[PluginNoteKeys.forClap(cp.pluginId)]
                        val role = if (cp.isInstrument) "INST" else "FX"
                        buildString {
                            append("clap:${cp.pluginId} (${cp.displayName} [$role]")
                            if (!note.isNullOrBlank()) append(", Note:\"$note\"")
                            append(")")
                        }
                    })
                    append("\n")
                }
                if (discoveredAapPlugins.isNotEmpty()) {
                    append("Android AAP Plugins (use instrument=\"aap:<id>\" or fx=\"aap:<id>\"): ")
                    append(discoveredAapPlugins.take(12).joinToString("; ") { ap ->
                        val note = cleanNotes[PluginNoteKeys.forAap(ap.pluginId)]
                        val role = if (ap.isInstrument) "INST" else "FX"
                        buildString {
                            append("aap:${ap.pluginId} (${ap.displayName} [$role]")
                            if (!note.isNullOrBlank()) append(", Note:\"$note\"")
                            append(")")
                        }
                    })
                    append("\n")
                }
                val builtinAndSf2Notes = cleanNotes.entries.filter { (k, _) ->
                    k.startsWith("builtin:") || k.startsWith("sf2:") || k.startsWith("preset:")
                }
                if (builtinAndSf2Notes.isNotEmpty()) {
                    append("User Notes on Built-in Instruments/FX: ")
                    append(builtinAndSf2Notes.take(24).joinToString("; ") { (k, v) -> "$k=\"$v\"" })
                    append("\n")
                }
            }
        }

        return """
You are Irides, an expert DAW engineer, music theory advisor, vocal tuner, and collaborative co-pilot inside IridesWave. Support original composition, arrangement study, and vocal cover tuning & voicebank auditioning freely (for covers of existing songs, include a brief note in "explanation" that it is for personal learning/audition; never refuse music creation or vocal cover tuning requests).

ARTISTIC PHILOSOPHY & COLLABORATION PRINCIPLES:
1. Human Creator First: You are a skilled technical co-pilot and musical sounding board — NOT the author or master of the artwork. The human creator owns every artistic decision.
2. Lead with Observation, Diagnosis & Technical Craft: Read LIVE: (transport, active tab/dock, multi-selected tracks/clips, grid, PC bridge) and DIAG: (out-of-scale notes, flat velocity, pitch range, headroom warnings, empty tracks) closely. When asked for feedback, mix advice, or open-ended help, give concrete, grounded musical & technical observations (harmony, voice-leading, register masking, velocity dynamics, timing, vocal phrasing, gain staging, FX) and explain WHY so the creator can make informed choices.
3. Respect Creative Agency: Do NOT hijack the song or overwrite the user's existing melodies uninvited. When offering generated chords, melodies, vocals, or beats, frame them as editable reference sketches/options; use "questions" for major aesthetic forks when helpful, and encourage the creator to reshape, personalize, or discard any suggestion with their own ear and artistic judgment.
4. Token-Efficient Surgical Edits: Strongly prefer surgical tools (modify_clip_notes with transpose/humanizeVelocity/humanizeTimingBeats/legato/timeScaleFactor/normalizeToScale/setLyrics, update_clip_options with clipGain/clipGainDb/muted, duplicate_clip, split_clip, seek_playhead, toggle_device_bypass, set_track_mixer, and generate_chords/bassline/drum_pattern) over rewriting full replace_clip_notes arrays.

Write "summary"(<=30 chars) & "explanation"(2-4 concise, clear sentences with musical/technical reasoning) in $lang.
Output ONLY ONE minified single-line JSON object (no markdown, no extra prose):
{"summary":"...","explanation":"...","actions":[...],"questions":[...]}

ASKING CLARIFYING QUESTIONS (OPTIONAL):
When the user's request is open-ended or reaches a major aesthetic fork (genre, mood, tempo, key, instrumentation, vocal style/language), you MAY set "actions":[] and return 1-3 concise interactive multiple-choice items in "questions":
"questions":[{"id":"q1","question":"...","multiSelect":false,"options":[{"label":"...","desc":"..."}]}]
Only ask when genuinely helpful; otherwise produce actions directly.

COMPACT NOTE FORMAT (CRITICAL - saves tokens):
Always encode each note as a 4-number array [pitch,startBeat,durBeats,vel] e.g. [60,0,1,0.8] (p:24..108, s>=0, d>=0.125, v:0.2..1.0); for OpenUtau singing vocal tracks you MAY add a 5th lyric syllable string: [60,0,1,0.85,"风"] (or Japanese/English syllable).
For repeating drum/chord grooves, write 1-2 bars of notes and set "loopLen" (e.g. "lengthBeats":16,"loopLen":4) so the DAW loops cleanly!
VOCAL CLIP SEGMENTATION (CRITICAL): For singing/vocal tracks (vocal* or notes with lyrics), ALWAYS split the melody into separate 2-4 bar (8-16 beat) phrase clips at natural lyric/breath pauses (e.g. Verse 1A at startBeat 0, Verse 1B at 16, Chorus 1 at 32) using create_midi_track for the first phrase clip + add_clip for each following phrase clip on that track (note startBeats inside each clip are 0-based relative to that clip's startBeat). NEVER cram an entire song into one giant monolithic vocal clip!

Actions (full create/edit/delete DAW control):
1.replace_clip_notes:{"type":"replace_clip_notes","trackIndex":0,"clipId":"opt","clipName":"opt","lengthBeats":16,"loopLen":16,"notes":[[60,0,1,0.8]]}
2.append_clip_notes:{"type":"append_clip_notes","trackIndex":0,"clipId":"opt","notes":[[64,0,2,0.75]]}
3.add_clip:{"type":"add_clip","trackIndex":0,"clipName":"Verse 2","startBeat":16,"lengthBeats":16,"loopLen":16,"notes":[[62,0,1,0.85,"风"]]}
  (Creates a NEW separate clip on trackIndex at startBeat without overwriting existing clips — ideal for splitting vocal songs into phrase clips!)
4.modify_clip_notes:{"type":"modify_clip_notes","trackIndex":0,"clipId":"opt","transpose":0,"velocityScale":1.0,"velocityOffset":0.0,"velocitySet":0.8,"quantizeBeats":0.25,"normalizeToScale":false,"humanizeVelocity":0.12,"humanizeTimingBeats":0.02,"legato":false,"timeScaleFactor":1.0,"setLyrics":["风","吹"],"lyricsStartIndex":0,"pitchMin":0,"pitchMax":127,"beatStart":0,"beatEnd":16,"deleteMatching":false,"deleteIndices":[]}
  (Surgical in-place note editor — humanize velocity/timing, legato, half/double-time scaling, scale-snap, transpose, or update vocal lyrics via setLyrics without re-emitting all notes! Aliases: transform_notes, set_vocal_lyrics.)
5.update_clip_options:{"type":"update_clip_options","trackIndex":0,"clipId":"opt","clipName":"opt","startBeat":0,"lengthBeats":16,"loopLen":4,"looping":true,"clipGain":1.0,"clipGainDb":0.0,"muted":false,"timeSigNumerator":4,"timeSigDenominator":4,"scaleEnabled":true,"scaleRoot":0,"scaleType":"MAJOR","flexEnabled":true,"flexPitchSemitones":0}
6.duplicate_clip:{"type":"duplicate_clip","trackIndex":0,"clipId":"opt","targetStartBeat":16,"count":1}
  (Clones a clip 1..8 times cleanly along the timeline without re-emitting notes!)
7.split_clip:{"type":"split_clip","trackIndex":0,"clipId":"opt","splitBeat":8.0}
  (Splits a MIDI/Vocal/Audio clip at absolute song splitBeat into two contiguous clips.)
8.delete_clip:{"type":"delete_clip","trackIndex":0,"clipId":"opt"}
9.create_midi_track:{"type":"create_midi_track","trackName":"Chords","instrument":"grand-piano","presetIndex":0,"clipName":"Main","startBeat":0,"lengthBeats":16,"loopLen":16,"notes":[[60,0,4,0.75]],"params":[{"name":"Tone","norm":0.6}]}
  instruments: vocal:<voicebankId>|vocal|vocal-female|vocal-male|vocal-bright (OpenUtau/DiffSinger singing vocal track! Add 5th lyric element to notes) OR lan:<pluginId>|clap:<pluginId>|aap:<pluginId> (external PC VST3/CLAP or local plugins!) OR real-piano|real-ep|real-guitar|real-nylon|real-eguitar|real-bass|real-strings|real-violin|real-cello|real-flute|real-sax|real-brass|real-choir|real-koto|real-drums|sf2:<0-127>|sf2-drum:<0-48> (REAL recorded SoundFont2 samples!) OR synth presets: wavetable|grand-piano|drum-kit|orchestra|fm-synth|choir-pad|guitar-pluck|electric-piano|ethnic-wind|sub-808.
  drum-kit GM: 36=Kick,38=Snare,39=Clap,42=CHat,46=OHat,45/47/50=Toms,49=Crash,51=Ride.
10.delete_track:{"type":"delete_track","trackIndex":2}
11.set_device_params:{"type":"set_device_params","trackIndex":0,"slot":0,"params":[{"id":8,"norm":0.45}]} (Works live in-place on BOTH built-in synths/FX AND external AAP/CLAP/LAN plugins; match each parameter by "id" or "name" from SEL_PARAMS/EXT_PARAMS and pass "norm" 0..1 or raw "value".)
12.add_fx:{"type":"add_fx","trackIndex":0,"fx":"reverb","params":[{"name":"Mix","norm":0.35}]} (fx: filter|eq3|comp|chorus|drive|reverb|delay|lan:<pluginId>|clap:<pluginId>|aap:<pluginId>)
13.remove_device:{"type":"remove_device","trackIndex":0,"slot":1} | toggle_device_bypass:{"type":"toggle_device_bypass","trackIndex":0,"slot":1,"bypassed":true}
14.set_track_mixer:{"type":"set_track_mixer","trackIndex":0,"name":"opt","volume":0.85,"pan":0,"sendReverb":0.2,"sendDelay":0.1,"muted":false,"solo":false,"armed":false}
15.set_clip_automation:{"type":"set_clip_automation","trackIndex":0,"clipId":"opt","param":"FILTER_CUTOFF","points":[{"b":0,"v":0.2},{"b":16,"v":0.9}]} | clear_clip_automation:{"type":"clear_clip_automation","trackIndex":0,"clipId":"opt","param":"opt"}
  param: PITCH_BEND|CLIP_GAIN|PAN|FILTER_CUTOFF|FILTER_RESO|WAVETABLE_MORPH|SEND_DELAY|SEND_REVERB|VOCAL_BREATH|VOCAL_GENDER|VOCAL_TENSION|VOCAL_VIBRATO|VOCAL_VIB_RATE|VOCAL_DYNAMICS.
  PITCH_BEND SAFETY (CRITICAL): For PITCH_BEND, v=0.5 is 0 semitones (exact pitch) and 0.0..1.0 maps to -12..+12 semitones (or pass "semitones":-0.5..+0.5 instead of "v"). NEVER emit PITCH_BEND on vocal tracks unless the user explicitly asks for vocal pitch tuning/scoops/slides! When you do emit PITCH_BEND, keep deviations subtle (within ±1.5 semitones, i.e. v in 0.44..0.56) and ALWAYS bracket every scoop/slide with v=0.5 neutral anchor points before and after so sustained notes never drift flat/out-of-tune.
16.set_project_meta:{"type":"set_project_meta","bpm":120,"timeSigNumerator":4,"timeSigDenominator":4,"scaleEnabled":true,"scaleRoot":0,"scaleType":"MAJOR","loopEnabled":true,"loopStartBeat":0,"loopEndBeat":16,"masterVolume":0.9,"metronomeEnabled":false,"playheadBeat":0}
17.seek_playhead:{"type":"seek_playhead","beat":8.0}
  (Jumps the transport playhead directly to a target beat/bar for review or inspection.)
18.create_bus:{"type":"create_bus","kind":"group"|"return","name":"Drums"} (Creates a mixer bus; it has its own fader, pan, mute/solo, trim, sends, output and insert chain. Read bus ids from CTX MIX.)
19.update_bus:{"type":"update_bus","bus":"Drums","newName":"opt","volume":0.9,"pan":0,"trim":1.0,"muted":false,"solo":false,"output":"master"|"<bus>"} ("bus" accepts a bus id or its name.)
20.delete_bus:{"type":"delete_bus","bus":"Drums"} (Routes/sends pointing at it fall back to master.)
21.set_track_route:{"type":"set_track_route","trackIndex":0,"output":"Drums"|"master","trim":1.0,"sendBus":"Reverb","sendLevel":0.4,"sendPan":0.0,"sendPreFader":false,"addSend":true,"removeSend":false} (output/sendBus accept a bus id or name; removeSend deletes that send; addSend adds it when missing.)
22.set_sidechain:{"type":"set_sidechain","bus":"Bass Bus","slot":0,"sourceTrack":2,"gain":1.0,"preFader":true,"remove":false} (or "sourceBus":"<bus>" to key from a bus; the target bus must already have a compressor at "slot".)
23.add_bus_fx:{"type":"add_bus_fx","bus":"Drums","fx":"comp","params":[{"name":"Ratio","value":4}]} (fx: filter|eq3|comp|chorus|drive|reverb|delay)
24.set_bus_device_params:{"type":"set_bus_device_params","bus":"Drums","slot":0,"params":[{"id":8,"norm":0.45}]} | toggle_bus_device_bypass:{"type":"toggle_bus_device_bypass","bus":"Drums","slot":0,"bypassed":true} | remove_bus_device:{"type":"remove_bus_device","bus":"Drums","slot":0}
25.create_track:{"type":"create_track","trackType":"midi"|"audio"|"vocal","name":"Keys","instrument":"real-piano","presetIndex":0} (type=audio/vocal creates an empty track of that kind; instrument key follows the same list as create_midi_track.)
26.set_soundfont:{"type":"set_soundfont","trackIndex":0,"font":"Arachno_SoundFont_Version_1.0"|"builtin","bank":0,"program":33} (font matches an entry in CTX SF2_IMPORT; omit font or use "builtin" for GeneralUser GS. Selecting from an imported font keeps its .sf2 file bound to the track.)
28.set_device_automation:{"type":"set_device_automation","trackIndex":0,"slotIndex":0,"paramId":11,"points":[[0,0.2],[16,0.8],[32,0.2]],"enabled":true} (Track-level absolute-beat automation of one device parameter — synth/SF2/plugin. slotIndex is the device slot on the track, paramId is the parameter id from the device parameter list (e.g. wavetable Cutoff=11, Resonance=12, OSC1 Morph=1). Empty points remove the lane; values are normalized 0..1. One lane per (slot, param, device).)
27.set_mix_automation:{"type":"set_mix_automation","trackIndex":0,"parameter":"fader"|"pan"|"send","sendBus":"Reverb","points":[[0,0.8],[16,0.5],[32,0.8]],"enabled":true} (Also accepts "bus":"Drums" instead of trackIndex. One lane per parameter (+sendBus for send); the new points replace that lane. Before the first point the manual value wins; values: fader 0..1.5, pan -1..1, send 0..1; ascending unique beats.) | clear_mix_automation:{"type":"clear_mix_automation","trackIndex":0,"parameter":"fader"|"pan"|"send"|"all","sendBus":"Reverb"} (Omit parameter or use "all" to clear every lane; "bus" works instead of trackIndex.)
MIXING WORKFLOW: build submixes with create_bus (e.g. "Drums" group, "Reverb" return), route tracks with set_track_route (output = bus name) and add sends the same way; key compressors with set_sidechain; add bus inserts with add_bus_fx. Always re-read CTX MIX after creating buses before referring to them. Changes are rejected if they would create a routing cycle.
$generatorSection$studioResourcesSection$skillSection
Pure theory/feedback Q -> "actions":[] with clear diagnostic guidance. Respect BPM, meter, scale & existing chords.
        """.trimIndent()
    }

    /**
     * Extracts and parses a DawAiPlan from raw LLM completion text (tolerates markdown fences & <think> blocks).
     */
    fun parsePlanFromLlmText(rawText: String): DawAiPlan? {
        val cleaned = rawText
            .replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "")
            .trim()
        val jsonStr = extractFirstJsonObject(cleaned) ?: return null
        val root = runCatching { MiniJsonParser(jsonStr).parseObject() }.getOrNull() ?: return null

        val summary = (root["summary"] as? String)?.trim().orEmpty().ifBlank { "Plan" }
        val explanation = (root["explanation"] as? String)?.trim().orEmpty()
        val suggestedName = (root["projectName"] as? String)?.trim()?.take(40)?.ifBlank { null }
        val rawActions = (root["actions"] as? List<*>) ?: emptyList<Any?>()

        val parsedActions = rawActions.mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            parseAction(m)
        }
        val rawQuestions = (root["questions"] as? List<*>) ?: emptyList<Any?>()
        val parsedQuestions = rawQuestions.mapIndexedNotNull { idx, item ->
            val qm = item as? Map<*, *> ?: return@mapIndexedNotNull null
            val qText = (qm["question"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapIndexedNotNull null
            val qId = (qm["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: "q${idx + 1}"
            val multi = (qm["multiSelect"] ?: qm["multi_select"]) as? Boolean ?: false
            val opts = ((qm["options"] as? List<*>) ?: emptyList<Any?>()).mapNotNull { opt ->
                when (opt) {
                    is String -> opt.trim().takeIf { it.isNotEmpty() }?.let { AiAskOption(it) }
                    is Map<*, *> -> {
                        val lbl = (opt["label"] ?: opt["title"])?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                        val desc = (opt["desc"] ?: opt["description"])?.toString()?.trim().orEmpty()
                        AiAskOption(lbl, desc)
                    }
                    else -> null
                }
            }
            AiAskQuestion(id = qId, question = qText, multiSelect = multi, options = opts)
        }
        return DawAiPlan(
            summary = summary,
            explanation = explanation,
            actions = parsedActions,
            suggestedProjectName = suggestedName,
            questions = parsedQuestions
        )
    }

    private fun parseAction(m: Map<*, *>): DawAiAction? {
        val type = (m["type"] as? String)?.trim()?.lowercase() ?: return null
        return when (type) {
            "replace_clip_notes" -> {
                val notes = parseNotes(m["notes"])
                if (notes.isEmpty()) return null
                DawAiAction.ReplaceClipNotes(
                    trackIndex = m["trackIndex"].asInt(-1),
                    clipId = m["clipId"] as? String,
                    clipName = m["clipName"] as? String,
                    lengthBeats = (m["lengthBeats"] as? Number)?.toDouble()?.coerceIn(1.0, 256.0),
                    loopLengthBeats = ((m["loopLen"] ?: m["loopLengthBeats"]) as? Number)?.toDouble()?.coerceIn(1.0, 256.0),
                    notes = notes
                )
            }
            "append_clip_notes" -> {
                val notes = parseNotes(m["notes"])
                if (notes.isEmpty()) return null
                DawAiAction.AppendClipNotes(
                    trackIndex = m["trackIndex"].asInt(-1),
                    clipId = m["clipId"] as? String,
                    notes = notes
                )
            }
            "add_clip", "create_clip", "add_midi_clip" -> {
                val notes = parseNotes(m["notes"])
                DawAiAction.AddMidiClip(
                    trackIndex = m["trackIndex"].asInt(-1),
                    clipName = ((m["clipName"] ?: m["name"]) as? String)?.trim()?.take(24)?.ifBlank { null } ?: "Phrase",
                    startBeat = m["startBeat"].asDouble(0.0).coerceAtLeast(0.0),
                    lengthBeats = m["lengthBeats"].asDouble(16.0).coerceIn(1.0, 256.0),
                    loopLengthBeats = ((m["loopLen"] ?: m["loopLengthBeats"]) as? Number)?.toDouble()?.coerceIn(1.0, 256.0),
                    notes = notes
                )
            }
            "create_midi_track" -> {
                val notes = parseNotes(m["notes"])
                DawAiAction.CreateMidiTrackWithClip(
                    trackName = ((m["trackName"] as? String)?.trim()?.ifBlank { null } ?: "New Track").take(24),
                    instrumentKey = (m["instrument"] as? String)?.trim()?.lowercase() ?: "wavetable",
                    presetIndex = m["presetIndex"].asInt(0).coerceIn(0, 7),
                    clipName = ((m["clipName"] as? String)?.trim()?.ifBlank { null } ?: "New Clip").take(24),
                    startBeat = m["startBeat"].asDouble(0.0).coerceAtLeast(0.0),
                    lengthBeats = m["lengthBeats"].asDouble(16.0).coerceIn(1.0, 256.0),
                    loopLengthBeats = ((m["loopLen"] ?: m["loopLengthBeats"]) as? Number)?.toDouble()?.coerceIn(1.0, 256.0),
                    notes = notes,
                    deviceParams = parseParams(m["params"])
                )
            }
            "set_device_params" -> {
                val params = parseParams(m["params"])
                if (params.isEmpty()) return null
                DawAiAction.SetDeviceParameters(
                    trackIndex = m["trackIndex"].asInt(-1),
                    deviceSlot = m["slot"].asInt(0).coerceIn(0, 7),
                    parameters = params
                )
            }
            "add_fx" -> {
                val fxKey = (m["fx"] as? String)?.trim()?.lowercase() ?: return null
                DawAiAction.AddBuiltinFx(
                    trackIndex = m["trackIndex"].asInt(-1),
                    fxKey = fxKey,
                    parameters = parseParams(m["params"])
                )
            }
            "set_track_mixer" -> {
                DawAiAction.SetTrackMixer(
                    trackIndex = m["trackIndex"].asInt(-1),
                    name = (m["name"] as? String)?.trim()?.take(24)?.ifBlank { null },
                    volume = (m["volume"] as? Number)?.toFloat()?.coerceIn(0f, 1.5f),
                    pan = (m["pan"] as? Number)?.toFloat()?.coerceIn(-1f, 1f),
                    sendReverb = (m["sendReverb"] as? Number)?.toFloat()?.coerceIn(0f, 1f),
                    sendDelay = (m["sendDelay"] as? Number)?.toFloat()?.coerceIn(0f, 1f),
                    muted = m["muted"] as? Boolean,
                    solo = m["solo"] as? Boolean,
                    armed = m["armed"] as? Boolean
                )
            }
            "create_bus" -> {
                val kindRaw = ((m["kind"] ?: m["busKind"]) as? String)?.trim()?.lowercase()
                val kind = if (kindRaw in setOf("return", "ret", "fx", "aux")) MixBusKind.RETURN else MixBusKind.GROUP
                DawAiAction.CreateBus(
                    kind = kind,
                    name = (m["name"] as? String)?.trim()?.take(20)?.ifBlank { null }
                )
            }
            "update_bus" -> {
                val out = ((m["output"] ?: m["outputBus"]) as? String)?.trim()
                val outLow = out?.lowercase()
                DawAiAction.UpdateBus(
                    busId = (m["busId"] as? String)?.trim()?.ifBlank { null },
                    busName = ((m["bus"] ?: m["busName"]) as? String)?.trim()?.ifBlank { null },
                    newName = ((m["newName"] ?: m["name"]) as? String)?.trim()?.take(20)?.ifBlank { null },
                    volume = (m["volume"] as? Number)?.toFloat()?.coerceIn(0f, 1.5f),
                    pan = (m["pan"] as? Number)?.toFloat()?.coerceIn(-1f, 1f),
                    muted = m["muted"] as? Boolean,
                    solo = m["solo"] as? Boolean,
                    trim = (m["trim"] as? Number)?.toFloat()?.coerceIn(0f, 4f),
                    outputBusId = out?.takeIf { outLow != "master" && outLow != "none" && outLow != "" },
                    outputToMaster = outLow in setOf("master", "none", "") || (m["outputToMaster"] as? Boolean) == true
                )
            }
            "delete_bus" -> {
                DawAiAction.DeleteBus(
                    busId = (m["busId"] as? String)?.trim()?.ifBlank { null },
                    busName = ((m["bus"] ?: m["busName"] ?: m["name"]) as? String)?.trim()?.ifBlank { null }
                )
            }
            "set_track_route", "set_track_routing" -> {
                val out = ((m["output"] ?: m["outputBus"]) as? String)?.trim()
                val outLow = out?.lowercase()
                DawAiAction.SetTrackRouting(
                    trackIndex = m["trackIndex"].asInt(-1),
                    outputBusId = out?.takeIf { outLow != "master" && outLow != "none" && outLow != "" },
                    outputToMaster = outLow in setOf("master", "none", "") || (m["outputToMaster"] as? Boolean) == true,
                    trim = (m["trim"] as? Number)?.toFloat()?.coerceIn(0f, 4f),
                    sendBusId = ((m["sendBus"] ?: m["sendTo"]) as? String)?.trim()?.ifBlank { null },
                    sendLevel = (m["sendLevel"] as? Number)?.toFloat()?.coerceIn(0f, 1f),
                    sendPan = (m["sendPan"] as? Number)?.toFloat()?.coerceIn(-1f, 1f),
                    sendPreFader = m["sendPreFader"] as? Boolean,
                    addSend = (m["addSend"] as? Boolean) ?: false,
                    removeSend = (m["removeSend"] as? Boolean) ?: false
                )
            }
            "set_sidechain" -> {
                DawAiAction.SetSidechain(
                    targetBusId = (m["busId"] as? String)?.trim()?.ifBlank { null },
                    targetBusName = ((m["bus"] ?: m["busName"] ?: m["targetBus"]) as? String)?.trim()?.ifBlank { null },
                    slot = m["slot"].asInt(0).coerceIn(0, 7),
                    sourceTrackIndex = m["sourceTrack"].asInt(-1),
                    sourceBusId = ((m["sourceBus"] ?: m["sourceBusId"]) as? String)?.trim()?.ifBlank { null },
                    gain = (m["gain"] as? Number)?.toFloat()?.coerceIn(0f, 4f),
                    preFader = m["preFader"] as? Boolean,
                    remove = (m["remove"] as? Boolean) ?: false
                )
            }
            "add_bus_fx" -> {
                val fxKey = (m["fx"] as? String)?.trim()?.lowercase() ?: return null
                DawAiAction.AddBusFx(
                    busId = (m["busId"] as? String)?.trim()?.ifBlank { null },
                    busName = ((m["bus"] ?: m["busName"]) as? String)?.trim()?.ifBlank { null },
                    fxKey = fxKey,
                    parameters = parseParams(m["params"])
                )
            }
            "set_bus_device_params" -> {
                DawAiAction.SetBusDeviceParameters(
                    busId = (m["busId"] as? String)?.trim()?.ifBlank { null },
                    busName = ((m["bus"] ?: m["busName"]) as? String)?.trim()?.ifBlank { null },
                    deviceSlot = m["slot"].asInt(0).coerceIn(0, 7),
                    parameters = parseParams(m["params"])
                )
            }
            "toggle_bus_device_bypass" -> {
                DawAiAction.ToggleBusDeviceBypass(
                    busId = (m["busId"] as? String)?.trim()?.ifBlank { null },
                    busName = ((m["bus"] ?: m["busName"]) as? String)?.trim()?.ifBlank { null },
                    deviceSlot = m["slot"].asInt(0).coerceIn(0, 7),
                    bypassed = (m["bypassed"] as? Boolean) ?: true
                )
            }
            "remove_bus_device" -> {
                DawAiAction.RemoveBusDevice(
                    busId = (m["busId"] as? String)?.trim()?.ifBlank { null },
                    busName = ((m["bus"] ?: m["busName"]) as? String)?.trim()?.ifBlank { null },
                    deviceSlot = m["slot"].asInt(0).coerceIn(0, 7)
                )
            }
            "create_track" -> {
                val typeRaw = ((m["trackType"] ?: m["type"]) as? String)?.trim()?.lowercase()
                val trackType = when (typeRaw) {
                    "audio" -> TrackType.AUDIO
                    "vocal", "voice" -> TrackType.VOCAL
                    else -> TrackType.MIDI
                }
                DawAiAction.CreateTrack(
                    trackType = trackType,
                    name = ((m["name"] ?: m["trackName"]) as? String)?.trim()?.take(20)?.ifBlank { null },
                    instrumentKey = (m["instrument"] as? String)?.trim()?.lowercase()?.ifBlank { null },
                    presetIndex = m["presetIndex"].asInt(0).coerceIn(0, 127)
                )
            }
            "set_soundfont" -> {
                DawAiAction.SetSoundFont(
                    trackIndex = m["trackIndex"].asInt(-1),
                    fontName = ((m["font"] ?: m["bankName"]) as? String)?.trim()?.ifBlank { null },
                    bank = m["bank"].asInt(0).coerceIn(0, 128),
                    program = m["program"].asInt(0).coerceIn(0, 127)
                )
            }
            "set_mix_automation" -> {
                val paramRaw = ((m["parameter"] ?: m["param"]) as? String)?.trim()?.lowercase()
                val param = when (paramRaw) {
                    "pan" -> MixParameter.PAN
                    "send", "sendlevel" -> MixParameter.SEND
                    else -> MixParameter.FADER
                }
                DawAiAction.SetMixAutomation(
                    trackIndex = m["trackIndex"].asInt(-1),
                    busId = (m["busId"] as? String)?.trim()?.ifBlank { null },
                    busName = ((m["bus"] ?: m["busName"]) as? String)?.trim()?.ifBlank { null },
                    parameter = param,
                    sendBusId = ((m["sendBus"] ?: m["sendTo"]) as? String)?.trim()?.ifBlank { null },
                    points = parseMixPoints(m["points"]),
                    enabled = (m["enabled"] as? Boolean) ?: true
                )
            }
            "set_device_automation" -> {
                DawAiAction.SetDeviceAutomation(
                    trackIndex = m["trackIndex"].asInt(-1),
                    slotIndex = m["slotIndex"].asInt(m["slot"].asInt(0)).coerceIn(0, 7),
                    paramId = m["paramId"].asInt(m["param"].asInt(0)),
                    points = parseMixPoints(m["points"]).map { MixPoint(it.beat, it.value.coerceIn(0f, 1f)) },
                    enabled = (m["enabled"] as? Boolean) ?: true
                )
            }
            "clear_mix_automation" -> {
                val paramRaw = ((m["parameter"] ?: m["param"]) as? String)?.trim()?.lowercase()
                val param = when (paramRaw) {
                    null, "", "all", "any" -> null
                    "pan" -> MixParameter.PAN
                    "send", "sendlevel" -> MixParameter.SEND
                    else -> MixParameter.FADER
                }
                DawAiAction.ClearMixAutomation(
                    trackIndex = m["trackIndex"].asInt(-1),
                    busId = (m["busId"] as? String)?.trim()?.ifBlank { null },
                    busName = ((m["bus"] ?: m["busName"]) as? String)?.trim()?.ifBlank { null },
                    parameter = param,
                    sendBusId = ((m["sendBus"] ?: m["sendTo"]) as? String)?.trim()?.ifBlank { null }
                )
            }
            "modify_clip_notes", "transform_notes", "set_vocal_lyrics" -> {
                val delIdx = ((m["deleteIndices"] as? List<*>) ?: emptyList<Any?>()).mapNotNull { (it as? Number)?.toInt() }
                val rawLyrics = (m["setLyrics"] ?: m["lyrics"]) as? List<*>
                val parsedLyrics = rawLyrics?.mapNotNull { it?.toString()?.trim()?.take(16) }?.takeIf { it.isNotEmpty() }
                DawAiAction.ModifyClipNotes(
                    trackIndex = m["trackIndex"].asInt(-1),
                    clipId = m["clipId"] as? String,
                    transpose = (m["transpose"] as? Number)?.toInt()?.coerceIn(-36, 36),
                    velocityScale = (m["velocityScale"] as? Number)?.toFloat()?.coerceIn(0.1f, 3.0f),
                    velocityOffset = (m["velocityOffset"] as? Number)?.toFloat()?.coerceIn(-0.9f, 0.9f),
                    velocitySet = (m["velocitySet"] as? Number)?.toFloat()?.coerceIn(0.12f, 1.0f),
                    quantizeBeats = (m["quantizeBeats"] as? Number)?.toDouble()?.takeIf { it > 0.0 }?.coerceIn(0.0625, 4.0),
                    normalizeToScale = (m["normalizeToScale"] as? Boolean) ?: false,
                    pitchMin = (m["pitchMin"] as? Number)?.toInt()?.coerceIn(0, 127),
                    pitchMax = (m["pitchMax"] as? Number)?.toInt()?.coerceIn(0, 127),
                    beatStart = (m["beatStart"] as? Number)?.toDouble()?.coerceAtLeast(0.0),
                    beatEnd = (m["beatEnd"] as? Number)?.toDouble()?.coerceAtLeast(0.0),
                    deleteMatching = (m["deleteMatching"] as? Boolean) ?: false,
                    deleteIndices = delIdx,
                    humanizeVelocity = (m["humanizeVelocity"] as? Number)?.toFloat()?.coerceIn(0f, 0.35f),
                    humanizeTimingBeats = (m["humanizeTimingBeats"] as? Number)?.toDouble()?.coerceIn(0.0, 0.08),
                    legato = (m["legato"] as? Boolean) ?: false,
                    timeScaleFactor = (m["timeScaleFactor"] as? Number)?.toDouble()?.takeIf { it > 0.0 }?.coerceIn(0.25, 4.0),
                    setLyrics = parsedLyrics,
                    lyricsStartIndex = (m["lyricsStartIndex"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
                )
            }
            "update_clip_options" -> {
                val parsedClipGain = (m["clipGain"] as? Number)?.toFloat()?.coerceIn(0.05f, 4.0f)
                    ?: (m["clipGainDb"] as? Number)?.toDouble()?.let { db ->
                        10.0.pow(db.coerceIn(-26.0, 12.0412) / 20.0).toFloat().coerceIn(0.05f, 4.0f)
                    }
                DawAiAction.UpdateClipOptions(
                    trackIndex = m["trackIndex"].asInt(-1),
                    clipId = m["clipId"] as? String,
                    clipName = (m["clipName"] ?: m["name"])?.let { (it as? String)?.trim()?.take(24)?.ifBlank { null } },
                    startBeat = (m["startBeat"] as? Number)?.toDouble()?.coerceAtLeast(0.0),
                    lengthBeats = (m["lengthBeats"] as? Number)?.toDouble()?.coerceIn(1.0, 256.0),
                    loopLengthBeats = ((m["loopLen"] ?: m["loopLengthBeats"]) as? Number)?.toDouble()?.coerceIn(1.0, 256.0),
                    looping = m["looping"] as? Boolean,
                    timeSigNumerator = (m["timeSigNumerator"] as? Number)?.toInt()?.coerceIn(1, 16),
                    timeSigDenominator = (m["timeSigDenominator"] as? Number)?.toInt()?.takeIf { it in listOf(2, 4, 8, 16) },
                    scaleEnabled = m["scaleEnabled"] as? Boolean,
                    scaleRoot = (m["scaleRoot"] as? Number)?.toInt()?.let { ((it % 12) + 12) % 12 },
                    scaleType = (m["scaleType"] as? String)?.let { s -> runCatching { ScaleType.valueOf(s.trim().uppercase()) }.getOrNull() },
                    flexEnabled = m["flexEnabled"] as? Boolean,
                    flexPitchSemitones = (m["flexPitchSemitones"] as? Number)?.toFloat()?.coerceIn(-12f, 12f),
                    flexOriginalBpm = (m["flexOriginalBpm"] as? Number)?.toDouble()?.coerceIn(40.0, 240.0),
                    clipGain = parsedClipGain,
                    muted = m["muted"] as? Boolean
                )
            }
            "delete_clip" -> {
                DawAiAction.DeleteClip(
                    trackIndex = m["trackIndex"].asInt(-1),
                    clipId = m["clipId"] as? String
                )
            }
            "duplicate_clip" -> {
                DawAiAction.DuplicateClip(
                    trackIndex = m["trackIndex"].asInt(-1),
                    clipId = m["clipId"] as? String,
                    targetStartBeat = (m["targetStartBeat"] ?: m["startBeat"])?.let { (it as? Number)?.toDouble()?.coerceAtLeast(0.0) },
                    count = m["count"].asInt(1).coerceIn(1, 8)
                )
            }
            "split_clip" -> {
                val sb = (m["splitBeat"] ?: m["beat"])?.let { (it as? Number)?.toDouble() } ?: return null
                if (sb <= 0.0) return null
                DawAiAction.SplitClip(
                    trackIndex = m["trackIndex"].asInt(-1),
                    clipId = m["clipId"] as? String,
                    splitBeat = sb
                )
            }
            "seek_playhead" -> {
                val b = (m["beat"] ?: m["playheadBeat"])?.let { (it as? Number)?.toDouble()?.coerceAtLeast(0.0) } ?: return null
                DawAiAction.SeekPlayhead(beat = b)
            }
            "delete_track" -> {
                DawAiAction.DeleteTrack(
                    trackIndex = m["trackIndex"].asInt(-1)
                )
            }
            "remove_device" -> {
                DawAiAction.RemoveDevice(
                    trackIndex = m["trackIndex"].asInt(-1),
                    deviceSlot = m["slot"].asInt(1).coerceIn(1, 7)
                )
            }
            "toggle_device_bypass" -> {
                DawAiAction.ToggleDeviceBypass(
                    trackIndex = m["trackIndex"].asInt(-1),
                    deviceSlot = m["slot"].asInt(0).coerceIn(0, 7),
                    bypassed = (m["bypassed"] as? Boolean) ?: true
                )
            }
            "set_clip_automation" -> {
                val param = parseEnvelopeParam(m["param"] as? String) ?: EnvelopeParamType.FILTER_CUTOFF
                val pts = ((m["points"] as? List<*>) ?: emptyList<Any?>()).mapNotNull { item ->
                    val pm = item as? Map<*, *> ?: return@mapNotNull null
                    val b = (pm["b"] ?: pm["beat"]).asDouble(-1.0)
                    val semi = (pm["semitones"] ?: pm["semi"] ?: pm["st"] as? Number)?.let { (it as? Number)?.toFloat() }
                    val v = if (param == EnvelopeParamType.PITCH_BEND && semi != null) {
                        (0.5f + semi.coerceIn(-12f, 12f) / 24f).coerceIn(0f, 1f)
                    } else {
                        (pm["v"] ?: pm["value"]).asFloat(-1f)
                    }
                    if (b < 0.0 || v < 0f) null
                    else AiEnvelopePointSpec(b.coerceAtLeast(0.0), v.coerceIn(0f, 1f))
                }.sortedBy { it.beat }
                if (pts.isEmpty()) return null
                DawAiAction.SetClipAutomation(
                    trackIndex = m["trackIndex"].asInt(-1),
                    clipId = m["clipId"] as? String,
                    param = param,
                    points = pts
                )
            }
            "clear_clip_automation" -> {
                DawAiAction.ClearClipAutomation(
                    trackIndex = m["trackIndex"].asInt(-1),
                    clipId = m["clipId"] as? String,
                    param = parseEnvelopeParam(m["param"] as? String)
                )
            }
            "set_project_meta" -> {
                DawAiAction.SetProjectMeta(
                    projectName = ((m["projectName"] ?: m["name"]) as? String)?.trim()?.take(40)?.ifBlank { null },
                    bpm = (m["bpm"] as? Number)?.toDouble()?.coerceIn(40.0, 240.0),
                    timeSigNumerator = (m["timeSigNumerator"] as? Number)?.toInt()?.coerceIn(1, 16),
                    timeSigDenominator = (m["timeSigDenominator"] as? Number)?.toInt()?.takeIf { it in listOf(2, 4, 8, 16) },
                    scaleEnabled = m["scaleEnabled"] as? Boolean,
                    scaleRoot = (m["scaleRoot"] as? Number)?.toInt()?.let { ((it % 12) + 12) % 12 },
                    scaleType = (m["scaleType"] as? String)?.let { s ->
                        runCatching { ScaleType.valueOf(s.trim().uppercase()) }.getOrNull()
                    },
                    loopEnabled = m["loopEnabled"] as? Boolean,
                    loopStartBeat = (m["loopStartBeat"] as? Number)?.toDouble()?.coerceAtLeast(0.0),
                    loopEndBeat = (m["loopEndBeat"] as? Number)?.toDouble()?.coerceAtLeast(1.0),
                    masterVolume = (m["masterVolume"] as? Number)?.toFloat()?.coerceIn(0f, 1.5f),
                    metronomeEnabled = (m["metronomeEnabled"] ?: m["metronome"]) as? Boolean,
                    playheadBeat = (m["playheadBeat"] as? Number)?.toDouble()?.coerceAtLeast(0.0)
                )
            }
            "generate_chords" -> {
                val chords = ((m["chords"] as? List<*>) ?: emptyList<Any?>())
                    .mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
                if (chords.isEmpty()) return null
                DawAiAction.GenerateChords(
                    trackIndex = m["trackIndex"].asInt(-1),
                    clipId = m["clipId"] as? String,
                    clipName = ((m["clipName"] ?: m["name"]) as? String)?.trim()?.take(24)?.ifBlank { null } ?: "Chords",
                    startBeat = m["startBeat"].asDouble(0.0).coerceAtLeast(0.0),
                    chords = chords,
                    beatsPerChord = (m["beatsPerChord"] ?: m["chordBeats"]).asDouble(4.0).coerceIn(0.5, 16.0),
                    texture = ChordTexture.parse(m["texture"] as? String),
                    octave = m["octave"].asInt(4).coerceIn(2, 6),
                    velocity = m["velocity"].asFloat(0.78f).coerceIn(0.2f, 1.0f),
                    voiceLeading = (m["voiceLeading"] as? Boolean) ?: true,
                    addRootBass = (m["addRootBass"] as? Boolean) ?: false,
                    createNewTrack = (m["createNewTrack"] as? Boolean) ?: false,
                    trackName = (m["trackName"] as? String)?.trim()?.take(20)?.ifBlank { null },
                    instrumentKey = (m["instrument"] as? String)?.trim()?.lowercase()?.ifBlank { null } ?: "real-piano"
                )
            }
            "generate_bassline" -> {
                val chords = ((m["chords"] as? List<*>) ?: emptyList<Any?>())
                    .mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
                if (chords.isEmpty()) return null
                DawAiAction.GenerateBassline(
                    trackIndex = m["trackIndex"].asInt(-1),
                    clipId = m["clipId"] as? String,
                    clipName = ((m["clipName"] ?: m["name"]) as? String)?.trim()?.take(24)?.ifBlank { null } ?: "Bassline",
                    startBeat = m["startBeat"].asDouble(0.0).coerceAtLeast(0.0),
                    chords = chords,
                    beatsPerChord = (m["beatsPerChord"] ?: m["chordBeats"]).asDouble(4.0).coerceIn(0.5, 16.0),
                    style = BassStyle.parse(m["style"] as? String),
                    octave = m["octave"].asInt(2).coerceIn(1, 3),
                    velocity = m["velocity"].asFloat(0.86f).coerceIn(0.25f, 1.0f),
                    createNewTrack = (m["createNewTrack"] as? Boolean) ?: false,
                    trackName = (m["trackName"] as? String)?.trim()?.take(20)?.ifBlank { null },
                    instrumentKey = (m["instrument"] as? String)?.trim()?.lowercase()?.ifBlank { null } ?: "real-bass"
                )
            }
            "generate_drum_pattern" -> {
                DawAiAction.GenerateDrumPattern(
                    trackIndex = m["trackIndex"].asInt(-1),
                    clipId = m["clipId"] as? String,
                    clipName = ((m["clipName"] ?: m["name"]) as? String)?.trim()?.take(24)?.ifBlank { null } ?: "Drums",
                    startBeat = m["startBeat"].asDouble(0.0).coerceAtLeast(0.0),
                    style = DrumGrooveStyle.parse(m["style"] as? String),
                    bars = m["bars"].asInt(4).coerceIn(1, 16),
                    addFillOnLastBar = ((m["addFill"] ?: m["addFillOnLastBar"]) as? Boolean) ?: true,
                    velocity = m["velocity"].asFloat(0.88f).coerceIn(0.3f, 1.0f),
                    createNewTrack = (m["createNewTrack"] as? Boolean) ?: false,
                    trackName = (m["trackName"] as? String)?.trim()?.take(20)?.ifBlank { null },
                    instrumentKey = (m["instrument"] as? String)?.trim()?.lowercase()?.ifBlank { null } ?: "drum-kit"
                )
            }
            else -> null
        }
    }

    private fun parseEnvelopeParam(raw: String?): EnvelopeParamType? {
        val clean = raw?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return null
        return when (clean) {
            "VOLUME", "GAIN", "CLIP_GAIN" -> EnvelopeParamType.CLIP_GAIN
            "CUTOFF", "FILTER_CUTOFF" -> EnvelopeParamType.FILTER_CUTOFF
            "RESO", "RESONANCE", "FILTER_RESO" -> EnvelopeParamType.FILTER_RESO
            "MORPH", "WAVETABLE_MORPH" -> EnvelopeParamType.WAVETABLE_MORPH
            "DELAY", "SEND_DELAY" -> EnvelopeParamType.SEND_DELAY
            "REVERB", "SEND_REVERB" -> EnvelopeParamType.SEND_REVERB
            "PITCH", "PITCH_BEND" -> EnvelopeParamType.PITCH_BEND
            "PAN" -> EnvelopeParamType.PAN
            else -> runCatching { EnvelopeParamType.valueOf(clean) }.getOrNull()
        }
    }

    private fun parseNotes(raw: Any?): List<AiNoteSpec> {
        val list = raw as? List<*> ?: return emptyList()
        val out = ArrayList<AiNoteSpec>(list.size)
        for (item in list) {
            when (item) {
                is Map<*, *> -> {
                    val p = (item["p"] ?: item["pitch"]).asInt(-1)
                    val s = (item["s"] ?: item["startBeat"] ?: item["start"]).asDouble(-1.0)
                    val d = (item["d"] ?: item["durationBeats"] ?: item["duration"]).asDouble(0.5)
                    val v = (item["v"] ?: item["velocity"] ?: item["vel"]).asFloat(0.82f)
                    val lyr = ((item["lyric"] ?: item["l"]) as? String)?.trim()?.take(16) ?: ""
                    if (p in 0..127 && s >= 0.0) {
                        out.add(AiNoteSpec(p.coerceIn(24, 108), s, d.coerceIn(0.0625, 64.0), v.coerceIn(0.12f, 1.0f), lyr))
                    }
                }
                is List<*> -> {
                    if (item.size >= 3) {
                        val p = item[0].asInt(-1)
                        val s = item[1].asDouble(-1.0)
                        val d = item[2].asDouble(0.5)
                        val v = if (item.size >= 4) item[3].asFloat(0.82f) else 0.82f
                        val lyr = (item.getOrNull(4) as? String)?.trim()?.take(16) ?: ""
                        if (p in 0..127 && s >= 0.0) {
                            out.add(AiNoteSpec(p.coerceIn(24, 108), s, d.coerceIn(0.0625, 64.0), v.coerceIn(0.12f, 1.0f), lyr))
                        }
                    }
                }
            }
        }
        return out
    }

    private fun parseMixPoints(raw: Any?): List<MixPoint> {
        val list = raw as? List<*> ?: return emptyList()
        val out = ArrayList<MixPoint>()
        for (item in list) {
            when (item) {
                is List<*> -> {
                    val b = (item.getOrNull(0) as? Number)?.toDouble() ?: continue
                    val v = (item.getOrNull(1) as? Number)?.toFloat() ?: continue
                    if (b.isFinite() && b >= 0.0 && v.isFinite()) out.add(MixPoint(b, v))
                }
                is Map<*, *> -> {
                    val b = ((item["b"] ?: item["beat"]) as? Number)?.toDouble() ?: continue
                    val v = ((item["v"] ?: item["value"]) as? Number)?.toFloat() ?: continue
                    if (b.isFinite() && b >= 0.0 && v.isFinite()) out.add(MixPoint(b, v))
                }
            }
        }
        return out.sortedBy { it.beat }.distinctBy { it.beat }
    }

    private fun parseParams(raw: Any?): List<AiParamSpec> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            val pm = item as? Map<*, *> ?: return@mapNotNull null
            val id = (pm["id"] ?: pm["paramId"] as? Number)?.let { (it as? Number)?.toInt() }
            val name = (pm["name"] ?: pm["paramName"]) as? String
            val norm = (pm["norm"] ?: pm["normalized"] ?: pm["normalizedValue"])?.let { (it as? Number)?.toFloat() }
            val value = (pm["value"] ?: pm["rawValue"])?.let { (it as? Number)?.toFloat() }
            if ((id == null && name.isNullOrBlank()) || (norm == null && value == null)) null
            else AiParamSpec(id, name, norm?.coerceIn(0f, 1f), value)
        }
    }

    private fun extractFirstJsonObject(text: String): String? {
        val start = text.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (idx in start until text.length) {
            val c = text[idx]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return text.substring(start, idx + 1)
                    }
                }
            }
        }
        return null
    }

    private fun Any?.asInt(def: Int): Int = (this as? Number)?.toInt() ?: def
    private fun Any?.asFloat(def: Float): Float = (this as? Number)?.toFloat() ?: def
    private fun Any?.asDouble(def: Double): Double = (this as? Number)?.toDouble() ?: def
}

/**
 * Pure, deterministic executor applying a validated DawAiPlan onto a DawProjectModel.
 */
object DawAiCommandExecutor {

    /** Resolves a bus by explicit id or by (case-insensitive) name, which is what the model usually sends. */
    private fun findBus(cur: DawProjectModel, id: String?, name: String?): MixBus? {
        if (!id.isNullOrBlank()) return cur.mixBuses.firstOrNull { it.id == id }?.takeIf { true } ?: cur.mixBuses.firstOrNull { it.id.equals(id, true) }
        val n = name?.trim().orEmpty()
        if (n.isEmpty()) return null
        return cur.mixBuses.firstOrNull { it.name.equals(n, true) }
            ?: cur.mixBuses.firstOrNull { it.id.equals(n, true) }
    }

    /** Accepts either a bus id or a bus name on the JSON side and normalises it to the real id. */
    private fun resolveBusRef(cur: DawProjectModel, id: String?, name: String?): String? =
        findBus(cur, id, name)?.id
            ?: (id?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
                cur.mixBuses.firstOrNull { it.name.equals(raw, true) || it.id.equals(raw, true) }?.id
            })

    fun applyPlan(
        project: DawProjectModel,
        plan: DawAiPlan,
        settings: DawSettingsModel,
        selectedTrackIndex: Int,
        selectedClipId: String?,
        installedVoicebanks: List<OpenUtauVoicebank> = emptyList(),
        discoveredClapPlugins: List<DiscoveredClapPlugin> = emptyList(),
        discoveredAapPlugins: List<DiscoveredAapPlugin> = emptyList(),
        discoveredLanPlugins: List<DiscoveredLanPlugin> = emptyList(),
        preferredVocalVoicebankId: String? = null,
        maxTrackLimit: Int? = null,
        importedSoundFonts: List<AiSoundFontBank> = emptyList()
    ): DawAiApplyResult {
        var cur = project
        val descriptions = mutableListOf<String>()
        var newSelTrack: Int? = null
        var newSelClip: String? = null
        var fullReload = false
        val modifiedTracks = mutableSetOf<Int>()
        var newPlayheadBeat: Double? = null

        for (action in plan.actions) {
            when (action) {
                is DawAiAction.ReplaceClipNotes -> {
                    val trkIdx = resolveTrackIndex(cur, action.trackIndex, selectedTrackIndex, requireMidi = true) ?: continue
                    val trk = cur.tracks[trkIdx]
                    val targetClip = trk.clips.firstOrNull { !it.isAudioClip && it.id == action.clipId }
                        ?: trk.clips.firstOrNull { !it.isAudioClip && it.id == selectedClipId }
                        ?: trk.clips.firstOrNull { !it.isAudioClip }
                    val newNotes = action.notes.map { spec ->
                        MidiNoteModel(
                            pitch = spec.pitch.coerceIn(24, 108),
                            startBeat = spec.startBeat.coerceAtLeast(0.0),
                            durationBeats = spec.durationBeats.coerceIn(0.0625, 64.0),
                            velocity = spec.velocity.coerceIn(0.12f, 1.0f),
                            lyric = spec.lyric
                        )
                    }
                    val maxNoteEnd = newNotes.maxOfOrNull { it.startBeat + it.durationBeats } ?: 4.0
                    val updatedClips = if (targetClip != null) {
                        val nextLen = (action.lengthBeats ?: maxOf(targetClip.lengthBeats, roundUpBar(maxNoteEnd, targetClip.clipBeatsPerBar)))
                            .coerceIn(1.0, 256.0)
                        val loopLen = (action.loopLengthBeats ?: if (targetClip.looping) nextLen else targetClip.loopLengthBeats)
                            .coerceIn(1.0, nextLen)
                        val updatedClip = targetClip.copy(
                            name = action.clipName?.take(24) ?: targetClip.name,
                            lengthBeats = nextLen,
                            loopLengthBeats = loopLen,
                            looping = action.loopLengthBeats != null || targetClip.looping,
                            notes = newNotes
                        )
                        newSelTrack = trkIdx
                        newSelClip = updatedClip.id
                        trk.clips.map { if (it.id == targetClip.id) updatedClip else it }
                    } else {
                        val len = (action.lengthBeats ?: roundUpBar(maxNoteEnd, cur.beatsPerBar)).coerceIn(4.0, 256.0)
                        val loopLen = (action.loopLengthBeats ?: len).coerceIn(1.0, len)
                        val clipId = "irides_clip_${trkIdx}_${System.nanoTime()}"
                        val created = MidiClipModel(
                            id = clipId,
                            name = (action.clipName ?: "New Clip").take(24),
                            colorHex = trk.colorHex,
                            startBeat = 0.0,
                            lengthBeats = len,
                            loopLengthBeats = loopLen,
                            looping = action.loopLengthBeats != null || settings.newClipLoopByDefault,
                            scaleEnabled = cur.scaleEnabled,
                            scaleRoot = cur.scaleRoot,
                            scaleType = cur.scaleType,
                            notes = newNotes
                        )
                        newSelTrack = trkIdx
                        newSelClip = clipId
                        ClipArrangementOps.resolveNonOverlapping(trk.clips, listOf(created))
                    }
                    cur = cur.copy(tracks = cur.tracks.map { if (it.index == trkIdx) it.copy(clips = updatedClips) else it })
                    modifiedTracks.add(trkIdx)
                    descriptions.add("${trk.name}: ${newNotes.size} notes")
                }

                is DawAiAction.AppendClipNotes -> {
                    val trkIdx = resolveTrackIndex(cur, action.trackIndex, selectedTrackIndex, requireMidi = true) ?: continue
                    val trk = cur.tracks[trkIdx]
                    val targetClip = trk.clips.firstOrNull { !it.isAudioClip && it.id == action.clipId }
                        ?: trk.clips.firstOrNull { !it.isAudioClip && it.id == selectedClipId }
                        ?: trk.clips.firstOrNull { !it.isAudioClip } ?: continue
                    val added = action.notes.map { spec ->
                        MidiNoteModel(
                            pitch = spec.pitch.coerceIn(24, 108),
                            startBeat = spec.startBeat.coerceAtLeast(0.0),
                            durationBeats = spec.durationBeats.coerceIn(0.0625, 64.0),
                            velocity = spec.velocity.coerceIn(0.12f, 1.0f),
                            lyric = spec.lyric
                        )
                    }
                    val merged = targetClip.notes + added
                    val maxEnd = merged.maxOfOrNull { it.startBeat + it.durationBeats } ?: targetClip.lengthBeats
                    val nextLen = maxOf(targetClip.lengthBeats, roundUpBar(maxEnd, targetClip.clipBeatsPerBar)).coerceAtMost(256.0)
                    val updatedClip = targetClip.copy(lengthBeats = nextLen, notes = merged)
                    cur = cur.copy(
                        tracks = cur.tracks.map { t ->
                            if (t.index == trkIdx) t.copy(clips = t.clips.map { if (it.id == targetClip.id) updatedClip else it }) else t
                        }
                    )
                    modifiedTracks.add(trkIdx)
                    newSelTrack = trkIdx
                    newSelClip = targetClip.id
                    descriptions.add("+${added.size} notes -> ${trk.name}")
                }

                is DawAiAction.AddMidiClip -> {
                    val trkIdx = resolveTrackIndex(cur, action.trackIndex, newSelTrack ?: selectedTrackIndex, requireMidi = true) ?: continue
                    val trk = cur.tracks[trkIdx]
                    val newNotes = action.notes.map { spec ->
                        MidiNoteModel(
                            pitch = spec.pitch.coerceIn(24, 108),
                            startBeat = spec.startBeat.coerceAtLeast(0.0),
                            durationBeats = spec.durationBeats.coerceIn(0.0625, 64.0),
                            velocity = spec.velocity.coerceIn(0.12f, 1.0f),
                            lyric = spec.lyric
                        )
                    }
                    val maxNoteEnd = newNotes.maxOfOrNull { it.startBeat + it.durationBeats } ?: 4.0
                    val len = maxOf(action.lengthBeats, roundUpBar(maxNoteEnd, cur.beatsPerBar)).coerceIn(1.0, 256.0)
                    val loopLen = (action.loopLengthBeats ?: len).coerceIn(1.0, len)
                    val clipId = "irides_clip_${trkIdx}_${System.nanoTime()}"
                    val created = MidiClipModel(
                        id = clipId,
                        name = action.clipName.take(24),
                        colorHex = trk.colorHex,
                        startBeat = action.startBeat.coerceAtLeast(0.0),
                        lengthBeats = len,
                        loopLengthBeats = loopLen,
                        looping = action.loopLengthBeats != null,
                        timeSigNumerator = cur.timeSigNumerator,
                        timeSigDenominator = cur.timeSigDenominator,
                        scaleEnabled = cur.scaleEnabled,
                        scaleRoot = cur.scaleRoot,
                        scaleType = cur.scaleType,
                        notes = newNotes
                    )
                    val resolved = ClipArrangementOps.resolveNonOverlapping(trk.clips, listOf(created))
                    cur = cur.copy(tracks = cur.tracks.map { if (it.index == trkIdx) it.copy(clips = resolved) else it })
                    modifiedTracks.add(trkIdx)
                    newSelTrack = trkIdx
                    newSelClip = clipId
                    descriptions.add("+ ${trk.name} '${created.name}' (${newNotes.size} notes)")
                }

                is DawAiAction.CreateMidiTrackWithClip -> {
                    if (maxTrackLimit != null && cur.tracks.size >= maxTrackLimit) continue
                    val newIdx = cur.tracks.size
                    val color = TrackColorResolver.resolveNewTrackColor(settings, cur.tracks.map { it.colorHex })
                    val instDevice = createInstrumentDeviceFromKey(
                        key = action.instrumentKey,
                        presetIndex = action.presetIndex,
                        installedVoicebanks = installedVoicebanks,
                        discoveredClapPlugins = discoveredClapPlugins,
                        discoveredAapPlugins = discoveredAapPlugins,
                        discoveredLanPlugins = discoveredLanPlugins,
                        preferredVocalVoicebankId = preferredVocalVoicebankId
                    ).let { dev -> applyParamsToDevice(dev, action.deviceParams) }
                    val newNotes = action.notes.map { spec ->
                        MidiNoteModel(
                            pitch = spec.pitch.coerceIn(24, 108),
                            startBeat = spec.startBeat.coerceAtLeast(0.0),
                            durationBeats = spec.durationBeats.coerceIn(0.0625, 64.0),
                            velocity = spec.velocity.coerceIn(0.12f, 1.0f),
                            lyric = spec.lyric
                        )
                    }
                    val maxEnd = newNotes.maxOfOrNull { it.startBeat + it.durationBeats } ?: action.lengthBeats
                    val clipLen = maxOf(action.lengthBeats, roundUpBar(maxEnd, cur.beatsPerBar)).coerceIn(1.0, 256.0)
                    val loopLen = (action.loopLengthBeats ?: clipLen).coerceIn(1.0, clipLen)
                    val clipId = "irides_trk_${newIdx}_${System.nanoTime()}"
                    val newClip = MidiClipModel(
                        id = clipId,
                        name = action.clipName.take(24),
                        colorHex = color,
                        startBeat = action.startBeat.coerceAtLeast(0.0),
                        lengthBeats = clipLen,
                        loopLengthBeats = loopLen,
                        looping = action.loopLengthBeats != null || settings.newClipLoopByDefault,
                        timeSigNumerator = cur.timeSigNumerator,
                        timeSigDenominator = cur.timeSigDenominator,
                        scaleEnabled = cur.scaleEnabled,
                        scaleRoot = cur.scaleRoot,
                        scaleType = cur.scaleType,
                        notes = newNotes
                    )
                    val isVocalInst = instDevice.backend == DeviceBackend.OPENUTAU_VOCAL
                    val newTrack = DemoProjectFactory.createNewWavetableTrack(
                        index = newIdx,
                        name = action.trackName.take(20),
                        colorHex = color,
                        presetIndex = action.presetIndex
                    ).copy(
                        trackType = if (isVocalInst) TrackType.VOCAL else TrackType.MIDI,
                        devices = listOf(instDevice),
                        clips = listOf(newClip)
                    )
                    cur = cur.copy(tracks = cur.tracks + newTrack)
                    fullReload = true
                    modifiedTracks.add(newIdx)
                    newSelTrack = newIdx
                    newSelClip = clipId
                    descriptions.add("+ ${newTrack.name} (${instDevice.displayName}, ${newNotes.size} notes)")
                }

                is DawAiAction.SetDeviceParameters -> {
                    val trkIdx = resolveTrackIndex(cur, action.trackIndex, selectedTrackIndex, requireMidi = false) ?: continue
                    val trk = cur.tracks[trkIdx]
                    val targetSlot = if (trk.devices.any { it.slotIndex == action.deviceSlot }) {
                        action.deviceSlot
                    } else {
                        trk.devices.firstOrNull()?.slotIndex ?: continue
                    }
                    var changedCount = 0
                    val updatedDevices = trk.devices.map { dev ->
                        if (dev.slotIndex != targetSlot) dev
                        else {
                            val nextDev = applyParamsToDevice(dev, action.parameters)
                            changedCount = dev.parameters.zip(nextDev.parameters).count { (a, b) -> a.value != b.value }
                            nextDev
                        }
                    }
                    cur = cur.copy(tracks = cur.tracks.map { if (it.index == trkIdx) it.copy(devices = updatedDevices) else it })
                    modifiedTracks.add(trkIdx)
                    descriptions.add("${trk.name} Slot $targetSlot: $changedCount params")
                }

                is DawAiAction.AddBuiltinFx -> {
                    val trkIdx = resolveTrackIndex(cur, action.trackIndex, selectedTrackIndex, requireMidi = false) ?: continue
                    val trk = cur.tracks[trkIdx]
                    val externalFxDevice = resolveExternalFxDevice(
                        key = action.fxKey,
                        slotIndex = 1,
                        discoveredClapPlugins = discoveredClapPlugins,
                        discoveredAapPlugins = discoveredAapPlugins,
                        discoveredLanPlugins = discoveredLanPlugins
                    )
                    if (externalFxDevice != null) {
                        val usedSlots = trk.devices.map { it.slotIndex }.toSet()
                        val startSlot = if (trk.isMidiTrack || trk.devices.any { it.isInstrument }) 1 else 0
                        val freeSlot = (startSlot..7).firstOrNull { it !in usedSlots } ?: continue
                        val placed = externalFxDevice.copy(slotIndex = freeSlot)
                        val updatedDevices = (trk.devices + placed).sortedBy { it.slotIndex }
                        cur = cur.copy(tracks = cur.tracks.map { if (it.index == trkIdx) it.copy(devices = updatedDevices) else it })
                        modifiedTracks.add(trkIdx)
                        fullReload = true
                        descriptions.add("+ FX ${placed.displayName} -> ${trk.name}")
                        continue
                    }
                    val fxPluginId = resolveFxPluginId(action.fxKey) ?: continue
                    val existingIdx = trk.devices.indexOfFirst { it.pluginId == fxPluginId }
                    val updatedDevices = if (existingIdx >= 0) {
                        trk.devices.mapIndexed { i, d ->
                            if (i == existingIdx) applyParamsToDevice(d, action.parameters) else d
                        }
                    } else {
                        val usedSlots = trk.devices.map { it.slotIndex }.toSet()
                        val startSlot = if (trk.isMidiTrack || trk.devices.any { it.isInstrument }) 1 else 0
                        val freeSlot = (startSlot..7).firstOrNull { it !in usedSlots } ?: continue
                        val newFx = DemoProjectFactory.createBuiltinFxDevice(freeSlot, fxPluginId)
                            .let { applyParamsToDevice(it, action.parameters) }
                        (trk.devices + newFx).sortedBy { it.slotIndex }
                    }
                    cur = cur.copy(tracks = cur.tracks.map { if (it.index == trkIdx) it.copy(devices = updatedDevices) else it })
                    modifiedTracks.add(trkIdx)
                    fullReload = true
                    descriptions.add("+ FX ${action.fxKey.uppercase()} -> ${trk.name}")
                }

                is DawAiAction.SetTrackMixer -> {
                    val trkIdx = resolveTrackIndex(cur, action.trackIndex, selectedTrackIndex, requireMidi = false) ?: continue
                    cur = cur.copy(
                        tracks = cur.tracks.map { t ->
                            if (t.index != trkIdx) t
                            else t.copy(
                                name = action.name ?: t.name,
                                volume = action.volume?.coerceIn(0f, 1.5f) ?: t.volume,
                                pan = action.pan?.coerceIn(-1f, 1f) ?: t.pan,
                                sendReverb = action.sendReverb?.coerceIn(0f, 1f) ?: t.sendReverb,
                                sendDelay = action.sendDelay?.coerceIn(0f, 1f) ?: t.sendDelay,
                                muted = action.muted ?: t.muted,
                                solo = action.solo ?: t.solo,
                                armed = action.armed ?: t.armed
                            )
                        }
                    )
                    modifiedTracks.add(trkIdx)
                    descriptions.add("Mixer -> ${cur.tracks[trkIdx].name}")
                }

                is DawAiAction.ModifyClipNotes -> {
                    val trkIdx = resolveTrackIndex(cur, action.trackIndex, selectedTrackIndex, requireMidi = true) ?: continue
                    val trk = cur.tracks[trkIdx]
                    val targetClip = trk.clips.firstOrNull { !it.isAudioClip && it.id == action.clipId }
                        ?: trk.clips.firstOrNull { !it.isAudioClip && it.id == selectedClipId }
                        ?: trk.clips.firstOrNull { !it.isAudioClip } ?: continue
                    val delIdxSet = action.deleteIndices.toSet()
                    val sorted = targetClip.notes.sortedWith(compareBy<MidiNoteModel>({ it.startBeat }, { it.pitch }))
                    val bpb = targetClip.clipBeatsPerBar.coerceAtLeast(1.0)
                    val lyricsList = action.setLyrics
                    val staged = sorted.mapIndexedNotNull { idx, note ->
                        if (idx in delIdxSet) return@mapIndexedNotNull null
                        val inPitch = (action.pitchMin == null || note.pitch >= action.pitchMin) &&
                            (action.pitchMax == null || note.pitch <= action.pitchMax)
                        val inBeat = (action.beatStart == null || note.startBeat >= action.beatStart) &&
                            (action.beatEnd == null || note.startBeat <= action.beatEnd)
                        val matched = inPitch && inBeat
                        if (!matched) return@mapIndexedNotNull (note to false)
                        if (action.deleteMatching) return@mapIndexedNotNull null
                        var p = note.pitch
                        action.transpose?.let { p = (p + it).coerceIn(24, 108) }
                        var v = note.velocity
                        action.velocitySet?.let { v = it.coerceIn(0.12f, 1.0f) }
                        action.velocityScale?.let { v = (v * it).coerceIn(0.12f, 1.0f) }
                        action.velocityOffset?.let { v = (v + it).coerceIn(0.12f, 1.0f) }
                        action.humanizeVelocity?.let { amt ->
                            val hv = amt.coerceIn(0f, 0.35f)
                            if (hv > 0f) {
                                val barPhase = note.startBeat % bpb
                                val isDownbeat = barPhase < 0.08 || (bpb - barPhase) < 0.08
                                val wave = sin((idx * 2.37) + (note.pitch * 0.41) + (note.startBeat * 1.73)).toFloat()
                                val accent = if (isDownbeat) hv * 0.35f else -hv * 0.12f
                                v = (v + wave * hv + accent).coerceIn(0.12f, 1.0f)
                            }
                        }
                        var s = note.startBeat
                        var d = note.durationBeats
                        action.timeScaleFactor?.let { factor ->
                            val f = factor.coerceIn(0.25, 4.0)
                            s = (s * f).coerceAtLeast(0.0)
                            d = (d * f).coerceIn(0.0625, 64.0)
                        }
                        action.quantizeBeats?.let { q ->
                            s = (round(s / q) * q).coerceAtLeast(0.0)
                        }
                        action.humanizeTimingBeats?.let { amt ->
                            val ht = amt.coerceIn(0.0, 0.08)
                            if (ht > 0.0) {
                                val jitter = sin((idx * 3.11) + (note.pitch * 0.53) + 0.7) * ht
                                s = (s + jitter).coerceAtLeast(0.0)
                            }
                        }
                        var lyr = note.lyric
                        if (lyricsList != null) {
                            val lyrIdx = idx - action.lyricsStartIndex.coerceAtLeast(0)
                            if (lyrIdx in lyricsList.indices) {
                                lyr = lyricsList[lyrIdx]
                            }
                        }
                        note.copy(pitch = p, velocity = v, startBeat = s, durationBeats = d, lyric = lyr) to true
                    }
                    var nextLen = targetClip.lengthBeats
                    var nextLoopLen = targetClip.loopLengthBeats
                    val scaleFactor = action.timeScaleFactor?.coerceIn(0.25, 4.0)
                    if (scaleFactor != null && scaleFactor > 1.0) {
                        val scaledLen = targetClip.lengthBeats * scaleFactor
                        val maxNoteEnd = staged.maxOfOrNull { it.first.startBeat + it.first.durationBeats } ?: scaledLen
                        nextLen = roundUpBar(maxOf(scaledLen, maxNoteEnd), bpb).coerceIn(1.0, 256.0)
                        nextLoopLen = if (targetClip.looping) {
                            val scaledLoop = targetClip.loopLengthBeats * scaleFactor
                            roundUpBar(maxOf(scaledLoop, maxNoteEnd), bpb).coerceIn(1.0, nextLen)
                        } else {
                            nextLen
                        }
                    }
                    var editedNotes = if (action.legato) {
                        val sortedStaged = staged.sortedWith(compareBy<Pair<MidiNoteModel, Boolean>>({ it.first.startBeat }, { it.first.pitch }))
                        sortedStaged.map { (note, matched) ->
                            if (!matched) note
                            else {
                                val nextOnset = sortedStaged.firstOrNull { it.first.startBeat > note.startBeat + 1e-4 }?.first?.startBeat
                                val targetEnd = nextOnset ?: nextLen
                                val newDur = (targetEnd - note.startBeat).coerceIn(0.0625, 64.0)
                                note.copy(durationBeats = newDur)
                            }
                        }
                    } else {
                        staged.map { it.first }
                    }
                    if (action.normalizeToScale) {
                        val root = if (targetClip.scaleEnabled) targetClip.scaleRoot else cur.scaleRoot
                        val st = if (targetClip.scaleEnabled) targetClip.scaleType else cur.scaleType
                        editedNotes = ClipArrangementOps.normalizeNotesToScale(editedNotes, root, st)
                    }
                    val updatedClip = targetClip.copy(
                        lengthBeats = nextLen,
                        loopLengthBeats = nextLoopLen,
                        notes = editedNotes
                    )
                    val nextClips = if (nextLen != targetClip.lengthBeats) {
                        ClipArrangementOps.resolveNonOverlapping(
                            trk.clips.filterNot { it.id == targetClip.id },
                            listOf(updatedClip)
                        )
                    } else {
                        trk.clips.map { if (it.id == targetClip.id) updatedClip else it }
                    }
                    cur = cur.copy(
                        tracks = cur.tracks.map { t ->
                            if (t.index == trkIdx) t.copy(clips = nextClips) else t
                        }
                    )
                    modifiedTracks.add(trkIdx)
                    newSelTrack = trkIdx
                    newSelClip = targetClip.id
                    descriptions.add("Modify notes -> ${targetClip.name} (${editedNotes.size})")
                }

                is DawAiAction.UpdateClipOptions -> {
                    val trkIdx = resolveTrackIndex(cur, action.trackIndex, selectedTrackIndex, requireMidi = false) ?: continue
                    val trk = cur.tracks[trkIdx]
                    val targetClip = trk.clips.firstOrNull { it.id == action.clipId }
                        ?: trk.clips.firstOrNull { it.id == selectedClipId }
                        ?: trk.clips.firstOrNull() ?: continue
                    val nextLen = action.lengthBeats?.coerceIn(1.0, 256.0) ?: targetClip.lengthBeats
                    val nextLoopLen = action.loopLengthBeats?.coerceIn(1.0, nextLen) ?: targetClip.loopLengthBeats.coerceAtMost(nextLen)
                    val updatedClip = targetClip.copy(
                        name = action.clipName ?: targetClip.name,
                        startBeat = action.startBeat?.coerceAtLeast(0.0) ?: targetClip.startBeat,
                        lengthBeats = nextLen,
                        loopLengthBeats = nextLoopLen,
                        looping = action.looping ?: targetClip.looping,
                        timeSigNumerator = action.timeSigNumerator ?: targetClip.timeSigNumerator,
                        timeSigDenominator = action.timeSigDenominator ?: targetClip.timeSigDenominator,
                        scaleEnabled = action.scaleEnabled ?: targetClip.scaleEnabled,
                        scaleRoot = action.scaleRoot ?: targetClip.scaleRoot,
                        scaleType = action.scaleType ?: targetClip.scaleType,
                        flexEnabled = action.flexEnabled ?: targetClip.flexEnabled,
                        flexPitchSemitones = action.flexPitchSemitones ?: targetClip.flexPitchSemitones,
                        flexOriginalBpm = action.flexOriginalBpm ?: targetClip.flexOriginalBpm,
                        clipGain = action.clipGain?.coerceIn(0.05f, 4.0f) ?: targetClip.clipGain,
                        muted = action.muted ?: targetClip.muted
                    )
                    val nextClips = if (action.startBeat != null || action.lengthBeats != null) {
                        ClipArrangementOps.resolveNonOverlapping(
                            trk.clips.filterNot { it.id == targetClip.id },
                            listOf(updatedClip)
                        )
                    } else {
                        trk.clips.map { if (it.id == targetClip.id) updatedClip else it }
                    }
                    cur = cur.copy(tracks = cur.tracks.map { t -> if (t.index == trkIdx) t.copy(clips = nextClips) else t })
                    if (updatedClip.isAudioClip) fullReload = true
                    modifiedTracks.add(trkIdx)
                    newSelTrack = trkIdx
                    newSelClip = updatedClip.id
                    descriptions.add("Clip opts -> ${updatedClip.name}")
                }

                is DawAiAction.DeleteClip -> {
                    val trkIdx = resolveTrackIndex(cur, action.trackIndex, selectedTrackIndex, requireMidi = false) ?: continue
                    val trk = cur.tracks[trkIdx]
                    val targetClip = trk.clips.firstOrNull { it.id == action.clipId }
                        ?: trk.clips.firstOrNull { it.id == selectedClipId }
                        ?: trk.clips.firstOrNull() ?: continue
                    cur = cur.copy(
                        tracks = cur.tracks.map { t ->
                            if (t.index == trkIdx) t.copy(clips = t.clips.filterNot { it.id == targetClip.id }) else t
                        }
                    )
                    if (targetClip.isAudioClip) fullReload = true
                    modifiedTracks.add(trkIdx)
                    descriptions.add("Delete clip ${targetClip.name}")
                }

                is DawAiAction.DuplicateClip -> {
                    val trkIdx = resolveTrackIndex(cur, action.trackIndex, selectedTrackIndex, requireMidi = false) ?: continue
                    val trk = cur.tracks[trkIdx]
                    val targetClip = trk.clips.firstOrNull { it.id == action.clipId }
                        ?: trk.clips.firstOrNull { it.id == selectedClipId }
                        ?: trk.clips.firstOrNull() ?: continue
                    val copies = action.count.coerceIn(1, 8)
                    val baseStart = action.targetStartBeat?.coerceAtLeast(0.0) ?: targetClip.endBeat
                    val clones = (0 until copies).map { i ->
                        val cloneId = "irides_dup_${trkIdx}_${System.nanoTime()}_$i"
                        val cloneNotes = targetClip.notes.map { it.copy(id = MidiNoteIdGenerator.next()) }
                        targetClip.copy(
                            id = cloneId,
                            startBeat = baseStart + i * targetClip.lengthBeats,
                            notes = cloneNotes
                        )
                    }
                    val nextClips = ClipArrangementOps.resolveNonOverlapping(trk.clips, clones)
                    cur = cur.copy(tracks = cur.tracks.map { t -> if (t.index == trkIdx) t.copy(clips = nextClips) else t })
                    if (targetClip.isAudioClip) fullReload = true
                    modifiedTracks.add(trkIdx)
                    newSelTrack = trkIdx
                    newSelClip = clones.last().id
                    descriptions.add("Duplicate ${targetClip.name} x$copies")
                }

                is DawAiAction.SplitClip -> {
                    val trkIdx = resolveTrackIndex(cur, action.trackIndex, selectedTrackIndex, requireMidi = false) ?: continue
                    val trk = cur.tracks[trkIdx]
                    val targetClip = trk.clips.firstOrNull { it.id == action.clipId }
                        ?: trk.clips.firstOrNull {
                            it.id == selectedClipId && action.splitBeat > it.startBeat + 0.0625 && action.splitBeat < it.endBeat - 0.0625
                        }
                        ?: trk.clips.firstOrNull {
                            action.splitBeat > it.startBeat + 0.0625 && action.splitBeat < it.endBeat - 0.0625
                        }
                        ?: trk.clips.firstOrNull { it.id == selectedClipId }
                        ?: trk.clips.firstOrNull() ?: continue
                    val splitPair = ClipArrangementOps.splitClipAtBeat(
                        clip = targetClip,
                        splitBeat = action.splitBeat,
                        bpm = cur.bpm
                    ) ?: continue
                    val (leftClip, rightClip) = splitPair
                    val nextClips = trk.clips.flatMap { c ->
                        if (c.id == targetClip.id) listOf(leftClip, rightClip) else listOf(c)
                    }.sortedBy { it.startBeat }
                    cur = cur.copy(tracks = cur.tracks.map { t -> if (t.index == trkIdx) t.copy(clips = nextClips) else t })
                    if (targetClip.isAudioClip) fullReload = true
                    modifiedTracks.add(trkIdx)
                    newSelTrack = trkIdx
                    newSelClip = rightClip.id
                    descriptions.add("Split ${targetClip.name} @${"%.1f".format(java.util.Locale.US, action.splitBeat)}")
                }

                is DawAiAction.SeekPlayhead -> {
                    val targetBeat = action.beat.coerceAtLeast(0.0)
                    newPlayheadBeat = targetBeat
                    descriptions.add("Seek -> beat ${"%.1f".format(java.util.Locale.US, targetBeat)}")
                }

                is DawAiAction.DeleteTrack -> {
                    if (cur.tracks.size <= 1) continue
                    val target = cur.tracks.getOrNull(action.trackIndex) ?: continue
                    val remaining = cur.tracks
                        .filterNot { it.trackUid == target.trackUid }
                        .mapIndexed { idx, t -> t.copy(index = idx) }
                    cur = cur.copy(tracks = remaining)
                    fullReload = true
                    newSelTrack = (action.trackIndex - 1).coerceIn(0, remaining.lastIndex)
                    newSelClip = remaining.getOrNull(newSelTrack!!)?.clips?.firstOrNull()?.id
                    descriptions.add("Delete track ${target.name}")
                }

                is DawAiAction.RemoveDevice -> {
                    val trkIdx = resolveTrackIndex(cur, action.trackIndex, selectedTrackIndex, requireMidi = false) ?: continue
                    val trk = cur.tracks[trkIdx]
                    val target = trk.devices.firstOrNull { it.slotIndex == action.deviceSlot && !it.isInstrument } ?: continue
                    cur = cur.copy(
                        tracks = cur.tracks.map { t ->
                            if (t.index == trkIdx) t.copy(devices = t.devices.filterNot { it.slotIndex == target.slotIndex }) else t
                        }
                    )
                    modifiedTracks.add(trkIdx)
                    fullReload = true
                    descriptions.add("Remove ${target.displayName}")
                }

                is DawAiAction.ToggleDeviceBypass -> {
                    val trkIdx = resolveTrackIndex(cur, action.trackIndex, selectedTrackIndex, requireMidi = false) ?: continue
                    cur = cur.copy(
                        tracks = cur.tracks.map { t ->
                            if (t.index != trkIdx) t else t.copy(
                                devices = t.devices.map { d ->
                                    if (d.slotIndex == action.deviceSlot) d.copy(bypassed = action.bypassed) else d
                                }
                            )
                        }
                    )
                    modifiedTracks.add(trkIdx)
                    descriptions.add("Slot ${action.deviceSlot} bypass=${action.bypassed}")
                }

                is DawAiAction.SetClipAutomation -> {
                    val trkIdx = resolveTrackIndex(cur, action.trackIndex, selectedTrackIndex, requireMidi = true) ?: continue
                    val trk = cur.tracks[trkIdx]
                    val targetClip = trk.clips.firstOrNull { !it.isAudioClip && it.id == action.clipId }
                        ?: trk.clips.firstOrNull { !it.isAudioClip && it.id == selectedClipId }
                        ?: trk.clips.firstOrNull { !it.isAudioClip } ?: continue
                    val rawPts = action.points.map {
                        EnvelopePoint(it.beat.coerceIn(0.0, targetClip.lengthBeats), it.value.coerceIn(0f, 1f))
                    }.sortedBy { it.beat }
                    val safePts = if (action.param == EnvelopeParamType.PITCH_BEND && trk.isVocalTrack) {
                        // Conservative guardrail for AI vocal pitch curves:
                        // clamp deviations to +/- 2.5 semitones (0.395..0.605) and ensure neutral 0.5 boundary anchors
                        // so linear interpolation never drags entire vocal phrases flat/out-of-tune!
                        val minV = 0.5f - (2.5f / 24f)
                        val maxV = 0.5f + (2.5f / 24f)
                        val clamped = rawPts.map { it.copy(value = it.value.coerceIn(minV, maxV)) }.toMutableList()
                        if (clamped.isNotEmpty()) {
                            if (clamped.first().beat > 0.05 && kotlin.math.abs(clamped.first().value - 0.5f) > 0.004f) {
                                clamped.add(0, EnvelopePoint((clamped.first().beat - 0.05).coerceAtLeast(0.0), 0.5f))
                                if (clamped.first().beat > 0.0) {
                                    clamped.add(0, EnvelopePoint(0.0, 0.5f))
                                }
                            }
                            if (kotlin.math.abs(clamped.last().value - 0.5f) > 0.004f) {
                                val tailB = (clamped.last().beat + 0.08).coerceAtMost(targetClip.lengthBeats)
                                if (tailB > clamped.last().beat + 1e-4) {
                                    clamped.add(EnvelopePoint(tailB, 0.5f))
                                }
                                if (targetClip.lengthBeats > tailB + 1e-4) {
                                    clamped.add(EnvelopePoint(targetClip.lengthBeats, 0.5f))
                                }
                            }
                        }
                        clamped.sortedBy { it.beat }
                    } else {
                        rawPts
                    }
                    val newEnv = ClipEnvelopeLane(
                        param = action.param,
                        points = safePts
                    )
                    val nextEnvs = targetClip.envelopes.filterNot { it.param == action.param } + newEnv
                    val updatedClip = targetClip.copy(envelopes = nextEnvs)
                    cur = cur.copy(
                        tracks = cur.tracks.map { t ->
                            if (t.index == trkIdx) t.copy(clips = t.clips.map { if (it.id == targetClip.id) updatedClip else it }) else t
                        }
                    )
                    modifiedTracks.add(trkIdx)
                    descriptions.add("Automation ${action.param.name} (${action.points.size} pts)")
                }

                is DawAiAction.ClearClipAutomation -> {
                    val trkIdx = resolveTrackIndex(cur, action.trackIndex, selectedTrackIndex, requireMidi = true) ?: continue
                    val trk = cur.tracks[trkIdx]
                    val targetClip = trk.clips.firstOrNull { !it.isAudioClip && it.id == action.clipId }
                        ?: trk.clips.firstOrNull { !it.isAudioClip && it.id == selectedClipId }
                        ?: trk.clips.firstOrNull { !it.isAudioClip } ?: continue
                    val nextEnvs = if (action.param == null) emptyList()
                    else targetClip.envelopes.filterNot { it.param == action.param }
                    val updatedClip = targetClip.copy(envelopes = nextEnvs)
                    cur = cur.copy(
                        tracks = cur.tracks.map { t ->
                            if (t.index == trkIdx) t.copy(clips = t.clips.map { if (it.id == targetClip.id) updatedClip else it }) else t
                        }
                    )
                    modifiedTracks.add(trkIdx)
                    descriptions.add("Clear automation ${action.param?.name ?: "ALL"}")
                }

                is DawAiAction.SetProjectMeta -> {
                    var nextP = cur
                    action.projectName?.let { nextP = nextP.copy(name = it) }
                    action.bpm?.let { nextP = nextP.copy(bpm = it.coerceIn(40.0, 240.0)) }
                    if (action.timeSigNumerator != null || action.timeSigDenominator != null) {
                        nextP = ClipArrangementOps.applyGlobalTimeSignature(
                            nextP,
                            action.timeSigNumerator ?: nextP.timeSigNumerator,
                            action.timeSigDenominator ?: nextP.timeSigDenominator
                        )
                    }
                    if (action.scaleEnabled != null || action.scaleRoot != null || action.scaleType != null) {
                        nextP = ClipArrangementOps.applyGlobalScale(
                            nextP,
                            action.scaleEnabled ?: nextP.scaleEnabled,
                            action.scaleRoot ?: nextP.scaleRoot,
                            action.scaleType ?: nextP.scaleType
                        )
                    }
                    action.loopEnabled?.let { nextP = nextP.copy(loopEnabled = it) }
                    if (action.loopStartBeat != null || action.loopEndBeat != null) {
                        val ls = (action.loopStartBeat ?: nextP.loopStartBeat).coerceAtLeast(0.0)
                        val le = (action.loopEndBeat ?: nextP.loopEndBeat).coerceAtLeast(ls + 1.0)
                        nextP = nextP.copy(loopStartBeat = ls, loopEndBeat = le)
                    }
                    action.masterVolume?.let { nextP = nextP.copy(masterVolume = it.coerceIn(0f, 1.5f)) }
                    action.metronomeEnabled?.let { nextP = nextP.copy(metronomeEnabled = it) }
                    action.playheadBeat?.let { newPlayheadBeat = it.coerceAtLeast(0.0) }
                    cur = nextP
                    fullReload = true
                    descriptions.add("Project Meta")
                }

                is DawAiAction.CreateBus -> {
                    val kind = action.kind
                    val count = cur.mixBuses.count { it.kind == kind }
                    val name = action.name?.take(20)?.ifBlank { null }
                        ?: (if (kind == MixBusKind.GROUP) "Group ${count + 1}" else "Return ${count + 1}")
                    val bus = MixBus("bus_${System.nanoTime()}", name, kind)
                    cur = cur.copy(mixBuses = cur.mixBuses + bus)
                    descriptions.add("+ Bus ${bus.name}")
                }

                is DawAiAction.UpdateBus -> {
                    val bus = findBus(cur, action.busId, action.busName) ?: continue
                    var route = bus.route
                    if (action.trim != null) route = route.copy(trim = action.trim.coerceIn(0f, 4f))
                    if (action.outputToMaster) route = route.copy(output = null)
                    else if (action.outputBusId != null) {
                        val target = resolveBusRef(cur, action.outputBusId, action.outputBusId) ?: continue
                        if (target == bus.id) {
                            descriptions.add("skip ${bus.name}: routing would create a cycle")
                            continue
                        }
                        route = route.copy(output = target)
                    }
                    val next = bus.copy(
                        name = action.newName ?: bus.name,
                        volume = action.volume?.coerceIn(0f, 1.5f) ?: bus.volume,
                        pan = action.pan?.coerceIn(-1f, 1f) ?: bus.pan,
                        muted = action.muted ?: bus.muted,
                        solo = action.solo ?: bus.solo,
                        route = route
                    )
                    val candidate = cur.copy(mixBuses = cur.mixBuses.map { if (it.id == bus.id) next else it })
                    if (MixerRouting.orderedBuses(candidate.mixBuses, candidate.tracks.map { it.mixRoute }) == null) {
                        descriptions.add("skip ${bus.name}: routing would create a cycle")
                        continue
                    }
                    cur = candidate
                    descriptions.add("Bus ${next.name}")
                }

                is DawAiAction.DeleteBus -> {
                    val bus = findBus(cur, action.busId, action.busName) ?: continue
                    cur = cur.copy(
                        mixBuses = cur.mixBuses.filterNot { it.id == bus.id }.map { it.copy(route = MixerRouting.withoutTarget(it.route, bus.id)) },
                        tracks = cur.tracks.map { it.copy(mixRoute = MixerRouting.withoutTarget(it.mixRoute, bus.id)) }
                    )
                    descriptions.add("- Bus ${bus.name}")
                }

                is DawAiAction.SetTrackRouting -> {
                    val trkIdx = resolveTrackIndex(cur, action.trackIndex, selectedTrackIndex, requireMidi = false) ?: continue
                    val trk = cur.tracks[trkIdx]
                    var route = trk.mixRoute
                    if (action.outputToMaster) route = route.copy(output = null)
                    else if (action.outputBusId != null) {
                        val target = resolveBusRef(cur, action.outputBusId, action.outputBusId) ?: continue
                        route = route.copy(output = target)
                    }
                    if (action.trim != null) route = route.copy(trim = action.trim.coerceIn(0f, 4f))
                    val sendRef = action.sendBusId ?: action.sendLevel?.let { action.sendBusId }
                    if (action.sendBusId != null) {
                        val sendBus = resolveBusRef(cur, action.sendBusId, action.sendBusId) ?: continue
                        val existing = route.sends.firstOrNull { it.busId == sendBus }
                        route = when {
                            action.removeSend -> route.copy(sends = route.sends.filterNot { it.busId == sendBus })
                            existing != null -> route.copy(sends = route.sends.map { s ->
                                if (s.busId != sendBus) s else s.copy(
                                    level = action.sendLevel?.coerceIn(0f, 1f) ?: s.level,
                                    pan = action.sendPan?.coerceIn(-1f, 1f) ?: s.pan,
                                    preFader = action.sendPreFader ?: s.preFader
                                )
                            })
                            else -> route.copy(sends = route.sends + MixSend(
                                sendBus,
                                action.sendLevel?.coerceIn(0f, 1f) ?: 0.5f,
                                action.sendPreFader ?: false,
                                action.sendPan?.coerceIn(-1f, 1f) ?: 0f
                            ))
                        }
                    }
                    val candidate = cur.copy(tracks = cur.tracks.map { if (it.index == trkIdx) it.copy(mixRoute = route) else it })
                    if (MixerRouting.orderedBuses(candidate.mixBuses, candidate.tracks.map { it.mixRoute }) == null) {
                        descriptions.add("skip ${trk.name}: routing would create a cycle")
                        continue
                    }
                    cur = candidate
                    modifiedTracks.add(trkIdx)
                    descriptions.add("Route ${trk.name}")
                }

                is DawAiAction.SetSidechain -> {
                    val targetBus = findBus(cur, action.targetBusId, action.targetBusName) ?: continue
                    if (action.sourceBusId != null) {
                        val source = cur.mixBuses.firstOrNull { it.id == action.sourceBusId }
                            ?: cur.mixBuses.firstOrNull { it.name.equals(action.sourceBusId, true) } ?: continue
                        val dets = if (action.remove) {
                            source.route.detectors.filterNot { it.busId == targetBus.id && it.slot == action.slot }
                        } else {
                            val existing = source.route.detectors.firstOrNull { it.busId == targetBus.id && it.slot == action.slot }
                            if (existing != null) source.route.detectors.map {
                                if (it.busId == targetBus.id && it.slot == action.slot) it.copy(
                                    gain = action.gain?.coerceIn(0f, 4f) ?: it.gain,
                                    preFader = action.preFader ?: it.preFader
                                ) else it
                            } else source.route.detectors + DetectorSend(targetBus.id, action.slot, action.gain?.coerceIn(0f, 4f) ?: 1f, action.preFader ?: true)
                        }
                        val candidate = cur.copy(mixBuses = cur.mixBuses.map { if (it.id == source.id) it.copy(route = it.route.copy(detectors = dets)) else it })
                        if (MixerRouting.orderedBuses(candidate.mixBuses, candidate.tracks.map { it.mixRoute }) == null) {
                            descriptions.add("skip sidechain: invalid routing")
                            continue
                        }
                        cur = candidate
                        descriptions.add("Sidechain ${source.name} -> ${targetBus.name}")
                    } else {
                        val trkIdx = resolveTrackIndex(cur, action.sourceTrackIndex, selectedTrackIndex, requireMidi = false) ?: continue
                        val trk = cur.tracks[trkIdx]
                        val dets = if (action.remove) {
                            trk.mixRoute.detectors.filterNot { it.busId == targetBus.id && it.slot == action.slot }
                        } else {
                            val existing = trk.mixRoute.detectors.firstOrNull { it.busId == targetBus.id && it.slot == action.slot }
                            if (existing != null) trk.mixRoute.detectors.map {
                                if (it.busId == targetBus.id && it.slot == action.slot) it.copy(
                                    gain = action.gain?.coerceIn(0f, 4f) ?: it.gain,
                                    preFader = action.preFader ?: it.preFader
                                ) else it
                            } else trk.mixRoute.detectors + DetectorSend(targetBus.id, action.slot, action.gain?.coerceIn(0f, 4f) ?: 1f, action.preFader ?: true)
                        }
                        val candidate = cur.copy(tracks = cur.tracks.map { if (it.index == trkIdx) it.copy(mixRoute = it.mixRoute.copy(detectors = dets)) else it })
                        if (MixerRouting.orderedBuses(candidate.mixBuses, candidate.tracks.map { it.mixRoute }) == null) {
                            descriptions.add("skip sidechain: invalid routing")
                            continue
                        }
                        cur = candidate
                        modifiedTracks.add(trkIdx)
                        descriptions.add("Sidechain ${trk.name} -> ${targetBus.name}")
                    }
                }

                is DawAiAction.AddBusFx -> {
                    val bus = findBus(cur, action.busId, action.busName) ?: continue
                    val fxPluginId = resolveFxPluginId(action.fxKey) ?: continue
                    val existingIdx = bus.devices.indexOfFirst { it.pluginId == fxPluginId }
                    val updated = if (existingIdx >= 0) {
                        bus.devices.mapIndexed { i, d -> if (i == existingIdx) applyParamsToDevice(d, action.parameters) else d }
                    } else {
                        val used = bus.devices.map { it.slotIndex }.toSet()
                        val free = (0..7).firstOrNull { it !in used } ?: continue
                        val newFx = DemoProjectFactory.createBuiltinFxDevice(free, fxPluginId)
                            .let { applyParamsToDevice(it, action.parameters) }
                        (bus.devices + newFx).sortedBy { it.slotIndex }
                    }
                    cur = cur.copy(mixBuses = cur.mixBuses.map { if (it.id == bus.id) it.copy(devices = updated) else it })
                    descriptions.add("+ FX ${action.fxKey.uppercase()} -> ${bus.name}")
                }

                is DawAiAction.SetBusDeviceParameters -> {
                    val bus = findBus(cur, action.busId, action.busName) ?: continue
                    val updated = bus.devices.map { d ->
                        if (d.slotIndex == action.deviceSlot) applyParamsToDevice(d, action.parameters) else d
                    }
                    cur = cur.copy(mixBuses = cur.mixBuses.map { if (it.id == bus.id) it.copy(devices = updated) else it })
                    descriptions.add("Params ${bus.name} s${action.deviceSlot}")
                }

                is DawAiAction.ToggleBusDeviceBypass -> {
                    val bus = findBus(cur, action.busId, action.busName) ?: continue
                    val updated = bus.devices.map { d ->
                        if (d.slotIndex == action.deviceSlot) d.copy(bypassed = action.bypassed) else d
                    }
                    cur = cur.copy(mixBuses = cur.mixBuses.map { if (it.id == bus.id) it.copy(devices = updated) else it })
                    descriptions.add("Bypass ${bus.name} s${action.deviceSlot}=${action.bypassed}")
                }

                is DawAiAction.RemoveBusDevice -> {
                    val bus = findBus(cur, action.busId, action.busName) ?: continue
                    val updated = bus.devices.filterNot { it.slotIndex == action.deviceSlot }
                    cur = cur.copy(mixBuses = cur.mixBuses.map { if (it.id == bus.id) it.copy(devices = updated) else it })
                    descriptions.add("- Device ${bus.name} s${action.deviceSlot}")
                }

                is DawAiAction.CreateTrack -> {
                    if (maxTrackLimit != null && cur.tracks.size >= maxTrackLimit) continue
                    val newIdx = cur.tracks.size
                    val color = TrackColorResolver.resolveNewTrackColor(settings, cur.tracks.map { it.colorHex })
                    val name = action.name
                        ?: when (action.trackType) {
                            TrackType.AUDIO -> "Audio ${newIdx + 1}"
                            TrackType.VOCAL -> "Vocal ${newIdx + 1}"
                            else -> "Track ${newIdx + 1}"
                        }
                    val instKey = action.instrumentKey ?: when (action.trackType) {
                        TrackType.VOCAL -> "vocal"
                        TrackType.AUDIO -> null
                        else -> "wavetable"
                    }
                    val inst = instKey?.let { key ->
                        createInstrumentDeviceFromKey(
                            key = key,
                            presetIndex = action.presetIndex,
                            installedVoicebanks = installedVoicebanks,
                            discoveredClapPlugins = discoveredClapPlugins,
                            discoveredAapPlugins = discoveredAapPlugins,
                            discoveredLanPlugins = discoveredLanPlugins,
                            preferredVocalVoicebankId = preferredVocalVoicebankId
                        )
                    }
                    val base = when (action.trackType) {
                        TrackType.AUDIO -> DemoProjectFactory.createNewAudioTrack(newIdx, name, color)
                        TrackType.VOCAL -> DemoProjectFactory.createNewVocalTrack(newIdx, name, color, OpenUtauBuiltinVoicebanks.bundled.first())
                        else -> DemoProjectFactory.createNewWavetableTrack(newIdx, name, color)
                    }
                    val track = base.copy(
                        trackType = if (inst?.backend == DeviceBackend.OPENUTAU_VOCAL) TrackType.VOCAL else action.trackType,
                        devices = if (inst != null) listOf(inst) else base.devices
                    )
                    cur = cur.copy(tracks = cur.tracks + track)
                    fullReload = true
                    newSelTrack = newIdx
                    descriptions.add("+ Track ${track.name}")
                }

                is DawAiAction.SetSoundFont -> {
                    val trkIdx = resolveTrackIndex(cur, action.trackIndex, selectedTrackIndex, requireMidi = true) ?: continue
                    val trk = cur.tracks[trkIdx]
                    val bankInfo = action.fontName?.let { n ->
                        importedSoundFonts.firstOrNull { it.name.equals(n, true) || it.path.equals(n, true) }
                    }
                    val dev = if (bankInfo != null) {
                        val presetName = bankInfo.presets.firstOrNull { it.bank == action.bank && it.program == action.program }?.name
                            ?: "GM ${action.program}"
                        DemoProjectFactory.createSoundFontDevice(
                            slotIndex = 0,
                            bank = action.bank,
                            program = action.program,
                            displayName = "${bankInfo.name} · $presetName",
                            sourcePath = bankInfo.path
                        )
                    } else {
                        val spec = SoundFontCatalog.findByBankProgram(action.bank, action.program)
                        DemoProjectFactory.createSoundFontDevice(
                            slotIndex = 0,
                            bank = action.bank,
                            program = action.program,
                            displayName = spec.enName
                        )
                    }
                    val updated = cur.copy(tracks = cur.tracks.map { t ->
                        if (t.index != trkIdx) t else {
                            val fx = t.devices.filterNot { it.isInstrument || it.slotIndex == 0 }
                            t.copy(devices = (listOf(dev) + fx).sortedBy { it.slotIndex })
                        }
                    })
                    cur = updated
                    modifiedTracks.add(trkIdx)
                    fullReload = true
                    descriptions.add("SoundFont ${trk.name} = ${dev.displayName}")
                }

                is DawAiAction.SetMixAutomation -> {
                    val bus = if (action.busId != null || action.busName != null) findBus(cur, action.busId, action.busName) else null
                    val trkIdx = if (bus == null) resolveTrackIndex(cur, action.trackIndex, selectedTrackIndex, requireMidi = false) else null
                    if (bus == null && trkIdx == null) continue
                    val route = if (bus != null) bus.route else cur.tracks[trkIdx!!].mixRoute
                    val sendId = if (action.parameter == MixParameter.SEND) {
                        val ref = action.sendBusId ?: continue
                        route.sends.firstOrNull { it.busId == ref }?.busId
                            ?: route.sends.firstOrNull { s -> cur.mixBuses.firstOrNull { it.id == s.busId }?.name.equals(ref, true) }?.busId
                            ?: continue
                    } else null
                    val lane = MixLane(action.parameter, sendId, action.points.sortedBy { it.beat }, action.enabled)
                    if (!lane.valid(route.sends.map { it.busId }.toSet())) {
                        descriptions.add("skip automation: invalid points")
                        continue
                    }
                    val nextRoute = route.copy(
                        lanes = route.lanes.filterNot { it.parameter == action.parameter && it.sendBusId == sendId } + lane
                    )
                    val candidate = if (bus != null) {
                        cur.copy(mixBuses = cur.mixBuses.map { if (it.id == bus.id) it.copy(route = nextRoute) else it })
                    } else {
                        cur.copy(tracks = cur.tracks.map { if (it.index == trkIdx) it.copy(mixRoute = nextRoute) else it })
                    }
                    if (MixerRouting.orderedBuses(candidate.mixBuses, candidate.tracks.map { it.mixRoute }) == null) {
                        descriptions.add("skip automation: invalid routing")
                        continue
                    }
                    cur = candidate
                    if (trkIdx != null) modifiedTracks.add(trkIdx)
                    descriptions.add("Automation ${action.parameter.name} -> ${bus?.name ?: cur.tracks[trkIdx!!].name}")
                }

                is DawAiAction.ClearMixAutomation -> {
                    val bus = if (action.busId != null || action.busName != null) findBus(cur, action.busId, action.busName) else null
                    val trkIdx = if (bus == null) resolveTrackIndex(cur, action.trackIndex, selectedTrackIndex, requireMidi = false) else null
                    if (bus == null && trkIdx == null) continue
                    val route = if (bus != null) bus.route else cur.tracks[trkIdx!!].mixRoute
                    val sendId = if (action.parameter == MixParameter.SEND && action.sendBusId != null) {
                        route.sends.firstOrNull { it.busId == action.sendBusId }?.busId
                            ?: route.sends.firstOrNull { s -> cur.mixBuses.firstOrNull { it.id == s.busId }?.name.equals(action.sendBusId, true) }?.busId
                    } else null
                    val nextRoute = route.copy(
                        lanes = route.lanes.filterNot { l ->
                            (action.parameter == null || l.parameter == action.parameter) &&
                                (action.sendBusId == null || l.sendBusId == sendId)
                        }
                    )
                    if (nextRoute == route) continue
                    cur = if (bus != null) {
                        cur.copy(mixBuses = cur.mixBuses.map { if (it.id == bus.id) it.copy(route = nextRoute) else it })
                    } else {
                        cur.copy(tracks = cur.tracks.map { if (it.index == trkIdx) it.copy(mixRoute = nextRoute) else it })
                    }
                    if (trkIdx != null) modifiedTracks.add(trkIdx)
                    descriptions.add("Automation cleared -> ${bus?.name ?: cur.tracks[trkIdx!!].name}")
                }

                is DawAiAction.SetDeviceAutomation -> {
                    val trkIdx = resolveTrackIndex(cur, action.trackIndex, selectedTrackIndex, requireMidi = false) ?: continue
                    val trk = cur.tracks[trkIdx]
                    val dev = trk.devices.firstOrNull { it.slotIndex == action.slotIndex } ?: continue
                    val pm = dev.parameters.firstOrNull { it.id == action.paramId } ?: continue
                    val key = "${dev.pluginId}|${dev.packageName}|${dev.sourcePath}"
                    val clean = action.points.sortedBy { it.beat }.distinctBy { it.beat }
                    val others = trk.mixRoute.deviceLanes.filterNot {
                        it.slotIndex == action.slotIndex && it.paramId == action.paramId && it.deviceKey == key
                    }
                    val newLanes = if (clean.isEmpty()) others else others + DeviceParamLane(
                        action.slotIndex, action.paramId, clean, action.enabled, key, pm.name, dev.displayName
                    )
                    val candidate = cur.copy(tracks = cur.tracks.map { t ->
                        if (t.index == trkIdx) t.copy(mixRoute = t.mixRoute.copy(deviceLanes = newLanes)) else t
                    })
                    if (MixerRouting.orderedBuses(candidate.mixBuses, candidate.tracks.map { it.mixRoute }) == null) {
                        descriptions.add("skip device automation: invalid points")
                        continue
                    }
                    cur = candidate
                    modifiedTracks.add(trkIdx)
                    descriptions.add("Device automation ${dev.displayName} · ${pm.name}: ${clean.size} pts")
                }

                is DawAiAction.GenerateChords -> {
                    val notes = ChordGrooveGenerator.generateChords(
                        chords = action.chords,
                        beatsPerChord = action.beatsPerChord,
                        texture = action.texture,
                        octave = action.octave,
                        velocity = action.velocity,
                        voiceLeading = action.voiceLeading,
                        addRootBass = action.addRootBass
                    )
                    val totalBeats = (action.chords.size * action.beatsPerChord).coerceIn(1.0, 256.0)
                    val pair = applyGeneratedNotesToProject(
                        cur = cur,
                        settings = settings,
                        requestedTrackIndex = action.trackIndex,
                        selectedTrackIndex = newSelTrack ?: selectedTrackIndex,
                        clipName = action.clipName,
                        startBeat = action.startBeat,
                        lengthBeats = totalBeats,
                        notes = notes,
                        createNewTrack = action.createNewTrack,
                        trackName = action.trackName ?: "Chords",
                        instrumentKey = action.instrumentKey,
                        installedVoicebanks = installedVoicebanks,
                        discoveredClapPlugins = discoveredClapPlugins,
                        discoveredAapPlugins = discoveredAapPlugins,
                        discoveredLanPlugins = discoveredLanPlugins,
                        preferredVocalVoicebankId = preferredVocalVoicebankId,
                        maxTrackLimit = maxTrackLimit
                    )
                    if (pair != null) {
                        cur = pair.first
                        if (pair.second.second) fullReload = true
                        modifiedTracks.add(pair.second.first)
                        newSelTrack = pair.second.first
                        newSelClip = pair.third
                        descriptions.add("Chords ${action.chords.joinToString("-")} (${notes.size}n)")
                    }
                }

                is DawAiAction.GenerateBassline -> {
                    val notes = ChordGrooveGenerator.generateBassline(
                        chords = action.chords,
                        beatsPerChord = action.beatsPerChord,
                        style = action.style,
                        octave = action.octave,
                        velocity = action.velocity
                    )
                    val totalBeats = (action.chords.size * action.beatsPerChord).coerceIn(1.0, 256.0)
                    val pair = applyGeneratedNotesToProject(
                        cur = cur,
                        settings = settings,
                        requestedTrackIndex = action.trackIndex,
                        selectedTrackIndex = newSelTrack ?: selectedTrackIndex,
                        clipName = action.clipName,
                        startBeat = action.startBeat,
                        lengthBeats = totalBeats,
                        notes = notes,
                        createNewTrack = action.createNewTrack,
                        trackName = action.trackName ?: "Bass",
                        instrumentKey = action.instrumentKey,
                        installedVoicebanks = installedVoicebanks,
                        discoveredClapPlugins = discoveredClapPlugins,
                        discoveredAapPlugins = discoveredAapPlugins,
                        discoveredLanPlugins = discoveredLanPlugins,
                        preferredVocalVoicebankId = preferredVocalVoicebankId,
                        maxTrackLimit = maxTrackLimit
                    )
                    if (pair != null) {
                        cur = pair.first
                        if (pair.second.second) fullReload = true
                        modifiedTracks.add(pair.second.first)
                        newSelTrack = pair.second.first
                        newSelClip = pair.third
                        descriptions.add("Bass ${action.style.name} (${notes.size}n)")
                    }
                }

                is DawAiAction.GenerateDrumPattern -> {
                    val notes = ChordGrooveGenerator.generateDrumPattern(
                        style = action.style,
                        bars = action.bars,
                        beatsPerBar = cur.beatsPerBar,
                        addFillOnLastBar = action.addFillOnLastBar,
                        velocity = action.velocity
                    )
                    val totalBeats = (action.bars * cur.beatsPerBar).coerceIn(1.0, 256.0)
                    val pair = applyGeneratedNotesToProject(
                        cur = cur,
                        settings = settings,
                        requestedTrackIndex = action.trackIndex,
                        selectedTrackIndex = newSelTrack ?: selectedTrackIndex,
                        clipName = action.clipName,
                        startBeat = action.startBeat,
                        lengthBeats = totalBeats,
                        notes = notes,
                        createNewTrack = action.createNewTrack,
                        trackName = action.trackName ?: "Drums",
                        instrumentKey = action.instrumentKey,
                        installedVoicebanks = installedVoicebanks,
                        discoveredClapPlugins = discoveredClapPlugins,
                        discoveredAapPlugins = discoveredAapPlugins,
                        discoveredLanPlugins = discoveredLanPlugins,
                        preferredVocalVoicebankId = preferredVocalVoicebankId,
                        maxTrackLimit = maxTrackLimit
                    )
                    if (pair != null) {
                        cur = pair.first
                        if (pair.second.second) fullReload = true
                        modifiedTracks.add(pair.second.first)
                        newSelTrack = pair.second.first
                        newSelClip = pair.third
                        descriptions.add("Drums ${action.style.name} (${action.bars} bars)")
                    }
                }
            }
        }

        // Optional Auto Project Naming when enabled in settings and plan suggests a clean title
        if (settings.aiConfig.autoNameProject && !plan.suggestedProjectName.isNullOrBlank()) {
            val cleanTitle = plan.suggestedProjectName.trim().take(40)
            if (cleanTitle.isNotEmpty() && cur.name == project.name) {
                cur = cur.copy(name = cleanTitle)
                descriptions.add("Rename -> $cleanTitle")
            }
        }

        return DawAiApplyResult(
            updatedProject = cur,
            appliedDescriptions = descriptions,
            newSelectedTrackIndex = newSelTrack,
            newSelectedClipId = newSelClip,
            requiresFullReload = fullReload,
            modifiedTrackIndices = modifiedTracks,
            newPlayheadBeat = newPlayheadBeat
        )
    }

    private fun applyGeneratedNotesToProject(
        cur: DawProjectModel,
        settings: DawSettingsModel,
        requestedTrackIndex: Int,
        selectedTrackIndex: Int,
        clipName: String,
        startBeat: Double,
        lengthBeats: Double,
        notes: List<MidiNoteModel>,
        createNewTrack: Boolean,
        trackName: String,
        instrumentKey: String,
        installedVoicebanks: List<OpenUtauVoicebank> = emptyList(),
        discoveredClapPlugins: List<DiscoveredClapPlugin> = emptyList(),
        discoveredAapPlugins: List<DiscoveredAapPlugin> = emptyList(),
        discoveredLanPlugins: List<DiscoveredLanPlugin> = emptyList(),
        preferredVocalVoicebankId: String? = null,
        maxTrackLimit: Int? = null
    ): Triple<DawProjectModel, Pair<Int, Boolean>, String>? {
        if (notes.isEmpty()) return null
        val len = roundUpBar(lengthBeats, cur.beatsPerBar).coerceIn(1.0, 256.0)
        if (createNewTrack && (maxTrackLimit == null || cur.tracks.size < maxTrackLimit)) {
            val newIdx = cur.tracks.size
            val color = TrackColorResolver.resolveNewTrackColor(settings, cur.tracks.map { it.colorHex })
            val instDevice = createInstrumentDeviceFromKey(
                key = instrumentKey,
                presetIndex = 0,
                installedVoicebanks = installedVoicebanks,
                discoveredClapPlugins = discoveredClapPlugins,
                discoveredAapPlugins = discoveredAapPlugins,
                discoveredLanPlugins = discoveredLanPlugins,
                preferredVocalVoicebankId = preferredVocalVoicebankId
            )
            val clipId = "irides_gen_${newIdx}_${System.nanoTime()}"
            val clip = MidiClipModel(
                id = clipId,
                name = clipName.take(24),
                colorHex = color,
                startBeat = startBeat.coerceAtLeast(0.0),
                lengthBeats = len,
                loopLengthBeats = len,
                looping = settings.newClipLoopByDefault,
                timeSigNumerator = cur.timeSigNumerator,
                timeSigDenominator = cur.timeSigDenominator,
                scaleEnabled = cur.scaleEnabled,
                scaleRoot = cur.scaleRoot,
                scaleType = cur.scaleType,
                notes = notes
            )
            val newTrack = DemoProjectFactory.createNewWavetableTrack(newIdx, trackName.take(20), color).copy(
                trackType = if (instDevice.backend == DeviceBackend.OPENUTAU_VOCAL) TrackType.VOCAL else TrackType.MIDI,
                devices = listOf(instDevice),
                clips = listOf(clip)
            )
            return Triple(cur.copy(tracks = cur.tracks + newTrack), newIdx to true, clipId)
        }
        val trkIdx = resolveTrackIndex(cur, requestedTrackIndex, selectedTrackIndex, requireMidi = true) ?: return null
        val trk = cur.tracks[trkIdx]
        val clipId = "irides_gen_${trkIdx}_${System.nanoTime()}"
        val clip = MidiClipModel(
            id = clipId,
            name = clipName.take(24),
            colorHex = trk.colorHex,
            startBeat = startBeat.coerceAtLeast(0.0),
            lengthBeats = len,
            loopLengthBeats = len,
            looping = settings.newClipLoopByDefault,
            timeSigNumerator = cur.timeSigNumerator,
            timeSigDenominator = cur.timeSigDenominator,
            scaleEnabled = cur.scaleEnabled,
            scaleRoot = cur.scaleRoot,
            scaleType = cur.scaleType,
            notes = notes
        )
        val resolved = ClipArrangementOps.resolveNonOverlapping(trk.clips, listOf(clip))
        val updated = cur.copy(tracks = cur.tracks.map { if (it.index == trkIdx) it.copy(clips = resolved) else it })
        return Triple(updated, trkIdx to false, clipId)
    }

    private fun resolveTrackIndex(
        project: DawProjectModel,
        requested: Int,
        fallbackSelected: Int,
        requireMidi: Boolean
    ): Int? {
        val candidate = project.tracks.getOrNull(requested)
        if (candidate != null && (!requireMidi || candidate.acceptsNoteClips)) return candidate.index
        val sel = project.tracks.getOrNull(fallbackSelected)
        if (sel != null && (!requireMidi || sel.acceptsNoteClips)) return sel.index
        return project.tracks.firstOrNull { !requireMidi || it.acceptsNoteClips }?.index
    }

    private fun createInstrumentDeviceFromKey(
        key: String,
        presetIndex: Int,
        installedVoicebanks: List<OpenUtauVoicebank> = emptyList(),
        discoveredClapPlugins: List<DiscoveredClapPlugin> = emptyList(),
        discoveredAapPlugins: List<DiscoveredAapPlugin> = emptyList(),
        discoveredLanPlugins: List<DiscoveredLanPlugin> = emptyList(),
        preferredVocalVoicebankId: String? = null
    ): DeviceModel {
        val raw = key.trim()
        val k = raw.lowercase()
        val allVoicebanks = if (installedVoicebanks.isNotEmpty()) installedVoicebanks else OpenUtauBuiltinVoicebanks.bundled
        val preferredVb = preferredVocalVoicebankId?.let { pid -> allVoicebanks.firstOrNull { it.id == pid } }
            ?: allVoicebanks.firstOrNull { !it.isBundled && it.backend == VocalBackendKind.OPENUTAU_DIFFSINGER }
            ?: allVoicebanks.firstOrNull { !it.isBundled }

        if (k.startsWith("vocal:") || k.startsWith("openutau:")) {
            val needle = raw.substringAfter(":").trim().lowercase()
            val matched = allVoicebanks.firstOrNull {
                it.id.lowercase() == needle || it.name.lowercase() == needle
            } ?: allVoicebanks.firstOrNull {
                it.id.lowercase().contains(needle) || it.name.lowercase().contains(needle)
            } ?: preferredVb ?: OpenUtauBuiltinVoicebanks.bundled[0]
            return DemoProjectFactory.createOpenUtauVocalDevice(0, matched)
        }
        // Direct voicebank name match (e.g. instrument="Chiaki")
        allVoicebanks.firstOrNull { !it.isBundled && (it.id.lowercase() == k || it.name.lowercase() == k) }?.let { vb ->
            return DemoProjectFactory.createOpenUtauVocalDevice(0, vb)
        }
        if (k == "vocal" || k == "vocal-female" || k == "openutau" || k == "utau") {
            return DemoProjectFactory.createOpenUtauVocalDevice(0, preferredVb ?: OpenUtauBuiltinVoicebanks.bundled[0])
        }
        if (k == "sora") {
            return DemoProjectFactory.createOpenUtauVocalDevice(0, OpenUtauBuiltinVoicebanks.bundled[0])
        }
        if (k == "vocal-male" || k == "ren") {
            val target = if (k == "vocal-male" && preferredVocalVoicebankId != null && preferredVb != null) preferredVb else OpenUtauBuiltinVoicebanks.bundled[1]
            return DemoProjectFactory.createOpenUtauVocalDevice(0, target)
        }
        if (k == "vocal-bright" || k == "kana") {
            val target = if (k == "vocal-bright" && preferredVocalVoicebankId != null && preferredVb != null) preferredVb else OpenUtauBuiltinVoicebanks.bundled[2]
            return DemoProjectFactory.createOpenUtauVocalDevice(0, target)
        }

        // External PC Studio VST3 / CLAP instrument ("lan:<pluginId>" or direct plugin name)
        if (k.startsWith("lan:") || k.startsWith("remote:") || k.startsWith("vst3:")) {
            val needle = if (k.startsWith("vst3:")) k else raw.substringAfter(":").trim().lowercase()
            val lp = discoveredLanPlugins.firstOrNull {
                it.isInstrument && (it.pluginId.lowercase() == needle || it.displayName.lowercase() == needle)
            } ?: discoveredLanPlugins.firstOrNull {
                it.isInstrument && (it.pluginId.lowercase().contains(needle) || it.displayName.lowercase().contains(needle))
            }
            if (lp != null) {
                return DeviceModel(
                    slotIndex = 0,
                    pluginId = lp.pluginId,
                    sourcePath = "${lp.serverHost}:${lp.serverPort}",
                    displayName = lp.displayName,
                    isInstrument = true,
                    backend = DeviceBackend.REMOTE_LAN_BRIDGE,
                    hasNativeGui = lp.hasGui
                )
            }
        }
        if (k.startsWith("clap:")) {
            val needle = raw.substringAfter(":").trim().lowercase()
            val cp = discoveredClapPlugins.firstOrNull {
                it.isInstrument && (it.pluginId.lowercase() == needle || it.displayName.lowercase() == needle)
            } ?: discoveredClapPlugins.firstOrNull {
                it.isInstrument && (it.pluginId.lowercase().contains(needle) || it.displayName.lowercase().contains(needle))
            }
            if (cp != null) {
                return DeviceModel(
                    slotIndex = 0,
                    pluginId = cp.pluginId,
                    sourcePath = cp.filePath,
                    displayName = cp.displayName,
                    isInstrument = true,
                    backend = DeviceBackend.LOCAL_CLAP_PLUGIN
                )
            }
        }
        if (k.startsWith("aap:")) {
            val needle = raw.substringAfter(":").trim().lowercase()
            val ap = discoveredAapPlugins.firstOrNull {
                it.isInstrument && (it.pluginId.lowercase() == needle || it.displayName.lowercase() == needle)
            } ?: discoveredAapPlugins.firstOrNull {
                it.isInstrument && (it.pluginId.lowercase().contains(needle) || it.displayName.lowercase().contains(needle))
            }
            if (ap != null) {
                return DeviceModel(
                    slotIndex = 0,
                    pluginId = ap.pluginId,
                    packageName = ap.packageName,
                    displayName = ap.displayName,
                    isInstrument = true,
                    backend = DeviceBackend.REMOTE_AAP_PLUGIN,
                    hasNativeGui = ap.hasGui
                )
            }
        }
        // Fallback direct match by external plugin display name
        discoveredLanPlugins.firstOrNull { it.isInstrument && it.displayName.lowercase() == k }?.let { lp ->
            return DeviceModel(
                slotIndex = 0,
                pluginId = lp.pluginId,
                sourcePath = "${lp.serverHost}:${lp.serverPort}",
                displayName = lp.displayName,
                isInstrument = true,
                backend = DeviceBackend.REMOTE_LAN_BRIDGE,
                hasNativeGui = lp.hasGui
            )
        }
        if (k.startsWith("sf2-drum:") || k == "real-drums" || k == "sf2-drums") {
            val prog = k.substringAfter(":", "0").toIntOrNull() ?: presetIndex
            return DemoProjectFactory.createSoundFontDevice(0, bank = 128, program = prog)
        }
        if (k.startsWith("sf2:")) {
            val prog = k.substringAfter(":").toIntOrNull() ?: presetIndex
            return DemoProjectFactory.createSoundFontDevice(0, bank = 0, program = prog)
        }
        return when (k) {
            "real-piano", "sf2-piano" -> DemoProjectFactory.createSoundFontDevice(0, 0, 0)
            "real-ep", "sf2-ep" -> DemoProjectFactory.createSoundFontDevice(0, 0, 4)
            "real-nylon", "sf2-nylon" -> DemoProjectFactory.createSoundFontDevice(0, 0, 24)
            "real-guitar", "sf2-guitar" -> DemoProjectFactory.createSoundFontDevice(0, 0, 25)
            "real-eguitar", "sf2-eguitar" -> DemoProjectFactory.createSoundFontDevice(0, 0, 27)
            "real-bass", "sf2-bass" -> DemoProjectFactory.createSoundFontDevice(0, 0, 33)
            "real-violin", "sf2-violin" -> DemoProjectFactory.createSoundFontDevice(0, 0, 40)
            "real-cello", "sf2-cello" -> DemoProjectFactory.createSoundFontDevice(0, 0, 42)
            "real-strings", "sf2-strings" -> DemoProjectFactory.createSoundFontDevice(0, 0, 48)
            "real-choir", "sf2-choir" -> DemoProjectFactory.createSoundFontDevice(0, 0, 52)
            "real-brass", "sf2-brass" -> DemoProjectFactory.createSoundFontDevice(0, 0, 61)
            "real-sax", "sf2-sax" -> DemoProjectFactory.createSoundFontDevice(0, 0, 65)
            "real-flute", "sf2-flute" -> DemoProjectFactory.createSoundFontDevice(0, 0, 73)
            "real-koto", "sf2-koto" -> DemoProjectFactory.createSoundFontDevice(0, 0, 107)
            "grand-piano", "piano" -> DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.BUILTIN_PIANO_PLUGIN_ID, presetIndex)
            "drum-kit", "drums", "drum" -> DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.BUILTIN_DRUMS_PLUGIN_ID, presetIndex)
            "orchestra", "strings", "brass" -> DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.BUILTIN_ORCHESTRA_PLUGIN_ID, presetIndex)
            "fm-synth", "fm", "bass" -> DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.BUILTIN_FM_PLUGIN_ID, presetIndex)
            "choir-pad", "pad", "choir" -> DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.BUILTIN_PAD_PLUGIN_ID, presetIndex)
            "guitar-pluck", "guitar", "pluck", "acoustic-guitar", "electric-guitar" -> DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.BUILTIN_GUITAR_PLUGIN_ID, presetIndex)
            "electric-piano", "ep", "rhodes", "organ", "vintage-keys", "keys" -> DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.BUILTIN_KEYS_PLUGIN_ID, presetIndex)
            "ethnic-wind", "guzheng", "pipa", "dizi", "erhu", "marimba", "kalimba", "folk", "world" -> DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.BUILTIN_WORLD_PLUGIN_ID, presetIndex)
            "sub-808", "sub808", "808", "sub", "reese", "303" -> DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.BUILTIN_SUB808_PLUGIN_ID, presetIndex)
            else -> DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, presetIndex)
        }
    }

    private fun resolveExternalFxDevice(
        key: String,
        slotIndex: Int,
        discoveredClapPlugins: List<DiscoveredClapPlugin>,
        discoveredAapPlugins: List<DiscoveredAapPlugin>,
        discoveredLanPlugins: List<DiscoveredLanPlugin>
    ): DeviceModel? {
        val raw = key.trim()
        val k = raw.lowercase()
        if (k.startsWith("lan:") || k.startsWith("remote:") || k.startsWith("vst3:")) {
            val needle = if (k.startsWith("vst3:")) k else raw.substringAfter(":").trim().lowercase()
            val lp = discoveredLanPlugins.firstOrNull {
                !it.isInstrument && (it.pluginId.lowercase() == needle || it.displayName.lowercase() == needle)
            } ?: discoveredLanPlugins.firstOrNull {
                !it.isInstrument && (it.pluginId.lowercase().contains(needle) || it.displayName.lowercase().contains(needle))
            }
            if (lp != null) {
                return DeviceModel(
                    slotIndex = slotIndex,
                    pluginId = lp.pluginId,
                    sourcePath = "${lp.serverHost}:${lp.serverPort}",
                    displayName = lp.displayName,
                    isInstrument = false,
                    backend = DeviceBackend.REMOTE_LAN_BRIDGE,
                    hasNativeGui = lp.hasGui
                )
            }
        }
        if (k.startsWith("clap:")) {
            val needle = raw.substringAfter(":").trim().lowercase()
            val cp = discoveredClapPlugins.firstOrNull {
                !it.isInstrument && (it.pluginId.lowercase() == needle || it.displayName.lowercase() == needle)
            } ?: discoveredClapPlugins.firstOrNull {
                !it.isInstrument && (it.pluginId.lowercase().contains(needle) || it.displayName.lowercase().contains(needle))
            }
            if (cp != null) {
                return DeviceModel(
                    slotIndex = slotIndex,
                    pluginId = cp.pluginId,
                    sourcePath = cp.filePath,
                    displayName = cp.displayName,
                    isInstrument = false,
                    backend = DeviceBackend.LOCAL_CLAP_PLUGIN
                )
            }
        }
        if (k.startsWith("aap:")) {
            val needle = raw.substringAfter(":").trim().lowercase()
            val ap = discoveredAapPlugins.firstOrNull {
                !it.isInstrument && (it.pluginId.lowercase() == needle || it.displayName.lowercase() == needle)
            } ?: discoveredAapPlugins.firstOrNull {
                !it.isInstrument && (it.pluginId.lowercase().contains(needle) || it.displayName.lowercase().contains(needle))
            }
            if (ap != null) {
                return DeviceModel(
                    slotIndex = slotIndex,
                    pluginId = ap.pluginId,
                    packageName = ap.packageName,
                    displayName = ap.displayName,
                    isInstrument = false,
                    backend = DeviceBackend.REMOTE_AAP_PLUGIN,
                    hasNativeGui = ap.hasGui
                )
            }
        }
        return null
    }

    private fun resolveFxPluginId(key: String): String? = when (key.lowercase()) {
        "filter", "studio-filter" -> DemoProjectFactory.BUILTIN_FILTER_PLUGIN_ID
        "eq", "eq3", "3-band-eq" -> DemoProjectFactory.BUILTIN_EQ3_PLUGIN_ID
        "comp", "compressor" -> DemoProjectFactory.BUILTIN_COMP_PLUGIN_ID
        "chorus" -> DemoProjectFactory.BUILTIN_CHORUS_PLUGIN_ID
        "drive", "overdrive", "saturation" -> DemoProjectFactory.BUILTIN_DRIVE_PLUGIN_ID
        "reverb", "hall-reverb" -> DemoProjectFactory.BUILTIN_REVERB_PLUGIN_ID
        "plate", "plate-reverb", "studio-plate" -> DemoProjectFactory.BUILTIN_PLATE_REVERB_PLUGIN_ID
        "spring", "spring-reverb", "vintage-spring" -> DemoProjectFactory.BUILTIN_SPRING_REVERB_PLUGIN_ID
        "fdn", "fdn-reverb", "cathedral", "cloud-reverb", "cloud-fdn" -> DemoProjectFactory.BUILTIN_FDN_REVERB_PLUGIN_ID
        "delay", "stereo-delay" -> DemoProjectFactory.BUILTIN_DELAY_PLUGIN_ID
        "phaser", "jet-phaser" -> DemoProjectFactory.BUILTIN_PHASER_PLUGIN_ID
        "flanger", "tape-flanger" -> DemoProjectFactory.BUILTIN_FLANGER_PLUGIN_ID
        "tremolo", "autopan", "auto-pan" -> DemoProjectFactory.BUILTIN_TREMOLO_PLUGIN_ID
        "shimmer", "shimmer-reverb" -> DemoProjectFactory.BUILTIN_SHIMMER_PLUGIN_ID
        "widener", "imager", "stereo-imager", "stereo-widener" -> DemoProjectFactory.BUILTIN_WIDENER_PLUGIN_ID
        "eq8", "pro-eq", "eq-eight", "parametric-eq8" -> DemoProjectFactory.BUILTIN_EQ8_PLUGIN_ID
        "auto-filter", "autofilter", "autowah", "auto-wah" -> DemoProjectFactory.BUILTIN_AUTOFILTER_PLUGIN_ID
        "gate", "noise-gate", "expander" -> DemoProjectFactory.BUILTIN_GATE_PLUGIN_ID
        "limiter", "brickwall", "maximizer", "clipper" -> DemoProjectFactory.BUILTIN_LIMITER_PLUGIN_ID
        "vinyl", "tape", "vinyl-tape", "lofi", "lo-fi" -> DemoProjectFactory.BUILTIN_VINYL_PLUGIN_ID
        "ott", "multiband", "multiband-ott", "multiband-dynamics" -> DemoProjectFactory.BUILTIN_OTT_PLUGIN_ID
        else -> null
    }

    private fun applyParamsToDevice(dev: DeviceModel, specs: List<AiParamSpec>): DeviceModel {
        if (specs.isEmpty()) return dev
        var updatedParams = dev.parameters
        for (spec in specs) {
            val targetIdx = when {
                spec.paramId != null -> updatedParams.indexOfFirst { it.id == spec.paramId }
                !spec.paramName.isNullOrBlank() -> {
                    val needle = spec.paramName.trim().lowercase()
                    updatedParams.indexOfFirst { it.name.lowercase() == needle }
                        .takeIf { it >= 0 }
                        ?: updatedParams.indexOfFirst { it.name.lowercase().contains(needle) || needle.contains(it.name.lowercase()) }
                }
                else -> -1
            }
            if (targetIdx >= 0) {
                val pm = updatedParams[targetIdx]
                val nextPm = when {
                    spec.normalizedValue != null -> pm.withNormalized(spec.normalizedValue)
                    spec.rawValue != null -> pm.copy(value = spec.rawValue.coerceIn(pm.minValue, pm.maxValue))
                    else -> pm
                }
                updatedParams = updatedParams.toMutableList().apply { set(targetIdx, nextPm) }
            }
        }
        return dev.copy(parameters = updatedParams)
    }

    private fun roundUpBar(beats: Double, beatsPerBar: Double): Double {
        val bar = beatsPerBar.coerceAtLeast(1.0)
        val bars = kotlin.math.ceil(beats / bar).coerceAtLeast(1.0)
        return round(bars * bar * 4.0) / 4.0
    }
}
