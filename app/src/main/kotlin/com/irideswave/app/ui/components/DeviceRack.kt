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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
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
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import com.irideswave.app.ui.i18n.AppStrings
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.i18n.ZhStrings
import com.irideswave.app.ui.theme.LocalAnimationSpeed
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.ScaledUiOverlay
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.StudioMotion
import com.irideswave.app.ui.theme.StudioTokens
import com.irideswave.engine.AapHostManager
import com.irideswave.model.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/**
 * ReveriePaint-styled Horizontal Device Chain Rack:
 *  - Single Instrument device always locked at Slot 0 (front of chain).
 *  - Unified circular Checkbox + circular Power toggle (color-only state, no extra text).
 *  - Multi-select batch action bar floats up smoothly from the bottom edge as an overlay (never squeezes cards!).
 *  - Built-in Instruments: Wavetable Synth, Grand Piano, Studio Drum Kit (with pads!), Symphonic Orchestra, FM Bass & Lead, Choir & Pad.
 *  - Built-in FX: Studio Filter, Auto Filter, 3-Band EQ, Pro EQ 8, Studio Comp, Noise Gate, Mastering Limiter, OTT Multiband, Chorus, Phaser, Flanger, Tremolo, Tube Overdrive, Tape & Vinyl, Hall Reverb, Studio Plate, Vintage Spring, Cloud FDN Reverb, Shimmer Reverb, Stereo Delay, Stereo Imager + AAP/CLAP plugins.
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
    onParamGestureStart: (deviceSlot: Int) -> Unit = {},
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
    var activeReverbPresetBrowserSlot by remember(track.trackUid) { mutableStateOf<Int?>(null) }
    var editingNoteTarget by remember { mutableStateOf<Triple<String, String, DeviceModel>?>(null) }
    val effectiveCanShowEmbeddedAapGui = canShowEmbeddedAapGui &&
        !showSynthPresetBrowser &&
        !showSoundFontPresetBrowser &&
        activeAapPresetBrowserSlot == null &&
        activeReverbPresetBrowserSlot == null &&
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

    var batchMoreMenuOpen by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(if (isResourceDropTarget) p.accentPrimary.copy(alpha = 0.10f) else Color.Transparent)
            .border(
                width = if (isResourceDropTarget) 1.8.dp else 0.dp,
                color = if (isResourceDropTarget) p.accentPrimary else Color.Transparent,
                shape = StudioRoundedShape(StudioTokens.RadiusMd)
            )
    ) {
        val rackAvailW = maxWidth
        val isNarrowRack = rackAvailW < 360.dp
        val isUltraNarrowRack = rackAvailW < 260.dp

        Column(modifier = Modifier.fillMaxSize()) {
            if (track.isGroupTrack) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(track.colorHex).copy(alpha = 0.14f))
                        .padding(horizontal = if (isNarrowRack) 8.dp else 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (isNarrowRack) 4.dp else 6.dp)
                ) {
                    Icon(Icons.Default.FolderCopy, contentDescription = null, tint = Color(track.colorHex), modifier = Modifier.size(13.dp))
                    Text(
                        text = s.groupBusBadge,
                        color = p.textPrimary,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                        style = CenteredCompactTextStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.weight(1f))
                    Row(
                        modifier = Modifier
                            .clip(StudioRoundedShape(8.dp))
                            .background(p.bgSurface.copy(alpha = 0.72f))
                            .clickable { addFxMenuOpen = true }
                            .padding(horizontal = if (isNarrowRack) 6.dp else 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = p.accentSecondary, modifier = Modifier.size(12.dp))
                        Text(
                            text = if (isNarrowRack) "FX" else "FX / AAP",
                            color = p.textSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            style = CenteredCompactTextStyle,
                            maxLines = 1
                        )
                    }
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
                    val isWavetableInst = inst.backend == DeviceBackend.BUILTIN_WAVETABLE_AAP
                    val isCompactFillInst = inst.backend == DeviceBackend.BUILTIN_INSTRUMENT &&
                        inst.pluginId != DemoProjectFactory.BUILTIN_DRUMS_PLUGIN_ID &&
                        inst.pluginId != DemoProjectFactory.BUILTIN_SOUNDFONT_PLUGIN_ID &&
                        rackViewportWidthDp >= 292f
                    val instRowModifier = if (useVerticalRack) {
                        if (isExtInst || isWavetableInst) {
                            Modifier.fillMaxWidth().wrapContentHeight()
                        } else if (isCompactFillInst) {
                            Modifier.fillMaxWidth().height(198.dp)
                        } else {
                            Modifier
                                .fillMaxWidth()
                                .height(216.dp)
                                .horizontalScroll(rememberScrollState())
                        }
                    } else {
                        Modifier.fillMaxHeight()
                    }
                    val fillInstWidth = useVerticalRack && isCompactFillInst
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
                                language = language,
                                isChecked = instChecked,
                                verticalRack = useVerticalRack,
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
                                    fillWidth = fillInstWidth,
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
                                    fillWidth = fillInstWidth,
                                    presetHeaderSlot = unifiedSynthHeader,
                                    onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                                    onParamChange = { id, v -> onParameterChange(inst.slotIndex, id, v) }
                                )
                                DemoProjectFactory.BUILTIN_FM_PLUGIN_ID -> FmSynthDeviceCard(
                                    device = inst,
                                    isChecked = instChecked,
                                    fillWidth = fillInstWidth,
                                    presetHeaderSlot = unifiedSynthHeader,
                                    onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                                    onParamChange = { id, v -> onParameterChange(inst.slotIndex, id, v) }
                                )
                                DemoProjectFactory.BUILTIN_GUITAR_PLUGIN_ID -> GuitarPluckDeviceCard(
                                    device = inst,
                                    isChecked = instChecked,
                                    fillWidth = fillInstWidth,
                                    presetHeaderSlot = unifiedSynthHeader,
                                    onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                                    onParamChange = { id, v -> onParameterChange(inst.slotIndex, id, v) }
                                )
                                DemoProjectFactory.BUILTIN_KEYS_PLUGIN_ID -> VintageKeysDeviceCard(
                                    device = inst,
                                    isChecked = instChecked,
                                    fillWidth = fillInstWidth,
                                    presetHeaderSlot = unifiedSynthHeader,
                                    onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                                    onParamChange = { id, v -> onParameterChange(inst.slotIndex, id, v) }
                                )
                                DemoProjectFactory.BUILTIN_WORLD_PLUGIN_ID -> WorldEthnicDeviceCard(
                                    device = inst,
                                    isChecked = instChecked,
                                    fillWidth = fillInstWidth,
                                    presetHeaderSlot = unifiedSynthHeader,
                                    onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                                    onParamChange = { id, v -> onParameterChange(inst.slotIndex, id, v) }
                                )
                                DemoProjectFactory.BUILTIN_SUB808_PLUGIN_ID -> Sub808BassDeviceCard(
                                    device = inst,
                                    isChecked = instChecked,
                                    fillWidth = fillInstWidth,
                                    presetHeaderSlot = unifiedSynthHeader,
                                    onToggleChecked = { toggleCheckedSlot(inst.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(inst.slotIndex) },
                                    onParamChange = { id, v -> onParameterChange(inst.slotIndex, id, v) }
                                )
                                else -> ChoirPadDeviceCard(
                                    device = inst,
                                    isChecked = instChecked,
                                    fillWidth = fillInstWidth,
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
                    val fillFxWidth = useVerticalRack && !isExtFx && rackViewportWidthDp >= 292f
                    Box(
                        modifier = (if (useVerticalRack) {
                            if (isExtFx) {
                                Modifier.fillMaxWidth().wrapContentHeight()
                            } else if (fillFxWidth) {
                                Modifier
                                    .fillMaxWidth()
                                    .height(198.dp)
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
                                shape = StudioRoundedShape(StudioTokens.RadiusMd)
                            )
                    ) {
                        CompositionLocalProvider(LocalDeviceCardMeta provides fxMeta) {
                        when {
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_FILTER_PLUGIN_ID -> {
                                StudioFilterDeviceCard(
                                    device = device,
                                    isChecked = devChecked,
                                    fillWidth = fillFxWidth,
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
                                    fillWidth = fillFxWidth,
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
                                    fillWidth = fillFxWidth,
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
                                    fillWidth = fillFxWidth,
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
                                    fillWidth = fillFxWidth,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_REVERB_PLUGIN_ID -> {
                                val isZhRev = language == AppLanguage.ZH_CN
                                val revPresets = remember(device.pluginId) { ReverbPresetCatalog.presetsForPlugin(device.pluginId) }
                                val matchedRevIdx = remember(revPresets, device.parameters) {
                                    findMatchingReverbPresetIndex(revPresets, device.parameters)
                                }
                                val applyRevPreset: (FxPresetSpec) -> Unit = { spec ->
                                    onParamGestureStart(device.slotIndex)
                                    spec.paramValues.entries.sortedBy { it.key }.forEach { (id, v) ->
                                        onParameterChange(device.slotIndex, id, v)
                                    }
                                }
                                HallReverbDeviceCard(
                                    device = device,
                                    isChecked = devChecked,
                                    fillWidth = fillFxWidth,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    presetHeaderSlot = { labelMaxW ->
                                        ReverbUnifiedPresetHeaderBar(
                                            presets = revPresets,
                                            matchedIndex = matchedRevIdx,
                                            accent = p.accentSecondary,
                                            isZh = isZhRev,
                                            maxLabelWidth = labelMaxW,
                                            onApplyPreset = applyRevPreset,
                                            onOpenMenu = { activeReverbPresetBrowserSlot = device.slotIndex }
                                        )
                                    },
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_PLATE_REVERB_PLUGIN_ID -> {
                                val isZhRev = language == AppLanguage.ZH_CN
                                val revPresets = remember(device.pluginId) { ReverbPresetCatalog.presetsForPlugin(device.pluginId) }
                                val matchedRevIdx = remember(revPresets, device.parameters) {
                                    findMatchingReverbPresetIndex(revPresets, device.parameters)
                                }
                                val applyRevPreset: (FxPresetSpec) -> Unit = { spec ->
                                    onParamGestureStart(device.slotIndex)
                                    spec.paramValues.entries.sortedBy { it.key }.forEach { (id, v) ->
                                        onParameterChange(device.slotIndex, id, v)
                                    }
                                }
                                StudioPlateReverbDeviceCard(
                                    device = device,
                                    language = language,
                                    isChecked = devChecked,
                                    fillWidth = fillFxWidth,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    presetHeaderSlot = { labelMaxW ->
                                        ReverbUnifiedPresetHeaderBar(
                                            presets = revPresets,
                                            matchedIndex = matchedRevIdx,
                                            accent = p.accentAmber,
                                            isZh = isZhRev,
                                            maxLabelWidth = labelMaxW,
                                            onApplyPreset = applyRevPreset,
                                            onOpenMenu = { activeReverbPresetBrowserSlot = device.slotIndex }
                                        )
                                    },
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_SPRING_REVERB_PLUGIN_ID -> {
                                val isZhRev = language == AppLanguage.ZH_CN
                                val revPresets = remember(device.pluginId) { ReverbPresetCatalog.presetsForPlugin(device.pluginId) }
                                val matchedRevIdx = remember(revPresets, device.parameters) {
                                    findMatchingReverbPresetIndex(revPresets, device.parameters)
                                }
                                val applyRevPreset: (FxPresetSpec) -> Unit = { spec ->
                                    onParamGestureStart(device.slotIndex)
                                    spec.paramValues.entries.sortedBy { it.key }.forEach { (id, v) ->
                                        onParameterChange(device.slotIndex, id, v)
                                    }
                                }
                                VintageSpringReverbDeviceCard(
                                    device = device,
                                    language = language,
                                    isChecked = devChecked,
                                    fillWidth = fillFxWidth,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    presetHeaderSlot = { labelMaxW ->
                                        ReverbUnifiedPresetHeaderBar(
                                            presets = revPresets,
                                            matchedIndex = matchedRevIdx,
                                            accent = p.accentLanBridge,
                                            isZh = isZhRev,
                                            maxLabelWidth = labelMaxW,
                                            onApplyPreset = applyRevPreset,
                                            onOpenMenu = { activeReverbPresetBrowserSlot = device.slotIndex }
                                        )
                                    },
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_FDN_REVERB_PLUGIN_ID -> {
                                val isZhRev = language == AppLanguage.ZH_CN
                                val revPresets = remember(device.pluginId) { ReverbPresetCatalog.presetsForPlugin(device.pluginId) }
                                val matchedRevIdx = remember(revPresets, device.parameters) {
                                    findMatchingReverbPresetIndex(revPresets, device.parameters)
                                }
                                val applyRevPreset: (FxPresetSpec) -> Unit = { spec ->
                                    onParamGestureStart(device.slotIndex)
                                    spec.paramValues.entries.sortedBy { it.key }.forEach { (id, v) ->
                                        onParameterChange(device.slotIndex, id, v)
                                    }
                                }
                                CloudFdnReverbDeviceCard(
                                    device = device,
                                    language = language,
                                    isChecked = devChecked,
                                    fillWidth = fillFxWidth,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    presetHeaderSlot = { labelMaxW ->
                                        ReverbUnifiedPresetHeaderBar(
                                            presets = revPresets,
                                            matchedIndex = matchedRevIdx,
                                            accent = p.accentSynth,
                                            isZh = isZhRev,
                                            maxLabelWidth = labelMaxW,
                                            onApplyPreset = applyRevPreset,
                                            onOpenMenu = { activeReverbPresetBrowserSlot = device.slotIndex }
                                        )
                                    },
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_PHASER_PLUGIN_ID -> {
                                JetPhaserDeviceCard(
                                    device = device,
                                    language = language,
                                    isChecked = devChecked,
                                    fillWidth = fillFxWidth,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_FLANGER_PLUGIN_ID -> {
                                TapeFlangerDeviceCard(
                                    device = device,
                                    language = language,
                                    isChecked = devChecked,
                                    fillWidth = fillFxWidth,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_TREMOLO_PLUGIN_ID -> {
                                AutoPanTremoloDeviceCard(
                                    device = device,
                                    language = language,
                                    isChecked = devChecked,
                                    fillWidth = fillFxWidth,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_SHIMMER_PLUGIN_ID -> {
                                val isZhRev = language == AppLanguage.ZH_CN
                                val revPresets = remember(device.pluginId) { ReverbPresetCatalog.presetsForPlugin(device.pluginId) }
                                val matchedRevIdx = remember(revPresets, device.parameters) {
                                    findMatchingReverbPresetIndex(revPresets, device.parameters)
                                }
                                val applyRevPreset: (FxPresetSpec) -> Unit = { spec ->
                                    onParamGestureStart(device.slotIndex)
                                    spec.paramValues.entries.sortedBy { it.key }.forEach { (id, v) ->
                                        onParameterChange(device.slotIndex, id, v)
                                    }
                                }
                                ShimmerReverbDeviceCard(
                                    device = device,
                                    language = language,
                                    isChecked = devChecked,
                                    fillWidth = fillFxWidth,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    presetHeaderSlot = { labelMaxW ->
                                        ReverbUnifiedPresetHeaderBar(
                                            presets = revPresets,
                                            matchedIndex = matchedRevIdx,
                                            accent = p.accentPluginAap,
                                            isZh = isZhRev,
                                            maxLabelWidth = labelMaxW,
                                            onApplyPreset = applyRevPreset,
                                            onOpenMenu = { activeReverbPresetBrowserSlot = device.slotIndex }
                                        )
                                    },
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_WIDENER_PLUGIN_ID -> {
                                StereoImagerDeviceCard(
                                    device = device,
                                    language = language,
                                    isChecked = devChecked,
                                    fillWidth = fillFxWidth,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_EQ8_PLUGIN_ID -> {
                                ProEq8DeviceCard(
                                    device = device,
                                    language = language,
                                    isChecked = devChecked,
                                    fillWidth = fillFxWidth,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_AUTOFILTER_PLUGIN_ID -> {
                                AutoFilterDeviceCard(
                                    device = device,
                                    language = language,
                                    isChecked = devChecked,
                                    fillWidth = fillFxWidth,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_GATE_PLUGIN_ID -> {
                                NoiseGateDeviceCard(
                                    device = device,
                                    language = language,
                                    isChecked = devChecked,
                                    fillWidth = fillFxWidth,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_LIMITER_PLUGIN_ID -> {
                                MasteringLimiterDeviceCard(
                                    device = device,
                                    language = language,
                                    isChecked = devChecked,
                                    fillWidth = fillFxWidth,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_VINYL_PLUGIN_ID -> {
                                VinylTapeDeviceCard(
                                    device = device,
                                    language = language,
                                    isChecked = devChecked,
                                    fillWidth = fillFxWidth,
                                    onToggleChecked = { toggleCheckedSlot(device.slotIndex) },
                                    onToggleBypass = { onToggleDeviceBypass(device.slotIndex) },
                                    headerDragModifier = dragHeaderMod,
                                    onParamChange = { id, v -> onParameterChange(device.slotIndex, id, v) },
                                    onRemove = { onRemoveDevice(device.slotIndex) }
                                )
                            }
                            device.backend == DeviceBackend.BUILTIN_FX && device.pluginId == DemoProjectFactory.BUILTIN_OTT_PLUGIN_ID -> {
                                MultibandOttDeviceCard(
                                    device = device,
                                    language = language,
                                    isChecked = devChecked,
                                    fillWidth = fillFxWidth,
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
                                    fillWidth = fillFxWidth,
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
                    val addShape = StudioRoundedShape(StudioTokens.RadiusMd)
                    if (useVerticalRack) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(addShape)
                                .background(p.bgPanel)
                                .glassBorder(addShape, strokeWidth = StudioTokens.BorderHairline)
                                .clickable { addFxMenuOpen = true },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, tint = p.accentSecondary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isUltraNarrowRack) "FX" else "FX / AAP",
                                color = p.textSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                style = CenteredCompactTextStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .width(if (isNarrowRack) 58.dp else 76.dp)
                                .clip(addShape)
                                .background(p.bgPanel)
                                .glassBorder(addShape, strokeWidth = StudioTokens.BorderHairline)
                                .clickable { addFxMenuOpen = true },
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, tint = p.accentSecondary, modifier = Modifier.size(if (isNarrowRack) 18.dp else 22.dp))
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = if (isNarrowRack) "FX" else "FX / AAP",
                                color = p.textSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                style = CenteredCompactTextStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    val isZhMenu = language == AppLanguage.ZH_CN
                    StudioDropdownMenu(expanded = addFxMenuOpen, onDismissRequest = { addFxMenuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(s.fxFilterTitle, color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.Tune, null, tint = p.accentFx, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_FILTER_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(s.fxEq3Title, color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.Equalizer, null, tint = p.accentFx, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_EQ3_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isZhMenu) "专业均衡 · Pro EQ 8" else "Pro EQ 8", color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.Equalizer, null, tint = p.accentFx, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_EQ8_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isZhMenu) "自动滤波 · Auto Filter" else "Auto Filter", color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.ShowChart, null, tint = p.accentSynth, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_AUTOFILTER_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(s.fxCompTitle, color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.Compress, null, tint = p.accentAmber, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_COMP_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isZhMenu) "噪声门 · Noise Gate" else "Noise Gate", color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.VolumeOff, null, tint = p.accentPluginClap, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_GATE_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isZhMenu) "母带限幅 · Limiter" else "Mastering Limiter", color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.VerticalAlignTop, null, tint = p.accentArm, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_LIMITER_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isZhMenu) "三段压缩 · OTT" else "OTT Multiband", color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.ViewColumn, null, tint = p.accentNeural, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_OTT_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(s.fxDriveTitle, color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.Whatshot, null, tint = p.accentArm, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_DRIVE_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isZhMenu) "黑胶磁带 · Tape & Vinyl" else "Tape & Vinyl", color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.Album, null, tint = p.accentLanBridge, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_VINYL_PLUGIN_ID) }
                        )
                        HorizontalDivider(color = p.borderHairline)
                        DropdownMenuItem(
                            text = { Text(s.fxChorusTitle, color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.BlurOn, null, tint = p.accentPlay, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_CHORUS_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isZhMenu) "喷射移相 · Jet Phaser" else "Jet Phaser", color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.Sync, null, tint = p.accentNeural, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_PHASER_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isZhMenu) "磁带镶边 · Tape Flanger" else "Tape Flanger", color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.Air, null, tint = p.accentPluginClap, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_FLANGER_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isZhMenu) "自动声像颤音 · Auto-Pan" else "Auto-Pan & Tremolo", color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.SwapHoriz, null, tint = p.accentLanBridge, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_TREMOLO_PLUGIN_ID) }
                        )
                        HorizontalDivider(color = p.borderHairline)
                        DropdownMenuItem(
                            text = { Text(s.fxReverbTitle, color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.Waves, null, tint = p.accentSecondary, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_REVERB_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isZhMenu) "金属板混响 · Studio Plate" else "Studio Plate", color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.Layers, null, tint = p.accentAmber, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_PLATE_REVERB_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isZhMenu) "复古弹簧 · Vintage Spring" else "Vintage Spring", color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.Timeline, null, tint = p.accentLanBridge, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_SPRING_REVERB_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isZhMenu) "云雾混响 · Cloud FDN" else "Cloud FDN Reverb", color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.Cloud, null, tint = p.accentSynth, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_FDN_REVERB_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isZhMenu) "辉光混响 · Shimmer" else "Shimmer Reverb", color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.AutoAwesome, null, tint = p.accentPluginAap, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_SHIMMER_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(s.fxDelayTitle, color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.GraphicEq, null, tint = p.accentPluginClap, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_DELAY_PLUGIN_ID) }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isZhMenu) "立体声扩宽 · Imager" else "Stereo Imager", color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.OpenInFull, null, tint = p.accentFx, modifier = Modifier.size(16.dp)) },
                            onClick = { addFxMenuOpen = false; onAddBuiltinFx(DemoProjectFactory.BUILTIN_WIDENER_PLUGIN_ID) }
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
                        .padding(StudioTokens.SpaceMd)
                        .verticalScroll(verticalScrollState, enabled = draggingFxIndex == null),
                    verticalArrangement = Arrangement.spacedBy(StudioTokens.SpaceMd),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    renderRackChildren()
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(StudioTokens.SpaceMd)
                        .horizontalScroll(scrollState, enabled = draggingFxIndex == null),
                    horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceMd),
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
                    .widthIn(max = (rackAvailW - 16.dp).coerceAtLeast(160.dp))
                    .shadow(20.dp, barShape, ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(barShape)
                    .background(p.bgElevated.copy(alpha = 0.96f))
                    .glassBorder(barShape)
                    .padding(horizontal = if (isNarrowRack) 8.dp else 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isNarrowRack) 6.dp else 10.dp)
            ) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = p.accentPrimary, modifier = Modifier.size(15.dp))
                Text(
                    text = if (isNarrowRack) "×${activeCheckedSlots.size}" else s.deviceBatchSelected(activeCheckedSlots.size),
                    color = p.textPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = CenteredCompactTextStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier
                        .clip(StudioRoundedShape(12.dp))
                        .background(if (anyActive) p.accentAmber.copy(alpha = 0.22f) else p.accentPlay.copy(alpha = 0.22f))
                        .clickable {
                            onSetDevicesBypassed(activeCheckedSlots, anyActive)
                        }
                        .padding(horizontal = if (isNarrowRack) 7.dp else 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        Icons.Default.PowerSettingsNew,
                        contentDescription = if (anyActive) s.deviceBypass else s.deviceActive,
                        tint = if (anyActive) p.accentAmber else p.accentPlay,
                        modifier = Modifier.size(13.dp)
                    )
                    if (!isUltraNarrowRack) {
                        Text(
                            text = if (anyActive) s.deviceBypass else s.deviceActive,
                            color = if (anyActive) p.accentAmber else p.accentPlay,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = CenteredCompactTextStyle,
                            maxLines = 1
                        )
                    }
                }
                if (deletableSlots.isNotEmpty()) {
                    if (!isUltraNarrowRack) {
                        Row(
                            modifier = Modifier
                                .clip(StudioRoundedShape(12.dp))
                                .background(p.accentArm.copy(alpha = 0.18f))
                                .clickable {
                                    onRemoveDevicesBatch(deletableSlots)
                                    checkedSlots = checkedSlots - deletableSlots
                                }
                                .padding(horizontal = if (isNarrowRack) 7.dp else 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Default.DeleteOutline, s.menuDelete, tint = p.accentArm, modifier = Modifier.size(13.dp))
                            if (!isNarrowRack) {
                                Text(
                                    s.menuDelete,
                                    color = p.accentArm,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    style = CenteredCompactTextStyle,
                                    maxLines = 1
                                )
                            }
                        }
                    } else {
                        Box {
                            IconToolButton(width = 22.dp, height = 22.dp, onClick = { batchMoreMenuOpen = true }) { fg ->
                                Icon(Icons.Default.MoreHoriz, contentDescription = s.toolbarMoreToolsMenu, tint = fg, modifier = Modifier.size(14.dp))
                            }
                            StudioDropdownMenu(
                                expanded = batchMoreMenuOpen,
                                onDismissRequest = { batchMoreMenuOpen = false }
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            s.menuDelete,
                                            color = p.accentArm,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            style = CenteredCompactTextStyle,
                                            maxLines = 1
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Default.DeleteOutline, null, tint = p.accentArm, modifier = Modifier.size(16.dp))
                                    },
                                    onClick = {
                                        batchMoreMenuOpen = false
                                        onRemoveDevicesBatch(deletableSlots)
                                        checkedSlots = checkedSlots - deletableSlots
                                    }
                                )
                            }
                        }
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
                    .padding(top = 6.dp, start = 8.dp, end = 8.dp)
                    .clip(StudioRoundedShape(12.dp))
                    .background(p.accentPrimary.copy(alpha = 0.94f))
                    .padding(horizontal = if (isNarrowRack) 8.dp else 12.dp, vertical = 4.dp)
            ) {
                Text(
                    text = s.deviceDropHint,
                    color = p.onAccent,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    style = CenteredCompactTextStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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

    activeReverbPresetBrowserSlot?.let { browserSlot ->
        val browserDevice = track.devices.firstOrNull {
            it.slotIndex == browserSlot &&
                it.backend == DeviceBackend.BUILTIN_FX &&
                ReverbPresetCatalog.presetsForPlugin(it.pluginId).isNotEmpty()
        }
        if (browserDevice == null) {
            LaunchedEffect(browserSlot) {
                activeReverbPresetBrowserSlot = null
            }
        } else {
            val isZhRev = language == AppLanguage.ZH_CN
            val browserPresets = remember(browserDevice.pluginId) {
                ReverbPresetCatalog.presetsForPlugin(browserDevice.pluginId)
            }
            val activeIdx = remember(browserPresets, browserDevice.parameters) {
                findMatchingReverbPresetIndex(browserPresets, browserDevice.parameters)
            }
            val browserAccent = reverbEngineAccent(browserDevice.pluginId, p)
            val browserTitle = reverbEngineTitle(browserDevice.pluginId, s, isZhRev)
            ReverbPresetBrowserDialog(
                engineTitle = browserTitle,
                engineSubtitle = browserDevice.displayName.takeIf { it.isNotBlank() && it != browserTitle },
                accent = browserAccent,
                language = language,
                presets = browserPresets,
                activePresetId = browserPresets.getOrNull(activeIdx)?.id,
                onSelectPreset = { spec ->
                    onParamGestureStart(browserSlot)
                    spec.paramValues.entries.sortedBy { it.key }.forEach { (id, v) ->
                        onParameterChange(browserSlot, id, v)
                    }
                },
                onDismiss = { activeReverbPresetBrowserSlot = null }
            )
        }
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
    fillWidth: Boolean = false,
    presetHeaderSlot: @Composable () -> Unit,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    onParamChange: (Int, Float) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val accent = p.accentAmber
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(470.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .border(if (isChecked) 1.6.dp else 0.dp, if (isChecked) p.accentPrimary else Color.Transparent, cardShape)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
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
    val accent = p.accentArm
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)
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
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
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
    fillWidth: Boolean = false,
    presetHeaderSlot: @Composable () -> Unit,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    onParamChange: (Int, Float) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val accent = p.accentPlay
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(480.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .border(if (isChecked) 1.6.dp else 0.dp, if (isChecked) p.accentPrimary else Color.Transparent, cardShape)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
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
    fillWidth: Boolean = false,
    presetHeaderSlot: @Composable () -> Unit,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    onParamChange: (Int, Float) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val accent = p.accentSynth
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(470.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .border(if (isChecked) 1.6.dp else 0.dp, if (isChecked) p.accentPrimary else Color.Transparent, cardShape)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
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
    fillWidth: Boolean = false,
    presetHeaderSlot: @Composable () -> Unit,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    onParamChange: (Int, Float) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val accent = p.accentNeural
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(460.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .border(if (isChecked) 1.6.dp else 0.dp, if (isChecked) p.accentPrimary else Color.Transparent, cardShape)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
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
    fillWidth: Boolean = false,
    presetHeaderSlot: @Composable () -> Unit,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    onParamChange: (Int, Float) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val accent = p.accentLanBridge
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(480.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .border(if (isChecked) 1.6.dp else 0.dp, if (isChecked) p.accentPrimary else Color.Transparent, cardShape)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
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
    fillWidth: Boolean = false,
    presetHeaderSlot: @Composable () -> Unit,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    onParamChange: (Int, Float) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val accent = p.accentFavorite
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(480.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .border(if (isChecked) 1.6.dp else 0.dp, if (isChecked) p.accentPrimary else Color.Transparent, cardShape)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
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
    fillWidth: Boolean = false,
    presetHeaderSlot: @Composable () -> Unit,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    onParamChange: (Int, Float) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val accent = p.accentSynth
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(480.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .border(if (isChecked) 1.6.dp else 0.dp, if (isChecked) p.accentPrimary else Color.Transparent, cardShape)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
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
    fillWidth: Boolean = false,
    presetHeaderSlot: @Composable () -> Unit,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    onParamChange: (Int, Float) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val accent = p.accentVocal
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(480.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .border(if (isChecked) 1.6.dp else 0.dp, if (isChecked) p.accentPrimary else Color.Transparent, cardShape)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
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
// BUILT-IN AUDIO EFFECT CARDS (12 Copyright-Free Stereo C++ DSP Processors)
// ============================================================================

@Composable
private fun ParametricEq3DeviceCard(
    device: DeviceModel,
    isChecked: Boolean,
    fillWidth: Boolean = false,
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
    val accent = p.accentFx
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(310.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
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
    fillWidth: Boolean = false,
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
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(330.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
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
    fillWidth: Boolean = false,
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
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(280.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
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
    fillWidth: Boolean = false,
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
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(280.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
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
    fillWidth: Boolean = false,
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
    val accent = p.accentFx
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(330.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DeviceHeaderRow(
            accent = accent,
            dragModifier = headerDragModifier,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                Icon(Icons.Default.DragIndicator, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(13.dp))
                Text(s.fxFilterTitle, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            },
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf("LP", "HP", "BP").forEachIndexed { idx, lbl ->
                        val sel = idx == modeIdx
                        Box(
                            modifier = Modifier
                                .height(18.dp)
                                .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                                .background(if (sel) accent else p.bgSurface)
                                .clickable { onParamChange(0, idx.toFloat()) }
                                .padding(horizontal = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = lbl,
                                color = if (sel) p.onAccent else p.textSecondary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                textAlign = TextAlign.Center,
                                style = CenteredCompactTextStyle
                            )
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
                drawPath(fill, Brush.verticalGradient(listOf(accent.copy(alpha = 0.30f), Color.Transparent)))
                drawPath(path, accent, style = Stroke(width = 2.dp.toPx()))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val hz = (40.0 * 450.0.pow(cutoff.toDouble())).toInt()
            val hzText = if (hz >= 1000) "%.1fk".format(hz / 1000f) else "${hz}Hz"
            StudioKnob(s.paramCutoff, cutoff, 0f, 1f, 0.68f, accent, valueText = hzText, knobSize = 40.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob(s.paramResonance, reso, 0f, 1f, 0.24f, accent, knobSize = 40.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Drive", drive, 0f, 1f, 0.12f, p.accentAmber, knobSize = 40.dp, onValueChange = { onParamChange(3, it) })
            StudioKnob("Mix", mix, 0f, 1f, 1.0f, p.accentSecondary, knobSize = 40.dp, onValueChange = { onParamChange(4, it) })
        }
    }
}

private fun findMatchingReverbPresetIndex(
    presets: List<FxPresetSpec>,
    params: List<ParameterModel>
): Int {
    if (presets.isEmpty() || params.isEmpty()) return -1
    val paramMap = params.associate { it.id to it.value }
    return presets.indexOfFirst { spec ->
        spec.paramValues.isNotEmpty() && spec.paramValues.all { (k, v) ->
            val cur = paramMap[k]
            cur != null && abs(cur - v) < 0.03f
        }
    }
}

private fun reverbEngineTitle(pluginId: String, s: AppStrings, isZh: Boolean): String = when (pluginId) {
    DemoProjectFactory.BUILTIN_PLATE_REVERB_PLUGIN_ID -> if (isZh) "金属板混响" else "Studio Plate"
    DemoProjectFactory.BUILTIN_SPRING_REVERB_PLUGIN_ID -> if (isZh) "复古弹簧" else "Vintage Spring"
    DemoProjectFactory.BUILTIN_FDN_REVERB_PLUGIN_ID -> if (isZh) "云雾混响" else "Cloud FDN"
    DemoProjectFactory.BUILTIN_SHIMMER_PLUGIN_ID -> if (isZh) "辉光混响" else "Shimmer"
    else -> s.fxReverbTitle
}

private fun reverbEngineAccent(pluginId: String, p: com.irideswave.app.ui.theme.StudioPalette): Color = when (pluginId) {
    DemoProjectFactory.BUILTIN_PLATE_REVERB_PLUGIN_ID -> p.accentAmber
    DemoProjectFactory.BUILTIN_SPRING_REVERB_PLUGIN_ID -> p.accentLanBridge
    DemoProjectFactory.BUILTIN_FDN_REVERB_PLUGIN_ID -> p.accentSynth
    DemoProjectFactory.BUILTIN_SHIMMER_PLUGIN_ID -> p.accentPluginAap
    else -> p.accentSecondary
}

@Composable
private fun ReverbUnifiedPresetHeaderBar(
    presets: List<FxPresetSpec>,
    matchedIndex: Int,
    accent: Color,
    isZh: Boolean,
    maxLabelWidth: Dp,
    onApplyPreset: (FxPresetSpec) -> Unit,
    onOpenMenu: () -> Unit
) {
    val matchedSpec = presets.getOrNull(matchedIndex)
    val label = when {
        matchedSpec != null -> if (isZh) matchedSpec.nameZh else matchedSpec.nameEn
        else -> if (isZh) "自定义" else "Custom"
    }
    val badge = if (matchedIndex >= 0) {
        "${matchedIndex + 1}/${presets.size}"
    } else {
        "·/${presets.size}"
    }
    val navEnabled = presets.isNotEmpty()
    UnifiedPresetHeaderBar(
        presetName = label,
        badgeText = badge,
        accent = accent,
        onPrev = {
            if (navEnabled) {
                val prevIdx = if (matchedIndex < 0) presets.lastIndex else (matchedIndex - 1 + presets.size) % presets.size
                onApplyPreset(presets[prevIdx])
            }
        },
        onNext = {
            if (navEnabled) {
                val nextIdx = if (matchedIndex < 0) 0 else (matchedIndex + 1) % presets.size
                onApplyPreset(presets[nextIdx])
            }
        },
        onOpenMenu = onOpenMenu,
        maxLabelWidth = maxLabelWidth,
        navEnabled = navEnabled
    )
}

@Composable
private fun ReverbDeviceHeader(
    title: String,
    accent: Color,
    bypassed: Boolean,
    isChecked: Boolean,
    dragModifier: Modifier,
    presetHeaderSlot: @Composable (maxLabelWidth: Dp) -> Unit,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    onRemove: () -> Unit
) {
    val p = LocalStudioPalette.current
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val availW = maxWidth
        if (availW >= 340.dp) {
            val labelMaxW = (availW - 282.dp).coerceIn(64.dp, 124.dp)
            DeviceHeaderRow(
                accent = accent,
                dragModifier = dragModifier,
                leading = {
                    StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                    DevicePowerToggleButton(bypassed = bypassed, accent = accent, onClick = onToggleBypass)
                    Icon(Icons.Default.DragIndicator, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(13.dp))
                    Text(
                        text = title,
                        color = p.textPrimary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                trailing = {
                    presetHeaderSlot(labelMaxW)
                    IconToolButton(width = 20.dp, height = 20.dp, onClick = onRemove) { fg ->
                        Icon(Icons.Default.Close, null, tint = fg, modifier = Modifier.size(12.dp))
                    }
                }
            )
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                DeviceHeaderRow(
                    accent = accent,
                    dragModifier = dragModifier,
                    leading = {
                        StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                        DevicePowerToggleButton(bypassed = bypassed, accent = accent, onClick = onToggleBypass)
                        Icon(Icons.Default.DragIndicator, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(13.dp))
                        Text(
                            text = title,
                            color = p.textPrimary,
                            fontSize = 11.5.sp,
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    presetHeaderSlot((availW - 116.dp).coerceAtLeast(88.dp))
                }
            }
        }
    }
}

@Composable
private fun ReverbPresetBrowserDialog(
    engineTitle: String,
    engineSubtitle: String?,
    accent: Color,
    language: AppLanguage,
    presets: List<FxPresetSpec>,
    activePresetId: String?,
    onSelectPreset: (FxPresetSpec) -> Unit,
    onDismiss: () -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    var search by remember { mutableStateOf("") }

    val filtered = remember(presets, search) {
        val q = search.trim().lowercase()
        if (q.isEmpty()) {
            presets
        } else {
            presets.filter { spec ->
                spec.nameZh.lowercase().contains(q) ||
                    spec.nameEn.lowercase().contains(q) ||
                    spec.subtitleZh.lowercase().contains(q) ||
                    spec.subtitleEn.lowercase().contains(q)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        // Dialog windows do not inherit the studio's scaled density — rescale so presets follow uiScale.
        ScaledUiOverlay {
            val shape = StudioRoundedShape(22.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.86f)
                    .widthIn(max = 520.dp)
                    .heightIn(max = 560.dp)
                    .shadow(28.dp, shape)
                    .clip(shape)
                    .background(p.bgElevated)
                    .glassBorder(shape)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Waves, null, tint = accent, modifier = Modifier.size(18.dp))
                        Column {
                            Text(
                                text = if (isZh) "$engineTitle 预设库（${presets.size}）"
                                else "$engineTitle Presets (${presets.size})",
                                color = p.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = buildString {
                                    if (!engineSubtitle.isNullOrBlank()) {
                                        append(engineSubtitle)
                                        append(" · ")
                                    }
                                    append(if (isZh) "点击预设立即应用参数" else "Tap a preset to apply instantly")
                                },
                                color = p.textMuted,
                                fontSize = 9.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconToolButton(width = 28.dp, height = 28.dp, onClick = onDismiss) { fg ->
                        Icon(Icons.Default.Close, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                    }
                }

                // Search bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(StudioRoundedShape(11.dp))
                        .background(p.bgPanel)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.Search, null, tint = p.textMuted, modifier = Modifier.size(15.dp))
                    BasicTextField(
                        value = search,
                        onValueChange = { search = it },
                        singleLine = true,
                        textStyle = TextStyle(color = p.textPrimary, fontSize = 12.sp),
                        cursorBrush = SolidColor(accent),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (search.isEmpty()) {
                                Text(
                                    if (isZh) "搜索预设名称或描述…" else "Search presets...",
                                    color = p.textMuted,
                                    fontSize = 11.5.sp
                                )
                            }
                            inner()
                        }
                    )
                    if (search.isNotEmpty()) {
                        Icon(
                            Icons.Default.Close, null, tint = p.textMuted,
                            modifier = Modifier.size(14.dp).clickable { search = "" }
                        )
                    }
                }

                if (filtered.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isZh) "未找到匹配的混响预设" else "No matching reverb presets",
                            color = p.textMuted,
                            fontSize = 12.sp
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        itemsIndexed(filtered, key = { _, spec -> spec.id }) { idx, spec ->
                            val active = spec.id == activePresetId
                            val primaryName = if (isZh) spec.nameZh else spec.nameEn
                            val secondaryName = if (isZh) spec.nameEn else spec.nameZh
                            val subtitle = if (isZh) spec.subtitleZh else spec.subtitleEn
                            val rowShape = StudioRoundedShape(12.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(rowShape)
                                    .background(if (active) accent.copy(alpha = 0.20f) else p.bgPanel)
                                    .border(
                                        width = if (active) 1.2.dp else 0.6.dp,
                                        color = if (active) accent else p.borderHairline,
                                        shape = rowShape
                                    )
                                    .clickable {
                                        onSelectPreset(spec)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 11.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(if (active) accent else accent.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${idx + 1}",
                                        color = if (active) p.onAccent else accent,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(1.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = primaryName,
                                            color = if (active) p.textPrimary else p.textPrimary.copy(alpha = 0.92f),
                                            fontSize = 12.sp,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = secondaryName,
                                            color = p.textMuted,
                                            fontSize = 9.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = subtitle,
                                        color = p.textSecondary,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (active) {
                                    Icon(Icons.Default.Check, null, tint = accent, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HallReverbDeviceCard(
    device: DeviceModel,
    isChecked: Boolean = false,
    fillWidth: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    headerDragModifier: Modifier = Modifier,
    presetHeaderSlot: @Composable (maxLabelWidth: Dp) -> Unit = {},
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
    val accent = p.accentSecondary
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(380.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ReverbDeviceHeader(
            title = s.fxReverbTitle,
            accent = accent,
            bypassed = device.bypassed,
            isChecked = isChecked,
            dragModifier = headerDragModifier,
            presetHeaderSlot = presetHeaderSlot,
            onToggleChecked = onToggleChecked,
            onToggleBypass = onToggleBypass,
            onRemove = onRemove
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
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
                drawPath(path, accent, style = Stroke(width = 2.dp.toPx()))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Room", room, 0f, 1f, 0.72f, accent, knobSize = 36.dp, onValueChange = { onParamChange(0, it) })
            StudioKnob("Damp", damp, 0f, 1f, 0.40f, accent, knobSize = 36.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Width", width, 0f, 1f, 0.85f, p.accentFx, knobSize = 36.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Mix", mix, 0f, 1f, 0.35f, p.accentPrimary, knobSize = 36.dp, onValueChange = { onParamChange(3, it) })
        }
    }
}

@Composable
private fun StereoDelayDeviceCard(
    device: DeviceModel,
    isChecked: Boolean = false,
    fillWidth: Boolean = false,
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
    val accent = p.accentPluginClap
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(280.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DeviceHeaderRow(
            accent = accent,
            dragModifier = headerDragModifier,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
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
            StudioKnob("Time", time, 0.125f, 2.0f, 0.75f, accent, valueText = "%.2fB".format(time), knobSize = 40.dp, onValueChange = { onParamChange(0, it) })
            StudioKnob("FB", fb, 0f, 0.85f, 0.42f, accent, knobSize = 40.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Damp", damp, 0f, 1f, 0.35f, p.accentPrimary, knobSize = 40.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Mix", mix, 0f, 1f, 0.30f, p.accentAmber, knobSize = 40.dp, onValueChange = { onParamChange(3, it) })
        }
    }
}

@Composable
private fun JetPhaserDeviceCard(
    device: DeviceModel,
    language: AppLanguage,
    isChecked: Boolean = false,
    fillWidth: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    headerDragModifier: Modifier = Modifier,
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    fun paramVal(id: Int, def: Float) = device.parameters.firstOrNull { it.id == id }?.value ?: def
    val rate = paramVal(0, 0.32f)
    val depth = paramVal(1, 0.68f)
    val fb = paramVal(2, 0.45f)
    val center = paramVal(3, 0.48f)
    val mix = paramVal(4, 0.50f)
    val accent = p.accentNeural
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(310.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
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
                Text(if (isZh) "喷射移相" else "Jet Phaser", color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                .background(p.bgDeepest)
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val path = Path()
                val steps = 64
                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    val sweep = (t - center) * (4f + depth * 6f)
                    val notch = (0.5f + 0.5f * sin((sweep * PI).toDouble()).toFloat())
                    val peak = 0.25f + (0.70f - notch * (0.45f + kotlin.math.abs(fb) * 0.45f)) * (0.55f + mix * 0.45f)
                    val x = t * size.width
                    val y = size.height * (1f - peak.coerceIn(0.06f, 0.96f))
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
            StudioKnob("Rate", rate, 0f, 1f, 0.32f, accent, valueText = "%.1fHz".format(0.1f + rate * 6f), knobSize = 36.dp, onValueChange = { onParamChange(0, it) })
            StudioKnob("Depth", depth, 0f, 1f, 0.68f, accent, knobSize = 36.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("FB", fb, -0.9f, 0.9f, 0.45f, p.accentPrimary, valueText = "%+.0f%%".format(fb * 100f), knobSize = 36.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Center", center, 0f, 1f, 0.48f, p.accentSecondary, knobSize = 36.dp, onValueChange = { onParamChange(3, it) })
            StudioKnob("Mix", mix, 0f, 1f, 0.50f, p.accentAmber, knobSize = 36.dp, onValueChange = { onParamChange(4, it) })
        }
    }
}

@Composable
private fun TapeFlangerDeviceCard(
    device: DeviceModel,
    language: AppLanguage,
    isChecked: Boolean = false,
    fillWidth: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    headerDragModifier: Modifier = Modifier,
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    fun paramVal(id: Int, def: Float) = device.parameters.firstOrNull { it.id == id }?.value ?: def
    val rate = paramVal(0, 0.26f)
    val depth = paramVal(1, 0.62f)
    val fb = paramVal(2, 0.52f)
    val dly = paramVal(3, 0.28f)
    val mix = paramVal(4, 0.50f)
    val accent = p.accentPluginClap
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(310.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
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
                Text(if (isZh) "磁带镶边" else "Tape Flanger", color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                .background(p.bgDeepest)
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val path = Path()
                val steps = 72
                val densityFreq = 3.5f + dly * 9.5f
                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    val comb = kotlin.math.abs(sin(((t * densityFreq) * PI).toDouble()).toFloat())
                    val amp = 0.20f + comb * (0.45f + kotlin.math.abs(fb) * 0.35f) * (0.5f + depth * 0.5f)
                    val x = t * size.width
                    val y = size.height * (1f - amp.coerceIn(0.05f, 0.96f))
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, accent, style = Stroke(width = 1.8.dp.toPx()))
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Rate", rate, 0f, 1f, 0.26f, accent, valueText = "%.1fHz".format(0.08f + rate * 4.5f), knobSize = 36.dp, onValueChange = { onParamChange(0, it) })
            StudioKnob("Depth", depth, 0f, 1f, 0.62f, accent, knobSize = 36.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("FB", fb, -0.88f, 0.88f, 0.52f, p.accentPrimary, valueText = "%+.0f%%".format(fb * 100f), knobSize = 36.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Delay", dly, 0f, 1f, 0.28f, p.accentSecondary, valueText = "%.1fms".format(0.5f + dly * 9.5f), knobSize = 36.dp, onValueChange = { onParamChange(3, it) })
            StudioKnob("Mix", mix, 0f, 1f, 0.50f, p.accentAmber, knobSize = 36.dp, onValueChange = { onParamChange(4, it) })
        }
    }
}

@Composable
private fun AutoPanTremoloDeviceCard(
    device: DeviceModel,
    language: AppLanguage,
    isChecked: Boolean = false,
    fillWidth: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    headerDragModifier: Modifier = Modifier,
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    fun paramVal(id: Int, def: Float) = device.parameters.firstOrNull { it.id == id }?.value ?: def
    val rate = paramVal(0, 0.40f)
    val depth = paramVal(1, 0.65f)
    val stereo = paramVal(2, 0.50f)
    val shape = paramVal(3, 0.20f)
    val mix = paramVal(4, 1.0f)
    val accent = p.accentLanBridge
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(310.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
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
                Text(if (isZh) "自动声像颤音" else "Auto-Pan", color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                .background(p.bgDeepest)
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val pathL = Path()
                val pathR = Path()
                val steps = 60
                val cycles = 1.5f + rate * 3.5f
                val midY = size.height * 0.5f
                val phaseRad = stereo * PI
                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    val rawL = sin((t * cycles * 2.0 * PI)).toFloat()
                    val rawR = sin((t * cycles * 2.0 * PI) + phaseRad).toFloat()
                    val shapedL = (rawL * (1f + shape * 2.2f)).coerceIn(-1f, 1f)
                    val shapedR = (rawR * (1f + shape * 2.2f)).coerceIn(-1f, 1f)
                    val x = t * size.width
                    val yL = midY - shapedL * size.height * 0.40f * depth
                    val yR = midY - shapedR * size.height * 0.40f * depth
                    if (i == 0) {
                        pathL.moveTo(x, yL); pathR.moveTo(x, yR)
                    } else {
                        pathL.lineTo(x, yL); pathR.lineTo(x, yR)
                    }
                }
                drawLine(p.borderHairline, Offset(0f, midY), Offset(size.width, midY), strokeWidth = 1f)
                drawPath(pathR, p.accentSecondary.copy(alpha = 0.65f), style = Stroke(width = 1.6.dp.toPx()))
                drawPath(pathL, accent, style = Stroke(width = 2.dp.toPx()))
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Rate", rate, 0f, 1f, 0.40f, accent, valueText = "%.1fHz".format(0.4f + rate * 14f), knobSize = 36.dp, onValueChange = { onParamChange(0, it) })
            StudioKnob("Depth", depth, 0f, 1f, 0.65f, accent, knobSize = 36.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Stereo", stereo, 0f, 1f, 0.50f, p.accentSecondary, valueText = "%.0f°".format(stereo * 180f), knobSize = 36.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Shape", shape, 0f, 1f, 0.20f, p.accentPrimary, knobSize = 36.dp, onValueChange = { onParamChange(3, it) })
            StudioKnob("Mix", mix, 0f, 1f, 1.0f, p.accentPlay, knobSize = 36.dp, onValueChange = { onParamChange(4, it) })
        }
    }
}

@Composable
private fun ShimmerReverbDeviceCard(
    device: DeviceModel,
    language: AppLanguage,
    isChecked: Boolean = false,
    fillWidth: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    headerDragModifier: Modifier = Modifier,
    presetHeaderSlot: @Composable (maxLabelWidth: Dp) -> Unit = {},
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    fun paramVal(id: Int, def: Float) = device.parameters.firstOrNull { it.id == id }?.value ?: def
    val decay = paramVal(0, 0.78f)
    val shimmer = paramVal(1, 0.48f)
    val damp = paramVal(2, 0.38f)
    val tone = paramVal(3, 0.65f)
    val mix = paramVal(4, 0.38f)
    val accent = p.accentPluginAap
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(380.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ReverbDeviceHeader(
            title = if (isZh) "辉光混响" else "Shimmer",
            accent = accent,
            bypassed = device.bypassed,
            isChecked = isChecked,
            dragModifier = headerDragModifier,
            presetHeaderSlot = presetHeaderSlot,
            onToggleChecked = onToggleChecked,
            onToggleBypass = onToggleBypass,
            onRemove = onRemove
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                .background(p.bgDeepest)
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val basePath = Path()
                val haloPath = Path()
                val fillHalo = Path()
                val steps = 48
                fillHalo.moveTo(0f, size.height)
                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    val env = exp((-t * (4.6f - decay * 3.4f)).toDouble()).toFloat()
                    val octRise = (t * 2.2f).coerceAtMost(1f) * env * shimmer
                    val x = t * size.width
                    val yBase = size.height * (1f - env * (0.25f + mix * 0.65f))
                    val yHalo = size.height * (1f - (env * 0.55f + octRise * 0.45f) * (0.35f + mix * 0.60f)).coerceIn(0.04f, 0.98f)
                    if (i == 0) {
                        basePath.moveTo(x, yBase)
                        haloPath.moveTo(x, yHalo)
                    } else {
                        basePath.lineTo(x, yBase)
                        haloPath.lineTo(x, yHalo)
                    }
                    fillHalo.lineTo(x, yHalo)
                }
                fillHalo.lineTo(size.width, size.height)
                fillHalo.close()
                drawPath(fillHalo, Brush.verticalGradient(listOf(accent.copy(alpha = 0.28f), Color.Transparent)))
                drawPath(haloPath, p.accentNeural.copy(alpha = 0.78f), style = Stroke(width = 1.5.dp.toPx()))
                drawPath(basePath, accent, style = Stroke(width = 2.dp.toPx()))
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Decay", decay, 0f, 1f, 0.78f, accent, knobSize = 36.dp, onValueChange = { onParamChange(0, it) })
            StudioKnob("Shimmer", shimmer, 0f, 1f, 0.48f, p.accentNeural, knobSize = 36.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Damp", damp, 0f, 1f, 0.38f, p.accentSecondary, knobSize = 36.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Tone", tone, 0f, 1f, 0.65f, p.accentPrimary, knobSize = 36.dp, onValueChange = { onParamChange(3, it) })
            StudioKnob("Mix", mix, 0f, 1f, 0.38f, p.accentPlay, knobSize = 36.dp, onValueChange = { onParamChange(4, it) })
        }
    }
}

@Composable
private fun StudioPlateReverbDeviceCard(
    device: DeviceModel,
    language: AppLanguage,
    isChecked: Boolean = false,
    fillWidth: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    headerDragModifier: Modifier = Modifier,
    presetHeaderSlot: @Composable (maxLabelWidth: Dp) -> Unit = {},
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    fun pv(id: Int, def: Float) = (device.parameters.firstOrNull { it.id == id }?.value ?: def).coerceIn(0f, 1f)
    val preDelay = pv(0, 0.15f)
    val decay = pv(1, 0.68f)
    val damp = pv(2, 0.38f)
    val mod = pv(3, 0.32f)
    val tone = pv(4, 0.62f)
    val mix = pv(5, 0.35f)
    val accent = p.accentAmber
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(400.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ReverbDeviceHeader(
            title = if (isZh) "金属板混响" else "Studio Plate",
            accent = accent,
            bypassed = device.bypassed,
            isChecked = isChecked,
            dragModifier = headerDragModifier,
            presetHeaderSlot = presetHeaderSlot,
            onToggleChecked = onToggleChecked,
            onToggleBypass = onToggleBypass,
            onRemove = onRemove
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                .background(p.bgDeepest)
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val preX = w * (preDelay * 0.28f).coerceIn(0f, 0.28f)

                // Subtle metallic plate sheen wash
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, accent.copy(alpha = 0.06f), Color.Transparent)
                    ),
                    size = size
                )

                // Pre-delay gap indicator
                if (preX > 1.5f) {
                    drawRect(
                        color = accent.copy(alpha = 0.08f),
                        topLeft = Offset.Zero,
                        size = Size(preX, h)
                    )
                    drawLine(
                        color = p.accentSecondary.copy(alpha = 0.65f),
                        start = Offset(preX, 0f),
                        end = Offset(preX, h),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f))
                    )
                }

                // High-density golden metallic impulse reflections
                val span = (w - preX).coerceAtLeast(1f)
                val pulseCount = 42
                val decayRate = 4.9f - decay * 3.5f
                for (i in 0 until pulseCount) {
                    val t = i.toFloat() / (pulseCount - 1).coerceAtLeast(1)
                    val shimmerRipple = 1f + sin(i * 1.9f + mod * 6.0f) * (0.14f + mod * 0.14f)
                    val dampAtten = 1f - t * damp * 0.52f
                    val env = exp((-t * decayRate).toDouble()).toFloat() * dampAtten
                    val barH = (env * shimmerRipple * (0.32f + mix * 0.66f) * h).coerceIn(1.5f, h * 0.96f)
                    val px = preX + t * span
                    val barAlpha = ((0.24f + env * 0.55f) * (0.6f + tone * 0.4f)).coerceIn(0.10f, 0.85f)
                    val barColor = if (i % 3 == 0) p.accentPrimary else accent
                    drawLine(
                        color = barColor.copy(alpha = barAlpha),
                        start = Offset(px, h),
                        end = Offset(px, h - barH),
                        strokeWidth = 1.3.dp.toPx()
                    )
                }

                // Velvet plate decay envelope overlay
                val envPath = Path()
                val fillPath = Path()
                val steps = 44
                fillPath.moveTo(preX, h)
                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    val env = exp((-t * decayRate).toDouble()).toFloat()
                    val dampAtten = 1f - t * damp * 0.42f
                    val modWobble = 1f + sin(t * 22f + mod * 4f) * mod * 0.06f
                    val px = preX + t * span
                    val py = h * (1f - (env * dampAtten * modWobble * (0.30f + mix * 0.64f)).coerceIn(0.02f, 0.96f))
                    if (i == 0) envPath.moveTo(px, py) else envPath.lineTo(px, py)
                    fillPath.lineTo(px, py)
                }
                fillPath.lineTo(w, h)
                fillPath.close()
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(listOf(accent.copy(alpha = 0.22f), Color.Transparent))
                )
                drawPath(
                    path = envPath,
                    color = accent,
                    style = Stroke(width = 1.7.dp.toPx())
                )
                // Input dry impulse transient
                drawLine(
                    color = p.textPrimary.copy(alpha = 0.55f),
                    start = Offset(1.dp.toPx(), h),
                    end = Offset(1.dp.toPx(), h * 0.14f),
                    strokeWidth = 1.6.dp.toPx()
                )
            }
        }

        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentAlignment = Alignment.Center
        ) {
            val useTwoRows = maxWidth < 324.dp
            val ks = if (useTwoRows) 28.dp else 32.dp
            val preMs = (preDelay * 120f).roundToInt()
            val decaySec = 0.4f + decay * 4.8f
            val knobs: List<@Composable () -> Unit> = listOf(
                { StudioKnob("Pre-Dly", preDelay, 0f, 1f, 0.15f, p.accentSecondary, valueText = "${preMs}ms", knobSize = ks, onValueChange = { onParamChange(0, it) }) },
                { StudioKnob("Decay", decay, 0f, 1f, 0.68f, accent, valueText = "%.1fs".format(decaySec), knobSize = ks, onValueChange = { onParamChange(1, it) }) },
                { StudioKnob("Damp", damp, 0f, 1f, 0.38f, p.accentFx, valueText = "${(damp * 100f).roundToInt()}%", knobSize = ks, onValueChange = { onParamChange(2, it) }) },
                { StudioKnob("Mod", mod, 0f, 1f, 0.32f, p.accentNeural, valueText = "${(mod * 100f).roundToInt()}%", knobSize = ks, onValueChange = { onParamChange(3, it) }) },
                { StudioKnob("Tone", tone, 0f, 1f, 0.62f, p.accentPrimary, valueText = "${(tone * 100f).roundToInt()}%", knobSize = ks, onValueChange = { onParamChange(4, it) }) },
                { StudioKnob("Mix", mix, 0f, 1f, 0.35f, p.accentPlay, valueText = "${(mix * 100f).roundToInt()}%", knobSize = ks, onValueChange = { onParamChange(5, it) }) }
            )
            if (useTwoRows) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        knobs[0](); knobs[1](); knobs[2]()
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        knobs[3](); knobs[4](); knobs[5]()
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    knobs.forEach { it() }
                }
            }
        }
    }
}

@Composable
private fun VintageSpringReverbDeviceCard(
    device: DeviceModel,
    language: AppLanguage,
    isChecked: Boolean = false,
    fillWidth: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    headerDragModifier: Modifier = Modifier,
    presetHeaderSlot: @Composable (maxLabelWidth: Dp) -> Unit = {},
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    fun pv(id: Int, def: Float) = (device.parameters.firstOrNull { it.id == id }?.value ?: def).coerceIn(0f, 1f)
    val dwell = pv(0, 0.58f)
    val drip = pv(1, 0.52f)
    val tone = pv(2, 0.55f)
    val tension = pv(3, 0.45f)
    val mix = pv(4, 0.36f)
    val accent = p.accentLanBridge
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(392.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ReverbDeviceHeader(
            title = if (isZh) "复古弹簧" else "Vintage Spring",
            accent = accent,
            bypassed = device.bypassed,
            isChecked = isChecked,
            dragModifier = headerDragModifier,
            presetHeaderSlot = presetHeaderSlot,
            onToggleChecked = onToggleChecked,
            onToggleBypass = onToggleBypass,
            onRemove = onRemove
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                .background(p.bgDeepest)
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val midY = h * 0.5f
                val padX = 4.dp.toPx()
                val span = (w - padX * 2f).coerceAtLeast(1f)

                // Tank top/bottom mounting rails
                drawLine(p.borderHairline, Offset(0f, 1.dp.toPx()), Offset(w, 1.dp.toPx()), strokeWidth = 0.8.dp.toPx())
                drawLine(p.borderHairline, Offset(0f, h - 1.dp.toPx()), Offset(w, h - 1.dp.toPx()), strokeWidth = 0.8.dp.toPx())

                val turns = 8f + tension * 12f
                val steps = 110
                val backPath = Path()
                val frontPath = Path()
                val dampRate = 3.1f - dwell * 2.1f

                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    val decayEnv = exp((-t * dampRate).toDouble()).toFloat()
                    val dripBounce = 1f + sin(t * 2.0 * PI * 3.0).toFloat() * drip * 0.28f * (1f - t * 0.5f)
                    val radius = ((0.22f + mix * 0.22f + dwell * 0.16f) * h * (0.48f + decayEnv * 0.52f) * dripBounce)
                        .coerceIn(2.5f, h * 0.44f)
                    val angle = t * turns * 2.0 * PI
                    val chirpShift = (sin(angle * 0.5) * drip * 0.08f).toFloat()
                    val px = (padX + t * span + chirpShift * 14f).coerceIn(padX, w - padX)
                    val yFront = midY + sin(angle).toFloat() * radius
                    val yBack = midY + sin(angle + PI * 0.85).toFloat() * radius * 0.78f
                    if (i == 0) {
                        frontPath.moveTo(px, yFront)
                        backPath.moveTo(px, yBack)
                    } else {
                        frontPath.lineTo(px, yFront)
                        backPath.lineTo(px, yBack)
                    }
                }

                // Rear shadow helical coil for spring tank depth
                drawPath(
                    path = backPath,
                    color = p.accentAmber.copy(alpha = (0.20f + tone * 0.26f).coerceIn(0.18f, 0.48f)),
                    style = Stroke(width = 1.3.dp.toPx())
                )
                // Primary spring coil
                drawPath(
                    path = frontPath,
                    brush = Brush.horizontalGradient(
                        colors = listOf(accent, p.accentAmber, accent.copy(alpha = 0.65f + dwell * 0.3f))
                    ),
                    style = Stroke(width = 1.85.dp.toPx())
                )
                // Left/right transducer anchor pins
                drawCircle(color = accent, radius = 2.6.dp.toPx(), center = Offset(padX, midY))
                drawCircle(color = p.accentAmber, radius = 2.6.dp.toPx(), center = Offset(w - padX, midY))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Dwell", dwell, 0f, 1f, 0.58f, accent, valueText = "${(dwell * 100f).roundToInt()}%", knobSize = 36.dp, onValueChange = { onParamChange(0, it) })
            StudioKnob("Drip", drip, 0f, 1f, 0.52f, p.accentAmber, valueText = "${(drip * 100f).roundToInt()}%", knobSize = 36.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Tone", tone, 0f, 1f, 0.55f, p.accentPrimary, valueText = "${(tone * 100f).roundToInt()}%", knobSize = 36.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Tension", tension, 0f, 1f, 0.45f, p.accentSecondary, valueText = "${(tension * 100f).roundToInt()}%", knobSize = 36.dp, onValueChange = { onParamChange(3, it) })
            StudioKnob("Mix", mix, 0f, 1f, 0.36f, p.accentPlay, valueText = "${(mix * 100f).roundToInt()}%", knobSize = 36.dp, onValueChange = { onParamChange(4, it) })
        }
    }
}

@Composable
private fun CloudFdnReverbDeviceCard(
    device: DeviceModel,
    language: AppLanguage,
    isChecked: Boolean = false,
    fillWidth: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    headerDragModifier: Modifier = Modifier,
    presetHeaderSlot: @Composable (maxLabelWidth: Dp) -> Unit = {},
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    fun pv(id: Int, def: Float) = (device.parameters.firstOrNull { it.id == id }?.value ?: def).coerceIn(0f, 1f)
    val preDelay = pv(0, 0.22f)
    val decay = pv(1, 0.82f)
    val sizeVal = pv(2, 0.72f)
    val mod = pv(3, 0.42f)
    val airDamp = pv(4, 0.32f)
    val lowCut = pv(5, 0.28f)
    val mix = pv(6, 0.42f)
    val accent = p.accentSynth
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(416.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ReverbDeviceHeader(
            title = if (isZh) "云雾混响" else "Cloud FDN",
            accent = accent,
            bypassed = device.bypassed,
            isChecked = isChecked,
            dragModifier = headerDragModifier,
            presetHeaderSlot = presetHeaderSlot,
            onToggleChecked = onToggleChecked,
            onToggleBypass = onToggleBypass,
            onRemove = onRemove
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                .background(p.bgDeepest)
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val preX = w * (preDelay * 0.22f).coerceIn(0f, 0.22f)
                val spreadW = ((w - preX) * (0.42f + sizeVal * 0.58f)).coerceAtLeast(16f)

                if (preX > 1.5f) {
                    drawLine(
                        color = p.accentSecondary.copy(alpha = 0.55f),
                        start = Offset(preX, 0f),
                        end = Offset(preX, h),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 3f))
                    )
                }

                // 8-channel nebula diffusion cloud blooms
                val channelColors = listOf(accent, p.accentFx, p.accentNeural, p.accentPluginAap)
                val decayRate = 4.2f - decay * 3.1f
                for (ch in 0 until 8) {
                    val u = ch.toFloat() / 7f
                    val modShift = sin(ch * 1.45f + mod * 5.2f) * mod * 0.14f
                    val cx = (preX + u * spreadW + modShift * 26f).coerceIn(preX + 2f, w - 2f)
                    val env = exp((-u * decayRate * 0.72f).toDouble()).toFloat()
                    val airFade = 1f - u * airDamp * 0.45f
                    val cy = (h * (0.68f - env * (0.28f + mix * 0.24f) + modShift * 0.6f)).coerceIn(h * 0.2f, h * 0.85f)
                    val radius = ((8f + sizeVal * 18f) * (0.65f + decay * 0.45f) * airFade).dp.toPx().coerceAtLeast(6f)
                    val col = channelColors[ch % channelColors.size]
                    val alphaPeak = ((0.14f + mix * 0.22f) * (0.55f + env * 0.45f) * airFade).coerceIn(0.06f, 0.34f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(col.copy(alpha = alphaPeak), Color.Transparent),
                            center = Offset(cx, cy),
                            radius = radius
                        ),
                        radius = radius,
                        center = Offset(cx, cy)
                    )
                    // Crisp diffusion node dot
                    drawCircle(
                        color = col.copy(alpha = (0.45f + env * 0.4f).coerceIn(0.25f, 0.85f)),
                        radius = 1.6.dp.toPx(),
                        center = Offset(cx, cy)
                    )
                }

                // Soft dome diffusion tail envelope
                val domePath = Path()
                val domeFill = Path()
                val steps = 48
                val lowCutInset = lowCut * 0.10f
                domeFill.moveTo(preX, h)
                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    val rise = (t / (0.14f + sizeVal * 0.16f)).coerceIn(0f, 1f)
                    val decayTail = exp((-t * decayRate).toDouble()).toFloat()
                    val airSoft = 1f - t * airDamp * 0.42f
                    val cloudWave = 1f + sin(t * 14f + mod * 4.5f) * mod * 0.08f
                    val amp = rise * (0.35f + 0.65f * decayTail) * airSoft * cloudWave * (0.32f + mix * 0.62f)
                    val px = preX + (t * (1f - lowCutInset) + lowCutInset * 0.5f) * spreadW
                    val py = h * (1f - amp.coerceIn(0.03f, 0.94f))
                    if (i == 0) domePath.moveTo(px, py) else domePath.lineTo(px, py)
                    domeFill.lineTo(px, py)
                }
                domeFill.lineTo(preX + spreadW, h)
                domeFill.close()
                drawPath(
                    path = domeFill,
                    brush = Brush.verticalGradient(listOf(accent.copy(alpha = 0.20f), Color.Transparent))
                )
                drawPath(
                    path = domePath,
                    brush = Brush.horizontalGradient(listOf(accent, p.accentFx, p.accentNeural.copy(alpha = 0.85f))),
                    style = Stroke(width = 1.7.dp.toPx())
                )
            }
        }

        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentAlignment = Alignment.Center
        ) {
            val useTwoRows = maxWidth < 368.dp
            val ks = if (useTwoRows) 26.dp else 30.dp
            val preMs = (preDelay * 140f).roundToInt()
            val decaySec = 0.5f + decay * 9.5f
            val loCutHz = (40f + lowCut * 380f).roundToInt()
            val knobs: List<@Composable () -> Unit> = listOf(
                { StudioKnob("Pre-Dly", preDelay, 0f, 1f, 0.22f, p.accentSecondary, valueText = "${preMs}ms", knobSize = ks, onValueChange = { onParamChange(0, it) }) },
                { StudioKnob("Decay", decay, 0f, 1f, 0.82f, accent, valueText = "%.1fs".format(decaySec), knobSize = ks, onValueChange = { onParamChange(1, it) }) },
                { StudioKnob("Size", sizeVal, 0f, 1f, 0.72f, p.accentFx, valueText = "${(sizeVal * 100f).roundToInt()}%", knobSize = ks, onValueChange = { onParamChange(2, it) }) },
                { StudioKnob("Mod", mod, 0f, 1f, 0.42f, p.accentNeural, valueText = "${(mod * 100f).roundToInt()}%", knobSize = ks, onValueChange = { onParamChange(3, it) }) },
                { StudioKnob("Air", airDamp, 0f, 1f, 0.32f, p.accentPluginAap, valueText = "${(airDamp * 100f).roundToInt()}%", knobSize = ks, onValueChange = { onParamChange(4, it) }) },
                { StudioKnob("LoCut", lowCut, 0f, 1f, 0.28f, p.accentAmber, valueText = "${loCutHz}Hz", knobSize = ks, onValueChange = { onParamChange(5, it) }) },
                { StudioKnob("Mix", mix, 0f, 1f, 0.42f, p.accentPlay, valueText = "${(mix * 100f).roundToInt()}%", knobSize = ks, onValueChange = { onParamChange(6, it) }) }
            )
            if (useTwoRows) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        knobs[0](); knobs[1](); knobs[2](); knobs[3]()
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        knobs[4](); knobs[5](); knobs[6]()
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    knobs.forEach { it() }
                }
            }
        }
    }
}

@Composable
private fun StereoImagerDeviceCard(
    device: DeviceModel,
    language: AppLanguage,
    isChecked: Boolean = false,
    fillWidth: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    headerDragModifier: Modifier = Modifier,
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    fun paramVal(id: Int, def: Float) = device.parameters.firstOrNull { it.id == id }?.value ?: def
    val width = paramVal(0, 1.25f)
    val bassMono = paramVal(1, 0.35f)
    val haas = paramVal(2, 0.15f)
    val output = paramVal(3, 1.0f)
    val accent = p.accentFx
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(280.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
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
                Text(if (isZh) "立体声扩宽" else "Stereo Imager", color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                .background(p.bgDeepest)
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width * 0.5f
                val cy = size.height * 0.85f
                val maxSpread = size.width * 0.44f
                val spread = (width / 2.0f).coerceIn(0f, 1f) * maxSpread
                drawLine(p.borderHairline, Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 1f)
                val fan = Path().apply {
                    moveTo(cx, cy)
                    lineTo(cx - spread, size.height * 0.14f)
                    lineTo(cx + spread, size.height * 0.14f)
                    close()
                }
                drawPath(fan, accent.copy(alpha = 0.22f))
                drawPath(fan, accent, style = Stroke(width = 1.8.dp.toPx()))
                val monoR = (bassMono * size.height * 0.28f).coerceAtLeast(2.dp.toPx())
                drawCircle(p.accentAmber.copy(alpha = 0.72f), radius = monoR, center = Offset(cx, cy - monoR * 0.5f))
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Width", width, 0f, 2.0f, 1.25f, accent, valueText = "%.0f%%".format(width * 100f), knobSize = 38.dp, onValueChange = { onParamChange(0, it) })
            StudioKnob("BassMono", bassMono, 0f, 1f, 0.35f, p.accentAmber, valueText = "${(40f + bassMono * 260f).toInt()}Hz", knobSize = 38.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Haas", haas, 0f, 1f, 0.15f, p.accentSecondary, valueText = "%.1fms".format(haas * 20f), knobSize = 38.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Out", output, 0.25f, 1.5f, 1.0f, p.accentPlay, valueText = "%.2fx".format(output), knobSize = 38.dp, onValueChange = { onParamChange(3, it) })
        }
    }
}

private val CenteredCompactTextStyle = TextStyle(
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.Both
    )
)

private fun formatFxFreq(hz: Float): String =
    if (hz >= 1000f) "%.1fk".format(hz / 1000f) else "${hz.roundToInt()}Hz"

@Composable
private fun ProEq8DeviceCard(
    device: DeviceModel,
    language: AppLanguage,
    isChecked: Boolean = false,
    fillWidth: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    headerDragModifier: Modifier = Modifier,
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    fun pv(id: Int, def: Float) = device.parameters.firstOrNull { it.id == id }?.value ?: def

    val hpfHz = pv(0, 20f).coerceIn(20f, 500f)
    val lowGain = pv(1, 0f).coerceIn(-15f, 15f)
    val lowFreq = pv(2, 110f).coerceIn(40f, 350f)
    val lmGain = pv(3, 0f).coerceIn(-15f, 15f)
    val lmFreq = pv(4, 480f).coerceIn(180f, 1800f)
    val lmQ = pv(5, 1.2f).coerceIn(0.35f, 6.0f)
    val hmGain = pv(6, 0f).coerceIn(-15f, 15f)
    val hmFreq = pv(7, 2400f).coerceIn(900f, 7500f)
    val hmQ = pv(8, 1.2f).coerceIn(0.35f, 6.0f)
    val highGain = pv(9, 0f).coerceIn(-15f, 15f)
    val highFreq = pv(10, 7500f).coerceIn(3000f, 14000f)
    val lpfHz = pv(11, 20000f).coerceIn(2000f, 20000f)

    var activeTab by remember { mutableIntStateOf(0) }
    val accent = p.accentFx
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(368.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        DeviceHeaderRow(
            accent = accent,
            dragModifier = headerDragModifier,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                Icon(Icons.Default.DragIndicator, null, tint = p.textMuted, modifier = Modifier.size(13.dp))
                Text(
                    text = if (isZh) "专业均衡 Pro EQ 8" else "Pro EQ 8",
                    color = p.textPrimary,
                    fontSize = 11.5.sp,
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

        // Real-time 6-band logarithmic EQ response curve
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                .background(p.bgDeepest)
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val midY = h * 0.5f
                val logMin = log10(20f)
                val logSpan = log10(20000f) - logMin
                fun freqToXNorm(hz: Float): Float = ((log10(hz.coerceIn(20f, 20000f)) - logMin) / logSpan).coerceIn(0f, 1f)
                fun evalDbAt(logF: Float): Float {
                    val logHpf = log10(hpfHz)
                    val logLpf = log10(lpfHz)
                    val logLow = log10(lowFreq)
                    val logLm = log10(lmFreq)
                    val logHm = log10(hmFreq)
                    val logHigh = log10(highFreq)

                    val hpfCut = if (hpfHz > 22f && logF < logHpf) {
                        val dist = logHpf - logF
                        -22f * (dist / 0.36f).coerceIn(0f, 1.15f).pow(1.45f)
                    } else 0f
                    val lpfCut = if (lpfHz < 19500f && logF > logLpf) {
                        val dist = logF - logLpf
                        -22f * (dist / 0.36f).coerceIn(0f, 1.15f).pow(1.45f)
                    } else 0f

                    val lowShelf = lowGain / (1f + exp(((logF - logLow) * 7.5f).toDouble()).toFloat())
                    val highShelf = highGain / (1f + exp((-(logF - logHigh) * 7.5f).toDouble()).toFloat())
                    val lmWidth = (0.34f / lmQ.pow(0.58f)).coerceIn(0.06f, 0.50f)
                    val hmWidth = (0.34f / hmQ.pow(0.58f)).coerceIn(0.06f, 0.50f)
                    val lmDist = (logF - logLm) / lmWidth
                    val hmDist = (logF - logHm) / hmWidth
                    val lmBell = lmGain * exp(-(lmDist * lmDist).toDouble()).toFloat()
                    val hmBell = hmGain * exp(-(hmDist * hmDist).toDouble()).toFloat()

                    return (hpfCut + lpfCut + lowShelf + lmBell + hmBell + highShelf).coerceIn(-18f, 18f)
                }

                // Subtle log frequency grid lines
                listOf(50f, 100f, 500f, 1000f, 5000f, 10000f).forEach { f ->
                    val gx = freqToXNorm(f) * w
                    drawLine(p.borderHairline.copy(alpha = 0.45f), Offset(gx, 0f), Offset(gx, h), strokeWidth = 1f)
                }
                // 0dB baseline
                drawLine(p.textMuted.copy(alpha = 0.35f), Offset(0f, midY), Offset(w, midY), strokeWidth = 1f)

                val curve = Path()
                val fill = Path()
                val steps = 72
                for (i in 0..steps) {
                    val xNorm = i.toFloat() / steps
                    val logF = logMin + xNorm * logSpan
                    val db = evalDbAt(logF)
                    val x = xNorm * w
                    val y = (midY - (db / 18f) * (h * 0.46f)).coerceIn(1f, h - 1f)
                    if (i == 0) {
                        curve.moveTo(x, y)
                        fill.moveTo(x, midY)
                        fill.lineTo(x, y)
                    } else {
                        curve.lineTo(x, y)
                        fill.lineTo(x, y)
                    }
                }
                fill.lineTo(w, midY)
                fill.close()
                drawPath(
                    fill,
                    Brush.verticalGradient(listOf(accent.copy(alpha = 0.26f), accent.copy(alpha = 0.04f)))
                )
                drawPath(curve, accent, style = Stroke(width = 1.9.dp.toPx()))

                // Colored band control nodes along the curve
                val nodes = listOf(
                    hpfHz to p.accentArm,
                    lowFreq to p.accentFx,
                    lmFreq to p.accentPrimary,
                    hmFreq to p.accentSecondary,
                    highFreq to p.accentSynth,
                    lpfHz to p.accentAmber
                )
                nodes.forEach { (freq, col) ->
                    val xNorm = freqToXNorm(freq)
                    val logF = logMin + xNorm * logSpan
                    val db = evalDbAt(logF)
                    val cx = xNorm * w
                    val cy = (midY - (db / 18f) * (h * 0.46f)).coerceIn(2.5.dp.toPx(), h - 2.5.dp.toPx())
                    drawCircle(p.bgDeepest, radius = 3.8.dp.toPx(), center = Offset(cx, cy))
                    drawCircle(col, radius = 2.6.dp.toPx(), center = Offset(cx, cy))
                }
            }
        }

        StudioSegmentedToggle(
            options = listOf("GAIN / CUT", "FREQ / Q"),
            selectedIndex = activeTab,
            accent = accent,
            modifier = Modifier.fillMaxWidth(),
            onSelect = { activeTab = it }
        )

        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentAlignment = Alignment.Center
        ) {
            val useTwoRows = maxWidth < 330.dp
            val ks = if (useTwoRows) 26.dp else 32.dp
            val items: List<@Composable () -> Unit> = if (activeTab == 0) {
                listOf(
                    { StudioKnob("HPF", hpfHz, 20f, 500f, 20f, p.accentArm, valueText = formatFxFreq(hpfHz), knobSize = ks, onValueChange = { onParamChange(0, it) }) },
                    { StudioKnob("Low", lowGain, -15f, 15f, 0f, p.accentFx, valueText = "%+.1f".format(lowGain), knobSize = ks, onValueChange = { onParamChange(1, it) }) },
                    { StudioKnob("LM", lmGain, -15f, 15f, 0f, p.accentPrimary, valueText = "%+.1f".format(lmGain), knobSize = ks, onValueChange = { onParamChange(3, it) }) },
                    { StudioKnob("HM", hmGain, -15f, 15f, 0f, p.accentSecondary, valueText = "%+.1f".format(hmGain), knobSize = ks, onValueChange = { onParamChange(6, it) }) },
                    { StudioKnob("High", highGain, -15f, 15f, 0f, p.accentSynth, valueText = "%+.1f".format(highGain), knobSize = ks, onValueChange = { onParamChange(9, it) }) },
                    { StudioKnob("LPF", lpfHz, 2000f, 20000f, 20000f, p.accentAmber, valueText = formatFxFreq(lpfHz), knobSize = ks, onValueChange = { onParamChange(11, it) }) }
                )
            } else {
                listOf(
                    { StudioKnob("LowF", lowFreq, 40f, 350f, 110f, p.accentFx, valueText = formatFxFreq(lowFreq), knobSize = ks, onValueChange = { onParamChange(2, it) }) },
                    { StudioKnob("LM F", lmFreq, 180f, 1800f, 480f, p.accentPrimary, valueText = formatFxFreq(lmFreq), knobSize = ks, onValueChange = { onParamChange(4, it) }) },
                    { StudioKnob("LM Q", lmQ, 0.35f, 6.0f, 1.2f, p.accentPrimary, valueText = "%.2f".format(lmQ), knobSize = ks, onValueChange = { onParamChange(5, it) }) },
                    { StudioKnob("HM F", hmFreq, 900f, 7500f, 2400f, p.accentSecondary, valueText = formatFxFreq(hmFreq), knobSize = ks, onValueChange = { onParamChange(7, it) }) },
                    { StudioKnob("HM Q", hmQ, 0.35f, 6.0f, 1.2f, p.accentSecondary, valueText = "%.2f".format(hmQ), knobSize = ks, onValueChange = { onParamChange(8, it) }) },
                    { StudioKnob("HiF", highFreq, 3000f, 14000f, 7500f, p.accentSynth, valueText = formatFxFreq(highFreq), knobSize = ks, onValueChange = { onParamChange(10, it) }) }
                )
            }
            if (useTwoRows) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        items[0](); items[1](); items[2]()
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        items[3](); items[4](); items[5]()
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items.forEach { it() }
                }
            }
        }
    }
}

@Composable
private fun AutoFilterDeviceCard(
    device: DeviceModel,
    language: AppLanguage,
    isChecked: Boolean = false,
    fillWidth: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    headerDragModifier: Modifier = Modifier,
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    fun pv(id: Int, def: Float) = device.parameters.firstOrNull { it.id == id }?.value ?: def

    val modeIdx = pv(0, 0f).roundToInt().coerceIn(0, 4)
    val cutoff = pv(1, 0.62f).coerceIn(0f, 1f)
    val reso = pv(2, 0.28f).coerceIn(0f, 1f)
    val lfoRate = pv(3, 0.30f).coerceIn(0f, 1f)
    val lfoAmt = pv(4, 0.25f).coerceIn(0f, 1f)
    val envAmt = pv(5, 0.30f).coerceIn(-1f, 1f)
    val drive = pv(6, 0.15f).coerceIn(0f, 1f)

    val accent = p.accentSynth
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(368.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        DeviceHeaderRow(
            accent = accent,
            dragModifier = headerDragModifier,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                Icon(Icons.Default.DragIndicator, null, tint = p.textMuted, modifier = Modifier.size(13.dp))
                Text(
                    text = if (isZh) "自动滤波 Auto Filter" else "Auto Filter",
                    color = p.textPrimary,
                    fontSize = 11.5.sp,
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

        StudioSegmentedToggle(
            options = listOf("LP", "HP", "BP", "Notch", "Comb"),
            selectedIndex = modeIdx,
            accent = accent,
            modifier = Modifier.fillMaxWidth(),
            onSelect = { onParamChange(0, it.toFloat()) }
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                .background(p.bgDeepest)
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val cutX = cutoff * w
                // LFO sweep window shading
                val span = lfoAmt * 0.28f * w
                if (span > 2f) {
                    val left = (cutX - span).coerceIn(0f, w)
                    val right = (cutX + span).coerceIn(0f, w)
                    drawRect(
                        color = p.accentPrimary.copy(alpha = 0.14f),
                        topLeft = Offset(left, 0f),
                        size = Size((right - left).coerceAtLeast(1f), h)
                    )
                }
                drawLine(p.borderHairline.copy(alpha = 0.55f), Offset(0f, h * 0.5f), Offset(w, h * 0.5f), strokeWidth = 1f)

                val path = Path()
                val fill = Path()
                val steps = 64
                fill.moveTo(0f, h)
                for (i in 0..steps) {
                    val xNorm = i.toFloat() / steps
                    val dist = xNorm - cutoff
                    val slope = when (modeIdx) {
                        0 -> if (dist > 0f) exp(-dist * 11.0).toFloat() else 1f
                        1 -> if (dist < 0f) exp(dist * 11.0).toFloat() else 1f
                        2 -> exp(-(dist * dist) * 44.0).toFloat()
                        3 -> (1f - 0.90f * exp(-(dist * dist) * 80.0).toFloat()).coerceIn(0.05f, 1f)
                        else -> {
                            val freq = 3f + cutoff * 10f
                            (0.45f + 0.52f * abs(cos((xNorm * freq * PI).toDouble())).toFloat() * (0.45f + 0.55f * reso))
                        }
                    }
                    val peak = if (modeIdx != 3 && modeIdx != 4) reso * 0.48f * exp(-((dist * dist) * 100.0)).toFloat() else 0f
                    val mag = (slope * 0.66f + peak + drive * 0.04f).coerceIn(0.04f, 0.97f)
                    val x = xNorm * w
                    val y = h * (1f - mag)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    fill.lineTo(x, y)
                }
                fill.lineTo(w, h)
                fill.close()
                drawPath(fill, Brush.verticalGradient(listOf(accent.copy(alpha = 0.28f), Color.Transparent)))
                drawPath(path, accent, style = Stroke(width = (1.8f + drive * 0.8f).dp.toPx()))
                drawLine(accent.copy(alpha = 0.45f), Offset(cutX, 0f), Offset(cutX, h), strokeWidth = 1.dp.toPx())
                drawCircle(accent, radius = 2.8.dp.toPx(), center = Offset(cutX, h * 0.34f))
            }
        }

        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentAlignment = Alignment.Center
        ) {
            val useTwoRows = maxWidth < 330.dp
            val ks = if (useTwoRows) 26.dp else 32.dp
            val cutHz = (40.0 * 450.0.pow(cutoff.toDouble())).toFloat()
            val lfoHz = 0.08f + lfoRate.pow(1.6f) * 12f
            val items: List<@Composable () -> Unit> = listOf(
                { StudioKnob("Cutoff", cutoff, 0f, 1f, 0.62f, accent, valueText = formatFxFreq(cutHz), knobSize = ks, onValueChange = { onParamChange(1, it) }) },
                { StudioKnob("Res", reso, 0f, 1f, 0.28f, accent, valueText = "${(reso * 100f).roundToInt()}%", knobSize = ks, onValueChange = { onParamChange(2, it) }) },
                { StudioKnob("Rate", lfoRate, 0f, 1f, 0.30f, p.accentPrimary, valueText = "%.1fHz".format(lfoHz), knobSize = ks, onValueChange = { onParamChange(3, it) }) },
                { StudioKnob("LFO", lfoAmt, 0f, 1f, 0.25f, p.accentPrimary, valueText = "${(lfoAmt * 100f).roundToInt()}%", knobSize = ks, onValueChange = { onParamChange(4, it) }) },
                { StudioKnob("Env", envAmt, -1f, 1f, 0.30f, p.accentSecondary, valueText = "%+.0f%%".format(envAmt * 100f), knobSize = ks, onValueChange = { onParamChange(5, it) }) },
                { StudioKnob("Drive", drive, 0f, 1f, 0.15f, p.accentAmber, valueText = "${(drive * 100f).roundToInt()}%", knobSize = ks, onValueChange = { onParamChange(6, it) }) }
            )
            if (useTwoRows) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        items[0](); items[1](); items[2]()
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        items[3](); items[4](); items[5]()
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items.forEach { it() }
                }
            }
        }
    }
}

@Composable
private fun NoiseGateDeviceCard(
    device: DeviceModel,
    language: AppLanguage,
    isChecked: Boolean = false,
    fillWidth: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    headerDragModifier: Modifier = Modifier,
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    fun pv(id: Int, def: Float) = device.parameters.firstOrNull { it.id == id }?.value ?: def

    val thresh = pv(0, -36f).coerceIn(-60f, 0f)
    val floor = pv(1, -48f).coerceIn(-60f, 0f)
    val atk = pv(2, 0.08f).coerceIn(0f, 1f)
    val hold = pv(3, 0.25f).coerceIn(0f, 1f)
    val rel = pv(4, 0.35f).coerceIn(0f, 1f)

    val accent = p.accentPluginClap
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(336.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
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
                Text(
                    text = if (isZh) "噪声门 Noise Gate" else "Noise Gate",
                    color = p.textPrimary,
                    fontSize = 11.5.sp,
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

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                .background(p.bgDeepest)
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                fun dbToX(db: Float) = ((db + 60f) / 60f).coerceIn(0f, 1f) * w
                fun dbToY(db: Float) = (1f - ((db + 60f) / 60f).coerceIn(0f, 1f)) * h

                // Faint 1:1 unity reference
                drawLine(p.borderHairline.copy(alpha = 0.65f), Offset(0f, h), Offset(w, 0f), strokeWidth = 1f)
                val thX = dbToX(thresh)
                val thY = dbToY(thresh)
                val floorDb = floor.coerceAtMost(thresh)
                val floorY = dbToY(floorDb)
                val gatePath = Path().apply {
                    moveTo(0f, floorY)
                    lineTo(thX, floorY)
                    lineTo(thX, thY)
                    lineTo(w, 0f)
                }
                // Highlight attenuated region below threshold down to floor shelf
                val cutArea = Path().apply {
                    val floorCrossX = dbToX(floorDb)
                    moveTo(floorCrossX, floorY)
                    lineTo(thX, floorY)
                    lineTo(thX, thY)
                    close()
                }
                drawPath(cutArea, p.accentArm.copy(alpha = 0.16f))
                drawLine(
                    color = accent.copy(alpha = 0.45f),
                    start = Offset(thX, 0f),
                    end = Offset(thX, h),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f))
                )
                drawPath(gatePath, accent, style = Stroke(width = 2.dp.toPx()))
                drawCircle(p.bgDeepest, radius = 4.dp.toPx(), center = Offset(thX, thY))
                drawCircle(accent, radius = 2.8.dp.toPx(), center = Offset(thX, thY))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Thresh", thresh, -60f, 0f, -36f, accent, valueText = "%.0fdB".format(thresh), knobSize = 35.dp, onValueChange = { onParamChange(0, it) })
            StudioKnob("Floor", floor, -60f, 0f, -48f, p.accentArm, valueText = "%.0fdB".format(floor), knobSize = 35.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Atk", atk, 0f, 1f, 0.08f, p.accentPrimary, valueText = "%.0fms".format(0.2f + atk * 49.8f), knobSize = 35.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Hold", hold, 0f, 1f, 0.25f, p.accentSecondary, valueText = "%.0fms".format(hold * 300f), knobSize = 35.dp, onValueChange = { onParamChange(3, it) })
            StudioKnob("Rel", rel, 0f, 1f, 0.35f, p.accentSynth, valueText = "%.0fms".format(10f + rel * 490f), knobSize = 35.dp, onValueChange = { onParamChange(4, it) })
        }
    }
}

@Composable
private fun MasteringLimiterDeviceCard(
    device: DeviceModel,
    language: AppLanguage,
    isChecked: Boolean = false,
    fillWidth: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    headerDragModifier: Modifier = Modifier,
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    fun pv(id: Int, def: Float) = device.parameters.firstOrNull { it.id == id }?.value ?: def

    val gainDb = pv(0, 3.0f).coerceIn(0f, 18f)
    val ceilingDb = pv(1, -0.3f).coerceIn(-12f, 0f)
    val rel = pv(2, 0.30f).coerceIn(0f, 1f)
    val softClip = pv(3, 0.18f).coerceIn(0f, 1f)

    val accent = p.accentArm
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(296.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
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
                Text(
                    text = if (isZh) "母带限幅 Limiter" else "Mastering Limiter",
                    color = p.textPrimary,
                    fontSize = 11.5.sp,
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

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                .background(p.bgDeepest)
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                fun dbToY(db: Float) = (1f - ((db + 24f) / 24f).coerceIn(0f, 1f)) * h
                val ceilY = dbToY(ceilingDb)

                // Headroom cap tint above ceiling
                if (ceilY > 0f) {
                    drawRect(accent.copy(alpha = 0.14f), Offset.Zero, Size(w, ceilY))
                }
                // 1:1 baseline
                drawLine(p.borderHairline.copy(alpha = 0.65f), Offset(0f, h), Offset(w, 0f), strokeWidth = 1f)

                val curve = Path()
                val fill = Path()
                val steps = 56
                val knee = 0.8f + softClip * 5.2f
                fill.moveTo(0f, h)
                for (i in 0..steps) {
                    val xNorm = i.toFloat() / steps
                    val inDb = -24f + xNorm * 24f
                    val boosted = inDb + gainDb
                    val over = boosted - ceilingDb
                    val outDb = if (over <= -knee) {
                        boosted
                    } else if (softClip > 0.02f) {
                        val ratio = ((over + knee) / knee).coerceAtLeast(0f)
                        (ceilingDb - knee + knee * tanh((ratio * (0.8f + (1f - softClip) * 0.4f)).toDouble()).toFloat()).coerceAtMost(ceilingDb)
                    } else {
                        boosted.coerceAtMost(ceilingDb)
                    }.coerceIn(-24f, ceilingDb)
                    val x = xNorm * w
                    val y = dbToY(outDb)
                    if (i == 0) curve.moveTo(x, y) else curve.lineTo(x, y)
                    fill.lineTo(x, y)
                }
                fill.lineTo(w, h)
                fill.close()
                drawPath(fill, Brush.verticalGradient(listOf(p.accentAmber.copy(alpha = 0.24f), Color.Transparent)))
                drawPath(curve, p.accentAmber, style = Stroke(width = 2.dp.toPx()))
                // Crisp red ceiling line
                drawLine(accent, Offset(0f, ceilY), Offset(w, ceilY), strokeWidth = 1.4.dp.toPx())
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Gain", gainDb, 0f, 18f, 3.0f, p.accentAmber, valueText = "+%.1fdB".format(gainDb), knobSize = 38.dp, onValueChange = { onParamChange(0, it) })
            StudioKnob("Ceiling", ceilingDb, -12f, 0f, -0.3f, accent, valueText = "%.1fdB".format(ceilingDb), knobSize = 38.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Rel", rel, 0f, 1f, 0.30f, p.accentSecondary, valueText = "%.0fms".format(15f + rel * 385f), knobSize = 38.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Clip", softClip, 0f, 1f, 0.18f, p.accentPrimary, valueText = "${(softClip * 100f).roundToInt()}%", knobSize = 38.dp, onValueChange = { onParamChange(3, it) })
        }
    }
}

@Composable
private fun VinylTapeDeviceCard(
    device: DeviceModel,
    language: AppLanguage,
    isChecked: Boolean = false,
    fillWidth: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    headerDragModifier: Modifier = Modifier,
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    fun pv(id: Int, def: Float) = device.parameters.firstOrNull { it.id == id }?.value ?: def

    val warmth = pv(0, 0.45f).coerceIn(0f, 1f)
    val wow = pv(1, 0.30f).coerceIn(0f, 1f)
    val crackle = pv(2, 0.22f).coerceIn(0f, 1f)
    val age = pv(3, 0.35f).coerceIn(0f, 1f)
    val mix = pv(4, 0.85f).coerceIn(0f, 1f)

    val accent = p.accentLanBridge
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(336.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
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
                Text(
                    text = if (isZh) "黑胶磁带 Tape & Vinyl" else "Tape & Vinyl",
                    color = p.textPrimary,
                    fontSize = 11.5.sp,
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

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                .background(p.bgDeepest)
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val cy = h * 0.5f
                // Mini vinyl groove disc on the left
                val discR = (h * 0.44f).coerceAtLeast(10f)
                val discCenter = Offset(discR + 2f, cy)
                drawCircle(accent.copy(alpha = 0.08f + warmth * 0.14f), radius = discR, center = discCenter)
                for (g in 1..3) {
                    val r = discR * (0.38f + g * 0.20f)
                    drawCircle(
                        color = accent.copy(alpha = 0.26f + age * 0.25f),
                        radius = r,
                        center = discCenter,
                        style = Stroke(width = 0.9.dp.toPx())
                    )
                }
                drawCircle(p.accentAmber.copy(alpha = 0.85f), radius = discR * 0.22f, center = discCenter)

                // Tape ripple waveform across the rest of the display
                val startX = discCenter.x + discR + 10.dp.toPx()
                val spanW = (w - startX).coerceAtLeast(24f)
                val wavePath = Path()
                val ghostPath = Path()
                val steps = 64
                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    val drift = sin((t * 2.0 * PI * (1.2 + wow * 2.8)).toDouble()).toFloat() * wow * 0.24f
                    val harmonic = sin((t * 2.0 * PI * (4.0 + age * 2.5)).toDouble()).toFloat() * (0.14f + warmth * 0.22f)
                    val yNorm = (harmonic + drift).coerceIn(-0.42f, 0.42f)
                    val x = startX + t * spanW
                    val y = cy - yNorm * h
                    val yg = cy - (yNorm * 0.65f) * h
                    if (i == 0) {
                        wavePath.moveTo(x, y)
                        ghostPath.moveTo(x, yg)
                    } else {
                        wavePath.lineTo(x, y)
                        ghostPath.lineTo(x, yg)
                    }
                }
                drawLine(p.borderHairline.copy(alpha = 0.5f), Offset(startX, cy), Offset(w, cy), strokeWidth = 1f)
                drawPath(ghostPath, p.accentAmber.copy(alpha = 0.28f + warmth * 0.26f), style = Stroke(width = 1.2.dp.toPx()))
                drawPath(wavePath, accent, style = Stroke(width = (1.6f + warmth * 0.8f).dp.toPx()))

                // Deterministic vinyl crackle / dust specks scaled by Crackle
                val speckCount = (crackle * 16f).roundToInt()
                for (i in 0 until speckCount) {
                    val fx = ((i * 37 + 13) % 100) / 100f
                    val fy = ((i * 53 + 29) % 100) / 100f
                    val sx = startX + fx * spanW
                    val sy = 3f + fy * (h - 6f)
                    val sr = if (i % 3 == 0) 1.5.dp.toPx() else 0.9.dp.toPx()
                    drawCircle(p.textPrimary.copy(alpha = 0.28f + crackle * 0.35f), radius = sr, center = Offset(sx, sy))
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob("Warmth", warmth, 0f, 1f, 0.45f, accent, valueText = "${(warmth * 100f).roundToInt()}%", knobSize = 35.dp, onValueChange = { onParamChange(0, it) })
            StudioKnob("Wow/Flut", wow, 0f, 1f, 0.30f, p.accentPrimary, valueText = "${(wow * 100f).roundToInt()}%", knobSize = 35.dp, onValueChange = { onParamChange(1, it) })
            StudioKnob("Crackle", crackle, 0f, 1f, 0.22f, p.accentAmber, valueText = "${(crackle * 100f).roundToInt()}%", knobSize = 35.dp, onValueChange = { onParamChange(2, it) })
            StudioKnob("Age", age, 0f, 1f, 0.35f, p.accentSecondary, valueText = "${(age * 100f).roundToInt()}%", knobSize = 35.dp, onValueChange = { onParamChange(3, it) })
            StudioKnob("Mix", mix, 0f, 1f, 0.85f, p.accentPlay, valueText = "${(mix * 100f).roundToInt()}%", knobSize = 35.dp, onValueChange = { onParamChange(4, it) })
        }
    }
}

@Composable
private fun MultibandOttDeviceCard(
    device: DeviceModel,
    language: AppLanguage,
    isChecked: Boolean = false,
    fillWidth: Boolean = false,
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    headerDragModifier: Modifier = Modifier,
    onParamChange: (Int, Float) -> Unit,
    onRemove: () -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    fun pv(id: Int, def: Float) = device.parameters.firstOrNull { it.id == id }?.value ?: def

    val depth = pv(0, 0.55f).coerceIn(0f, 1f)
    val time = pv(1, 0.45f).coerceIn(0f, 1f)
    val lowDb = pv(2, 1.5f).coerceIn(-12f, 12f)
    val midDb = pv(3, 0.0f).coerceIn(-12f, 12f)
    val highDb = pv(4, 2.0f).coerceIn(-12f, 12f)
    val outDb = pv(5, 0.0f).coerceIn(-12f, 12f)

    val accent = p.accentNeural
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(368.dp))
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        DeviceHeaderRow(
            accent = accent,
            dragModifier = headerDragModifier,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                Icon(Icons.Default.DragIndicator, null, tint = p.textMuted, modifier = Modifier.size(13.dp))
                Text(
                    text = if (isZh) "三段压缩 OTT" else "OTT Multiband",
                    color = p.textPrimary,
                    fontSize = 11.5.sp,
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

        // Classic 3-band LOW / MID / HIGH energy visualizer
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                .background(p.bgDeepest)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().weight(1f)) {
                val w = size.width
                val h = size.height
                val midX = w * 0.5f
                val bandGap = 4.dp.toPx()
                val laneH = ((h - bandGap * 2f) / 3f).coerceAtLeast(4f)
                val bands = listOf(
                    lowDb to p.accentFx,
                    midDb to p.accentPrimary,
                    highDb to p.accentSynth
                )
                // Bidirectional OTT target window narrows as depth increases
                val winHalf = (0.48f - depth * 0.22f) * w
                drawRect(
                    color = accent.copy(alpha = 0.08f + depth * 0.06f),
                    topLeft = Offset(midX - winHalf, 0f),
                    size = Size(winHalf * 2f, h)
                )
                drawLine(p.textMuted.copy(alpha = 0.38f), Offset(midX, 0f), Offset(midX, h), strokeWidth = 1f)
                bands.forEachIndexed { i, (db, col) ->
                    val y = i * (laneH + bandGap)
                    // Track slot
                    drawRoundRect(
                        color = p.bgSurface.copy(alpha = 0.55f),
                        topLeft = Offset(0f, y),
                        size = Size(w, laneH),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    )
                    val energyNorm = (0.50f + (db / 24f) + depth * 0.14f).coerceIn(0.08f, 0.98f)
                    val barW = energyNorm * w
                    drawRoundRect(
                        color = col.copy(alpha = 0.80f),
                        topLeft = Offset(0f, y),
                        size = Size(barW, laneH),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    )
                    // Upward / downward compression marker
                    val gainX = (midX + (db / 12f) * (w * 0.44f)).coerceIn(2.dp.toPx(), w - 2.dp.toPx())
                    drawLine(p.textPrimary.copy(alpha = 0.82f), Offset(gainX, y), Offset(gainX, y + laneH), strokeWidth = 1.6.dp.toPx())
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("LOW %+.1f".format(lowDb), color = p.accentFx, fontSize = 8.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, style = CenteredCompactTextStyle)
                Text("MID %+.1f".format(midDb), color = p.accentPrimary, fontSize = 8.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, style = CenteredCompactTextStyle)
                Text("HIGH %+.1f".format(highDb), color = p.accentSynth, fontSize = 8.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, style = CenteredCompactTextStyle)
            }
        }

        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentAlignment = Alignment.Center
        ) {
            val useTwoRows = maxWidth < 330.dp
            val ks = if (useTwoRows) 26.dp else 32.dp
            val items: List<@Composable () -> Unit> = listOf(
                { StudioKnob("Depth", depth, 0f, 1f, 0.55f, accent, valueText = "${(depth * 100f).roundToInt()}%", knobSize = ks, onValueChange = { onParamChange(0, it) }) },
                { StudioKnob("Time", time, 0f, 1f, 0.45f, p.accentSecondary, valueText = "${(time * 100f).roundToInt()}%", knobSize = ks, onValueChange = { onParamChange(1, it) }) },
                { StudioKnob("Low", lowDb, -12f, 12f, 1.5f, p.accentFx, valueText = "%+.1f".format(lowDb), knobSize = ks, onValueChange = { onParamChange(2, it) }) },
                { StudioKnob("Mid", midDb, -12f, 12f, 0.0f, p.accentPrimary, valueText = "%+.1f".format(midDb), knobSize = ks, onValueChange = { onParamChange(3, it) }) },
                { StudioKnob("High", highDb, -12f, 12f, 2.0f, p.accentSynth, valueText = "%+.1f".format(highDb), knobSize = ks, onValueChange = { onParamChange(4, it) }) },
                { StudioKnob("Out", outDb, -12f, 12f, 0.0f, p.accentAmber, valueText = "%+.1f".format(outDb), knobSize = ks, onValueChange = { onParamChange(5, it) }) }
            )
            if (useTwoRows) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        items[0](); items[1](); items[2]()
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        items[3](); items[4](); items[5]()
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items.forEach { it() }
                }
            }
        }
    }
}

@Composable
private fun StudioSegmentedToggle(
    options: List<String>,
    selectedIndex: Int,
    accent: Color,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit
) {
    val p = LocalStudioPalette.current
    val barShape = StudioRoundedShape(StudioTokens.RadiusSm)
    Row(
        modifier = modifier
            .clip(barShape)
            .background(p.bgDeepest)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEachIndexed { idx, label ->
            val active = idx == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(20.dp)
                    .clip(StudioRoundedShape(StudioTokens.RadiusXs))
                    .background(if (active) accent.copy(alpha = 0.24f) else Color.Transparent)
                    .clickable { onSelect(idx) }
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = if (active) accent else p.textMuted,
                    fontSize = 9.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    style = CenteredCompactTextStyle
                )
            }
        }
    }
}

@Composable
private fun WavetableTableStepper(
    label: String,
    tableIndex: Int,
    tableNames: List<String>,
    accent: Color,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit
) {
    val p = LocalStudioPalette.current
    val safeIdx = tableIndex.coerceIn(0, (tableNames.size - 1).coerceAtLeast(0))
    Row(
        modifier = modifier
            .height(22.dp)
            .clip(StudioRoundedShape(StudioTokens.RadiusXs))
            .background(p.bgDeepest)
            .padding(horizontal = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            color = accent,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 2.dp, end = 2.dp),
            style = CenteredCompactTextStyle
        )
        Icon(
            imageVector = Icons.Default.ChevronLeft,
            contentDescription = null,
            tint = p.textSecondary,
            modifier = Modifier
                .size(14.dp)
                .clip(CircleShape)
                .clickable { onSelect((safeIdx - 1 + tableNames.size) % tableNames.size) }
        )
        Text(
            text = tableNames.getOrElse(safeIdx) { "Basic" },
            color = p.textPrimary,
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.Center,
            style = CenteredCompactTextStyle
        )
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = p.textSecondary,
            modifier = Modifier
                .size(14.dp)
                .clip(CircleShape)
                .clickable { onSelect((safeIdx + 1) % tableNames.size) }
        )
    }
}

private val WAVETABLE_V2_NAMES = listOf(
    "Basic", "Analog", "FM", "Formant", "Glass",
    "SuperSaw", "Acid 303", "Vocal", "Bell", "Organ"
)

@Composable
private fun IridesWaveSynthDeviceCard(
    device: DeviceModel,
    previewWave: FloatArray,
    language: AppLanguage = AppLanguage.ZH_CN,
    isChecked: Boolean = false,
    verticalRack: Boolean = false,
    presetNameLabel: String = "",
    presetHeaderSlot: @Composable () -> Unit = {},
    onToggleChecked: () -> Unit = {},
    onToggleBypass: () -> Unit = {},
    onParamChange: (Int, Float) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    fun paramVal(id: Int, fallback: Float): Float =
        device.parameters.firstOrNull { it.id == id }?.value ?: fallback

    val currentPreset = paramVal(27, 0f).roundToInt().coerceIn(0, 9)
    var activeTab by remember(device.slotIndex, device.pluginId) { mutableIntStateOf(0) }
    val accent = p.accentSynth
    val cardShape = StudioRoundedShape(StudioTokens.RadiusMd)

    val cardModifier = if (verticalRack) {
        Modifier
            .fillMaxWidth()
            .wrapContentHeight()
    } else {
        Modifier
            .fillMaxHeight()
            .width(510.dp)
    }

    val osc1Table = paramVal(0, 0f).roundToInt().coerceIn(0, 9)
    val osc1Morph = paramVal(1, 0.50f)
    val unison = paramVal(2, 1f).roundToInt().coerceIn(1, 7)
    val detune = paramVal(3, 0.10f)
    val osc1Level = paramVal(4, 0.85f)
    val osc2Table = paramVal(5, 1f).roundToInt().coerceIn(0, 9)
    val osc2Morph = paramVal(6, 0.30f)
    val osc2Semi = paramVal(7, 0f)
    val osc2Level = paramVal(8, 0.35f)
    val subLevel = paramVal(9, 0.25f)
    val filterMode = paramVal(10, 0f).roundToInt().coerceIn(0, 2) // 0=LP, 1=BP, 2=HP
    val cutoff = paramVal(11, 0.75f)
    val resonance = paramVal(12, 0.25f)
    val envToCut = paramVal(13, 0.35f)
    val ampA = paramVal(14, 0.02f)
    val ampD = paramVal(15, 0.32f)
    val ampS = paramVal(16, 0.72f)
    val ampR = paramVal(17, 0.24f)
    val modA = paramVal(18, 0.02f)
    val modD = paramVal(19, 0.28f)
    val modS = paramVal(20, 0.20f)
    val modR = paramVal(21, 0.22f)
    val lfoRate = paramVal(22, 0.25f)
    val lfoMorph = paramVal(23, 0.18f)
    val lfoCut = paramVal(24, 0.08f)
    val chorus = paramVal(25, 0.25f)
    val master = paramVal(26, 0.78f)
    val osc1Warp = paramVal(28, 0f)
    val noise = paramVal(29, 0f)
    val filterDrive = paramVal(30, 0f)
    val glide = paramVal(31, 0f)
    val lfoShape = paramVal(32, 0f).roundToInt().coerceIn(0, 3) // 0=Sine, 1=Tri, 2=Saw, 3=S&H
    val lfoPitch = paramVal(33, 0f)
    val unisonWidth = paramVal(34, 0.75f)
    val voiceMode = paramVal(35, 0f).roundToInt().coerceIn(0, 1) // 0=Poly, 1=Mono Legato

    Column(
        modifier = cardModifier
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .border(
                width = if (isChecked) 1.6.dp else 0.dp,
                color = if (isChecked) p.accentPrimary else Color.Transparent,
                shape = cardShape
            )
            .glassBorder(cardShape, strokeWidth = StudioTokens.BorderHairline)
    ) {
        DeviceHeaderRow(
            accent = accent,
            rowModifier = Modifier
                .height(28.dp)
                .padding(horizontal = 10.dp),
            bannerPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 3.dp),
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                Text(s.synthTitle, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            },
            trailing = { presetHeaderSlot() }
        )

        Box(modifier = Modifier.fillMaxWidth().height(StudioTokens.BorderHairline).background(p.borderHairline))

        // Compact 4-Tab Segmented Synth Rack Bar
        StudioSegmentedToggle(
            options = listOf("OSC", "FILTER", "MOD", "GLOBAL"),
            selectedIndex = activeTab,
            accent = accent,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            onSelect = { activeTab = it }
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (verticalRack) Modifier.wrapContentHeight() else Modifier.weight(1f))
                .padding(start = 8.dp, end = 8.dp, bottom = 6.dp)
        ) {
            when (activeTab) {
                // ---------------- TAB 0: OSC (Wave Preview + OSC1/OSC2 + Sub + Noise) ----------------
                0 -> {
                    val waveCanvasBox: @Composable (Modifier) -> Unit = { boxMod ->
                        Box(
                            modifier = boxMod
                                .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                                .background(p.bgDeepest)
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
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
                                            colors = listOf(accent.copy(alpha = 0.28f), Color.Transparent)
                                        )
                                    )
                                    drawPath(path = path, color = accent, style = Stroke(width = 1.8.dp.toPx()))
                                }
                            }
                        }
                    }

                    if (verticalRack) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            waveCanvasBox(Modifier.fillMaxWidth().height(48.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                WavetableTableStepper("1", osc1Table, WAVETABLE_V2_NAMES, accent, Modifier.weight(1f)) { onParamChange(0, it.toFloat()) }
                                WavetableTableStepper("2", osc2Table, WAVETABLE_V2_NAMES, p.accentSecondary, Modifier.weight(1f)) { onParamChange(5, it.toFloat()) }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                StudioKnob("Morph", osc1Morph, 0f, 1f, 0.50f, accent, knobSize = 28.dp, onValueChange = { onParamChange(1, it) })
                                StudioKnob("Warp", osc1Warp, 0f, 1f, 0f, accent, knobSize = 28.dp, onValueChange = { onParamChange(28, it) })
                                StudioKnob("Unison", unison.toFloat(), 1f, 7f, 1f, accent, valueText = "${unison}v", knobSize = 28.dp, onValueChange = { onParamChange(2, kotlin.math.round(it)) })
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                StudioKnob("Detune", detune, 0f, 1f, 0.10f, accent, knobSize = 28.dp, onValueChange = { onParamChange(3, it) })
                                StudioKnob("Width", unisonWidth, 0f, 1f, 0.75f, accent, knobSize = 28.dp, onValueChange = { onParamChange(34, it) })
                                StudioKnob("Lvl1", osc1Level, 0f, 1f, 0.85f, accent, knobSize = 28.dp, onValueChange = { onParamChange(4, it) })
                            }
                            Box(Modifier.fillMaxWidth().height(StudioTokens.BorderHairline).background(p.borderHairline))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                StudioKnob("Mph2", osc2Morph, 0f, 1f, 0.30f, p.accentSecondary, knobSize = 28.dp, onValueChange = { onParamChange(6, it) })
                                StudioKnob("Semi", osc2Semi, -24f, 24f, 0f, p.accentSecondary, valueText = "%+.0fst".format(osc2Semi), knobSize = 28.dp, onValueChange = { onParamChange(7, kotlin.math.round(it)) })
                                StudioKnob("Lvl2", osc2Level, 0f, 1f, 0.35f, p.accentSecondary, knobSize = 28.dp, onValueChange = { onParamChange(8, it) })
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                StudioKnob("Sub", subLevel, 0f, 1f, 0.25f, p.accentPrimary, knobSize = 28.dp, onValueChange = { onParamChange(9, it) })
                                StudioKnob("Noise", noise, 0f, 1f, 0f, p.accentAmber, knobSize = 28.dp, onValueChange = { onParamChange(29, it) })
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.width(126.dp).fillMaxHeight(),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                waveCanvasBox(Modifier.fillMaxWidth().weight(1f))
                                WavetableTableStepper("1", osc1Table, WAVETABLE_V2_NAMES, accent, Modifier.fillMaxWidth()) { onParamChange(0, it.toFloat()) }
                                WavetableTableStepper("2", osc2Table, WAVETABLE_V2_NAMES, p.accentSecondary, Modifier.fillMaxWidth()) { onParamChange(5, it.toFloat()) }
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                                    .background(p.bgCanvas)
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                                verticalArrangement = Arrangement.SpaceEvenly
                            ) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                                    StudioKnob("Morph", osc1Morph, 0f, 1f, 0.50f, accent, knobSize = 28.dp, onValueChange = { onParamChange(1, it) })
                                    StudioKnob("Warp", osc1Warp, 0f, 1f, 0f, accent, knobSize = 28.dp, onValueChange = { onParamChange(28, it) })
                                    StudioKnob("Unison", unison.toFloat(), 1f, 7f, 1f, accent, valueText = "${unison}v", knobSize = 28.dp, onValueChange = { onParamChange(2, kotlin.math.round(it)) })
                                    StudioKnob("Detune", detune, 0f, 1f, 0.10f, accent, knobSize = 28.dp, onValueChange = { onParamChange(3, it) })
                                    StudioKnob("Width", unisonWidth, 0f, 1f, 0.75f, accent, knobSize = 28.dp, onValueChange = { onParamChange(34, it) })
                                    StudioKnob("Lvl1", osc1Level, 0f, 1f, 0.85f, accent, knobSize = 28.dp, onValueChange = { onParamChange(4, it) })
                                }
                                Box(Modifier.fillMaxWidth().height(StudioTokens.BorderHairline).background(p.borderHairline))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                                    StudioKnob("Mph2", osc2Morph, 0f, 1f, 0.30f, p.accentSecondary, knobSize = 28.dp, onValueChange = { onParamChange(6, it) })
                                    StudioKnob("Semi", osc2Semi, -24f, 24f, 0f, p.accentSecondary, valueText = "%+.0fst".format(osc2Semi), knobSize = 28.dp, onValueChange = { onParamChange(7, kotlin.math.round(it)) })
                                    StudioKnob("Lvl2", osc2Level, 0f, 1f, 0.35f, p.accentSecondary, knobSize = 28.dp, onValueChange = { onParamChange(8, it) })
                                    StudioKnob("Sub", subLevel, 0f, 1f, 0.25f, p.accentPrimary, knobSize = 28.dp, onValueChange = { onParamChange(9, it) })
                                    StudioKnob("Noise", noise, 0f, 1f, 0f, p.accentAmber, knobSize = 28.dp, onValueChange = { onParamChange(29, it) })
                                }
                            }
                        }
                    }
                }

                // ---------------- TAB 1: FILTER (Live Curve + LP/BP/HP + Drive + Env->Cut) ----------------
                1 -> {
                    val hz = (40.0 * 450.0.pow(cutoff.toDouble())).toInt()
                    val hzText = if (hz >= 1000) "%.1fk".format(hz / 1000f) else "${hz}Hz"
                    val filterCurveBox: @Composable (Modifier) -> Unit = { boxMod ->
                        Box(
                            modifier = boxMod
                                .clip(StudioRoundedShape(StudioTokens.RadiusSm))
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
                                    // 0=LP, 1=BP, 2=HP
                                    val slope = when (filterMode) {
                                        0 -> if (dist > 0f) exp(-dist * 10.0).toFloat() else 1f
                                        1 -> exp(-(dist * dist) * 42.0).toFloat()
                                        else -> if (dist < 0f) exp(dist * 10.0).toFloat() else 1f
                                    }
                                    val peak = resonance * 0.55f * exp(-((dist * dist) * 90.0)).toFloat()
                                    val mag = (slope * (0.64f + filterDrive * 0.14f) + peak).coerceIn(0.03f, 0.98f)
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
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (verticalRack) Modifier.wrapContentHeight() else Modifier.fillMaxHeight()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StudioSegmentedToggle(
                                options = listOf("LP", "BP", "HP"),
                                selectedIndex = filterMode,
                                accent = p.accentPrimary,
                                modifier = Modifier.width(if (verticalRack) 128.dp else 156.dp),
                                onSelect = { onParamChange(10, it.toFloat()) }
                            )
                            filterCurveBox(Modifier.weight(1f).height(if (verticalRack) 44.dp else 54.dp))
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (verticalRack) Modifier.wrapContentHeight() else Modifier.weight(1f))
                                .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                                .background(p.bgCanvas)
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StudioKnob(s.paramCutoff, cutoff, 0f, 1f, 0.75f, p.accentPrimary, valueText = hzText, knobSize = if (verticalRack) 34.dp else 40.dp, onValueChange = { onParamChange(11, it) })
                            StudioKnob(s.paramResonance, resonance, 0f, 1f, 0.25f, p.accentPrimary, knobSize = if (verticalRack) 34.dp else 40.dp, onValueChange = { onParamChange(12, it) })
                            StudioKnob("Drive", filterDrive, 0f, 1f, 0f, p.accentAmber, knobSize = if (verticalRack) 34.dp else 40.dp, onValueChange = { onParamChange(30, it) })
                            StudioKnob(s.paramEnvToCut, envToCut, -1f, 1f, 0.35f, p.accentSecondary, valueText = "%+.0f%%".format(envToCut * 100f), knobSize = if (verticalRack) 34.dp else 40.dp, onValueChange = { onParamChange(13, it) })
                        }
                    }
                }

                // ---------------- TAB 2: MOD (Amp ADSR + Mod ADSR + LFO Shape/Targets) ----------------
                2 -> {
                    val lfoShapeNames = listOf("Sine", "Tri", "Saw", "S&H")
                    if (verticalRack) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(if (isZh) "振幅包络 Amp ADSR" else "Amp ADSR", color = p.accentAmber, fontSize = 8.5.sp, fontWeight = FontWeight.SemiBold)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                StudioKnob("A", ampA, 0f, 1f, 0.02f, p.accentAmber, knobSize = 26.dp, onValueChange = { onParamChange(14, it) })
                                StudioKnob("D", ampD, 0f, 1f, 0.32f, p.accentAmber, knobSize = 26.dp, onValueChange = { onParamChange(15, it) })
                                StudioKnob("S", ampS, 0f, 1f, 0.72f, p.accentAmber, knobSize = 26.dp, onValueChange = { onParamChange(16, it) })
                                StudioKnob("R", ampR, 0f, 1f, 0.24f, p.accentAmber, knobSize = 26.dp, onValueChange = { onParamChange(17, it) })
                            }
                            Text(if (isZh) "调制包络 Mod ADSR" else "Mod ADSR", color = p.accentSecondary, fontSize = 8.5.sp, fontWeight = FontWeight.SemiBold)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                StudioKnob("MA", modA, 0f, 1f, 0.02f, p.accentSecondary, knobSize = 26.dp, onValueChange = { onParamChange(18, it) })
                                StudioKnob("MD", modD, 0f, 1f, 0.28f, p.accentSecondary, knobSize = 26.dp, onValueChange = { onParamChange(19, it) })
                                StudioKnob("MS", modS, 0f, 1f, 0.20f, p.accentSecondary, knobSize = 26.dp, onValueChange = { onParamChange(20, it) })
                                StudioKnob("MR", modR, 0f, 1f, 0.22f, p.accentSecondary, knobSize = 26.dp, onValueChange = { onParamChange(21, it) })
                            }
                            StudioSegmentedToggle(
                                options = lfoShapeNames,
                                selectedIndex = lfoShape,
                                accent = p.accentPlay,
                                modifier = Modifier.fillMaxWidth(),
                                onSelect = { onParamChange(32, it.toFloat()) }
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                StudioKnob("Rate", lfoRate, 0f, 1f, 0.25f, p.accentPlay, knobSize = 26.dp, onValueChange = { onParamChange(22, it) })
                                StudioKnob("->Mph", lfoMorph, 0f, 1f, 0.18f, p.accentPlay, knobSize = 26.dp, onValueChange = { onParamChange(23, it) })
                                StudioKnob("->Cut", lfoCut, 0f, 1f, 0.08f, p.accentPlay, knobSize = 26.dp, onValueChange = { onParamChange(24, it) })
                                StudioKnob("->Pit", lfoPitch, 0f, 1f, 0f, p.accentPlay, knobSize = 26.dp, onValueChange = { onParamChange(33, it) })
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                                .background(p.bgCanvas)
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.SpaceEvenly
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                                StudioKnob("A", ampA, 0f, 1f, 0.02f, p.accentAmber, knobSize = 26.dp, onValueChange = { onParamChange(14, it) })
                                StudioKnob("D", ampD, 0f, 1f, 0.32f, p.accentAmber, knobSize = 26.dp, onValueChange = { onParamChange(15, it) })
                                StudioKnob("S", ampS, 0f, 1f, 0.72f, p.accentAmber, knobSize = 26.dp, onValueChange = { onParamChange(16, it) })
                                StudioKnob("R", ampR, 0f, 1f, 0.24f, p.accentAmber, knobSize = 26.dp, onValueChange = { onParamChange(17, it) })
                                Box(Modifier.width(StudioTokens.BorderHairline).height(38.dp).background(p.borderHairline))
                                StudioKnob("MA", modA, 0f, 1f, 0.02f, p.accentSecondary, knobSize = 26.dp, onValueChange = { onParamChange(18, it) })
                                StudioKnob("MD", modD, 0f, 1f, 0.28f, p.accentSecondary, knobSize = 26.dp, onValueChange = { onParamChange(19, it) })
                                StudioKnob("MS", modS, 0f, 1f, 0.20f, p.accentSecondary, knobSize = 26.dp, onValueChange = { onParamChange(20, it) })
                                StudioKnob("MR", modR, 0f, 1f, 0.22f, p.accentSecondary, knobSize = 26.dp, onValueChange = { onParamChange(21, it) })
                            }
                            Box(Modifier.fillMaxWidth().height(StudioTokens.BorderHairline).background(p.borderHairline))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                StudioSegmentedToggle(
                                    options = lfoShapeNames,
                                    selectedIndex = lfoShape,
                                    accent = p.accentPlay,
                                    modifier = Modifier.width(166.dp),
                                    onSelect = { onParamChange(32, it.toFloat()) }
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    StudioKnob("Rate", lfoRate, 0f, 1f, 0.25f, p.accentPlay, knobSize = 26.dp, onValueChange = { onParamChange(22, it) })
                                    StudioKnob("->Mph", lfoMorph, 0f, 1f, 0.18f, p.accentPlay, knobSize = 26.dp, onValueChange = { onParamChange(23, it) })
                                    StudioKnob("->Cut", lfoCut, 0f, 1f, 0.08f, p.accentPlay, knobSize = 26.dp, onValueChange = { onParamChange(24, it) })
                                    StudioKnob("->Pit", lfoPitch, 0f, 1f, 0f, p.accentPlay, knobSize = 26.dp, onValueChange = { onParamChange(33, it) })
                                }
                            }
                        }
                    }
                }

                // ---------------- TAB 3: GLOBAL (Voice Mode + Glide + Chorus + Master + Presets 0..9) ----------------
                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (verticalRack) Modifier.wrapContentHeight() else Modifier.fillMaxHeight()),
                        verticalArrangement = Arrangement.SpaceEvenly
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StudioSegmentedToggle(
                                options = listOf("Poly", "Mono Legato"),
                                selectedIndex = voiceMode,
                                accent = accent,
                                modifier = Modifier.width(if (verticalRack) 138.dp else 156.dp),
                                onSelect = { onParamChange(35, it.toFloat()) }
                            )
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StudioKnob("Glide", glide, 0f, 1f, 0f, p.accentPrimary, knobSize = if (verticalRack) 30.dp else 36.dp, onValueChange = { onParamChange(31, it) })
                                StudioKnob(s.paramChorus, chorus, 0f, 1f, 0.25f, p.accentPlay, knobSize = if (verticalRack) 30.dp else 36.dp, onValueChange = { onParamChange(25, it) })
                                StudioKnob("Master", master, 0f, 1f, 0.78f, p.accentAmber, knobSize = if (verticalRack) 30.dp else 36.dp, onValueChange = { onParamChange(26, it) })
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = if (isZh) "快速波表预设 · ${presetNameLabel.ifBlank { WAVETABLE_V2_NAMES.getOrElse(currentPreset) { "" } }}"
                                else "Quick Preset · ${presetNameLabel.ifBlank { WAVETABLE_V2_NAMES.getOrElse(currentPreset) { "" } }}",
                                color = p.textMuted,
                                fontSize = 8.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                for (idx in 0..4) {
                                    val sel = idx == currentPreset
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(21.dp)
                                            .clip(StudioRoundedShape(StudioTokens.RadiusXs))
                                            .background(if (sel) accent.copy(alpha = 0.24f) else p.bgDeepest)
                                            .border(
                                                width = if (sel) StudioTokens.BorderHairline else 0.dp,
                                                color = if (sel) accent else Color.Transparent,
                                                shape = StudioRoundedShape(StudioTokens.RadiusXs)
                                            )
                                            .clickable { onParamChange(27, idx.toFloat()) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = WAVETABLE_V2_NAMES.getOrElse(idx) { "P$idx" },
                                            color = if (sel) accent else p.textSecondary,
                                            fontSize = 8.5.sp,
                                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center,
                                            style = CenteredCompactTextStyle
                                        )
                                    }
                                }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                for (idx in 5..9) {
                                    val sel = idx == currentPreset
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(21.dp)
                                            .clip(StudioRoundedShape(StudioTokens.RadiusXs))
                                            .background(if (sel) accent.copy(alpha = 0.24f) else p.bgDeepest)
                                            .border(
                                                width = if (sel) StudioTokens.BorderHairline else 0.dp,
                                                color = if (sel) accent else Color.Transparent,
                                                shape = StudioRoundedShape(StudioTokens.RadiusXs)
                                            )
                                            .clickable { onParamChange(27, idx.toFloat()) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = WAVETABLE_V2_NAMES.getOrElse(idx) { "P$idx" },
                                            color = if (sel) accent else p.textSecondary,
                                            fontSize = 8.5.sp,
                                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center,
                                            style = CenteredCompactTextStyle
                                        )
                                    }
                                }
                            }
                        }
                    }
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
            .clip(StudioRoundedShape(StudioTokens.RadiusSm))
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
    val shape = StudioRoundedShape(StudioTokens.RadiusMd)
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
            .glassBorder(shape, strokeWidth = StudioTokens.BorderHairline)
            .padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        DeviceHeaderRow(
            accent = p.accentPluginAap,
            dragModifier = headerDragModifier,
            leading = {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = p.accentPluginAap, onClick = onToggleBypass)
                if (!device.isInstrument) {
                    Icon(Icons.Default.DragIndicator, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(13.dp))
                }
                Text(
                    text = device.displayName,
                    color = p.accentPluginAap,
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
    val accent = p.accentVocal
    val shape = StudioRoundedShape(StudioTokens.RadiusMd)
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
            .glassBorder(shape, strokeWidth = StudioTokens.BorderHairline)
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
                            .clip(StudioRoundedShape(StudioTokens.RadiusSm))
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
                                    color = p.accentNeural,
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
        isLan -> p.accentLanBridge
        isAap -> p.accentPluginAap
        else -> p.accentPluginClap
    }
    val shape = StudioRoundedShape(StudioTokens.RadiusMd)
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
            .glassBorder(shape, strokeWidth = StudioTokens.BorderHairline)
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
                    .background(if (manualInlineWidthDp != null) accent.copy(alpha = 0.72f) else p.textMuted.copy(alpha = 0.36f))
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
                    .background(if (manualInlineHeightDp != null) accent.copy(alpha = 0.72f) else p.textMuted.copy(alpha = 0.36f))
            )
        }
    }
    }
}
