package com.irideswave.app.ui

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.irideswave.app.storage.DiagnosticLogger
import com.irideswave.app.storage.ProjectPreviewPlayer
import com.irideswave.app.storage.ProjectStorage
import com.irideswave.app.storage.RecoverySessionInfo
import com.irideswave.app.ui.components.*
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.i18n.stringsFor
import com.irideswave.app.ui.theme.IridesStudioTheme
import com.irideswave.app.ui.theme.LiquidGlassBox
import com.irideswave.app.ui.theme.LocalAnimationSpeed
import com.irideswave.app.ui.theme.LocalStudioAmbientBackdrop
import com.irideswave.app.ui.theme.LocalStudioContentBackdrop
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioBackdropState
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.StudioMotion
import com.irideswave.app.ui.theme.StudioTokens
import com.irideswave.app.ui.theme.captureStudioBackdrop
import com.irideswave.app.ui.theme.liquidGlassTintAlpha
import com.irideswave.app.ui.theme.rememberStudioBackdropState
import com.irideswave.app.ui.theme.uiSpacing
import com.irideswave.engine.AapHostManager
import com.irideswave.engine.AudioDeviceCatalog
import com.irideswave.engine.AudioExportFormat
import com.irideswave.engine.AudioFileImporter
import com.irideswave.engine.AudioMicRecorder
import com.irideswave.engine.AiChatTurn
import com.irideswave.engine.AiRequestResult
import com.irideswave.engine.CountInSoundPlayer
import com.irideswave.engine.DawAiApiClient
import com.irideswave.engine.HardwareMidiManager
import com.irideswave.engine.IridesAudioEngine
import com.irideswave.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

private val DEFAULT_GROUP_BUS_COLORS = longArrayOf(
    0xFFA296D4L, 0xFF5FA8D3L, 0xFF6BC9A3L, 0xFFE5A461L, 0xFFD97C98L, 0xFF7D9ADBL
)

private fun resolveDefaultGroupBusColor(existingGroupCount: Int): Long =
    DEFAULT_GROUP_BUS_COLORS[existingGroupCount.coerceAtLeast(0) % DEFAULT_GROUP_BUS_COLORS.size]

private fun isDockSubtreeAllCollapsed(node: DockNode): Boolean = when (node) {
    is DockNode.TabGroup -> node.collapsed
    is DockNode.PluginPane -> false
    is DockNode.Split -> isDockSubtreeAllCollapsed(node.first) && isDockSubtreeAllCollapsed(node.second)
}

private fun expandFirstDockLeaf(snapshot: DockSnapshot, path: String): DockSnapshot {
    val node = DockTreeOps.nodeAt(snapshot.root, path) ?: return snapshot
    return when (node) {
        is DockNode.TabGroup -> if (node.collapsed) DockTreeOps.setGroupCollapsed(snapshot, path, collapsed = false) else snapshot
        is DockNode.PluginPane -> snapshot
        is DockNode.Split -> {
            val firstPath = DockTreeOps.childPath(path, 0)
            val expanded = expandFirstDockLeaf(snapshot, firstPath)
            if (expanded != snapshot) expanded else expandFirstDockLeaf(snapshot, DockTreeOps.childPath(path, 1))
        }
    }
}

private enum class AppScreen {
    HOME,
    STUDIO
}

private enum class BottomDetailTab {
    DEVICE_CHAIN,
    PIANO_ROLL
}

private sealed class RenameTarget {
    data class Track(val trackIndex: Int, val currentName: String) : RenameTarget()
    data class Clip(val trackIndex: Int, val clipId: String, val currentName: String) : RenameTarget()
}

private data class PendingExportRequest(
    val targetProject: DawProjectModel,
    val format: ExportFormat,
    val displayBaseName: String,
    val config: AudioExportConfig = AudioExportConfig()
)

private fun ExportFormat.toAudioFormatOrNull(): AudioExportFormat? = when (this) {
    ExportFormat.AUDIO_WAV -> AudioExportFormat.WAV
    ExportFormat.AUDIO_MP3 -> AudioExportFormat.MP3
    ExportFormat.AUDIO_M4A -> AudioExportFormat.M4A
    ExportFormat.AUDIO_FLAC -> AudioExportFormat.FLAC
    else -> null
}

private fun isolateTracksForExport(project: DawProjectModel, selectedTracks: List<TrackModel>): DawProjectModel {
    if (selectedTracks.isEmpty()) return project
    val groupByUid = project.tracks.filter { it.isGroupTrack }.associateBy { it.trackUid }
    // Expand any selected Group track to include its child tracks; keep parent group buses for accurate mix/FX!
    val selectedUids = selectedTracks.map { it.trackUid }.toMutableSet()
    val selectedGroupUids = selectedTracks.filter { it.isGroupTrack }.map { it.trackUid }.toSet()
    project.tracks.forEach { t ->
        if (!t.isGroupTrack && t.groupId in selectedGroupUids) {
            selectedUids.add(t.trackUid)
        }
    }
    val neededParentGroupUids = project.tracks
        .filter { it.trackUid in selectedUids && it.groupId != null }
        .mapNotNull { it.groupId }
        .filter { it in groupByUid }
        .toSet()
    val keptTracks = project.tracks
        .filter { it.trackUid in selectedUids || it.trackUid in neededParentGroupUids }
        .mapIndexed { idx, t ->
            t.copy(index = idx, muted = false, solo = false)
        }
    val label = if (selectedTracks.size == 1) selectedTracks.first().name else "${selectedTracks.size}TracksMix"
    return project.copy(
        name = "${project.name} - $label",
        tracks = keptTracks
    )
}

@Composable
fun DawWorkspaceScreen(
    engine: IridesAudioEngine,
    midiManager: HardwareMidiManager,
    previewPlayer: ProjectPreviewPlayer,
    storage: ProjectStorage,
    initialProject: DawProjectModel,
    initialSettings: DawSettingsModel
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hardwareTrackLimit = remember(context) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mi = ActivityManager.MemoryInfo()
        val totalRamMb = if (am != null) {
            runCatching { am.getMemoryInfo(mi); mi.totalMem / (1024L * 1024L) }.getOrDefault(8192L)
        } else {
            8192L
        }
        TrackLimitAdvisor.evaluate(
            cpuCores = Runtime.getRuntime().availableProcessors(),
            totalRamMb = totalRamMb
        )
    }
    // T11: Decouple high-frequency 60Hz audio telemetry from root Studio recomposition!
    var isPlaying by remember { mutableStateOf(engine.telemetry.value.playing) }
    val trackMetersState = remember { mutableStateOf<List<TrackPeakStereo>>(emptyList()) }
    val audioStats by engine.audioStats.collectAsState()
    val discoveredAap by engine.discoveredAapPlugins.collectAsState()
    val discoveredClap by engine.discoveredClapPlugins.collectAsState()
    val discoveredLanServers by engine.discoveredLanServers.collectAsState()
    val connectedLanServer by engine.connectedLanServer.collectAsState()
    val discoveredLanPlugins by engine.discoveredLanPlugins.collectAsState()
    val vocalVoicebanks by engine.vocalVoicebanks.collectAsState()
    val installedVocoders by engine.installedVocoders.collectAsState()
    val vocalBusyMessage by engine.vocalBusyMessage.collectAsState()
    val vocalClipRenderProgress by engine.vocalClipRenderProgress.collectAsState()
    val vocalClipWaveforms by engine.vocalClipWaveforms.collectAsState()
    val vocalDownloadProgress by engine.vocalDownloadProgress.collectAsState()
    val vocalMissingVocoder by engine.vocalMissingVocoder.collectAsState()
    val installedRecognitionModels by engine.installedRecognitionModels.collectAsState()
    val recognitionDownloadProgress by engine.recognitionDownloadProgress.collectAsState()
    var showDiffSingerHub by remember { mutableStateOf(false) }
    var showRecognitionHub by remember { mutableStateOf(false) }
    var recognitionHubInitialCategory by remember { mutableStateOf<RecognitionModelCategory?>(null) }
    var pendingAudioConvert by remember { mutableStateOf<PendingAudioConvertRequest?>(null) }
    var pendingDeleteProjectFiles by remember { mutableStateOf<Set<String>?>(null) }
    val clipLoadingProgress = remember { mutableStateMapOf<Pair<Int, String>, Float>() }
    var mediaCheckVersion by remember { mutableIntStateOf(0) }
    var pendingPublicAudioDelete by remember { mutableStateOf<PendingPublicAudioDeleteAudit?>(null) }
    var publicAudioDeleteBusy by remember { mutableStateOf(false) }
    var pendingPrivateSampleDelete by remember { mutableStateOf<PendingPrivateSampleDeleteAudit?>(null) }
    var privateSampleSearchBusy by remember { mutableStateOf(false) }
    var pendingSwitchProjectMeta by remember { mutableStateOf<SavedProjectMeta?>(null) }
    var recoveryLoadingState by remember { mutableStateOf<Triple<String, Float, String>?>(null) }
    var showChordGeneratorDialog by remember { mutableStateOf(false) }
    var isSavingProject by remember { mutableStateOf(false) }
    var vocalCacheVersion by remember { mutableIntStateOf(0) }
    var remoteVocalServerStatus by remember { mutableStateOf<String?>(null) }
    var mountingVoicebankLabel by remember { mutableStateOf<String?>(null) }
    var audioImportBusyMessage by remember { mutableStateOf<String?>(null) }
    var lanBridgeBusy by remember { mutableStateOf(false) }
    val connectedMidiDevices by midiManager.connectedDevices.collectAsState()
    val lastMidiActivityMs by midiManager.lastMidiActivityMs.collectAsState()
    val previewPlayingFile by previewPlayer.playingFileName.collectAsState()
    val previewProgress by previewPlayer.progress.collectAsState()
    val previewPositionMs by previewPlayer.positionMs.collectAsState()
    val previewDurationMs by previewPlayer.durationMs.collectAsState()

    var currentScreen by remember {
        mutableStateOf(if (initialSettings.launchDirectlyToStudio) AppScreen.STUDIO else AppScreen.HOME)
    }
    var projectStructure by remember { mutableStateOf<ProjectStructureSnapshot?>(null) }
    var structureRefreshSeq by remember { mutableIntStateOf(0) }
    var settings by remember { mutableStateOf(initialSettings) }
    val history = remember { ProjectHistory(initialProject, initialSettings.maxUndoSteps) }
    val projectState = remember { mutableStateOf(initialProject) }
    var project by projectState
    var lastSavedProject by remember { mutableStateOf(initialProject) }
    var historyRev by remember { mutableIntStateOf(0) }

    // Work Time Creative Log counter (ticks while in Studio without falsely flagging unsaved edits)
    var sessionWorkSeconds by remember { mutableLongStateOf(0L) }

    // Mixer strip selection is hoisted here so clicking a strip also selects that track for the
    // device rack and piano roll, instead of the mixer keeping its own private selection.
    var mixerSelectedStripId by remember { mutableStateOf<String?>(null) }
    // Track index at the moment the strip was picked; if the arrangement selects another track the
    // rack must fall back to that track instead of staying on the bus.
    var mixerSelectionTrackIdx by remember { mutableStateOf(-1) }
    // Selected unified Group Bus ID shared between ArrangementView and MixerPanel.
    var selectedGroupBusId by remember { mutableStateOf<String?>(null) }
    // Root-space strip geometry reported by the mixer, used to drop library items on a channel.
    val mixerStripHits = remember { HashMap<String, MixerStripHit>() }
    var mixerDropStripId by remember { mutableStateOf<String?>(null) }
    // User-imported SoundFont2 banks: the folder on disk is the library, rescanned after every edit.
    var importedSoundFonts by remember { mutableStateOf(SoundFontStore.scan(context)) }
    // Compact view handed to the AI layer (name + path + the bank's own presets).
    val aiSoundFontBanks = remember(importedSoundFonts) {
        importedSoundFonts.map { AiSoundFontBank(name = it.displayName, path = it.path, presets = it.presets) }
    }
    val soundFontPoolSnapshot = remember(project, importedSoundFonts) {
        val (loaded, bytes) = engine.soundFontPoolStatus()
        SoundFontPoolInfo(
            loaded = loaded,
            bytes = bytes,
            budgetBytes = engine.soundFontPoolBudgetBytes(),
            warning = engine.lastSoundFontFallbackPath?.let { java.io.File(it).name }
        )
    }
    val soundFontImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            SoundFontStore.import(context, uri)
            importedSoundFonts = SoundFontStore.scan(context)
        }
    }
    var selectedTrackIndex by remember {
        mutableIntStateOf(3.coerceAtMost((initialProject.tracks.size - 1).coerceAtLeast(0)))
    }
    var selectedClipId by remember {
        mutableStateOf<String?>(initialProject.tracks.getOrNull(selectedTrackIndex)?.clips?.firstOrNull()?.id)
    }

    var checkedTrackIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var checkedClipKeys by remember { mutableStateOf<Set<Pair<Int, String>>>(emptySet()) }

    var activeBottomTab by remember { mutableStateOf(BottomDetailTab.DEVICE_CHAIN) }
    var showFilePopover by remember { mutableStateOf(false) }
    var showHistoryPopover by remember { mutableStateOf(false) }
    val showAiCopilot = settings.layout.showAiAssistant
    var assistantPanelWidthDp by remember { mutableFloatStateOf(336f) }
    var draggingAssistantWidthDp by remember { mutableStateOf<Float?>(null) }
    var currentProjectSessionKey by remember { mutableStateOf("${initialProject.createdAtMs}_${initialProject.name}") }

    fun toSavedAiMessages(list: List<AiCopilotMessage>): List<SavedAiChatMessage> = list.map { m ->
        SavedAiChatMessage(
            id = m.id,
            isUser = m.isUser,
            timestampMs = m.timestampMs,
            text = m.text,
            audioAttachedSec = m.audioAttachedSec,
            attachmentLabels = m.attachmentLabels,
            activeVersionIndex = m.activeVersionIndex,
            versions = m.versions.map { v ->
                SavedAiPlanVersion(
                    id = v.id,
                    timestampMs = v.timestampMs,
                    providerName = v.providerName,
                    modelId = v.modelId,
                    thinkingText = v.thinkingText,
                    rawText = v.rawText,
                    error = v.error,
                    usage = v.usage,
                    isApplied = v.isApplied
                )
            }
        )
    }

    fun fromSavedAiMessages(list: List<SavedAiChatMessage>): List<AiCopilotMessage> = list.map { m ->
        AiCopilotMessage(
            id = if (m.id != 0L) m.id else System.nanoTime(),
            isUser = m.isUser,
            timestampMs = m.timestampMs,
            text = m.text,
            audioAttachedSec = m.audioAttachedSec,
            attachmentLabels = m.attachmentLabels,
            activeVersionIndex = m.activeVersionIndex,
            versions = m.versions.map { v ->
                val parsedPlan = if (v.error == null && v.rawText.isNotBlank()) {
                    DawAiProtocol.parsePlanFromLlmText(v.rawText)
                } else null
                IridesPlanVersion(
                    id = if (v.id != 0L) v.id else System.nanoTime(),
                    timestampMs = v.timestampMs,
                    providerName = v.providerName,
                    modelId = v.modelId,
                    thinkingText = v.thinkingText,
                    rawText = v.rawText,
                    plan = parsedPlan,
                    error = v.error,
                    usage = v.usage,
                    isApplied = v.isApplied
                )
            }
        )
    }

    val aiMessagesByProject = remember {
        mutableStateMapOf<String, List<AiCopilotMessage>>().apply {
            storage.loadAiSessions().forEach { (k, savedList) ->
                put(k, fromSavedAiMessages(savedList))
            }
        }
    }
    val lastSentCtxHashBySession = remember { mutableStateMapOf<String, Int>() }
    fun persistAiSessionsAsync() {
        val snapshot = aiMessagesByProject.entries.associate { (k, v) -> k to toSavedAiMessages(v) }
        scope.launch(Dispatchers.IO) {
            storage.saveAiSessions(snapshot)
        }
    }
    fun setSessionAiMessages(sessionKey: String, messages: List<AiCopilotMessage>) {
        if (messages.isEmpty()) {
            aiMessagesByProject.remove(sessionKey)
            lastSentCtxHashBySession.remove(sessionKey)
        } else {
            aiMessagesByProject[sessionKey] = messages
        }
        persistAiSessionsAsync()
    }
    val aiMessages = aiMessagesByProject[currentProjectSessionKey].orEmpty()
    fun updateCurrentAiMessages(transform: (List<AiCopilotMessage>) -> List<AiCopilotMessage>) {
        setSessionAiMessages(currentProjectSessionKey, transform(aiMessagesByProject[currentProjectSessionKey].orEmpty()))
    }
    var aiStreaming by remember { mutableStateOf<IridesStreamingState?>(null) }
    var aiActiveJob by remember { mutableStateOf<Job?>(null) }
    var aiPendingAttachments by remember { mutableStateOf<List<AiMediaAttachment>>(emptyList()) }
    var aiAttachmentBusy by remember { mutableStateOf(false) }
    var aiIsDictating by remember { mutableStateOf(false) }
    var aiIsHumRecording by remember { mutableStateOf(false) }
    var aiHumRecordSeconds by remember { mutableIntStateOf(0) }
    var aiDictatedTextEvent by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var pendingAiVoiceAction by remember { mutableStateOf<String?>(null) } // "dictate" or "hum"
    val aiHumRecorder = remember { AudioMicRecorder() }
    var aiHumDestFile by remember { mutableStateOf<File?>(null) }
    var aiSpeechRecognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    var aiBalanceByProvider by remember { mutableStateOf<Map<String, ProviderBalanceInfo>>(emptyMap()) }
    var aiBalanceLoading by remember { mutableStateOf(false) }
    var aiSelectedVocalVoicebankId by remember {
        mutableStateOf<String?>(initialSettings.defaultVocalVoicebankId.takeIf { it.isNotBlank() })
    }
    LaunchedEffect(settings.defaultVocalVoicebankId) {
        aiSelectedVocalVoicebankId = settings.defaultVocalVoicebankId.takeIf { it.isNotBlank() }
    }
    var clipClipboard by remember { mutableStateOf<List<Pair<Int, MidiClipModel>>>(emptyList()) }
    var noteClipboard by remember { mutableStateOf<List<MidiNoteModel>>(emptyList()) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var activeAapGuiTargets by remember { mutableStateOf<List<AapHostManager.AapGuiTarget>>(emptyList()) }
    // Shared unified preset browser dialog target (trackIndex, slotIndex) opened from docked AAP windows
    var dockAapPresetBrowserTarget by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    // Mirrors whether the IDE docking workspace is currently active (published from the studio layout),
    // used by root-level overlays such as plugin GUI host windows.
    var dockingWorkspaceActive by remember { mutableStateOf(false) }
    // Preserves floating window bounds when hidden via shortcut so re-opening restores position/size.
    val hiddenFloatingByShortcut = remember { mutableStateMapOf<DockPanelId, DockFloatingWindow>() }
    // Bridges gesture and hardware keyboard shortcuts into the Studio layout's live dockSnapshot scope.
    val dockShortcutHandlerRef = remember {
        arrayOfNulls<(Set<DockPanelId>, DockPanelId, Boolean, () -> Unit) -> Unit>(1)
    }
    LaunchedEffect(settings.aapMultiWindowEnabled) {
        if (!settings.aapMultiWindowEnabled && activeAapGuiTargets.size > 1) {
            activeAapGuiTargets = listOf(activeAapGuiTargets.last())
        }
    }
    val aapPresetsCache = remember { mutableStateMapOf<String, List<AapHostManager.AapPresetInfo>>() }
    val aapWindowFocusEpochs = remember { mutableStateMapOf<String, Int>() }
    var aapWindowFocusCounter by remember { mutableIntStateOf(0) }
    var aapGuiRefreshKey by remember { mutableIntStateOf(0) }
    var lastAapNativeEditStamp by remember { mutableStateOf<Triple<Int, Int, Long>?>(null) }
    var lastRackParamEditStamp by remember { mutableStateOf<Triple<Int, Int, Long>?>(null) }
    var suppressAapLiveSyncUntilMs by remember { mutableLongStateOf(0L) }
    val aapReconcilePendingSlots = remember { mutableSetOf<Pair<Int, Int>>() }
    val lastObservedAapFeedbackSeq = remember { mutableMapOf<Pair<Int, Int>, Long>() }
    var auditioningAapPresetKey by remember { mutableStateOf<String?>(null) }
    var pianoPresetDialogOpen by remember { mutableStateOf(false) }
    var globalScaleSnapEnabled by remember { mutableStateOf(false) }
    var aapPresetAuditionJob by remember { mutableStateOf<Job?>(null) }
    var aapPresetAuditionNotes by remember { mutableStateOf<Pair<Int, List<Int>>?>(null) }
    var arrangeScrollToBeatEvent by remember { mutableStateOf<Pair<Long, Double>?>(null) }
    var chordPreviewJob by remember { mutableStateOf<Job?>(null) }
    var chordPreviewBusy by remember { mutableStateOf(false) }
    var activeChordAuditionNotes by remember { mutableStateOf<Pair<Int, List<Int>>?>(null) }
    var studioMultiTouchActive by remember { mutableStateOf(false) }
    var lastStudioMultiTouchUptimeMs by remember { mutableLongStateOf(0L) }
    var settingsInitialCategory by remember { mutableStateOf(SettingsCategory.GENERAL) }
    var showExitUnsavedDialog by remember { mutableStateOf(false) }
    var pendingRecoveryInfo by remember { mutableStateOf<RecoverySessionInfo?>(null) }
    var isUnsavedNewProject by remember { mutableStateOf(false) }
    var unsavedDraftFileName by remember { mutableStateOf<String?>(null) }
    var exportingTracks by remember { mutableStateOf<List<TrackModel>>(emptyList()) }
    var homeExportMeta by remember { mutableStateOf<SavedProjectMeta?>(null) }
    var renameTarget by remember { mutableStateOf<RenameTarget?>(null) }
    var pendingSafExport by remember { mutableStateOf<PendingExportRequest?>(null) }
    var pendingAudioImportTrackIdx by remember { mutableStateOf<Int?>(null) }
    var resizingClipOriginal by remember { mutableStateOf<Triple<Int, String, MidiClipModel>?>(null) }

    // Dedicated lightweight sample preview player for Resource Browser audio & instrument auditioning
    val samplePreviewPlayer = remember { ProjectPreviewPlayer() }
    val previewPlayingSamplePath by samplePreviewPlayer.playingFileName.collectAsState()
    val samplePreviewProgress by samplePreviewPlayer.progress.collectAsState()
    val samplePreviewPositionMs by samplePreviewPlayer.positionMs.collectAsState()
    val samplePreviewDurationMs by samplePreviewPlayer.durationMs.collectAsState()
    var activePreviewInstrumentId by remember { mutableStateOf<String?>(null) }
    var previewLoadingInstrumentId by remember { mutableStateOf<String?>(null) }
    val previewPlayingInstrumentId = remember(previewPlayingSamplePath, activePreviewInstrumentId) {
        val id = activePreviewInstrumentId
        if (id != null && previewPlayingSamplePath == storage.instrumentPreviewFileFor(id).absolutePath) id else null
    }
    DisposableEffect(samplePreviewPlayer) {
        onDispose { samplePreviewPlayer.close() }
    }

    var savedProjects by remember { mutableStateOf(storage.listProjects()) }
    var projectFolders by remember { mutableStateOf(storage.listFolders()) }
    var importedAudioFiles by remember { mutableStateOf(storage.listImportedAudioFiles()) }
    var projectSnapshots by remember { mutableStateOf<List<ProjectSnapshotMeta>>(emptyList()) }
    var previewLoadingFile by remember { mutableStateOf<String?>(null) }
    var homePreviewJob by remember { mutableStateOf<Job?>(null) }
    var homePreviewRequestSeq by remember { mutableLongStateOf(0L) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var infoBarHint by remember { mutableStateOf<String?>(null) }
    var temporaryInfoHintJob by remember { mutableStateOf<Job?>(null) }

    // Resource Browser Drag-and-Drop onto Track / Header / Bottom Device Rack state
    var draggingResource by remember { mutableStateOf<ResourceItem?>(null) }
    var resourceDragRootPos by remember { mutableStateOf(Offset.Zero) }
    val trackRowBounds = remember { mutableStateMapOf<Int, Rect>() }
    var trackHeaderRightX by remember { mutableFloatStateOf(0f) }
    var resourceDropTrackIdx by remember { mutableStateOf<Int?>(null) }
    var resourceHeaderInsertTrackIdx by remember { mutableStateOf<Int?>(null) }
    var arrangementBounds by remember { mutableStateOf<Rect?>(null) }
    var isDroppingOnEmptyArrangement by remember { mutableStateOf(false) }
    var deviceRackBounds by remember { mutableStateOf<Rect?>(null) }
    var pianoSheetBounds by remember { mutableStateOf<Rect?>(null) }
    var isDroppingOnDeviceRack by remember { mutableStateOf(false) }
    var isApplyingAudioEdit by remember { mutableStateOf(false) }
    var convertingLabel by remember { mutableStateOf<String?>(null) }
    var exportShareBusyLabel by remember { mutableStateOf<String?>(null) }
    var pluginApplyBusyLabel by remember { mutableStateOf<String?>(null) }
    var metronomeRecordOnly by remember { mutableStateOf(false) }

    // Audio Input & Output Device Lists (refreshable on demand & when opening Settings)
    var audioOutputDevices by remember { mutableStateOf(AudioDeviceCatalog.listOutputDevices(context)) }
    var audioInputDevices by remember { mutableStateOf(AudioDeviceCatalog.listInputDevices(context)) }

    // Real-time Simultaneous MIDI + Microphone Audio Recording, Count-In Metronome & External Hardware MIDI Live Notes
    val recorder = remember { MidiRecorder() }
    val micRecorder = remember { AudioMicRecorder() }
    var isRecording by remember { mutableStateOf(false) }
    var isAudioRecording by remember { mutableStateOf(false) }
    var isMidiRecording by remember { mutableStateOf(false) }
    var audioRecStartBeat by remember { mutableDoubleStateOf(0.0) }
    var countInRemaining by remember { mutableIntStateOf(0) }
    var countInJob by remember { mutableStateOf<Job?>(null) }
    var recordingAudioTrackIndex by remember { mutableStateOf<Int?>(null) }
    var recordingMidiTrackIndex by remember { mutableStateOf<Int?>(null) }
    var recordingPreviews by remember { mutableStateOf<List<ActiveRecordingPreview>>(emptyList()) }
    var externalPressedNotes by remember { mutableStateOf<Set<Int>>(emptySet()) }

    val smoothPlayheadState = rememberSmoothPlayheadState(
        telemetryFlow = engine.telemetry,
        isPlaying = isPlaying,
        loopEnabled = project.loopEnabled && !isRecording,
        loopStartBeat = project.loopStartBeat,
        loopEndBeat = project.loopEndBeat
    )

    // Track-scoped device-parameter automation (absolute beats, normalized 0..1 lanes). Applied at a
    // control rate to the engine device parameter; manual value wins before the first point.
    val deviceLaneApplied = remember { mutableMapOf<String, Float>() }
    LaunchedEffect(project) {
        while (true) {
            val tel = engine.telemetry.value
            if (tel.playing) {
                project.tracks.forEach { t ->
                    t.mixRoute.deviceLanes.forEach { lane ->
                        if (!lane.enabled || lane.points.isEmpty()) return@forEach
                        val v = lane.sample(tel.beatPosition) ?: return@forEach
                        val key = "${t.index}:${lane.slotIndex}:${lane.paramId}"
                        val prev = deviceLaneApplied[key]
                        if (prev == null || kotlin.math.abs(prev - v) > 0.0005f) {
                            val dev = t.devices.firstOrNull { it.slotIndex == lane.slotIndex } ?: return@forEach
                            // Dormant lanes (device replaced) never apply to the new device in that slot.
                            if (lane.deviceKey.isNotEmpty() && dev.laneDeviceKey() != lane.deviceKey) return@forEach
                            if (lane.paramName.isNotEmpty() && dev.parameters.firstOrNull { it.id == lane.paramId }?.name != lane.paramName) return@forEach
                            val pm = dev.parameters.firstOrNull { it.id == lane.paramId } ?: return@forEach
                            val actual = pm.minValue + v * (pm.maxValue - pm.minValue)
                            engine.setDeviceParameterWithGroups(project, t.index, lane.slotIndex, lane.paramId, actual)
                            deviceLaneApplied[key] = v
                        }
                    }
                }
            }
            kotlinx.coroutines.delay(16)
        }
    }

    LaunchedEffect(settings.countInSoundType) {
        engine.setMetronomeSoundType(settings.countInSoundType)
    }

    LaunchedEffect(settings.audioOutputDeviceId) {
        engine.setOutputDeviceId(settings.audioOutputDeviceId)
    }

    LaunchedEffect(settings.midiInputDeviceId, settings.midiInputChannel) {
        midiManager.filterDeviceId = settings.midiInputDeviceId
        midiManager.filterChannel = settings.midiInputChannel
    }

    val strings = remember(settings.language) { stringsFor(settings.language) }
    val isDirty = remember(project, lastSavedProject) { project != lastSavedProject }

    val projectWithLiveWorkTime = remember(project, sessionWorkSeconds) {
        project.copy(workTimeSeconds = project.workTimeSeconds + sessionWorkSeconds)
    }

    val safeTrackIdx = selectedTrackIndex.coerceIn(0, (project.tracks.size - 1).coerceAtLeast(0))
    val selectedTrack = project.tracks.getOrNull(safeTrackIdx)
    val selectedClip = selectedTrack?.clips?.firstOrNull { it.id == selectedClipId }
        ?: selectedTrack?.clips?.firstOrNull()
    val selectedInstrument = selectedTrack?.devices?.firstOrNull()
    val tableIdx = selectedInstrument?.parameters?.firstOrNull { it.id == 0 }?.value?.toInt() ?: 0
    val morphVal = selectedInstrument?.parameters?.firstOrNull { it.id == 1 }?.value ?: 0.5f

    val inputTrackIdx = remember(project.tracks, safeTrackIdx) {
        project.tracks.firstOrNull { it.armed && it.acceptsNoteClips }?.index
            ?: project.tracks.getOrNull(safeTrackIdx)?.takeIf { it.acceptsNoteClips }?.index
            ?: project.tracks.firstOrNull { it.acceptsNoteClips }?.index
            ?: safeTrackIdx
    }

    val latestInputTrackIdx by rememberUpdatedState(inputTrackIdx)
    val latestSettings by rememberUpdatedState(settings)
    val latestIsRecording by rememberUpdatedState(isRecording)
    val latestCurrentScreen by rememberUpdatedState(currentScreen)
    val latestProject by projectState
    val latestProjectWithLog by rememberUpdatedState(projectWithLiveWorkTime)

    fun cancelHomePreview() {
        homePreviewRequestSeq++
        homePreviewJob?.cancel()
        homePreviewJob = null
        previewLoadingFile = null
        previewPlayer.stop()
    }

    // Work Time Ticker (tracks active editing time in Studio for Creative Log)
    LaunchedEffect(currentScreen) {
        if (currentScreen != AppScreen.HOME) {
            cancelHomePreview()
        }
        while (currentScreen == AppScreen.STUDIO) {
            delay(1000L)
            sessionWorkSeconds += 1L
        }
    }

    LaunchedEffect(currentProjectSessionKey, currentScreen) {
        if (currentScreen == AppScreen.STUDIO) {
            val key = currentProjectSessionKey
            val list = withContext(Dispatchers.IO) { storage.listSnapshots(key) }
            if (currentProjectSessionKey == key) {
                projectSnapshots = list
            }
        }
    }

    // T11: Collect 60Hz native telemetry off root composition; only flip `isPlaying` on edge changes,
    // push `trackMetersState` (read exclusively in Canvas draw phase), and handle Auto-Pause cleanly.
    LaunchedEffect(engine) {
        var prevBeat = -1.0
        engine.telemetry.collect { tel ->
            if (isPlaying != tel.playing) {
                isPlaying = tel.playing
            }
            if (latestCurrentScreen == AppScreen.STUDIO) {
                trackMetersState.value = tel.trackMeters
            }
            val beatNow = tel.beatPosition
            val curProj = latestProject
            val curSet = latestSettings
            if (!tel.playing || curProj.loopEnabled || !curSet.autoPauseAfterLastClip || latestIsRecording) {
                prevBeat = beatNow
            } else {
                val lastClipEnd = curProj.tracks
                    .asSequence()
                    .filter { !it.isGroupTrack }
                    .flatMap { it.clips.asSequence() }
                    .maxOfOrNull { it.endBeat } ?: 0.0
                val prev = prevBeat
                prevBeat = beatNow
                if (lastClipEnd > 0.0 && prev >= 0.0 && prev < lastClipEnd - 1e-4 && beatNow >= lastClipEnd - 1e-3) {
                    engine.stop()
                    engine.seekToBeat(lastClipEnd)
                }
            }
        }
    }

    LaunchedEffect(
        settings.remoteVocalServerEnabled,
        settings.remoteVocalServerHost,
        settings.remoteVocalServerPort
    ) {
        engine.setRemoteVocalServer(
            enabled = settings.remoteVocalServerEnabled,
            host = settings.remoteVocalServerHost,
            port = settings.remoteVocalServerPort
        )
    }

    fun updateSettings(next: DawSettingsModel) {
        if (next.maxUndoSteps != settings.maxUndoSteps) {
            history.setMaxSteps(next.maxUndoSteps)
            historyRev++
        }
        settings = next
        storage.saveSettings(next)
    }

    fun effectiveMaxTrackCount(): Int? =
        TrackLimitAdvisor.effectiveMaxTracks(settings, hardwareTrackLimit.recommendedMaxTracks)

    fun canAddMoreTracks(currentCount: Int = latestProject.tracks.size, showToast: Boolean = true): Boolean {
        val cap = effectiveMaxTrackCount() ?: return true
        if (currentCount < cap) return true
        if (showToast) {
            statusBanner = strings.settingsTrackLimitReachedToast(cap)
        }
        return false
    }

    fun commitProject(next: DawProjectModel, fullEngineReload: Boolean = false, label: String = "Edit") {
        val bumped = next.copy(editCount = next.editCount + 1)
        project = history.commit(bumped, label)
        historyRev++
        if (fullEngineReload) {
            engine.loadProject(project)
        }
    }

    fun previewProject(next: DawProjectModel) {
        project = history.replaceCurrentWithoutHistory(next)
    }

    fun pushDragCheckpoint(label: String = "Adjust") {
        history.pushCheckpoint(label)
        historyRev++
    }

    fun resolveDefaultVocalVoicebank(): OpenUtauVoicebank {
        val prefId = settings.defaultVocalVoicebankId.trim()
        if (prefId.isNotEmpty()) {
            vocalVoicebanks.firstOrNull { it.id == prefId }?.let { return it }
            OpenUtauBuiltinVoicebanks.bundled.firstOrNull { it.id == prefId }?.let { return it }
        }
        return vocalVoicebanks.firstOrNull { it.backend == VocalBackendKind.OPENUTAU_DIFFSINGER }
            ?: vocalVoicebanks.firstOrNull()
            ?: OpenUtauBuiltinVoicebanks.bundled.first()
    }

    fun aapPresetCacheKey(trackIndex: Int, slotIndex: Int, pluginId: String): String =
        "${trackIndex}_${slotIndex}_${pluginId}"

    fun loadAapPresetsForSlot(
        trackIndex: Int,
        slotIndex: Int,
        pluginId: String,
        forceRefresh: Boolean = false
    ) {
        val key = aapPresetCacheKey(trackIndex, slotIndex, pluginId)
        if (!forceRefresh && aapPresetsCache.containsKey(key)) return
        scope.launch {
            val list = engine.listRemoteAapPresets(trackIndex, slotIndex)
            aapPresetsCache[key] = list
        }
    }

    fun applyRefreshedAapParamsToProject(
        trackIndex: Int,
        slotIndex: Int,
        refreshed: List<ParameterModel>,
        capturedStateBase64: String? = null,
        recordGestureUndo: Boolean = false,
        detectedPreset: AapHostManager.AapPresetInfo? = null
    ) {
        val nowMs = android.os.SystemClock.uptimeMillis()
        if (nowMs < suppressAapLiveSyncUntilMs) return
        val cur = latestProject
        val existingDev = cur.tracks.getOrNull(trackIndex)?.devices?.firstOrNull { it.slotIndex == slotIndex }
            ?: return
        val paramsChanged = refreshed.isNotEmpty() && (
            refreshed.size != existingDev.parameters.size ||
                refreshed.zip(existingDev.parameters).any { (a, b) ->
                    a.id != b.id || kotlin.math.abs(a.value - b.value) > 1e-4f || a.name != b.name
                }
            )
        val stateChanged = !capturedStateBase64.isNullOrBlank() && capturedStateBase64 != existingDev.aapStateBase64
        val nextPresetIdx = detectedPreset?.index?.takeIf { it >= 0 } ?: existingDev.aapPresetIndex
        val nextPresetName = detectedPreset?.name?.takeIf { it.isNotBlank() } ?: existingDev.aapPresetName
        val presetChanged = detectedPreset != null &&
            (nextPresetIdx != existingDev.aapPresetIndex || nextPresetName != existingDev.aapPresetName)
        if (!paramsChanged && !stateChanged && !presetChanged) return
        val next = cur.copy(
            tracks = cur.tracks.map { t ->
                if (t.index != trackIndex) t else t.copy(
                    devices = t.devices.map { d ->
                        if (d.slotIndex != slotIndex) d else d.copy(
                            parameters = if (refreshed.isNotEmpty()) refreshed else d.parameters,
                            aapStateBase64 = capturedStateBase64?.takeIf { it.isNotBlank() } ?: d.aapStateBase64,
                            aapPresetIndex = nextPresetIdx,
                            aapPresetName = nextPresetName
                        )
                    }
                )
            }
        )
        if (recordGestureUndo && (paramsChanged || presetChanged)) {
            val prevStamp = lastAapNativeEditStamp
            val sameGesture = prevStamp != null &&
                prevStamp.first == trackIndex &&
                prevStamp.second == slotIndex &&
                (nowMs - prevStamp.third) < 1800L
            lastAapNativeEditStamp = Triple(trackIndex, slotIndex, nowMs)
            if (sameGesture && !presetChanged) {
                previewProject(next)
            } else {
                val editLabel = if (presetChanged && nextPresetName.isNotBlank()) {
                    nextPresetName
                } else {
                    "${existingDev.displayName} Param"
                }
                commitProject(next, fullEngineReload = false, label = editLabel)
            }
        } else {
            previewProject(next)
        }
    }

    fun syncLiveAapPresetFromPlugin(
        trackIndex: Int,
        slotIndex: Int,
        refreshPresetList: Boolean = false
    ) {
        val nowMs = android.os.SystemClock.uptimeMillis()
        if (nowMs < suppressAapLiveSyncUntilMs) return
        val dev = latestProject.tracks.getOrNull(trackIndex)?.devices?.firstOrNull { it.slotIndex == slotIndex }
            ?: return
        if (dev.backend != DeviceBackend.REMOTE_AAP_PLUGIN) return
        val cacheKey = aapPresetCacheKey(trackIndex, slotIndex, dev.pluginId)
        scope.launch {
            val presets = if (refreshPresetList || !aapPresetsCache.containsKey(cacheKey)) {
                engine.listRemoteAapPresets(trackIndex, slotIndex).also { aapPresetsCache[cacheKey] = it }
            } else {
                aapPresetsCache[cacheKey].orEmpty()
            }
            val (detected, stateB64) = engine.detectRemoteAapActivePreset(
                trackIndex,
                slotIndex,
                presets,
                captureState = !engine.telemetry.value.playing
            )
            val refreshedParams = engine.readLiveRemoteAapParameters(
                trackIndex,
                slotIndex,
                forceHostRead = detected != null || refreshPresetList
            )
            applyRefreshedAapParamsToProject(
                trackIndex = trackIndex,
                slotIndex = slotIndex,
                refreshed = refreshedParams,
                capturedStateBase64 = stateB64.takeIf { it.isNotBlank() },
                recordGestureUndo = false,
                detectedPreset = detected
            )
        }
    }

    fun syncLiveAapParameters(trackIndex: Int, slotIndex: Int, captureState: Boolean = false) {
        val key = trackIndex to slotIndex
        val nowMs = android.os.SystemClock.uptimeMillis()
        if (nowMs < suppressAapLiveSyncUntilMs) {
            lastObservedAapFeedbackSeq[key] = engine.getRemoteAapParamFeedbackSeq(trackIndex, slotIndex)
            return
        }
        val curSeq = engine.getRemoteAapParamFeedbackSeq(trackIndex, slotIndex)
        lastObservedAapFeedbackSeq[key] = curSeq
        if (!captureState) {
            val isPostRestoreReconcile = aapReconcilePendingSlots.remove(key)
            val refreshed = engine.readLiveRemoteAapParameters(trackIndex, slotIndex)
            if (refreshed.isNotEmpty()) {
                // On the first poll after Undo/Redo/Preset/Reload settles, silently reconcile any minor
                // plugin float quantization into the current snapshot WITHOUT committing (never wipe Redo!).
                applyRefreshedAapParamsToProject(
                    trackIndex = trackIndex,
                    slotIndex = slotIndex,
                    refreshed = refreshed,
                    recordGestureUndo = !isPostRestoreReconcile
                )
            }
        } else {
            scope.launch {
                val dev = latestProject.tracks.getOrNull(trackIndex)?.devices?.firstOrNull { it.slotIndex == slotIndex }
                val presets = if (dev != null) {
                    val ck = aapPresetCacheKey(trackIndex, slotIndex, dev.pluginId)
                    aapPresetsCache[ck] ?: engine.listRemoteAapPresets(trackIndex, slotIndex).also { aapPresetsCache[ck] = it }
                } else emptyList()
                val refreshed = engine.readLiveRemoteAapParameters(trackIndex, slotIndex, forceHostRead = true)
                val (detected, stateB64) = engine.detectRemoteAapActivePreset(trackIndex, slotIndex, presets)
                applyRefreshedAapParamsToProject(
                    trackIndex = trackIndex,
                    slotIndex = slotIndex,
                    refreshed = refreshed,
                    capturedStateBase64 = stateB64.takeIf { it.isNotBlank() },
                    recordGestureUndo = false,
                    detectedPreset = detected
                )
            }
        }
    }

    fun selectAapPresetOnSlot(trackIndex: Int, slotIndex: Int, presetIndex: Int) {
        val isZhAap = settings.language == AppLanguage.ZH_CN
        // Applying a preset must stop any still-running preview audition first.
        aapPresetAuditionJob?.cancel()
        aapPresetAuditionJob = null
        aapPresetAuditionNotes?.let { (trkIdx, pitches) ->
            pitches.forEach { pVal -> engine.noteOff(trkIdx, pVal) }
        }
        aapPresetAuditionNotes = null
        auditioningAapPresetKey = null
        scope.launch {
            suppressAapLiveSyncUntilMs = android.os.SystemClock.uptimeMillis() + 900L
            aapReconcilePendingSlots.add(trackIndex to slotIndex)
            val (presetName, refreshedParams) = engine.selectRemoteAapPreset(trackIndex, slotIndex, presetIndex)
            val stateB64 = engine.captureRemoteAapStateBase64(trackIndex, slotIndex)
            val cur = latestProject
            val dev = cur.tracks.getOrNull(trackIndex)?.devices?.firstOrNull { it.slotIndex == slotIndex }
                ?: return@launch
            val resolvedName = presetName?.takeIf { it.isNotBlank() }
                ?: aapPresetsCache[aapPresetCacheKey(trackIndex, slotIndex, dev.pluginId)]
                    ?.firstOrNull { it.index == presetIndex }?.name
                ?: "Preset ${presetIndex + 1}"
            val next = cur.copy(
                tracks = cur.tracks.map { t ->
                    if (t.index != trackIndex) t else t.copy(
                        devices = t.devices.map { d ->
                            if (d.slotIndex != slotIndex) d else d.copy(
                                aapPresetIndex = presetIndex,
                                aapPresetName = resolvedName,
                                aapStateBase64 = stateB64.ifBlank { d.aapStateBase64 },
                                parameters = if (refreshedParams.isNotEmpty()) refreshedParams else d.parameters
                            )
                        }
                    )
                }
            )
            commitProject(next, fullEngineReload = false, label = resolvedName)
            suppressAapLiveSyncUntilMs = android.os.SystemClock.uptimeMillis() + 900L
            aapReconcilePendingSlots.add(trackIndex to slotIndex)
            lastAapNativeEditStamp = null
            statusBanner = if (isZhAap) "已切换预设：$resolvedName" else "Preset: $resolvedName"
        }
    }

    fun reloadAapSlotKeepingParams(trackIndex: Int, slotIndex: Int) {
        val isZhAap = settings.language == AppLanguage.ZH_CN
        val targetDev = latestProject.tracks.getOrNull(trackIndex)?.devices?.firstOrNull { it.slotIndex == slotIndex }
            ?: return
        if (targetDev.backend != DeviceBackend.REMOTE_AAP_PLUGIN) return
        val wasGuiOpenForSlot = activeAapGuiTargets.any { it.trackIndex == trackIndex && it.slotIndex == slotIndex }
        if (wasGuiOpenForSlot) {
            activeAapGuiTargets = activeAapGuiTargets.filterNot { it.trackIndex == trackIndex && it.slotIndex == slotIndex }
        }
        statusBanner = if (isZhAap) "正在保参重载 ${targetDev.displayName}…" else "Reloading ${targetDev.displayName} keeping params…"
        scope.launch {
            suppressAapLiveSyncUntilMs = android.os.SystemClock.uptimeMillis() + 1400L
            aapReconcilePendingSlots.add(trackIndex to slotIndex)
            val res = engine.reloadRemoteAapPluginKeepingParams(trackIndex, slotIndex, targetDev)
            if (res != null) {
                val (updatedParams, stateB64) = res
                suppressAapLiveSyncUntilMs = 0L
                applyRefreshedAapParamsToProject(trackIndex, slotIndex, updatedParams, stateB64, recordGestureUndo = false)
                suppressAapLiveSyncUntilMs = android.os.SystemClock.uptimeMillis() + 1100L
                aapReconcilePendingSlots.add(trackIndex to slotIndex)
                lastAapNativeEditStamp = null
                loadAapPresetsForSlot(trackIndex, slotIndex, targetDev.pluginId, forceRefresh = true)
                aapGuiRefreshKey += 1
                if (wasGuiOpenForSlot) {
                    engine.getRemoteAapGuiTarget(trackIndex, slotIndex)?.let { freshTarget ->
                        activeAapGuiTargets = if (settings.aapMultiWindowEnabled) {
                            activeAapGuiTargets.filterNot { it.trackIndex == trackIndex && it.slotIndex == slotIndex } + freshTarget
                        } else {
                            listOf(freshTarget)
                        }
                    }
                }
                statusBanner = if (isZhAap) "已保参重载：${targetDev.displayName}" else "Reloaded keeping params: ${targetDev.displayName}"
            } else {
                statusBanner = if (isZhAap) "重载失败：${targetDev.displayName}" else "Reload failed: ${targetDev.displayName}"
            }
        }
    }

    fun stopAapPresetAudition() {
        aapPresetAuditionJob?.cancel()
        aapPresetAuditionJob = null
        aapPresetAuditionNotes?.let { (trkIdx, pitches) ->
            pitches.forEach { pVal -> engine.noteOff(trkIdx, pVal) }
        }
        aapPresetAuditionNotes = null
        auditioningAapPresetKey = null
    }

    fun previewAapPresetOnSlot(trackIndex: Int, slotIndex: Int, presetIndex: Int) {
        val key = "aap_${trackIndex}_${slotIndex}_${presetIndex}"
        if (auditioningAapPresetKey == key) {
            stopAapPresetAudition()
            return
        }
        stopAapPresetAudition()
        auditioningAapPresetKey = key
        aapPresetAuditionJob = scope.launch {
            val chordPitches = listOf(60, 64, 67, 71)
            try {
                val (presetName, refreshedParams) = engine.selectRemoteAapPreset(trackIndex, slotIndex, presetIndex)
                val stateB64 = engine.captureRemoteAapStateBase64(trackIndex, slotIndex)
                val cur = latestProject
                val dev = cur.tracks.getOrNull(trackIndex)?.devices?.firstOrNull { it.slotIndex == slotIndex }
                if (dev != null) {
                    val resolvedName = presetName?.takeIf { it.isNotBlank() }
                        ?: aapPresetsCache[aapPresetCacheKey(trackIndex, slotIndex, dev.pluginId)]
                            ?.firstOrNull { it.index == presetIndex }?.name
                        ?: "Preset ${presetIndex + 1}"
                    val next = cur.copy(
                        tracks = cur.tracks.map { t ->
                            if (t.index != trackIndex) t else t.copy(
                                devices = t.devices.map { d ->
                                    if (d.slotIndex != slotIndex) d else d.copy(
                                        aapPresetIndex = presetIndex,
                                        aapPresetName = resolvedName,
                                        aapStateBase64 = stateB64.ifBlank { d.aapStateBase64 },
                                        parameters = if (refreshedParams.isNotEmpty()) refreshedParams else d.parameters
                                    )
                                }
                            )
                        }
                    )
                    previewProject(next)
                }
                delay(90L)
                val sounding = mutableListOf<Int>()
                aapPresetAuditionNotes = trackIndex to sounding
                chordPitches.forEachIndexed { idx, pVal ->
                    engine.noteOn(trackIndex, pVal, if (idx == 0) 0.86f else 0.76f)
                    sounding.add(pVal)
                    delay(85L)
                }
                delay(850L)
            } finally {
                aapPresetAuditionNotes?.let { (trkIdx, pitches) ->
                    pitches.forEach { pVal -> engine.noteOff(trkIdx, pVal) }
                }
                aapPresetAuditionNotes = null
                if (auditioningAapPresetKey == key) {
                    auditioningAapPresetKey = null
                }
            }
        }
    }

    fun addOrFocusAapGuiWindow(target: AapHostManager.AapGuiTarget) {
        val withoutSame = activeAapGuiTargets.filterNot {
            it.trackIndex == target.trackIndex && it.slotIndex == target.slotIndex
        }
        activeAapGuiTargets = if (settings.aapMultiWindowEnabled && settings.aapFreeWindowAllowOutsideTouch) {
            (withoutSame + target).takeLast(4)
        } else {
            listOf(target)
        }
    }

    fun openAapGuiForSlot(trackIndex: Int, slotIndex: Int) {
        val isZhGui = settings.language == AppLanguage.ZH_CN
        val target = engine.getRemoteAapGuiTarget(trackIndex, slotIndex)
        if (target != null) {
            val preferEmbedded = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                (target.hasEmbeddedView || target.uiActivity.isNullOrBlank())
            if (preferEmbedded) {
                addOrFocusAapGuiWindow(target)
                statusBanner = if (isZhGui) "正在打开 AAP 原生界面：${target.displayName}" else "Opening AAP native GUI: ${target.displayName}"
            } else {
                val launchedAct = engine.launchRemoteAapActivityGui(
                    context, trackIndex, slotIndex, allowFallbackMainActivity = false
                )
                if (launchedAct) {
                    statusBanner = if (isZhGui) "已打开 AAP 插件界面" else "Opened AAP plugin GUI"
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    addOrFocusAapGuiWindow(target)
                } else {
                    val ok = engine.openRemoteAapGui(trackIndex, slotIndex)
                    statusBanner = if (ok) {
                        if (isZhGui) "已打开 AAP 插件界面" else "Opened AAP plugin GUI"
                    } else {
                        if (isZhGui) "该 AAP 插件暂未提供独立界面" else "This AAP plugin has no standalone GUI"
                    }
                }
            }
        } else {
            val ok = engine.openRemoteAapGui(trackIndex, slotIndex)
            statusBanner = if (ok) {
                if (isZhGui) "已打开 AAP 插件界面" else "Opened AAP plugin GUI"
            } else {
                if (isZhGui) "AAP 插件尚未就绪或未提供独立界面" else "AAP plugin not ready or has no GUI"
            }
        }
    }

    fun buildChordGeneratorPreviewDevice(instrumentKey: String): DeviceModel = when (instrumentKey) {
        "real-piano" -> DemoProjectFactory.createSoundFontDevice(0, 0, 0, "Grand Piano")
        "real-bass" -> DemoProjectFactory.createSoundFontDevice(0, 0, 33, "Finger Bass")
        "drum-kit" -> DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.BUILTIN_DRUMS_PLUGIN_ID, 0)
        else -> DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.BUILTIN_PIANO_PLUGIN_ID, 0)
    }

    fun releaseChordAuditionHeldNotes() {
        activeChordAuditionNotes?.let { (trkIdx, pitches) ->
            pitches.forEach { pVal -> engine.noteOff(trkIdx, pVal) }
        }
        activeChordAuditionNotes = null
    }

    fun stopChordGeneratorPreview() {
        releaseChordAuditionHeldNotes()
        chordPreviewJob?.cancel()
        chordPreviewJob = null
        chordPreviewBusy = false
        if (previewPlayingSamplePath?.contains("chord_gen_preview_") == true ||
            previewPlayingSamplePath?.contains("chord_chip_audition_") == true
        ) {
            samplePreviewPlayer.stop()
        }
    }

    fun toggleChordGeneratorPreview(notes: List<MidiNoteModel>, totalLengthBeats: Double, instrumentKey: String) {
        val isPlayingNow = chordPreviewBusy || (previewPlayingSamplePath?.contains("chord_gen_preview_") == true)
        if (isPlayingNow) {
            stopChordGeneratorPreview()
            return
        }
        val safeNotes = MidiNoteIdGenerator.ensureUnique(notes)
        if (safeNotes.isEmpty()) return
        stopChordGeneratorPreview()
        chordPreviewBusy = true
        val bpmSnap = project.bpm.coerceIn(40.0, 240.0)
        val numSnap = project.timeSigNumerator
        val denSnap = project.timeSigDenominator
        val lenBeats = totalLengthBeats.coerceIn(1.0, 32.0)
        chordPreviewJob = scope.launch {
            try {
                val outFile = File(context.cacheDir, "chord_gen_preview_${System.nanoTime()}.wav")
                val dev = buildChordGeneratorPreviewDevice(instrumentKey)
                val clip = MidiClipModel(
                    id = "preview_clip",
                    name = "Preview",
                    colorHex = 0xFF5FA8FF,
                    startBeat = 0.0,
                    lengthBeats = lenBeats,
                    loopLengthBeats = lenBeats,
                    looping = false,
                    timeSigNumerator = numSnap,
                    timeSigDenominator = denSnap,
                    notes = safeNotes
                )
                val trk = TrackModel(
                    index = 0,
                    name = "Preview",
                    colorHex = 0xFF5FA8FF,
                    trackType = TrackType.MIDI,
                    devices = listOf(dev),
                    clips = listOf(clip)
                )
                val previewProj = DawProjectModel(
                    name = "ChordPreview",
                    bpm = bpmSnap,
                    timeSigNumerator = numSnap,
                    timeSigDenominator = denSnap,
                    tracks = listOf(trk)
                )
                val ok = withContext(Dispatchers.IO) {
                    engine.renderProjectToWav(previewProj, outFile, maxBeatsCap = lenBeats + 2.0)
                }
                if (ok && outFile.exists() && outFile.length() > 44L) {
                    activePreviewInstrumentId = null
                    samplePreviewPlayer.playFile(outFile.absolutePath, outFile)
                }
            } finally {
                chordPreviewBusy = false
            }
        }
    }

    fun auditionChordGeneratorChip(pitches: List<Int>, instrumentKey: String) {
        val cleanPitches = pitches.distinct().map { it.coerceIn(24, 108) }
        if (cleanPitches.isEmpty()) return
        chordPreviewJob?.cancel()
        chordPreviewBusy = false
        val bpmSnap = project.bpm.coerceIn(60.0, 180.0)
        chordPreviewJob = scope.launch {
            val outFile = File(context.cacheDir, "chord_chip_audition_${System.nanoTime()}.wav")
            val dev = buildChordGeneratorPreviewDevice(instrumentKey)
            val notes = cleanPitches.mapIndexed { idx, pVal ->
                MidiNoteModel(
                    id = idx.toLong() + 1L,
                    pitch = pVal,
                    startBeat = idx * 0.03,
                    durationBeats = 1.6,
                    velocity = if (idx == 0) 0.86f else 0.78f
                )
            }
            val clip = MidiClipModel(
                id = "audition_clip",
                name = "Audition",
                colorHex = 0xFF5FA8FF,
                startBeat = 0.0,
                lengthBeats = 2.4,
                loopLengthBeats = 2.4,
                looping = false,
                notes = notes
            )
            val trk = TrackModel(
                index = 0,
                name = "Audition",
                colorHex = 0xFF5FA8FF,
                trackType = TrackType.MIDI,
                devices = listOf(dev),
                clips = listOf(clip)
            )
            val auditionProj = DawProjectModel(
                name = "ChordAudition",
                bpm = bpmSnap,
                tracks = listOf(trk)
            )
            val ok = withContext(Dispatchers.IO) {
                engine.renderProjectToWav(auditionProj, outFile, maxBeatsCap = 4.0)
            }
            if (ok && outFile.exists() && outFile.length() > 44L) {
                activePreviewInstrumentId = null
                samplePreviewPlayer.playFile(outFile.absolutePath, outFile)
            }
        }
    }

    fun startChordAuditionSustain(pitches: List<Int>, instrumentKey: String) {
        val cleanPitches = pitches.distinct().map { it.coerceIn(24, 108) }
        if (cleanPitches.isEmpty()) return
        releaseChordAuditionHeldNotes()
        val curProj = latestProject
        val targetTrkIdx = curProj.tracks.getOrNull(selectedTrackIndex)
            ?.takeIf { it.isMidiTrack || it.isVocalTrack }?.index
            ?: curProj.tracks.firstOrNull { it.isMidiTrack || it.isVocalTrack }?.index
        if (targetTrkIdx != null) {
            activeChordAuditionNotes = targetTrkIdx to cleanPitches
            cleanPitches.forEachIndexed { idx, pVal ->
                engine.noteOn(targetTrkIdx, pVal, if (idx == 0) 0.86f else 0.78f)
            }
        } else {
            // Fallback for audio-only projects with no MIDI/vocal track
            auditionChordGeneratorChip(cleanPitches, instrumentKey)
        }
    }

    fun stopChordAuditionSustain(pitches: List<Int>) {
        val held = activeChordAuditionNotes
        if (held != null) {
            val (trkIdx, heldPitches) = held
            val toRelease = if (pitches.isNotEmpty()) (heldPitches + pitches.map { it.coerceIn(24, 108) }).distinct() else heldPitches
            toRelease.forEach { pVal -> engine.noteOff(trkIdx, pVal) }
            activeChordAuditionNotes = null
        }
    }

    fun applyFxPresetOverrides(
        baseDev: DeviceModel,
        presetParams: Map<Int, Float>?,
        presetName: String?
    ): DeviceModel {
        if (presetParams == null && presetName.isNullOrBlank()) return baseDev
        return baseDev.copy(
            displayName = presetName?.takeIf { it.isNotBlank() } ?: baseDev.displayName,
            parameters = if (presetParams != null) {
                baseDev.parameters.map { pm ->
                    presetParams[pm.id]?.let { v -> pm.copy(value = v.coerceIn(pm.minValue, pm.maxValue)) } ?: pm
                }
            } else baseDev.parameters
        )
    }

    fun addBuiltinFxToTrack(
        targetTrackIdx: Int,
        pluginId: String,
        presetParams: Map<Int, Float>? = null,
        presetName: String? = null
    ) {
        val curProj = latestProject
        val track = curProj.tracks.getOrNull(targetTrackIdx) ?: return
        val hasInstrument = track.devices.any { it.isInstrument }
        val usedSlots = track.devices.map { it.slotIndex }.toSet()
        val firstFreeSlot = (if (hasInstrument || track.isMidiTrack) 1 else 0).let { start ->
            (start..7).firstOrNull { it !in usedSlots }
        } ?: return
        val fxDevice = applyFxPresetOverrides(
            DemoProjectFactory.createBuiltinFxDevice(firstFreeSlot, pluginId),
            presetParams = presetParams,
            presetName = presetName
        )
        val updated = curProj.copy(
            tracks = curProj.tracks.map { t ->
                if (t.index != targetTrackIdx) t else t.copy(
                    devices = (t.devices + fxDevice).sortedBy { it.slotIndex }
                )
            }
        )
        // Lock-free in-place device chain update: NEVER calls clearTracks() or re-uploads heavy audio PCM!
        commitProject(updated, fullEngineReload = false, label = "+ ${fxDevice.displayName}")
        engine.syncTrackDevicesInPlace(updated, targetTrackIdx)
        statusBanner = strings.resourceAppliedToast(fxDevice.displayName, track.name)
    }

    fun removeDeviceFromTrack(targetTrackIdx: Int, slotIdx: Int) {
        val curProj = latestProject
        val track = curProj.tracks.getOrNull(targetTrackIdx) ?: return
        val removed = track.devices.firstOrNull { it.slotIndex == slotIdx } ?: return
        val updated = curProj.copy(
            tracks = curProj.tracks.map { t ->
                if (t.index != targetTrackIdx) t else t.copy(
                    devices = t.devices.filterNot { it.slotIndex == slotIdx }
                )
            }
        )
        commitProject(updated, fullEngineReload = false, label = "- ${removed.displayName}")
        engine.syncTrackDevicesInPlace(updated, targetTrackIdx)
    }

    fun removeDevicesBatchFromTrack(targetTrackIdx: Int, slotIndices: Set<Int>) {
        if (slotIndices.isEmpty()) return
        val curProj = latestProject
        val updated = curProj.copy(
            tracks = curProj.tracks.map { t ->
                if (t.index != targetTrackIdx) t else t.copy(
                    devices = t.devices.filterNot {
                        it.slotIndex in slotIndices && !(it.isInstrument && it.backend == DeviceBackend.BUILTIN_WAVETABLE_AAP)
                    }
                )
            }
        )
        commitProject(updated, fullEngineReload = false, label = "- ${slotIndices.size} FX")
        engine.syncTrackDevicesInPlace(updated, targetTrackIdx)
    }

    fun setDevicesBypassedOnTrack(targetTrackIdx: Int, slotIndices: Set<Int>, bypassed: Boolean) {
        if (slotIndices.isEmpty()) return
        val curProj = latestProject
        val updated = curProj.copy(
            tracks = curProj.tracks.map { t ->
                if (t.index != targetTrackIdx) t else t.copy(
                    devices = t.devices.map { d ->
                        if (d.slotIndex in slotIndices) d.copy(bypassed = bypassed) else d
                    }
                )
            }
        )
        commitProject(updated, fullEngineReload = false, label = if (bypassed) strings.deviceBypass else strings.deviceActive)
        slotIndices.forEach { slot ->
            engine.setDeviceBypassWithGroups(updated, targetTrackIdx, slot, bypassed)
        }
    }

    fun toggleDeviceBypassOnTrack(targetTrackIdx: Int, slotIdx: Int) {
        val curProj = latestProject
        val dev = curProj.tracks.getOrNull(targetTrackIdx)?.devices?.firstOrNull { it.slotIndex == slotIdx } ?: return
        setDevicesBypassedOnTrack(targetTrackIdx, setOf(slotIdx), !dev.bypassed)
    }

    fun reorderFxOnTrack(targetTrackIdx: Int, fromFxIndex: Int, toFxIndex: Int) {
        val curProj = latestProject
        val track = curProj.tracks.getOrNull(targetTrackIdx) ?: return
        val inst = track.devices.firstOrNull { it.isInstrument }
        val fxList = track.devices.filterNot { it.isInstrument }.sortedBy { it.slotIndex }.toMutableList()
        if (fromFxIndex !in fxList.indices || toFxIndex !in fxList.indices || fromFxIndex == toFxIndex) return
        val moved = fxList.removeAt(fromFxIndex)
        fxList.add(toFxIndex, moved)

        val baseSlot = if (inst != null || track.isMidiTrack) 1 else 0
        val reindexedFx = fxList.mapIndexed { i, d -> d.copy(slotIndex = (baseSlot + i).coerceAtMost(7)) }
        val finalDevices = buildList {
            if (inst != null) add(inst.copy(slotIndex = 0))
            addAll(reindexedFx)
        }
        val updated = curProj.copy(
            tracks = curProj.tracks.map { t ->
                if (t.index != targetTrackIdx) t else t.copy(devices = finalDevices)
            }
        )
        commitProject(updated, fullEngineReload = false, label = "Reorder FX")
        engine.syncTrackDevicesInPlace(updated, targetTrackIdx)
    }

    fun insertNewAudioTrackWithSample(item: ResourceItem, insertAfterTrackIdx: Int) {
        val path = item.audioFilePath ?: return
        if (!canAddMoreTracks(latestProject.tracks.size)) return
        scope.launch {
            val probedSec = withContext(Dispatchers.IO) {
                engine.probeAudioDurationSec(File(path))
            }
            val curProj = latestProject
            if (!canAddMoreTracks(curProj.tracks.size)) return@launch
            val insertPos = (insertAfterTrackIdx + 1).coerceIn(0, curProj.tracks.size)
            val color = TrackColorResolver.resolveNewTrackColor(
                settings = settings,
                existingTrackColors = curProj.tracks.map { it.colorHex }
            )
            val initLenBeats = probedSec?.let { (it * curProj.bpm / 60.0).coerceAtLeast(1.0) } ?: 8.0
            val clipId = "audio_${insertPos}_${System.currentTimeMillis()}"
            val placeholderClip = MidiClipModel(
                id = clipId,
                name = item.name.take(24),
                colorHex = color,
                startBeat = 0.0,
                lengthBeats = initLenBeats,
                loopLengthBeats = initLenBeats,
                looping = false,
                muted = false,
                audioFilePath = path,
                audioOffsetSec = 0.0,
                audioDurationSec = probedSec ?: 0.0,
                waveformPeaks = emptyList(),
                notes = emptyList()
            )
            val newTrack = DemoProjectFactory.createNewAudioTrack(
                index = insertPos,
                name = item.name.take(20),
                colorHex = color
            ).copy(clips = listOf(placeholderClip))
            val nextList = curProj.tracks.toMutableList().apply { add(insertPos, newTrack) }
                .mapIndexed { idx, t -> t.copy(index = idx) }
            commitProject(curProj.copy(tracks = nextList), fullEngineReload = false, label = "+ ${newTrack.name}")
            selectedTrackIndex = insertPos
            selectedClipId = clipId
            clipLoadingProgress[insertPos to clipId] = 0.06f

            try {
                val decoded = withContext(Dispatchers.IO) {
                    engine.getOrDecodeAudio(path) { frac ->
                        scope.launch {
                            val liveTrackIdx = latestProject.tracks.indexOfFirst { trk -> trk.clips.any { it.id == clipId } }
                            if (liveTrackIdx >= 0) {
                                clipLoadingProgress[liveTrackIdx to clipId] = (0.08f + frac * 0.88f).coerceIn(0.08f, 0.96f)
                            }
                        }
                    }
                }
                val liveProj = latestProject
                val liveTrackIdx = liveProj.tracks.indexOfFirst { trk -> trk.clips.any { it.id == clipId } }
                if (decoded != null && liveTrackIdx >= 0) {
                    val durBeats = (decoded.durationSec * liveProj.bpm / 60.0).coerceAtLeast(1.0)
                    val updatedTracks = liveProj.tracks.map { trk ->
                        if (trk.index != liveTrackIdx) trk else {
                            trk.copy(clips = trk.clips.map { c ->
                                if (c.id == clipId) c.copy(
                                    lengthBeats = durBeats,
                                    loopLengthBeats = durBeats,
                                    audioDurationSec = decoded.durationSec,
                                    waveformPeaks = decoded.waveformPeaks
                                ) else c
                            })
                        }
                    }
                    val updated = liveProj.copy(tracks = updatedTracks)
                    project = history.replaceCurrentWithoutHistory(updated)
                    engine.loadProject(updated, resetTransport = false)
                    statusBanner = strings.resourceAppliedToast(item.name, updatedTracks[liveTrackIdx].name)
                }
            } finally {
                clipLoadingProgress.keys.filter { it.second == clipId }.forEach { clipLoadingProgress.remove(it) }
                mediaCheckVersion++
            }
        }
    }

    fun convertAudioClipsToMidiTrack(
        keys: Set<Pair<Int, String>>,
        algorithm: AudioToMidiAlgorithm = AudioToMidiAlgorithm.BUILTIN_YIN_VITERBI
    ) {
        val curProj = latestProject
        if (convertingLabel != null || !canAddMoreTracks(curProj.tracks.size)) return
        val audioEntries = keys.mapNotNull { (ti, cid) ->
            curProj.tracks.getOrNull(ti)?.clips?.firstOrNull { it.id == cid && it.isAudioClip }?.let { ti to it }
        }.sortedBy { it.second.startBeat }
        if (audioEntries.isEmpty()) return

        val color = TrackColorResolver.resolveNewTrackColor(
            settings = settings,
            existingTrackColors = curProj.tracks.map { it.colorHex }
        )
        val insertPos = (audioEntries.maxOf { it.first } + 1).coerceIn(0, curProj.tracks.size)
        val baseName = if (audioEntries.size == 1) "${audioEntries.first().second.name.take(14)} MIDI" else "Audio→MIDI"
        val nowTs = System.currentTimeMillis()
        val placeholderPairs = audioEntries.mapIndexed { idx, (_, srcClip) ->
            val newId = "a2m_${idx}_$nowTs"
            val placeholder = MidiClipModel(
                id = newId,
                name = "${srcClip.name.take(18)} MIDI",
                colorHex = color,
                startBeat = srcClip.startBeat,
                lengthBeats = srcClip.lengthBeats,
                loopLengthBeats = srcClip.lengthBeats,
                looping = false,
                muted = false,
                timeSigNumerator = srcClip.timeSigNumerator,
                timeSigDenominator = srcClip.timeSigDenominator,
                scaleEnabled = curProj.scaleEnabled,
                scaleRoot = curProj.scaleRoot,
                scaleType = curProj.scaleType,
                notes = emptyList()
            )
            srcClip to placeholder
        }
        val newTrack = DemoProjectFactory.createNewWavetableTrack(
            index = insertPos,
            name = baseName,
            colorHex = color
        ).copy(
            devices = listOf(DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.BUILTIN_PIANO_PLUGIN_ID, 0)),
            clips = ClipArrangementOps.resolveNonOverlapping(emptyList(), placeholderPairs.map { it.second })
        )
        val initialTracks = curProj.tracks.toMutableList().apply { add(insertPos, newTrack) }
            .mapIndexed { i, t -> t.copy(index = i) }
        commitProject(curProj.copy(tracks = initialTracks), fullEngineReload = true, label = "+ ${newTrack.name}")
        selectedTrackIndex = insertPos
        selectedClipId = placeholderPairs.firstOrNull()?.second?.id
        checkedClipKeys = emptySet()
        placeholderPairs.forEach { (_, ph) -> clipLoadingProgress[insertPos to ph.id] = 0.04f }

        convertingLabel = strings.convertingAudioToMidi
        scope.launch {
            try {
                var totalNotes = 0
                for ((srcClip, placeholder) in placeholderPairs) {
                    val notes = engine.analyzeAudioClipToMidiWithAlgorithm(
                        clip = srcClip,
                        projectBpm = curProj.bpm,
                        algorithm = algorithm
                    ) { frac ->
                        scope.launch {
                            val liveIdx = latestProject.tracks.indexOfFirst { t -> t.clips.any { it.id == placeholder.id } }
                            if (liveIdx >= 0) {
                                clipLoadingProgress[liveIdx to placeholder.id] = (0.04f + frac * 0.92f).coerceIn(0.04f, 0.97f)
                            }
                        }
                    }
                    totalNotes += notes.size
                    val liveProj = latestProject
                    val liveIdx = liveProj.tracks.indexOfFirst { t -> t.clips.any { it.id == placeholder.id } }
                    if (liveIdx >= 0) {
                        val updatedTracks = liveProj.tracks.map { t ->
                            if (t.index != liveIdx) t else {
                                t.copy(clips = t.clips.map { c ->
                                    if (c.id == placeholder.id) c.copy(notes = notes) else c
                                })
                            }
                        }
                        val nextProj = liveProj.copy(tracks = updatedTracks)
                        project = history.replaceCurrentWithoutHistory(nextProj)
                        engine.syncTrackClips(liveIdx, updatedTracks[liveIdx].clips)
                    }
                    clipLoadingProgress.keys.filter { it.second == placeholder.id }.forEach { clipLoadingProgress.remove(it) }
                }
                val diag = engine.lastRecognitionDiagnostic.value
                statusBanner = if (totalNotes == 0) {
                    diag ?: if (settings.language == AppLanguage.ZH_CN) {
                        "未检测到有效音高（音频可能过轻或无明显旋律）"
                    } else {
                        "No notes detected (audio may be silent or unpitched)"
                    }
                } else if (!diag.isNullOrBlank()) {
                    "${strings.audioToMidiDoneToast(placeholderPairs.size)} · $diag"
                } else {
                    strings.audioToMidiDoneToast(placeholderPairs.size)
                }
            } finally {
                placeholderPairs.forEach { (_, ph) ->
                    clipLoadingProgress.keys.filter { it.second == ph.id }.forEach { clipLoadingProgress.remove(it) }
                }
                convertingLabel = null
            }
        }
    }

    fun convertMidiClipsToVocalTrack(keys: Set<Pair<Int, String>>) {
        val curProj = latestProject
        if (convertingLabel != null || !canAddMoreTracks(curProj.tracks.size)) return
        val midiEntries = keys.mapNotNull { (ti, cid) ->
            val trk = curProj.tracks.getOrNull(ti) ?: return@mapNotNull null
            val clip = trk.clips.firstOrNull { it.id == cid && !it.isAudioClip } ?: return@mapNotNull null
            ti to clip
        }.sortedBy { it.second.startBeat }
        if (midiEntries.isEmpty()) return

        val color = TrackColorResolver.resolveNewTrackColor(settings, curProj.tracks.map { it.colorHex })
        val vocalClips = midiEntries.mapIndexed { idx, (_, srcClip) ->
            srcClip.copy(
                id = "m2v_${idx}_${System.currentTimeMillis()}",
                name = "${srcClip.name.take(18)} Vocal",
                colorHex = color,
                notes = MidiNoteIdGenerator.ensureUnique(
                    srcClip.notes.map { n -> n.copy(lyric = n.lyric.ifBlank { "a" }) }
                )
            )
        }
        val insertPos = (midiEntries.maxOf { it.first } + 1).coerceIn(0, curProj.tracks.size)
        val defaultVb = resolveDefaultVocalVoicebank()
        val baseName = if (midiEntries.size == 1) "${midiEntries.first().second.name.take(12)} 歌声" else "Vocal ${curProj.tracks.count { it.isVocalTrack } + 1}"
        val newTrack = DemoProjectFactory.createNewVocalTrack(
            index = insertPos,
            name = baseName,
            colorHex = color,
            voicebank = defaultVb
        ).copy(clips = ClipArrangementOps.resolveNonOverlapping(emptyList(), vocalClips))
        val nextList = curProj.tracks.toMutableList().apply { add(insertPos, newTrack) }
            .mapIndexed { i, t -> t.copy(index = i) }
        commitProject(curProj.copy(tracks = nextList), fullEngineReload = true, label = "+ ${newTrack.name}")
        selectedTrackIndex = insertPos
        selectedClipId = vocalClips.firstOrNull()?.id
        checkedClipKeys = emptySet()
        statusBanner = if (settings.language == AppLanguage.ZH_CN) "已导出 ${vocalClips.size} 个片段到新歌声轨" else "Exported ${vocalClips.size} clip(s) to new Vocal track"
    }

    fun exportVocalClipsToMidiTrack(keys: Set<Pair<Int, String>>) {
        val curProj = latestProject
        if (convertingLabel != null || !canAddMoreTracks(curProj.tracks.size)) return
        val vocalEntries = keys.mapNotNull { (ti, cid) ->
            val trk = curProj.tracks.getOrNull(ti) ?: return@mapNotNull null
            val clip = trk.clips.firstOrNull { it.id == cid && !it.isAudioClip } ?: return@mapNotNull null
            ti to clip
        }.sortedBy { it.second.startBeat }
        if (vocalEntries.isEmpty()) return

        val color = TrackColorResolver.resolveNewTrackColor(settings, curProj.tracks.map { it.colorHex })
        val midiClips = vocalEntries.mapIndexed { idx, (_, srcClip) ->
            srcClip.copy(
                id = "v2m_${idx}_${System.currentTimeMillis()}",
                name = "${srcClip.name.take(18)} MIDI",
                colorHex = color,
                envelopes = srcClip.envelopes.filterNot {
                    it.param in setOf(
                        EnvelopeParamType.VOCAL_BREATH,
                        EnvelopeParamType.VOCAL_GENDER,
                        EnvelopeParamType.VOCAL_TENSION,
                        EnvelopeParamType.VOCAL_VIBRATO,
                        EnvelopeParamType.VOCAL_VIB_RATE,
                        EnvelopeParamType.VOCAL_DYNAMICS
                    )
                },
                notes = MidiNoteIdGenerator.ensureUnique(srcClip.notes.map { it.copy(lyric = "") })
            )
        }
        val insertPos = (vocalEntries.maxOf { it.first } + 1).coerceIn(0, curProj.tracks.size)
        val baseName = if (vocalEntries.size == 1) "${vocalEntries.first().second.name.take(14)} MIDI" else "Vocal→MIDI"
        val newTrack = DemoProjectFactory.createNewWavetableTrack(
            index = insertPos,
            name = baseName,
            colorHex = color
        ).copy(
            devices = listOf(DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.BUILTIN_PIANO_PLUGIN_ID, 0)),
            clips = ClipArrangementOps.resolveNonOverlapping(emptyList(), midiClips)
        )
        val nextList = curProj.tracks.toMutableList().apply { add(insertPos, newTrack) }
            .mapIndexed { i, t -> t.copy(index = i) }
        commitProject(curProj.copy(tracks = nextList), fullEngineReload = true, label = "+ ${newTrack.name}")
        selectedTrackIndex = insertPos
        selectedClipId = midiClips.firstOrNull()?.id
        checkedClipKeys = emptySet()
        statusBanner = if (settings.language == AppLanguage.ZH_CN) "已导出 ${midiClips.size} 个歌声片段到新 MIDI 轨" else "Exported ${midiClips.size} vocal clip(s) to new MIDI track"
    }

    fun convertAudioClipsToVocalTrack(
        keys: Set<Pair<Int, String>>,
        pitchAlgorithm: AudioToVocalPitchAlgorithm = AudioToVocalPitchAlgorithm.BUILTIN_YIN_VITERBI,
        lyricsAlgorithm: VocalLyricsAlgorithm = if (settings.audioToVocalAutoLyrics && settings.aiConfig.isConfigured) {
            VocalLyricsAlgorithm.CLOUD_AI_MULTIMODAL
        } else {
            VocalLyricsAlgorithm.NONE
        }
    ) {
        val curProj = latestProject
        if (convertingLabel != null || !canAddMoreTracks(curProj.tracks.size)) return
        val audioEntries = keys.mapNotNull { (ti, cid) ->
            curProj.tracks.getOrNull(ti)?.clips?.firstOrNull { it.id == cid && it.isAudioClip }?.let { ti to it }
        }.sortedBy { it.second.startBeat }
        if (audioEntries.isEmpty()) return

        val color = TrackColorResolver.resolveNewTrackColor(settings, curProj.tracks.map { it.colorHex })
        val insertPos = (audioEntries.maxOf { it.first } + 1).coerceIn(0, curProj.tracks.size)
        val defaultVb = resolveDefaultVocalVoicebank()
        val baseName = if (audioEntries.size == 1) "${audioEntries.first().second.name.take(12)} 歌声" else "Audio→歌声"
        val nowTs = System.currentTimeMillis()
        val placeholderPairs = audioEntries.mapIndexed { idx, (_, srcClip) ->
            val phId = "a2v_ph_${idx}_$nowTs"
            val ph = MidiClipModel(
                id = phId,
                name = "${srcClip.name.take(16)} Vocal",
                colorHex = color,
                startBeat = srcClip.startBeat,
                lengthBeats = srcClip.lengthBeats,
                loopLengthBeats = srcClip.lengthBeats,
                looping = false,
                muted = false,
                timeSigNumerator = srcClip.timeSigNumerator,
                timeSigDenominator = srcClip.timeSigDenominator,
                scaleEnabled = curProj.scaleEnabled,
                scaleRoot = curProj.scaleRoot,
                scaleType = curProj.scaleType,
                notes = emptyList()
            )
            srcClip to ph
        }
        val newTrack = DemoProjectFactory.createNewVocalTrack(
            index = insertPos,
            name = baseName,
            colorHex = color,
            voicebank = defaultVb
        ).copy(clips = ClipArrangementOps.resolveNonOverlapping(emptyList(), placeholderPairs.map { it.second }))
        val initialList = curProj.tracks.toMutableList().apply { add(insertPos, newTrack) }
            .mapIndexed { i, t -> t.copy(index = i) }
        commitProject(curProj.copy(tracks = initialList), fullEngineReload = true, label = "+ ${newTrack.name}")
        selectedTrackIndex = insertPos
        selectedClipId = placeholderPairs.firstOrNull()?.second?.id
        checkedClipKeys = emptySet()
        placeholderPairs.forEach { (_, ph) -> clipLoadingProgress[insertPos to ph.id] = 0.04f }

        convertingLabel = if (settings.language == AppLanguage.ZH_CN) "正在提取人声音高与演唱参数…" else "Extracting vocal pitch & expression…"
        scope.launch {
            try {
                var totalResultClips = 0
                var totalVocalNotes = 0
                val langHint = if (settings.language == AppLanguage.ZH_CN) "zh" else "auto"
                val useCloudLyrics = lyricsAlgorithm == VocalLyricsAlgorithm.CLOUD_AI_MULTIMODAL && settings.aiConfig.isConfigured
                for ((idx, pair) in placeholderPairs.withIndex()) {
                    val (srcClip, placeholder) = pair
                    val engineLyricsAlgo = if (useCloudLyrics) VocalLyricsAlgorithm.NONE else lyricsAlgorithm
                    val analysis = engine.analyzeAudioClipToVocalWithAlgorithm(
                        clip = srcClip,
                        bpm = curProj.bpm,
                        pitchAlgorithm = pitchAlgorithm,
                        lyricsAlgorithm = engineLyricsAlgo,
                        extractExpression = settings.audioToVocalExtractExpression,
                        languageHint = langHint
                    ) { frac ->
                        scope.launch {
                            val liveIdx = latestProject.tracks.indexOfFirst { t -> t.clips.any { it.id == placeholder.id } }
                            if (liveIdx >= 0) {
                                val scaled = if (useCloudLyrics) 0.05f + frac * 0.55f else 0.05f + frac * 0.90f
                                clipLoadingProgress[liveIdx to placeholder.id] = scaled.coerceIn(0.05f, 0.96f)
                            }
                        }
                    }
                    var finalNotes = analysis.notes
                    // Optional cloud multimodal AI vocal lyric transcription with phrase-windowed exact timestamps!
                    if (useCloudLyrics && finalNotes.isNotEmpty() && !srcClip.audioFilePath.isNullOrBlank()) {
                        val wavFile = File(srcClip.audioFilePath!!)
                        if (wavFile.exists()) {
                            val effBpm = if (srcClip.flexEnabled) srcClip.flexOriginalBpm.coerceIn(40.0, 240.0) else curProj.bpm.coerceIn(40.0, 240.0)
                            val secPerBeat = 60.0 / effBpm
                            val sortedForAsr = finalNotes.sortedBy { it.startBeat }

                            val asrWindows = mutableListOf<List<Int>>()
                            var curWin = mutableListOf<Int>()
                            var winStartSec = sortedForAsr.first().startBeat * secPerBeat
                            var prevEndSec = winStartSec
                            for (ni in sortedForAsr.indices) {
                                val nStartSec = sortedForAsr[ni].startBeat * secPerBeat
                                val nEndSec = (sortedForAsr[ni].startBeat + sortedForAsr[ni].durationBeats) * secPerBeat
                                if (curWin.isEmpty()) {
                                    curWin.add(ni)
                                    winStartSec = nStartSec
                                    prevEndSec = nEndSec
                                } else {
                                    val spanSec = nEndSec - winStartSec
                                    val gapSec = nStartSec - prevEndSec
                                    if (spanSec > 14.0 || curWin.size >= 40 || (spanSec > 8.0 && gapSec >= 0.45)) {
                                        asrWindows.add(curWin)
                                        curWin = mutableListOf(ni)
                                        winStartSec = nStartSec
                                        prevEndSec = nEndSec
                                    } else {
                                        curWin.add(ni)
                                        prevEndSec = maxOf(prevEndSec, nEndSec)
                                    }
                                }
                            }
                            if (curWin.isNotEmpty()) asrWindows.add(curWin)

                            val transcribedLyrics = arrayOfNulls<String>(sortedForAsr.size)
                            val dropNoiseIndices = mutableSetOf<Int>()
                            var lastAsrDiag: String? = null
                            for ((wIdx, indices) in asrWindows.withIndex()) {
                                convertingLabel = if (settings.language == AppLanguage.ZH_CN) {
                                    "正在用 AI 识别歌词 (${wIdx + 1}/${asrWindows.size})…"
                                } else {
                                    "Transcribing lyrics with AI (${wIdx + 1}/${asrWindows.size})…"
                                }
                                val liveIdx = latestProject.tracks.indexOfFirst { t -> t.clips.any { it.id == placeholder.id } }
                                if (liveIdx >= 0) {
                                    clipLoadingProgress[liveIdx to placeholder.id] =
                                        (0.62f + 0.34f * (wIdx.toFloat() / asrWindows.size.coerceAtLeast(1))).coerceIn(0.62f, 0.96f)
                                }
                                val firstNoteSec = sortedForAsr[indices.first()].startBeat * secPerBeat
                                val lastNoteEndSec = indices.maxOf { (sortedForAsr[it].startBeat + sortedForAsr[it].durationBeats) * secPerBeat }
                                val slicePadHead = 0.20
                                val sliceStartRel = (firstNoteSec - slicePadHead).coerceAtLeast(0.0)
                                val sliceStartInFile = (srcClip.audioOffsetSec + sliceStartRel).coerceAtLeast(0.0)
                                val sliceDurSec = (lastNoteEndSec - sliceStartRel + 0.35).coerceIn(1.5, 18.0)

                                val encoded = DawAiApiClient.encodeAudioSliceToMono16kWavBase64(
                                    file = wavFile,
                                    startSec = sliceStartInFile,
                                    maxSeconds = sliceDurSec
                                )
                                if (encoded != null) {
                                    val timings = indices.mapIndexed { localIdx, origIdx ->
                                        val n = sortedForAsr[origIdx]
                                        com.irideswave.engine.VocalNoteTimingHint(
                                            index = localIdx,
                                            startSec = (n.startBeat * secPerBeat - sliceStartRel).coerceAtLeast(0.0),
                                            durationSec = (n.durationBeats * secPerBeat).coerceAtLeast(0.05),
                                            midiPitch = n.pitch
                                        )
                                    }
                                    val res = DawAiApiClient.transcribeVocalLyrics(
                                        config = settings.aiConfig,
                                        audioBase64Wav = encoded.first,
                                        noteCount = indices.size,
                                        language = settings.language,
                                        noteTimings = timings
                                    )
                                    if (!res.diagnosticNote.isNullOrBlank()) {
                                        lastAsrDiag = res.diagnosticNote
                                    }
                                    val syms = res.lyrics
                                    if (!syms.isNullOrEmpty()) {
                                        indices.forEachIndexed { localIdx, origIdx ->
                                            val token = syms.getOrNull(localIdx)?.trim()
                                            if (token != null) {
                                                if (token.isEmpty()) {
                                                    dropNoiseIndices.add(origIdx)
                                                } else {
                                                    transcribedLyrics[origIdx] = token
                                                }
                                            }
                                        }
                                    } else if (!lastAsrDiag.isNullOrBlank()) {
                                        break
                                    }
                                }
                            }

                            val kept = sortedForAsr.mapIndexedNotNull { origIdx, n ->
                                if (origIdx in dropNoiseIndices && dropNoiseIndices.size < sortedForAsr.size) {
                                    null
                                } else {
                                    val lyr = transcribedLyrics[origIdx]?.ifBlank { "a" } ?: n.lyric.ifBlank { "a" }
                                    n.copy(lyric = lyr)
                                }
                            }
                            if (kept.isNotEmpty()) {
                                finalNotes = kept
                            }
                            if (!lastAsrDiag.isNullOrBlank() && transcribedLyrics.all { it == null }) {
                                statusBanner = lastAsrDiag
                            }
                        }
                    }
                    finalNotes = MidiNoteIdGenerator.ensureUnique(
                        finalNotes.map { n -> n.copy(lyric = n.lyric.ifBlank { "a" }) }
                    ).sortedBy { it.startBeat }

                    val generatedForThis = mutableListOf<MidiClipModel>()
                    if (settings.audioToVocalSplitClips && finalNotes.size > 1) {
                        val gapThresholdBeats = maxOf(0.75, 0.35 * curProj.bpm / 60.0)
                        val maxPhraseBeats = 16.0
                        val groups = mutableListOf<MutableList<MidiNoteModel>>()
                        var currentGroup = mutableListOf<MidiNoteModel>()
                        var groupStart = finalNotes.first().startBeat
                        var groupEnd = finalNotes.first().startBeat + finalNotes.first().durationBeats
                        for (n in finalNotes) {
                            val noteEnd = n.startBeat + n.durationBeats
                            if (currentGroup.isEmpty()) {
                                currentGroup.add(n)
                                groupStart = n.startBeat
                                groupEnd = noteEnd
                            } else {
                                val gap = n.startBeat - groupEnd
                                val spanIfAdded = maxOf(groupEnd, noteEnd) - groupStart
                                if (gap >= gapThresholdBeats || (spanIfAdded > maxPhraseBeats && gap >= 0.18)) {
                                    groups.add(currentGroup)
                                    currentGroup = mutableListOf(n)
                                    groupStart = n.startBeat
                                    groupEnd = noteEnd
                                } else {
                                    currentGroup.add(n)
                                    groupEnd = maxOf(groupEnd, noteEnd)
                                }
                            }
                        }
                        if (currentGroup.isNotEmpty()) groups.add(currentGroup)

                        var prevClipEndRel = 0.0
                        groups.forEachIndexed { pIdx, grp ->
                            val rawStart = (grp.first().startBeat - 0.125).coerceAtLeast(prevClipEndRel)
                            val segStart = (kotlin.math.floor(rawStart * 4.0) / 4.0).coerceAtLeast(prevClipEndRel)
                            val nextGrpStart = groups.getOrNull(pIdx + 1)?.first()?.startBeat ?: srcClip.lengthBeats
                            val rawEnd = (grp.maxOf { it.startBeat + it.durationBeats } + 0.25)
                                .coerceAtMost(nextGrpStart.coerceAtMost(srcClip.lengthBeats))
                                .coerceAtLeast(segStart + 0.5)
                            val segLen = (rawEnd - segStart).coerceAtLeast(0.5)
                            prevClipEndRel = segStart + segLen

                            val shiftedNotes = MidiNoteIdGenerator.ensureUnique(
                                grp.map { n ->
                                    n.copy(startBeat = (n.startBeat - segStart).coerceAtLeast(0.0))
                                }
                            )
                            val slicedEnvelopes = analysis.envelopes.mapNotNull { lane ->
                                val pts = lane.points.mapNotNull { pt ->
                                    if (pt.beat in segStart..(segStart + segLen)) {
                                        pt.copy(beat = (pt.beat - segStart).coerceIn(0.0, segLen))
                                    } else null
                                }
                                if (pts.isEmpty()) null else lane.copy(points = pts)
                            }
                            val clipSuffix = if (groups.size > 1) " #${pIdx + 1}" else " Vocal"
                            generatedForThis.add(
                                MidiClipModel(
                                    id = if (pIdx == 0) placeholder.id else "a2v_${idx}_${pIdx}_${System.currentTimeMillis()}",
                                    name = "${srcClip.name.take(14)}$clipSuffix",
                                    colorHex = color,
                                    startBeat = srcClip.startBeat + segStart,
                                    lengthBeats = segLen,
                                    loopLengthBeats = segLen,
                                    looping = false,
                                    muted = false,
                                    timeSigNumerator = srcClip.timeSigNumerator,
                                    timeSigDenominator = srcClip.timeSigDenominator,
                                    scaleEnabled = curProj.scaleEnabled,
                                    scaleRoot = curProj.scaleRoot,
                                    scaleType = curProj.scaleType,
                                    envelopes = slicedEnvelopes,
                                    notes = shiftedNotes
                                )
                            )
                        }
                    } else {
                        generatedForThis.add(
                            placeholder.copy(
                                envelopes = analysis.envelopes,
                                notes = finalNotes
                            )
                        )
                    }

                    val liveProj = latestProject
                    val liveIdx = liveProj.tracks.indexOfFirst { t -> t.clips.any { it.id == placeholder.id } }
                    if (liveIdx >= 0) {
                        val updatedTracks = liveProj.tracks.map { t ->
                            if (t.index != liveIdx) t else {
                                val withoutPh = t.clips.filterNot { it.id == placeholder.id }
                                t.copy(clips = ClipArrangementOps.resolveNonOverlapping(withoutPh, generatedForThis))
                            }
                        }
                        val nextProj = liveProj.copy(tracks = updatedTracks)
                        project = history.replaceCurrentWithoutHistory(nextProj)
                        engine.syncTrackClips(liveIdx, updatedTracks[liveIdx].clips)
                        if (updatedTracks[liveIdx].devices.any { it.backend == DeviceBackend.OPENUTAU_VOCAL }) {
                            engine.syncVocalTrackLyrics(nextProj, liveIdx, debounceMs = 0L)
                        }
                        if (selectedClipId == placeholder.id) {
                            selectedClipId = generatedForThis.firstOrNull()?.id
                        }
                    }
                    totalVocalNotes += finalNotes.size
                    totalResultClips += generatedForThis.size
                    clipLoadingProgress.keys.filter { it.second == placeholder.id }.forEach { clipLoadingProgress.remove(it) }
                }
                val diag = engine.lastRecognitionDiagnostic.value
                statusBanner = if (totalVocalNotes == 0) {
                    diag ?: if (settings.language == AppLanguage.ZH_CN) {
                        "未检测到有效歌声基频（音频可能音量过低或不含人声）"
                    } else {
                        "No vocal pitch detected (audio may be too quiet or instrumental)"
                    }
                } else if (!diag.isNullOrBlank()) {
                    if (settings.language == AppLanguage.ZH_CN) {
                        "已转换 $totalResultClips 个音频片段到新歌声轨 · $diag"
                    } else {
                        "Converted $totalResultClips audio clip(s) to new Vocal track · $diag"
                    }
                } else {
                    if (settings.language == AppLanguage.ZH_CN) {
                        "已转换 $totalResultClips 个音频片段到新歌声轨"
                    } else {
                        "Converted $totalResultClips audio clip(s) to new Vocal track"
                    }
                }
            } finally {
                placeholderPairs.forEach { (_, ph) ->
                    clipLoadingProgress.keys.filter { it.second == ph.id }.forEach { clipLoadingProgress.remove(it) }
                }
                convertingLabel = null
            }
        }
    }

    fun renderMidiClipsToAudioTrack(keys: Set<Pair<Int, String>>) {
        val curProj = latestProject
        if (convertingLabel != null || !canAddMoreTracks(curProj.tracks.size)) return
        val midiEntries = keys.mapNotNull { (ti, cid) ->
            val trk = curProj.tracks.getOrNull(ti) ?: return@mapNotNull null
            val clip = trk.clips.firstOrNull { it.id == cid && !it.isAudioClip } ?: return@mapNotNull null
            Triple(ti, trk, clip)
        }.sortedBy { it.third.startBeat }
        if (midiEntries.isEmpty()) return

        convertingLabel = strings.renderingMidiToAudio
        scope.launch {
            try {
                val color = TrackColorResolver.resolveNewTrackColor(
                    settings = settings,
                    existingTrackColors = curProj.tracks.map { it.colorHex }
                )
                val renderedClips = mutableListOf<MidiClipModel>()
                val outDir = File(context.filesDir, "bounced_clips").apply { mkdirs() }
                for ((idx, triple) in midiEntries.withIndex()) {
                    val (_, srcTrack, srcClip) = triple
                    val wavFile = File(outDir, "m2a_${idx}_${System.currentTimeMillis()}.wav")
                    val ok = engine.renderMidiClipToWav(curProj, srcTrack, srcClip, wavFile)
                    if (!ok || !wavFile.exists()) continue
                    val decoded = withContext(Dispatchers.IO) { engine.getOrDecodeAudio(wavFile.absolutePath) } ?: continue
                    val newId = "m2a_${idx}_${System.currentTimeMillis()}"
                    renderedClips.add(
                        MidiClipModel(
                            id = newId,
                            name = "${srcClip.name.take(18)} WAV",
                            colorHex = color,
                            startBeat = srcClip.startBeat,
                            lengthBeats = srcClip.lengthBeats,
                            loopLengthBeats = srcClip.lengthBeats,
                            looping = false,
                            muted = false,
                            audioFilePath = wavFile.absolutePath,
                            audioOffsetSec = 0.0,
                            audioDurationSec = decoded.durationSec,
                            waveformPeaks = decoded.waveformPeaks,
                            flexEnabled = true,
                            flexOriginalBpm = curProj.bpm,
                            notes = emptyList()
                        )
                    )
                }
                if (renderedClips.isEmpty()) return@launch
                val projNow = latestProject
                val insertPos = (midiEntries.maxOf { it.first } + 1).coerceIn(0, projNow.tracks.size)
                val baseName = if (midiEntries.size == 1) "${midiEntries.first().third.name.take(14)} Audio" else "MIDI→Audio"
                val newTrack = DemoProjectFactory.createNewAudioTrack(
                    index = insertPos,
                    name = baseName,
                    colorHex = color
                ).copy(
                    clips = ClipArrangementOps.resolveNonOverlapping(emptyList(), renderedClips)
                )
                val nextList = projNow.tracks.toMutableList().apply { add(insertPos, newTrack) }
                    .mapIndexed { i, t -> t.copy(index = i) }
                commitProject(projNow.copy(tracks = nextList), fullEngineReload = true, label = "+ ${newTrack.name}")
                selectedTrackIndex = insertPos
                selectedClipId = renderedClips.firstOrNull()?.id
                checkedClipKeys = emptySet()
                statusBanner = strings.midiToAudioDoneToast(renderedClips.size)
            } finally {
                convertingLabel = null
            }
        }
    }

    fun processAudioClipsToNewTrack(
        keys: Set<Pair<Int, String>>,
        algorithm: AudioProcessAlgorithm
    ) {
        val curProj = latestProject
        if (convertingLabel != null || !canAddMoreTracks(curProj.tracks.size)) return
        val audioEntries = keys.mapNotNull { (ti, cid) ->
            curProj.tracks.getOrNull(ti)?.clips?.firstOrNull { it.id == cid && it.isAudioClip }?.let { ti to it }
        }.sortedBy { it.second.startBeat }
        if (audioEntries.isEmpty()) return

        val isZhUi = settings.language == AppLanguage.ZH_CN
        val suffixTag = when (algorithm.task) {
            AudioProcessTask.DENOISE -> if (isZhUi) "去噪" else "Denoise"
            AudioProcessTask.DEREVERB -> if (isZhUi) "去混响" else "Dry"
            AudioProcessTask.VOCAL_EXTRACT -> if (isZhUi) "人声" else "Vocals"
        }
        val color = TrackColorResolver.resolveNewTrackColor(
            settings = settings,
            existingTrackColors = curProj.tracks.map { it.colorHex }
        )
        val insertPos = (audioEntries.maxOf { it.first } + 1).coerceIn(0, curProj.tracks.size)
        val baseName = if (audioEntries.size == 1) {
            "${audioEntries.first().second.name.take(12)} $suffixTag"
        } else {
            suffixTag
        }
        val nowTs = System.currentTimeMillis()
        val placeholderPairs = audioEntries.mapIndexed { idx, (_, srcClip) ->
            val newId = "ap_${idx}_$nowTs"
            val ph = MidiClipModel(
                id = newId,
                name = "${srcClip.name.take(16)} $suffixTag",
                colorHex = color,
                startBeat = srcClip.startBeat,
                lengthBeats = srcClip.lengthBeats,
                loopLengthBeats = srcClip.lengthBeats,
                looping = false,
                muted = false,
                audioFilePath = "",
                audioOffsetSec = 0.0,
                audioDurationSec = 0.0,
                waveformPeaks = emptyList(),
                flexEnabled = true,
                flexOriginalBpm = curProj.bpm,
                notes = emptyList()
            )
            srcClip to ph
        }
        val newTrack = DemoProjectFactory.createNewAudioTrack(
            index = insertPos,
            name = baseName,
            colorHex = color
        ).copy(clips = ClipArrangementOps.resolveNonOverlapping(emptyList(), placeholderPairs.map { it.second }))
        val initialTracks = curProj.tracks.toMutableList().apply { add(insertPos, newTrack) }
            .mapIndexed { i, t -> t.copy(index = i) }
        commitProject(curProj.copy(tracks = initialTracks), fullEngineReload = true, label = "+ ${newTrack.name}")
        selectedTrackIndex = insertPos
        selectedClipId = placeholderPairs.firstOrNull()?.second?.id
        checkedClipKeys = emptySet()
        placeholderPairs.forEach { (_, ph) -> clipLoadingProgress[insertPos to ph.id] = 0.04f }

        convertingLabel = strings.processingAudioLabel
        scope.launch {
            try {
                val outDir = File(context.filesDir, "bounced_clips").apply { mkdirs() }
                var okCount = 0
                var lastErr: String? = null
                for ((idx, pair) in placeholderPairs.withIndex()) {
                    val (srcClip, placeholder) = pair
                    val wavFile = File(outDir, "ap_${algorithm.name.lowercase()}_${idx}_${System.currentTimeMillis()}.wav")
                    val res = engine.processAudioClipWithAlgorithm(
                        clip = srcClip,
                        bpm = curProj.bpm,
                        algorithm = algorithm,
                        outputWavFile = wavFile
                    ) { frac ->
                        scope.launch {
                            val liveIdx = latestProject.tracks.indexOfFirst { t -> t.clips.any { it.id == placeholder.id } }
                            if (liveIdx >= 0) {
                                clipLoadingProgress[liveIdx to placeholder.id] = (0.04f + frac * 0.90f).coerceIn(0.04f, 0.96f)
                            }
                        }
                    }
                    val outWav = res.getOrNull()
                    if (outWav != null && outWav.exists()) {
                        val decoded = withContext(Dispatchers.IO) { engine.getOrDecodeAudio(outWav.absolutePath) }
                        if (decoded != null) {
                            val liveProj = latestProject
                            val liveIdx = liveProj.tracks.indexOfFirst { t -> t.clips.any { it.id == placeholder.id } }
                            if (liveIdx >= 0) {
                                val updatedTracks = liveProj.tracks.map { t ->
                                    if (t.index != liveIdx) t else {
                                        t.copy(clips = t.clips.map { c ->
                                            if (c.id == placeholder.id) {
                                                c.copy(
                                                    audioFilePath = outWav.absolutePath,
                                                    audioOffsetSec = 0.0,
                                                    audioDurationSec = decoded.durationSec,
                                                    waveformPeaks = decoded.waveformPeaks,
                                                    flexEnabled = true,
                                                    flexOriginalBpm = curProj.bpm
                                                )
                                            } else c
                                        })
                                    }
                                }
                                val nextProj = liveProj.copy(tracks = updatedTracks)
                                project = history.replaceCurrentWithoutHistory(nextProj)
                                engine.syncTrackClips(liveIdx, updatedTracks[liveIdx].clips)
                                okCount++
                            }
                        }
                    } else {
                        lastErr = res.exceptionOrNull()?.message ?: engine.lastRecognitionDiagnostic.value
                    }
                    clipLoadingProgress.keys.filter { it.second == placeholder.id }.forEach { clipLoadingProgress.remove(it) }
                }
                mediaCheckVersion++
                statusBanner = if (okCount > 0) {
                    strings.audioProcessDoneToast(okCount)
                } else {
                    lastErr ?: if (isZhUi) "音频处理失败，请检查模型是否已下载" else "Audio processing failed"
                }
            } finally {
                placeholderPairs.forEach { (_, ph) ->
                    clipLoadingProgress.keys.filter { it.second == ph.id }.forEach { clipLoadingProgress.remove(it) }
                }
                convertingLabel = null
            }
        }
    }

    fun sanitizeName(raw: String): String =
        raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "IridesWave" }

    fun toggleResourceFavorite(resourceId: String) {
        val next = if (resourceId in settings.resourceFavorites) {
            settings.resourceFavorites - resourceId
        } else {
            settings.resourceFavorites + resourceId
        }
        updateSettings(settings.copy(resourceFavorites = next))
    }

    fun setResourceFavoritesBatch(resourceIds: Collection<String>, favorite: Boolean) {
        val next = if (favorite) settings.resourceFavorites + resourceIds else settings.resourceFavorites - resourceIds.toSet()
        updateSettings(settings.copy(resourceFavorites = next))
    }

    fun setResourceCustomColor(resourceId: String, colorHex: Long?) {
        val next = settings.resourceCustomColors.toMutableMap()
        if (colorHex == null) next.remove(resourceId) else next[resourceId] = colorHex
        updateSettings(settings.copy(resourceCustomColors = next))
    }

    fun createAudioFolder(name: String, parentId: String?) {
        val validParent = parentId?.takeIf { pid -> settings.audioFolders.any { it.id == pid } }
        val fld = ProjectFolder(
            id = "afld_${System.currentTimeMillis()}_${(100..999).random()}",
            name = name.trim().ifBlank { "Folder" },
            colorHex = TrackColorResolver.resolveNewTrackColor(settings),
            parentId = validParent
        )
        updateSettings(settings.copy(audioFolders = settings.audioFolders + fld))
    }

    fun renameAudioFolder(folderId: String, newName: String) {
        val clean = newName.trim().ifBlank { return }
        updateSettings(settings.copy(audioFolders = settings.audioFolders.map { if (it.id == folderId) it.copy(name = clean) else it }))
    }

    fun updateAudioFolderColor(folderId: String, colorHex: Long) {
        updateSettings(settings.copy(audioFolders = settings.audioFolders.map { if (it.id == folderId) it.copy(colorHex = colorHex) else it }))
    }

    fun deleteAudioFolder(folderId: String) {
        val parentOfDeleted = settings.audioFolders.firstOrNull { it.id == folderId }?.parentId
        val nextFolders = settings.audioFolders
            .filterNot { it.id == folderId }
            .map { if (it.parentId == folderId) it.copy(parentId = parentOfDeleted) else it }
        val nextAssigns = settings.audioFolderAssignments.toMutableMap()
        nextAssigns.entries.forEach { entry ->
            if (entry.value == folderId) {
                if (parentOfDeleted != null) entry.setValue(parentOfDeleted) else entry.setValue("")
            }
        }
        nextAssigns.entries.removeAll { it.value.isEmpty() }
        updateSettings(settings.copy(audioFolders = nextFolders, audioFolderAssignments = nextAssigns))
    }

    fun moveAudioToFolder(audioFileNames: Collection<String>, folderId: String?) {
        val nextAssigns = settings.audioFolderAssignments.toMutableMap()
        for (fn in audioFileNames) {
            if (folderId == null) nextAssigns.remove(fn) else nextAssigns[fn] = folderId
        }
        updateSettings(settings.copy(audioFolderAssignments = nextAssigns))
    }

    fun togglePreviewAudioFile(file: File) {
        if (previewPlayingSamplePath == file.absolutePath) {
            samplePreviewPlayer.stop()
        } else if (file.exists()) {
            activePreviewInstrumentId = null
            samplePreviewPlayer.playFile(file.absolutePath, file)
        }
    }

    fun togglePreviewDeviceKey(cacheKey: String, dev: DeviceModel, label: String, accentHex: Long) {
        val cacheFile = storage.instrumentPreviewFileFor(cacheKey)
        if (previewPlayingSamplePath == cacheFile.absolutePath) {
            samplePreviewPlayer.stop()
            return
        }
        if (previewLoadingInstrumentId != null) return
        activePreviewInstrumentId = cacheKey
        if (cacheFile.exists() && cacheFile.length() > 44L) {
            samplePreviewPlayer.playFile(cacheFile.absolutePath, cacheFile)
            return
        }
        previewLoadingInstrumentId = cacheKey
        scope.launch {
            try {
                val probeTrack = TrackModel(
                    index = 0,
                    name = label,
                    colorHex = accentHex,
                    trackType = TrackType.MIDI,
                    devices = listOf(dev)
                )
                val probeProj = DawAiContextBuilder.buildInstrumentAuditionProject(probeTrack)
                val ok = withContext(Dispatchers.IO) {
                    engine.renderProjectToWav(probeProj, cacheFile, maxBeatsCap = 8.0)
                }
                if (ok && cacheFile.exists() && cacheFile.length() > 44L) {
                    samplePreviewPlayer.playFile(cacheFile.absolutePath, cacheFile)
                }
            } finally {
                previewLoadingInstrumentId = null
            }
        }
    }

    fun togglePreviewInstrument(item: ResourceItem) {
        val synthSpec = item.synthPresetId?.let { pid -> SynthPresetCatalog.allPresets.firstOrNull { it.id == pid } }
        val dev = when {
            item.vocalVoicebank != null -> DemoProjectFactory.createOpenUtauVocalDevice(0, item.vocalVoicebank!!)
            synthSpec != null -> SynthPresetCatalog.createDeviceForPreset(0, synthSpec)
            item.builtinInstrumentId == DemoProjectFactory.BUILTIN_SOUNDFONT_PLUGIN_ID -> {
                DemoProjectFactory.createSoundFontDevice(
                    slotIndex = 0,
                    bank = item.soundFontBank ?: 0,
                    program = item.soundFontProgram ?: 0,
                    displayName = item.name,
                    sourcePath = item.soundFontPath ?: ""
                )
            }
            else -> {
                val pluginId = item.builtinInstrumentId ?: DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID
                DemoProjectFactory.createBuiltinInstrumentDevice(0, pluginId, item.synthPresetIndex ?: 0)
            }
        }
        togglePreviewDeviceKey(item.id, dev, item.name, item.accentHex)
    }

    fun togglePreviewSynthPreset(spec: SynthPresetSpec) {
        val dev = SynthPresetCatalog.createDeviceForPreset(0, spec)
        togglePreviewDeviceKey("synth_${spec.id}", dev, spec.displayName(settings.language), spec.accentHex)
    }

    fun togglePreviewSoundFontPreset(spec: SoundFontPresetSpec) {
        val dev = DemoProjectFactory.createSoundFontDevice(0, spec.bank, spec.program, spec.enName)
        togglePreviewDeviceKey("sf2_${spec.id}", dev, spec.displayName(settings.language), spec.accentHex)
    }

    fun applySynthPresetOnTrack(targetTrackIdx: Int, spec: SynthPresetSpec) {
        val curProj = latestProject
        val track = curProj.tracks.getOrNull(targetTrackIdx) ?: return
        if (!track.isMidiTrack) return
        val newInst = SynthPresetCatalog.createDeviceForPreset(0, spec)
        val updated = curProj.copy(
            tracks = curProj.tracks.map { t ->
                if (t.index != targetTrackIdx) t else {
                    val fx = t.devices.filterNot { it.isInstrument || it.slotIndex == 0 }
                    t.copy(devices = (listOf(newInst) + fx).sortedBy { it.slotIndex })
                }
            }
        )
        commitProject(updated, fullEngineReload = false, label = spec.displayName(settings.language))
        engine.syncTrackDevicesInPlace(updated, targetTrackIdx)
    }

    /** Auditions one preset of an imported bank through the preview device (nothing is committed). */
    fun previewImportedSoundFontPreset(path: String, bank: Int, program: Int) {
        if (path.isBlank() || !java.io.File(path).isFile) return
        val name = com.irideswave.model.SoundFontFileReader.nameFor(path, bank, program) ?: "GM $program"
        val dev = DemoProjectFactory.createSoundFontDevice(
            slotIndex = 0,
            bank = bank,
            program = program,
            displayName = "${java.io.File(path).nameWithoutExtension} · $name",
            sourcePath = path
        )
        togglePreviewDeviceKey("sf2imp_${path.hashCode()}_${bank}_$program", dev, name, 0L)
    }

    /** Re-selects a program inside the track's existing imported bank (keeps its .sf2 path). */
    fun applySoundFontParamsOnTrack(targetTrackIdx: Int, bank: Int, program: Int) {
        val cur = latestProject
        val track = cur.tracks.getOrNull(targetTrackIdx) ?: return
        val dev = track.devices.firstOrNull {
            it.isInstrument && it.pluginId == DemoProjectFactory.BUILTIN_SOUNDFONT_PLUGIN_ID
        } ?: return
        val presetName = if (dev.sourcePath.isNotBlank()) {
            com.irideswave.model.SoundFontFileReader.nameFor(dev.sourcePath, bank, program)
        } else {
            SoundFontCatalog.findByBankProgram(bank, program).let {
                if (settings.language == AppLanguage.ZH_CN) it.zhName else it.enName
            }
        } ?: "GM $program"
        val updated = cur.copy(tracks = cur.tracks.map { t ->
            if (t.index != targetTrackIdx) t else t.copy(devices = t.devices.map { d ->
                if (d.slotIndex != dev.slotIndex) d else d.copy(
                    displayName = if (d.sourcePath.isNotBlank()) "${java.io.File(d.sourcePath).nameWithoutExtension} · $presetName" else presetName,
                    parameters = d.parameters.map { pm ->
                        when (pm.id) {
                            0 -> pm.copy(value = bank.toFloat())
                            1 -> pm.copy(value = program.toFloat())
                            else -> pm
                        }
                    }
                )
            })
        })
        commitProject(updated, fullEngineReload = false, label = presetName)
        engine.syncTrackDevicesInPlace(updated, targetTrackIdx)
    }

    /**
     * Installs a preset of a user-imported .sf2. Uses the same device factory as the bundled bank so
     * the only difference is sourcePath, which the engine resolves to its own native bank slot.
     */
    fun applyImportedSoundFont(font: ImportedSoundFont, bank: Int, program: Int) {
        val cur = latestProject
        val track = cur.tracks.getOrNull(selectedTrackIndex)?.takeIf { it.isMidiTrack }
            ?: cur.tracks.firstOrNull { it.isMidiTrack } ?: return
        val presetName = SoundFontCatalog.allPresets.firstOrNull { it.program == program && it.bank == bank }?.let {
            if (settings.language == AppLanguage.ZH_CN) it.zhName else it.enName
        } ?: "GM $program"
        val dev = DemoProjectFactory.createSoundFontDevice(
            slotIndex = 0,
            bank = bank,
            program = program,
            displayName = "${font.displayName} · $presetName",
            sourcePath = font.path
        )
        val updated = cur.copy(tracks = cur.tracks.map { t ->
            if (t.index != track.index) t else {
                val fx = t.devices.filterNot { it.isInstrument || it.slotIndex == 0 }
                t.copy(devices = sortDevicesBySlot(listOf(dev) + fx))
            }
        })
        commitProject(updated, fullEngineReload = false, label = font.displayName)
        engine.syncTrackDevicesInPlace(updated, track.index)
        selectedTrackIndex = track.index
        statusBanner = strings.resourceAppliedToast("${font.displayName} · $presetName", track.name)
    }

    fun applySoundFontPresetOnTrack(targetTrackIdx: Int, spec: SoundFontPresetSpec) {
        val curProj = latestProject
        val track = curProj.tracks.getOrNull(targetTrackIdx) ?: return
        if (!track.isMidiTrack) return
        val existingSf = track.devices.firstOrNull {
            it.isInstrument && it.pluginId == DemoProjectFactory.BUILTIN_SOUNDFONT_PLUGIN_ID
        }
        val newInst = if (existingSf != null) {
            existingSf.copy(
                displayName = spec.enName,
                parameters = existingSf.parameters.map { pm ->
                    when (pm.id) {
                        0 -> pm.copy(value = spec.bank.toFloat())
                        1 -> pm.copy(value = spec.program.toFloat())
                        else -> pm
                    }
                }
            )
        } else {
            DemoProjectFactory.createSoundFontDevice(0, spec.bank, spec.program, spec.enName)
        }
        val updated = curProj.copy(
            tracks = curProj.tracks.map { t ->
                if (t.index != targetTrackIdx) t else {
                    val fx = t.devices.filterNot { it.isInstrument || it.slotIndex == 0 }
                    t.copy(devices = (listOf(newInst) + fx).sortedBy { it.slotIndex })
                }
            }
        )
        commitProject(updated, fullEngineReload = false, label = spec.displayName(settings.language))
        if (existingSf != null) {
            engine.setDeviceParameterWithGroups(updated, targetTrackIdx, existingSf.slotIndex, 0, spec.bank.toFloat())
            engine.setDeviceParameterWithGroups(updated, targetTrackIdx, existingSf.slotIndex, 1, spec.program.toFloat())
        } else {
            engine.syncTrackDevicesInPlace(updated, targetTrackIdx)
        }
    }

    fun canDropCreateNewTrack(item: ResourceItem?): Boolean {
        if (item == null) return false
        return !item.audioFilePath.isNullOrBlank() ||
            item.builtinInstrumentId != null ||
            item.synthPresetIndex != null ||
            item.synthPresetId != null ||
            item.vocalVoicebank != null ||
            item.clapPlugin?.isInstrument == true ||
            item.lanPlugin?.isInstrument == true ||
            item.aapPlugin?.isInstrument == true
    }

    fun renameImportedAudioFile(file: File, newBaseName: String) {
        val oldPath = file.absolutePath
        val oldItemId = "audio_${file.name}"
        if (previewPlayingSamplePath == oldPath) samplePreviewPlayer.stop()
        val renamed = storage.renameImportedAudio(file, newBaseName) ?: return
        val newPath = renamed.absolutePath
        val newItemId = "audio_${renamed.name}"
        engine.renameCachedAudio(oldPath, newPath)
        importedAudioFiles = storage.listImportedAudioFiles()

        // Keep audio folder assignment, favorite & custom color attached to the renamed file
        var updatedSettings = settings
        if (updatedSettings.audioFolderAssignments.containsKey(file.name)) {
            val nextMap = updatedSettings.audioFolderAssignments.toMutableMap()
            val fld = nextMap.remove(file.name)
            if (fld != null) nextMap[renamed.name] = fld
            updatedSettings = updatedSettings.copy(audioFolderAssignments = nextMap)
        }
        if (oldItemId in updatedSettings.resourceFavorites) {
            updatedSettings = updatedSettings.copy(resourceFavorites = updatedSettings.resourceFavorites - oldItemId + newItemId)
        }
        if (updatedSettings.resourceCustomColors.containsKey(oldItemId)) {
            val nextCols = updatedSettings.resourceCustomColors.toMutableMap()
            val c = nextCols.remove(oldItemId)
            if (c != null) nextCols[newItemId] = c
            updatedSettings = updatedSettings.copy(resourceCustomColors = nextCols)
        }
        if (updatedSettings != settings) {
            updateSettings(updatedSettings)
        }

        // Remap any existing audio clips in the current project referencing the old path
        val curProj = latestProject
        val anyMatch = curProj.tracks.any { t -> t.clips.any { it.audioFilePath == oldPath } }
        if (anyMatch) {
            val updated = curProj.copy(
                tracks = curProj.tracks.map { t ->
                    t.copy(
                        clips = t.clips.map { c ->
                            if (c.audioFilePath == oldPath) c.copy(audioFilePath = newPath, name = renamed.nameWithoutExtension.take(24))
                            else c
                        }
                    )
                }
            )
            commitProject(updated, fullEngineReload = false, label = renamed.nameWithoutExtension)
        }
    }

    fun executeDeleteImportedAudioFiles(files: List<File>) {
        if (files.isEmpty()) return
        val paths = files.map { it.absolutePath }.toSet()
        if (previewPlayingSamplePath in paths) samplePreviewPlayer.stop()
        files.forEach { f ->
            storage.deleteImportedAudio(f)
            engine.removeCachedAudio(f.absolutePath)
        }
        importedAudioFiles = storage.listImportedAudioFiles()
        mediaCheckVersion++
    }

    fun deleteImportedAudioFiles(files: List<File>) {
        if (files.isEmpty()) return
        scope.launch {
            val refs = withContext(Dispatchers.IO) {
                storage.findProjectsUsingPublicAudio(files, currentProject = latestProject)
            }
            if (refs.isEmpty()) {
                executeDeleteImportedAudioFiles(files)
            } else {
                pendingPublicAudioDelete = PendingPublicAudioDeleteAudit(files = files, references = refs)
            }
        }
    }

    fun hitTrackAtRootPos(rootPos: Offset): Int? {
        // Only hit-test inside the arrangement pane: in docking mode the rack/piano pane can sit at the
        // same height to the right, and rows must never swallow drops that land on it.
        val pane = arrangementBounds
        if (pane != null && !pane.contains(rootPos)) return null
        val collapsed = latestProject.tracks
            .filter { it.isGroupTrack && it.groupCollapsed }
            .map { it.trackUid }
            .toSet()
        return trackRowBounds.entries.firstOrNull { (idx, r) ->
            val t = latestProject.tracks.getOrNull(idx)
            val isVisible = t != null && (t.isGroupTrack || t.groupId == null || t.groupId !in collapsed)
            isVisible && rootPos.x >= r.left && rootPos.y in r.top..r.bottom &&
                (pane == null || (rootPos.x <= pane.right + 0.5f))
        }?.key
    }

    fun syncTrackClipsAndVocal(nextProject: DawProjectModel, trackIdx: Int, vocalDebounceMs: Long = 380L) {
        val trk = nextProject.tracks.getOrNull(trackIdx) ?: return
        engine.syncTrackClips(trackIdx, trk.clips)
        if (trk.devices.any { it.backend == DeviceBackend.OPENUTAU_VOCAL }) {
            engine.syncVocalTrackLyrics(nextProject, trackIdx, debounceMs = vocalDebounceMs)
        }
    }

    fun updateTrackClips(trackIdx: Int, newClips: List<MidiClipModel>, recordHistory: Boolean = true, vocalDebounceMs: Long = 380L) {
        val cur = latestProject
        val next = cur.copy(
            tracks = cur.tracks.map { t ->
                if (t.index == trackIdx) t.copy(clips = newClips) else t
            }
        )
        if (recordHistory) commitProject(next) else previewProject(next)
        if (newClips.any { it.isAudioClip }) {
            scope.launch { engine.syncAudioClipMetaOrReload(trackIdx, newClips) }
        } else {
            syncTrackClipsAndVocal(next, trackIdx, vocalDebounceMs = vocalDebounceMs)
        }
    }

    fun renderPreviewInBackground(targetProject: DawProjectModel, projectFileName: String) {
        scope.launch {
            val outWav = storage.previewFileFor(projectFileName)
            engine.renderProjectToWav(targetProject, outWav, maxBeatsCap = 64.0)
            savedProjects = storage.listProjects()
        }
    }

    suspend fun saveCurrentProjectAsync(customName: String? = null, silentAutoSave: Boolean = false): SavedProjectMeta {
        val oldKey = currentProjectSessionKey
        // Snapshot live AAP plugin states & parameters before writing the bundle so reload restores exact tweaks.
        val syncedTracks = project.tracks.map { t ->
            if (t.devices.none { it.backend == DeviceBackend.REMOTE_AAP_PLUGIN }) t else {
                t.copy(
                    devices = t.devices.map { d ->
                        if (d.backend != DeviceBackend.REMOTE_AAP_PLUGIN) d else {
                            val liveParams = engine.readLiveRemoteAapParameters(t.index, d.slotIndex)
                            val stateB64 = engine.captureRemoteAapStateBase64(t.index, d.slotIndex)
                            d.copy(
                                parameters = if (liveParams.isNotEmpty()) liveParams else d.parameters,
                                aapStateBase64 = stateB64.ifBlank { d.aapStateBase64 }
                            )
                        }
                    }
                )
            }
        }
        val stamped = project.copy(
            tracks = syncedTracks,
            workTimeSeconds = project.workTimeSeconds + sessionWorkSeconds
        )
        sessionWorkSeconds = 0L
        val currentChat = toSavedAiMessages(aiMessagesByProject[oldKey].orEmpty())
        val bundle = ProjectBundle(
            project = stamped,
            aiChatHistory = currentChat,
            editHistory = history.entries(),
            editHistoryCursor = history.currentIndex
        )
        val safUri = settings.customStorageTreeUri
        val (meta, refreshedList) = withContext(Dispatchers.IO) {
            val saved = storage.saveProjectBundle(bundle, customName, customStorageTreeUri = safUri)
            val list = storage.listProjects()
            saved to list
        }
        val renamed = stamped.copy(
            name = meta.projectName,
            createdAtMs = if (stamped.createdAtMs > 0L) stamped.createdAtMs else System.currentTimeMillis()
        )
        val newKey = "${renamed.createdAtMs}_${renamed.name}"
        if (newKey != oldKey) {
            val existingMsgs = aiMessagesByProject.remove(oldKey)
            if (!existingMsgs.isNullOrEmpty()) {
                aiMessagesByProject[newKey] = existingMsgs
                persistAiSessionsAsync()
            }
            currentProjectSessionKey = newKey
        }
        project = history.replaceCurrentWithoutHistory(renamed)
        lastSavedProject = renamed
        if (silentAutoSave) {
            if (isUnsavedNewProject) {
                unsavedDraftFileName = meta.fileName
            }
        } else {
            isUnsavedNewProject = false
            unsavedDraftFileName = null
            renderPreviewInBackground(renamed, meta.fileName)
            if (settings.lastOpenedProjectFileName != meta.fileName) {
                updateSettings(settings.copy(lastOpenedProjectFileName = meta.fileName))
            }
        }
        savedProjects = refreshedList
        structureRefreshSeq++
        return meta
    }

    // Direct-to-Studio startup hydration & crash recovery check
    LaunchedEffect(Unit) {
        val rec = withContext(Dispatchers.IO) { storage.checkPendingRecovery() }
        if (rec != null) {
            pendingRecoveryInfo = rec
        }
        if (initialSettings.launchDirectlyToStudio) {
            engine.loadProject(initialProject, resetTransport = true)
            withContext(Dispatchers.IO) {
                storage.markSessionActive(initialProject.name)
            }
        }
    }

    LaunchedEffect(showFilePopover, project.name, project.editCount, structureRefreshSeq) {
        if (!showFilePopover) return@LaunchedEffect
        val snapProj = latestProject
        val key = currentProjectSessionKey
        projectStructure = withContext(Dispatchers.IO) {
            storage.inspectProjectStructure(snapProj, key)
        }
    }

    // T2: Debounced crash-recovery snapshot in Studio (writes off Main thread after 4s idle)
    LaunchedEffect(currentScreen, project.editCount) {
        if (currentScreen != AppScreen.STUDIO || project.editCount <= 0) return@LaunchedEffect
        delay(4000L)
        val snapProj = latestProject.copy(
            workTimeSeconds = latestProject.workTimeSeconds + sessionWorkSeconds
        )
        val snapBundle = ProjectBundle(
            project = snapProj,
            aiChatHistory = toSavedAiMessages(aiMessagesByProject[currentProjectSessionKey].orEmpty()),
            editHistory = history.entries(),
            editHistoryCursor = history.currentIndex
        )
        withContext(Dispatchers.IO) {
            storage.saveRecoverySnapshot(snapBundle)
        }
    }

    // Periodic Auto-Save in Studio (with spinning save indicator in TransportBar!)
    LaunchedEffect(currentScreen, settings.autoSaveEnabled, settings.autoSaveIntervalSec) {
        if (currentScreen != AppScreen.STUDIO || !settings.autoSaveEnabled) return@LaunchedEffect
        val intervalMs = settings.autoSaveIntervalSec.coerceIn(15, 1800) * 1000L
        while (true) {
            delay(intervalMs)
            if (isDirty && !isRecording && countInRemaining == 0 && exportingTracks.isEmpty() && !isSavingProject) {
                isSavingProject = true
                try {
                    saveCurrentProjectAsync(silentAutoSave = true)
                    delay(420L)
                    val ts = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
                    infoBarHint = strings.autoSavedHint(ts)
                } finally {
                    isSavingProject = false
                }
            }
        }
    }

    fun triggerManualSave() {
        if (isSavingProject) return
        scope.launch {
            isSavingProject = true
            try {
                val meta = saveCurrentProjectAsync(silentAutoSave = false)
                delay(360L)
                statusBanner = strings.fileSavedToast(meta.projectName)
            } finally {
                isSavingProject = false
            }
        }
    }

    fun appendNewTrackForItem(
        isAudio: Boolean,
        name: String,
        presetIndex: Int = 0,
        initialInstrument: DeviceModel? = null,
        isVocal: Boolean = false
    ): Int? {
        val curProj = latestProject
        if (!canAddMoreTracks(curProj.tracks.size)) return null
        val nextIdx = curProj.tracks.size
        val color = TrackColorResolver.resolveNewTrackColor(
            settings = settings,
            existingTrackColors = curProj.tracks.map { it.colorHex }
        )
        val newTrack = when {
            isAudio -> DemoProjectFactory.createNewAudioTrack(
                index = nextIdx,
                name = name.take(20),
                colorHex = color
            )
            isVocal || initialInstrument?.backend == DeviceBackend.OPENUTAU_VOCAL -> {
                val base = DemoProjectFactory.createNewVocalTrack(
                    index = nextIdx,
                    name = name.take(20),
                    colorHex = color,
                    voicebank = resolveDefaultVocalVoicebank()
                )
                if (initialInstrument != null) {
                    base.copy(devices = listOf(initialInstrument.copy(slotIndex = 0)))
                } else base
            }
            else -> {
                val base = DemoProjectFactory.createNewWavetableTrack(
                    index = nextIdx,
                    name = name.take(20),
                    colorHex = color,
                    presetIndex = presetIndex
                )
                if (initialInstrument != null) {
                    val fx = base.devices.filterNot { it.isInstrument || it.slotIndex == 0 }
                    base.copy(devices = (listOf(initialInstrument.copy(slotIndex = 0)) + fx).sortedBy { it.slotIndex })
                } else base
            }
        }
        commitProject(curProj.copy(tracks = curProj.tracks + newTrack), fullEngineReload = true, label = "+ ${newTrack.name}")
        selectedTrackIndex = nextIdx
        selectedClipId = null
        return nextIdx
    }

    // Apply a Resource Browser item (Synth preset / FX / AAP Plugin / Audio Sample) onto any target track
    fun applyResourceToTrack(item: ResourceItem, targetTrackIdx: Int) {
        val curProj = latestProject
        val track = curProj.tracks.getOrNull(targetTrackIdx) ?: return
        selectedTrackIndex = targetTrackIdx

        val synthSpec = item.synthPresetId?.let { pid -> SynthPresetCatalog.allPresets.firstOrNull { it.id == pid } }
        when {
            synthSpec != null -> {
                val newInst = SynthPresetCatalog.createDeviceForPreset(0, synthSpec)
                if (!track.isMidiTrack) {
                    val newIdx = appendNewTrackForItem(isAudio = false, name = item.name) ?: return
                    val projNow = latestProject
                    val updated = projNow.copy(
                        tracks = projNow.tracks.map { t ->
                            if (t.index != newIdx) t else {
                                val fx = t.devices.filterNot { it.isInstrument || it.slotIndex == 0 }
                                t.copy(devices = (listOf(newInst) + fx).sortedBy { it.slotIndex })
                            }
                        }
                    )
                    commitProject(updated, fullEngineReload = false, label = "+ ${item.name}")
                    engine.syncTrackDevicesInPlace(updated, newIdx)
                    statusBanner = strings.resourceAppliedToast(item.name, item.name.take(20))
                    return
                }
                val updated = curProj.copy(
                    tracks = curProj.tracks.map { t ->
                        if (t.index != targetTrackIdx) t else {
                            val fx = t.devices.filterNot { it.isInstrument || it.slotIndex == 0 }
                            t.copy(devices = (listOf(newInst) + fx).sortedBy { it.slotIndex })
                        }
                    }
                )
                commitProject(updated, fullEngineReload = false, label = item.name)
                engine.syncTrackDevicesInPlace(updated, targetTrackIdx)
                statusBanner = strings.resourceAppliedToast(item.name, track.name)
            }

            item.synthPresetIndex != null -> {
                if (!track.isMidiTrack) {
                    val newIdx = appendNewTrackForItem(isAudio = false, name = item.name, presetIndex = item.synthPresetIndex!!)
                    if (newIdx != null) {
                        statusBanner = strings.resourceAppliedToast(item.name, item.name.take(20))
                    }
                    return
                }
                val preset = item.synthPresetIndex!!
                val newInst = DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, preset)
                val updated = curProj.copy(
                    tracks = curProj.tracks.map { t ->
                        if (t.index != targetTrackIdx) t else {
                            val fx = t.devices.filterNot { it.isInstrument || it.slotIndex == 0 }
                            t.copy(devices = (listOf(newInst) + fx).sortedBy { it.slotIndex })
                        }
                    }
                )
                commitProject(updated, fullEngineReload = false, label = item.name)
                engine.syncTrackDevicesInPlace(updated, targetTrackIdx)
                statusBanner = strings.resourceAppliedToast(item.name, track.name)
            }

            item.builtinInstrumentId != null -> {
                val instId = item.builtinInstrumentId!!
                val newInst = if (instId == DemoProjectFactory.BUILTIN_SOUNDFONT_PLUGIN_ID) {
                    DemoProjectFactory.createSoundFontDevice(
                        slotIndex = 0,
                        bank = item.soundFontBank ?: 0,
                        program = item.soundFontProgram ?: 0,
                        displayName = item.name,
                        sourcePath = item.soundFontPath ?: ""
                    )
                } else {
                    DemoProjectFactory.createBuiltinInstrumentDevice(0, instId, 0)
                }
                if (!track.isMidiTrack) {
                    val newIdx = appendNewTrackForItem(isAudio = false, name = item.name) ?: return
                    val projNow = latestProject
                    val updated = projNow.copy(
                        tracks = projNow.tracks.map { t ->
                            if (t.index != newIdx) t else {
                                val fx = t.devices.filterNot { it.isInstrument || it.slotIndex == 0 }
                                t.copy(devices = (listOf(newInst) + fx).sortedBy { it.slotIndex })
                            }
                        }
                    )
                    commitProject(updated, fullEngineReload = false, label = "+ ${item.name}")
                    engine.syncTrackDevicesInPlace(updated, newIdx)
                    statusBanner = strings.resourceAppliedToast(item.name, item.name.take(20))
                    return
                }
                val updated = curProj.copy(
                    tracks = curProj.tracks.map { t ->
                        if (t.index != targetTrackIdx) t else {
                            val fx = t.devices.filterNot { it.isInstrument || it.slotIndex == 0 }
                            t.copy(devices = (listOf(newInst) + fx).sortedBy { it.slotIndex })
                        }
                    }
                )
                commitProject(updated, fullEngineReload = false, label = item.name)
                engine.syncTrackDevicesInPlace(updated, targetTrackIdx)
                statusBanner = strings.resourceAppliedToast(item.name, track.name)
            }

            item.fxPluginId != null -> {
                addBuiltinFxToTrack(targetTrackIdx, item.fxPluginId!!, item.fxPresetParams, item.fxPresetName)
            }

            item.fxDelayAmount != null || item.fxReverbAmount != null -> {
                val delayAmt = item.fxDelayAmount ?: track.sendDelay
                val reverbAmt = item.fxReverbAmount ?: track.sendReverb
                val updated = curProj.copy(
                    tracks = curProj.tracks.map { t ->
                        if (t.index != targetTrackIdx) t else t.copy(sendDelay = delayAmt, sendReverb = reverbAmt)
                    }
                )
                engine.syncAllTrackMixers(updated)
                commitProject(updated, label = item.name)
                statusBanner = strings.resourceAppliedToast(item.name, track.name)
            }

            item.aapPlugin != null -> {
                val plugin = item.aapPlugin!!
                if (plugin.isInstrument && !track.isMidiTrack) {
                    // Instruments belong on MIDI tracks -> auto-create a new MIDI track!
                    val newIdx = appendNewTrackForItem(isAudio = false, name = plugin.displayName) ?: return
                    scope.launch {
                        pluginApplyBusyLabel = if (settings.language == AppLanguage.ZH_CN) "正在加载插件：${plugin.displayName}…" else "Loading plugin: ${plugin.displayName}…"
                        try {
                            val params = engine.mountRemoteAapPlugin(newIdx, 0, plugin)
                            if (params != null) {
                                val newDev = DeviceModel(
                                    slotIndex = 0,
                                    pluginId = plugin.pluginId,
                                    packageName = plugin.packageName,
                                    displayName = plugin.displayName,
                                    isInstrument = true,
                                    backend = DeviceBackend.REMOTE_AAP_PLUGIN,
                                    hasNativeGui = plugin.hasGui,
                                    parameters = params
                                )
                                commitProject(
                                    latestProject.copy(
                                        tracks = latestProject.tracks.map { t ->
                                            if (t.index != newIdx) t else t.copy(
                                                devices = listOf(newDev) + t.devices.filterNot { it.isInstrument }
                                            )
                                        }
                                    ),
                                    label = "+ ${plugin.displayName}"
                                )
                                loadAapPresetsForSlot(newIdx, 0, plugin.pluginId, forceRefresh = true)
                                statusBanner = strings.resourceAppliedToast(plugin.displayName, plugin.displayName)
                            }
                        } finally {
                            pluginApplyBusyLabel = null
                        }
                    }
                    return
                }
                val usedSlots = track.devices.map { it.slotIndex }.toSet()
                val targetSlot = if (plugin.isInstrument) {
                    0
                } else {
                    val start = if (track.devices.any { it.isInstrument } || track.isMidiTrack) 1 else 0
                    (start..7).firstOrNull { it !in usedSlots } ?: return
                }
                scope.launch {
                    pluginApplyBusyLabel = if (settings.language == AppLanguage.ZH_CN) "正在加载插件：${plugin.displayName}…" else "Loading plugin: ${plugin.displayName}…"
                    try {
                        val params = engine.mountRemoteAapPlugin(targetTrackIdx, targetSlot, plugin)
                        if (params != null) {
                            val newDev = DeviceModel(
                                slotIndex = targetSlot,
                                pluginId = plugin.pluginId,
                                packageName = plugin.packageName,
                                displayName = plugin.displayName,
                                isInstrument = plugin.isInstrument,
                                backend = DeviceBackend.REMOTE_AAP_PLUGIN,
                                hasNativeGui = plugin.hasGui,
                                parameters = params
                            )
                            commitProject(
                                latestProject.copy(
                                    tracks = latestProject.tracks.map { t ->
                                        if (t.index != targetTrackIdx) t else {
                                            val cleaned = if (plugin.isInstrument) {
                                                t.devices.filterNot { it.isInstrument || it.slotIndex == 0 }
                                            } else {
                                                t.devices.filterNot { it.slotIndex == targetSlot }
                                            }
                                            t.copy(devices = (cleaned + newDev).sortedBy { it.slotIndex })
                                        }
                                    }
                                ),
                                label = "+ ${plugin.displayName}"
                            )
                            loadAapPresetsForSlot(targetTrackIdx, targetSlot, plugin.pluginId, forceRefresh = true)
                            statusBanner = strings.resourceAppliedToast(plugin.displayName, track.name)
                        }
                    } finally {
                        pluginApplyBusyLabel = null
                    }
                }
            }

            item.vocalVoicebank != null -> {
                val vb = item.vocalVoicebank!!
                val newInst = DemoProjectFactory.createOpenUtauVocalDevice(0, vb)
                mountingVoicebankLabel = vb.name
                try {
                    // Strict TrackType.VOCAL isolation: voicebanks only mount on Vocal tracks;
                    // applying a voicebank onto MIDI/Audio/Group automatically creates a dedicated Vocal track!
                    if (!track.isVocalTrack) {
                        val newIdx = appendNewTrackForItem(
                            isAudio = false,
                            name = vb.name,
                            initialInstrument = newInst,
                            isVocal = true
                        ) ?: return
                        selectedTrackIndex = newIdx
                        statusBanner = strings.resourceAppliedToast(vb.name, vb.name.take(20))
                        return
                    }
                    val projNow = latestProject
                    val updated = projNow.copy(
                        tracks = projNow.tracks.map { t ->
                            if (t.index != targetTrackIdx) t else {
                                val fx = t.devices.filterNot { it.isInstrument || it.slotIndex == 0 }
                                t.copy(devices = (listOf(newInst) + fx).sortedBy { it.slotIndex })
                            }
                        }
                    )
                    commitProject(updated, fullEngineReload = false, label = vb.name)
                    engine.syncTrackDevicesInPlace(updated, targetTrackIdx)
                    selectedTrackIndex = targetTrackIdx
                    statusBanner = strings.resourceAppliedToast(vb.name, updated.tracks.getOrNull(targetTrackIdx)?.name ?: vb.name)
                } finally {
                    scope.launch {
                        delay(260L)
                        if (mountingVoicebankLabel == vb.name) mountingVoicebankLabel = null
                    }
                }
            }

            item.clapPlugin != null -> {
                val clap = item.clapPlugin!!
                val resolvedIdx = if (clap.isInstrument && !track.isMidiTrack) {
                    appendNewTrackForItem(isAudio = false, name = clap.displayName) ?: return
                } else targetTrackIdx
                val targetTrk = latestProject.tracks.getOrNull(resolvedIdx) ?: return
                val usedSlots = targetTrk.devices.map { it.slotIndex }.toSet()
                val targetSlot = if (clap.isInstrument) 0 else {
                    val start = if (targetTrk.devices.any { it.isInstrument } || targetTrk.isMidiTrack) 1 else 0
                    (start..7).firstOrNull { it !in usedSlots } ?: return
                }
                scope.launch {
                    pluginApplyBusyLabel = if (settings.language == AppLanguage.ZH_CN) "正在加载插件：${clap.displayName}…" else "Loading plugin: ${clap.displayName}…"
                    try {
                        val params = engine.mountLocalClapPlugin(resolvedIdx, targetSlot, clap)
                        if (params != null) {
                            val newDev = DeviceModel(
                                slotIndex = targetSlot,
                                pluginId = clap.pluginId,
                                sourcePath = clap.filePath,
                                displayName = clap.displayName,
                                isInstrument = clap.isInstrument,
                                backend = DeviceBackend.LOCAL_CLAP_PLUGIN,
                                parameters = params
                            )
                            commitProject(
                                latestProject.copy(
                                    tracks = latestProject.tracks.map { t ->
                                        if (t.index != resolvedIdx) t else {
                                            val cleaned = if (clap.isInstrument) {
                                                t.devices.filterNot { it.isInstrument || it.slotIndex == 0 }
                                            } else {
                                                t.devices.filterNot { it.slotIndex == targetSlot }
                                            }
                                            t.copy(devices = (cleaned + newDev).sortedBy { it.slotIndex })
                                        }
                                    }
                                ),
                                label = "+ ${clap.displayName}"
                            )
                            selectedTrackIndex = resolvedIdx
                            statusBanner = strings.resourceAppliedToast(clap.displayName, targetTrk.name)
                        } else {
                            statusBanner = if (settings.language == AppLanguage.ZH_CN) "CLAP 插件加载失败" else "Failed to load CLAP plugin"
                        }
                    } finally {
                        pluginApplyBusyLabel = null
                    }
                }
            }

            item.lanPlugin != null -> {
                val lan = item.lanPlugin!!
                val resolvedIdx = if (lan.isInstrument && !track.isMidiTrack) {
                    appendNewTrackForItem(isAudio = false, name = lan.displayName) ?: return
                } else targetTrackIdx
                val targetTrk = latestProject.tracks.getOrNull(resolvedIdx) ?: return
                val usedSlots = targetTrk.devices.map { it.slotIndex }.toSet()
                val targetSlot = if (lan.isInstrument) 0 else {
                    val start = if (targetTrk.devices.any { it.isInstrument } || targetTrk.isMidiTrack) 1 else 0
                    (start..7).firstOrNull { it !in usedSlots } ?: return
                }
                scope.launch {
                    statusBanner = if (settings.language == AppLanguage.ZH_CN) "正在桥接电脑插件 ${lan.displayName}…" else "Bridging PC plugin ${lan.displayName}…"
                    val params = engine.mountRemoteLanPlugin(resolvedIdx, targetSlot, lan)
                    if (params != null) {
                        val newDev = DeviceModel(
                            slotIndex = targetSlot,
                            pluginId = lan.pluginId,
                            sourcePath = "${lan.serverHost}:${lan.serverPort}",
                            displayName = lan.displayName,
                            isInstrument = lan.isInstrument,
                            backend = DeviceBackend.REMOTE_LAN_BRIDGE,
                            hasNativeGui = lan.hasGui,
                            parameters = params
                        )
                        commitProject(
                            latestProject.copy(
                                tracks = latestProject.tracks.map { t ->
                                    if (t.index != resolvedIdx) t else {
                                        val cleaned = if (lan.isInstrument) {
                                            t.devices.filterNot { it.isInstrument || it.slotIndex == 0 }
                                        } else {
                                            t.devices.filterNot { it.slotIndex == targetSlot }
                                        }
                                        t.copy(devices = (cleaned + newDev).sortedBy { it.slotIndex })
                                    }
                                }
                            ),
                            label = "+ PC ${lan.displayName}"
                        )
                        selectedTrackIndex = resolvedIdx
                        statusBanner = strings.resourceAppliedToast(lan.displayName, targetTrk.name)
                    } else {
                        statusBanner = if (settings.language == AppLanguage.ZH_CN) {
                            "连接电脑插件失败，请确认 IridesBridgeServer 正在运行"
                        } else {
                            "PC Bridge failed. Check IridesBridgeServer is running."
                        }
                    }
                }
            }

            !item.audioFilePath.isNullOrBlank() -> {
                val resolvedTrackIdx = if (track.isAudioTrack) {
                    targetTrackIdx
                } else {
                    // Strict Audio/MIDI independence: audio samples always go onto an Audio track!
                    appendNewTrackForItem(isAudio = true, name = item.name) ?: return
                }
                val path = item.audioFilePath!!
                scope.launch {
                    val probedSec = withContext(Dispatchers.IO) {
                        engine.probeAudioDurationSec(File(path))
                    }
                    val projNow = latestProject
                    val tNow = projNow.tracks.getOrNull(resolvedTrackIdx) ?: return@launch
                    val startBeat = tNow.clips.maxOfOrNull { it.endBeat } ?: 0.0
                    val initLenBeats = probedSec?.let { (it * projNow.bpm / 60.0).coerceAtLeast(1.0) } ?: 8.0
                    val clipId = "audio_${resolvedTrackIdx}_${System.currentTimeMillis()}"
                    val placeholderClip = MidiClipModel(
                        id = clipId,
                        name = item.name.take(24),
                        colorHex = tNow.colorHex,
                        startBeat = startBeat,
                        lengthBeats = initLenBeats,
                        loopLengthBeats = initLenBeats,
                        looping = false,
                        muted = false,
                        audioFilePath = path,
                        audioOffsetSec = 0.0,
                        audioDurationSec = probedSec ?: 0.0,
                        waveformPeaks = emptyList(),
                        notes = emptyList()
                    )
                    val resolvedInit = ClipArrangementOps.resolveNonOverlapping(tNow.clips, listOf(placeholderClip))
                    updateTrackClips(resolvedTrackIdx, resolvedInit, recordHistory = true)
                    selectedTrackIndex = resolvedTrackIdx
                    selectedClipId = clipId
                    clipLoadingProgress[resolvedTrackIdx to clipId] = 0.06f

                    try {
                        val decoded = withContext(Dispatchers.IO) {
                            engine.getOrDecodeAudio(path) { frac ->
                                scope.launch {
                                    val liveIdx = latestProject.tracks.indexOfFirst { tr -> tr.clips.any { it.id == clipId } }
                                    if (liveIdx >= 0) {
                                        clipLoadingProgress[liveIdx to clipId] = (0.08f + frac * 0.88f).coerceIn(0.08f, 0.96f)
                                    }
                                }
                            }
                        }
                        val liveProj = latestProject
                        val liveIdx = liveProj.tracks.indexOfFirst { tr -> tr.clips.any { it.id == clipId } }
                        if (decoded != null && liveIdx >= 0) {
                            val durBeats = (decoded.durationSec * liveProj.bpm / 60.0).coerceAtLeast(1.0)
                            val updatedTracks = liveProj.tracks.map { tr ->
                                if (tr.index != liveIdx) tr else {
                                    val resizedClips = tr.clips.map { c ->
                                        if (c.id == clipId) c.copy(
                                            lengthBeats = durBeats,
                                            loopLengthBeats = durBeats,
                                            audioDurationSec = decoded.durationSec,
                                            waveformPeaks = decoded.waveformPeaks
                                        ) else c
                                    }
                                    val targetClip = resizedClips.firstOrNull { it.id == clipId }
                                    val others = resizedClips.filterNot { it.id == clipId }
                                    tr.copy(
                                        clips = if (targetClip != null) ClipArrangementOps.resolveNonOverlapping(others, listOf(targetClip)) else resizedClips
                                    )
                                }
                            }
                            val nextProj = liveProj.copy(tracks = updatedTracks)
                            project = history.replaceCurrentWithoutHistory(nextProj)
                            engine.syncAudioClipMetaOrReload(liveIdx, updatedTracks[liveIdx].clips)
                            statusBanner = strings.resourceAppliedToast(item.name, updatedTracks[liveIdx].name)
                        }
                    } finally {
                        clipLoadingProgress.keys.filter { it.second == clipId }.forEach { clipLoadingProgress.remove(it) }
                        mediaCheckVersion++
                    }
                }
            }
        }
    }

    fun createTrackWithResource(item: ResourceItem) {
        val isAudioItem = !item.audioFilePath.isNullOrBlank()
        // Direct atomic track creation for OpenUtau voicebanks, Synth presets, and Built-in instruments
        // (eliminates any transient Wavetable synth sound when dragging a voicebank or instrument!)
        val directVocal = item.vocalVoicebank
        if (directVocal != null) {
            mountingVoicebankLabel = directVocal.name
            val vocalDev = DemoProjectFactory.createOpenUtauVocalDevice(0, directVocal)
            val newIdx = appendNewTrackForItem(
                isAudio = false,
                name = directVocal.name,
                initialInstrument = vocalDev
            )
            scope.launch {
                delay(280L)
                if (mountingVoicebankLabel == directVocal.name) mountingVoicebankLabel = null
            }
            if (newIdx != null) {
                statusBanner = strings.resourceAppliedToast(directVocal.name, directVocal.name.take(20))
            }
            return
        }
        val directSynthSpec = item.synthPresetId?.let { pid -> SynthPresetCatalog.allPresets.firstOrNull { it.id == pid } }
        if (directSynthSpec != null) {
            val instDev = SynthPresetCatalog.createDeviceForPreset(0, directSynthSpec)
            val newIdx = appendNewTrackForItem(
                isAudio = false,
                name = item.name,
                initialInstrument = instDev
            )
            if (newIdx != null) {
                statusBanner = strings.resourceAppliedToast(item.name, item.name.take(20))
            }
            return
        }
        if (item.builtinInstrumentId != null) {
            val instId = item.builtinInstrumentId!!
            val instDev = if (instId == DemoProjectFactory.BUILTIN_SOUNDFONT_PLUGIN_ID) {
                DemoProjectFactory.createSoundFontDevice(
                    slotIndex = 0,
                    bank = item.soundFontBank ?: 0,
                    program = item.soundFontProgram ?: 0,
                    displayName = item.name,
                    sourcePath = item.soundFontPath ?: ""
                )
            } else {
                DemoProjectFactory.createBuiltinInstrumentDevice(0, instId, 0)
            }
            val newIdx = appendNewTrackForItem(
                isAudio = false,
                name = item.name,
                initialInstrument = instDev
            )
            if (newIdx != null) {
                statusBanner = strings.resourceAppliedToast(item.name, item.name.take(20))
            }
            return
        }
        val newIdx = appendNewTrackForItem(
            isAudio = isAudioItem,
            name = item.name,
            presetIndex = item.synthPresetIndex ?: (latestProject.tracks.size % 5)
        ) ?: return
        if (item.fxPluginId != null || item.aapPlugin != null || item.clapPlugin != null || item.lanPlugin != null || isAudioItem) {
            applyResourceToTrack(item, newIdx)
        } else {
            statusBanner = strings.resourceAppliedToast(item.name, item.name.take(20))
        }
    }

    fun cancelCountIn() {
        countInJob?.cancel()
        countInJob = null
        countInRemaining = 0
    }

    /**
     * Resolves BOTH an Audio recording target AND a MIDI recording target simultaneously!
     *  - If an Audio track AND a MIDI track are armed, BOTH record at the same time!
     *  - If only one type is armed, records that armed track.
     *  - If none is armed, falls back cleanly to the currently selected track.
     */
    fun resolveSimultaneousRecordTargets(): Pair<TrackModel?, TrackModel?> {
        val cur = latestProject
        val armedAudio = cur.tracks.firstOrNull { it.armed && it.isAudioTrack }
        val armedMidi = cur.tracks.firstOrNull { it.armed && it.acceptsNoteClips }
        if (armedAudio != null || armedMidi != null) {
            return armedAudio to armedMidi
        }
        val sel = cur.tracks.getOrNull(safeTrackIdx)?.takeUnless { it.isGroupTrack }
            ?: cur.tracks.firstOrNull { !it.isGroupTrack }
        return if (sel?.isAudioTrack == true) (sel to null) else (null to sel)
    }

    fun rebuildLiveRecordingPreviews(beatPos: Double) {
        val list = mutableListOf<ActiveRecordingPreview>()
        val audioIdx = recordingAudioTrackIndex
        if (isAudioRecording && audioIdx != null) {
            // Single atomic snapshot: peaks, their per-entry time window AND the written duration
            // always come from the same instant, so the waveform can never time-warp.
            val live = micRecorder.getLiveWaveform()
            val bpmNow = latestProject.bpm.coerceIn(20.0, 400.0)
            val secPerBeat = 60.0 / bpmNow
            // Latency compensation is baked into frame 0 of the WAV via leading silence frames,
            // so the preview clip aligns directly to the exact armed beat shared with MidiRecorder.
            val previewStartBeat = audioRecStartBeat
            val writtenBeats = live.durationSec / secPerBeat
            // Box width uses the hardware "captured so far" position so its right edge tracks the
            // playhead continuously instead of stepping once per read block. Only the box is driven
            // by it — the waveform itself is drawn at absolute time, so it cannot start wobbling.
            val availableBeats = micRecorder.getCapturedAvailableSec() / secPerBeat
            val spanBeats = maxOf(writtenBeats, availableBeats)
            list.add(
                ActiveRecordingPreview(
                    trackIndex = audioIdx,
                    startBeat = previewStartBeat,
                    currentEndBeat = previewStartBeat + spanBeats,
                    notes = emptyList(),
                    isAudioRecording = true,
                    waveformPeaks = live.peaks,
                    waveformPeakBucketSec = live.bucketSec
                )
            )
        }
        if (isMidiRecording && recorder.isRecording) {
            recorder.updatePlayhead(beatPos)?.let { list.add(it) }
        }
        recordingPreviews = list
    }

    fun stopRecordingAndCommit() {
        cancelCountIn()
        if (!isRecording) return
        engine.setRecordingActive(false)
        val stopBeat = engine.getLiveBeatPosition()

        val wasAudio = isAudioRecording
        val wasMidi = isMidiRecording
        val audioIdx = recordingAudioTrackIndex
        val midiIdx = recordingMidiTrackIndex

        isRecording = false
        isAudioRecording = false
        isMidiRecording = false
        recordingAudioTrackIndex = null
        recordingMidiTrackIndex = null
        recordingPreviews = emptyList()

        // 1. Finalize MIDI recording immediately (if active)
        var savedMidiNotes = -1
        if (wasMidi && midiIdx != null) {
            val midiTrack = latestProject.tracks.getOrNull(midiIdx)
            val rawClip = if (midiTrack != null && midiTrack.acceptsNoteClips) {
                recorder.stopAndFinalize(
                    endBeat = stopBeat,
                    clipId = "rec_${midiIdx}_${System.currentTimeMillis()}",
                    clipName = "Rec #${midiTrack.clips.size + 1}",
                    colorHex = midiTrack.colorHex
                )
            } else {
                recorder.cancel()
                null
            }
            if (rawClip != null && midiTrack != null) {
                val stampedClip = rawClip.copy(
                    looping = settings.newClipLoopByDefault,
                    timeSigNumerator = latestProject.timeSigNumerator,
                    timeSigDenominator = latestProject.timeSigDenominator,
                    scaleEnabled = latestProject.scaleEnabled,
                    scaleRoot = latestProject.scaleRoot,
                    scaleType = latestProject.scaleType
                )
                if (settings.recordOverdub) {
                    val (mergedList, activeId) = ClipArrangementOps.overdubMergeClip(midiTrack.clips, stampedClip)
                    updateTrackClips(midiIdx, mergedList, recordHistory = true)
                    selectedTrackIndex = midiIdx
                    selectedClipId = activeId
                } else {
                    val resolved = ClipArrangementOps.resolveNonOverlapping(midiTrack.clips, listOf(stampedClip))
                    updateTrackClips(midiIdx, resolved, recordHistory = true)
                    selectedTrackIndex = midiIdx
                    selectedClipId = stampedClip.id
                }
                savedMidiNotes = stampedClip.notes.size
            }
        } else if (recorder.isRecording) {
            recorder.cancel()
        }

        // 2. Finalize Microphone Audio recording asynchronously (if active)
        if (wasAudio && audioIdx != null) {
            val recorded = micRecorder.stop()
            val midiCountSnapshot = savedMidiNotes
            if (recorded != null) {
                scope.launch {
                    isApplyingAudioEdit = true
                    val decoded = withContext(Dispatchers.IO) { engine.decodeAndCacheAudio(recorded.file) }
                    importedAudioFiles = storage.listImportedAudioFiles()
                    if (decoded != null) {
                        val curProj = latestProject
                        val trkNow = curProj.tracks.getOrNull(audioIdx)
                        if (trkNow != null && trkNow.isAudioTrack) {
                            val durBeats = (decoded.durationSec * curProj.bpm / 60.0).coerceAtLeast(0.5)
                            val clipId = "mic_${audioIdx}_${System.currentTimeMillis()}"
                            val audioClip = MidiClipModel(
                                id = clipId,
                                name = "Mic #${trkNow.clips.size + 1}",
                                colorHex = trkNow.colorHex,
                                startBeat = recorded.startBeat.coerceAtLeast(0.0),
                                lengthBeats = durBeats,
                                loopLengthBeats = durBeats,
                                looping = false,
                                muted = false,
                                audioFilePath = recorded.file.absolutePath,
                                audioOffsetSec = 0.0,
                                audioDurationSec = decoded.durationSec,
                                waveformPeaks = decoded.waveformPeaks.ifEmpty { recorded.waveformPeaks },
                                notes = emptyList()
                            )
                            val resolved = ClipArrangementOps.resolveNonOverlapping(trkNow.clips, listOf(audioClip))
                            val nextProj = curProj.copy(
                                tracks = curProj.tracks.map { t ->
                                    if (t.index == audioIdx) t.copy(clips = resolved) else t
                                }
                            )
                            commitProject(nextProj, label = if (midiCountSnapshot >= 0) "Mic + MIDI Rec" else "Mic Rec")
                            engine.syncTrackClipsAsync(audioIdx, resolved)
                            if (midiCountSnapshot < 0) {
                                selectedTrackIndex = audioIdx
                                selectedClipId = clipId
                                statusBanner = strings.importDoneToast(audioClip.name)
                            } else {
                                statusBanner = strings.recordDualSavedToast(midiCountSnapshot)
                            }
                        }
                    }
                    isApplyingAudioEdit = false
                }
            }
        } else if (savedMidiNotes >= 0) {
            statusBanner = strings.recordSavedToast(savedMidiNotes)
        }
    }

    fun beginActualRecording() {
        val (audioTarget, midiTarget) = resolveSimultaneousRecordTargets()
        if (audioTarget == null && midiTarget == null) return
        val startB = engine.getLiveBeatPosition()

        var audioStarted = false
        var midiStarted = false

        if (audioTarget != null) {
            val destFile = File(File(context.filesDir, "audio").apply { mkdirs() }, "mic_${System.currentTimeMillis()}.wav")
            val prefDev = AudioDeviceCatalog.findInputDeviceInfo(context, settings.audioInputDeviceId)
            val prefOutDev = AudioDeviceCatalog.findOutputDeviceInfo(context, settings.audioOutputDeviceId)
            audioStarted = micRecorder.start(
                trackIndex = audioTarget.index,
                startBeat = startB,
                destFile = destFile,
                preferredDevice = prefDev,
                channelMode = settings.audioInputChannelMode,
                monitorPlayback = settings.recordAudioMonitorEnabled,
                preferredOutputDevice = prefOutDev
            )
            if (audioStarted) {
                audioRecStartBeat = startB
                recordingAudioTrackIndex = audioTarget.index
                isAudioRecording = true
            } else {
                statusBanner = strings.micPermissionDenied
            }
        }

        if (midiTarget != null) {
            recorder.start(
                trackIndex = midiTarget.index,
                startBeat = startB,
                quantizeBeats = 0.0,
                beatsPerBar = latestProject.beatsPerBar
            )
            recordingMidiTrackIndex = midiTarget.index
            isMidiRecording = true
            midiStarted = true
        }

        if (!audioStarted && !midiStarted) return
        engine.setRecordingActive(true)
        isRecording = true
        rebuildLiveRecordingPreviews(startB)
        if (!engine.telemetry.value.playing) engine.play()
    }

    fun startRecordingWithCountIn() {
        val countBeats = settings.countInBeats.coerceIn(0, 16)
        // "Skip count-in when already playing": punch in immediately while the transport runs.
        val punchInNow = settings.skipCountInWhenPlaying && isPlaying
        if (countBeats <= 0 || punchInNow) {
            beginActualRecording()
            return
        }
        cancelCountIn()
        val sndType = settings.countInSoundType
        val beatMs = (60_000.0 / project.bpm.coerceIn(40.0, 240.0)).toLong().coerceAtLeast(220L)
        val meterNum = project.timeSigNumerator.coerceIn(1, 16)
        countInJob = scope.launch {
            for (i in 0 until countBeats) {
                countInRemaining = countBeats - i
                val accented = (i % meterNum == 0)
                CountInSoundPlayer.playBeatTone(sndType, accented)
                delay(beatMs)
            }
            countInRemaining = 0
            countInJob = null
            beginActualRecording()
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            startRecordingWithCountIn()
        } else {
            statusBanner = strings.micPermissionDenied
        }
    }

    fun startRecording() {
        val (audioTarget, midiTarget) = resolveSimultaneousRecordTargets()
        if (audioTarget == null && midiTarget == null) return
        if (audioTarget != null) {
            val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (!hasPerm) {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                return
            }
        }
        startRecordingWithCountIn()
    }

    fun toggleRecording() {
        if (countInRemaining > 0) {
            cancelCountIn()
        } else if (isRecording) {
            stopRecordingAndCommit()
        } else {
            startRecording()
        }
    }

    fun openProjectBundleInStudio(
        bundle: ProjectBundle,
        initialTrack: Int = 0,
        isNewUnsaved: Boolean = false
    ) {
        val targetProject = bundle.project
        cancelHomePreview()
        samplePreviewPlayer.stop()
        isUnsavedNewProject = isNewUnsaved
        unsavedDraftFileName = null
        if (isRecording) {
            engine.setRecordingActive(false)
            if (isAudioRecording) {
                micRecorder.cancel()
                isAudioRecording = false
            }
            if (isMidiRecording) {
                recorder.cancel()
                isMidiRecording = false
            }
            isRecording = false
            recordingAudioTrackIndex = null
            recordingMidiTrackIndex = null
            recordingPreviews = emptyList()
        }
        engine.stop()
        activeAapGuiTargets = emptyList()
        aapPresetsCache.clear()
        stopChordGeneratorPreview()
        aiActiveJob?.cancel()
        aiActiveJob = null
        aiStreaming = null
        aiPendingAttachments = emptyList()
        val sessionKey = "${targetProject.createdAtMs}_${targetProject.name}"
        currentProjectSessionKey = sessionKey
        // Merge persisted AI chat history from .irides bundle with standalone ai_sessions.json
        val bundleMsgs = fromSavedAiMessages(bundle.aiChatHistory)
        val localMsgs = aiMessagesByProject[sessionKey].orEmpty()
        if (bundleMsgs.isNotEmpty() && (localMsgs.isEmpty() || bundleMsgs.size > localMsgs.size)) {
            setSessionAiMessages(sessionKey, bundleMsgs)
        }
        lastSentCtxHashBySession.remove(sessionKey)
        if (bundle.editHistory.isNotEmpty()) {
            history.restore(bundle.editHistory, bundle.editHistoryCursor, targetProject)
            history.replaceCurrentWithoutHistory(targetProject)
        } else {
            history.reset(targetProject)
        }
        project = targetProject
        lastSavedProject = targetProject
        sessionWorkSeconds = 0L
        historyRev++
        checkedTrackIndices = emptySet()
        checkedClipKeys = emptySet()
        clipLoadingProgress.clear()
        mediaCheckVersion++
        importedAudioFiles = storage.listImportedAudioFiles()
        val trackIdx = initialTrack.coerceIn(0, (targetProject.tracks.size - 1).coerceAtLeast(0))
        selectedGroupBusId = null
        mixerSelectedStripId = null
        mixerSelectionTrackIdx = -1
        selectedTrackIndex = trackIdx
        selectedClipId = targetProject.tracks.getOrNull(trackIdx)?.clips?.firstOrNull()?.id
        engine.loadProject(targetProject, resetTransport = true)
        currentScreen = AppScreen.STUDIO
        if (!isNewUnsaved) {
            val expectedFn = "${sanitizeName(targetProject.name)}.irides"
            if (settings.lastOpenedProjectFileName != expectedFn) {
                updateSettings(settings.copy(lastOpenedProjectFileName = expectedFn))
            }
        }
        structureRefreshSeq++
        scope.launch(Dispatchers.IO) {
            storage.markSessionActive(targetProject.name)
        }
    }

    fun openProjectInStudio(
        targetProject: DawProjectModel,
        initialTrack: Int = 0,
        isNewUnsaved: Boolean = false
    ) {
        openProjectBundleInStudio(
            bundle = ProjectBundle(project = targetProject),
            initialTrack = initialTrack,
            isNewUnsaved = isNewUnsaved
        )
    }

    fun createNewBlankProjectInStudio() {
        val defaultType = settings.defaultBlankProjectTrackType
        val firstTrackName = when (defaultType) {
            TrackType.AUDIO -> if (settings.language == AppLanguage.ZH_CN) "音频轨 1" else "Audio 1"
            TrackType.VOCAL -> if (settings.language == AppLanguage.ZH_CN) "人声轨 1" else "Vocal 1"
            else -> "${strings.newTrackPrefix} 1"
        }
        val fresh = DemoProjectFactory.createBlankProject(
            name = "Untitled ${savedProjects.size + 1}",
            firstTrackName = firstTrackName,
            defaultTrackType = defaultType,
            defaultVocalVoicebank = resolveDefaultVocalVoicebank()
        ).let { proj ->
            val c = TrackColorResolver.resolveNewTrackColor(settings)
            proj.copy(tracks = proj.tracks.map { it.copy(colorHex = c) })
        }
        openProjectInStudio(fresh, initialTrack = 0, isNewUnsaved = true)
    }

    fun togglePreviewProject(meta: SavedProjectMeta) {
        if (previewPlayingFile == meta.fileName || previewLoadingFile == meta.fileName) {
            cancelHomePreview()
        } else {
            cancelHomePreview()
            if (isPlaying) {
                if (isRecording) stopRecordingAndCommit()
                engine.stop()
            }
            samplePreviewPlayer.stop()
            val reqSeq = homePreviewRequestSeq
            homePreviewJob = scope.launch {
                try {
                    val wav = storage.previewFileFor(meta.fileName)
                    if (wav.exists() && wav.length() > 44L && wav.lastModified() >= meta.lastModifiedMs) {
                        if (homePreviewRequestSeq == reqSeq) {
                            previewPlayer.playFile(meta.fileName, wav)
                        }
                    } else {
                        previewLoadingFile = meta.fileName
                        val proj = withContext(Dispatchers.IO) { storage.loadProject(meta.fileName) }
                        val ok = if (proj != null && homePreviewRequestSeq == reqSeq) {
                            engine.renderProjectToWav(proj, wav, maxBeatsCap = 64.0)
                        } else false
                        if (homePreviewRequestSeq == reqSeq) {
                            previewLoadingFile = null
                        }
                        if (ok && wav.exists() && homePreviewRequestSeq == reqSeq) {
                            savedProjects = withContext(Dispatchers.IO) { storage.listProjects() }
                            previewPlayer.playFile(meta.fileName, wav)
                        }
                    }
                } finally {
                    if (homePreviewRequestSeq == reqSeq && previewLoadingFile == meta.fileName) {
                        previewLoadingFile = null
                    }
                }
            }
        }
    }

    fun exitStudioToHome(saveFirst: Boolean) {
        samplePreviewPlayer.stop()
        if (isRecording) stopRecordingAndCommit()
        engine.stop()

        // Capture lightweight state snapshot on Main, then switch to Home IMMEDIATELY (T10)
        val oldKey = currentProjectSessionKey
        val draftToDelete = if (!saveFirst && isUnsavedNewProject) unsavedDraftFileName else null
        val bundleToSave = if (saveFirst) {
            val stamped = project.copy(workTimeSeconds = project.workTimeSeconds + sessionWorkSeconds)
            ProjectBundle(
                project = stamped,
                aiChatHistory = toSavedAiMessages(aiMessagesByProject[oldKey].orEmpty()),
                editHistory = history.entries(),
                editHistoryCursor = history.currentIndex
            )
        } else null
        val safUri = settings.customStorageTreeUri

        isUnsavedNewProject = false
        unsavedDraftFileName = null
        sessionWorkSeconds = 0L
        showExitUnsavedDialog = false
        showFilePopover = false
        showHistoryPopover = false
        exportingTracks = emptyList()
        currentScreen = AppScreen.HOME

        scope.launch {
            val (refreshedProjects, refreshedFolders, savedMeta) = withContext(Dispatchers.IO) {
                val meta = if (bundleToSave != null) {
                    storage.saveProjectBundle(bundleToSave, customStorageTreeUri = safUri)
                } else {
                    if (draftToDelete != null) storage.deleteProject(draftToDelete)
                    null
                }
                storage.clearSessionLock()
                engine.unloadProjectForHome()
                Triple(storage.listProjects(), storage.listFolders(), meta)
            }
            savedProjects = refreshedProjects
            projectFolders = refreshedFolders
            if (savedMeta != null && bundleToSave != null) {
                renderPreviewInBackground(bundleToSave.project.copy(name = savedMeta.projectName), savedMeta.fileName)
            }
        }
    }

    fun requestNavigateHome() {
        if (isRecording) stopRecordingAndCommit()
        if (isDirty || (isUnsavedNewProject && unsavedDraftFileName != null)) {
            pendingSwitchProjectMeta = null
            showExitUnsavedDialog = true
        } else {
            exitStudioToHome(saveFirst = false)
        }
    }

    fun completeSwitchProject(targetMeta: SavedProjectMeta, saveCurrentFirst: Boolean) {
        samplePreviewPlayer.stop()
        if (isRecording) stopRecordingAndCommit()
        engine.stop()
        val oldKey = currentProjectSessionKey
        val draftToDelete = if (!saveCurrentFirst && isUnsavedNewProject) unsavedDraftFileName else null
        val bundleToSave = if (saveCurrentFirst) {
            val stamped = latestProject.copy(workTimeSeconds = latestProject.workTimeSeconds + sessionWorkSeconds)
            ProjectBundle(
                project = stamped,
                aiChatHistory = toSavedAiMessages(aiMessagesByProject[oldKey].orEmpty()),
                editHistory = history.entries(),
                editHistoryCursor = history.currentIndex
            )
        } else null
        val safUri = settings.customStorageTreeUri
        pendingSwitchProjectMeta = null
        showExitUnsavedDialog = false

        scope.launch {
            val (loaded, refreshedProjects) = withContext(Dispatchers.IO) {
                if (bundleToSave != null) {
                    storage.saveProjectBundle(bundleToSave, customStorageTreeUri = safUri)
                } else if (draftToDelete != null) {
                    storage.deleteProject(draftToDelete)
                }
                val nextBundle = storage.loadProjectBundle(targetMeta.fileName)
                val list = storage.listProjects()
                nextBundle to list
            }
            savedProjects = refreshedProjects
            if (loaded != null) {
                openProjectBundleInStudio(loaded, initialTrack = 0, isNewUnsaved = false)
            }
        }
    }

    fun requestOpenProjectFromLibrary(meta: SavedProjectMeta, closeResourceBrowser: Boolean = false) {
        cancelHomePreview()
        if (closeResourceBrowser) {
            updateSettings(settings.copy(layout = settings.layout.copy(showResourceBrowser = false)))
        }
        if (isRecording) stopRecordingAndCommit()
        if (isDirty || (isUnsavedNewProject && unsavedDraftFileName != null)) {
            pendingSwitchProjectMeta = meta
            showExitUnsavedDialog = true
        } else {
            scope.launch {
                val loaded = withContext(Dispatchers.IO) { storage.loadProjectBundle(meta.fileName) }
                if (loaded != null) {
                    openProjectBundleInStudio(loaded, initialTrack = 0, isNewUnsaved = false)
                }
            }
        }
    }

    fun applyRestoredHistoryState(previous: DawProjectModel, restored: DawProjectModel) {
        suppressAapLiveSyncUntilMs = android.os.SystemClock.uptimeMillis() + 1200L
        lastAapNativeEditStamp = null
        lastRackParamEditStamp = null
        aapReconcilePendingSlots.clear()
        restored.tracks.forEach { t ->
            t.devices.forEach { d ->
                if (d.backend == DeviceBackend.REMOTE_AAP_PLUGIN) {
                    aapReconcilePendingSlots.add(t.index to d.slotIndex)
                }
            }
        }
        project = restored
        historyRev++
        checkedClipKeys = emptySet()
        selectedTrackIndex = selectedTrackIndex.coerceIn(0, (restored.tracks.size - 1).coerceAtLeast(0))
        val appliedInPlace = engine.syncProjectForUndoRedo(previous, restored)
        if (!appliedInPlace) {
            // Track structure changed: close active AAP GUI surfaces BEFORE engine tears down AAP slots!
            activeAapGuiTargets = emptyList()
            engine.loadProject(restored)
        } else if (activeAapGuiTargets.isNotEmpty()) {
            // Keep open AAP GUIs alive if their (track, slot, pluginId) still exist; close only removed ones
            activeAapGuiTargets = activeAapGuiTargets.filter { curTarget ->
                restored.tracks.getOrNull(curTarget.trackIndex)
                    ?.devices?.any {
                        it.slotIndex == curTarget.slotIndex &&
                            it.backend == DeviceBackend.REMOTE_AAP_PLUGIN &&
                            it.pluginId == curTarget.pluginId
                    } == true
            }
        }
    }

    fun performUndo() {
        if (isRecording) stopRecordingAndCommit()
        val previous = project
        val restored = history.undo() ?: return
        applyRestoredHistoryState(previous, restored)
    }

    fun performRedo() {
        if (isRecording) stopRecordingAndCommit()
        val previous = project
        val restored = history.redo() ?: return
        applyRestoredHistoryState(previous, restored)
    }

    fun jumpHistoryTo(index: Int) {
        if (isRecording) stopRecordingAndCommit()
        val previous = project
        val restored = history.jumpTo(index) ?: return
        applyRestoredHistoryState(previous, restored)
    }

    fun buildCurrentBundleForSnapshot(): ProjectBundle {
        val stamped = latestProject.copy(
            workTimeSeconds = latestProject.workTimeSeconds + sessionWorkSeconds
        )
        val currentChat = toSavedAiMessages(aiMessagesByProject[currentProjectSessionKey].orEmpty())
        return ProjectBundle(
            project = stamped,
            aiChatHistory = currentChat,
            editHistory = history.entries(),
            editHistoryCursor = history.currentIndex
        )
    }

    fun createProjectSnapshot(label: String) {
        scope.launch {
            if (isRecording) stopRecordingAndCommit()
            val key = currentProjectSessionKey
            val bundle = buildCurrentBundleForSnapshot()
            val cap = settings.maxProjectSnapshots.coerceIn(5, 100)
            val created = withContext(Dispatchers.IO) {
                storage.createSnapshot(
                    projectKey = key,
                    bundle = bundle,
                    label = label,
                    maxSnapshots = cap,
                    isAuto = false
                )
            }
            if (currentProjectSessionKey == key) {
                projectSnapshots = withContext(Dispatchers.IO) { storage.listSnapshots(key) }
            }
            val msg = if (settings.language == AppLanguage.ZH_CN) {
                "已创建历史快照「${created.label}」"
            } else {
                "Snapshot created: ${created.label}"
            }
            statusBanner = msg
            infoBarHint = msg
        }
    }

    fun restoreProjectSnapshot(snapshotId: String) {
        scope.launch {
            if (isRecording) stopRecordingAndCommit()
            val key = currentProjectSessionKey
            val targetMeta = projectSnapshots.firstOrNull { it.id == snapshotId }
            val cap = settings.maxProjectSnapshots.coerceIn(5, 100)
            val backupBundle = buildCurrentBundleForSnapshot()
            val backupLabel = if (settings.language == AppLanguage.ZH_CN) {
                "恢复前自动备份"
            } else {
                "Auto backup before checkout"
            }
            val loaded = withContext(Dispatchers.IO) {
                storage.createSnapshot(
                    projectKey = key,
                    bundle = backupBundle,
                    label = backupLabel,
                    maxSnapshots = cap,
                    isAuto = true
                )
                storage.loadSnapshot(key, snapshotId)
            }
            if (loaded != null && currentProjectSessionKey == key) {
                val restoredProj = loaded.project
                engine.stop()
                commitProject(
                    next = restoredProj,
                    fullEngineReload = true,
                    label = targetMeta?.label ?: "Snapshot"
                )
                checkedTrackIndices = emptySet()
                checkedClipKeys = emptySet()
                val safeIdx = selectedTrackIndex.coerceIn(0, (restoredProj.tracks.size - 1).coerceAtLeast(0))
                selectedTrackIndex = safeIdx
                selectedClipId = restoredProj.tracks.getOrNull(safeIdx)?.clips?.firstOrNull()?.id
                projectSnapshots = withContext(Dispatchers.IO) { storage.listSnapshots(key) }
                val msg = if (settings.language == AppLanguage.ZH_CN) {
                    "已恢复快照「${targetMeta?.label ?: snapshotId}」（恢复前状态已自动备份）"
                } else {
                    "Checked out '${targetMeta?.label ?: snapshotId}' (previous state auto-backed up)"
                }
                statusBanner = msg
                infoBarHint = msg
            } else if (loaded == null) {
                val msg = if (settings.language == AppLanguage.ZH_CN) {
                    "历史快照读取失败"
                } else {
                    "Failed to load snapshot"
                }
                statusBanner = msg
            }
        }
    }

    fun deleteProjectSnapshot(snapshotId: String) {
        scope.launch {
            val key = currentProjectSessionKey
            withContext(Dispatchers.IO) {
                storage.deleteSnapshot(key, snapshotId)
            }
            if (currentProjectSessionKey == key) {
                projectSnapshots = withContext(Dispatchers.IO) { storage.listSnapshots(key) }
            }
        }
    }

    fun executeGestureAction(action: GestureAction) {
        if (action == GestureAction.NONE) return
        when (action) {
            GestureAction.UNDO -> {
                if (history.canUndo) {
                    performUndo()
                    infoBarHint = strings.undo
                    statusBanner = strings.undo
                }
            }
            GestureAction.REDO -> {
                if (history.canRedo) {
                    performRedo()
                    infoBarHint = strings.redo
                    statusBanner = strings.redo
                }
            }
            GestureAction.PLAY_STOP -> {
                if (engine.telemetry.value.playing) {
                    if (isRecording || countInRemaining > 0) stopRecordingAndCommit()
                    engine.stop()
                } else {
                    engine.play()
                }
                infoBarHint = "${strings.play} / ${strings.stop}"
            }
            GestureAction.TOGGLE_RECORD -> {
                toggleRecording()
                infoBarHint = strings.record
            }
            GestureAction.TOGGLE_PIANO -> {
                updateSettings(settings.copy(layout = settings.layout.copy(showKeyboardDock = !settings.layout.showKeyboardDock)))
                infoBarHint = strings.keyboard
            }
            GestureAction.TOGGLE_BOTTOM_DOCK -> {
                val defaultToggle = {
                    updateSettings(settings.copy(layout = settings.layout.copy(showBottomDock = !settings.layout.showBottomDock)))
                }
                val targetPanels = setOf(DockPanelId.BOTTOM_DOCK, DockPanelId.DEVICE_RACK, DockPanelId.PIANO_ROLL)
                val handler = dockShortcutHandlerRef[0]
                if (handler != null) {
                    handler(targetPanels, DockPanelId.DEVICE_RACK, false, defaultToggle)
                } else {
                    defaultToggle()
                }
                infoBarHint = strings.toggleBottomDock
            }
            GestureAction.TOGGLE_BROWSER -> {
                val defaultToggle = {
                    updateSettings(settings.copy(layout = settings.layout.copy(showResourceBrowser = !settings.layout.showResourceBrowser)))
                }
                val handler = dockShortcutHandlerRef[0]
                if (handler != null) {
                    handler(setOf(DockPanelId.LIBRARY), DockPanelId.LIBRARY, true, defaultToggle)
                } else {
                    defaultToggle()
                }
                infoBarHint = strings.resourceBrowser
            }
            GestureAction.TOGGLE_AI_ASSISTANT -> {
                if (settings.aiConfig.enabled) {
                    val defaultToggle = {
                        updateSettings(settings.copy(layout = settings.layout.copy(showAiAssistant = !settings.layout.showAiAssistant)))
                    }
                    val handler = dockShortcutHandlerRef[0]
                    if (handler != null) {
                        handler(setOf(DockPanelId.AI_ASSISTANT), DockPanelId.AI_ASSISTANT, true, defaultToggle)
                    } else {
                        defaultToggle()
                    }
                    infoBarHint = strings.aiTitle
                }
            }
            GestureAction.NONE -> Unit
        }
    }

    BackHandler(enabled = showSettingsDialog || homeExportMeta != null || exportingTracks.isNotEmpty() || showFilePopover || showHistoryPopover || currentScreen == AppScreen.STUDIO) {
        when {
            showSettingsDialog -> showSettingsDialog = false
            homeExportMeta != null -> homeExportMeta = null
            exportingTracks.isNotEmpty() -> exportingTracks = emptyList()
            showFilePopover -> showFilePopover = false
            showHistoryPopover -> showHistoryPopover = false
            currentScreen == AppScreen.STUDIO -> requestNavigateHome()
        }
    }

    // ================= MULTI-FORMAT EXPORT / SHARE / IMPORT (WAV / MP3 / M4A / FLAC / MIDI / IRSP) =================
    fun queryDisplayName(uri: Uri, fallback: String): String {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: fallback
    }

    fun launchShareIntent(file: File, mimeType: String) {
        runCatching {
            val contentUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, contentUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, strings.exportShareAction))
        }
    }

    fun executeSafWrite(uri: Uri, req: PendingExportRequest) {
        scope.launch {
            val isZhExp = settings.language == AppLanguage.ZH_CN
            exportShareBusyLabel = if (isZhExp) "正在导出 ${req.displayBaseName}.${req.format.shortLabel}…" else "Exporting ${req.displayBaseName}.${req.format.shortLabel}…"
            try {
                val audioFmt = req.format.toAudioFormatOrNull()
                if (audioFmt != null) {
                    statusBanner = strings.renderingBusy
                    val tempOut = File(context.cacheDir, "export_${System.currentTimeMillis()}.${audioFmt.extension}")
                    val ok = engine.renderProjectToFormat(
                        project = req.targetProject,
                        outputFile = tempOut,
                        format = audioFmt,
                        maxBeatsCap = 2400.0,
                        config = req.config
                    )
                    if (ok && tempOut.exists()) {
                        withContext(Dispatchers.IO) {
                            context.contentResolver.openOutputStream(uri)?.use { out ->
                                tempOut.inputStream().use { inp -> inp.copyTo(out) }
                            }
                            tempOut.delete()
                        }
                        statusBanner = strings.exportDoneToast("${req.displayBaseName}.${audioFmt.extension}")
                    } else {
                        statusBanner = null
                    }
                } else if (req.format == ExportFormat.MIDI_SMF) {
                    val bytes = withContext(Dispatchers.IO) {
                        MidiFileExporter.encodeProjectToMidi(req.targetProject, req.config.metadata)
                    }
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    }
                    statusBanner = strings.exportDoneToast("${req.displayBaseName}.mid")
                } else {
                    statusBanner = strings.renderingBusy
                    val isCurrent = req.targetProject.createdAtMs == project.createdAtMs && req.targetProject.name == project.name
                    val bundleToExport = if (isCurrent) {
                        ProjectBundle(
                            project = req.targetProject,
                            aiChatHistory = toSavedAiMessages(aiMessagesByProject[currentProjectSessionKey].orEmpty()),
                            editHistory = history.entries(),
                            editHistoryCursor = history.currentIndex
                        )
                    } else {
                        ProjectBundle(project = req.targetProject)
                    }
                    val snapKey = if (isCurrent) currentProjectSessionKey else "${req.targetProject.createdAtMs}_${req.targetProject.name}"
                    val includeSnaps = settings.includeSnapshotsInIrsp
                    val packaged = withContext(Dispatchers.IO) {
                        runCatching {
                            context.contentResolver.openOutputStream(uri)?.use { out ->
                                storage.exportProjectIrspZip(bundleToExport, out, includeSnapshots = includeSnaps, snapshotKey = snapKey)
                            }
                        }.getOrNull()
                    }
                    statusBanner = if (packaged != null) {
                        strings.exportDoneToast("${req.displayBaseName}.irsp")
                    } else null
                }
            } finally {
                exportShareBusyLabel = null
            }
        }
    }

    fun shareProjectOrTrack(
        targetProj: DawProjectModel,
        format: ExportFormat,
        baseName: String,
        config: AudioExportConfig = AudioExportConfig()
    ) {
        scope.launch {
            val isZhShare = settings.language == AppLanguage.ZH_CN
            exportShareBusyLabel = if (isZhShare) "正在准备分享 $baseName…" else "Preparing share: $baseName…"
            try {
                val safe = sanitizeName(baseName)
                val audioFmt = format.toAudioFormatOrNull()
                if (audioFmt != null) {
                    statusBanner = strings.renderingBusy
                    val out = File(context.cacheDir, "$safe.${audioFmt.extension}")
                    val ok = engine.renderProjectToFormat(
                        project = targetProj,
                        outputFile = out,
                        format = audioFmt,
                        maxBeatsCap = 2400.0,
                        config = config
                    )
                    statusBanner = null
                    if (ok && out.exists()) launchShareIntent(out, audioFmt.mimeType)
                } else if (format == ExportFormat.MIDI_SMF) {
                    val out = File(context.cacheDir, "$safe.mid")
                    withContext(Dispatchers.IO) {
                        out.writeBytes(MidiFileExporter.encodeProjectToMidi(targetProj, config.metadata))
                    }
                    launchShareIntent(out, format.mimeType)
                } else {
                    statusBanner = strings.renderingBusy
                    val out = File(context.cacheDir, "$safe.irsp")
                    val isCurrent = targetProj.createdAtMs == project.createdAtMs && targetProj.name == project.name
                    val bundleToShare = if (isCurrent) {
                        ProjectBundle(
                            project = targetProj,
                            aiChatHistory = toSavedAiMessages(aiMessagesByProject[currentProjectSessionKey].orEmpty()),
                            editHistory = history.entries(),
                            editHistoryCursor = history.currentIndex
                        )
                    } else {
                        ProjectBundle(project = targetProj)
                    }
                    val snapKey = if (isCurrent) currentProjectSessionKey else "${targetProj.createdAtMs}_${targetProj.name}"
                    val includeSnaps = settings.includeSnapshotsInIrsp
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            out.outputStream().use { os ->
                                storage.exportProjectIrspZip(bundleToShare, os, includeSnapshots = includeSnaps, snapshotKey = snapKey)
                            }
                            out.exists() && out.length() > 32L
                        }.getOrDefault(false)
                    }
                    statusBanner = null
                    if (ok) launchShareIntent(out, format.mimeType)
                }
            } finally {
                exportShareBusyLabel = null
            }
        }
    }

    val exportWavLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri ->
        val req = pendingSafExport; pendingSafExport = null
        if (uri != null && req != null) executeSafWrite(uri, req)
    }
    val exportMp3Launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/mpeg")) { uri ->
        val req = pendingSafExport; pendingSafExport = null
        if (uri != null && req != null) executeSafWrite(uri, req)
    }
    val exportM4aLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/mp4")) { uri ->
        val req = pendingSafExport; pendingSafExport = null
        if (uri != null && req != null) executeSafWrite(uri, req)
    }
    val exportFlacLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/flac")) { uri ->
        val req = pendingSafExport; pendingSafExport = null
        if (uri != null && req != null) executeSafWrite(uri, req)
    }
    val exportMidiLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/midi")) { uri ->
        val req = pendingSafExport; pendingSafExport = null
        if (uri != null && req != null) executeSafWrite(uri, req)
    }
    val exportProjectLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val req = pendingSafExport; pendingSafExport = null
        if (uri != null && req != null) executeSafWrite(uri, req)
    }

    fun launchSafExport(
        targetProj: DawProjectModel,
        format: ExportFormat,
        baseName: String,
        config: AudioExportConfig = AudioExportConfig()
    ) {
        val safe = sanitizeName(baseName)
        pendingSafExport = PendingExportRequest(targetProj, format, safe, config)
        val fileName = "$safe.${format.extension}"
        when (format) {
            ExportFormat.AUDIO_WAV -> exportWavLauncher.launch(fileName)
            ExportFormat.AUDIO_MP3 -> exportMp3Launcher.launch(fileName)
            ExportFormat.AUDIO_M4A -> exportM4aLauncher.launch(fileName)
            ExportFormat.AUDIO_FLAC -> exportFlacLauncher.launch(fileName)
            ExportFormat.MIDI_SMF -> exportMidiLauncher.launch(fileName)
            ExportFormat.PROJECT_IRSP -> exportProjectLauncher.launch(fileName)
        }
    }

    val importAudioLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val isZh = settings.language == AppLanguage.ZH_CN
        val fileName = queryDisplayName(uri, "Audio.wav")
        val cleanName = fileName.substringBeforeLast('.').take(24).ifBlank { "Audio" }
        val explicitAudioTrackIdx = pendingAudioImportTrackIdx
        pendingAudioImportTrackIdx = null

        scope.launch {
            audioImportBusyMessage = if (isZh) "正在读取音频信息：$fileName…" else "Reading audio header: $fileName…"
            val probedSec = withContext(Dispatchers.IO) {
                engine.probeAudioUriDurationSec(uri)
            }
            val curProj = latestProject
            val existingAudioTrack = explicitAudioTrackIdx?.let { idx ->
                curProj.tracks.getOrNull(idx)?.takeIf { it.isAudioTrack }
            }
            val initLenBeats = probedSec?.let { (it * curProj.bpm / 60.0).coerceAtLeast(1.0) } ?: 8.0

            // Immediately render track & duration-matched placeholder clip on timeline without blocking UI!
            val placeholderClipId: String
            val initialTrackIdx: Int
            if (existingAudioTrack != null) {
                val resolvedIdx = existingAudioTrack.index
                val startBeat = existingAudioTrack.clips.maxOfOrNull { it.endBeat } ?: 0.0
                placeholderClipId = "audio_${resolvedIdx}_${System.currentTimeMillis()}"
                initialTrackIdx = resolvedIdx
                val placeholderClip = MidiClipModel(
                    id = placeholderClipId,
                    name = cleanName,
                    colorHex = existingAudioTrack.colorHex,
                    startBeat = startBeat,
                    lengthBeats = initLenBeats,
                    loopLengthBeats = initLenBeats,
                    looping = false,
                    muted = false,
                    audioFilePath = "__loading__/$placeholderClipId",
                    audioOffsetSec = 0.0,
                    audioDurationSec = probedSec ?: 0.0,
                    waveformPeaks = emptyList(),
                    notes = emptyList()
                )
                val resolved = ClipArrangementOps.resolveNonOverlapping(existingAudioTrack.clips, listOf(placeholderClip))
                updateTrackClips(resolvedIdx, resolved, recordHistory = true)
            } else {
                val newIdx = curProj.tracks.size
                val color = TrackColorResolver.resolveNewTrackColor(
                    settings = settings,
                    existingTrackColors = curProj.tracks.map { it.colorHex }
                )
                placeholderClipId = "audio_${newIdx}_${System.currentTimeMillis()}"
                initialTrackIdx = newIdx
                val placeholderClip = MidiClipModel(
                    id = placeholderClipId,
                    name = cleanName,
                    colorHex = color,
                    startBeat = 0.0,
                    lengthBeats = initLenBeats,
                    loopLengthBeats = initLenBeats,
                    looping = false,
                    muted = false,
                    audioFilePath = "__loading__/$placeholderClipId",
                    audioOffsetSec = 0.0,
                    audioDurationSec = probedSec ?: 0.0,
                    waveformPeaks = emptyList(),
                    notes = emptyList()
                )
                val newAudioTrack = DemoProjectFactory.createNewAudioTrack(
                    index = newIdx,
                    name = cleanName.take(20),
                    colorHex = color
                ).copy(clips = listOf(placeholderClip))
                commitProject(
                    curProj.copy(tracks = curProj.tracks + newAudioTrack),
                    fullEngineReload = false,
                    label = "+ ${newAudioTrack.name}"
                )
            }
            selectedTrackIndex = initialTrackIdx
            selectedClipId = placeholderClipId
            clipLoadingProgress[initialTrackIdx to placeholderClipId] = 0.06f

            audioImportBusyMessage = if (isZh) "正在导入音频：$fileName…" else "Importing audio: $fileName…"
            try {
                val copied = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        storage.copyImportedAudio(stream, fileName)
                    }
                }
                if (copied == null) {
                    // Roll back placeholder on failed copy
                    val liveProj = latestProject
                    val cleanedTracks = liveProj.tracks.map { tr ->
                        tr.copy(clips = tr.clips.filterNot { it.id == placeholderClipId })
                    }
                    project = history.replaceCurrentWithoutHistory(liveProj.copy(tracks = cleanedTracks))
                    return@launch
                }
                importedAudioFiles = storage.listImportedAudioFiles()
                if (probedSec == null) {
                    val fileProbedSec = withContext(Dispatchers.IO) { engine.probeAudioDurationSec(copied) }
                    if (fileProbedSec != null) {
                        val lp = latestProject
                        val li = lp.tracks.indexOfFirst { tr -> tr.clips.any { it.id == placeholderClipId } }
                        if (li >= 0) {
                            val pb = (fileProbedSec * lp.bpm / 60.0).coerceAtLeast(1.0)
                            val updatedTracks = lp.tracks.map { tr ->
                                if (tr.index != li) tr else tr.copy(
                                    clips = tr.clips.map { c ->
                                        if (c.id == placeholderClipId) c.copy(
                                            lengthBeats = pb,
                                            loopLengthBeats = pb,
                                            audioDurationSec = fileProbedSec
                                        ) else c
                                    }
                                )
                            }
                            project = history.replaceCurrentWithoutHistory(lp.copy(tracks = updatedTracks))
                        }
                    }
                }
                run {
                    val liveIdx = latestProject.tracks.indexOfFirst { tr -> tr.clips.any { it.id == placeholderClipId } }
                    if (liveIdx >= 0) clipLoadingProgress[liveIdx to placeholderClipId] = 0.25f
                }

                audioImportBusyMessage = if (isZh) "正在解码音频并生成波形：$fileName…" else "Decoding audio & waveform: $fileName…"
                val decoded = withContext(Dispatchers.IO) {
                    engine.decodeAndCacheAudio(copied) { frac ->
                        scope.launch {
                            val liveIdx = latestProject.tracks.indexOfFirst { tr -> tr.clips.any { it.id == placeholderClipId } }
                            if (liveIdx >= 0) {
                                clipLoadingProgress[liveIdx to placeholderClipId] = (0.25f + frac * 0.72f).coerceIn(0.25f, 0.97f)
                            }
                        }
                    }
                }
                val liveProj = latestProject
                val liveIdx = liveProj.tracks.indexOfFirst { tr -> tr.clips.any { it.id == placeholderClipId } }
                if (decoded != null && liveIdx >= 0) {
                    val durationBeats = (decoded.durationSec * liveProj.bpm / 60.0).coerceAtLeast(1.0)
                    val updatedTracks = liveProj.tracks.map { tr ->
                        if (tr.index != liveIdx) tr else {
                            val patched = tr.clips.map { c ->
                                if (c.id == placeholderClipId) c.copy(
                                    audioFilePath = copied.absolutePath,
                                    lengthBeats = durationBeats,
                                    loopLengthBeats = durationBeats,
                                    audioDurationSec = decoded.durationSec,
                                    waveformPeaks = decoded.waveformPeaks
                                ) else c
                            }
                            val targetClip = patched.firstOrNull { it.id == placeholderClipId }
                            val others = patched.filterNot { it.id == placeholderClipId }
                            tr.copy(
                                clips = if (targetClip != null) ClipArrangementOps.resolveNonOverlapping(others, listOf(targetClip)) else patched
                            )
                        }
                    }
                    val updatedProj = liveProj.copy(tracks = updatedTracks)
                    project = history.replaceCurrentWithoutHistory(updatedProj)
                    engine.loadProject(updatedProj, resetTransport = false)
                    statusBanner = strings.importDoneToast(cleanName)
                } else if (liveIdx >= 0) {
                    // Decode failed: mark path so user sees error or clean up
                    val cleanedTracks = liveProj.tracks.map { tr ->
                        tr.copy(clips = tr.clips.filterNot { it.id == placeholderClipId })
                    }
                    project = history.replaceCurrentWithoutHistory(liveProj.copy(tracks = cleanedTracks))
                }
            } finally {
                clipLoadingProgress.keys.filter { it.second == placeholderClipId }.forEach { clipLoadingProgress.remove(it) }
                audioImportBusyMessage = null
                mediaCheckVersion++
            }
        }
    }

    val importClapLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val fileName = queryDisplayName(uri, "plugin.clap")
            val imported = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    engine.importClapPlugin(stream, fileName)
                }
            }.orEmpty()
            statusBanner = if (imported.isNotEmpty()) {
                if (settings.language == AppLanguage.ZH_CN) "已导入 CLAP 插件：${imported.first().displayName}"
                else "Imported CLAP: ${imported.first().displayName}"
            } else {
                if (settings.language == AppLanguage.ZH_CN) "未识别为有效的 Android ARM64 CLAP 插件"
                else "Invalid or non-ARM64 CLAP plugin file"
            }
        }
    }

    val importVoicebankLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val fileName = queryDisplayName(uri, "voicebank.zip")
            statusBanner = if (settings.language == AppLanguage.ZH_CN) "正在导入 OpenUtau 声库…" else "Importing OpenUtau voicebank…"
            val imported = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    engine.importVocalVoicebank(stream, fileName)
                }
            }
            statusBanner = when {
                fileName.endsWith(".onnx", ignoreCase = true) ->
                    if (settings.language == AppLanguage.ZH_CN) "已导入共享 DiffSinger 声码器：$fileName"
                    else "Imported shared DiffSinger vocoder: $fileName"
                imported != null ->
                    if (settings.language == AppLanguage.ZH_CN) "已导入 OpenUtau 声库：${imported.name}"
                    else "Imported OpenUtau bank: ${imported.name}"
                else ->
                    if (settings.language == AppLanguage.ZH_CN) "未在压缩包内找到 oto.ini 或 dsconfig.yaml"
                    else "No oto.ini or dsconfig.yaml found in archive"
            }
        }
    }

    LaunchedEffect(Unit) {
        if (settings.lanBridgeHost.isNotBlank()) {
            engine.connectLanBridgeServer(settings.lanBridgeHost, settings.lanBridgePort)
        }
    }

    val importProjectLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val rawBytes = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            } ?: return@launch
            val (meta, refreshedList, loaded) = withContext(Dispatchers.IO) {
                val imported = storage.importProjectBytesOrJson(rawBytes) ?: return@withContext Triple(null, emptyList<SavedProjectMeta>(), null)
                Triple(imported, storage.listProjects(), storage.loadProjectBundle(imported.fileName))
            }
            if (meta == null) return@launch
            savedProjects = refreshedList
            if (loaded != null) {
                renderPreviewInBackground(loaded.project, meta.fileName)
                if (currentScreen == AppScreen.STUDIO) openProjectBundleInStudio(loaded, initialTrack = 0)
            }
            statusBanner = strings.importDoneToast(meta.projectName)
        }
    }

    // T6: Configurable SAF External / SD Card Storage Directory Picker
    val chooseStorageTreeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
        val uriStr = uri.toString()
        val label = storage.resolveSafTreeDisplayLabel(uriStr)
        updateSettings(
            settings.copy(
                customStorageTreeUri = uriStr,
                customStorageDisplayLabel = label
            )
        )
        scope.launch {
            val synced = withContext(Dispatchers.IO) { storage.migrateAllProjectsToSafTree(uriStr) }
            val isZh = settings.language == AppLanguage.ZH_CN
            statusBanner = if (isZh) "已切换存储目录并镜像 $synced 个工程" else "Storage updated ($synced project(s) mirrored)"
        }
    }

    // Custom workspace backdrop image picker (downsampled & persisted into app-private filesDir)
    val pickBackdropImageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val savedPath = withContext(Dispatchers.IO) {
                runCatching {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, bounds)
                    }
                    val rawW = bounds.outWidth
                    val rawH = bounds.outHeight
                    if (rawW <= 0 || rawH <= 0) return@runCatching null

                    val maxEdge = 1920
                    var sample = 1
                    while (max(rawW / sample, rawH / sample) > maxEdge) {
                        sample *= 2
                    }
                    val decodeOpts = BitmapFactory.Options().apply {
                        inSampleSize = sample.coerceAtLeast(1)
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, decodeOpts)
                    } ?: return@runCatching null

                    val scaled = if (max(decoded.width, decoded.height) > maxEdge) {
                        val ratio = maxEdge.toFloat() / max(decoded.width, decoded.height).toFloat()
                        val tw = (decoded.width * ratio).roundToInt().coerceAtLeast(1)
                        val th = (decoded.height * ratio).roundToInt().coerceAtLeast(1)
                        Bitmap.createScaledBitmap(decoded, tw, th, true).also {
                            if (it !== decoded) decoded.recycle()
                        }
                    } else {
                        decoded
                    }

                    // Remove previous backdrop copies so storage stays clean while ensuring fresh path key
                    context.filesDir.listFiles()?.forEach { f ->
                        if (f.name == "custom_backdrop.jpg" || (f.name.startsWith("custom_backdrop_") && f.name.endsWith(".jpg"))) {
                            runCatching { f.delete() }
                        }
                    }
                    val destFile = File(context.filesDir, "custom_backdrop_${System.currentTimeMillis()}.jpg")
                    FileOutputStream(destFile).use { out ->
                        scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
                    }
                    scaled.recycle()
                    destFile.absolutePath
                }.getOrNull()
            }
            val isZh = settings.language == AppLanguage.ZH_CN
            if (!savedPath.isNullOrBlank()) {
                updateSettings(
                    settings.copy(
                        backdropPreset = WorkspaceBackdropPreset.CUSTOM_IMAGE,
                        customBackdropImagePath = savedPath
                    )
                )
                statusBanner = if (isZh) "已应用自定义背景图片" else "Custom backdrop image applied"
            } else {
                statusBanner = if (isZh) "读取背景图片失败" else "Failed to load backdrop image"
            }
        }
    }

    // Irides Chat Multimodal File Attachment Picker (Sheet Music Images / MIDI / Audio)
    val aiAttachFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        aiAttachmentBusy = true
        val bpmNow = project.bpm
        scope.launch {
            try {
                val displayName = queryDisplayName(uri, "attachment")
                val mime = (context.contentResolver.getType(uri) ?: "").lowercase()
                val lowerName = displayName.lowercase()
                val att: AiMediaAttachment? = withContext(Dispatchers.IO) {
                    val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: return@withContext null
                    when {
                        mime.startsWith("image/") || lowerName.endsWith(".png") || lowerName.endsWith(".jpg") ||
                            lowerName.endsWith(".jpeg") || lowerName.endsWith(".webp") -> {
                            val b64 = DawAiApiClient.encodeImageBytesToJpegBase64(rawBytes, maxEdge = 1280)
                                ?: return@withContext null
                            AiMediaAttachment(
                                kind = AiAttachmentKind.IMAGE,
                                displayName = displayName,
                                mimeType = "image/jpeg",
                                base64Data = b64,
                                textSummary = "[Attached image: $displayName — inspect sheet music / chords / visual cues carefully]"
                            )
                        }

                        mime.contains("midi") || lowerName.endsWith(".mid") || lowerName.endsWith(".midi") -> {
                            val parsed = MidiFileImporter.parseSmf(rawBytes) ?: return@withContext null
                            AiMediaAttachment(
                                kind = AiAttachmentKind.MIDI,
                                displayName = displayName,
                                mimeType = "audio/midi",
                                textSummary = parsed.toCompactAiContext(displayName)
                            )
                        }

                        mime.startsWith("audio/") || lowerName.endsWith(".wav") || lowerName.endsWith(".mp3") ||
                            lowerName.endsWith(".m4a") || lowerName.endsWith(".flac") || lowerName.endsWith(".ogg") -> {
                            val ext = displayName.substringAfterLast('.', "wav")
                            val tmpFile = File(context.cacheDir, "irides_att_${System.currentTimeMillis()}.$ext")
                            tmpFile.writeBytes(rawBytes)
                            val encoded = DawAiApiClient.encodeAnyAudioFileToMono16kWavBase64(tmpFile, maxSeconds = 15.0)
                            val durSec = encoded?.second ?: 4.0
                            val durBeats = (durSec * bpmNow / 60.0).coerceAtLeast(1.0)
                            val tmpClip = MidiClipModel(
                                id = "att_audio_tmp",
                                name = displayName,
                                colorHex = 0L,
                                startBeat = 0.0,
                                lengthBeats = durBeats,
                                audioFilePath = tmpFile.absolutePath,
                                audioDurationSec = durSec
                            )
                            val notes = runCatching { engine.analyzeAudioClipToMidi(tmpClip, bpmNow) }.getOrDefault(emptyList())
                            engine.removeCachedAudio(tmpFile.absolutePath)
                            runCatching { tmpFile.delete() }
                            val noteSketch = if (notes.isNotEmpty()) {
                                val compact = notes.take(48).joinToString(",") { n ->
                                    "[${n.pitch},${"%.2f".format(n.startBeat).trimEnd('0').trimEnd('.')},${"%.2f".format(n.durationBeats).trimEnd('0').trimEnd('.')},${"%.1f".format(n.velocity)}]"
                                }
                                " | Extracted melody notes(${notes.size}):[$compact]"
                            } else ""
                            AiMediaAttachment(
                                kind = AiAttachmentKind.AUDIO,
                                displayName = "$displayName (${"%.1f".format(durSec)}s)",
                                mimeType = "audio/wav",
                                base64Data = encoded?.first,
                                durationSec = durSec,
                                textSummary = "[Attached audio '$displayName' (${"%.1f".format(durSec)}s)$noteSketch]"
                            )
                        }

                        else -> null
                    }
                }
                if (att != null) {
                    aiPendingAttachments = (aiPendingAttachments + att).takeLast(4)
                } else {
                    statusBanner = "Unsupported file: $displayName"
                }
            } catch (t: Throwable) {
                DiagnosticLogger.logRuntimeError("AiAttachFile", "Failed to load attachment", t)
                statusBanner = t.message ?: "Attachment failed"
            } finally {
                aiAttachmentBusy = false
            }
        }
    }

    // Dual-Mode Voice Input Helpers (Mode A: Speech-to-Text Dictation | Mode B: Sing/Hum Audio + MIDI)
    LaunchedEffect(aiIsHumRecording) {
        if (aiIsHumRecording) {
            aiHumRecordSeconds = 0
            while (aiIsHumRecording) {
                delay(1000L)
                aiHumRecordSeconds++
                if (aiHumRecordSeconds >= 15) {
                    // Auto-stop hum recording at 15s to keep audio payload compact
                    break
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { aiSpeechRecognizer?.destroy() }
            runCatching { aiHumRecorder.cancel() }
        }
    }

    fun startSpeechDictationInternal() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            statusBanner = strings.iridesVoiceNoSpeech
            return
        }
        runCatching { aiSpeechRecognizer?.destroy() }
        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        aiSpeechRecognizer = recognizer
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { aiIsDictating = true }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                aiIsDictating = false
                if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_CLIENT) {
                    DiagnosticLogger.logRuntimeError("SpeechRecognizer", "Error code=$error")
                }
            }
            override fun onResults(results: Bundle?) {
                aiIsDictating = false
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
                if (!text.isNullOrEmpty()) {
                    aiDictatedTextEvent = System.nanoTime() to text
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (settings.language == AppLanguage.ZH_CN) "zh-CN" else "en-US")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        aiIsDictating = true
        recognizer.startListening(intent)
    }

    fun stopSpeechDictationInternal() {
        runCatching { aiSpeechRecognizer?.stopListening() }
        aiIsDictating = false
    }

    fun startHumRecordingInternal() {
        val dest = File(context.cacheDir, "irides_hum_${System.currentTimeMillis()}.wav")
        aiHumDestFile = dest
        val ok = aiHumRecorder.start(
            trackIndex = 0,
            startBeat = 0.0,
            destFile = dest,
            preferredDevice = AudioDeviceCatalog.findInputDeviceInfo(context, settings.audioInputDeviceId),
            channelMode = AudioInputChannelMode.MONO_SUM
        )
        if (ok) {
            aiIsHumRecording = true
        } else {
            statusBanner = "Mic busy"
        }
    }

    fun stopHumRecordingInternal() {
        if (!aiIsHumRecording) return
        aiIsHumRecording = false
        val recResult = aiHumRecorder.stop()
        val destFile = recResult?.file ?: aiHumDestFile ?: return
        aiAttachmentBusy = true
        val bpmNow = project.bpm
        scope.launch {
            try {
                val att = withContext(Dispatchers.IO) {
                    val encoded = DawAiApiClient.encodeCompactMono16kWavBase64(destFile, maxSeconds = 15.0)
                    val durSec = encoded?.second ?: recResult?.durationSec ?: 2.0
                    val durBeats = (durSec * bpmNow / 60.0).coerceAtLeast(1.0)
                    val tmpClip = MidiClipModel(
                        id = "hum_rec_tmp",
                        name = "Hum Take",
                        colorHex = 0L,
                        startBeat = 0.0,
                        lengthBeats = durBeats,
                        audioFilePath = destFile.absolutePath,
                        audioDurationSec = durSec
                    )
                    val notes = runCatching { engine.analyzeAudioClipToMidi(tmpClip, bpmNow) }.getOrDefault(emptyList())
                    engine.removeCachedAudio(destFile.absolutePath)
                    runCatching { destFile.delete() }
                    val noteSummary = if (notes.isNotEmpty()) {
                        val compact = notes.take(64).joinToString(",") { n ->
                            "[${n.pitch},${"%.2f".format(n.startBeat).trimEnd('0').trimEnd('.')},${"%.2f".format(n.durationBeats).trimEnd('0').trimEnd('.')},${"%.1f".format(n.velocity)}]"
                        }
                        " | Extracted vocal/hum melody(${notes.size} notes):[$compact]"
                    } else ""
                    val label = if (settings.language == AppLanguage.ZH_CN) {
                        "哼唱 ${"%.1f".format(durSec)}s" + (if (notes.isNotEmpty()) " (${notes.size}音符)" else "")
                    } else {
                        "Hum ${"%.1f".format(durSec)}s" + (if (notes.isNotEmpty()) " (${notes.size}n)" else "")
                    }
                    AiMediaAttachment(
                        kind = AiAttachmentKind.HUM_RECORDING,
                        displayName = label,
                        mimeType = "audio/wav",
                        base64Data = encoded?.first,
                        durationSec = durSec,
                        textSummary = "[User hummed/sang a musical melody (${"%.1f".format(durSec)}s)$noteSummary. Use this hummed melody/rhythm as the musical reference!]"
                    )
                }
                aiPendingAttachments = (aiPendingAttachments + att).takeLast(4)
            } catch (t: Throwable) {
                DiagnosticLogger.logRuntimeError("AiHumRecord", "Hum capture failed", t)
            } finally {
                aiAttachmentBusy = false
            }
        }
    }

    val aiVoicePermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pendingAiVoiceAction
        pendingAiVoiceAction = null
        if (granted) {
            if (action == "dictate") startSpeechDictationInternal()
            else if (action == "hum") startHumRecordingInternal()
        }
    }

    fun requestAiVoiceMode(mode: String) {
        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            if (mode == "dictate") startSpeechDictationInternal() else startHumRecordingInternal()
        } else {
            pendingAiVoiceAction = mode
            aiVoicePermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Live Hardware MIDI Input Hook
    DisposableEffect(midiManager) {
        midiManager.listener = object : HardwareMidiManager.Listener {
            override fun onMidiNoteOn(pitch: Int, velocity: Float) {
                if (latestCurrentScreen != AppScreen.STUDIO) return
                val trackIdx = latestInputTrackIdx
                engine.noteOn(trackIdx, pitch, velocity)
                if (recorder.isRecording) recorder.onNoteOn(pitch, velocity, engine.getLiveBeatPosition())
                scope.launch(Dispatchers.Main.immediate) { externalPressedNotes = externalPressedNotes + pitch }
            }

            override fun onMidiNoteOff(pitch: Int) {
                if (latestCurrentScreen != AppScreen.STUDIO) return
                val trackIdx = latestInputTrackIdx
                engine.noteOff(trackIdx, pitch)
                if (recorder.isRecording) recorder.onNoteOff(pitch, engine.getLiveBeatPosition())
                scope.launch(Dispatchers.Main.immediate) { externalPressedNotes = externalPressedNotes - pitch }
            }

            override fun onMidiCc(ccNumber: Int, normalizedValue: Float) {
                if (latestCurrentScreen != AppScreen.STUDIO) return
                engine.sendCc(latestInputTrackIdx, ccNumber, normalizedValue)
            }

            override fun onMidiPitchBend(bipolarValue: Float) {
                if (latestCurrentScreen != AppScreen.STUDIO) return
                engine.sendPitchBend(latestInputTrackIdx, bipolarValue)
            }

            override fun onMidiPolyAftertouch(pitch: Int, pressure01: Float) {
                if (latestCurrentScreen != AppScreen.STUDIO) return
                engine.sendPolyAftertouch(latestInputTrackIdx, pitch, pressure01)
            }

            override fun onMidiChannelPressure(pressure01: Float) {
                if (latestCurrentScreen != AppScreen.STUDIO) return
                engine.sendChannelPressure(latestInputTrackIdx, pressure01)
            }
        }
        onDispose { midiManager.listener = null }
    }

    // Real-time AAP plugin -> Host parameter & preset feedback sync (covers both embedded rack GUI and all open floating windows)
    LaunchedEffect(
        currentScreen,
        safeTrackIdx,
        activeBottomTab,
        activeAapGuiTargets,
        settings.autoEmbedAapGuiInRack,
        selectedTrack?.devices?.map { it.slotIndex to it.pluginId }
    ) {
        if (currentScreen != AppScreen.STUDIO) return@LaunchedEffect
        val trackedSlots = LinkedHashSet<Pair<Int, Int>>()
        selectedTrack?.devices
            ?.filter { it.backend == DeviceBackend.REMOTE_AAP_PLUGIN }
            ?.forEach { trackedSlots.add(safeTrackIdx to it.slotIndex) }
        activeAapGuiTargets.forEach { t ->
            trackedSlots.add(t.trackIndex to t.slotIndex)
        }
        if (trackedSlots.isEmpty()) return@LaunchedEffect
        val lastSeqBySlot = mutableMapOf<Pair<Int, Int>, Long>()
        val lastPresetSeqBySlot = mutableMapOf<Pair<Int, Int>, Long>()
        val lastPresetsUpdSeqBySlot = mutableMapOf<Pair<Int, Int>, Long>()
        trackedSlots.forEach { key ->
            lastSeqBySlot[key] = engine.getRemoteAapParamFeedbackSeq(key.first, key.second)
            val pfb = engine.getRemoteAapPresetFeedback(key.first, key.second)
            lastPresetSeqBySlot[key] = pfb.presetLoadedSeq
            lastPresetsUpdSeqBySlot[key] = pfb.presetsUpdatedSeq
        }
        var tick = 0
        while (true) {
            delay(250L)
            tick++
            val periodicRefresh = (tick % 4 == 0)
            for (key in trackedSlots) {
                val (trkIdx, slot) = key
                val isWindowOpen = activeAapGuiTargets.any { it.trackIndex == trkIdx && it.slotIndex == slot }
                val isRackInlineVisible = trkIdx == safeTrackIdx &&
                    settings.autoEmbedAapGuiInRack &&
                    activeBottomTab == BottomDetailTab.DEVICE_CHAIN
                val slotGuiVisible = isWindowOpen || isRackInlineVisible

                val seq = engine.getRemoteAapParamFeedbackSeq(trkIdx, slot)
                val prev = lastSeqBySlot[key] ?: 0L
                val paramBurst = seq != prev
                if (paramBurst) {
                    lastSeqBySlot[key] = seq
                    syncLiveAapParameters(trkIdx, slot, captureState = false)
                }

                val pfb = engine.getRemoteAapPresetFeedback(trkIdx, slot)
                val prevPresetSeq = lastPresetSeqBySlot[key] ?: 0L
                val prevPresetsUpdSeq = lastPresetsUpdSeqBySlot[key] ?: 0L
                val presetNotified = (pfb.presetLoadedSeq != prevPresetSeq) ||
                    (pfb.presetsUpdatedSeq != prevPresetsUpdSeq) ||
                    (pfb.reportedPresetIndex >= 0)
                // NEVER poll captureState()/getState() periodically on a timer while audio is playing or GUI is open!
                // Out-of-process AAP getState()/getPresetIndex() acquires plugin/host Binder locks and suspends/glitches
                // audio threads in JUCE/AAP plugins (e.g. Wavetable, FableSynth, EQ -> 48/min 1250ms crackle).
                // Only sync presets when the plugin explicitly notifies (AAP Presets host extension or UMP Program Change),
                // and defer heavy state capture until idle/close.
                if (presetNotified) {
                    val listUpdated = pfb.presetsUpdatedSeq != prevPresetsUpdSeq
                    lastPresetSeqBySlot[key] = pfb.presetLoadedSeq
                    lastPresetsUpdSeqBySlot[key] = pfb.presetsUpdatedSeq
                    syncLiveAapPresetFromPlugin(trkIdx, slot, refreshPresetList = listUpdated)
                }
                @Suppress("UNUSED_VARIABLE")
                val unusedGuiVis = slotGuiVisible || periodicRefresh
            }
        }
    }

    LaunchedEffect(isRecording, isAudioRecording, isMidiRecording) {
        if (!isRecording) return@LaunchedEffect
        engine.telemetry.collect { tel ->
            rebuildLiveRecordingPreviews(tel.beatPosition)
        }
    }

    LaunchedEffect(statusBanner) {
        if (statusBanner != null && statusBanner != strings.renderingBusy) {
            delay(2000L)
            statusBanner = null
        }
    }

    // Same-track other clips & multi-selected other tracks' ghost notes on TRUE SONG TIMELINE
    // Carrying trackIndex & clipId so clicking ANY note in the Piano Roll switches cleanly to it!
    val sameTrackOtherClips = remember(selectedTrack, selectedClip) {
        val activeId = selectedClip?.id
        selectedTrack?.clips?.filter { it.id != activeId && !it.isAudioClip } ?: emptyList()
    }

    val ghostNotesSongTimeline = remember(project.tracks, safeTrackIdx, checkedTrackIndices, checkedClipKeys) {
        val out = mutableListOf<GhostNoteItem>()
        val extraTrackSet = checkedTrackIndices + checkedClipKeys.map { it.first }
        for (ti in extraTrackSet) {
            if (ti == safeTrackIdx) continue
            val t = project.tracks.getOrNull(ti) ?: continue
            val specificClipIds = checkedClipKeys.filter { it.first == ti }.map { it.second }.toSet()
            val includeAll = ti in checkedTrackIndices
            for (c in t.clips) {
                if (c.muted || c.isAudioClip) continue
                if (!includeAll && c.id !in specificClipIds) continue
                for (n in ClipArrangementOps.unrollClipNotes(c)) {
                    out.add(
                        GhostNoteItem(
                            pitch = n.pitch,
                            startBeat = c.startBeat + n.startBeat,
                            durationBeats = n.durationBeats,
                            colorHex = c.colorHex,
                            trackIndex = ti,
                            clipId = c.id
                        )
                    )
                }
            }
        }
        out
    }

    val wavetablePreview = remember(tableIdx, morphVal) { engine.getWavetablePreview(tableIdx, morphVal) }
    val canUndo = remember(historyRev) { history.canUndo }
    val canRedo = remember(historyRev) { history.canRedo }

    val baseDensity = LocalDensity.current
    val scaledDensity = remember(baseDensity, settings.uiScale) {
        val sc = settings.uiScale.coerceIn(0.60f, 1.25f)
        Density(density = baseDensity.density * sc, fontScale = baseDensity.fontScale * sc)
    }

    LaunchedEffect(settings.screenOrientation) {
        val act = context as? Activity ?: return@LaunchedEffect
        val targetOrient = when (settings.screenOrientation) {
            AppScreenOrientation.AUTO -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
            AppScreenOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            AppScreenOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
        if (act.requestedOrientation != targetOrient) {
            act.requestedOrientation = targetOrient
        }
    }

    IridesStudioTheme(settings = settings) {
        CompositionLocalProvider(
            LocalStrings provides strings,
            LocalDensity provides scaledDensity,
            LocalAnimationSpeed provides settings.animationSpeed
        ) {
            val p = LocalStudioPalette.current
            val animSpeed = LocalAnimationSpeed.current
            val density = LocalDensity.current
            val configuration = LocalConfiguration.current
            val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val cutoutInsets = WindowInsets.displayCutout
            val cutoutPaddingModifier = if (isLandscape) {
                // In landscape, extend workspace into the right notch/waterdrop cutout area
                // while still keeping left/top/bottom safe insets protected.
                Modifier.windowInsetsPadding(
                    cutoutInsets.only(WindowInsetsSides.Left + WindowInsetsSides.Top + WindowInsetsSides.Bottom)
                )
            } else {
                Modifier.displayCutoutPadding()
            }

            val ambientBackdrop = rememberStudioBackdropState()
            val contentBackdrop = rememberStudioBackdropState()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(p.bgDeepest)
            ) {
                // Layer 0: Empty leaf ambient backdrop (no children -> structurally impossible to recurse!)
                StudioWorkspaceBackdrop(
                    preset = settings.backdropPreset,
                    customColor1Hex = settings.customBackdropColor1Hex,
                    customColor2Hex = settings.customBackdropColor2Hex,
                    customImagePath = settings.customBackdropImagePath,
                    dimOpacity = settings.backdropDimOpacity,
                    blurDp = settings.backdropBlurDp,
                    saturation = settings.backdropSaturation,
                    scale = settings.backdropScale,
                    palette = p,
                    modifier = Modifier
                        .fillMaxSize()
                        .captureStudioBackdrop(ambientBackdrop)
                )
                CompositionLocalProvider(LocalStudioAmbientBackdrop provides ambientBackdrop) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(cutoutPaddingModifier)
                            .onPreviewKeyEvent { keyEvent ->
                        if (currentScreen != AppScreen.STUDIO) return@onPreviewKeyEvent false
                        if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when {
                            keyEvent.isCtrlPressed && keyEvent.key == Key.Z && keyEvent.isShiftPressed -> {
                                performRedo(); true
                            }
                            keyEvent.isCtrlPressed && keyEvent.key == Key.Z -> {
                                performUndo(); true
                            }
                            keyEvent.isCtrlPressed && keyEvent.key == Key.Y -> {
                                performRedo(); true
                            }
                            keyEvent.isCtrlPressed && keyEvent.key == Key.S -> {
                                triggerManualSave()
                                true
                            }
                            keyEvent.isCtrlPressed && keyEvent.isShiftPressed && keyEvent.key == Key.A && renameTarget == null && !showFilePopover && !showSettingsDialog -> {
                                executeGestureAction(GestureAction.TOGGLE_AI_ASSISTANT); true
                            }
                            keyEvent.isAltPressed && !keyEvent.isCtrlPressed && keyEvent.key == Key.A && renameTarget == null && !showFilePopover && !showSettingsDialog -> {
                                executeGestureAction(GestureAction.TOGGLE_AI_ASSISTANT); true
                            }
                            keyEvent.isCtrlPressed && !keyEvent.isShiftPressed && keyEvent.key == Key.B && renameTarget == null && !showFilePopover && !showSettingsDialog -> {
                                executeGestureAction(GestureAction.TOGGLE_BROWSER); true
                            }
                            keyEvent.isAltPressed && !keyEvent.isCtrlPressed && keyEvent.key == Key.L && renameTarget == null && !showFilePopover && !showSettingsDialog -> {
                                executeGestureAction(GestureAction.TOGGLE_BROWSER); true
                            }
                            keyEvent.isCtrlPressed && !keyEvent.isShiftPressed && keyEvent.key == Key.D && renameTarget == null && !showFilePopover && !showSettingsDialog -> {
                                executeGestureAction(GestureAction.TOGGLE_BOTTOM_DOCK); true
                            }
                            keyEvent.isAltPressed && !keyEvent.isCtrlPressed && keyEvent.key == Key.D && renameTarget == null && !showFilePopover && !showSettingsDialog -> {
                                executeGestureAction(GestureAction.TOGGLE_BOTTOM_DOCK); true
                            }
                            keyEvent.key == Key.R && renameTarget == null && !showFilePopover && !showSettingsDialog && !showAiCopilot -> {
                                toggleRecording(); true
                            }
                            keyEvent.key == Key.Spacebar && renameTarget == null && !showFilePopover && !showSettingsDialog && !showAiCopilot -> {
                                if (engine.telemetry.value.playing) {
                                    if (isRecording) stopRecordingAndCommit()
                                    engine.stop()
                                } else {
                                    engine.play()
                                }
                                true
                            }
                            else -> false
                        }
                    }
            ) {
                Crossfade(
                    targetState = currentScreen,
                    animationSpec = tween(StudioMotion.durationMs(220, animSpeed)),
                    label = "rootScreen"
                ) { screen ->
                    when (screen) {
                        // ===================== HOME GALLERY (ANDROID-LAUNCHER FOLDERS + PROJECTS) =====================
                        AppScreen.HOME -> {
                            HomeScreen(
                                projects = savedProjects,
                                folders = projectFolders,
                                connectedMidiDevices = connectedMidiDevices,
                                previewPlayingFileName = previewPlayingFile,
                                previewLoadingFileName = previewLoadingFile,
                                previewProgress = previewProgress,
                                previewPositionMs = previewPositionMs,
                                previewDurationMs = previewDurationMs,
                                onTogglePreview = { meta -> togglePreviewProject(meta) },
                                onSeekPreview = { frac -> previewPlayer.seekTo(frac) },
                                onOpenProject = { meta ->
                                    val loaded = storage.loadProjectBundle(meta.fileName)
                                    if (loaded != null) openProjectBundleInStudio(loaded, initialTrack = 0)
                                },
                                onCreateBlankProject = {
                                    val defaultType = settings.defaultBlankProjectTrackType
                                    val firstTrackName = when (defaultType) {
                                        TrackType.AUDIO -> if (settings.language == AppLanguage.ZH_CN) "音频轨 1" else "Audio 1"
                                        TrackType.VOCAL -> if (settings.language == AppLanguage.ZH_CN) "人声轨 1" else "Vocal 1"
                                        else -> "${strings.newTrackPrefix} 1"
                                    }
                                    val blank = DemoProjectFactory.createBlankProject(
                                        name = "Untitled ${savedProjects.size + 1}",
                                        firstTrackName = firstTrackName,
                                        defaultTrackType = defaultType,
                                        defaultVocalVoicebank = resolveDefaultVocalVoicebank()
                                    ).let { proj ->
                                        val c = TrackColorResolver.resolveNewTrackColor(settings)
                                        proj.copy(tracks = proj.tracks.map { it.copy(colorHex = c) })
                                    }
                                    openProjectInStudio(blank, initialTrack = 0, isNewUnsaved = true)
                                },
                                onCreateDemoProject = {
                                    val demo = DemoProjectFactory.createStarterSession().copy(name = "IridesWave Demo")
                                    openProjectInStudio(demo, initialTrack = 3, isNewUnsaved = true)
                                },
                                onCreateAmbientProject = {
                                    val ambient = DemoProjectFactory.createAmbientTemplate().copy(name = "Aurora Ambient")
                                    openProjectInStudio(ambient, initialTrack = 1, isNewUnsaved = true)
                                },
                                onImportProjectFile = { importProjectLauncher.launch(arrayOf("*/*")) },
                                onCreateFolder = { name ->
                                    val color = TrackColorResolver.resolveNewTrackColor(settings)
                                    storage.createFolder(name, color)
                                    projectFolders = storage.listFolders()
                                },
                                onRenameFolder = { fid, newName ->
                                    storage.renameFolder(fid, newName)
                                    projectFolders = storage.listFolders()
                                },
                                onDeleteFolder = { fid ->
                                    storage.deleteFolder(fid)
                                    projectFolders = storage.listFolders()
                                    savedProjects = storage.listProjects()
                                },
                                onMoveProjectsToFolder = { fileNames, folderId ->
                                    storage.moveProjectsToFolder(fileNames, folderId)
                                    savedProjects = storage.listProjects()
                                },
                                onRenameProject = { meta, newName ->
                                    if (previewPlayingFile == meta.fileName || previewLoadingFile == meta.fileName) cancelHomePreview()
                                    storage.renameProject(meta.fileName, newName)
                                    savedProjects = storage.listProjects()
                                },
                                onDuplicateProject = { meta ->
                                    storage.duplicateProject(meta.fileName)
                                    savedProjects = storage.listProjects()
                                },
                                onExportProject = { meta ->
                                    homeExportMeta = meta
                                },
                                onDeleteProjects = { fileNames ->
                                    if (fileNames.isNotEmpty()) {
                                        pendingDeleteProjectFiles = fileNames.toSet()
                                    }
                                },
                                onOpenSettings = {
                                    audioOutputDevices = AudioDeviceCatalog.listOutputDevices(context)
                                    audioInputDevices = AudioDeviceCatalog.listInputDevices(context)
                                    engine.refreshAudioStats()
                                    midiManager.rescan()
                                    settingsInitialCategory = SettingsCategory.GENERAL
                                    showSettingsDialog = true
                                }
                            )
                        }

                        // ===================== DAW STUDIO WORKSPACE =====================
                        AppScreen.STUDIO -> {
                            val latestTwoTap by rememberUpdatedState(settings.twoFingerTapAction)
                            val latestThreeTap by rememberUpdatedState(settings.threeFingerTapAction)
                            val latestMultiSwipe by rememberUpdatedState(settings.multiFingerSwipeAction)
                            val latestFourSwipe by rememberUpdatedState(settings.fourFingerSwipeAction)
                            val latestPianoVisible by rememberUpdatedState(settings.layout.showKeyboardDock)
                            val latestPianoBounds by rememberUpdatedState(pianoSheetBounds)

                            BoxWithConstraints(
                                modifier = Modifier
                                    .fillMaxSize()
                                    // Non-blocking Multi-Touch Gesture Modifier Observer (2-finger tap Undo, 3-finger tap Redo, 3/4-finger swipe!)
                                    // Suppressed whenever ANY finger touches inside the Bottom Piano Sheet!
                                    .pointerInput(Unit) {
                                        val tapSlopPx = 24.dp.toPx()
                                        val swipeThreshPx = 56.dp.toPx()
                                        awaitPointerEventScope {
                                            var gestureActive = false
                                            // LATCHED for the whole gesture: set only when a finger LANDS on
                                            // the piano sheet, and cleared only when the gesture ends.
                                            //  - Landing on the sheet -> every shortcut stays suppressed even
                                            //    if that finger lifts first (previously the flag was
                                            //    recomputed from live pointers, so a chord tap on the piano
                                            //    fired 2/3-finger shortcuts).
                                            //  - Sliding INTO the sheet mid-gesture -> never latches, so a
                                            //    downward swipe that starts above the sheet still works.
                                            var startedInPiano = false
                                            var startMs = 0L
                                            var maxFingers = 0
                                            val downPositions = mutableMapOf<PointerId, Offset>()
                                            val lastPositions = mutableMapOf<PointerId, Offset>()
                                            var maxTravel = 0f

                                            while (true) {
                                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                                val pressed = event.changes.filter { it.pressed }
                                                val pBounds = if (latestPianoVisible) latestPianoBounds else null
                                                for (ch in event.changes) {
                                                    if (ch.pressed) {
                                                        if (!downPositions.containsKey(ch.id)) {
                                                            downPositions[ch.id] = ch.position
                                                            if (pBounds != null && pBounds.contains(ch.position)) {
                                                                startedInPiano = true
                                                            }
                                                        }
                                                        lastPositions[ch.id] = ch.position
                                                        downPositions[ch.id]?.let { orig ->
                                                            val d = (ch.position - orig).getDistance()
                                                            if (d > maxTravel) maxTravel = d
                                                        }
                                                    }
                                                }
                                                if (pressed.isNotEmpty()) {
                                                    if (pressed.size >= 2 && !startedInPiano) {
                                                        studioMultiTouchActive = true
                                                        lastStudioMultiTouchUptimeMs = SystemClock.uptimeMillis()
                                                    } else if (startedInPiano) {
                                                        studioMultiTouchActive = false
                                                    }
                                                    if (!gestureActive) {
                                                        gestureActive = true
                                                        startMs = System.currentTimeMillis()
                                                        maxFingers = pressed.size
                                                        maxTravel = 0f
                                                    } else if (pressed.size > maxFingers) {
                                                        maxFingers = pressed.size
                                                    }
                                                } else if (gestureActive) {
                                                    studioMultiTouchActive = false
                                                    if (maxFingers >= 2 && !startedInPiano) {
                                                        lastStudioMultiTouchUptimeMs = SystemClock.uptimeMillis()
                                                    }
                                                    val elapsed = System.currentTimeMillis() - startMs
                                                    if (!startedInPiano && !showSettingsDialog && !showFilePopover && exportingTracks.isEmpty()) {
                                                        when {
                                                            maxFingers == 2 && elapsed < 290L && maxTravel < tapSlopPx -> {
                                                                executeGestureAction(latestTwoTap)
                                                            }
                                                            maxFingers == 3 && elapsed < 340L && maxTravel < tapSlopPx * 1.2f -> {
                                                                executeGestureAction(latestThreeTap)
                                                            }
                                                            maxFingers == 3 && maxTravel >= swipeThreshPx -> {
                                                                executeGestureAction(latestMultiSwipe)
                                                            }
                                                            maxFingers >= 4 && maxTravel >= swipeThreshPx -> {
                                                                executeGestureAction(latestFourSwipe)
                                                            }
                                                        }
                                                    }
                                                    gestureActive = false
                                                    startedInPiano = false
                                                    maxFingers = 0
                                                    maxTravel = 0f
                                                    downPositions.clear()
                                                    lastPositions.clear()
                                                }
                                            }
                                        }
                                    }
                            ) {
                                val studioMaxWidth = maxWidth
                                val studioMaxHeight = maxHeight
                                val isCompactPhoneStudio = studioMaxWidth < 640.dp
                                val isPortraitDrawerMode = isCompactPhoneStudio || !isLandscape
                                // IDE-Style Dockable Workspace (docking is allowed in portrait too, while
                                // Library / AI Assistant always open as slide-over drawers in portrait).
                                val dockWorkspaceSupported = true
                                val useDockingWorkspace = settings.enableDockingWorkspace && dockWorkspaceSupported
                                // Classic (non-docking) layout has no tab strip, so Arrangement and
                                // Mixer swap in place through the pinned toolbar switch.
                                var classicMixerView by remember { mutableStateOf(false) }
                                val classicViewSwitch: @Composable () -> Unit = {
                                    if (!useDockingWorkspace) {
                                        Row(
                                            modifier = Modifier
                                                .heightIn(min = 28.dp)
                                                .clip(StudioRoundedShape(15.dp))
                                                .background(p.bgSurface)
                                                .padding(horizontal = 1.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            val isZhSwitch = settings.language == AppLanguage.ZH_CN
                                            listOf(
                                                Triple(false, if (isZhSwitch) "编曲" else "Arr", Icons.Default.GridOn),
                                                Triple(true, if (isZhSwitch) "混音" else "Mix", Icons.Default.Tune)
                                            ).forEach { (mixer, label, icon) ->
                                                IconToolButton(
                                                    width = 34.dp, height = 28.dp, cornerRadius = 14.dp,
                                                    active = classicMixerView == mixer,
                                                    onClick = { classicMixerView = mixer }
                                                ) { fg ->
                                                    Icon(icon, label, tint = fg, modifier = Modifier.size(15.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                                var dockSnapshot by remember {
                                    mutableStateOf(
                                        DockLayoutCodec.decode(settings.dockLayoutEncoded)
                                            ?: DockTreeOps.defaultSnapshot()
                                     )
                                }
                                var dockLastCommitted by remember { mutableStateOf(settings.dockLayoutEncoded) }
                                LaunchedEffect(settings.dockLayoutEncoded) {
                                    if (settings.dockLayoutEncoded != dockLastCommitted) {
                                        dockLastCommitted = settings.dockLayoutEncoded
                                        dockSnapshot = DockLayoutCodec.decode(settings.dockLayoutEncoded)
                                            ?: DockTreeOps.defaultSnapshot()
                                    }
                                }
                                fun commitDockSnapshot(next: DockSnapshot, persistToSettings: Boolean = true) {
                                    dockSnapshot = next
                                    if (!persistToSettings) return
                                    val encoded = DockLayoutCodec.encode(next)
                                    if (encoded != dockLastCommitted) {
                                        dockLastCommitted = encoded
                                        val isPortraitNow = isCompactPhoneStudio || !isLandscape
                                        updateSettings(
                                            settings.copy(
                                                dockLayoutEncoded = encoded,
                                                layout = settings.layout.copy(
                                                    showResourceBrowser = if (isPortraitNow) settings.layout.showResourceBrowser else next.isVisible(DockPanelId.LIBRARY),
                                                    showAiAssistant = if (isPortraitNow) settings.layout.showAiAssistant else next.isVisible(DockPanelId.AI_ASSISTANT),
                                                    showBottomDock = next.isVisible(DockPanelId.BOTTOM_DOCK) ||
                                                        next.isVisible(DockPanelId.DEVICE_RACK) ||
                                                        next.isVisible(DockPanelId.PIANO_ROLL)
                                                )
                                            )
                                        )
                                    }
                                }
                                // Debounced persistence for rapid tab switches / splitter drags so switching tabs
                                // updates `dockSnapshot` immediately in memory with ZERO disk/Settings JSON stutter!
                                LaunchedEffect(dockSnapshot) {
                                    kotlinx.coroutines.delay(350L)
                                    val encoded = DockLayoutCodec.encode(dockSnapshot)
                                    if (encoded != dockLastCommitted) {
                                        dockLastCommitted = encoded
                                        val isPortraitNow = isCompactPhoneStudio || !isLandscape
                                        updateSettings(
                                            settings.copy(
                                                dockLayoutEncoded = encoded,
                                                layout = settings.layout.copy(
                                                    showResourceBrowser = if (isPortraitNow) settings.layout.showResourceBrowser else dockSnapshot.isVisible(DockPanelId.LIBRARY),
                                                    showAiAssistant = if (isPortraitNow) settings.layout.showAiAssistant else dockSnapshot.isVisible(DockPanelId.AI_ASSISTANT),
                                                    showBottomDock = dockSnapshot.isVisible(DockPanelId.BOTTOM_DOCK) ||
                                                        dockSnapshot.isVisible(DockPanelId.DEVICE_RACK) ||
                                                        dockSnapshot.isVisible(DockPanelId.PIANO_ROLL)
                                                )
                                            )
                                        )
                                    }
                                }
                                fun toggleDockPanel(panel: DockPanelId) {
                                    val next = DockTreeOps.togglePanel(dockSnapshot, panel) ?: return
                                    commitDockSnapshot(next)
                                }
                                fun toggleWorkspaceAreaByShortcut(
                                    targetPanels: Set<DockPanelId>,
                                    primaryPanel: DockPanelId,
                                    isPortraitDrawerTarget: Boolean,
                                    defaultToggle: () -> Unit
                                ) {
                                    if (!useDockingWorkspace || (isPortraitDrawerTarget && isPortraitDrawerMode)) {
                                        defaultToggle()
                                        return
                                    }
                                    // 1. Docked pane group -> collapse/expand the entire docked group.
                                    val docked = DockTreeOps.findDockedGroupPath(dockSnapshot.root, targetPanels)
                                    if (docked != null) {
                                        hiddenFloatingByShortcut.remove(primaryPanel)
                                        val (path, group) = docked
                                        if (group.collapsed) {
                                            val activate = group.tabs.firstOrNull { it in targetPanels }
                                            commitDockSnapshot(
                                                DockTreeOps.setGroupCollapsed(dockSnapshot, path, collapsed = false, activatePanel = activate)
                                            )
                                        } else {
                                            if (path.isEmpty()) return // Cannot collapse the sole root node
                                            var nextSnap = dockSnapshot
                                            val sibPath = path.dropLast(1) + if (path.last() == '0') '1' else '0'
                                            val sibNode = DockTreeOps.nodeAt(nextSnap.root, sibPath)
                                            if (sibNode != null && isDockSubtreeAllCollapsed(sibNode)) {
                                                nextSnap = expandFirstDockLeaf(nextSnap, sibPath)
                                            }
                                            var anc = path.dropLast(1)
                                            while (anc.isNotEmpty()) {
                                                val tentativelyCollapsed = DockTreeOps.setGroupCollapsed(nextSnap, path, collapsed = true)
                                                val ancNode = DockTreeOps.nodeAt(tentativelyCollapsed.root, anc)
                                                if (ancNode != null && isDockSubtreeAllCollapsed(ancNode)) {
                                                    val parentSib = anc.dropLast(1) + if (anc.last() == '0') '1' else '0'
                                                    val parentSibNode = DockTreeOps.nodeAt(nextSnap.root, parentSib)
                                                    if (parentSibNode != null && isDockSubtreeAllCollapsed(parentSibNode)) {
                                                        nextSnap = expandFirstDockLeaf(nextSnap, parentSib)
                                                    }
                                                }
                                                anc = anc.dropLast(1)
                                            }
                                            commitDockSnapshot(DockTreeOps.setGroupCollapsed(nextSnap, path, collapsed = true))
                                        }
                                        return
                                    }
                                    // 2. Free-floating window -> stash bounds and hide it.
                                    val floatIdx = dockSnapshot.floating.indexOfFirst { fw -> fw.tabs.any { it in targetPanels } }
                                    if (floatIdx >= 0) {
                                        hiddenFloatingByShortcut[primaryPanel] = dockSnapshot.floating[floatIdx]
                                        commitDockSnapshot(
                                            dockSnapshot.copy(floating = dockSnapshot.floating.filterIndexed { i, _ -> i != floatIdx })
                                        )
                                        return
                                    }
                                    // 3. Currently hidden -> restore cached floating window or reopen in dock tree.
                                    val cached = hiddenFloatingByShortcut.remove(primaryPanel)
                                    if (cached != null && cached.tabs.none { it in dockSnapshot.allPanels }) {
                                        val maxZ = maxOf(
                                            dockSnapshot.floating.maxOfOrNull { it.zIndex } ?: 0,
                                            dockSnapshot.pluginWindows.maxOfOrNull { it.zIndex } ?: 0
                                        )
                                        commitDockSnapshot(
                                            dockSnapshot.copy(floating = dockSnapshot.floating + cached.copy(zIndex = maxZ + 1))
                                        )
                                        return
                                    }
                                    val toggled = DockTreeOps.togglePanel(dockSnapshot, primaryPanel) ?: return
                                    val reopenedDocked = DockTreeOps.findDockedGroupPath(toggled.root, setOf(primaryPanel))
                                    val finalSnap = if (reopenedDocked != null && reopenedDocked.second.collapsed) {
                                        DockTreeOps.setGroupCollapsed(toggled, reopenedDocked.first, collapsed = false, activatePanel = primaryPanel)
                                    } else {
                                        toggled
                                    }
                                    commitDockSnapshot(finalSnap)
                                }
                                SideEffect { dockShortcutHandlerRef[0] = ::toggleWorkspaceAreaByShortcut }
                                DisposableEffect(Unit) { onDispose { dockShortcutHandlerRef[0] = null } }
                                // Keep the legacy layout flags in sync with the dock snapshot while docking is active
                                LaunchedEffect(useDockingWorkspace, settings.enableDockingWorkspace) {
                                    if (!useDockingWorkspace) return@LaunchedEffect
                                    // Portrait draws Library/Assistant as floating drawers, so their flags must
                                    // stay user-driven instead of following the dock tree.
                                    if (isCompactPhoneStudio || !isLandscape) return@LaunchedEffect
                                    val lib = dockSnapshot.isVisible(DockPanelId.LIBRARY)
                                    val ai = dockSnapshot.isVisible(DockPanelId.AI_ASSISTANT)
                                    val bottom = dockSnapshot.isVisible(DockPanelId.DEVICE_RACK) ||
                                        dockSnapshot.isVisible(DockPanelId.PIANO_ROLL)
                                    if (settings.layout.showResourceBrowser != lib ||
                                        settings.layout.showAiAssistant != ai ||
                                        settings.layout.showBottomDock != bottom
                                    ) {
                                        updateSettings(
                                            settings.copy(
                                                layout = settings.layout.copy(
                                                    showResourceBrowser = lib,
                                                    showAiAssistant = ai,
                                                    showBottomDock = bottom
                                                )
                                            )
                                        )
                                    }
                                }
                                // Mirror open AAP GUIs into workspace plugin windows (ADD-only so reloads keep window position!)
                                LaunchedEffect(activeAapGuiTargets, useDockingWorkspace) {
                                    if (!useDockingWorkspace) return@LaunchedEffect
                                    val existing = dockSnapshot.pluginWindows
                                    val missing = activeAapGuiTargets.filter { target ->
                                        existing.none { it.trackIndex == target.trackIndex && it.slotIndex == target.slotIndex }
                                    }
                                    if (missing.isEmpty()) return@LaunchedEffect
                                    var maxZ = existing.maxOfOrNull { it.zIndex } ?: 0
                                    val added = missing.map { target ->
                                        maxZ += 1
                                        DockPluginWindow(
                                            trackIndex = target.trackIndex,
                                            slotIndex = target.slotIndex,
                                            xDp = 72f + (maxZ % 6) * 26f,
                                            yDp = 48f + (maxZ % 6) * 22f,
                                            widthDp = 520f,
                                            heightDp = 380f,
                                            zIndex = maxZ
                                        )
                                    }
                                    commitDockSnapshot(dockSnapshot.copy(pluginWindows = existing + added))
                                }
                                // Portrait: Library + Assistant are ALWAYS floating drawers, so keep them out of the
                                // dock tree (prevents them flickering between floating and docked panes) and restore
                                // them when back in landscape.
                                var portraitSavedLandscapeEdgePanels by remember { mutableStateOf<Set<DockPanelId>>(emptySet()) }
                                LaunchedEffect(isCompactPhoneStudio, isLandscape, useDockingWorkspace) {
                                    if (!useDockingWorkspace) return@LaunchedEffect
                                    val portraitDrawer = isCompactPhoneStudio || !isLandscape
                                    val floatingOnly = listOf(DockPanelId.LIBRARY, DockPanelId.AI_ASSISTANT)
                                    if (portraitDrawer) {
                                        var snap = dockSnapshot
                                        var changed = false
                                        val hiddenNow = mutableSetOf<DockPanelId>()
                                        floatingOnly.forEach { id ->
                                            if (snap.isVisible(id)) {
                                                hiddenNow.add(id)
                                                val next = DockTreeOps.togglePanel(snap, id)
                                                if (next != null) {
                                                    snap = next
                                                    changed = true
                                                }
                                            }
                                        }
                                        if (hiddenNow.isNotEmpty()) {
                                            portraitSavedLandscapeEdgePanels = portraitSavedLandscapeEdgePanels + hiddenNow
                                        }
                                        if (changed) commitDockSnapshot(snap)
                                    } else {
                                        val toRestore = portraitSavedLandscapeEdgePanels.filterNot { dockSnapshot.isVisible(it) }
                                        if (toRestore.isNotEmpty()) {
                                            commitDockSnapshot(DockTreeOps.ensurePanels(dockSnapshot, toRestore))
                                            portraitSavedLandscapeEdgePanels = emptySet()
                                        }
                                    }
                                }
                                var showDockPanelsMenu by remember { mutableStateOf(false) }
                                SideEffect { dockingWorkspaceActive = useDockingWorkspace }
                                val renderAiAssistantPanel: @Composable (Boolean, Modifier) -> Unit = { showResizeSplitter, panelModifier ->
                                    val activeAiTrack = project.tracks.getOrNull(selectedTrackIndex)
                                    val activeAiClip = activeAiTrack?.clips?.firstOrNull { it.id == selectedClipId }
                                    val curProv = settings.aiConfig.activeProvider
                                    val curBalance = curProv?.id?.let { aiBalanceByProvider[it] }

                                    fun refreshActiveBalance() {
                                        val prov = settings.aiConfig.activeProvider ?: return
                                        if (aiBalanceLoading) return
                                        aiBalanceLoading = true
                                        scope.launch {
                                            val res = DawAiApiClient.fetchProviderBalance(prov)
                                            aiBalanceLoading = false
                                            res.onSuccess { info ->
                                                aiBalanceByProvider = aiBalanceByProvider + (prov.id to info)
                                            }
                                        }
                                    }

                                    fun auditionSelectedPatchForAi() {
                                        val trk = project.tracks.getOrNull(selectedTrackIndex) ?: return
                                        if (!trk.isMidiTrack || aiAttachmentBusy) return
                                        aiAttachmentBusy = true
                                        scope.launch {
                                            try {
                                                val att = withContext(Dispatchers.IO) {
                                                    val probeProj = DawAiContextBuilder.buildInstrumentAuditionProject(trk)
                                                    val tmpWav = File(context.cacheDir, "irides_patch_aud_${System.currentTimeMillis()}.wav")
                                                    val ok = engine.renderProjectToWav(probeProj, tmpWav, maxBeatsCap = 6.0)
                                                    val encoded = if (ok) DawAiApiClient.encodeCompactMono16kWavBase64(tmpWav, maxSeconds = 4.0) else null
                                                    runCatching { tmpWav.delete() }
                                                    val instName = trk.devices.firstOrNull { it.isInstrument }?.displayName ?: trk.name
                                                    val paramDump = trk.devices.joinToString(" | ") { dev ->
                                                        val ps = dev.parameters.joinToString(",") { "${it.id}:${it.name}=${"%.2f".format(it.normalized())}" }
                                                        "s${dev.slotIndex}(${dev.displayName}):$ps"
                                                    }
                                                    AiMediaAttachment(
                                                        kind = AiAttachmentKind.PATCH_AUDITION,
                                                        displayName = "${trk.name} (${"%.1f".format(encoded?.second ?: 3.0)}s)",
                                                        mimeType = "audio/wav",
                                                        base64Data = encoded?.first,
                                                        durationSec = encoded?.second,
                                                        textSummary = "[PATCH_AUDITION Track#${trk.index} '${trk.name}' inst='$instName': 3s audition audio of current synth/instrument + FX chain attached. Params: $paramDump]"
                                                    )
                                                }
                                                aiPendingAttachments = (aiPendingAttachments + att).takeLast(4)
                                                statusBanner = strings.iridesPatchAuditionAdded(trk.name)
                                            } catch (t: Throwable) {
                                                DiagnosticLogger.logRuntimeError("PatchAudition", "Audition render failed", t)
                                            } finally {
                                                aiAttachmentBusy = false
                                            }
                                        }
                                    }

                                    fun launchIridesTurn(userPromptText: String, regenerateMsgId: Long?) {
                                        // Allow seamless user interjection while AI is streaming!
                                        if (aiStreaming != null) {
                                            if (regenerateMsgId != null) return
                                            aiActiveJob?.cancel()
                                            aiActiveJob = null
                                            aiStreaming = null
                                        }
                                        val targetSessionKey = currentProjectSessionKey
                                        val sessionSnapshot = aiMessagesByProject[targetSessionKey].orEmpty()
                                        // DSH-style stable prefix: NEVER slice with takeLast(4); preserve deterministic turns so KV-cache hits!
                                        val priorTurns = sessionSnapshot
                                            .takeWhile { regenerateMsgId == null || it.id != regenerateMsgId }
                                            .filter { m -> m.isUser || m.activeVersion?.error == null }
                                            .map { m ->
                                                val v = m.activeVersion
                                                AiChatTurn(
                                                    role = if (m.isUser) "user" else "assistant",
                                                    content = if (v?.plan != null) "${v.plan.summary}: ${v.plan.explanation}" else m.text
                                                )
                                            }
                                        val attachmentsSnapshot = if (regenerateMsgId == null) aiPendingAttachments else emptyList()
                                        if (regenerateMsgId == null) aiPendingAttachments = emptyList()
                                        val effectivePrompt = userPromptText.ifBlank {
                                            if (settings.language == AppLanguage.ZH_CN) "请根据我附带的乐谱/音频/音色试听内容进行音乐分析与编曲处理。"
                                            else "Analyze the attached sheet music / audio / MIDI / patch audition and arrange accordingly."
                                        }
                                        val cfgSnapshot = settings.aiConfig
                                        val langSnapshot = settings.language
                                        val provSnapshot = cfgSnapshot.activeProvider
                                        val provName = provSnapshot?.displayName ?: "-"
                                        val provProto = provSnapshot?.protocol?.name ?: "UNKNOWN"
                                        val modelName = cfgSnapshot.resolvedModelId
                                        val projSnapshot = project
                                        val selTrkSnapshot = selectedTrackIndex
                                        val selClipSnapshot = selectedClipId
                                        val telSnap = engine.telemetry.value
                                        val liveStateSnapshot = DawAiLiveWorkspaceState(
                                            isPlaying = telSnap.playing,
                                            cpuLoadPercent = telSnap.cpuLoadPercent,
                                            masterPeakL = telSnap.masterPeakL,
                                            masterPeakR = telSnap.masterPeakR,
                                            busGainReduction = projSnapshot.mixBuses.mapNotNull { b ->
                                                val slot = b.devices.firstOrNull {
                                                    it.pluginId == DemoProjectFactory.BUILTIN_COMP_PLUGIN_ID
                                                }?.slotIndex ?: return@mapNotNull null
                                                engine.readBusGainReductionDb(b.id, slot)?.let { "${b.name}:${"%.1f".format(it)}dB" }
                                            }.joinToString(",").ifBlank { null },
                                            checkedTrackIndices = checkedTrackIndices,
                                            checkedClipKeys = checkedClipKeys,
                                            activeBottomTab = activeBottomTab.name,
                                            showBottomDock = settings.layout.showBottomDock,
                                            showKeyboardDock = settings.layout.showKeyboardDock,
                                            defaultGridSnap = settings.defaultGridSnap.label,
                                            clipGridSnap = settings.clipGridSnap.label,
                                            noteSnapEnabled = settings.noteSnapEnabled,
                                            clipSnapEnabled = settings.clipSnapEnabled,
                                            newClipLoopByDefault = settings.newClipLoopByDefault,
                                            autoPauseAfterLastClip = settings.autoPauseAfterLastClip,
                                            remoteBridgeHost = connectedLanServer?.let { "${it.hostName}(${it.host})" },
                                            remoteVocalEnabled = settings.remoteVocalServerEnabled,
                                            remotePluginCount = discoveredLanPlugins.size,
                                            preferredVocalVoicebankId = aiSelectedVocalVoicebankId
                                        )
                                        val rawCtxSnapshot = DawAiContextBuilder.buildPromptContext(
                                            project = projSnapshot,
                                            selectedTrackIndex = selTrkSnapshot,
                                            selectedClipId = selClipSnapshot,
                                            playheadBeat = telSnap.beatPosition,
                                            userPrompt = effectivePrompt,
                                            liveState = liveStateSnapshot,
                                            importedSoundFonts = aiSoundFontBanks
                                        )
                                        // Project Context Delta Elision: avoid re-sending identical project dump on follow-up turns!
                                        val ctxHash = rawCtxSnapshot.hashCode()
                                        val ctxSnapshot = if (regenerateMsgId == null && priorTurns.isNotEmpty() && lastSentCtxHashBySession[targetSessionKey] == ctxHash) {
                                            "[CTX_UNCHANGED]"
                                        } else {
                                            lastSentCtxHashBySession[targetSessionKey] = ctxHash
                                            rawCtxSnapshot
                                        }
                                        val userMsgId = System.nanoTime()
                                        if (regenerateMsgId == null) {
                                            setSessionAiMessages(
                                                targetSessionKey,
                                                sessionSnapshot + AiCopilotMessage(
                                                    id = userMsgId,
                                                    isUser = true,
                                                    timestampMs = System.currentTimeMillis(),
                                                    text = effectivePrompt,
                                                    attachmentLabels = attachmentsSnapshot.map { it.displayName }
                                                )
                                            )
                                        }
                                        aiStreaming = IridesStreamingState(
                                            targetMessageId = regenerateMsgId,
                                            modelId = modelName
                                        )
                                        val job = scope.launch {
                                            try {
                                                // Optional Multimodal Audio Input: attach compact 16kHz mono WAV (up to 12s)
                                                var audioB64: String? = null
                                                val hasUserAudioAtt = attachmentsSnapshot.any {
                                                    it.kind in listOf(AiAttachmentKind.AUDIO, AiAttachmentKind.PATCH_AUDITION, AiAttachmentKind.HUM_RECORDING) &&
                                                        !it.base64Data.isNullOrBlank()
                                                }
                                                if (cfgSnapshot.enableAudioInput && !hasUserAudioAtt) {
                                                    val encoded = withContext(Dispatchers.IO) {
                                                        val selClipObj = projSnapshot.tracks.getOrNull(selTrkSnapshot)
                                                            ?.clips?.firstOrNull { it.id == selClipSnapshot }
                                                        val directFile = selClipObj?.audioFilePath?.let { File(it) }?.takeIf { it.exists() }
                                                        if (directFile != null) {
                                                            DawAiApiClient.encodeCompactMono16kWavBase64(directFile, maxSeconds = 12.0)
                                                        } else {
                                                            val tmpWav = File(context.cacheDir, "irides_listen_tmp.wav")
                                                            val ok = engine.renderProjectToWav(projSnapshot, tmpWav, maxBeatsCap = 16.0)
                                                            val resEnc = if (ok) DawAiApiClient.encodeCompactMono16kWavBase64(tmpWav, maxSeconds = 12.0) else null
                                                            runCatching { tmpWav.delete() }
                                                            resEnc
                                                        }
                                                    }
                                                    if (encoded != null) {
                                                        audioB64 = encoded.first
                                                        if (regenerateMsgId == null) {
                                                            setSessionAiMessages(
                                                                targetSessionKey,
                                                                aiMessagesByProject[targetSessionKey].orEmpty().map { m ->
                                                                    if (m.id == userMsgId) m.copy(audioAttachedSec = encoded.second) else m
                                                                }
                                                            )
                                                        }
                                                    }
                                                }

                                                val activeSkillsSnap = settings.aiSkills.filter { it.id in settings.enabledAiSkillIds }
                                                val result = DawAiApiClient.requestDawPlan(
                                                    config = cfgSnapshot,
                                                    language = langSnapshot,
                                                    projectContext = ctxSnapshot,
                                                    history = priorTurns,
                                                    userPrompt = effectivePrompt,
                                                    audioWavBase64 = audioB64,
                                                    attachments = attachmentsSnapshot,
                                                    cacheSessionKey = targetSessionKey,
                                                    generatorToolsEnabled = settings.aiGeneratorToolsEnabled,
                                                    activeSkills = activeSkillsSnap,
                                                    installedVoicebanks = vocalVoicebanks,
                                                    discoveredClapPlugins = discoveredClap,
                                                    discoveredAapPlugins = discoveredAap,
                                                    discoveredLanPlugins = discoveredLanPlugins,
                                                    pluginNotes = settings.pluginNotes,
                                                    preferredVocalVoicebankId = aiSelectedVocalVoicebankId,
                                                    onProgress = { prog ->
                                                        aiStreaming = IridesStreamingState(
                                                            targetMessageId = regenerateMsgId,
                                                            modelId = modelName,
                                                            thinkingText = prog.thinkingText,
                                                            contentText = prog.contentText,
                                                            approxOutputTokens = prog.approxOutputTokens,
                                                            elapsedMs = prog.elapsedMs,
                                                            tokensPerSec = prog.tokensPerSec
                                                        )
                                                    }
                                                )
                                                val newVersion = when (result) {
                                                    is AiRequestResult.Success -> {
                                                        if (result.plan.actions.isEmpty() && result.rawText.trimStart().startsWith("{")) {
                                                            DiagnosticLogger.logAiParseFallback(provName, modelName, result.rawText)
                                                        }
                                                        IridesPlanVersion(
                                                            timestampMs = System.currentTimeMillis(),
                                                            providerName = provName,
                                                            modelId = modelName,
                                                            thinkingText = result.thinkingText,
                                                            rawText = result.rawText,
                                                            plan = result.plan,
                                                            usage = result.usage
                                                        )
                                                    }
                                                    is AiRequestResult.Error -> {
                                                        DiagnosticLogger.logAiError(provName, modelName, provProto, result.message)
                                                        IridesPlanVersion(
                                                            timestampMs = System.currentTimeMillis(),
                                                            providerName = provName,
                                                            modelId = modelName,
                                                            thinkingText = result.thinkingText,
                                                            error = result.message,
                                                            usage = AiUsageStats(elapsedMs = result.elapsedMs)
                                                        )
                                                    }
                                                }
                                                val latestList = aiMessagesByProject[targetSessionKey].orEmpty()
                                                if (regenerateMsgId == null) {
                                                    setSessionAiMessages(
                                                        targetSessionKey,
                                                        latestList + AiCopilotMessage(
                                                            isUser = false,
                                                            timestampMs = newVersion.timestampMs,
                                                            text = newVersion.plan?.explanation ?: newVersion.error.orEmpty(),
                                                            versions = listOf(newVersion),
                                                            activeVersionIndex = 0
                                                        )
                                                    )
                                                } else {
                                                    setSessionAiMessages(
                                                        targetSessionKey,
                                                        latestList.map { m ->
                                                            if (m.id == regenerateMsgId) {
                                                                val nextVers = m.versions + newVersion
                                                                m.copy(
                                                                    versions = nextVers,
                                                                    activeVersionIndex = nextVers.lastIndex
                                                                )
                                                            } else m
                                                        }
                                                    )
                                                }
                                                if (result is AiRequestResult.Success && curBalance != null) {
                                                    refreshActiveBalance()
                                                }
                                            } catch (_: kotlinx.coroutines.CancellationException) {
                                                val partial = aiStreaming
                                                if (partial != null && (partial.thinkingText.isNotBlank() || partial.contentText.isNotBlank())) {
                                                    val stoppedVer = IridesPlanVersion(
                                                        timestampMs = System.currentTimeMillis(),
                                                        providerName = provName,
                                                        modelId = modelName,
                                                        thinkingText = partial.thinkingText,
                                                        error = if (langSnapshot == AppLanguage.ZH_CN) "已手动停止生成" else "Generation stopped",
                                                        usage = AiUsageStats(
                                                            completionTokens = partial.approxOutputTokens,
                                                            totalTokens = partial.approxOutputTokens,
                                                            isEstimated = true,
                                                            elapsedMs = partial.elapsedMs,
                                                            tokensPerSec = partial.tokensPerSec
                                                        )
                                                    )
                                                    if (regenerateMsgId == null) {
                                                        setSessionAiMessages(
                                                            targetSessionKey,
                                                            aiMessagesByProject[targetSessionKey].orEmpty() + AiCopilotMessage(
                                                                isUser = false,
                                                                timestampMs = stoppedVer.timestampMs,
                                                                text = stoppedVer.error.orEmpty(),
                                                                versions = listOf(stoppedVer),
                                                                activeVersionIndex = 0
                                                            )
                                                        )
                                                    }
                                                }
                                            } finally {
                                                aiStreaming = null
                                                aiActiveJob = null
                                            }
                                        }
                                        aiActiveJob = job
                                    }

                                    // Auto-fetch balance once when opening sidebar for a ready provider
                                    LaunchedEffect(curProv?.id, showAiCopilot) {
                                        if (showAiCopilot && curProv != null && curProv.isReady && curProv.id !in aiBalanceByProvider) {
                                            refreshActiveBalance()
                                        }
                                    }

                                    Row(modifier = Modifier.fillMaxHeight()) {
                                        if (showResizeSplitter) {
                                            VerticalResizeSplitter(
                                                onDragStart = {
                                                    draggingAssistantWidthDp = assistantPanelWidthDp.coerceIn(190f, 440f)
                                                },
                                                onDragDeltaPx = { deltaPx ->
                                                    val deltaDp = -deltaPx / density.density
                                                    val base = draggingAssistantWidthDp ?: assistantPanelWidthDp
                                                    draggingAssistantWidthDp = (base + deltaDp).coerceIn(88f, 440f)
                                                },
                                                onDragEnd = {
                                                    val finalW = draggingAssistantWidthDp
                                                    draggingAssistantWidthDp = null
                                                    if (finalW != null) {
                                                        if (finalW < 120f) {
                                                            updateSettings(settings.copy(layout = settings.layout.copy(showAiAssistant = false)))
                                                        } else {
                                                            assistantPanelWidthDp = finalW.coerceIn(190f, 440f)
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                        val assistantBody: @Composable () -> Unit = {
                                        IridesAssistantPanel(
                                            language = settings.language,
                                            aiConfig = settings.aiConfig,
                                            activeTrackName = activeAiTrack?.name ?: "-",
                                            activeClipName = activeAiClip?.name,
                                            messages = aiMessages,
                                            streaming = aiStreaming,
                                            balanceInfo = curBalance,
                                            balanceLoading = aiBalanceLoading,
                                            pendingAttachments = aiPendingAttachments,
                                            attachmentBusy = aiAttachmentBusy,
                                            isDictating = aiIsDictating,
                                            isHumRecording = aiIsHumRecording,
                                            humRecordSeconds = aiHumRecordSeconds,
                                            dictatedTextEvent = aiDictatedTextEvent,
                                            canUndo = canUndo,
                                            onSelectModel = { provId, modelId ->
                                                updateSettings(
                                                    settings.copy(
                                                        aiConfig = settings.aiConfig.copy(
                                                            activeProviderId = provId,
                                                            activeModelId = modelId
                                                        )
                                                    )
                                                )
                                            },
                                            onCycleThinkingMode = { nextMode ->
                                                updateSettings(
                                                    settings.copy(
                                                        aiConfig = settings.aiConfig.copy(thinkingMode = nextMode)
                                                    )
                                                )
                                            },
                                            onToggleAudioInput = { enabled ->
                                                updateSettings(
                                                    settings.copy(
                                                        aiConfig = settings.aiConfig.copy(enableAudioInput = enabled)
                                                    )
                                                )
                                            },
                                            onRefreshBalance = { refreshActiveBalance() },
                                            onPickAttachmentFile = {
                                                aiAttachFileLauncher.launch(arrayOf("image/*", "audio/*", "audio/midi", "audio/x-midi", "*/*"))
                                            },
                                            onAuditionCurrentPatch = { auditionSelectedPatchForAi() },
                                            onRemoveAttachment = { attId ->
                                                aiPendingAttachments = aiPendingAttachments.filterNot { it.id == attId }
                                            },
                                            onStartDictation = { requestAiVoiceMode("dictate") },
                                            onStopDictation = { stopSpeechDictationInternal() },
                                            onStartHumRecording = { requestAiVoiceMode("hum") },
                                            onStopHumRecording = { stopHumRecordingInternal() },
                                            onSendPrompt = { userText -> launchIridesTurn(userText, null) },
                                            onSubmitQuestionAnswers = { ansText -> launchIridesTurn(ansText, null) },
                                            aiSkills = settings.aiSkills,
                                            enabledSkillIds = settings.enabledAiSkillIds,
                                            onToggleSkill = { skillId ->
                                                val nextIds = if (skillId in settings.enabledAiSkillIds) {
                                                    settings.enabledAiSkillIds - skillId
                                                } else {
                                                    settings.enabledAiSkillIds + skillId
                                                }
                                                updateSettings(settings.copy(enabledAiSkillIds = nextIds))
                                            },
                                            onSaveCustomSkill = { customSkill ->
                                                val clean = customSkill.copy(isBuiltIn = false)
                                                val exists = settings.aiSkills.any { it.id == clean.id && !it.isBuiltIn }
                                                val nextSkills = if (exists) {
                                                    settings.aiSkills.map { if (it.id == clean.id && !it.isBuiltIn) clean else it }
                                                } else {
                                                    settings.aiSkills + clean
                                                }
                                                updateSettings(
                                                    settings.copy(
                                                        aiSkills = nextSkills,
                                                        enabledAiSkillIds = settings.enabledAiSkillIds + clean.id
                                                    )
                                                )
                                            },
                                            onDeleteCustomSkill = { skillId ->
                                                updateSettings(
                                                    settings.copy(
                                                        aiSkills = settings.aiSkills.filterNot { it.id == skillId && !it.isBuiltIn },
                                                        enabledAiSkillIds = settings.enabledAiSkillIds - skillId
                                                    )
                                                )
                                            },
                                            onStopGenerating = { aiActiveJob?.cancel() },
                                            onRegenerate = { msgId ->
                                                val idx = aiMessages.indexOfFirst { it.id == msgId }
                                                val prevUser = if (idx > 0) {
                                                    aiMessages.subList(0, idx).lastOrNull { it.isUser }?.text
                                                } else null
                                                if (!prevUser.isNullOrBlank()) {
                                                    launchIridesTurn(prevUser, msgId)
                                                }
                                            },
                                            onSelectVersion = { msgId, verIdx ->
                                                updateCurrentAiMessages { list ->
                                                    list.map { m ->
                                                        if (m.id == msgId) {
                                                            m.copy(activeVersionIndex = verIdx.coerceIn(0, (m.versions.size - 1).coerceAtLeast(0)))
                                                        } else m
                                                    }
                                                }
                                            },
                                            onApplyVersion = { msgId, verId ->
                                                val msg = aiMessages.firstOrNull { it.id == msgId } ?: return@IridesAssistantPanel
                                                val ver = msg.versions.firstOrNull { it.id == verId } ?: return@IridesAssistantPanel
                                                val plan = ver.plan ?: return@IridesAssistantPanel

                                                val otherApplied = msg.versions.firstOrNull { it.id != verId && it.isApplied }
                                                val baseProject = if (!ver.isApplied && otherApplied?.preApplySnapshot != null) {
                                                    otherApplied.preApplySnapshot
                                                } else {
                                                    project
                                                }
                                                val prevBpm = project.bpm
                                                val needsFull = (!ver.isApplied && otherApplied?.preApplySnapshot != null)
                                                val res = DawAiCommandExecutor.applyPlan(
                                                    project = baseProject,
                                                    plan = plan,
                                                    settings = settings,
                                                    selectedTrackIndex = selectedTrackIndex.coerceIn(0, (baseProject.tracks.size - 1).coerceAtLeast(0)),
                                                    selectedClipId = selectedClipId,
                                                    installedVoicebanks = vocalVoicebanks,
                                                    discoveredClapPlugins = discoveredClap,
                                                    discoveredAapPlugins = discoveredAap,
                                                    discoveredLanPlugins = discoveredLanPlugins,
                                                    preferredVocalVoicebankId = aiSelectedVocalVoicebankId,
                                                    maxTrackLimit = effectiveMaxTrackCount(),
                                                    importedSoundFonts = aiSoundFontBanks
                                                )
                                                val forceFullReload = needsFull || res.requiresFullReload
                                                commitProject(
                                                    res.updatedProject,
                                                    fullEngineReload = forceFullReload,
                                                    label = "Irides: ${plan.summary.take(18)}"
                                                )
                                                if (!forceFullReload) {
                                                    if (res.updatedProject.bpm != prevBpm) {
                                                        engine.setBpm(res.updatedProject.bpm)
                                                    }
                                                    if (res.updatedProject.metronomeEnabled != baseProject.metronomeEnabled) {
                                                        engine.setMetronome(res.updatedProject.metronomeEnabled)
                                                    }
                                                    if (res.updatedProject.loopEnabled != baseProject.loopEnabled ||
                                                        res.updatedProject.loopStartBeat != baseProject.loopStartBeat ||
                                                        res.updatedProject.loopEndBeat != baseProject.loopEndBeat
                                                    ) {
                                                        engine.setLoop(
                                                            res.updatedProject.loopEnabled,
                                                            res.updatedProject.loopStartBeat,
                                                            res.updatedProject.loopEndBeat
                                                        )
                                                    }
                                                    engine.syncAllTrackMixers(res.updatedProject)
                                                    // Light path for mixer-only AI edits: syncMixGraph applies control
                                                    // changes in place and rebuilds the graph only when topology moved.
                                                    if (!engine.syncMixGraph(res.updatedProject)) {
                                                        engine.loadProject(res.updatedProject)
                                                    }
                                                    res.modifiedTrackIndices.forEach { tIdx ->
                                                        val updatedTrack = res.updatedProject.tracks.getOrNull(tIdx)
                                                        val prevTrack = baseProject.tracks.getOrNull(tIdx)
                                                        if (updatedTrack != null) {
                                                            engine.syncTrackDevicesInPlace(res.updatedProject, tIdx)
                                                            updatedTrack.devices.forEach { dev ->
                                                                val prevDev = prevTrack?.devices?.firstOrNull {
                                                                    it.slotIndex == dev.slotIndex && it.pluginId == dev.pluginId
                                                                }
                                                                val prevById = prevDev?.parameters?.associateBy { it.id }.orEmpty()
                                                                dev.parameters.forEach { pm ->
                                                                    val oldVal = prevById[pm.id]?.value
                                                                    if (oldVal == null || kotlin.math.abs(oldVal - pm.value) > 1e-4f) {
                                                                        engine.setDeviceParameterWithGroups(
                                                                            res.updatedProject,
                                                                            tIdx,
                                                                            dev.slotIndex,
                                                                            pm.id,
                                                                            pm.value
                                                                        )
                                                                    }
                                                                }
                                                            }
                                                            syncTrackClipsAndVocal(res.updatedProject, tIdx, vocalDebounceMs = 0L)
                                                        }
                                                    }
                                                }
                                                res.newPlayheadBeat?.let { engine.seekToBeat(it) }
                                                res.newSelectedTrackIndex?.let { selectedTrackIndex = it }
                                                res.newSelectedClipId?.let { selectedClipId = it }
                                                updateCurrentAiMessages { list ->
                                                    list.map { m ->
                                                        if (m.id == msgId) {
                                                            m.copy(
                                                                versions = m.versions.map { v ->
                                                                    when (v.id) {
                                                                        verId -> v.copy(isApplied = true, preApplySnapshot = baseProject)
                                                                        else -> if (v.isApplied) v.copy(isApplied = false, preApplySnapshot = null) else v
                                                                    }
                                                                }
                                                            )
                                                        } else m
                                                    }
                                                }
                                                statusBanner = strings.aiAppliedToast(plan.summary)
                                            },
                                            onRevertVersion = { msgId, verId ->
                                                val msg = aiMessages.firstOrNull { it.id == msgId } ?: return@IridesAssistantPanel
                                                val ver = msg.versions.firstOrNull { it.id == verId } ?: return@IridesAssistantPanel
                                                val snap = ver.preApplySnapshot ?: return@IridesAssistantPanel
                                                commitProject(
                                                    snap,
                                                    fullEngineReload = true,
                                                    label = "Revert: ${(ver.plan?.summary ?: "Irides").take(16)}"
                                                )
                                                selectedTrackIndex = selectedTrackIndex.coerceIn(0, (snap.tracks.size - 1).coerceAtLeast(0))
                                                selectedClipId = snap.tracks.getOrNull(selectedTrackIndex)?.clips?.firstOrNull()?.id
                                                updateCurrentAiMessages { list ->
                                                    list.map { m ->
                                                        if (m.id == msgId) {
                                                            m.copy(
                                                                versions = m.versions.map { v ->
                                                                    if (v.id == verId) v.copy(isApplied = false, preApplySnapshot = null) else v
                                                                }
                                                            )
                                                        } else m
                                                    }
                                                }
                                                statusBanner = strings.iridesRevertedToast(ver.plan?.summary ?: "Irides")
                                            },
                                            onCopyError = { errText ->
                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                cm?.setPrimaryClip(ClipData.newPlainText("IridesError", errText))
                                                statusBanner = strings.aboutDiagCopied
                                            },
                                            onUndo = { performUndo() },
                                            onClearChat = {
                                                aiActiveJob?.cancel()
                                                aiStreaming = null
                                                updateCurrentAiMessages { emptyList() }
                                            },
                                            onOpenAiSettings = {
                                                settingsInitialCategory = SettingsCategory.AI_COPILOT
                                                showSettingsDialog = true
                                            },
                                            onClose = {
                                                updateSettings(
                                                    settings.copy(
                                                        layout = settings.layout.copy(showAiAssistant = false)
                                                    )
                                                )
                                            },
                                            availableVoicebanks = vocalVoicebanks,
                                            selectedVocalVoicebankId = aiSelectedVocalVoicebankId,
                                            onSelectVocalVoicebank = { aiSelectedVocalVoicebankId = it },
                                            pluginNotes = settings.pluginNotes,
                                            liveContextBadge = run {
                                                val isZhCtx = settings.language == AppLanguage.ZH_CN
                                                val bpb = project.beatsPerBar.coerceAtLeast(1.0)
                                                val beatSnap = engine.telemetry.value.beatPosition
                                                val barNum = kotlin.math.floor(beatSnap / bpb).toInt() + 1
                                                val beatInBarNum = kotlin.math.floor(beatSnap % bpb).toInt() + 1
                                                val noteNames = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
                                                val scaleTag = if (project.scaleEnabled) {
                                                    "${noteNames[project.scaleRoot.coerceIn(0, 11)]} ${strings.scaleTypeName(project.scaleType)}"
                                                } else {
                                                    if (isZhCtx) "无调式约束" else "Free Scale"
                                                }
                                                val playPrefix = if (isPlaying) "▶ " else ""
                                                "$playPrefix${if (isZhCtx) "第${barNum}.${beatInBarNum}拍" else "Bar $barNum.$beatInBarNum"} · ${"%.0f".format(project.bpm)} BPM · $scaleTag"
                                            },
                                            liveContextDetails = run {
                                                val isZhCtx = settings.language == AppLanguage.ZH_CN
                                                val list = mutableListOf<String>()
                                                val bpb = project.beatsPerBar.coerceAtLeast(1.0)
                                                val beatSnap = engine.telemetry.value.beatPosition
                                                val barNum = kotlin.math.floor(beatSnap / bpb).toInt() + 1
                                                val beatInBarNum = kotlin.math.floor(beatSnap % bpb).toInt() + 1
                                                list.add(
                                                    if (isZhCtx) {
                                                        "走带：${if (isPlaying) "播放中" else "已暂停"} · 第 $barNum 小节第 $beatInBarNum 拍 · 循环${if (project.loopEnabled) "开" else "关"} · 节拍器${if (project.metronomeEnabled) "开" else "关"}"
                                                    } else {
                                                        "Transport: ${if (isPlaying) "Playing" else "Paused"} · Bar $barNum.$beatInBarNum · Loop ${if (project.loopEnabled) "ON" else "OFF"} · Metro ${if (project.metronomeEnabled) "ON" else "OFF"}"
                                                    }
                                                )
                                                val selTrkDesc = activeAiTrack?.let { t ->
                                                    "#${t.index} ${t.name} (${t.trackType.name})"
                                                } ?: "-"
                                                val selClipDesc = activeAiClip?.let { c ->
                                                    if (c.isAudioClip) {
                                                        "${c.name} [Audio %.1fs]".format(c.audioDurationSec)
                                                    } else {
                                                        "${c.name} [${c.notes.size}N]"
                                                    }
                                                } ?: "-"
                                                list.add(
                                                    if (isZhCtx) "当前选中：音轨 $selTrkDesc · 片段 $selClipDesc"
                                                    else "Selected: Track $selTrkDesc · Clip $selClipDesc"
                                                )
                                                if (checkedTrackIndices.isNotEmpty() || checkedClipKeys.isNotEmpty()) {
                                                    list.add(
                                                        if (isZhCtx) "复选范围：${checkedTrackIndices.size} 条音轨 · ${checkedClipKeys.size} 个片段"
                                                        else "Checked: ${checkedTrackIndices.size} track(s) · ${checkedClipKeys.size} clip(s)"
                                                    )
                                                }
                                                val tabLabel = when (activeBottomTab) {
                                                    BottomDetailTab.DEVICE_CHAIN -> if (isZhCtx) "效果器/乐器链" else "Device Chain"
                                                    BottomDetailTab.PIANO_ROLL -> if (isZhCtx) "钢琴窗/音频编辑" else "Piano Roll / Audio"
                                                }
                                                list.add(
                                                    if (isZhCtx) "工作区与设置：底栏${if (settings.layout.showBottomDock) tabLabel else "收起"} · 音符网格 ${settings.defaultGridSnap.label} · 片段吸附 ${settings.clipGridSnap.label}"
                                                    else "Workspace: Dock ${if (settings.layout.showBottomDock) tabLabel else "Hidden"} · Grid ${settings.defaultGridSnap.label} · Clip ${settings.clipGridSnap.label}"
                                                )
                                                val pcInfo = connectedLanServer?.let { srv ->
                                                    if (isZhCtx) "电脑桥接：已连 ${srv.hostName}（${discoveredLanPlugins.size} 插件 · 云端歌声${if (settings.remoteVocalServerEnabled) "开" else "关"}）"
                                                    else "PC Bridge: ${srv.hostName} (${discoveredLanPlugins.size} plugins · Cloud Vocal ${if (settings.remoteVocalServerEnabled) "ON" else "OFF"})"
                                                }
                                                if (pcInfo != null) list.add(pcInfo)
                                                list
                                            },
                                            modifier = if (showResizeSplitter) Modifier.fillMaxSize() else panelModifier
                                        )
                                        }
                                        if (showResizeSplitter) {
                                            StudioWorkspacePane(
                                                modifier = panelModifier
                                            ) {
                                                assistantBody()
                                            }
                                        } else {
                                            assistantBody()
                                        }
                                    }
                                }
                                Column(
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    // 1. Floating Glass Top Transport Bar (collects telemetryFlow internally!)
                                    CompositionLocalProvider(LocalStudioContentBackdrop provides contentBackdrop) {
                                    TransportBar(
                                        telemetryFlow = engine.telemetry,
                                        timeSigNumerator = project.timeSigNumerator,
                                        timeSigDenominator = project.timeSigDenominator,
                                        globalScaleEnabled = project.scaleEnabled,
                                        globalScaleRoot = project.scaleRoot,
                                        globalScaleType = project.scaleType,
                                        globalScaleSnapEnabled = globalScaleSnapEnabled,
                                        onToggleGlobalScaleSnap = {
                                            globalScaleSnapEnabled = !globalScaleSnapEnabled
                                        },
                                        isRecording = isRecording,
                                        countInRemaining = countInRemaining,
                                        countInBeats = settings.countInBeats,
                                        countInSoundType = settings.countInSoundType,
                                        recordOverdub = settings.recordOverdub,
                                        masterVolume = project.masterVolume,
                                        canUndo = canUndo,
                                        canRedo = canRedo,
                                        showResourceBrowser = settings.layout.showResourceBrowser,
                                        hasUnsavedChanges = isDirty,
                                        isSaving = isSavingProject,
                                        onSaveProject = { triggerManualSave() },
                                        showHistoryPopover = showHistoryPopover,
                                        showBottomDock = settings.layout.showBottomDock,
                                        showKeyboard = settings.layout.showKeyboardDock,
                                        showInfoBar = settings.layout.showInfoBar,
                                        showFilePopover = showFilePopover,
                                        aiCopilotEnabled = settings.aiConfig.enabled,
                                        showAiCopilot = showAiCopilot,
                                        metronomeRecordOnly = settings.recordOnlyMetronome,
                                        onToggleMetronomeRecordOnly = { on ->
                                            updateSettings(settings.copy(recordOnlyMetronome = on))
                                        },
                                        compactTwoRow = isCompactPhoneStudio || studioMaxWidth < 720.dp,
                                        midiDeviceCount = connectedMidiDevices.size,
                                        lastMidiActivityMs = lastMidiActivityMs,
                                        onNavigateHome = { requestNavigateHome() },
                                        onToggleResourceBrowser = {
                                            // Portrait: the Library is a floating drawer, so it is driven by the
                                            // layout flag (never by the dock tree) to avoid flickering in/out.
                                            if (useDockingWorkspace && !(isCompactPhoneStudio || !isLandscape)) {
                                                toggleDockPanel(DockPanelId.LIBRARY)
                                            } else {
                                                updateSettings(
                                                    settings.copy(
                                                        layout = settings.layout.copy(
                                                            showResourceBrowser = !settings.layout.showResourceBrowser
                                                        )
                                                    )
                                                )
                                            }
                                        },
                                        onToggleHistoryPopover = {
                                            showFilePopover = false
                                            showHistoryPopover = !showHistoryPopover
                                        },
                                        onToggleFilePopover = {
                                            showHistoryPopover = false
                                            val nextOpen = !showFilePopover
                                            showFilePopover = nextOpen
                                            if (nextOpen) {
                                                scope.launch(Dispatchers.IO) {
                                                    val freshList = storage.listProjects()
                                                    withContext(Dispatchers.Main) {
                                                        savedProjects = freshList
                                                    }
                                                }
                                            }
                                        },
                                        onToggleAiCopilot = {
                                            // Portrait: the Assistant is a floating drawer driven by the layout flag.
                                            if (useDockingWorkspace && !(isCompactPhoneStudio || !isLandscape)) {
                                                toggleDockPanel(DockPanelId.AI_ASSISTANT)
                                            } else {
                                                updateSettings(
                                                    settings.copy(
                                                        layout = settings.layout.copy(
                                                            showAiAssistant = !settings.layout.showAiAssistant
                                                        )
                                                    )
                                                )
                                            }
                                        },
                                        showAiToggle = !useDockingWorkspace || isPortraitDrawerMode,
                                        showBottomDockToggle = !useDockingWorkspace,
                                        showDockPanelsButton = useDockingWorkspace,
                                        dockPanelsMenuExpanded = showDockPanelsMenu,
                                        onDockPanelsMenuExpandedChange = { showDockPanelsMenu = it },
                                        dockPanelsMenuContent = {
                                            val menuSnapshot = if (isPortraitDrawerMode) {
                                                // Reflect live portrait drawer visibility for LIBRARY / AI_ASSISTANT in the menu
                                                dockSnapshot
                                            } else dockSnapshot
                                            DockPanelsMenuContent(
                                                snapshot = menuSnapshot,
                                                isPanelVisibleOverride = if (isPortraitDrawerMode) { id ->
                                                    when (id) {
                                                        DockPanelId.LIBRARY -> settings.layout.showResourceBrowser
                                                        DockPanelId.AI_ASSISTANT -> settings.layout.showAiAssistant
                                                        else -> dockSnapshot.isVisible(id)
                                                    }
                                                } else null,
                                                titleOf = { id -> strings.dockPanelTitle(id) },
                                                iconOf = { id -> dockPanelIcon(id) },
                                                onTogglePanel = { panel ->
                                                    if (isPortraitDrawerMode && (panel == DockPanelId.LIBRARY || panel == DockPanelId.AI_ASSISTANT)) {
                                                        updateSettings(
                                                            settings.copy(
                                                                layout = when (panel) {
                                                                    DockPanelId.LIBRARY -> settings.layout.copy(
                                                                        showResourceBrowser = !settings.layout.showResourceBrowser
                                                                    )
                                                                    DockPanelId.AI_ASSISTANT -> settings.layout.copy(
                                                                        showAiAssistant = !settings.layout.showAiAssistant
                                                                    )
                                                                    else -> settings.layout
                                                                }
                                                            )
                                                        )
                                                    } else {
                                                        toggleDockPanel(panel)
                                                    }
                                                },
                                                onResetLayout = {
                                                    showDockPanelsMenu = false
                                                    val base = DockTreeOps.defaultSnapshot()
                                                    if (isPortraitDrawerMode) {
                                                        var s = base
                                                        DockTreeOps.togglePanel(s, DockPanelId.LIBRARY)?.let { s = it }
                                                        DockTreeOps.togglePanel(s, DockPanelId.AI_ASSISTANT)?.let { s = it }
                                                        commitDockSnapshot(s)
                                                        updateSettings(
                                                            settings.copy(
                                                                dockLayoutEncoded = DockLayoutCodec.encode(s),
                                                                layout = settings.layout.copy(
                                                                    showResourceBrowser = false,
                                                                    showAiAssistant = false,
                                                                    showBottomDock = true
                                                                )
                                                            )
                                                        )
                                                    } else {
                                                        commitDockSnapshot(base)
                                                    }
                                                }
                                            )
                                        },
                                        onToggleInfoBar = {
                                            updateSettings(
                                                settings.copy(
                                                    layout = settings.layout.copy(
                                                        showInfoBar = !settings.layout.showInfoBar
                                                    )
                                                )
                                            )
                                        },
                                        onUndo = { performUndo() },
                                        onRedo = { performRedo() },
                                        onPlay = { engine.play() },
                                        onStop = {
                                            if (isRecording || countInRemaining > 0) stopRecordingAndCommit()
                                            engine.stop()
                                        },
                                        onToggleRecord = { toggleRecording() },
                                        onToggleOverdub = {
                                            updateSettings(settings.copy(recordOverdub = !settings.recordOverdub))
                                        },
                                        onReturnToZero = {
                                            val curBeat = engine.telemetry.value.beatPosition
                                            val targetBeat = if (
                                                project.loopEnabled &&
                                                project.loopEndBeat > project.loopStartBeat + 0.05 &&
                                                kotlin.math.abs(curBeat - project.loopStartBeat) > 0.08
                                            ) {
                                                project.loopStartBeat.coerceAtLeast(0.0)
                                            } else {
                                                0.0
                                            }
                                            engine.seekToBeat(targetBeat)
                                            arrangeScrollToBeatEvent = System.nanoTime() to targetBeat
                                        },
                                        onToggleLoop = {
                                            val next = !project.loopEnabled
                                            commitProject(project.copy(loopEnabled = next))
                                            engine.setLoop(next, project.loopStartBeat, project.loopEndBeat)
                                        },
                                        onToggleMetronome = {
                                            val next = !project.metronomeEnabled
                                            commitProject(project.copy(metronomeEnabled = next))
                                            engine.setMetronome(next)
                                        },
                                        onCountInBeatsChange = { beats ->
                                            updateSettings(settings.copy(countInBeats = beats))
                                        },
                                        onCountInSoundTypeChange = { st ->
                                            updateSettings(settings.copy(countInSoundType = st))
                                            engine.setMetronomeSoundType(st)
                                        },
                                        onBpmDragStart = { pushDragCheckpoint() },
                                        onBpmChange = { bpm ->
                                            previewProject(project.copy(bpm = bpm))
                                            engine.setBpm(bpm)
                                        },
                                        onGlobalTimeSigChange = { num, den ->
                                            commitProject(ClipArrangementOps.applyGlobalTimeSignature(project, num, den))
                                            infoBarHint = "${strings.globalTimeSigTitle}: $num/$den"
                                        },
                                        onGlobalScaleChange = { enabled, root, type ->
                                            commitProject(ClipArrangementOps.applyGlobalScale(project, enabled, root, type))
                                            infoBarHint = "${strings.globalScaleTitle}: ${if (enabled) strings.scaleTypeName(type) else "OFF"}"
                                        },
                                        onAuditionScaleKeyDown = { pitch ->
                                            val targetIdx = project.tracks.getOrNull(selectedTrackIndex)
                                                ?.takeIf { it.isMidiTrack || it.isVocalTrack }?.index
                                                ?: project.tracks.firstOrNull { it.isMidiTrack || it.isVocalTrack }?.index
                                                ?: 0
                                            engine.noteOn(targetIdx, pitch.coerceIn(0, 127), 0.82f)
                                        },
                                        onAuditionScaleKeyUp = { pitch ->
                                            val targetIdx = project.tracks.getOrNull(selectedTrackIndex)
                                                ?.takeIf { it.isMidiTrack || it.isVocalTrack }?.index
                                                ?: project.tracks.firstOrNull { it.isMidiTrack || it.isVocalTrack }?.index
                                                ?: 0
                                            engine.noteOff(targetIdx, pitch.coerceIn(0, 127))
                                        },
                                        onMasterVolumeChange = { vol ->
                                            previewProject(project.copy(masterVolume = vol))
                                            engine.setMasterVolume(vol)
                                        },
                                        onToggleBottomDock = {
                                            if (useDockingWorkspace) {
                                                toggleDockPanel(DockPanelId.DEVICE_RACK)
                                            } else {
                                                updateSettings(
                                                    settings.copy(
                                                        layout = settings.layout.copy(
                                                            showBottomDock = !settings.layout.showBottomDock
                                                        )
                                                    )
                                                )
                                            }
                                        },
                                        onToggleKeyboard = {
                                            updateSettings(
                                                settings.copy(
                                                    layout = settings.layout.copy(
                                                        showKeyboardDock = !settings.layout.showKeyboardDock
                                                    )
                                                )
                                            )
                                        },
                                        onOpenSettings = {
                                            audioOutputDevices = AudioDeviceCatalog.listOutputDevices(context)
                                            audioInputDevices = AudioDeviceCatalog.listInputDevices(context)
                                            engine.refreshAudioStats()
                                            midiManager.rescan()
                                            settingsInitialCategory = SettingsCategory.GENERAL
                                            showSettingsDialog = true
                                        },
                                        onInfoHint = { hint -> infoBarHint = hint }
                                    )
                                    }

    // 2. Main Studio Workspace Row:
                                    //    LEFT/CENTER: [Resource Browser | Arrangement View] + [Bottom Dock (Device Chain / Piano Roll)]
                                    //    RIGHT:       [Docked Resizable Irides Assistant Sidebar] (landscape) or [Floating Right Drawer] (portrait)
                                    // Portrait always uses the floating drawer for the assistant (never the dock sidebar),
                                    // so it can't end up hidden inside a dock tab.
                                    val usePortraitAiDrawer = isCompactPhoneStudio || !isLandscape
                                    BoxWithConstraints(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                            .captureStudioBackdrop(contentBackdrop)
                                    ) {
                                        val totalWorkspacePx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                                        val showBottom = settings.layout.showBottomDock && selectedTrack != null
                                        var draggingBottomRatio by remember { mutableStateOf<Float?>(null) }
                                        var draggingResourceWidthDp by remember { mutableStateOf<Float?>(null) }
                                        val savedRatioForActiveTab = remember(
                                            settings.independentDockHeights,
                                            activeBottomTab,
                                            settings.layout.bottomPanelRatio,
                                            settings.layout.deviceRackPanelRatio,
                                            settings.layout.pianoRollPanelRatio
                                        ) {
                                            if (!settings.independentDockHeights) {
                                                settings.layout.bottomPanelRatio
                                            } else when (activeBottomTab) {
                                                BottomDetailTab.DEVICE_CHAIN -> settings.layout.deviceRackPanelRatio
                                                BottomDetailTab.PIANO_ROLL -> settings.layout.pianoRollPanelRatio
                                            }
                                        }.coerceIn(0.15f, 1.0f)
                                        val bottomRatio = (draggingBottomRatio ?: savedRatioForActiveTab).coerceIn(0.15f, 1.0f)
                                        val bottomMaximized = showBottom && bottomRatio >= 0.94f
                                        val dockHeightDp = if (bottomMaximized) maxHeight else (maxHeight * bottomRatio)
                                        val maxAssistDp = (maxWidth * 0.52f).coerceIn(190.dp, 440.dp)
                                        val minAssistDp = 190.dp.coerceAtMost(maxAssistDp)
                                        val liveAssistW = draggingAssistantWidthDp
                                        val clampedAssistW = if (liveAssistW != null) {
                                            liveAssistW.dp.coerceIn(88.dp, maxAssistDp)
                                        } else {
                                            assistantPanelWidthDp.dp.coerceIn(minAssistDp, maxAssistDp)
                                        }
                                        val missingAudioClipKeys = remember(project, mediaCheckVersion, clipLoadingProgress.size) {
                                            val out = HashSet<Pair<Int, String>>()
                                            project.tracks.forEach { t ->
                                                t.clips.forEach { c ->
                                                    val ap = c.audioFilePath
                                                    val key = t.index to c.id
                                                    if (c.isAudioClip && !ap.isNullOrBlank() && !ap.startsWith("__loading__/") && key !in clipLoadingProgress) {
                                                        val resolved = if (File(ap).isAbsolute) File(ap) else storage.resolveProjectSampleFile(project.name, ap)
                                                        if (resolved == null || !resolved.isFile) out.add(key)
                                                    }
                                                }
                                            }
                                            out
                                        }

                                                            val renderLibraryPanel: @Composable (Modifier) -> Unit = { m ->
                                                                ResourceBrowserPanel(
                                                                    currentProjectName = project.name,
                                                                    savedProjects = savedProjects,
                                                                    projectFolders = projectFolders,
                                                                    audioFolders = settings.audioFolders,
                                                                    audioFolderAssignments = settings.audioFolderAssignments,
                                                                    resourceFavorites = settings.resourceFavorites,
                                                                    resourceCustomColors = settings.resourceCustomColors,
                                                                    discoveredAapPlugins = discoveredAap,
                                                                    discoveredClapPlugins = discoveredClap,
                                                                    discoveredLanPlugins = discoveredLanPlugins,
                                                                    connectedLanServer = connectedLanServer,
                                                                    vocalVoicebanks = vocalVoicebanks,
                                                                    importedAudioFiles = importedAudioFiles,
                                                                    importedSoundFonts = importedSoundFonts,
                                                                    pluginNotes = settings.pluginNotes,
                                                                    onImportSoundFont = { soundFontImportLauncher.launch(arrayOf("*/*")) },
                                                                    onDeleteSoundFont = { f -> SoundFontStore.delete(f.path); importedSoundFonts = SoundFontStore.scan(context) },
                                                soundFontPool = soundFontPoolSnapshot,
                                                                    onApplyImportedSoundFont = { f, bank, program -> applyImportedSoundFont(f, bank, program) },
                                                                    onSavePluginNote = { noteKey, noteText ->
                                                                        val nextNotes = settings.pluginNotes.toMutableMap()
                                                                        if (noteText.isBlank()) nextNotes.remove(noteKey) else nextNotes[noteKey] = noteText.trim()
                                                                        updateSettings(settings.copy(pluginNotes = nextNotes))
                                                                    },
                                                                    doubleTapAction = settings.pluginDoubleTapAction,
                                                                    previewPlayingProjectFileName = previewPlayingFile,
                                                                    previewLoadingProjectFileName = previewLoadingFile,
                                                                    previewProjectProgress = previewProgress,
                                                                    previewProjectPositionMs = previewPositionMs,
                                                                    previewProjectDurationMs = previewDurationMs,
                                                                    onSeekProjectPreview = { frac -> previewPlayer.seekTo(frac) },
                                                                    previewPlayingAudioPath = previewPlayingSamplePath,
                                                                    previewPlayingInstrumentId = previewPlayingInstrumentId,
                                                                    previewLoadingInstrumentId = previewLoadingInstrumentId,
                                                                    previewSampleProgress = samplePreviewProgress,
                                                                    previewSamplePositionMs = samplePreviewPositionMs,
                                                                    previewSampleDurationMs = samplePreviewDurationMs,
                                                                    onSeekSamplePreview = { frac -> samplePreviewPlayer.seekTo(frac) },
                                                                    onTogglePreviewProject = { meta -> togglePreviewProject(meta) },
                                                                    onOpenProject = { meta ->
                                                                        requestOpenProjectFromLibrary(meta, closeResourceBrowser = false)
                                                                    },
                                                                    onNewProject = { createNewBlankProjectInStudio() },
                                                                    onImportProjectFile = { importProjectLauncher.launch(arrayOf("*/*")) },
                                                                    onRenameProject = { meta, newName ->
                                                                        if (previewPlayingFile == meta.fileName || previewLoadingFile == meta.fileName) cancelHomePreview()
                                                                        storage.renameProject(meta.fileName, newName)
                                                                        savedProjects = storage.listProjects()
                                                                    },
                                                                    onDuplicateProject = { meta ->
                                                                        storage.duplicateProject(meta.fileName)
                                                                        savedProjects = storage.listProjects()
                                                                    },
                                                                    onExportProject = { meta -> homeExportMeta = meta },
                                                                    onDeleteProjects = { fileNames ->
                                                                        if (fileNames.isNotEmpty()) {
                                                                            pendingDeleteProjectFiles = fileNames.toSet()
                                                                        }
                                                                    },
                                                                    onCreateProjectFolder = { name, parentId ->
                                                                        storage.createFolder(name, TrackColorResolver.resolveNewTrackColor(settings), parentId)
                                                                        projectFolders = storage.listFolders()
                                                                    },
                                                                    onRenameProjectFolder = { fid, newName ->
                                                                        storage.renameFolder(fid, newName)
                                                                        projectFolders = storage.listFolders()
                                                                    },
                                                                    onUpdateProjectFolderColor = { fid, col ->
                                                                        storage.updateFolderColor(fid, col)
                                                                        projectFolders = storage.listFolders()
                                                                    },
                                                                    onDeleteProjectFolder = { fid ->
                                                                        storage.deleteFolder(fid)
                                                                        projectFolders = storage.listFolders()
                                                                        savedProjects = storage.listProjects()
                                                                    },
                                                                    onMoveProjectsToFolder = { fns, fid ->
                                                                        storage.moveProjectsToFolder(fns, fid)
                                                                        savedProjects = storage.listProjects()
                                                                    },
                                                                    onCreateAudioFolder = { name, parentId -> createAudioFolder(name, parentId) },
                                                                    onRenameAudioFolder = { fid, newName -> renameAudioFolder(fid, newName) },
                                                                    onUpdateAudioFolderColor = { fid, col -> updateAudioFolderColor(fid, col) },
                                                                    onDeleteAudioFolder = { fid -> deleteAudioFolder(fid) },
                                                                    onMoveAudioToFolder = { fns, fid -> moveAudioToFolder(fns, fid) },
                                                                    onToggleFavorite = { id -> toggleResourceFavorite(id) },
                                                                    onSetFavoritesBatch = { ids, fav -> setResourceFavoritesBatch(ids, fav) },
                                                                    onSetResourceColor = { id, col -> setResourceCustomColor(id, col) },
                                                                    onTogglePreviewAudio = { f -> togglePreviewAudioFile(f) },
                                                                    onTogglePreviewInstrument = { inst -> togglePreviewInstrument(inst) },
                                                                    onRenameAudioFile = { f, newName -> renameImportedAudioFile(f, newName) },
                                                                    onDeleteAudioFiles = { list -> deleteImportedAudioFiles(list) },
                                                                    onRescanAap = {
                                                                        engine.scanAapPlugins()
                                                                        engine.scanClapPlugins()
                                                                        engine.scanVocalVoicebanks()
                                                                    },
                                                                    onImportClapClick = { importClapLauncher.launch(arrayOf("*/*")) },
                                                                    onImportVoicebankClick = { importVoicebankLauncher.launch(arrayOf("*/*")) },
                                                                    onOpenDiffSingerHub = { showDiffSingerHub = true },
                                                                    onOpenLanBridgeSettings = {
                                                                        settingsInitialCategory = SettingsCategory.PLUGINS
                                                                        showSettingsDialog = true
                                                                    },
                                                                    onImportAudioClick = {
                                                                        pendingAudioImportTrackIdx = null
                                                                        importAudioLauncher.launch(arrayOf("audio/*"))
                                                                    },
                                                                    onQuickApplyItem = { item -> applyResourceToTrack(item, safeTrackIdx) },
                                                                    onCreateTrackWithItem = { item -> createTrackWithResource(item) },
                                                                    onDragStart = { item, rootPos ->
                                                                        draggingResource = item
                                                                        resourceDragRootPos = rootPos
                                                                        val isAudioItem = !item.audioFilePath.isNullOrBlank()
                                                                        mixerDropStripId = mixerStripHits.values.firstOrNull { it.bounds.contains(rootPos) }?.id
                                                                        val overRack = !isAudioItem && (deviceRackBounds?.contains(rootPos) == true)
                                                                        isDroppingOnDeviceRack = overRack
                                                                        if (overRack) {
                                                                            resourceDropTrackIdx = null
                                                                            resourceHeaderInsertTrackIdx = null
                                                                            isDroppingOnEmptyArrangement = false
                                                                        } else {
                                                                            val hit = hitTrackAtRootPos(rootPos)
                                                                            if (isAudioItem && hit != null && rootPos.x <= trackHeaderRightX) {
                                                                                resourceHeaderInsertTrackIdx = hit
                                                                                resourceDropTrackIdx = null
                                                                                isDroppingOnEmptyArrangement = false
                                                                            } else if (hit != null) {
                                                                                resourceHeaderInsertTrackIdx = null
                                                                                resourceDropTrackIdx = hit
                                                                                isDroppingOnEmptyArrangement = false
                                                                            } else {
                                                                                resourceHeaderInsertTrackIdx = null
                                                                                resourceDropTrackIdx = null
                                                                                isDroppingOnEmptyArrangement = canDropCreateNewTrack(item) && (arrangementBounds?.contains(rootPos) == true)
                                                                            }
                                                                        }
                                                                    },
                                                                    onDragMove = { delta ->
                                                                        resourceDragRootPos += delta
                                                                        mixerDropStripId = mixerStripHits.values.firstOrNull { it.bounds.contains(resourceDragRootPos) }?.id
                                                                        val item = draggingResource
                                                                        val isAudioItem = !(item?.audioFilePath.isNullOrBlank())
                                                                        val overRack = !isAudioItem && (deviceRackBounds?.contains(resourceDragRootPos) == true)
                                                                        isDroppingOnDeviceRack = overRack
                                                                        if (overRack) {
                                                                            resourceDropTrackIdx = null
                                                                            resourceHeaderInsertTrackIdx = null
                                                                            isDroppingOnEmptyArrangement = false
                                                                        } else {
                                                                            val hit = hitTrackAtRootPos(resourceDragRootPos)
                                                                            if (isAudioItem && hit != null && resourceDragRootPos.x <= trackHeaderRightX) {
                                                                                resourceHeaderInsertTrackIdx = hit
                                                                                resourceDropTrackIdx = null
                                                                                isDroppingOnEmptyArrangement = false
                                                                            } else if (hit != null) {
                                                                                resourceHeaderInsertTrackIdx = null
                                                                                resourceDropTrackIdx = hit
                                                                                isDroppingOnEmptyArrangement = false
                                                                            } else {
                                                                                resourceHeaderInsertTrackIdx = null
                                                                                resourceDropTrackIdx = null
                                                                                isDroppingOnEmptyArrangement = canDropCreateNewTrack(item) && (arrangementBounds?.contains(resourceDragRootPos) == true)
                                                                            }
                                                                        }
                                                                    },
                                                                    onDragEnd = {
                                                                        val item = draggingResource
                                                                        val dstTrack = resourceDropTrackIdx
                                                                        val headerInsert = resourceHeaderInsertTrackIdx
                                                                        val dropRack = isDroppingOnDeviceRack
                                                                        val dropEmpty = isDroppingOnEmptyArrangement
                                                                        val dropStrip = mixerDropStripId
                                                                        draggingResource = null
                                                                        mixerDropStripId = null
                                                                        resourceDropTrackIdx = null
                                                                        resourceHeaderInsertTrackIdx = null
                                                                        isDroppingOnDeviceRack = false
                                                                        isDroppingOnEmptyArrangement = false
                                                                        if (item != null) {
                                                                            val stripHit = dropStrip?.let { mixerStripHits[it] }
                                                                            when {
                                                                                // Dropped on a mixer strip: tracks take any resource like the arrangement
                                                                                // header does, buses and master take FX as a new insert.
                                                                                stripHit != null && stripHit.isTrack -> applyResourceToTrack(item, stripHit.trackIndex)
                                                                                stripHit != null && item.fxPluginId != null -> {
                                                                                    val cur = latestProject
                                                                                    val pid = item.fxPluginId!!
                                                                                    val slotOf = { used: Set<Int> ->
                                                                                        var slot = 0
                                                                                        while (slot in used) slot++
                                                                                        slot
                                                                                    }
                                                                                    if (stripHit.id == "master") {
                                                                                        if (cur.masterInserts.size < 8) {
                                                                                            val dev = applyFxPresetOverrides(
                                                                                                DemoProjectFactory.createBuiltinFxDevice(slotOf(cur.masterInserts.map { it.slotIndex }.toSet()), pid),
                                                                                                presetParams = item.fxPresetParams,
                                                                                                presetName = item.fxPresetName
                                                                                            )
                                                                                            commitProject(cur.copy(masterInserts = sortDevicesBySlot(cur.masterInserts + dev)), label = "+ ${item.name}")
                                                                                        }
                                                                                    } else {
                                                                                        val bus = cur.mixBuses.firstOrNull { it.id == stripHit.id }
                                                                                        if (bus != null && bus.devices.size < 8) {
                                                                                            val dev = applyFxPresetOverrides(
                                                                                                DemoProjectFactory.createBuiltinFxDevice(slotOf(bus.devices.map { it.slotIndex }.toSet()), pid),
                                                                                                presetParams = item.fxPresetParams,
                                                                                                presetName = item.fxPresetName
                                                                                            )
                                                                                            commitProject(
                                                                                                cur.copy(mixBuses = cur.mixBuses.map { b -> if (b.id == stripHit.id) b.copy(devices = sortDevicesBySlot(b.devices + dev)) else b }),
                                                                                                label = "+ ${item.name}"
                                                                                            )
                                                                                        }
                                                                                    }
                                                                                }
                                                                                dropRack -> applyResourceToTrack(item, safeTrackIdx)
                                                                                headerInsert != null && !item.audioFilePath.isNullOrBlank() -> {
                                                                                    insertNewAudioTrackWithSample(item, headerInsert)
                                                                                }
                                                                                dstTrack != null -> applyResourceToTrack(item, dstTrack)
                                                                                dropEmpty && canDropCreateNewTrack(item) -> createTrackWithResource(item)
                                                                            }
                                                                        }
                                                                    },
                                                                    onDragCancel = {
                                                                        draggingResource = null
                                                                        resourceDropTrackIdx = null
                                                                        resourceHeaderInsertTrackIdx = null
                                                                        isDroppingOnDeviceRack = false
                                                                        isDroppingOnEmptyArrangement = false
                                                                    },
                                                                    modifier = m
                                                                )
                                                            }
                                                    val renderArrangementPanel: @Composable (Modifier) -> Unit = { m ->
                                                        ArrangementView(
                                                            project = project,
                                                            toolbarTrailing = classicViewSwitch,
                                                            playheadBeatProvider = { smoothPlayheadState.value },
                                                            isPlaying = isPlaying,
                                                            playheadFollowMode = settings.playheadFollowMode,
                                                            smoothReturnAndLoopScrollAnimation = settings.smoothReturnAndLoopScrollAnimation,
                                                            scrollToBeatEvent = arrangeScrollToBeatEvent,
                                                            trackMetersProvider = { trackMetersState.value },
                                                            recordingPreviews = recordingPreviews,
                                                            vocalClipRenderProgress = vocalClipRenderProgress,
                                                            clipLoadingProgress = clipLoadingProgress.toMap(),
                                                            missingAudioClipKeys = missingAudioClipKeys,
                                                            onClearAllBrokenClips = {
                                                                if (missingAudioClipKeys.isNotEmpty()) {
                                                                    val cur = latestProject
                                                                    var removedCount = 0
                                                                    val affectedTracks = mutableSetOf<Int>()
                                                                    val nextTracks = cur.tracks.map { t ->
                                                                        val kept = t.clips.filterNot { c ->
                                                                            val isBroken = (t.index to c.id) in missingAudioClipKeys
                                                                            if (isBroken) {
                                                                                removedCount++
                                                                                affectedTracks.add(t.index)
                                                                            }
                                                                            isBroken
                                                                        }
                                                                        if (kept.size == t.clips.size) t else t.copy(clips = kept)
                                                                    }
                                                                    if (removedCount > 0) {
                                                                        val nextProj = cur.copy(tracks = nextTracks)
                                                                        commitProject(nextProj, fullEngineReload = true, label = strings.menuClearAllBrokenClips)
                                                                        checkedClipKeys = checkedClipKeys - missingAudioClipKeys
                                                                        if (selectedClipId != null && (selectedTrackIndex to selectedClipId!!) in missingAudioClipKeys) {
                                                                            selectedClipId = nextTracks.getOrNull(selectedTrackIndex)?.clips?.firstOrNull()?.id
                                                                        }
                                                                        mediaCheckVersion++
                                                                        statusBanner = strings.clearedBrokenClipsToast(removedCount)
                                                                    }
                                                                }
                                                            },
                                                            trackHeightMode = settings.trackHeightMode,
                                                            trackHeightDp = settings.trackHeightDp,
                                                            layout = settings.layout,
                                                            clipGridSnap = settings.clipGridSnap,
                                                            clipSnapEnabled = settings.clipSnapEnabled,
                                                            snapSensitivity = settings.snapSensitivity,
                                                            clipDoubleTapAction = settings.clipDoubleTapAction,
                                                            trackDoubleTapAction = settings.trackDoubleTapAction,
                                                            showLyricsOnMidiClips = settings.showLyricsOnMidiClips,
                                                            hasClipClipboard = clipClipboard.isNotEmpty(),
                                                            onCutClips = { keys ->
                                                                val curProj = latestProject
                                                                val found = keys.mapNotNull { (ti, cid) ->
                                                                    curProj.tracks.getOrNull(ti)?.clips?.firstOrNull { it.id == cid }?.let { ti to it }
                                                                }
                                                                if (found.isNotEmpty()) {
                                                                    val minTrk = found.minOf { it.first }
                                                                    val minBeat = found.minOf { it.second.startBeat }
                                                                    clipClipboard = found.map { (ti, c) ->
                                                                        (ti - minTrk) to c.copy(startBeat = (c.startBeat - minBeat).coerceAtLeast(0.0))
                                                                    }
                                                                    val byTrack = keys.groupBy({ it.first }, { it.second })
                                                                    val updatedTracks = curProj.tracks.map { t ->
                                                                        val rmIds = byTrack[t.index]?.toSet() ?: return@map t
                                                                        t.copy(clips = t.clips.filterNot { it.id in rmIds })
                                                                    }
                                                                    val nextProj = curProj.copy(tracks = updatedTracks)
                                                                    commitProject(nextProj, label = "${strings.menuCut} ${found.size}")
                                                                    byTrack.keys.forEach { ti -> syncTrackClipsAndVocal(nextProj, ti, vocalDebounceMs = 0L) }
                                                                    checkedClipKeys = emptySet()
                                                                    if (selectedClipId != null && keys.any { it.second == selectedClipId }) {
                                                                        selectedClipId = nextProj.tracks.getOrNull(selectedTrackIndex)?.clips?.firstOrNull()?.id
                                                                    }
                                                                    statusBanner = if (settings.language == AppLanguage.ZH_CN) "已剪切 ${found.size} 个片段" else "Cut ${found.size} clip(s)"
                                                                }
                                                            },
                                                            onCopyClips = { keys ->
                                                                val curProj = latestProject
                                                                val found = keys.mapNotNull { (ti, cid) ->
                                                                    curProj.tracks.getOrNull(ti)?.clips?.firstOrNull { it.id == cid }?.let { ti to it }
                                                                }
                                                                if (found.isNotEmpty()) {
                                                                    val minTrk = found.minOf { it.first }
                                                                    val minBeat = found.minOf { it.second.startBeat }
                                                                    clipClipboard = found.map { (ti, c) ->
                                                                        (ti - minTrk) to c.copy(startBeat = (c.startBeat - minBeat).coerceAtLeast(0.0))
                                                                    }
                                                                    statusBanner = if (settings.language == AppLanguage.ZH_CN) "已复制 ${found.size} 个片段" else "Copied ${found.size} clip(s)"
                                                                }
                                                            },
                                                            onPasteClipsAt = { dstTrackIdx, dstBeat ->
                                                                val curProj = latestProject
                                                                if (clipClipboard.isNotEmpty() && curProj.tracks.isNotEmpty()) {
                                                                    val safeBeat = dstBeat.coerceAtLeast(0.0)
                                                                    val additionsByTrack = mutableMapOf<Int, MutableList<MidiClipModel>>()
                                                                    var firstPastedTrack: Int? = null
                                                                    var firstPastedClipId: String? = null
                                                                    val nowTs = System.currentTimeMillis()
                                                                    clipClipboard.forEachIndexed { idx, (relTrack, srcClip) ->
                                                                        val ti = (dstTrackIdx + relTrack).coerceIn(0, curProj.tracks.lastIndex)
                                                                        val dstTrack = curProj.tracks[ti]
                                                                        val compatible = when {
                                                                            dstTrack.isGroupTrack -> false
                                                                            srcClip.isAudioClip -> dstTrack.isAudioTrack
                                                                            else -> dstTrack.acceptsNoteClips
                                                                        }
                                                                        if (compatible) {
                                                                            val newId = "paste_${ti}_${idx}_$nowTs"
                                                                            val pasted = srcClip.copy(
                                                                                id = newId,
                                                                                colorHex = dstTrack.colorHex,
                                                                                startBeat = safeBeat + srcClip.startBeat,
                                                                                notes = srcClip.notes.map { it.copy(id = MidiNoteIdGenerator.next()) }
                                                                            )
                                                                            additionsByTrack.getOrPut(ti) { mutableListOf() }.add(pasted)
                                                                            if (firstPastedClipId == null) {
                                                                                firstPastedTrack = ti
                                                                                firstPastedClipId = newId
                                                                            }
                                                                        }
                                                                    }
                                                                    if (additionsByTrack.isNotEmpty()) {
                                                                        val updatedTracks = curProj.tracks.map { t ->
                                                                            val added = additionsByTrack[t.index] ?: return@map t
                                                                            t.copy(clips = ClipArrangementOps.resolveNonOverlapping(t.clips, added))
                                                                        }
                                                                        val nextProj = curProj.copy(tracks = updatedTracks)
                                                                        val pastedCount = additionsByTrack.values.sumOf { it.size }
                                                                        commitProject(nextProj, label = "${strings.menuPaste} $pastedCount")
                                                                        additionsByTrack.keys.forEach { ti -> syncTrackClipsAndVocal(nextProj, ti, vocalDebounceMs = 0L) }
                                                                        firstPastedTrack?.let { selectedTrackIndex = it }
                                                                        firstPastedClipId?.let { selectedClipId = it }
                                                                        statusBanner = if (settings.language == AppLanguage.ZH_CN) "已粘贴 $pastedCount 个片段" else "Pasted $pastedCount clip(s)"
                                                                    } else {
                                                                        statusBanner = if (settings.language == AppLanguage.ZH_CN) "目标音轨类型与剪贴板片段不匹配" else "Target track type does not match clipboard clips"
                                                                    }
                                                                }
                                                            },
                                                            waveformStyle = settings.waveformStyle,
                                                            waveformDetail = settings.waveformDetail,
                                                            clipNotePreviewColorMode = settings.clipNotePreviewColorMode,
                                                            selectedTrackIndex = safeTrackIdx,
                                                            selectedClipId = selectedClip?.id,
                                                            checkedTrackIndices = checkedTrackIndices,
                                                            checkedClipKeys = checkedClipKeys,
                                                            resourceDropTrackIndex = resourceDropTrackIdx,
                                                            resourceHeaderInsertTrackIndex = resourceHeaderInsertTrackIdx,
                                                            isDropEmptyCreateTrack = isDroppingOnEmptyArrangement,
                                                            externalDragRootPos = if (draggingResource != null) resourceDragRootPos else null,
                                                            onHeaderRightXInRoot = { rx -> trackHeaderRightX = rx },
                                                            onTrackRowBoundsInRoot = { idx, rect -> trackRowBounds[idx] = rect },
                                                            onToggleTrackChecked = { idx ->
                                                                checkedTrackIndices = if (idx in checkedTrackIndices) {
                                                                    checkedTrackIndices - idx
                                                                } else {
                                                                    checkedTrackIndices + idx
                                                                }
                                                            },
                                                            onSetTrackCheckedBatch = { indices, checked ->
                                                                checkedTrackIndices = if (checked) {
                                                                    checkedTrackIndices + indices
                                                                } else {
                                                                    checkedTrackIndices - indices
                                                                }
                                                            },
                                                            onToggleClipChecked = { ti, cid ->
                                                                val key = ti to cid
                                                                checkedClipKeys = if (key in checkedClipKeys) {
                                                                    checkedClipKeys - key
                                                                } else {
                                                                    checkedClipKeys + key
                                                                }
                                                            },
                                                            onSetClipCheckedBatch = { keys, checked ->
                                                                checkedClipKeys = if (checked) {
                                                                    checkedClipKeys + keys
                                                                } else {
                                                                    checkedClipKeys - keys
                                                                }
                                                            },
                                                            isMultiTouchSuppressed = {
                                                                studioMultiTouchActive ||
                                                                    (SystemClock.uptimeMillis() - lastStudioMultiTouchUptimeMs) < 420L
                                                            },
                                                            onClearSelections = {
                                                                checkedTrackIndices = emptySet()
                                                                checkedClipKeys = emptySet()
                                                            },
                                                            onChangeClipGridSnap = { snap ->
                                                                updateSettings(settings.copy(clipGridSnap = snap))
                                                            },
                                                            onToggleClipSnap = { enabled ->
                                                                updateSettings(settings.copy(clipSnapEnabled = enabled))
                                                            },
                                                            onResizeTrackHeaderDp = { newW ->
                                                                updateSettings(
                                                                    settings.copy(
                                                                        layout = settings.layout.copy(trackHeaderWidthDp = newW)
                                                                    )
                                                                )
                                                            },
                                                            onToggleTrackHeaderCollapsed = {
                                                                updateSettings(
                                                                    settings.copy(
                                                                        layout = settings.layout.copy(
                                                                            trackHeaderCollapsed = !settings.layout.trackHeaderCollapsed
                                                                        )
                                                                    )
                                                                )
                                                            },
                                                            onChangeTrackHeightDp = { newHeightDp ->
                                                                val clamped = newHeightDp.coerceIn(24f, 150f)
                                                                val inferredMode = when {
                                                                    clamped <= 38f -> TrackHeightMode.MICRO
                                                                    clamped <= 74f -> TrackHeightMode.COMPACT
                                                                    clamped <= 104f -> TrackHeightMode.STANDARD
                                                                    else -> TrackHeightMode.LARGE
                                                                }
                                                                updateSettings(
                                                                    settings.copy(
                                                                        trackHeightMode = inferredMode,
                                                                        trackHeightDp = clamped
                                                                    )
                                                                )
                                                            },
                                                            onSelectTrack = { idx ->
                                                                selectedGroupBusId = null
                                                                mixerSelectedStripId = project.tracks.getOrNull(idx)?.trackUid
                                                                mixerSelectionTrackIdx = -1
                                                                selectedTrackIndex = idx
                                                                selectedClipId = project.tracks.getOrNull(idx)?.clips?.firstOrNull()?.id
                                                                project.tracks.getOrNull(idx)?.let { infoBarHint = "${it.name} · ${it.clips.size} clips" }
                                                            },
                                                            onSelectClip = { trackIdx, clipId ->
                                                                selectedGroupBusId = null
                                                                mixerSelectedStripId = project.tracks.getOrNull(trackIdx)?.trackUid
                                                                mixerSelectionTrackIdx = -1
                                                                selectedTrackIndex = trackIdx
                                                                selectedClipId = clipId
                                                                project.tracks.getOrNull(trackIdx)?.clips?.firstOrNull { it.id == clipId }?.let {
                                                                    infoBarHint = "${it.name} · ${it.timeSigNumerator}/${it.timeSigDenominator}"
                                                                }
                                                            },
                                                            onOpenPianoRoll = { trackIdx, clipId ->
                                                                selectedGroupBusId = null
                                                                mixerSelectedStripId = project.tracks.getOrNull(trackIdx)?.trackUid
                                                                mixerSelectionTrackIdx = -1
                                                                selectedTrackIndex = trackIdx
                                                                selectedClipId = clipId
                                                                activeBottomTab = BottomDetailTab.PIANO_ROLL
                                                                if (useDockingWorkspace) {
                                                                    val prGroup = DockTreeOps.findDockedGroupPath(dockSnapshot.root, setOf(DockPanelId.PIANO_ROLL))
                                                                    if (prGroup != null) {
                                                                        val activated = DockTreeOps.setGroupCollapsed(
                                                                            dockSnapshot,
                                                                            prGroup.first,
                                                                            collapsed = false,
                                                                            activatePanel = DockPanelId.PIANO_ROLL
                                                                        )
                                                                        if (activated != dockSnapshot) commitDockSnapshot(activated)
                                                                    }
                                                                }
                                                                if (!settings.layout.showBottomDock) {
                                                                    updateSettings(
                                                                        settings.copy(
                                                                            layout = settings.layout.copy(showBottomDock = true)
                                                                        )
                                                                    )
                                                                }
                                                            },
                                                            onCreateClipAt = { trackIdx, startBeat ->
                                                                val track = project.tracks.getOrNull(trackIdx) ?: return@ArrangementView
                                                                if (!track.acceptsNoteClips) return@ArrangementView
                                                                val newId = "clip_${trackIdx}_${System.currentTimeMillis()}"
                                                                val barLen = project.beatsPerBar.coerceAtLeast(1.0)
                                                                val newClip = MidiClipModel(
                                                                    id = newId,
                                                                    name = "${track.name.take(8)} #${track.clips.size + 1}",
                                                                    colorHex = track.colorHex,
                                                                    startBeat = startBeat,
                                                                    lengthBeats = barLen,
                                                                    loopLengthBeats = barLen,
                                                                    looping = settings.newClipLoopByDefault,
                                                                    timeSigNumerator = project.timeSigNumerator,
                                                                    timeSigDenominator = project.timeSigDenominator,
                                                                    scaleEnabled = project.scaleEnabled,
                                                                    scaleRoot = project.scaleRoot,
                                                                    scaleType = project.scaleType,
                                                                    notes = emptyList()
                                                                )
                                                                val resolved = ClipArrangementOps.resolveNonOverlapping(track.clips, listOf(newClip))
                                                                updateTrackClips(trackIdx, resolved, recordHistory = true)
                                                                selectedGroupBusId = null
                                                                mixerSelectedStripId = track.trackUid
                                                                mixerSelectionTrackIdx = -1
                                                                selectedTrackIndex = trackIdx
                                                                selectedClipId = newId
                                                                activeBottomTab = BottomDetailTab.PIANO_ROLL
                                                                if (useDockingWorkspace) {
                                                                    val prGroup = DockTreeOps.findDockedGroupPath(dockSnapshot.root, setOf(DockPanelId.PIANO_ROLL))
                                                                    if (prGroup != null) {
                                                                        val activated = DockTreeOps.setGroupCollapsed(
                                                                            dockSnapshot,
                                                                            prGroup.first,
                                                                            collapsed = false,
                                                                            activatePanel = DockPanelId.PIANO_ROLL
                                                                        )
                                                                        if (activated != dockSnapshot) commitDockSnapshot(activated)
                                                                    }
                                                                }
                                                                if (!settings.layout.showBottomDock) {
                                                                    updateSettings(
                                                                        settings.copy(
                                                                            layout = settings.layout.copy(showBottomDock = true)
                                                                        )
                                                                    )
                                                                }
                                                            },
                                                            onDuplicateClips = { keys ->
                                                                val byTrack = keys.groupBy({ it.first }, { it.second })
                                                                val updatedTracks = project.tracks.map { t ->
                                                                    val ids = byTrack[t.index]?.toSet() ?: return@map t
                                                                    val srcs = t.clips.filter { it.id in ids }
                                                                    if (srcs.isEmpty()) return@map t
                                                                    val shift = (srcs.maxOf { it.endBeat } - srcs.minOf { it.startBeat }).coerceAtLeast(1.0)
                                                                    val copies = srcs.mapIndexed { idx, src ->
                                                                        src.copy(
                                                                            id = "clip_${t.index}_${idx}_${System.currentTimeMillis()}",
                                                                            startBeat = src.startBeat + shift
                                                                        )
                                                                    }
                                                                    t.copy(clips = ClipArrangementOps.resolveNonOverlapping(t.clips, copies))
                                                                }
                                                                val nextProj = project.copy(tracks = updatedTracks)
                                                                commitProject(nextProj)
                                                                byTrack.keys.forEach { ti ->
                                                                    syncTrackClipsAndVocal(nextProj, ti, vocalDebounceMs = 0L)
                                                                }
                                                            },
                                                            onSplitClipsAtPlayhead = { keys ->
                                                                val splitBeat = engine.telemetry.value.beatPosition
                                                                val byTrack = keys.groupBy({ it.first }, { it.second })
                                                                var splitCount = 0
                                                                var lastRightClip: Pair<Int, String>? = null
                                                                val touchedTracks = mutableSetOf<Int>()
                                                                val updatedTracks = project.tracks.map { t ->
                                                                    val ids = byTrack[t.index]?.toSet() ?: return@map t
                                                                    var trackChanged = false
                                                                    val nextClips = mutableListOf<MidiClipModel>()
                                                                    for (c in t.clips) {
                                                                        if (c.id in ids) {
                                                                            val splitRes = ClipArrangementOps.splitClipAtBeat(
                                                                                clip = c,
                                                                                splitBeat = splitBeat,
                                                                                bpm = project.bpm,
                                                                                rightId = "${c.id}_s${System.currentTimeMillis()}_${splitCount}"
                                                                            )
                                                                            if (splitRes != null) {
                                                                                nextClips.add(splitRes.first)
                                                                                nextClips.add(splitRes.second)
                                                                                splitCount++
                                                                                trackChanged = true
                                                                                lastRightClip = t.index to splitRes.second.id
                                                                            } else {
                                                                                nextClips.add(c)
                                                                            }
                                                                        } else {
                                                                            nextClips.add(c)
                                                                        }
                                                                    }
                                                                    if (trackChanged) {
                                                                        touchedTracks.add(t.index)
                                                                        t.copy(clips = sortClipsByStart(nextClips))
                                                                    } else t
                                                                }
                                                                if (splitCount > 0) {
                                                                    val nextProj = project.copy(tracks = updatedTracks)
                                                                    commitProject(nextProj, label = strings.menuSplitClipAtPlayhead)
                                                                    touchedTracks.forEach { ti ->
                                                                        syncTrackClipsAndVocal(nextProj, ti, vocalDebounceMs = 0L)
                                                                    }
                                                                    lastRightClip?.let { (ti, rid) ->
                                                                        if (ti == safeTrackIdx) selectedClipId = rid
                                                                    }
                                                                } else {
                                                                    statusBanner = strings.splitClipOutsideHint
                                                                }
                                                            },
                                                            onDeleteClips = { keys ->
                                                                val byTrack = keys.groupBy({ it.first }, { it.second })
                                                                val updatedTracks = project.tracks.map { t ->
                                                                    val ids = byTrack[t.index]?.toSet() ?: return@map t
                                                                    t.copy(clips = t.clips.filterNot { it.id in ids })
                                                                }
                                                                val nextProj = project.copy(tracks = updatedTracks)
                                                                commitProject(nextProj)
                                                                byTrack.keys.forEach { ti ->
                                                                    syncTrackClipsAndVocal(nextProj, ti, vocalDebounceMs = 0L)
                                                                }
                                                                checkedClipKeys = checkedClipKeys - keys
                                                                if (selectedClipId != null && (safeTrackIdx to selectedClipId!!) in keys) {
                                                                    selectedClipId = updatedTracks.getOrNull(safeTrackIdx)?.clips?.firstOrNull()?.id
                                                                }
                                                            },
                                                            onConvertAudioClipsToMidi = { keys ->
                                                                if (convertingLabel == null) {
                                                                    pendingAudioConvert = PendingAudioConvertRequest.ToMidi(keys)
                                                                }
                                                            },
                                                            onProcessAudioClips = { keys ->
                                                                if (convertingLabel == null) {
                                                                    pendingAudioConvert = PendingAudioConvertRequest.ProcessAudio(keys)
                                                                }
                                                            },
                                                            onRenderMidiClipsToAudio = { keys ->
                                                                renderMidiClipsToAudioTrack(keys)
                                                            },
                                                            onConvertMidiClipsToVocal = { keys ->
                                                                convertMidiClipsToVocalTrack(keys)
                                                            },
                                                            onConvertAudioClipsToVocal = { keys ->
                                                                if (convertingLabel == null) {
                                                                    pendingAudioConvert = PendingAudioConvertRequest.ToVocal(keys)
                                                                }
                                                            },
                                                            onExportVocalClipsToMidi = { keys ->
                                                                exportVocalClipsToMidiTrack(keys)
                                                            },
                                                            onExportVocalClipsToAudio = { keys ->
                                                                renderMidiClipsToAudioTrack(keys)
                                                            },
                                                            onToggleClipsMuted = { keys ->
                                                                val allSelectedClips = keys.mapNotNull { (ti, cid) ->
                                                                    project.tracks.getOrNull(ti)?.clips?.firstOrNull { it.id == cid }
                                                                }
                                                                if (allSelectedClips.isEmpty()) return@ArrangementView
                                                                val targetMuted = allSelectedClips.any { !it.muted }
                                                                val byTrack = keys.groupBy({ it.first }, { it.second })
                                                                val updatedTracks = project.tracks.map { t ->
                                                                    val ids = byTrack[t.index]?.toSet() ?: return@map t
                                                                    t.copy(clips = t.clips.map { c ->
                                                                        if (c.id in ids) c.copy(muted = targetMuted) else c
                                                                    })
                                                                }
                                                                val nextProj = project.copy(tracks = updatedTracks)
                                                                commitProject(nextProj)
                                                                byTrack.keys.forEach { ti ->
                                                                    syncTrackClipsAndVocal(nextProj, ti, vocalDebounceMs = 0L)
                                                                }
                                                            },
                                                            onMergeClips = { keys ->
                                                                val selectedList = keys.mapNotNull { (ti, cid) ->
                                                                    project.tracks.getOrNull(ti)?.clips?.firstOrNull { it.id == cid }?.let { ti to it }
                                                                }
                                                                val midiEntries = selectedList.filterNot { it.second.isAudioClip }
                                                                if (midiEntries.size < 2) return@ArrangementView
                                                                val targetTrackIdx = midiEntries.minOf { it.first }
                                                                val mergedId = "merged_${targetTrackIdx}_${System.currentTimeMillis()}"
                                                                val merged = ClipArrangementOps.mergeClips(
                                                                    clips = midiEntries.map { it.second },
                                                                    mergedId = mergedId,
                                                                    mergedName = "${midiEntries.first().second.name} +"
                                                                ) ?: return@ArrangementView

                                                                val removedByTrack = midiEntries.groupBy({ it.first }, { it.second.id })
                                                                val updatedTracks = project.tracks.map { t ->
                                                                    val removedIds = removedByTrack[t.index]?.toSet().orEmpty()
                                                                    val withoutSrc = t.clips.filterNot { it.id in removedIds }
                                                                    if (t.index == targetTrackIdx) {
                                                                        t.copy(clips = ClipArrangementOps.resolveNonOverlapping(withoutSrc, listOf(merged)))
                                                                    } else {
                                                                        t.copy(clips = withoutSrc)
                                                                    }
                                                                }
                                                                val nextProj = project.copy(tracks = updatedTracks)
                                                                commitProject(nextProj)
                                                                (removedByTrack.keys + targetTrackIdx).forEach { ti ->
                                                                    syncTrackClipsAndVocal(nextProj, ti, vocalDebounceMs = 0L)
                                                                }
                                                                checkedClipKeys = emptySet()
                                                                selectedTrackIndex = targetTrackIdx
                                                                selectedClipId = mergedId
                                                            },
                                                            onChangeClipsColor = { keys, col ->
                                                                val byTrack = keys.groupBy({ it.first }, { it.second })
                                                                val updatedTracks = project.tracks.map { t ->
                                                                    val ids = byTrack[t.index]?.toSet() ?: return@map t
                                                                    t.copy(clips = t.clips.map { c -> if (c.id in ids) c.copy(colorHex = col) else c })
                                                                }
                                                                commitProject(project.copy(tracks = updatedTracks))
                                                            },
                                                            onRequestRenameClip = { trackIdx, clipId ->
                                                                val clip = project.tracks.getOrNull(trackIdx)?.clips?.firstOrNull { it.id == clipId }
                                                                if (clip != null) renameTarget = RenameTarget.Clip(trackIdx, clipId, clip.name)
                                                            },
                                                            onChangeClipLength = { trackIdx, clipId, newLen ->
                                                                val track = project.tracks.getOrNull(trackIdx) ?: return@ArrangementView
                                                                val target = track.clips.firstOrNull { it.id == clipId } ?: return@ArrangementView
                                                                val resized = target.copy(lengthBeats = newLen, loopLengthBeats = newLen.coerceAtMost(16.0))
                                                                val resolved = ClipArrangementOps.resolveNonOverlapping(track.clips, listOf(resized))
                                                                updateTrackClips(trackIdx, resolved, recordHistory = true)
                                                            },
                                                            onResizeClipBounds = { trackIdx, clipId, newStart, newLen, commit ->
                                                                if (commit) {
                                                                    pushDragCheckpoint()
                                                                    val orig = latestProject.tracks.getOrNull(trackIdx)?.clips?.firstOrNull { it.id == clipId }
                                                                    resizingClipOriginal = orig?.let { Triple(trackIdx, clipId, it) }
                                                                } else {
                                                                    val cur = latestProject
                                                                    val track = cur.tracks.getOrNull(trackIdx) ?: return@ArrangementView
                                                                    val baseClip = resizingClipOriginal
                                                                        ?.takeIf { it.first == trackIdx && it.second == clipId }
                                                                        ?.third
                                                                        ?: track.clips.firstOrNull { it.id == clipId }
                                                                        ?: return@ArrangementView
                                                                    val resized = ClipArrangementOps.resizeClipBounds(
                                                                        clip = baseClip,
                                                                        newStartBeat = newStart,
                                                                        newLengthBeats = newLen,
                                                                        bpm = cur.bpm
                                                                    )
                                                                    val resolved = ClipArrangementOps.resolveNonOverlapping(track.clips, listOf(resized))
                                                                    updateTrackClips(trackIdx, resolved, recordHistory = false)
                                                                }
                                                            },
                                                            onChangeClipFades = { trackIdx, clipId, fadeIn, fadeOut, commit ->
                                                                if (commit) {
                                                                    pushDragCheckpoint()
                                                                } else {
                                                                    val cur = latestProject
                                                                    val track = cur.tracks.getOrNull(trackIdx) ?: return@ArrangementView
                                                                    val updatedClips = track.clips.map { c ->
                                                                        if (c.id == clipId) {
                                                                            val fin = fadeIn.coerceIn(0.0, c.lengthBeats)
                                                                            val fout = fadeOut.coerceIn(0.0, (c.lengthBeats - fin).coerceAtLeast(0.0))
                                                                            c.copy(fadeInBeats = fin, fadeOutBeats = fout)
                                                                        } else c
                                                                    }
                                                                    val next = cur.copy(
                                                                        tracks = cur.tracks.map { t ->
                                                                            if (t.index == trackIdx) t.copy(clips = updatedClips) else t
                                                                        }
                                                                    )
                                                                    previewProject(next)
                                                                    if (track.isVocalTrack) {
                                                                        engine.syncVocalClipGains(next, trackIdx)
                                                                    } else if (track.isAudioTrack) {
                                                                        scope.launch { engine.syncAudioClipMetaOrReload(trackIdx, updatedClips) }
                                                                    }
                                                                }
                                                            },
                                                            onMoveClipsBatch = { keys, deltaBeats, deltaTracks ->
                                                                if (keys.isEmpty()) return@ArrangementView
                                                                val maxTrackIdx = (project.tracks.size - 1).coerceAtLeast(0)
                                                                val removedBySrc = keys.groupBy({ it.first }, { it.second })
                                                                val incomingByDst = mutableMapOf<Int, MutableList<MidiClipModel>>()
                                                                val newCheckedKeys = mutableSetOf<Pair<Int, String>>()
                                                                var blockedCrossType = false

                                                                for ((srcIdx, cid) in keys) {
                                                                    val srcTrack = project.tracks.getOrNull(srcIdx) ?: continue
                                                                    val clip = srcTrack.clips.firstOrNull { it.id == cid } ?: continue
                                                                    val candidateIdx = (srcIdx + deltaTracks).coerceIn(0, maxTrackIdx)
                                                                    val candidateTrack = project.tracks.getOrNull(candidateIdx)
                                                                    // Strict track-type isolation: MIDI <-> MIDI, VOCAL <-> VOCAL, AUDIO <-> AUDIO only!
                                                                    val compatible = candidateTrack != null &&
                                                                        !candidateTrack.isGroupTrack &&
                                                                        (srcTrack.trackType == candidateTrack.trackType) &&
                                                                        (clip.isAudioClip == candidateTrack.isAudioTrack)
                                                                    val dstIdx = if (compatible) {
                                                                        candidateIdx
                                                                    } else {
                                                                        if (candidateIdx != srcIdx) blockedCrossType = true
                                                                        srcIdx
                                                                    }
                                                                    val moved = clip.copy(startBeat = (clip.startBeat + deltaBeats).coerceAtLeast(0.0))
                                                                    incomingByDst.getOrPut(dstIdx) { mutableListOf() }.add(moved)
                                                                    if ((srcIdx to cid) in checkedClipKeys) newCheckedKeys.add(dstIdx to cid)
                                                                }

                                                                if (blockedCrossType) {
                                                                    infoBarHint = strings.incompatibleTrackHint
                                                                }

                                                                val affectedTracks = removedBySrc.keys + incomingByDst.keys
                                                                val updatedTracks = project.tracks.map { t ->
                                                                    if (t.index !in affectedTracks) t
                                                                    else {
                                                                        val removedIds = removedBySrc[t.index]?.toSet().orEmpty()
                                                                        val base = t.clips.filterNot { it.id in removedIds }
                                                                        val inc = incomingByDst[t.index].orEmpty()
                                                                        t.copy(clips = ClipArrangementOps.resolveNonOverlapping(base, inc))
                                                                    }
                                                                }
                                                                val nextProj = project.copy(tracks = updatedTracks)
                                                                commitProject(nextProj)
                                                                affectedTracks.forEach { ti ->
                                                                    syncTrackClipsAndVocal(nextProj, ti, vocalDebounceMs = 0L)
                                                                }
                                                                if (checkedClipKeys.isNotEmpty()) {
                                                                    checkedClipKeys = (checkedClipKeys - keys) + newCheckedKeys
                                                                }
                                                                val firstDst = incomingByDst.keys.firstOrNull()
                                                                if (firstDst != null) {
                                                                    selectedTrackIndex = firstDst
                                                                    selectedClipId = incomingByDst[firstDst]?.firstOrNull()?.id
                                                                }
                                                            },
                                                            onReorderTrack = { fromIdx, toIdx ->
                                                                val reordered = ClipArrangementOps.reorderTracks(project.tracks, fromIdx, toIdx)
                                                                commitProject(project.copy(tracks = reordered), fullEngineReload = true, label = "Reorder Track")
                                                                selectedTrackIndex = toIdx.coerceIn(0, reordered.lastIndex)
                                                                checkedTrackIndices = emptySet()
                                                                checkedClipKeys = emptySet()
                                                            },
                                                            onReorderTracksBatch = { movingSet, targetIdx ->
                                                                val reordered = ClipArrangementOps.reorderTracksBatch(project.tracks, movingSet, targetIdx)
                                                                val movedUids = movingSet.mapNotNull { project.tracks.getOrNull(it)?.trackUid }.toSet()
                                                                commitProject(project.copy(tracks = reordered), fullEngineReload = true, label = "Reorder ${movingSet.size} Tracks")
                                                                checkedTrackIndices = reordered.filter { it.trackUid in movedUids }.map { it.index }.toSet()
                                                                selectedTrackIndex = checkedTrackIndices.minOrNull() ?: 0
                                                                checkedClipKeys = emptySet()
                                                            },
                                                            onAssignTrackGroup = { trackIdx, groupUid ->
                                                                val target = project.tracks.getOrNull(trackIdx) ?: return@ArrangementView
                                                                if (target.isGroupTrack) return@ArrangementView
                                                                val resolvedBusId = groupUid?.takeIf { id ->
                                                                    project.mixBuses.any { it.id == id && it.kind == MixBusKind.GROUP }
                                                                }
                                                                if (groupUid != null && resolvedBusId == null) return@ArrangementView
                                                                val nextTracks = project.tracks.map { t ->
                                                                    if (t.index == trackIdx) {
                                                                        t.copy(
                                                                            groupId = null,
                                                                            groupCollapsed = false,
                                                                            mixRoute = t.mixRoute.copy(output = resolvedBusId)
                                                                        )
                                                                    } else t
                                                                }
                                                                val nextBuses = if (resolvedBusId != null) {
                                                                    project.mixBuses.map { b ->
                                                                        if (b.id == resolvedBusId) b.copy(collapsed = false) else b
                                                                    }
                                                                } else project.mixBuses
                                                                val nextProj = project.copy(tracks = nextTracks, mixBuses = nextBuses)
                                                                if (MixerRouting.orderedBuses(nextProj.mixBuses, nextProj.tracks.map { it.mixRoute }) == null) {
                                                                    statusBanner = if (settings.language == AppLanguage.ZH_CN) "编组路由冲突（可能形成环路）" else "Group routing conflict (cycle detected)"
                                                                    return@ArrangementView
                                                                }
                                                                if (engine.syncMixGraph(nextProj)) {
                                                                    engine.syncAllTrackMixers(nextProj)
                                                                    commitProject(nextProj, fullEngineReload = true, label = if (resolvedBusId != null) strings.menuAssignGroup else strings.menuRemoveFromGroup)
                                                                    selectedGroupBusId = null
                                                                    mixerSelectedStripId = target.trackUid
                                                                    mixerSelectionTrackIdx = -1
                                                                    selectedTrackIndex = nextProj.tracks.indexOfFirst { it.trackUid == target.trackUid }.coerceAtLeast(0)
                                                                    checkedTrackIndices = emptySet()
                                                                    checkedClipKeys = emptySet()
                                                                } else {
                                                                    statusBanner = if (settings.language == AppLanguage.ZH_CN) "未能应用混音路由" else "Mixer routing was rejected"
                                                                }
                                                            },
                                                            onAssignTracksGroupBatch = { trackIndices, groupUid ->
                                                                val validNonGroup = trackIndices.filter { idx ->
                                                                    project.tracks.getOrNull(idx)?.isGroupTrack == false
                                                                }.toSet()
                                                                if (validNonGroup.isEmpty()) return@ArrangementView
                                                                val resolvedBusId = groupUid?.takeIf { id ->
                                                                    project.mixBuses.any { it.id == id && it.kind == MixBusKind.GROUP }
                                                                }
                                                                if (groupUid != null && resolvedBusId == null) return@ArrangementView
                                                                val nextTracks = project.tracks.map { t ->
                                                                    if (t.index in validNonGroup) {
                                                                        t.copy(
                                                                            groupId = null,
                                                                            groupCollapsed = false,
                                                                            mixRoute = t.mixRoute.copy(output = resolvedBusId)
                                                                        )
                                                                    } else t
                                                                }
                                                                val nextBuses = if (resolvedBusId != null) {
                                                                    project.mixBuses.map { b ->
                                                                        if (b.id == resolvedBusId) b.copy(collapsed = false) else b
                                                                    }
                                                                } else project.mixBuses
                                                                val nextProj = project.copy(tracks = nextTracks, mixBuses = nextBuses)
                                                                if (MixerRouting.orderedBuses(nextProj.mixBuses, nextProj.tracks.map { it.mixRoute }) == null) {
                                                                    statusBanner = if (settings.language == AppLanguage.ZH_CN) "编组路由冲突（可能形成环路）" else "Group routing conflict (cycle detected)"
                                                                    return@ArrangementView
                                                                }
                                                                if (engine.syncMixGraph(nextProj)) {
                                                                    engine.syncAllTrackMixers(nextProj)
                                                                    commitProject(nextProj, fullEngineReload = true, label = if (resolvedBusId != null) strings.menuAssignGroup else strings.menuRemoveFromGroup)
                                                                    selectedGroupBusId = null
                                                                    mixerSelectedStripId = null
                                                                    mixerSelectionTrackIdx = -1
                                                                    checkedTrackIndices = emptySet()
                                                                    checkedClipKeys = emptySet()
                                                                } else {
                                                                    statusBanner = if (settings.language == AppLanguage.ZH_CN) "未能应用混音路由" else "Mixer routing was rejected"
                                                                }
                                                            },
                                                            onToggleGroupCollapsed = { trackIdx ->
                                                                previewProject(
                                                                    project.copy(
                                                                        tracks = project.tracks.map { t ->
                                                                            if (t.index == trackIdx && t.isGroupTrack) {
                                                                                t.copy(groupCollapsed = !t.groupCollapsed)
                                                                            } else t
                                                                        }
                                                                    )
                                                                )
                                                            },
                                                            onLoopDragStart = { pushDragCheckpoint("Loop") },
                                                            onLoopRangeChange = { startBeat, endBeat ->
                                                                val next = project.copy(loopStartBeat = startBeat, loopEndBeat = endBeat)
                                                                previewProject(next)
                                                                engine.setLoop(next.loopEnabled, startBeat, endBeat)
                                                            },
                                                            onAddTrack = { trackType ->
                                                                if (trackType == TrackType.GROUP) {
                                                                    // Groups are unified MixBus(GROUP) entities shared by ArrangementView and MixerPanel.
                                                                    val groupCount = project.mixBuses.count { it.kind == MixBusKind.GROUP }
                                                                    val bus = MixBus(
                                                                        id = UUID.randomUUID().toString(),
                                                                        name = "${strings.mixerKindGroup} ${groupCount + 1}",
                                                                        kind = MixBusKind.GROUP,
                                                                        colorHex = resolveDefaultGroupBusColor(groupCount),
                                                                        collapsed = false
                                                                    )
                                                                    val selectedRegular = checkedTrackIndices.filter { idx ->
                                                                        project.tracks.getOrNull(idx)?.isGroupTrack == false
                                                                    }.toSet()
                                                                    val nextTracks = if (selectedRegular.isEmpty()) project.tracks else {
                                                                        project.tracks.map { t ->
                                                                            if (t.index in selectedRegular) {
                                                                                t.copy(
                                                                                    groupId = null,
                                                                                    groupCollapsed = false,
                                                                                    mixRoute = t.mixRoute.copy(output = bus.id)
                                                                                )
                                                                            } else t
                                                                        }
                                                                    }
                                                                    val nextProj = project.copy(tracks = nextTracks, mixBuses = project.mixBuses + bus)
                                                                    commitProject(nextProj, fullEngineReload = true, label = "+ ${bus.name}")
                                                                    selectedGroupBusId = bus.id
                                                                    mixerSelectedStripId = bus.id
                                                                    mixerSelectionTrackIdx = selectedTrackIndex
                                                                    if (selectedRegular.isNotEmpty()) checkedTrackIndices = emptySet()
                                                                } else {
                                                                val nextIdx = project.tracks.size
                                                                if (canAddMoreTracks(nextIdx)) {
                                                                    val color = TrackColorResolver.resolveNewTrackColor(
                                                                        settings = settings,
                                                                        existingTrackColors = project.tracks.map { it.colorHex }
                                                                    )
                                                                    // TrackType.GROUP is handled above by creating a bus; only real track kinds reach this when.
                                                                    val newTrack = when (trackType) {
                                                                        TrackType.MIDI -> DemoProjectFactory.createNewWavetableTrack(
                                                                            index = nextIdx,
                                                                            name = "${strings.newTrackPrefix} ${nextIdx + 1}",
                                                                            colorHex = color,
                                                                            presetIndex = nextIdx % 5
                                                                        )
                                                                        TrackType.AUDIO -> DemoProjectFactory.createNewAudioTrack(
                                                                            index = nextIdx,
                                                                            name = "Audio ${nextIdx + 1}",
                                                                            colorHex = color
                                                                        )
                                                                        TrackType.VOCAL -> {
                                                                            val defaultVb = resolveDefaultVocalVoicebank()
                                                                            DemoProjectFactory.createNewVocalTrack(
                                                                                index = nextIdx,
                                                                                name = "${strings.newVocalTrack} ${project.tracks.count { it.isVocalTrack } + 1}",
                                                                                colorHex = color,
                                                                                voicebank = defaultVb
                                                                            )
                                                                        }
                                                                        else -> DemoProjectFactory.createNewWavetableTrack(
                                                                            index = nextIdx,
                                                                            name = "${strings.newTrackPrefix} ${nextIdx + 1}",
                                                                            colorHex = color,
                                                                            presetIndex = nextIdx % 5
                                                                        )
                                                                    }
                                                                    val engineIdx = engine.addTrack(newTrack)
                                                                    if (engineIdx >= 0) {
                                                                        commitProject(
                                                                            project.copy(tracks = project.tracks + newTrack.copy(index = engineIdx)),
                                                                            label = "+ ${newTrack.name}"
                                                                        )
                                                                        selectedTrackIndex = engineIdx
                                                                        selectedClipId = null
                                                                    }
                                                                }
                                                                }
                                                            },
                                                            onImportAudioToTrack = { trackIdx ->
                                                                pendingAudioImportTrackIdx = trackIdx
                                                                importAudioLauncher.launch(arrayOf("audio/*"))
                                                            },
                                                            onDuplicateTrack = { trackIdx ->
                                                                if (canAddMoreTracks(project.tracks.size)) {
                                                                    val src = project.tracks.getOrNull(trackIdx) ?: return@ArrangementView
                                                                    val newIdx = project.tracks.size
                                                                    val dupClips = src.clips.mapIndexed { ci, c ->
                                                                        c.copy(id = "clip_${newIdx}_${ci}_${System.currentTimeMillis()}")
                                                                    }
                                                                    val dup = src.copy(
                                                                        index = newIdx,
                                                                        trackUid = "trk_${System.nanoTime()}_$newIdx",
                                                                        name = "${src.name} (2)",
                                                                        clips = dupClips,
                                                                        armed = false
                                                                    )
                                                                    commitProject(project.copy(tracks = project.tracks + dup), fullEngineReload = true, label = "Duplicate ${src.name}")
                                                                    selectedTrackIndex = newIdx
                                                                }
                                                            },
                                                            onDeleteTrack = { trackIdx ->
                                                                if (project.tracks.size > 1) {
                                                                    val removedTrack = project.tracks.getOrNull(trackIdx)
                                                                    val removedGroupUid = removedTrack?.takeIf { it.isGroupTrack }?.trackUid
                                                                    val remaining = project.tracks
                                                                        .filterNot { it.index == trackIdx }
                                                                        .mapIndexed { idx, t ->
                                                                            t.copy(
                                                                                index = idx,
                                                                                groupId = if (removedGroupUid != null && t.groupId == removedGroupUid) null else t.groupId
                                                                            )
                                                                        }
                                                                    commitProject(project.copy(tracks = remaining), fullEngineReload = true, label = "Delete ${removedTrack?.name ?: "Track"}")
                                                                    checkedTrackIndices = emptySet()
                                                                    checkedClipKeys = emptySet()
                                                                    selectedTrackIndex = trackIdx.coerceAtMost(remaining.lastIndex)
                                                                    selectedClipId = remaining.getOrNull(selectedTrackIndex)?.clips?.firstOrNull()?.id
                                                                }
                                                            },
                                                            onDeleteTracksBatch = { indicesToDelete ->
                                                                val valid = indicesToDelete.filter { it in project.tracks.indices }.toSet()
                                                                if (valid.isNotEmpty()) {
                                                                    val removedGroupUids = project.tracks
                                                                        .filter { it.index in valid && it.isGroupTrack }
                                                                        .map { it.trackUid }
                                                                        .toSet()
                                                                    val remainingRaw = project.tracks
                                                                        .filterNot { it.index in valid }
                                                                        .mapIndexed { idx, t ->
                                                                            t.copy(
                                                                                index = idx,
                                                                                groupId = if (t.groupId in removedGroupUids) null else t.groupId
                                                                            )
                                                                        }
                                                                    val remaining = if (remainingRaw.isNotEmpty()) {
                                                                        remainingRaw
                                                                    } else {
                                                                        val color = TrackColorResolver.resolveNewTrackColor(settings, emptyList())
                                                                        listOf(
                                                                            DemoProjectFactory.createNewWavetableTrack(
                                                                                index = 0,
                                                                                name = "${strings.newTrackPrefix} 1",
                                                                                colorHex = color,
                                                                                presetIndex = 0
                                                                            )
                                                                        )
                                                                    }
                                                                    commitProject(project.copy(tracks = remaining), fullEngineReload = true, label = "Delete ${valid.size} Tracks")
                                                                    checkedTrackIndices = emptySet()
                                                                    checkedClipKeys = emptySet()
                                                                    selectedTrackIndex = selectedTrackIndex.coerceIn(0, remaining.lastIndex)
                                                                    selectedClipId = remaining.getOrNull(selectedTrackIndex)?.clips?.firstOrNull()?.id
                                                                }
                                                            },
                                                            onRequestRenameTrack = { trackIdx ->
                                                                val track = project.tracks.getOrNull(trackIdx)
                                                                if (track != null) renameTarget = RenameTarget.Track(trackIdx, track.name)
                                                            },
                                                            onChangeTrackColor = { trackIdx, col ->
                                                                commitProject(
                                                                    project.copy(
                                                                        tracks = project.tracks.map { t ->
                                                                            if (t.index == trackIdx) t.copy(colorHex = col) else t
                                                                        }
                                                                    )
                                                                )
                                                            },
                                                            onChangeTracksColorBatch = { trackIndices, col ->
                                                                commitProject(
                                                                    project.copy(
                                                                        tracks = project.tracks.map { t ->
                                                                            if (t.index in trackIndices) t.copy(colorHex = col) else t
                                                                        }
                                                                    ),
                                                                    label = "Color ${trackIndices.size} Tracks"
                                                                )
                                                            },
                                                            onExportTrack = { trackIdx ->
                                                                exportingTracks = listOfNotNull(project.tracks.getOrNull(trackIdx))
                                                            },
                                                            onExportTrackMidi = { trackIdx ->
                                                                val trk = project.tracks.getOrNull(trackIdx)
                                                                if (trk != null && !trk.isGroupTrack && !trk.isAudioTrack) {
                                                                    val isolated = isolateTracksForExport(latestProjectWithLog, listOf(trk))
                                                                    launchSafExport(isolated, ExportFormat.MIDI_SMF, "${latestProjectWithLog.name}_${trk.name}")
                                                                }
                                                            },
                                                            onExportTracksBatch = { trackIndices ->
                                                                val list = trackIndices.sorted().mapNotNull { project.tracks.getOrNull(it) }
                                                                if (list.isNotEmpty()) exportingTracks = list
                                                            },
                                                            onToggleMuteTracksBatch = { trackIndices ->
                                                                val targets = project.tracks.filter { it.index in trackIndices }
                                                                if (targets.isEmpty()) return@ArrangementView
                                                                val targetMuted = targets.any { !it.muted }
                                                                val updated = project.copy(
                                                                    tracks = project.tracks.map { t ->
                                                                        if (t.index in trackIndices) t.copy(muted = targetMuted) else t
                                                                    }
                                                                )
                                                                engine.syncAllTrackMixers(updated)
                                                                commitProject(updated, label = "Mute ${trackIndices.size} Tracks")
                                                            },
                                                            onResetTrackMixer = { trackIdx ->
                                                                val next = project.copy(
                                                                    tracks = project.tracks.map { t ->
                                                                        if (t.index == trackIdx) {
                                                                            t.copy(volume = if (t.isGroupTrack) 1.0f else 0.85f, pan = 0f, muted = false, solo = false)
                                                                        } else t
                                                                    }
                                                                )
                                                                engine.syncAllTrackMixers(next)
                                                                commitProject(next, label = "Reset Mixer")
                                                            },
                                                            onSeekBeat = { beat -> engine.seekToBeat(beat) },
                                                            onMixerDragStart = { pushDragCheckpoint("Mixer") },
                                                            onTrackVolumeChange = { trackIdx, vol ->
                                                                val next = project.copy(
                                                                    tracks = project.tracks.map { t ->
                                                                        if (t.index == trackIdx) t.copy(volume = vol) else t
                                                                    }
                                                                )
                                                                engine.syncAllTrackMixers(next)
                                                                previewProject(next)
                                                            },
                                                            onTrackPanChange = { trackIdx, pan ->
                                                                val next = project.copy(
                                                                    tracks = project.tracks.map { t ->
                                                                        if (t.index == trackIdx) t.copy(pan = pan) else t
                                                                    }
                                                                )
                                                                engine.syncAllTrackMixers(next)
                                                                previewProject(next)
                                                            },
                                                            onToggleMute = { trackIdx ->
                                                                val next = project.copy(
                                                                    tracks = project.tracks.map { t ->
                                                                        if (t.index == trackIdx) t.copy(muted = !t.muted) else t
                                                                    }
                                                                )
                                                                engine.syncAllTrackMixers(next)
                                                                commitProject(next, label = "Mute")
                                                            },
                                                            onToggleSolo = { trackIdx ->
                                                                val next = project.copy(
                                                                    tracks = project.tracks.map { t ->
                                                                        if (t.index == trackIdx) t.copy(solo = !t.solo) else t
                                                                    }
                                                                )
                                                                engine.syncAllTrackMixers(next)
                                                                commitProject(next, label = "Solo")
                                                            },
                                                            onToggleArm = { trackIdx ->
                                                                // Independent Audio & MIDI Arming -> enables simultaneous Microphone + MIDI recording!
                                                                val target = project.tracks.getOrNull(trackIdx)
                                                                if (target != null && !target.isGroupTrack) {
                                                                    val nextArmed = !target.armed
                                                                    commitProject(
                                                                        project.copy(
                                                                            tracks = project.tracks.map { t ->
                                                                                when {
                                                                                    t.index == trackIdx -> t.copy(armed = nextArmed)
                                                                                    t.trackType == target.trackType && nextArmed -> t.copy(armed = false)
                                                                                    else -> t
                                                                                }
                                                                            }
                                                                        ),
                                                                        label = "Arm ${target.name}"
                                                                    )
                                                                    selectedTrackIndex = trackIdx
                                                                }
                                                            },
                                                            onChangeTrackLanes = { trackIndex, lanes ->
                                                                val next = project.copy(tracks = project.tracks.map { t -> if (t.index == trackIndex) t.copy(mixRoute = t.mixRoute.copy(lanes = lanes)) else t })
                                                                if (engine.syncMixGraph(next)) {
                                                                    commitProject(next, label = "Automation")
                                                                } else statusBanner = if (settings.language == AppLanguage.ZH_CN) "未能应用自动化" else "Automation was rejected"
                                                            },
                                                            onChangeClipEnvelopes = { trackIndex, clipId, envelopes ->
                                                                val next = project.copy(tracks = project.tracks.map { t -> if (t.index == trackIndex) t.copy(clips = t.clips.map { c -> if (c.id == clipId) c.copy(envelopes = envelopes) else c }) else t })
                                                                commitProject(next, label = "Clip Envelope")
                                                                engine.syncTrackDevicesInPlace(next, trackIndex)
                                                            },
                                                            onChangeDeviceLanes = { trackIndex, lanes ->
                                                                val next = project.copy(tracks = project.tracks.map { t -> if (t.index == trackIndex) t.copy(mixRoute = t.mixRoute.copy(deviceLanes = lanes)) else t })
                                                                commitProject(next, label = "Device Automation")
                                                            },
                                                            selectedGroupBusId = selectedGroupBusId,
                                                            onSelectGroupBus = { busId ->
                                                                selectedGroupBusId = busId
                                                                mixerSelectedStripId = busId
                                                                mixerSelectionTrackIdx = selectedTrackIndex
                                                                val cur = latestProject
                                                                cur.mixBuses.firstOrNull { it.id == busId }?.let { bus ->
                                                                    val memberCount = cur.tracks.count { !it.isGroupTrack && it.mixRoute.output == busId }
                                                                    infoBarHint = "${bus.name} · $memberCount"
                                                                }
                                                            },
                                                            onToggleGroupBusMute = { busId ->
                                                                val cur = latestProject
                                                                val next = cur.copy(
                                                                    mixBuses = cur.mixBuses.map { b ->
                                                                        if (b.id == busId) b.copy(muted = !b.muted) else b
                                                                    }
                                                                )
                                                                if (engine.syncMixGraph(next)) {
                                                                    commitProject(next, fullEngineReload = false, label = "Mute Group")
                                                                }
                                                            },
                                                            onToggleGroupBusSolo = { busId ->
                                                                val cur = latestProject
                                                                val next = cur.copy(
                                                                    mixBuses = cur.mixBuses.map { b ->
                                                                        if (b.id == busId) b.copy(solo = !b.solo) else b
                                                                    }
                                                                )
                                                                if (engine.syncMixGraph(next)) {
                                                                    commitProject(next, fullEngineReload = false, label = "Solo Group")
                                                                }
                                                            },
                                                            onChangeGroupBusVolume = { busId, volume, commit ->
                                                                val cur = latestProject
                                                                val clamped = volume.coerceIn(0f, 1.5f)
                                                                val next = cur.copy(
                                                                    mixBuses = cur.mixBuses.map { b ->
                                                                        if (b.id == busId) b.copy(volume = clamped) else b
                                                                    }
                                                                )
                                                                if (commit) {
                                                                    if (engine.syncMixGraph(next)) {
                                                                        commitProject(next, fullEngineReload = false, label = "Group Volume")
                                                                    }
                                                                } else {
                                                                    engine.previewMixerGain(cur, busId, clamped)
                                                                    previewProject(next)
                                                                }
                                                            },
                                                            onChangeGroupBusPan = { busId, pan, commit ->
                                                                val cur = latestProject
                                                                val clamped = pan.coerceIn(-1f, 1f)
                                                                val next = cur.copy(
                                                                    mixBuses = cur.mixBuses.map { b ->
                                                                        if (b.id == busId) b.copy(pan = clamped) else b
                                                                    }
                                                                )
                                                                if (commit) {
                                                                    if (engine.syncMixGraph(next)) {
                                                                        commitProject(next, fullEngineReload = false, label = "Group Pan")
                                                                    }
                                                                } else {
                                                                    engine.previewMixerPan(cur, busId, clamped)
                                                                    previewProject(next)
                                                                }
                                                            },
                                                            onRenameGroupBus = { busId, name ->
                                                                val clean = name.trim()
                                                                if (clean.isNotEmpty()) {
                                                                    val cur = latestProject
                                                                    val next = cur.copy(
                                                                        mixBuses = cur.mixBuses.map { b ->
                                                                            if (b.id == busId) b.copy(name = clean) else b
                                                                        }
                                                                    )
                                                                    commitProject(next, fullEngineReload = false, label = "Rename Group")
                                                                }
                                                            },
                                                            onChangeGroupBusColor = { busId, colorHex ->
                                                                val cur = latestProject
                                                                val next = cur.copy(
                                                                    mixBuses = cur.mixBuses.map { b ->
                                                                        if (b.id == busId) b.copy(colorHex = colorHex) else b
                                                                    }
                                                                )
                                                                commitProject(next, fullEngineReload = false, label = "Group Color")
                                                            },
                                                            onDeleteGroupBus = { busId ->
                                                                val cur = latestProject
                                                                val target = cur.mixBuses.firstOrNull { it.id == busId } ?: return@ArrangementView
                                                                val next = cur.copy(
                                                                    mixBuses = cur.mixBuses
                                                                        .filterNot { it.id == busId }
                                                                        .map { it.copy(route = MixerRouting.withoutTarget(it.route, busId)) },
                                                                    tracks = cur.tracks.map {
                                                                        it.copy(
                                                                            groupId = if (it.groupId == busId) null else it.groupId,
                                                                            mixRoute = MixerRouting.withoutTarget(it.mixRoute, busId)
                                                                        )
                                                                    }
                                                                )
                                                                if (engine.syncMixGraph(next)) {
                                                                    engine.syncAllTrackMixers(next)
                                                                    commitProject(next, fullEngineReload = true, label = "Remove ${target.name}")
                                                                    if (selectedGroupBusId == busId) selectedGroupBusId = null
                                                                    if (mixerSelectedStripId == busId) mixerSelectedStripId = null
                                                                } else {
                                                                    statusBanner = if (settings.language == AppLanguage.ZH_CN) "未能删除编组总线" else "Failed to remove group bus"
                                                                }
                                                            },
                                                            onToggleGroupBusCollapsed = { busId ->
                                                                val cur = latestProject
                                                                previewProject(
                                                                    cur.copy(
                                                                        mixBuses = cur.mixBuses.map { b ->
                                                                            if (b.id == busId) b.copy(collapsed = !b.collapsed) else b
                                                                        }
                                                                    )
                                                                )
                                                            },
                                                            modifier = m.onGloballyPositioned { coords -> arrangementBounds = coords.boundsInRoot() }
                                                        )
                                                    }
                                                val renderBottomDockPanel: @Composable (Modifier, TrackModel, BottomDetailTab?) -> Unit = { dockMod, trk, forcedTab ->
                                                    Column(modifier = dockMod.fillMaxWidth()) {
                                                        val effTab = forcedTab ?: activeBottomTab

                                                        fun persistBottomDockRatio(newRatioRaw: Float) {
                                                            val clamped = newRatioRaw.coerceIn(0.15f, 1.0f)
                                                            val updatedLayout = if (!settings.independentDockHeights) {
                                                                settings.layout.copy(
                                                                    bottomPanelRatio = clamped,
                                                                    deviceRackPanelRatio = clamped,
                                                                    pianoRollPanelRatio = clamped
                                                                )
                                                            } else when (effTab) {
                                                                BottomDetailTab.DEVICE_CHAIN -> settings.layout.copy(
                                                                    bottomPanelRatio = clamped,
                                                                    deviceRackPanelRatio = clamped
                                                                )
                                                                BottomDetailTab.PIANO_ROLL -> settings.layout.copy(
                                                                    bottomPanelRatio = clamped,
                                                                    pianoRollPanelRatio = clamped
                                                                )
                                                            }
                                                            updateSettings(settings.copy(layout = updatedLayout))
                                                        }

                                                        if (forcedTab == null) {
                                                        HorizontalResizeSplitter(
                                                            onDragStart = {
                                                                draggingBottomRatio = savedRatioForActiveTab
                                                            },
                                                            onDragDeltaPx = { deltaPx ->
                                                                val deltaRatio = -deltaPx / totalWorkspacePx
                                                                val base = draggingBottomRatio ?: savedRatioForActiveTab
                                                                draggingBottomRatio = (base + deltaRatio).coerceIn(0.15f, 1.0f)
                                                            },
                                                            onDragEnd = {
                                                                val finalRatio = draggingBottomRatio
                                                                draggingBottomRatio = null
                                                                if (finalRatio != null) {
                                                                    persistBottomDockRatio(finalRatio)
                                                                }
                                                            }
                                                        )
                                                        }

                                                        val dockPaneMod = Modifier
                                                            .weight(1f)
                                                            .fillMaxWidth()
                                                        val dockFrame: @Composable (@Composable () -> Unit) -> Unit = if (forcedTab == null) {
                                                            { inner ->
                                                                StudioWorkspacePane(
                                                                    modifier = dockPaneMod
                                                                ) {
                                                                    inner()
                                                                }
                                                            }
                                                        } else {
                                                            // Docked as its own panel: DockTabGroupView already draws the frame
                                                            { inner ->
                                                                Box(modifier = dockPaneMod) { inner() }
                                                            }
                                                        }
                                                        dockFrame {
                                                        // Resolve bus/master rack override once so both the tab strip and body stay in sync.
                                                        // A dedicated Piano Roll panel (`forcedTab == BottomDetailTab.PIANO_ROLL`) must NEVER
                                                        // be hijacked by a selected bus's Device Rack.
                                                        val stripSelectionLive = selectedTrackIndex == mixerSelectionTrackIdx
                                                        val rackBus = if (stripSelectionLive) project.mixBuses.firstOrNull { it.id == mixerSelectedStripId } else null
                                                        val rackIsMaster = stripSelectionLive && mixerSelectedStripId == "master"
                                                        val rackChannelId: String? = when {
                                                            rackIsMaster -> "master"
                                                            rackBus != null -> rackBus.id
                                                            else -> null
                                                        }
                                                        val effectiveDetailTab = when {
                                                            forcedTab == BottomDetailTab.PIANO_ROLL -> BottomDetailTab.PIANO_ROLL
                                                            rackChannelId != null || trk.isGroupTrack -> BottomDetailTab.DEVICE_CHAIN
                                                            else -> effTab
                                                        }
                                                        Column(modifier = Modifier.fillMaxSize()) {
                                                            if (forcedTab == null) {
                                                            Row(
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .height(34.dp)
                                                                    .padding(horizontal = 10.dp),
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                            ) {
                                                                val isAudioDetailMode = trk.isAudioTrack || (selectedClip?.isAudioClip == true)
                                                                DockTabButton(
                                                                    icon = { fg -> Icon(Icons.Default.Tune, null, tint = fg, modifier = Modifier.size(13.dp)) },
                                                                    label = if (rackIsMaster) strings.mixerMaster else rackBus?.name ?: trk.name,
                                                                    active = effectiveDetailTab == BottomDetailTab.DEVICE_CHAIN,
                                                                    accent = p.accentSecondary,
                                                                    onClick = { activeBottomTab = BottomDetailTab.DEVICE_CHAIN }
                                                                )
                                                                if (!trk.isGroupTrack) {
                                                                    DockTabButton(
                                                                        icon = { fg ->
                                                                            Icon(
                                                                                if (isAudioDetailMode) Icons.Default.GraphicEq else Icons.Default.EditNote,
                                                                                null,
                                                                                tint = fg,
                                                                                modifier = Modifier.size(14.dp)
                                                                            )
                                                                        },
                                                                        label = selectedClip?.name ?: if (isAudioDetailMode) strings.tabAudioClip else strings.tabPianoRoll,
                                                                        active = effectiveDetailTab == BottomDetailTab.PIANO_ROLL,
                                                                        accent = p.accentPrimary,
                                                                        onClick = {
                                                                            selectedGroupBusId = null
                                                                            if (rackChannelId != null) {
                                                                                mixerSelectedStripId = trk.trackUid
                                                                                mixerSelectionTrackIdx = -1
                                                                            }
                                                                            activeBottomTab = BottomDetailTab.PIANO_ROLL
                                                                        }
                                                                    )

                                                                }

                                                                Spacer(Modifier.weight(1f))

                                                                IconToolButton(
                                                                    width = 24.dp,
                                                                    height = 24.dp,
                                                                    onClick = {
                                                                        val nextR = if (bottomMaximized) {
                                                                            if (effTab == BottomDetailTab.DEVICE_CHAIN) 0.36f else 0.48f
                                                                        } else 1.0f
                                                                        persistBottomDockRatio(nextR)
                                                                    }
                                                                ) { fg ->
                                                                    Icon(
                                                                        if (bottomMaximized) Icons.Default.CloseFullscreen else Icons.Default.OpenInFull,
                                                                        contentDescription = null,
                                                                        tint = fg,
                                                                        modifier = Modifier.size(13.dp)
                                                                    )
                                                                }
                                                                IconToolButton(
                                                                    width = 24.dp,
                                                                    height = 24.dp,
                                                                    onClick = {
                                                                        updateSettings(
                                                                            settings.copy(
                                                                                layout = settings.layout.copy(showBottomDock = false)
                                                                            )
                                                                        )
                                                                    }
                                                                ) { fg ->
                                                                    Icon(Icons.Default.Close, contentDescription = null, tint = fg, modifier = Modifier.size(13.dp))
                                                                }
                                                            }
                                                            }

                                                            Box(modifier = Modifier.fillMaxWidth().height(0.5.dp).background(p.borderHairline))

                                                            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                                                // A selected bus (or the master) shows its own insert chain in the
                                                                // same device rack: a virtual track carries the devices while every
                                                                // device edit is routed back onto the bus instead of a track.
                                                                val rackDevices = when {
                                                                    rackIsMaster -> project.masterInserts
                                                                    rackBus != null -> rackBus.devices
                                                                    else -> trk.devices
                                                                }
                                                                val rackTrack = if (rackChannelId == null) trk else TrackModel(
                                                                    index = -1,
                                                                    name = if (rackIsMaster) strings.mixerMaster else rackBus!!.name,
                                                                    colorHex = if (rackIsMaster) 0xFF7AA2FF else 0xFFB38AFF,
                                                                    trackUid = rackChannelId,
                                                                    trackType = TrackType.AUDIO,
                                                                    devices = rackDevices
                                                                )
                                                                fun commitRackDevices(devices: List<DeviceModel>, label: String) {
                                                                    val next = when {
                                                                        rackIsMaster -> project.copy(masterInserts = sortDevicesBySlot(devices))
                                                                        rackBus != null -> project.copy(mixBuses = project.mixBuses.map { b -> if (b.id == rackBus.id) b.copy(devices = sortDevicesBySlot(devices)) else b })
                                                                        else -> return
                                                                    }
                                                                    commitProject(next, label = label)
                                                                }
                                                                fun nextRackSlot(): Int {
                                                                    val used = rackDevices.map { it.slotIndex }.toSet()
                                                                    var slot = 0
                                                                    while (slot in used) slot++
                                                                    return slot
                                                                }
                                                                when (effectiveDetailTab) {
                                                                    BottomDetailTab.DEVICE_CHAIN -> {
                                                                        DeviceRack(
                                                                            track = rackTrack,
                                                                            wavetablePreview = wavetablePreview,
                                                                            language = settings.language,
                                                                            isResourceDropTarget = isDroppingOnDeviceRack,
                                                                            previewPlayingPresetKey = previewPlayingInstrumentId,
                                                                            previewLoadingPresetKey = previewLoadingInstrumentId,
                                                                            onSelectSynthPreset = { spec -> applySynthPresetOnTrack(safeTrackIdx, spec) },
                                                                            onSelectSoundFontPreset = { spec -> applySoundFontPresetOnTrack(safeTrackIdx, spec) },
                                                                             onSelectImportedSoundFontPreset = { bank, program -> applySoundFontParamsOnTrack(safeTrackIdx, bank, program) },
                                                                             onPreviewImportedSoundFontPreset = { path, bank, program -> previewImportedSoundFontPreset(path, bank, program) },
                                                                            onPreviewSynthPreset = { spec -> togglePreviewSynthPreset(spec) },
                                                                            onPreviewSoundFontPreset = { spec -> togglePreviewSoundFontPreset(spec) },
                                                                            vocalVoicebanks = vocalVoicebanks,
                                                                            pluginNotes = settings.pluginNotes,
                                                                            onSavePluginNote = { noteKey, noteText ->
                                                                                val nextNotes = settings.pluginNotes.toMutableMap()
                                                                                if (noteText.isBlank()) nextNotes.remove(noteKey) else nextNotes[noteKey] = noteText.trim()
                                                                                updateSettings(settings.copy(pluginNotes = nextNotes))
                                                                            },
                                                                            pluginDoubleTapAction = settings.pluginDoubleTapAction,
                                                                            onSelectVocalVoicebank = { vb ->
                                                                                val newInst = DemoProjectFactory.createOpenUtauVocalDevice(0, vb)
                                                                                val updated = project.copy(
                                                                                    tracks = project.tracks.map { t ->
                                                                                        if (t.index != safeTrackIdx) t else {
                                                                                            val fx = t.devices.filterNot { it.isInstrument || it.slotIndex == 0 }
                                                                                            t.copy(devices = sortDevicesBySlot(listOf(newInst) + fx))
                                                                                        }
                                                                                    }
                                                                                )
                                                                                commitProject(updated, fullEngineReload = false, label = vb.name)
                                                                                engine.syncTrackDevicesInPlace(updated, safeTrackIdx)
                                                                                engine.syncVocalTrackLyrics(updated, safeTrackIdx, debounceMs = 0L)
                                                                            },
                                                                            onImportVocalVoicebank = { importVoicebankLauncher.launch(arrayOf("*/*")) },
                                                                            onOpenDiffSingerHub = { showDiffSingerHub = true },
                                                                            onOpenRemoteBridgeGui = { slotIdx ->
                                                                                val dev = trk.devices.firstOrNull { it.slotIndex == slotIdx }
                                                                                val isZhGui = settings.language == AppLanguage.ZH_CN
                                                                                if (dev?.backend == DeviceBackend.REMOTE_AAP_PLUGIN) {
                                                                                    openAapGuiForSlot(safeTrackIdx, slotIdx)
                                                                                } else {
                                                                                    val ok = engine.openRemoteBridgeGui(safeTrackIdx, slotIdx)
                                                                                    statusBanner = if (ok) {
                                                                                        if (isZhGui) "已在电脑屏幕打开插件界面" else "Opened plugin GUI on PC"
                                                                                    } else {
                                                                                        if (isZhGui) "未能打开电脑插件界面" else "Could not open PC plugin GUI"
                                                                                    }
                                                                                }
                                                                            },
                                                                            onParameterChange = param@{ slotIdx, paramId, value ->
                                                                                if (rackChannelId != null) {
                                                                                    engine.setBusDeviceParameter(project, rackChannelId, slotIdx, paramId, value)
                                                                                    val liveDevices = when {
                                                                                        rackIsMaster -> project.masterInserts
                                                                                        rackBus != null -> project.mixBuses.firstOrNull { it.id == rackBus.id }?.devices ?: rackDevices
                                                                                        else -> rackDevices
                                                                                    }
                                                                                    commitRackDevices(liveDevices.map { d ->
                                                                                        if (d.slotIndex != slotIdx) d else d.copy(parameters = d.parameters.map { pm -> if (pm.id == paramId) pm.copy(value = value) else pm })
                                                                                    }, "Bus param")
                                                                                    return@param
                                                                                }
                                                                                val targetDev = trk.devices.firstOrNull { it.slotIndex == slotIdx }
                                                                                val isWavetablePreset = (paramId == 27 && targetDev?.backend == DeviceBackend.BUILTIN_WAVETABLE_AAP)
                                                                                val isBuiltinInstPreset = (paramId == 0 && targetDev?.backend == DeviceBackend.BUILTIN_INSTRUMENT)
                                                                                val nextParams = when {
                                                                                    isWavetablePreset -> DemoProjectFactory.defaultWavetableParams(value.toInt())
                                                                                    isBuiltinInstPreset && targetDev != null -> DemoProjectFactory.defaultParamsForPlugin(targetDev.pluginId, value.toInt())
                                                                                    else -> null
                                                                                }
                                                                                if (nextParams != null) {
                                                                                    nextParams.forEach { pm ->
                                                                                        engine.setDeviceParameterWithGroups(project, safeTrackIdx, slotIdx, pm.id, pm.value)
                                                                                    }
                                                                                } else {
                                                                                    engine.setDeviceParameterWithGroups(project, safeTrackIdx, slotIdx, paramId, value)
                                                                                }
                                                                                val next = project.copy(
                                                                                    tracks = project.tracks.map { t ->
                                                                                        if (t.index != safeTrackIdx) t else t.copy(
                                                                                            devices = t.devices.map { d ->
                                                                                                if (d.slotIndex != slotIdx) d else d.copy(
                                                                                                    parameters = nextParams ?: d.parameters.map { pm ->
                                                                                                        if (pm.id == paramId) pm.copy(value = value) else pm
                                                                                                    }
                                                                                                )
                                                                                            }
                                                                                        )
                                                                                    }
                                                                                )
                                                                                if (isWavetablePreset || isBuiltinInstPreset) {
                                                                                    lastRackParamEditStamp = null
                                                                                    commitProject(next, label = "Preset")
                                                                                } else {
                                                                                    val nowMs = android.os.SystemClock.uptimeMillis()
                                                                                    val prevRackStamp = lastRackParamEditStamp
                                                                                    val sameRackGesture = prevRackStamp != null &&
                                                                                        prevRackStamp.first == safeTrackIdx &&
                                                                                        prevRackStamp.second == slotIdx &&
                                                                                        (nowMs - prevRackStamp.third) < 1200L
                                                                                    if (!sameRackGesture) {
                                                                                        pushDragCheckpoint("${targetDev?.displayName ?: "Device"} Param")
                                                                                    }
                                                                                    lastRackParamEditStamp = Triple(safeTrackIdx, slotIdx, nowMs)
                                                                                    previewProject(next)
                                                                                }
                                                                                // For OpenUtau vocal devices: Gain (paramId == 6) is pure real-time C++ output trim
                                                                                // and NEVER triggers DiffSinger re-rendering! Only synth conditioning params (1..5)
                                                                                // schedule a debounced incremental sync.
                                                                                if (targetDev?.backend == DeviceBackend.OPENUTAU_VOCAL && paramId in 1..5) {
                                                                                    engine.syncVocalTrackLyrics(next, safeTrackIdx, debounceMs = 480L)
                                                                                }
                                                                            },
                                                                            onToggleDeviceBypass = bypass@{ slotIdx ->
                                                                                if (rackChannelId != null) {
                                                                                    val dev = rackDevices.firstOrNull { it.slotIndex == slotIdx } ?: return@bypass
                                                                                    commitRackDevices(rackDevices.map { if (it.slotIndex == slotIdx) it.copy(bypassed = !dev.bypassed) else it }, "Bus bypass")
                                                                                    if (!dev.bypassed) engine.setBusDeviceBypass(project, rackChannelId, slotIdx, true) else engine.setBusDeviceBypass(project, rackChannelId, slotIdx, false)
                                                                                    return@bypass
                                                                                }
                                                                                toggleDeviceBypassOnTrack(safeTrackIdx, slotIdx)
                                                                            },
                                                                            onSetDevicesBypassed = batch@{ slots, bypassed ->
                                                                                if (rackChannelId != null) {
                                                                                    commitRackDevices(rackDevices.map { if (it.slotIndex in slots) it.copy(bypassed = bypassed) else it }, "Bus bypass")
                                                                                    slots.forEach { slot -> engine.setBusDeviceBypass(project, rackChannelId, slot, bypassed) }
                                                                                    return@batch
                                                                                }
                                                                                setDevicesBypassedOnTrack(safeTrackIdx, slots, bypassed)
                                                                            },
                                                                            onAddBuiltinFx = addfx@{ pluginId ->
                                                                                if (rackChannelId != null) {
                                                                                    if (rackDevices.size >= 8) return@addfx
                                                                                    commitRackDevices(rackDevices + DemoProjectFactory.createBuiltinFxDevice(nextRackSlot(), pluginId), "Add FX")
                                                                                    return@addfx
                                                                                }
                                                                                addBuiltinFxToTrack(safeTrackIdx, pluginId)
                                                                            },
                                                                            onRemoveDevice = rmv@{ slotIdx ->
                                                                                if (rackChannelId != null) {
                                                                                    commitRackDevices(rackDevices.filterNot { it.slotIndex == slotIdx }, "Remove device")
                                                                                    return@rmv
                                                                                }
                                                                                removeDeviceFromTrack(safeTrackIdx, slotIdx)
                                                                            },
                                                                            onRemoveDevicesBatch = rmvBatch@{ slots ->
                                                                                if (rackChannelId != null) {
                                                                                    commitRackDevices(rackDevices.filterNot { it.slotIndex in slots }, "Remove devices")
                                                                                    return@rmvBatch
                                                                                }
                                                                                removeDevicesBatchFromTrack(safeTrackIdx, slots)
                                                                            },
                                                                            onReorderFx = reorder@{ fromFx, toFx ->
                                                                                if (rackChannelId != null) {
                                                                                    val fx = sortDevicesBySlot(rackDevices)
                                                                                    if (fromFx !in fx.indices || toFx !in fx.indices) return@reorder
                                                                                    val moved = fx.toMutableList().apply { add(toFx, removeAt(fromFx)) }
                                                                                    commitRackDevices(moved.mapIndexed { i, d -> d.copy(slotIndex = i) }, "Reorder FX")
                                                                                    return@reorder
                                                                                }
                                                                                reorderFxOnTrack(safeTrackIdx, fromFx, toFx)
                                                                            },
                                                                            onAddAapClick = {
                                                                                updateSettings(
                                                                                    settings.copy(
                                                                                        layout = settings.layout.copy(showResourceBrowser = true)
                                                                                    )
                                                                                )
                                                                                engine.scanAapPlugins()
                                                                            },
                                                                            onTriggerAuditionNote = { pitch ->
                                                                                engine.noteOn(safeTrackIdx, pitch, 0.92f)
                                                                                scope.launch {
                                                                                    delay(220L)
                                                                                    engine.noteOff(safeTrackIdx, pitch)
                                                                                }
                                                                            },
                                                                            autoEmbedAapGuiInRack = settings.autoEmbedAapGuiInRack,
                                                                            canShowEmbeddedAapGui = !settings.layout.showKeyboardDock &&
                                                                                activeAapGuiTargets.isEmpty() &&
                                                                                !showSettingsDialog &&
                                                                                !showChordGeneratorDialog &&
                                                                                !showDiffSingerHub &&
                                                                                !showRecognitionHub &&
                                                                                !showFilePopover &&
                                                                                !showHistoryPopover &&
                                                                                pendingAudioConvert == null &&
                                                                                pendingRecoveryInfo == null &&
                                                                                renameTarget == null &&
                                                                                exportingTracks.isEmpty() &&
                                                                                !showExitUnsavedDialog &&
                                                                                pendingSwitchProjectMeta == null &&
                                                                                pendingDeleteProjectFiles == null &&
                                                                                pendingPublicAudioDelete == null &&
                                                                                pendingPrivateSampleDelete == null,
                                                                            aapPresetsBySlot = trk.devices
                                                                                .filter { it.backend == DeviceBackend.REMOTE_AAP_PLUGIN }
                                                                                .associate { d ->
                                                                                    d.slotIndex to aapPresetsCache[
                                                                                        aapPresetCacheKey(safeTrackIdx, d.slotIndex, d.pluginId)
                                                                                    ].orEmpty()
                                                                                },
                                                                            getAapGuiTarget = { slotIdx ->
                                                                                engine.getRemoteAapGuiTarget(safeTrackIdx, slotIdx)
                                                                            },
                                                                            onRequestLoadAapPresets = { slotIdx ->
                                                                                trk.devices.firstOrNull { it.slotIndex == slotIdx }?.let { d ->
                                                                                    loadAapPresetsForSlot(safeTrackIdx, slotIdx, d.pluginId)
                                                                                }
                                                                            },
                                                                            onSelectAapPreset = { slotIdx, presetIdx ->
                                                                                selectAapPresetOnSlot(safeTrackIdx, slotIdx, presetIdx)
                                                                            },
                                                                            onReloadAapKeepParams = { slotIdx ->
                                                                                reloadAapSlotKeepingParams(safeTrackIdx, slotIdx)
                                                                            },
                                                                            onLaunchAapExternalActivity = { slotIdx ->
                                                                                engine.launchRemoteAapActivityGui(
                                                                                    launchContext = context,
                                                                                    trackIndex = safeTrackIdx,
                                                                                    deviceSlot = slotIdx,
                                                                                    allowFallbackMainActivity = true
                                                                                )
                                                                            },
                                                                            aapGuiRefreshKey = aapGuiRefreshKey,
                                                                            auditioningAapPresetKey = auditioningAapPresetKey,
                                                                            onPreviewAapPreset = { slotIdx, presetIdx ->
                                                                                previewAapPresetOnSlot(safeTrackIdx, slotIdx, presetIdx)
                                                                            },
                                                                            onStopAapPresetPreview = {
                                                                                stopAapPresetAudition()
                                                                            },
                                                                            rackLayoutOrientation = settings.rackLayoutOrientation,
                                                                            modifier = Modifier.onGloballyPositioned { coords ->
                                                                                deviceRackBounds = coords.boundsInRoot()
                                                                            }
                                                                        )
                                                                    }

                                                                    BottomDetailTab.PIANO_ROLL -> {
                                                                        if (trk.isAudioTrack || selectedClip?.isAudioClip == true) {
                                                                            AudioClipEditor(
                                                                                clip = selectedClip?.takeIf { it.isAudioClip },
                                                                                bpm = project.bpm,
                                                                                beatsPerBar = project.beatsPerBar,
                                                                                beatStep = (4.0 / project.timeSigDenominator.coerceIn(2, 16)).coerceAtLeast(0.25),
                                                                                trackColorHex = trk.colorHex,
                                                                                playheadBeat = 0.0,
                                                                                playheadBeatProvider = { smoothPlayheadState.value },
                                                                                waveformStyle = settings.waveformStyle,
                                                                                waveformDetail = settings.waveformDetail,
                                                                                isApplyingAudio = isApplyingAudioEdit,
                                                                                onEstimateBpm = { c ->
                                                                                    val path = c.audioFilePath
                                                                                    if (path != null) engine.estimateAudioBpm(path, c.audioOffsetSec, c.audioDurationSec) else project.bpm
                                                                                },
                                                                                onPreviewClip = { previewClip ->
                                                                                    val cur = latestProject
                                                                                    val curTrk = cur.tracks.getOrNull(trk.index) ?: return@AudioClipEditor
                                                                                    val updatedClips = curTrk.clips.map { c ->
                                                                                        if (c.id == previewClip.id) previewClip else c
                                                                                    }
                                                                                    previewProject(
                                                                                        cur.copy(
                                                                                            tracks = cur.tracks.map { t ->
                                                                                                if (t.index == trk.index) t.copy(clips = updatedClips) else t
                                                                                            }
                                                                                        )
                                                                                    )
                                                                                },
                                                                                onUpdateClip = { updatedClip, commitHistory ->
                                                                                    val updatedClips = trk.clips.map { c ->
                                                                                        if (c.id == updatedClip.id) updatedClip else c
                                                                                    }
                                                                                    val nextProj = project.copy(
                                                                                        tracks = project.tracks.map { t ->
                                                                                            if (t.index == trk.index) t.copy(clips = updatedClips) else t
                                                                                        }
                                                                                    )
                                                                                    if (commitHistory) commitProject(nextProj, label = "Audio Clip") else previewProject(nextProj)
                                                                                    scope.launch {
                                                                                        isApplyingAudioEdit = true
                                                                                        engine.syncAudioClipMetaOrReload(trk.index, updatedClips)
                                                                                        isApplyingAudioEdit = false
                                                                                    }
                                                                                },
                                                                                onSeekBeat = { beat -> engine.seekToBeat(beat) },
                                                                                onImportAudioClick = {
                                                                                    pendingAudioImportTrackIdx = trk.index
                                                                                    importAudioLauncher.launch(arrayOf("audio/*"))
                                                                                },
                                                                                onInfoHint = { hint -> infoBarHint = hint }
                                                                            )
                                                                        } else {
                                                                            PianoRollEditor(
                                                                                activeTrackIndex = safeTrackIdx,
                                                                                envelopeAllowedParams = clipEnvelopeParamsFor(trk),
                                                                                deviceParamChoices = trk.devices.flatMap { dev ->
                                                                                    dev.parameters.take(64).map { pm ->
                                                                                        com.irideswave.app.ui.components.EnvParamChoice(
                                                                                            id = "dev:${dev.slotIndex}:${pm.id}",
                                                                                            label = pm.name,
                                                                                            section = (if (settings.language == AppLanguage.ZH_CN) "设备 · " else "Device · ") + dev.displayName,
                                                                                            hasPoints = trk.mixRoute.deviceLanes.any { it.slotIndex == dev.slotIndex && it.paramId == pm.id && it.points.isNotEmpty() }
                                                                                        )
                                                                                    }
                                                                                },
                                                                                deviceLanes = trk.mixRoute.deviceLanes,
                                                                                onDeviceLanePoints = { slot, pid, pts ->
                                                                                    val dev = trk.devices.firstOrNull { it.slotIndex == slot }
                                                                                    val pm = dev?.parameters?.firstOrNull { it.id == pid }
                                                                                    val key = if (dev != null) "${dev.pluginId}|${dev.packageName}|${dev.sourcePath}" else ""
                                                                                    val others = trk.mixRoute.deviceLanes.filterNot { it.slotIndex == slot && it.paramId == pid && (key.isEmpty() || it.deviceKey.isEmpty() || it.deviceKey == key) }
                                                                                    val newLanes = if (pts.isEmpty()) others else others + com.irideswave.model.DeviceParamLane(slot, pid, pts, true, key, pm?.name.orEmpty(), dev?.displayName.orEmpty())
                                                                                    val next = project.copy(tracks = project.tracks.map { t -> if (t.index == trk.index) t.copy(mixRoute = t.mixRoute.copy(deviceLanes = newLanes)) else t })
                                                                                    commitProject(next, label = "Device Automation")
                                                                                },
                                                                                clip = selectedClip?.takeUnless { it.isAudioClip },
                                                                                sameTrackOtherClips = sameTrackOtherClips,
                                                                                trackColorHex = trk.colorHex,
                                                                                ghostNotesSongTimeline = ghostNotesSongTimeline,
                                                                                playheadBeatProvider = { smoothPlayheadState.value },
                                                                                onSeekBeat = { beat -> engine.seekToBeat(beat) },
                                                                                isVocalTrack = trk.isVocalTrack || trk.devices.any { it.backend == DeviceBackend.OPENUTAU_VOCAL },
                                                                                showVocalWaveform = settings.pianoRollShowVocalWaveform,
                                                                                onToggleShowVocalWaveform = { show ->
                                                                                    updateSettings(settings.copy(pianoRollShowVocalWaveform = show))
                                                                                },
                                                                                vocalWaveformPeaks = selectedClip?.let { vocalClipWaveforms[safeTrackIdx to it.id] }.orEmpty(),
                                                                                onOpenChordGenerator = { showChordGeneratorDialog = true },
                                                                                isPlaying = isPlaying,
                                                                                playheadFollowMode = settings.playheadFollowMode,
                                                                                smoothReturnAndLoopScrollAnimation = settings.smoothReturnAndLoopScrollAnimation,
                                                                                defaultGridSnap = settings.defaultGridSnap,
                                                                                noteSnapEnabled = settings.noteSnapEnabled,
                                                                                snapSensitivity = settings.snapSensitivity,
                                                                                velocityLaneHeightDp = settings.layout.velocityLaneHeightDp,
                                                                                auditionEnabledDefault = settings.auditionNotesInPianoRoll,
                                                                                onSwitchToTrackClip = { targetTrackIdx, targetClipId ->
                                                                                    selectedTrackIndex = targetTrackIdx.coerceIn(0, (project.tracks.size - 1).coerceAtLeast(0))
                                                                                    selectedClipId = targetClipId
                                                                                },
                                                                                onUpdateClipMeta = { updatedClip ->
                                                                                    val prevClip = trk.clips.firstOrNull { it.id == updatedClip.id }
                                                                                    val isExpanded = prevClip != null && updatedClip.lengthBeats > prevClip.lengthBeats + 1e-4
                                                                                    val updatedClips = if (isExpanded) {
                                                                                        ClipArrangementOps.resolveNonOverlapping(
                                                                                            trk.clips.filterNot { it.id == updatedClip.id },
                                                                                            listOf(updatedClip)
                                                                                        )
                                                                                    } else {
                                                                                        trk.clips.map { c ->
                                                                                            if (c.id == updatedClip.id) updatedClip else c
                                                                                        }
                                                                                    }
                                                                                    val isGainOnlyChange = prevClip != null &&
                                                                                        prevClip.copy(clipGain = updatedClip.clipGain) == updatedClip
                                                                                    if (isGainOnlyChange) {
                                                                                        val cur = latestProject
                                                                                        val next = cur.copy(
                                                                                            tracks = cur.tracks.map { t ->
                                                                                                if (t.index == trk.index) t.copy(clips = updatedClips) else t
                                                                                            }
                                                                                        )
                                                                                        previewProject(next)
                                                                                        engine.syncVocalClipGains(next, trk.index)
                                                                                    } else {
                                                                                        updateTrackClips(trk.index, updatedClips, recordHistory = false)
                                                                                    }
                                                                                },
                                                                                onToggleNoteSnap = { enabled ->
                                                                                    updateSettings(settings.copy(noteSnapEnabled = enabled))
                                                                                },
                                                                                onResizeVelocityLaneDp = { newH ->
                                                                                    updateSettings(
                                                                                        settings.copy(
                                                                                            layout = settings.layout.copy(velocityLaneHeightDp = newH)
                                                                                        )
                                                                                    )
                                                                                },
                                                                                onEditGestureStart = { pushDragCheckpoint() },
                                                                                isMultiTouchSuppressed = {
                                                                                    studioMultiTouchActive ||
                                                                                        (SystemClock.uptimeMillis() - lastStudioMultiTouchUptimeMs) < 420L
                                                                                },
                                                                                onNotesChanged = { updatedNotes ->
                                                                                    val clip = selectedClip ?: return@PianoRollEditor
                                                                                    val updatedClips = trk.clips.map { c ->
                                                                                        if (c.id == clip.id) c.copy(notes = updatedNotes) else c
                                                                                    }
                                                                                    updateTrackClips(trk.index, updatedClips, recordHistory = false)
                                                                                },
                                                                                onAuditionNote = { pitch, velocity ->
                                                                                    scope.launch {
                                                                                        engine.noteOn(trk.index, pitch, velocity)
                                                                                        delay(160L)
                                                                                        engine.noteOff(trk.index, pitch)
                                                                                    }
                                                                                },
                                                                                onKeyAxisNoteOn = { pitch, velocity ->
                                                                                    engine.noteOn(trk.index, pitch, velocity)
                                                                                },
                                                                                onKeyAxisNoteOff = { pitch ->
                                                                                    engine.noteOff(trk.index, pitch)
                                                                                },
                                                                                noteClipboard = noteClipboard,
                                                                                onUpdateNoteClipboard = { noteClipboard = it },
                                                                                onAuditionChordDown = { pitches ->
                                                                                    pitches.forEach { p -> engine.noteOn(trk.index, p, 0.82f) }
                                                                                },
                                                                                onAuditionChordUp = { pitches ->
                                                                                    pitches.forEach { p -> engine.noteOff(trk.index, p) }
                                                                                },
                                                                                onInfoHint = { hint -> infoBarHint = hint }
                                                                            )
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                        }
                                                        }
                                                
                                                    }
                                                }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(
                                                    horizontal = uiSpacing(StudioTokens.SpaceXs),
                                                    vertical = uiSpacing(StudioTokens.SpaceXxs)
                                                )
                                        ) {
                                        if (useDockingWorkspace) {
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxHeight()
                                            ) {
                                                DockingWorkspace(
                                                    snapshot = dockSnapshot,
                                                    onSnapshotChange = { next -> commitDockSnapshot(next, persistToSettings = false) },
                                                    titleOf = { id -> strings.dockPanelTitle(id) },
                                                    iconOf = { id -> dockPanelIcon(id) },
                                                    onResetLayout = {
                                                        commitDockSnapshot(DockTreeOps.defaultSnapshot())
                                                    },
                                                    pluginWindows = dockSnapshot.pluginWindows,
                                                    pluginTitle = { win ->
                                                        val trk = project.tracks.getOrNull(win.trackIndex)
                                                        val dev = trk?.devices?.firstOrNull { it.slotIndex == win.slotIndex }
                                                        dev?.displayName?.takeIf { it.isNotBlank() }
                                                            ?: trk?.name
                                                            ?: strings.dockPanelTitle(DockPanelId.DEVICE_RACK)
                                                    },
                                                    onPluginWindowCommit = { win ->
                                                        commitDockSnapshot(
                                                            dockSnapshot.copy(
                                                                pluginWindows = dockSnapshot.pluginWindows
                                                                    .filterNot { it.key == win.key } + win
                                                            )
                                                        )
                                                    },
                                                    onPluginWindowClose = { win ->
                                                        syncLiveAapParameters(
                                                            win.trackIndex,
                                                            win.slotIndex,
                                                            captureState = true
                                                        )
                                                        activeAapGuiTargets = activeAapGuiTargets.filterNot {
                                                            it.trackIndex == win.trackIndex && it.slotIndex == win.slotIndex
                                                        }
                                                        commitDockSnapshot(
                                                            dockSnapshot.copy(
                                                                // Also drop the dedicated plugin pane this window occupied,
                                                                // otherwise a stale "0:0" empty pane stays behind forever.
                                                                root = DockTreeOps.removePluginPane(dockSnapshot.root, win.key)
                                                                    ?: dockSnapshot.root,
                                                                pluginWindows = dockSnapshot.pluginWindows.filterNot { it.key == win.key }
                                                            )
                                                        )
                                                    },
                                                    pluginHeaderActions = { win ->
                                                        val trk = project.tracks.getOrNull(win.trackIndex)
                                                        val dev = trk?.devices?.firstOrNull { it.slotIndex == win.slotIndex }
                                                        val pluginPresets = if (dev != null) {
                                                            aapPresetsCache[
                                                                aapPresetCacheKey(win.trackIndex, win.slotIndex, dev.pluginId)
                                                            ].orEmpty()
                                                        } else emptyList()
                                                        val isZhWin = settings.language == AppLanguage.ZH_CN
                                                        val curPresetPos = pluginPresets.indexOfFirst { it.index == (dev?.aapPresetIndex ?: -1) }
                                                        val presetLabel = dev?.aapPresetName?.takeIf { it.isNotBlank() }
                                                            ?: pluginPresets.firstOrNull { it.index == (dev?.aapPresetIndex ?: -1) }?.name?.takeIf { it.isNotBlank() }
                                                            ?: if (pluginPresets.isNotEmpty()) {
                                                                if (isZhWin) "预设 (${pluginPresets.size})" else "Presets (${pluginPresets.size})"
                                                            } else {
                                                                if (isZhWin) "预设" else "Preset"
                                                            }
                                                        val badgeLabel = when {
                                                            pluginPresets.isEmpty() -> ""
                                                            curPresetPos >= 0 -> "${curPresetPos + 1}/${pluginPresets.size}"
                                                            else -> "${pluginPresets.size}"
                                                        }
                                                        // Compact single preset button: opens the unified preset window.
                                                        // (The old inline prev/next/label bar was wide enough to occlude the tabs.)
                                                        IconToolButton(
                                                            width = 22.dp,
                                                            height = 22.dp,
                                                            cornerRadius = 7.dp,
                                                            onClick = {
                                                                if (pluginPresets.isNotEmpty() || (dev?.aapPresetName?.isNotBlank() == true)) {
                                                                    dockAapPresetBrowserTarget = win.trackIndex to win.slotIndex
                                                                } else if (dev != null) {
                                                                    loadAapPresetsForSlot(win.trackIndex, win.slotIndex, dev.pluginId, forceRefresh = true)
                                                                }
                                                            }
                                                        ) { fg ->
                                                            Icon(
                                                                imageVector = Icons.Default.Bookmarks,
                                                                contentDescription = presetLabel,
                                                                tint = if (pluginPresets.isNotEmpty()) p.accentSecondary else fg,
                                                                modifier = Modifier.size(13.dp)
                                                            )
                                                        }
                                                        Icon(
                                                            imageVector = Icons.Default.Refresh,
                                                            contentDescription = if (isZhWin) "保参重载" else "Reload",
                                                            tint = p.textMuted,
                                                            modifier = Modifier
                                                                .size(20.dp)
                                                                .clip(StudioRoundedShape(5.dp))
                                                                .clickable { reloadAapSlotKeepingParams(win.trackIndex, win.slotIndex) }
                                                                .padding(3.5.dp)
                                                        )
                                                        Icon(
                                                            imageVector = Icons.Default.OpenInNew,
                                                            contentDescription = if (isZhWin) "外部窗口" else "External",
                                                            tint = p.textMuted,
                                                            modifier = Modifier
                                                                .size(20.dp)
                                                                .clip(StudioRoundedShape(5.dp))
                                                                .clickable {
                                                                    engine.launchRemoteAapActivityGui(
                                                                        launchContext = context,
                                                                        trackIndex = win.trackIndex,
                                                                        deviceSlot = win.slotIndex,
                                                                        allowFallbackMainActivity = true
                                                                    )
                                                                }
                                                                .padding(3.5.dp)
                                                        )
                                                    },
                                                    pluginWindowContent = { win ->
                                                        LaunchedEffect(win.trackIndex, win.slotIndex) {
                                                            val pid = project.tracks.getOrNull(win.trackIndex)
                                                                ?.devices?.firstOrNull { it.slotIndex == win.slotIndex }
                                                                ?.pluginId
                                                            if (!pid.isNullOrBlank()) {
                                                                loadAapPresetsForSlot(win.trackIndex, win.slotIndex, pid)
                                                            }
                                                        }
                                                        val hideSurfaceForOverlay = dockAapPresetBrowserTarget != null ||
                                                            showSettingsDialog ||
                                                            showChordGeneratorDialog ||
                                                            showDiffSingerHub ||
                                                            showRecognitionHub ||
                                                            showFilePopover ||
                                                            showHistoryPopover ||
                                                            pianoPresetDialogOpen
                                                        DockPluginGuiPanel(
                                                            target = activeAapGuiTargets.firstOrNull {
                                                                it.trackIndex == win.trackIndex && it.slotIndex == win.slotIndex
                                                            },
                                                            language = settings.language,
                                                            surfaceHidden = hideSurfaceForOverlay,
                                                            onLaunchExternalActivity = {
                                                                engine.launchRemoteAapActivityGui(
                                                                    launchContext = context,
                                                                    trackIndex = win.trackIndex,
                                                                    deviceSlot = win.slotIndex,
                                                                    allowFallbackMainActivity = true
                                                                )
                                                            }
                                                        )
                                                    },
                                                    modifier = Modifier.fillMaxSize()
                                                ) { panelId ->
                                                    when (panelId) {
                                                        DockPanelId.MIXER -> MixerPanel(
                                                            project = project,
                                                            pollMeters = engine::readMixerMeters,
                                                            previewGain = { id, gain -> engine.previewMixerGain(project, id, gain) },
                                                            previewPan = { id, pan -> if (id != null) engine.previewMixerPan(project, id, pan) },
                                                            previewSend = { id, bus, level, pan -> engine.previewMixSend(project, id, bus, level, pan) },
                                                            onBusParam = { busId, slot, pid, v -> engine.setBusDeviceParameter(project, busId, slot, pid, v) },
                                                            pollGainReduction = { busId, slot -> engine.readBusGainReductionDb(busId, slot) },
                                                            onDetectorListen = { busId, slot, on -> engine.setDetectorListen(project, busId, slot, on) },
                                                            onStripHit = { hit -> mixerStripHits[hit.id] = hit },
                                                            dropStripId = mixerDropStripId,
                                                            selectedStripId = mixerSelectedStripId,
                                                            onSelectStrip = { stripId ->
                                                                mixerSelectedStripId = stripId
                                                                selectedGroupBusId = stripId?.takeIf { id ->
                                                                    project.mixBuses.any { it.id == id && it.kind == MixBusKind.GROUP }
                                                                }
                                                                val idx = project.tracks.indexOfFirst { it.trackUid == stripId }
                                                                if (idx >= 0) selectedTrackIndex = idx
                                                                mixerSelectionTrackIdx = if (idx >= 0) idx else selectedTrackIndex
                                                            },
                                                            headerActions = { classicViewSwitch() },
                                                            onEdit = { next, label ->
                                                                if (engine.syncMixGraph(next)) {
                                                                    next.tracks.filter { it.devices != project.tracks.getOrNull(it.index)?.devices }.forEach { engine.syncTrackDevicesInPlace(next,it.index) }
                                                                    engine.syncAllTrackMixers(next)
                                                                    engine.setMasterVolume(next.masterVolume)
                                                                    commitProject(next, label = label)
                                                                    if (selectedGroupBusId != null && next.mixBuses.none { it.id == selectedGroupBusId && it.kind == MixBusKind.GROUP }) {
                                                                        selectedGroupBusId = null
                                                                    }
                                                                } else statusBanner = if (settings.language == AppLanguage.ZH_CN) "未能应用混音路由" else "Mixer routing was rejected"
                                                            }
                                                        )
                                                        DockPanelId.LIBRARY ->
                                                            renderLibraryPanel(Modifier.fillMaxSize())
                                                        DockPanelId.ARRANGEMENT ->
                                                            renderArrangementPanel(Modifier.fillMaxSize())
                                                        DockPanelId.DEVICE_RACK -> {
                                                            val trk = selectedTrack
                                                            if (trk != null) {
                                                                renderBottomDockPanel(
                                                                    Modifier
                                                                        .fillMaxSize()
                                                                        .onGloballyPositioned { coords ->
                                                                            deviceRackBounds = coords.boundsInRoot()
                                                                        },
                                                                    trk,
                                                                    BottomDetailTab.DEVICE_CHAIN
                                                                )
                                                            } else {
                                                                DockPanelEmptyHint(strings.dockPanelNoTrackHint)
                                                            }
                                                        }
                                                        DockPanelId.PIANO_ROLL -> {
                                                            val trk = selectedTrack
                                                            if (trk != null && !trk.isGroupTrack) {
                                                                renderBottomDockPanel(
                                                                    Modifier.fillMaxSize(),
                                                                    trk,
                                                                    BottomDetailTab.PIANO_ROLL
                                                                )
                                                            } else {
                                                                DockPanelEmptyHint(strings.dockPanelNoTrackHint)
                                                            }
                                                        }
                                                        DockPanelId.BOTTOM_DOCK -> {
                                                            val trk = selectedTrack
                                                            if (trk != null) {
                                                                renderBottomDockPanel(Modifier.fillMaxSize(), trk, null)
                                                            } else {
                                                                DockPanelEmptyHint(strings.dockPanelNoTrackHint)
                                                            }
                                                        }
                                                        DockPanelId.AI_ASSISTANT ->
                                                            renderAiAssistantPanel(false, Modifier.fillMaxSize())
                                                    }
                                                }
                                            }
                                        } else {
                                        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                            // TOP AREA: Resource Browser side-by-side with Arrangement View
                                            if (!bottomMaximized) {
                                                Row(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .fillMaxWidth()
                                                ) {
                                                    AnimatedVisibility(
                                                        visible = settings.layout.showResourceBrowser && !isCompactPhoneStudio,
                                                        enter = StudioMotion.leftPanelEnter(animSpeed),
                                                        exit = StudioMotion.leftPanelExit(animSpeed)
                                                    ) {
                                                        Row(modifier = Modifier.fillMaxHeight()) {
                                                            val libWidthDp = (draggingResourceWidthDp ?: settings.layout.resourceBrowserWidthDp.coerceIn(108f, 360f))
                                                                .coerceIn(48f, 360f).dp
                                                            StudioWorkspacePane(
                                                                modifier = Modifier.width(libWidthDp).fillMaxHeight()
                                                            ) {
                                                                renderLibraryPanel(Modifier.fillMaxSize())
                                                            }

                                                            VerticalResizeSplitter(
                                                                onDragStart = {
                                                                    draggingResourceWidthDp = settings.layout.resourceBrowserWidthDp.coerceIn(108f, 360f)
                                                                },
                                                                onDragDeltaPx = { deltaPx ->
                                                                    val deltaDp = with(density) { deltaPx.toDp().value }
                                                                    val base = draggingResourceWidthDp ?: settings.layout.resourceBrowserWidthDp
                                                                    draggingResourceWidthDp = (base + deltaDp).coerceIn(48f, 360f)
                                                                },
                                                                onDragEnd = {
                                                                    val finalW = draggingResourceWidthDp
                                                                    draggingResourceWidthDp = null
                                                                    if (finalW != null) {
                                                                        if (finalW < 76f) {
                                                                            updateSettings(
                                                                                settings.copy(
                                                                                    layout = settings.layout.copy(
                                                                                        showResourceBrowser = false,
                                                                                        resourceBrowserWidthDp = settings.layout.resourceBrowserWidthDp.coerceIn(108f, 360f)
                                                                                    )
                                                                                )
                                                                            )
                                                                        } else {
                                                                            updateSettings(settings.copy(layout = settings.layout.copy(resourceBrowserWidthDp = finalW.coerceIn(108f, 360f))))
                                                                        }
                                                                    }
                                                                }
                                                            )
                                                        }
                                                    }

                                                    StudioWorkspacePane(
                                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                                    ) {
                                                    if (classicMixerView) {
                                                        MixerPanel(
                                                            project = project,
                                                            pollMeters = engine::readMixerMeters,
                                                            previewGain = { id, gain -> engine.previewMixerGain(project, id, gain) },
                                                            previewPan = { id, pan -> if (id != null) engine.previewMixerPan(project, id, pan) },
                                                            previewSend = { id, bus, level, pan -> engine.previewMixSend(project, id, bus, level, pan) },
                                                            onBusParam = { busId, slot, pid, v -> engine.setBusDeviceParameter(project, busId, slot, pid, v) },
                                                            pollGainReduction = { busId, slot -> engine.readBusGainReductionDb(busId, slot) },
                                                            onDetectorListen = { busId, slot, on -> engine.setDetectorListen(project, busId, slot, on) },
                                                            onStripHit = { hit -> mixerStripHits[hit.id] = hit },
                                                            dropStripId = mixerDropStripId,
                                                            selectedStripId = mixerSelectedStripId,
                                                            onSelectStrip = { stripId ->
                                                                mixerSelectedStripId = stripId
                                                                selectedGroupBusId = stripId?.takeIf { id ->
                                                                    project.mixBuses.any { it.id == id && it.kind == MixBusKind.GROUP }
                                                                }
                                                                val idx = project.tracks.indexOfFirst { it.trackUid == stripId }
                                                                if (idx >= 0) selectedTrackIndex = idx
                                                                mixerSelectionTrackIdx = if (idx >= 0) idx else selectedTrackIndex
                                                            },
                                                            headerActions = { classicViewSwitch() },
                                                            onEdit = { next, label ->
                                                                if (engine.syncMixGraph(next)) {
                                                                    next.tracks.filter { it.devices != project.tracks.getOrNull(it.index)?.devices }.forEach { engine.syncTrackDevicesInPlace(next,it.index) }
                                                                    engine.syncAllTrackMixers(next)
                                                                    engine.setMasterVolume(next.masterVolume)
                                                                    commitProject(next, label = label)
                                                                    if (selectedGroupBusId != null && next.mixBuses.none { it.id == selectedGroupBusId && it.kind == MixBusKind.GROUP }) {
                                                                        selectedGroupBusId = null
                                                                    }
                                                                } else statusBanner = if (settings.language == AppLanguage.ZH_CN) "未能应用混音路由" else "Mixer routing was rejected"
                                                            },
                                                            modifier = Modifier.fillMaxSize()
                                                        )
                                                    } else {
                                                        renderArrangementPanel(Modifier.fillMaxSize())
                                                    }
                                                    }
                                                }
                                            } else {
                                                // Keep a flexible spacer above maximized bottom dock so its expandVertically
                                                // animation always rises smoothly from the bottom edge without jumping to the top!
                                                Spacer(modifier = Modifier.weight(1f))
                                            }

                                            // BOTTOM AREA: Full-Width Animated Bottom Dock (Device Chain / Piano Roll)
                                            AnimatedVisibility(
                                                visible = showBottom,
                                                enter = StudioMotion.bottomDockEnter(animSpeed),
                                                exit = StudioMotion.bottomDockExit(animSpeed)
                                            ) {
                                                val trk = selectedTrack ?: return@AnimatedVisibility
                                                renderBottomDockPanel(Modifier.height(dockHeightDp), trk, null)
                                            }
                                        }

                                        // RIGHT DOCKED SIDEBAR (Landscape): Irides Assistant side-by-side with tracks, resizable!
                                        AnimatedVisibility(
                                            visible = showAiCopilot && settings.aiConfig.enabled && !usePortraitAiDrawer,
                                            enter = StudioMotion.rightPanelEnter(animSpeed),
                                            exit = StudioMotion.rightPanelExit(animSpeed)
                                        ) {
                                            renderAiAssistantPanel(true, Modifier.width(clampedAssistW))
                                        }
                                        }
                                        }

                                        // PORTRAIT FLOATING DRAWER OVERLAY removed here — rendered at root Studio overlay layer (matching Portrait Library) so it sits flush below TransportBar, dims the entire Studio backdrop, and dismisses cleanly on outside tap!
                                    }

                                    // 2b. Floating Rounded Liquid-Glass Bottom Info Bar (Context Hint + Active Background Task + CPU/RAM)
                                    val infoBarActiveTask: Pair<String, Color>? = remember(
                                        convertingLabel,
                                        exportShareBusyLabel,
                                        pluginApplyBusyLabel,
                                        audioImportBusyMessage,
                                        vocalBusyMessage,
                                        mountingVoicebankLabel,
                                        settings.language,
                                        p
                                    ) {
                                        val isZhBar = settings.language == AppLanguage.ZH_CN
                                        when {
                                            exportShareBusyLabel != null -> exportShareBusyLabel!! to p.accentPrimary
                                            pluginApplyBusyLabel != null -> pluginApplyBusyLabel!! to p.accentSecondary
                                            convertingLabel != null -> convertingLabel!! to p.accentPrimary
                                            audioImportBusyMessage != null -> audioImportBusyMessage!! to p.accentSecondary
                                            vocalBusyMessage != null -> (if (isZhBar) "正在渲染歌声：$vocalBusyMessage" else "Rendering vocal: $vocalBusyMessage") to p.accentVocal
                                            mountingVoicebankLabel != null -> (if (isZhBar) "正在加载声库：$mountingVoicebankLabel…" else "Loading voicebank: $mountingVoicebankLabel…") to p.accentVocal
                                            else -> null
                                        }
                                    }
                                    AnimatedVisibility(
                                        visible = settings.layout.showInfoBar,
                                        enter = StudioMotion.bottomDockEnter(animSpeed),
                                        exit = StudioMotion.bottomDockExit(animSpeed)
                                    ) {
                                        CompositionLocalProvider(LocalStudioContentBackdrop provides contentBackdrop) {
                                        StudioInfoBar(
                                            hintText = infoBarHint,
                                            cpuLoadProvider = { engine.telemetry.value.cpuLoadPercent },
                                            activeTaskLabel = infoBarActiveTask?.first,
                                            activeTaskAccent = infoBarActiveTask?.second,
                                            modifier = Modifier.padding(horizontal = uiSpacing(StudioTokens.SpaceXs), vertical = uiSpacing(StudioTokens.SpaceXxs))
                                        )
                                        }
                                    }
                                    if (!settings.layout.showInfoBar) {
                                        Spacer(Modifier.height(uiSpacing(StudioTokens.SpaceXs)))
                                    }
                                }

                                // 2c. Centered Count-In Countdown HUD before Recording starts
                                if (countInRemaining > 0) {
                                    val hudShape = StudioRoundedShape(24.dp)
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .size(86.dp)
                                            .shadow(24.dp, hudShape)
                                            .clip(hudShape)
                                            .background(p.accentArm.copy(alpha = 0.92f))
                                            .glassBorder(hudShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "$countInRemaining",
                                            color = Color.White,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 38.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                // 2d. Portrait Slide-Over Resource Browser Drawer Overlay (compact phone AND portrait tablet)
                                if ((isCompactPhoneStudio || !isLandscape) && settings.layout.showResourceBrowser) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color.Black.copy(alpha = 0.36f))
                                            .clickable(
                                                indication = null,
                                                interactionSource = remember { MutableInteractionSource() }
                                            ) {
                                                updateSettings(settings.copy(layout = settings.layout.copy(showResourceBrowser = false)))
                                            }
                                    )
                                    val drawerW = minOf(300.dp, (studioMaxWidth * 0.84f).coerceAtLeast(220.dp))
                                    val libDrawerShape = StudioRoundedShape(StudioTokens.RadiusLg)
                                    LiquidGlassBox(
                                        modifier = Modifier
                                            .align(Alignment.CenterStart)
                                            .width(drawerW)
                                            .fillMaxHeight()
                                            .padding(start = 8.dp, top = 54.dp, bottom = 10.dp)
                                            .shadow(16.dp, libDrawerShape, ambientColor = Color.Black.copy(alpha = 0.28f)),
                                        shape = libDrawerShape,
                                        cornerRadiusDp = StudioTokens.RadiusLg,
                                        backdrop = contentBackdrop,
                                        tintColor = p.bgElevated.copy(
                                            alpha = (0.82f + (1f - p.glassSheenStrength) * 0.16f).coerceIn(0.82f, 0.98f)
                                        ),
                                        blurRadiusDp = 24.dp,
                                        refractionDp = 7.dp,
                                        dispersionDp = 1.0.dp,
                                        strokeWidth = StudioTokens.BorderSubtle,
                                        borderColor = p.glassBorder
                                    ) {
                                        ResourceBrowserPanel(
                                            currentProjectName = project.name,
                                            savedProjects = savedProjects,
                                            projectFolders = projectFolders,
                                            audioFolders = settings.audioFolders,
                                            audioFolderAssignments = settings.audioFolderAssignments,
                                            resourceFavorites = settings.resourceFavorites,
                                            resourceCustomColors = settings.resourceCustomColors,
                                            discoveredAapPlugins = discoveredAap,
                                            discoveredClapPlugins = discoveredClap,
                                            discoveredLanPlugins = discoveredLanPlugins,
                                            connectedLanServer = connectedLanServer,
                                            vocalVoicebanks = vocalVoicebanks,
                                            importedAudioFiles = importedAudioFiles,
                                            importedSoundFonts = importedSoundFonts,
                                            pluginNotes = settings.pluginNotes,
                                            onImportSoundFont = { soundFontImportLauncher.launch(arrayOf("*/*")) },
                                            onDeleteSoundFont = { f -> SoundFontStore.delete(f.path); importedSoundFonts = SoundFontStore.scan(context) },
                                                soundFontPool = soundFontPoolSnapshot,
                                            onApplyImportedSoundFont = { f, bank, program -> applyImportedSoundFont(f, bank, program) },
                                            onSavePluginNote = { noteKey, noteText ->
                                                val nextNotes = settings.pluginNotes.toMutableMap()
                                                if (noteText.isBlank()) nextNotes.remove(noteKey) else nextNotes[noteKey] = noteText.trim()
                                                updateSettings(settings.copy(pluginNotes = nextNotes))
                                            },
                                            doubleTapAction = settings.pluginDoubleTapAction,
                                            previewPlayingProjectFileName = previewPlayingFile,
                                            previewLoadingProjectFileName = previewLoadingFile,
                                            previewProjectProgress = previewProgress,
                                            previewProjectPositionMs = previewPositionMs,
                                            previewProjectDurationMs = previewDurationMs,
                                            onSeekProjectPreview = { frac -> previewPlayer.seekTo(frac) },
                                            previewPlayingAudioPath = previewPlayingSamplePath,
                                            previewPlayingInstrumentId = previewPlayingInstrumentId,
                                            previewLoadingInstrumentId = previewLoadingInstrumentId,
                                            previewSampleProgress = samplePreviewProgress,
                                            previewSamplePositionMs = samplePreviewPositionMs,
                                            previewSampleDurationMs = samplePreviewDurationMs,
                                            onSeekSamplePreview = { frac -> samplePreviewPlayer.seekTo(frac) },
                                            onTogglePreviewProject = { meta -> togglePreviewProject(meta) },
                                            onOpenProject = { meta ->
                                                requestOpenProjectFromLibrary(meta, closeResourceBrowser = true)
                                            },
                                            onNewProject = {
                                                updateSettings(settings.copy(layout = settings.layout.copy(showResourceBrowser = false)))
                                                createNewBlankProjectInStudio()
                                            },
                                            onImportProjectFile = {
                                                updateSettings(settings.copy(layout = settings.layout.copy(showResourceBrowser = false)))
                                                importProjectLauncher.launch(arrayOf("*/*"))
                                            },
                                            onRenameProject = { meta, newName ->
                                                if (previewPlayingFile == meta.fileName || previewLoadingFile == meta.fileName) cancelHomePreview()
                                                storage.renameProject(meta.fileName, newName)
                                                savedProjects = storage.listProjects()
                                            },
                                            onDuplicateProject = { meta ->
                                                storage.duplicateProject(meta.fileName)
                                                savedProjects = storage.listProjects()
                                            },
                                            onExportProject = { meta ->
                                                updateSettings(settings.copy(layout = settings.layout.copy(showResourceBrowser = false)))
                                                homeExportMeta = meta
                                            },
                                            onDeleteProjects = { fileNames ->
                                                if (fileNames.isNotEmpty()) {
                                                    pendingDeleteProjectFiles = fileNames.toSet()
                                                }
                                            },
                                            onCreateProjectFolder = { name, parentId ->
                                                storage.createFolder(name, TrackColorResolver.resolveNewTrackColor(settings), parentId)
                                                projectFolders = storage.listFolders()
                                            },
                                            onRenameProjectFolder = { fid, newName ->
                                                storage.renameFolder(fid, newName)
                                                projectFolders = storage.listFolders()
                                            },
                                            onUpdateProjectFolderColor = { fid, col ->
                                                storage.updateFolderColor(fid, col)
                                                projectFolders = storage.listFolders()
                                            },
                                            onDeleteProjectFolder = { fid ->
                                                storage.deleteFolder(fid)
                                                projectFolders = storage.listFolders()
                                                savedProjects = storage.listProjects()
                                            },
                                            onMoveProjectsToFolder = { fns, fid ->
                                                storage.moveProjectsToFolder(fns, fid)
                                                savedProjects = storage.listProjects()
                                            },
                                            onCreateAudioFolder = { name, parentId -> createAudioFolder(name, parentId) },
                                            onRenameAudioFolder = { fid, newName -> renameAudioFolder(fid, newName) },
                                            onUpdateAudioFolderColor = { fid, col -> updateAudioFolderColor(fid, col) },
                                            onDeleteAudioFolder = { fid -> deleteAudioFolder(fid) },
                                            onMoveAudioToFolder = { fns, fid -> moveAudioToFolder(fns, fid) },
                                            onToggleFavorite = { id -> toggleResourceFavorite(id) },
                                            onSetFavoritesBatch = { ids, fav -> setResourceFavoritesBatch(ids, fav) },
                                            onSetResourceColor = { id, col -> setResourceCustomColor(id, col) },
                                            onTogglePreviewAudio = { f -> togglePreviewAudioFile(f) },
                                            onTogglePreviewInstrument = { inst -> togglePreviewInstrument(inst) },
                                            onRenameAudioFile = { f, newName -> renameImportedAudioFile(f, newName) },
                                            onDeleteAudioFiles = { list -> deleteImportedAudioFiles(list) },
                                            onRescanAap = {
                                                engine.scanAapPlugins()
                                                engine.scanClapPlugins()
                                                engine.scanVocalVoicebanks()
                                            },
                                            onImportClapClick = { importClapLauncher.launch(arrayOf("*/*")) },
                                            onImportVoicebankClick = { importVoicebankLauncher.launch(arrayOf("*/*")) },
                                            onOpenDiffSingerHub = {
                                                updateSettings(settings.copy(layout = settings.layout.copy(showResourceBrowser = false)))
                                                showDiffSingerHub = true
                                            },
                                            onOpenLanBridgeSettings = {
                                                updateSettings(settings.copy(layout = settings.layout.copy(showResourceBrowser = false)))
                                                settingsInitialCategory = SettingsCategory.PLUGINS
                                                showSettingsDialog = true
                                            },
                                            onImportAudioClick = {
                                                pendingAudioImportTrackIdx = null
                                                importAudioLauncher.launch(arrayOf("audio/*"))
                                            },
                                            onQuickApplyItem = { item ->
                                                applyResourceToTrack(item, safeTrackIdx)
                                                updateSettings(settings.copy(layout = settings.layout.copy(showResourceBrowser = false)))
                                            },
                                            onCreateTrackWithItem = { item ->
                                                createTrackWithResource(item)
                                                updateSettings(settings.copy(layout = settings.layout.copy(showResourceBrowser = false)))
                                            },
                                            onDragStart = { item, rootPos ->
                                                draggingResource = item
                                                resourceDragRootPos = rootPos
                                            },
                                            onDragMove = { delta ->
                                                resourceDragRootPos += delta
                                                val item = draggingResource
                                                val isAudioItem = !(item?.audioFilePath.isNullOrBlank())
                                                val overRack = !isAudioItem && (deviceRackBounds?.contains(resourceDragRootPos) == true)
                                                isDroppingOnDeviceRack = overRack
                                                val hitIdx = if (overRack) null else hitTrackAtRootPos(resourceDragRootPos)
                                                resourceDropTrackIdx = if (!overRack && !(isAudioItem && hitIdx != null && resourceDragRootPos.x <= trackHeaderRightX)) hitIdx else null
                                                resourceHeaderInsertTrackIdx = if (!overRack && isAudioItem && hitIdx != null && resourceDragRootPos.x <= trackHeaderRightX) hitIdx else null
                                                isDroppingOnEmptyArrangement = !overRack && hitIdx == null && canDropCreateNewTrack(item) && (arrangementBounds?.contains(resourceDragRootPos) == true)
                                            },
                                            onDragEnd = {
                                                val item = draggingResource
                                                val overRack = isDroppingOnDeviceRack
                                                val dstTrack = if (overRack) safeTrackIdx else resourceDropTrackIdx
                                                val headerInsert = resourceHeaderInsertTrackIdx
                                                val dropEmpty = isDroppingOnEmptyArrangement
                                                draggingResource = null
                                                resourceDropTrackIdx = null
                                                resourceHeaderInsertTrackIdx = null
                                                isDroppingOnDeviceRack = false
                                                isDroppingOnEmptyArrangement = false
                                                if (item != null) {
                                                    when {
                                                        headerInsert != null && !item.audioFilePath.isNullOrBlank() -> insertNewAudioTrackWithSample(item, headerInsert)
                                                        dstTrack != null -> applyResourceToTrack(item, dstTrack)
                                                        dropEmpty && canDropCreateNewTrack(item) -> createTrackWithResource(item)
                                                    }
                                                }
                                            },
                                            onDragCancel = {
                                                draggingResource = null
                                                resourceDropTrackIdx = null
                                                resourceHeaderInsertTrackIdx = null
                                                isDroppingOnDeviceRack = false
                                                isDroppingOnEmptyArrangement = false
                                            },
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }

                                // 2d-bis. Portrait Slide-Over Irides Assistant Drawer (same implementation
                                // as the Library drawer above; portrait never docks the assistant).
                                if ((isCompactPhoneStudio || !isLandscape) && showAiCopilot && settings.aiConfig.enabled) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color.Black.copy(alpha = 0.36f))
                                            .clickable(
                                                indication = null,
                                                interactionSource = remember { MutableInteractionSource() }
                                            ) {
                                                updateSettings(settings.copy(layout = settings.layout.copy(showAiAssistant = false)))
                                            }
                                    )
                                    val aiDrawerW = minOf(360.dp, (studioMaxWidth * 0.88f).coerceAtLeast(240.dp))
                                    val aiDrawerShape = StudioRoundedShape(StudioTokens.RadiusLg)
                                    LiquidGlassBox(
                                        modifier = Modifier
                                            .align(Alignment.CenterEnd)
                                            .width(aiDrawerW)
                                            .fillMaxHeight()
                                            .padding(end = 8.dp, top = 54.dp, bottom = 10.dp)
                                            .shadow(16.dp, aiDrawerShape, ambientColor = Color.Black.copy(alpha = 0.28f)),
                                        shape = aiDrawerShape,
                                        cornerRadiusDp = StudioTokens.RadiusLg,
                                        backdrop = contentBackdrop,
                                        tintColor = p.bgElevated.copy(
                                            alpha = (0.82f + (1f - p.glassSheenStrength) * 0.16f).coerceIn(0.82f, 0.98f)
                                        ),
                                        blurRadiusDp = 24.dp,
                                        refractionDp = 7.dp,
                                        dispersionDp = 1.0.dp,
                                        strokeWidth = StudioTokens.BorderSubtle,
                                        borderColor = p.glassBorder
                                    ) {
                                        renderAiAssistantPanel(false, Modifier.fillMaxSize())
                                    }
                                }

                                // 2e. Audio-to-MIDI / MIDI-to-Audio Conversion Progress Pill (fallback only when Bottom InfoBar is hidden)
                                if (!settings.layout.showInfoBar) {
                                    convertingLabel?.let { lbl ->
                                        val convShape = StudioRoundedShape(16.dp)
                                        Row(
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .padding(bottom = 14.dp)
                                                .shadow(18.dp, convShape)
                                                .clip(convShape)
                                                .background(p.bgElevated.copy(alpha = 0.96f))
                                                .glassBorder(convShape)
                                                .padding(horizontal = 16.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                color = p.accentPrimary,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Text(
                                                text = lbl,
                                                color = p.textPrimary,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }

                                // 3. Fixed Bottom-Docked Slide-Up / Slide-Down Piano Sheet (Follows Selected Clip / Track & Clip Scale!)
                                val pianoTargetTrack = selectedTrack?.takeIf { it.acceptsNoteClips }
                                    ?: project.tracks.firstOrNull { it.acceptsNoteClips }
                                    ?: selectedTrack
                                val pianoActiveClip = selectedClip?.takeUnless { it.isAudioClip }
                                val pianoScaleEnabled = pianoActiveClip?.scaleEnabled ?: project.scaleEnabled
                                val pianoScaleRoot = pianoActiveClip?.scaleRoot ?: project.scaleRoot
                                val pianoScaleType = pianoActiveClip?.scaleType ?: project.scaleType
                                val pianoAccentColor = pianoActiveClip?.colorHex ?: pianoTargetTrack?.colorHex ?: 0xFF8CA6DB
                                var pianoActiveSongPitches by remember { mutableStateOf<Set<Int>>(emptySet()) }
                                LaunchedEffect(settings.layout.showKeyboardDock, isPlaying, project.tracks) {
                                    if (!settings.layout.showKeyboardDock || !isPlaying) {
                                        if (pianoActiveSongPitches.isNotEmpty()) pianoActiveSongPitches = emptySet()
                                        return@LaunchedEffect
                                    }
                                    while (true) {
                                        val beatNow = engine.telemetry.value.beatPosition
                                        val set = mutableSetOf<Int>()
                                        for (t in project.tracks) {
                                            if (t.muted || !t.acceptsNoteClips) continue
                                            for (c in t.clips) {
                                                if (!c.muted && !c.isAudioClip) {
                                                    set.addAll(ChordHarmonyEngine.activePitchesInClipAtBeat(c, beatNow))
                                                }
                                            }
                                        }
                                        if (set != pianoActiveSongPitches) {
                                            pianoActiveSongPitches = set
                                        }
                                        delay(75L)
                                    }
                                }
                                val pianoMaxHeightDp = (studioMaxHeight.value * (if (isCompactPhoneStudio) 0.56f else 0.78f)).coerceIn(180f, 760f)
                                LaunchedEffect(settings.layout.showKeyboardDock) {
                                    if (!settings.layout.showKeyboardDock) pianoSheetBounds = null
                                }
                                AnimatedVisibility(
                                    visible = settings.layout.showKeyboardDock && pianoTargetTrack != null,
                                    enter = StudioMotion.bottomSheetEnter(animSpeed),
                                    exit = StudioMotion.bottomSheetExit(animSpeed),
                                    modifier = Modifier.align(Alignment.BottomCenter)
                                ) {
                                    if (pianoTargetTrack != null) {
                                        val pianoInstrumentDevice = pianoTargetTrack.devices.firstOrNull { it.isInstrument }
                                        LaunchedEffect(
                                            pianoTargetTrack.index,
                                            pianoInstrumentDevice?.slotIndex,
                                            pianoInstrumentDevice?.pluginId
                                        ) {
                                            if (pianoInstrumentDevice?.backend == DeviceBackend.REMOTE_AAP_PLUGIN) {
                                                loadAapPresetsForSlot(
                                                    pianoTargetTrack.index,
                                                    pianoInstrumentDevice.slotIndex,
                                                    pianoInstrumentDevice.pluginId
                                                )
                                            }
                                        }
                                        val pianoAapPresets = if (pianoInstrumentDevice?.backend == DeviceBackend.REMOTE_AAP_PLUGIN) {
                                            aapPresetsCache[
                                                aapPresetCacheKey(
                                                    pianoTargetTrack.index,
                                                    pianoInstrumentDevice.slotIndex,
                                                    pianoInstrumentDevice.pluginId
                                                )
                                            ].orEmpty()
                                        } else {
                                            emptyList()
                                        }
                                        BottomPianoSheet(
                                            activeTrackName = pianoActiveClip?.name ?: pianoTargetTrack.name,
                                            activeTrackColor = pianoAccentColor,
                                            activeInstrumentDevice = pianoInstrumentDevice,
                                            language = settings.language,
                                            previewPlayingPresetKey = previewPlayingInstrumentId,
                                            previewLoadingPresetKey = previewLoadingInstrumentId,
                                            onSelectSynthPreset = { spec -> applySynthPresetOnTrack(pianoTargetTrack.index, spec) },
                                            onSelectSoundFontPreset = { spec -> applySoundFontPresetOnTrack(pianoTargetTrack.index, spec) },
                                            onSelectImportedSoundFontPreset = { bank, program -> applySoundFontParamsOnTrack(pianoTargetTrack.index, bank, program) },
                                            onPreviewImportedSoundFontPreset = { path, bank, program -> previewImportedSoundFontPreset(path, bank, program) },
                                            importedSoundFonts = importedSoundFonts,
                                            onPreviewSynthPreset = { spec -> togglePreviewSynthPreset(spec) },
                                            onPreviewSoundFontPreset = { spec -> togglePreviewSoundFontPreset(spec) },
                                            aapPresets = pianoAapPresets,
                                            auditioningAapPresetIndex = pianoInstrumentDevice?.let { dev ->
                                                val prefix = "aap_${pianoTargetTrack.index}_${dev.slotIndex}_"
                                                auditioningAapPresetKey?.takeIf { it.startsWith(prefix) }
                                                    ?.removePrefix(prefix)?.toIntOrNull()
                                            },
                                            onPreviewAapPreset = { presetIdx ->
                                                val slotIdx = pianoInstrumentDevice?.slotIndex ?: 0
                                                previewAapPresetOnSlot(pianoTargetTrack.index, slotIdx, presetIdx)
                                            },
                                            onStopAapPresetPreview = { stopAapPresetAudition() },
                                            onSelectAapPreset = { presetIdx ->
                                                val slotIdx = pianoInstrumentDevice?.slotIndex ?: 0
                                                selectAapPresetOnSlot(pianoTargetTrack.index, slotIdx, presetIdx)
                                            },
                                            onOpenAapGui = {
                                                val slotIdx = pianoInstrumentDevice?.slotIndex ?: 0
                                                openAapGuiForSlot(pianoTargetTrack.index, slotIdx)
                                            },
                                            onPresetDialogOpenChange = { open -> pianoPresetDialogOpen = open },
                                            isRecording = isRecording,
                                            showKeyLabels = settings.showKeyLabelsOnPiano,
                                            sustainMode = settings.pianoSustainMode,
                                            aftertouchEnabled = settings.pianoAftertouchEnabled,
                                            aftertouchYTarget = settings.pianoAftertouchYTarget,
                                            aftertouchXTarget = settings.pianoAftertouchXTarget,
                                            vibratoRangeSemitones = settings.pianoVibratoRangeSemitones,
                                            aftertouchSensitivity = settings.pianoAftertouchSensitivity,
                                            pianoHeightDp = settings.layout.pianoHeightDp,
                                            whiteKeyCount = settings.layout.pianoWhiteKeyCount,
                                            dualRow = settings.layout.pianoDualRow,
                                            clipScaleEnabled = pianoScaleEnabled,
                                            clipScaleRoot = pianoScaleRoot,
                                            clipScaleType = pianoScaleType,
                                            scaleAutoSnapExternal = globalScaleSnapEnabled,
                                            onScaleAutoSnapChange = { enabled -> globalScaleSnapEnabled = enabled },
                                            externalPressedNotes = externalPressedNotes,
                                            activeSongPitches = pianoActiveSongPitches,
                                            maxSheetHeightDp = pianoMaxHeightDp,
                                            onBoundsInRoot = { rect -> pianoSheetBounds = rect },
                                            onResizeHeightDp = { newH ->
                                                updateSettings(settings.copy(layout = settings.layout.copy(pianoHeightDp = newH)))
                                            },
                                            onChangeWhiteKeyCount = { count ->
                                                updateSettings(settings.copy(layout = settings.layout.copy(pianoWhiteKeyCount = count)))
                                            },
                                            onToggleDualRow = {
                                                updateSettings(settings.copy(layout = settings.layout.copy(pianoDualRow = !settings.layout.pianoDualRow)))
                                            },
                                            onNoteOn = { pitch, vel ->
                                                engine.noteOn(pianoTargetTrack.index, pitch, vel)
                                                if (recorder.isRecording) {
                                                    val liveBeat = engine.getLiveBeatPosition()
                                                    recorder.onNoteOn(pitch, vel, liveBeat)
                                                    rebuildLiveRecordingPreviews(liveBeat)
                                                }
                                            },
                                            onNoteOff = { pitch ->
                                                engine.noteOff(pianoTargetTrack.index, pitch)
                                                if (recorder.isRecording) {
                                                    val liveBeat = engine.getLiveBeatPosition()
                                                    recorder.onNoteOff(pitch, liveBeat)
                                                    rebuildLiveRecordingPreviews(liveBeat)
                                                }
                                            },
                                            onPolyAftertouch = { pitch, pressure01 ->
                                                engine.sendPolyAftertouch(pianoTargetTrack.index, pitch, pressure01)
                                            },
                                            onChannelPressure = { pressure01 ->
                                                engine.sendChannelPressure(pianoTargetTrack.index, pressure01)
                                            },
                                            onExpressionCc = { ccNum, normVal ->
                                                engine.sendCc(pianoTargetTrack.index, ccNum, normVal)
                                            },
                                            onExpressionPitchBend = { bipolar ->
                                                engine.sendPitchBend(pianoTargetTrack.index, bipolar)
                                            },
                                            onClose = {
                                                updateSettings(settings.copy(layout = settings.layout.copy(showKeyboardDock = false)))
                                            }
                                        )
                                    }
                                }

                                // 4. Floating Drag Badge when dragging an Instrument/FX/AAP/Sample onto a Track
                                draggingResource?.let { res ->
                                    val badgeShape = StudioRoundedShape(14.dp)
                                    val accent = Color(res.accentHex)
                                    Row(
                                        modifier = Modifier
                                            .offset {
                                                IntOffset(
                                                    (resourceDragRootPos.x - 50f).roundToInt(),
                                                    (resourceDragRootPos.y - 26f).roundToInt()
                                                )
                                            }
                                            .shadow(18.dp, badgeShape)
                                            .clip(badgeShape)
                                            .background(p.bgElevated.copy(alpha = 0.96f))
                                            .glassBorder(badgeShape)
                                            .padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        Icon(Icons.Default.LibraryMusic, null, tint = accent, modifier = Modifier.size(14.dp))
                                        Text(res.name, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }

                                // 4b. Animated Top-Left Floating History Timeline Popover
                                val historyEntries = remember(historyRev) { history.entries() }
                                val historyCursor = remember(historyRev) { history.currentIndex }
                                HistoryPopover(
                                    visible = showHistoryPopover,
                                    entries = historyEntries,
                                    currentIndex = historyCursor,
                                    maxSteps = settings.maxUndoSteps,
                                    onJumpToIndex = { idx -> jumpHistoryTo(idx) },
                                    onUndo = { performUndo() },
                                    onRedo = { performRedo() },
                                    onDismiss = { showHistoryPopover = false },
                                    language = settings.language,
                                    snapshots = projectSnapshots,
                                    maxSnapshots = settings.maxProjectSnapshots,
                                    currentTrackCount = project.tracks.size,
                                    currentClipCount = project.tracks.sumOf { it.clips.size },
                                    currentNoteCount = project.tracks.sumOf { t -> t.clips.sumOf { it.notes.size } },
                                    onCreateSnapshot = { label -> createProjectSnapshot(label) },
                                    onRestoreSnapshot = { snapshotId -> restoreProjectSnapshot(snapshotId) },
                                    onDeleteSnapshot = { snapshotId -> deleteProjectSnapshot(snapshotId) }
                                )

                                // 5. Animated Top-Right Floating File / Export / Share / Project Structure / Creative Log Popover
                                FileExportPopover(
                                    visible = showFilePopover,
                                    project = projectWithLiveWorkTime,
                                    settings = settings,
                                    structure = projectStructure,
                                    onSaveLocalProject = { chosenName ->
                                        scope.launch {
                                            isSavingProject = true
                                            try {
                                                val meta = saveCurrentProjectAsync(chosenName, silentAutoSave = false)
                                                statusBanner = strings.fileSavedToast(meta.projectName)
                                            } finally {
                                                isSavingProject = false
                                            }
                                        }
                                    },
                                    onExportSaveFormat = { fmt, range, cfg ->
                                        val exportProj = if (range != null) {
                                            ClipArrangementOps.sliceProjectRange(latestProjectWithLog, range.startBeat, range.endBeat)
                                        } else {
                                            latestProjectWithLog
                                        }
                                        val rangeSuffix = if (range != null) "_B${range.startBar}-${range.endBar}" else ""
                                        launchSafExport(exportProj, fmt, "${latestProjectWithLog.name}$rangeSuffix", cfg)
                                    },
                                    onExportShareFormat = { fmt, range, cfg ->
                                        val exportProj = if (range != null) {
                                            ClipArrangementOps.sliceProjectRange(latestProjectWithLog, range.startBeat, range.endBeat)
                                        } else {
                                            latestProjectWithLog
                                        }
                                        val rangeSuffix = if (range != null) "_B${range.startBar}-${range.endBar}" else ""
                                        shareProjectOrTrack(exportProj, fmt, "${latestProjectWithLog.name}$rangeSuffix", cfg)
                                    },
                                    onSyncLoopRangeToTimeline = { startBeat, endBeat ->
                                        val next = project.copy(loopStartBeat = startBeat, loopEndBeat = endBeat)
                                        commitProject(next, fullEngineReload = false, label = "Loop")
                                        engine.setLoop(next.loopEnabled, startBeat, endBeat)
                                    },
                                    onCollectAllMedia = {
                                        scope.launch {
                                            isSavingProject = true
                                            try {
                                                val (collectedProj, count) = withContext(Dispatchers.IO) {
                                                    storage.collectProjectMedia(latestProject)
                                                }
                                                commitProject(collectedProj, fullEngineReload = false, label = "Collect All")
                                                saveCurrentProjectAsync(silentAutoSave = false)
                                                structureRefreshSeq++
                                                statusBanner = strings.fileCollectAllDone(count)
                                            } finally {
                                                isSavingProject = false
                                            }
                                        }
                                    },
                                    onDeleteProjectSample = { relPath ->
                                        val clipCount = storage.countClipsUsingProjectSample(latestProject, relPath)
                                        if (clipCount > 0) {
                                            val displayName = relPath.substringAfterLast('/').substringAfterLast('\\')
                                            pendingPrivateSampleDelete = PendingPrivateSampleDeleteAudit(
                                                relPath = relPath,
                                                displayName = displayName,
                                                clipCount = clipCount,
                                                noPublicMatchFound = false
                                            )
                                        } else {
                                            scope.launch {
                                                val deleted = withContext(Dispatchers.IO) {
                                                    storage.deleteProjectSample(latestProject.name, relPath)
                                                }
                                                if (deleted) {
                                                    structureRefreshSeq++
                                                    mediaCheckVersion++
                                                }
                                            }
                                        }
                                    },
                                    onDismiss = { showFilePopover = false }
                                )

                                // 6. Animated Single-Track or Multi-Track Mix Export Overlay
                                TrackExportOverlay(
                                    project = projectWithLiveWorkTime,
                                    tracks = exportingTracks,
                                    settings = settings,
                                    onExportSave = { trks, fmt, range, cfg ->
                                        val isolated = isolateTracksForExport(latestProjectWithLog, trks)
                                        val mixProj = if (range != null) {
                                            ClipArrangementOps.sliceProjectRange(isolated, range.startBeat, range.endBeat)
                                        } else isolated
                                        val suffix = if (trks.size == 1) trks.first().name else "${trks.size}TracksMix"
                                        val rangeSuffix = if (range != null) "_B${range.startBar}-${range.endBar}" else ""
                                        launchSafExport(mixProj, fmt, "${latestProjectWithLog.name}_${suffix}$rangeSuffix", cfg)
                                    },
                                    onExportShare = { trks, fmt, range, cfg ->
                                        val isolated = isolateTracksForExport(latestProjectWithLog, trks)
                                        val mixProj = if (range != null) {
                                            ClipArrangementOps.sliceProjectRange(isolated, range.startBeat, range.endBeat)
                                        } else isolated
                                        val suffix = if (trks.size == 1) trks.first().name else "${trks.size}TracksMix"
                                        val rangeSuffix = if (range != null) "_B${range.startBar}-${range.endBar}" else ""
                                        shareProjectOrTrack(mixProj, fmt, "${latestProjectWithLog.name}_${suffix}$rangeSuffix", cfg)
                                    },
                                    onSyncLoopRangeToTimeline = { startBeat, endBeat ->
                                        val next = project.copy(loopStartBeat = startBeat, loopEndBeat = endBeat)
                                        commitProject(next, fullEngineReload = false, label = "Loop")
                                        engine.setLoop(next.loopEnabled, startBeat, endBeat)
                                    },
                                    onDismiss = { exportingTracks = emptyList() }
                                )
                            }
                        }
                    }
                }

                // Audio Import/Decode, Export/Share, Plugin Apply, OR Voicebank Loading/Rendering Progress Pill
                val activeExportBusy = exportShareBusyLabel
                val activePluginBusy = pluginApplyBusyLabel
                val activeAudioImporting = audioImportBusyMessage
                val activeVocalLoading = vocalBusyMessage ?: mountingVoicebankLabel
                val showFloatingBusyPill = (activeExportBusy != null || activePluginBusy != null || activeAudioImporting != null || activeVocalLoading != null) &&
                    (currentScreen != AppScreen.STUDIO || !settings.layout.showInfoBar)
                if (showFloatingBusyPill) {
                    val loadingShape = StudioRoundedShape(16.dp)
                    val pillAccent = when {
                        activeExportBusy != null -> p.accentPrimary
                        activePluginBusy != null || activeAudioImporting != null -> p.accentSecondary
                        else -> p.accentVocal
                    }
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 14.dp)
                            .widthIn(min = 180.dp, max = 340.dp)
                            .shadow(14.dp, loadingShape)
                            .clip(loadingShape)
                            .background(p.bgElevated.copy(alpha = 0.96f))
                            .glassBorder(loadingShape)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(13.dp),
                                strokeWidth = 1.8.dp,
                                color = pillAccent
                            )
                            val isZh = settings.language == AppLanguage.ZH_CN
                            val label = when {
                                activeExportBusy != null -> activeExportBusy
                                activePluginBusy != null -> activePluginBusy
                                activeAudioImporting != null -> activeAudioImporting
                                vocalBusyMessage != null -> if (isZh) "正在渲染歌声：$activeVocalLoading" else "Rendering vocal: $activeVocalLoading"
                                else -> if (isZh) "正在加载声库：$activeVocalLoading…" else "Loading voicebank: $activeVocalLoading…"
                            }
                            Text(label, color = pillAccent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        LinearProgressIndicator(
                            color = pillAccent,
                            trackColor = pillAccent.copy(alpha = 0.18f),
                            modifier = Modifier.fillMaxWidth().height(2.5.dp).clip(CircleShape)
                        )
                    }
                } else if (vocalMissingVocoder != null) {
                    val alertShape = StudioRoundedShape(16.dp)
                    val isZh = settings.language == AppLanguage.ZH_CN
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 56.dp)
                            .shadow(14.dp, alertShape)
                            .clip(alertShape)
                            .background(p.bgElevated.copy(alpha = 0.97f))
                            .glassBorder(alertShape)
                            .clickable { showDiffSingerHub = true }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (isZh) "DiffSinger 缺少神经声码器 · 点击一键下载" else "DiffSinger needs neural vocoder · Tap to download",
                            color = p.accentAmber,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else {
                    // Minimal Floating Status Toast
                    statusBanner?.let { msg ->
                        val toastShape = StudioRoundedShape(16.dp)
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 56.dp)
                                .shadow(14.dp, toastShape)
                                .clip(toastShape)
                                .background(p.bgElevated.copy(alpha = 0.96f))
                                .glassBorder(toastShape)
                                .padding(horizontal = 16.dp, vertical = 7.dp)
                        ) {
                            Text(msg, color = p.accentPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // ================= ROOT MODALS & ANIMATED SETTINGS OVERLAY =================

                // Home-Screen Direct Project Export Dialog (WAV / MP3 / M4A / FLAC / MIDI / IRSP)
                var homeExportStructureSeq by remember { mutableIntStateOf(0) }
                HomeProjectExportDialog(
                    projectMeta = homeExportMeta,
                    settings = settings,
                    structureProvider = { _ ->
                        @Suppress("UNUSED_EXPRESSION")
                        homeExportStructureSeq
                        val meta = homeExportMeta
                        if (meta != null) {
                            storage.loadProject(meta.fileName)?.let { loadedProj ->
                                val snapKey = "${loadedProj.createdAtMs}_${loadedProj.name}"
                                storage.inspectProjectStructure(loadedProj, snapKey)
                            }
                        } else null
                    },
                    onCollectAllMedia = { meta ->
                        scope.launch {
                            val loaded = withContext(Dispatchers.IO) { storage.loadProjectBundle(meta.fileName) } ?: return@launch
                            val res = withContext(Dispatchers.IO) {
                                storage.collectProjectMedia(loaded.project)
                            }
                            if (res.second > 0) {
                                withContext(Dispatchers.IO) {
                                    storage.saveProjectBundle(
                                        loaded.copy(project = res.first),
                                        customStorageTreeUri = settings.customStorageTreeUri
                                    )
                                }
                            }
                            homeExportStructureSeq++
                            statusBanner = strings.fileCollectAllDone(res.second)
                        }
                    },
                    onDeleteProjectSample = { meta, relPath ->
                        scope.launch {
                            val deleted = withContext(Dispatchers.IO) {
                                storage.deleteProjectSample(meta.projectName, relPath)
                            }
                            if (deleted) {
                                homeExportStructureSeq++
                            }
                        }
                    },
                    onExportSave = { meta, fmt, cfg ->
                        val loaded = storage.loadProject(meta.fileName)
                        if (loaded != null) {
                            launchSafExport(loaded, fmt, meta.projectName, cfg)
                        }
                    },
                    onExportShare = { meta, fmt, cfg ->
                        val loaded = storage.loadProject(meta.fileName)
                        if (loaded != null) {
                            shareProjectOrTrack(loaded, fmt, meta.projectName, cfg)
                        }
                    },
                    onDismiss = { homeExportMeta = null }
                )

                // T2: Crash Auto-Recovery Dialog on startup
                pendingRecoveryInfo?.let { recInfo ->
                    AlertDialog(
                        onDismissRequest = { pendingRecoveryInfo = null },
                        containerColor = p.bgElevated,
                        shape = StudioRoundedShape(22.dp),
                        title = { Text(strings.recoveryDialogTitle, color = p.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
                        text = { Text(strings.recoveryDialogBody(recInfo.projectName), color = p.textSecondary, fontSize = 13.sp) },
                        dismissButton = {
                            TextButton(
                                onClick = {
                                    pendingRecoveryInfo = null
                                    scope.launch(Dispatchers.IO) { storage.clearRecovery() }
                                }
                            ) { Text(strings.recoveryDiscardAction, color = p.textSecondary) }
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    val recName = recInfo.projectName
                                    val isZhRec = settings.language == AppLanguage.ZH_CN
                                    pendingRecoveryInfo = null
                                    recoveryLoadingState = Triple(
                                        recName,
                                        0.06f,
                                        if (isZhRec) "正在读取恢复快照…" else "Reading recovery snapshot…"
                                    )
                                    scope.launch {
                                        try {
                                            val recovered = withContext(Dispatchers.IO) {
                                                val b = storage.loadRecoveryBundle()
                                                storage.clearRecovery()
                                                b
                                            }
                                            if (recovered != null) {
                                                val audioPaths = recovered.project.tracks
                                                    .flatMap { it.clips }
                                                    .mapNotNull { clip ->
                                                        val ap = clip.audioFilePath?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                                                        val f = if (File(ap).isAbsolute) File(ap) else storage.resolveProjectSampleFile(recovered.project.name, ap)
                                                        f?.takeIf { it.isFile }?.absolutePath
                                                    }
                                                    .distinct()
                                                if (audioPaths.isNotEmpty()) {
                                                    recoveryLoadingState = Triple(
                                                        recovered.project.name,
                                                        0.20f,
                                                        if (isZhRec) "正在后台解码 ${audioPaths.size} 个音频文件…" else "Decoding ${audioPaths.size} audio file(s)…"
                                                    )
                                                    val totalFiles = audioPaths.size
                                                    audioPaths.forEachIndexed { fIdx, ap ->
                                                        val fName = File(ap).name
                                                        withContext(Dispatchers.IO) {
                                                            engine.getOrDecodeAudio(ap) { frac ->
                                                                val overall = 0.20f + ((fIdx + frac) / totalFiles.toFloat()) * 0.74f
                                                                scope.launch {
                                                                    recoveryLoadingState = Triple(
                                                                        recovered.project.name,
                                                                        overall.coerceIn(0.20f, 0.95f),
                                                                        if (isZhRec) "正在加载音频 (${fIdx + 1}/$totalFiles)：$fName" else "Loading audio (${fIdx + 1}/$totalFiles): $fName"
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                                recoveryLoadingState = Triple(
                                                    recovered.project.name,
                                                    0.98f,
                                                    if (isZhRec) "正在挂载轨道与音频引擎…" else "Mounting tracks & audio engine…"
                                                )
                                                openProjectBundleInStudio(recovered, initialTrack = 0, isNewUnsaved = false)
                                            }
                                        } finally {
                                            recoveryLoadingState = null
                                        }
                                    }
                                }
                            ) { Text(strings.recoveryRestoreAction, color = p.accentPrimary, fontWeight = FontWeight.Bold) }
                        }
                    )
                }

                // Unsaved Changes Exit / Switch Confirmation Modal
                if (showExitUnsavedDialog) {
                    val switchMeta = pendingSwitchProjectMeta
                    AlertDialog(
                        onDismissRequest = {
                            showExitUnsavedDialog = false
                            pendingSwitchProjectMeta = null
                        },
                        containerColor = p.bgElevated,
                        shape = StudioRoundedShape(22.dp),
                        title = { Text(strings.unsavedTitle, color = p.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
                        text = {
                            Text(
                                text = if (switchMeta != null) {
                                    if (settings.language == AppLanguage.ZH_CN) {
                                        "当前工程「${project.name}」有未保存更改，切换至「${switchMeta.projectName}」前是否保存？"
                                    } else {
                                        "Save changes to '${project.name}' before switching to '${switchMeta.projectName}'?"
                                    }
                                } else project.name,
                                color = p.textSecondary,
                                fontSize = 13.sp
                            )
                        },
                        dismissButton = {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = {
                                    showExitUnsavedDialog = false
                                    pendingSwitchProjectMeta = null
                                }) { Text(strings.cancel, color = p.textSecondary) }
                                TextButton(onClick = {
                                    if (switchMeta != null) {
                                        completeSwitchProject(switchMeta, saveCurrentFirst = false)
                                    } else {
                                        exitStudioToHome(saveFirst = false)
                                    }
                                }) {
                                    Text(
                                        text = if (switchMeta != null) strings.unsavedDiscardSwitch else strings.unsavedDiscardExit,
                                        color = p.accentArm,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                if (switchMeta != null) {
                                    completeSwitchProject(switchMeta, saveCurrentFirst = true)
                                } else {
                                    exitStudioToHome(saveFirst = true)
                                }
                            }) {
                                Text(
                                    text = if (switchMeta != null) strings.unsavedSaveSwitch else strings.unsavedSaveExit,
                                    color = p.accentPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    )
                }

                // Rename Track / Clip Modal
                renameTarget?.let { target ->
                    var textVal by remember(target) {
                        mutableStateOf(
                            when (target) {
                                is RenameTarget.Track -> target.currentName
                                is RenameTarget.Clip -> target.currentName
                            }
                        )
                    }
                    AlertDialog(
                        onDismissRequest = { renameTarget = null },
                        containerColor = p.bgElevated,
                        shape = StudioRoundedShape(20.dp),
                        title = {
                            Text(
                                text = when (target) {
                                    is RenameTarget.Track -> strings.renameTrackTitle
                                    is RenameTarget.Clip -> strings.renameClipTitle
                                },
                                color = p.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        text = {
                            OutlinedTextField(
                                value = textVal,
                                onValueChange = { textVal = it },
                                singleLine = true,
                                shape = StudioRoundedShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = p.textPrimary,
                                    unfocusedTextColor = p.textPrimary,
                                    focusedBorderColor = p.accentPrimary,
                                    unfocusedBorderColor = p.borderSubtle,
                                    focusedContainerColor = p.bgPanel,
                                    unfocusedContainerColor = p.bgPanel
                                )
                            )
                        },
                        dismissButton = { TextButton(onClick = { renameTarget = null }) { Text(strings.cancel, color = p.textSecondary) } },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    val clean = textVal.trim()
                                    if (clean.isNotEmpty()) {
                                        when (target) {
                                            is RenameTarget.Track -> {
                                                commitProject(
                                                    project.copy(
                                                        tracks = project.tracks.map { t ->
                                                            if (t.index == target.trackIndex) t.copy(name = clean) else t
                                                        }
                                                    )
                                                )
                                            }
                                            is RenameTarget.Clip -> {
                                                val trk = project.tracks.getOrNull(target.trackIndex)
                                                if (trk != null) {
                                                    val updated = trk.clips.map { c ->
                                                        if (c.id == target.clipId) c.copy(name = clean) else c
                                                    }
                                                    updateTrackClips(target.trackIndex, updated, recordHistory = true)
                                                }
                                            }
                                        }
                                    }
                                    renameTarget = null
                                }
                            ) { Text(strings.confirm, color = p.accentPrimary, fontWeight = FontWeight.Bold) }
                        }
                    )
                }

                // Unified Animated Settings Overlay (accessible from both Home & Studio)
                SettingsDialog(
                    visible = showSettingsDialog,
                    settings = settings,
                    initialCategory = settingsInitialCategory,
                    glassBackdrop = if (currentScreen == AppScreen.STUDIO) contentBackdrop else ambientBackdrop,
                    onPickBackdropImage = { pickBackdropImageLauncher.launch("image/*") },
                    onClearBackdropImage = {
                        val prevPath = settings.customBackdropImagePath
                        scope.launch(Dispatchers.IO) {
                            if (prevPath.isNotBlank()) runCatching { File(prevPath).delete() }
                            context.filesDir.listFiles()?.forEach { f ->
                                if (f.name == "custom_backdrop.jpg" || (f.name.startsWith("custom_backdrop_") && f.name.endsWith(".jpg"))) {
                                    runCatching { f.delete() }
                                }
                            }
                        }
                        updateSettings(
                            settings.copy(
                                customBackdropImagePath = "",
                                backdropPreset = WorkspaceBackdropPreset.AURORA_SOFT
                            )
                        )
                    },
                    audioStats = audioStats,
                    hardwareTrackLimit = hardwareTrackLimit,
                    audioOutputDevices = audioOutputDevices,
                    audioInputDevices = audioInputDevices,
                    discoveredAapPlugins = discoveredAap,
                    discoveredClapPlugins = discoveredClap,
                    discoveredLanServers = discoveredLanServers,
                    connectedLanServer = connectedLanServer,
                    discoveredLanPlugins = discoveredLanPlugins,
                    lanBridgeBusy = lanBridgeBusy,
                    vocalVoicebanks = vocalVoicebanks,
                    installedVocoderCount = installedVocoders.size,
                    onOpenDiffSingerHub = {
                        showSettingsDialog = false
                        showDiffSingerHub = true
                    },
                    installedRecognitionModelCount = installedRecognitionModels.size,
                    totalRecognitionModelCount = RecognitionModelCatalog.allModels.size,
                    onOpenRecognitionHub = {
                        showSettingsDialog = false
                        recognitionHubInitialCategory = null
                        showRecognitionHub = true
                    },
                    connectedMidiDevices = connectedMidiDevices,
                    onUpdateSettings = { updateSettings(it) },
                    onBufferMultiplierChange = { engine.setBufferMultiplier(it) },
                    onOutputDeviceChange = { devId -> engine.setOutputDeviceId(devId) },
                    onRefreshAudioDevices = {
                        audioOutputDevices = AudioDeviceCatalog.listOutputDevices(context)
                        audioInputDevices = AudioDeviceCatalog.listInputDevices(context)
                        engine.refreshAudioStats()
                    },
                    onRestartAudioEngine = { engine.restartAudio() },
                    onRescanAapPlugins = { engine.scanAapPlugins() },
                    onRescanClapPlugins = { engine.scanClapPlugins() },
                    onImportClapPlugin = { importClapLauncher.launch(arrayOf("*/*")) },
                    onScanLanBridgeServers = {
                        scope.launch {
                            lanBridgeBusy = true
                            val found = engine.discoverLanBridgeServers()
                            lanBridgeBusy = false
                            statusBanner = if (found.isNotEmpty()) {
                                if (settings.language == AppLanguage.ZH_CN) "发现 ${found.size} 台局域网/USB 电脑服务"
                                else "Found ${found.size} PC Bridge server(s)"
                            } else {
                                if (settings.language == AppLanguage.ZH_CN) "未发现电脑服务，请确认电脑已启动 IridesBridgeServer"
                                else "No PC Bridge found. Start IridesBridgeServer on PC."
                            }
                        }
                    },
                    onConnectLanBridge = { host, port ->
                        scope.launch {
                            lanBridgeBusy = true
                            val res = engine.connectLanBridgeServer(host, port)
                            lanBridgeBusy = false
                            if (res != null) {
                                // Also sync remote vocal host if not yet configured so PC Cloud voicebanks work right away
                                if (settings.remoteVocalServerHost.isBlank()) {
                                    updateSettings(
                                        settings.copy(
                                            remoteVocalServerHost = host,
                                            remoteVocalServerPort = if (port == 24860) 24861 else port + 1
                                        )
                                    )
                                }
                                statusBanner = if (settings.language == AppLanguage.ZH_CN) {
                                    "已连接 ${res.first.hostName}（${res.second.size} 个插件）"
                                } else {
                                    "Connected to ${res.first.hostName} (${res.second.size} plugins)"
                                }
                            } else {
                                statusBanner = if (settings.language == AppLanguage.ZH_CN) "无法连接 $host:$port"
                                else "Cannot reach $host:$port"
                            }
                        }
                    },
                    onDisconnectLanBridge = { engine.disconnectLanBridge() },
                    onImportVocalVoicebank = { importVoicebankLauncher.launch(arrayOf("*/*")) },
                    onDeleteVocalVoicebank = { vb -> engine.deleteVocalVoicebank(vb) },
                    vocalCacheSummary = remember(showSettingsDialog, vocalCacheVersion, settings.language) {
                        val (cnt, bytes) = engine.getVocalDiskCacheStats()
                        val mb = bytes / (1024.0 * 1024.0)
                        if (settings.language == AppLanguage.ZH_CN) "$cnt 段乐句 · ${"%.1f".format(mb)} MB"
                        else "$cnt segments · ${"%.1f".format(mb)} MB"
                    },
                    onClearVocalCache = {
                        engine.clearVocalDiskCache()
                        vocalCacheVersion++
                        statusBanner = if (settings.language == AppLanguage.ZH_CN) "已清理歌声磁盘缓存" else "Vocal disk cache cleared"
                    },
                    remoteVocalServerStatus = remoteVocalServerStatus,
                    onTestRemoteVocalServer = { host, port ->
                        scope.launch {
                            val displayPort = if (port == 24860) 24861 else port
                            remoteVocalServerStatus = if (settings.language == AppLanguage.ZH_CN) "正在连接 $host:$displayPort…" else "Connecting to $host:$displayPort…"
                            val st = engine.probeRemoteStudioStatus(host, port)
                            remoteVocalServerStatus = if (st != null) {
                                val banksCount = st.voicebanks.size
                                val banksPreview = if (st.voicebanks.isNotEmpty()) " (${st.voicebanks.take(3).joinToString(", ")})" else ""
                                if (settings.language == AppLanguage.ZH_CN) {
                                    "已连接 ${st.hostName}:${st.controlPort} · ${st.vocalProvider} · 声库 $banksCount 个$banksPreview" +
                                        (if (!st.vocalRenderEnabled) "（请在电脑端开启歌声渲染开关）" else "")
                                } else {
                                    "Connected ${st.hostName}:${st.controlPort} · ${st.vocalProvider} · $banksCount voicebanks$banksPreview" +
                                        (if (!st.vocalRenderEnabled) " (enable Vocal Render on PC)" else "")
                                }
                            } else {
                                if (settings.language == AppLanguage.ZH_CN) "无法连接 $host:$displayPort，请确认电脑已启动 IridesStudioLink"
                                else "Cannot reach $host:$displayPort. Start IridesStudioLink on PC."
                            }
                        }
                    },
                    onRescanMidiDevices = { midiManager.rescan() },
                    onChooseStorageFolder = { chooseStorageTreeLauncher.launch(null) },
                    onResetStorageFolder = {
                        updateSettings(
                            settings.copy(
                                customStorageTreeUri = "",
                                customStorageDisplayLabel = ""
                            )
                        )
                        val isZh = settings.language == AppLanguage.ZH_CN
                        statusBanner = if (isZh) "已恢复默认应用内部存储目录" else "Reset to default app storage"
                    },
                    onTestAiConnection = { prov, model -> DawAiApiClient.testConnection(prov, model) },
                    onFetchAiModels = { prov -> DawAiApiClient.fetchModels(prov) },
                    onCopyDiagLogs = { text ->
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("IridesWaveLogs", text))
                        statusBanner = strings.aboutDiagCopied
                    },
                    onShareDiagLogs = {
                        val f = DiagnosticLogger.getLogFile()
                        if (f != null && f.exists() && f.length() > 0L) {
                            launchShareIntent(f, "text/plain")
                        } else {
                            statusBanner = strings.aboutDiagLogsEmpty
                        }
                    },
                    onShowTemporaryInfoHint = { msg ->
                        temporaryInfoHintJob?.cancel()
                        val prevHint = infoBarHint?.takeUnless { it == msg }
                        infoBarHint = msg
                        temporaryInfoHintJob = scope.launch {
                            delay(4500L)
                            if (infoBarHint == msg) {
                                infoBarHint = prevHint
                            }
                        }
                    },
                    onDismiss = { showSettingsDialog = false }
                )

                if (showChordGeneratorDialog) {
                    val curTrk = project.tracks.getOrNull(safeTrackIdx)
                    val curNoteClip = selectedClip?.takeUnless { it.isAudioClip }
                    val isChordPreviewActive = chordPreviewBusy ||
                        (previewPlayingSamplePath?.contains("chord_gen_preview_") == true)
                    ChordGrooveGeneratorDialog(
                        language = settings.language,
                        beatsPerBar = project.beatsPerBar,
                        hasSelectedNoteClip = curTrk != null && curTrk.acceptsNoteClips && curNoteClip != null,
                        onDismiss = {
                            stopChordGeneratorPreview()
                            showChordGeneratorDialog = false
                        },
                        onApplyNotes = { genNotes, clipName, lenBeats, createNewTrack, trackName, instrumentKey ->
                            stopChordGeneratorPreview()
                            showChordGeneratorDialog = false
                            val safeNotes = MidiNoteIdGenerator.ensureUnique(genNotes)
                            if (safeNotes.isEmpty()) return@ChordGrooveGeneratorDialog
                            val curProj = latestProject
                            if (createNewTrack && canAddMoreTracks(curProj.tracks.size)) {
                                val newIdx = curProj.tracks.size
                                val color = TrackColorResolver.resolveNewTrackColor(settings, curProj.tracks.map { it.colorHex })
                                val instDev = when (instrumentKey) {
                                    "real-piano" -> DemoProjectFactory.createSoundFontDevice(0, 0, 0, "Grand Piano")
                                    "real-bass" -> DemoProjectFactory.createSoundFontDevice(0, 0, 33, "Finger Bass")
                                    "drum-kit" -> DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.BUILTIN_DRUMS_PLUGIN_ID, 0)
                                    else -> DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.BUILTIN_PIANO_PLUGIN_ID, 0)
                                }
                                val clipId = "gen_${newIdx}_${System.nanoTime()}"
                                val newClip = MidiClipModel(
                                    id = clipId,
                                    name = clipName.take(24),
                                    colorHex = color,
                                    startBeat = 0.0,
                                    lengthBeats = lenBeats.coerceIn(1.0, 256.0),
                                    loopLengthBeats = lenBeats.coerceIn(1.0, 256.0),
                                    looping = settings.newClipLoopByDefault,
                                    timeSigNumerator = curProj.timeSigNumerator,
                                    timeSigDenominator = curProj.timeSigDenominator,
                                    scaleEnabled = curProj.scaleEnabled,
                                    scaleRoot = curProj.scaleRoot,
                                    scaleType = curProj.scaleType,
                                    notes = safeNotes
                                )
                                val newTrack = DemoProjectFactory.createNewWavetableTrack(newIdx, trackName.take(20), color)
                                    .copy(devices = listOf(instDev), clips = listOf(newClip))
                                commitProject(curProj.copy(tracks = curProj.tracks + newTrack), fullEngineReload = true, label = "+ $trackName")
                                selectedTrackIndex = newIdx
                                selectedClipId = clipId
                                statusBanner = if (settings.language == AppLanguage.ZH_CN) "已新建轨道「$trackName」（${safeNotes.size} 个音符）" else "Created '$trackName' (${safeNotes.size} notes)"
                            } else if (curTrk != null && curTrk.acceptsNoteClips && curNoteClip != null) {
                                val nextLen = maxOf(curNoteClip.lengthBeats, lenBeats).coerceIn(1.0, 256.0)
                                val updatedClip = curNoteClip.copy(
                                    name = clipName.take(24),
                                    lengthBeats = nextLen,
                                    loopLengthBeats = nextLen,
                                    notes = safeNotes
                                )
                                val updatedClips = curTrk.clips.map { if (it.id == curNoteClip.id) updatedClip else it }
                                updateTrackClips(curTrk.index, updatedClips, recordHistory = true)
                                statusBanner = if (settings.language == AppLanguage.ZH_CN) "已写入「$clipName」（${safeNotes.size} 个音符）" else "Inserted '$clipName' (${safeNotes.size} notes)"
                            }
                        },
                        isPreviewPlaying = isChordPreviewActive,
                        onTogglePreview = { notes, totalLenBeats, instKey ->
                            toggleChordGeneratorPreview(notes, totalLenBeats, instKey)
                        },
                        onStopPreview = { stopChordGeneratorPreview() },
                        onAuditionChord = { pitches, instKey ->
                            auditionChordGeneratorChip(pitches, instKey)
                        },
                        onAuditionChordDown = { pitches, instKey ->
                            startChordAuditionSustain(pitches, instKey)
                        },
                        onAuditionChordUp = { pitches, _ ->
                            stopChordAuditionSustain(pitches)
                        }
                    )
                }

                if (showDiffSingerHub) {
                    val isZhHub = settings.language == AppLanguage.ZH_CN
                    DiffSingerHubDialog(
                        isZh = isZhHub,
                        diffSingerSteps = settings.diffSingerSteps,
                        installedVocoders = installedVocoders,
                        installedVoicebanks = vocalVoicebanks,
                        downloadProgress = vocalDownloadProgress,
                        missingVocoderHint = vocalMissingVocoder,
                        onChangeSteps = { st ->
                            updateSettings(settings.copy(diffSingerSteps = st))
                            engine.setDiffSingerSteps(st)
                        },
                        onDownloadItem = { item ->
                            scope.launch {
                                val title = if (isZhHub) item.titleZh else item.titleEn
                                val res = engine.downloadVocalPackage(item, title)
                                statusBanner = res.fold(
                                    onSuccess = { name ->
                                        // Automatically re-render any DiffSinger tracks in current project!
                                        latestProject.tracks.forEach { t ->
                                            if (t.devices.any { it.backend == DeviceBackend.OPENUTAU_VOCAL }) {
                                                engine.syncVocalTrackLyrics(latestProject, t.index)
                                            }
                                        }
                                        if (isZhHub) "安装完成：$name" else "Installed: $name"
                                    },
                                    onFailure = { err ->
                                        if (isZhHub) "下载失败：${err.message ?: "请检查网络"}" else "Download failed: ${err.message}"
                                    }
                                )
                            }
                        },
                        onDownloadCustomUrl = { url, isVoc ->
                            scope.launch {
                                val res = engine.downloadCustomVocalUrl(url, isVoc)
                                statusBanner = res.fold(
                                    onSuccess = { name ->
                                        latestProject.tracks.forEach { t ->
                                            if (t.devices.any { it.backend == DeviceBackend.OPENUTAU_VOCAL }) {
                                                engine.syncVocalTrackLyrics(latestProject, t.index)
                                            }
                                        }
                                        if (isZhHub) "安装完成：$name" else "Installed: $name"
                                    },
                                    onFailure = { err ->
                                        if (isZhHub) "下载失败：${err.message ?: "链接无效或网络超时"}" else "Download failed: ${err.message}"
                                    }
                                )
                            }
                        },
                        onImportLocalFile = { importVoicebankLauncher.launch(arrayOf("*/*")) },
                        onDeleteVocoder = { id -> engine.deleteVocoder(id) },
                        onDeleteVoicebank = { vb -> engine.deleteVocalVoicebank(vb) },
                        onDismiss = { showDiffSingerHub = false }
                    )
                }

                // Unified Searchable AAP Preset Browser Modal opened from Docked Plugin Windows
                dockAapPresetBrowserTarget?.let { (tIdx, sIdx) ->
                    val bDev = project.tracks.getOrNull(tIdx)?.devices?.firstOrNull {
                        it.slotIndex == sIdx && it.backend == DeviceBackend.REMOTE_AAP_PLUGIN
                    }
                    if (bDev == null) {
                        LaunchedEffect(tIdx, sIdx) {
                            dockAapPresetBrowserTarget = null
                            stopAapPresetAudition()
                        }
                    } else {
                        val bPresets = aapPresetsCache[aapPresetCacheKey(tIdx, sIdx, bDev.pluginId)].orEmpty()
                        val audIdx = remember(auditioningAapPresetKey, tIdx, sIdx, bDev.pluginId) {
                            val key = auditioningAapPresetKey ?: return@remember null
                            val pfx = "${tIdx}_${sIdx}_"
                            if (key.startsWith(pfx)) key.removePrefix(pfx).toIntOrNull() else key.toIntOrNull()
                        }
                        AapPresetBrowserDialog(
                            pluginName = bDev.displayName,
                            language = settings.language,
                            presets = bPresets,
                            activePresetIndex = bDev.aapPresetIndex,
                            canAudition = bDev.isInstrument,
                            auditioningPresetIndex = audIdx,
                            onPreviewPreset = { pIdx -> previewAapPresetOnSlot(tIdx, sIdx, pIdx) },
                            onSelectPreset = { pIdx -> selectAapPresetOnSlot(tIdx, sIdx, pIdx) },
                            onDismiss = {
                                stopAapPresetAudition()
                                dockAapPresetBrowserTarget = null
                            }
                        )
                    }
                }

                // Embedded AAP v0.12.2 Native Plugin GUI Floating Windows (single or multi-window via SurfaceControlViewHost)
                // NOTE: Opening Piano Overlay (showKeyboardDock) intentionally does NOT suspend floating AAP windows!
                val suspendAapFreeWindow = showSettingsDialog ||
                    showChordGeneratorDialog ||
                    showDiffSingerHub ||
                    showRecognitionHub ||
                    showFilePopover ||
                    showHistoryPopover ||
                    pianoPresetDialogOpen ||
                    pendingAudioConvert != null ||
                    pendingRecoveryInfo != null ||
                    renameTarget != null ||
                    exportingTracks.isEmpty().not() ||
                    showExitUnsavedDialog ||
                    pendingSwitchProjectMeta != null ||
                    pendingDeleteProjectFiles != null ||
                    pendingPublicAudioDelete != null ||
                    pendingPrivateSampleDelete != null
                val useMultiAapPopups = settings.aapFreeWindowAllowOutsideTouch &&
                    settings.aapMultiWindowEnabled &&
                    activeAapGuiTargets.size > 1
                // In docking mode plugin GUIs are hosted as first-class workspace windows instead of popups
                (if (dockingWorkspaceActive) emptyList() else activeAapGuiTargets).forEachIndexed { winIdx, aapTarget ->
                    key(aapTarget.trackIndex, aapTarget.slotIndex, aapTarget.instanceId) {
                        val winKey = "${aapTarget.trackIndex}_${aapTarget.slotIndex}_${aapTarget.instanceId}"
                        val aapDev = project.tracks.getOrNull(aapTarget.trackIndex)
                            ?.devices?.firstOrNull { it.slotIndex == aapTarget.slotIndex }
                        val dialogPresets = aapPresetsCache[
                            aapPresetCacheKey(aapTarget.trackIndex, aapTarget.slotIndex, aapTarget.pluginId)
                        ].orEmpty()
                        LaunchedEffect(aapTarget.trackIndex, aapTarget.slotIndex, aapTarget.pluginId) {
                            loadAapPresetsForSlot(aapTarget.trackIndex, aapTarget.slotIndex, aapTarget.pluginId)
                        }
                        val isTopWindow = (winIdx == activeAapGuiTargets.lastIndex)
                        val staggerStepPx = with(density) { 26.dp.toPx() }
                        val initOffX = if (activeAapGuiTargets.size > 1) (winIdx - (activeAapGuiTargets.size - 1) * 0.5f) * staggerStepPx else 0f
                        val initOffY = if (activeAapGuiTargets.size > 1) (winIdx - (activeAapGuiTargets.size - 1) * 0.5f) * staggerStepPx * 0.7f else 0f
                        AapPluginGuiDialog(
                            target = aapTarget,
                            language = settings.language,
                            allowOutsideTouch = settings.aapFreeWindowAllowOutsideTouch,
                            useIndependentPopup = useMultiAapPopups,
                            initialOffsetXPx = initOffX,
                            initialOffsetYPx = initOffY,
                            isFocusedWindow = isTopWindow,
                            focusEpoch = aapWindowFocusEpochs[winKey] ?: 0,
                            onRequestFocus = {
                                if (!isTopWindow) {
                                    aapWindowFocusCounter += 1
                                    aapWindowFocusEpochs[winKey] = aapWindowFocusCounter
                                    activeAapGuiTargets = activeAapGuiTargets.filterNot {
                                        it.trackIndex == aapTarget.trackIndex && it.slotIndex == aapTarget.slotIndex
                                    } + aapTarget
                                }
                            },
                            suspendSurface = suspendAapFreeWindow,
                            onToggleAllowOutsideTouch = { allow ->
                                updateSettings(settings.copy(aapFreeWindowAllowOutsideTouch = allow))
                                if (!allow && activeAapGuiTargets.size > 1) {
                                    activeAapGuiTargets = listOf(aapTarget)
                                }
                            },
                            presets = dialogPresets,
                            currentPresetIndex = aapDev?.aapPresetIndex ?: -1,
                            currentPresetName = aapDev?.aapPresetName ?: "",
                            onSelectPreset = { presetIdx ->
                                selectAapPresetOnSlot(aapTarget.trackIndex, aapTarget.slotIndex, presetIdx)
                            },
                            onReloadKeepParams = {
                                reloadAapSlotKeepingParams(aapTarget.trackIndex, aapTarget.slotIndex)
                            },
                            onLiveSyncParameters = {
                                syncLiveAapParameters(aapTarget.trackIndex, aapTarget.slotIndex, captureState = false)
                            },
                            onLaunchExternalActivity = {
                                engine.launchRemoteAapActivityGui(
                                    launchContext = context,
                                    trackIndex = aapTarget.trackIndex,
                                    deviceSlot = aapTarget.slotIndex,
                                    allowFallbackMainActivity = true
                                )
                            },
                            onSyncParametersAfterClose = {
                                syncLiveAapParameters(aapTarget.trackIndex, aapTarget.slotIndex, captureState = true)
                            },
                            onDismiss = {
                                activeAapGuiTargets = activeAapGuiTargets.filterNot {
                                    it.trackIndex == aapTarget.trackIndex && it.slotIndex == aapTarget.slotIndex
                                }
                            }
                        )
                    }
                }

                // Local ONNX Audio / Vocal / Lyrics / Processing Model Hub
                if (showRecognitionHub) {
                    val isZhHub = settings.language == AppLanguage.ZH_CN
                    RecognitionHubDialog(
                        isZh = isZhHub,
                        installedModels = installedRecognitionModels,
                        downloadProgress = recognitionDownloadProgress,
                        initialCategory = recognitionHubInitialCategory,
                        onDownloadModel = { spec ->
                            scope.launch {
                                val res = engine.downloadRecognitionModel(spec)
                                statusBanner = res.fold(
                                    onSuccess = { m ->
                                        if (isZhHub) "模型已就绪：${m.displayName}" else "Model ready: ${m.displayName}"
                                    },
                                    onFailure = { err ->
                                        if (isZhHub) "下载失败：${err.message ?: "请检查网络"}" else "Download failed: ${err.message}"
                                    }
                                )
                            }
                        },
                        onDeleteModel = { id ->
                            engine.deleteRecognitionModel(id)
                        },
                        onDismiss = { showRecognitionHub = false }
                    )
                }

                // Audio-to-MIDI / Audio-to-Vocal / Audio Process Algorithm Picker Dialog
                pendingAudioConvert?.let { req ->
                    AudioConvertDialog(
                        request = req,
                        isZh = settings.language == AppLanguage.ZH_CN,
                        installedModels = installedRecognitionModels,
                        cloudAiConfigured = settings.aiConfig.isConfigured,
                        defaultAutoLyrics = settings.audioToVocalAutoLyrics,
                        onOpenRecognitionHub = { cat ->
                            recognitionHubInitialCategory = cat
                            showRecognitionHub = true
                        },
                        onStartMidiConvert = { algo ->
                            pendingAudioConvert = null
                            convertAudioClipsToMidiTrack(req.clipKeys, algorithm = algo)
                        },
                        onStartVocalConvert = { pitchAlgo, lyricsAlgo ->
                            pendingAudioConvert = null
                            convertAudioClipsToVocalTrack(
                                keys = req.clipKeys,
                                pitchAlgorithm = pitchAlgo,
                                lyricsAlgorithm = lyricsAlgo
                            )
                        },
                        onStartAudioProcess = { algo ->
                            pendingAudioConvert = null
                            processAudioClipsToNewTrack(req.clipKeys, algorithm = algo)
                        },
                        onDismiss = { pendingAudioConvert = null }
                    )
                }

                // Public Audio Deletion Audit Dialog (Cancel / Pack into projects then delete / Force delete)
                pendingPublicAudioDelete?.let { audit ->
                    val isZhAudit = settings.language == AppLanguage.ZH_CN
                    PublicAudioDeleteAuditDialog(
                        audit = audit,
                        isZh = isZhAudit,
                        busy = publicAudioDeleteBusy,
                        onCancel = { pendingPublicAudioDelete = null },
                        onPackThenDelete = {
                            if (publicAudioDeleteBusy) return@PublicAudioDeleteAuditDialog
                            publicAudioDeleteBusy = true
                            scope.launch {
                                try {
                                    val (updatedCurrent, packedCount) = withContext(Dispatchers.IO) {
                                        storage.packPublicAudioIntoProjects(audit.files, currentProject = latestProject)
                                    }
                                    if (updatedCurrent != null) {
                                        commitProject(updatedCurrent, fullEngineReload = true, label = "Pack Audio")
                                    }
                                    executeDeleteImportedAudioFiles(audit.files)
                                    savedProjects = withContext(Dispatchers.IO) { storage.listProjects() }
                                    structureRefreshSeq++
                                    pendingPublicAudioDelete = null
                                    statusBanner = if (isZhAudit) {
                                        "已打包进 $packedCount 个工程并删除公共音频"
                                    } else {
                                        "Packed into $packedCount project(s) and deleted public audio"
                                    }
                                } finally {
                                    publicAudioDeleteBusy = false
                                }
                            }
                        },
                        onForceDelete = {
                            pendingPublicAudioDelete = null
                            executeDeleteImportedAudioFiles(audit.files)
                            statusBanner = if (isZhAudit) {
                                "已强制删除公共音频（受影响片段将标记缺失）"
                            } else {
                                "Force-deleted public audio (affected clips marked missing)"
                            }
                        }
                    )
                }

                // Private Project Sample Deletion Audit Dialog (Step 1: Relink public match -> Step 2: Force delete + optional clip cleanup)
                pendingPrivateSampleDelete?.let { audit ->
                    val isZhAudit = settings.language == AppLanguage.ZH_CN
                    PrivateSampleDeleteAuditDialog(
                        audit = audit,
                        isZh = isZhAudit,
                        searching = privateSampleSearchBusy,
                        onCancel = { pendingPrivateSampleDelete = null },
                        onSearchPublicAndRelink = {
                            if (privateSampleSearchBusy) return@PrivateSampleDeleteAuditDialog
                            privateSampleSearchBusy = true
                            scope.launch {
                                try {
                                    val match = withContext(Dispatchers.IO) {
                                        val sampleFile = storage.resolveProjectSampleFile(latestProject.name, audit.relPath)
                                        sampleFile?.let { storage.findMatchingPublicAudio(it) }
                                    }
                                    if (match != null) {
                                        val relinked = storage.relinkProjectSampleToFile(latestProject, audit.relPath, match)
                                        withContext(Dispatchers.IO) {
                                            storage.deleteProjectSample(latestProject.name, audit.relPath)
                                        }
                                        commitProject(relinked, fullEngineReload = true, label = "Relink Audio")
                                        structureRefreshSeq++
                                        mediaCheckVersion++
                                        pendingPrivateSampleDelete = null
                                        statusBanner = if (isZhAudit) {
                                            "已匹配并重链至公共音频「${match.name}」"
                                        } else {
                                            "Relinked to public audio '${match.name}'"
                                        }
                                    } else {
                                        // Hide first dialog and present secondary force-delete dialog with checkbox
                                        pendingPrivateSampleDelete = audit.copy(noPublicMatchFound = true)
                                    }
                                } finally {
                                    privateSampleSearchBusy = false
                                }
                            }
                        },
                        onForceDelete = { deleteClips ->
                            pendingPrivateSampleDelete = null
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    storage.deleteProjectSample(latestProject.name, audit.relPath)
                                }
                                if (deleteClips) {
                                    val cleaned = storage.removeClipsUsingProjectSample(latestProject, audit.relPath)
                                    commitProject(cleaned, fullEngineReload = true, label = "Delete Sample & Clips")
                                    statusBanner = if (isZhAudit) {
                                        "已删除素材及 ${audit.clipCount} 个引用片段"
                                    } else {
                                        "Deleted sample and ${audit.clipCount} referencing clip(s)"
                                    }
                                } else {
                                    statusBanner = if (isZhAudit) {
                                        "已强制删除私有素材（引用片段将标记缺失）"
                                    } else {
                                        "Force-deleted private sample (clips marked missing)"
                                    }
                                }
                                structureRefreshSeq++
                                mediaCheckVersion++
                            }
                        }
                    )
                }

                // Async Recovery Loading Progress Overlay (non-blocking)
                recoveryLoadingState?.let { (projName, prog, detail) ->
                    RecoveryLoadingOverlay(
                        projectName = projName,
                        progress = prog,
                        detail = detail
                    )
                }

                // Project Delete Confirmation Dialog (Home & Library)
                pendingDeleteProjectFiles?.let { fileNames ->
                    val nameByFile = remember(savedProjects) { savedProjects.associate { it.fileName to it.projectName } }
                    val displayNames = remember(fileNames, nameByFile) {
                        fileNames.map { fn -> nameByFile[fn] ?: fn.removeSuffix(".irides") }
                    }
                    ProjectDeleteConfirmDialog(
                        projectNames = displayNames,
                        isZh = settings.language == AppLanguage.ZH_CN,
                        onCancel = { pendingDeleteProjectFiles = null },
                        onConfirmDelete = {
                            if (previewPlayingFile in fileNames || previewLoadingFile in fileNames) cancelHomePreview()
                            val deletedCurrentProject = currentScreen == AppScreen.STUDIO && savedProjects.any { meta ->
                                meta.fileName in fileNames && (
                                    meta.projectName == project.name ||
                                        (settings.lastOpenedProjectFileName.isNotBlank() && meta.fileName == settings.lastOpenedProjectFileName)
                                    )
                            }
                            fileNames.forEach { storage.deleteProject(it) }
                            savedProjects = storage.listProjects()
                            pendingDeleteProjectFiles = null
                            if (settings.lastOpenedProjectFileName in fileNames) {
                                updateSettings(settings.copy(lastOpenedProjectFileName = ""))
                            }
                            if (deletedCurrentProject) {
                                createNewBlankProjectInStudio()
                                statusBanner = if (settings.language == AppLanguage.ZH_CN) {
                                    "已删除当前工程，已自动新建空白工程"
                                } else {
                                    "Deleted active project; created a new blank project"
                                }
                            } else {
                                statusBanner = if (settings.language == AppLanguage.ZH_CN) {
                                    "已删除 ${fileNames.size} 个工程"
                                } else {
                                    "Deleted ${fileNames.size} project(s)"
                                }
                            }
                        }
                    )
                }
                }
                }
            }
        }
    }
}

@Composable
private fun DockTabButton(
    icon: @Composable (Color) -> Unit,
    label: String,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(10.dp)
    val fg = if (active) accent else p.textSecondary
    Row(
        modifier = Modifier
            .height(24.dp)
            .clip(shape)
            .background(if (active) accent.copy(alpha = 0.16f) else p.bgSurface.copy(alpha = 0.7f))
            .clickable { onClick() }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        icon(fg)
        Text(
            text = label,
            color = fg,
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

private fun sortClipsByStart(clips: List<MidiClipModel>): List<MidiClipModel> =
    clips.sortedBy { it.startBeat }

private fun sortDevicesBySlot(devices: List<DeviceModel>): List<DeviceModel> =
    devices.sortedBy { it.slotIndex }
