package com.irideswave.app.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalAnimationSpeed
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.StudioMotion
import com.irideswave.engine.AapHostManager
import com.irideswave.model.*
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * ReveriePaint-styled Horizontal Device Chain Rack:
 *  - Single Instrument device always locked at Slot 0 (front of chain).
 *  - Unified circular Checkbox + circular Power toggle (color-only state, no extra text).
 *  - Multi-select batch action bar floats up smoothly from the bottom edge as an overlay (never squeezes cards!).
 *  - Built-in Instruments: Wavetable Synth, Grand Piano, Studio Drum Kit (with pads!), Symphonic Orchestra, FM Bass & Lead, Choir & Pad.
 *  - Built-in FX: Studio Filter, 3-Band EQ, Studio Comp, Chorus Ensemble, Tube Overdrive, Hall Reverb, Stereo Delay + AAP plugins.
 */
@Composable
fun DeviceRack(
    track: TrackModel,
    wavetablePreview: FloatArray,
    language: AppLanguage = AppLanguage.ZH_CN,
    isResourceDropTarget: Boolean = false,
    previewPlayingPresetKey: String? = null,
    previewLoadingPresetKey: String? = null,
    onSelectSynthPreset: (SynthPresetSpec) -> Unit = {},
    onSelectSoundFontPreset: (SoundFontPresetSpec) -> Unit = {},
    /** Re-selects a program inside the track's imported .sf2 (keeps the file). */
    onSelectImportedSoundFontPreset: (Int, Int) -> Unit = { _, _ -> },
    /** Auditions a preset of an imported bank (path, bank, program). */
    onPreviewImportedSoundFontPreset: (String, Int, Int) -> Unit = { _, _, _ -> },
    onPreviewSynthPreset: (SynthPresetSpec) -> Unit = {},
    onPreviewSoundFontPreset: (SoundFontPresetSpec) -> Unit = {},
    vocalVoicebanks: List<OpenUtauVoicebank> = emptyList(),
    onSelectVocalVoicebank: (OpenUtauVoicebank) -> Unit = {},
    onImportVocalVoicebank: () -> Unit = {},
    onOpenDiffSingerHub: () -> Unit = {},
    onOpenRemoteBridgeGui: (deviceSlot: Int) -> Unit = {},
    onParameterChange: (deviceSlot: Int, paramId: Int, value: Float) -> Unit,
    onToggleDeviceBypass: (deviceSlot: Int) -> Unit,
    onSetDevicesBypassed: (deviceSlots: Set<Int>, bypassed: Boolean) -> Unit,
    onAddBuiltinFx: (pluginId: String) -> Unit,
    onRemoveDevice: (deviceSlot: Int) -> Unit,
    onRemoveDevicesBatch: (deviceSlots: Set<Int>) -> Unit,
    onReorderFx: (fromFxIndex: Int, toFxIndex: Int) -> Unit,
    onAddAapClick: () -> Unit,
    onTriggerAuditionNote: (pitch: Int) -> Unit = {},
    pluginNotes: Map<String, String> = emptyMap(),
    onSavePluginNote: (noteKey: String, note: String) -> Unit = { _, _ -> },
    pluginDoubleTapAction: ClipDoubleTapAction = ClipDoubleTapAction.TOGGLE_SELECT,
    autoEmbedAapGuiInRack: Boolean = false,
    canShowEmbeddedAapGui: Boolean = true,
    aapPresetsBySlot: Map<Int, List<AapHostManager.AapPresetInfo>> = emptyMap(),
    getAapGuiTarget: (deviceSlot: Int) -> AapHostManager.AapGuiTarget? = { null },
    onRequestLoadAapPresets: (deviceSlot: Int) -> Unit = {},
    onSelectAapPreset: (deviceSlot: Int, presetIndex: Int) -> Unit = { _, _ -> },
    onReloadAapKeepParams: (deviceSlot: Int) -> Unit = {},
    onLaunchAapExternalActivity: (deviceSlot: Int) -> Boolean = { false },
    aapGuiRefreshKey: Int = 0,
    auditioningAapPresetKey: String? = null,
    onPreviewAapPreset: (deviceSlot: Int, presetIndex: Int) -> Unit = { _, _ -> },
    onStopAapPresetPreview: () -> Unit = {},
    rackLayoutOrientation: RackLayoutOrientation = RackLayoutOrientation.AUTO,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    val view = LocalView.current
    val density = LocalDensity.current
    var addFxMenuOpen by remember { mutableStateOf(false) }
    var showSynthPresetBrowser by remember { mutableStateOf(false) }
    var showSoundFontPresetBrowser by remember { mutableStateOf(false) }
    var activeAapPresetBrowserSlot by remember(track.trackUid) { mutableStateOf<Int?>(null) }
    var editingNoteTarget by remember { mutableStateOf<Triple<String, String, DeviceModel>?>(null) }
    val effectiveCanShowEmbeddedAapGui = canShowEmbeddedAapGui &&
        !showSynthPresetBrowser &&
        !showSoundFontPresetBrowser &&
        activeAapPresetBrowserSlot == null &&
        editingNoteTarget == null

    // Enforce single Instrument always at front (slot 0), followed by ordered Audio FX chain!
    val instrumentDevice = remember(track.devices) {
        track.devices.firstOrNull { it.isInstrument }
    }
    val fxDevices = remember(track.devices) {
        track.devices.filterNot { it.isInstrument }.sortedBy { it.slotIndex }
    }

    // Multi-select checkboxes for devices on this track (for floating bottom batch bar)
    var checkedSlots by remember(track.trackUid) { mutableStateOf<Set<Int>>(emptySet()) }
    val validDeviceSlots = remember(track.devices) { track.devices.map { it.slotIndex }.toSet() }
    val activeCheckedSlots = remember(checkedSlots, validDeviceSlots) { checkedSlots.intersect(validDeviceSlots) }

    fun toggleCheckedSlot(slot: Int) {
        checkedSlots = if (slot in checkedSlots) checkedSlots - slot else checkedSlots + slot
    }

    var draggingFxIndex by remember { mutableStateOf<Int?>(null) }
    var draggingFxTargetIndex by remember { mutableStateOf<Int?>(null) }
    var draggingFxOffsetX by remember { mutableFloatStateOf(0f) }
    val scrollState = rememberScrollState()
    val verticalScrollState = rememberScrollState()
    var rackViewportWidthDp by remember { mutableFloatStateOf(720f) }
    var rackViewportHeightDp by remember { mutableFloatStateOf(240f) }
    var rackViewportClipInWindow by remember { mutableStateOf<android.graphics.Rect?>(null) }
    val useVerticalRack = remember(rackLayoutOrientation, rackViewportWidthDp, rackViewportHeightDp) {
        when (rackLayoutOrientation) {
            RackLayoutOrientation.VERTICAL -> true
            RackLayoutOrientation.HORIZONTAL -> false
            RackLayoutOrientation.AUTO ->
                rackViewportHeightDp > rackViewportWidthDp * 1.05f ||
                    (rackViewportWidthDp < 440f && rackViewportHeightDp > 280f)
        }
    }
    val latestFxCount by rememberUpdatedState(fxDevices.size)
    val latestReorderCb by rememberUpdatedState(onReorderFx)
    val approxFxCardWidthPx = with(density) { 310.dp.toPx() }
    val approxFxCardHeightPx = with(density) { 210.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(if (isResourceDropTarget) p.accentPrimary.copy(alpha = 0.10f) else p.bgCanvas)
            .border(
                width = if (isResourceDropTarget) 1.8.dp else 0.dp,
                color = if (isResourceDropTarget) p.accentPrimary else Color.Transparent,
                shape = StudioRoundedShape(14.dp)
            )
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (track.isGroupTrack) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(track.colorHex).copy(alpha = 0.14f))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.FolderCopy, contentDescription = null, tint = Color(track.colorHex), modifier = Modifier.size(13.dp))
                    Text(s.groupBusBadge, color = p.textPrimary, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onGloballyPositioned { coords ->
                        val bw = coords.boundsInWindow()
                        val wDp = with(density) { bw.width.toDp().value }
                        val hDp = with(density) { bw.height.toDp().value }
                        if (wDp > 40f) rackViewportWidthDp = wDp
                        if (hDp > 40f) rackViewportHeightDp = hDp
                        val padPx = with(density) { 4.dp.toPx() }.roundToInt()
                        val nextRect = android.graphics.Rect(
                            (bw.left.roundToInt() + padPx),
                            (bw.top.roundToInt() + padPx),
                            (bw.right.roundToInt() - padPx).coerceAtLeast(bw.left.roundToInt() + padPx),
                            (bw.bottom.roundToInt() - padPx).coerceAtLeast(bw.top.roundToInt() + padPx)
                        )
                        if (rackViewportClipInWindow != nextRect) {
                            rackViewportClipInWindow = nextRect
                        }
                    }
            ) {
            val renderRackChildren: @Composable () -> Unit = {
                // 1. Single Instrument Device (always locked at front!)
                instrumentDevice?.let { inst ->
                    val instChecked = inst.slotIndex in activeCheckedSlots
                    val isRealSoundFont = inst.backend == DeviceBackend.BUILTIN_INSTRUMENT &&
                        inst.pluginId == DemoProjectFactory.BUILTIN_SOUNDFONT_PLUGIN_ID
                    val matchedSynthPreset = remember(inst) { SynthPresetCatalog.findMatchingPreset(inst) }
                    val allSynthPresets = SynthPresetCatalog.allPresets
                    val matchedSynthIdx = remember(matchedSynthPreset) {
                        allSynthPresets.indexOfFirst { it.id == matchedSynthPreset.id }.coerceAtLeast(0)
                    }
                    val instNoteKey = remember(inst, matchedSynthPreset) { deviceNoteKey(inst) }
                    val instUserNote = remember(pluginNotes, inst, instNoteKey) { resolveDeviceNote(pluginNotes, inst) }
                    val instNoteTitle = when {
                        isRealSoundFont -> {
                            val b = inst.parameters.firstOrNull { it.id == 0 }?.value?.toInt() ?: 0
                            val pr = inst.parameters.firstOrNull { it.id == 1 }?.value?.toInt() ?: 0
                            // An imported bank names itself from its own phdr table, otherwise the
                            // rack looks like the bundled GeneralUser GS bank is still loaded.
                            if (inst.sourcePath.isNotBlank()) {
                                val own = com.irideswave.model.SoundFontFileReader.nameFor(inst.sourcePath, b, pr)
                                java.io.File(inst.sourcePath).nameWithoutExtension + " · " + (own ?: "GM $pr")
                            } else {
                                SoundFontCatalog.findByBankProgram(b, pr).displayName(language)
                            }
                        }
                        inst.backend == DeviceBackend.BUILTIN_WAVETABLE_AAP || inst.backend == DeviceBackend.BUILTIN_INSTRUMENT ->
                            matchedSynthPreset.displayName(language)
                        else -> inst.displayName
                    }
                    val instMeta = DeviceCardMeta(
                        slotIndex = inst.slotIndex,
                        displayName = instNoteTitle,
                        bypassed = inst.bypassed,
                        isChecked = instChecked,
                        canRemove = inst.backend == DeviceBackend.REMOTE_AAP_PLUGIN,
                        userNote = instUserNote,
                        doubleTapAction = pluginDoubleTapAction,
                        onEditNote = { editingNoteTarget = Triple(instNoteKey, instNoteTitle, inst) },
                        onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                        onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                        onRemove = { onRemoveDevice(inst.slotIndex) }
                    )
                    val unifiedSynthHeader: @Composable () -> Unit = {
                        UnifiedPresetHeaderBar(
                            presetName = matchedSynthPreset.displayName(language),
                            badgeText = "${matchedSynthIdx + 1}/${allSynthPresets.size}",
                            accent = Color(matchedSynthPreset.accentHex),
                            onPrev = {
                                onSelectSynthPreset(allSynthPresets[(matchedSynthIdx - 1 + allSynthPresets.size) % allSynthPresets.size])
                            },
                            onNext = {
                                onSelectSynthPreset(allSynthPresets[(matchedSynthIdx + 1) % allSynthPresets.size])
                            },
                            onOpenMenu = { showSynthPresetBrowser = true }
                        )
                    }

                    val isExtInst = inst.backend == DeviceBackend.LOCAL_CLAP_PLUGIN ||
                        inst.backend == DeviceBackend.REMOTE_LAN_BRIDGE ||
                        inst.backend == DeviceBackend.REMOTE_AAP_PLUGIN
                    val instRowModifier = if (useVerticalRack) {
                        if (isExtInst) {
                            Modifier.fillMaxWidth().wrapContentHeight()
                        } else {
                            Modifier
                                .fillMaxWidth()
                                .height(216.dp)
                                .horizontalScroll(rememberScrollState())
                        }
                    } else {
                        Modifier.fillMaxHeight()
                    }
                    Box(modifier = instRowModifier) {
                    CompositionLocalProvider(LocalDeviceCardMeta provides instMeta) {
                    when {
                        isRealSoundFont -> {
                            val sfBank = inst.parameters.firstOrNull { it.id == 0 }?.value?.toInt() ?: 0
                            val sfProg = inst.parameters.firstOrNull { it.id == 1 }?.value?.toInt() ?: 0
                            val sfAccent = Color(SoundFontCatalog.findByBankProgram(sfBank, sfProg).accentHex)
                            var sfMenuExpanded by remember(inst.slotIndex) { mutableStateOf(false) }
                            val latestSfDbl by rememberUpdatedState(pluginDoubleTapAction)
                            val latestSfToggleChecked by rememberUpdatedState(instMeta.onToggleChecked)
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .width(500.dp)
                                    .pointerInput(inst.slotIndex) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                val ev = awaitPointerEvent(PointerEventPass.Initial)
                                                if (ev.type == PointerEventType.Press && ev.buttons.isSecondaryPressed) {
                                                    ev.changes.forEach { it.consume() }
                                                    sfMenuExpanded = true
                                                }
                                            }
                                        }
                                    }
                                    .pointerInput(inst.slotIndex) {
                                        detectTapGestures(onDoubleTap = {
                                            when (latestSfDbl) {
                                                ClipDoubleTapAction.TOGGLE_SELECT -> latestSfToggleChecked()
                                                ClipDoubleTapAction.CONTEXT_MENU,
                                                ClipDoubleTapAction.OPEN_PIANO_ROLL -> sfMenuExpanded = true
                                            }
                                        })
                                    }
                            ) {
                                SoundFontDeviceCard(
                                    device = inst,
                                    language = language,
                                    isChecked = instChecked,
                                    onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                                    onParamChange = { id, v -> onParameterChange(inst.slotIndex, id, v) },
                                    onSelectSoundFontPreset = onSelectSoundFontPreset,
                                    onOpenPresetBrowser = { showSoundFontPresetBrowser = true },
                                    onAuditionNote = onTriggerAuditionNote
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(start = 184.dp, top = 11.dp)
                                ) {
                                    DeviceNoteHeaderChip(
                                        hasNote = !instUserNote.isNullOrBlank(),
                                        accent = sfAccent,
                                        onClick = instMeta.onEditNote
                                    )
                                }
                                if (!instUserNote.isNullOrBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .fillMaxWidth()
                                            .padding(start = 10.dp, end = 10.dp, top = 36.dp)
                                    ) {
                                        DeviceNoteBanner(
                                            userNote = instUserNote,
                                            accent = sfAccent,
                                            elevatedBackdrop = true,
                                            onClick = instMeta.onEditNote
                                        )
                                    }
                                }
                                DeviceCardContextMenu(
                                    expanded = sfMenuExpanded,
                                    meta = instMeta,
                                    accent = sfAccent,
                                    onDismiss = { sfMenuExpanded = false }
                                )
                            }
                        }
                        inst.backend == DeviceBackend.BUILTIN_WAVETABLE_AAP -> {
                            IridesWaveSynthDeviceCard(
                                device = inst,
                                previewWave = wavetablePreview,
                                isChecked = instChecked,
                                presetNameLabel = matchedSynthPreset.displayName(language),
                                presetHeaderSlot = unifiedSynthHeader,
                                onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                                onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                                onParamChange = { id, v -> onParameterChange(inst.slotIndex, id, v) }
                            )
                        }
                        inst.backend == DeviceBackend.BUILTIN_INSTRUMENT -> {
                            when (inst.pluginId) {
                                DemoProjectFactory.BUILTIN_PIANO_PLUGIN_ID -> GrandPianoDeviceCard(
                                    device = inst,
                                    isChecked = instChecked,
                                    presetHeaderSlot = unifiedSynthHeader,
                                    onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                                    onParamChange = { id, v -> onParameterChange(inst.slotIndex, id, v) }
                                )
                                DemoProjectFactory.BUILTIN_DRUMS_PLUGIN_ID -> StudioDrumKitDeviceCard(
                                    device = inst,
                                    isChecked = instChecked,
                                    presetHeaderSlot = unifiedSynthHeader,
                                    onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                                    onParamChange = { id, v -> onParameterChange(inst.slotIndex, id, v) },
                                    onPadHit = onTriggerAuditionNote
                                )
                                DemoProjectFactory.BUILTIN_ORCHESTRA_PLUGIN_ID -> OrchestraDeviceCard(
                                    device = inst,
                                    isChecked = instChecked,
                                    presetHeaderSlot = unifiedSynthHeader,
                                    onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                                    onParamChange = { id, v -> onParameterChange(inst.slotIndex, id, v) }
                                )
                                DemoProjectFactory.BUILTIN_FM_PLUGIN_ID -> FmSynthDeviceCard(
                                    device = inst,
                                    isChecked = instChecked,
                                    presetHeaderSlot = unifiedSynthHeader,
                                    onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                                    onParamChange = { id, v -> onParameterChange(inst.slotIndex, id, v) }
                                )
                                DemoProjectFactory.BUILTIN_GUITAR_PLUGIN_ID -> GuitarPluckDeviceCard(
                                    device = inst,
                                    isChecked = instChecked,
                                    presetHeaderSlot = unifiedSynthHeader,
                                    onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                                    onParamChange = { id, v -> onParameterChange(inst.slotIndex, id, v) }
                                )
                                DemoProjectFactory.BUILTIN_KEYS_PLUGIN_ID -> VintageKeysDeviceCard(
                                    device = inst,
                                    isChecked = instChecked,
                                    presetHeaderSlot = unifiedSynthHeader,
                                    onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                                    onParamChange = { id, v -> onParameterChange(inst.slotIndex, id, v) }
                                )
                                DemoProjectFactory.BUILTIN_WORLD_PLUGIN_ID -> WorldEthnicDeviceCard(
                                    device = inst,
                                    isChecked = instChecked,
                                    presetHeaderSlot = unifiedSynthHeader,
                                    onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                                    onParamChange = { id, v -> onParameterChange(inst.slotIndex, id, v) }
                                )
                                DemoProjectFactory.BUILTIN_SUB808_PLUGIN_ID -> Sub808BassDeviceCard(
                                    device = inst,
                                    isChecked = instChecked,
                                    presetHeaderSlot = unifiedSynthHeader,
                                    onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                                    onParamChange = { id, v -> onParameterChange(inst.slotIndex, id, v) }
                                )
                                else -> ChoirPadDeviceCard(
                                    device = inst,
                                    isChecked = instChecked,
                                    presetHeaderSlot = unifiedSynthHeader,
                                    onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                                    onParamChange = { id, v -> onParameterChange(inst.slotIndex, id, v) }
                                )
                            }
                        }
                        inst.backend == DeviceBackend.OPENUTAU_VOCAL -> {
                            OpenUtauVocalDeviceCard(
                                device = inst,
                                language = language,
                                voicebanks = vocalVoicebanks,
                                isChecked = instChecked,
                                onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                                onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                                onSelectVoicebank = onSelectVocalVoicebank,
                                onImportVoicebank = onImportVocalVoicebank,
                                onOpenDiffSingerHub = onOpenDiffSingerHub,
                                onParamChange = { id, v -> onParameterChange(inst.slotIndex, id, v) }
                            )
                        }
                        inst.backend == DeviceBackend.LOCAL_CLAP_PLUGIN ||
                            inst.backend == DeviceBackend.REMOTE_LAN_BRIDGE ||
                            inst.backend == DeviceBackend.REMOTE_AAP_PLUGIN -> {
                            DynamicExternalPluginCard(
                                device = inst,
                                language = language,
                                trackKey = track.trackUid,
                                isChecked = instChecked,
                                onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                                onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                                onParamChange = { id, v -> onParameterChange(inst.slotIndex, id, v) },
                                onOpenRemoteGui = { onOpenRemoteBridgeGui(inst.slotIndex) },
                                onRemove = { onRemoveDevice(inst.slotIndex) },
                                autoEmbedAapGuiInRack = autoEmbedAapGuiInRack,
                                canShowEmbeddedAapGui = effectiveCanShowEmbeddedAapGui,
                                rackViewportWidthDp = rackViewportWidthDp,
                                verticalRack = useVerticalRack,
                                rackViewportClipInWindow = rackViewportClipInWindow,
                                aapGuiRefreshKey = aapGuiRefreshKey,
                                aapPresets = aapPresetsBySlot[inst.slotIndex].orEmpty(),
                                guiTarget = if (inst.backend == DeviceBackend.REMOTE_AAP_PLUGIN) getAapGuiTarget(inst.slotIndex) else null,
                                onRequestLoadPresets = { onRequestLoadAapPresets(inst.slotIndex) },
                                onSelectPreset = { presetIdx -> onSelectAapPreset(inst.slotIndex, presetIdx) },
                                onOpenPresetBrowser = { activeAapPresetBrowserSlot = inst.slotIndex },
                                onReloadKeepParams = { onReloadAapKeepParams(inst.slotIndex) },
                                onLaunchExternalActivity = { onLaunchAapExternalActivity(inst.slotIndex) }
                            )
                        }
                        else -> {
                            RemoteAapDeviceCard(
                                device = inst,
                                isChecked = instChecked,
                                onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                                onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                                onRemove = { onRemoveDevice(inst.slotIndex) }
                            )
                        }
                    }
                    }
                    }
                }

                // 2. Reorderable Insert Audio FX Chain (left-to-right = exact DSP execution order!)
                fxDevices.forEachIndexed { fxIdx, device ->
                    val isDragging = draggingFxIndex == fxIdx
                    val isDropTarget = draggingFxTargetIndex == fxIdx && draggingFxIndex != null && draggingFxIndex != fxIdx
                    val devChecked = device.slotIndex in activeCheckedSlots
                    val fxNoteKey = remember(device) { deviceNoteKey(device) }
                    val fxUserNote = remember(pluginNotes, device, fxNoteKey) { resolveDeviceNote(pluginNotes, device) }
                    val fxMeta = DeviceCardMeta(
                        slotIndex = device.slotIndex,
                        displayName = device.displayName,
                        bypassed = device.bypassed,
                        isChecked = devChecked,
                        canRemove = true,
                        userNote = fxUserNote,
                        doubleTapAction = pluginDoubleTapAction,
                        onEditNote = { editingNoteTarget = Triple(fxNoteKey, device.displayName, device) },
                        onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                        onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                        onRemove = { onRemoveDevice(device.slotIndex) }
                    )
                    val dragHeaderMod = Modifier.pointerInput(device.slotIndex, fxIdx, useVerticalRack) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                draggingFxIndex = fxIdx
                                draggingFxTargetIndex = fxIdx
                                draggingFxOffsetX = 0f
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                val from = draggingFxIndex ?: return@detectDragGesturesAfterLongPress
                                draggingFxOffsetX += if (useVerticalRack) dragAmount.y else dragAmount.x
                                val stepPx = if (useVerticalRack) approxFxCardHeightPx else approxFxCardWidthPx
                                val deltaSlots = (draggingFxOffsetX / stepPx).roundToInt()
                                draggingFxTargetIndex = (from + deltaSlots)
                                    .coerceIn(0, (latestFxCount - 1).coerceAtLeast(0))
                            },
                            onDragEnd = {
                                val from = draggingFxIndex
                                val to = draggingFxTargetIndex
                                draggingFxIndex = null
                                draggingFxTargetIndex = null
                                draggingFxOffsetX = 0f
                                if (from != null && to != null && from != to) {
                                    latestReorderCb(from, to)
                                }
                            },
                            onDragCancel = {
                                draggingFxIndex = null
                                draggingFxTargetIndex = null
                                draggingFxOffsetX = 0f
                            }
                        )
                    }

                    val isExtFx = device.backend == DeviceBackend.LOCAL_CLAP_PLUGIN ||
                        device.backend == DeviceBackend.REMOTE_LAN_BRIDGE ||
                        device.backend == DeviceBackend.REMOTE_AAP_PLUGIN
                    Box(
                        modifier = (if (useVerticalRack) {
                            if (isExtFx) {
                                Modifier.fillMaxWidth().wrapContentHeight()
                            } else {
                                Modifier
                                    .fillMaxWidth()
                                    .height(216.dp)
                                    .horizontalScroll(rememberScrollState())
                            }
                        } else {
                            Modifier.fillMaxHeight()
                        })
                            .zIndex(if (isDragging) 10f else 0f)
                            .graphicsLayer {
                                if (useVerticalRack) {
                                    translationY = if (isDragging) draggingFxOffsetX else 0f
                                } else {
                                    translationX = if (isDragging) draggingFxOffsetX else 0f
                                }
                                scaleX = if (isDragging) 1.03f else 1f
                                scaleY = if (isDragging) 1.03f else 1f
                                alpha = if (isDragging) 0.92f else 1f
                            }
                            .border(
                                width = if (isDropTarget || isDragging || devChecked) 1.6.dp else 0.dp,
                                color = if (isDropTarget || isDragging || devChecked) p.accentPrimary else Color.Transparent,
                                shape = StudioRoundedShape(16.dp)
                            )
                    ) {
                        CompositionLocalProvider(LocalDeviceCardMeta provides fxMeta) {
                        when {
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_FILTER_PLUGIN_ID -> {
                                StudioFilterDeviceCard(
                                    device = device,
                                    isChecked = devChecked,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_EQ3_PLUGIN_ID -> {
                                ParametricEq3DeviceCard(
                                    device = device,
                                    isChecked = devChecked,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_COMP_PLUGIN_ID -> {
                                StudioCompDeviceCard(
                                    device = device,
                                    isChecked = devChecked,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_CHORUS_PLUGIN_ID -> {
                                ChorusEnsembleDeviceCard(
                                    device = device,
                                    isChecked = devChecked,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_DRIVE_PLUGIN_ID -> {
                                TubeOverdriveDeviceCard(
                                    device = device,
                                    isChecked = devChecked,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_REVERB_PLUGIN_ID -> {
                                HallReverbDeviceCard(
                                    device = device,
                                    isChecked = devChecked,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX -> {
                                StereoDelayDeviceCard(
                                    device = device,
                                    isChecked = devChecked,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.LOCAL_CLAP_PLUGIN ||
                                device.backend == DeviceBackend.REMOTE_LAN_BRIDGE ||
                                device.backend == DeviceBackend.REMOTE_AAP_PLUGIN -> {
                                DynamicExternalPluginCard(
                                    device = device,
                                    language = language,
                                    trackKey = track.trackUid,
                                    isChecked = devChecked,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onOpenRemoteGui = { onOpenRemoteBridgeGui(device.slotIndex) },
                                    onRemove = { onRemoveDevice(device.slotIndex) },
                                    autoEmbedAapGuiInRack = autoEmbedAapGuiInRack,
                                    canShowEmbeddedAapGui = effectiveCanShowEmbeddedAapGui,
                                    rackViewportWidthDp = rackViewportWidthDp,
                                    verticalRack = useVerticalRack,
                                    rackViewportClipInWindow = rackViewportClipInWindow,
                                    aapGuiRefreshKey = aapGuiRefreshKey,
                                    aapPresets = aapPresetsBySlot[device.slotIndex].orEmpty(),
                                    guiTarget = if (device.backend == DeviceBackend.REMOTE_AAP_PLUGIN) getAapGuiTarget(device.slotIndex) else null,
                                    onRequestLoadPresets = { onRequestLoadAapPresets(device.slotIndex) },
                                    onSelectPreset = { presetIdx -> onSelectAapPreset(device.slotIndex, presetIdx) },
                                    onOpenPresetBrowser = { activeAapPresetBrowserSlot = device.slotIndex },
                                    onReloadKeepParams = { onReloadAapKeepParams(device.slotIndex) },
                                    onLaunchExternalActivity = { onLaunchAapExternalActivity(device.slotIndex) }
                                )
                            }
                            else -> {
                                RemoteAapDeviceCard(
                                    device = device,
                                    isChecked = devChecked,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                        }
                        }
                    }
                }

                // + Add FX / AAP Device Tile
                Box {
                    val addShape = StudioRoundedShape(16.dp)
                    if (useVerticalRack) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .clip(addShape)
                                .background(p.bgPanel)
                                .glassBorder(addShape)
                                .clickable { addFxMenuOpen = true },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, tint = p.accentSecondary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("FX / AAP", color = p.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .width(82.dp)
                                .clip(addShape)
                                .background(p.bgPanel)
                                .glassBorder(addShape)
                                .clickable { addFxMenuOpen = true },
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, tint = p.accentSecondary, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.height(3.dp))
                            Text("FX / AAP", color = p.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                        }
                    }

                    StudioDropdownMenu(expanded = addFxMenuOpen, onDismissRequest = { addFxMenuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(s.fxFilterTitle, color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.Tune, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_FILTER_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(s.fxEq3Title, color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.Equalizer, null, tint = p.accentSecondary, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_EQ3_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(s.fxCompTitle, color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.Compress, null, tint = p.accentAmber, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_COMP_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(s.fxChorusTitle, color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.BlurOn, null, tint = p.accentPlay, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_CHORUS_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(s.fxDriveTitle, color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.Whatshot, null, tint = p.accentArm, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_DRIVE_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(s.fxReverbTitle, color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.Waves, null, tint = p.accentPlay, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_REVERB_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(s.fxDelayTitle, color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.GraphicEq, null, tint = p.accentSecondary, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_DELAY_PLUGIN_ID) }
                        )
                        HorizontalDivider(color = p.borderHairline)
                        DropdownMenuItem(
                            text = { Text(s.addAapPlugin, color = p.accentAmber, fontSize = 12.sp, fontWeight = FontWeight.Medium) },
                            leadingIcon = { Icon(Icons.Default.Extension, null, tint = p.accentAmber, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddAapClick() }
                        )
                    }
                }
            }
            if (useVerticalRack) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(10.dp)
                        .verticalScroll(verticalScrollState, enabled = draggingFxIndex == null),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    renderRackChildren()
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(10.dp)
                        .horizontalScroll(scrollState, enabled = draggingFxIndex == null),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    renderRackChildren()
                }
            }
            }
        }

        // Floating Bottom Multi-Select Action Overlay (pops up from below, covers cleanly without squeezing cards!)
        val overlayDur = StudioMotion.durationMs(220, animSpeed)
        AnimatedVisibility(
            visible = activeCheckedSlots.isNotEmpty(),
            enter = slideInVertically(
                initialOffsetY = { it + 24 },
                animationSpec = tween(overlayDur, easing = FastOutSlowInEasing)
            ) + fadeIn(tween(overlayDur)),
            exit = slideOutVertically(
                targetOffsetY = { it + 24 },
                animationSpec = tween(overlayDur, easing = FastOutSlowInEasing)
            ) + fadeOut(tween((overlayDur * 0.8f).toInt().coerceAtLeast(1))),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp)
                .zIndex(20f)
        ) {
            val checkedDevs = track.devices.filter { it.slotIndex in activeCheckedSlots }
            val anyActive = checkedDevs.any { !it.bypassed }
            val deletableSlots = checkedDevs.filterNot { it.isInstrument && it.backend != DeviceBackend.REMOTE_AAP_PLUGIN }
                .map { it.slotIndex }
                .toSet()
            val barShape = StudioRoundedShape(18.dp)
            Row(
                modifier = Modifier
                    .shadow(20.dp, barShape, ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(barShape)
                    .background(p.bgElevated.copy(alpha = 0.96f))
                    .glassBorder(barShape)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = p.accentPrimary, modifier = Modifier.size(15.dp))
                Text(
                    text = s.deviceBatchSelected(activeCheckedSlots.size),
                    color = p.textPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier
                        .clip(StudioRoundedShape(12.dp))
                        .background(if (anyActive) p.accentAmber.copy(alpha = 0.22f) else p.accentPlay.copy(alpha = 0.22f))
                        .clickable {
                            onSetDevicesBypassed(activeCheckedSlots, anyActive)
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        Icons.Default.PowerSettingsNew,
                        contentDescription = null,
                        tint = if (anyActive) p.accentAmber else p.accentPlay,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = if (anyActive) s.deviceBypass else s.deviceActive,
                        color = if (anyActive) p.accentAmber else p.accentPlay,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (deletableSlots.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .clip(StudioRoundedShape(12.dp))
                            .background(p.accentArm.copy(alpha = 0.18f))
                            .clickable {
                                onRemoveDevicesBatch(deletableSlots)
                                checkedSlots = checkedSlots - deletableSlots
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.DeleteOutline, null, tint = p.accentArm, modifier = Modifier.size(13.dp))
                        Text(s.menuDelete, color = p.accentArm, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                IconToolButton(width = 22.dp, height = 22.dp, onClick = { checkedSlots = emptySet() }) { fg ->
                    Icon(Icons.Default.Close, contentDescription = s.close, tint = fg, modifier = Modifier.size(13.dp))
                }
            }
        }

        if (isResourceDropTarget) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 6.dp)
                    .clip(StudioRoundedShape(12.dp))
                    .background(p.accentPrimary.copy(alpha = 0.94f))
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(
                    text = s.deviceDropHint,
                    color = p.onAccent,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }

    if (showSynthPresetBrowser && instrumentDevice != null) {
        val activeSynth = SynthPresetCatalog.findMatchingPreset(instrumentDevice)
        SynthPresetBrowserDialog(
            language = language,
            activePresetId = activeSynth.id,
            previewPlayingPresetKey = previewPlayingPresetKey,
            previewLoadingPresetKey = previewLoadingPresetKey,
            onPreviewPreset = onPreviewSynthPreset,
            onSelectPreset = onSelectSynthPreset,
            onDismiss = { showSynthPresetBrowser = false }
        )
    }

    if (showSoundFontPresetBrowser && instrumentDevice != null) {
        val curBank = instrumentDevice.parameters.firstOrNull { it.id == 0 }?.value?.toInt() ?: 0
        val curProg = instrumentDevice.parameters.firstOrNull { it.id == 1 }?.value?.toInt() ?: 0
        val importedPresets = if (instrumentDevice.sourcePath.isNotBlank()) {
            com.irideswave.model.SoundFontFileReader.presetsFor(instrumentDevice.sourcePath)
        } else emptyList()
        val activeSf = SoundFontCatalog.findByBankProgram(curBank, curProg)
        SoundFontPresetBrowserDialog(
            language = language,
            activePresetId = activeSf.id,
            previewPlayingPresetKey = previewPlayingPresetKey,
            previewLoadingPresetKey = previewLoadingPresetKey,
            onPreviewPreset = onPreviewSoundFontPreset,
            onSelectPreset = onSelectSoundFontPreset,
            onDismiss = { showSoundFontPresetBrowser = false },
            importedBankName = if (importedPresets.isNotEmpty()) java.io.File(instrumentDevice.sourcePath).nameWithoutExtension else null,
            importedPresets = importedPresets,
            activeImportedBank = curBank,
            activeImportedProgram = curProg,
            onSelectImportedPreset = { preset -> onSelectImportedSoundFontPreset(preset.bank, preset.program) },
            onPreviewImportedPreset = if (importedPresets.isNotEmpty()) {
                { preset -> onPreviewImportedSoundFontPreset(instrumentDevice.sourcePath, preset.bank, preset.program) }
            } else null,
            importedPath = instrumentDevice.sourcePath
        )
    }

    activeAapPresetBrowserSlot?.let { browserSlot ->
        val browserDevice = track.devices.firstOrNull {
            it.slotIndex == browserSlot && it.backend == DeviceBackend.REMOTE_AAP_PLUGIN
        }
        if (browserDevice == null) {
            LaunchedEffect(browserSlot) {
                activeAapPresetBrowserSlot = null
                onStopAapPresetPreview()
            }
        } else {
            val browserPresets = aapPresetsBySlot[browserSlot].orEmpty()
            val auditioningPresetIndex = remember(
                auditioningAapPresetKey,
                track.index,
                track.trackUid,
                browserSlot,
                browserDevice.pluginId
            ) {
                val key = auditioningAapPresetKey ?: return@remember null
                val prefixes = listOf(
                    "aap_${track.index}_${browserSlot}_",
                    "aap_preset_${track.index}_${browserSlot}_",
                    "${track.index}_${browserSlot}_",
                    "aap_${track.trackUid}_${browserSlot}_",
                    "${track.trackUid}_${browserSlot}_",
                    "aap_${browserSlot}_",
                    "aap_preset_${browserSlot}_",
                    "${browserSlot}_",
                    "${track.index}:${browserSlot}:",
                    "${browserSlot}:",
                    "aap_${track.index}_${browserSlot}_${browserDevice.pluginId}_",
                    "${track.index}_${browserSlot}_${browserDevice.pluginId}_",
                    "${track.index}_${browserSlot}_${browserDevice.pluginId}:"
                )
                prefixes.firstNotNullOfOrNull { prefix ->
                    if (key.startsWith(prefix)) key.removePrefix(prefix).toIntOrNull() else null
                } ?: key.toIntOrNull()
            }
            AapPresetBrowserDialog(
                pluginName = browserDevice.displayName,
                language = language,
                presets = browserPresets,
                activePresetIndex = browserDevice.aapPresetIndex,
                canAudition = browserDevice.isInstrument,
                auditioningPresetIndex = auditioningPresetIndex,
                onPreviewPreset = { presetIdx -> onPreviewAapPreset(browserSlot, presetIdx) },
                onSelectPreset = { presetIdx -> onSelectAapPreset(browserSlot, presetIdx) },
                onDismiss = {
                    onStopAapPresetPreview()
                    activeAapPresetBrowserSlot = null
                }
            )
        }
    }

    editingNoteTarget?.let { (noteKey, targetName, targetDevice) ->
        PluginNoteEditorDialog(
            targetName = targetName,
            initialNote = resolveDeviceNote(pluginNotes, targetDevice).orEmpty(),
            onSave = { text ->
                onSavePluginNote(noteKey, text)
                editingNoteTarget = null
            },
            onClear = {
                onSavePluginNote(noteKey, "")
                val canonical = PluginNoteKeys.forDevice(targetDevice)
                if (canonical != noteKey && !pluginNotes[canonical].isNullOrBlank()) {
                    onSavePluginNote(canonical, "")
                }
                editingNoteTarget = null
            },
            onDismiss = { editingNoteTarget = null }
        )
    }
}

private data class DeviceCardMeta(
    val slotIndex: Int = -1,
    val displayName: String = "",
    val bypassed: Boolean = false,
    val isChecked: Boolean = false,
    val canRemove: Boolean = false,
    val userNote: String? = null,
    val doubleTapAction: ClipDoubleTapAction = ClipDoubleTapAction.TOGGLE_SELECT,
    val onEditNote: () -> Unit = {},
    val onToggleBypass: () -> Unit = {},
    val onToggleChecked: () -> Unit = {},
    val onRemove: () -> Unit = {}
)

private val LocalDeviceCardMeta = compositionLocalOf { DeviceCardMeta() }

private fun deviceNoteKey(device: DeviceModel): String = when {
    device.backend == DeviceBackend.OPENUTAU_VOCAL && device.packageName.isNotBlank() ->
        PluginNoteKeys.forVoicebank(device.packageName)
    device.backend == DeviceBackend.BUILTIN_WAVETABLE_AAP ||
        (device.backend == DeviceBackend.BUILTIN_INSTRUMENT && device.pluginId != DemoProjectFactory.BUILTIN_SOUNDFONT_PLUGIN_ID) ->
        PluginNoteKeys.forSynthPreset(SynthPresetCatalog.findMatchingPreset(device).id)
    else -> PluginNoteKeys.forDevice(device)
}

private fun resolveDeviceNote(notes: Map<String, String>, device: DeviceModel): String? {
    if (notes.isEmpty()) return null
    val primary = deviceNoteKey(device)
    notes[primary]?.takeIf { it.isNotBlank() }?.let { return it }
    return PluginNoteKeys.resolveForDevice(notes, device)
}

@Composable
private fun DeviceHeaderRow(
    accent: Color,
    dragModifier: Modifier = Modifier,
    rowModifier: Modifier = Modifier,
    bannerPadding: PaddingValues = PaddingValues(top = 3.dp),
    leading: @Composable RowScope.() -> Unit,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    val meta = LocalDeviceCardMeta.current
    var menuExpanded by remember(meta.slotIndex) { mutableStateOf(false) }
    val latestDblAction by rememberUpdatedState(meta.doubleTapAction)
    val latestToggleChecked by rememberUpdatedState(meta.onToggleChecked)

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(rowModifier)
                    .pointerInput(meta.slotIndex) {
                        awaitPointerEventScope {
                            while (true) {
                                val ev = awaitPointerEvent(PointerEventPass.Initial)
                                if (ev.type == PointerEventType.Press && ev.buttons.isSecondaryPressed) {
                                    ev.changes.forEach { it.consume() }
                                    menuExpanded = true
                                }
                            }
                        }
                    }
                    .pointerInput(meta.slotIndex) {
                        detectTapGestures(onDoubleTap = {
                            when (latestDblAction) {
                                ClipDoubleTapAction.TOGGLE_SELECT -> latestToggleChecked()
                                ClipDoubleTapAction.CONTEXT_MENU,
                                ClipDoubleTapAction.OPEN_PIANO_ROLL -> menuExpanded = true
                            }
                        })
                    }
                    .then(dragModifier),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    content = leading
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    DeviceNoteHeaderChip(
                        hasNote = !meta.userNote.isNullOrBlank(),
                        accent = accent,
                        onClick = meta.onEditNote
                    )
                    trailing()
                }
            }

            DeviceCardContextMenu(
                expanded = menuExpanded,
                meta = meta,
                accent = accent,
                onDismiss = { menuExpanded = false }
            )
        }

        if (!meta.userNote.isNullOrBlank()) {
            Box(modifier = Modifier.fillMaxWidth().padding(bannerPadding)) {
                DeviceNoteBanner(
                    userNote = meta.userNote,
                    accent = accent,
                    onClick = meta.onEditNote
                )
            }
        }
    }
}

@Composable
private fun DeviceNoteHeaderChip(
    hasNote: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(StudioRoundedShape(7.dp))
            .background(if (hasNote) accent.copy(alpha = 0.22f) else p.bgSurface.copy(alpha = 0.72f))
            .border(
                width = if (hasNote) 0.75.dp else 0.dp,
                color = if (hasNote) accent.copy(alpha = 0.55f) else Color.Transparent,
                shape = StudioRoundedShape(7.dp)
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (hasNote) Icons.Default.StickyNote2 else Icons.Default.EditNote,
            contentDescription = s.pluginNoteEdit,
            tint = if (hasNote) accent else p.textMuted,
            modifier = Modifier.size(12.dp)
        )
    }
}

@Composable
private fun DeviceNoteBanner(
    userNote: String,
    accent: Color,
    elevatedBackdrop: Boolean = false,
    onClick: () -> Unit
) {
    val p = LocalStudioPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(StudioRoundedShape(7.dp))
            .background(if (elevatedBackdrop) p.bgElevated.copy(alpha = 0.90f) else accent.copy(alpha = 0.12f))
            .border(
                width = 0.6.dp,
                color = accent.copy(alpha = if (elevatedBackdrop) 0.45f else 0.28f),
                shape = StudioRoundedShape(7.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = Icons.Default.StickyNote2,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(10.dp)
        )
        Text(
            text = userNote,
            color = p.textPrimary,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun DeviceCardContextMenu(
    expanded: Boolean,
    meta: DeviceCardMeta,
    accent: Color,
    onDismiss: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    StudioDropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = {
                Text(
                    text = s.pluginNoteEdit,
                    color = if (!meta.userNote.isNullOrBlank()) accent else p.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = if (!meta.userNote.isNullOrBlank()) FontWeight.SemiBold else FontWeight.Normal
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.EditNote,
                    contentDescription = null,
                    tint = if (!meta.userNote.isNullOrBlank()) accent else p.textSecondary,
                    modifier = Modifier.size(15.dp)
                )
            },
            onClick = { onDismiss(); meta.onEditNote() }
        )
        DropdownMenuItem(
            text = {
                Text(
                    text = if (meta.bypassed) s.deviceActive else s.deviceBypass,
                    color = if (meta.bypassed) p.accentPlay else p.accentAmber,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.PowerSettingsNew,
                    contentDescription = null,
                    tint = if (meta.bypassed) p.accentPlay else p.accentAmber,
                    modifier = Modifier.size(15.dp)
                )
            },
            onClick = { onDismiss(); meta.onToggleBypass() }
        )
        DropdownMenuItem(
            text = {
                Text(
                    text = s.clipDoubleTapName(ClipDoubleTapAction.TOGGLE_SELECT),
                    color = if (meta.isChecked) p.accentPrimary else p.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = if (meta.isChecked) FontWeight.SemiBold else FontWeight.Normal
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = if (meta.isChecked) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (meta.isChecked) p.accentPrimary else p.textSecondary,
                    modifier = Modifier.size(15.dp)
                )
            },
            onClick = { onDismiss(); meta.onToggleChecked() }
        )
        if (meta.canRemove) {
            HorizontalDivider(color = p.borderHairline)
            DropdownMenuItem(
                text = { Text(s.menuDelete, color = p.accentArm, fontSize = 12.sp, fontWeight = FontWeight.Medium) },
                leadingIcon = { Icon(Icons.Default.DeleteOutline, null, tint = p.accentArm, modifier = Modifier.size(15.dp)) },
                onClick = { onDismiss(); meta.onRemove() }
            )
        }
    }
}

/**
 * Unified Circular Power Toggle matching StudioCheckBadge geometry:
 *  - Active: filled accent circle with crisp icon.
 *  - Bypassed: muted circular outline with dimmed icon — color-only feedback, zero text!
 */
@Composable
internal fun DevicePowerToggleButton(
    bypassed: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    val p = LocalStudioPalette.current
    Box(
        modifier = Modifier
            .size(15.dp)
            .clip(CircleShape)
            .background(if (bypassed) p.bgSurface.copy(alpha = 0.72f) else accent)
            .border(
                width = 1.dp,
                color = if (bypassed) p.textMuted.copy(alpha = 0.50f) else accent,
                shape = CircleShape
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Default.PowerSettingsNew,
            contentDescription = null,
            tint = if (bypassed) p.textMuted.copy(alpha = 0.75f) else p.onAccent,
            modifier = Modifier.size(10.dp)
        )
    }
}

// ============================================================================
// BUILT-IN INSTRUMENT CARDS (Copyright-Free Original C++ DSP Engines)
// ============================================================================

@Composable
private fun GrandPianoDeviceCard(
    device: DeviceModel,
    isChecked: Boolean,
    presetHeaderSlot: @Composable () -> Unit,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    onParamChange: (Int, Float) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val accent = Color(0xFFCBB590L)
    val cardShape = StudioRoundedShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(470.dp)
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .border(if (isChecked) 1.6.dp else 0.dp, if (isChecked) p.accentPrimary else Color.Transparent, cardShape)
            .glassBorder(cardShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        DeviceHeaderRow(
            accent = accent,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                Icon(Icons.Default.Piano, null, tint = accent, modifier = Modifier.size(14.dp))
                Text(s.synthTitle, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            },
            trailing = { presetHeaderSlot() }
        )

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Tone", paramById(1)?.value ?: 0.64f, 0f, 1f, 0.64f, accent, knobSize = 42.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Hammer", paramById(2)?.value ?: 0.55f, 0f, 1f, 0.55f, accent, knobSize = 42.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Reso", paramById(3)?.value ?: 0.46f, 0f, 1f, 0.46f, p.accentSecondary, knobSize = 42.dp, onValueChange = { onParamChange(3, it) })
            StudioKnob(s.paramRelease, paramById(4)?.value ?: 0.42f, 0f, 1f, 0.42f, p.accentPrimary, knobSize = 42.dp, onValueChange = { onParamChange(4, it) })
            StudioKnob("Stereo", paramById(5)?.value ?: 0.72f, 0f, 1f, 0.72f, p.accentPlay, knobSize = 42.dp, onValueChange = { onParamChange(5, it) })
        }
    }
}

@Composable
private fun StudioDrumKitDeviceCard(
    device: DeviceModel,
    isChecked: Boolean,
    presetHeaderSlot: @Composable () -> Unit,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    onParamChange: (Int, Float) -> Unit,
    onPadHit: (Int) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val accent = Color(0xFFC8929AL)
    val cardShape = StudioRoundedShape(16.dp)
    val pads = remember {
        listOf(
            "KICK" to 36, "SNARE" to 38, "CLAP" to 39, "RIM" to 37,
            "CH" to 42, "OH" to 46, "TOM" to 45, "CRASH" to 49
        )
    }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(560.dp)
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .border(if (isChecked) 1.6.dp else 0.dp, if (isChecked) p.accentPrimary else Color.Transparent, cardShape)
            .glassBorder(cardShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        DeviceHeaderRow(
            accent = accent,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                Icon(Icons.Default.GridView, null, tint = accent, modifier = Modifier.size(14.dp))
                Text(s.synthTitle, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            },
            trailing = { presetHeaderSlot() }
        )

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 2x4 Live Trigger Drum Pads
            Column(
                modifier = Modifier.width(226.dp).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                for (rowIdx in 0..1) {
                    Row(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        for (colIdx in 0..3) {
                            val (label, notePitch) = pads[rowIdx * 4 + colIdx]
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(StudioRoundedShape(9.dp))
                                    .background(accent.copy(alpha = 0.16f))
                                    .border(0.8.dp, accent.copy(alpha = 0.50f), StudioRoundedShape(9.dp))
                                    .clickable { onPadHit(notePitch) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(label, color = p.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val tuneVal = paramById(1)?.value ?: 0f
                StudioKnob("Tune", tuneVal, -1f, 1f, 0f, accent, valueText = "%+.0f".format(tuneVal * 12f), knobSize = 38.dp, onValueChange = { onParamChange(1, it) })
                StudioKnob("Punch", paramById(2)?.value ?: 0.62f, 0f, 1f, 0.62f, p.accentAmber, knobSize = 38.dp, onValueChange = { onParamChange(2, it) })
                StudioKnob("Decay", paramById(3)?.value ?: 0.55f, 0f, 1f, 0.55f, p.accentPrimary, knobSize = 38.dp, onValueChange = { onParamChange(3, it) })
                StudioKnob("Drive", paramById(4)?.value ?: 0.14f, 0f, 1f, 0.14f, p.accentArm, knobSize = 38.dp, onValueChange = { onParamChange(4, it) })
                StudioKnob("Room", paramById(5)?.value ?: 0.36f, 0f, 1f, 0.36f, p.accentPlay, knobSize = 38.dp, onValueChange = { onParamChange(5, it) })
            }
        }
    }
}

@Composable
private fun OrchestraDeviceCard(
    device: DeviceModel,
    isChecked: Boolean,
    presetHeaderSlot: @Composable () -> Unit,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    onParamChange: (Int, Float) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val accent = Color(0xFF88A89BL)
    val cardShape = StudioRoundedShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(480.dp)
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .border(if (isChecked) 1.6.dp else 0.dp, if (isChecked) p.accentPrimary else Color.Transparent, cardShape)
            .glassBorder(cardShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        DeviceHeaderRow(
            accent = accent,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                Icon(Icons.Default.MusicNote, null, tint = accent, modifier = Modifier.size(14.dp))
                Text(s.synthTitle, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            },
            trailing = { presetHeaderSlot() }
        )

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob(s.paramAttack, paramById(1)?.value ?: 0.38f, 0f, 1f, 0.38f, accent, knobSize = 42.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob(s.paramRelease, paramById(2)?.value ?: 0.52f, 0f, 1f, 0.52f, accent, knobSize = 42.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Bright", paramById(3)?.value ?: 0.58f, 0f, 1f, 0.58f, p.accentAmber, knobSize = 42.dp, onValueChange = { onParamChange(3, it) })
            StudioKnob("Vibrato", paramById(4)?.value ?: 0.35f, 0f, 1f, 0.35f, p.accentSecondary, knobSize = 42.dp, onValueChange = { onParamChange(4, it) })
            StudioKnob("Ensemble", paramById(5)?.value ?: 0.68f, 0f, 1f, 0.68f, p.accentPrimary, knobSize = 42.dp, onValueChange = { onParamChange(5, it) })
        }
    }
}

@Composable
private fun FmSynthDeviceCard(
    device: DeviceModel,
    isChecked: Boolean,
    presetHeaderSlot: @Composable () -> Unit,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    onParamChange: (Int, Float) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val accent = Color(0xFF7FA8B4L)
    val cardShape = StudioRoundedShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(470.dp)
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .border(if (isChecked) 1.6.dp else 0.dp, if (isChecked) p.accentPrimary else Color.Transparent, cardShape)
            .glassBorder(cardShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        DeviceHeaderRow(
            accent = accent,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                Icon(Icons.Default.GraphicEq, null, tint = accent, modifier = Modifier.size(14.dp))
                Text(s.synthTitle, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            },
            trailing = { presetHeaderSlot() }
        )

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Ratio", paramById(1)?.value ?: 0.25f, 0f, 1f, 0.25f, accent, knobSize = 42.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Index", paramById(2)?.value ?: 0.55f, 0f, 1f, 0.55f, p.accentAmber, knobSize = 42.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("ModDec", paramById(3)?.value ?: 0.42f, 0f, 1f, 0.42f, p.accentSecondary, knobSize = 42.dp, onValueChange = { onParamChange(3, it) })
            StudioKnob(s.paramCutoff, paramById(4)?.value ?: 0.78f, 0f, 1f, 0.78f, p.accentPrimary, knobSize = 42.dp, onValueChange = { onParamChange(4, it) })
            StudioKnob(s.paramRelease, paramById(5)?.value ?: 0.26f, 0f, 1f, 0.26f, p.accentPlay, knobSize = 42.dp, onValueChange = { onParamChange(5, it) })
        }
    }
}

@Composable
private fun ChoirPadDeviceCard(
    device: DeviceModel,
    isChecked: Boolean,
    presetHeaderSlot: @Composable () -> Unit,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    onParamChange: (Int, Float) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val accent = Color(0xFFA596C4L)
    val cardShape = StudioRoundedShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(460.dp)
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .border(if (isChecked) 1.6.dp else 0.dp, if (isChecked) p.accentPrimary else Color.Transparent, cardShape)
            .glassBorder(cardShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        DeviceHeaderRow(
            accent = accent,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                Icon(Icons.Default.AutoAwesome, null, tint = accent, modifier = Modifier.size(14.dp))
                Text(s.synthTitle, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            },
            trailing = { presetHeaderSlot() }
        )

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Vowel", paramById(1)?.value ?: 0.35f, 0f, 1f, 0.35f, accent, knobSize = 42.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Shimmer", paramById(2)?.value ?: 0.42f, 0f, 1f, 0.42f, p.accentSecondary, knobSize = 42.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob(s.paramDetune, paramById(3)?.value ?: 0.48f, 0f, 1f, 0.48f, p.accentPrimary, knobSize = 42.dp, onValueChange = { onParamChange(3, it) })
            StudioKnob(s.paramAttack, paramById(4)?.value ?: 0.48f, 0f, 1f, 0.48f, p.accentAmber, knobSize = 42.dp, onValueChange = { onParamChange(4, it) })
            StudioKnob(s.paramRelease, paramById(5)?.value ?: 0.64f, 0f, 1f, 0.64f, p.accentPlay, knobSize = 42.dp, onValueChange = { onParamChange(5, it) })
        }
    }
}

@Composable
private fun GuitarPluckDeviceCard(
    device: DeviceModel,
    isChecked: Boolean,
    presetHeaderSlot: @Composable () -> Unit,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    onParamChange: (Int, Float) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val accent = Color(0xFFC99B84L)
    val cardShape = StudioRoundedShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(480.dp)
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .border(if (isChecked) 1.6.dp else 0.dp, if (isChecked) p.accentPrimary else Color.Transparent, cardShape)
            .glassBorder(cardShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        DeviceHeaderRow(
            accent = accent,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                Icon(Icons.Default.MusicNote, null, tint = accent, modifier = Modifier.size(14.dp))
                Text(s.synthTitle, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            },
            trailing = { presetHeaderSlot() }
        )

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Tone", paramById(1)?.value ?: 0.68f, 0f, 1f, 0.68f, accent, knobSize = 42.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Pluck", paramById(2)?.value ?: 0.58f, 0f, 1f, 0.58f, p.accentAmber, knobSize = 42.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Sustain", paramById(3)?.value ?: 0.62f, 0f, 1f, 0.62f, p.accentSecondary, knobSize = 42.dp, onValueChange = { onParamChange(3, it) })
            StudioKnob("Body", paramById(4)?.value ?: 0.56f, 0f, 1f, 0.56f, p.accentPrimary, knobSize = 42.dp, onValueChange = { onParamChange(4, it) })
            StudioKnob("Stereo", paramById(5)?.value ?: 0.60f, 0f, 1f, 0.60f, p.accentPlay, knobSize = 42.dp, onValueChange = { onParamChange(5, it) })
        }
    }
}

@Composable
private fun VintageKeysDeviceCard(
    device: DeviceModel,
    isChecked: Boolean,
    presetHeaderSlot: @Composable () -> Unit,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    onParamChange: (Int, Float) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val accent = Color(0xFFD4A76AL)
    val cardShape = StudioRoundedShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(480.dp)
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .border(if (isChecked) 1.6.dp else 0.dp, if (isChecked) p.accentPrimary else Color.Transparent, cardShape)
            .glassBorder(cardShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        DeviceHeaderRow(
            accent = accent,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                Icon(Icons.Default.Piano, null, tint = accent, modifier = Modifier.size(14.dp))
                Text(s.synthTitle, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            },
            trailing = { presetHeaderSlot() }
        )

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Tine", paramById(1)?.value ?: 0.55f, 0f, 1f, 0.55f, accent, knobSize = 42.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Bark", paramById(2)?.value ?: 0.22f, 0f, 1f, 0.22f, p.accentAmber, knobSize = 42.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Rate", paramById(3)?.value ?: 0.38f, 0f, 1f, 0.38f, p.accentSecondary, knobSize = 42.dp, onValueChange = { onParamChange(3, it) })
            StudioKnob("Trem", paramById(4)?.value ?: 0.38f, 0f, 1f, 0.38f, p.accentPrimary, knobSize = 42.dp, onValueChange = { onParamChange(4, it) })
            StudioKnob(s.paramRelease, paramById(5)?.value ?: 0.40f, 0f, 1f, 0.40f, p.accentPlay, knobSize = 42.dp, onValueChange = { onParamChange(5, it) })
        }
    }
}

@Composable
private fun WorldEthnicDeviceCard(
    device: DeviceModel,
    isChecked: Boolean,
    presetHeaderSlot: @Composable () -> Unit,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    onParamChange: (Int, Float) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val accent = Color(0xFF7FA68EL)
    val cardShape = StudioRoundedShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(480.dp)
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .border(if (isChecked) 1.6.dp else 0.dp, if (isChecked) p.accentPrimary else Color.Transparent, cardShape)
            .glassBorder(cardShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        DeviceHeaderRow(
            accent = accent,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                Icon(Icons.Default.Spa, null, tint = accent, modifier = Modifier.size(14.dp))
                Text(s.synthTitle, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            },
            trailing = { presetHeaderSlot() }
        )

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Tone", paramById(1)?.value ?: 0.65f, 0f, 1f, 0.65f, accent, knobSize = 42.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Express", paramById(2)?.value ?: 0.52f, 0f, 1f, 0.52f, p.accentAmber, knobSize = 42.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Vibrato", paramById(3)?.value ?: 0.18f, 0f, 1f, 0.18f, p.accentSecondary, knobSize = 42.dp, onValueChange = { onParamChange(3, it) })
            StudioKnob("Body", paramById(4)?.value ?: 0.55f, 0f, 1f, 0.55f, p.accentPrimary, knobSize = 42.dp, onValueChange = { onParamChange(4, it) })
            StudioKnob(s.paramRelease, paramById(5)?.value ?: 0.74f, 0f, 1f, 0.74f, p.accentPlay, knobSize = 42.dp, onValueChange = { onParamChange(5, it) })
        }
    }
}

@Composable
private fun Sub808BassDeviceCard(
    device: DeviceModel,
    isChecked: Boolean,
    presetHeaderSlot: @Composable () -> Unit,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    onParamChange: (Int, Float) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val accent = Color(0xFFB87E8EL)
    val cardShape = StudioRoundedShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(480.dp)
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .border(if (isChecked) 1.6.dp else 0.dp, if (isChecked) p.accentPrimary else Color.Transparent, cardShape)
            .glassBorder(cardShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        DeviceHeaderRow(
            accent = accent,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                Icon(Icons.Default.Equalizer, null, tint = accent, modifier = Modifier.size(14.dp))
                Text(s.synthTitle, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            },
            trailing = { presetHeaderSlot() }
        )

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Punch", paramById(1)?.value ?: 0.68f, 0f, 1f, 0.68f, accent, knobSize = 42.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Drive", paramById(2)?.value ?: 0.36f, 0f, 1f, 0.36f, p.accentAmber, knobSize = 42.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Decay", paramById(3)?.value ?: 0.72f, 0f, 1f, 0.72f, p.accentSecondary, knobSize = 42.dp, onValueChange = { onParamChange(3, it) })
            StudioKnob(s.paramCutoff, paramById(4)?.value ?: 0.72f, 0f, 1f, 0.72f, p.accentPrimary, knobSize = 42.dp, onValueChange = { onParamChange(4, it) })
            StudioKnob("Glide", paramById(5)?.value ?: 0.24f, 0f, 1f, 0.24f, p.accentPlay, knobSize = 42.dp, onValueChange = { onParamChange(5, it) })
        }
    }
}

// ============================================================================
// BUILT-IN AUDIO EFFECT CARDS (7 Copyright-Free Stereo C++ DSP Processors)
// ============================================================================

@Composable
private fun ParametricEq3DeviceCard(
    device: DeviceModel,
    isChecked: Boolean,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    headerDragModifier: Modifier,
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val lowDb = paramById(0)?.value ?: 0f
    val midDb = paramById(1)?.value ?: 0f
    val midFreq = paramById(2)?.value ?: 0.48f
    val highDb = paramById(3)?.value ?: 0f
    val accent = Color(0xFF7FA8B4L)
    val cardShape = StudioRoundedShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(320.dp)
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DeviceHeaderRow(
            accent = accent,
            dragModifier = headerDragModifier,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                Icon(Icons.Default.DragIndicator, null, tint = p.textMuted, modifier = Modifier.size(13.dp))
                Text(s.fxEq3Title, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            },
            trailing = {
                IconToolButton(width = 20.dp, height = 20.dp, onClick = onRemove) { fg ->
                    Icon(Icons.Default.Close, null, tint = fg, modifier = Modifier.size(12.dp))
                }
            }
        )

        // Live 3-Band EQ Response Curve
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(StudioRoundedShape(10.dp))
                .background(p.bgDeepest)
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val midY = size.height * 0.5f
                drawLine(p.borderHairline, Offset(0f, midY), Offset(size.width, midY), strokeWidth = 1f)
                val path = Path()
                val steps = 48
                val midPos = 0.22f + midFreq * 0.56f
                for (i in 0..steps) {
                    val xNorm = i.toFloat() / steps
                    val lowShape = 1f / (1f + exp(((xNorm - 0.22f) * 14f).toDouble()).toFloat())
                    val highShape = 1f / (1f + exp((-(xNorm - 0.78f) * 14f).toDouble()).toFloat())
                    val midDist = xNorm - midPos
                    val midShape = exp((-(midDist * midDist) * 32.0)).toFloat()
                    val db = (lowDb * lowShape + midDb * midShape + highDb * highShape).coerceIn(-14f, 14f)
                    val x = xNorm * size.width
                    val y = midY - (db / 14f) * (size.height * 0.45f)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, accent, style = Stroke(width = 2.dp.toPx()))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val midHz = (220.0 * 25.0.pow(midFreq.toDouble())).toInt()
            val midText = if (midHz >= 1000) "%.1fk".format(midHz / 1000f) else "${midHz}Hz"
            StudioKnob("Low", lowDb, -12f, 12f, 0f, accent, valueText = "%+.0f".format(lowDb), knobSize = 40.dp, onValueChange = { onParamChange(0, it) })
            StudioKnob("Mid", midDb, -12f, 12f, 0f, p.accentPrimary, valueText = "%+.0f".format(midDb), knobSize = 40.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Freq", midFreq, 0f, 1f, 0.48f, p.accentPrimary, valueText = midText, knobSize = 40.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("High", highDb, -12f, 12f, 0f, p.accentSecondary, valueText = "%+.0f".format(highDb), knobSize = 40.dp, onValueChange = { onParamChange(3, it) })
        }
    }
}

@Composable
private fun StudioCompDeviceCard(
    device: DeviceModel,
    isChecked: Boolean,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    headerDragModifier: Modifier,
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val thresh = paramById(0)?.value ?: -14f
    val ratio = paramById(1)?.value ?: 4f
    val atk = paramById(2)?.value ?: 0.22f
    val rel = paramById(3)?.value ?: 0.35f
    val makeup = paramById(4)?.value ?: 3f
    val accent = p.accentAmber
    val cardShape = StudioRoundedShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(340.dp)
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DeviceHeaderRow(
            accent = accent,
            dragModifier = headerDragModifier,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                Icon(Icons.Default.DragIndicator, null, tint = p.textMuted, modifier = Modifier.size(13.dp))
                Text(s.fxCompTitle, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            },
            trailing = {
                IconToolButton(width = 20.dp, height = 20.dp, onClick = onRemove) { fg ->
                    Icon(Icons.Default.Close, null, tint = fg, modifier = Modifier.size(12.dp))
                }
            }
        )

        // Compression Transfer Knee Curve
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(StudioRoundedShape(10.dp))
                .background(p.bgDeepest)
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawLine(p.borderHairline, Offset(0f, size.height), Offset(size.width, 0f), strokeWidth = 1f)
                val tNorm = ((thresh + 36f) / 36f).coerceIn(0f, 1f)
                val kneeX = tNorm * size.width
                val kneeY = size.height * (1f - tNorm)
                val outTopNorm = (tNorm + (1f - tNorm) / ratio.coerceAtLeast(1f)).coerceIn(0f, 1f)
                val endY = size.height * (1f - outTopNorm)
                val path = Path().apply {
                    moveTo(0f, size.height)
                    lineTo(kneeX, kneeY)
                    lineTo(size.width, endY)
                }
                drawPath(path, accent, style = Stroke(width = 2.dp.toPx()))
                drawCircle(accent, radius = 3.dp.toPx(), center = Offset(kneeX, kneeY))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Thresh", thresh, -36f, 0f, -14f, accent, valueText = "%.0fdB".format(thresh), knobSize = 36.dp, onValueChange = { onParamChange(0, it) })
            StudioKnob("Ratio", ratio, 1f, 12f, 4f, accent, valueText = "%.1f:1".format(ratio), knobSize = 36.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Atk", atk, 0f, 1f, 0.22f, p.accentPrimary, knobSize = 36.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Rel", rel, 0f, 1f, 0.35f, p.accentSecondary, knobSize = 36.dp, onValueChange = { onParamChange(3, it) })
            StudioKnob("Gain", makeup, 0f, 18f, 3f, p.accentPlay, valueText = "+%.0f".format(makeup), knobSize = 36.dp, onValueChange = { onParamChange(4, it) })
        }
    }
}

@Composable
private fun ChorusEnsembleDeviceCard(
    device: DeviceModel,
    isChecked: Boolean,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    headerDragModifier: Modifier,
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val rate = paramById(0)?.value ?: 0.28f
    val depth = paramById(1)?.value ?: 0.48f
    val dly = paramById(2)?.value ?: 0.38f
    val mix = paramById(3)?.value ?: 0.42f
    val accent = p.accentPlay
    val cardShape = StudioRoundedShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(290.dp)
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DeviceHeaderRow(
            accent = accent,
            dragModifier = headerDragModifier,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                Icon(Icons.Default.DragIndicator, null, tint = p.textMuted, modifier = Modifier.size(13.dp))
                Text(s.fxChorusTitle, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            },
            trailing = {
                IconToolButton(width = 20.dp, height = 20.dp, onClick = onRemove) { fg ->
                    Icon(Icons.Default.Close, null, tint = fg, modifier = Modifier.size(12.dp))
                }
            }
        )
        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Rate", rate, 0f, 1f, 0.28f, accent, valueText = "%.1fHz".format(0.15f + rate * 5f), knobSize = 40.dp, onValueChange = { onParamChange(0, it) })
            StudioKnob("Depth", depth, 0f, 1f, 0.48f, accent, knobSize = 40.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Delay", dly, 0f, 1f, 0.38f, p.accentSecondary, knobSize = 40.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Mix", mix, 0f, 1f, 0.42f, p.accentPrimary, knobSize = 40.dp, onValueChange = { onParamChange(3, it) })
        }
    }
}

@Composable
private fun TubeOverdriveDeviceCard(
    device: DeviceModel,
    isChecked: Boolean,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    headerDragModifier: Modifier,
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val drv = paramById(0)?.value ?: 0.42f
    val tone = paramById(1)?.value ?: 0.68f
    val crush = paramById(2)?.value ?: 0f
    val mix = paramById(3)?.value ?: 0.65f
    val accent = p.accentArm
    val cardShape = StudioRoundedShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(290.dp)
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DeviceHeaderRow(
            accent = accent,
            dragModifier = headerDragModifier,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                Icon(Icons.Default.DragIndicator, null, tint = p.textMuted, modifier = Modifier.size(13.dp))
                Text(s.fxDriveTitle, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            },
            trailing = {
                IconToolButton(width = 20.dp, height = 20.dp, onClick = onRemove) { fg ->
                    Icon(Icons.Default.Close, null, tint = fg, modifier = Modifier.size(12.dp))
                }
            }
        )
        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Drive", drv, 0f, 1f, 0.42f, accent, knobSize = 40.dp, onValueChange = { onParamChange(0, it) })
            StudioKnob("Tone", tone, 0f, 1f, 0.68f, p.accentAmber, knobSize = 40.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Crush", crush, 0f, 1f, 0f, p.accentSecondary, knobSize = 40.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Mix", mix, 0f, 1f, 0.65f, p.accentPrimary, knobSize = 40.dp, onValueChange = { onParamChange(3, it) })
        }
    }
}

@Composable
private fun StudioFilterDeviceCard(
    device: DeviceModel,
    isChecked: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    headerDragModifier: Modifier = Modifier,
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val modeIdx = paramById(0)?.value?.toInt()?.coerceIn(0, 2) ?: 0
    val cutoff = paramById(1)?.value ?: 0.68f
    val reso = paramById(2)?.value ?: 0.24f
    val drive = paramById(3)?.value ?: 0.12f
    val mix = paramById(4)?.value ?: 1.0f
    val cardShape = StudioRoundedShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(340.dp)
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DeviceHeaderRow(
            accent = p.accentPrimary,
            dragModifier = headerDragModifier,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = p.accentPrimary, onClick = onToggleBypass)
                Icon(Icons.Default.DragIndicator, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(13.dp))
                Text(s.fxFilterTitle, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            },
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf("LP", "HP", "BP").forEachIndexed { idx, lbl ->
                        val sel = idx == modeIdx
                        Box(
                            modifier = Modifier
                                .clip(StudioRoundedShape(8.dp))
                                .background(if (sel) p.accentPrimary else p.bgSurface)
                                .clickable { onParamChange(0, idx.toFloat()) }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(lbl, color = if (sel) p.onAccent else p.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    IconToolButton(width = 20.dp, height = 20.dp, onClick = onRemove) { fg ->
                        Icon(Icons.Default.Close, null, tint = fg, modifier = Modifier.size(12.dp))
                    }
                }
            }
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(StudioRoundedShape(10.dp))
                .background(p.bgDeepest)
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val path = Path()
                val fill = Path()
                val steps = 48
                fill.moveTo(0f, size.height)
                for (i in 0..steps) {
                    val xNorm = i.toFloat() / steps
                    val dist = xNorm - cutoff
                    val slope = when (modeIdx) {
                        0 -> if (dist > 0f) exp(-dist * 10.0).toFloat() else 1f
                        1 -> if (dist < 0f) exp(dist * 10.0).toFloat() else 1f
                        else -> exp(-(dist * dist) * 42.0).toFloat()
                    }
                    val peak = reso * 0.55f * exp(-((dist * dist) * 90.0)).toFloat()
                    val mag = (slope * 0.68f + peak).coerceIn(0.03f, 0.98f)
                    val x = xNorm * size.width
                    val y = size.height * (1f - mag)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    fill.lineTo(x, y)
                }
                fill.lineTo(size.width, size.height)
                fill.close()
                drawPath(fill, Brush.verticalGradient(listOf(p.accentPrimary.copy(alpha = 0.30f), Color.Transparent)))
                drawPath(path, p.accentPrimary, style = Stroke(width = 2.dp.toPx()))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val hz = (40.0 * 450.0.pow(cutoff.toDouble())).toInt()
            val hzText = if (hz >= 1000) "%.1fk".format(hz / 1000f) else "${hz}Hz"
            StudioKnob(s.paramCutoff, cutoff, 0f, 1f, 0.68f, p.accentPrimary, valueText = hzText, knobSize = 40.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob(s.paramResonance, reso, 0f, 1f, 0.24f, p.accentPrimary, knobSize = 40.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Drive", drive, 0f, 1f, 0.12f, p.accentAmber, knobSize = 40.dp, onValueChange = { onParamChange(3, it) })
            StudioKnob("Mix", mix, 0f, 1f, 1.0f, p.accentSecondary, knobSize = 40.dp, onValueChange = { onParamChange(4, it) })
        }
    }
}

@Composable
private fun HallReverbDeviceCard(
    device: DeviceModel,
    isChecked: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    headerDragModifier: Modifier = Modifier,
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val room = paramById(0)?.value ?: 0.72f
    val damp = paramById(1)?.value ?: 0.40f
    val width = paramById(2)?.value ?: 0.85f
    val mix = paramById(3)?.value ?: 0.35f
    val cardShape = StudioRoundedShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(290.dp)
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DeviceHeaderRow(
            accent = p.accentPlay,
            dragModifier = headerDragModifier,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = p.accentPlay, onClick = onToggleBypass)
                Icon(Icons.Default.DragIndicator, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(13.dp))
                Text(s.fxReverbTitle, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            },
            trailing = {
                IconToolButton(width = 20.dp, height = 20.dp, onClick = onRemove) { fg ->
                    Icon(Icons.Default.Close, null, tint = fg, modifier = Modifier.size(12.dp))
                }
            }
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .clip(StudioRoundedShape(10.dp))
                .background(p.bgDeepest)
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val path = Path()
                val steps = 40
                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    val decay = exp((-t * (5.2f - room * 3.8f)).toDouble()).toFloat()
                    val x = t * size.width
                    val y = size.height * (1f - decay * (0.3f + mix * 0.65f))
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, p.accentPlay, style = Stroke(width = 2.dp.toPx()))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Room", room, 0f, 1f, 0.72f, p.accentPlay, knobSize = 40.dp, onValueChange = { onParamChange(0, it) })
            StudioKnob("Damp", damp, 0f, 1f, 0.40f, p.accentPlay, knobSize = 40.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Width", width, 0f, 1f, 0.85f, p.accentSecondary, knobSize = 40.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Mix", mix, 0f, 1f, 0.35f, p.accentPrimary, knobSize = 40.dp, onValueChange = { onParamChange(3, it) })
        }
    }
}

@Composable
private fun StereoDelayDeviceCard(
    device: DeviceModel,
    isChecked: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    headerDragModifier: Modifier = Modifier,
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val time = paramById(0)?.value ?: 0.75f
    val fb = paramById(1)?.value ?: 0.42f
    val damp = paramById(2)?.value ?: 0.35f
    val mix = paramById(3)?.value ?: 0.30f
    val cardShape = StudioRoundedShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(290.dp)
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DeviceHeaderRow(
            accent = p.accentSecondary,
            dragModifier = headerDragModifier,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = p.accentSecondary, onClick = onToggleBypass)
                Icon(Icons.Default.DragIndicator, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(13.dp))
                Text(s.fxDelayTitle, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            },
            trailing = {
                IconToolButton(width = 20.dp, height = 20.dp, onClick = onRemove) { fg ->
                    Icon(Icons.Default.Close, null, tint = fg, modifier = Modifier.size(12.dp))
                }
            }
        )
        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Time", time, 0.125f, 2.0f, 0.75f, p.accentSecondary, valueText = "%.2fB".format(time), knobSize = 40.dp, onValueChange = { onParamChange(0, it) })
            StudioKnob("FB", fb, 0f, 0.85f, 0.42f, p.accentSecondary, knobSize = 40.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Damp", damp, 0f, 1f, 0.35f, p.accentPrimary, knobSize = 40.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Mix", mix, 0f, 1f, 0.30f, p.accentAmber, knobSize = 40.dp, onValueChange = { onParamChange(3, it) })
        }
    }
}

@Composable
private fun IridesWaveSynthDeviceCard(
    device: DeviceModel,
    previewWave: FloatArray,
    isChecked: Boolean = false,
    presetNameLabel: String = "",
    presetHeaderSlot: @Composable () -> Unit = {},
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    onParamChange: (Int, Float) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val currentPreset = device.parameters.firstOrNull { it.id == 27 }?.value?.toInt()?.coerceIn(0, 4) ?: 0
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val cardShape = StudioRoundedShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(850.dp)
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .border(
                width = if (isChecked) 1.6.dp else 0.dp,
                color = if (isChecked) p.accentPrimary else Color.Transparent,
                shape = cardShape
            )
            .glassBorder(cardShape)
    ) {
        DeviceHeaderRow(
            accent = p.accentSecondary,
            rowModifier = Modifier
                .height(34.dp)
                .padding(horizontal = 12.dp),
            bannerPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 4.dp),
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = p.accentSecondary, onClick = onToggleBypass)
                Text(s.synthTitle, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            },
            trailing = { presetHeaderSlot() }
        )

        Box(modifier = Modifier.fillMaxWidth().height(0.5.dp).background(p.borderHairline))

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .width(205.dp)
                    .fillMaxHeight()
                    .clip(StudioRoundedShape(12.dp))
                    .background(p.bgDeepest)
                    .padding(8.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(s.sectionOsc, color = p.accentSecondary, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = presetNameLabel.ifBlank { s.presetNames.getOrElse(currentPreset) { "" } },
                        color = p.textMuted,
                        fontSize = 9.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Canvas(modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 4.dp)) {
                    val midY = size.height * 0.5f
                    drawLine(p.borderHairline, Offset(0f, midY), Offset(size.width, midY), strokeWidth = 1f)
                    if (previewWave.size >= 2) {
                        val path = Path()
                        val fillPath = Path()
                        fillPath.moveTo(0f, midY)
                        for (i in previewWave.indices) {
                            val x = (i.toFloat() / (previewWave.size - 1)) * size.width
                            val y = midY - (previewWave[i].coerceIn(-1f, 1f) * size.height * 0.42f)
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                        fillPath.lineTo(size.width, midY)
                        fillPath.close()

                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(p.accentSecondary.copy(alpha = 0.26f), Color.Transparent)
                            )
                        )
                        drawPath(
                            path = path,
                            color = p.accentSecondary,
                            style = Stroke(width = 2.dp.toPx())
                        )
                    }
                }
            }

            KnobModuleBox(title = s.sectionOsc, accent = p.accentSecondary, modifier = Modifier.weight(1.1f)) {
                paramById(1)?.let { pm ->
                    StudioKnob(s.paramMorph, pm.value, pm.minValue, pm.maxValue, 0.5f, p.accentSecondary,
                        onValueChange = { onParamChange(pm.id, it) })
                }
                paramById(2)?.let { pm ->
                    StudioKnob(s.paramUnison, pm.value, pm.minValue, pm.maxValue, 3f, p.accentSecondary,
                        valueText = "${pm.value.toInt()}v",
                        onValueChange = { onParamChange(pm.id, kotlin.math.round(it)) })
                }
                paramById(3)?.let { pm ->
                    StudioKnob(s.paramDetune, pm.value, pm.minValue, pm.maxValue, 0.22f, p.accentSecondary,
                        onValueChange = { onParamChange(pm.id, it) })
                }
            }

            KnobModuleBox(title = s.sectionFilter, accent = p.accentPrimary, modifier = Modifier.weight(1.1f)) {
                paramById(11)?.let { pm ->
                    val hz = (40.0 * Math.pow(450.0, pm.value.toDouble())).toInt()
                    val hzText = if (hz >= 1000) "%.1fk".format(hz / 1000f) else "${hz}Hz"
                    StudioKnob(s.paramCutoff, pm.value, pm.minValue, pm.maxValue, 0.68f, p.accentPrimary,
                        valueText = hzText,
                        onValueChange = { onParamChange(pm.id, it) })
                }
                paramById(12)?.let { pm ->
                    StudioKnob(s.paramResonance, pm.value, pm.minValue, pm.maxValue, 0.22f, p.accentPrimary,
                        onValueChange = { onParamChange(pm.id, it) })
                }
                paramById(13)?.let { pm ->
                    StudioKnob(s.paramEnvToCut, pm.value, pm.minValue, pm.maxValue, 0.35f, p.accentPrimary,
                        valueText = "%+.0f%%".format(pm.value * 100f),
                        onValueChange = { onParamChange(pm.id, it) })
                }
            }

            KnobModuleBox(title = s.sectionEnvLfo, accent = p.accentAmber, modifier = Modifier.weight(1.4f)) {
                paramById(14)?.let { pm ->
                    StudioKnob(s.paramAttack, pm.value, pm.minValue, pm.maxValue, 0.04f, p.accentAmber,
                        onValueChange = { onParamChange(pm.id, it) })
                }
                paramById(17)?.let { pm ->
                    StudioKnob(s.paramRelease, pm.value, pm.minValue, pm.maxValue, 0.25f, p.accentAmber,
                        onValueChange = { onParamChange(pm.id, it) })
                }
                paramById(23)?.let { pm ->
                    StudioKnob(s.paramLfoMorph, pm.value, pm.minValue, pm.maxValue, 0.18f, p.accentPlay,
                        onValueChange = { onParamChange(pm.id, it) })
                }
                paramById(25)?.let { pm ->
                    StudioKnob(s.paramChorus, pm.value, pm.minValue, pm.maxValue, 0.22f, p.accentPlay,
                        onValueChange = { onParamChange(pm.id, it) })
                }
            }
        }
    }
}

@Composable
private fun KnobModuleBox(
    title: String,
    accent: Color,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    val p = LocalStudioPalette.current
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(StudioRoundedShape(12.dp))
            .background(p.bgCanvas)
            .padding(8.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title, color = accent, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

@Composable
private fun RemoteAapDeviceCard(
    device: DeviceModel,
    isChecked: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    headerDragModifier: Modifier = Modifier,
    onRemove: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(220.dp)
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(shape)
            .background(p.bgPanel)
            .border(
                width = if (isChecked) 1.6.dp else 0.dp,
                color = if (isChecked) p.accentPrimary else Color.Transparent,
                shape = shape
            )
            .glassBorder(shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        DeviceHeaderRow(
            accent = p.accentPrimary,
            dragModifier = headerDragModifier,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = p.accentPrimary, onClick = onToggleBypass)
                if (!device.isInstrument) {
                    Icon(Icons.Default.DragIndicator, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(13.dp))
                }
                Text(
                    text = device.displayName,
                    color = p.accentPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            trailing = {
                IconToolButton(width = 20.dp, height = 20.dp, onClick = onRemove) { fg ->
                    Icon(Icons.Default.Close, null, tint = fg, modifier = Modifier.size(12.dp))
                }
            }
        )
        Text(
            text = s.remoteAapRunning,
            color = if (device.bypassed) p.textMuted else p.textSecondary,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun OpenUtauVocalDeviceCard(
    device: DeviceModel,
    language: AppLanguage,
    voicebanks: List<OpenUtauVoicebank>,
    isChecked: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    onSelectVoicebank: (OpenUtauVoicebank) -> Unit = {},
    onImportVoicebank: () -> Unit = {},
    onOpenDiffSingerHub: () -> Unit = {},
    onParamChange: (Int, Float) -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    val accent = Color(0xFFD492B4L)
    val shape = StudioRoundedShape(16.dp)
    var vbMenuOpen by remember { mutableStateOf(false) }

    fun paramById(id: Int) = device.parameters.firstOrNull { it.id == id }
    val activeVb = voicebanks.firstOrNull { it.id == device.packageName }
    val backendBadge = when (activeVb?.backend) {
        VocalBackendKind.OPENUTAU_DIFFSINGER -> "DiffSinger · ONNX"
        VocalBackendKind.OPENUTAU_UTAU -> "OpenUtau · UTAU"
        else -> "OpenUtau · Vocal"
    }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(370.dp)
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(shape)
            .background(p.bgPanel)
            .border(if (isChecked) 1.6.dp else 0.dp, if (isChecked) p.accentPrimary else Color.Transparent, shape)
            .glassBorder(shape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DeviceHeaderRow(
            accent = accent,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = accent, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                Box {
                    Row(
                        modifier = Modifier
                            .clip(StudioRoundedShape(8.dp))
                            .background(accent.copy(alpha = 0.16f))
                            .clickable { vbMenuOpen = true }
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.RecordVoiceOver, null, tint = accent, modifier = Modifier.size(13.dp))
                        Text(
                            text = device.displayName,
                            color = p.textPrimary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(Icons.Default.ArrowDropDown, null, tint = accent, modifier = Modifier.size(15.dp))
                    }
                    StudioDropdownMenu(expanded = vbMenuOpen, onDismissRequest = { vbMenuOpen = false }) {
                        voicebanks.forEach { vb ->
                            val tag = when (vb.backend) {
                                VocalBackendKind.OPENUTAU_DIFFSINGER -> "DS"
                                VocalBackendKind.OPENUTAU_UTAU -> "UTAU"
                                VocalBackendKind.BUILTIN_FORMANT -> "Vocal"
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "${vb.name}  [$tag]",
                                        color = if (vb.id == device.packageName) accent else p.textPrimary,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (vb.id == device.packageName) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                },
                                onClick = {
                                    vbMenuOpen = false
                                    onSelectVoicebank(vb)
                                }
                            )
                        }
                        HorizontalDivider(color = p.borderHairline)
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (isZh) "★ 打开开源 DiffSinger 声库与声码器下载中心" else "★ Open DiffSinger Voicebank & Vocoder Hub",
                                    color = Color(0xFFA596C4L),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            onClick = {
                                vbMenuOpen = false
                                onOpenDiffSingerHub()
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (isZh) "+ 导入本地 OpenUtau 声库 (.zip / .oudep / .onnx)" else "+ Import Local Bank (.zip / .oudep / .onnx)",
                                    color = accent,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            },
                            onClick = {
                                vbMenuOpen = false
                                onImportVoicebank()
                            }
                        )
                    }
                }
            },
            trailing = {
                Text(
                    text = backendBadge,
                    color = accent,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        )

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            KnobModuleBox(if (isZh) "音色表达" else "EXPRESSION", accent, Modifier.weight(1.3f)) {
                paramById(1)?.let { pm ->
                    StudioKnob(if (isZh) "气声" else "Breath", pm.value, pm.minValue, pm.maxValue, 0.22f, accent,
                        onValueChange = { onParamChange(pm.id, it) })
                }
                paramById(2)?.let { pm ->
                    StudioKnob(if (isZh) "性别" else "Gender", pm.value, pm.minValue, pm.maxValue, 0.0f, accent,
                        onValueChange = { onParamChange(pm.id, it) })
                }
                paramById(3)?.let { pm ->
                    StudioKnob(if (isZh) "张力" else "Tension", pm.value, pm.minValue, pm.maxValue, 0.45f, accent,
                        onValueChange = { onParamChange(pm.id, it) })
                }
            }
            KnobModuleBox(if (isZh) "颤音 / 输出" else "VIBRATO & OUT", p.accentSecondary, Modifier.weight(1.2f)) {
                paramById(4)?.let { pm ->
                    StudioKnob(if (isZh) "颤音" else "Vibrato", pm.value, pm.minValue, pm.maxValue, 0.32f, p.accentSecondary,
                        onValueChange = { onParamChange(pm.id, it) })
                }
                paramById(5)?.let { pm ->
                    StudioKnob(if (isZh) "速率" else "Rate", pm.value, pm.minValue, pm.maxValue, 5.4f, p.accentSecondary,
                        onValueChange = { onParamChange(pm.id, it) })
                }
                paramById(6)?.let { pm ->
                    StudioKnob(if (isZh) "增益" else "Gain", pm.value, pm.minValue, pm.maxValue, 0.95f, p.accentPlay,
                        onValueChange = { onParamChange(pm.id, it) })
                }
            }
        }
    }
}

@Composable
private fun DynamicExternalPluginCard(
    device: DeviceModel,
    language: AppLanguage,
    trackKey: String = "",
    isChecked: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    headerDragModifier: Modifier = Modifier,
    onParamChange: (Int, Float) -> Unit,
    onOpenRemoteGui: () -> Unit = {},
    onRemove: () -> Unit,
    autoEmbedAapGuiInRack: Boolean = false,
    canShowEmbeddedAapGui: Boolean = true,
    rackViewportWidthDp: Float = 720f,
    verticalRack: Boolean = false,
    rackViewportClipInWindow: android.graphics.Rect? = null,
    aapGuiRefreshKey: Int = 0,
    aapPresets: List<AapHostManager.AapPresetInfo> = emptyList(),
    guiTarget: AapHostManager.AapGuiTarget? = null,
    onRequestLoadPresets: () -> Unit = {},
    onSelectPreset: (Int) -> Unit = {},
    onOpenPresetBrowser: () -> Unit = {},
    onReloadKeepParams: () -> Unit = {},
    onLaunchExternalActivity: () -> Boolean = { false }
) {
    val p = LocalStudioPalette.current
    val density = LocalDensity.current
    val isZh = language == AppLanguage.ZH_CN
    val isLan = device.backend == DeviceBackend.REMOTE_LAN_BRIDGE
    val isAap = device.backend == DeviceBackend.REMOTE_AAP_PLUGIN
    val accent = when {
        isLan -> Color(0xFFD4A276L)
        isAap -> p.accentPrimary
        else -> Color(0xFF7FA8B4L)
    }
    val shape = StudioRoundedShape(16.dp)
    val latestRequestLoadPresets by rememberUpdatedState(onRequestLoadPresets)

    if (isAap) {
        LaunchedEffect(trackKey, device.slotIndex, device.pluginId) {
            latestRequestLoadPresets()
        }
    }

    var showInlineGui by remember(trackKey, device.slotIndex, device.pluginId, autoEmbedAapGuiInRack) {
        mutableStateOf(isAap && autoEmbedAapGuiInRack && device.hasNativeGui)
    }
    var preferredGuiW by remember(trackKey, device.slotIndex, device.pluginId) { mutableIntStateOf(0) }
    var preferredGuiH by remember(trackKey, device.slotIndex, device.pluginId) { mutableIntStateOf(0) }
    var inlinePaneHeightDp by remember(trackKey, device.slotIndex, device.pluginId) { mutableFloatStateOf(210f) }
    var manualInlineWidthDp by remember(trackKey, device.slotIndex, device.pluginId) { mutableStateOf<Float?>(null) }
    var manualInlineHeightDp by remember(trackKey, device.slotIndex, device.pluginId) { mutableStateOf<Float?>(null) }
    var inlineZoomScale by remember(trackKey, device.slotIndex, device.pluginId, aapGuiRefreshKey, guiTarget?.instanceId) {
        mutableFloatStateOf(1f)
    }

    LaunchedEffect(showInlineGui) {
        if (!showInlineGui) {
            inlineZoomScale = 1f
        }
    }

    val hasAapPresets = isAap && (aapPresets.isNotEmpty() || device.aapPresetName.isNotBlank())

    val maxAdaptiveInlineWidthDp = (rackViewportWidthDp - 24f).coerceAtLeast(480f)
    val maxManualInlineWidthDp = maxOf(maxAdaptiveInlineWidthDp, 1600f)
    val autoInlineWidthDp = remember(preferredGuiW, preferredGuiH, inlinePaneHeightDp, maxAdaptiveInlineWidthDp) {
        if (preferredGuiW > 0 && preferredGuiH > 0) {
            val aspect = (preferredGuiW.toFloat() / preferredGuiH.toFloat()).coerceIn(0.60f, 3.2f)
            val ideal = inlinePaneHeightDp.coerceIn(140f, 1200f) * aspect + 24f
            ideal.coerceIn(320f, maxAdaptiveInlineWidthDp)
        } else {
            (maxAdaptiveInlineWidthDp * 0.72f).coerceIn(440f, maxAdaptiveInlineWidthDp)
        }
    }
    val inlineWidthDp = (manualInlineWidthDp ?: autoInlineWidthDp).coerceIn(280f, maxManualInlineWidthDp).dp

    val cardWidth = when {
        isAap && showInlineGui -> inlineWidthDp
        hasAapPresets -> 480.dp
        device.parameters.size > 4 -> 360.dp
        isAap -> 340.dp
        else -> 260.dp
    }

    val currentPresetPos = remember(aapPresets, device.aapPresetIndex) {
        aapPresets.indexOfFirst { it.index == device.aapPresetIndex }
    }
    val currentPresetDisplayName = remember(aapPresets, device.aapPresetIndex, device.aapPresetName, isZh) {
        device.aapPresetName.takeIf { it.isNotBlank() }
            ?: aapPresets.firstOrNull { it.index == device.aapPresetIndex }?.name?.takeIf { it.isNotBlank() }
            ?: if (aapPresets.isNotEmpty()) {
                if (isZh) "原生预设 (${aapPresets.size})" else "Presets (${aapPresets.size})"
            } else {
                ""
            }
    }
    val currentPresetBadge = remember(aapPresets, currentPresetPos) {
        when {
            aapPresets.isEmpty() -> ""
            currentPresetPos >= 0 -> "${currentPresetPos + 1}/${aapPresets.size}"
            else -> "${aapPresets.size}"
        }
    }

    val latestInlineWidthDp by rememberUpdatedState(inlineWidthDp.value)
    val latestMaxManualInlineWidthDp by rememberUpdatedState(maxManualInlineWidthDp)
    val effectiveVerticalHeightDp = (manualInlineHeightDp ?: inlinePaneHeightDp).coerceIn(160f, 520f).dp
    val outerModifier = if (verticalRack) {
        Modifier
            .fillMaxWidth()
            .height(if (isAap && showInlineGui) effectiveVerticalHeightDp else 216.dp)
    } else {
        Modifier
            .fillMaxHeight()
            .width(cardWidth)
    }
    Column(
        modifier = outerModifier
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(shape)
            .background(p.bgPanel)
            .border(if (isChecked) 1.6.dp else 0.dp, if (isChecked) p.accentPrimary else Color.Transparent, shape)
            .glassBorder(shape)
    ) {
    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .padding(
                start = 10.dp,
                top = 10.dp,
                bottom = if (verticalRack && isAap && showInlineGui) 2.dp else 10.dp,
                end = if (!verticalRack && isAap && showInlineGui) 2.dp else 10.dp
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DeviceHeaderRow(
            accent = accent,
            dragModifier = headerDragModifier,
            rowModifier = Modifier.heightIn(min = 24.dp),
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = accent, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                if (!device.isInstrument) {
                    Icon(Icons.Default.DragIndicator, null, tint = p.textMuted, modifier = Modifier.size(13.dp))
                }
                Text(
                    text = device.displayName,
                    color = accent,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            trailing = {
                if (isLan) {
                    Box(
                        modifier = Modifier
                            .height(22.dp)
                            .clip(StudioRoundedShape(7.dp))
                            .background(accent.copy(alpha = 0.20f))
                            .clickable { onOpenRemoteGui() }
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isZh) "PC 界面" else "PC GUI",
                            color = accent,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else if (isAap) {
                    // Unified Preset Selector Bar right in the header (matches Built-in Synth & SoundFont)
                    if (hasAapPresets) {
                        val hasPresetList = aapPresets.isNotEmpty()
                        UnifiedPresetHeaderBar(
                            presetName = currentPresetDisplayName,
                            badgeText = currentPresetBadge,
                            accent = accent,
                            onPrev = {
                                if (hasPresetList) {
                                    val prevIdx = if (currentPresetPos < 0) {
                                        aapPresets.last().index
                                    } else {
                                        aapPresets[(currentPresetPos - 1 + aapPresets.size) % aapPresets.size].index
                                    }
                                    onSelectPreset(prevIdx)
                                }
                            },
                            onNext = {
                                if (hasPresetList) {
                                    val nextIdx = if (currentPresetPos < 0) {
                                        aapPresets.first().index
                                    } else {
                                        aapPresets[(currentPresetPos + 1) % aapPresets.size].index
                                    }
                                    onSelectPreset(nextIdx)
                                }
                            },
                            onOpenMenu = {
                                if (hasPresetList) {
                                    onOpenPresetBrowser()
                                } else {
                                    onRequestLoadPresets()
                                }
                            },
                            maxLabelWidth = if (showInlineGui && inlineWidthDp >= 520.dp) 112.dp else 76.dp,
                            navEnabled = hasPresetList
                        )
                    }

                    // Zoom Reset Pill (shown when embedded AAP view is pinched > 1.03x)
                    if (showInlineGui && inlineZoomScale > 1.03f) {
                        Row(
                            modifier = Modifier
                                .height(22.dp)
                                .clip(StudioRoundedShape(7.dp))
                                .background(p.accentAmber.copy(alpha = 0.22f))
                                .border(0.7.dp, p.accentAmber.copy(alpha = 0.55f), StudioRoundedShape(7.dp))
                                .clickable { inlineZoomScale = 1f }
                                .padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "${"%.1f".format(inlineZoomScale)}×",
                                color = p.accentAmber,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Icon(
                                imageVector = Icons.Default.RestartAlt,
                                contentDescription = if (isZh) "重置缩放" else "Reset zoom",
                                tint = p.accentAmber,
                                modifier = Modifier.size(11.dp)
                            )
                        }
                    }

                    // Reload Keeping Params Pill (compact 22.dp height)
                    if (hasAapPresets) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(StudioRoundedShape(7.dp))
                                .background(p.bgSurface)
                                .clickable { onReloadKeepParams() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = if (isZh) "保参重载" else "Reload keeping params",
                                tint = p.textSecondary,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .height(22.dp)
                                .clip(StudioRoundedShape(7.dp))
                                .background(p.bgSurface)
                                .clickable { onReloadKeepParams() }
                                .padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = if (isZh) "保参重载" else "Reload",
                                tint = p.textSecondary,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = if (isZh) "保参重载" else "Reload",
                                color = p.textSecondary,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    if (device.hasNativeGui) {
                        // Inline Rack Embed vs Knobs toggle pill (22.dp height)
                        Box(
                            modifier = Modifier
                                .height(22.dp)
                                .clip(StudioRoundedShape(7.dp))
                                .background(if (showInlineGui) accent else p.bgSurface)
                                .clickable { showInlineGui = !showInlineGui }
                                .padding(horizontal = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (showInlineGui) {
                                    if (isZh) "旋钮" else "Knobs"
                                } else {
                                    if (isZh) "内嵌" else "Embed"
                                },
                                color = if (showInlineGui) p.onAccent else p.textSecondary,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        // Pop-out Free Window button (22.dp height)
                        Box(
                            modifier = Modifier
                                .height(22.dp)
                                .clip(StudioRoundedShape(7.dp))
                                .background(accent.copy(alpha = 0.20f))
                                .clickable { onOpenRemoteGui() }
                                .padding(horizontal = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isZh) "窗口" else "GUI",
                                color = accent,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    } else {
                        Text(
                            text = "AAP 0.12",
                            color = accent,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else {
                    Text(
                        text = "CLAP 1.2",
                        color = accent,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (!device.isInstrument) {
                    IconToolButton(width = 22.dp, height = 22.dp, onClick = onRemove) { fg ->
                        Icon(Icons.Default.Close, null, tint = fg, modifier = Modifier.size(12.dp))
                    }
                }
            }
        )

        // Card Body: Vertically & Horizontally Centered Embedded Native AAP GUI OR Parameter Knobs
        if (isAap && showInlineGui) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .onSizeChanged { sz ->
                        if (sz.height > 0) {
                            inlinePaneHeightDp = with(density) { sz.height.toDp().value }
                        }
                    }
                    .clip(StudioRoundedShape(10.dp))
                    .background(p.bgCanvas),
                contentAlignment = Alignment.Center
            ) {
                when {
                    !canShowEmbeddedAapGui -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.VisibilityOff,
                                contentDescription = null,
                                tint = p.textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (isZh) "窗口已挂起（浮层开启中）" else "GUI paused while overlay open",
                                color = p.textMuted,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> {
                        Text(
                            text = if (isZh) "内嵌原生界面需 Android 11+，请切换至旋钮模式" else "Inline GUI requires Android 11+; switch to Knobs",
                            color = p.textMuted,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                    guiTarget != null -> {
                        key(aapGuiRefreshKey, guiTarget.instanceId) {
                            AapEmbeddedSurfacePane(
                                target = guiTarget,
                                language = language,
                                compactMode = true,
                                enableTwoFingerZoomPan = true,
                                externalViewportClipInWindow = rackViewportClipInWindow,
                                zoomScale = inlineZoomScale,
                                onZoomScaleChange = { sc -> inlineZoomScale = sc },
                                onPreferredSizeResolved = { w, h ->
                                    if (w > 0 && h > 0) {
                                        preferredGuiW = w
                                        preferredGuiH = h
                                    }
                                },
                                onLaunchExternalActivity = onLaunchExternalActivity,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    else -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Text(
                                text = if (isZh) "正在准备插件原生视图…" else "Preparing plugin native view…",
                                color = p.textMuted,
                                fontSize = 10.sp
                            )
                            Box(
                                modifier = Modifier
                                    .clip(StudioRoundedShape(7.dp))
                                    .background(p.bgSurface)
                                    .clickable { onReloadKeepParams() }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (isZh) "保参重载" else "Reload",
                                    color = accent,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        } else if (device.parameters.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(StudioRoundedShape(10.dp))
                    .background(p.bgCanvas),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = when {
                        isLan -> if (isZh) "已桥接至电脑 · ${device.sourcePath}" else "Bridged to PC · ${device.sourcePath}"
                        isAap -> if (isZh) "AAP 0.12.2 运行中 · ${device.packageName.ifBlank { device.pluginId }}" else "AAP 0.12.2 Active · ${device.packageName.ifBlank { device.pluginId }}"
                        else -> "CLAP v1.2 · ${device.pluginId}"
                    },
                    color = p.textMuted,
                    fontSize = 10.sp
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(StudioRoundedShape(10.dp))
                    .background(p.bgCanvas),
                contentAlignment = Alignment.CenterStart
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    device.parameters.take(48).forEach { pm ->
                        key(pm.id) {
                            val defaultVal = pm.minValue + (pm.maxValue - pm.minValue) * 0.5f
                            StudioKnob(
                                label = pm.name.take(10),
                                value = pm.value,
                                minValue = pm.minValue,
                                maxValue = pm.maxValue,
                                defaultValue = defaultVal,
                                accentColor = accent,
                                onValueChange = { onParamChange(pm.id, it) }
                            )
                        }
                    }
                }
            }
        }
    }
    if (!verticalRack && isAap && showInlineGui) {
        Box(
            modifier = Modifier
                .width(12.dp)
                .fillMaxHeight()
                .pointerInput(trackKey, device.slotIndex, device.pluginId) {
                    detectTapGestures(
                        onDoubleTap = {
                            manualInlineWidthDp = null
                        }
                    )
                }
                .pointerInput(trackKey, device.slotIndex, device.pluginId) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            if (manualInlineWidthDp == null) {
                                manualInlineWidthDp = latestInlineWidthDp
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val deltaDp = with(density) { dragAmount.toDp().value }
                            val cur = manualInlineWidthDp ?: latestInlineWidthDp
                            manualInlineWidthDp = (cur + deltaDp).coerceIn(280f, latestMaxManualInlineWidthDp)
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(34.dp)
                    .clip(CircleShape)
                    .background(if (manualInlineWidthDp != null) accent.copy(alpha = 0.72f) else p.borderSubtle.copy(alpha = 0.75f))
            )
        }
    }
    }
    if (verticalRack && isAap && showInlineGui) {
        val latestHeightDp by rememberUpdatedState(effectiveVerticalHeightDp.value)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp)
                .pointerInput(trackKey, device.slotIndex, device.pluginId) {
                    detectTapGestures(
                        onDoubleTap = {
                            manualInlineHeightDp = null
                        }
                    )
                }
                .pointerInput(trackKey, device.slotIndex, device.pluginId) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            if (manualInlineHeightDp == null) {
                                manualInlineHeightDp = latestHeightDp
                            }
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            val deltaDp = with(density) { dragAmount.toDp().value }
                            val cur = manualInlineHeightDp ?: latestHeightDp
                            manualInlineHeightDp = (cur + deltaDp).coerceIn(160f, 520f)
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .height(3.dp)
                    .width(34.dp)
                    .clip(CircleShape)
                    .background(if (manualInlineHeightDp != null) accent.copy(alpha = 0.72f) else p.borderSubtle.copy(alpha = 0.75f))
            )
        }
    }
    }
}
