package com.irideswave.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.irideswave.app.ui.theme.LocalStudioPalette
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
    ) -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    val safeBpb = beatsPerBar.coerceIn(2.0, 8.0)

    var activeTab by remember { mutableStateOf(GrooveGeneratorTab.CHORDS) }

    // Shared chord progression state (used by Chords + Bass tabs)
    var selectedPresetId by remember { mutableStateOf("royal_road") }
    var chordInput by remember { mutableStateOf("Fmaj7 - G7 - Em7 - Am7") }
    var beatsPerChord by remember { mutableFloatStateOf(4f) }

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

    val parsedChords = remember(chordInput) { parseChordTokens(chordInput) }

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

    fun dispatchApply(createNewTrack: Boolean) {
        if (previewNotes.isEmpty()) return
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
        onDismiss()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val dialogShape = RoundedCornerShape(22.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 660.dp)
                .heightIn(max = 640.dp)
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
                        .clip(RoundedCornerShape(10.dp))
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
                IconToolButton(width = 28.dp, height = 28.dp, onClick = onDismiss) { fg ->
                    Icon(Icons.Default.Close, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                }
            }

            // 2. 3-Tab Segmented Selector (Chords / Bass / Drums)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.bgDeepest.copy(alpha = 0.72f))
                    .border(0.6.dp, p.borderHairline, RoundedCornerShape(12.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                GrooveTabPill(
                    icon = Icons.Default.Piano,
                    label = if (isZh) "和弦进行" else "Chords",
                    selected = activeTab == GrooveGeneratorTab.CHORDS,
                    accent = p.accentPrimary,
                    onClick = { activeTab = GrooveGeneratorTab.CHORDS },
                    modifier = Modifier.weight(1f)
                )
                GrooveTabPill(
                    icon = Icons.Default.GraphicEq,
                    label = if (isZh) "贝斯线" else "Bass",
                    selected = activeTab == GrooveGeneratorTab.BASS,
                    accent = p.accentSecondary,
                    onClick = { activeTab = GrooveGeneratorTab.BASS },
                    modifier = Modifier.weight(1f)
                )
                GrooveTabPill(
                    icon = Icons.Default.Album,
                    label = if (isZh) "鼓组律动" else "Drums",
                    selected = activeTab == GrooveGeneratorTab.DRUMS,
                    accent = p.accentAmber,
                    onClick = { activeTab = GrooveGeneratorTab.DRUMS },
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
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(
                                            if (isSel) tabAccent.copy(alpha = 0.22f) else p.bgSurface
                                        )
                                        .border(
                                            width = 0.75.dp,
                                            color = if (isSel) tabAccent.copy(alpha = 0.6f) else p.borderHairline,
                                            shape = RoundedCornerShape(9.dp)
                                        )
                                        .clickable {
                                            selectedPresetId = preset.id
                                            chordInput = preset.chords.joinToString(" - ")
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

                    // Editable Chord Progression Input + Quick Chord Append Chips
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (isZh) "和弦级数 / 标记（空格或 - 分隔）" else "Chord Progression (space / - / comma)",
                                color = p.textSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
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
                                .clip(RoundedCornerShape(11.dp))
                                .background(p.bgCanvas)
                                .border(0.75.dp, tabAccent.copy(alpha = 0.35f), RoundedCornerShape(11.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.MusicNote, null, tint = tabAccent, modifier = Modifier.size(14.dp))
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (chordInput.isEmpty()) {
                                    Text(
                                        text = "Fmaj7 - G7 - Em7 - Am7",
                                        color = p.textMuted,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.5.sp
                                    )
                                }
                                BasicTextField(
                                    value = chordInput,
                                    onValueChange = {
                                        chordInput = it
                                        selectedPresetId = ""
                                    },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        color = p.textPrimary,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    cursorBrush = SolidColor(tabAccent),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (chordInput.isNotEmpty()) {
                                IconToolButton(width = 22.dp, height = 22.dp, onClick = {
                                    val tokens = parseChordTokens(chordInput)
                                    chordInput = tokens.dropLast(1).joinToString(" - ")
                                    selectedPresetId = ""
                                }) { fg ->
                                    Icon(Icons.AutoMirrored.Filled.Backspace, null, tint = fg, modifier = Modifier.size(12.dp))
                                }
                                IconToolButton(width = 22.dp, height = 22.dp, onClick = {
                                    chordInput = ""
                                    selectedPresetId = ""
                                }) { fg ->
                                    Icon(Icons.Default.Close, null, tint = fg, modifier = Modifier.size(12.dp))
                                }
                            }
                        }

                        // Quick chord token append chips
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            QUICK_CHORD_TOKENS.forEach { token ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(p.bgSurface)
                                        .border(0.5.dp, p.borderHairline, RoundedCornerShape(8.dp))
                                        .clickable {
                                            selectedPresetId = ""
                                            val trimmed = chordInput.trim()
                                            chordInput = if (trimmed.isEmpty()) token else "$trimmed - $token"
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
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(if (sel) p.accentPrimary else p.bgSurface)
                                            .clickable { chordTexture = tex }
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
                                onValueChange = { beatsPerChord = it.roundToInt().toFloat() },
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
                                onValueChange = { chordOctave = it },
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
                            onValueChange = { chordVelocityPct = it },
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
                                onToggle = { voiceLeading = !voiceLeading },
                                modifier = Modifier.weight(1f)
                            )
                            GrooveTogglePill(
                                icon = Icons.Default.GraphicEq,
                                label = if (isZh) "叠加低音根音" else "Root Bass",
                                checked = addRootBass,
                                accent = p.accentSecondary,
                                onToggle = { addRootBass = !addRootBass },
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
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(if (sel) p.accentSecondary else p.bgSurface)
                                            .clickable { bassStyle = st }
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
                                onValueChange = { beatsPerChord = it.roundToInt().toFloat() },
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
                                onValueChange = { bassOctave = it },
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
                            onValueChange = { bassVelocityPct = it },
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
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(if (sel) p.accentAmber else p.bgSurface)
                                            .clickable { drumStyle = st }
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
                                onValueChange = { drumBars = it },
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
                                onValueChange = { drumVelocityPct = it },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        GrooveTogglePill(
                            icon = Icons.Default.AutoFixHigh,
                            label = if (isZh) "末尾小节自动鼓组加花 (Last-Bar Fill)" else "Last-Bar Tom & Snare Fill",
                            checked = drumFillLastBar,
                            accent = p.accentAmber,
                            onToggle = { drumFillLastBar = !drumFillLastBar },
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
                    isZh = isZh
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
                        .clip(RoundedCornerShape(11.dp))
                        .background(
                            if (canInsert) p.bgSurface else p.bgSurface.copy(alpha = 0.45f)
                        )
                        .border(
                            width = 0.75.dp,
                            color = if (canInsert) tabAccent.copy(alpha = 0.45f) else p.borderHairline,
                            shape = RoundedCornerShape(11.dp)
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
                        .clip(RoundedCornerShape(11.dp))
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
    val shape = RoundedCornerShape(9.dp)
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
    val shape = RoundedCornerShape(10.dp)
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
                .clip(RoundedCornerShape(6.dp))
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
    isZh: Boolean
) {
    val p = LocalStudioPalette.current
    val shape = RoundedCornerShape(12.dp)
    val safeLen = totalLengthBeats.coerceAtLeast(1.0)
    val bars = safeLen / beatsPerBar.coerceAtLeast(1.0)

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
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(Icons.Default.Visibility, null, tint = accentColor, modifier = Modifier.size(12.dp))
                Text(
                    text = if (isZh) "实时音符预览" else "Live Pattern Preview",
                    color = p.textSecondary,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = if (isZh) {
                    "${notes.size} 音符 · ${"%.1f".format(bars)} 小节"
                } else {
                    "${notes.size} notes · ${"%.1f".format(bars)} bars"
                },
                color = accentColor,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(8.dp))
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

private fun parseChordTokens(raw: String): List<String> {
    if (raw.isBlank()) return emptyList()
    // Split cleanly on whitespace, commas, pipes, or dashes preceding a chord root (A-G)
    return raw
        .replace(Regex("\\s*-\\s*(?=[A-Ga-g])"), " ")
        .split(Regex("[\\s,|]+"))
        .map { it.trim().trim('-') }
        .filter { it.isNotEmpty() }
}
