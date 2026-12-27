package com.irideswave.app.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.StudioTokens
import com.irideswave.model.AppLanguage
import com.irideswave.model.ClipDoubleTapAction
import com.irideswave.model.DemoProjectFactory
import com.irideswave.model.DiscoveredAapPlugin
import com.irideswave.model.DiscoveredClapPlugin
import com.irideswave.model.DiscoveredLanPlugin
import com.irideswave.model.LanBridgeServerInfo
import com.irideswave.model.OpenUtauVoicebank
import com.irideswave.model.PluginNoteKeys
import com.irideswave.model.ProjectFolder
import com.irideswave.model.ResourceCategory
import com.irideswave.model.ResourceItem
import com.irideswave.model.ReverbPresetCatalog
import com.irideswave.model.SavedProjectMeta
import com.irideswave.model.SoundFontCatalog
import com.irideswave.model.SoundFontCategory
import com.irideswave.model.SynthPresetCatalog
import com.irideswave.model.SynthPresetCategory
import com.irideswave.model.VocalBackendKind
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

private fun formatPreviewMs(ms: Int): String {
    val totalSec = ms.coerceAtLeast(0) / 1000
    val m = totalSec / 60
    val sec = totalSec % 60
    return "%d:%02d".format(m, sec)
}

private fun Color.toHexLong(): Long = toArgb().toLong() and 0xFFFFFFFFL

private val LIBRARY_COLOR_SWATCHES = listOf(
    0xFF879ED1L, // Morandi Blue
    0xFF7FA8B4L, // Mist Teal
    0xFF88A89BL, // Sage Green
    0xFFCBB590L, // Warm Sand
    0xFFD4A276L, // Apricot Gold
    0xFFC8929AL, // Rose Clay
    0xFFD492B4L, // Vocal Blossom
    0xFFA596C4L, // Lavender Slate
    0xFF38BDF8L, // Sky Cyan
    0xFF10B981L, // Emerald
    0xFFF59E0BL, // Amber
    0xFFF43F5EL  // Coral Red
)

/**
 * Upgraded 5-Tab Horizontal Library Panel (Projects / Instruments / Effects / Plugins / Audio):
 *  - Equal-width horizontal 5-tab bar with tab-scoped search & right-side Favorites (`★`) filter.
 *  - Hierarchical folders across all tabs (bidirectionally synced with HomeScreen for Projects;
 *    user-defined nested folders for Audio; structured category trees for Instruments / Effects / Plugins).
 *  - Per-resource Favorites (`★`), per-resource custom accent colors, selection & multi-select batch bar.
 *  - Projects tab supports inline audio preview, double-tap open, New Project, Import (.irides / .irsp),
 *    Rename, Duplicate, Export, Move to Folder, and Delete.
 */
@Composable
fun ResourceBrowserPanel(
    currentProjectName: String = "",
    savedProjects: List<SavedProjectMeta> = emptyList(),
    projectFolders: List<ProjectFolder> = emptyList(),
    audioFolders: List<ProjectFolder> = emptyList(),
    audioFolderAssignments: Map<String, String> = emptyMap(),
    resourceFavorites: Set<String> = emptySet(),
    resourceCustomColors: Map<String, Long> = emptyMap(),
    discoveredAapPlugins: List<DiscoveredAapPlugin>,
    discoveredClapPlugins: List<DiscoveredClapPlugin> = emptyList(),
    discoveredLanPlugins: List<DiscoveredLanPlugin> = emptyList(),
    connectedLanServer: LanBridgeServerInfo? = null,
    vocalVoicebanks: List<OpenUtauVoicebank> = emptyList(),
    importedAudioFiles: List<File>,
    importedSoundFonts: List<ImportedSoundFont> = emptyList(),
    pluginNotes: Map<String, String> = emptyMap(),
    onSavePluginNote: (noteKey: String, note: String) -> Unit = { _, _ -> },
    onImportSoundFont: () -> Unit = {},
    onDeleteSoundFont: (ImportedSoundFont) -> Unit = {},
    soundFontPool: SoundFontPoolInfo? = null,
    onApplyImportedSoundFont: (ImportedSoundFont, Int, Int) -> Unit = { _, _, _ -> },
    doubleTapAction: ClipDoubleTapAction = ClipDoubleTapAction.TOGGLE_SELECT,
    previewPlayingProjectFileName: String? = null,
    previewLoadingProjectFileName: String? = null,
    previewProjectProgress: Float = 0f,
    previewProjectPositionMs: Int = 0,
    previewProjectDurationMs: Int = 0,
    onSeekProjectPreview: (Float) -> Unit = {},
    previewPlayingAudioPath: String? = null,
    previewPlayingInstrumentId: String? = null,
    previewLoadingInstrumentId: String? = null,
    previewSampleProgress: Float = 0f,
    previewSamplePositionMs: Int = 0,
    previewSampleDurationMs: Int = 0,
    onSeekSamplePreview: (Float) -> Unit = {},
    onTogglePreviewProject: (SavedProjectMeta) -> Unit = {},
    onOpenProject: (SavedProjectMeta) -> Unit = {},
    onNewProject: () -> Unit = {},
    onImportProjectFile: () -> Unit = {},
    onRenameProject: (SavedProjectMeta, String) -> Unit = { _, _ -> },
    onDuplicateProject: (SavedProjectMeta) -> Unit = {},
    onExportProject: (SavedProjectMeta) -> Unit = {},
    onDeleteProjects: (Collection<String>) -> Unit = {},
    onCreateProjectFolder: (name: String, parentId: String?) -> Unit = { _, _ -> },
    onRenameProjectFolder: (folderId: String, newName: String) -> Unit = { _, _ -> },
    onUpdateProjectFolderColor: (folderId: String, colorHex: Long) -> Unit = { _, _ -> },
    onDeleteProjectFolder: (folderId: String) -> Unit = {},
    onMoveProjectsToFolder: (fileNames: Collection<String>, folderId: String?) -> Unit = { _, _ -> },
    onCreateAudioFolder: (name: String, parentId: String?) -> Unit = { _, _ -> },
    onRenameAudioFolder: (folderId: String, newName: String) -> Unit = { _, _ -> },
    onUpdateAudioFolderColor: (folderId: String, colorHex: Long) -> Unit = { _, _ -> },
    onDeleteAudioFolder: (folderId: String) -> Unit = {},
    onMoveAudioToFolder: (audioFileNames: Collection<String>, folderId: String?) -> Unit = { _, _ -> },
    onToggleFavorite: (resourceId: String) -> Unit = {},
    onSetFavoritesBatch: (resourceIds: Collection<String>, favorite: Boolean) -> Unit = { _, _ -> },
    onSetResourceColor: (resourceId: String, colorHex: Long?) -> Unit = { _, _ -> },
    onTogglePreviewAudio: (File) -> Unit = {},
    onTogglePreviewInstrument: (ResourceItem) -> Unit = {},
    onRenameAudioFile: (File, String) -> Unit = { _, _ -> },
    onDeleteAudioFiles: (List<File>) -> Unit = {},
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
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val isZhUi = s.cancel == "取消"

    var activeCategory by remember { mutableStateOf(ResourceCategory.INSTRUMENTS) }
    var activePluginSubFilter by remember { mutableIntStateOf(0) } // 0=All, 1=Instruments, 2=Effects
    val context = LocalContext.current
    val aapAppLabelByPackage = remember(discoveredAapPlugins) {
        val pm = context.packageManager
        discoveredAapPlugins.map { it.packageName.trim() }.distinct().associateWith { pkg ->
            if (pkg.isBlank()) {
                "AAP"
            } else {
                runCatching {
                    val ai = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(ai)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                }.getOrNull() ?: pkg
            }
        }
    }
    var favoritesOnly by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchFieldFocused by remember { mutableStateOf(false) }
    var searchBoxBounds by remember { mutableStateOf(Rect.Zero) }
    var showAddMenu by remember { mutableStateOf(false) }

    // Dialog states
    var createFolderDialogTarget by remember { mutableStateOf<Pair<Boolean, String?>?>(null) } // (isProjectFolder, parentId)
    var renameFolderTarget by remember { mutableStateOf<Pair<Boolean, ProjectFolder>?>(null) } // (isProjectFolder, folder)
    var colorPickerTarget by remember { mutableStateOf<Triple<String, String, Long?>?>(null) } // (key, title, currentColor; key starts with "pfld:" or "afld:" for folders)
    var moveProjectTargets by remember { mutableStateOf<Set<String>>(emptySet()) }
    var moveAudioTargets by remember { mutableStateOf<Set<String>>(emptySet()) }
    var renamingProject by remember { mutableStateOf<SavedProjectMeta?>(null) }
    var renamingAudioFile by remember { mutableStateOf<File?>(null) }
    var editingNoteTarget by remember { mutableStateOf<Pair<String, String>?>(null) }

    // Multi-selection states (cleared cleanly on tab switch)
    var checkedItemIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var checkedProjectFiles by remember { mutableStateOf<Set<String>>(emptySet()) }

    val audioFileByPath = remember(importedAudioFiles) { importedAudioFiles.associateBy { it.absolutePath } }
    val audioFileByName = remember(importedAudioFiles) { importedAudioFiles.associateBy { it.name } }

    // Build all non-project resource items with per-item custom colors applied
    val allItems = remember(
        s, p, isZhUi, discoveredAapPlugins, discoveredClapPlugins, discoveredLanPlugins,
        vocalVoicebanks, importedAudioFiles, resourceCustomColors, importedSoundFonts
    ) {
        val list = mutableListOf<ResourceItem>()
        val lang = if (isZhUi) AppLanguage.ZH_CN else AppLanguage.EN
        fun col(id: String, def: Long): Long = resourceCustomColors[id] ?: def

        // 1. Unified IridesWave Synthesizer Group (49 presets)
        SynthPresetCatalog.allPresets.forEach { sp ->
            val subCat = when (sp.category) {
                SynthPresetCategory.WAVETABLE -> if (isZhUi) "波表合成" else "Wavetable"
                SynthPresetCategory.KEYS -> if (isZhUi) "合成键盘" else "Synth Keys"
                SynthPresetCategory.GUITAR_PLUCK -> if (isZhUi) "拨弦合成" else "Plucked"
                SynthPresetCategory.ORCHESTRA -> if (isZhUi) "合成管弦" else "Synth Orch"
                SynthPresetCategory.WORLD -> if (isZhUi) "民族建模" else "Folk Model"
                SynthPresetCategory.BASS_808 -> if (isZhUi) "808/低音" else "808 & Bass"
                SynthPresetCategory.FM_PAD -> if (isZhUi) "FM与氛围" else "FM & Pad"
                SynthPresetCategory.DRUMS -> if (isZhUi) "合成鼓组" else "Synth Drums"
            }
            val id = "synth_${sp.id}"
            list.add(
                ResourceItem(
                    id = id,
                    name = sp.displayName(lang),
                    subtitle = "$subCat · ${sp.enName}",
                    category = ResourceCategory.INSTRUMENTS,
                    accentHex = col(id, sp.accentHex),
                    synthPresetIndex = sp.enginePresetIndex,
                    synthPresetId = sp.id,
                    builtinInstrumentId = if (sp.enginePluginId == DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID) null else sp.enginePluginId
                )
            )
        }

        // 1b. User-imported SoundFont2 banks: one folder per file, listing THAT file's own presets.
        importedSoundFonts.forEach { font ->
            font.presets.forEachIndexed { index, preset ->
                val id = "sf2imp_${font.path.hashCode()}_${preset.bank}_${preset.program}_$index"
                list.add(
                    ResourceItem(
                        id = id,
                        name = preset.name,
                        subtitle = "${font.displayName} · ${if (preset.bank >= 128) "鼓组" else "音色"} ${preset.program}",
                        category = ResourceCategory.INSTRUMENTS,
                        accentHex = col(id, if (preset.bank >= 128) p.accentVocal.toHexLong() else p.accentAmber.toHexLong()),
                        builtinInstrumentId = DemoProjectFactory.BUILTIN_SOUNDFONT_PLUGIN_ID,
                        soundFontBank = preset.bank,
                        soundFontProgram = preset.program,
                        soundFontPath = font.path
                    )
                )
            }
        }

        // 2. Real Multi-Sampled SoundFont2 Bank Group (78 acoustic instruments)
        SoundFontCatalog.allPresets.forEach { sf ->
            val subCat = when (sf.category) {
                SoundFontCategory.PIANO_KEYS -> if (isZhUi) "钢琴与键盘" else "Piano & Keys"
                SoundFontCategory.GUITAR_BASS -> if (isZhUi) "吉他与贝斯" else "Guitar & Bass"
                SoundFontCategory.STRINGS -> if (isZhUi) "弦乐与竖琴" else "Strings & Harp"
                SoundFontCategory.BRASS -> if (isZhUi) "铜管乐器" else "Brass"
                SoundFontCategory.WOODWINDS -> if (isZhUi) "木管与萨克斯" else "Winds & Sax"
                SoundFontCategory.CHOIR_VOX -> if (isZhUi) "人声合唱" else "Choir & Voice"
                SoundFontCategory.WORLD_MALLET -> if (isZhUi) "民族与打击" else "World & Mallet"
                SoundFontCategory.DRUMS -> if (isZhUi) "真实架子鼓" else "Real Drum Kits"
            }
            val id = "sf2_${sf.id}"
            list.add(
                ResourceItem(
                    id = id,
                    name = sf.displayName(lang),
                    subtitle = "$subCat · SF2",
                    category = ResourceCategory.INSTRUMENTS,
                    accentHex = col(id, sf.accentHex),
                    builtinInstrumentId = DemoProjectFactory.BUILTIN_SOUNDFONT_PLUGIN_ID,
                    soundFontBank = sf.bank,
                    soundFontProgram = sf.program
                )
            )
        }

        // 3. Built-in Insert Audio Effects (21 real C++ DSP FX)
        list.add(ResourceItem("fx_builtin_filter", s.fxFilterTitle, "LP / HP / BP · SVF", ResourceCategory.EFFECTS, col("fx_builtin_filter", p.accentFx.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_FILTER_PLUGIN_ID))
        list.add(ResourceItem("fx_builtin_eq3", s.fxEq3Title, "Low / Mid / High · EQ", ResourceCategory.EFFECTS, col("fx_builtin_eq3", p.accentFx.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_EQ3_PLUGIN_ID))
        list.add(ResourceItem("fx_builtin_eq8", if (isZhUi) "专业均衡 Pro EQ 8" else "Pro EQ 8", if (isZhUi) "6段参量均衡 · 高低切" else "6-Band Parametric · HP/LP Cut", ResourceCategory.EFFECTS, col("fx_builtin_eq8", p.accentFx.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_EQ8_PLUGIN_ID))
        list.add(ResourceItem("fx_builtin_autofilter", if (isZhUi) "自动滤波 Auto Filter" else "Auto Filter", if (isZhUi) "LFO+包络多模滤波" else "LFO + Env Multi-Mode Filter", ResourceCategory.EFFECTS, col("fx_builtin_autofilter", p.accentSynth.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_AUTOFILTER_PLUGIN_ID))
        list.add(ResourceItem("fx_builtin_comp", s.fxCompTitle, "Stereo VCA Dynamics", ResourceCategory.EFFECTS, col("fx_builtin_comp", p.accentAmber.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_COMP_PLUGIN_ID))
        list.add(ResourceItem("fx_builtin_gate", if (isZhUi) "噪声门 Noise Gate" else "Noise Gate", if (isZhUi) "迟滞噪声门/扩展器" else "Hysteresis Gate / Expander", ResourceCategory.EFFECTS, col("fx_builtin_gate", p.accentPluginClap.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_GATE_PLUGIN_ID))
        list.add(ResourceItem("fx_builtin_limiter", if (isZhUi) "母带限幅 Limiter" else "Mastering Limiter", if (isZhUi) "前瞻母带硬限+软削波" else "Lookahead Brickwall + Soft Clip", ResourceCategory.EFFECTS, col("fx_builtin_limiter", p.accentArm.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_LIMITER_PLUGIN_ID))
        list.add(ResourceItem("fx_builtin_ott", if (isZhUi) "三段压缩 OTT" else "OTT Multiband", if (isZhUi) "三段双向动态压缩" else "3-Band Up/Down Dynamics", ResourceCategory.EFFECTS, col("fx_builtin_ott", p.accentNeural.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_OTT_PLUGIN_ID))
        list.add(ResourceItem("fx_builtin_drive", s.fxDriveTitle, "Tube Sat & Lo-Fi Crush", ResourceCategory.EFFECTS, col("fx_builtin_drive", p.accentArm.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_DRIVE_PLUGIN_ID))
        list.add(ResourceItem("fx_builtin_vinyl", if (isZhUi) "黑胶磁带 Tape & Vinyl" else "Tape & Vinyl Lo-Fi", if (isZhUi) "磁带饱和+抖颤+黑胶爆豆" else "Tape Sat · Wow/Flut · Crackle", ResourceCategory.EFFECTS, col("fx_builtin_vinyl", p.accentLanBridge.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_VINYL_PLUGIN_ID))
        list.add(ResourceItem("fx_builtin_chorus", s.fxChorusTitle, "Stereo BBD Modulator", ResourceCategory.EFFECTS, col("fx_builtin_chorus", p.accentPlay.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_CHORUS_PLUGIN_ID))
        list.add(ResourceItem("fx_builtin_phaser", if (isZhUi) "喷射移相" else "Jet Phaser", "All-Pass Sweep · Phaser", ResourceCategory.EFFECTS, col("fx_builtin_phaser", p.accentNeural.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_PHASER_PLUGIN_ID))
        list.add(ResourceItem("fx_builtin_flanger", if (isZhUi) "磁带镶边" else "Tape Flanger", "Metallic Comb · Flanger", ResourceCategory.EFFECTS, col("fx_builtin_flanger", p.accentPluginClap.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_FLANGER_PLUGIN_ID))
        list.add(ResourceItem("fx_builtin_tremolo", if (isZhUi) "自动声像颤音" else "Auto-Pan & Tremolo", "Stereo LFO · Tremolo", ResourceCategory.EFFECTS, col("fx_builtin_tremolo", p.accentLanBridge.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_TREMOLO_PLUGIN_ID))
        list.add(ResourceItem("fx_builtin_reverb", s.fxReverbTitle, "Stereo Reverb · Insert", ResourceCategory.EFFECTS, col("fx_builtin_reverb", p.accentSecondary.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_REVERB_PLUGIN_ID))
        list.add(ResourceItem("fx_builtin_plate", if (isZhUi) "金属板混响" else "Studio Plate", if (isZhUi) "EMT 密度金属板 · 空间" else "EMT Dense Plate · Space", ResourceCategory.EFFECTS, col("fx_builtin_plate", p.accentAmber.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_PLATE_REVERB_PLUGIN_ID))
        list.add(ResourceItem("fx_builtin_spring", if (isZhUi) "复古弹簧" else "Vintage Spring", if (isZhUi) "色散螺旋弹簧槽 · 复古" else "Dispersive Coil Tank · Space", ResourceCategory.EFFECTS, col("fx_builtin_spring", p.accentLanBridge.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_SPRING_REVERB_PLUGIN_ID))
        list.add(ResourceItem("fx_builtin_fdn", if (isZhUi) "云雾混响" else "Cloud FDN Reverb", if (isZhUi) "8路星云穹顶扩散 · 空间" else "8-Ch Diffusion Cloud · Space", ResourceCategory.EFFECTS, col("fx_builtin_fdn", p.accentSynth.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_FDN_REVERB_PLUGIN_ID))
        list.add(ResourceItem("fx_builtin_shimmer", if (isZhUi) "辉光混响" else "Shimmer Reverb", "Octave Pitch Halo · Space", ResourceCategory.EFFECTS, col("fx_builtin_shimmer", p.accentPluginAap.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_SHIMMER_PLUGIN_ID))
        list.add(ResourceItem("fx_builtin_delay", s.fxDelayTitle, "Ping-Pong · Insert", ResourceCategory.EFFECTS, col("fx_builtin_delay", p.accentPluginClap.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_DELAY_PLUGIN_ID))
        list.add(ResourceItem("fx_builtin_widener", if (isZhUi) "立体声扩宽" else "Stereo Imager", "M/S Width · Bass Mono", ResourceCategory.EFFECTS, col("fx_builtin_widener", p.accentFx.toHexLong()), fxPluginId = DemoProjectFactory.BUILTIN_WIDENER_PLUGIN_ID))

        // 3b. Curated Reverb Presets (21 one-click / drag-to-track presets across all 5 reverbs)
        ReverbPresetCatalog.allPresets.forEach { spec ->
            val itemId = "fx_preset_${spec.id}"
            val displayName = if (isZhUi) spec.nameZh else spec.nameEn
            val accentLong = when (spec.pluginId) {
                DemoProjectFactory.BUILTIN_PLATE_REVERB_PLUGIN_ID -> p.accentAmber.toHexLong()
                DemoProjectFactory.BUILTIN_SPRING_REVERB_PLUGIN_ID -> p.accentLanBridge.toHexLong()
                DemoProjectFactory.BUILTIN_FDN_REVERB_PLUGIN_ID -> p.accentSynth.toHexLong()
                DemoProjectFactory.BUILTIN_SHIMMER_PLUGIN_ID -> p.accentPluginAap.toHexLong()
                else -> p.accentSecondary.toHexLong()
            }
            list.add(
                ResourceItem(
                    id = itemId,
                    name = displayName,
                    subtitle = if (isZhUi) spec.subtitleZh else spec.subtitleEn,
                    category = ResourceCategory.EFFECTS,
                    accentHex = col(itemId, accentLong),
                    fxPluginId = spec.pluginId,
                    fxPresetParams = spec.paramValues,
                    fxPresetName = displayName
                )
            )
        }

        // 4. OpenUtau Vocal Voicebanks
        vocalVoicebanks.forEach { vb ->
            val kindTag = when (vb.backend) {
                VocalBackendKind.OPENUTAU_DIFFSINGER -> "DiffSinger · ONNX"
                VocalBackendKind.OPENUTAU_UTAU -> "OpenUtau · UTAU"
                VocalBackendKind.BUILTIN_FORMANT -> "OpenUtau · Vocal"
            }
            val id = "vocal_${vb.id}"
            list.add(
                ResourceItem(
                    id = id,
                    name = vb.name,
                    subtitle = "$kindTag · ${vb.language}",
                    category = ResourceCategory.INSTRUMENTS,
                    accentHex = col(id, vb.accentHex),
                    vocalVoicebank = vb
                )
            )
        }

        // 5. External Plugins (CLAP / AAP / PC LAN Bridge)
        discoveredClapPlugins.forEach { clap ->
            val id = "plug_clap_${clap.pluginId}"
            list.add(
                ResourceItem(
                    id = id,
                    name = clap.displayName,
                    subtitle = "CLAP 1.2 · ${if (clap.isInstrument) s.aapInstrument else s.aapEffect} · ${clap.vendor}",
                    category = ResourceCategory.AAP_PLUGINS,
                    accentHex = col(id, if (clap.isInstrument) p.accentPluginClap.toHexLong() else p.accentNeural.toHexLong()),
                    clapPlugin = clap
                )
            )
        }
        discoveredLanPlugins.forEach { lan ->
            val id = "plug_lan_${lan.pluginId}"
            list.add(
                ResourceItem(
                    id = id,
                    name = lan.displayName,
                    subtitle = "PC ${lan.formatLabel} · ${if (lan.isInstrument) s.aapInstrument else s.aapEffect} · ${lan.serverName.ifBlank { lan.serverHost }}",
                    category = ResourceCategory.AAP_PLUGINS,
                    accentHex = col(id, if (lan.isInstrument) p.accentLanBridge.toHexLong() else p.accentVocal.toHexLong()),
                    lanPlugin = lan
                )
            )
        }
        discoveredAapPlugins.forEach { plug ->
            val id = "aap_${plug.pluginId}"
            list.add(
                ResourceItem(
                    id = id,
                    name = plug.displayName,
                    subtitle = "AAP · ${if (plug.isInstrument) s.aapInstrument else s.aapEffect}",
                    category = ResourceCategory.AAP_PLUGINS,
                    accentHex = col(id, if (plug.isInstrument) p.accentPluginAap.toHexLong() else p.accentAmber.toHexLong()),
                    aapPlugin = plug
                )
            )
        }

        // 6. Imported Local Audio Samples
        importedAudioFiles.forEach { f ->
            val id = "audio_${f.name}"
            list.add(
                ResourceItem(
                    id = id,
                    name = f.nameWithoutExtension,
                    subtitle = f.extension.uppercase(),
                    category = ResourceCategory.AUDIO_SAMPLES,
                    accentHex = col(id, p.accentSynth.toHexLong()),
                    audioFilePath = f.absolutePath
                )
            )
        }
        list
    }

    // Tab-scoped filtering + Favorites filter
    val filteredItems = remember(
        allItems, activeCategory, activePluginSubFilter, favoritesOnly, resourceFavorites, searchQuery, pluginNotes, aapAppLabelByPackage
    ) {
        val q = searchQuery.trim().lowercase()
        allItems.filter { item ->
            if (item.category != activeCategory) return@filter false
            if (favoritesOnly && item.id !in resourceFavorites) return@filter false
            val matchPluginSub = if (activeCategory == ResourceCategory.AAP_PLUGINS) {
                val isInst = (item.clapPlugin?.isInstrument == true) ||
                    (item.aapPlugin?.isInstrument == true) ||
                    (item.lanPlugin?.isInstrument == true)
                when (activePluginSubFilter) {
                    1 -> isInst
                    2 -> !isInst
                    else -> true
                }
            } else true
            val aapPkg = item.aapPlugin?.packageName?.trim().orEmpty()
            val aapAppLabel = aapAppLabelByPackage[aapPkg].orEmpty()
            val matchQ = q.isEmpty() ||
                item.name.lowercase().contains(q) ||
                item.subtitle.lowercase().contains(q) ||
                (aapPkg.isNotEmpty() && aapPkg.lowercase().contains(q)) ||
                (aapAppLabel.isNotEmpty() && aapAppLabel.lowercase().contains(q)) ||
                (item.resolveUserNote(pluginNotes)?.lowercase()?.contains(q) == true)
            matchPluginSub && matchQ
        }
    }

    val filteredProjects = remember(savedProjects, favoritesOnly, resourceFavorites, searchQuery) {
        val q = searchQuery.trim().lowercase()
        savedProjects.filter { meta ->
            val favKey = "prj_${meta.fileName}"
            if (favoritesOnly && favKey !in resourceFavorites) return@filter false
            q.isEmpty() || meta.projectName.lowercase().contains(q)
        }
    }

    val validItemIds = remember(filteredItems) { filteredItems.map { it.id }.toSet() }
    val activeCheckedIds = remember(checkedItemIds, validItemIds) { checkedItemIds.intersect(validItemIds) }
    val checkedItems = remember(filteredItems, activeCheckedIds) { filteredItems.filter { it.id in activeCheckedIds } }
    val checkedAudioFiles = remember(checkedItems, audioFileByPath) {
        checkedItems.mapNotNull { it.audioFilePath?.let(audioFileByPath::get) }
    }
    val validProjectFileNames = remember(filteredProjects) { filteredProjects.map { it.fileName }.toSet() }
    val activeCheckedProjectFiles = remember(checkedProjectFiles, validProjectFileNames) {
        checkedProjectFiles.intersect(validProjectFileNames)
    }

    var expandedGroups by remember {
        mutableStateOf(
            setOf(
                "grp_sf2_bank",
                "grp_irides_synth",
                "grp_openutau_vocal",
                "fx_tone",
                "fx_dyn",
                "fx_mod",
                "fx_space",
                "plug_clap",
                "plug_aap",
                "plug_lan",
                "sub_sf2_${SoundFontCategory.PIANO_KEYS.name}",
                "sub_synth_${SynthPresetCategory.WAVETABLE.name}"
            )
        )
    }
    fun toggleGroupExpanded(key: String) {
        expandedGroups = if (key in expandedGroups) expandedGroups - key else expandedGroups + key
    }

    // Drag-and-drop folder targets & drag state (Projects & Audio)
    val projectFolderBounds = remember { mutableStateMapOf<String, Rect>() }
    val audioFolderBounds = remember { mutableStateMapOf<String, Rect>() }
    var projectRootDropBounds by remember { mutableStateOf<Rect?>(null) }
    var audioRootDropBounds by remember { mutableStateOf<Rect?>(null) }
    var panelRootOrigin by remember { mutableStateOf(Offset.Zero) }

    var draggingProjectFiles by remember { mutableStateOf<Set<String>>(emptySet()) }
    var draggingProjectHasFolder by remember { mutableStateOf(false) }
    var draggingProjectLabel by remember { mutableStateOf("") }
    var draggingProjectRootPos by remember { mutableStateOf(Offset.Zero) }
    var draggingProjectDist by remember { mutableFloatStateOf(0f) }
    var hoveredProjectFolderId by remember { mutableStateOf<String?>(null) }
    var hoveringProjectRootDrop by remember { mutableStateOf(false) }

    var draggingAudioNames by remember { mutableStateOf<Set<String>>(emptySet()) }
    var draggingAudioHasFolder by remember { mutableStateOf(false) }
    var draggingAudioRootPos by remember { mutableStateOf(Offset.Zero) }
    var draggingAudioDist by remember { mutableFloatStateOf(0f) }
    var hoveredAudioFolderId by remember { mutableStateOf<String?>(null) }
    var hoveringAudioRootDrop by remember { mutableStateOf(false) }

    LaunchedEffect(activeCategory) {
        projectFolderBounds.clear()
        audioFolderBounds.clear()
        projectRootDropBounds = null
        audioRootDropBounds = null
        draggingProjectFiles = emptySet()
        draggingProjectHasFolder = false
        draggingProjectLabel = ""
        draggingProjectDist = 0f
        hoveredProjectFolderId = null
        hoveringProjectRootDrop = false
        draggingAudioNames = emptySet()
        draggingAudioHasFolder = false
        draggingAudioDist = 0f
        hoveredAudioFolderId = null
        hoveringAudioRootDrop = false
    }

    val validProjectFolderIds = remember(projectFolders) { projectFolders.map { it.id }.toSet() }
    val validAudioFolderIds = remember(audioFolders) { audioFolders.map { it.id }.toSet() }

    fun updateProjectFolderHitTest(pos: Offset) {
        val overRoot = draggingProjectHasFolder && (projectRootDropBounds?.contains(pos) == true)
        hoveringProjectRootDrop = overRoot
        hoveredProjectFolderId = if (overRoot) null else projectFolderBounds.entries.firstOrNull { (_, rect) -> rect.contains(pos) }?.key
    }

    fun clearProjectFolderDrag() {
        draggingProjectFiles = emptySet()
        draggingProjectHasFolder = false
        draggingProjectLabel = ""
        draggingProjectDist = 0f
        hoveredProjectFolderId = null
        hoveringProjectRootDrop = false
        projectRootDropBounds = null
    }

    fun handleProjectDragStart(meta: SavedProjectMeta, rootPos: Offset) {
        val targets = if (meta.fileName in activeCheckedProjectFiles && activeCheckedProjectFiles.size > 1) {
            activeCheckedProjectFiles
        } else {
            setOf(meta.fileName)
        }
        draggingProjectFiles = targets
        draggingProjectHasFolder = savedProjects.any {
            it.fileName in targets && it.folderId != null && it.folderId in validProjectFolderIds
        }
        draggingProjectLabel = if (targets.size > 1) "${meta.projectName} (+${targets.size - 1})" else meta.projectName
        draggingProjectRootPos = rootPos
        draggingProjectDist = 0f
        updateProjectFolderHitTest(rootPos)
    }

    fun handleProjectDragDelta(delta: Offset) {
        if (draggingProjectFiles.isNotEmpty()) {
            draggingProjectRootPos += delta
            draggingProjectDist += abs(delta.x) + abs(delta.y)
            updateProjectFolderHitTest(draggingProjectRootPos)
        }
    }

    fun handleProjectDragEnd() {
        val targets = draggingProjectFiles
        val targetFolder = hoveredProjectFolderId
        val dropRoot = hoveringProjectRootDrop
        clearProjectFolderDrag()
        if (targets.isNotEmpty()) {
            if (targetFolder != null) {
                onMoveProjectsToFolder(targets, targetFolder)
                expandedGroups = expandedGroups + "pfld_$targetFolder"
                checkedProjectFiles = checkedProjectFiles - targets
            } else if (dropRoot) {
                onMoveProjectsToFolder(targets, null)
                checkedProjectFiles = checkedProjectFiles - targets
            }
        }
    }

    fun updateAudioFolderHitTest(pos: Offset) {
        val overRoot = draggingAudioHasFolder && (audioRootDropBounds?.contains(pos) == true)
        hoveringAudioRootDrop = overRoot
        hoveredAudioFolderId = if (overRoot) null else audioFolderBounds.entries.firstOrNull { (_, rect) -> rect.contains(pos) }?.key
    }

    fun clearAudioFolderDrag() {
        draggingAudioNames = emptySet()
        draggingAudioHasFolder = false
        draggingAudioDist = 0f
        hoveredAudioFolderId = null
        hoveringAudioRootDrop = false
        audioRootDropBounds = null
    }

    fun handleAudioDragStart(item: ResourceItem, rootPos: Offset) {
        val fileName = item.audioFilePath?.let { File(it).name }
        if (fileName != null) {
            val names = if (item.id in activeCheckedIds && checkedAudioFiles.size > 1) {
                checkedAudioFiles.map { it.name }.toSet()
            } else {
                setOf(fileName)
            }
            draggingAudioNames = names
            draggingAudioHasFolder = names.any { n ->
                val assigned = audioFolderAssignments[n]
                assigned != null && assigned in validAudioFolderIds
            }
            draggingAudioRootPos = rootPos
            draggingAudioDist = 0f
            updateAudioFolderHitTest(rootPos)
        }
        onDragStart(item, rootPos)
    }

    fun handleAudioDragMove(delta: Offset) {
        if (draggingAudioNames.isNotEmpty()) {
            draggingAudioRootPos += delta
            draggingAudioDist += abs(delta.x) + abs(delta.y)
            updateAudioFolderHitTest(draggingAudioRootPos)
        }
        onDragMove(delta)
    }

    fun handleAudioDragEnd() {
        val names = draggingAudioNames
        val targetFolder = hoveredAudioFolderId
        val dropRoot = hoveringAudioRootDrop
        val movedToFolder = names.isNotEmpty() && (targetFolder != null || dropRoot)
        clearAudioFolderDrag()
        if (movedToFolder) {
            if (targetFolder != null) {
                onMoveAudioToFolder(names, targetFolder)
                expandedGroups = expandedGroups + "afld_$targetFolder"
            } else {
                onMoveAudioToFolder(names, null)
            }
            checkedItemIds = checkedItemIds - names.map { "audio_$it" }.toSet()
            onDragCancel()
        } else {
            onDragEnd()
        }
    }

    fun handleAudioDragCancel() {
        clearAudioFolderDrag()
        onDragCancel()
    }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .onGloballyPositioned { coords -> panelRootOrigin = coords.positionInRoot() }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        if (ev.type == PointerEventType.Press && searchFieldFocused) {
                            val localPt = ev.changes.firstOrNull()?.position
                            if (localPt != null) {
                                val rootPt = panelRootOrigin + localPt
                                if (searchBoxBounds == Rect.Zero || !searchBoxBounds.contains(rootPt)) {
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                }
                            }
                        }
                    }
                }
            }
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .padding(StudioTokens.SpaceSm),
        verticalArrangement = Arrangement.spacedBy(StudioTokens.SpaceSm)
    ) {
        // 1. Adaptive 5-Tab Pill Bar (icon-only on narrow sidebars < 54.dp/tab, icon + short label on wider panels)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                .background(p.bgSurface)
                .padding(StudioTokens.SpaceXxs)
        ) {
            val perTabWidth = (maxWidth - StudioTokens.SpaceXxs * 8) / ResourceCategory.entries.size
            val iconOnly = perTabWidth < 54.dp
            val compactLabel = perTabWidth < 74.dp
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceXxs)
            ) {
                ResourceCategory.entries.forEach { cat ->
                    val active = activeCategory == cat
                    val catIcon = when (cat) {
                        ResourceCategory.PROJECTS -> Icons.Default.FolderCopy
                        ResourceCategory.INSTRUMENTS -> Icons.Default.Piano
                        ResourceCategory.EFFECTS -> Icons.Default.AutoFixHigh
                        ResourceCategory.AAP_PLUGINS -> Icons.Default.Extension
                        ResourceCategory.AUDIO_SAMPLES -> Icons.Default.AudioFile
                    }
                    val fullLabel = s.browserCategoryName(cat)
                    val displayLabel = if (compactLabel) {
                        when (cat) {
                            ResourceCategory.PROJECTS -> if (isZhUi) "工程" else "Prj"
                            ResourceCategory.INSTRUMENTS -> if (isZhUi) "乐器" else "Syn"
                            ResourceCategory.EFFECTS -> if (isZhUi) "效果" else "FX"
                            ResourceCategory.AAP_PLUGINS -> if (isZhUi) "插件" else "Plg"
                            ResourceCategory.AUDIO_SAMPLES -> if (isZhUi) "音频" else "Aud"
                        }
                    } else {
                        fullLabel
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(StudioTokens.DockHeaderHeight)
                            .clip(StudioRoundedShape(StudioTokens.RadiusXs))
                            .background(if (active) p.accentPrimary.copy(alpha = 0.18f) else Color.Transparent)
                            .clickable {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                if (activeCategory != cat) {
                                    activeCategory = cat
                                    checkedItemIds = emptySet()
                                    checkedProjectFiles = emptySet()
                                    selectionMode = false
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (iconOnly) {
                            Icon(
                                imageVector = catIcon,
                                contentDescription = fullLabel,
                                tint = if (active) p.accentPrimary else p.textMuted,
                                modifier = Modifier.size(14.dp)
                            )
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.padding(horizontal = 2.dp)
                            ) {
                                Icon(
                                    imageVector = catIcon,
                                    contentDescription = null,
                                    tint = if (active) p.accentPrimary else p.textMuted,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = displayLabel,
                                    color = if (active) p.accentPrimary else p.textMuted,
                                    fontSize = 9.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    softWrap = false,
                                    textAlign = TextAlign.Center,
                                    style = TextStyle(
                                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                                        lineHeightStyle = LineHeightStyle(
                                            alignment = LineHeightStyle.Alignment.Center,
                                            trim = LineHeightStyle.Trim.Both
                                        )
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Tab-Scoped Search Bar + Right-Side Favorites Filter (★) + Select Mode + Tab Context Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(28.dp)
                    .onGloballyPositioned { searchBoxBounds = it.boundsInRoot() }
                    .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                    .background(p.bgSurface)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(13.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (searchQuery.isEmpty()) {
                        Text(s.browserSearchHint, color = p.textMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                            },
                            onDone = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                            }
                        ),
                        textStyle = TextStyle(color = p.textPrimary, fontSize = 10.5.sp),
                        cursorBrush = SolidColor(p.accentPrimary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { searchFieldFocused = it.isFocused }
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = null,
                        tint = p.textMuted,
                        modifier = Modifier.size(12.dp).clickable {
                            searchQuery = ""
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        }
                    )
                }
            }

            // Right-side Favorites Filter Button (★)
            IconToolButton(
                width = 26.dp,
                height = 26.dp,
                active = favoritesOnly,
                activeColor = p.accentFavorite.copy(alpha = 0.22f),
                activeContentColor = p.accentFavorite,
                onClick = { favoritesOnly = !favoritesOnly }
            ) { fg ->
                Icon(
                    imageVector = if (favoritesOnly) Icons.Default.Star else Icons.Default.StarOutline,
                    contentDescription = s.libraryFavoritesFilter,
                    tint = fg,
                    modifier = Modifier.size(14.dp)
                )
            }

            // Multi-Select Toggle
            IconToolButton(
                width = 26.dp,
                height = 26.dp,
                active = selectionMode,
                onClick = {
                    selectionMode = !selectionMode
                    if (!selectionMode) {
                        checkedItemIds = emptySet()
                        checkedProjectFiles = emptySet()
                    }
                }
            ) { fg ->
                Icon(Icons.Default.Checklist, contentDescription = s.homeSelect, tint = fg, modifier = Modifier.size(14.dp))
            }

            // Tab-specific "+" / plugin actions
            when (activeCategory) {
                ResourceCategory.PROJECTS -> {
                    Box {
                        IconToolButton(width = 26.dp, height = 26.dp, onClick = { showAddMenu = true }) { _ ->
                            Icon(Icons.Default.Add, contentDescription = s.homeQuickStart, tint = p.accentPrimary, modifier = Modifier.size(15.dp))
                        }
                        StudioDropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(s.homeNewBlank, color = p.accentPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                                leadingIcon = { Icon(Icons.Default.AddCircleOutline, null, tint = p.accentPrimary, modifier = Modifier.size(15.dp)) },
                                onClick = { showAddMenu = false; onNewProject() }
                            )
                            DropdownMenuItem(
                                text = { Text(s.fileImportProject, color = p.textPrimary, fontSize = 12.sp) },
                                leadingIcon = { Icon(Icons.Default.FileUpload, null, tint = p.accentSecondary, modifier = Modifier.size(15.dp)) },
                                onClick = { showAddMenu = false; onImportProjectFile() }
                            )
                            DropdownMenuItem(
                                text = { Text(s.libraryNewFolder, color = p.textPrimary, fontSize = 12.sp) },
                                leadingIcon = { Icon(Icons.Default.CreateNewFolder, null, tint = p.accentAmber, modifier = Modifier.size(15.dp)) },
                                onClick = { showAddMenu = false; createFolderDialogTarget = true to null }
                            )
                        }
                    }
                }
                ResourceCategory.AUDIO_SAMPLES -> {
                    Box {
                        IconToolButton(width = 26.dp, height = 26.dp, onClick = { showAddMenu = true }) { _ ->
                            Icon(Icons.Default.Add, contentDescription = s.fileImportAudio, tint = p.accentPlay, modifier = Modifier.size(15.dp))
                        }
                        StudioDropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(s.fileImportAudio, color = p.accentPlay, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                                leadingIcon = { Icon(Icons.Default.AudioFile, null, tint = p.accentPlay, modifier = Modifier.size(15.dp)) },
                                onClick = { showAddMenu = false; onImportAudioClick() }
                            )
                            DropdownMenuItem(
                                text = { Text(s.libraryNewFolder, color = p.textPrimary, fontSize = 12.sp) },
                                leadingIcon = { Icon(Icons.Default.CreateNewFolder, null, tint = p.accentAmber, modifier = Modifier.size(15.dp)) },
                                onClick = { showAddMenu = false; createFolderDialogTarget = false to null }
                            )
                        }
                    }
                }
                ResourceCategory.AAP_PLUGINS -> {
                    Box {
                        IconToolButton(width = 26.dp, height = 26.dp, onClick = { showAddMenu = true }) { fg ->
                            Icon(Icons.Default.MoreVert, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
                        }
                        StudioDropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(if (isZhUi) "导入 CLAP 插件" else "Import CLAP Plugin", color = p.accentPrimary, fontSize = 12.sp) },
                                leadingIcon = { Icon(Icons.Default.FileUpload, null, tint = p.accentPrimary, modifier = Modifier.size(15.dp)) },
                                onClick = { showAddMenu = false; onImportClapClick() }
                            )
                            DropdownMenuItem(
                                text = { Text(if (isZhUi) "PC 桥接设置" else "LAN PC Bridge", color = if (connectedLanServer != null) p.accentPlay else p.textPrimary, fontSize = 12.sp) },
                                leadingIcon = { Icon(Icons.Default.Lan, null, tint = if (connectedLanServer != null) p.accentPlay else p.textSecondary, modifier = Modifier.size(15.dp)) },
                                onClick = { showAddMenu = false; onOpenLanBridgeSettings() }
                            )
                            DropdownMenuItem(
                                text = { Text(s.aapRescan, color = p.textPrimary, fontSize = 12.sp) },
                                leadingIcon = { Icon(Icons.Default.Refresh, null, tint = p.textSecondary, modifier = Modifier.size(15.dp)) },
                                onClick = { showAddMenu = false; onRescanAap() }
                            )
                        }
                    }
                }
                else -> Unit
            }
        }

        // 2b. Plugin Role Sub-Filter Chips (All / Instruments / Effects; format folders preserved below!)
        if (activeCategory == ResourceCategory.AAP_PLUGINS && searchQuery.isBlank()) {
            val totalPluginCount = discoveredClapPlugins.size + discoveredAapPlugins.size + discoveredLanPlugins.size
            val instPluginCount = discoveredClapPlugins.count { it.isInstrument } +
                discoveredAapPlugins.count { it.isInstrument } +
                discoveredLanPlugins.count { it.isInstrument }
            val fxPluginCount = totalPluginCount - instPluginCount
            val subChips = listOf(
                0 to "${s.browserPluginFilterAll} ($totalPluginCount)",
                1 to "${s.aapInstrument} ($instPluginCount)",
                2 to "${s.aapEffect} ($fxPluginCount)"
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                subChips.forEach { (idx, label) ->
                    val sel = activePluginSubFilter == idx
                    Box(
                        modifier = Modifier
                            .height(21.dp)
                            .clip(StudioRoundedShape(10.dp))
                            .background(if (sel) p.accentPrimary.copy(alpha = 0.22f) else p.bgSurface)
                            .clickable { activePluginSubFilter = idx }
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (sel) p.accentPrimary else p.textSecondary,
                            fontSize = 9.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                            style = TextStyle(
                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                                lineHeightStyle = LineHeightStyle(
                                    alignment = LineHeightStyle.Alignment.Center,
                                    trim = LineHeightStyle.Trim.Both
                                )
                            )
                        )
                    }
                }
            }
        }

        // 3. Multi-Select Batch Action Bar
        val batchCount = if (activeCategory == ResourceCategory.PROJECTS) activeCheckedProjectFiles.size else activeCheckedIds.size
        if (batchCount > 0) {
            val batchResourceIds = if (activeCategory == ResourceCategory.PROJECTS) {
                activeCheckedProjectFiles.map { "prj_$it" }
            } else {
                activeCheckedIds.toList()
            }
            val allFav = batchResourceIds.all { it in resourceFavorites }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                    .background(p.accentPrimary.copy(alpha = 0.14f))
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "$batchCount",
                    color = p.accentPrimary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 3.dp)
                )
                // Batch Favorite
                IconToolButton(width = 22.dp, height = 22.dp, cornerRadius = 6.dp, onClick = {
                    onSetFavoritesBatch(batchResourceIds, !allFav)
                }) { _ ->
                    Icon(
                        if (allFav) Icons.Default.Star else Icons.Default.StarOutline,
                        contentDescription = null,
                        tint = p.accentFavorite,
                        modifier = Modifier.size(13.dp)
                    )
                }
                if (activeCategory == ResourceCategory.PROJECTS) {
                    IconToolButton(width = 22.dp, height = 22.dp, cornerRadius = 6.dp, onClick = {
                        moveProjectTargets = activeCheckedProjectFiles
                    }) { fg ->
                        Icon(Icons.Default.DriveFileMove, contentDescription = s.libraryMoveToFolder, tint = fg, modifier = Modifier.size(13.dp))
                    }
                    IconToolButton(width = 22.dp, height = 22.dp, cornerRadius = 6.dp, onClick = {
                        onDeleteProjects(activeCheckedProjectFiles)
                    }) { _ ->
                        Icon(Icons.Default.DeleteOutline, contentDescription = s.menuDelete, tint = p.accentArm, modifier = Modifier.size(13.dp))
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .height(22.dp)
                            .clip(StudioRoundedShape(7.dp))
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
                    if (activeCategory == ResourceCategory.AUDIO_SAMPLES && checkedAudioFiles.isNotEmpty()) {
                        IconToolButton(width = 22.dp, height = 22.dp, cornerRadius = 6.dp, onClick = {
                            moveAudioTargets = checkedAudioFiles.map { it.name }.toSet()
                        }) { fg ->
                            Icon(Icons.Default.DriveFileMove, contentDescription = s.libraryMoveToFolder, tint = fg, modifier = Modifier.size(13.dp))
                        }
                        IconToolButton(width = 22.dp, height = 22.dp, cornerRadius = 6.dp, onClick = {
                            onDeleteAudioFiles(checkedAudioFiles)
                            checkedItemIds = emptySet()
                        }) { _ ->
                            Icon(Icons.Default.DeleteOutline, contentDescription = s.menuDelete, tint = p.accentArm, modifier = Modifier.size(13.dp))
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                IconToolButton(width = 20.dp, height = 20.dp, cornerRadius = 6.dp, onClick = {
                    checkedItemIds = emptySet()
                    checkedProjectFiles = emptySet()
                    selectionMode = false
                }) { fg ->
                    Icon(Icons.Default.Close, contentDescription = null, tint = fg, modifier = Modifier.size(12.dp))
                }
            }
        }

        // 4. Main Content Area by Active Tab
        when (activeCategory) {
            ResourceCategory.PROJECTS -> {
                if (filteredProjects.isEmpty() && (favoritesOnly || searchQuery.isNotBlank() || projectFolders.isEmpty())) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(s.browserEmptyCategory, color = p.textMuted, fontSize = 11.sp)
                    }
                } else {
                    val flatSearchMode = favoritesOnly || searchQuery.isNotBlank()
                    val isDraggingProject = draggingProjectFiles.isNotEmpty() && draggingProjectDist > 16f
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (isDraggingProject && draggingProjectHasFolder) {
                            LibraryRootDropStrip(
                                isHovered = hoveringProjectRootDrop,
                                onBoundsInRoot = { projectRootDropBounds = it },
                                onDisposeBounds = { projectRootDropBounds = null }
                            )
                        }
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (flatSearchMode) {
                                items(filteredProjects, key = { "prj_${it.fileName}" }) { meta ->
                                    LibraryProjectRow(
                                        meta = meta,
                                        isCurrentProject = meta.projectName == currentProjectName,
                                        accentHex = resourceCustomColors["prj_${meta.fileName}"] ?: (meta.trackColors.firstOrNull() ?: p.accentPrimary.toHexLong()),
                                        isFavorite = "prj_${meta.fileName}" in resourceFavorites,
                                        showCheckbox = selectionMode || meta.fileName in activeCheckedProjectFiles,
                                        isChecked = meta.fileName in activeCheckedProjectFiles,
                                        isPreviewPlaying = previewPlayingProjectFileName == meta.fileName,
                                        isPreviewLoading = previewLoadingProjectFileName == meta.fileName,
                                        previewProgress = previewProjectProgress,
                                        previewPositionMs = previewProjectPositionMs,
                                        previewDurationMs = previewProjectDurationMs,
                                        onSeekPreview = onSeekProjectPreview,
                                        isBeingDragged = isDraggingProject && meta.fileName in draggingProjectFiles,
                                        onLongPressDragStart = { pos -> handleProjectDragStart(meta, pos) },
                                        onLongPressDragDelta = { delta -> handleProjectDragDelta(delta) },
                                        onLongPressDragEnd = { handleProjectDragEnd() },
                                        onLongPressDragCancel = { clearProjectFolderDrag() },
                                        onToggleChecked = {
                                            checkedProjectFiles = if (meta.fileName in checkedProjectFiles) checkedProjectFiles - meta.fileName else checkedProjectFiles + meta.fileName
                                        },
                                        onToggleFavorite = { onToggleFavorite("prj_${meta.fileName}") },
                                        onChangeColor = {
                                            colorPickerTarget = Triple("prj_${meta.fileName}", meta.projectName, resourceCustomColors["prj_${meta.fileName}"])
                                        },
                                        onTogglePreview = { onTogglePreviewProject(meta) },
                                        onOpen = { onOpenProject(meta) },
                                        onMoveToFolder = { moveProjectTargets = setOf(meta.fileName) },
                                        onRename = { renamingProject = meta },
                                        onDuplicate = { onDuplicateProject(meta) },
                                        onExport = { onExportProject(meta) },
                                        onDelete = { onDeleteProjects(listOf(meta.fileName)) }
                                    )
                                }
                            } else {
                                // Hierarchical folder tree (synced with HomeScreen!)
                                fun emitProjectFolderNode(folder: ProjectFolder, depth: Int) {
                                    val childFolders = projectFolders.filter { it.parentId == folder.id }
                                    val childProjects = filteredProjects.filter { it.folderId == folder.id }
                                    val expKey = "pfld_${folder.id}"
                                    val isExpanded = expKey in expandedGroups
                                    item(key = "hdr_$expKey") {
                                        DisposableEffect(folder.id) {
                                            onDispose { projectFolderBounds.remove(folder.id) }
                                        }
                                        UserFolderTreeHeader(
                                            folder = folder,
                                            count = childProjects.size + childFolders.size,
                                            depth = depth,
                                            expanded = isExpanded,
                                            isDropHover = isDraggingProject && hoveredProjectFolderId == folder.id,
                                            onBoundsInRoot = { rect -> projectFolderBounds[folder.id] = rect },
                                            onToggle = { toggleGroupExpanded(expKey) },
                                            onCreateSubfolder = { createFolderDialogTarget = true to folder.id },
                                            onRename = { renameFolderTarget = true to folder },
                                            onChangeColor = { colorPickerTarget = Triple("pfld:${folder.id}", folder.name, folder.colorHex) },
                                            onDelete = { onDeleteProjectFolder(folder.id) }
                                        )
                                    }
                                    if (isExpanded) {
                                        childFolders.forEach { sub -> emitProjectFolderNode(sub, (depth + 1).coerceAtMost(4)) }
                                        items(childProjects, key = { "prj_${folder.id}_${it.fileName}" }) { meta ->
                                            Box(modifier = Modifier.padding(start = ((depth + 1) * 10).dp)) {
                                                LibraryProjectRow(
                                                    meta = meta,
                                                    isCurrentProject = meta.projectName == currentProjectName,
                                                    accentHex = resourceCustomColors["prj_${meta.fileName}"] ?: (meta.trackColors.firstOrNull() ?: folder.colorHex),
                                                    isFavorite = "prj_${meta.fileName}" in resourceFavorites,
                                                    showCheckbox = selectionMode || meta.fileName in activeCheckedProjectFiles,
                                                    isChecked = meta.fileName in activeCheckedProjectFiles,
                                                    isPreviewPlaying = previewPlayingProjectFileName == meta.fileName,
                                                    isPreviewLoading = previewLoadingProjectFileName == meta.fileName,
                                                    previewProgress = previewProjectProgress,
                                                    previewPositionMs = previewProjectPositionMs,
                                                    previewDurationMs = previewProjectDurationMs,
                                                    onSeekPreview = onSeekProjectPreview,
                                                    isBeingDragged = isDraggingProject && meta.fileName in draggingProjectFiles,
                                                    onLongPressDragStart = { pos -> handleProjectDragStart(meta, pos) },
                                                    onLongPressDragDelta = { delta -> handleProjectDragDelta(delta) },
                                                    onLongPressDragEnd = { handleProjectDragEnd() },
                                                    onLongPressDragCancel = { clearProjectFolderDrag() },
                                                    onToggleChecked = {
                                                        checkedProjectFiles = if (meta.fileName in checkedProjectFiles) checkedProjectFiles - meta.fileName else checkedProjectFiles + meta.fileName
                                                    },
                                                    onToggleFavorite = { onToggleFavorite("prj_${meta.fileName}") },
                                                    onChangeColor = {
                                                        colorPickerTarget = Triple("prj_${meta.fileName}", meta.projectName, resourceCustomColors["prj_${meta.fileName}"])
                                                    },
                                                    onTogglePreview = { onTogglePreviewProject(meta) },
                                                    onOpen = { onOpenProject(meta) },
                                                    onMoveToFolder = { moveProjectTargets = setOf(meta.fileName) },
                                                    onRename = { renamingProject = meta },
                                                    onDuplicate = { onDuplicateProject(meta) },
                                                    onExport = { onExportProject(meta) },
                                                    onDelete = { onDeleteProjects(listOf(meta.fileName)) }
                                                )
                                            }
                                        }
                                    }
                                }
                                val rootFolders = projectFolders.filter { it.parentId == null || it.parentId !in validProjectFolderIds }
                                rootFolders.forEach { fld -> emitProjectFolderNode(fld, 0) }
                                val unfiledProjects = filteredProjects.filter { it.folderId == null || it.folderId !in validProjectFolderIds }
                                items(unfiledProjects, key = { "prj_root_${it.fileName}" }) { meta ->
                                    LibraryProjectRow(
                                        meta = meta,
                                        isCurrentProject = meta.projectName == currentProjectName,
                                        accentHex = resourceCustomColors["prj_${meta.fileName}"] ?: (meta.trackColors.firstOrNull() ?: p.accentPrimary.toHexLong()),
                                        isFavorite = "prj_${meta.fileName}" in resourceFavorites,
                                        showCheckbox = selectionMode || meta.fileName in activeCheckedProjectFiles,
                                        isChecked = meta.fileName in activeCheckedProjectFiles,
                                        isPreviewPlaying = previewPlayingProjectFileName == meta.fileName,
                                        isPreviewLoading = previewLoadingProjectFileName == meta.fileName,
                                        previewProgress = previewProjectProgress,
                                        previewPositionMs = previewProjectPositionMs,
                                        previewDurationMs = previewProjectDurationMs,
                                        onSeekPreview = onSeekProjectPreview,
                                        isBeingDragged = isDraggingProject && meta.fileName in draggingProjectFiles,
                                        onLongPressDragStart = { pos -> handleProjectDragStart(meta, pos) },
                                        onLongPressDragDelta = { delta -> handleProjectDragDelta(delta) },
                                        onLongPressDragEnd = { handleProjectDragEnd() },
                                        onLongPressDragCancel = { clearProjectFolderDrag() },
                                        onToggleChecked = {
                                            checkedProjectFiles = if (meta.fileName in checkedProjectFiles) checkedProjectFiles - meta.fileName else checkedProjectFiles + meta.fileName
                                        },
                                        onToggleFavorite = { onToggleFavorite("prj_${meta.fileName}") },
                                        onChangeColor = {
                                            colorPickerTarget = Triple("prj_${meta.fileName}", meta.projectName, resourceCustomColors["prj_${meta.fileName}"])
                                        },
                                        onTogglePreview = { onTogglePreviewProject(meta) },
                                        onOpen = { onOpenProject(meta) },
                                        onMoveToFolder = { moveProjectTargets = setOf(meta.fileName) },
                                        onRename = { renamingProject = meta },
                                        onDuplicate = { onDuplicateProject(meta) },
                                        onExport = { onExportProject(meta) },
                                        onDelete = { onDeleteProjects(listOf(meta.fileName)) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            ResourceCategory.INSTRUMENTS -> {
                if (filteredItems.isEmpty()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(s.browserEmptyCategory, color = p.textMuted, fontSize = 11.sp)
                    }
                } else if (searchQuery.isBlank() && !favoritesOnly) {
                    val itemById = remember(filteredItems) { filteredItems.associateBy { it.id } }
                    val sf2Count = SoundFontCatalog.allPresets.size
                    val synthCount = SynthPresetCatalog.allPresets.size
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // Layer Group 0: user-imported SoundFont2 banks (pinned entry + one folder per file)
                        item(key = "hdr_grp_sf2_import") {
                            var sfManagerOpen by remember { mutableStateOf(false) }
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            InstrumentLayerGroupHeader(
                                title = if (isZhUi) "导入的 SoundFont 音源" else "Imported SoundFonts",
                                badge = "SF2 · ${importedSoundFonts.size}",
                                accent = p.accentPrimary,
                                expanded = "grp_sf2_import" in expandedGroups,
                                indentLevel = 0,
                                isRootBank = true,
                                onToggle = { toggleGroupExpanded("grp_sf2_import") }
                            )
                            // Pinned entry (shared PinnedEntryBanner); only while the folder is open.
                            if ("grp_sf2_import" in expandedGroups) PinnedEntryBanner(
                                title = if (isZhUi) "SoundFont 音源库 · 导入 / 管理" else "SoundFont Library · Import & Manage",
                                subtitle = if (isZhUi) "导入 .sf2 后按文件夹列在下方，可试听与载入" else "Import .sf2 files; they list as folders below",
                                accent = p.accentPrimary,
                                icon = Icons.Default.PlayArrow
                            ) { sfManagerOpen = true }
                            if ("grp_sf2_import" in expandedGroups && importedSoundFonts.isEmpty()) {
                                Text(
                                    if (isZhUi) "还没有导入音源，点上方入口导入 .sf2" else "No imported banks yet - use the entry above",
                                    color = p.textMuted, fontSize = 10.sp,
                                    modifier = Modifier.padding(start = 10.dp, top = 2.dp)
                                )
                            }
                            }
                            if (sfManagerOpen) {
                                SoundFontManagerDialog(
                                    fonts = importedSoundFonts,
                                    isZh = isZhUi,
                                    onImport = onImportSoundFont,
                                    onDelete = onDeleteSoundFont,
                                    onDismiss = { sfManagerOpen = false },
                                    pool = soundFontPool
                                )
                            }
                        }
                        if ("grp_sf2_import" in expandedGroups) {
                            importedSoundFonts.forEach { font ->
                                val fKey = "sub_sf2imp_${font.id.hashCode()}"
                                val fExpanded = fKey in expandedGroups
                                item(key = "hdr_$fKey") {
                                    InstrumentLayerGroupHeader(
                                        title = font.displayName,
                                        badge = SoundFontStore.formatSize(font.sizeBytes),
                                        accent = p.accentSecondary,
                                        expanded = fExpanded,
                                        indentLevel = 1,
                                        isRootBank = false,
                                        onToggle = { toggleGroupExpanded(fKey) }
                                    )
                                }
                                if (fExpanded) {
                                    if (font.presets.isEmpty()) {
                                        item(key = "empty_$fKey") {
                                            Text(
                                                if (isZhUi) "这个音源里没有可用的预设" else "No presets found in this bank",
                                                color = p.textMuted, fontSize = 10.sp,
                                                modifier = Modifier.padding(start = 28.dp, top = 2.dp)
                                            )
                                        }
                                    }
                                    itemsIndexed(font.presets, key = { i, it -> "${fKey}_${it.bank}_${it.program}_$i" }) { index, sf ->
                                        val itemId = "sf2imp_${font.path.hashCode()}_${sf.bank}_${sf.program}_$index"
                                        val item = itemById[itemId] ?: return@itemsIndexed
                                        IndentedResourceItem(
                                            item = item,
                                            indentDp = 18,
                                            barColor = Color(item.accentHex),
                                            userNote = item.resolveUserNote(pluginNotes),
                                            isFavorite = item.id in resourceFavorites,
                                            showCheckbox = selectionMode || item.id in activeCheckedIds,
                                            isChecked = item.id in activeCheckedIds,
                                            isAudioItem = false,
                                            canPreview = true,
                                            isPreviewPlaying = previewPlayingInstrumentId == item.id,
                                            isPreviewLoading = previewLoadingInstrumentId == item.id,
                                            previewProgress = previewSampleProgress,
                                            previewPositionMs = previewSamplePositionMs,
                                            previewDurationMs = previewSampleDurationMs,
                                            onSeekPreview = onSeekSamplePreview,
                                            doubleTapAction = doubleTapAction,
                                                    onToggleChecked = {
                                                        checkedItemIds = if (item.id in checkedItemIds) checkedItemIds - item.id else checkedItemIds + item.id
                                                    },
                                                    onToggleFavorite = { onToggleFavorite(item.id) },
                                                    onChangeColor = { colorPickerTarget = Triple(item.id, item.name, resourceCustomColors[item.id]) },
                                                    onTogglePreview = { onTogglePreviewInstrument(item) },
                                                    onMoveAudioToFolder = {},
                                                    onRenameAudio = {},
                                                    onDeleteAudio = {},
                                                    onEditNote = { item.resolveNoteKey()?.let { k -> editingNoteTarget = k to item.name } },
                                                    onApplyToTrack = { onQuickApplyItem(item) },
                                                    onCreateTrackWith = { onCreateTrackWithItem(item) },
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
                        // Layer Group 1: GeneralUser GS SF2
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
                                val catAccent = catSpecs.firstOrNull()?.let { Color(it.accentHex) } ?: p.accentSynth
                                item(key = "hdr_$subKey") {
                                    InstrumentLayerGroupHeader(catLabel, "${catSpecs.size}", catAccent, subExpanded, 1, false) {
                                        toggleGroupExpanded(subKey)
                                    }
                                }
                                if (subExpanded) {
                                    items(catSpecs, key = { "sf2_${it.id}" }) { sf ->
                                        val item = itemById["sf2_${sf.id}"] ?: return@items
                                        IndentedResourceItem(
                                            item = item,
                                            indentDp = 18,
                                            barColor = Color(item.accentHex),
                                            userNote = item.resolveUserNote(pluginNotes),
                                            isFavorite = item.id in resourceFavorites,
                                            showCheckbox = selectionMode || item.id in activeCheckedIds,
                                            isChecked = item.id in activeCheckedIds,
                                            isAudioItem = false,
                                            canPreview = true,
                                            isPreviewPlaying = previewPlayingInstrumentId == item.id,
                                            isPreviewLoading = previewLoadingInstrumentId == item.id,
                                            previewProgress = previewSampleProgress,
                                            previewPositionMs = previewSamplePositionMs,
                                            previewDurationMs = previewSampleDurationMs,
                                            onSeekPreview = onSeekSamplePreview,
                                            doubleTapAction = doubleTapAction,
                                            onToggleChecked = {
                                                checkedItemIds = if (item.id in checkedItemIds) checkedItemIds - item.id else checkedItemIds + item.id
                                            },
                                            onToggleFavorite = { onToggleFavorite(item.id) },
                                            onChangeColor = { colorPickerTarget = Triple(item.id, item.name, resourceCustomColors[item.id]) },
                                            onTogglePreview = { onTogglePreviewInstrument(item) },
                                            onMoveAudioToFolder = {},
                                            onRenameAudio = {},
                                            onDeleteAudio = {},
                                            onEditNote = { item.resolveNoteKey()?.let { k -> editingNoteTarget = k to item.name } },
                                            onApplyToTrack = { onQuickApplyItem(item) },
                                            onCreateTrackWith = { onCreateTrackWithItem(item) },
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

                        // Layer Group 2: IridesWave Synth
                        item(key = "hdr_grp_irides_synth") {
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
                                val catAccent = catSpecs.firstOrNull()?.let { Color(it.accentHex) } ?: p.accentSynth
                                item(key = "hdr_$subKey") {
                                    InstrumentLayerGroupHeader(catLabel, "${catSpecs.size}", catAccent, subExpanded, 1, false) {
                                        toggleGroupExpanded(subKey)
                                    }
                                }
                                if (subExpanded) {
                                    items(catSpecs, key = { "synth_${it.id}" }) { sp ->
                                        val item = itemById["synth_${sp.id}"] ?: return@items
                                        IndentedResourceItem(
                                            item = item,
                                            indentDp = 18,
                                            barColor = Color(item.accentHex),
                                            userNote = item.resolveUserNote(pluginNotes),
                                            isFavorite = item.id in resourceFavorites,
                                            showCheckbox = selectionMode || item.id in activeCheckedIds,
                                            isChecked = item.id in activeCheckedIds,
                                            isAudioItem = false,
                                            canPreview = true,
                                            isPreviewPlaying = previewPlayingInstrumentId == item.id,
                                            isPreviewLoading = previewLoadingInstrumentId == item.id,
                                            previewProgress = previewSampleProgress,
                                            previewPositionMs = previewSamplePositionMs,
                                            previewDurationMs = previewSampleDurationMs,
                                            onSeekPreview = onSeekSamplePreview,
                                            doubleTapAction = doubleTapAction,
                                            onToggleChecked = {
                                                checkedItemIds = if (item.id in checkedItemIds) checkedItemIds - item.id else checkedItemIds + item.id
                                            },
                                            onToggleFavorite = { onToggleFavorite(item.id) },
                                            onChangeColor = { colorPickerTarget = Triple(item.id, item.name, resourceCustomColors[item.id]) },
                                            onTogglePreview = { onTogglePreviewInstrument(item) },
                                            onMoveAudioToFolder = {},
                                            onRenameAudio = {},
                                            onDeleteAudio = {},
                                            onEditNote = { item.resolveNoteKey()?.let { k -> editingNoteTarget = k to item.name } },
                                            onApplyToTrack = { onQuickApplyItem(item) },
                                            onCreateTrackWith = { onCreateTrackWithItem(item) },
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

                        // Layer Group 3: OpenUtau Vocal Engine
                        val vocalItems = vocalVoicebanks.mapNotNull { itemById["vocal_${it.id}"] }
                        item(key = "hdr_grp_openutau_vocal") {
                            InstrumentLayerGroupHeader(
                                title = if (isZhUi) "OpenUtau 歌声合成引擎" else "OpenUtau Vocal Engine",
                                badge = "UTAU/DS · ${vocalItems.size}",
                                accent = p.accentVocal,
                                expanded = "grp_openutau_vocal" in expandedGroups,
                                indentLevel = 0,
                                isRootBank = true,
                                onToggle = { toggleGroupExpanded("grp_openutau_vocal") }
                            )
                        }
                        if ("grp_openutau_vocal" in expandedGroups) {
                            item(key = "vocal_diffsinger_hub_cta") {
                                PinnedEntryBanner(
                                    title = if (isZhUi) "下载开源 DiffSinger 神经声库 / 声码器" else "Download Open-Source DiffSinger Banks",
                                    subtitle = if (isZhUi) "真人生唱 ONNX 管线 · 支持 .zip / .oudep 导入" else "Real neural ONNX singing · .zip / .oudep",
                                    accent = p.accentVocal,
                                    icon = Icons.Default.CloudDownload
                                ) { onOpenDiffSingerHub() }
                            }
                            items(vocalItems, key = { it.id }) { item ->
                                IndentedResourceItem(
                                    item = item,
                                    indentDp = 10,
                                    barColor = Color(item.accentHex),
                                    userNote = item.resolveUserNote(pluginNotes),
                                    isFavorite = item.id in resourceFavorites,
                                    showCheckbox = selectionMode || item.id in activeCheckedIds,
                                    isChecked = item.id in activeCheckedIds,
                                    isAudioItem = false,
                                    canPreview = true,
                                    isPreviewPlaying = previewPlayingInstrumentId == item.id,
                                    isPreviewLoading = previewLoadingInstrumentId == item.id,
                                    doubleTapAction = doubleTapAction,
                                    onToggleChecked = {
                                        checkedItemIds = if (item.id in checkedItemIds) checkedItemIds - item.id else checkedItemIds + item.id
                                    },
                                    onToggleFavorite = { onToggleFavorite(item.id) },
                                    onChangeColor = { colorPickerTarget = Triple(item.id, item.name, resourceCustomColors[item.id]) },
                                    onTogglePreview = { onTogglePreviewInstrument(item) },
                                    onMoveAudioToFolder = {},
                                    onRenameAudio = {},
                                    onDeleteAudio = {},
                                    onEditNote = { item.resolveNoteKey()?.let { k -> editingNoteTarget = k to item.name } },
                                    onApplyToTrack = { onQuickApplyItem(item) },
                                    onCreateTrackWith = { onCreateTrackWithItem(item) },
                                    onDragStart = { rootPos ->
                                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                        onDragStart(item, rootPos)
                                    },
                                    onDragMove = onDragMove,
                                    onDragEnd = onDragEnd,
                                    onDragCancel = onDragCancel
                                )
                            }
                            item(key = "act_import_voicebank") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, top = 2.dp, bottom = 2.dp)
                                        .height(28.dp)
                                        .clip(StudioRoundedShape(8.dp))
                                        .background(p.bgSurface)
                                        .clickable { onImportVoicebankClick() }
                                        .padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(Icons.Default.Add, null, tint = p.accentVocal, modifier = Modifier.size(13.dp))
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
                    }
                } else {
                    FlatResourceList(
                        items = filteredItems,
                        audioFileByPath = audioFileByPath,
                        pluginNotes = pluginNotes,
                        resourceFavorites = resourceFavorites,
                        resourceCustomColors = resourceCustomColors,
                        selectionMode = selectionMode,
                        activeCheckedIds = activeCheckedIds,
                        checkedAudioFiles = checkedAudioFiles,
                        previewPlayingAudioPath = previewPlayingAudioPath,
                        previewPlayingInstrumentId = previewPlayingInstrumentId,
                        previewLoadingInstrumentId = previewLoadingInstrumentId,
                        previewProgress = previewSampleProgress,
                        previewPositionMs = previewSamplePositionMs,
                        previewDurationMs = previewSampleDurationMs,
                        onSeekPreview = onSeekSamplePreview,
                        doubleTapAction = doubleTapAction,
                        onToggleChecked = { id -> checkedItemIds = if (id in checkedItemIds) checkedItemIds - id else checkedItemIds + id },
                        onToggleFavorite = onToggleFavorite,
                        onChangeColor = { item -> colorPickerTarget = Triple(item.id, item.name, resourceCustomColors[item.id]) },
                        onTogglePreviewAudio = onTogglePreviewAudio,
                        onTogglePreviewInstrument = onTogglePreviewInstrument,
                        onMoveAudioToFolder = { f -> moveAudioTargets = setOf(f.name) },
                        onRenameAudio = { f -> renamingAudioFile = f },
                        onDeleteAudioFiles = { list -> onDeleteAudioFiles(list); checkedItemIds = emptySet() },
                        onEditNote = { k, n -> editingNoteTarget = k to n },
                        onQuickApplyItem = onQuickApplyItem,
                        onCreateTrackWithItem = onCreateTrackWithItem,
                        onDragStart = { item, pos -> view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); onDragStart(item, pos) },
                        onDragMove = onDragMove,
                        onDragEnd = onDragEnd,
                        onDragCancel = onDragCancel,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                }
            }

            ResourceCategory.EFFECTS -> {
                if (filteredItems.isEmpty()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(s.browserEmptyCategory, color = p.textMuted, fontSize = 11.sp)
                    }
                } else if (searchQuery.isBlank() && !favoritesOnly) {
                    val fxGroups = listOf(
                        Triple(
                            "fx_tone",
                            if (isZhUi) "滤波与均衡" else "Tone & EQ",
                            listOf("fx_builtin_filter", "fx_builtin_autofilter", "fx_builtin_eq3", "fx_builtin_eq8")
                        ) to p.accentFx,
                        Triple(
                            "fx_dyn",
                            if (isZhUi) "动态与失真" else "Dynamics & Drive",
                            listOf(
                                "fx_builtin_comp",
                                "fx_builtin_gate",
                                "fx_builtin_limiter",
                                "fx_builtin_ott",
                                "fx_builtin_drive",
                                "fx_builtin_vinyl"
                            )
                        ) to p.accentAmber,
                        Triple("fx_mod", if (isZhUi) "调制与律动" else "Modulation", listOf("fx_builtin_chorus", "fx_builtin_phaser", "fx_builtin_flanger", "fx_builtin_tremolo")) to p.accentNeural
                    )
                    val itemById = remember(filteredItems) { filteredItems.associateBy { it.id } }
                    val reverbSubGroups = remember(itemById, p) {
                        listOf(
                            Triple("fx_reverb_grp_hall", DemoProjectFactory.BUILTIN_REVERB_PLUGIN_ID, "fx_builtin_reverb") to p.accentSecondary,
                            Triple("fx_reverb_grp_plate", DemoProjectFactory.BUILTIN_PLATE_REVERB_PLUGIN_ID, "fx_builtin_plate") to p.accentAmber,
                            Triple("fx_reverb_grp_spring", DemoProjectFactory.BUILTIN_SPRING_REVERB_PLUGIN_ID, "fx_builtin_spring") to p.accentLanBridge,
                            Triple("fx_reverb_grp_fdn", DemoProjectFactory.BUILTIN_FDN_REVERB_PLUGIN_ID, "fx_builtin_fdn") to p.accentSynth,
                            Triple("fx_reverb_grp_shimmer", DemoProjectFactory.BUILTIN_SHIMMER_PLUGIN_ID, "fx_builtin_shimmer") to p.accentPluginAap
                        ).mapNotNull { (meta, grpAccent) ->
                            val (subKey, pluginId, defaultId) = meta
                            val defaultItem = itemById[defaultId]
                            val presetItems = ReverbPresetCatalog.presetsForPlugin(pluginId)
                                .mapNotNull { itemById["fx_preset_${it.id}"] }
                            if (defaultItem == null && presetItems.isEmpty()) null
                            else Triple(subKey, defaultItem, presetItems) to grpAccent
                        }
                    }
                    val directSpaceItems = remember(itemById) {
                        listOf("fx_builtin_delay", "fx_builtin_widener").mapNotNull { itemById[it] }
                    }
                    val spaceMemberCount = remember(reverbSubGroups, directSpaceItems) {
                        reverbSubGroups.sumOf { (entry, _) ->
                            val (_, defaultItem, presetItems) = entry
                            (if (defaultItem != null) 1 else 0) + presetItems.size
                        } + directSpaceItems.size
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        fxGroups.forEach { (triple, grpAccent) ->
                            val (gKey, gTitle, ids) = triple
                            val members = ids.mapNotNull { itemById[it] }
                            if (members.isNotEmpty()) {
                                val exp = gKey in expandedGroups
                                item(key = "hdr_$gKey") {
                                    InstrumentLayerGroupHeader(gTitle, "${members.size}", grpAccent, exp, 0, true) {
                                        toggleGroupExpanded(gKey)
                                    }
                                }
                                if (exp) {
                                    items(members, key = { it.id }) { item ->
                                        IndentedResourceItem(
                                            item = item,
                                            indentDp = 10,
                                            barColor = Color(item.accentHex),
                                            userNote = item.resolveUserNote(pluginNotes),
                                            isFavorite = item.id in resourceFavorites,
                                            showCheckbox = selectionMode || item.id in activeCheckedIds,
                                            isChecked = item.id in activeCheckedIds,
                                            isAudioItem = false,
                                            canPreview = false,
                                            isPreviewPlaying = false,
                                            isPreviewLoading = false,
                                            doubleTapAction = doubleTapAction,
                                            onToggleChecked = {
                                                checkedItemIds = if (item.id in checkedItemIds) checkedItemIds - item.id else checkedItemIds + item.id
                                            },
                                            onToggleFavorite = { onToggleFavorite(item.id) },
                                            onChangeColor = { colorPickerTarget = Triple(item.id, item.name, resourceCustomColors[item.id]) },
                                            onTogglePreview = {},
                                            onMoveAudioToFolder = {},
                                            onRenameAudio = {},
                                            onDeleteAudio = {},
                                            onEditNote = { item.resolveNoteKey()?.let { k -> editingNoteTarget = k to item.name } },
                                            onApplyToTrack = { onQuickApplyItem(item) },
                                            onCreateTrackWith = { onCreateTrackWithItem(item) },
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

                        if (spaceMemberCount > 0) {
                            val spaceExpanded = "fx_space" in expandedGroups
                            item(key = "hdr_fx_space") {
                                InstrumentLayerGroupHeader(
                                    title = if (isZhUi) "空间与混响" else "Space & Reverb",
                                    badge = "$spaceMemberCount",
                                    accent = p.accentPluginAap,
                                    expanded = spaceExpanded,
                                    indentLevel = 0,
                                    isRootBank = true,
                                    onToggle = { toggleGroupExpanded("fx_space") }
                                )
                            }
                            if (spaceExpanded) {
                                reverbSubGroups.forEach { (entry, grpAccent) ->
                                    val (subKey, defaultItem, presetItems) = entry
                                    val subExpanded = subKey in expandedGroups
                                    val subTitle = defaultItem?.name ?: presetItems.firstOrNull()?.name.orEmpty()
                                    item(key = "hdr_$subKey") {
                                        InstrumentLayerGroupHeader(
                                            title = subTitle,
                                            badge = "${presetItems.size}",
                                            accent = grpAccent,
                                            expanded = subExpanded,
                                            indentLevel = 1,
                                            isRootBank = false,
                                            onToggle = { toggleGroupExpanded(subKey) }
                                        )
                                    }
                                    if (subExpanded) {
                                        if (defaultItem != null) {
                                            val defaultDisplayItem = defaultItem.copy(
                                                name = "${defaultItem.name} · ${if (isZhUi) "默认" else "Default"}"
                                            )
                                            item(key = "${subKey}_default") {
                                                IndentedResourceItem(
                                                    item = defaultDisplayItem,
                                                    indentDp = 20,
                                                    barColor = Color(defaultItem.accentHex),
                                                    userNote = defaultItem.resolveUserNote(pluginNotes),
                                                    isFavorite = defaultItem.id in resourceFavorites,
                                                    showCheckbox = selectionMode || defaultItem.id in activeCheckedIds,
                                                    isChecked = defaultItem.id in activeCheckedIds,
                                                    isAudioItem = false,
                                                    canPreview = false,
                                                    isPreviewPlaying = false,
                                                    isPreviewLoading = false,
                                                    doubleTapAction = doubleTapAction,
                                                    onToggleChecked = {
                                                        checkedItemIds = if (defaultItem.id in checkedItemIds) checkedItemIds - defaultItem.id else checkedItemIds + defaultItem.id
                                                    },
                                                    onToggleFavorite = { onToggleFavorite(defaultItem.id) },
                                                    onChangeColor = { colorPickerTarget = Triple(defaultItem.id, defaultItem.name, resourceCustomColors[defaultItem.id]) },
                                                    onTogglePreview = {},
                                                    onMoveAudioToFolder = {},
                                                    onRenameAudio = {},
                                                    onDeleteAudio = {},
                                                    onEditNote = { defaultItem.resolveNoteKey()?.let { k -> editingNoteTarget = k to defaultItem.name } },
                                                    onApplyToTrack = { onQuickApplyItem(defaultItem) },
                                                    onCreateTrackWith = { onCreateTrackWithItem(defaultItem) },
                                                    onDragStart = { rootPos ->
                                                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                                        onDragStart(defaultItem, rootPos)
                                                    },
                                                    onDragMove = onDragMove,
                                                    onDragEnd = onDragEnd,
                                                    onDragCancel = onDragCancel
                                                )
                                            }
                                        }
                                        items(presetItems, key = { it.id }) { item ->
                                            IndentedResourceItem(
                                                item = item,
                                                indentDp = 20,
                                                barColor = Color(item.accentHex),
                                                userNote = item.resolveUserNote(pluginNotes),
                                                isFavorite = item.id in resourceFavorites,
                                                showCheckbox = selectionMode || item.id in activeCheckedIds,
                                                isChecked = item.id in activeCheckedIds,
                                                isAudioItem = false,
                                                canPreview = false,
                                                isPreviewPlaying = false,
                                                isPreviewLoading = false,
                                                doubleTapAction = doubleTapAction,
                                                onToggleChecked = {
                                                    checkedItemIds = if (item.id in checkedItemIds) checkedItemIds - item.id else checkedItemIds + item.id
                                                },
                                                onToggleFavorite = { onToggleFavorite(item.id) },
                                                onChangeColor = { colorPickerTarget = Triple(item.id, item.name, resourceCustomColors[item.id]) },
                                                onTogglePreview = {},
                                                onMoveAudioToFolder = {},
                                                onRenameAudio = {},
                                                onDeleteAudio = {},
                                                onEditNote = { item.resolveNoteKey()?.let { k -> editingNoteTarget = k to item.name } },
                                                onApplyToTrack = { onQuickApplyItem(item) },
                                                onCreateTrackWith = { onCreateTrackWithItem(item) },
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
                                items(directSpaceItems, key = { it.id }) { item ->
                                    IndentedResourceItem(
                                        item = item,
                                        indentDp = 10,
                                        barColor = Color(item.accentHex),
                                        userNote = item.resolveUserNote(pluginNotes),
                                        isFavorite = item.id in resourceFavorites,
                                        showCheckbox = selectionMode || item.id in activeCheckedIds,
                                        isChecked = item.id in activeCheckedIds,
                                        isAudioItem = false,
                                        canPreview = false,
                                        isPreviewPlaying = false,
                                        isPreviewLoading = false,
                                        doubleTapAction = doubleTapAction,
                                        onToggleChecked = {
                                            checkedItemIds = if (item.id in checkedItemIds) checkedItemIds - item.id else checkedItemIds + item.id
                                        },
                                        onToggleFavorite = { onToggleFavorite(item.id) },
                                        onChangeColor = { colorPickerTarget = Triple(item.id, item.name, resourceCustomColors[item.id]) },
                                        onTogglePreview = {},
                                        onMoveAudioToFolder = {},
                                        onRenameAudio = {},
                                        onDeleteAudio = {},
                                        onEditNote = { item.resolveNoteKey()?.let { k -> editingNoteTarget = k to item.name } },
                                        onApplyToTrack = { onQuickApplyItem(item) },
                                        onCreateTrackWith = { onCreateTrackWithItem(item) },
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
                } else {
                    FlatResourceList(
                        items = filteredItems,
                        audioFileByPath = audioFileByPath,
                        pluginNotes = pluginNotes,
                        resourceFavorites = resourceFavorites,
                        resourceCustomColors = resourceCustomColors,
                        selectionMode = selectionMode,
                        activeCheckedIds = activeCheckedIds,
                        checkedAudioFiles = checkedAudioFiles,
                        previewPlayingAudioPath = previewPlayingAudioPath,
                        previewPlayingInstrumentId = previewPlayingInstrumentId,
                        previewLoadingInstrumentId = previewLoadingInstrumentId,
                        previewProgress = previewSampleProgress,
                        previewPositionMs = previewSamplePositionMs,
                        previewDurationMs = previewSampleDurationMs,
                        onSeekPreview = onSeekSamplePreview,
                        doubleTapAction = doubleTapAction,
                        onToggleChecked = { id -> checkedItemIds = if (id in checkedItemIds) checkedItemIds - id else checkedItemIds + id },
                        onToggleFavorite = onToggleFavorite,
                        onChangeColor = { item -> colorPickerTarget = Triple(item.id, item.name, resourceCustomColors[item.id]) },
                        onTogglePreviewAudio = onTogglePreviewAudio,
                        onTogglePreviewInstrument = onTogglePreviewInstrument,
                        onMoveAudioToFolder = { f -> moveAudioTargets = setOf(f.name) },
                        onRenameAudio = { f -> renamingAudioFile = f },
                        onDeleteAudioFiles = { list -> onDeleteAudioFiles(list); checkedItemIds = emptySet() },
                        onEditNote = { k, n -> editingNoteTarget = k to n },
                        onQuickApplyItem = onQuickApplyItem,
                        onCreateTrackWithItem = onCreateTrackWithItem,
                        onDragStart = { item, pos -> view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); onDragStart(item, pos) },
                        onDragMove = onDragMove,
                        onDragEnd = onDragEnd,
                        onDragCancel = onDragCancel,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                }
            }

            ResourceCategory.AAP_PLUGINS -> {
                if (filteredItems.isEmpty()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(s.browserEmptyCategory, color = p.textMuted, fontSize = 11.sp)
                    }
                } else if (searchQuery.isBlank() && !favoritesOnly) {
                    val clapItems = filteredItems.filter { it.clapPlugin != null }
                    val aapItems = filteredItems.filter { it.aapPlugin != null }
                    val lanItems = filteredItems.filter { it.lanPlugin != null }
                    val aapGroupedByPkg = remember(aapItems, aapAppLabelByPackage) {
                        aapItems
                            .groupBy { it.aapPlugin?.packageName?.trim()?.ifBlank { "unknown" } ?: "unknown" }
                            .entries
                            .map { (pkg, items) ->
                                val label = aapAppLabelByPackage[pkg]?.takeIf { it.isNotBlank() } ?: pkg
                                Triple(pkg, label, items)
                            }
                            .sortedBy { it.second.lowercase() }
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        fun LazyListScope.renderPluginItems(list: List<ResourceItem>, indentDp: Int) {
                            items(list, key = { it.id }) { item ->
                                IndentedResourceItem(
                                    item = item,
                                    indentDp = indentDp,
                                    barColor = Color(item.accentHex),
                                    userNote = item.resolveUserNote(pluginNotes),
                                    isFavorite = item.id in resourceFavorites,
                                    showCheckbox = selectionMode || item.id in activeCheckedIds,
                                    isChecked = item.id in activeCheckedIds,
                                    isAudioItem = false,
                                    canPreview = false,
                                    isPreviewPlaying = false,
                                    isPreviewLoading = false,
                                    doubleTapAction = doubleTapAction,
                                    onToggleChecked = {
                                        checkedItemIds = if (item.id in checkedItemIds) checkedItemIds - item.id else checkedItemIds + item.id
                                    },
                                    onToggleFavorite = { onToggleFavorite(item.id) },
                                    onChangeColor = { colorPickerTarget = Triple(item.id, item.name, resourceCustomColors[item.id]) },
                                    onTogglePreview = {},
                                    onMoveAudioToFolder = {},
                                    onRenameAudio = {},
                                    onDeleteAudio = {},
                                    onEditNote = { item.resolveNoteKey()?.let { k -> editingNoteTarget = k to item.name } },
                                    onApplyToTrack = { onQuickApplyItem(item) },
                                    onCreateTrackWith = { onCreateTrackWithItem(item) },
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

                        // 1. CLAP v1.2 Folder
                        if (clapItems.isNotEmpty()) {
                            val exp = "plug_clap" in expandedGroups
                            item(key = "hdr_plug_clap") {
                                InstrumentLayerGroupHeader("CLAP v1.2", "${clapItems.size}", p.accentPluginClap, exp, 0, true) {
                                    toggleGroupExpanded("plug_clap")
                                }
                            }
                            if (exp) renderPluginItems(clapItems, indentDp = 10)
                        }

                        // 2. AAP v0.12 Folder -> Grouped by Source APP / APK Package Name
                        if (aapItems.isNotEmpty()) {
                            val aapExp = "plug_aap" in expandedGroups
                            item(key = "hdr_plug_aap") {
                                InstrumentLayerGroupHeader("AAP v0.12", "${aapItems.size}", p.accentPluginAap, aapExp, 0, true) {
                                    toggleGroupExpanded("plug_aap")
                                }
                            }
                            if (aapExp) {
                                aapGroupedByPkg.forEach { (pkg, appLabel, pkgItems) ->
                                    val subKey = "plug_aap_pkg_$pkg"
                                    val subExp = subKey in expandedGroups
                                    item(key = "hdr_$subKey") {
                                        InstrumentLayerGroupHeader(
                                            title = appLabel,
                                            badge = "${pkgItems.size}",
                                            accent = p.accentPluginAap.copy(alpha = 0.85f),
                                            expanded = subExp,
                                            indentLevel = 1,
                                            isRootBank = false
                                        ) {
                                            toggleGroupExpanded(subKey)
                                        }
                                    }
                                    if (subExp) renderPluginItems(pkgItems, indentDp = 20)
                                }
                            }
                        }

                        // 3. PC Bridge Folder
                        if (lanItems.isNotEmpty()) {
                            val exp = "plug_lan" in expandedGroups
                            item(key = "hdr_plug_lan") {
                                InstrumentLayerGroupHeader(
                                    if (isZhUi) "PC 桥接插件" else "PC Bridge",
                                    "${lanItems.size}",
                                    p.accentLanBridge,
                                    exp,
                                    0,
                                    true
                                ) {
                                    toggleGroupExpanded("plug_lan")
                                }
                            }
                            if (exp) renderPluginItems(lanItems, indentDp = 10)
                        }
                    }
                } else {
                    FlatResourceList(
                        items = filteredItems,
                        audioFileByPath = audioFileByPath,
                        pluginNotes = pluginNotes,
                        resourceFavorites = resourceFavorites,
                        resourceCustomColors = resourceCustomColors,
                        selectionMode = selectionMode,
                        activeCheckedIds = activeCheckedIds,
                        checkedAudioFiles = checkedAudioFiles,
                        previewPlayingAudioPath = previewPlayingAudioPath,
                        previewPlayingInstrumentId = previewPlayingInstrumentId,
                        previewLoadingInstrumentId = previewLoadingInstrumentId,
                        previewProgress = previewSampleProgress,
                        previewPositionMs = previewSamplePositionMs,
                        previewDurationMs = previewSampleDurationMs,
                        onSeekPreview = onSeekSamplePreview,
                        doubleTapAction = doubleTapAction,
                        onToggleChecked = { id -> checkedItemIds = if (id in checkedItemIds) checkedItemIds - id else checkedItemIds + id },
                        onToggleFavorite = onToggleFavorite,
                        onChangeColor = { item -> colorPickerTarget = Triple(item.id, item.name, resourceCustomColors[item.id]) },
                        onTogglePreviewAudio = onTogglePreviewAudio,
                        onTogglePreviewInstrument = onTogglePreviewInstrument,
                        onMoveAudioToFolder = { f -> moveAudioTargets = setOf(f.name) },
                        onRenameAudio = { f -> renamingAudioFile = f },
                        onDeleteAudioFiles = { list -> onDeleteAudioFiles(list); checkedItemIds = emptySet() },
                        onEditNote = { k, n -> editingNoteTarget = k to n },
                        onQuickApplyItem = onQuickApplyItem,
                        onCreateTrackWithItem = onCreateTrackWithItem,
                        onDragStart = { item, pos -> view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); onDragStart(item, pos) },
                        onDragMove = onDragMove,
                        onDragEnd = onDragEnd,
                        onDragCancel = onDragCancel,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                }
            }

            ResourceCategory.AUDIO_SAMPLES -> {
                val isDraggingAudio = draggingAudioNames.isNotEmpty() && draggingAudioDist > 16f
                if (filteredItems.isEmpty() && (favoritesOnly || searchQuery.isNotBlank() || audioFolders.isEmpty())) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(s.browserEmptyCategory, color = p.textMuted, fontSize = 11.sp)
                    }
                } else if (favoritesOnly || searchQuery.isNotBlank() || audioFolders.isEmpty()) {
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (isDraggingAudio && draggingAudioHasFolder) {
                            LibraryRootDropStrip(
                                isHovered = hoveringAudioRootDrop,
                                onBoundsInRoot = { audioRootDropBounds = it },
                                onDisposeBounds = { audioRootDropBounds = null }
                            )
                        }
                        FlatResourceList(
                            items = filteredItems,
                            audioFileByPath = audioFileByPath,
                            pluginNotes = pluginNotes,
                            resourceFavorites = resourceFavorites,
                            resourceCustomColors = resourceCustomColors,
                            selectionMode = selectionMode,
                            activeCheckedIds = activeCheckedIds,
                            checkedAudioFiles = checkedAudioFiles,
                            previewPlayingAudioPath = previewPlayingAudioPath,
                            previewPlayingInstrumentId = previewPlayingInstrumentId,
                            previewLoadingInstrumentId = previewLoadingInstrumentId,
                            previewProgress = previewSampleProgress,
                            previewPositionMs = previewSamplePositionMs,
                            previewDurationMs = previewSampleDurationMs,
                            onSeekPreview = onSeekSamplePreview,
                            doubleTapAction = doubleTapAction,
                            onToggleChecked = { id -> checkedItemIds = if (id in checkedItemIds) checkedItemIds - id else checkedItemIds + id },
                            onToggleFavorite = onToggleFavorite,
                            onChangeColor = { item -> colorPickerTarget = Triple(item.id, item.name, resourceCustomColors[item.id]) },
                            onTogglePreviewAudio = onTogglePreviewAudio,
                            onTogglePreviewInstrument = onTogglePreviewInstrument,
                            onMoveAudioToFolder = { f -> moveAudioTargets = setOf(f.name) },
                            onRenameAudio = { f -> renamingAudioFile = f },
                            onDeleteAudioFiles = { list -> onDeleteAudioFiles(list); checkedItemIds = emptySet() },
                            onEditNote = { k, n -> editingNoteTarget = k to n },
                            onQuickApplyItem = onQuickApplyItem,
                            onCreateTrackWithItem = onCreateTrackWithItem,
                            onDragStart = { item, pos ->
                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                handleAudioDragStart(item, pos)
                            },
                            onDragMove = { delta -> handleAudioDragMove(delta) },
                            onDragEnd = { handleAudioDragEnd() },
                            onDragCancel = { handleAudioDragCancel() },
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (isDraggingAudio && draggingAudioHasFolder) {
                            LibraryRootDropStrip(
                                isHovered = hoveringAudioRootDrop,
                                onBoundsInRoot = { audioRootDropBounds = it },
                                onDisposeBounds = { audioRootDropBounds = null }
                            )
                        }
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            fun emitAudioFolderNode(folder: ProjectFolder, depth: Int) {
                                val childFolders = audioFolders.filter { it.parentId == folder.id }
                                val childItems = filteredItems.filter { item ->
                                    val fname = item.audioFilePath?.let { File(it).name } ?: ""
                                    audioFolderAssignments[fname] == folder.id
                                }
                                val expKey = "afld_${folder.id}"
                                val isExpanded = expKey in expandedGroups
                                item(key = "hdr_$expKey") {
                                    DisposableEffect(folder.id) {
                                        onDispose { audioFolderBounds.remove(folder.id) }
                                    }
                                    UserFolderTreeHeader(
                                        folder = folder,
                                        count = childItems.size + childFolders.size,
                                        depth = depth,
                                        expanded = isExpanded,
                                        isDropHover = isDraggingAudio && hoveredAudioFolderId == folder.id,
                                        onBoundsInRoot = { rect -> audioFolderBounds[folder.id] = rect },
                                        onToggle = { toggleGroupExpanded(expKey) },
                                        onCreateSubfolder = { createFolderDialogTarget = false to folder.id },
                                        onRename = { renameFolderTarget = false to folder },
                                        onChangeColor = { colorPickerTarget = Triple("afld:${folder.id}", folder.name, folder.colorHex) },
                                        onDelete = { onDeleteAudioFolder(folder.id) }
                                    )
                                }
                                if (isExpanded) {
                                    childFolders.forEach { sub -> emitAudioFolderNode(sub, (depth + 1).coerceAtMost(4)) }
                                    items(childItems, key = { "af_${folder.id}_${it.id}" }) { item ->
                                        val audioFile = item.audioFilePath?.let(audioFileByPath::get)
                                        IndentedResourceItem(
                                            item = item,
                                            indentDp = ((depth + 1) * 10),
                                            barColor = Color(item.accentHex),
                                            userNote = null,
                                            isFavorite = item.id in resourceFavorites,
                                            showCheckbox = selectionMode || item.id in activeCheckedIds,
                                            isChecked = item.id in activeCheckedIds,
                                            isAudioItem = audioFile != null,
                                            canPreview = audioFile != null,
                                            isPreviewPlaying = audioFile != null && previewPlayingAudioPath == audioFile.absolutePath,
                                            isPreviewLoading = false,
                                            previewProgress = previewSampleProgress,
                                            previewPositionMs = previewSamplePositionMs,
                                            previewDurationMs = previewSampleDurationMs,
                                            onSeekPreview = onSeekSamplePreview,
                                            doubleTapAction = doubleTapAction,
                                            onToggleChecked = {
                                                checkedItemIds = if (item.id in checkedItemIds) checkedItemIds - item.id else checkedItemIds + item.id
                                            },
                                            onToggleFavorite = { onToggleFavorite(item.id) },
                                            onChangeColor = { colorPickerTarget = Triple(item.id, item.name, resourceCustomColors[item.id]) },
                                            onTogglePreview = { audioFile?.let(onTogglePreviewAudio) },
                                            onMoveAudioToFolder = { audioFile?.let { moveAudioTargets = setOf(it.name) } },
                                            onRenameAudio = { audioFile?.let { renamingAudioFile = it } },
                                            onDeleteAudio = {
                                                if (audioFile != null) {
                                                    val targets = if (item.id in activeCheckedIds && checkedAudioFiles.size > 1) checkedAudioFiles else listOf(audioFile)
                                                    onDeleteAudioFiles(targets)
                                                    checkedItemIds = checkedItemIds - item.id
                                                }
                                            },
                                            onEditNote = {},
                                            onApplyToTrack = { onQuickApplyItem(item) },
                                            onCreateTrackWith = { onCreateTrackWithItem(item) },
                                            onDragStart = { rootPos ->
                                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                                handleAudioDragStart(item, rootPos)
                                            },
                                            onDragMove = { delta -> handleAudioDragMove(delta) },
                                            onDragEnd = { handleAudioDragEnd() },
                                            onDragCancel = { handleAudioDragCancel() }
                                        )
                                    }
                                }
                            }
                            val rootAudioFolders = audioFolders.filter { it.parentId == null || it.parentId !in validAudioFolderIds }
                            rootAudioFolders.forEach { fld -> emitAudioFolderNode(fld, 0) }
                            val unfiledAudio = filteredItems.filter { item ->
                                val fname = item.audioFilePath?.let { File(it).name } ?: ""
                                val assigned = audioFolderAssignments[fname]
                                assigned == null || assigned !in validAudioFolderIds
                            }
                            items(unfiledAudio, key = { "af_root_${it.id}" }) { item ->
                                val audioFile = item.audioFilePath?.let(audioFileByPath::get)
                                ResourceDraggableRow(
                                    item = item,
                                    userNote = null,
                                    canEditNote = false,
                                    isFavorite = item.id in resourceFavorites,
                                    showCheckbox = selectionMode || item.id in activeCheckedIds,
                                    isAudioItem = audioFile != null,
                                    canPreview = audioFile != null,
                                    isChecked = item.id in activeCheckedIds,
                                    isPreviewPlaying = audioFile != null && previewPlayingAudioPath == audioFile.absolutePath,
                                    isPreviewLoading = false,
                                    previewProgress = previewSampleProgress,
                                    previewPositionMs = previewSamplePositionMs,
                                    previewDurationMs = previewSampleDurationMs,
                                    onSeekPreview = onSeekSamplePreview,
                                    doubleTapAction = doubleTapAction,
                                    onToggleChecked = {
                                        checkedItemIds = if (item.id in checkedItemIds) checkedItemIds - item.id else checkedItemIds + item.id
                                    },
                                    onToggleFavorite = { onToggleFavorite(item.id) },
                                    onChangeColor = { colorPickerTarget = Triple(item.id, item.name, resourceCustomColors[item.id]) },
                                    onTogglePreview = { audioFile?.let(onTogglePreviewAudio) },
                                    onMoveAudioToFolder = { audioFile?.let { moveAudioTargets = setOf(it.name) } },
                                    onRenameAudio = { audioFile?.let { renamingAudioFile = it } },
                                    onDeleteAudio = {
                                        if (audioFile != null) {
                                            val targets = if (item.id in activeCheckedIds && checkedAudioFiles.size > 1) checkedAudioFiles else listOf(audioFile)
                                            onDeleteAudioFiles(targets)
                                            checkedItemIds = checkedItemIds - item.id
                                        }
                                    },
                                    onEditNote = {},
                                    onApplyToTrack = { onQuickApplyItem(item) },
                                    onCreateTrackWith = { onCreateTrackWithItem(item) },
                                    onDragStart = { rootPos ->
                                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                        handleAudioDragStart(item, rootPos)
                                    },
                                    onDragMove = { delta -> handleAudioDragMove(delta) },
                                    onDragEnd = { handleAudioDragEnd() },
                                    onDragCancel = { handleAudioDragCancel() }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Floating drag chip overlay when dragging projects into/out of folders
    if (draggingProjectFiles.isNotEmpty() && draggingProjectDist > 16f) {
        val chipOffset = IntOffset(
            x = (draggingProjectRootPos.x - panelRootOrigin.x - 16f).roundToInt(),
            y = (draggingProjectRootPos.y - panelRootOrigin.y - 36f).roundToInt()
        )
        val chipShape = StudioRoundedShape(10.dp)
        val activeDropTarget = hoveredProjectFolderId != null || hoveringProjectRootDrop
        Row(
            modifier = Modifier
                .offset { chipOffset }
                .shadow(10.dp, chipShape)
                .clip(chipShape)
                .background(if (activeDropTarget) p.accentPrimary else p.bgElevated.copy(alpha = 0.96f))
                .border(1.dp, if (activeDropTarget) p.onAccent.copy(alpha = 0.45f) else p.accentPrimary.copy(alpha = 0.65f), chipShape)
                .padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = if (hoveringProjectRootDrop) Icons.Default.DriveFolderUpload else Icons.Default.DriveFileMove,
                contentDescription = null,
                tint = if (activeDropTarget) p.onAccent else p.accentPrimary,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = draggingProjectLabel,
                color = if (activeDropTarget) p.onAccent else p.textPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 160.dp)
            )
        }
    }
    }

    // ==================== DIALOGS ====================

    // Create Folder / Subfolder Dialog
    createFolderDialogTarget?.let { (isProjectFld, parentId) ->
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { createFolderDialogTarget = null },
            containerColor = p.bgElevated,
            shape = StudioRoundedShape(20.dp),
            title = { Text(s.libraryNewFolder, color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text(s.homeFolderNameHint, color = p.textMuted, fontSize = 12.sp) },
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
            dismissButton = { TextButton(onClick = { createFolderDialogTarget = null }) { Text(s.cancel, color = p.textSecondary) } },
            confirmButton = {
                TextButton(onClick = {
                    val clean = name.trim()
                    if (clean.isNotEmpty()) {
                        if (isProjectFld) onCreateProjectFolder(clean, parentId) else onCreateAudioFolder(clean, parentId)
                        if (parentId != null) {
                            expandedGroups = expandedGroups + (if (isProjectFld) "pfld_$parentId" else "afld_$parentId")
                        }
                    }
                    createFolderDialogTarget = null
                }) { Text(s.confirm, color = p.accentPrimary, fontWeight = FontWeight.Bold) }
            }
        )
    }

    // Rename Folder Dialog
    renameFolderTarget?.let { (isProjectFld, folder) ->
        var name by remember(folder) { mutableStateOf(folder.name) }
        AlertDialog(
            onDismissRequest = { renameFolderTarget = null },
            containerColor = p.bgElevated,
            shape = StudioRoundedShape(20.dp),
            title = { Text(s.menuRename, color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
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
            dismissButton = { TextButton(onClick = { renameFolderTarget = null }) { Text(s.cancel, color = p.textSecondary) } },
            confirmButton = {
                TextButton(onClick = {
                    val clean = name.trim()
                    if (clean.isNotEmpty()) {
                        if (isProjectFld) onRenameProjectFolder(folder.id, clean) else onRenameAudioFolder(folder.id, clean)
                    }
                    renameFolderTarget = null
                }) { Text(s.confirm, color = p.accentPrimary, fontWeight = FontWeight.Bold) }
            }
        )
    }

    // Rename Project Dialog
    renamingProject?.let { targetMeta ->
        var name by remember(targetMeta) { mutableStateOf(targetMeta.projectName) }
        AlertDialog(
            onDismissRequest = { renamingProject = null },
            containerColor = p.bgElevated,
            shape = StudioRoundedShape(20.dp),
            title = { Text(s.homeRenameProject, color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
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
            dismissButton = { TextButton(onClick = { renamingProject = null }) { Text(s.cancel, color = p.textSecondary) } },
            confirmButton = {
                TextButton(onClick = {
                    val clean = name.trim()
                    if (clean.isNotEmpty()) onRenameProject(targetMeta, clean)
                    renamingProject = null
                }) { Text(s.confirm, color = p.accentPrimary, fontWeight = FontWeight.Bold) }
            }
        )
    }

    // Rename Audio File Dialog
    renamingAudioFile?.let { targetFile ->
        var name by remember(targetFile) { mutableStateOf(targetFile.nameWithoutExtension) }
        AlertDialog(
            onDismissRequest = { renamingAudioFile = null },
            containerColor = p.bgElevated,
            shape = StudioRoundedShape(20.dp),
            title = { Text(s.browserRenameAudio, color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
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

    // Move Projects to Folder Dialog
    if (moveProjectTargets.isNotEmpty()) {
        FolderPickerDialog(
            title = s.libraryMoveToFolder,
            folders = projectFolders,
            onSelect = { folderId ->
                onMoveProjectsToFolder(moveProjectTargets, folderId)
                moveProjectTargets = emptySet()
                checkedProjectFiles = emptySet()
            },
            onDismiss = { moveProjectTargets = emptySet() }
        )
    }

    // Move Audio to Folder Dialog
    if (moveAudioTargets.isNotEmpty()) {
        FolderPickerDialog(
            title = s.libraryMoveToFolder,
            folders = audioFolders,
            onSelect = { folderId ->
                onMoveAudioToFolder(moveAudioTargets, folderId)
                moveAudioTargets = emptySet()
                checkedItemIds = emptySet()
            },
            onDismiss = { moveAudioTargets = emptySet() }
        )
    }

    // Per-Resource / Folder Custom Color Picker Dialog
    colorPickerTarget?.let { (targetKey, targetTitle, currentColor) ->
        AlertDialog(
            onDismissRequest = { colorPickerTarget = null },
            containerColor = p.bgElevated,
            shape = StudioRoundedShape(20.dp),
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(s.libraryChangeColor, color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(targetTitle, color = p.textMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LIBRARY_COLOR_SWATCHES.chunked(6).forEach { rowColors ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            rowColors.forEach { hex ->
                                val selected = currentColor == hex
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(Color(hex))
                                        .border(
                                            width = if (selected) 2.5.dp else 1.dp,
                                            color = if (selected) p.textPrimary else Color.White.copy(alpha = 0.25f),
                                            shape = CircleShape
                                        )
                                        .clickable {
                                            when {
                                                targetKey.startsWith("pfld:") -> onUpdateProjectFolderColor(targetKey.removePrefix("pfld:"), hex)
                                                targetKey.startsWith("afld:") -> onUpdateAudioFolderColor(targetKey.removePrefix("afld:"), hex)
                                                else -> onSetResourceColor(targetKey, hex)
                                            }
                                            colorPickerTarget = null
                                        }
                                )
                            }
                        }
                    }
                }
            },
            dismissButton = {
                if (!targetKey.startsWith("pfld:") && !targetKey.startsWith("afld:")) {
                    TextButton(onClick = {
                        onSetResourceColor(targetKey, null)
                        colorPickerTarget = null
                    }) {
                        Text(if (isZhUi) "恢复默认" else "Reset", color = p.textSecondary)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { colorPickerTarget = null }) {
                    Text(s.close, color = p.accentPrimary)
                }
            }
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

@Composable
private fun FolderPickerDialog(
    title: String,
    folders: List<ProjectFolder>,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val byId = remember(folders) { folders.associateBy { it.id } }
    fun folderBreadcrumb(f: ProjectFolder): String {
        val parts = mutableListOf(f.name)
        var cur = f.parentId
        var guard = 0
        while (cur != null && guard++ < 8) {
            val parent = byId[cur] ?: break
            parts.add(0, parent.name)
            cur = parent.parentId
        }
        return parts.joinToString(" / ")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.bgElevated,
        shape = StudioRoundedShape(20.dp),
        title = { Text(title, color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(StudioRoundedShape(10.dp))
                        .background(p.bgPanel)
                        .clickable { onSelect(null) }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.DriveFolderUpload, null, tint = p.textSecondary, modifier = Modifier.size(15.dp))
                    Text(s.homeMoveOutFolder, color = p.textSecondary, fontSize = 12.sp)
                }
                folders.forEach { fld ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(StudioRoundedShape(10.dp))
                            .background(p.bgPanel)
                            .clickable { onSelect(fld.id) }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Folder, null, tint = Color(fld.colorHex), modifier = Modifier.size(15.dp))
                        Text(folderBreadcrumb(fld), color = p.textPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(s.close, color = p.textSecondary) } }
    )
}

@Composable
private fun LibraryRootDropStrip(
    isHovered: Boolean,
    onBoundsInRoot: (Rect) -> Unit,
    onDisposeBounds: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(10.dp)
    DisposableEffect(Unit) {
        onDispose { onDisposeBounds() }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords -> onBoundsInRoot(coords.boundsInRoot()) }
            .clip(shape)
            .background(if (isHovered) p.accentPrimary.copy(alpha = 0.28f) else p.bgSurface.copy(alpha = 0.90f))
            .border(
                width = if (isHovered) 1.5.dp else 1.dp,
                color = if (isHovered) p.accentPrimary else p.accentPrimary.copy(alpha = 0.45f),
                shape = shape
            )
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.Default.DriveFolderUpload,
            contentDescription = null,
            tint = if (isHovered) p.accentPrimary else p.textSecondary,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = s.homeMoveOutFolder,
            color = if (isHovered) p.accentPrimary else p.textSecondary,
            fontSize = 10.sp,
            fontWeight = if (isHovered) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun LibraryPreviewScrubberRow(
    previewProgress: Float,
    previewPositionMs: Int,
    previewDurationMs: Int,
    onSeekPreview: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = formatPreviewMs(previewPositionMs),
            color = p.accentPlay,
            fontSize = 8.5.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1
        )
        StudioHorizontalSlider(
            value = previewProgress,
            valueRange = 0f..1f,
            accentColor = p.accentPlay,
            onValueChange = onSeekPreview,
            trackHeight = 3.5.dp,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = formatPreviewMs(previewDurationMs),
            color = p.textMuted,
            fontSize = 8.5.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1
        )
    }
}

@Composable
private fun UserFolderTreeHeader(
    folder: ProjectFolder,
    count: Int,
    depth: Int,
    expanded: Boolean,
    isDropHover: Boolean = false,
    onBoundsInRoot: (Rect) -> Unit = {},
    onToggle: () -> Unit,
    onCreateSubfolder: () -> Unit,
    onRename: () -> Unit,
    onChangeColor: () -> Unit,
    onDelete: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val accent = Color(folder.colorHex)
    var menuOpen by remember { mutableStateOf(false) }
    val shape = StudioRoundedShape(10.dp)

    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = (depth * 10).dp)
                .onGloballyPositioned { coords -> onBoundsInRoot(coords.boundsInRoot()) }
                .clip(shape)
                .background(if (isDropHover) accent.copy(alpha = 0.30f) else accent.copy(alpha = 0.14f))
                .border(
                    width = if (isDropHover) 1.5.dp else 0.dp,
                    color = if (isDropHover) p.accentPrimary else Color.Transparent,
                    shape = shape
                )
                .clickable { onToggle() }
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandMore else Icons.Default.ChevronRight,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(14.dp)
            )
            Icon(
                imageVector = if (expanded) Icons.Default.FolderOpen else Icons.Default.Folder,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = folder.name,
                color = p.textPrimary,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "$count",
                color = accent,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
            )
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = null,
                tint = p.textMuted,
                modifier = Modifier
                    .size(15.dp)
                    .clickable { menuOpen = true }
            )
        }
        StudioDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(s.libraryNewFolder, color = p.textPrimary, fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Default.CreateNewFolder, null, tint = p.accentPrimary, modifier = Modifier.size(15.dp)) },
                onClick = { menuOpen = false; onCreateSubfolder() }
            )
            DropdownMenuItem(
                text = { Text(s.menuRename, color = p.textPrimary, fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, null, tint = p.textSecondary, modifier = Modifier.size(15.dp)) },
                onClick = { menuOpen = false; onRename() }
            )
            DropdownMenuItem(
                text = { Text(s.libraryChangeColor, color = p.textPrimary, fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Default.Palette, null, tint = accent, modifier = Modifier.size(15.dp)) },
                onClick = { menuOpen = false; onChangeColor() }
            )
            HorizontalDivider(color = p.borderHairline)
            DropdownMenuItem(
                text = { Text(s.menuDelete, color = p.accentArm, fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Default.DeleteOutline, null, tint = p.accentArm, modifier = Modifier.size(15.dp)) },
                onClick = { menuOpen = false; onDelete() }
            )
        }
    }
}

@Composable
private fun LibraryProjectRow(
    meta: SavedProjectMeta,
    isCurrentProject: Boolean,
    accentHex: Long,
    isFavorite: Boolean,
    showCheckbox: Boolean,
    isChecked: Boolean,
    isPreviewPlaying: Boolean,
    isPreviewLoading: Boolean,
    previewProgress: Float = 0f,
    previewPositionMs: Int = 0,
    previewDurationMs: Int = 0,
    onSeekPreview: (Float) -> Unit = {},
    isBeingDragged: Boolean = false,
    onLongPressDragStart: (Offset) -> Unit = {},
    onLongPressDragDelta: (Offset) -> Unit = {},
    onLongPressDragEnd: () -> Unit = {},
    onLongPressDragCancel: () -> Unit = {},
    onToggleChecked: () -> Unit,
    onToggleFavorite: () -> Unit,
    onChangeColor: () -> Unit,
    onTogglePreview: () -> Unit,
    onOpen: () -> Unit,
    onMoveToFolder: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val view = LocalView.current
    val accent = Color(accentHex)
    var menuOpen by remember { mutableStateOf(false) }
    var rowRootPos by remember { mutableStateOf(Offset.Zero) }
    val openCb by rememberUpdatedState(onOpen)
    val dragStartCb by rememberUpdatedState(onLongPressDragStart)
    val dragDeltaCb by rememberUpdatedState(onLongPressDragDelta)
    val dragEndCb by rememberUpdatedState(onLongPressDragEnd)
    val dragCancelCb by rememberUpdatedState(onLongPressDragCancel)

    Box {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (isBeingDragged) 0.45f else 1f)
                .clip(StudioRoundedShape(11.dp))
                .background(
                    when {
                        isPreviewPlaying -> p.accentPlay.copy(alpha = 0.16f)
                        isChecked -> p.accentPrimary.copy(alpha = 0.16f)
                        isCurrentProject -> accent.copy(alpha = 0.13f)
                        else -> p.bgCanvas
                    }
                )
                .border(
                    width = if (isCurrentProject) 0.8.dp else 0.dp,
                    color = if (isCurrentProject) accent.copy(alpha = 0.55f) else Color.Transparent,
                    shape = StudioRoundedShape(11.dp)
                )
                .pointerInput(meta.fileName) {
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            if (ev.type == PointerEventType.Press && ev.buttons.isSecondaryPressed) {
                                ev.changes.forEach { it.consume() }
                                menuOpen = true
                            }
                        }
                    }
                }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { coords -> rowRootPos = coords.positionInRoot() }
                    .pointerInput(meta.fileName) {
                        detectTapGestures(onDoubleTap = { openCb() })
                    }
                    .pointerInput(meta.fileName) {
                        var localDist = 0f
                        var lastRootPos = Offset.Zero
                        detectDragGesturesAfterLongPress(
                            onDragStart = { localOffset ->
                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                localDist = 0f
                                lastRootPos = rowRootPos + localOffset
                                dragStartCb(lastRootPos)
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val curRootPos = rowRootPos + change.position
                                val delta = curRootPos - lastRootPos
                                lastRootPos = curRootPos
                                localDist += abs(delta.x) + abs(delta.y)
                                dragDeltaCb(delta)
                            },
                            onDragEnd = {
                                if (localDist < 18f) {
                                    dragCancelCb()
                                    menuOpen = true
                                } else {
                                    dragEndCb()
                                }
                            },
                            onDragCancel = { dragCancelCb() }
                        )
                    }
                    .padding(
                        start = 8.dp,
                        end = 8.dp,
                        top = 7.dp,
                        bottom = if (isPreviewPlaying) 3.dp else 7.dp
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (showCheckbox) {
                    StudioCheckBadge(checked = isChecked, accentColor = accent, size = 15.dp, onToggle = onToggleChecked)
                } else {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(24.dp)
                            .clip(CircleShape)
                            .background(accent)
                    )
                }

                // Preview Play / Stop Button
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (isPreviewPlaying) p.accentPlay else accent.copy(alpha = 0.18f))
                        .clickable { onTogglePreview() },
                    contentAlignment = Alignment.Center
                ) {
                    if (isPreviewLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.6.dp, color = accent)
                    } else {
                        Icon(
                            imageVector = if (isPreviewPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = if (isPreviewPlaying) p.onAccent else accent,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = meta.projectName,
                        color = if (isPreviewPlaying) p.accentPlay else p.textPrimary,
                        fontSize = 11.sp,
                        fontWeight = if (isCurrentProject || isPreviewPlaying) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${meta.bpm.toInt()} BPM · ${s.homeTracksClips(meta.trackCount, meta.clipCount)}",
                        color = p.textMuted,
                        fontSize = 8.8.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Favorite Star
                Icon(
                    imageVector = if (isFavorite) Icons.Default.Star else Icons.Default.StarOutline,
                    contentDescription = null,
                    tint = if (isFavorite) p.accentFavorite else p.textMuted.copy(alpha = 0.45f),
                    modifier = Modifier
                        .size(15.dp)
                        .clickable { onToggleFavorite() }
                )

                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = null,
                    tint = p.textMuted.copy(alpha = 0.6f),
                    modifier = Modifier
                        .size(14.dp)
                        .clickable { menuOpen = true }
                )
            }

            if (isPreviewPlaying) {
                LibraryPreviewScrubberRow(
                    previewProgress = previewProgress,
                    previewPositionMs = previewPositionMs,
                    previewDurationMs = previewDurationMs,
                    onSeekPreview = onSeekPreview,
                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 5.dp)
                )
            }
        }

        StudioDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(s.homeOpen, color = p.accentPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                leadingIcon = { Icon(Icons.Default.FolderOpen, null, tint = p.accentPrimary, modifier = Modifier.size(15.dp)) },
                onClick = { menuOpen = false; onOpen() }
            )
            DropdownMenuItem(
                text = { Text(if (isPreviewPlaying) s.browserPreviewStop else s.browserPreviewPlay, color = p.accentPlay, fontSize = 12.sp) },
                leadingIcon = { Icon(if (isPreviewPlaying) Icons.Default.Stop else Icons.Default.VolumeUp, null, tint = p.accentPlay, modifier = Modifier.size(15.dp)) },
                onClick = { menuOpen = false; onTogglePreview() }
            )
            DropdownMenuItem(
                text = { Text(s.libraryChangeColor, color = p.textPrimary, fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Default.Palette, null, tint = accent, modifier = Modifier.size(15.dp)) },
                onClick = { menuOpen = false; onChangeColor() }
            )
            DropdownMenuItem(
                text = { Text(s.libraryMoveToFolder, color = p.textPrimary, fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Default.DriveFileMove, null, tint = p.textSecondary, modifier = Modifier.size(15.dp)) },
                onClick = { menuOpen = false; onMoveToFolder() }
            )
            DropdownMenuItem(
                text = { Text(s.homeRenameProject, color = p.textPrimary, fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, null, tint = p.textSecondary, modifier = Modifier.size(15.dp)) },
                onClick = { menuOpen = false; onRename() }
            )
            DropdownMenuItem(
                text = { Text(s.menuDuplicate, color = p.textPrimary, fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Default.ContentCopy, null, tint = p.textSecondary, modifier = Modifier.size(15.dp)) },
                onClick = { menuOpen = false; onDuplicate() }
            )
            DropdownMenuItem(
                text = { Text(s.exportTitle, color = p.textPrimary, fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Default.FileDownload, null, tint = p.textSecondary, modifier = Modifier.size(15.dp)) },
                onClick = { menuOpen = false; onExport() }
            )
            HorizontalDivider(color = p.borderHairline)
            DropdownMenuItem(
                text = { Text(s.menuDelete, color = p.accentArm, fontSize = 12.sp, fontWeight = FontWeight.Medium) },
                leadingIcon = { Icon(Icons.Default.DeleteOutline, null, tint = p.accentArm, modifier = Modifier.size(15.dp)) },
                onClick = { menuOpen = false; onDelete() }
            )
        }
    }
}

@Composable
private fun FlatResourceList(
    items: List<ResourceItem>,
    audioFileByPath: Map<String, File>,
    pluginNotes: Map<String, String>,
    resourceFavorites: Set<String>,
    resourceCustomColors: Map<String, Long>,
    selectionMode: Boolean,
    activeCheckedIds: Set<String>,
    checkedAudioFiles: List<File>,
    previewPlayingAudioPath: String?,
    previewPlayingInstrumentId: String?,
    previewLoadingInstrumentId: String?,
    previewProgress: Float = 0f,
    previewPositionMs: Int = 0,
    previewDurationMs: Int = 0,
    onSeekPreview: (Float) -> Unit = {},
    doubleTapAction: ClipDoubleTapAction,
    onToggleChecked: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onChangeColor: (ResourceItem) -> Unit,
    onTogglePreviewAudio: (File) -> Unit,
    onTogglePreviewInstrument: (ResourceItem) -> Unit,
    onMoveAudioToFolder: (File) -> Unit,
    onRenameAudio: (File) -> Unit,
    onDeleteAudioFiles: (List<File>) -> Unit,
    onEditNote: (String, String) -> Unit,
    onQuickApplyItem: (ResourceItem) -> Unit,
    onCreateTrackWithItem: (ResourceItem) -> Unit,
    onDragStart: (ResourceItem, Offset) -> Unit,
    onDragMove: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        items(items, key = { it.id }) { item ->
            val audioFile = item.audioFilePath?.let(audioFileByPath::get)
            val isInstrumentPreviewable = item.category == ResourceCategory.INSTRUMENTS &&
                (item.builtinInstrumentId != null || item.synthPresetIndex != null || item.synthPresetId != null || item.vocalVoicebank != null)
            val isChecked = item.id in activeCheckedIds
            val isPreviewPlaying = (audioFile != null && previewPlayingAudioPath == audioFile.absolutePath) ||
                (isInstrumentPreviewable && previewPlayingInstrumentId == item.id)
            val isPreviewLoading = isInstrumentPreviewable && previewLoadingInstrumentId == item.id
            ResourceDraggableRow(
                item = item,
                userNote = item.resolveUserNote(pluginNotes),
                canEditNote = item.resolveNoteKey() != null,
                isFavorite = item.id in resourceFavorites,
                showCheckbox = selectionMode || isChecked,
                isAudioItem = audioFile != null,
                canPreview = audioFile != null || isInstrumentPreviewable,
                isChecked = isChecked,
                isPreviewPlaying = isPreviewPlaying,
                isPreviewLoading = isPreviewLoading,
                previewProgress = previewProgress,
                previewPositionMs = previewPositionMs,
                previewDurationMs = previewDurationMs,
                onSeekPreview = onSeekPreview,
                doubleTapAction = doubleTapAction,
                onToggleChecked = { onToggleChecked(item.id) },
                onToggleFavorite = { onToggleFavorite(item.id) },
                onChangeColor = { onChangeColor(item) },
                onTogglePreview = {
                    if (audioFile != null) onTogglePreviewAudio(audioFile)
                    else if (isInstrumentPreviewable) onTogglePreviewInstrument(item)
                },
                onMoveAudioToFolder = { audioFile?.let(onMoveAudioToFolder) },
                onRenameAudio = { audioFile?.let(onRenameAudio) },
                onDeleteAudio = {
                    if (audioFile != null) {
                        val targets = if (isChecked && checkedAudioFiles.size > 1) checkedAudioFiles else listOf(audioFile)
                        onDeleteAudioFiles(targets)
                    }
                },
                onEditNote = { item.resolveNoteKey()?.let { k -> onEditNote(k, item.name) } },
                onApplyToTrack = { onQuickApplyItem(item) },
                onCreateTrackWith = { onCreateTrackWithItem(item) },
                onDragStart = { pos -> onDragStart(item, pos) },
                onDragMove = onDragMove,
                onDragEnd = onDragEnd,
                onDragCancel = onDragCancel
            )
        }
    }
}

@Composable
private fun IndentedResourceItem(
    item: ResourceItem,
    indentDp: Int,
    barColor: Color,
    userNote: String?,
    isFavorite: Boolean,
    showCheckbox: Boolean,
    isChecked: Boolean,
    isAudioItem: Boolean,
    canPreview: Boolean,
    isPreviewPlaying: Boolean,
    isPreviewLoading: Boolean,
    previewProgress: Float = 0f,
    previewPositionMs: Int = 0,
    previewDurationMs: Int = 0,
    onSeekPreview: (Float) -> Unit = {},
    doubleTapAction: ClipDoubleTapAction,
    onToggleChecked: () -> Unit,
    onToggleFavorite: () -> Unit,
    onChangeColor: () -> Unit,
    onTogglePreview: () -> Unit,
    onMoveAudioToFolder: () -> Unit,
    onRenameAudio: () -> Unit,
    onDeleteAudio: () -> Unit,
    onEditNote: () -> Unit,
    onApplyToTrack: () -> Unit,
    onCreateTrackWith: () -> Unit,
    onDragStart: (Offset) -> Unit,
    onDragMove: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = indentDp.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .height(30.dp)
                .clip(CircleShape)
                .background(barColor.copy(alpha = 0.42f))
        )
        Spacer(Modifier.width(5.dp))
        Box(modifier = Modifier.weight(1f)) {
            ResourceDraggableRow(
                item = item,
                userNote = userNote,
                canEditNote = item.resolveNoteKey() != null,
                isFavorite = isFavorite,
                showCheckbox = showCheckbox,
                isAudioItem = isAudioItem,
                canPreview = canPreview,
                isChecked = isChecked,
                isPreviewPlaying = isPreviewPlaying,
                isPreviewLoading = isPreviewLoading,
                previewProgress = previewProgress,
                previewPositionMs = previewPositionMs,
                previewDurationMs = previewDurationMs,
                onSeekPreview = onSeekPreview,
                doubleTapAction = doubleTapAction,
                onToggleChecked = onToggleChecked,
                onToggleFavorite = onToggleFavorite,
                onChangeColor = onChangeColor,
                onTogglePreview = onTogglePreview,
                onMoveAudioToFolder = onMoveAudioToFolder,
                onRenameAudio = onRenameAudio,
                onDeleteAudio = onDeleteAudio,
                onEditNote = onEditNote,
                onApplyToTrack = onApplyToTrack,
                onCreateTrackWith = onCreateTrackWith,
                onDragStart = onDragStart,
                onDragMove = onDragMove,
                onDragEnd = onDragEnd,
                onDragCancel = onDragCancel
            )
        }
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
        shape = StudioRoundedShape(20.dp),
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
                shape = StudioRoundedShape(12.dp),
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
    userNote: String? = null,
    canEditNote: Boolean = false,
    isFavorite: Boolean = false,
    showCheckbox: Boolean = false,
    isAudioItem: Boolean,
    canPreview: Boolean,
    isChecked: Boolean,
    isPreviewPlaying: Boolean,
    isPreviewLoading: Boolean,
    previewProgress: Float = 0f,
    previewPositionMs: Int = 0,
    previewDurationMs: Int = 0,
    onSeekPreview: (Float) -> Unit = {},
    doubleTapAction: ClipDoubleTapAction,
    onToggleChecked: () -> Unit,
    onToggleFavorite: () -> Unit,
    onChangeColor: () -> Unit,
    onTogglePreview: () -> Unit,
    onMoveAudioToFolder: () -> Unit,
    onRenameAudio: () -> Unit,
    onDeleteAudio: () -> Unit,
    onEditNote: () -> Unit = {},
    onApplyToTrack: () -> Unit,
    onCreateTrackWith: () -> Unit,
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
    val showScrubber = canPreview && isPreviewPlaying

    Box {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(StudioRoundedShape(11.dp))
                .background(
                    when {
                        isPreviewPlaying -> accent.copy(alpha = 0.20f)
                        isChecked -> p.accentPrimary.copy(alpha = 0.16f)
                        else -> p.bgCanvas
                    }
                )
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
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { coords -> itemRootPos = coords.positionInRoot() }
                    .pointerInput(item.id) {
                        detectTapGestures(onDoubleTap = {
                            applyToTrackCb()
                        })
                    }
                    .pointerInput(item.id) {
                        var totalDist = 0f
                        var lastRootPos = Offset.Zero
                        detectDragGesturesAfterLongPress(
                            onDragStart = { localOffset ->
                                totalDist = 0f
                                lastRootPos = itemRootPos + localOffset
                                dragStartCb(lastRootPos)
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val curRootPos = itemRootPos + change.position
                                val delta = curRootPos - lastRootPos
                                lastRootPos = curRootPos
                                totalDist += abs(delta.x) + abs(delta.y)
                                dragMoveCb(delta)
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
                    .padding(
                        start = 8.dp,
                        end = 8.dp,
                        top = 7.dp,
                        bottom = if (showScrubber) 3.dp else 7.dp
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (showCheckbox || isChecked) {
                    StudioCheckBadge(
                        checked = isChecked,
                        accentColor = accent,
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
                                ResourceCategory.PROJECTS -> Icons.Default.Folder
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
                        text = item.subtitle,
                        color = p.textMuted,
                        fontSize = 8.8.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!userNote.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .clip(StudioRoundedShape(5.dp))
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

                // Favorite Star button
                Icon(
                    imageVector = if (isFavorite) Icons.Default.Star else Icons.Default.StarOutline,
                    contentDescription = null,
                    tint = if (isFavorite) p.accentFavorite else p.textMuted.copy(alpha = 0.42f),
                    modifier = Modifier
                        .size(14.dp)
                        .clickable { onToggleFavorite() }
                )

                Icon(
                    Icons.Default.DragIndicator,
                    contentDescription = null,
                    tint = p.textMuted.copy(alpha = 0.45f),
                    modifier = Modifier.size(12.dp)
                )
            }

            if (showScrubber) {
                LibraryPreviewScrubberRow(
                    previewProgress = previewProgress,
                    previewPositionMs = previewPositionMs,
                    previewDurationMs = previewDurationMs,
                    onSeekPreview = onSeekPreview,
                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 5.dp)
                )
            }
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
            DropdownMenuItem(
                text = { Text(if (isFavorite) (if (s.cancel == "取消") "取消收藏" else "Unfavorite") else s.libraryFavoritesFilter, color = p.accentFavorite, fontSize = 12.sp) },
                leadingIcon = { Icon(if (isFavorite) Icons.Default.Star else Icons.Default.StarOutline, null, tint = p.accentFavorite, modifier = Modifier.size(15.dp)) },
                onClick = { menuExpanded = false; onToggleFavorite() }
            )
            DropdownMenuItem(
                text = { Text(s.libraryChangeColor, color = p.textPrimary, fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Default.Palette, null, tint = accent, modifier = Modifier.size(15.dp)) },
                onClick = { menuExpanded = false; onChangeColor() }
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
            if (isAudioItem) {
                DropdownMenuItem(
                    text = { Text(s.libraryMoveToFolder, color = p.textPrimary, fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Default.DriveFileMove, null, tint = p.textSecondary, modifier = Modifier.size(15.dp)) },
                    onClick = { menuExpanded = false; onMoveAudioToFolder() }
                )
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
    val shape = StudioRoundedShape(if (isRootBank) 11.dp else 9.dp)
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
                .clip(StudioRoundedShape(6.dp))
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
