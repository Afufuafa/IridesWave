package com.irideswave.app.ui.components

import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.ScaledUiOverlay
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.model.AppLanguage
import com.irideswave.model.BassStyle
import com.irideswave.model.ChordGrooveGenerator
import com.irideswave.model.ChordTexture
import com.irideswave.model.DrumGrooveStyle
import com.irideswave.model.MidiNoteModel
import kotlin.math.roundToInt

private enum class GrooveGeneratorTab {
    CHORDS,
    BASS,
    DRUMS
}

private val QUICK_CHORD_TOKENS = listOf(
    "C", "Dm7", "Em7", "Fmaj7", "G7", "Am7", "Bm7b5", "Cmaj7", "Bb", "E7"
)

/**
 * User-facing Frontend 和声与节奏进行器 (Chord & Groove Generator) Modal Dialog
 * styled in ReveriePaint Morandi Liquid-Glass.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChordGrooveGeneratorDialog(
    language: AppLanguage,
    beatsPerBar: Double,
    hasSelectedNoteClip: Boolean,
    onDismiss: () -> Unit,
    onApplyNotes: (
        notes: List<MidiNoteModel>,
        clipName: String,
        lengthBeats: Double,
        createNewTrack: Boolean,
        trackName: String,
        instrumentKey: String
    ) -> Unit,
    isPreviewPlaying: Boolean = false,
    onTogglePreview: (notes: List<MidiNoteModel>, totalLengthBeats: Double, instrumentKey: String) -> Unit = { _, _, _ -> },
    onStopPreview: () -> Unit = {},
    onAuditionChord: (pitches: List<Int>, instrumentKey: String) -> Unit = { _, _ -> },
    onAuditionChordDown: (pitches: List<Int>, instrumentKey: String) -> Unit = { _, _ -> },
    onAuditionChordUp: (pitches: List<Int>, instrumentKey: String) -> Unit = { _, _ -> }
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    val safeBpb = beatsPerBar.coerceIn(2.0, 8.0)
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val inputFocusRequester = remember { FocusRequester() }
    val focusSinkRequester = remember { FocusRequester() }

    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val latestOnStopPreview by rememberUpdatedState(onStopPreview)
    val latestOnAuditionChordDown by rememberUpdatedState(onAuditionChordDown)
    val latestOnAuditionChordUp by rememberUpdatedState(onAuditionChordUp)
    val latestKeyboardController by rememberUpdatedState(keyboardController)

    var activeTab by remember { mutableStateOf(GrooveGeneratorTab.CHORDS) }
    var isEditingChords by remember { mutableStateOf(false) }
    var isChordInputFocused by remember { mutableStateOf(false) }
    var focusRequestNonce by remember { mutableIntStateOf(0) }
    var backdropRootOrigin by remember { mutableStateOf(Offset.Zero) }
    var dialogCardBounds by remember { mutableStateOf(Rect.Zero) }
    var chordInputBoxBounds by remember { mutableStateOf(Rect.Zero) }
    var heldAuditionPitches by remember { mutableStateOf<Pair<List<Int>, String>?>(null) }
    var heldTagIndex by remember { mutableIntStateOf(-1) }
    var heldSessionNonce by remember { mutableLongStateOf(0L) }

    // Shared chord progression state (used by Chords + Bass tabs)
    var selectedPresetId by remember { mutableStateOf("royal_road") }
    var chordTokens by remember { mutableStateOf(listOf("Fmaj7", "G7", "Em7", "Am7")) }
    var cursorIndex by remember { mutableIntStateOf(4) }
    var draftChordText by remember { mutableStateOf("") }
    var beatsPerChord by remember { mutableFloatStateOf(4f) }

    LaunchedEffect(isEditingChords, focusRequestNonce) {
        if (isEditingChords) {
            runCatching { inputFocusRequester.requestFocus() }
            latestKeyboardController?.show()
        }
    }

    // Chords tab state
    var chordTexture by remember { mutableStateOf(ChordTexture.POP_COMP) }
    var chordOctave by remember { mutableIntStateOf(4) }
    var chordVelocityPct by remember { mutableFloatStateOf(78f) }
    var voiceLeading by remember { mutableStateOf(true) }
    var addRootBass by remember { mutableStateOf(false) }

    // Bass tab state
    var bassStyle by remember { mutableStateOf(BassStyle.POP_SYNCOPATED) }
    var bassOctave by remember { mutableIntStateOf(2) }
    var bassVelocityPct by remember { mutableFloatStateOf(86f) }

    // Drums tab state
    var drumStyle by remember { mutableStateOf(DrumGrooveStyle.POP) }
    var drumBars by remember { mutableIntStateOf(4) }
    var drumVelocityPct by remember { mutableFloatStateOf(88f) }
    var drumFillLastBar by remember { mutableStateOf(true) }

    fun releaseHeldChord() {
        val active = heldAuditionPitches
        if (active != null) {
            heldAuditionPitches = null
            heldTagIndex = -1
            latestOnAuditionChordUp(active.first, active.second)
        } else if (heldTagIndex != -1) {
            heldTagIndex = -1
        }
    }

    fun releaseHeldChordIfSession(session: Long) {
        if (session > 0L && session == heldSessionNonce) {
            releaseHeldChord()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            releaseHeldChord()
            latestOnStopPreview()
        }
    }

    val safeCursorIndex = cursorIndex.coerceIn(0, chordTokens.size)
    val parsedChords = remember(chordTokens, draftChordText, safeCursorIndex) {
        val draftTokens = parseChordTokens(draftChordText)
        if (draftTokens.isEmpty()) {
            chordTokens
        } else {
            val idx = safeCursorIndex.coerceIn(0, chordTokens.size)
            chordTokens.subList(0, idx) + draftTokens + chordTokens.subList(idx, chordTokens.size)
        }
    }

    val previewNotes: List<MidiNoteModel> = remember(
        activeTab, parsedChords, beatsPerChord, chordTexture, chordOctave, chordVelocityPct,
        voiceLeading, addRootBass, bassStyle, bassOctave, bassVelocityPct,
        drumStyle, drumBars, safeBpb, drumFillLastBar, drumVelocityPct
    ) {
        when (activeTab) {
            GrooveGeneratorTab.CHORDS -> ChordGrooveGenerator.generateChords(
                chords = parsedChords,
                beatsPerChord = beatsPerChord.toDouble(),
                texture = chordTexture,
                octave = chordOctave,
                velocity = chordVelocityPct / 100f,
                voiceLeading = voiceLeading,
                addRootBass = addRootBass
            )
            GrooveGeneratorTab.BASS -> ChordGrooveGenerator.generateBassline(
                chords = parsedChords,
                beatsPerChord = beatsPerChord.toDouble(),
                style = bassStyle,
                octave = bassOctave,
                velocity = bassVelocityPct / 100f
            )
            GrooveGeneratorTab.DRUMS -> ChordGrooveGenerator.generateDrumPattern(
                style = drumStyle,
                bars = drumBars,
                beatsPerBar = safeBpb,
                addFillOnLastBar = drumFillLastBar,
                velocity = drumVelocityPct / 100f
            )
        }
    }

    val totalLengthBeats = remember(activeTab, parsedChords, beatsPerChord, drumBars, safeBpb) {
        when (activeTab) {
            GrooveGeneratorTab.CHORDS, GrooveGeneratorTab.BASS -> {
                (parsedChords.size.coerceAtLeast(1) * beatsPerChord.toDouble()).coerceAtLeast(safeBpb)
            }
            GrooveGeneratorTab.DRUMS -> (drumBars * safeBpb).coerceAtLeast(safeBpb)
        }
    }

    val tabAccent = when (activeTab) {
        GrooveGeneratorTab.CHORDS -> p.accentPrimary
        GrooveGeneratorTab.BASS -> p.accentSecondary
        GrooveGeneratorTab.DRUMS -> p.accentAmber
    }

    val tabOnAccent = if (activeTab == GrooveGeneratorTab.DRUMS) Color(0xFF14161D) else p.onAccent

    val currentInstrumentKey = when (activeTab) {
        GrooveGeneratorTab.CHORDS -> "real-piano"
        GrooveGeneratorTab.BASS -> "real-bass"
        GrooveGeneratorTab.DRUMS -> "drum-kit"
    }

    fun insertTokensAtCursor(tokens: List<String>) {
        if (tokens.isEmpty()) return
        val idx = cursorIndex.coerceIn(0, chordTokens.size)
        chordTokens = chordTokens.subList(0, idx) + tokens + chordTokens.subList(idx, chordTokens.size)
        cursorIndex = idx + tokens.size
        selectedPresetId = ""
    }

    fun commitDraftChordText(): Int {
        val pending = parseChordTokens(draftChordText)
        val inserted = pending.size
        if (pending.isNotEmpty()) {
            insertTokensAtCursor(pending)
        }
        if (draftChordText.isNotEmpty()) {
            draftChordText = ""
        }
        return inserted
    }

    fun beginEditingAt(targetIdx: Int) {
        releaseHeldChord()
        val prevCursor = cursorIndex.coerceIn(0, chordTokens.size)
        val inserted = commitDraftChordText()
        val adjusted = if (targetIdx > prevCursor) targetIdx + inserted else targetIdx
        cursorIndex = adjusted.coerceIn(0, chordTokens.size)
        isEditingChords = true
        focusRequestNonce++
    }

    fun dismissFocus() {
        commitDraftChordText()
        isEditingChords = false
        isChordInputFocused = false
        runCatching { focusSinkRequester.requestFocus() }
        focusManager.clearFocus(force = true)
        latestKeyboardController?.hide()
        val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    fun handleDismiss() {
        releaseHeldChord()
        dismissFocus()
        latestOnStopPreview()
        latestOnDismiss()
    }

    fun handleTabChange(target: GrooveGeneratorTab) {
        if (activeTab != target) {
            releaseHeldChord()
            dismissFocus()
            latestOnStopPreview()
            activeTab = target
        }
    }

    fun startHoldAudition(index: Int, token: String): Long {
        releaseHeldChord()
        val parsed = ChordGrooveGenerator.parseChordSymbol(token)
        val pitches = if (activeTab == GrooveGeneratorTab.BASS) {
            listOf(((bassOctave.coerceIn(1, 3) + 1) * 12 + parsed.bassPc).coerceIn(28, 60))
        } else {
            val baseOct = chordOctave.coerceIn(2, 5)
            val base = (baseOct + 1) * 12 + parsed.rootPc
            buildList {
                if (parsed.bassPc != parsed.rootPc || addRootBass) {
                    add((baseOct * 12 + parsed.bassPc).coerceIn(28, 60))
                }
                parsed.intervals.forEach { interval ->
                    add((base + interval).coerceIn(36, 96))
                }
            }.distinct().sorted()
        }
        if (pitches.isEmpty()) return -1L
        val instKey = if (activeTab == GrooveGeneratorTab.BASS) "real-bass" else "real-piano"
        val session = ++heldSessionNonce
        heldAuditionPitches = pitches to instKey
        heldTagIndex = index
        latestOnAuditionChordDown(pitches, instKey)
        return session
    }

    fun dispatchApply(createNewTrack: Boolean) {
        if (previewNotes.isEmpty()) return
        releaseHeldChord()
        dismissFocus()
        latestOnStopPreview()
        val chordSlug = parsedChords.take(4).joinToString("-").ifBlank { "Chords" }
        val (clipName, trackName, instrumentKey) = when (activeTab) {
            GrooveGeneratorTab.CHORDS -> Triple(
                chordSlug.take(24),
                if (isZh) "和弦钢琴" else "Chord Piano",
                "real-piano"
            )
            GrooveGeneratorTab.BASS -> Triple(
                ((if (isZh) "贝斯 " else "Bass ") + chordSlug).take(24),
                if (isZh) "电贝斯" else "Electric Bass",
                "real-bass"
            )
            GrooveGeneratorTab.DRUMS -> Triple(
                (if (isZh) drumStyle.labelZh else drumStyle.labelEn).take(24),
                if (isZh) "律动鼓组" else "Drum Groove",
                "drum-kit"
            )
        }
        onApplyNotes(previewNotes, clipName, totalLengthBeats, createNewTrack, trackName, instrumentKey)
        latestOnDismiss()
    }

    Dialog(
        onDismissRequest = ::handleDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        // Dialog content lives in its own window: rescale the density so the sheet follows uiScale.
        ScaledUiOverlay {
        val dialogShape = StudioRoundedShape(22.dp)
        val dialogWidth = if (screenWidthDp >= 720) {
            (screenWidthDp * 0.56f).dp.coerceIn(440.dp, 520.dp)
        } else {
            (screenWidthDp * 0.92f).dp.coerceAtMost(520.dp)
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(focusSinkRequester)
                .focusable()
                .onGloballyPositioned { coords -> backdropRootOrigin = coords.positionInRoot() }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            if (ev.type == PointerEventType.Press) {
                                val localPt = ev.changes.firstOrNull()?.position
                                if (localPt != null) {
                                    val rootPt = backdropRootOrigin + localPt
                                    val outsideInput = chordInputBoxBounds == Rect.Zero || !chordInputBoxBounds.contains(rootPt)
                                    val outsideCard = dialogCardBounds != Rect.Zero && !dialogCardBounds.contains(rootPt)
                                    if (outsideInput && (isEditingChords || isChordInputFocused || draftChordText.isNotBlank())) {
                                        dismissFocus()
                                        if (outsideCard) {
                                            ev.changes.forEach { it.consume() }
                                        }
                                    } else if (outsideCard) {
                                        ev.changes.forEach { it.consume() }
                                        handleDismiss()
                                    }
                                }
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(dialogWidth)
                    .heightIn(max = 600.dp)
                    .onGloballyPositioned { coords -> dialogCardBounds = coords.boundsInRoot() }
                    .clip(dialogShape)
                    .background(p.bgElevated)
                    .glassBorder(dialogShape)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
            // 1. Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(StudioRoundedShape(10.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(p.accentPrimary, p.accentSecondary)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.QueueMusic,
                        contentDescription = null,
                        tint = p.onAccent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isZh) "和声与节奏进行器" else "Chord & Groove Generator",
                        color = p.textPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isZh) {
                            "零延迟乐理引擎 · 一键生成平滑声部和弦、贴合贝斯线与多风格鼓组"
                        } else {
                            "Deterministic theory engine · Voice-led chords, groove basslines & drum patterns"
                        },
                        color = p.textMuted,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconToolButton(width = 28.dp, height = 28.dp, onClick = ::handleDismiss) { fg ->
                    Icon(Icons.Default.Close, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                }
            }

            // 2. 3-Tab Segmented Selector (Chords / Bass / Drums)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(StudioRoundedShape(12.dp))
                    .background(p.bgDeepest.copy(alpha = 0.72f))
                    .border(0.6.dp, p.borderHairline, StudioRoundedShape(12.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                GrooveTabPill(
                    icon = Icons.Default.Piano,
                    label = if (isZh) "和弦进行" else "Chords",
                    selected = activeTab == GrooveGeneratorTab.CHORDS,
                    accent = p.accentPrimary,
                    onClick = { handleTabChange(GrooveGeneratorTab.CHORDS) },
                    modifier = Modifier.weight(1f)
                )
                GrooveTabPill(
                    icon = Icons.Default.GraphicEq,
                    label = if (isZh) "贝斯线" else "Bass",
                    selected = activeTab == GrooveGeneratorTab.BASS,
                    accent = p.accentSecondary,
                    onClick = { handleTabChange(GrooveGeneratorTab.BASS) },
                    modifier = Modifier.weight(1f)
                )
                GrooveTabPill(
                    icon = Icons.Default.Album,
                    label = if (isZh) "鼓组律动" else "Drums",
                    selected = activeTab == GrooveGeneratorTab.DRUMS,
                    accent = p.accentAmber,
                    onClick = { handleTabChange(GrooveGeneratorTab.DRUMS) },
                    modifier = Modifier.weight(1f)
                )
            }

            // 3. Scrollable Tab Body
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (activeTab == GrooveGeneratorTab.CHORDS || activeTab == GrooveGeneratorTab.BASS) {
                    // Progression Presets Strip
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            text = if (isZh) "常用和声进行预设" else "Progression Presets",
                            color = p.textSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ChordGrooveGenerator.presets.forEach { preset ->
                                val isSel = selectedPresetId == preset.id
                                Row(
                                    modifier = Modifier
                                        .clip(StudioRoundedShape(9.dp))
                                        .background(
                                            if (isSel) tabAccent.copy(alpha = 0.22f) else p.bgSurface
                                        )
                                        .border(
                                            width = 0.75.dp,
                                            color = if (isSel) tabAccent.copy(alpha = 0.6f) else p.borderHairline,
                                            shape = StudioRoundedShape(9.dp)
                                        )
                                        .clickable {
                                            releaseHeldChord()
                                            dismissFocus()
                                            selectedPresetId = preset.id
                                            chordTokens = preset.chords
                                            cursorIndex = preset.chords.size
                                            draftChordText = ""
                                            beatsPerChord = preset.beatsPerChord.toFloat().coerceIn(1f, 8f)
                                            chordTexture = preset.suggestedTexture
                                        }
                                        .padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = if (isZh) preset.nameZh else preset.nameEn,
                                        color = if (isSel) tabAccent else p.textPrimary,
                                        fontSize = 10.sp,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    // Unified Tag-Style Chord Input Box + Quick Chord Append Chips
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (isZh) {
                                    "和弦标签（按住标签持续发声，输入空格/回车添加）"
                                } else {
                                    "Chord Tags (hold tag to sustain, Space/Enter to add)"
                                },
                                color = p.textSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isZh) "${parsedChords.size} 个和弦" else "${parsedChords.size} chords",
                                color = tabAccent,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onGloballyPositioned { chordInputBoxBounds = it.boundsInRoot() }
                                .clip(StudioRoundedShape(11.dp))
                                .background(p.bgCanvas)
                                .border(
                                    width = if (isEditingChords || isChordInputFocused) 1.dp else 0.75.dp,
                                    color = if (isEditingChords || isChordInputFocused) tabAccent.copy(alpha = 0.75f) else tabAccent.copy(alpha = 0.35f),
                                    shape = StudioRoundedShape(11.dp)
                                )
                                .padding(horizontal = 9.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = tabAccent,
                                modifier = Modifier
                                    .padding(top = 5.dp)
                                    .size(14.dp)
                            )

                            FlowRow(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        beginEditingAt(chordTokens.size)
                                    },
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                @Composable
                                fun InlineChordEditorSlot(minW: androidx.compose.ui.unit.Dp) {
                                    Box(
                                        modifier = Modifier
                                            .heightIn(min = 24.dp)
                                            .widthIn(min = minW, max = 180.dp)
                                            .padding(horizontal = 2.dp, vertical = 2.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        if (draftChordText.isEmpty() && chordTokens.isEmpty()) {
                                            Text(
                                                text = if (isZh) "输入和弦后按空格或回车…" else "Type chord + Space/Enter…",
                                                color = p.textMuted,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        BasicTextField(
                                            value = draftChordText,
                                            onValueChange = { incoming ->
                                                val (completed, remaining) = extractCompletedChordTokens(incoming)
                                                if (completed.isNotEmpty()) {
                                                    insertTokensAtCursor(completed)
                                                }
                                                draftChordText = remaining
                                                if (incoming.isNotEmpty()) {
                                                    selectedPresetId = ""
                                                }
                                            },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                            keyboardActions = KeyboardActions(
                                                onDone = { dismissFocus() }
                                            ),
                                            textStyle = TextStyle(
                                                color = p.textPrimary,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold
                                            ),
                                            cursorBrush = SolidColor(tabAccent),
                                            modifier = Modifier
                                                .widthIn(min = minW, max = 180.dp)
                                                .focusRequester(inputFocusRequester)
                                                .onFocusChanged { isChordInputFocused = it.isFocused }
                                                .onPreviewKeyEvent { keyEvent ->
                                                    if (keyEvent.type == KeyEventType.KeyDown) {
                                                        when (keyEvent.key) {
                                                            Key.Enter, Key.NumPadEnter, Key.Escape -> {
                                                                dismissFocus()
                                                                true
                                                            }
                                                            Key.Backspace -> {
                                                                if (draftChordText.isEmpty()) {
                                                                    val curPos = cursorIndex.coerceIn(0, chordTokens.size)
                                                                    if (curPos > 0) {
                                                                        releaseHeldChord()
                                                                        chordTokens = chordTokens.toMutableList().also { it.removeAt(curPos - 1) }
                                                                        cursorIndex = curPos - 1
                                                                        selectedPresetId = ""
                                                                        true
                                                                    } else false
                                                                } else false
                                                            }
                                                            Key.DirectionLeft -> {
                                                                if (draftChordText.isEmpty() && cursorIndex > 0) {
                                                                    cursorIndex = (cursorIndex - 1).coerceIn(0, chordTokens.size)
                                                                    true
                                                                } else false
                                                            }
                                                            Key.DirectionRight -> {
                                                                if (draftChordText.isEmpty() && cursorIndex < chordTokens.size) {
                                                                    cursorIndex = (cursorIndex + 1).coerceIn(0, chordTokens.size)
                                                                    true
                                                                } else false
                                                            }
                                                            else -> false
                                                        }
                                                    } else false
                                                }
                                        )
                                    }
                                }

                                @Composable
                                fun CursorGapSlot(slotIndex: Int) {
                                    Box(
                                        modifier = Modifier
                                            .width(if (isEditingChords) 10.dp else 5.dp)
                                            .height(24.dp)
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null
                                            ) {
                                                beginEditingAt(slotIndex)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isEditingChords) {
                                            Box(
                                                modifier = Modifier
                                                    .width(1.dp)
                                                    .height(12.dp)
                                                    .background(tabAccent.copy(alpha = 0.22f))
                                            )
                                        }
                                    }
                                }

                                for (pos in 0..chordTokens.size) {
                                    if (isEditingChords && pos == safeCursorIndex) {
                                        val minW = when {
                                            chordTokens.isEmpty() -> 150.dp
                                            draftChordText.isEmpty() -> 14.dp
                                            else -> 42.dp
                                        }
                                        InlineChordEditorSlot(minW)
                                    } else if (pos < chordTokens.size) {
                                        if (isEditingChords || pos > 0) {
                                            CursorGapSlot(pos)
                                        }
                                    } else if (!isEditingChords) {
                                        // Trailing "+ Add" / empty hint slot when not editing
                                        Box(
                                            modifier = Modifier
                                                .heightIn(min = 24.dp)
                                                .clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null
                                                ) {
                                                    beginEditingAt(chordTokens.size)
                                                }
                                                .padding(horizontal = 4.dp, vertical = 3.dp),
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            Text(
                                                text = if (chordTokens.isEmpty()) {
                                                    if (isZh) "点击输入和弦…" else "Tap to type chords…"
                                                } else {
                                                    if (isZh) "+ 添加" else "+ Add"
                                                },
                                                color = p.textMuted,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    } else {
                                        // Trailing gap after last tag while cursor is earlier
                                        CursorGapSlot(chordTokens.size)
                                    }

                                    if (pos < chordTokens.size) {
                                        val token = chordTokens[pos]
                                        val isHeld = heldTagIndex == pos
                                        val tagShape = StudioRoundedShape(8.dp)
                                        Row(
                                            modifier = Modifier
                                                .clip(tagShape)
                                                .background(
                                                    if (isHeld) tabAccent else tabAccent.copy(alpha = 0.14f)
                                                )
                                                .border(
                                                    width = if (isHeld) 1.25.dp else 0.75.dp,
                                                    color = if (isHeld) tabAccent else tabAccent.copy(alpha = 0.45f),
                                                    shape = tagShape
                                                )
                                                .pointerInput(pos, token, activeTab, chordOctave, bassOctave, addRootBass) {
                                                    awaitEachGesture {
                                                        val down = awaitFirstDown(requireUnconsumed = false)
                                                        down.consume()
                                                        val session = startHoldAudition(pos, token)
                                                        try {
                                                            waitForUpOrCancellation()
                                                        } finally {
                                                            releaseHeldChordIfSession(session)
                                                        }
                                                    }
                                                }
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(5.dp)
                                                    .clip(CircleShape)
                                                    .background(if (isHeld) tabOnAccent else tabAccent)
                                            )
                                            Text(
                                                text = token,
                                                color = if (isHeld) tabOnAccent else tabAccent,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }

                            // Unified action buttons: Check (finish & dismiss focus) / Backspace (at cursor) / Clear all
                            Row(
                                modifier = Modifier.padding(top = 1.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (isEditingChords || isChordInputFocused || draftChordText.isNotEmpty()) {
                                    IconToolButton(
                                        width = 24.dp,
                                        height = 24.dp,
                                        cornerRadius = 7.dp,
                                        onClick = ::dismissFocus
                                    ) { fg ->
                                        Icon(Icons.Default.Check, null, tint = fg, modifier = Modifier.size(13.dp))
                                    }
                                }
                                if (chordTokens.isNotEmpty() || draftChordText.isNotEmpty()) {
                                    IconToolButton(
                                        width = 24.dp,
                                        height = 24.dp,
                                        cornerRadius = 7.dp,
                                        onClick = {
                                            releaseHeldChord()
                                            if (draftChordText.isNotEmpty()) {
                                                draftChordText = draftChordText.dropLast(1)
                                            } else if (chordTokens.isNotEmpty()) {
                                                val removeIdx = if (isEditingChords) {
                                                    (cursorIndex.coerceIn(0, chordTokens.size) - 1)
                                                } else {
                                                    chordTokens.lastIndex
                                                }
                                                if (removeIdx in chordTokens.indices) {
                                                    chordTokens = chordTokens.toMutableList().also { it.removeAt(removeIdx) }
                                                    cursorIndex = removeIdx.coerceIn(0, chordTokens.size)
                                                }
                                            }
                                            selectedPresetId = ""
                                        }
                                    ) { fg ->
                                        Icon(Icons.AutoMirrored.Filled.Backspace, null, tint = fg, modifier = Modifier.size(13.dp))
                                    }
                                    IconToolButton(
                                        width = 24.dp,
                                        height = 24.dp,
                                        cornerRadius = 7.dp,
                                        onClick = {
                                            releaseHeldChord()
                                            chordTokens = emptyList()
                                            cursorIndex = 0
                                            draftChordText = ""
                                            selectedPresetId = ""
                                        }
                                    ) { fg ->
                                        Icon(Icons.Default.Close, null, tint = fg, modifier = Modifier.size(13.dp))
                                    }
                                }
                            }
                        }

                        // Quick chord token append chips
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = if (isZh) "快捷追加" else "Quick append",
                                color = p.textMuted,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                QUICK_CHORD_TOKENS.forEach { token ->
                                    Box(
                                        modifier = Modifier
                                            .clip(StudioRoundedShape(8.dp))
                                            .background(p.bgSurface)
                                            .border(0.5.dp, p.borderHairline, StudioRoundedShape(8.dp))
                                            .clickable {
                                                if (isEditingChords) {
                                                    commitDraftChordText()
                                                    insertTokensAtCursor(listOf(token))
                                                } else {
                                                    dismissFocus()
                                                    selectedPresetId = ""
                                                    chordTokens = chordTokens + token
                                                    cursorIndex = chordTokens.size
                                                }
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = "+ $token",
                                            color = p.textPrimary,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Tab-Specific Parameters
                when (activeTab) {
                    GrooveGeneratorTab.CHORDS -> {
                        // ChordTexture Selector Pills
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                text = if (isZh) "伴奏织体 (Texture)" else "Accompaniment Texture",
                                color = p.textSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                ChordTexture.entries.forEach { tex ->
                                    val sel = chordTexture == tex
                                    Box(
                                        modifier = Modifier
                                            .clip(StudioRoundedShape(9.dp))
                                            .background(if (sel) p.accentPrimary else p.bgSurface)
                                            .clickable {
                                                dismissFocus()
                                                chordTexture = tex
                                            }
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = if (isZh) tex.labelZh else tex.labelEn,
                                            color = if (sel) p.onAccent else p.textPrimary,
                                            fontSize = 10.sp,
                                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        // Compact Steppable Sliders (Beats/Chord, Octave, Velocity)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StudioCompactSlider(
                                icon = Icons.Default.Timer,
                                label = if (isZh) "拍/和弦" else "Beats/Chd",
                                value = beatsPerChord,
                                valueRange = 1f..8f,
                                step = 1f,
                                valueText = "${beatsPerChord.roundToInt()}b",
                                accentColor = p.accentPrimary,
                                defaultValue = 4f,
                                onValueChange = {
                                    if (isChordInputFocused || draftChordText.isNotBlank()) dismissFocus()
                                    beatsPerChord = it.roundToInt().toFloat()
                                },
                                modifier = Modifier.weight(1f)
                            )
                            StudioIntStepperSlider(
                                icon = Icons.Default.MusicNote,
                                label = if (isZh) "八度" else "Octave",
                                value = chordOctave,
                                valueRange = 2..5,
                                step = 1,
                                valueText = "C$chordOctave",
                                accentColor = p.accentPrimary,
                                defaultValue = 4,
                                onValueChange = {
                                    if (isChordInputFocused || draftChordText.isNotBlank()) dismissFocus()
                                    chordOctave = it
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        StudioCompactSlider(
                            icon = Icons.Default.VolumeUp,
                            label = if (isZh) "力度 (Velocity)" else "Velocity",
                            value = chordVelocityPct,
                            valueRange = 40f..100f,
                            step = 5f,
                            valueText = "${chordVelocityPct.roundToInt()}%",
                            accentColor = p.accentPrimary,
                            defaultValue = 78f,
                            onValueChange = {
                                if (isChordInputFocused || draftChordText.isNotBlank()) dismissFocus()
                                chordVelocityPct = it
                            },
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Toggles: Voice Leading & Root Bass
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GrooveTogglePill(
                                icon = Icons.Default.AutoAwesome,
                                label = if (isZh) "声部平滑导进" else "Voice Leading",
                                checked = voiceLeading,
                                accent = p.accentPrimary,
                                onToggle = {
                                    dismissFocus()
                                    voiceLeading = !voiceLeading
                                },
                                modifier = Modifier.weight(1f)
                            )
                            GrooveTogglePill(
                                icon = Icons.Default.GraphicEq,
                                label = if (isZh) "叠加低音根音" else "Root Bass",
                                checked = addRootBass,
                                accent = p.accentSecondary,
                                onToggle = {
                                    dismissFocus()
                                    addRootBass = !addRootBass
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    GrooveGeneratorTab.BASS -> {
                        // BassStyle Selector Pills
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                text = if (isZh) "贝斯演奏风格" else "Bassline Style",
                                color = p.textSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                BassStyle.entries.forEach { st ->
                                    val sel = bassStyle == st
                                    Box(
                                        modifier = Modifier
                                            .clip(StudioRoundedShape(9.dp))
                                            .background(if (sel) p.accentSecondary else p.bgSurface)
                                            .clickable {
                                                dismissFocus()
                                                bassStyle = st
                                            }
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = if (isZh) st.labelZh else st.labelEn,
                                            color = if (sel) p.onAccent else p.textPrimary,
                                            fontSize = 10.sp,
                                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StudioCompactSlider(
                                icon = Icons.Default.Timer,
                                label = if (isZh) "拍/和弦" else "Beats/Chd",
                                value = beatsPerChord,
                                valueRange = 1f..8f,
                                step = 1f,
                                valueText = "${beatsPerChord.roundToInt()}b",
                                accentColor = p.accentSecondary,
                                defaultValue = 4f,
                                onValueChange = {
                                    if (isChordInputFocused || draftChordText.isNotBlank()) dismissFocus()
                                    beatsPerChord = it.roundToInt().toFloat()
                                },
                                modifier = Modifier.weight(1f)
                            )
                            StudioIntStepperSlider(
                                icon = Icons.Default.MusicNote,
                                label = if (isZh) "低音八度" else "Octave",
                                value = bassOctave,
                                valueRange = 1..3,
                                step = 1,
                                valueText = "C$bassOctave",
                                accentColor = p.accentSecondary,
                                defaultValue = 2,
                                onValueChange = {
                                    if (isChordInputFocused || draftChordText.isNotBlank()) dismissFocus()
                                    bassOctave = it
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        StudioCompactSlider(
                            icon = Icons.Default.VolumeUp,
                            label = if (isZh) "贝斯力度" else "Velocity",
                            value = bassVelocityPct,
                            valueRange = 40f..100f,
                            step = 5f,
                            valueText = "${bassVelocityPct.roundToInt()}%",
                            accentColor = p.accentSecondary,
                            defaultValue = 86f,
                            onValueChange = {
                                if (isChordInputFocused || draftChordText.isNotBlank()) dismissFocus()
                                bassVelocityPct = it
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    GrooveGeneratorTab.DRUMS -> {
                        // DrumGrooveStyle Selector Pills
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                text = if (isZh) "鼓组律动风格" else "Drum Groove Style",
                                color = p.textSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                DrumGrooveStyle.entries.forEach { st ->
                                    val sel = drumStyle == st
                                    Box(
                                        modifier = Modifier
                                            .clip(StudioRoundedShape(9.dp))
                                            .background(if (sel) p.accentAmber else p.bgSurface)
                                            .clickable {
                                                dismissFocus()
                                                drumStyle = st
                                            }
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = if (isZh) st.labelZh else st.labelEn,
                                            color = if (sel) Color(0xFF14161D) else p.textPrimary,
                                            fontSize = 10.sp,
                                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StudioIntStepperSlider(
                                icon = Icons.Default.ViewWeek,
                                label = if (isZh) "小节数" else "Bars",
                                value = drumBars,
                                valueRange = 1..16,
                                step = 1,
                                valueText = if (isZh) "$drumBars 小节" else "${drumBars}B",
                                accentColor = p.accentAmber,
                                defaultValue = 4,
                                onValueChange = {
                                    if (isChordInputFocused || draftChordText.isNotBlank()) dismissFocus()
                                    drumBars = it
                                },
                                modifier = Modifier.weight(1f)
                            )
                            StudioCompactSlider(
                                icon = Icons.Default.VolumeUp,
                                label = if (isZh) "力度" else "Velocity",
                                value = drumVelocityPct,
                                valueRange = 40f..100f,
                                step = 5f,
                                valueText = "${drumVelocityPct.roundToInt()}%",
                                accentColor = p.accentAmber,
                                defaultValue = 88f,
                                onValueChange = {
                                    if (isChordInputFocused || draftChordText.isNotBlank()) dismissFocus()
                                    drumVelocityPct = it
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        GrooveTogglePill(
                            icon = Icons.Default.AutoFixHigh,
                            label = if (isZh) "末尾小节自动鼓组加花 (Last-Bar Fill)" else "Last-Bar Tom & Snare Fill",
                            checked = drumFillLastBar,
                            accent = p.accentAmber,
                            onToggle = {
                                dismissFocus()
                                drumFillLastBar = !drumFillLastBar
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 4. Compact Mini Piano-Roll Preview Strip
                MiniPianoRollPreviewStrip(
                    notes = previewNotes,
                    totalLengthBeats = totalLengthBeats,
                    beatsPerBar = safeBpb,
                    accentColor = tabAccent,
                    onAccentColor = tabOnAccent,
                    isPreviewPlaying = isPreviewPlaying,
                    isZh = isZh,
                    onTogglePreview = {
                        dismissFocus()
                        if (previewNotes.isNotEmpty() || isPreviewPlaying) {
                            onTogglePreview(previewNotes, totalLengthBeats, currentInstrumentKey)
                        }
                    }
                )
            }

            // 5. Bottom Action Row: Insert into Clip vs New Track
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val canInsert = hasSelectedNoteClip && previewNotes.isNotEmpty()
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(StudioRoundedShape(11.dp))
                        .background(
                            if (canInsert) p.bgSurface else p.bgSurface.copy(alpha = 0.45f)
                        )
                        .border(
                            width = 0.75.dp,
                            color = if (canInsert) tabAccent.copy(alpha = 0.45f) else p.borderHairline,
                            shape = StudioRoundedShape(11.dp)
                        )
                        .clickable(enabled = canInsert) { dispatchApply(createNewTrack = false) }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        Icons.Default.EditNote,
                        contentDescription = null,
                        tint = if (canInsert) tabAccent else p.textMuted.copy(alpha = 0.45f),
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (isZh) "写入当前片段" else "Insert into Clip",
                        color = if (canInsert) p.textPrimary else p.textMuted.copy(alpha = 0.45f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val canCreate = previewNotes.isNotEmpty()
                val autoInstLabel = when (activeTab) {
                    GrooveGeneratorTab.CHORDS -> if (isZh) "钢琴轨" else "Piano"
                    GrooveGeneratorTab.BASS -> if (isZh) "贝斯轨" else "Bass"
                    GrooveGeneratorTab.DRUMS -> if (isZh) "鼓组轨" else "Drums"
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(StudioRoundedShape(11.dp))
                        .background(if (canCreate) tabAccent else p.bgSurface.copy(alpha = 0.45f))
                        .clickable(enabled = canCreate) { dispatchApply(createNewTrack = true) }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        Icons.Default.AddCircleOutline,
                        contentDescription = null,
                        tint = if (canCreate) (if (activeTab == GrooveGeneratorTab.DRUMS) Color(0xFF14161D) else p.onAccent) else p.textMuted,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (isZh) "新建轨道生成 ($autoInstLabel)" else "New Track ($autoInstLabel)",
                        color = if (canCreate) (if (activeTab == GrooveGeneratorTab.DRUMS) Color(0xFF14161D) else p.onAccent) else p.textMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            }
        }
        }
    }
}

@Composable
private fun GrooveTabPill(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(9.dp)
    Row(
        modifier = modifier
            .height(30.dp)
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.22f) else Color.Transparent)
            .border(
                width = if (selected) 0.75.dp else 0.dp,
                color = if (selected) accent.copy(alpha = 0.55f) else Color.Transparent,
                shape = shape
            )
            .clickable { onClick() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) accent else p.textMuted,
            modifier = Modifier.size(14.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            color = if (selected) accent else p.textSecondary,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun GrooveTogglePill(
    icon: ImageVector,
    label: String,
    checked: Boolean,
    accent: Color,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(10.dp)
    Row(
        modifier = modifier
            .height(32.dp)
            .clip(shape)
            .background(if (checked) accent.copy(alpha = 0.18f) else p.bgSurface)
            .border(
                width = 0.75.dp,
                color = if (checked) accent.copy(alpha = 0.50f) else p.borderHairline,
                shape = shape
            )
            .clickable { onToggle() }
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (checked) accent else p.textMuted,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = label,
            color = if (checked) p.textPrimary else p.textSecondary,
            fontSize = 10.sp,
            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Box(
            modifier = Modifier
                .clip(StudioRoundedShape(6.dp))
                .background(if (checked) accent else p.bgPanel)
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(
                text = if (checked) "ON" else "OFF",
                color = if (checked) p.onAccent else p.textMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun MiniPianoRollPreviewStrip(
    notes: List<MidiNoteModel>,
    totalLengthBeats: Double,
    beatsPerBar: Double,
    accentColor: Color,
    onAccentColor: Color,
    isPreviewPlaying: Boolean,
    isZh: Boolean,
    onTogglePreview: () -> Unit
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(12.dp)
    val safeLen = totalLengthBeats.coerceAtLeast(1.0)
    val bars = safeLen / beatsPerBar.coerceAtLeast(1.0)
    val canPreview = notes.isNotEmpty() || isPreviewPlaying
    val previewBtnShape = StudioRoundedShape(9.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.bgDeepest.copy(alpha = 0.82f))
            .border(0.75.dp, p.borderHairline, shape)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(Icons.Default.Visibility, null, tint = accentColor, modifier = Modifier.size(12.dp))
                Text(
                    text = if (isZh) "实时音符预览" else "Live Pattern Preview",
                    color = p.textSecondary,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                Text(
                    text = if (isZh) {
                        "· ${notes.size} 音符 · ${"%.1f".format(bars)} 小节"
                    } else {
                        "· ${notes.size} notes · ${"%.1f".format(bars)} bars"
                    },
                    color = accentColor,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier
                    .clip(previewBtnShape)
                    .background(
                        when {
                            isPreviewPlaying -> accentColor
                            canPreview -> accentColor.copy(alpha = 0.16f)
                            else -> p.bgSurface.copy(alpha = 0.45f)
                        }
                    )
                    .border(
                        width = 0.75.dp,
                        color = when {
                            isPreviewPlaying -> accentColor
                            canPreview -> accentColor.copy(alpha = 0.48f)
                            else -> p.borderHairline
                        },
                        shape = previewBtnShape
                    )
                    .clickable(enabled = canPreview) { onTogglePreview() }
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = if (isPreviewPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = when {
                        isPreviewPlaying -> onAccentColor
                        canPreview -> accentColor
                        else -> p.textMuted.copy(alpha = 0.45f)
                    },
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = if (isPreviewPlaying) {
                        if (isZh) "停止预览" else "Stop"
                    } else {
                        if (isZh) "试听预览" else "Preview"
                    },
                    color = when {
                        isPreviewPlaying -> onAccentColor
                        canPreview -> accentColor
                        else -> p.textMuted.copy(alpha = 0.45f)
                    },
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(StudioRoundedShape(8.dp))
                .background(p.bgCanvas.copy(alpha = 0.88f))
        ) {
            if (notes.isEmpty()) {
                Text(
                    text = if (isZh) "请输入至少一个和弦标记" else "Enter at least one chord symbol",
                    color = p.textMuted,
                    fontSize = 10.sp,
                    modifier = Modifier.align(Alignment.Center)
                )
            } else {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val padY = 5.dp.toPx()
                    val usableH = (h - padY * 2f).coerceAtLeast(8f)

                    // Draw beat & bar grid lines
                    var b = 0.0
                    while (b <= safeLen + 1e-4) {
                        val x = ((b / safeLen) * w).toFloat()
                        val isBar = (b % beatsPerBar) < 1e-3 || (beatsPerBar - (b % beatsPerBar)) < 1e-3
                        drawLine(
                            color = if (isBar) p.gridBarLine else p.gridBeatLine.copy(alpha = 0.65f),
                            start = Offset(x, 0f),
                            end = Offset(x, h),
                            strokeWidth = if (isBar) 1.dp.toPx() else 0.5.dp.toPx()
                        )
                        b += 1.0
                    }

                    val minPitch = (notes.minOfOrNull { it.pitch } ?: 48) - 2
                    val maxPitch = (notes.maxOfOrNull { it.pitch } ?: 72) + 2
                    val pitchSpan = (maxPitch - minPitch).coerceAtLeast(12).toFloat()
                    val noteH = (usableH / pitchSpan * 1.45f).coerceIn(3.dp.toPx(), 7.dp.toPx())

                    notes.forEach { n ->
                        val x = ((n.startBeat / safeLen) * w).toFloat()
                        val nw = ((n.durationBeats / safeLen) * w).toFloat().coerceAtLeast(2.5.dp.toPx())
                        val normY = 1f - ((n.pitch - minPitch) / pitchSpan).coerceIn(0f, 1f)
                        val y = padY + normY * (usableH - noteH)
                        val alpha = (0.45f + 0.55f * n.velocity).coerceIn(0.35f, 1f)
                        drawRoundRect(
                            color = accentColor.copy(alpha = alpha),
                            topLeft = Offset(x, y),
                            size = Size(nw.coerceAtMost(w - x), noteH),
                            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                        )
                    }
                }
            }
        }
    }
}

private fun extractCompletedChordTokens(raw: String): Pair<List<String>, String> {
    if (raw.isEmpty()) return emptyList<String>() to ""
    val lastChar = raw.last()
    if (lastChar.isWhitespace() || lastChar == ',' || lastChar == ';' || lastChar == '|') {
        return parseChordTokens(raw) to ""
    }
    if (lastChar == '-') {
        val beforeDash = raw.dropLast(1).trim()
        if (beforeDash.isNotEmpty() && Regex("[A-Ga-g]").containsMatchIn(beforeDash)) {
            return parseChordTokens(beforeDash) to ""
        }
    }
    val normalized = raw.replace(Regex("\\s*-\\s*(?=[A-Ga-g])"), " ")
    val lastSepIdx = normalized.indexOfLast { it.isWhitespace() || it == ',' || it == ';' || it == '|' }
    if (lastSepIdx >= 0) {
        val head = normalized.substring(0, lastSepIdx)
        val tail = normalized.substring(lastSepIdx + 1)
        return parseChordTokens(head) to tail
    }
    return emptyList<String>() to raw
}

private fun parseChordTokens(raw: String): List<String> {
    if (raw.isBlank()) return emptyList()
    // Split cleanly on whitespace, commas, semicolons, pipes, or dashes preceding a chord root (A-G);
    // never split on '/' so slash chords like C/G or Fmaj7/C stay intact.
    return raw
        .replace(Regex("\\s*-\\s*(?=[A-Ga-g])"), " ")
        .split(Regex("[\\s,;|]+"))
        .map { it.trim().trim('-') }
        .filter { it.isNotEmpty() }
}
