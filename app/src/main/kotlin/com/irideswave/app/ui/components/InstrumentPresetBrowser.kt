package com.irideswave.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.ScaledUiOverlay
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.engine.AapHostManager
import com.irideswave.model.*

/**
 * Compact Unified Preset Selector Pill (`< [Current Preset Name ▾] >`) shared across
 * the unified IridesWave Synthesizer, Real SoundFont2 Sampler, and external AAP plugin cards.
 */
@Composable
fun UnifiedPresetHeaderBar(
    presetName: String,
    badgeText: String,
    accent: Color,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onOpenMenu: () -> Unit,
    maxLabelWidth: Dp = 148.dp,
    navEnabled: Boolean = true
) {
    val p = LocalStudioPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(StudioRoundedShape(7.dp))
                .background(p.bgSurface.copy(alpha = if (navEnabled) 1f else 0.45f))
                .clickable(enabled = navEnabled) { onPrev() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.ChevronLeft,
                contentDescription = null,
                tint = if (navEnabled) p.textSecondary else p.textMuted.copy(alpha = 0.45f),
                modifier = Modifier.size(14.dp)
            )
        }

        Row(
            modifier = Modifier
                .height(22.dp)
                .clip(StudioRoundedShape(9.dp))
                .background(accent.copy(alpha = 0.16f))
                .border(0.8.dp, accent.copy(alpha = 0.55f), StudioRoundedShape(9.dp))
                .clickable { onOpenMenu() }
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = presetName,
                color = p.textPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = maxLabelWidth)
            )
            if (badgeText.isNotBlank()) {
                Text(
                    text = badgeText,
                    color = accent,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
        }

        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(StudioRoundedShape(7.dp))
                .background(p.bgSurface.copy(alpha = if (navEnabled) 1f else 0.45f))
                .clickable(enabled = navEnabled) { onNext() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = if (navEnabled) p.textSecondary else p.textMuted.copy(alpha = 0.45f),
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

/**
 * Real Multi-Sampled SoundFont2 Sampler Card (GeneralUser GS v2.0.3 — 78 Real Recorded Instruments!).
 */
@Composable
fun SoundFontDeviceCard(
    device: DeviceModel,
    language: AppLanguage,
    isChecked: Boolean,
    onToggleChecked: () -> Unit,
    onToggleBypass: () -> Unit,
    onParamChange: (Int, Float) -> Unit,
    onSelectSoundFontPreset: (SoundFontPresetSpec) -> Unit,
    onOpenPresetBrowser: () -> Unit,
    onAuditionNote: (Int) -> Unit
) {
    val p = LocalStudioPalette.current
    val paramById: (Int) -> ParameterModel? = { id -> device.parameters.firstOrNull { it.id == id } }
    val curBank = paramById(0)?.value?.toInt() ?: 0
    val curProg = paramById(1)?.value?.toInt() ?: 0
    val currentSpec = remember(curBank, curProg) { SoundFontCatalog.findByBankProgram(curBank, curProg) }
    // A user-imported bank browses its own preset table; the bundled catalog only drives GeneralUser GS.
    val importedPresets = remember(device.sourcePath) {
        if (device.sourcePath.isNotBlank()) com.irideswave.model.SoundFontFileReader.presetsFor(device.sourcePath) else emptyList()
    }
    val usingImported = importedPresets.isNotEmpty()
    val importedIdx = remember(importedPresets, curBank, curProg) {
        importedPresets.indexOfFirst { it.bank == curBank && it.program == curProg }
    }
    val importedSfName = if (usingImported) importedPresets.getOrNull(importedIdx)?.name else null
    val all = SoundFontCatalog.allPresets
    val curIdx = if (usingImported) importedIdx.coerceAtLeast(0) else remember(currentSpec) { all.indexOfFirst { it.id == currentSpec.id }.coerceAtLeast(0) }
    val total = if (usingImported) importedPresets.size else all.size
    val accent = if (usingImported) Color(0xFFCBB590) else Color(currentSpec.accentHex)
    val cardShape = StudioRoundedShape(16.dp)
    val isZh = language == AppLanguage.ZH_CN

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(500.dp)
            .graphicsLayer { alpha = if (device.bypassed) 0.50f else 1f }
            .clip(cardShape)
            .background(p.bgPanel)
            .border(if (isChecked) 1.6.dp else 0.dp, if (isChecked) p.accentPrimary else Color.Transparent, cardShape)
            .glassBorder(cardShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StudioCheckBadge(checked = isChecked, accentColor = p.accentPrimary, size = 15.dp, onToggle = onToggleChecked)
                DevicePowerToggleButton(bypassed = device.bypassed, accent = accent, onClick = onToggleBypass)
                Icon(Icons.Default.LibraryMusic, null, tint = accent, modifier = Modifier.size(14.dp))
                Text(
                    text = if (usingImported) java.io.File(device.sourcePath).nameWithoutExtension else if (isZh) "真实采样音源" else "Real Sampler",
                    color = p.textPrimary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Box(
                    modifier = Modifier
                        .clip(StudioRoundedShape(6.dp))
                        .background(accent.copy(alpha = 0.20f))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text("SF2", color = accent, fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
                }
            }

            UnifiedPresetHeaderBar(
                presetName = importedSfName ?: currentSpec.displayName(language),
                badgeText = "${curIdx + 1}/$total",
                accent = accent,
                onPrev = {
                    if (usingImported) {
                        val prev = importedPresets[(curIdx - 1 + total) % total]
                        onParamChange(0, prev.bank.toFloat())
                        onParamChange(1, prev.program.toFloat())
                    } else {
                        val prev = all[(curIdx - 1 + all.size) % all.size]
                        onSelectSoundFontPreset(prev)
                    }
                },
                onNext = {
                    if (usingImported) {
                        val next = importedPresets[(curIdx + 1) % total]
                        onParamChange(0, next.bank.toFloat())
                        onParamChange(1, next.program.toFloat())
                    } else {
                        val next = all[(curIdx + 1) % all.size]
                        onSelectSoundFontPreset(next)
                    }
                },
                onOpenMenu = onOpenPresetBrowser
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioKnob(
                if (isZh) "明亮度" else "Bright",
                paramById(2)?.value ?: 0.84f,
                0f, 1f, 0.84f,
                accent, knobSize = 42.dp,
                onValueChange = { onParamChange(2, it) }
            )
            StudioKnob(
                if (isZh) "起音" else "Attack",
                paramById(3)?.value ?: 0.0f,
                0f, 1f, 0.0f,
                p.accentAmber, knobSize = 42.dp,
                onValueChange = { onParamChange(3, it) }
            )
            StudioKnob(
                if (isZh) "声场宽度" else "Width",
                paramById(4)?.value ?: 0.55f,
                0f, 1f, 0.55f,
                p.accentSecondary, knobSize = 42.dp,
                onValueChange = { onParamChange(4, it) }
            )
            StudioKnob(
                if (isZh) "增益" else "Gain",
                paramById(5)?.value ?: 0.78f,
                0f, 1f, 0.78f,
                p.accentPlay, knobSize = 42.dp,
                onValueChange = { onParamChange(5, it) }
            )

            // Quick audition mini-pads right on the sampler card
            Column(
                verticalArrangement = Arrangement.spacedBy(5.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val isDrumKitNow = if (usingImported) curBank >= 128 else currentSpec.isDrumKit
    val quickNotes = if (isDrumKitNow) {
                    listOf("Kick" to 36, "Snare" to 38, "Hat" to 42, "Crash" to 49)
                } else if (currentSpec.program in 32..39) {
                    listOf("C2" to 36, "E2" to 40, "G2" to 43, "C3" to 48)
                } else {
                    listOf("C4" to 60, "E4" to 64, "G4" to 67, "C5" to 72)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    quickNotes.take(2).forEach { (lbl, pitch) ->
                        Box(
                            modifier = Modifier
                                .width(44.dp)
                                .height(26.dp)
                                .clip(StudioRoundedShape(7.dp))
                                .background(p.bgSurface)
                                .border(0.7.dp, accent.copy(alpha = 0.45f), StudioRoundedShape(7.dp))
                                .clickable { onAuditionNote(pitch) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(lbl, color = p.textPrimary, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    quickNotes.drop(2).forEach { (lbl, pitch) ->
                        Box(
                            modifier = Modifier
                                .width(44.dp)
                                .height(26.dp)
                                .clip(StudioRoundedShape(7.dp))
                                .background(p.bgSurface)
                                .border(0.7.dp, accent.copy(alpha = 0.45f), StudioRoundedShape(7.dp))
                                .clickable { onAuditionNote(pitch) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(lbl, color = p.textPrimary, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

private fun synthCategoryLabel(cat: SynthPresetCategory, isZh: Boolean): String = when (cat) {
    SynthPresetCategory.WAVETABLE -> if (isZh) "波表合成" else "Wavetable"
    SynthPresetCategory.KEYS -> if (isZh) "合成键盘" else "Synth Keys"
    SynthPresetCategory.GUITAR_PLUCK -> if (isZh) "拨弦合成" else "Plucked"
    SynthPresetCategory.ORCHESTRA -> if (isZh) "合成管弦" else "Synth Orch"
    SynthPresetCategory.WORLD -> if (isZh) "民族建模" else "Folk Model"
    SynthPresetCategory.BASS_808 -> if (isZh) "808/低音" else "808 & Bass"
    SynthPresetCategory.FM_PAD -> if (isZh) "FM与氛围" else "FM & Pad"
    SynthPresetCategory.DRUMS -> if (isZh) "合成鼓组" else "Synth Drums"
}

private fun soundFontCategoryLabel(cat: SoundFontCategory, isZh: Boolean): String = when (cat) {
    SoundFontCategory.PIANO_KEYS -> if (isZh) "钢琴与键盘" else "Piano & Keys"
    SoundFontCategory.GUITAR_BASS -> if (isZh) "吉他与贝斯" else "Guitar & Bass"
    SoundFontCategory.STRINGS -> if (isZh) "弦乐与竖琴" else "Strings & Harp"
    SoundFontCategory.BRASS -> if (isZh) "铜管乐器" else "Brass"
    SoundFontCategory.WOODWINDS -> if (isZh) "木管与萨克斯" else "Winds & Sax"
    SoundFontCategory.CHOIR_VOX -> if (isZh) "人声合唱" else "Choir & Voice"
    SoundFontCategory.WORLD_MALLET -> if (isZh) "民族与打击" else "World & Mallet"
    SoundFontCategory.DRUMS -> if (isZh) "真实架子鼓" else "Real Drum Kits"
}

/**
 * Full Categorized Preset Browser Menu for the unified IridesWave Synthesizer (49 audited presets).
 */
@Composable
fun SynthPresetBrowserDialog(
    language: AppLanguage,
    activePresetId: String,
    previewPlayingPresetKey: String?,
    previewLoadingPresetKey: String?,
    onPreviewPreset: (SynthPresetSpec) -> Unit,
    onSelectPreset: (SynthPresetSpec) -> Unit,
    onDismiss: () -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    var selectedCat by remember { mutableStateOf<SynthPresetCategory?>(null) }
    var search by remember { mutableStateOf("") }

    val filtered = remember(selectedCat, search) {
        val q = search.trim().lowercase()
        SynthPresetCatalog.allPresets.filter { spec ->
            (selectedCat == null || spec.category == selectedCat) &&
                (q.isEmpty() || spec.zhName.lowercase().contains(q) || spec.enName.lowercase().contains(q))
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
                .widthIn(max = 720.dp)
                .fillMaxHeight(0.82f)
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Waves, null, tint = p.accentPrimary, modifier = Modifier.size(18.dp))
                    Text(
                        text = if (isZh) "IridesWave 合成器预设库（${SynthPresetCatalog.allPresets.size} 音色）"
                        else "IridesWave Synth Presets (${SynthPresetCatalog.allPresets.size})",
                        color = p.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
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
                    cursorBrush = SolidColor(p.accentPrimary),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (search.isEmpty()) {
                            Text(
                                if (isZh) "搜索合成器预设（如 808、古筝、超锯齿、电钢…）" else "Search synth presets...",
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

            // Category chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val allSel = selectedCat == null
                Box(
                    modifier = Modifier
                        .clip(StudioRoundedShape(10.dp))
                        .background(if (allSel) p.accentPrimary else p.bgPanel)
                        .clickable { selectedCat = null }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        if (isZh) "全部 (${SynthPresetCatalog.allPresets.size})" else "All (${SynthPresetCatalog.allPresets.size})",
                        color = if (allSel) p.onAccent else p.textSecondary,
                        fontSize = 10.5.sp,
                        fontWeight = if (allSel) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
                SynthPresetCategory.entries.forEach { cat ->
                    val sel = selectedCat == cat
                    Box(
                        modifier = Modifier
                            .clip(StudioRoundedShape(10.dp))
                            .background(if (sel) p.accentPrimary else p.bgPanel)
                            .clickable { selectedCat = cat }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            synthCategoryLabel(cat, isZh),
                            color = if (sel) p.onAccent else p.textSecondary,
                            fontSize = 10.5.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }

            // 2-Column Preset Grid
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 210.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                items(filtered, key = { it.id }) { spec ->
                    val active = spec.id == activePresetId
                    val accent = Color(spec.accentHex)
                    val pKey = "synth_${spec.id}"
                    val playing = previewPlayingPresetKey == pKey
                    val loading = previewLoadingPresetKey == pKey
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(StudioRoundedShape(12.dp))
                            .background(if (active) accent.copy(alpha = 0.20f) else p.bgPanel)
                            .border(
                                width = if (active) 1.2.dp else 0.6.dp,
                                color = if (active) accent else p.borderHairline,
                                shape = StudioRoundedShape(12.dp)
                            )
                            .clickable {
                                onSelectPreset(spec)
                                onDismiss()
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(if (playing) p.accentPlay else accent.copy(alpha = 0.18f))
                                .clickable { onPreviewPreset(spec) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (loading) {
                                CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.6.dp, color = accent)
                            } else {
                                Icon(
                                    imageVector = if (playing) Icons.Default.Stop else Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = if (playing) p.onAccent else accent,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = spec.displayName(language),
                                color = if (active) p.textPrimary else p.textPrimary.copy(alpha = 0.92f),
                                fontSize = 11.5.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${synthCategoryLabel(spec.category, isZh)} · ${spec.enName}",
                                color = p.textMuted,
                                fontSize = 9.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (active) {
                            Icon(Icons.Default.Check, null, tint = accent, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }
        }
        }
    }
}

/**
 * Full Categorized Real Instrument Browser for GeneralUser GS v2.0.3 SoundFont2 (78 Real Recorded Instruments!).
 */
@Composable
fun SoundFontPresetBrowserDialog(
    language: AppLanguage,
    activePresetId: String,
    previewPlayingPresetKey: String?,
    previewLoadingPresetKey: String?,
    onPreviewPreset: (SoundFontPresetSpec) -> Unit,
    onSelectPreset: (SoundFontPresetSpec) -> Unit,
    onDismiss: () -> Unit,
    /** When set, the dialog lists these (a user-imported .sf2) instead of the bundled catalog. */
    importedBankName: String? = null,
    importedPresets: List<com.irideswave.model.SoundFontPresetInfo> = emptyList(),
    activeImportedBank: Int = -1,
    activeImportedProgram: Int = -1,
    onSelectImportedPreset: (com.irideswave.model.SoundFontPresetInfo) -> Unit = {},
    onPreviewImportedPreset: ((com.irideswave.model.SoundFontPresetInfo) -> Unit)? = null,
    importedPath: String = ""
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    val usingImported = importedPresets.isNotEmpty()
    var selectedCat by remember { mutableStateOf<SoundFontCategory?>(null) }
    var search by remember { mutableStateOf("") }

    val filtered = remember(selectedCat, search) {
        val q = search.trim().lowercase()
        SoundFontCatalog.allPresets.filter { spec ->
            (selectedCat == null || spec.category == selectedCat) &&
                (q.isEmpty() || spec.zhName.lowercase().contains(q) || spec.enName.lowercase().contains(q))
        }
    }
    val importedFiltered = remember(importedPresets, search) {
        val q = search.trim().lowercase()
        if (q.isEmpty()) importedPresets
        else importedPresets.filter { it.name.lowercase().contains(q) || it.program.toString() == q }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        ScaledUiOverlay {
        val shape = StudioRoundedShape(22.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .widthIn(max = 720.dp)
                .fillMaxHeight(0.82f)
                .shadow(28.dp, shape)
                .clip(shape)
                .background(p.bgElevated)
                .glassBorder(shape)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.LibraryMusic, null, tint = p.accentPlay, modifier = Modifier.size(18.dp))
                    Column {
                        Text(
                            text = if (usingImported) {
                                val count = importedPresets.size
                                if (isZh) "${importedBankName ?: "SoundFont"}（$count 个预设）" else "${importedBankName ?: "SoundFont"} ($count presets)"
                            } else if (isZh) {
                                "真实采样音源库 · GeneralUser GS（${SoundFontCatalog.allPresets.size} 款真实乐器）"
                            } else {
                                "Real Sampled SoundFont Bank · GeneralUser GS (${SoundFontCatalog.allPresets.size})"
                            },
                            color = p.textPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (usingImported) {
                                if (isZh) "导入的 SoundFont2 音源 · 预设来自该文件本身" else "Imported SoundFont2 bank · presets read from the file"
                            } else if (isZh) {
                                "真实多采样录音 · TinySoundFont (MIT) + GeneralUser GS v2.0.3"
                            } else {
                                "Multi-sampled acoustic recordings · TinySoundFont (MIT) + GeneralUser GS v2.0.3"
                            },
                            color = p.textMuted,
                            fontSize = 9.5.sp
                        )
                    }
                }
                IconToolButton(width = 28.dp, height = 28.dp, onClick = onDismiss) { fg ->
                    Icon(Icons.Default.Close, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                }
            }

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
                    cursorBrush = SolidColor(p.accentPlay),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (search.isEmpty()) {
                            Text(
                                if (usingImported) {
                                    if (isZh) "搜索该音源里的预设（名称或音色号）" else "Search presets in this bank..."
                                } else if (isZh) {
                                    "搜索真实采样乐器（如 钢琴、民谣吉他、小提琴、长笛、萨克斯、架子鼓…）"
                                } else {
                                    "Search real sampled instruments..."
                                },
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

            if (!usingImported) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val allSel = selectedCat == null
                    Box(
                        modifier = Modifier
                            .clip(StudioRoundedShape(10.dp))
                            .background(if (allSel) p.accentPlay else p.bgPanel)
                            .clickable { selectedCat = null }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            if (isZh) "全部 (${SoundFontCatalog.allPresets.size})" else "All (${SoundFontCatalog.allPresets.size})",
                            color = if (allSel) p.onAccent else p.textSecondary,
                            fontSize = 10.5.sp,
                            fontWeight = if (allSel) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                    SoundFontCategory.entries.forEach { cat ->
                        val sel = selectedCat == cat
                        Box(
                            modifier = Modifier
                                .clip(StudioRoundedShape(10.dp))
                                .background(if (sel) p.accentPlay else p.bgPanel)
                                .clickable { selectedCat = cat }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                soundFontCategoryLabel(cat, isZh),
                                color = if (sel) p.onAccent else p.textSecondary,
                                fontSize = 10.5.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            }

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 210.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                if (usingImported) {
                    items(importedFiltered, key = { "${it.bank}_${it.program}_${it.name}" }) { preset ->
                        val impKey = "sf2imp_${importedPath.hashCode()}_${preset.bank}_${preset.program}"
                        Sf2PresetCard(
                            name = preset.name,
                            detail = if (preset.bank >= 128) {
                                if (isZh) "鼓组 · Bank ${preset.bank} / Program ${preset.program}" else "Drum kit · Bank ${preset.bank} / Program ${preset.program}"
                            } else {
                                "GM · Bank ${preset.bank} / Program ${preset.program}"
                            },
                            accent = if (preset.bank >= 128) p.accentAmber else p.accentPlay,
                            active = preset.bank == activeImportedBank && preset.program == activeImportedProgram,
                            playing = previewPlayingPresetKey == impKey,
                            loading = previewLoadingPresetKey == impKey,
                            previewEnabled = onPreviewImportedPreset != null,
                            onPreview = { onPreviewImportedPreset?.invoke(preset) },
                            onSelect = { onSelectImportedPreset(preset); onDismiss() }
                        )
                    }
                } else {
                    items(filtered, key = { it.id }) { spec ->
                        val pKey = "sf2_${spec.id}"
                        Sf2PresetCard(
                            name = spec.displayName(language),
                            detail = "${soundFontCategoryLabel(spec.category, isZh)} · GM ${if (spec.isDrumKit) "Kit ${spec.program}" else "#${spec.program + 1}"}",
                            accent = Color(spec.accentHex),
                            active = spec.id == activePresetId,
                            playing = previewPlayingPresetKey == pKey,
                            loading = previewLoadingPresetKey == pKey,
                            previewEnabled = true,
                            onPreview = { onPreviewPreset(spec) },
                            onSelect = { onSelectPreset(spec); onDismiss() }
                        )
                    }
                }
            }
        }
        }
    }
}

/** One preset row shared by the bundled bank and imported banks so both windows look identical. */
@Composable
private fun Sf2PresetCard(
    name: String,
    detail: String,
    accent: Color,
    active: Boolean,
    playing: Boolean,
    loading: Boolean,
    previewEnabled: Boolean,
    onPreview: () -> Unit,
    onSelect: () -> Unit
) {
    val p = LocalStudioPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(StudioRoundedShape(12.dp))
            .background(if (active) accent.copy(alpha = 0.20f) else p.bgPanel)
            .border(
                width = if (active) 1.2.dp else 0.6.dp,
                color = if (active) accent else p.borderHairline,
                shape = StudioRoundedShape(12.dp)
            )
            .clickable { onSelect() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (previewEnabled) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(if (playing) p.accentPlay else accent.copy(alpha = 0.18f))
                    .clickable { onPreview() },
                contentAlignment = Alignment.Center
            ) {
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.6.dp, color = accent)
                } else {
                    Icon(
                        imageVector = if (playing) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = if (playing) p.onAccent else accent,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                color = p.textPrimary,
                fontSize = 11.5.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = detail,
                color = p.textMuted,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (active) {
            Icon(Icons.Default.Check, null, tint = accent, modifier = Modifier.size(15.dp))
        }
    }
}

/**
 * Searchable Preset Browser Dialog for external AAP v0.12.2 plugins, styled identically to
 * `SynthPresetBrowserDialog` and `SoundFontPresetBrowserDialog` with inline preset auditioning.
 */
@Composable
fun AapPresetBrowserDialog(
    pluginName: String,
    language: AppLanguage,
    presets: List<AapHostManager.AapPresetInfo>,
    activePresetIndex: Int,
    canAudition: Boolean,
    auditioningPresetIndex: Int?,
    onPreviewPreset: (Int) -> Unit,
    onSelectPreset: (Int) -> Unit,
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
            presets.filter { preset ->
                val displayName = preset.name.ifBlank { "Preset ${preset.index + 1}" }
                displayName.lowercase().contains(q) || "${preset.index + 1}".contains(q)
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
                .widthIn(max = 720.dp)
                .fillMaxHeight(0.82f)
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
                    Icon(Icons.Default.Extension, null, tint = p.accentPrimary, modifier = Modifier.size(18.dp))
                    Column {
                        Text(
                            text = if (isZh) "$pluginName 原生预设（${presets.size}）"
                            else "$pluginName Presets (${presets.size})",
                            color = p.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (canAudition) {
                                if (isZh) "AAP 0.12.2 原生预设库 · 点击左侧播放键可试听当前音色"
                                else "AAP 0.12.2 native preset bank · Tap play to audition"
                            } else {
                                if (isZh) "AAP 0.12.2 原生预设库"
                                else "AAP 0.12.2 native preset bank"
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
                    cursorBrush = SolidColor(p.accentPrimary),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (search.isEmpty()) {
                            Text(
                                if (isZh) "搜索 $pluginName 预设名称或编号…" else "Search $pluginName presets...",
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
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (presets.isEmpty()) {
                            if (isZh) "该插件未公开原生预设列表" else "No native presets reported by plugin"
                        } else {
                            if (isZh) "未找到匹配的预设" else "No matching presets"
                        },
                        color = p.textMuted,
                        fontSize = 12.sp
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 210.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    itemsIndexed(filtered, key = { idx, preset -> "${idx}_${preset.index}" }) { _, preset ->
                        val active = preset.index == activePresetIndex
                        val playing = canAudition && auditioningPresetIndex == preset.index
                        val accent = p.accentPrimary
                        val label = preset.name.ifBlank { "Preset ${preset.index + 1}" }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(StudioRoundedShape(12.dp))
                                .background(if (active) accent.copy(alpha = 0.20f) else p.bgPanel)
                                .border(
                                    width = if (active) 1.2.dp else 0.6.dp,
                                    color = if (active) accent else p.borderHairline,
                                    shape = StudioRoundedShape(12.dp)
                                )
                                .clickable {
                                    onSelectPreset(preset.index)
                                    onDismiss()
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (canAudition) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(if (playing) p.accentPlay else accent.copy(alpha = 0.18f))
                                        .clickable { onPreviewPreset(preset.index) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (playing) Icons.Default.Stop else Icons.Default.PlayArrow,
                                        contentDescription = if (playing) {
                                            if (isZh) "停止试听" else "Stop preview"
                                        } else {
                                            if (isZh) "试听预设" else "Audition preset"
                                        },
                                        tint = if (playing) p.onAccent else accent,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = label,
                                    color = if (active) p.textPrimary else p.textPrimary.copy(alpha = 0.92f),
                                    fontSize = 11.5.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "#${preset.index + 1} · $pluginName",
                                    color = p.textMuted,
                                    fontSize = 9.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (active) {
                                Icon(Icons.Default.Check, null, tint = accent, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }
        }
        }
    }
}
