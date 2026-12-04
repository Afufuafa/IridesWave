package com.irideswave.app.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.model.AppLanguage
import com.irideswave.model.ClipDoubleTapAction
import com.irideswave.model.DemoProjectFactory
import com.irideswave.model.DiscoveredAapPlugin
import com.irideswave.model.DiscoveredClapPlugin
import com.irideswave.model.DiscoveredLanPlugin
import com.irideswave.model.LanBridgeServerInfo
import com.irideswave.model.OpenUtauVoicebank
import com.irideswave.model.PluginNoteKeys
import com.irideswave.model.ResourceCategory
import com.irideswave.model.ResourceItem
import com.irideswave.model.SoundFontCatalog
import com.irideswave.model.SoundFontCategory
import com.irideswave.model.SynthPresetCatalog
import com.irideswave.model.SynthPresetCategory
import com.irideswave.model.VocalBackendKind
import java.io.File
import kotlin.math.abs

/**
 * Ableton Live-inspired Left Resource Browser Panel with Grouping & Consistent Long-Press Drag/Menu:
 *  - Smooth 1-finger LazyColumn scrolling (drag ONLY activates after long-press, matching Tracks & Clips!).
 *  - Long-press & release in place (or right-click) opens secondary context menu on every item!
 *  - Long-press & drag onto Arrangement tracks applies item ONLY when finger reaches an actual track!
 *  - Built-in User Groups strip (+ New Group, Assign item to Group, Filter by Group).
 */
@Composable
fun ResourceBrowserPanel(
    discoveredAapPlugins: List<DiscoveredAapPlugin>,
    discoveredClapPlugins: List<DiscoveredClapPlugin> = emptyList(),
    discoveredLanPlugins: List<DiscoveredLanPlugin> = emptyList(),
    connectedLanServer: LanBridgeServerInfo? = null,
    vocalVoicebanks: List<OpenUtauVoicebank> = emptyList(),
    importedAudioFiles: List<File>,
    resourceGroups: List<String>,
    resourceGroupAssignments: Map<String, String>,
    pluginNotes: Map<String, String> = emptyMap(),
    onSavePluginNote: (noteKey: String, note: String) -> Unit = { _, _ -> },
    doubleTapAction: ClipDoubleTapAction = ClipDoubleTapAction.TOGGLE_SELECT,
    previewPlayingAudioPath: String? = null,
    previewPlayingInstrumentId: String? = null,
    previewLoadingInstrumentId: String? = null,
    onTogglePreviewAudio: (File) -> Unit = {},
    onTogglePreviewInstrument: (ResourceItem) -> Unit = {},
    onRenameAudioFile: (File, String) -> Unit = { _, _ -> },
    onDeleteAudioFiles: (List<File>) -> Unit = {},
    onCreateResourceGroup: (String) -> Unit,
    onAssignResourceToGroup: (itemId: String, groupName: String?) -> Unit,
    onRescanAap: () -> Unit,
    onImportClapClick: () -> Unit = {},
    onImportVoicebankClick: () -> Unit = {},
    onOpenDiffSingerHub: () -> Unit = {},
    onOpenLanBridgeSettings: () -> Unit = {},
    onImportAudioClick: () -> Unit,
    onQuickApplyItem: (ResourceItem) -> Unit,
    onCreateTrackWithItem: (ResourceItem) -> Unit,
    onDragStart: (item: ResourceItem, rootPos: Offset) -> Unit,
    onDragMove: (delta: Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val view = LocalView.current

    var activeCategory by remember { mutableStateOf(ResourceCategory.INSTRUMENTS) }
    var activeGroupFilter by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var showNewGroupDialog by remember { mutableStateOf(false) }
    var assignGroupItem by remember { mutableStateOf<ResourceItem?>(null) }
    var renamingAudioFile by remember { mutableStateOf<File?>(null) }
    var editingNoteTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var checkedItemIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val audioFileByPath = remember(importedAudioFiles) { importedAudioFiles.associateBy { it.absolutePath } }

    val allItems = remember(s, discoveredAapPlugins, discoveredClapPlugins, discoveredLanPlugins, vocalVoicebanks, importedAudioFiles) {
        val list = mutableListOf<ResourceItem>()
        val isZh = s.cancel == "取消"
        val lang = if (isZh) AppLanguage.ZH_CN else AppLanguage.EN

        // 1. Unified IridesWave Synthesizer Group (ALL 49 audited synth presets organized under IridesWave Synth!)
        SynthPresetCatalog.allPresets.forEach { sp ->
            val subCat = when (sp.category) {
                SynthPresetCategory.WAVETABLE -> if (isZh) "波表合成" else "Wavetable"
                SynthPresetCategory.KEYS -> if (isZh) "合成键盘" else "Synth Keys"
                SynthPresetCategory.GUITAR_PLUCK -> if (isZh) "拨弦合成" else "Plucked"
                SynthPresetCategory.ORCHESTRA -> if (isZh) "合成管弦" else "Synth Orch"
                SynthPresetCategory.WORLD -> if (isZh) "民族建模" else "Folk Model"
                SynthPresetCategory.BASS_808 -> if (isZh) "808/低音" else "808 & Bass"
                SynthPresetCategory.FM_PAD -> if (isZh) "FM与氛围" else "FM & Pad"
                SynthPresetCategory.DRUMS -> if (isZh) "合成鼓组" else "Synth Drums"
            }
            list.add(
                ResourceItem(
                    id = "synth_${sp.id}",
                    name = sp.displayName(lang),
                    subtitle = "$subCat · ${sp.enName}",
                    category = ResourceCategory.INSTRUMENTS,
                    accentHex = sp.accentHex,
                    synthPresetIndex = sp.enginePresetIndex,
                    synthPresetId = sp.id,
                    builtinInstrumentId = if (sp.enginePluginId == DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID) null else sp.enginePluginId
                )
            )
        }

        // 2. Real Multi-Sampled SoundFont2 Bank Group (ALL 78 GeneralUser GS v2.0.3 real acoustic instruments!)
        SoundFontCatalog.allPresets.forEach { sf ->
            val subCat = when (sf.category) {
                SoundFontCategory.PIANO_KEYS -> if (isZh) "钢琴与键盘" else "Piano & Keys"
                SoundFontCategory.GUITAR_BASS -> if (isZh) "吉他与贝斯" else "Guitar & Bass"
                SoundFontCategory.STRINGS -> if (isZh) "弦乐与竖琴" else "Strings & Harp"
                SoundFontCategory.BRASS -> if (isZh) "铜管乐器" else "Brass"
                SoundFontCategory.WOODWINDS -> if (isZh) "木管与萨克斯" else "Winds & Sax"
                SoundFontCategory.CHOIR_VOX -> if (isZh) "人声合唱" else "Choir & Voice"
                SoundFontCategory.WORLD_MALLET -> if (isZh) "民族与打击" else "World & Mallet"
                SoundFontCategory.DRUMS -> if (isZh) "真实架子鼓" else "Real Drum Kits"
            }
            list.add(
                ResourceItem(
                    id = "sf2_${sf.id}",
                    name = sf.displayName(lang),
                    subtitle = "$subCat · SF2",
                    category = ResourceCategory.INSTRUMENTS,
                    accentHex = sf.accentHex,
                    builtinInstrumentId = DemoProjectFactory.BUILTIN_SOUNDFONT_PLUGIN_ID,
                    soundFontBank = sf.bank,
                    soundFontProgram = sf.program
                )
            )
        }
        // 2. Built-in Insert Audio Effects (7 Copyright-Free Real C++ DSP FX!)
        list.add(
            ResourceItem(
                id = "fx_builtin_filter",
                name = s.fxFilterTitle,
                subtitle = "LP / HP / BP · SVF",
                category = ResourceCategory.EFFECTS,
                accentHex = 0xFF879ED1L,
                fxPluginId = DemoProjectFactory.BUILTIN_FILTER_PLUGIN_ID
            )
        )
        list.add(
            ResourceItem(
                id = "fx_builtin_eq3",
                name = s.fxEq3Title,
                subtitle = "Low / Mid / High · EQ",
                category = ResourceCategory.EFFECTS,
                accentHex = 0xFF7FA8B4L,
                fxPluginId = DemoProjectFactory.BUILTIN_EQ3_PLUGIN_ID
            )
        )
        list.add(
            ResourceItem(
                id = "fx_builtin_comp",
                name = s.fxCompTitle,
                subtitle = "Stereo VCA Dynamics",
                category = ResourceCategory.EFFECTS,
                accentHex = 0xFFCBB590L,
                fxPluginId = DemoProjectFactory.BUILTIN_COMP_PLUGIN_ID
            )
        )
        list.add(
            ResourceItem(
                id = "fx_builtin_chorus",
                name = s.fxChorusTitle,
                subtitle = "Stereo BBD Modulator",
                category = ResourceCategory.EFFECTS,
                accentHex = 0xFF88A89BL,
                fxPluginId = DemoProjectFactory.BUILTIN_CHORUS_PLUGIN_ID
            )
        )
        list.add(
            ResourceItem(
                id = "fx_builtin_drive",
                name = s.fxDriveTitle,
                subtitle = "Tube Sat & Lo-Fi Crush",
                category = ResourceCategory.EFFECTS,
                accentHex = 0xFFC8929AL,
                fxPluginId = DemoProjectFactory.BUILTIN_DRIVE_PLUGIN_ID
            )
        )
        list.add(
            ResourceItem(
                id = "fx_builtin_reverb",
                name = s.fxReverbTitle,
                subtitle = "Stereo Reverb · Insert",
                category = ResourceCategory.EFFECTS,
                accentHex = 0xFF88A89BL,
                fxPluginId = DemoProjectFactory.BUILTIN_REVERB_PLUGIN_ID
            )
        )
        list.add(
            ResourceItem(
                id = "fx_builtin_delay",
                name = s.fxDelayTitle,
                subtitle = "Ping-Pong · Insert",
                category = ResourceCategory.EFFECTS,
                accentHex = 0xFFA596C4L,
                fxPluginId = DemoProjectFactory.BUILTIN_DELAY_PLUGIN_ID
            )
        )
        // 3. OpenUtau Dual-Backend Singing Voicebanks (Built-in + Imported UTAU / DiffSinger)
        vocalVoicebanks.forEach { vb ->
            val kindTag = when (vb.backend) {
                VocalBackendKind.OPENUTAU_DIFFSINGER -> "DiffSinger · ONNX"
                VocalBackendKind.OPENUTAU_UTAU -> "OpenUtau · UTAU"
                VocalBackendKind.BUILTIN_FORMANT -> "OpenUtau · Vocal"
            }
            list.add(
                ResourceItem(
                    id = "vocal_${vb.id}",
                    name = vb.name,
                    subtitle = "$kindTag · ${vb.language}",
                    category = ResourceCategory.INSTRUMENTS,
                    accentHex = vb.accentHex,
                    vocalVoicebank = vb
                )
            )
        }

        // 4. Native Android ARM64 CLAP v1.2 Plugins (Instruments & FX)
        discoveredClapPlugins.forEach { clap ->
            list.add(
                ResourceItem(
                    id = "clap_${clap.pluginId}",
                    name = clap.displayName,
                    subtitle = "CLAP 1.2 · ${clap.vendor}",
                    category = if (clap.isInstrument) ResourceCategory.INSTRUMENTS else ResourceCategory.EFFECTS,
                    accentHex = if (clap.isInstrument) 0xFF7FA8B4L else 0xFFA596C4L,
                    clapPlugin = clap
                )
            )
            list.add(
                ResourceItem(
                    id = "plug_clap_${clap.pluginId}",
                    name = clap.displayName,
                    subtitle = "CLAP · ${if (clap.isInstrument) s.aapInstrument else s.aapEffect}",
                    category = ResourceCategory.AAP_PLUGINS,
                    accentHex = if (clap.isInstrument) 0xFF7FA8B4L else 0xFFA596C4L,
                    clapPlugin = clap
                )
            )
        }

        // 5. LAN / USB-C PC Bridge Plugins (Desktop VST/CLAP streamed over Wi-Fi / USB-C)
        discoveredLanPlugins.forEach { lan ->
            list.add(
                ResourceItem(
                    id = "lan_${lan.pluginId}",
                    name = lan.displayName,
                    subtitle = "PC ${lan.formatLabel} · ${lan.serverName.ifBlank { lan.serverHost }}",
                    category = if (lan.isInstrument) ResourceCategory.INSTRUMENTS else ResourceCategory.EFFECTS,
                    accentHex = if (lan.isInstrument) 0xFFD4A276L else 0xFFC8929AL,
                    lanPlugin = lan
                )
            )
            list.add(
                ResourceItem(
                    id = "plug_lan_${lan.pluginId}",
                    name = lan.displayName,
                    subtitle = "LAN PC · ${if (lan.isInstrument) s.aapInstrument else s.aapEffect}",
                    category = ResourceCategory.AAP_PLUGINS,
                    accentHex = if (lan.isInstrument) 0xFFD4A276L else 0xFFC8929AL,
                    lanPlugin = lan
                )
            )
        }

        // 6. Discovered External AAP Plugins
        discoveredAapPlugins.forEach { plug ->
            list.add(
                ResourceItem(
                    id = "aap_${plug.pluginId}",
                    name = plug.displayName,
                    subtitle = if (plug.isInstrument) s.aapInstrument else s.aapEffect,
                    category = ResourceCategory.AAP_PLUGINS,
                    accentHex = if (plug.isInstrument) 0xFF879ED1L else 0xFFCBB590L,
                    aapPlugin = plug
                )
            )
        }
        // 4. Imported Local Audio Samples
        importedAudioFiles.forEach { f ->
            list.add(
                ResourceItem(
                    id = "audio_${f.name}",
                    name = f.nameWithoutExtension,
                    subtitle = f.extension.uppercase(),
                    category = ResourceCategory.AUDIO_SAMPLES,
                    accentHex = 0xFF88A89BL,
                    audioFilePath = f.absolutePath
                )
            )
        }
        list
    }

    val filtered = remember(allItems, activeCategory, activeGroupFilter, resourceGroupAssignments, searchQuery, pluginNotes) {
        val q = searchQuery.trim().lowercase()
        allItems.filter { item ->
            val matchGroup = activeGroupFilter == null || resourceGroupAssignments[item.id] == activeGroupFilter
            val matchCat = if (q.isNotEmpty() || activeGroupFilter != null) true else item.category == activeCategory
            val matchQ = q.isEmpty() ||
                item.name.lowercase().contains(q) ||
                item.subtitle.lowercase().contains(q) ||
                (item.resolveUserNote(pluginNotes)?.lowercase()?.contains(q) == true)
            matchGroup && matchCat && matchQ
        }
    }
    val validItemIds = remember(allItems) { allItems.map { it.id }.toSet() }
    val activeCheckedIds = remember(checkedItemIds, validItemIds) { checkedItemIds.intersect(validItemIds) }
    val checkedItems = remember(allItems, activeCheckedIds) { allItems.filter { it.id in activeCheckedIds } }
    val checkedAudioFiles = remember(checkedItems, audioFileByPath) {
        checkedItems.mapNotNull { it.audioFilePath?.let(audioFileByPath::get) }
    }

    val panelShape = RoundedCornerShape(18.dp)

    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(panelShape)
            .background(p.bgPanel)
            .glassBorder(panelShape)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // 1. Search Input + Context Action (Import Audio / Rescan AAP)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(28.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.bgSurface)
                    .padding(horizontal = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(14.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (searchQuery.isEmpty()) {
                        Text(s.browserSearchHint, color = p.textMuted, fontSize = 10.5.sp)
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = TextStyle(color = p.textPrimary, fontSize = 10.5.sp),
                        cursorBrush = SolidColor(p.accentPrimary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = null,
                        tint = p.textMuted,
                        modifier = Modifier.size(13.dp).clickable { searchQuery = "" }
                    )
                }
            }

            if (activeCategory == ResourceCategory.AAP_PLUGINS) {
                IconToolButton(width = 26.dp, height = 26.dp, onClick = onImportClapClick) { fg ->
                    Icon(Icons.Default.FileUpload, contentDescription = "Import CLAP", tint = p.accentPrimary, modifier = Modifier.size(14.dp))
                }
                IconToolButton(width = 26.dp, height = 26.dp, onClick = onOpenLanBridgeSettings) { fg ->
                    Icon(
                        Icons.Default.Lan,
                        contentDescription = "LAN PC Bridge",
                        tint = if (connectedLanServer != null) p.accentPlay else fg,
                        modifier = Modifier.size(14.dp)
                    )
                }
                IconToolButton(width = 26.dp, height = 26.dp, onClick = onRescanAap) { fg ->
                    Icon(Icons.Default.Refresh, contentDescription = s.aapRescan, tint = fg, modifier = Modifier.size(14.dp))
                }
            } else if (activeCategory == ResourceCategory.AUDIO_SAMPLES) {
                IconToolButton(width = 26.dp, height = 26.dp, onClick = onImportAudioClick) { fg ->
                    Icon(Icons.Default.Add, contentDescription = s.fileImportAudio, tint = p.accentPlay, modifier = Modifier.size(15.dp))
                }
            }
        }

        // 2. Category Pill Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(11.dp))
                .background(p.bgSurface)
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            ResourceCategory.entries.forEach { cat ->
                val active = activeGroupFilter == null && activeCategory == cat
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(24.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (active) p.bgSurfaceHover else Color.Transparent)
                        .clickable { activeGroupFilter = null; activeCategory = cat },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = s.browserCategoryName(cat),
                        color = if (active) p.accentPrimary else p.textMuted,
                        fontSize = 9.5.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1
                    )
                }
            }
        }

        // 3. Resource Groups Strip (Custom Grouping + "+")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .height(22.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (activeGroupFilter == null) p.accentPrimary.copy(alpha = 0.2f) else p.bgSurface)
                    .clickable { activeGroupFilter = null }
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = s.browserGroupAll,
                    color = if (activeGroupFilter == null) p.accentPrimary else p.textMuted,
                    fontSize = 9.sp,
                    fontWeight = if (activeGroupFilter == null) FontWeight.SemiBold else FontWeight.Normal
                )
            }
            resourceGroups.forEach { grp ->
                val sel = activeGroupFilter == grp
                Box(
                    modifier = Modifier
                        .height(22.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (sel) p.accentSecondary else p.bgSurface)
                        .clickable { activeGroupFilter = if (sel) null else grp }
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = grp,
                        color = if (sel) p.onAccent else p.textSecondary,
                        fontSize = 9.sp,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
            IconToolButton(width = 22.dp, height = 22.dp, cornerRadius = 11.dp, onClick = { showNewGroupDialog = true }) { fg ->
                Icon(Icons.Default.Add, contentDescription = s.browserNewGroup, tint = fg, modifier = Modifier.size(13.dp))
            }
        }

        // 3b. Multi-Select Batch Bar (shown when 1+ resource items are checked!)
        if (activeCheckedIds.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.accentPrimary.copy(alpha = 0.14f))
                    .padding(horizontal = 7.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = s.menuSelectedCount(activeCheckedIds.size),
                    color = p.accentPrimary,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .height(22.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(p.accentPlay.copy(alpha = 0.20f))
                        .clickable {
                            checkedItems.forEach { onCreateTrackWithItem(it) }
                            checkedItemIds = emptySet()
                        }
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = s.browserBatchAddTracks(checkedItems.size),
                        color = p.accentPlay,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
                if (checkedAudioFiles.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .height(22.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(p.accentArm.copy(alpha = 0.20f))
                            .clickable {
                                onDeleteAudioFiles(checkedAudioFiles)
                                checkedItemIds = emptySet()
                            }
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = s.browserDeleteSelected(checkedAudioFiles.size),
                            color = p.accentArm,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
                IconToolButton(width = 20.dp, height = 20.dp, cornerRadius = 6.dp, onClick = { checkedItemIds = emptySet() }) { fg ->
                    Icon(Icons.Default.Close, contentDescription = null, tint = fg, modifier = Modifier.size(12.dp))
                }
            }
        }

        // 4. Scrollable Resource List (Layer-Group Hierarchical Instrument Tree for INSTRUMENTS; flat list for others)
        val isZhUi = s.cancel == "取消"
        var expandedGroups by remember {
            mutableStateOf(
                setOf(
                    "grp_sf2_bank",
                    "grp_irides_synth",
                    "grp_openutau_vocal",
                    "grp_native_clap",
                    "grp_lan_pc",
                    "sub_sf2_${SoundFontCategory.PIANO_KEYS.name}",
                    "sub_synth_${SynthPresetCategory.WAVETABLE.name}"
                )
            )
        }
        fun toggleGroupExpanded(key: String) {
            expandedGroups = if (key in expandedGroups) expandedGroups - key else expandedGroups + key
        }

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(s.browserEmptyCategory, color = p.textMuted, fontSize = 11.sp)
            }
        } else if (activeCategory == ResourceCategory.INSTRUMENTS && searchQuery.isBlank() && activeGroupFilter == null) {
            val itemById = remember(filtered) { filtered.associateBy { it.id } }
            val sf2Count = SoundFontCatalog.allPresets.size
            val synthCount = SynthPresetCatalog.allPresets.size

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // ===== LAYER GROUP 1: REAL MULTI-SAMPLED SOUNDFONT BANK (GeneralUser GS · SF2) =====
                item(key = "hdr_grp_sf2_bank") {
                    InstrumentLayerGroupHeader(
                        title = if (isZhUi) "真实采样音源库 · GeneralUser GS" else "Real Sampled · GeneralUser GS",
                        badge = "SF2 · $sf2Count",
                        accent = p.accentPlay,
                        expanded = "grp_sf2_bank" in expandedGroups,
                        indentLevel = 0,
                        isRootBank = true,
                        onToggle = { toggleGroupExpanded("grp_sf2_bank") }
                    )
                }
                if ("grp_sf2_bank" in expandedGroups) {
                    SoundFontCategory.entries.forEach { sfCat ->
                        val catSpecs = SoundFontCatalog.allPresets.filter { it.category == sfCat }
                        val subKey = "sub_sf2_${sfCat.name}"
                        val subExpanded = subKey in expandedGroups
                        val catLabel = when (sfCat) {
                            SoundFontCategory.PIANO_KEYS -> if (isZhUi) "钢琴与键盘" else "Piano & Keys"
                            SoundFontCategory.GUITAR_BASS -> if (isZhUi) "吉他与贝斯" else "Guitar & Bass"
                            SoundFontCategory.STRINGS -> if (isZhUi) "弦乐与竖琴" else "Strings & Harp"
                            SoundFontCategory.BRASS -> if (isZhUi) "铜管乐器" else "Brass"
                            SoundFontCategory.WOODWINDS -> if (isZhUi) "木管与萨克斯" else "Winds & Sax"
                            SoundFontCategory.CHOIR_VOX -> if (isZhUi) "人声合唱" else "Choir & Voice"
                            SoundFontCategory.WORLD_MALLET -> if (isZhUi) "民族与打击" else "World & Mallet"
                            SoundFontCategory.DRUMS -> if (isZhUi) "真实架子鼓" else "Real Drum Kits"
                        }
                        val catAccent = Color(catSpecs.firstOrNull()?.accentHex ?: 0xFF88A89BL)
                        item(key = "hdr_$subKey") {
                            InstrumentLayerGroupHeader(
                                title = catLabel,
                                badge = "${catSpecs.size}",
                                accent = catAccent,
                                expanded = subExpanded,
                                indentLevel = 1,
                                isRootBank = false,
                                onToggle = { toggleGroupExpanded(subKey) }
                            )
                        }
                        if (subExpanded) {
                            items(catSpecs, key = { "sf2_${it.id}" }) { sf ->
                                val item = itemById["sf2_${sf.id}"] ?: return@items
                                val isChecked = item.id in activeCheckedIds
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(start = 18.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(2.dp)
                                            .height(32.dp)
                                            .clip(CircleShape)
                                            .background(catAccent.copy(alpha = 0.40f))
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Box(modifier = Modifier.weight(1f)) {
                                        ResourceDraggableRow(
                                            item = item,
                                            assignedGroup = resourceGroupAssignments[item.id],
                                            userNote = item.resolveUserNote(pluginNotes),
                                            canEditNote = item.resolveNoteKey() != null,
                                            isAudioItem = false,
                                            canPreview = true,
                                            isChecked = isChecked,
                                            isPreviewPlaying = previewPlayingInstrumentId == item.id,
                                            isPreviewLoading = previewLoadingInstrumentId == item.id,
                                            doubleTapAction = doubleTapAction,
                                            onToggleChecked = {
                                                checkedItemIds = if (isChecked) checkedItemIds - item.id else checkedItemIds + item.id
                                            },
                                            onTogglePreview = { onTogglePreviewInstrument(item) },
                                            onRenameAudio = {},
                                            onDeleteAudio = {},
                                            onEditNote = { item.resolveNoteKey()?.let { k -> editingNoteTarget = k to item.name } },
                                            onApplyToTrack = { onQuickApplyItem(item) },
                                            onCreateTrackWith = { onCreateTrackWithItem(item) },
                                            onAssignGroup = { assignGroupItem = item },
                                            onDragStart = { rootPos ->
                                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                                onDragStart(item, rootPos)
                                            },
                                            onDragMove = onDragMove,
                                            onDragEnd = onDragEnd,
                                            onDragCancel = onDragCancel
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // ===== LAYER GROUP 2: UNIFIED IRIDESWAVE SYNTHESIZER (49 AUDITED PRESETS) =====
                item(key = "hdr_grp_irides_synth") {
                    Spacer(Modifier.height(2.dp))
                    InstrumentLayerGroupHeader(
                        title = s.synthTitle,
                        badge = "${if (isZhUi) "合成" else "Synth"} · $synthCount",
                        accent = p.accentPrimary,
                        expanded = "grp_irides_synth" in expandedGroups,
                        indentLevel = 0,
                        isRootBank = true,
                        onToggle = { toggleGroupExpanded("grp_irides_synth") }
                    )
                }
                if ("grp_irides_synth" in expandedGroups) {
                    SynthPresetCategory.entries.forEach { synCat ->
                        val catSpecs = SynthPresetCatalog.allPresets.filter { it.category == synCat }
                        val subKey = "sub_synth_${synCat.name}"
                        val subExpanded = subKey in expandedGroups
                        val catLabel = when (synCat) {
                            SynthPresetCategory.WAVETABLE -> if (isZhUi) "波表合成" else "Wavetable"
                            SynthPresetCategory.KEYS -> if (isZhUi) "合成键盘" else "Synth Keys"
                            SynthPresetCategory.GUITAR_PLUCK -> if (isZhUi) "拨弦合成" else "Plucked"
                            SynthPresetCategory.ORCHESTRA -> if (isZhUi) "合成管弦" else "Synth Orch"
                            SynthPresetCategory.WORLD -> if (isZhUi) "民族建模" else "Folk Model"
                            SynthPresetCategory.BASS_808 -> if (isZhUi) "808/低音" else "808 & Bass"
                            SynthPresetCategory.FM_PAD -> if (isZhUi) "FM与氛围" else "FM & Pad"
                            SynthPresetCategory.DRUMS -> if (isZhUi) "合成鼓组" else "Synth Drums"
                        }
                        val catAccent = Color(catSpecs.firstOrNull()?.accentHex ?: 0xFF879ED1L)
                        item(key = "hdr_$subKey") {
                            InstrumentLayerGroupHeader(
                                title = catLabel,
                                badge = "${catSpecs.size}",
                                accent = catAccent,
                                expanded = subExpanded,
                                indentLevel = 1,
                                isRootBank = false,
                                onToggle = { toggleGroupExpanded(subKey) }
                            )
                        }
                        if (subExpanded) {
                            items(catSpecs, key = { "synth_${it.id}" }) { sp ->
                                val item = itemById["synth_${sp.id}"] ?: return@items
                                val isChecked = item.id in activeCheckedIds
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(start = 18.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(2.dp)
                                            .height(32.dp)
                                            .clip(CircleShape)
                                            .background(catAccent.copy(alpha = 0.40f))
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Box(modifier = Modifier.weight(1f)) {
                                        ResourceDraggableRow(
                                            item = item,
                                            assignedGroup = resourceGroupAssignments[item.id],
                                            userNote = item.resolveUserNote(pluginNotes),
                                            canEditNote = item.resolveNoteKey() != null,
                                            isAudioItem = false,
                                            canPreview = true,
                                            isChecked = isChecked,
                                            isPreviewPlaying = previewPlayingInstrumentId == item.id,
                                            isPreviewLoading = previewLoadingInstrumentId == item.id,
                                            doubleTapAction = doubleTapAction,
                                            onToggleChecked = {
                                                checkedItemIds = if (isChecked) checkedItemIds - item.id else checkedItemIds + item.id
                                            },
                                            onTogglePreview = { onTogglePreviewInstrument(item) },
                                            onRenameAudio = {},
                                            onDeleteAudio = {},
                                            onEditNote = { item.resolveNoteKey()?.let { k -> editingNoteTarget = k to item.name } },
                                            onApplyToTrack = { onQuickApplyItem(item) },
                                            onCreateTrackWith = { onCreateTrackWithItem(item) },
                                            onAssignGroup = { assignGroupItem = item },
                                            onDragStart = { rootPos ->
                                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                                onDragStart(item, rootPos)
                                            },
                                            onDragMove = onDragMove,
                                            onDragEnd = onDragEnd,
                                            onDragCancel = onDragCancel
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // ===== LAYER GROUP 3: OPENUTAU SINGING VOCAL ENGINE (UTAU + DIFFSINGER DUAL BACKEND) =====
                val vocalItems = vocalVoicebanks.mapNotNull { itemById["vocal_${it.id}"] }
                item(key = "hdr_grp_openutau_vocal") {
                    InstrumentLayerGroupHeader(
                        title = if (isZhUi) "OpenUtau 歌声合成引擎" else "OpenUtau Vocal Engine",
                        badge = "UTAU/DS · ${vocalItems.size}",
                        accent = Color(0xFFD492B4L),
                        expanded = "grp_openutau_vocal" in expandedGroups,
                        indentLevel = 0,
                        isRootBank = true,
                        onToggle = { toggleGroupExpanded("grp_openutau_vocal") }
                    )
                }
                if ("grp_openutau_vocal" in expandedGroups) {
                    item(key = "vocal_diffsinger_hub_cta") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 4.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFFA596C4L).copy(alpha = 0.20f))
                                .clickable { onOpenDiffSingerHub() }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isZhUi) "下载开源 DiffSinger 神经声库 / 声码器" else "Download Open-Source DiffSinger Banks",
                                    color = Color(0xFFD492B4L),
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isZhUi) "真人生唱 ONNX 管线 · 支持 .zip / .oudep 导入" else "Real neural ONNX singing · .zip / .oudep",
                                    color = p.textMuted,
                                    fontSize = 9.sp
                                )
                            }
                            Icon(Icons.Default.CloudDownload, contentDescription = null, tint = Color(0xFFD492B4L), modifier = Modifier.size(15.dp))
                        }
                    }
                    items(vocalItems, key = { it.id }) { item ->
                        val isChecked = item.id in activeCheckedIds
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .height(32.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFD492B4L).copy(alpha = 0.45f))
                            )
                            Spacer(Modifier.width(5.dp))
                            Box(modifier = Modifier.weight(1f)) {
                                ResourceDraggableRow(
                                    item = item,
                                    assignedGroup = resourceGroupAssignments[item.id],
                                    userNote = item.resolveUserNote(pluginNotes),
                                    canEditNote = item.resolveNoteKey() != null,
                                    isAudioItem = false,
                                    canPreview = true,
                                    isChecked = isChecked,
                                    isPreviewPlaying = previewPlayingInstrumentId == item.id,
                                    isPreviewLoading = previewLoadingInstrumentId == item.id,
                                    doubleTapAction = doubleTapAction,
                                    onToggleChecked = {
                                        checkedItemIds = if (isChecked) checkedItemIds - item.id else checkedItemIds + item.id
                                    },
                                    onTogglePreview = { onTogglePreviewInstrument(item) },
                                    onRenameAudio = {},
                                    onDeleteAudio = {},
                                    onEditNote = { item.resolveNoteKey()?.let { k -> editingNoteTarget = k to item.name } },
                                    onApplyToTrack = { onQuickApplyItem(item) },
                                    onCreateTrackWith = { onCreateTrackWithItem(item) },
                                    onAssignGroup = { assignGroupItem = item },
                                    onDragStart = { rootPos ->
                                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                        onDragStart(item, rootPos)
                                    },
                                    onDragMove = onDragMove,
                                    onDragEnd = onDragEnd,
                                    onDragCancel = onDragCancel
                                )
                            }
                        }
                    }
                    item(key = "act_import_voicebank") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, top = 2.dp, bottom = 2.dp)
                                .height(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(p.bgSurface)
                                .clickable { onImportVoicebankClick() }
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.Default.Add, null, tint = Color(0xFFD492B4L), modifier = Modifier.size(13.dp))
                            Text(
                                text = if (isZhUi) "导入 OpenUtau 声库 (.zip / .onnx)" else "Import OpenUtau Bank (.zip / .onnx)",
                                color = p.textSecondary,
                                fontSize = 9.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // ===== LAYER GROUP 4: NATIVE ARM64 CLAP v1.2 INSTRUMENTS =====
                val clapInstItems = discoveredClapPlugins.filter { it.isInstrument }.mapNotNull { itemById["clap_${it.pluginId}"] }
                item(key = "hdr_grp_native_clap") {
                    InstrumentLayerGroupHeader(
                        title = if (isZhUi) "原生 CLAP 乐器 (ARM64)" else "Native CLAP Instruments",
                        badge = "CLAP · ${clapInstItems.size}",
                        accent = Color(0xFF7FA8B4L),
                        expanded = "grp_native_clap" in expandedGroups,
                        indentLevel = 0,
                        isRootBank = true,
                        onToggle = { toggleGroupExpanded("grp_native_clap") }
                    )
                }
                if ("grp_native_clap" in expandedGroups) {
                    items(clapInstItems, key = { it.id }) { item ->
                        val isChecked = item.id in activeCheckedIds
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .height(32.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF7FA8B4L).copy(alpha = 0.45f))
                            )
                            Spacer(Modifier.width(5.dp))
                            Box(modifier = Modifier.weight(1f)) {
                                ResourceDraggableRow(
                                    item = item,
                                    assignedGroup = resourceGroupAssignments[item.id],
                                    userNote = item.resolveUserNote(pluginNotes),
                                    canEditNote = item.resolveNoteKey() != null,
                                    isAudioItem = false,
                                    canPreview = false,
                                    isChecked = isChecked,
                                    isPreviewPlaying = false,
                                    isPreviewLoading = false,
                                    doubleTapAction = doubleTapAction,
                                    onToggleChecked = {
                                        checkedItemIds = if (isChecked) checkedItemIds - item.id else checkedItemIds + item.id
                                    },
                                    onTogglePreview = {},
                                    onRenameAudio = {},
                                    onDeleteAudio = {},
                                    onEditNote = { item.resolveNoteKey()?.let { k -> editingNoteTarget = k to item.name } },
                                    onApplyToTrack = { onQuickApplyItem(item) },
                                    onCreateTrackWith = { onCreateTrackWithItem(item) },
                                    onAssignGroup = { assignGroupItem = item },
                                    onDragStart = { rootPos ->
                                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                        onDragStart(item, rootPos)
                                    },
                                    onDragMove = onDragMove,
                                    onDragEnd = onDragEnd,
                                    onDragCancel = onDragCancel
                                )
                            }
                        }
                    }
                    item(key = "act_import_clap") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, top = 2.dp, bottom = 2.dp)
                                .height(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(p.bgSurface)
                                .clickable { onImportClapClick() }
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.Default.FileUpload, null, tint = Color(0xFF7FA8B4L), modifier = Modifier.size(13.dp))
                            Text(
                                text = if (isZhUi) "导入 ARM64 .clap 插件" else "Import ARM64 .clap Plugin",
                                color = p.textSecondary,
                                fontSize = 9.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // ===== LAYER GROUP 5: LAN / USB-C PC BRIDGE INSTRUMENTS =====
                val lanInstItems = discoveredLanPlugins.filter { it.isInstrument }.mapNotNull { itemById["lan_${it.pluginId}"] }
                item(key = "hdr_grp_lan_pc") {
                    InstrumentLayerGroupHeader(
                        title = if (isZhUi) "局域网电脑插件 (PC Bridge)" else "LAN PC Plugins (Bridge)",
                        badge = if (connectedLanServer != null) "${connectedLanServer.hostName.take(8)} · ${lanInstItems.size}" else if (isZhUi) "未连接" else "Offline",
                        accent = if (connectedLanServer != null) Color(0xFFD4A276L) else p.textMuted,
                        expanded = "grp_lan_pc" in expandedGroups,
                        indentLevel = 0,
                        isRootBank = true,
                        onToggle = { toggleGroupExpanded("grp_lan_pc") }
                    )
                }
                if ("grp_lan_pc" in expandedGroups) {
                    if (lanInstItems.isEmpty()) {
                        item(key = "act_connect_lan_pc") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, top = 2.dp, bottom = 2.dp)
                                    .height(28.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(p.bgSurface)
                                    .clickable { onOpenLanBridgeSettings() }
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(Icons.Default.Lan, null, tint = Color(0xFFD4A276L), modifier = Modifier.size(13.dp))
                                Text(
                                    text = if (isZhUi) "连接电脑 IridesBridgeServer…" else "Connect PC IridesBridgeServer…",
                                    color = p.textSecondary,
                                    fontSize = 9.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else {
                        items(lanInstItems, key = { it.id }) { item ->
                            val isChecked = item.id in activeCheckedIds
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(2.dp)
                                        .height(32.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFD4A276L).copy(alpha = 0.45f))
                                )
                                Spacer(Modifier.width(5.dp))
                                Box(modifier = Modifier.weight(1f)) {
                                    ResourceDraggableRow(
                                        item = item,
                                        assignedGroup = resourceGroupAssignments[item.id],
                                        userNote = item.resolveUserNote(pluginNotes),
                                        canEditNote = item.resolveNoteKey() != null,
                                        isAudioItem = false,
                                        canPreview = false,
                                        isChecked = isChecked,
                                        isPreviewPlaying = false,
                                        isPreviewLoading = false,
                                        doubleTapAction = doubleTapAction,
                                        onToggleChecked = {
                                            checkedItemIds = if (isChecked) checkedItemIds - item.id else checkedItemIds + item.id
                                        },
                                        onTogglePreview = {},
                                        onRenameAudio = {},
                                        onDeleteAudio = {},
                                        onEditNote = { item.resolveNoteKey()?.let { k -> editingNoteTarget = k to item.name } },
                                        onApplyToTrack = { onQuickApplyItem(item) },
                                        onCreateTrackWith = { onCreateTrackWithItem(item) },
                                        onAssignGroup = { assignGroupItem = item },
                                        onDragStart = { rootPos ->
                                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                            onDragStart(item, rootPos)
                                        },
                                        onDragMove = onDragMove,
                                        onDragEnd = onDragEnd,
                                        onDragCancel = onDragCancel
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                items(filtered, key = { it.id }) { item ->
                    val audioFile = item.audioFilePath?.let(audioFileByPath::get)
                    val isInstrumentPreviewable = item.category == ResourceCategory.INSTRUMENTS &&
                        (item.builtinInstrumentId != null || item.synthPresetIndex != null || item.synthPresetId != null || item.vocalVoicebank != null)
                    val isChecked = item.id in activeCheckedIds
                    val isPreviewPlaying = (audioFile != null && previewPlayingAudioPath == audioFile.absolutePath) ||
                        (isInstrumentPreviewable && previewPlayingInstrumentId == item.id)
                    val isPreviewLoading = isInstrumentPreviewable && previewLoadingInstrumentId == item.id
                    ResourceDraggableRow(
                        item = item,
                        assignedGroup = resourceGroupAssignments[item.id],
                        userNote = item.resolveUserNote(pluginNotes),
                        canEditNote = item.resolveNoteKey() != null,
                        isAudioItem = audioFile != null,
                        canPreview = audioFile != null || isInstrumentPreviewable,
                        isChecked = isChecked,
                        isPreviewPlaying = isPreviewPlaying,
                        isPreviewLoading = isPreviewLoading,
                        doubleTapAction = doubleTapAction,
                        onToggleChecked = {
                            checkedItemIds = if (isChecked) checkedItemIds - item.id else checkedItemIds + item.id
                        },
                        onTogglePreview = {
                            if (audioFile != null) {
                                onTogglePreviewAudio(audioFile)
                            } else if (isInstrumentPreviewable) {
                                onTogglePreviewInstrument(item)
                            }
                        },
                        onRenameAudio = { audioFile?.let { renamingAudioFile = it } },
                        onDeleteAudio = {
                            if (audioFile != null) {
                                val targets = if (isChecked && checkedAudioFiles.size > 1) checkedAudioFiles else listOf(audioFile)
                                onDeleteAudioFiles(targets)
                                checkedItemIds = checkedItemIds - item.id
                            }
                        },
                        onEditNote = { item.resolveNoteKey()?.let { k -> editingNoteTarget = k to item.name } },
                        onApplyToTrack = { onQuickApplyItem(item) },
                        onCreateTrackWith = { onCreateTrackWithItem(item) },
                        onAssignGroup = { assignGroupItem = item },
                        onDragStart = { rootPos ->
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            onDragStart(item, rootPos)
                        },
                        onDragMove = onDragMove,
                        onDragEnd = onDragEnd,
                        onDragCancel = onDragCancel
                    )
                }
            }
        }
    }

    // Rename Imported Audio Sample Dialog
    renamingAudioFile?.let { targetFile ->
        var name by remember(targetFile) { mutableStateOf(targetFile.nameWithoutExtension) }
        AlertDialog(
            onDismissRequest = { renamingAudioFile = null },
            containerColor = p.bgElevated,
            shape = RoundedCornerShape(20.dp),
            title = { Text(s.browserRenameAudio, color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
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
            dismissButton = { TextButton(onClick = { renamingAudioFile = null }) { Text(s.cancel, color = p.textSecondary) } },
            confirmButton = {
                TextButton(onClick = {
                    val clean = name.trim()
                    if (clean.isNotEmpty()) onRenameAudioFile(targetFile, clean)
                    renamingAudioFile = null
                }) { Text(s.confirm, color = p.accentPrimary, fontWeight = FontWeight.Bold) }
            }
        )
    }

    // Create New Resource Group Dialog
    if (showNewGroupDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewGroupDialog = false },
            containerColor = p.bgElevated,
            shape = RoundedCornerShape(20.dp),
            title = { Text(s.browserNewGroup, color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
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
            dismissButton = { TextButton(onClick = { showNewGroupDialog = false }) { Text(s.cancel, color = p.textSecondary) } },
            confirmButton = {
                TextButton(onClick = {
                    val clean = name.trim()
                    if (clean.isNotEmpty()) onCreateResourceGroup(clean)
                    showNewGroupDialog = false
                }) { Text(s.confirm, color = p.accentPrimary, fontWeight = FontWeight.Bold) }
            }
        )
    }

    // Assign Item to Resource Group Dialog
    assignGroupItem?.let { item ->
        AlertDialog(
            onDismissRequest = { assignGroupItem = null },
            containerColor = p.bgElevated,
            shape = RoundedCornerShape(20.dp),
            title = { Text(s.browserAssignGroup, color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.bgPanel)
                            .clickable { onAssignResourceToGroup(item.id, null); assignGroupItem = null }
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        Text(s.browserGroupAll, color = p.textSecondary, fontSize = 12.sp)
                    }
                    resourceGroups.forEach { grp ->
                        val active = resourceGroupAssignments[item.id] == grp
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) p.accentSecondary.copy(alpha = 0.2f) else p.bgPanel)
                                .clickable { onAssignResourceToGroup(item.id, grp); assignGroupItem = null }
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            Text(grp, color = if (active) p.accentSecondary else p.textPrimary, fontSize = 12.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { assignGroupItem = null }) { Text(s.close, color = p.textSecondary) } }
        )
    }

    // Instrument / FX / Plugin / Voicebank Custom Remark Dialog
    editingNoteTarget?.let { (noteKey, targetName) ->
        PluginNoteEditorDialog(
            targetName = targetName,
            initialNote = pluginNotes[noteKey].orEmpty(),
            onSave = { text ->
                onSavePluginNote(noteKey, text)
                editingNoteTarget = null
            },
            onClear = {
                onSavePluginNote(noteKey, "")
                editingNoteTarget = null
            },
            onDismiss = { editingNoteTarget = null }
        )
    }
}

private fun ResourceItem.resolveNoteKey(): String? {
    if (audioFilePath != null) return null
    val vb = vocalVoicebank
    if (vb != null) return PluginNoteKeys.forVoicebank(vb.id)
    val cp = clapPlugin
    if (cp != null) return PluginNoteKeys.forClap(cp.pluginId)
    val ap = aapPlugin
    if (ap != null) return PluginNoteKeys.forAap(ap.pluginId)
    val lp = lanPlugin
    if (lp != null) return PluginNoteKeys.forLan(lp.pluginId)
    val fxId = fxPluginId
    if (fxId != null) return PluginNoteKeys.forBuiltin(fxId)
    val sfBank = soundFontBank
    val sfProg = soundFontProgram
    if (sfBank != null && sfProg != null) return PluginNoteKeys.forSf2(sfBank, sfProg)
    val presetId = synthPresetId
    if (presetId != null) return PluginNoteKeys.forSynthPreset(presetId)
    val biId = builtinInstrumentId
    if (biId != null) return PluginNoteKeys.forBuiltin(biId)
    return null
}

private fun ResourceItem.resolveUserNote(pluginNotes: Map<String, String>): String? {
    if (pluginNotes.isEmpty() || audioFilePath != null) return null
    val primary = resolveNoteKey()
    if (primary != null) {
        pluginNotes[primary]?.takeIf { it.isNotBlank() }?.let { return it }
    }
    val biId = builtinInstrumentId
    if (synthPresetId != null && biId != null) {
        pluginNotes[PluginNoteKeys.forBuiltin(biId)]?.takeIf { it.isNotBlank() }?.let { return it }
    }
    return null
}

@Composable
internal fun PluginNoteEditorDialog(
    targetName: String,
    initialNote: String,
    onSave: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    var draft by remember(targetName, initialNote) { mutableStateOf(initialNote) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.bgElevated,
        shape = RoundedCornerShape(20.dp),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.EditNote,
                        contentDescription = null,
                        tint = p.accentPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = s.pluginNoteTitle,
                        color = p.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = targetName,
                    color = p.textMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(240) },
                placeholder = {
                    Text(
                        text = s.pluginNotePlaceholder,
                        color = p.textMuted,
                        fontSize = 12.sp
                    )
                },
                minLines = 3,
                maxLines = 5,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = p.textPrimary,
                    unfocusedTextColor = p.textPrimary,
                    focusedBorderColor = p.accentPrimary,
                    unfocusedBorderColor = p.borderSubtle,
                    focusedContainerColor = p.bgPanel,
                    unfocusedContainerColor = p.bgPanel
                ),
                modifier = Modifier.fillMaxWidth()
            )
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (initialNote.isNotBlank() || draft.isNotBlank()) {
                    TextButton(onClick = onClear) {
                        Text(s.pluginNoteClear, color = p.accentArm, fontSize = 12.sp)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(s.cancel, color = p.textSecondary, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draft.trim()) }) {
                Text(s.pluginNoteSave, color = p.accentPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun ResourceDraggableRow(
    item: ResourceItem,
    assignedGroup: String?,
    userNote: String? = null,
    canEditNote: Boolean = false,
    isAudioItem: Boolean,
    canPreview: Boolean,
    isChecked: Boolean,
    isPreviewPlaying: Boolean,
    isPreviewLoading: Boolean,
    doubleTapAction: ClipDoubleTapAction,
    onToggleChecked: () -> Unit,
    onTogglePreview: () -> Unit,
    onRenameAudio: () -> Unit,
    onDeleteAudio: () -> Unit,
    onEditNote: () -> Unit = {},
    onApplyToTrack: () -> Unit,
    onCreateTrackWith: () -> Unit,
    onAssignGroup: () -> Unit,
    onDragStart: (Offset) -> Unit,
    onDragMove: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val accent = Color(item.accentHex)
    var itemRootPos by remember { mutableStateOf(Offset.Zero) }
    var menuExpanded by remember { mutableStateOf(false) }

    val dragStartCb by rememberUpdatedState(onDragStart)
    val dragMoveCb by rememberUpdatedState(onDragMove)
    val dragEndCb by rememberUpdatedState(onDragEnd)
    val dragCancelCb by rememberUpdatedState(onDragCancel)
    val applyToTrackCb by rememberUpdatedState(onApplyToTrack)

    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coords -> itemRootPos = coords.positionInRoot() }
                .clip(RoundedCornerShape(11.dp))
                .background(
                    when {
                        isPreviewPlaying -> accent.copy(alpha = 0.20f)
                        isChecked -> p.accentPrimary.copy(alpha = 0.16f)
                        else -> p.bgCanvas
                    }
                )
                // Mouse right-click opens context menu immediately
                .pointerInput(item.id) {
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
                // Double-tap immediately applies resource item directly to the currently selected track
                .pointerInput(item.id) {
                    detectTapGestures(onDoubleTap = {
                        applyToTrackCb()
                    })
                }
                // Long-press drag (consistent with Tracks & Clips — leaves 1-finger scroll silky smooth!)
                // If released without dragging (< 18px), opens secondary context menu!
                .pointerInput(item.id) {
                    var totalDist = 0f
                    detectDragGesturesAfterLongPress(
                        onDragStart = { localOffset ->
                            totalDist = 0f
                            dragStartCb(itemRootPos + localOffset)
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            totalDist += abs(dragAmount.x) + abs(dragAmount.y)
                            dragMoveCb(dragAmount)
                        },
                        onDragEnd = {
                            if (totalDist < 18f) {
                                dragCancelCb()
                                menuExpanded = true
                            } else {
                                dragEndCb()
                            }
                        },
                        onDragCancel = { dragCancelCb() }
                    )
                }
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            if (isAudioItem || isChecked) {
                StudioCheckBadge(
                    checked = isChecked,
                    onToggle = onToggleChecked,
                    size = 16.dp
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when (item.category) {
                            ResourceCategory.INSTRUMENTS -> Icons.Default.Piano
                            ResourceCategory.EFFECTS -> Icons.Default.AutoFixHigh
                            ResourceCategory.AAP_PLUGINS -> Icons.Default.Extension
                            ResourceCategory.AUDIO_SAMPLES -> Icons.Default.GraphicEq
                        },
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }

            if (canPreview) {
                // Instant Audio Sample & Instrument Audition Play/Stop Button!
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (isPreviewPlaying) p.accentPlay else accent.copy(alpha = 0.18f))
                        .clickable { onTogglePreview() },
                    contentAlignment = Alignment.Center
                ) {
                    if (isPreviewLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 1.6.dp,
                            color = accent
                        )
                    } else {
                        Icon(
                            imageVector = if (isPreviewPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                            contentDescription = if (isPreviewPlaying) s.browserPreviewStop else s.browserPreviewPlay,
                            tint = if (isPreviewPlaying) p.onAccent else accent,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    color = if (isPreviewPlaying) p.accentPlay else p.textPrimary,
                    fontSize = 11.sp,
                    fontWeight = if (isPreviewPlaying) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (assignedGroup != null) "${item.subtitle} · $assignedGroup" else item.subtitle,
                    color = p.textMuted,
                    fontSize = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!userNote.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(p.accentPrimary.copy(alpha = 0.12f))
                            .clickable(enabled = canEditNote) { onEditNote() }
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.StickyNote2,
                            contentDescription = null,
                            tint = p.accentPrimary,
                            modifier = Modifier.size(10.dp)
                        )
                        Text(
                            text = userNote,
                            color = p.accentPrimary,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (canEditNote) {
                val hasNote = !userNote.isNullOrBlank()
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(if (hasNote) p.accentPrimary.copy(alpha = 0.16f) else Color.Transparent)
                        .clickable { onEditNote() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.EditNote,
                        contentDescription = s.pluginNoteEdit,
                        tint = if (hasNote) p.accentPrimary else p.textMuted.copy(alpha = 0.50f),
                        modifier = Modifier.size(13.dp)
                    )
                }
            }

            Icon(
                Icons.Default.DragIndicator,
                contentDescription = null,
                tint = p.textMuted.copy(alpha = 0.45f),
                modifier = Modifier.size(13.dp)
            )
        }

        StudioDropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
            if (canPreview) {
                DropdownMenuItem(
                    text = {
                        Text(
                            if (isPreviewPlaying) s.browserPreviewStop else s.browserPreviewPlay,
                            color = p.accentPlay,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    leadingIcon = {
                        Icon(
                            if (isPreviewPlaying) Icons.Default.Stop else Icons.Default.VolumeUp,
                            null,
                            tint = p.accentPlay,
                            modifier = Modifier.size(15.dp)
                        )
                    },
                    onClick = { menuExpanded = false; onTogglePreview() }
                )
            }
            DropdownMenuItem(
                text = { Text(s.browserApplyToTrack, color = p.accentPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                leadingIcon = { Icon(Icons.Default.PlayArrow, null, tint = p.accentPrimary, modifier = Modifier.size(15.dp)) },
                onClick = { menuExpanded = false; onApplyToTrack() }
            )
            DropdownMenuItem(
                text = { Text(s.browserCreateTrackWith, color = p.textPrimary, fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Default.AddCircleOutline, null, tint = p.accentSecondary, modifier = Modifier.size(15.dp)) },
                onClick = { menuExpanded = false; onCreateTrackWith() }
            )
            if (canEditNote) {
                DropdownMenuItem(
                    text = {
                        Text(
                            s.pluginNoteEdit,
                            color = if (!userNote.isNullOrBlank()) p.accentPrimary else p.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = if (!userNote.isNullOrBlank()) FontWeight.SemiBold else FontWeight.Normal
                        )
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Default.EditNote,
                            null,
                            tint = if (!userNote.isNullOrBlank()) p.accentPrimary else p.textSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                    },
                    onClick = { menuExpanded = false; onEditNote() }
                )
            }
            DropdownMenuItem(
                text = { Text(s.browserAssignGroup, color = p.textPrimary, fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Default.Folder, null, tint = p.textSecondary, modifier = Modifier.size(15.dp)) },
                onClick = { menuExpanded = false; onAssignGroup() }
            )
            if (isAudioItem) {
                DropdownMenuItem(
                    text = { Text(s.menuRename, color = p.textPrimary, fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, null, tint = p.textSecondary, modifier = Modifier.size(15.dp)) },
                    onClick = { menuExpanded = false; onRenameAudio() }
                )
                HorizontalDivider(color = p.borderHairline)
                DropdownMenuItem(
                    text = { Text(s.menuDelete, color = p.accentArm, fontSize = 12.sp, fontWeight = FontWeight.Medium) },
                    leadingIcon = { Icon(Icons.Default.DeleteOutline, null, tint = p.accentArm, modifier = Modifier.size(15.dp)) },
                    onClick = { menuExpanded = false; onDeleteAudio() }
                )
            }
        }
    }
}

@Composable
private fun InstrumentLayerGroupHeader(
    title: String,
    badge: String,
    accent: Color,
    expanded: Boolean,
    indentLevel: Int,
    isRootBank: Boolean,
    onToggle: () -> Unit
) {
    val p = LocalStudioPalette.current
    val startPad = if (indentLevel == 0) 0.dp else 10.dp
    val shape = RoundedCornerShape(if (isRootBank) 11.dp else 9.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = startPad)
            .clip(shape)
            .background(
                if (isRootBank) accent.copy(alpha = 0.16f)
                else p.bgSurface.copy(alpha = 0.72f)
            )
            .clickable { onToggle() }
            .padding(horizontal = 8.dp, vertical = if (isRootBank) 7.dp else 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = if (expanded) Icons.Default.ExpandMore else Icons.Default.ChevronRight,
            contentDescription = null,
            tint = if (isRootBank) accent else p.textMuted,
            modifier = Modifier.size(14.dp)
        )
        Icon(
            imageVector = when {
                isRootBank && expanded -> Icons.Default.FolderOpen
                isRootBank -> Icons.Default.Folder
                expanded -> Icons.Default.FolderCopy
                else -> Icons.Default.Folder
            },
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(if (isRootBank) 14.dp else 12.dp)
        )
        Text(
            text = title,
            color = if (isRootBank) p.textPrimary else p.textSecondary,
            fontSize = if (isRootBank) 10.5.sp else 10.sp,
            fontWeight = if (isRootBank) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(accent.copy(alpha = 0.18f))
                .padding(horizontal = 5.dp, vertical = 1.dp)
        ) {
            Text(
                text = badge,
                color = accent,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
