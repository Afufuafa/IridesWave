package com.irideswave.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.irideswave.app.BuildConfig
import com.irideswave.app.R
import com.irideswave.app.storage.DiagnosticLogger
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalAnimationSpeed
import com.irideswave.app.ui.theme.ApplyNativeDialogWindowBlur
import com.irideswave.app.ui.theme.LiquidGlassBox
import com.irideswave.app.ui.theme.LocalStudioAmbientBackdrop
import com.irideswave.app.ui.theme.LocalStudioContentBackdrop
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.ScaledUiOverlay
import com.irideswave.app.ui.theme.StudioBackdropState
import com.irideswave.app.ui.theme.StudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.StudioMotion
import com.irideswave.app.ui.theme.StudioTokens
import com.irideswave.app.ui.theme.buildStudioPalette
import com.irideswave.app.ui.theme.captureStudioBackdrop
import com.irideswave.app.ui.theme.extractMonetPreviewSwatches
import com.irideswave.app.ui.theme.glassBorderHighlightAlpha
import com.irideswave.app.ui.theme.isMonetDynamicColorSupported
import com.irideswave.app.ui.theme.liquidGlassTintAlpha
import com.irideswave.app.ui.theme.rememberMonetColorScheme
import com.irideswave.app.ui.theme.rememberStudioBackdropState
import com.irideswave.app.ui.theme.scaledRadius
import com.irideswave.app.ui.theme.uiSpacing
import com.irideswave.engine.CountInSoundPlayer
import com.irideswave.model.*
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

enum class SettingsCategory {
    GENERAL,
    APPEARANCE,
    TRACKS,
    SHORTCUTS,
    AUDIO,
    DEVICES,
    PLUGINS,
    AI_COPILOT,
    ABOUT
}

/**
 * ReveriePaint-inspired Categorized Settings Overlay:
 *  - Unified entry/exit motion via StudioMotion (controlled by user AnimationSpeed, up to OFF).
 *  - Category order: General (top) -> Appearance -> Tracks -> Audio -> Devices -> Plugins (AAP) -> About.
 *  - UI Scale slider commits ONLY on finger release (onValueChangeFinished) to prevent jitter while sliding.
 */
@Composable
fun SettingsDialog(
    visible: Boolean,
    settings: DawSettingsModel,
    initialCategory: SettingsCategory = SettingsCategory.GENERAL,
    audioStats: AudioEngineStats,
    hardwareTrackLimit: HardwareTrackLimitSpec = TrackLimitAdvisor.evaluate(
        Runtime.getRuntime().availableProcessors(),
        8192L
    ),
    audioOutputDevices: List<AudioDeviceOption> = emptyList(),
    audioInputDevices: List<AudioDeviceOption> = emptyList(),
    discoveredAapPlugins: List<DiscoveredAapPlugin>,
    discoveredClapPlugins: List<DiscoveredClapPlugin> = emptyList(),
    discoveredLanServers: List<LanBridgeServerInfo> = emptyList(),
    connectedLanServer: LanBridgeServerInfo? = null,
    discoveredLanPlugins: List<DiscoveredLanPlugin> = emptyList(),
    lanBridgeBusy: Boolean = false,
    vocalVoicebanks: List<OpenUtauVoicebank> = emptyList(),
    installedVocoderCount: Int = 0,
    onOpenDiffSingerHub: () -> Unit = {},
    installedRecognitionModelCount: Int = 0,
    totalRecognitionModelCount: Int = 3,
    onOpenRecognitionHub: () -> Unit = {},
    vocalCacheSummary: String = "",
    onClearVocalCache: () -> Unit = {},
    onTestRemoteVocalServer: (String, Int) -> Unit = { _, _ -> },
    remoteVocalServerStatus: String? = null,
    connectedMidiDevices: List<ConnectedMidiDevice>,
    onUpdateSettings: (DawSettingsModel) -> Unit,
    onBufferMultiplierChange: (Int) -> Unit,
    onOutputDeviceChange: (Int) -> Unit = {},
    onRefreshAudioDevices: () -> Unit = {},
    onRestartAudioEngine: () -> Unit,
    onRescanAapPlugins: () -> Unit,
    onRescanClapPlugins: () -> Unit = {},
    onImportClapPlugin: () -> Unit = {},
    onScanLanBridgeServers: () -> Unit = {},
    onConnectLanBridge: (String, Int) -> Unit = { _, _ -> },
    onDisconnectLanBridge: () -> Unit = {},
    onImportVocalVoicebank: () -> Unit = {},
    onDeleteVocalVoicebank: (OpenUtauVoicebank) -> Unit = {},
    onRescanMidiDevices: () -> Unit,
    onChooseStorageFolder: () -> Unit = {},
    onResetStorageFolder: () -> Unit = {},
    glassBackdrop: StudioBackdropState? = null,
    onPickBackdropImage: () -> Unit = {},
    onClearBackdropImage: () -> Unit = {},
    onTestAiConnection: (suspend (LlmProviderProfile, String) -> Result<String>)? = null,
    onFetchAiModels: (suspend (LlmProviderProfile) -> Result<List<String>>)? = null,
    onCopyDiagLogs: (String) -> Unit = {},
    onShareDiagLogs: () -> Unit = {},
    onShowTemporaryInfoHint: (String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    var activeCategory by remember { mutableStateOf(initialCategory) }
    LaunchedEffect(visible, initialCategory) {
        if (visible) activeCategory = initialCategory
    }
    val dialogShape = RoundedCornerShape(p.scaledRadius(24.dp))

    // Draft UI scale while sliding (only applied on finger release!)
    var draftUiScale by remember(settings.uiScale) { mutableFloatStateOf(settings.uiScale) }
    var draftUiButtonScale by remember(settings.uiButtonScale) { mutableFloatStateOf(settings.uiButtonScale) }
    var draftUiSpacingScale by remember(settings.uiSpacingScale) { mutableFloatStateOf(settings.uiSpacingScale) }
    val lightwaveSelector = remember { LightwaveLyricSelector() }
    var versionTapCount by remember { mutableIntStateOf(0) }
    var lastVersionTapMs by remember { mutableLongStateOf(0L) }
    var lastLightwaveTriggerMs by remember { mutableLongStateOf(0L) }
    var lightwaveTriggerNonce by remember { mutableLongStateOf(0L) }
    var activeLightwaveLyric by remember { mutableStateOf("") }
    var showUnlimitedTrackWarning by remember { mutableStateOf(false) }

    LaunchedEffect(visible) {
        if (!visible) {
            versionTapCount = 0
            lastVersionTapMs = 0L
            lightwaveTriggerNonce = 0L
            activeLightwaveLyric = ""
            showUnlimitedTrackWarning = false
        }
    }

    val handleVersionNumberTap: () -> Unit = {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastLightwaveTriggerMs >= 1500L) {
            val nextCount = if (lastVersionTapMs > 0L && (now - lastVersionTapMs) <= 2000L) {
                versionTapCount + 1
            } else {
                1
            }
            lastVersionTapMs = now
            if (nextCount >= 7) {
                versionTapCount = 0
                lastVersionTapMs = 0L
                lastLightwaveTriggerMs = now
                activeLightwaveLyric = lightwaveSelector.nextLine()
                lightwaveTriggerNonce += 1L
                onShowTemporaryInfoHint("——🥚🪨🧅")
            } else {
                versionTapCount = nextCount
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isCompactPortrait = maxWidth < 620.dp
        val dialogWidth = if (isCompactPortrait) (maxWidth - 20.dp).coerceAtLeast(280.dp) else minOf(760.dp, (maxWidth - 24.dp).coerceAtLeast(320.dp))
        val dialogHeight = if (isCompactPortrait) (maxHeight - 36.dp).coerceAtLeast(320.dp) else minOf(530.dp, (maxHeight - 24.dp).coerceAtLeast(300.dp))
        if (visible) {
            ApplyNativeDialogWindowBlur(
                blurRadiusDp = (26f * p.glassSheenStrength).dp,
                dimAmount = if (p.isLight) 0.24f else 0.42f
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = StudioMotion.scrimEnter(animSpeed),
            exit = StudioMotion.scrimExit(animSpeed)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f))
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { onDismiss() }
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = StudioMotion.modalEnter(animSpeed),
            exit = StudioMotion.modalExit(animSpeed),
            modifier = Modifier.align(Alignment.Center)
        ) {
            val categoryItems = listOf(
                Triple(SettingsCategory.GENERAL, Icons.Default.Tune, s.catGeneral),
                Triple(SettingsCategory.APPEARANCE, Icons.Default.Palette, s.catAppearance),
                Triple(SettingsCategory.TRACKS, Icons.Default.ViewStream, s.catTracks),
                Triple(SettingsCategory.SHORTCUTS, Icons.Default.TouchApp, s.catShortcuts),
                Triple(SettingsCategory.AUDIO, Icons.Default.GraphicEq, s.catAudio),
                Triple(SettingsCategory.DEVICES, Icons.Default.Usb, s.catDevices),
                Triple(SettingsCategory.PLUGINS, Icons.Default.Extension, s.catPlugins),
                Triple(SettingsCategory.AI_COPILOT, Icons.Default.AutoAwesome, s.catAiCopilot),
                Triple(SettingsCategory.ABOUT, Icons.Default.Info, s.catAbout)
            )
            val containerModifier = Modifier
                .width(dialogWidth)
                .height(dialogHeight)
                .shadow(26.dp, dialogShape, ambientColor = Color.Black.copy(alpha = 0.45f))
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() }
                ) {}
            val dialogGlassTint = p.bgElevated.copy(
                alpha = (0.84f + (1f - p.glassSheenStrength) * 0.14f).coerceIn(0.84f, 0.98f)
            )
            val railGlassTint = p.bgPanel.copy(
                alpha = (0.58f + (1f - p.glassSheenStrength) * 0.36f).coerceIn(0.58f, 0.94f)
            )
            val effectiveBackdrop = glassBackdrop ?: LocalStudioContentBackdrop.current ?: LocalStudioAmbientBackdrop.current

            LiquidGlassBox(
                modifier = containerModifier,
                shape = dialogShape,
                cornerRadiusDp = 24.dp,
                backdrop = effectiveBackdrop,
                tintColor = dialogGlassTint,
                blurRadiusDp = 26.dp,
                refractionDp = 7.dp,
                dispersionDp = 0.9.dp,
                strokeWidth = StudioTokens.BorderSubtle,
                borderColor = p.glassBorder
            ) {
            if (isCompactPortrait) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(railGlassTint)
                            .padding(start = 16.dp, end = 12.dp, top = uiSpacing(12.dp), bottom = uiSpacing(8.dp)),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = s.settingsTitle,
                            color = p.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        IconToolButton(width = 30.dp, height = 30.dp, onClick = onDismiss) { fg ->
                            Icon(Icons.Default.Close, contentDescription = s.close, tint = fg, modifier = Modifier.size(17.dp))
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(railGlassTint)
                            .horizontalScroll(rememberScrollState())
                            .padding(start = 12.dp, end = 12.dp, bottom = uiSpacing(10.dp)),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        categoryItems.forEach { (cat, icon, label) ->
                            val selected = activeCategory == cat
                            Row(
                                modifier = Modifier
                                    .height(30.dp)
                                    .clip(StudioRoundedShape(15.dp))
                                    .background(if (selected) p.accentPrimary else p.bgSurface)
                                    .clickable { activeCategory = cat }
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(icon, null, tint = if (selected) p.onAccent else p.textSecondary, modifier = Modifier.size(14.dp))
                                Text(
                                    text = label,
                                    color = if (selected) p.onAccent else p.textPrimary,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                )
                            }
                        }
                    }
                    Box(modifier = Modifier.fillMaxWidth().height(0.5.dp).background(p.borderHairline))
                    SettingsCategoryContent(
                        activeCategory = activeCategory,
                        settings = settings,
                        draftUiScale = draftUiScale,
                        onDraftUiScaleChange = { draftUiScale = it },
                        draftUiButtonScale = draftUiButtonScale,
                        onDraftUiButtonScaleChange = { draftUiButtonScale = it },
                        draftUiSpacingScale = draftUiSpacingScale,
                        onDraftUiSpacingScaleChange = { draftUiSpacingScale = it },
                        audioStats = audioStats,
                        hardwareTrackLimit = hardwareTrackLimit,
                        onRequestEnableUnlimitedTracks = { showUnlimitedTrackWarning = true },
                        audioOutputDevices = audioOutputDevices,
                        audioInputDevices = audioInputDevices,
                        discoveredAapPlugins = discoveredAapPlugins,
                        discoveredClapPlugins = discoveredClapPlugins,
                        discoveredLanServers = discoveredLanServers,
                        connectedLanServer = connectedLanServer,
                        discoveredLanPlugins = discoveredLanPlugins,
                        lanBridgeBusy = lanBridgeBusy,
                        vocalVoicebanks = vocalVoicebanks,
                        installedVocoderCount = installedVocoderCount,
                        onOpenDiffSingerHub = onOpenDiffSingerHub,
                        installedRecognitionModelCount = installedRecognitionModelCount,
                        totalRecognitionModelCount = totalRecognitionModelCount,
                        onOpenRecognitionHub = onOpenRecognitionHub,
                        vocalCacheSummary = vocalCacheSummary,
                        onClearVocalCache = onClearVocalCache,
                        onTestRemoteVocalServer = onTestRemoteVocalServer,
                        remoteVocalServerStatus = remoteVocalServerStatus,
                        connectedMidiDevices = connectedMidiDevices,
                        onUpdateSettings = onUpdateSettings,
                        onBufferMultiplierChange = onBufferMultiplierChange,
                        onOutputDeviceChange = onOutputDeviceChange,
                        onRefreshAudioDevices = onRefreshAudioDevices,
                        onRestartAudioEngine = onRestartAudioEngine,
                        onRescanAapPlugins = onRescanAapPlugins,
                        onRescanClapPlugins = onRescanClapPlugins,
                        onImportClapPlugin = onImportClapPlugin,
                        onScanLanBridgeServers = onScanLanBridgeServers,
                        onConnectLanBridge = onConnectLanBridge,
                        onDisconnectLanBridge = onDisconnectLanBridge,
                        onImportVocalVoicebank = onImportVocalVoicebank,
                        onDeleteVocalVoicebank = onDeleteVocalVoicebank,
                        onRescanMidiDevices = onRescanMidiDevices,
                        onChooseStorageFolder = onChooseStorageFolder,
                        onResetStorageFolder = onResetStorageFolder,
                        onPickBackdropImage = onPickBackdropImage,
                        onClearBackdropImage = onClearBackdropImage,
                        onTestAiConnection = onTestAiConnection,
                        onFetchAiModels = onFetchAiModels,
                        onCopyDiagLogs = onCopyDiagLogs,
                        onShareDiagLogs = onShareDiagLogs,
                        onVersionNumberTap = handleVersionNumberTap,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                }
            } else {
            Row(modifier = Modifier.fillMaxSize()) {
                // ================= LEFT CATEGORY RAIL (LOGICAL GROUPS WITH SECTION DIVIDERS) =================
                Column(
                    modifier = Modifier
                        .width(176.dp)
                        .fillMaxHeight()
                        .background(railGlassTint)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = uiSpacing(12.dp)),
                    verticalArrangement = Arrangement.spacedBy(uiSpacing(3.dp))
                ) {
                    Text(
                        text = s.settingsTitle,
                        color = p.textPrimary,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = uiSpacing(6.dp))
                    )

                    CategoryGroupLabel(s.settingsGroupPrefs)
                    CategoryNavItem(Icons.Default.Tune, s.catGeneral, activeCategory == SettingsCategory.GENERAL) {
                        activeCategory = SettingsCategory.GENERAL
                    }
                    CategoryNavItem(Icons.Default.Palette, s.catAppearance, activeCategory == SettingsCategory.APPEARANCE) {
                        activeCategory = SettingsCategory.APPEARANCE
                    }
                    CategoryNavItem(Icons.Default.ViewStream, s.catTracks, activeCategory == SettingsCategory.TRACKS) {
                        activeCategory = SettingsCategory.TRACKS
                    }
                    CategoryNavItem(Icons.Default.TouchApp, s.catShortcuts, activeCategory == SettingsCategory.SHORTCUTS) {
                        activeCategory = SettingsCategory.SHORTCUTS
                    }

                    CategorySectionDivider()
                    CategoryGroupLabel(s.settingsGroupAudioExt)
                    CategoryNavItem(Icons.Default.GraphicEq, s.catAudio, activeCategory == SettingsCategory.AUDIO) {
                        activeCategory = SettingsCategory.AUDIO
                    }
                    CategoryNavItem(Icons.Default.Usb, s.catDevices, activeCategory == SettingsCategory.DEVICES) {
                        activeCategory = SettingsCategory.DEVICES
                    }
                    CategoryNavItem(Icons.Default.Extension, s.catPlugins, activeCategory == SettingsCategory.PLUGINS) {
                        activeCategory = SettingsCategory.PLUGINS
                    }

                    CategorySectionDivider()
                    CategoryGroupLabel(s.settingsGroupAiInfo)
                    CategoryNavItem(Icons.Default.AutoAwesome, s.catAiCopilot, activeCategory == SettingsCategory.AI_COPILOT) {
                        activeCategory = SettingsCategory.AI_COPILOT
                    }
                    CategoryNavItem(Icons.Default.Info, s.catAbout, activeCategory == SettingsCategory.ABOUT) {
                        activeCategory = SettingsCategory.ABOUT
                    }
                }

                // ================= RIGHT CATEGORY CONTENT =================
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 16.dp, top = uiSpacing(14.dp), bottom = uiSpacing(6.dp)),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = when (activeCategory) {
                                SettingsCategory.GENERAL -> s.catGeneral
                                SettingsCategory.APPEARANCE -> s.catAppearance
                                SettingsCategory.TRACKS -> s.catTracks
                                SettingsCategory.SHORTCUTS -> s.catShortcuts
                                SettingsCategory.AUDIO -> s.catAudio
                                SettingsCategory.DEVICES -> s.catDevices
                                SettingsCategory.PLUGINS -> s.catPlugins
                                SettingsCategory.AI_COPILOT -> s.catAiCopilot
                                SettingsCategory.ABOUT -> s.catAbout
                            },
                            color = p.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        IconToolButton(width = 30.dp, height = 30.dp, onClick = onDismiss) { fg ->
                            Icon(Icons.Default.Close, contentDescription = s.close, tint = fg, modifier = Modifier.size(17.dp))
                        }
                    }

                    SettingsCategoryContent(
                        activeCategory = activeCategory,
                        settings = settings,
                        draftUiScale = draftUiScale,
                        onDraftUiScaleChange = { draftUiScale = it },
                        draftUiButtonScale = draftUiButtonScale,
                        onDraftUiButtonScaleChange = { draftUiButtonScale = it },
                        draftUiSpacingScale = draftUiSpacingScale,
                        onDraftUiSpacingScaleChange = { draftUiSpacingScale = it },
                        audioStats = audioStats,
                        hardwareTrackLimit = hardwareTrackLimit,
                        onRequestEnableUnlimitedTracks = { showUnlimitedTrackWarning = true },
                        audioOutputDevices = audioOutputDevices,
                        audioInputDevices = audioInputDevices,
                        discoveredAapPlugins = discoveredAapPlugins,
                        discoveredClapPlugins = discoveredClapPlugins,
                        discoveredLanServers = discoveredLanServers,
                        connectedLanServer = connectedLanServer,
                        discoveredLanPlugins = discoveredLanPlugins,
                        lanBridgeBusy = lanBridgeBusy,
                        vocalVoicebanks = vocalVoicebanks,
                        installedVocoderCount = installedVocoderCount,
                        onOpenDiffSingerHub = onOpenDiffSingerHub,
                        installedRecognitionModelCount = installedRecognitionModelCount,
                        totalRecognitionModelCount = totalRecognitionModelCount,
                        onOpenRecognitionHub = onOpenRecognitionHub,
                        vocalCacheSummary = vocalCacheSummary,
                        onClearVocalCache = onClearVocalCache,
                        onTestRemoteVocalServer = onTestRemoteVocalServer,
                        remoteVocalServerStatus = remoteVocalServerStatus,
                        connectedMidiDevices = connectedMidiDevices,
                        onUpdateSettings = onUpdateSettings,
                        onBufferMultiplierChange = onBufferMultiplierChange,
                        onOutputDeviceChange = onOutputDeviceChange,
                        onRefreshAudioDevices = onRefreshAudioDevices,
                        onRestartAudioEngine = onRestartAudioEngine,
                        onRescanAapPlugins = onRescanAapPlugins,
                        onRescanClapPlugins = onRescanClapPlugins,
                        onImportClapPlugin = onImportClapPlugin,
                        onScanLanBridgeServers = onScanLanBridgeServers,
                        onConnectLanBridge = onConnectLanBridge,
                        onDisconnectLanBridge = onDisconnectLanBridge,
                        onImportVocalVoicebank = onImportVocalVoicebank,
                        onDeleteVocalVoicebank = onDeleteVocalVoicebank,
                        onRescanMidiDevices = onRescanMidiDevices,
                        onChooseStorageFolder = onChooseStorageFolder,
                        onResetStorageFolder = onResetStorageFolder,
                        onPickBackdropImage = onPickBackdropImage,
                        onClearBackdropImage = onClearBackdropImage,
                        onTestAiConnection = onTestAiConnection,
                        onFetchAiModels = onFetchAiModels,
                        onCopyDiagLogs = onCopyDiagLogs,
                        onShareDiagLogs = onShareDiagLogs,
                        onVersionNumberTap = handleVersionNumberTap,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                }
            }
            }
            }
        }

        if (visible && showUnlimitedTrackWarning) {
            val isZhWarn = settings.language == AppLanguage.ZH_CN
            SettingsFloatingModal(
                title = if (isZhWarn) "关闭音轨数量限制警告" else "Disable Track Limit Warning",
                icon = Icons.Default.WarningAmber,
                accent = p.accentAmber,
                onDismiss = { showUnlimitedTrackWarning = false }
            ) {
                Text(
                    text = if (isZhWarn) {
                        "当前设备检测规格为 ${hardwareTrackLimit.cpuCores} 核 CPU / ${"%.1f".format(hardwareTrackLimit.totalRamMb / 1024.0)} GB 内存（${hardwareTrackLimit.tierLabelZh}），推荐音轨上限为 ${hardwareTrackLimit.recommendedMaxTracks} 轨。"
                    } else {
                        "Detected device hardware: ${hardwareTrackLimit.cpuCores} CPU cores / ${"%.1f".format(hardwareTrackLimit.totalRamMb / 1024.0)} GB RAM (${hardwareTrackLimit.tierLabelEn}), recommended cap is ${hardwareTrackLimit.recommendedMaxTracks} tracks."
                    },
                    color = p.textPrimary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = if (isZhWarn) {
                        "关闭限制后可无限新建音轨，但过多的并发音轨、AAP 外部插件或音频片段可能导致：\n• CPU 持续过载、音频爆音/丢帧或界面卡顿\n• 内存耗尽（OOM）导致应用闪退及未保存工程丢失\n\n建议在多轨大型工程中定期保存并导出 .irsp 备份。"
                    } else {
                        "Disabling the limit allows creating unlimited tracks, but too many concurrent tracks, AAP plugins, or audio clips may cause:\n• High CPU load, audio crackling/dropouts, or UI lag\n• Out-of-memory (OOM) crashes and unsaved data loss\n\nPlease save frequently and back up large projects via .irsp."
                    },
                    color = p.textSecondary,
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ActionPill(
                        text = if (isZhWarn) "保持推荐上限" else "Keep Limit",
                        accent = p.textSecondary,
                        onClick = { showUnlimitedTrackWarning = false }
                    )
                    ActionPill(
                        text = if (isZhWarn) "知晓风险，关闭限制" else "I Understand, Disable Limit",
                        accent = p.accentAmber,
                        onClick = {
                            onUpdateSettings(settings.copy(unlimitedTrackLimit = true))
                            showUnlimitedTrackWarning = false
                        }
                    )
                }
            }
        }

        if (visible && lightwaveTriggerNonce > 0L && activeLightwaveLyric.isNotEmpty()) {
            LightwaveResonanceOverlay(
                triggerNonce = lightwaveTriggerNonce,
                lyric = activeLightwaveLyric,
                onFinished = {
                    lightwaveTriggerNonce = 0L
                    activeLightwaveLyric = ""
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun SettingsCategoryContent(
    activeCategory: SettingsCategory,
    settings: DawSettingsModel,
    draftUiScale: Float,
    onDraftUiScaleChange: (Float) -> Unit,
    draftUiButtonScale: Float,
    onDraftUiButtonScaleChange: (Float) -> Unit,
    draftUiSpacingScale: Float,
    onDraftUiSpacingScaleChange: (Float) -> Unit,
    audioStats: AudioEngineStats,
    hardwareTrackLimit: HardwareTrackLimitSpec,
    onRequestEnableUnlimitedTracks: () -> Unit,
    audioOutputDevices: List<AudioDeviceOption>,
    audioInputDevices: List<AudioDeviceOption>,
    discoveredAapPlugins: List<DiscoveredAapPlugin>,
    discoveredClapPlugins: List<DiscoveredClapPlugin>,
    discoveredLanServers: List<LanBridgeServerInfo>,
    connectedLanServer: LanBridgeServerInfo?,
    discoveredLanPlugins: List<DiscoveredLanPlugin>,
    lanBridgeBusy: Boolean,
    vocalVoicebanks: List<OpenUtauVoicebank>,
    installedVocoderCount: Int,
    onOpenDiffSingerHub: () -> Unit,
    installedRecognitionModelCount: Int,
    totalRecognitionModelCount: Int,
    onOpenRecognitionHub: () -> Unit,
    vocalCacheSummary: String,
    onClearVocalCache: () -> Unit,
    onTestRemoteVocalServer: (String, Int) -> Unit,
    remoteVocalServerStatus: String?,
    connectedMidiDevices: List<ConnectedMidiDevice>,
    onUpdateSettings: (DawSettingsModel) -> Unit,
    onBufferMultiplierChange: (Int) -> Unit,
    onOutputDeviceChange: (Int) -> Unit,
    onRefreshAudioDevices: () -> Unit,
    onRestartAudioEngine: () -> Unit,
    onRescanAapPlugins: () -> Unit,
    onRescanClapPlugins: () -> Unit,
    onImportClapPlugin: () -> Unit,
    onScanLanBridgeServers: () -> Unit,
    onConnectLanBridge: (String, Int) -> Unit,
    onDisconnectLanBridge: () -> Unit,
    onImportVocalVoicebank: () -> Unit,
    onDeleteVocalVoicebank: (OpenUtauVoicebank) -> Unit,
    onRescanMidiDevices: () -> Unit,
    onChooseStorageFolder: () -> Unit = {},
    onResetStorageFolder: () -> Unit = {},
    onPickBackdropImage: () -> Unit = {},
    onClearBackdropImage: () -> Unit = {},
    onTestAiConnection: (suspend (LlmProviderProfile, String) -> Result<String>)? = null,
    onFetchAiModels: (suspend (LlmProviderProfile) -> Result<List<String>>)? = null,
    onCopyDiagLogs: (String) -> Unit = {},
    onShareDiagLogs: () -> Unit = {},
    onVersionNumberTap: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    Crossfade(
        targetState = activeCategory,
        animationSpec = tween(StudioMotion.durationMs(160, animSpeed)),
        label = "settingsCat",
        modifier = modifier
    ) { cat ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 18.dp, vertical = uiSpacing(8.dp)),
                            verticalArrangement = Arrangement.spacedBy(uiSpacing(10.dp))
                        ) {
                            when (cat) {
                                // ---------- 1. GENERAL (AT TOP!) ----------
                                SettingsCategory.GENERAL -> {
                                    SettingsCard(title = s.settingsLanguage) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            SegmentedChoice("简体中文", settings.language == AppLanguage.ZH_CN, Modifier.weight(1f)) {
                                                onUpdateSettings(settings.copy(language = AppLanguage.ZH_CN))
                                            }
                                            SegmentedChoice("English", settings.language == AppLanguage.EN, Modifier.weight(1f)) {
                                                onUpdateSettings(settings.copy(language = AppLanguage.EN))
                                            }
                                        }
                                    }

                                    SettingsCard(title = s.settingsMaxUndoSteps) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                            listOf(16, 32, 64, 128, 256).forEach { limit ->
                                                SegmentedChoice(
                                                    text = "$limit",
                                                    selected = settings.maxUndoSteps == limit,
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    onUpdateSettings(settings.copy(maxUndoSteps = limit))
                                                }
                                            }
                                        }
                                    }

                                    SettingsCard(title = s.settingsMaxProjectSnapshots) {
                                        StudioIntStepperSlider(
                                            icon = Icons.Default.History,
                                            label = s.settingsMaxProjectSnapshots,
                                            value = settings.maxProjectSnapshots.coerceIn(5, 100),
                                            valueRange = 5..100,
                                            step = 5,
                                            valueText = s.settingsSnapshotCountValue(settings.maxProjectSnapshots.coerceIn(5, 100)),
                                            accentColor = p.accentPrimary,
                                            defaultValue = 20,
                                            onValueChange = { cap ->
                                                onUpdateSettings(settings.copy(maxProjectSnapshots = cap.coerceIn(5, 100)))
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }

                                    SettingsCard(title = s.settingsAutoSave) {
                                        val isZh = settings.language == AppLanguage.ZH_CN
                                        SettingsSwitchRow(
                                            label = s.settingsAutoSaveEnable,
                                            checked = settings.autoSaveEnabled,
                                            onCheckedChange = { on ->
                                                onUpdateSettings(settings.copy(autoSaveEnabled = on))
                                            }
                                        )
                                        if (settings.autoSaveEnabled) {
                                            val presets = listOf(30, 60, 120, 300, 600)
                                            fun formatInterval(sec: Int): String = when {
                                                sec < 60 -> if (isZh) "${sec}秒" else "${sec}s"
                                                sec % 60 == 0 -> if (isZh) "${sec / 60}分钟" else "${sec / 60}m"
                                                else -> if (isZh) "${sec / 60}分${sec % 60}秒" else "${sec / 60}m${sec % 60}s"
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                presets.forEach { sec ->
                                                    SegmentedChoice(
                                                        text = formatInterval(sec),
                                                        selected = settings.autoSaveIntervalSec == sec,
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        onUpdateSettings(settings.copy(autoSaveIntervalSec = sec))
                                                    }
                                                }
                                            }
                                            SettingsRow(label = s.settingsAutoSaveInterval) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(StudioRoundedShape(8.dp))
                                                            .background(p.bgSurface)
                                                            .clickable {
                                                                val step = if (settings.autoSaveIntervalSec <= 120) 15 else 30
                                                                onUpdateSettings(
                                                                    settings.copy(
                                                                        autoSaveIntervalSec = (settings.autoSaveIntervalSec - step).coerceIn(15, 1800)
                                                                    )
                                                                )
                                                            }
                                                            .padding(horizontal = 10.dp, vertical = uiSpacing(4.dp))
                                                    ) {
                                                        Text("−", color = p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                    Text(
                                                        text = formatInterval(settings.autoSaveIntervalSec),
                                                        color = p.accentPrimary,
                                                        fontFamily = FontFamily.Monospace,
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        modifier = Modifier.widthIn(min = 54.dp)
                                                    )
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(StudioRoundedShape(8.dp))
                                                            .background(p.bgSurface)
                                                            .clickable {
                                                                val step = if (settings.autoSaveIntervalSec < 120) 15 else 30
                                                                onUpdateSettings(
                                                                    settings.copy(
                                                                        autoSaveIntervalSec = (settings.autoSaveIntervalSec + step).coerceIn(15, 1800)
                                                                    )
                                                                )
                                                            }
                                                            .padding(horizontal = 10.dp, vertical = uiSpacing(4.dp))
                                                    ) {
                                                        Text("+", color = p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    SettingsCard(title = s.settingsStartupStudioTitle) {
                                        SettingsSwitchRow(
                                            label = s.settingsStartupStudioToggle,
                                            checked = settings.launchDirectlyToStudio,
                                            onCheckedChange = { on ->
                                                onUpdateSettings(settings.copy(launchDirectlyToStudio = on))
                                            }
                                        )
                                        SettingsSwitchRow(
                                            label = s.settingsIrspIncludeSnapshots,
                                            checked = settings.includeSnapshotsInIrsp,
                                            onCheckedChange = { on ->
                                                onUpdateSettings(settings.copy(includeSnapshotsInIrsp = on))
                                            }
                                        )
                                    }

                                    SettingsCard(title = s.settingsDefaultExportMetaTitle) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            SettingsCompactInputField(
                                                label = s.exportMetaArtistField,
                                                value = settings.defaultExportArtist,
                                                onValueChange = { v -> onUpdateSettings(settings.copy(defaultExportArtist = v)) },
                                                modifier = Modifier.weight(1f)
                                            )
                                            SettingsCompactInputField(
                                                label = s.exportMetaAlbumField,
                                                value = settings.defaultExportAlbum,
                                                onValueChange = { v -> onUpdateSettings(settings.copy(defaultExportAlbum = v)) },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        SettingsCompactInputField(
                                            label = s.exportMetaCopyrightField,
                                            value = settings.defaultExportCopyright,
                                            onValueChange = { v -> onUpdateSettings(settings.copy(defaultExportCopyright = v)) },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }

                                    SettingsCard(title = s.settingsStorageTitle) {
                                        val hasCustomStorage = settings.customStorageTreeUri.isNotBlank()
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(StudioRoundedShape(10.dp))
                                                .background(p.bgSurface)
                                                .padding(horizontal = 12.dp, vertical = uiSpacing(9.dp)),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (hasCustomStorage) Icons.Default.SdStorage else Icons.Default.Folder,
                                                contentDescription = null,
                                                tint = if (hasCustomStorage) p.accentPlay else p.accentPrimary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(uiSpacing(2.dp))) {
                                                Text(
                                                    text = s.settingsStorageCurrent,
                                                    color = p.textMuted,
                                                    fontSize = 10.sp
                                                )
                                                Text(
                                                    text = if (hasCustomStorage) {
                                                        settings.customStorageDisplayLabel.ifBlank { settings.customStorageTreeUri }
                                                    } else {
                                                        s.settingsStorageDefaultDesc
                                                    },
                                                    color = p.textPrimary,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            ActionPill(
                                                text = s.settingsStorageChooseFolder,
                                                accent = p.accentPrimary,
                                                onClick = onChooseStorageFolder
                                            )
                                            if (hasCustomStorage) {
                                                ActionPill(
                                                    text = s.settingsStorageResetDefault,
                                                    accent = p.accentArm,
                                                    onClick = onResetStorageFolder
                                                )
                                            }
                                        }
                                        Text(
                                            text = s.settingsStorageTip,
                                            color = p.textMuted,
                                            fontSize = 10.sp,
                                            lineHeight = 14.sp
                                        )
                                    }

                                    SettingsCard(title = s.settingsWorkspaceLayout) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            SegmentedChoice(s.layoutPresetBalanced, false, Modifier.weight(1f)) {
                                                onUpdateSettings(settings.copy(layout = WorkspaceLayoutConfig()))
                                            }
                                            SegmentedChoice(s.layoutPresetPianoFocus, false, Modifier.weight(1f)) {
                                                onUpdateSettings(settings.copy(layout = settings.layout.copy(bottomPanelRatio = 0.60f, pianoRollPanelRatio = 0.60f, showBottomDock = true)))
                                            }
                                            SegmentedChoice(s.layoutPresetSynthFocus, false, Modifier.weight(1f)) {
                                                onUpdateSettings(settings.copy(layout = settings.layout.copy(bottomPanelRatio = 0.48f, deviceRackPanelRatio = 0.48f, showBottomDock = true)))
                                            }
                                        }
                                    }
                                }

                                // ---------- 2. THEME & DEFERRED UI SCALE ----------
                                SettingsCategory.APPEARANCE -> {
                                    val isZhTone = settings.language == AppLanguage.ZH_CN
                                    val monetSupported = remember { isMonetDynamicColorSupported() }
                                    val monetDark = rememberMonetColorScheme(isLight = false)
                                    val monetLight = rememberMonetColorScheme(isLight = true)
                                    val liveMonetSwatches = remember(p.isLight, monetDark, monetLight) {
                                        val scheme = if (p.isLight) monetLight else monetDark
                                        if (scheme != null) extractMonetPreviewSwatches(scheme) else emptyList()
                                    }
                                    val isMonetSkin = settings.surfaceSkin == SurfaceSkin.MONET_DARK ||
                                        settings.surfaceSkin == SurfaceSkin.MONET_LIGHT
                                    var showPrimaryColorPicker by remember { mutableStateOf(false) }
                                    var showSecondaryColorPicker by remember { mutableStateOf(false) }
                                    var showBackdropColor1Picker by remember { mutableStateOf(false) }
                                    var showBackdropColor2Picker by remember { mutableStateOf(false) }

                                    // Live Mini-DAW Theme Preview Card (WYSIWYG for every palette & tone slider)
                                    SettingsCard(title = s.settingsThemeLivePreview) {
                                        MiniDawThemePreview(
                                            palette = p,
                                            skinLabel = s.skinName(settings.surfaceSkin),
                                            isMonetBadge = p.isMonetActive,
                                            isCustomAccentBadge = settings.customAccentColorHex != null || settings.customSecondaryAccentHex != null,
                                            lightBadgeText = s.settingsThemeLightBadge,
                                            darkBadgeText = s.settingsThemeDarkBadge,
                                            monetBadgeText = s.settingsMonetActiveBadge,
                                            customBadgeText = s.settingsCustomAccentActive,
                                            semanticTitle = s.settingsPreviewSemanticLabels,
                                            isZh = isZhTone,
                                            backdropPreset = settings.backdropPreset,
                                            customBackdropColor1Hex = settings.customBackdropColor1Hex,
                                            customBackdropColor2Hex = settings.customBackdropColor2Hex,
                                            customBackdropImagePath = settings.customBackdropImagePath,
                                            backdropDimOpacity = settings.backdropDimOpacity,
                                            backdropBlurDp = settings.backdropBlurDp,
                                            backdropSaturation = settings.backdropSaturation,
                                            backdropScale = settings.backdropScale,
                                            paneGlassOpacity = settings.paneGlassOpacity,
                                            paneGlassBlurDp = settings.paneGlassBlurDp,
                                            cornerRadiusScale = settings.cornerRadiusScale,
                                            glassGlowIntensity = settings.glassGlowIntensity
                                        )
                                        if (!monetSupported && (settings.useDynamicMonetColor || isMonetSkin)) {
                                            Text(
                                                text = s.settingsMonetUnavailableNote,
                                                color = p.textMuted,
                                                fontSize = 10.sp,
                                                lineHeight = 13.5.sp
                                            )
                                        }
                                    }

                                    // One-tap Quick Atmosphere Presets (user can fine-tune any slider afterward)
                                    SettingsCard(title = s.settingsAtmospherePresets) {
                                        val matteActive = settings.backdropPreset == WorkspaceBackdropPreset.NONE &&
                                            abs(settings.glassOpacity - 1.0f) < 0.02f &&
                                            abs(settings.paneGlassOpacity - 1.0f) < 0.02f &&
                                            settings.paneGlassBlurDp < 1f &&
                                            settings.glassGlowIntensity < 0.03f &&
                                            abs(settings.cornerRadiusScale - 0.25f) < 0.03f &&
                                            abs(settings.surfaceContrast - 1.05f) < 0.03f
                                        val liquidActive = settings.backdropPreset == WorkspaceBackdropPreset.AURORA_SOFT &&
                                            abs(settings.glassOpacity - 0.72f) < 0.02f &&
                                            abs(settings.paneGlassOpacity - 0.76f) < 0.02f &&
                                            abs(settings.paneGlassBlurDp - 20f) < 1f &&
                                            abs(settings.glassGlowIntensity - 0.55f) < 0.03f &&
                                            abs(settings.cornerRadiusScale - 1.15f) < 0.03f &&
                                            abs(settings.surfaceContrast - 1.0f) < 0.03f &&
                                            abs(settings.backdropBlurDp - 8f) < 1f &&
                                            abs(settings.backdropDimOpacity - 0.38f) < 0.02f
                                        val sharpActive = settings.backdropPreset == WorkspaceBackdropPreset.STUDIO_MESH &&
                                            abs(settings.glassOpacity - 0.78f) < 0.02f &&
                                            abs(settings.paneGlassOpacity - 0.74f) < 0.02f &&
                                            abs(settings.paneGlassBlurDp - 14f) < 1f &&
                                            abs(settings.glassGlowIntensity - 0.45f) < 0.03f &&
                                            settings.cornerRadiusScale < 0.03f &&
                                            abs(settings.surfaceContrast - 1.25f) < 0.03f &&
                                            settings.backdropBlurDp < 1f &&
                                            abs(settings.backdropDimOpacity - 0.40f) < 0.02f
                                        val wallpaperActive = settings.backdropPreset != WorkspaceBackdropPreset.NONE &&
                                            abs(settings.glassOpacity - 0.74f) < 0.02f &&
                                            abs(settings.paneGlassOpacity - 0.58f) < 0.02f &&
                                            abs(settings.paneGlassBlurDp - 8f) < 1f &&
                                            abs(settings.glassGlowIntensity - 0.35f) < 0.03f &&
                                            abs(settings.cornerRadiusScale - 0.90f) < 0.03f &&
                                            abs(settings.backdropBlurDp - 4f) < 1f &&
                                            abs(settings.backdropDimOpacity - 0.30f) < 0.02f
                                        val wallpaperSwatchPreset = if (settings.backdropPreset == WorkspaceBackdropPreset.NONE) {
                                            WorkspaceBackdropPreset.AURORA_SOFT
                                        } else {
                                            settings.backdropPreset
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceSm)
                                        ) {
                                            AtmospherePresetPill(
                                                label = s.settingsAtmosphereMatte,
                                                selected = matteActive,
                                                cornerDp = 2.dp,
                                                fillAlpha = 1.0f,
                                                swatchPreset = WorkspaceBackdropPreset.NONE,
                                                palette = p,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                onUpdateSettings(
                                                    settings.copy(
                                                        glassOpacity = 1.0f,
                                                        paneGlassOpacity = 1.0f,
                                                        paneGlassBlurDp = 0f,
                                                        glassGlowIntensity = 0.0f,
                                                        cornerRadiusScale = 0.25f,
                                                        surfaceContrast = 1.05f,
                                                        backdropPreset = WorkspaceBackdropPreset.NONE
                                                    )
                                                )
                                            }
                                            AtmospherePresetPill(
                                                label = s.settingsAtmosphereLiquid,
                                                selected = liquidActive,
                                                cornerDp = 8.dp,
                                                fillAlpha = 0.72f,
                                                swatchPreset = WorkspaceBackdropPreset.AURORA_SOFT,
                                                palette = p,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                onUpdateSettings(
                                                    settings.copy(
                                                        glassOpacity = 0.72f,
                                                        paneGlassOpacity = 0.76f,
                                                        paneGlassBlurDp = 20f,
                                                        glassGlowIntensity = 0.55f,
                                                        cornerRadiusScale = 1.15f,
                                                        surfaceContrast = 1.0f,
                                                        backdropPreset = WorkspaceBackdropPreset.AURORA_SOFT,
                                                        backdropBlurDp = 8f,
                                                        backdropDimOpacity = 0.38f
                                                    )
                                                )
                                            }
                                            AtmospherePresetPill(
                                                label = s.settingsAtmosphereSharp,
                                                selected = sharpActive,
                                                cornerDp = 0.dp,
                                                fillAlpha = 0.76f,
                                                swatchPreset = WorkspaceBackdropPreset.STUDIO_MESH,
                                                palette = p,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                onUpdateSettings(
                                                    settings.copy(
                                                        glassOpacity = 0.78f,
                                                        paneGlassOpacity = 0.74f,
                                                        paneGlassBlurDp = 14f,
                                                        glassGlowIntensity = 0.45f,
                                                        cornerRadiusScale = 0.0f,
                                                        surfaceContrast = 1.25f,
                                                        backdropPreset = WorkspaceBackdropPreset.STUDIO_MESH,
                                                        backdropBlurDp = 0f,
                                                        backdropDimOpacity = 0.40f
                                                    )
                                                )
                                            }
                                            AtmospherePresetPill(
                                                label = s.settingsAtmosphereWallpaper,
                                                selected = wallpaperActive,
                                                cornerDp = 6.dp,
                                                fillAlpha = 0.58f,
                                                swatchPreset = wallpaperSwatchPreset,
                                                palette = p,
                                                customBackdropColor1Hex = settings.customBackdropColor1Hex,
                                                customBackdropColor2Hex = settings.customBackdropColor2Hex,
                                                customBackdropImagePath = settings.customBackdropImagePath,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                onUpdateSettings(
                                                    settings.copy(
                                                        glassOpacity = 0.74f,
                                                        paneGlassOpacity = 0.58f,
                                                        paneGlassBlurDp = 8f,
                                                        glassGlowIntensity = 0.35f,
                                                        cornerRadiusScale = 0.90f,
                                                        backdropBlurDp = 4f,
                                                        backdropDimOpacity = 0.30f,
                                                        backdropPreset = wallpaperSwatchPreset
                                                    )
                                                )
                                            }
                                        }
                                    }

                                    // Full-bleed Workspace Backdrop Preset & Custom Gradient/Image Card
                                    SettingsCard(title = s.settingsBackdropTitle) {
                                        Text(
                                            text = s.settingsBackdropDesc,
                                            color = p.textMuted,
                                            fontSize = 10.sp,
                                            lineHeight = 13.5.sp
                                        )
                                        val presetRows = remember { WorkspaceBackdropPreset.entries.chunked(4) }
                                        Column(verticalArrangement = Arrangement.spacedBy(uiSpacing(StudioTokens.SpaceSm))) {
                                            presetRows.forEach { rowPresets ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceSm)
                                                ) {
                                                    rowPresets.forEach { preset ->
                                                        val selected = settings.backdropPreset == preset
                                                        val itemShape = StudioRoundedShape(StudioTokens.RadiusSm)
                                                        Column(
                                                            modifier = Modifier
                                                                .weight(1f)
                                                                .clip(itemShape)
                                                                .background(if (selected) p.accentPrimary.copy(alpha = 0.14f) else p.bgSurface)
                                                                .border(
                                                                    width = if (selected) 1.2.dp else StudioTokens.BorderHairline,
                                                                    color = if (selected) p.accentPrimary else p.borderSubtle,
                                                                    shape = itemShape
                                                                )
                                                                .clickable {
                                                                    onUpdateSettings(settings.copy(backdropPreset = preset))
                                                                }
                                                                .padding(StudioTokens.SpaceXs),
                                                            horizontalAlignment = Alignment.CenterHorizontally,
                                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                                        ) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .height(26.dp)
                                                                    .clip(StudioRoundedShape(StudioTokens.RadiusXs))
                                                                    .border(StudioTokens.BorderHairline, p.borderHairline, StudioRoundedShape(StudioTokens.RadiusXs))
                                                            ) {
                                                                StudioWorkspaceBackdrop(
                                                                    preset = preset,
                                                                    customColor1Hex = settings.customBackdropColor1Hex,
                                                                    customColor2Hex = settings.customBackdropColor2Hex,
                                                                    customImagePath = settings.customBackdropImagePath,
                                                                    dimOpacity = if (preset == WorkspaceBackdropPreset.NONE) 0f else (settings.backdropDimOpacity * 0.55f),
                                                                    palette = p,
                                                                    modifier = Modifier.fillMaxSize()
                                                                )
                                                                if (preset == WorkspaceBackdropPreset.CUSTOM_IMAGE && settings.customBackdropImagePath.isBlank()) {
                                                                    Icon(
                                                                        imageVector = Icons.Default.Image,
                                                                        contentDescription = null,
                                                                        tint = p.textSecondary,
                                                                        modifier = Modifier.align(Alignment.Center).size(13.dp)
                                                                    )
                                                                }
                                                            }
                                                            Text(
                                                                text = s.backdropPresetName(preset),
                                                                color = if (selected) p.accentPrimary else p.textPrimary,
                                                                fontSize = 9.sp,
                                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                    }
                                                    repeat(4 - rowPresets.size) {
                                                        Spacer(modifier = Modifier.weight(1f))
                                                    }
                                                }
                                            }
                                        }

                                        if (settings.backdropPreset == WorkspaceBackdropPreset.CUSTOM_GRADIENT) {
                                            val c1 = Color(settings.customBackdropColor1Hex)
                                            val c2 = Color(settings.customBackdropColor2Hex)
                                            val quickBackdropPairs = remember {
                                                listOf(
                                                    0xFF1D2842L to 0xFF13151FL,
                                                    0xFF281D38L to 0xFF121824L,
                                                    0xFF1A3336L to 0xFF111924L,
                                                    0xFF3B2428L to 0xFF19151CL,
                                                    0xFF3A2D1CL to 0xFF1B1618L
                                                )
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceSm),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                quickBackdropPairs.forEach { (h1, h2) ->
                                                    Box(
                                                        modifier = Modifier
                                                            .size(width = 34.dp, height = 20.dp)
                                                            .clip(StudioRoundedShape(StudioTokens.RadiusXs))
                                                            .background(Brush.linearGradient(listOf(Color(h1), Color(h2))))
                                                            .border(
                                                                width = if (settings.customBackdropColor1Hex == h1 && settings.customBackdropColor2Hex == h2) 1.5.dp else StudioTokens.BorderHairline,
                                                                color = if (settings.customBackdropColor1Hex == h1 && settings.customBackdropColor2Hex == h2) p.accentPrimary else p.borderActive,
                                                                shape = StudioRoundedShape(StudioTokens.RadiusXs)
                                                            )
                                                            .clickable {
                                                                onUpdateSettings(
                                                                    settings.copy(
                                                                        customBackdropColor1Hex = h1,
                                                                        customBackdropColor2Hex = h2
                                                                    )
                                                                )
                                                            }
                                                    )
                                                }
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceSm)
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                                                        .background(if (showBackdropColor1Picker) p.accentPrimary.copy(alpha = 0.14f) else p.bgSurface)
                                                        .border(StudioTokens.BorderHairline, if (showBackdropColor1Picker) p.accentPrimary else p.borderSubtle, StudioRoundedShape(StudioTokens.RadiusSm))
                                                        .clickable {
                                                            showBackdropColor1Picker = !showBackdropColor1Picker
                                                            if (showBackdropColor1Picker) showBackdropColor2Picker = false
                                                        }
                                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Box(modifier = Modifier.size(14.dp).clip(CircleShape).background(c1).border(StudioTokens.BorderHairline, p.borderActive, CircleShape))
                                                    Text(s.settingsBackdropColor1, color = p.textPrimary, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
                                                }
                                                Row(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                                                        .background(if (showBackdropColor2Picker) p.accentPrimary.copy(alpha = 0.14f) else p.bgSurface)
                                                        .border(StudioTokens.BorderHairline, if (showBackdropColor2Picker) p.accentPrimary else p.borderSubtle, StudioRoundedShape(StudioTokens.RadiusSm))
                                                        .clickable {
                                                            showBackdropColor2Picker = !showBackdropColor2Picker
                                                            if (showBackdropColor2Picker) showBackdropColor1Picker = false
                                                        }
                                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Box(modifier = Modifier.size(14.dp).clip(CircleShape).background(c2).border(StudioTokens.BorderHairline, p.borderActive, CircleShape))
                                                    Text(s.settingsBackdropColor2, color = p.textPrimary, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
                                                }
                                            }
                                            AnimatedVisibility(visible = showBackdropColor1Picker) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(StudioRoundedShape(StudioTokens.RadiusMd))
                                                        .background(p.bgCanvasAlt)
                                                        .border(StudioTokens.BorderHairline, p.borderHairline, StudioRoundedShape(StudioTokens.RadiusMd))
                                                        .padding(StudioTokens.SpaceMd)
                                                ) {
                                                    StudioHsvColorPicker(
                                                        color = c1,
                                                        onColorChange = { next ->
                                                            val hex = 0xFF000000L or (next.toArgb().toLong() and 0xFFFFFFL)
                                                            onUpdateSettings(settings.copy(customBackdropColor1Hex = hex))
                                                        },
                                                        showQuickSwatches = false,
                                                        svCanvasHeight = 132.dp
                                                    )
                                                }
                                            }
                                            AnimatedVisibility(visible = showBackdropColor2Picker) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(StudioRoundedShape(StudioTokens.RadiusMd))
                                                        .background(p.bgCanvasAlt)
                                                        .border(StudioTokens.BorderHairline, p.borderHairline, StudioRoundedShape(StudioTokens.RadiusMd))
                                                        .padding(StudioTokens.SpaceMd)
                                                ) {
                                                    StudioHsvColorPicker(
                                                        color = c2,
                                                        onColorChange = { next ->
                                                            val hex = 0xFF000000L or (next.toArgb().toLong() and 0xFFFFFFL)
                                                            onUpdateSettings(settings.copy(customBackdropColor2Hex = hex))
                                                        },
                                                        showQuickSwatches = false,
                                                        svCanvasHeight = 132.dp
                                                    )
                                                }
                                            }
                                        }

                                        if (settings.backdropPreset == WorkspaceBackdropPreset.CUSTOM_IMAGE) {
                                            val hasImage = settings.customBackdropImagePath.isNotBlank()
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceSm)
                                            ) {
                                                ActionPill(
                                                    text = s.settingsBackdropPickImage,
                                                    accent = p.accentPrimary,
                                                    onClick = onPickBackdropImage
                                                )
                                                if (hasImage) {
                                                    ActionPill(
                                                        text = s.settingsBackdropClearImage,
                                                        accent = p.accentArm,
                                                        onClick = onClearBackdropImage
                                                    )
                                                }
                                            }
                                            Text(
                                                text = if (hasImage) {
                                                    java.io.File(settings.customBackdropImagePath).name
                                                } else {
                                                    s.settingsBackdropImageEmpty
                                                },
                                                color = p.textMuted,
                                                fontSize = 9.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        if (settings.backdropPreset != WorkspaceBackdropPreset.NONE) {
                                            val dimVal = settings.backdropDimOpacity.coerceIn(0f, 0.85f)
                                            StudioCompactSlider(
                                                icon = Icons.Default.Opacity,
                                                label = s.settingsBackdropDim,
                                                value = dimVal,
                                                valueRange = 0f..0.85f,
                                                step = 0.05f,
                                                valueText = "${(dimVal * 100f).roundToInt()}%",
                                                accentColor = p.accentPrimary,
                                                defaultValue = 0.45f,
                                                onValueChange = { raw ->
                                                    val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0f, 0.85f)
                                                    onUpdateSettings(settings.copy(backdropDimOpacity = snapped))
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            val blurVal = settings.backdropBlurDp.coerceIn(0f, 36f)
                                            StudioCompactSlider(
                                                icon = Icons.Default.BlurOn,
                                                label = s.settingsBackdropBlur,
                                                value = blurVal,
                                                valueRange = 0f..36f,
                                                step = 2f,
                                                valueText = "${blurVal.roundToInt()} dp",
                                                accentColor = p.accentPrimary,
                                                defaultValue = 0f,
                                                onValueChange = { raw ->
                                                    val snapped = ((raw / 2f).roundToInt() * 2f).coerceIn(0f, 36f)
                                                    onUpdateSettings(settings.copy(backdropBlurDp = snapped))
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            val bgSatVal = settings.backdropSaturation.coerceIn(0.0f, 1.60f)
                                            StudioCompactSlider(
                                                icon = Icons.Default.ColorLens,
                                                label = s.settingsBackdropSaturation,
                                                value = bgSatVal,
                                                valueRange = 0.0f..1.60f,
                                                step = 0.05f,
                                                valueText = "${(bgSatVal * 100f).roundToInt()}%",
                                                accentColor = p.accentSecondary,
                                                defaultValue = 1.0f,
                                                onValueChange = { raw ->
                                                    val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.0f, 1.60f)
                                                    onUpdateSettings(settings.copy(backdropSaturation = snapped))
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            val bgScaleVal = settings.backdropScale.coerceIn(1.0f, 1.40f)
                                            StudioCompactSlider(
                                                icon = Icons.Default.AspectRatio,
                                                label = s.settingsBackdropScale,
                                                value = bgScaleVal,
                                                valueRange = 1.0f..1.40f,
                                                step = 0.02f,
                                                valueText = "${(bgScaleVal * 100f).roundToInt()}%",
                                                accentColor = p.accentPrimary,
                                                defaultValue = 1.0f,
                                                onValueChange = { raw ->
                                                    val snapped = ((raw * 50f).roundToInt() / 50f).coerceIn(1.0f, 1.40f)
                                                    onUpdateSettings(settings.copy(backdropScale = snapped))
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    }

                                    // Android 12+ Material You Monet Dynamic Color Card
                                    SettingsCard(title = s.settingsMonetTitle) {
                                        SettingsSwitchRow(
                                            label = s.settingsMonetTitle,
                                            checked = settings.useDynamicMonetColor
                                        ) { enabled ->
                                            onUpdateSettings(
                                                settings.copy(
                                                    useDynamicMonetColor = enabled,
                                                    customAccentColorHex = if (enabled) null else settings.customAccentColorHex
                                                )
                                            )
                                        }
                                        if (monetSupported && liveMonetSwatches.isNotEmpty()) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(p.scaledRadius(10.dp)))
                                                    .background(p.bgSurface)
                                                    .padding(horizontal = 10.dp, vertical = uiSpacing(7.dp)),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = s.settingsMonetWallpaperSwatches,
                                                    color = p.textSecondary,
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    liveMonetSwatches.forEach { swatch ->
                                                        Box(
                                                            modifier = Modifier
                                                                .size(14.dp)
                                                                .clip(CircleShape)
                                                                .background(swatch)
                                                                .border(0.75.dp, p.borderActive, CircleShape)
                                                        )
                                                    }
                                                }
                                            }
                                        } else if (!monetSupported) {
                                            Text(
                                                text = s.settingsMonetUnavailableNote,
                                                color = p.textMuted,
                                                fontSize = 10.sp,
                                                lineHeight = 13.5.sp
                                            )
                                        }
                                    }

                                    // All 7 SurfaceSkin Visual Theme Cards (2-column grid with live mini-preview)
                                    SettingsCard(title = s.settingsSurfaceSkin) {
                                        Column(verticalArrangement = Arrangement.spacedBy(uiSpacing(8.dp))) {
                                            SurfaceSkin.entries.chunked(2).forEach { rowSkins ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    rowSkins.forEach { skin ->
                                                        val preview = buildStudioPalette(
                                                            skin = skin,
                                                            accent = settings.accentPreset,
                                                            useDynamicMonetColor = settings.useDynamicMonetColor,
                                                            customAccentColorHex = settings.customAccentColorHex,
                                                            glassOpacity = settings.glassOpacity,
                                                            cornerRadiusScale = settings.cornerRadiusScale,
                                                            surfaceContrast = settings.surfaceContrast,
                                                            monetDarkScheme = monetDark,
                                                            monetLightScheme = monetLight,
                                                            surfaceTintHue = settings.surfaceTintHue,
                                                            surfaceTintStrength = settings.surfaceTintStrength,
                                                            surfaceWarmth = settings.surfaceWarmth,
                                                            surfaceBrightness = settings.surfaceBrightness,
                                                            accentSaturation = settings.accentSaturation,
                                                            customSecondaryAccentHex = settings.customSecondaryAccentHex,
                                                            glassGlowIntensity = settings.glassGlowIntensity
                                                        )
                                                        val selected = settings.surfaceSkin == skin
                                                        val cardShape = RoundedCornerShape(p.scaledRadius(12.dp))
                                                        val swatchShape = RoundedCornerShape(p.scaledRadius(7.dp))
                                                        val skinUsesMonet = skin == SurfaceSkin.MONET_DARK || skin == SurfaceSkin.MONET_LIGHT
                                                        Row(
                                                            modifier = Modifier
                                                                .weight(1f)
                                                                .clip(cardShape)
                                                                .background(if (selected) p.accentPrimary.copy(alpha = 0.16f) else p.bgSurface)
                                                                .border(
                                                                    width = if (selected) 1.3.dp else 0.75.dp,
                                                                    color = if (selected) p.accentPrimary else p.borderHairline,
                                                                    shape = cardShape
                                                                )
                                                                .clickable { onUpdateSettings(settings.copy(surfaceSkin = skin)) }
                                                                .padding(horizontal = 9.dp, vertical = uiSpacing(8.dp)),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                        ) {
                                                            // Live mini studio swatch preview
                                                            Column(
                                                                modifier = Modifier
                                                                    .size(width = 36.dp, height = 24.dp)
                                                                    .clip(swatchShape)
                                                                    .background(preview.bgDeepest)
                                                                    .border(0.75.dp, preview.borderActive, swatchShape)
                                                                    .padding(3.dp),
                                                                verticalArrangement = Arrangement.SpaceBetween
                                                            ) {
                                                                Box(
                                                                    modifier = Modifier
                                                                        .fillMaxWidth()
                                                                        .height(6.dp)
                                                                        .clip(StudioRoundedShape(2.dp))
                                                                        .background(preview.bgPanel)
                                                                )
                                                                Row(
                                                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                                    verticalAlignment = Alignment.CenterVertically
                                                                ) {
                                                                    Box(
                                                                        modifier = Modifier
                                                                            .size(6.dp)
                                                                            .clip(CircleShape)
                                                                            .background(preview.accentPrimary)
                                                                    )
                                                                    Box(
                                                                        modifier = Modifier
                                                                            .size(6.dp)
                                                                            .clip(CircleShape)
                                                                            .background(preview.accentSecondary)
                                                                    )
                                                                    Box(
                                                                        modifier = Modifier
                                                                            .weight(1f)
                                                                            .height(4.dp)
                                                                            .clip(StudioRoundedShape(2.dp))
                                                                            .background(preview.bgSurfaceHover)
                                                                    )
                                                                }
                                                            }
                                                            Column(
                                                                modifier = Modifier.weight(1f),
                                                                verticalArrangement = Arrangement.spacedBy(uiSpacing(1.dp))
                                                            ) {
                                                                Text(
                                                                    text = s.skinName(skin),
                                                                    color = if (selected) p.accentPrimary else p.textPrimary,
                                                                    fontSize = 11.sp,
                                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis
                                                                )
                                                                Text(
                                                                    text = when {
                                                                        skinUsesMonet -> "Material You"
                                                                        preview.isLight -> s.settingsThemeLightBadge
                                                                        else -> s.settingsThemeDarkBadge
                                                                    },
                                                                    color = p.textMuted,
                                                                    fontSize = 9.sp,
                                                                    maxLines = 1
                                                                )
                                                            }
                                                            if (selected) {
                                                                Icon(
                                                                    imageVector = Icons.Default.Check,
                                                                    contentDescription = null,
                                                                    tint = p.accentPrimary,
                                                                    modifier = Modifier.size(14.dp)
                                                                )
                                                            }
                                                        }
                                                    }
                                                    if (rowSkins.size == 1) {
                                                        Spacer(modifier = Modifier.weight(1f))
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // Free Tone & Palette Studio: Primary + Secondary Accent HSV Pickers & Quick Swatches
                                    SettingsCard(title = s.settingsAccentColor) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            AccentPreset.entries.forEach { preset ->
                                                val selected = settings.customAccentColorHex == null && settings.accentPreset == preset
                                                val c = Color(preset.primaryHex)
                                                val chipShape = RoundedCornerShape(p.scaledRadius(12.dp))
                                                Column(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(chipShape)
                                                        .background(if (selected) c.copy(alpha = 0.18f) else p.bgSurface)
                                                        .border(
                                                            width = if (selected) 1.2.dp else 0.dp,
                                                            color = if (selected) c else Color.Transparent,
                                                            shape = chipShape
                                                        )
                                                        .clickable {
                                                            onUpdateSettings(
                                                                settings.copy(
                                                                    accentPreset = preset,
                                                                    customAccentColorHex = null
                                                                )
                                                            )
                                                        }
                                                        .padding(vertical = uiSpacing(8.dp)),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(uiSpacing(4.dp))
                                                ) {
                                                    Box(modifier = Modifier.size(14.dp).clip(CircleShape).background(c))
                                                    Text(
                                                        text = s.accentName(preset),
                                                        color = if (selected) c else p.textSecondary,
                                                        fontSize = 10.sp,
                                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }

                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(StudioTokens.BorderHairline)
                                                .background(p.borderHairline)
                                        )

                                        // Primary Accent Free Picker Row
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(14.dp)
                                                        .clip(CircleShape)
                                                        .background(p.accentPrimary)
                                                        .border(StudioTokens.BorderHairline, p.borderActive, CircleShape)
                                                )
                                                Text(
                                                    text = s.settingsPrimaryAccentTitle,
                                                    color = p.textPrimary,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                val activeHex = settings.customAccentColorHex
                                                    ?: (p.accentPrimary.toArgb().toLong() and 0xFFFFFFL)
                                                Text(
                                                    text = "#%06X".format(activeHex and 0xFFFFFFL),
                                                    color = p.accentPrimary,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceSm),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                if (settings.customAccentColorHex != null) {
                                                    ActionPill(
                                                        text = s.settingsCustomAccentReset,
                                                        accent = p.textSecondary
                                                    ) {
                                                        onUpdateSettings(settings.copy(customAccentColorHex = null))
                                                    }
                                                }
                                                ActionPill(
                                                    text = if (showPrimaryColorPicker) s.settingsCloseColorPicker else s.settingsOpenColorPicker,
                                                    accent = p.accentPrimary
                                                ) {
                                                    showPrimaryColorPicker = !showPrimaryColorPicker
                                                }
                                            }
                                        }

                                        Column(verticalArrangement = Arrangement.spacedBy(uiSpacing(8.dp))) {
                                            CUSTOM_ACCENT_SWATCHES.chunked(6).forEach { rowHues ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    rowHues.forEach { hex ->
                                                        val swatchColor = Color(hex)
                                                        val chosen = settings.customAccentColorHex == hex
                                                        Box(
                                                            modifier = Modifier
                                                                .size(28.dp)
                                                                .clip(CircleShape)
                                                                .background(swatchColor)
                                                                .border(
                                                                    width = if (chosen) 2.2.dp else 0.75.dp,
                                                                    color = if (chosen) p.textPrimary else p.borderSubtle,
                                                                    shape = CircleShape
                                                                )
                                                                .clickable {
                                                                    onUpdateSettings(settings.copy(customAccentColorHex = hex))
                                                                },
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            if (chosen) {
                                                                Icon(
                                                                    imageVector = Icons.Default.Check,
                                                                    contentDescription = null,
                                                                    tint = p.onAccent,
                                                                    modifier = Modifier.size(14.dp)
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        AnimatedVisibility(visible = showPrimaryColorPicker) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = uiSpacing(StudioTokens.SpaceXs))
                                                    .clip(StudioRoundedShape(StudioTokens.RadiusMd))
                                                    .background(p.bgCanvasAlt)
                                                    .border(StudioTokens.BorderHairline, p.borderHairline, StudioRoundedShape(StudioTokens.RadiusMd))
                                                    .padding(StudioTokens.SpaceMd)
                                            ) {
                                                StudioHsvColorPicker(
                                                    color = settings.customAccentColorHex?.let { Color(it) } ?: p.accentPrimary,
                                                    onColorChange = { nextColor ->
                                                        val hex = 0xFF000000L or (nextColor.toArgb().toLong() and 0xFFFFFFL)
                                                        onUpdateSettings(settings.copy(customAccentColorHex = hex))
                                                    },
                                                    onReset = if (settings.customAccentColorHex != null) {
                                                        { onUpdateSettings(settings.copy(customAccentColorHex = null)) }
                                                    } else null,
                                                    resetLabel = s.settingsCustomAccentReset,
                                                    showQuickSwatches = false,
                                                    svCanvasHeight = 136.dp
                                                )
                                            }
                                        }

                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(StudioTokens.BorderHairline)
                                                .background(p.borderHairline)
                                        )

                                        // Secondary Accent Free Picker Row (null = auto-harmonize with primary)
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(14.dp)
                                                        .clip(CircleShape)
                                                        .background(p.accentSecondary)
                                                        .border(StudioTokens.BorderHairline, p.borderActive, CircleShape)
                                                )
                                                Text(
                                                    text = s.settingsSecondaryAccentTitle,
                                                    color = p.textPrimary,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                val secHex = settings.customSecondaryAccentHex
                                                Text(
                                                    text = if (secHex != null) {
                                                        "#%06X".format(secHex and 0xFFFFFFL)
                                                    } else {
                                                        s.settingsSecondaryAccentAuto
                                                    },
                                                    color = if (secHex != null) p.accentSecondary else p.textMuted,
                                                    fontFamily = if (secHex != null) FontFamily.Monospace else FontFamily.Default,
                                                    fontSize = 10.sp,
                                                    fontWeight = if (secHex != null) FontWeight.SemiBold else FontWeight.Normal
                                                )
                                            }
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceSm),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                if (settings.customSecondaryAccentHex != null) {
                                                    ActionPill(
                                                        text = s.settingsCustomAccentReset,
                                                        accent = p.textSecondary
                                                    ) {
                                                        onUpdateSettings(settings.copy(customSecondaryAccentHex = null))
                                                    }
                                                }
                                                ActionPill(
                                                    text = if (showSecondaryColorPicker) s.settingsCloseColorPicker else s.settingsOpenColorPicker,
                                                    accent = p.accentSecondary
                                                ) {
                                                    showSecondaryColorPicker = !showSecondaryColorPicker
                                                }
                                            }
                                        }

                                        AnimatedVisibility(visible = showSecondaryColorPicker) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = uiSpacing(StudioTokens.SpaceXs))
                                                    .clip(StudioRoundedShape(StudioTokens.RadiusMd))
                                                    .background(p.bgCanvasAlt)
                                                    .border(StudioTokens.BorderHairline, p.borderHairline, StudioRoundedShape(StudioTokens.RadiusMd))
                                                    .padding(StudioTokens.SpaceMd)
                                            ) {
                                                StudioHsvColorPicker(
                                                    color = settings.customSecondaryAccentHex?.let { Color(it) } ?: p.accentSecondary,
                                                    onColorChange = { nextColor ->
                                                        val hex = 0xFF000000L or (nextColor.toArgb().toLong() and 0xFFFFFFL)
                                                        onUpdateSettings(settings.copy(customSecondaryAccentHex = hex))
                                                    },
                                                    onReset = if (settings.customSecondaryAccentHex != null) {
                                                        { onUpdateSettings(settings.copy(customSecondaryAccentHex = null)) }
                                                    } else null,
                                                    resetLabel = s.settingsCustomAccentReset,
                                                    showQuickSwatches = true,
                                                    svCanvasHeight = 132.dp
                                                )
                                            }
                                        }
                                    }

                                    // Free Surface Tone & Atmosphere Workshop
                                    SettingsCard(title = s.settingsSurfaceToneTitle) {
                                        val hasCustomTone = settings.surfaceTintHue >= 0f ||
                                            settings.surfaceTintStrength > 0.005f ||
                                            abs(settings.surfaceWarmth) > 0.005f ||
                                            abs(settings.surfaceBrightness) > 0.005f ||
                                            abs(settings.accentSaturation - 1.0f) > 0.005f
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = s.settingsSurfaceTintHue,
                                                color = p.textPrimary,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Medium
                                            )
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceSm),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = if (settings.surfaceTintHue >= 0f) {
                                                        "${settings.surfaceTintHue.roundToInt()}°"
                                                    } else {
                                                        s.settingsSurfaceTintFollowSkin
                                                    },
                                                    color = if (settings.surfaceTintHue >= 0f) p.accentPrimary else p.textMuted,
                                                    fontSize = 10.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                if (settings.surfaceTintHue >= 0f || settings.surfaceTintStrength > 0.005f) {
                                                    ActionPill(
                                                        text = s.settingsSurfaceTintRestoreSkin,
                                                        accent = p.textSecondary
                                                    ) {
                                                        onUpdateSettings(
                                                            settings.copy(
                                                                surfaceTintHue = -1f,
                                                                surfaceTintStrength = 0f
                                                            )
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        SurfaceHueSliderBar(
                                            hue = settings.surfaceTintHue,
                                            onHueSelected = { nextHue ->
                                                val nextStrength = if (settings.surfaceTintStrength <= 0.005f) {
                                                    0.32f
                                                } else {
                                                    settings.surfaceTintStrength
                                                }
                                                onUpdateSettings(
                                                    settings.copy(
                                                        surfaceTintHue = nextHue.coerceIn(0f, 360f),
                                                        surfaceTintStrength = nextStrength
                                                    )
                                                )
                                            }
                                        )

                                        StudioCompactSlider(
                                            icon = Icons.Default.Opacity,
                                            label = s.settingsSurfaceTintStrength,
                                            value = settings.surfaceTintStrength.coerceIn(0f, 1f),
                                            valueRange = 0f..1f,
                                            step = 0.02f,
                                            valueText = "${(settings.surfaceTintStrength.coerceIn(0f, 1f) * 100f).roundToInt()}%",
                                            accentColor = p.accentPrimary,
                                            defaultValue = 0f,
                                            onValueChange = { raw ->
                                                val snapped = ((raw * 50f).roundToInt() / 50f).coerceIn(0f, 1f)
                                                val nextHue = if (snapped > 0.005f && settings.surfaceTintHue < 0f) {
                                                    colorToHueDegrees(p.accentPrimary)
                                                } else {
                                                    settings.surfaceTintHue
                                                }
                                                onUpdateSettings(
                                                    settings.copy(
                                                        surfaceTintHue = nextHue,
                                                        surfaceTintStrength = snapped
                                                    )
                                                )
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )

                                        val warmthVal = settings.surfaceWarmth.coerceIn(-1f, 1f)
                                        val warmthPct = (warmthVal * 100f).roundToInt()
                                        val warmthTag = when {
                                            warmthPct <= -10 -> s.settingsSurfaceWarmthCool
                                            warmthPct >= 10 -> s.settingsSurfaceWarmthWarm
                                            else -> s.settingsSurfaceWarmthNeutral
                                        }
                                        StudioCompactSlider(
                                            icon = Icons.Default.Thermostat,
                                            label = s.settingsSurfaceWarmth,
                                            value = warmthVal,
                                            valueRange = -1f..1f,
                                            step = 0.05f,
                                            valueText = "${if (warmthPct > 0) "+" else ""}${warmthPct}% · $warmthTag",
                                            accentColor = when {
                                                warmthPct < -5 -> p.accentPluginClap
                                                warmthPct > 5 -> p.accentLanBridge
                                                else -> p.accentPrimary
                                            },
                                            defaultValue = 0f,
                                            onValueChange = { raw ->
                                                val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(-1f, 1f)
                                                onUpdateSettings(settings.copy(surfaceWarmth = snapped))
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )

                                        val brightVal = settings.surfaceBrightness.coerceIn(-0.25f, 0.25f)
                                        val brightPct = (brightVal * 100f).roundToInt()
                                        StudioCompactSlider(
                                            icon = Icons.Default.BrightnessMedium,
                                            label = s.settingsSurfaceBrightness,
                                            value = brightVal,
                                            valueRange = -0.25f..0.25f,
                                            step = 0.01f,
                                            valueText = "${if (brightPct > 0) "+" else ""}$brightPct%",
                                            accentColor = p.accentPrimary,
                                            defaultValue = 0f,
                                            onValueChange = { raw ->
                                                val snapped = ((raw * 100f).roundToInt() / 100f).coerceIn(-0.25f, 0.25f)
                                                onUpdateSettings(settings.copy(surfaceBrightness = snapped))
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )

                                        val satVal = settings.accentSaturation.coerceIn(0.35f, 1.45f)
                                        val satPct = (satVal * 100f).roundToInt()
                                        val satTag = when {
                                            satPct <= 82 -> s.settingsAccentSatMuted
                                            satPct >= 118 -> s.settingsAccentSatVivid
                                            else -> s.settingsAccentSatStandard
                                        }
                                        StudioCompactSlider(
                                            icon = Icons.Default.ColorLens,
                                            label = s.settingsAccentSaturation,
                                            value = satVal,
                                            valueRange = 0.35f..1.45f,
                                            step = 0.05f,
                                            valueText = "$satPct% · $satTag",
                                            accentColor = p.accentSecondary,
                                            defaultValue = 1.0f,
                                            onValueChange = { raw ->
                                                val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.35f, 1.45f)
                                                onUpdateSettings(settings.copy(accentSaturation = snapped))
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )

                                        if (hasCustomTone) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.End
                                            ) {
                                                ActionPill(
                                                    text = s.settingsSurfaceToneReset,
                                                    accent = p.accentAmber
                                                ) {
                                                    onUpdateSettings(
                                                        settings.copy(
                                                            surfaceTintHue = -1f,
                                                            surfaceTintStrength = 0f,
                                                            surfaceWarmth = 0f,
                                                            surfaceBrightness = 0f,
                                                            accentSaturation = 1.0f
                                                        )
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Deep Style Tuning: Glass Opacity, Corner Roundness, Surface Contrast
                                    SettingsCard(title = s.settingsThemeTuningTitle) {
                                        StudioCompactSlider(
                                            icon = Icons.Default.BlurOn,
                                            label = s.settingsGlassOpacity,
                                            value = settings.glassOpacity.coerceIn(0.55f, 1.00f),
                                            valueRange = 0.55f..1.00f,
                                            step = 0.05f,
                                            valueText = "${(settings.glassOpacity.coerceIn(0.55f, 1.00f) * 100f).roundToInt()}%",
                                            accentColor = p.accentPrimary,
                                            defaultValue = 0.88f,
                                            onValueChange = { raw ->
                                                val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.55f, 1.00f)
                                                onUpdateSettings(settings.copy(glassOpacity = snapped))
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        val glowVal = settings.glassGlowIntensity.coerceIn(0.0f, 1.0f)
                                        StudioCompactSlider(
                                            icon = Icons.Default.AutoAwesome,
                                            label = s.settingsGlassGlow,
                                            value = glowVal,
                                            valueRange = 0.0f..1.0f,
                                            step = 0.05f,
                                            valueText = "${(glowVal * 100f).roundToInt()}%",
                                            accentColor = p.accentPrimary,
                                            defaultValue = 0.38f,
                                            onValueChange = { raw ->
                                                val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.0f, 1.0f)
                                                onUpdateSettings(settings.copy(glassGlowIntensity = snapped))
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        val paneOpacityVal = settings.paneGlassOpacity.coerceIn(0.25f, 1.00f)
                                        StudioCompactSlider(
                                            icon = Icons.Default.Layers,
                                            label = s.settingsPaneGlassOpacity,
                                            value = paneOpacityVal,
                                            valueRange = 0.25f..1.00f,
                                            step = 0.05f,
                                            valueText = "${(paneOpacityVal * 100f).roundToInt()}%",
                                            accentColor = p.accentPrimary,
                                            defaultValue = 0.84f,
                                            onValueChange = { raw ->
                                                val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.25f, 1.00f)
                                                onUpdateSettings(settings.copy(paneGlassOpacity = snapped))
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        val paneBlurVal = settings.paneGlassBlurDp.coerceIn(0f, 32f)
                                        StudioCompactSlider(
                                            icon = Icons.Default.BlurOn,
                                            label = s.settingsPaneGlassBlur,
                                            value = paneBlurVal,
                                            valueRange = 0f..32f,
                                            step = 2f,
                                            valueText = "${paneBlurVal.roundToInt()} dp",
                                            accentColor = p.accentPrimary,
                                            defaultValue = 16f,
                                            onValueChange = { raw ->
                                                val snapped = ((raw / 2f).roundToInt() * 2f).coerceIn(0f, 32f)
                                                onUpdateSettings(settings.copy(paneGlassBlurDp = snapped))
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        val cornerVal = settings.cornerRadiusScale.coerceIn(0.0f, 1.50f)
                                        val cornerLabel = if (cornerVal < 0.02f) {
                                            if (isZhTone) "0% (方角)" else "0% (Square)"
                                        } else {
                                            "${(cornerVal * 100f).roundToInt()}%"
                                        }
                                        StudioCompactSlider(
                                            icon = Icons.Default.RoundedCorner,
                                            label = s.settingsCornerRoundness,
                                            value = cornerVal,
                                            valueRange = 0.0f..1.50f,
                                            step = 0.05f,
                                            valueText = cornerLabel,
                                            accentColor = p.accentPrimary,
                                            defaultValue = 1.00f,
                                            onValueChange = { raw ->
                                                val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.0f, 1.50f)
                                                onUpdateSettings(settings.copy(cornerRadiusScale = snapped))
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        StudioCompactSlider(
                                            icon = Icons.Default.Contrast,
                                            label = s.settingsSurfaceContrast,
                                            value = settings.surfaceContrast.coerceIn(0.60f, 1.50f),
                                            valueRange = 0.60f..1.50f,
                                            step = 0.05f,
                                            valueText = "${(settings.surfaceContrast.coerceIn(0.60f, 1.50f) * 100f).roundToInt()}%",
                                            accentColor = p.accentPrimary,
                                            defaultValue = 1.00f,
                                            onValueChange = { raw ->
                                                val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.60f, 1.50f)
                                                onUpdateSettings(settings.copy(surfaceContrast = snapped))
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }

                                    // UI SCALE: Only commits on finger release / step click (onValueChangeFinished)!
                                    SettingsCard(title = s.settingsUiScale) {
                                        // One-tap Density Presets (Compact / Standard / Relaxed)
                                        Column(verticalArrangement = Arrangement.spacedBy(uiSpacing(StudioTokens.SpaceXs))) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = s.settingsDensityPresetsTitle,
                                                    color = p.textPrimary,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                Text(
                                                    text = s.settingsDensityCompactHint,
                                                    color = p.textMuted,
                                                    fontSize = 9.5.sp
                                                )
                                            }
                                            val densityPresets = listOf(
                                                Triple(s.settingsDensityCompact, Triple(0.76f, 0.88f, 0.75f), "compact"),
                                                Triple(s.settingsDensityStandard, Triple(1.0f, 1.0f, 1.0f), "standard"),
                                                Triple(s.settingsDensityRelaxed, Triple(1.15f, 1.08f, 1.15f), "relaxed")
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceSm)) {
                                                densityPresets.forEach { (label, values, _) ->
                                                    val (spScale, btnScale, rScale) = values
                                                    val isActive = abs(settings.uiSpacingScale - spScale) < 0.03f &&
                                                        abs(settings.uiButtonScale - btnScale) < 0.03f &&
                                                        abs(settings.cornerRadiusScale - rScale) < 0.05f
                                                    SegmentedChoice(
                                                        text = label,
                                                        selected = isActive,
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        onDraftUiSpacingScaleChange(spScale)
                                                        onDraftUiButtonScaleChange(btnScale)
                                                        onUpdateSettings(
                                                            settings.copy(
                                                                uiSpacingScale = spScale,
                                                                uiButtonScale = btnScale,
                                                                cornerRadiusScale = rScale
                                                            )
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        HorizontalDivider(color = p.borderHairline, thickness = StudioTokens.BorderHairline)
                                        val latestDraftScaleRef = remember { floatArrayOf(draftUiScale) }
                                        SideEffect { latestDraftScaleRef[0] = draftUiScale }
                                        StudioCompactSlider(
                                            icon = Icons.Default.ZoomIn,
                                            label = s.settingsUiScale,
                                            value = draftUiScale,
                                            valueRange = 0.60f..1.25f,
                                            step = 0.05f,
                                            valueText = "${(draftUiScale * 100).roundToInt()}%",
                                            accentColor = if (abs(draftUiScale - settings.uiScale) > 0.005f) p.accentAmber else p.accentPrimary,
                                            defaultValue = 1.0f,
                                            onValueChange = { raw ->
                                                val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.60f, 1.25f)
                                                latestDraftScaleRef[0] = snapped
                                                onDraftUiScaleChange(snapped)
                                            },
                                            onValueChangeFinished = {
                                                val committed = latestDraftScaleRef[0].coerceIn(0.60f, 1.25f)
                                                if (abs(committed - settings.uiScale) > 0.001f) {
                                                    onUpdateSettings(settings.copy(uiScale = committed))
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            listOf(0.60f to "60%", 0.85f to "85%", 1.0f to "100%", 1.25f to "125%").forEach { (sc, lbl) ->
                                                SegmentedChoice(
                                                    text = lbl,
                                                    selected = abs(settings.uiScale - sc) < 0.02f,
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    latestDraftScaleRef[0] = sc
                                                    onDraftUiScaleChange(sc)
                                                    onUpdateSettings(settings.copy(uiScale = sc))
                                                }
                                            }
                                        }
                                    }

                                    // BUTTON SIZE & SPACING DENSITY: draft while sliding, commit on release!
                                    SettingsCard(
                                        title = if (settings.language == AppLanguage.ZH_CN) "按钮尺寸与界面间距" else "Button Size & Spacing"
                                    ) {
                                        val isZhUiTuning = settings.language == AppLanguage.ZH_CN
                                        val latestDraftButtonRef = remember { floatArrayOf(draftUiButtonScale) }
                                        val latestDraftSpacingRef = remember { floatArrayOf(draftUiSpacingScale) }
                                        SideEffect {
                                            latestDraftButtonRef[0] = draftUiButtonScale
                                            latestDraftSpacingRef[0] = draftUiSpacingScale
                                        }
                                        StudioCompactSlider(
                                            icon = Icons.Default.TouchApp,
                                            label = if (isZhUiTuning) "按钮尺寸" else "Button Size",
                                            value = draftUiButtonScale,
                                            valueRange = 0.70f..1.20f,
                                            step = 0.05f,
                                            valueText = "${(draftUiButtonScale * 100).roundToInt()}%",
                                            accentColor = if (abs(draftUiButtonScale - settings.uiButtonScale) > 0.005f) p.accentAmber else p.accentPrimary,
                                            defaultValue = 1.0f,
                                            onValueChange = { raw ->
                                                val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.70f, 1.20f)
                                                latestDraftButtonRef[0] = snapped
                                                onDraftUiButtonScaleChange(snapped)
                                            },
                                            onValueChangeFinished = {
                                                val committed = latestDraftButtonRef[0].coerceIn(0.70f, 1.20f)
                                                if (abs(committed - settings.uiButtonScale) > 0.001f) {
                                                    onUpdateSettings(settings.copy(uiButtonScale = committed))
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            listOf(0.70f to "70%", 0.85f to "85%", 1.0f to "100%", 1.20f to "120%").forEach { (sc, lbl) ->
                                                SegmentedChoice(
                                                    text = lbl,
                                                    selected = abs(settings.uiButtonScale - sc) < 0.02f,
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    latestDraftButtonRef[0] = sc
                                                    onDraftUiButtonScaleChange(sc)
                                                    onUpdateSettings(settings.copy(uiButtonScale = sc))
                                                }
                                            }
                                        }
                                        StudioCompactSlider(
                                            icon = Icons.Default.Straighten,
                                            label = if (isZhUiTuning) "界面间距" else "UI Spacing",
                                            value = draftUiSpacingScale,
                                            valueRange = 0.60f..1.20f,
                                            step = 0.05f,
                                            valueText = "${(draftUiSpacingScale * 100).roundToInt()}%",
                                            accentColor = if (abs(draftUiSpacingScale - settings.uiSpacingScale) > 0.005f) p.accentAmber else p.accentPrimary,
                                            defaultValue = 1.0f,
                                            onValueChange = { raw ->
                                                val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.60f, 1.20f)
                                                latestDraftSpacingRef[0] = snapped
                                                onDraftUiSpacingScaleChange(snapped)
                                            },
                                            onValueChangeFinished = {
                                                val committed = latestDraftSpacingRef[0].coerceIn(0.60f, 1.20f)
                                                if (abs(committed - settings.uiSpacingScale) > 0.001f) {
                                                    onUpdateSettings(settings.copy(uiSpacingScale = committed))
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            listOf(0.60f to "60%", 0.80f to "80%", 1.0f to "100%", 1.20f to "120%").forEach { (sc, lbl) ->
                                                SegmentedChoice(
                                                    text = lbl,
                                                    selected = abs(settings.uiSpacingScale - sc) < 0.02f,
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    latestDraftSpacingRef[0] = sc
                                                    onDraftUiSpacingScaleChange(sc)
                                                    onUpdateSettings(settings.copy(uiSpacingScale = sc))
                                                }
                                            }
                                        }
                                    }

                                    SettingsCard(title = s.settingsAnimationSpeed) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                            AnimationSpeed.entries.forEach { sp ->
                                                SegmentedChoice(
                                                    text = s.animSpeedName(sp),
                                                    selected = settings.animationSpeed == sp,
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    onUpdateSettings(settings.copy(animationSpeed = sp))
                                                }
                                            }
                                        }
                                        HorizontalDivider(
                                            color = p.borderHairline,
                                            thickness = StudioTokens.BorderHairline,
                                            modifier = Modifier.padding(vertical = uiSpacing(4.dp))
                                        )
                                        val isZhTheme = settings.language == AppLanguage.ZH_CN
                                        SettingsSwitchRow(
                                            label = if (isZhTheme) "回到开头与循环回绕平滑动画" else "Smooth Return-to-Start & Loop Wrap",
                                            checked = settings.smoothReturnAndLoopScrollAnimation
                                        ) { on ->
                                            onUpdateSettings(settings.copy(smoothReturnAndLoopScrollAnimation = on))
                                        }
                                        Text(
                                            text = if (isZhTheme) "点击“回到开头”（含播放中）及循环回到起点时，启用时间轴平滑滚动过渡。"
                                            else "Animate timeline scroll smoothly when returning to start (including during playback) and on loop wrap-around.",
                                            color = p.textMuted,
                                            fontSize = 10.sp
                                        )
                                        HorizontalDivider(
                                            color = p.borderHairline,
                                            thickness = StudioTokens.BorderHairline,
                                            modifier = Modifier.padding(vertical = uiSpacing(4.dp))
                                        )
                                        SettingsSwitchRow(
                                            label = if (isZhTheme) "独立记忆设备机架与钢琴卷帘高度" else "Independent Rack & Piano Roll Heights",
                                            checked = settings.independentDockHeights
                                        ) { on ->
                                            onUpdateSettings(settings.copy(independentDockHeights = on))
                                        }
                                        Text(
                                            text = if (isZhTheme) "开启后，底部设备机架与钢琴卷帘各自记住上次调整的高度，切换标签自动恢复。"
                                            else "When enabled, Device Rack and Piano Roll remember their own heights and restore automatically when switching tabs.",
                                            color = p.textMuted,
                                            fontSize = 10.sp
                                        )
                                    }

                                    // Signature IridesWave ("光波") Waveform Style & Detail Customization with Live Preview!
                                    SettingsCard(title = s.settingsWaveformStyle) {
                                        val previewPeaks = remember {
                                            List(192) { i ->
                                                val t = i / 192.0
                                                val env = kotlin.math.sin(t * Math.PI).toFloat().coerceAtLeast(0.12f)
                                                val pulse = kotlin.math.abs(kotlin.math.sin(t * 24.0) * kotlin.math.cos(t * 7.5)).toFloat()
                                                (0.14f + env * (0.28f + 0.58f * pulse)).coerceIn(0.08f, 0.98f)
                                            }
                                        }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(52.dp)
                                                .clip(StudioRoundedShape(12.dp))
                                                .background(p.bgDeepest)
                                                .padding(horizontal = 8.dp, vertical = uiSpacing(4.dp))
                                        ) {
                                            androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                                                drawStudioWaveform(
                                                    peaks = previewPeaks,
                                                    clipColor = p.accentPrimary,
                                                    accentPrimary = p.accentPrimary,
                                                    accentSecondary = p.accentSecondary,
                                                    isLight = p.isLight,
                                                    style = settings.waveformStyle,
                                                    detail = settings.waveformDetail
                                                )
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            WaveformStyle.entries.forEach { ws ->
                                                SegmentedChoice(
                                                    text = s.waveformStyleName(ws),
                                                    selected = settings.waveformStyle == ws,
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    onUpdateSettings(settings.copy(waveformStyle = ws))
                                                }
                                            }
                                        }
                                    }

                                    SettingsCard(title = s.settingsWaveformDetail) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            WaveformDetail.entries.forEach { wd ->
                                                SegmentedChoice(
                                                    text = s.waveformDetailName(wd),
                                                    selected = settings.waveformDetail == wd,
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    onUpdateSettings(settings.copy(waveformDetail = wd))
                                                }
                                            }
                                        }
                                    }

                                    SettingsCard(title = s.settingsScreenOrientation) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            AppScreenOrientation.entries.forEach { orient ->
                                                SegmentedChoice(
                                                    text = s.screenOrientationName(orient),
                                                    selected = settings.screenOrientation == orient,
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    onUpdateSettings(settings.copy(screenOrientation = orient))
                                                }
                                            }
                                        }
                                        Text(
                                            text = s.settingsScreenOrientationDesc,
                                            color = p.textMuted,
                                            fontSize = 10.sp,
                                            lineHeight = 14.sp
                                        )
                                    }

                                    SettingsCard(title = s.settingsWorkspaceSection) {
                                        SettingsSwitchRow(
                                            label = s.settingsDockingWorkspace,
                                            checked = settings.enableDockingWorkspace
                                        ) {
                                            onUpdateSettings(settings.copy(enableDockingWorkspace = it))
                                        }
                                        Text(
                                            text = s.settingsDockingWorkspaceDesc,
                                            color = p.textMuted,
                                            fontSize = 10.sp,
                                            lineHeight = 14.sp
                                        )
                                        Text(
                                            text = s.settingsDockingWorkspaceFallbackHint,
                                            color = p.accentAmber.copy(alpha = 0.85f),
                                            fontSize = 10.sp,
                                            lineHeight = 14.sp
                                        )
                                        HorizontalDivider(color = p.borderHairline, thickness = StudioTokens.BorderHairline)
                                        SettingsRow(label = s.settingsRackLayoutOrientation) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                RackLayoutOrientation.entries.forEach { mode ->
                                                    SegmentedChoice(
                                                        text = s.rackLayoutOrientationName(mode),
                                                        selected = settings.rackLayoutOrientation == mode
                                                    ) {
                                                        onUpdateSettings(settings.copy(rackLayoutOrientation = mode))
                                                    }
                                                }
                                            }
                                        }
                                        Text(
                                            text = s.settingsRackLayoutOrientationDesc,
                                            color = p.textMuted,
                                            fontSize = 10.sp,
                                            lineHeight = 14.sp
                                        )
                                        HorizontalDivider(color = p.borderHairline, thickness = StudioTokens.BorderHairline)
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            ActionPill(
                                                text = s.settingsDockSavePreset,
                                                accent = p.accentPrimary
                                            ) {
                                                val encoded = settings.dockLayoutEncoded.ifBlank {
                                                    DockLayoutCodec.encode(DockTreeOps.defaultSnapshot())
                                                }
                                                val name = "${s.settingsDockLayoutPresets} ${settings.dockPresets.size + 1}"
                                                val next = (settings.dockPresets + DockLayoutPreset(name, encoded)).takeLast(8)
                                                onUpdateSettings(settings.copy(dockPresets = next))
                                            }
                                            ActionPill(
                                                text = s.settingsDockResetLayout,
                                                accent = p.accentSecondary
                                            ) {
                                                onUpdateSettings(
                                                    settings.copy(
                                                        dockLayoutEncoded = DockLayoutCodec.encode(DockTreeOps.defaultSnapshot())
                                                    )
                                                )
                                            }
                                        }
                                        if (settings.dockPresets.isNotEmpty()) {
                                            Text(
                                                text = s.settingsDockLayoutPresets,
                                                color = p.textMuted,
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            settings.dockPresets.forEach { preset ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Text(
                                                        text = preset.name,
                                                        color = p.textPrimary,
                                                        fontSize = 10.5.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    ActionPill(
                                                        text = s.settingsDockPresetLoad,
                                                        accent = p.accentPrimary
                                                    ) {
                                                        onUpdateSettings(settings.copy(dockLayoutEncoded = preset.encoded))
                                                    }
                                                    ActionPill(
                                                        text = s.settingsDockPresetDelete,
                                                        accent = p.textMuted
                                                    ) {
                                                        onUpdateSettings(
                                                            settings.copy(dockPresets = settings.dockPresets.filterNot { it.name == preset.name && it.encoded == preset.encoded })
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    SettingsCard(title = s.settingsClipNotePreviewColor) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            ClipNotePreviewColorMode.entries.forEach { cm ->
                                                SegmentedChoice(
                                                    text = s.clipNotePreviewColorModeName(cm),
                                                    selected = settings.clipNotePreviewColorMode == cm,
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    onUpdateSettings(settings.copy(clipNotePreviewColorMode = cm))
                                                }
                                            }
                                        }
                                        SettingsSwitchRow(
                                            label = s.settingsPianoRollVocalWaveform,
                                            checked = settings.pianoRollShowVocalWaveform
                                        ) {
                                            onUpdateSettings(settings.copy(pianoRollShowVocalWaveform = it))
                                        }
                                    }
                                }

                                // ---------- 3. TRACKS & EDITING ----------
                                SettingsCategory.TRACKS -> {
                                    SettingsCard(title = s.settingsDefaultBlankTrackType) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            listOf(TrackType.MIDI, TrackType.AUDIO, TrackType.VOCAL).forEach { tt ->
                                                SegmentedChoice(
                                                    text = s.blankTrackTypeName(tt),
                                                    selected = settings.defaultBlankProjectTrackType == tt,
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    onUpdateSettings(settings.copy(defaultBlankProjectTrackType = tt))
                                                }
                                            }
                                        }
                                        Text(
                                            text = s.settingsDefaultBlankTrackTypeDesc,
                                            color = p.textMuted,
                                            fontSize = 10.sp,
                                            lineHeight = 14.sp
                                        )
                                    }

                                    SettingsCard(title = s.settingsTrackColorMode) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            TrackColorMode.entries.forEach { mode ->
                                                SegmentedChoice(
                                                    text = s.trackColorModeName(mode),
                                                    selected = settings.trackColorMode == mode,
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    onUpdateSettings(settings.copy(trackColorMode = mode))
                                                }
                                            }
                                        }

                                        if (settings.trackColorMode == TrackColorMode.FIXED) {
                                            var showFixedTrackPicker by remember { mutableStateOf(false) }
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(top = uiSpacing(4.dp)),
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                STUDIO_COLOR_SWATCHES.forEach { col ->
                                                    val chosen = settings.fixedTrackColorHex == col
                                                    Box(
                                                        modifier = Modifier
                                                            .size(24.dp)
                                                            .clip(CircleShape)
                                                            .background(Color(col))
                                                            .border(
                                                                width = if (chosen) 2.2.dp else 0.dp,
                                                                color = if (chosen) p.textPrimary else Color.Transparent,
                                                                shape = CircleShape
                                                            )
                                                            .clickable { onUpdateSettings(settings.copy(fixedTrackColorHex = col)) }
                                                    )
                                                }
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceSm)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(12.dp)
                                                            .clip(CircleShape)
                                                            .background(Color(settings.fixedTrackColorHex))
                                                            .border(StudioTokens.BorderHairline, p.borderActive, CircleShape)
                                                    )
                                                    Text(
                                                        text = "#%06X".format(settings.fixedTrackColorHex and 0xFFFFFFL),
                                                        color = p.textSecondary,
                                                        fontFamily = FontFamily.Monospace,
                                                        fontSize = 10.sp
                                                    )
                                                }
                                                ActionPill(
                                                    text = if (showFixedTrackPicker) s.settingsCloseColorPicker else s.settingsFixedColorPickerToggle,
                                                    accent = Color(settings.fixedTrackColorHex)
                                                ) {
                                                    showFixedTrackPicker = !showFixedTrackPicker
                                                }
                                            }
                                            AnimatedVisibility(visible = showFixedTrackPicker) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(StudioRoundedShape(StudioTokens.RadiusMd))
                                                        .background(p.bgCanvasAlt)
                                                        .border(StudioTokens.BorderHairline, p.borderHairline, StudioRoundedShape(StudioTokens.RadiusMd))
                                                        .padding(StudioTokens.SpaceMd)
                                                ) {
                                                    StudioHsvColorPicker(
                                                        color = Color(settings.fixedTrackColorHex),
                                                        onColorChange = { nextColor ->
                                                            val hex = 0xFF000000L or (nextColor.toArgb().toLong() and 0xFFFFFFL)
                                                            onUpdateSettings(settings.copy(fixedTrackColorHex = hex))
                                                        },
                                                        showQuickSwatches = false,
                                                        svCanvasHeight = 132.dp
                                                    )
                                                }
                                            }
                                        } else {
                                            Column(verticalArrangement = Arrangement.spacedBy(uiSpacing(6.dp))) {
                                                TrackColorPalette.entries.forEach { pal ->
                                                    val active = settings.trackColorPalette == pal
                                                    val rowShape = StudioRoundedShape(12.dp)
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clip(rowShape)
                                                            .background(if (active) p.accentPrimary.copy(alpha = 0.16f) else p.bgSurface)
                                                            .border(
                                                                width = if (active) 1.dp else 0.dp,
                                                                color = if (active) p.accentPrimary else Color.Transparent,
                                                                shape = rowShape
                                                            )
                                                            .clickable { onUpdateSettings(settings.copy(trackColorPalette = pal)) }
                                                            .padding(horizontal = 12.dp, vertical = uiSpacing(8.dp)),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.SpaceBetween
                                                    ) {
                                                        Text(
                                                            text = s.trackColorPaletteName(pal),
                                                            color = if (active) p.accentPrimary else p.textPrimary,
                                                            fontSize = 11.5.sp,
                                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                                        )
                                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                            pal.swatches.take(6).forEach { hex ->
                                                                Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(Color(hex)))
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    SettingsCard(title = s.settingsWorkspaceLayout) {
                                        Column(verticalArrangement = Arrangement.spacedBy(uiSpacing(8.dp))) {
                                            Text(
                                                text = s.settingsTrackHeight,
                                                color = p.textPrimary,
                                                fontSize = 12.sp
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                TrackHeightMode.entries.forEach { mode ->
                                                    val isPresetSelected = settings.trackHeightMode == mode &&
                                                        abs(settings.trackHeightDp - mode.rowDp.toFloat()) <= 1.5f
                                                    SegmentedChoice(
                                                        text = "${s.trackHeightModeName(mode)} ${mode.rowDp}",
                                                        selected = isPresetSelected,
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        onUpdateSettings(
                                                            settings.copy(
                                                                trackHeightMode = mode,
                                                                trackHeightDp = mode.rowDp.toFloat()
                                                            )
                                                        )
                                                    }
                                                }
                                            }
                                            StudioCompactSlider(
                                                icon = Icons.Default.Height,
                                                label = s.settingsCustomTrackHeight,
                                                value = settings.trackHeightDp.coerceIn(24f, 150f),
                                                valueRange = 24f..150f,
                                                step = 2f,
                                                valueText = "${settings.trackHeightDp.coerceIn(24f, 150f).roundToInt()} dp",
                                                accentColor = if (settings.trackHeightDp <= 38f) p.accentSecondary else p.accentPrimary,
                                                defaultValue = 92f,
                                                onValueChange = { raw ->
                                                    val snapped = ((raw / 2f).roundToInt() * 2f).coerceIn(24f, 150f)
                                                    val inferredMode = when {
                                                        snapped <= 38f -> TrackHeightMode.MICRO
                                                        snapped <= 78f -> TrackHeightMode.COMPACT
                                                        snapped <= 104f -> TrackHeightMode.STANDARD
                                                        else -> TrackHeightMode.LARGE
                                                    }
                                                    onUpdateSettings(
                                                        settings.copy(
                                                            trackHeightMode = inferredMode,
                                                            trackHeightDp = snapped
                                                        )
                                                    )
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                        SettingsRow(label = s.settingsPlayheadFollow) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                PlayheadFollowMode.entries.forEach { mode ->
                                                    SegmentedChoice(s.playheadFollowName(mode), settings.playheadFollowMode == mode) {
                                                        onUpdateSettings(settings.copy(playheadFollowMode = mode))
                                                    }
                                                }
                                            }
                                        }
                                        SettingsRow(label = s.settingsDefaultGrid) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                GridSnap.entries.forEach { snap ->
                                                    SegmentedChoice(snap.label, settings.defaultGridSnap == snap) {
                                                        onUpdateSettings(settings.copy(defaultGridSnap = snap))
                                                    }
                                                }
                                            }
                                        }
                                        StudioCompactSlider(
                                            icon = Icons.Default.GridOn,
                                            label = s.settingsSnapSensitivity,
                                            value = settings.snapSensitivity,
                                            valueRange = 0.15f..1.0f,
                                            step = 0.05f,
                                            valueText = "${(settings.snapSensitivity * 100).roundToInt()}%",
                                            accentColor = p.accentPrimary,
                                            defaultValue = 0.75f,
                                            onValueChange = { raw ->
                                                val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.15f, 1.0f)
                                                onUpdateSettings(settings.copy(snapSensitivity = snapped))
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        SettingsRow(label = s.settingsClipDoubleTap) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                ClipDoubleTapAction.entries.forEach { act ->
                                                    SegmentedChoice(s.clipDoubleTapName(act), settings.clipDoubleTapAction == act) {
                                                        onUpdateSettings(settings.copy(clipDoubleTapAction = act))
                                                    }
                                                }
                                            }
                                        }
                                        SettingsRow(label = s.settingsTrackDoubleTap) {
                                            val trackDblActions = listOf(
                                                ClipDoubleTapAction.TOGGLE_SELECT,
                                                ClipDoubleTapAction.CONTEXT_MENU
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                trackDblActions.forEach { act ->
                                                    val isSelected = if (act == ClipDoubleTapAction.TOGGLE_SELECT) {
                                                        settings.trackDoubleTapAction == ClipDoubleTapAction.TOGGLE_SELECT
                                                    } else {
                                                        settings.trackDoubleTapAction != ClipDoubleTapAction.TOGGLE_SELECT
                                                    }
                                                    SegmentedChoice(s.clipDoubleTapName(act), isSelected) {
                                                        onUpdateSettings(settings.copy(trackDoubleTapAction = act))
                                                    }
                                                }
                                            }
                                        }
                                        SettingsRow(label = s.settingsPluginDoubleTap) {
                                            val pluginDblActions = listOf(
                                                ClipDoubleTapAction.TOGGLE_SELECT,
                                                ClipDoubleTapAction.CONTEXT_MENU
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                pluginDblActions.forEach { act ->
                                                    val isSelected = if (act == ClipDoubleTapAction.TOGGLE_SELECT) {
                                                        settings.pluginDoubleTapAction == ClipDoubleTapAction.TOGGLE_SELECT
                                                    } else {
                                                        settings.pluginDoubleTapAction != ClipDoubleTapAction.TOGGLE_SELECT
                                                    }
                                                    SegmentedChoice(s.clipDoubleTapName(act), isSelected) {
                                                        onUpdateSettings(settings.copy(pluginDoubleTapAction = act))
                                                    }
                                                }
                                            }
                                        }
                                        SettingsSwitchRow(s.layoutShowPan, settings.layout.showMixerPanSliders) {
                                            onUpdateSettings(settings.copy(layout = settings.layout.copy(showMixerPanSliders = it)))
                                        }
                                        SettingsSwitchRow(s.layoutShowMeters, settings.layout.showStereoMeters) {
                                            onUpdateSettings(settings.copy(layout = settings.layout.copy(showStereoMeters = it)))
                                        }
                                        SettingsSwitchRow(s.settingsAuditionNotes, settings.auditionNotesInPianoRoll) {
                                            onUpdateSettings(settings.copy(auditionNotesInPianoRoll = it))
                                        }
                                        SettingsSwitchRow(s.settingsNewClipLoopDefault, settings.newClipLoopByDefault) {
                                            onUpdateSettings(settings.copy(newClipLoopByDefault = it))
                                        }
                                        SettingsSwitchRow(s.settingsShowLyricsOnMidiClips, settings.showLyricsOnMidiClips) {
                                            onUpdateSettings(settings.copy(showLyricsOnMidiClips = it))
                                        }
                                        SettingsSwitchRow(s.settingsAutoPauseAfterLastClip, settings.autoPauseAfterLastClip) {
                                            onUpdateSettings(settings.copy(autoPauseAfterLastClip = it))
                                        }
                                    }

                                    // Floating Piano专属区域：琴键音名、延音踏板模式与触后表情（Y轴纵滑 + X轴揉弦颤音）
                                    SettingsCard(title = s.settingsFloatingPianoSection) {
                                        SettingsSwitchRow(s.settingsShowKeyNames, settings.showKeyLabelsOnPiano) {
                                            onUpdateSettings(settings.copy(showKeyLabelsOnPiano = it))
                                        }
                                        SettingsRow(label = s.settingsPianoSustainMode) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                PianoSustainMode.entries.forEach { mode ->
                                                    SegmentedChoice(s.sustainModeName(mode), settings.pianoSustainMode == mode) {
                                                        onUpdateSettings(settings.copy(pianoSustainMode = mode))
                                                    }
                                                }
                                            }
                                        }
                                        SettingsSwitchRow(s.settingsPianoAftertouchEnabled, settings.pianoAftertouchEnabled) {
                                            onUpdateSettings(settings.copy(pianoAftertouchEnabled = it))
                                        }
                                        Text(
                                            text = s.settingsPianoAftertouchDesc,
                                            color = p.textMuted,
                                            fontSize = 10.sp,
                                            lineHeight = 14.sp
                                        )
                                        if (settings.pianoAftertouchEnabled) {
                                            SettingsRow(label = s.settingsPianoAftertouchYTarget) {
                                                Row(
                                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                ) {
                                                    PianoAftertouchYTarget.entries.forEach { target ->
                                                        SegmentedChoice(
                                                            s.pianoAftertouchYName(target),
                                                            settings.pianoAftertouchYTarget == target
                                                        ) {
                                                            onUpdateSettings(settings.copy(pianoAftertouchYTarget = target))
                                                        }
                                                    }
                                                }
                                            }
                                            StudioCompactSlider(
                                                icon = Icons.Default.SwipeVertical,
                                                label = s.settingsPianoAftertouchSens,
                                                value = settings.pianoAftertouchSensitivity,
                                                valueRange = 0.5f..2.0f,
                                                step = 0.1f,
                                                valueText = "${(settings.pianoAftertouchSensitivity * 100).roundToInt()}%",
                                                accentColor = p.accentPrimary,
                                                defaultValue = 1.0f,
                                                onValueChange = { raw ->
                                                    val snapped = ((raw * 10f).roundToInt() / 10f).coerceIn(0.5f, 2.0f)
                                                    onUpdateSettings(settings.copy(pianoAftertouchSensitivity = snapped))
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            SettingsRow(label = s.settingsPianoAftertouchXTarget) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                    PianoAftertouchXTarget.entries.forEach { target ->
                                                        SegmentedChoice(
                                                            s.pianoAftertouchXName(target),
                                                            settings.pianoAftertouchXTarget == target
                                                        ) {
                                                            onUpdateSettings(settings.copy(pianoAftertouchXTarget = target))
                                                        }
                                                    }
                                                }
                                            }
                                            if (settings.pianoAftertouchXTarget == PianoAftertouchXTarget.PITCH_BEND_VIBRATO) {
                                                StudioCompactSlider(
                                                    icon = Icons.Default.GraphicEq,
                                                    label = s.settingsPianoVibratoRange,
                                                    value = settings.pianoVibratoRangeSemitones,
                                                    valueRange = 0.25f..2.0f,
                                                    step = 0.25f,
                                                    valueText = "±${"%.2f".format(settings.pianoVibratoRangeSemitones)} st",
                                                    accentColor = p.accentSecondary,
                                                    defaultValue = 0.75f,
                                                    onValueChange = { raw ->
                                                        val snapped = ((raw * 4f).roundToInt() / 4f).coerceIn(0.25f, 2.0f)
                                                        onUpdateSettings(settings.copy(pianoVibratoRangeSemitones = snapped))
                                                    },
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                        }
                                    }

                                    // Hardware-Adaptive Track Limit & Unlimited Toggle (with Warning)
                                    SettingsCard(title = s.settingsTrackLimitSection) {
                                        val isZhLim = settings.language == AppLanguage.ZH_CN
                                        val ramGbText = "%.1f GB".format(hardwareTrackLimit.totalRamMb / 1024.0)
                                        val tierName = if (isZhLim) hardwareTrackLimit.tierLabelZh else hardwareTrackLimit.tierLabelEn
                                        val activeCapText = if (settings.unlimitedTrackLimit) {
                                            if (isZhLim) "无限制（已解除保护）" else "Unlimited (Guard Off)"
                                        } else {
                                            if (isZhLim) "${hardwareTrackLimit.recommendedMaxTracks} 轨（按本机性能自动适配）" else "${hardwareTrackLimit.recommendedMaxTracks} tracks (Auto-matched)"
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(StudioRoundedShape(10.dp))
                                                .background(p.bgSurface)
                                                .padding(horizontal = 12.dp, vertical = uiSpacing(8.dp)),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(uiSpacing(2.dp))) {
                                                Text(
                                                    text = if (isZhLim) "当前音轨上限：$activeCapText" else "Active Track Limit: $activeCapText",
                                                    color = if (settings.unlimitedTrackLimit) p.accentAmber else p.textPrimary,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Text(
                                                    text = if (isZhLim) {
                                                        "本机硬件：${hardwareTrackLimit.cpuCores} 核 CPU · $ramGbText RAM（$tierName）"
                                                    } else {
                                                        "Hardware: ${hardwareTrackLimit.cpuCores} cores · $ramGbText RAM ($tierName)"
                                                    },
                                                    color = p.textMuted,
                                                    fontSize = 10.sp
                                                )
                                            }
                                        }
                                        SettingsSwitchRow(
                                            label = s.settingsUnlimitedTrackLimit,
                                            checked = settings.unlimitedTrackLimit
                                        ) { enableUnlimited ->
                                            if (enableUnlimited && !settings.unlimitedTrackLimit) {
                                                onRequestEnableUnlimitedTracks()
                                            } else if (!enableUnlimited) {
                                                onUpdateSettings(settings.copy(unlimitedTrackLimit = false))
                                            }
                                        }
                                        Text(
                                            text = if (settings.unlimitedTrackLimit) {
                                                if (isZhLim) {
                                                    "⚠ 已关闭音轨上限保护。超出设备承载能力的音轨/插件数量可能引发爆音、卡顿或内存溢出闪退，请及时保存工程。"
                                                } else {
                                                    "⚠ Track limit guard is OFF. Exceeding device capacity may cause audio dropouts, lag, or OOM crashes — save frequently."
                                                }
                                            } else {
                                                if (isZhLim) {
                                                    "默认根据设备 CPU 核心数与内存自动设定推荐上限（24 / 32 / 48 / 64 轨）；如需更大编曲规模可手动关闭限制。"
                                                } else {
                                                    "Automatically scales the recommended cap (24 / 32 / 48 / 64 tracks) from CPU cores & RAM; disable above for unlimited tracks."
                                                }
                                            },
                                            color = if (settings.unlimitedTrackLimit) p.accentAmber else p.textMuted,
                                            fontSize = 10.sp,
                                            lineHeight = 14.sp
                                        )
                                    }

                                    // Recording Overdub & Count-In Metronome Settings
                                    SettingsCard(title = s.settingsRecordingSection) {
                                        SettingsSwitchRow(s.recordOverdub, settings.recordOverdub) {
                                            onUpdateSettings(settings.copy(recordOverdub = it))
                                        }
                                        SettingsSwitchRow(
                                            if (s.cancel == "取消") "播放中直接录制（跳过准备拍）" else "Punch in while playing (skip count-in)",
                                            settings.skipCountInWhenPlaying
                                        ) {
                                            onUpdateSettings(settings.copy(skipCountInWhenPlaying = it))
                                        }
                                        SettingsRow(label = s.countInLabel) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                listOf(0, 2, 4, 8).forEach { beats ->
                                                    SegmentedChoice(s.countInBeatsLabel(beats), settings.countInBeats == beats) {
                                                        onUpdateSettings(settings.copy(countInBeats = beats))
                                                    }
                                                }
                                            }
                                        }
                                        SettingsRow(label = s.countInSoundLabel) {
                                            Row(
                                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                CountInSoundType.entries.forEach { snd ->
                                                    SegmentedChoice(s.countInSoundName(snd), settings.countInSoundType == snd) {
                                                        // 节拍器与录制准备音共用同一音色：切换后立即同步原生节拍器并试听
                                                        onUpdateSettings(settings.copy(countInSoundType = snd))
                                                        CountInSoundPlayer.playBeatTone(snd, accented = true)
                                                    }
                                                }
                                            }
                                        }
                                        // Live Monitoring Playback during Audio Recording (moved from Audio settings)
                                        SettingsSwitchRow(
                                            label = s.audioRecordMonitor,
                                            checked = settings.recordAudioMonitorEnabled
                                        ) {
                                            onUpdateSettings(settings.copy(recordAudioMonitorEnabled = it))
                                        }
                                        Text(
                                            text = s.audioRecordMonitorDesc,
                                            color = p.textMuted,
                                            fontSize = 10.sp,
                                            lineHeight = 14.sp
                                        )
                                    }
                                }

                                // ---------- 3b. SHORTCUTS & TOUCH GESTURE MODIFIERS ----------
                                SettingsCategory.SHORTCUTS -> {
                                    SettingsCard(title = s.settingsTouchGestures) {
                                        GestureActionDropdownRow(
                                            label = s.gestureTwoFingerTap,
                                            current = settings.twoFingerTapAction,
                                            onSelect = { onUpdateSettings(settings.copy(twoFingerTapAction = it)) }
                                        )
                                        GestureActionDropdownRow(
                                            label = s.gestureThreeFingerTap,
                                            current = settings.threeFingerTapAction,
                                            onSelect = { onUpdateSettings(settings.copy(threeFingerTapAction = it)) }
                                        )
                                        GestureActionDropdownRow(
                                            label = s.gestureMultiFingerSwipe,
                                            current = settings.multiFingerSwipeAction,
                                            onSelect = { onUpdateSettings(settings.copy(multiFingerSwipeAction = it)) }
                                        )
                                        GestureActionDropdownRow(
                                            label = s.gestureFourFingerSwipe,
                                            current = settings.fourFingerSwipeAction,
                                            onSelect = { onUpdateSettings(settings.copy(fourFingerSwipeAction = it)) }
                                        )
                                    }

                                    SettingsCard(title = s.settingsKeyboardShortcuts) {
                                        AboutInfoRow(s.undo, "Ctrl + Z")
                                        AboutInfoRow(s.redo, "Ctrl + Shift + Z / Ctrl + Y")
                                        AboutInfoRow(s.fileSave, "Ctrl + S")
                                        AboutInfoRow("${s.play} / ${s.stop}", "Space")
                                        AboutInfoRow(s.record, "R")
                                    }
                                }

                                // ---------- 4. AUDIO ENGINE & I/O DEVICES / CHANNELS ----------
                                SettingsCategory.AUDIO -> {
                                    SettingsCard(title = "Oboe / AAudio") {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            StatBadge(s.settingsSampleRate, "${audioStats.sampleRate} Hz", Modifier.weight(1f))
                                            StatBadge(s.settingsBurstSize, "${audioStats.framesPerBurst}", Modifier.weight(1f))
                                            StatBadge(s.settingsEstLatency, "%.1f ms".format(audioStats.estimatedLatencyMs), Modifier.weight(1f))
                                        }
                                        SettingsRow(label = s.settingsBufferProfile) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                SegmentedChoice(s.bufferLow, settings.bufferMultiplier == 1) {
                                                    onUpdateSettings(settings.copy(bufferMultiplier = 1))
                                                    onBufferMultiplierChange(1)
                                                }
                                                SegmentedChoice(s.bufferBalanced, settings.bufferMultiplier == 2) {
                                                    onUpdateSettings(settings.copy(bufferMultiplier = 2))
                                                    onBufferMultiplierChange(2)
                                                }
                                                SegmentedChoice(s.bufferSafe, settings.bufferMultiplier == 3) {
                                                    onUpdateSettings(settings.copy(bufferMultiplier = 3))
                                                    onBufferMultiplierChange(3)
                                                }
                                            }
                                        }
                                        SettingsRow(label = "Audio Stream") {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                ActionPill(text = s.audioRefreshDevices, accent = p.accentSecondary, onClick = onRefreshAudioDevices)
                                                ActionPill(text = s.restartAudioEngine, accent = p.accentPrimary, onClick = onRestartAudioEngine)
                                            }
                                        }
                                    }

                                    // Complete Audio Input & Output Device + Input Channel Routing
                                    SettingsCard(title = "${s.audioOutputDevice} / ${s.audioInputDevice}") {
                                        // Output Device Picker
                                        var outExpanded by remember { mutableStateOf(false) }
                                        val selectedOutLabel = audioOutputDevices.firstOrNull { it.id == settings.audioOutputDeviceId }?.name
                                            ?: s.audioSystemDefault
                                        SettingsRow(label = s.audioOutputDevice) {
                                            Box {
                                                Row(
                                                    modifier = Modifier
                                                        .clip(StudioRoundedShape(10.dp))
                                                        .background(p.bgSurface)
                                                        .clickable { outExpanded = true }
                                                        .padding(horizontal = 10.dp, vertical = uiSpacing(6.dp)),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Text(selectedOutLabel, color = p.accentPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
                                                    Icon(Icons.Default.ArrowDropDown, null, tint = p.textSecondary, modifier = Modifier.size(16.dp))
                                                }
                                                StudioDropdownMenu(expanded = outExpanded, onDismissRequest = { outExpanded = false }) {
                                                    DropdownMenuItem(
                                                        text = { Text(s.audioSystemDefault, color = if (settings.audioOutputDeviceId == 0) p.accentPrimary else p.textPrimary, fontSize = 12.sp) },
                                                        onClick = {
                                                            outExpanded = false
                                                            onUpdateSettings(settings.copy(audioOutputDeviceId = 0))
                                                            onOutputDeviceChange(0)
                                                        }
                                                    )
                                                    audioOutputDevices.forEach { dev ->
                                                        DropdownMenuItem(
                                                            text = { Text("${dev.name} (${dev.maxChannels}ch)", color = if (settings.audioOutputDeviceId == dev.id) p.accentPrimary else p.textPrimary, fontSize = 12.sp) },
                                                            onClick = {
                                                                outExpanded = false
                                                                onUpdateSettings(settings.copy(audioOutputDeviceId = dev.id))
                                                                onOutputDeviceChange(dev.id)
                                                            }
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        // Input Microphone / USB Audio Interface Picker
                                        var inExpanded by remember { mutableStateOf(false) }
                                        val selectedInLabel = audioInputDevices.firstOrNull { it.id == settings.audioInputDeviceId }?.name
                                            ?: s.audioSystemDefault
                                        SettingsRow(label = s.audioInputDevice) {
                                            Box {
                                                Row(
                                                    modifier = Modifier
                                                        .clip(StudioRoundedShape(10.dp))
                                                        .background(p.bgSurface)
                                                        .clickable { inExpanded = true }
                                                        .padding(horizontal = 10.dp, vertical = uiSpacing(6.dp)),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Text(selectedInLabel, color = p.accentSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
                                                    Icon(Icons.Default.ArrowDropDown, null, tint = p.textSecondary, modifier = Modifier.size(16.dp))
                                                }
                                                StudioDropdownMenu(expanded = inExpanded, onDismissRequest = { inExpanded = false }) {
                                                    DropdownMenuItem(
                                                        text = { Text(s.audioSystemDefault, color = if (settings.audioInputDeviceId == 0) p.accentSecondary else p.textPrimary, fontSize = 12.sp) },
                                                        onClick = {
                                                            inExpanded = false
                                                            onUpdateSettings(settings.copy(audioInputDeviceId = 0))
                                                        }
                                                    )
                                                    audioInputDevices.forEach { dev ->
                                                        DropdownMenuItem(
                                                            text = { Text("${dev.name} (${dev.maxChannels}ch)", color = if (settings.audioInputDeviceId == dev.id) p.accentSecondary else p.textPrimary, fontSize = 12.sp) },
                                                            onClick = {
                                                                inExpanded = false
                                                                onUpdateSettings(settings.copy(audioInputDeviceId = dev.id))
                                                            }
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        // Input Channel Mode Selector
                                        SettingsRow(label = s.audioInputChannel) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                AudioInputChannelMode.entries.forEach { mode ->
                                                    SegmentedChoice(
                                                        text = s.audioChannelModeName(mode),
                                                        selected = settings.audioInputChannelMode == mode
                                                    ) {
                                                        onUpdateSettings(settings.copy(audioInputChannelMode = mode))
                                                    }
                                                }
                                            }
                                        }
                                        // NOTE: 录音实时回放监听（Live Monitoring）已移至
                                        // 设置 → 轨道 → 录制与准备音，与录音相关选项集中管理。
                                    }
                                }

                                // ---------- 5. DEVICES (MIDI HARDWARE DEVICE & CHANNEL ROUTING!) ----------
                                SettingsCategory.DEVICES -> {
                                    SettingsCard(title = s.midiSectionTitle) {
                                        SettingsRow(
                                            label = if (connectedMidiDevices.isEmpty()) s.midiNoDevices
                                            else s.midiInputReady(connectedMidiDevices.size)
                                        ) {
                                            ActionPill(text = s.midiRescan, accent = p.accentPrimary, onClick = onRescanMidiDevices)
                                        }

                                        // MIDI Input Device Selector
                                        var midiDevExpanded by remember { mutableStateOf(false) }
                                        val selectedMidiDevLabel = if (settings.midiInputDeviceId < 0) s.midiAllDevices
                                        else connectedMidiDevices.firstOrNull { it.id == settings.midiInputDeviceId }?.name ?: s.midiAllDevices
                                        SettingsRow(label = s.midiInputDevice) {
                                            Box {
                                                Row(
                                                    modifier = Modifier
                                                        .clip(StudioRoundedShape(10.dp))
                                                        .background(p.bgSurface)
                                                        .clickable { midiDevExpanded = true }
                                                        .padding(horizontal = 10.dp, vertical = uiSpacing(6.dp)),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Text(selectedMidiDevLabel, color = p.accentPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
                                                    Icon(Icons.Default.ArrowDropDown, null, tint = p.textSecondary, modifier = Modifier.size(16.dp))
                                                }
                                                StudioDropdownMenu(expanded = midiDevExpanded, onDismissRequest = { midiDevExpanded = false }) {
                                                    DropdownMenuItem(
                                                        text = { Text(s.midiAllDevices, color = if (settings.midiInputDeviceId < 0) p.accentPrimary else p.textPrimary, fontSize = 12.sp) },
                                                        onClick = {
                                                            midiDevExpanded = false
                                                            onUpdateSettings(settings.copy(midiInputDeviceId = -1))
                                                        }
                                                    )
                                                    connectedMidiDevices.forEach { dev ->
                                                        DropdownMenuItem(
                                                            text = { Text(dev.name, color = if (settings.midiInputDeviceId == dev.id) p.accentPrimary else p.textPrimary, fontSize = 12.sp) },
                                                            onClick = {
                                                                midiDevExpanded = false
                                                                onUpdateSettings(settings.copy(midiInputDeviceId = dev.id))
                                                            }
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        // MIDI Input Channel Selector (Omni or Ch 1..16)
                                        var midiChExpanded by remember { mutableStateOf(false) }
                                        val midiChLabel = if (settings.midiInputChannel == 0) s.midiAllChannels else "Ch ${settings.midiInputChannel}"
                                        SettingsRow(label = s.midiInputChannel) {
                                            Box {
                                                Row(
                                                    modifier = Modifier
                                                        .clip(StudioRoundedShape(10.dp))
                                                        .background(p.bgSurface)
                                                        .clickable { midiChExpanded = true }
                                                        .padding(horizontal = 10.dp, vertical = uiSpacing(6.dp)),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Text(midiChLabel, color = p.accentSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                                    Icon(Icons.Default.ArrowDropDown, null, tint = p.textSecondary, modifier = Modifier.size(16.dp))
                                                }
                                                StudioDropdownMenu(expanded = midiChExpanded, onDismissRequest = { midiChExpanded = false }) {
                                                    DropdownMenuItem(
                                                        text = { Text(s.midiAllChannels, color = if (settings.midiInputChannel == 0) p.accentSecondary else p.textPrimary, fontSize = 12.sp) },
                                                        onClick = {
                                                            midiChExpanded = false
                                                            onUpdateSettings(settings.copy(midiInputChannel = 0))
                                                        }
                                                    )
                                                    for (ch in 1..16) {
                                                        DropdownMenuItem(
                                                            text = { Text("Ch $ch", color = if (settings.midiInputChannel == ch) p.accentSecondary else p.textPrimary, fontSize = 12.sp) },
                                                            onClick = {
                                                                midiChExpanded = false
                                                                onUpdateSettings(settings.copy(midiInputChannel = ch))
                                                            }
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        connectedMidiDevices.forEach { dev ->
                                            val isSelectedDev = settings.midiInputDeviceId < 0 || settings.midiInputDeviceId == dev.id
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(StudioRoundedShape(10.dp))
                                                    .background(p.bgSurface)
                                                    .padding(horizontal = 12.dp, vertical = uiSpacing(8.dp)),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(if (isSelectedDev) p.accentPlay else p.textMuted))
                                                Text(dev.name, color = p.textPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                                Text("${dev.outputPortCount}P", color = p.textMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                                            }
                                        }
                                    }
                                }

                                // ---------- 6. PLUGINS (GROUPED: LOCAL PLUGINS / PC COMPANION / VOCAL ENGINE) ----------
                                SettingsCategory.PLUGINS -> {
                                    val isZh = settings.language == AppLanguage.ZH_CN

                                    // ===== GROUP 1: LOCAL PLUGINS (CLAP v1.2 + AAP v0.12.2) =====
                                    SettingsGroupBanner(
                                        icon = Icons.Default.Extension,
                                        title = s.settingsPluginsGroupLocal,
                                        accent = p.accentPluginClap,
                                        badge = s.betaBadge
                                    )

                                    // 6A. Native Android ARM64 CLAP v1.2 Plugins
                                    SettingsCard(
                                        title = if (isZh) "原生 CLAP v1.2 插件（Android ARM64）" else "Native CLAP v1.2 Plugins (ARM64)",
                                        badge = s.betaBadge
                                    ) {
                                        var clapExpanded by remember { mutableStateOf(false) }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = if (isZh) "已发现 ${discoveredClapPlugins.size} 个原生 CLAP 插件" else "${discoveredClapPlugins.size} CLAP plugin(s)",
                                                color = p.textSecondary,
                                                fontSize = 11.5.sp,
                                                modifier = Modifier.weight(1f)
                                            )
                                            ActionPill(
                                                text = if (isZh) "导入 .clap" else "Import .clap",
                                                accent = p.accentPluginClap,
                                                onClick = onImportClapPlugin
                                            )
                                            ActionPill(
                                                text = s.aapRescan,
                                                accent = p.accentSecondary,
                                                onClick = onRescanClapPlugins
                                            )
                                        }
                                        val visibleClapPlugins = if (clapExpanded || discoveredClapPlugins.size <= 5) {
                                            discoveredClapPlugins
                                        } else {
                                            discoveredClapPlugins.take(5)
                                        }
                                        visibleClapPlugins.forEach { clap ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(StudioRoundedShape(10.dp))
                                                    .background(p.bgSurface)
                                                    .padding(horizontal = 12.dp, vertical = uiSpacing(8.dp)),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    if (clap.isInstrument) Icons.Default.Piano else Icons.Default.AutoFixHigh,
                                                    null,
                                                    tint = p.accentPluginClap,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(clap.displayName, color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text("${clap.vendor} · v${clap.version} · ${if (clap.isBundled) (if (isZh) "内置原生包" else "Bundled") else (if (isZh) "已导入" else "Imported")}", color = p.textMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                Text(
                                                    text = if (clap.isInstrument) s.aapInstrument else s.aapEffect,
                                                    color = p.accentPluginClap,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            }
                                        }
                                        if (discoveredClapPlugins.size > 5) {
                                            PluginListCollapseToggleRow(
                                                expanded = clapExpanded,
                                                totalCount = discoveredClapPlugins.size,
                                                hiddenCount = discoveredClapPlugins.size - 5,
                                                isZh = isZh,
                                                accent = p.accentPluginClap,
                                                onToggle = { clapExpanded = !clapExpanded }
                                            )
                                        }
                                    }

                                    // 6B. Android Audio Plugin (AAP v0.12.2)
                                    SettingsCard(title = s.settingsAapSection, badge = s.betaBadge) {
                                        var aapExpanded by remember { mutableStateOf(false) }
                                        SettingsRow(label = s.settingsAapDiscovered(discoveredAapPlugins.size)) {
                                            ActionPill(text = s.aapRescan, accent = p.accentSecondary, onClick = onRescanAapPlugins)
                                        }
                                        SettingsSwitchRow(
                                            label = s.settingsAapAutoEmbedGui,
                                            checked = settings.autoEmbedAapGuiInRack
                                        ) {
                                            onUpdateSettings(settings.copy(autoEmbedAapGuiInRack = it))
                                        }
                                        Text(
                                            text = if (isZh) {
                                                "开启后，带原生界面的 AAP 插件会自动缩放嵌合进底部机架卡片内；当弹窗或钢琴键盘覆盖时自动暂停渲染以避免遮挡。"
                                            } else {
                                                "When enabled, AAP plugins with a native UI auto-fit inside the Device Rack card and automatically pause when modal dialogs or the piano sheet overlap."
                                            },
                                            color = p.textMuted,
                                            fontSize = 10.sp,
                                            lineHeight = 14.sp
                                        )
                                        SettingsSwitchRow(
                                            label = s.settingsAapFreeWindowOutsideTouch,
                                            checked = settings.aapFreeWindowAllowOutsideTouch
                                        ) {
                                            onUpdateSettings(settings.copy(aapFreeWindowAllowOutsideTouch = it))
                                        }
                                        Text(
                                            text = if (isZh) {
                                                "开启后，AAP 自由浮窗打开时可直接操作编曲窗、播放控制与触控钢琴；关闭则以模态方式阻止外部点击。"
                                            } else {
                                                "When enabled, you can keep interacting with Transport, Arrangement, and Piano while an AAP floating window is open; disable to block outside touches."
                                            },
                                            color = p.textMuted,
                                            fontSize = 10.sp,
                                            lineHeight = 14.sp
                                        )
                                        SettingsSwitchRow(
                                            label = if (isZh) "允许同时打开多个 AAP 自由浮窗" else "Multiple Simultaneous Floating AAP Windows",
                                            checked = settings.aapMultiWindowEnabled
                                        ) {
                                            onUpdateSettings(settings.copy(aapMultiWindowEnabled = it))
                                        }
                                        Text(
                                            text = if (isZh) {
                                                "开启后可同时打开并自由拖动多个 AAP 插件浮窗；关闭后仅保留单个浮窗，有助于降低显存占用并提升多插件稳定性。"
                                            } else {
                                                "Allow opening and dragging multiple AAP plugin windows at once; disable to keep only 1 floating window for improved stability."
                                            },
                                            color = p.textMuted,
                                            fontSize = 10.sp,
                                            lineHeight = 14.sp
                                        )

                                        // Built-in Wavetable AAP Plugin Badge
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(StudioRoundedShape(10.dp))
                                                .background(p.bgSurface)
                                                .padding(horizontal = 12.dp, vertical = uiSpacing(9.dp)),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(p.accentPlay))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("IridesWave Wavetable Synth", color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                                Text(s.aboutBuiltinAap, color = p.textMuted, fontSize = 10.sp)
                                            }
                                            Text("AAP 0.12", color = p.accentSecondary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                        }

                                        val visibleAapPlugins = if (aapExpanded || discoveredAapPlugins.size <= 5) {
                                            discoveredAapPlugins
                                        } else {
                                            discoveredAapPlugins.take(5)
                                        }
                                        visibleAapPlugins.forEach { plug ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(StudioRoundedShape(10.dp))
                                                    .background(p.bgSurface)
                                                    .padding(horizontal = 12.dp, vertical = uiSpacing(8.dp)),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    if (plug.isInstrument) Icons.Default.Piano else Icons.Default.AutoFixHigh,
                                                    contentDescription = null,
                                                    tint = if (plug.isInstrument) p.accentPrimary else p.accentSecondary,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(plug.displayName, color = p.textPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(plug.developer.ifBlank { plug.packageName }, color = p.textMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                Text(
                                                    text = if (plug.isInstrument) s.aapInstrument else s.aapEffect,
                                                    color = if (plug.isInstrument) p.accentPrimary else p.accentSecondary,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            }
                                        }
                                        if (discoveredAapPlugins.size > 5) {
                                            PluginListCollapseToggleRow(
                                                expanded = aapExpanded,
                                                totalCount = discoveredAapPlugins.size,
                                                hiddenCount = discoveredAapPlugins.size - 5,
                                                isZh = isZh,
                                                accent = p.accentPrimary,
                                                onToggle = { aapExpanded = !aapExpanded }
                                            )
                                        }
                                    }

                                    // ===== GROUP 2: PC COMPANION (IridesStudioLink — PLUGIN BRIDGE + REMOTE VOCAL) =====
                                    SettingsGroupBanner(
                                        icon = Icons.Default.Lan,
                                        title = s.settingsPluginsGroupStudioLink,
                                        accent = p.accentLanBridge,
                                        badge = s.betaBadge
                                    )

                                    // 6C. LAN / USB-C PC Plugin Bridge (IridesStudioLink)
                                    SettingsCard(
                                        title = if (isZh) "电脑插件桥接（IridesStudioLink）" else "PC Plugin Bridge (IridesStudioLink)",
                                        badge = s.betaBadge
                                    ) {
                                        var draftHost by remember(settings.lanBridgeHost) { mutableStateOf(settings.lanBridgeHost) }
                                        var draftPort by remember(settings.lanBridgePort) { mutableStateOf(settings.lanBridgePort.toString()) }
                                        val isUsbConnected = connectedLanServer?.host == "127.0.0.1"

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .weight(1.7f)
                                                    .height(32.dp)
                                                    .clip(StudioRoundedShape(9.dp))
                                                    .background(p.bgSurface)
                                                    .border(0.6.dp, p.borderHairline, StudioRoundedShape(9.dp))
                                                    .padding(horizontal = 9.dp),
                                                contentAlignment = Alignment.CenterStart
                                            ) {
                                                if (draftHost.isEmpty()) {
                                                    Text(if (isZh) "电脑 IP（如 192.168.1.8 或 127.0.0.1）" else "PC IP (e.g. 192.168.1.8 / 127.0.0.1)", color = p.textMuted, fontSize = 10.5.sp, maxLines = 1)
                                                }
                                                BasicTextField(
                                                    value = draftHost,
                                                    onValueChange = { draftHost = it },
                                                    singleLine = true,
                                                    textStyle = TextStyle(color = p.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                                                    cursorBrush = SolidColor(p.accentPrimary),
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .width(68.dp)
                                                    .height(32.dp)
                                                    .clip(StudioRoundedShape(9.dp))
                                                    .background(p.bgSurface)
                                                    .border(0.6.dp, p.borderHairline, StudioRoundedShape(9.dp))
                                                    .padding(horizontal = 8.dp),
                                                contentAlignment = Alignment.CenterStart
                                            ) {
                                                BasicTextField(
                                                    value = draftPort,
                                                    onValueChange = { draftPort = it.filter { ch -> ch.isDigit() }.take(5) },
                                                    singleLine = true,
                                                    textStyle = TextStyle(color = p.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                                                    cursorBrush = SolidColor(p.accentPrimary),
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                        }

                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            // One-tap USB-C Direct Connect button (sets 127.0.0.1:24860 bridge + 127.0.0.1:24861 vocal)
                                            val usbShape = StudioRoundedShape(10.dp)
                                            val usbAccent = if (isUsbConnected) p.accentPlay else p.accentPrimary
                                            Row(
                                                modifier = Modifier
                                                    .clip(usbShape)
                                                    .background(usbAccent.copy(alpha = if (isUsbConnected) 0.22f else 0.16f))
                                                    .border(0.75.dp, usbAccent.copy(alpha = 0.45f), usbShape)
                                                    .clickable {
                                                        draftHost = "127.0.0.1"
                                                        draftPort = "24860"
                                                        onUpdateSettings(
                                                            settings.copy(
                                                                lanBridgeHost = "127.0.0.1",
                                                                lanBridgePort = 24860,
                                                                remoteVocalServerHost = "127.0.0.1",
                                                                remoteVocalServerPort = 24861
                                                            )
                                                        )
                                                        onConnectLanBridge("127.0.0.1", 24860)
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = uiSpacing(6.dp)),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Usb,
                                                    contentDescription = null,
                                                    tint = usbAccent,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                                Text(
                                                    text = s.settingsUsbDirectConnect,
                                                    color = usbAccent,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1
                                                )
                                            }
                                            ActionPill(
                                                text = if (lanBridgeBusy) (if (isZh) "扫描中…" else "Scanning…") else (if (isZh) "扫描局域网" else "Scan LAN"),
                                                accent = p.accentSecondary,
                                                onClick = onScanLanBridgeServers
                                            )
                                            ActionPill(
                                                text = if (isZh) "连接电脑" else "Connect",
                                                accent = p.accentLanBridge,
                                                onClick = {
                                                    val h = draftHost.trim()
                                                    val pt = draftPort.toIntOrNull()?.coerceIn(1024, 65535) ?: 24860
                                                    if (h.isNotEmpty()) {
                                                        onUpdateSettings(
                                                            settings.copy(
                                                                lanBridgeHost = h,
                                                                lanBridgePort = pt,
                                                                remoteVocalServerHost = settings.remoteVocalServerHost.ifBlank { h }
                                                            )
                                                        )
                                                        onConnectLanBridge(h, pt)
                                                    }
                                                }
                                            )
                                            if (connectedLanServer != null) {
                                                ActionPill(
                                                    text = if (isZh) "断开" else "Disconnect",
                                                    accent = p.accentArm,
                                                    onClick = onDisconnectLanBridge
                                                )
                                            }
                                        }

                                        Text(
                                            text = s.settingsUsbDirectTip,
                                            color = p.textMuted,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )

                                        if (discoveredLanServers.isNotEmpty()) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                discoveredLanServers.forEach { srv ->
                                                    val isConn = connectedLanServer?.host == srv.host && connectedLanServer.port == srv.port
                                                    Row(
                                                        modifier = Modifier
                                                            .clip(StudioRoundedShape(9.dp))
                                                            .background(if (isConn) p.accentPlay.copy(alpha = 0.20f) else p.bgSurface)
                                                            .clickable {
                                                                draftHost = srv.host
                                                                draftPort = srv.port.toString()
                                                                onUpdateSettings(
                                                                    settings.copy(
                                                                        lanBridgeHost = srv.host,
                                                                        lanBridgePort = srv.port,
                                                                        remoteVocalServerHost = settings.remoteVocalServerHost.ifBlank { srv.host }
                                                                    )
                                                                )
                                                                onConnectLanBridge(srv.host, srv.port)
                                                            }
                                                            .padding(horizontal = 9.dp, vertical = uiSpacing(5.dp)),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                    ) {
                                                        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(if (isConn) p.accentPlay else p.accentLanBridge))
                                                        Text(
                                                            text = "${srv.hostName} (${srv.host}) · ${srv.pluginCount}" +
                                                                if (srv.rttMs > 0) " · ${srv.rttMs}ms" else "",
                                                            color = p.textPrimary,
                                                            fontSize = 10.sp,
                                                            fontWeight = if (isConn) FontWeight.SemiBold else FontWeight.Normal
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        if (connectedLanServer != null) {
                                            var lanPluginsExpanded by remember { mutableStateOf(false) }
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(StudioRoundedShape(10.dp))
                                                    .background(p.accentPlay.copy(alpha = 0.12f))
                                                    .padding(horizontal = 10.dp, vertical = uiSpacing(7.dp)),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(p.accentPlay))
                                                Text(
                                                    text = if (isZh) {
                                                        "已连接 ${connectedLanServer.hostName} (${connectedLanServer.host}:${connectedLanServer.port}) · ${discoveredLanPlugins.size} 个电脑插件" +
                                                            if (connectedLanServer.rttMs > 0) " · ${connectedLanServer.rttMs}ms" else ""
                                                    } else {
                                                        "Connected: ${connectedLanServer.hostName} (${connectedLanServer.host}:${connectedLanServer.port}) · ${discoveredLanPlugins.size} plugin(s)" +
                                                            if (connectedLanServer.rttMs > 0) " · ${connectedLanServer.rttMs}ms" else ""
                                                    },
                                                    color = p.textPrimary,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            }
                                            val visibleLanPlugins = if (lanPluginsExpanded || discoveredLanPlugins.size <= 5) {
                                                discoveredLanPlugins
                                            } else {
                                                discoveredLanPlugins.take(5)
                                            }
                                            visibleLanPlugins.forEach { lp ->
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(StudioRoundedShape(10.dp))
                                                        .background(p.bgSurface)
                                                        .padding(horizontal = 12.dp, vertical = uiSpacing(7.dp)),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Icon(
                                                        if (lp.isInstrument) Icons.Default.Piano else Icons.Default.AutoFixHigh,
                                                        null,
                                                        tint = p.accentLanBridge,
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(lp.displayName, color = p.textPrimary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        Text("${lp.vendor} · PC ${lp.formatLabel}", color = p.textMuted, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    }
                                                    Text(
                                                        text = if (lp.isInstrument) s.aapInstrument else s.aapEffect,
                                                        color = p.accentLanBridge,
                                                        fontSize = 9.5.sp,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                }
                                            }
                                            if (discoveredLanPlugins.size > 5) {
                                                PluginListCollapseToggleRow(
                                                    expanded = lanPluginsExpanded,
                                                    totalCount = discoveredLanPlugins.size,
                                                    hiddenCount = discoveredLanPlugins.size - 5,
                                                    isZh = isZh,
                                                    accent = p.accentLanBridge,
                                                    onToggle = { lanPluginsExpanded = !lanPluginsExpanded }
                                                )
                                            }
                                        }
                                    }

                                    // 6D. Remote PC Vocal Render Server (IridesStudioLink — shares PC host)
                                    SettingsCard(
                                        title = s.settingsRemoteVocalTitle,
                                        badge = s.betaBadge
                                    ) {
                                        var draftVocalHost by remember(settings.remoteVocalServerHost) { mutableStateOf(settings.remoteVocalServerHost) }
                                        var draftVocalPort by remember(settings.remoteVocalServerPort) { mutableStateOf(settings.remoteVocalServerPort.toString()) }

                                        SettingsSwitchRow(
                                            label = s.settingsRemoteVocalEnable,
                                            checked = settings.remoteVocalServerEnabled
                                        ) { enabled ->
                                            val h = draftVocalHost.trim().ifBlank {
                                                if (enabled && settings.lanBridgeHost.isNotBlank()) {
                                                    settings.lanBridgeHost.trim().also { draftVocalHost = it }
                                                } else {
                                                    ""
                                                }
                                            }
                                            val pt = draftVocalPort.toIntOrNull()?.coerceIn(1024, 65535)
                                                ?: settings.remoteVocalServerPort.takeIf { it in 1024..65535 }
                                                ?: 24861
                                            if (draftVocalPort.isBlank()) draftVocalPort = pt.toString()
                                            onUpdateSettings(
                                                settings.copy(
                                                    remoteVocalServerEnabled = enabled,
                                                    remoteVocalServerHost = h,
                                                    remoteVocalServerPort = pt
                                                )
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .weight(1.7f)
                                                    .height(32.dp)
                                                    .clip(StudioRoundedShape(9.dp))
                                                    .background(p.bgSurface)
                                                    .border(0.6.dp, p.borderHairline, StudioRoundedShape(9.dp))
                                                    .padding(horizontal = 9.dp),
                                                contentAlignment = Alignment.CenterStart
                                            ) {
                                                if (draftVocalHost.isEmpty()) {
                                                    Text(s.settingsRemoteVocalHostHint, color = p.textMuted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                BasicTextField(
                                                    value = draftVocalHost,
                                                    onValueChange = { next ->
                                                        draftVocalHost = next
                                                        onUpdateSettings(settings.copy(remoteVocalServerHost = next.trim()))
                                                    },
                                                    singleLine = true,
                                                    textStyle = TextStyle(color = p.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                                                    cursorBrush = SolidColor(p.accentPrimary),
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .width(68.dp)
                                                    .height(32.dp)
                                                    .clip(StudioRoundedShape(9.dp))
                                                    .background(p.bgSurface)
                                                    .border(0.6.dp, p.borderHairline, StudioRoundedShape(9.dp))
                                                    .padding(horizontal = 8.dp),
                                                contentAlignment = Alignment.CenterStart
                                            ) {
                                                if (draftVocalPort.isEmpty()) {
                                                    Text(
                                                        text = "24861",
                                                        color = p.textMuted,
                                                        fontFamily = FontFamily.Monospace,
                                                        fontSize = 11.sp,
                                                        maxLines = 1
                                                    )
                                                }
                                                BasicTextField(
                                                    value = draftVocalPort,
                                                    onValueChange = { raw ->
                                                        val filtered = raw.filter { ch -> ch.isDigit() }.take(5)
                                                        draftVocalPort = filtered
                                                        val parsed = filtered.toIntOrNull()
                                                        if (parsed != null && parsed in 1024..65535) {
                                                            onUpdateSettings(settings.copy(remoteVocalServerPort = parsed))
                                                        }
                                                    },
                                                    singleLine = true,
                                                    textStyle = TextStyle(color = p.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                                                    cursorBrush = SolidColor(p.accentPrimary),
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                            ActionPill(
                                                text = s.settingsRemoteVocalTest,
                                                accent = p.accentPrimary,
                                                onClick = {
                                                    val h = draftVocalHost.trim().ifBlank {
                                                        settings.lanBridgeHost.trim().also { fallback ->
                                                            if (fallback.isNotEmpty()) draftVocalHost = fallback
                                                        }
                                                    }
                                                    val pt = draftVocalPort.toIntOrNull()?.coerceIn(1024, 65535) ?: 24861
                                                    if (draftVocalPort.isBlank()) draftVocalPort = pt.toString()
                                                    onUpdateSettings(
                                                        settings.copy(
                                                            remoteVocalServerHost = h,
                                                            remoteVocalServerPort = pt
                                                        )
                                                    )
                                                    if (h.isNotEmpty()) {
                                                        onTestRemoteVocalServer(h, pt)
                                                    }
                                                }
                                            )
                                        }
                                        if (!remoteVocalServerStatus.isNullOrBlank()) {
                                            Text(
                                                text = remoteVocalServerStatus,
                                                color = p.accentPlay,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.sp
                                            )
                                        }
                                    }

                                    // ===== GROUP 3: LOCAL VOCAL SYNTHESIS ENGINE (OpenUtau / DiffSinger ONNX + UTAU) =====
                                    SettingsGroupBanner(
                                        icon = Icons.Default.RecordVoiceOver,
                                        title = s.settingsPluginsGroupVocal,
                                        accent = p.accentVocal,
                                        badge = s.betaBadge
                                    )

                                    // 6E. OpenUtau Dual-Backend Singing Engine (UTAU oto.ini + DiffSinger ONNX)
                                    SettingsCard(
                                        title = if (isZh) "OpenUtau 歌声合成引擎（DiffSinger ONNX + UTAU）" else "OpenUtau Vocal Engine (DiffSinger ONNX + UTAU)",
                                        badge = s.betaBadge
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = if (isZh) {
                                                    "声库 ${vocalVoicebanks.size} · 声码器 $installedVocoderCount"
                                                } else {
                                                    "${vocalVoicebanks.size} bank(s) · $installedVocoderCount vocoder(s)"
                                                },
                                                color = p.textSecondary,
                                                fontSize = 11.5.sp,
                                                modifier = Modifier.weight(1f)
                                            )
                                            ActionPill(
                                                text = if (isZh) "下载开源声库/声码器" else "Download Hub",
                                                accent = p.accentNeural,
                                                onClick = onOpenDiffSingerHub
                                            )
                                            ActionPill(
                                                text = if (isZh) "导入本地" else "Import",
                                                accent = p.accentVocal,
                                                onClick = onImportVocalVoicebank
                                            )
                                        }
                                        // Default voicebank selector (Auto or specific bank)
                                        var defaultVbExpanded by remember { mutableStateOf(false) }
                                        val selectedDefaultVb = vocalVoicebanks.firstOrNull {
                                            it.id == settings.defaultVocalVoicebankId
                                        }
                                        val selectedDefaultVbLabel = selectedDefaultVb?.name ?: s.settingsDefaultVocalAuto
                                        SettingsRow(label = s.settingsDefaultVocalVoicebank) {
                                            Box {
                                                Row(
                                                    modifier = Modifier
                                                        .clip(StudioRoundedShape(10.dp))
                                                        .background(p.bgSurface)
                                                        .clickable { defaultVbExpanded = true }
                                                        .padding(horizontal = 10.dp, vertical = uiSpacing(6.dp)),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Text(
                                                        text = selectedDefaultVbLabel,
                                                        color = p.accentPrimary,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.widthIn(max = 180.dp)
                                                    )
                                                    Icon(Icons.Default.ArrowDropDown, null, tint = p.textSecondary, modifier = Modifier.size(16.dp))
                                                }
                                                StudioDropdownMenu(
                                                    expanded = defaultVbExpanded,
                                                    onDismissRequest = { defaultVbExpanded = false }
                                                ) {
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                text = s.settingsDefaultVocalAuto,
                                                                color = if (settings.defaultVocalVoicebankId.isBlank()) p.accentPrimary else p.textPrimary,
                                                                fontSize = 12.sp,
                                                                fontWeight = if (settings.defaultVocalVoicebankId.isBlank()) FontWeight.SemiBold else FontWeight.Normal
                                                            )
                                                        },
                                                        onClick = {
                                                            defaultVbExpanded = false
                                                            onUpdateSettings(settings.copy(defaultVocalVoicebankId = ""))
                                                        }
                                                    )
                                                    vocalVoicebanks.forEach { vb ->
                                                        val vbTag = when (vb.backend) {
                                                            VocalBackendKind.OPENUTAU_DIFFSINGER -> "DiffSinger"
                                                            VocalBackendKind.OPENUTAU_UTAU -> "UTAU"
                                                            VocalBackendKind.BUILTIN_FORMANT -> if (isZh) "内置歌声" else "Built-in"
                                                        }
                                                        val isSelectedVb = settings.defaultVocalVoicebankId == vb.id
                                                        DropdownMenuItem(
                                                            text = {
                                                                Row(
                                                                    verticalAlignment = Alignment.CenterVertically,
                                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                                ) {
                                                                    Text(
                                                                        text = vb.name,
                                                                        color = if (isSelectedVb) p.accentPrimary else p.textPrimary,
                                                                        fontSize = 12.sp,
                                                                        fontWeight = if (isSelectedVb) FontWeight.SemiBold else FontWeight.Normal,
                                                                        maxLines = 1,
                                                                        overflow = TextOverflow.Ellipsis,
                                                                        modifier = Modifier.weight(1f, fill = false)
                                                                    )
                                                                    Box(
                                                                        modifier = Modifier
                                                                            .clip(StudioRoundedShape(5.dp))
                                                                            .background(Color(vb.accentHex).copy(alpha = 0.16f))
                                                                            .padding(horizontal = 5.dp, vertical = uiSpacing(1.dp))
                                                                    ) {
                                                                        Text(
                                                                            text = vbTag,
                                                                            color = Color(vb.accentHex),
                                                                            fontFamily = FontFamily.Monospace,
                                                                            fontSize = 9.sp,
                                                                            fontWeight = FontWeight.SemiBold
                                                                        )
                                                                    }
                                                                }
                                                            },
                                                            onClick = {
                                                                defaultVbExpanded = false
                                                                onUpdateSettings(settings.copy(defaultVocalVoicebankId = vb.id))
                                                            }
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        vocalVoicebanks.forEach { vb ->
                                            val tag = when (vb.backend) {
                                                VocalBackendKind.OPENUTAU_DIFFSINGER -> "DiffSinger"
                                                VocalBackendKind.OPENUTAU_UTAU -> "UTAU"
                                                VocalBackendKind.BUILTIN_FORMANT -> if (isZh) "内置歌声" else "Built-in"
                                            }
                                            val isDefaultVb = settings.defaultVocalVoicebankId == vb.id
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(StudioRoundedShape(10.dp))
                                                    .background(if (isDefaultVb) p.accentPrimary.copy(alpha = 0.10f) else p.bgSurface)
                                                    .then(
                                                        if (isDefaultVb) Modifier.border(0.75.dp, p.accentPrimary.copy(alpha = 0.45f), StudioRoundedShape(10.dp))
                                                        else Modifier
                                                    )
                                                    .clickable {
                                                        val nextId = if (isDefaultVb) "" else vb.id
                                                        onUpdateSettings(settings.copy(defaultVocalVoicebankId = nextId))
                                                    }
                                                    .padding(horizontal = 12.dp, vertical = uiSpacing(8.dp)),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(Icons.Default.RecordVoiceOver, null, tint = Color(vb.accentHex), modifier = Modifier.size(15.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        Text(
                                                            text = vb.name,
                                                            color = p.textPrimary,
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Medium,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f, fill = false)
                                                        )
                                                        if (isDefaultVb) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .clip(StudioRoundedShape(5.dp))
                                                                    .background(p.accentPrimary.copy(alpha = 0.18f))
                                                                    .padding(horizontal = 5.dp, vertical = uiSpacing(1.dp))
                                                            ) {
                                                                Text(
                                                                    text = if (isZh) "默认" else "Default",
                                                                    color = p.accentPrimary,
                                                                    fontSize = 9.sp,
                                                                    fontWeight = FontWeight.SemiBold
                                                                )
                                                            }
                                                        }
                                                    }
                                                    Text("${vb.author} · ${vb.language}", color = p.textMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                Text(tag, color = Color(vb.accentHex), fontFamily = FontFamily.Monospace, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
                                                IconToolButton(
                                                    width = 22.dp,
                                                    height = 22.dp,
                                                    onClick = {
                                                        val nextId = if (isDefaultVb) "" else vb.id
                                                        onUpdateSettings(settings.copy(defaultVocalVoicebankId = nextId))
                                                    }
                                                ) { _ ->
                                                    Icon(
                                                        imageVector = if (isDefaultVb) Icons.Default.Star else Icons.Default.StarOutline,
                                                        contentDescription = null,
                                                        tint = if (isDefaultVb) p.accentPrimary else p.textMuted,
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                }
                                                if (!vb.isBundled) {
                                                    IconToolButton(width = 22.dp, height = 22.dp, onClick = { onDeleteVocalVoicebank(vb) }) { fg ->
                                                        Icon(Icons.Default.DeleteOutline, null, tint = p.accentArm, modifier = Modifier.size(13.dp))
                                                    }
                                                }
                                            }
                                        }
                                        // Vocal Disk Cache + Audio-to-Vocal options
                                        Box(modifier = Modifier.fillMaxWidth().height(0.5.dp).background(p.borderHairline))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(uiSpacing(2.dp))) {
                                                Text(s.settingsVocalCacheTitle, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                                                Text(
                                                    text = vocalCacheSummary.ifBlank { s.settingsVocalCacheEmpty },
                                                    color = p.textMuted,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 10.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            ActionPill(
                                                text = s.settingsVocalCacheClear,
                                                accent = p.accentArm,
                                                onClick = onClearVocalCache
                                            )
                                        }
                                        Box(modifier = Modifier.fillMaxWidth().height(0.5.dp).background(p.borderHairline))
                                        Text(
                                            text = s.settingsAudioToVocalSection,
                                            color = p.textSecondary,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        SettingsSwitchRow(
                                            label = s.settingsAudioToVocalExtractExpr,
                                            checked = settings.audioToVocalExtractExpression
                                        ) {
                                            onUpdateSettings(settings.copy(audioToVocalExtractExpression = it))
                                        }
                                        SettingsSwitchRow(
                                            label = s.settingsAudioToVocalAutoLyrics,
                                            checked = settings.audioToVocalAutoLyrics
                                        ) {
                                            onUpdateSettings(settings.copy(audioToVocalAutoLyrics = it))
                                        }
                                        SettingsSwitchRow(
                                            label = s.settingsAudioToVocalSplitClips,
                                            checked = settings.audioToVocalSplitClips
                                        ) {
                                            onUpdateSettings(settings.copy(audioToVocalSplitClips = it))
                                        }
                                    }

                                    // ===== GROUP 4: LOCAL AUDIO / VOCAL / LYRICS RECOGNITION (ONNX) =====
                                    SettingsGroupBanner(
                                        icon = Icons.Default.GraphicEq,
                                        title = s.settingsPluginsGroupRecognition,
                                        accent = p.accentSynth,
                                        badge = s.betaBadge
                                    )

                                    SettingsCard(
                                        title = if (isZh) "本地神经网络识别模型（ONNX Runtime）" else "Local Neural Recognition Models (ONNX Runtime)",
                                        badge = s.betaBadge
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(uiSpacing(2.dp))) {
                                                Text(
                                                    text = if (isZh) {
                                                        "已安装 $installedRecognitionModelCount / $totalRecognitionModelCount 个本地模型"
                                                    } else {
                                                        "$installedRecognitionModelCount / $totalRecognitionModelCount local model(s) installed"
                                                    },
                                                    color = p.textPrimary,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                Text(
                                                    text = if (isZh) {
                                                        "MIDI 转谱 · 人声基频 · 离线歌词 · 去噪 / 去混响 / 人声提取"
                                                    } else {
                                                        "MIDI · Vocal F0 · Offline Lyrics · Denoise / De-reverb / Vocals"
                                                    },
                                                    color = p.textMuted,
                                                    fontSize = 10.sp,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            ActionPill(
                                                text = if (isZh) "下载/管理模型" else "Model Hub",
                                                accent = p.accentSynth,
                                                onClick = onOpenRecognitionHub
                                            )
                                        }
                                    }
                                }

                                // ---------- 7. MODELS (DSH-STYLE ISOLATED MULTI-PROVIDER & MODEL MANAGER) ----------
                                SettingsCategory.AI_COPILOT -> {
                                    SettingsCard(title = s.settingsAiGeneratorCardTitle) {
                                        SettingsSwitchRow(
                                            label = s.settingsAiGeneratorToolsToggle,
                                            checked = settings.aiGeneratorToolsEnabled
                                        ) {
                                            onUpdateSettings(settings.copy(aiGeneratorToolsEnabled = it))
                                        }
                                    }
                                    ModelsSettingsSection(
                                        aiConfig = settings.aiConfig,
                                        onUpdateAiConfig = { nextAi ->
                                            onUpdateSettings(settings.copy(aiConfig = nextAi))
                                        },
                                        onTestConnection = onTestAiConnection,
                                        onFetchModels = onFetchAiModels
                                    )
                                }

                                // ---------- 8. ABOUT (REAL APP ICON + FLOATING CREDITS & CHANGELOG MODALS) ----------
                                SettingsCategory.ABOUT -> {
                                    val isZh = settings.language == AppLanguage.ZH_CN
                                    var showCreditsModal by remember { mutableStateOf(false) }
                                    var showChangelogModal by remember { mutableStateOf(false) }

                                    // Hero Identity Card with real app icon
                                    val heroShape = RoundedCornerShape(p.scaledRadius(18.dp))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(heroShape)
                                            .background(p.bgPanel)
                                            .glassBorder(heroShape, highlightAlpha = p.glassBorderHighlightAlpha())
                                            .padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        Image(
                                            painter = painterResource(R.drawable.ic_irides_logo),
                                            contentDescription = s.appName,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.size(56.dp)
                                        )
                                        Column(verticalArrangement = Arrangement.spacedBy(uiSpacing(3.dp))) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(s.appName, color = p.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                                Box(
                                                    modifier = Modifier
                                                        .clip(StudioRoundedShape(8.dp))
                                                        .background(p.accentPrimary.copy(alpha = 0.16f))
                                                        .clickable(
                                                            interactionSource = remember { MutableInteractionSource() },
                                                            indication = null,
                                                            onClick = onVersionNumberTap
                                                        )
                                                        .padding(horizontal = 7.dp, vertical = uiSpacing(2.dp))
                                                ) {
                                                    Text("v${BuildConfig.VERSION_NAME}", color = p.accentPrimary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                                }
                                            }
                                            Text(s.aboutTagline, color = p.textSecondary, fontSize = 11.5.sp)
                                        }
                                    }

                                    // Compact Core Specs Card
                                    SettingsCard(title = s.catAbout) {
                                        AboutInfoRow(
                                            label = s.aboutVersionLabel,
                                            value = "${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                                            onValueClick = onVersionNumberTap
                                        )
                                        AboutInfoRow(s.aboutPackageLabel, "com.irideswave.daw")
                                        AboutInfoRow(if (isZh) "开源协议" else "License", "GNU GPL v3.0 (github.com/Afufuafa/IridesWave)")
                                        AboutInfoRow(s.aboutEngineLabel, "C++17 RT Core · DeferredReclaimer · Oboe 1.11.0 · ONNX")
                                        AboutInfoRow(s.aboutPluginSpecLabel, "CLAP v1.2 · OpenUtau Dual-Backend · USB-C / LAN Bridge · AAP 0.12")
                                        AboutInfoRow(s.aboutCodecsLabel, "WAV · LAME MP3 · AAC M4A · FLAC · SMF MIDI · GeneralUser GS")
                                    }

                                    // Two side-by-side prominent action buttons -> floating Morandi modals
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        AboutModalTriggerButton(
                                            icon = Icons.Default.Code,
                                            label = s.aboutOpenSourceCredits,
                                            accent = p.accentSecondary,
                                            modifier = Modifier.weight(1f),
                                            onClick = { showCreditsModal = true }
                                        )
                                        AboutModalTriggerButton(
                                            icon = Icons.Default.History,
                                            label = s.aboutChangelogTitle,
                                            accent = p.accentPrimary,
                                            modifier = Modifier.weight(1f),
                                            onClick = { showChangelogModal = true }
                                        )
                                    }

                                    // Floating Modal: Open-Source Attributions
                                    if (showCreditsModal) {
                                        SettingsFloatingModal(
                                            title = s.aboutOpenSourceCreditsTitle,
                                            icon = Icons.Default.Code,
                                            accent = p.accentSecondary,
                                            onDismiss = { showCreditsModal = false }
                                        ) {
                                            AboutInfoRow("IridesWave (GNU GPL v3.0)", "github.com/Afufuafa/IridesWave")
                                            AboutInfoRow("CLAP v1.2 ABI (MIT)", "github.com/free-audio/clap")
                                            AboutInfoRow("OpenUtau 规范 (MIT)", "github.com/stakira/OpenUtau")
                                            AboutInfoRow("DiffSinger 生态 (Apache-2.0)", "github.com/openvpi/DiffSinger")
                                            AboutInfoRow("OpenVPI 神经声码器 (按需下载)", "github.com/openvpi/vocoders")
                                            AboutInfoRow("ONNX Runtime (MIT)", "github.com/microsoft/onnxruntime")
                                            AboutInfoRow("SwiftF0 (MIT)", "github.com/lars76/swift-f0")
                                            AboutInfoRow("CREPE / PESTO / FCPE ONNX (MIT / LGPL)", "huggingface.co/Scicom-intl")
                                            AboutInfoRow("Spotify Basic Pitch (Apache-2.0)", "github.com/spotify/basic-pitch")
                                            AboutInfoRow("SenseVoice / Paraformer / GTCRN / DPDFNet (Apache-2.0)", "github.com/k2-fsa/sherpa-onnx")
                                            AboutInfoRow("UVR MDX-Net Models (MIT)", "github.com/TRvlvr/model_repo")
                                            AboutInfoRow("Apache Commons Compress (Apache-2.0)", "commons.apache.org/proper/commons-compress")
                                            AboutInfoRow("TinySoundFont (MIT)", "github.com/schellingb/TinySoundFont")
                                            AboutInfoRow("GeneralUser GS v2.0.3", "github.com/mrbumpy409/GeneralUser-GS")
                                            AboutInfoRow("Oboe (Apache-2.0)", "github.com/google/oboe")
                                            AboutInfoRow("AAP v0.12.2 (MIT)", "github.com/atsushieno/aap-core")
                                            AboutInfoRow("Jump3r / LAME (LGPL v2.1+)", "github.com/Sciss/jump3r")
                                            AboutInfoRow("Apple ALAC 规范 (Apache-2.0)", "github.com/macosforge/alac")
                                            AboutInfoRow("IridesStudioLink · Bridge 架构参考 (MIT)", "github.com/apohl79/audiogridder")
                                            AboutInfoRow("IridesStudioLink · VST3 SDK (GPLv3 / Dual)", "github.com/steinbergmedia/vst3sdk")
                                            AboutInfoRow("VST3 商标声明", "VST is a trademark of Steinberg Media Technologies GmbH")
                                        }
                                    }

                                    // Floating Modal: Changelog
                                    if (showChangelogModal) {
                                        SettingsFloatingModal(
                                            title = s.aboutChangelogTitle,
                                            icon = Icons.Default.History,
                                            accent = p.accentPrimary,
                                            onDismiss = { showChangelogModal = false }
                                        ) {
                                            ChangelogEntryRow(
                                                version = "v0.5.0",
                                                notes = if (isZh) {
                                                    "0.5.0 正式版发布（汇总 0.5.0dev1–0.5.0dev64 全部开发成果）：① 原生 DAG 多总线混音引擎与全功能混音台（编组/返回总线、推子前/后发送、侧链压缩检测与衰减表、PDC 延迟补偿、总线插入机架编辑，以及编曲窗↔混音台编组 100% 双向统一）；② 轨道与设备参数自动化全链路（编曲窗包络模式、钢琴卷帘设备参数视图与底部参数车道、设备身份绑定休眠恢复）；③ SoundFont2 第三方音源导入、文件原生预设解析、64 槽位 LRU 内存预算池与统一试听浏览；④ 内置波表合成器升级 v2（10 组抗混叠波表/36 参数/4 页签机架）、内置工作室效果器扩充至 21 款（含 5 款混响 + 21 个混响预设）及 79 个精选乐器预设；⑤ 统一设计系统、液态玻璃光学引擎与虹彩发光、全屏自定义工作区/首页背景（模糊/饱和/缩放/相册壁纸）、独立磨砂圆角玻璃岛工作区、0%–150% 圆角与 4 套一键质感套装；⑥ 顶部走带栏对称居中、窄屏自适应菜单栏、矮屏弹窗垂直滚动、自由工作区快捷键显隐折叠，并根治音频重载失声、波导吉他/拨弦静音与多项 Clip 交互/录音/波形问题。"
                                                } else {
                                                    "IridesWave v0.5.0 Official Release (consolidating 0.5.0dev1–0.5.0dev64): 1) Native DAG multi-bus mixing engine & full Mixer (Group/Return buses, pre/post sends, sidechain compressor detection & GR metering, PDC latency compensation, bus insert rack editing, and 2-way Arrangement<->Mixer group unification); 2) Full Track & Device Parameter Automation across Arrangement Envelope Mode and Piano Roll (with device-identity dormant recovery); 3) Third-party SoundFont2 (.sf2) import with native preset parsing, 64-slot LRU memory-budget pool, and unified audition browser; 4) Wavetable Synth v2 (10 band-limited tables, 36 params, 4-tab rack), 21 built-in C++17 studio FX (including 5 reverbs + 21 reverb presets), and 79 curated instrument presets; 5) Unified Design System, AGSL Liquid Glass optics & iridescent glow, full-bleed custom workspace/home backdrop (blur/saturation/zoom/wallpaper), frosted glass island panes, 0%–150% corners, and 4 Atmosphere Presets; 6) Symmetrical centered Transport Bar, adaptive narrow toolbars, short-screen popover scrolling, Docking Workspace shortcuts, and critical fixes for audio reload silence, waveguide guitar/ethnic silence, and Clip trim/drag/recording waveform accuracy."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev64",
                                                notes = if (isZh) {
                                                    "① 修复退回主页重进工程/重启软件/更新恢复工程后所有音频失去声音的严重 Bug（主线程异步解码回填音频池 + 路径自动回退解析）；② 彻底根治 Clip 交互顽疾：修复左端修剪抽搐闪现、修复长 Clip 拖拽虚影与落点偏移、对齐音频与 MIDI 录制起点、实时录音波形改为像素锁定零抖动生长、音频修剪波形正确截断不再压缩拉伸、MIDI 修剪内部音符缩略定格不偏移；③ 快捷键显隐底栏/资源库/编曲助手完整适配自由工作区（吸附窗格整块折叠展开 / 自由窗口隐藏恢复）；④ 全面统一编曲窗轨道组与混音台编组（双向实时同步创建、归属、颜色、折叠、音量/静音/独奏与删除）。"
                                                } else {
                                                    "1) Fixed critical bug where all audio clips went silent after returning to Home, restarting the app, or restoring projects (async IO audio pool decode + auto path fallback); 2) Fixed 6 Clip interaction/waveform issues: eliminated left-edge trim jitter/flashing, fixed long-clip drag ghost offset, unified Audio & MIDI recording start positions via lead-in latency padding, eliminated live recording waveform jitter with pixel-locked columns, fixed audio trim cropping instead of stretching, and pinned MIDI note thumbnails to exact timeline beats; 3) Enabled Bottom Dock / Library / AI Assistant shortcuts in Docking Workspace (folding/expanding docked panes and hiding/restoring floating windows); 4) Unified Arrangement track groups with Mixer Group Buses with full 2-way sync."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev63",
                                                notes = if (isZh) {
                                                    "① 重构顶部走带栏为对称均匀三段布局，通过自定义几何居中容器保证核心播放控制在宽屏、平板与窄屏双行模式下尽量居中（宽屏左 3 岛—中央播放—右 3 岛，中屏左 2 岛—中央播放—右 2 岛）；② 修复竖直高度过矮（如横屏/分屏）时主控栏、拍号、调式、节拍器与工作区面板等弹窗菜单无法上下滑动的问题，支持真实可见高度自适应裁剪与丝滑垂直滚动；③ 修复水平滑块与 BPM 拖动误吞垂直滚动手势，并同步强化下拉菜单、历史快照与 AI 模型选择弹窗的矮屏滚动体验。"
                                                } else {
                                                    "1) Redesigned the top Transport Bar with a symmetrical 3-zone layout and geometric centering so core playback controls stay centered across desktop, tablet, and compact 2-row modes (3-left/center/3-right on wide screens, 2-left/center/2-right on medium screens); 2) Fixed vertical scrolling in short-height/landscape windows for Master Bar, Time Sig, Scale, Metronome, and Dock Panel popovers with live visible-frame height clamping and smooth scrolling; 3) Switched horizontal sliders and BPM drag controls to horizontal-only drag gestures so they no longer hijack vertical popover scrolling, and hardened short-height scrolling across dropdowns, HistoryPopover, and the AI model picker."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev62",
                                                notes = if (isZh) {
                                                    "① 修复液态玻璃通透度调节到/离开 100% 时，设置界面与工作区窗格滚动位置强制跳回最顶部的问题（重构 LiquidGlassBox / liquidGlassSurface 保持单一组合槽位）；② 修复波导吉他与民族拨弦物理建模合成器静音的问题；③ 新增可调节的「液态玻璃发光」（0%–100%）虹彩棱边微光与内缘焦散柔光效果（AGSL + 跨版本渐变双路径），并同步接入外观预览与 4 套质感套装；④ 优化全工作区菜单栏智能排序与窄屏自适应压缩。"
                                                } else {
                                                    "1) Fixed scroll position jumping back to top in Settings and workspace panes when toggling Liquid Glass opacity to/from 100% (unified LiquidGlassBox / liquidGlassSurface composition slots); 2) Fixed silent output bug in waveguide guitar and ethnic plucked physical modeling synths; 3) Added adjustable Liquid Glass Glow (0%–100%) with iridescent prism edge filaments and velvety inner caustic bloom (AGSL + universal gradient fallback), synced to the live Appearance preview and 4 atmosphere presets; 4) Improved smart workspace menu bar ordering and narrow-screen adaptive compression."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev61",
                                                notes = if (isZh) {
                                                    "① 工作区与主界面背景全面统一，新增背景模糊度（0–36dp）、饱和度（0–160%）与缩放（100–140%）自由调节；② 窗口内部背景支持独立调节不透明度（25–100%）与模糊度（0–32dp），并在外观实时预览卡中所见即所得；③ 自由工作区窗格升级为独立磨砂圆角岛 + 透明背景间隔与统一底栏把手；④ 圆角柔和度范围扩大至 0%–150%，0% 支持完全锐利方角；⑤ 新增 4 套一键质感氛围套装（精密哑光 / 琉璃液态 / 锐利晶格 / 壁纸通透），应用后仍可继续精调。"
                                                } else {
                                                    "1) Unified main and workspace backdrop with free controls for blur (0–36dp), saturation (0–160%), and zoom (100–140%); 2) Added independent window interior opacity (25–100%) and blur (0–32dp) sliders reflected live in the Appearance preview card; 3) Upgraded docking workspace panes into independent frosted rounded islands with transparent backdrop gaps and unified bottom-bar drag handles; 4) Expanded corner roundness range to 0%–150% with crisp 0% square corners; 5) Added 4 one-tap Quick Atmosphere Presets (Studio Matte / Liquid Glass / Sharp Glass / Wallpaper Clear) that remain fully customizable afterward."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev60",
                                                notes = if (isZh) {
                                                    "① 重塑液态玻璃光学质感：移除廉价大面积白色顶部渐变抹白，收窄 AGSL 边缘折射带并升级为 1.0–1.8px 微细着色菲涅尔棱边，大幅提高全系玻璃面板与悬浮胶囊的奶油磨砂半径（18–26dp）；② 提升叠层可读性与原生模糊同步：优化 bgPanel/bgCanvas/bgElevated/bgFloating 高可读磨砂不透明度曲线，新增 Android 12+ 原生窗口实时模糊（ApplyNativeDialogWindowBlur）并接入设置窗口、弹窗与长按菜单；③ 全屏贯通工作区背景（StudioWorkspaceBackdrop）：彻底消除顶部播放栏附近背景截断感，新增 7 种背景预设（纯净实底/柔和极光/声学微栅/静谧深海/暖调余晖/双色渐变/自定义图片）、背景柔化暗度调节与相册选图持久化；升级外观实时预览卡所见即所得。"
                                                } else {
                                                    "1) Reworked Liquid Glass optics: removed the heavy white top sheen wash, refined AGSL bezel refraction to a tight curved rim with razor-fine 1.0–1.8px tinted Fresnel micro-edges, and boosted creamy frosted blur radii (18–26dp) across panels and capsules; 2) Higher readability & native window blur sync: tuned bgPanel/bgCanvas/bgElevated/bgFloating frosted opacity curves and introduced Android 12+ ApplyNativeDialogWindowBlur across Settings, manager dialogs, and dropdown/context menus; 3) Full-bleed StudioWorkspaceBackdrop: eliminated top-bar backdrop cutoff seams, added 7 selectable presets (Clean Solid / Soft Aurora / Acoustic Grid / Midnight Silk / Warm Dusk / Custom Gradient / Custom Image) with dimming slider and persistent gallery picker, and wired live WYSIWYG preview into Appearance Settings."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev59",
                                                notes = if (isZh) {
                                                    "① 全新原生 AGSL 光学液态玻璃引擎（LiquidGlassEngine）：基于 Compose 1.7 GraphicsLayer + Android 13+ RuntimeShader/RenderEffect，实现真正实时背景采样、高斯毛玻璃、圆角 SDF 凸镜边缘折射（弯曲背后像素）、RGB 棱镜色散、Vibrancy 饱和提亮及菲涅尔镜面/焦散高光，100% 实心时自动零开销旁路；升级环境光场极光流带与外观实时光学预览胶囊；② 全面修复并同步「默认工作区」（关闭自由吸附时）：补全与自由吸附一致的 RadiusMd + 单层微边框液态玻璃外框（资源库/编曲窗/混音台/底栏/右侧助手及竖屏悬浮抽屉），统一对称紧凑外边距；③ 放宽默认工作区侧栏拖窄下限（左侧 108–360dp / 右侧 190–440dp），向左或向右拖至极窄松手自动吸附折叠；④ 新增 Plate / Spring / Cloud FDN 3 款内置混响引擎与 21 个精选混响预设，支持点选/拖拽预设一键带参生效。"
                                                } else {
                                                    "1) Native AGSL Optical Liquid Glass Engine (LiquidGlassEngine): powered by Compose 1.7 GraphicsLayer + Android 13+ RuntimeShader/RenderEffect for real-time backdrop sampling, Gaussian frosted blur, rounded-rect SDF convex bezel refraction, RGB prism dispersion, vibrancy lift, and Fresnel key/caustic rims, with zero-overhead bypass at 100% solid matte; upgraded ambient wave ribbons and live optical glass capsule preview in Settings; 2) Restored & unified default workspace (docking off): matched DockTabGroupView's RadiusMd + single hairline liquid-glass panes across Library, Arrangement, Mixer, Bottom Dock, AI Assistant, and portrait drawers with symmetric compact outer padding; 3) Relaxed sidebar drag resize bounds (Library 108–360dp / Assistant 190–440dp) with drag-to-collapse snapping; 4) Wired 3 new built-in reverb engines (Plate / Spring / Cloud FDN) and 21 curated reverb presets with one-tap/drag preset parameter application."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev58",
                                                notes = if (isZh) {
                                                    "① 重做「液态玻璃」光学效果：引入轻量环境氛围光场底衬、顶缘高光折射光带与全系面板/画布真实通透度曲线（55%–100% 肉眼立现）；② 「边框与层次对比」扩展至 60%–150%，显著拉开层级明暗、网格与克制边框对比，并修复设置页工作区板块分隔线异常发亮的问题；③ 统一拖动把手视觉语言，修复编曲窗把手/回弹与片段标签垂直居中；④ 新增 6 款 P0 内置效果器与 24 个新内置预设。"
                                                } else {
                                                    "1) Liquid Glass optical rework: lightweight ambient radial glow backdrop, inner specular top sheen, and real panel/canvas translucency curves (55%–100% clearly visible); 2) Border & Surface Contrast expanded to 60%–150% for distinct tonal separation, grid clarity, and refined border scaling, plus fixed overly bright workspace dividers in Settings; 3) Unified resize splitter visual language and fixed Arrangement splitter/rebound & clip label centering; 4) Added 6 new P0 built-in effects and 24 new built-in presets."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev57",
                                                notes = if (isZh) {
                                                    "① 统一设计系统（StudioTokens + 语义色板，全面替换散落硬编码色）；② 外观页升级为自由色调工坊：新增实时迷你 DAW 预览卡、主/辅助强调色与固定轨道色 HSV 自由拾色器、界面基底色相/着色强度/冷暖色温/明暗/饱和度微调以及一键紧凑度预设；③ 可停靠工作区双向折叠重做；④ 内置波表合成器 v2 升级；⑤ 新增 5 款内置工作室效果器。"
                                                } else {
                                                    "1) Unified Studio design system (StudioTokens + semantic palette, clearing scattered hardcoded colors); 2) Appearance upgraded to the Free Tone & Palette Studio with live mini-DAW preview, HSV color pickers for primary/secondary/fixed track colors, surface tint hue/strength/temperature/brightness/accent saturation tuning, and one-tap density presets; 3) Two-way collapsible docking workspace rework; 4) Built-in Wavetable Synth v2 upgrade; 5) 5 new built-in studio effects."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev56",
                                                notes = if (isZh) {
                                                    "可停靠工作区面板现在可以最小化折叠到只显示标签栏：点标签栏右端的折叠图标（展开/折叠），面板内容收起、只保留标签栏；相邻面板自动占满剩余空间。"
                                                } else {
                                                    "Dockable workspace panes can now be minimized to just their tab strip: tap the collapse icon at the right end of the tab strip to hide the pane content (only the tabs remain), and the neighbouring pane fills the freed space."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev55",
                                                notes = if (isZh) {
                                                    "钢琴卷帘底部参数框（非包络模式）的参数下拉现在除片段参数外也列出设备参数：选中后可直接在底部车道绘制/拖动设备参数自动化（与编曲窗同一份 deviceLanes），标签与数值提示显示设备参数名和百分比。"
                                                } else {
                                                    "The piano roll bottom parameter lane selector (non-envelope modes) now also lists device parameters: selecting one lets you draw and drag device-parameter automation in the bottom lane (the same deviceLanes the arrangement edits), with the lane label and value HUD showing the device parameter name and percentage."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev54",
                                                notes = if (isZh) {
                                                    "修复轨道自动化拖点越界时点循环到另一端：拖拽值现在按手势开始所在轨道的范围 clamp（手指越过上界停在上限、越过下界停在下限），不再按手指下方的行重新计算。"
                                                } else {
                                                    "Fixed automation points wrapping to the other end when dragged past the track's vertical bounds: the dragged value is now clamped against the band of the track where the gesture started (above the top = max, below the bottom = min) instead of being re-measured from the row under the finger."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev53",
                                                notes = if (isZh) {
                                                    "① 钢琴卷帘底部力度/参数车道现在可以完全拖到 0 折叠（保留分隔条可拖回）；② 修复轨道自动化的曲线、参考线和主题色底带穿出到时间轴与编曲窗工具栏之上的问题（overlay 加裁剪）。"
                                                } else {
                                                    "1) The piano roll bottom velocity/parameter lane can now be dragged fully to 0 to collapse (the splitter handle remains to drag it back); 2) fixed automation curves, guide lines and tinted bands spilling over the timeline ruler and arrangement toolbar (the overlay is now clipped to the lane viewport)."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev52",
                                                notes = if (isZh) {
                                                    "修复两个问题：① 换设备时自动化曲线又继承到新设备：早于设备标识（deviceKey）的旧车道在载入时现在会绑定到当时的设备，之后换设备只进入休眠、不会套到新参数上；② 钢琴卷帘非包络模式下底部参数框的参数下拉没有跟随上下文列表（还显示硬编码的旧全集），现在与包络模式一致：SF2 轨不再出现波表/滤波参数，人声轨保留歌声参数。"
                                                } else {
                                                    "Two fixes: 1) automation curves inheriting onto a newly loaded device: legacy lanes without a device key are now bound to the device in their slot at load time, so later device changes leave them dormant instead of attaching to the new parameters; 2) the piano roll bottom parameter lane selector (non-envelope modes) now uses the same contextual parameter list as envelope mode (no wavetable/filter parameters on SF2 tracks, vocal parameters kept for vocal tracks)."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev51",
                                                notes = if (isZh) {
                                                    "设备参数自动化接入离线导出：离线渲染（WAV/MP3/M4A/FLAC 导出）现在会在每个渲染块按拍对启用的设备参数车道做线性插值并写入引擎，首点前用手动值、末点后保持末值；休眠/设备不匹配的车道不参与。"
                                                } else {
                                                    "Device-parameter automation now applies to offline export: the offline bounce interpolates enabled device lanes per block at the current beat and writes them to the engine (manual value before the first point, holds the last value after it); dormant or device-mismatched lanes are skipped."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev50",
                                                notes = if (isZh) {
                                                    "钢琴卷帘包络模式的参数菜单新增「设备 · 设备名 · 参数」段：选中后在当前 clip 的时间窗里显示并编辑轨道设备参数自动化（与编曲窗同一份 deviceLanes，改一处另一处同步），支持加点/拖点/双击删除/手绘，HUD 显示设备参数名与百分比。"
                                                } else {
                                                    "The piano roll envelope menu now has a Device section: selecting a device parameter shows and edits the track's device-parameter automation for the current clip window (the same deviceLanes the arrangement edits), with add/drag/double-tap-delete/freehand gestures and a HUD showing the device parameter name and percentage."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev49",
                                                notes = if (isZh) {
                                                    "设备自动化开关挪到参数栏：不再藏在参数下拉菜单末尾，改为底部参数栏「清除」左侧的电源图标按钮（启用 accentPlay / 停用灰色），仅当选中设备参数且已有自动化点时显示。"
                                                } else {
                                                    "The device automation switch moved out of the parameter dropdown to an icon button (PowerSettingsNew) left of the Clear button in the bottom parameter bar; accentPlay when enabled, muted when disabled, shown only when a device parameter with points is selected."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev48",
                                                notes = if (isZh) {
                                                    "设备参数自动化补全：① AI 新增 set_device_automation 动作，可按轨道/槽位/参数 id 写入或清除设备参数自动化（带设备身份与参数名，经过混音路由校验），上下文输出 devauto 摘要，动作卡片有展示；② 设备参数菜单末尾新增设备自动化开关（停用/启用此设备自动化）。"
                                                } else {
                                                    "Device-parameter automation additions: 1) new AI action set_device_automation writes or clears a device-parameter automation lane by track, slot and parameter id (with device identity and parameter name, validated through the mixer routing); the context shows a devauto summary and the action card presents it. 2) The device parameter menu ends with a device automation switch entry (Disable/Enable this automation)."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev47",
                                                notes = if (isZh) {
                                                    "轨道自动化的拖点数值提示改为与钢琴卷帘片段自动化完全同款的浮层（圆角 10、bgElevated 94%、glassBorder、内边距 10/4、accentPlay 等宽 11sp 粗体，视口右上角 10dp），不再是自绘的指针旁黑色小条。"
                                                } else {
                                                    "The arrangement automation drag value hint now uses exactly the same chip as clip automation in the piano roll (10dp radius, bgElevated at 94%, glassBorder, 10/4 padding, accentPlay monospace 11sp bold, top-right of the viewport with 10dp padding) instead of the custom dark strip drawn next to the pointer."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev46",
                                                notes = if (isZh) {
                                                    "设备自动化休眠恢复 + 绘制对齐：① 设备参数自动化绑定设备身份（pluginId+包名+路径，另存参数名/设备名）：换设备或移除设备时旧曲线进入休眠（保留、不求值、不套到新设备），同一设备重新加载到该槽位时自动恢复；参数菜单末尾列出「未连接的自动化」可逐条删除。② 轨道自动化绘制与片段自动化一致：0/50/100% 参考细线、第一个点之前虚线（手动/基准值）并竖线连到首点、末点之后实线延续、节点深色外圈+白芯。③ 拖动点时在指针旁显示参数数值浮层（音量 dB、声像 L/R、发送 %、片段参数与钢琴卷帘同格式、设备 %）。"
                                                } else {
                                                    "Dormant device automation + drawing parity: 1) Device-parameter lanes now carry device identity (pluginId+package+path plus param/device name): when the device in the slot changes or is removed the old curve goes dormant (kept, not evaluated, not applied to the new device) and re-attaches automatically when the same device returns to that slot; a section at the end of the parameter menu lists offline lanes with tap-to-delete. 2) Arrangement automation drawing now matches clip automation: 0/50/100% hairlines, dashed guide before the first point at the manual/base value with a vertical link to the first node, a solid continuation after the last point, and dark-ring white-core nodes. 3) While dragging a point a floating value HUD appears next to the pointer (volume dB, pan L/R, send %, clip params formatted like the piano roll, device %)."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev45",
                                                notes = if (isZh) {
                                                    "片段包络参数按轨道过滤：滤波截止 / 滤波共振 / 波表形态只在轨道装有波表合成器（设备含 Cutoff / OSC1 Morph）时列出；SF2 采样音源轨道不再出现「波表形态」等无关参数；旧工程里已有的滤波类包络仍会列出以便查看与删除；人声轨照常带歌声参数。"
                                                } else {
                                                    "Clip envelope parameters are now filtered per track: filter cutoff, resonance and wavetable morph only appear when the track has a wavetable synth (device exposes Cutoff / OSC1 Morph); sampled SF2 tracks no longer list wavetable morph and friends; legacy filter envelopes already present on a track stay listed so they remain visible and deletable; vocal tracks still get the vocal parameters."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev44",
                                                notes = if (isZh) {
                                                    "自动化调整：① 控制点与手绘恢复为两种模式，切换按钮改为图标（Timeline 控制点 / Gesture 手绘，无文字）；② 每条轨道各自记住自己的自动化参数，不同轨道可同时显示不同参数的曲线，底部参数栏显示/编辑当前选中轨道的参数；③ 滤波截止、滤波共振、波表形态恢复到片段自动化参数列表（设备参数段仍然保留）。"
                                                } else {
                                                    "Automation adjustments: 1) Control points and freehand are two modes again, switched by icon-only buttons (Timeline for points, Gesture for freehand). 2) Each track keeps its own automation parameter, so different tracks can show different parameter curves at once; the bottom parameter bar shows and edits the selected track's parameter. 3) Filter cutoff, resonance and wavetable morph are back in the clip automation parameter list (the device parameter section stays)."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev43",
                                                notes = if (isZh) {
                                                    "自动化交互收口：① 文案统一为「自动化」（模式按钮、菜单分段：轨道 · 自动化 / 片段 · 自动化 / 设备 · 设备名）；② 控制点与手绘合并，去掉切换 UI：点空白加点、按住空白拖动连画、拖已有点移动、双击删除，钢琴卷帘与编曲窗一致；③ 编曲窗自动化曲线与命中限制在 clip 的缩略图区域，点击 clip 标题栏直接选中该 clip；微缩轨道不参与编辑；④ 双指可竖直滚动轨道列表（横向滚动保留），不再画曲线；⑤ 自动化曲线改用强调色（同片段自动化），不再用轨道色。"
                                                } else {
                                                    "Automation interaction wrap-up: 1) UI wording unified to Automation (mode button; menu sections Track · Automation / Clip · Automation / Device · name). 2) Control points and freehand merged with the switch removed: tap empty to add, drag empty to draw, drag a point to move, double-tap to delete; the piano roll and the arrangement now share this. 3) Arrangement automation curves and hit area are limited to the clip thumbnail area, and tapping a clip title bar selects the clip; micro rows skip editing. 4) Two-finger drag scrolls the track list vertically (horizontal scrolling still works) instead of drawing. 5) Automation curves now use the accent colour (same as clip automation) instead of the faint track colour."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev42",
                                                notes = if (isZh) {
                                                    "设备参数自动化 + 包络手势修正：① 轨道自动化新增「设备 · 设备名」参数段——合成器/SF2/任意插件的参数都能在编曲窗包络模式里画曲线（存于轨道级 deviceLanes，按绝对拍、归一化 0..1），播放时按播放头实时写入设备参数；② 片段包络只保留片段固有参数（片段增益、片段声像、弯音、发送），滤波截止/共振/波表形态改由设备参数自动化承担；③ 修正包络模式激活时手形/编辑按钮同时点亮的问题；④ 编曲窗包络手势与钢琴卷帘对齐：点空白加点、拖动移动、双击点删除、手绘写入，双指或快捷键操作时立即取消草稿并进入 380ms 冷却，不再边缩放边画曲线；⑤ 通道「推子」参数正式改名为「音量」。"
                                                } else {
                                                    "Device-parameter automation and envelope gesture fixes: 1) Track automation gains a Device section listing every parameter of the track's instruments, SF2 devices and plugins; curves are stored as track-level absolute normalized deviceLanes and written to the device parameter at playback time. 2) Clip envelopes now keep only clip-intrinsic parameters (clip gain, clip pan, pitch bend, sends); filter cutoff/resonance/wavetable morph moved to device automation. 3) The Hand/Edit buttons no longer stay lit while Envelope mode is active. 4) Arrangement envelope gestures match the piano roll: tap to add, drag to move, double-tap a point to delete, freehand draw; two-finger or shortcut input cancels the draft and enters a 380 ms cooldown. 5) The FADER parameter is now labelled Volume."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev41",
                                                notes = if (isZh) {
                                                    "包络模式对齐钢琴卷帘：编曲窗的模式选择组改为 手形/编辑/包络 三个按钮（和钢琴卷帘的五模式组同款），包络模式不再另设在底部开关里；包络参数栏抽取为共享组件，钢琴卷帘与编曲窗使用同一视觉与交互（图标块、参数下拉、控制点/手绘·网格切换、点数、清除）；编曲窗参数菜单分段列出轨道自动化（推子/声像/发送→总线）与片段包络参数，且仅在包络模式激活时显示。"
                                                } else {
                                                    "Envelope mode now matches the piano roll: the arrangement mode switcher is a Hand/Edit/Envelope group (same style as the piano roll five-mode group) instead of a bottom toggle. The envelope parameter bar is a shared component used by both editors (icon block, parameter dropdown, control-point/freehand·grid switch, point count, clear). The arrangement menu lists track automation (fader/pan/send) and clip envelope parameters in sections and only appears while Envelope mode is active."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev40",
                                                notes = if (isZh) {
                                                    "自动化交互重做：撤掉底部「自动化」标签页与通道设置里的小画布，改为编曲窗「包络模式」——底部参数栏（包络模式开关 / 通道或片段作用域 / 参数下拉 / 控制点·手绘切换），开启后直接在轨道的 clip 上画曲线：点空白加点、拖动移动、长按删除、手绘连续写入，1/8 拍吸附；通道自动化（推子/声像/发送）与片段包络（片段增益/声像/滤波器/弯音等）都能在同一模式里编辑。"
                                                } else {
                                                    "Automation rework: the bottom Automation tab and the small dialog canvas are gone. A new Envelope mode in the arrangement adds a parameter bar at the bottom (toggle, Channel/Clip scope, parameter picker, control-point/freehand switch) and draws curves directly over the track clips: tap to add, drag to move, long-press to delete, freehand drawing with 1/8-beat snapping. Channel automation (fader/pan/send) and clip envelopes (clip gain/pan/filter/pitch bend...) are both edited in this one mode."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev39",
                                                notes = if (isZh) {
                                                    "① 轨道/总线自动化改到时间线：底部停靠栏新增「自动化」标签页，绝对拍时间轴、片段/循环区背景、播放头、1/8 吸附，点模式（点空白加点、拖动移动、长按删除）与手绘模式（连续写入），右上启用/停用/清除；通道设置窗口只保留摘要与「在自动化面板编辑」入口。② SF2 管理窗口的内存行移到窗口底部栏，改为显示真实运行内存（进程 PSS）与已载入音源数，不再把音源包体积当成占用内存。③ 内置真实采样预设去掉每个名称前重复的「真实」前缀。"
                                                } else {
                                                    "1) Track/bus automation now lives on the timeline: a new Automation tab in the bottom dock with an absolute-beat ruler, clip/loop backgrounds, playhead and 1/8 snap; point mode (tap to add, drag to move, long-press to delete) and freehand mode, plus enable/clear at the top right. Channel settings now only show a summary and an Edit on timeline entry. 2) The SoundFont manager memory line moved to the bottom bar and now reports real runtime memory (process PSS) and the loaded bank count instead of summing bank files. 3) Bundled SF2 presets no longer repeat a 真实 prefix in every name."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev38",
                                                notes = if (isZh) {
                                                    "0.5.0 P0 收尾：① 混音自动化——通道设置新增「自动化」面板（推子/声像/发送曲线，点击加点、拖动移动、长按删除、启用切换、清除），AI 新增 set_mix_automation / clear_mix_automation，上下文输出 auto 摘要；② SF2 内存池按字节预算（进程堆 1/8，64–512 MB）+ LRU 淘汰，管理窗口显示已载入数量与占用/预算，载入失败会提示回退内置库；③ AI 混音/自动化编辑改走 syncMixGraph 轻量路径，AI 可读主输出峰值 peak 与总线增益衰减 gr；④ 混音/AI 动作卡片补展示；⑤ 新增 UiKit 共享组件（置顶入口横幅、管理器弹窗框架、设置行），SoundFont 库入口与 DiffSinger 入口、SoundFont 管理窗口已迁移；⑥ 去掉不可达的旧编组轨创建分支；⑦ Release 仅构建 arm64-v8a，R8 与资源收缩保持。"
                                                } else {
                                                    "0.5.0 P0 wrap-up: 1) Mixer automation - a new Automation panel in channel settings (fader/pan/send curves; tap to add, drag to move, long-press to delete, enable toggle, clear); AI actions set_mix_automation / clear_mix_automation and an auto summary in the context. 2) SF2 pool with a byte budget (1/8 of the process heap, 64-512 MB) and LRU eviction; the manager shows loaded count, usage and budget, and warns when a bank falls back to the bundled one. 3) Mixer/automation AI edits use the syncMixGraph light path; AI can read master peak and bus gain reduction (peak/gr in LIVE). 4) Action cards show the new actions. 5) Shared UiKit components (pinned entry banner, manager dialog frame, setting row); SoundFont/DiffSinger pinned entries and the SoundFont manager now use them. 6) Removed the unreachable legacy group-track creation branch. 7) Release builds arm64-v8a only; R8 and resource shrinking stay on."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev36",
                                                notes = if (isZh) {
                                                    "AI 编曲助手混音台与导入音源接口：① 新增 create_bus/update_bus/delete_bus、set_track_route（输出、输入增益、发送增删改）、set_sidechain（目标总线槽位 + 源轨道或总线）、add_bus_fx/set_bus_device_params/toggle_bus_device_bypass/remove_bus_device；② 新增 create_track（midi/audio/vocal）与 set_soundfont（从 SF2_IMPORT 选导入音源时保留 .sf2 路径）；③ 上下文新增 MIX 总线段落、TRK 行的 trim/out/sends/det 与 SF2_IMPORT 段落；④ 所有路由/侧链改动都经 MixerRouting 检测，成环即跳过并说明；⑤ 新增 docs/AI_INTERFACE_SPEC.md，UI 设计规范扩到 12 节。"
                                                } else {
                                                    "AI mixer and imported-SoundFont protocol: 1) Adds create_bus/update_bus/delete_bus, set_track_route (output, trim, send add/update/remove), set_sidechain (target bus slot + track or bus source), add_bus_fx/set_bus_device_params/toggle_bus_device_bypass/remove_bus_device. 2) Adds create_track (midi/audio/vocal) and set_soundfont, which keeps the .sf2 path when the font comes from SF2_IMPORT. 3) The context gains a MIX bus section, per-track trim/out/sends/det fields and an SF2_IMPORT list. 4) Every routing/sidechain edit is validated through MixerRouting, so cycles are skipped with an explanation. 5) Adds docs/AI_INTERFACE_SPEC.md and extends the UI guidelines to 12 sections."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev32",
                                                notes = if (isZh) {
                                                    "导入音源适配机架与浮层钢琴：① 机架卡片标题显示导入文件名，预设选择器浏览该文件自己的预设表（名称 · 当前/总数），左右箭头在文件内切 bank/program 并保留路径；② 浮层钢琴乐器菜单新增「导入的音源」分组（移到合成器预设之后），点开进入统一预设窗口；③ 预设窗口内置与导入共用同一套卡片与搜索框（共享 Sf2PresetCard），导入模式隐藏分类栏并标注预设来自该文件；④ 新增导入预设试听预览，不写入工程；⑤ 试听按钮按稳定 key 切换暂停图标；⑥ 修复点内置真实采样入口时误开导入窗口的问题；⑦ 统一库内导入音源根组的布局与四个文件夹间距。"
                                                } else {
                                                    "Imported banks in the rack and floating piano: 1) The rack card titles the imported file and its selector browses the file's own preset table (name + index/total), with arrows stepping inside the file while keeping its path. 2) The piano instrument menu lists a new Imported banks section after the synth presets and opens the unified preset window. 3) Built-in and imported banks share one preset window and one card component (Sf2PresetCard); the imported mode hides the category row and notes that presets come from the file. 4) Adds imported preset audition that never commits to the project. 5) The audition button switches to a pause icon via a stable key. 6) Fixes the built-in entry opening the imported window. 7) Unifies the imported root group layout and the four folder gaps in the library."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev28",
                                                notes = if (isZh) {
                                                    "导入音源列出自己的预设：① 新增 SoundFontFileReader 解析 .sf2 的 RIFF pdta/phdr 表（按块大小跳过采样数据），读出该文件自己的预设名/bank/program，带路径与修改时间缓存；② 乐器库导入音源文件夹、机架卡片标题、管理窗口预设数量全部改用文件自身数据，不再套用内置 GeneralUser GS 目录；③ 管理窗口显示真实预设数；④ 置顶「SoundFont 音源库 · 导入/管理」入口改为横幅样式并跟随文件夹折叠；⑤ 载入轨道的设备携带 .sf2 路径，引擎按路径分配原生库槽位。"
                                                } else {
                                                    "Imported banks list their own presets: 1) A new SoundFontFileReader parses the RIFF pdta/phdr table (skipping sample chunks by size) and reads the file's own preset names, banks and programs, cached by path and modification time. 2) Library folders, the rack card title and the manager's preset count all use the file's own data instead of the bundled GeneralUser GS catalog. 3) The manager shows the real preset count. 4) The pinned SoundFont Library entry becomes a banner and follows the folder collapse state. 5) Devices loaded onto tracks carry the .sf2 path and the engine allocates a native bank slot per path."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev22",
                                                notes = if (isZh) {
                                                    "机架目标回退与导入音源收尾：① 选中总线通道条后若在编曲窗改选别的轨道，机架回到该轨道而不再粘在总线上；② 机架选中总线/主输出时展示其插入链；③ 通道条加宽（134/142 dp）避免名称截断；④ 钢琴卷帘多选音符时从任意选中音符边缘拖拽可按同一节奏量拉伸整组；⑤ 修复切库时 bank/program 被内置目录改写导致导入音源仍播内置音色的问题。"
                                                } else {
                                                    "Rack target fallback and imported-SoundFont polish: 1) After selecting a bus strip, choosing another track in the arrangement brings the rack back to that track instead of leaving it on the bus. 2) Selecting a bus or master strip shows its insert chain in the rack. 3) Strips widen (134/142 dp) so names are no longer truncated. 4) Edge-dragging any selected note in the piano roll resizes the whole selection by the same beat delta. 5) Fixes bank/program being rewritten by the bundled catalog so imported banks no longer play the built-in patches."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev21",
                                                notes = if (isZh) {
                                                    "设备机架与通道联动：① 选中编组、返回或主输出通道条后，下方设备机架直接显示并编辑该总线的插入链——参数、旁通、加效果、删除与排序都会写回总线，而不是写到轨道上；② 混音台的选中状态提升到工作区，点音轨通道条即选中该轨道，机架与钢琴卷帘跟随；③ 资源库可以把效果拖到通道条上（编组/返回/主输出自动取最小空闲槽位，上限 8），乐器与采样只落在音轨；④ 通道条加宽到 134 dp，通道名不再被截断。"
                                                } else {
                                                    "Device rack and channel link: 1) Selecting a group, return or master strip shows and edits that channel's insert chain in the device rack below - parameters, bypass, add FX, remove and reorder all write back to the bus instead of a track. 2) Mixer selection is hoisted to the workspace, so clicking a track strip selects that track and the rack and piano roll follow. 3) Library effects can be dragged onto a strip (buses and master take the lowest free insert slot, 8 max) while instruments and samples only land on tracks. 4) Strips are 134 dp wide so channel names are no longer truncated."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev18",
                                                notes = if (isZh) {
                                                    "编组并入总线：① 旧工程里的 GROUP 轨道在读取时自动转成编组总线——成员输出接进该总线，编组的推子、声像、静音/独奏与插入效果（FX）整体搬到总线上，轨道行消失；已经手动指定了输出目标的成员保留原输出，不会被悄悄改线；② 编组按钮现在直接创建一条编组总线（不再新增轨道行），编组与总线共用一套语义，彻底消除过去音量被乘两次的叠乘路径；③ 通道设置窗口里侧链驱动区上方的分隔线原本因为直接覆盖 alpha 而变成一条近白的实线，现改为保持主题发丝透明度并向两端渐隐；④ 新增迁移回归测试，覆盖嵌套编组、显式输出与幂等性。"
                                                } else {
                                                    "Groups merge into buses: 1) Legacy GROUP tracks are converted to group buses while loading - members are routed into the bus and the group's fader, pan, mute/solo and FX move onto it, so the group row disappears; members that already had an explicit output keep it and are never silently re-routed. 2) The group button now creates a group bus directly instead of adding a track row, so groups and buses share one model and the old double gain-staging path is gone. 3) The divider above the sidechain-drives block in channel settings replaced the palette alpha with a near-solid light line; it now keeps the theme hairline alpha and fades out at both ends. 4) Added regression tests for nested groups, explicit outputs and idempotency."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev16",
                                                notes = if (isZh) {
                                                    "通道设置窗口按类型分区：① 窗口改为自定义弹窗，标题栏显示通道色条、名称与类型标签，右上角关闭、底部完成；② 设置项拆成通道（名称 / 输入增益）、路由与发送、插入效果、侧链、乐器与插件、危险操作六个分区，每个分区独立卡片、标题栏与分隔线；③ 添加类操作固定在分区标题栏右侧，列表为空时显示占位文案；④ 窗口高度上限 720 dp，内容超出时底部渐隐，被裁切的面板读起来是还有更多；⑤ 试听等此前硬编码的中文改为双语字符串。"
                                                } else {
                                                    "Channel settings grouped by type: 1) The window is a custom dialog with a colour bar, channel name and type badge in the header, a close button and a Done button in the footer. 2) Settings are split into channel (name / input trim), routing and sends, inserts, sidechain, instrument and plugins, and a danger zone - each an independent card with its own header and divider. 3) Add actions sit in each card header and empty lists show a placeholder. 4) The window caps at 720 dp and fades its bottom edge while more content can be scrolled, so a clipped card reads as continuation. 5) The listen label and other hardcoded Chinese strings became bilingual resources."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev15",
                                                notes = if (isZh) {
                                                    "推子刻度与旋钮读数修复：① 刻度此前用线性增益映射去画 dB 值（3 dB 被当成 3 倍增益），除首尾外全部被夹到端点，这就是刻度只剩上下两条的根因——现在刻度、数字、0 dB 参考线与推子帽共用同一套 dB 映射，共 9 档、5 档带数字；② 旋钮加上标题、底盘、指针与下方读数，增益与声像等距成对；③ 增益旋钮、静音/独奏、推子与 dB 读数放进同一块甲板底板，样式与上方插入/发送面板一致；④ 修掉旋钮读数与推子底部读数被固定行高裁掉的问题；⑤ 编组与主输出不再常驻填充高亮，再次点击标题即可取消选中。"
                                                } else {
                                                    "Fader scale and knob readouts: 1) The scale painted dB values through the linear gain mapping (3 dB treated as 3x gain), so every tick except the extremes collapsed onto the ends - which is why only two ticks were visible. Ticks, labels, the 0 dB reference and the cap now share one dB mapping: nine ticks, five labelled. 2) Knobs gained a caption, a body disc, a pointer and a value readout, with gain and pan evenly paired. 3) Gain knob, mute/solo, fader and dB readout share one control deck matching the insert and send panels. 4) Fixed the knob readout and the fader readout being clipped by fixed row heights. 5) Bus and master strips no longer carry a permanent filled highlight, so tapping the header again clears the selection."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev13",
                                                notes = if (isZh) {
                                                    "混音台面板容器与选中态：① 根容器改用与编曲窗相同的圆角、玻璃描边与面板底色；② 选项栏下方的分隔线改用极细发丝线，不再是一条扎眼的白线；③ 通道条选中时的底色与边框高光对齐编曲窗轨道卡片。"
                                                } else {
                                                    "Mixer panel container and selection: 1) The root container now uses the same radius, glass rim and panel colour as the arrangement window. 2) The separator under the option bar is a hairline instead of a glaring white line. 3) A selected strip uses the same background and border highlight as an arrangement track card."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev10",
                                                notes = if (isZh) {
                                                    "混音台推子与面板迭代：① 推子居中、刻度列放在左侧凹槽旁，左右不再被电平表挤偏；② 面板改为圆角玻璃容器，与编曲窗顶栏统一；③ 多次试做刻度列的线与数字，直至 dev15 找到真正的映射错误。"
                                                } else {
                                                    "Mixer fader and panel iterations: 1) The fader is centred with the scale column beside the groove, so the meter can no longer push it off centre. 2) The panel became a rounded glass container matching the arrangement toolbar. 3) Several attempts at the scale column's ticks and numbers followed; the real mapping bug was only found in dev15."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev7",
                                                notes = if (isZh) {
                                                    "混音台推子与通道条布局修复：推子不再在第一次拖动后卡顿（草稿状态曾绑定已提交值），通道条不再整体滚动，插入与路由区只在内部滚动，推子、电平、dB 读数与静音/独奏固定在底部。"
                                                } else {
                                                    "Mixer fader and strip layout fixes: the fader no longer stutters after the first drag (the draft state was keyed on the committed value), strips no longer scroll as a whole, inserts and routing scroll internally, and the fader, meter, dB readout and mute/solo stay pinned at the bottom."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev6",
                                                notes = if (isZh) {
                                                    "混音台交互补全：① 总线插入效果可调参数与旁通，参数改动走原生实时接口；② 侧链检测支持试听（只送检测、不入声）；③ 通道设置里可看到压缩器实时增益衰减，并为每条检测源单独调节增益与推子前/后。"
                                                } else {
                                                    "Mixer interaction: 1) Bus insert parameters and bypass are editable and applied live through the native engine. 2) Sidechain detectors can be auditioned without leaking into the mix. 3) Channel settings show live compressor gain reduction and let each detector source set its own gain and pre/post."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev5",
                                                notes = if (isZh) {
                                                    "混音台通道条与布局：① 默认工作区把混音台作为编曲窗右侧的同级标签页；关闭自由停靠时，编曲窗与混音台顶栏选项区右上角各有一个「编曲 / 混音」切换开关；② 通道条选中时使用与编曲窗轨道相同的底色与边框高光；③ 轨道类型改用编曲窗同款图标；插入效果与发送/接收分为两个独立面板；④ 推子拖动时 dB 读数实时跟随，去掉底部 0 dB 按钮，改为双击推子归零；⑤ 发送面板强化为旋钮——发送量与发送声像各一个旋钮（拖动实时预览、双击复位、点击读数输入精确值），轨道声像同样改为旋钮；⑥ 静音/独奏移到声像旋钮右侧，按钮尺寸回到 28 dp。内核：总线改名、独奏、发送量与发送声像不再重建路由图，插入效果器尾音（延迟、混响）不会被打断；发送量自动化改为逐采样平滑，发送声像写入工程文件（schema 8）。"
                                                } else {
                                                    "Mixer strips and layout: 1) The default workspace opens the mixer as a sibling tab to the right of Arrangement; with free docking disabled, the arrangement and mixer top option rows each carry an Arrangement / Mixer switch at the top right. 2) A selected strip uses the same background and border highlight as a selected arrangement track. 3) Track types use the same icons as the arrangement, and inserts and sends/receives are now two separate panels. 4) The dB readout follows the fader while dragging, the bottom 0 dB button is gone and a double-tap on the fader resets to 0 dB. 5) The send panel is now knob-based — one knob for send level and one for send balance (live preview while dragging, double-tap to reset, tap the readout to type a value) — and track pan is a knob too. 6) Mute and solo sit next to the pan knob at the full 28 dp touch size. Engine: renaming a bus, solo, send level and send balance no longer rebuild the routing graph, so insert tails (delay, reverb) are not cut off; send automation is smoothed per sample and send balance is saved with the project (schema 8)."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev4",
                                                notes = if (isZh) {
                                                    "混音台推子与通道条修复：① 推子后续几次无法平滑拖动已修复——拖动中每帧都会更新引擎音量，而推子草稿状态原先绑定在已提交的值上，提交后的下一次拖动中状态被反复重建而卡顿；现在草稿只在手势结束后同步，声像控件同样处理；② 通道条自身不再滚动，插入与路由区只在内部滚动，推子、电平、dB 读数和静音/独奏固定在底部，避免推子与外层滚动争抢同一次拖动；③ 信息密度调整——推子长度在所有通道统一，dB 读数、0 dB 归位与静音/独奏合并到底部一行，每条发送增加 dB 读数，通道标题增加轨道类型标记（MIDI / 音频 / 人声）。"
                                                } else {
                                                    "Mixer fader and strip fixes: 1) The fader no longer stutters after the first drag — the engine was updated on every pointer event while the fader's draft state was keyed on the committed value, so after a commit the state was rebuilt mid-drag; the draft is now synced only after the gesture ends, and the pan control was fixed the same way. 2) Channel strips no longer scroll as a whole: inserts and routing scroll internally while the fader, meter, dB readout and mute/solo stay pinned at the bottom, so the fader no longer competes with an outer scroll for the same drag. 3) Density — fader length is identical on every strip, the dB readout, 0 dB reset and mute/solo share one footer row, each send shows its dB value, and strip headers carry a track-type tag (MIDI / audio / vocal)."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev3",
                                                notes = if (isZh) {
                                                    "混音台界面重做：① 通道条按主流 DAW 的阅读顺序重排——名称与类型标记、插入效果、发送、输出去向、声像、推子与电平、dB 读数、静音/独奏，同一参数在所有通道处于同一高度，Master 固定在右侧；② 推子改为对数行程（−60 dB 至 +3.5 dB，0 dB 带参考刻度），拖动时引擎实时跟随，松开后提交为一次可撤销的编辑，点击读数可输入精确 dB；③ 电平表改为竖向立体声，峰值与 RMS 分层显示，带峰值保持与可复位的过载指示；④ 插入、发送和输出改为紧凑入口，不再挤占推子空间，高度不足时内部滚动；⑤ 新增通道设置弹窗，可编辑总线名称、输入增益、逐条发送与推子前/后、侧链检测源与增益、插入链排序与旁通，并可删除总线（指向它的连接自动回到 Master，可撤销）；⑥ 全部文案接入中英双语，配色、圆角、玻璃描边、按钮尺寸与间距沿用现有主题设置。"
                                                } else {
                                                    "Mixer redesign: 1) Channel strips follow the reading order used by mainstream DAWs — name and type badge, inserts, sends, output, pan, fader and meter, dB readout, mute/solo — with every parameter at the same height across strips and Master pinned on the right; 2) Faders use a logarithmic travel (-60 dB to +3.5 dB with a 0 dB reference tick); the engine follows the drag live and the edit is committed once on release, and tapping the readout types an exact dB value; 3) Meters are vertical stereo with peak and RMS layers, a peak-hold line and a resettable overload indicator; 4) Inserts, sends and output are compact entries that no longer crowd the fader and scroll internally when space is tight; 5) A new channel settings dialog edits bus name, input trim, per-send level and pre/post, sidechain detector source and gain, insert order and bypass, and can remove a bus (connections fall back to Master, undoable); 6) All text is bilingual and colours, radii, glass rims, button sizes and spacing follow the existing theme settings."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev2",
                                                notes = if (isZh) {
                                                    "混音后端 M3/M4 + 内核可靠性加固：① 侧链压缩——音轨或总线可把推子前/后的信号送到指定总线上的内置压缩器作为检测输入，检测信号不混入目标总线的声音，连接随工程保存，环路与无效目标会被拒绝；② 插件延迟补偿——按插件报告的采样帧数对齐直达、发送、返回和检测路径，旁路变化后重算，声卡往返延迟与网络抖动不在补偿范围；③ 通道自动化——音轨与总线支持推子、声像、发送量曲线（按工程拍位保存），一次拖动生成一次可撤销的 Touch 编辑；④ 总线与返回导出——可单独导出 Master、指定总线或旧 A/B 返回的 WAV，保留上游处理和侧链，默认不含节拍器；⑤ 可靠性——统一控制线程与音频回调的并发边界（重配前等待活动回调退出，期间新回调输出静音），旁路状态改为原子值，延迟线先准备再整体替换；⑥ 新增原生回归测试与模型测试。"
                                                } else {
                                                    "Mixing backend M3/M4 + engine reliability: 1) Sidechain compression — a track or bus can send its pre/post-fader signal to the built-in compressor on a chosen bus as a detector input without mixing it into that bus; connections are saved with the project and cycles or invalid targets are rejected. 2) Plugin delay compensation — direct, send, return and detector paths are aligned by the sample counts plugins report and recomputed after bypass changes; device round-trip latency and network jitter are out of scope. 3) Channel automation — fader, pan and send curves for tracks and buses, stored in project beats, with one drag producing one undoable Touch edit. 4) Bus and return export — Master, a chosen bus or the legacy A/B returns can be exported to WAV with upstream processing and sidechains intact and no metronome. 5) Reliability — the control thread now waits for active audio callbacks before reconfiguration (new callbacks output silence instead of blocking), bypass state is atomic, and delay lines are staged before being swapped in. 6) Added native and model regression tests."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.5.0dev1",
                                                notes = if (isZh) {
                                                    "混音与总线 M0–M2：① 真实的编组与返回总线——普通轨、编组、效果返回和 Master 现在有实际音频路径，音轨改接到编组后不再重复直达 Master，支持嵌套编组、推子前/后发送，以及总线和 Master 的插入效果链，会拒绝环路与无效端口；② 总线音量、声像、输入增益和静音可实时调节而不重建效果器链，已产生的延迟尾音不会被截断；③ 可停靠混音台——从「工作区面板 → 混音台」打开，支持停靠、标签页和浮动窗口，可调增益、声像、静音/独奏并查看左右声道电平；④ 工程迁移——新工程保存并恢复总线连接、发送和效果器顺序，旧工程保留原有 A/B 发送与默认增益，旧编组不会自动多一级衰减；⑤ 以未修改的 0.4.5 内核为基准记录了五组数值回归，改接总线后据此核对旧工程声音不变。"
                                                } else {
                                                    "Mixing & buses M0–M2: 1) Real group and return buses — tracks, groups, effect returns and Master now have an actual audio path; a track routed to a group no longer also reaches Master directly, with nested groups, pre/post-fader sends and insert chains on buses and Master, while cycles and invalid ports are rejected. 2) Bus volume, pan, input trim and mute update live without rebuilding the effect chain, so delay tails are not cut off. 3) Dockable mixer — opened from Workspace Panels → Mixer, dockable, tabbable and floatable, with gain, pan, mute/solo and stereo meters. 4) Migration — new projects save and restore routes, sends and insert order; older projects keep their A/B sends and default gains, and legacy groups stay organisational. 5) Five numeric baselines were recorded on the unmodified 0.4.5 engine and are used to confirm older projects sound unchanged after re-routing."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.5",
                                                notes = if (isZh) {
                                                    "正式发布（汇总 0.4.5dev1–dev17）：① 可停靠工作区——资源库、编曲窗、设备机架/钢琴卷帘、编曲助手四个面板可任意分割停靠、合并为标签组或拖出成浮动窗口，来回拖动不丢内部状态，布局自动保存并可存 8 套命名预设，插件原生界面同样作为工作区窗口参与拖动缩放，随时可一键回到固定布局；② 全局界面缩放——界面缩放（60%–125%）外新增「按钮尺寸」(70%–120%) 与「界面间距」(60%–120%)，缩放真正作用于所有浮层与菜单，间距也开始影响纵向排布；③ Clip 选择模式——编曲窗新增拖拽/选择模式切换，选择模式下单指框选、双指平移，与轨道复选彻底解耦；④ 浮层钢琴触后表情——落指锁定音高后，向上滑输出触后（通道/复音触后、CC1、CC74 可选，带实时压力光条），左右抖动输出揉弦颤音，灵敏度与幅度可调；触后已打通 MIDI 1.0/2.0 UMP、外接 MIDI、CLAP、LAN 桥、AAP 与全部内置乐器；⑤ 琴键音名、延音踏板、触后相关开关统一收进「设置 → 轨道 → 浮层钢琴」；⑥ 节拍器与录制准备音音色完全统一（4 种音色一处调节两边生效）；⑦ 主控栏更名并新增 TAP 测速，窄屏电平条并入。修复：主线程音频解码导致的 ANR、大工程与高 DPI 平板的时间轴宽度闪退、浮层钢琴频繁多指弹奏的触屏僵死与快捷键误触发、AAP 插件周期性爆音与拖浮黑屏、撤销后重做失效、录音片段起点偏移与波形挤压抖动、外接 MIDI 录制重叠音符等。"
                                                } else {
                                                    "Official release (aggregating 0.4.5dev1–dev17): 1) Dockable workspace — Library, Arrangement, Device Rack/Piano Roll and the Assistant can be split-docked anywhere, merged into tab groups, or detached into floating windows; internal state survives re-docking, layouts are auto-saved with up to 8 named presets, plugin GUIs participate as workspace windows, and the classic fixed layout is one switch away. 2) Global UI scaling — alongside UI Scale (60%–125%) there are now Button Size (70%–120%) and UI Spacing (60%–120%); scaling now really applies to every overlay and menu, and spacing also compacts vertical rhythm. 3) Clip selection mode — the arrangement toolbar gains a Drag/Select switch; select mode draws a marquee with one finger and pans with two, fully decoupled from track multi-select. 4) Floating piano aftertouch — with pitch locked on press, sliding up sends aftertouch (channel/poly aftertouch, CC1 or CC74, with a live pressure bar) and wiggling sideways sends vibrato; sensitivity and depth are adjustable. Aftertouch is wired through MIDI 1.0/2.0 UMP, external MIDI, CLAP, LAN bridge, AAP and all built-in instruments. 5) Key labels, sustain mode and every aftertouch option now live together in Settings → Tracks → Floating Piano. 6) Metronome and count-in share one set of four click sounds, adjusted in one place. 7) Master Bar gains a TAP button, and narrow screens fold the level strip into it. Fixed: main-thread audio decode ANR, timeline-width crashes on large projects and high-DPI tablets, touch lock-ups and accidental shortcut triggers on the floating piano, AAP periodic crackle and black screens after re-docking, broken redo after undo, recording clip start offset plus squeezed/trembling live waveform, and overlapping notes when recording from external MIDI."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.5dev7",
                                                notes = if (isZh) {
                                                    "ANR 主因修复（主线程解码）+ 布局溢出二次修复 + 标签页秒切 + 选择模式独立 + 停靠/拖拽精修：① getOrDecodeAudio 拒绝在主线程执行（此前 ANR 时主线程阻塞在 MediaCodec），浮层钢琴手势拦截改用标准 detectTapGestures，修复按键不灵敏；② 时间轴宽度改为按密度反算 dp 上限，修复高 DPI 平板 123200px 的 Constraints 崩溃；③ 编曲窗新增拖拽/选择模式切换按钮，选择模式单指框选、双指平移，与轨道复选彻底解耦（复选时可正常上下滚动音轨）；④ 同窗格标签切换改为 keep-alive 常驻，秒切不再重建重面板；⑤ 插件独立窗格标签可点击/长按拖出，关闭插件同步清理空窗格，修复标签无法选中与 0:0 残留；⑥ 标签拖拽起点改为实时手指位置，消除起步滞后；⑦ 自由窗/插件窗整条标题栏空白区可拖动窗口；⑧ 工作区面板浮窗内开关面板不再关闭浮窗；⑨ 声码器中心随界面缩放，「界面间距」开始作用于垂直方向（顶栏高度/行距/设置页纵向间距）；⑩ 节拍器图标恢复两个点并按真实节拍相位明暗闪烁；⑪ 解码布局时新增面板唯一宿主去重。"
                                                } else {
                                                    "ANR Root Cause (Main-Thread Decode) + Layout Overflow #2 + Instant Tab Switching + Independent Selection Mode + Docking/Drag Polish: 1) getOrDecodeAudio now refuses to run on the main thread (the ANR stack was blocked in MediaCodec), and the piano sheet's gesture blocking uses plain detectTapGestures so menu keys respond reliably; 2) Timeline width is clamped in DP derived from density, fixing the 123200px Constraints crash on high-DPI tablets; 3) The arrangement toolbar gained a Drag/Select mode switch — select mode draws the marquee with one finger and pans with two, fully decoupled from track multi-select (so tracks still scroll while selecting); 4) Tabs inside a pane are now keep-alive, so switching is instant; 5) Dedicated plugin-pane tabs are clickable and long-press draggable, and closing a plugin removes its now-empty pane (no stale 0:0); 6) Tab drags now anchor at the live finger position, removing the startup lag; 7) The whole title bar background of floating/plugin windows drags the window; 8) Toggling panels inside the Workspace Panels popover no longer closes it; 9) The DiffSinger hub scales with the UI and UI Spacing now compacts vertical rhythm (top bar height/gaps, settings rows, hub); 10) The metronome button is again two dots that blink with the real beat phase; 11) Decoding a docking layout now de-duplicates panel hosts."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.5dev6",
                                                notes = if (isZh) {
                                                    "Clip 选择模式重构 + 插件独立窗格 + 全局 UI 缩放/密度 + 工作区菜单浮窗化 + 录音跳过准备拍：① 移除长按空白区域框选，拖拽模式保持不变，新增「选择模式」（由音轨多选开关进入）——单指空白处滑动直接拉出选择框、双指滑动平移视图；② 停靠模型新增插件专属窗格（DockNode.PluginPane），插件标签拖到分割间隙或窗格边缘即在该处新开独立插件窗格，编码器以 P{track:slot} 表示且兼容旧布局；③ 界面缩放下限放宽到 60% 并让浮层类 UI 真正跟随缩放（拍号/调式/节拍器/时基聚合/工作区面板浮窗、长按与右键菜单、和弦生成器、预设浏览器、AI 面板与技能库、设置子弹窗），新增「按钮尺寸」(70%–120%) 与「界面间距」(60%–120%) 可调项，100% 时与原视觉一致；④ 顶部工作区面板菜单改为与调式/拍号一致统一浮窗；⑤ 录音设置新增「播放中直接录制（跳过准备拍）」；⑥ 节拍器「仅录制时开启」状态持久化。"
                                                } else {
                                                    "Clip Selection Mode + Dedicated Plugin Panes + Global UI Scale/Density + Workspace Menu Popover + Punch-In Recording: 1) Removed the long-press marquee; drag mode is unchanged, while a new Selection Mode (entered via the track multi-select toggle) draws the marquee with a single-finger swipe and pans the view with two fingers; 2) The dock model gained DockNode.PluginPane so dropping a plugin tab onto a splitter gutter or pane edge opens a dedicated plugin pane there (encoded as P{track:slot}, old layouts still load); 3) UI scale lower bound relaxed to 60% and overlay UIs now really scale (meter/tempo/scale/metronome/tempo-cluster/workspace popovers, long-press and context menus, chord generator, preset browsers, AI panel and skill manager, settings sub-modals), plus new Button Size (70-120%) and UI Spacing (60-120%) controls that are pixel-identical at 100%; 4) The top Workspace Panels menu became a unified popover matching the meter/scale popovers; 5) Added a Punch-In While Playing (skip count-in) recording setting; 6) The metronome record-only state is now persisted."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.5dev5",
                                                notes = if (isZh) {
                                                    "卡顿/锁死回归修复 + 插件自由窗管理 + 标签拖拽阈值 + 节拍器与顶栏重构：① 浮层钢琴不再无差别吞掉子控件指针事件，修复全屏触屏锁死与菜单栏按钮难点（仅吞未被消费的空白区触摸）；② 音轨滑动连选改为按住 180ms 后纵向滑动即生效；③ 窄屏编曲助手浮窗显隐统一由单一条件判定，修复浮窗消失；④ 停靠工作区活动标签改为本地状态，切换标签不再复制/编码整棵快照，消除卡顿；⑤ 插件自由窗标签可拖入任意停靠窗格；⑥ 保参重载改为只增不重建，插件窗位置得以保持；⑦ 应用预设前强制停止试听并释放试听音符；⑧ 插件窗预设条替换为单个图标唤出按钮，不再遮挡标签；⑨ 标签拖拽加入 220ms 长按阈值，快速横滑仍可滚动标签栏；⑩ 顶栏移除保存按钮改为自动保存提示胶囊，节拍器改为纯图标 + 单击唤出统一浮窗并新增「仅录制时开启」联动，窄屏顶栏改为两行（时基/速度聚合按钮 + 播放控制栏），移除标签组右上角自由窗口化按钮。"
                                                } else {
                                                    "Stutter/Touch-Lock Regression Fixes + Plugin Window Management + Tab Drag Threshold + Metronome & Transport Refactor: 1) Piano overlay no longer swallows pointer events that children already handled, fixing full-screen touch lockup and unresponsive menu buttons; 2) Track swipe multi-select now starts with a 180ms press-and-hold plus vertical drag; 3) Portrait AI drawer visibility unified under a single condition, fixing the drawer disappearing on narrow screens; 4) Docking workspace active tab is now local state, so tab switching no longer copies/encodes the whole snapshot; 5) Plugin window tabs can be dropped into any dock pane; 6) Reload-keeping-params no longer recreates plugin windows, preserving their position; 7) Applying a preset now force-stops any running audition; 8) Plugin window preset strip replaced by a single icon button so it cannot occlude tabs; 9) Tab dragging now requires a 220ms press threshold so quick horizontal swipes still scroll the strip; 10) Transport: save button replaced by an auto-save pill, metronome became a pure icon opening the unified popover with a record-only toggle and linked open logic, narrow screens get a two-row layout (tempo cluster button + transport row), and the per-pane float button was removed."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.5dev4",
                                                notes = if (isZh) {
                                                    "大工程崩溃/爆音/自动化/多指触控彻底修复 + 复选/竖屏 AI/进度条与全界面交互精修：① 修复过多轨道与超长工程下 Compose Constraints 打包位宽溢出崩溃（编曲窗音轨头与时间线车道改为同步虚拟化 LazyColumn，安全上限保护）；② 彻底消除 wavetable/fablesynth/EQ 等 AAP 插件约 48 次/分钟的周期性轻微爆音（移除 250ms×5 定时 getState/预设轮询，播放期间跳过同步状态抓包，延长空闲休眠静默阈值并取消唤醒淡入截断）；③ 修复沉浸式模式下高频多指触发浮层钢琴导致全屏触屏锁死并降低滑音擦响（钢琴底板改用非阻塞指针消费 + 4dp 琴键防抖滞回 + 禁止将钢琴多指纳入全局多指手势抑制）；④ 修复 Clip 级自动化在片段结束及空隙处残留尾值污染后续声音的问题（在片尾注入端点边界哨兵恢复基线）；⑤ 统一音轨与资源库复选方式（平时隐藏复选框、仅切换多选按钮后显示，支持双击复选框按住上下连选；空白轨道长按拖出框选框批量选中 Clip；抑制双指/三指手势误选中 Clip）；⑥ 修复竖屏 AI 编曲助手浮窗紧贴顶栏、全屏背景变暗与点击外部关闭；新增导出/分享文件及加载插件时的进度条提示；⑦ 精修多项 UI/交互：钢琴卷帘量化按钮仅保留尺子图标、歌词按钮改用「文A」；AI 回复底部展示单轮 Token 消耗与耗时、对齐 Skill 弹窗宽度、移除 AI 面板右上角关闭按钮；首页将导入工程移入更多菜单并将「…」置于设置左侧、底部新建改为圆形「+」悬浮按钮；首页导出 .irsp 同步提供工程文件结构预览；修复插件浮窗右下角缩放手柄被 SurfaceView 遮挡、支持将插件窗标签拖入停靠窗格、竖向机架改为手动调高、修复顶部边缘停靠与分割手柄拖一次失效并消除了切换标签卡顿。"
                                                } else {
                                                    "Large-Project Crash, AAP Crackle, Clip Automation & Multi-Touch Fixes + Selection/UI/Docking Polish: 1) Fixed Compose Constraints overflow crash on projects with many tracks/bars by virtualizing track headers & timeline lanes with synchronized LazyColumn and safe layout bounds; 2) Eliminated steady ~48/min AAP crackle (e.g. wavetable/fablesynth/EQ) by removing periodic 1.25s Binder state/preset polling, skipping state capture while playing, and tuning remote idle-sleep wake thresholds; 3) Fixed immersive-mode touch lockup from frequent multi-finger piano glissandos and added 4dp key-edge hysteresis; 4) Fixed clip-level automation holding its last value past clip end by emitting end-boundary reset sentinels; 5) Unified track multi-select with Library (hidden until toggle, double-tap-hold vertical swipe multi-select), added empty-lane marquee clip box selection, and suppressed 2/3-finger shortcuts from selecting touched clips; 6) Fixed portrait AI Assistant drawer flush beneath top bar with dimmed backdrop & tap-outside dismiss, and added progress bars for export/share & plugin loading; 7) UI & interaction polish: ruler-only Quantize & '文A' Lyric buttons, per-turn token stats in AI replies, aligned Skill modal width, removed AI close X, reorganized Home header & added bottom-right '+' FAB, added .irsp file-tree preview in Home Export, prevented SurfaceView from occluding plugin resize grips, enabled docking plugin tabs into panes, changed vertical DeviceRack manual resize to adjust height, fixed top-edge docking, split-gutter drag stalling, and tab-switch stutter."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.5dev3",
                                                notes = if (isZh) {
                                                    "浏览器式标签拖拽 + 机架竖向模式 + 插件自由窗单行融合：① 设置→外观卡片标题改为「工作区」，去掉「（IDE 式）」字样，新增「机架排列方向」（自动/横向/竖向，自动根据宽高比切换）；② 彻底重做工作区标签拖拽为浏览器模式：拖入任意窗口（含自由窗）标签栏即可归入并支持同窗调整标签顺序，缩小窗口间隙至经典宽度，拖近间隙仅高亮细条间隙并在松手处新开分屏；自由浮窗全面标签化并支持双击标签快速最大化与靠边磁吸；③ 插件自由窗取消第二行工具栏，将预设选择（< / > / 弹窗）、保参重载与外部窗口按钮整合进单行标签栏，点击预设直接弹出与机架内嵌统一的搜索+试听 AAP 预设浏览器。"
                                                } else {
                                                    "Browser-Style Tab Dragging + Vertical Device Rack + Single-Row Plugin Windows: 1) Renamed the Appearance card to Workspace, dropped '(IDE-style)', and added Device Rack Layout (Auto / Horizontal / Vertical switching by panel aspect ratio); 2) Rebuilt workspace tab dragging like a browser: drop into any docked or floating tab strip with live insertion cursor to merge & reorder tabs, narrowed window gutters, and highlight-only gutter/edge slits to open new split panes; added double-click tab maximize and 8dp floating edge snap; 3) Collapsed plugin floating window actions (unified preset bar, keep-params reload, external window) into the single-row tab header and wired the unified searchable + auditioning AAP preset browser."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.5dev2",
                                                notes = if (isZh) {
                                                    "停靠工作区精修：① 设备机架与钢琴卷帘解耦为两个独立停靠面板（默认以标签组并排），可分别拖出/分割/浮动，经典布局保持原有标签切换；② 停靠工作区启用时 AAP 插件原生界面不再以系统级浮窗出现，而是作为工作区窗口参与统一的拖动/缩放/置顶/关闭逻辑，标题栏与标签栏样式完全统一，并内置精简预设切换、重载保参与外部窗口操作条；③ 修复已拉伸的浮动窗口拖动时被重置回原尺寸、浮动窗口停靠回去总是跳到左上角（现还原到被拖出时的原位置）、拖动标签时拖影始终偏右下（现以手指为中心）三个缺陷；④ 标签样式改为与机架/钢琴窗一致的紧凑样式，标签栏与插件浮窗标题栏统一为同一组件，5 区磁吸高亮的上下左右面积缩小为 30%，移除最左栏左侧异常白色细线并取消标签组右上角的独立面板按钮；⑤ 顶栏右上角的 AI 编曲助手与底栏开关在工作区模式下收拢为统一的「工作区面板」菜单按钮。"
                                                } else {
                                                    "Dockable Workspace Polish: 1) Device Rack and Piano Roll are now two independent dock panels (tabbed side by side by default) that can be detached, split or floated separately, while the classic layout keeps its original tab switching; 2) With the docking workspace enabled, AAP plugin GUIs no longer appear as system-level floating windows but participate in the same drag/resize/z-order/close logic as workspace windows, sharing the exact title-bar style plus a compact preset / reload / external action strip; 3) Fixed resized floating windows snapping back to their old size while dragging, floating windows always docking back to the top-left (they now return to their original slot), and the drag ghost always offset to the bottom-right (it now centers on the finger); 4) Tab chips now match the compact Device Rack / Piano Roll tab style, tab strips and plugin window title bars share one header component, the 5-zone magnet highlight for top/bottom/left/right shrank to 30%, the stray white hairline on the left column was removed and the per-group panel menu button was dropped; 5) The top-bar AI Assistant and bottom-dock toggles are consolidated into a single Workspace Panels menu button while docking is active."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.5dev1",
                                                notes = if (isZh) {
                                                    "IDE 式可停靠工作区 + 自由浮动窗口 + 工作区快照持久化：① 编曲工作区升级为 VS Code / Rider 风格可停靠面板系统，资源库、编曲窗、设备机架/钢琴卷帘、Irides 编曲助手四个面板支持任意分割、合并为标签组、拖动调整比例；② 按住面板标签直接拖拽，拖到其他面板上/下/左/右边缘即在该侧分割停靠（实时 5 区磁吸高亮），拖到中心合并为标签组，拖到面板外脱离为独立浮窗；面板使用 movableContentOf 承载，重新停靠/浮动时不丢失滚动位置与编辑状态；③ 新增右上角「工作区面板」菜单，可显隐任意面板（至少保留一个）并一键恢复默认布局；④ 自由浮窗支持拖动、缩放、点击置顶、标题栏一键停靠回主工作区；⑤ 停靠树与浮窗列表以紧凑文本编解码自动保存至设置并完整还原，设置页新增布局预设（保存/载入/删除，最多 8 套）；⑥ 设置→外观新增「自由停靠工作区」总开关，关闭即回到经典固定布局，手机与小屏设备（<640dp）自动回退经典布局；⑦ 两种模式共用同一套面板实现，行为完全一致；⑧ 新增停靠树纯函数模型、编解码与单元测试。"
                                                } else {
                                                    "IDE-Style Dockable Workspace + Free Floating Windows + Layout Snapshot Persistence: 1) The studio workspace is now a VS Code / Rider style docking system: Library, Arrangement, Device Rack/Piano Roll and the Irides Assistant can be split, merged into tab groups and resized freely; 2) Drag a panel tab onto another panel's top/bottom/left/right edge to split-dock there (live 5-zone magnet highlight), drop on the centre to merge into its tab group, or drop outside the dock to detach it into a floating window; panels are carried by movableContentOf so scroll positions and edit state survive re-docking; 3) Added a top-right Workspace Panels menu to show/hide any panel (always keeping at least one) and reset the layout; 4) Floating windows support drag, resize, click-to-front and one-tap re-docking; 5) The dock tree and floating windows are auto-saved as a compact layout snapshot and fully restored on next launch, plus up to 8 named layout presets (save/load/delete) in Settings; 6) New Settings -> Appearance toggle for the docking workspace; turning it off instantly returns to the classic fixed layout, and phones / small screens (<640dp) fall back automatically; 7) Both modes share the exact same panel implementations; 8) Added a pure-function dock tree model, codec and unit tests."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.4",
                                                notes = if (isZh) {
                                                    "【新增特性】① 动态音轨扩容与并行 DSP 引擎：移除 16 轨硬编码上限并按本机 CPU/RAM 自适应推荐（24/32/48/64 轨，音轨设置支持无限制开关），新增 C++17 多轨并行线程池、静音轨零消耗跳过、AAP/Return 空闲休眠与后台关闭 Oboe 音频流；② AAP 多自由浮窗、机架内嵌与双向预设同步：支持同时打开多个无阻挡 AAP 自由浮窗、机架内自动内嵌（支持双指缩放/手动调宽/SurfaceControl 硬件裁切）、原生预设浏览器与保参重载、插件内切预设自动回传宿主（Presets 扩展回调 + UMP Program Change + 状态推断）及基于 PixelCopy 的内容边距与纯色留白双检自适应缩放；③ OpenUtau 增强：新增 .7z 与 Shift-JIS/MS932/GBK 智能解压、多层根目录识别及默认声库配置；④ 交互与调式升级：和声生成器内联按住试听标签与可移动光标、编曲窗/钢琴卷帘 60fps 边缘自动滚屏、钢琴卷帘音符左边缘拉伸与琴键按住刮奏、全部 12 种七声音阶 7 白键严格依次映射完整 7 音级、全局调式窗口纯图标吸附/闭合八度/滑动复位（C5→C4 回绕）与 12 槽位弹性滑移发光；⑤ 新增新建空白工程默认音轨、默认屏幕方向、回到开头平滑滚动、机架/钢琴卷帘独立高度、录音实时回放监听与 Irides 编曲助手插件调参。；【缺陷修复】① 彻底修复打开和声生成器闪退、AAP 原生窗口调参后撤销崩溃与外接鼠标热插拔重建；② 根治插件参数撤回后重做无反应、加载 AAP 效果器丢预设、保参重载未同步宿主预设、浮窗持续变大循环、多窗焦点层序、聚焦边框遮挡、暂挂框体残留及机架内嵌溢出覆盖 AI 助手；③ 补齐 Release R8 压缩库保留规则修复重音 Teto 等日语声库导入，修复日语 CV/VCV 播放静音、CV/VCV/英语音头 D4/G5 杂音及 OpenUtau 相邻音符不渲染；④ 根治外接 MIDI 键盘录出重叠短/长音符与 SoundFont 异常（录制自动暂停循环回绕），修复起点（startBeat=0）Clip 无法拖左边缘、超长 Clip 起拖误滚屏、全局调式下拉菜单漂移至最左、输入框失焦困难、多选音轨缺批量删除与利底亚 #4 吸附偏移。；【体验优化与调整】① 横屏工作区向右侧挖孔区延伸，竖屏 AI 助手改为右侧悬浮抽屉，编曲窗新增音轨视口虚拟化懒渲染，跟随播放头下长按/循环菜单视口固定锚定，归零与循环回绕平滑滚动，导入占位片段即时自适应时长；② 移除 AAP 自由浮窗底部尺寸提示栏（保留缩放手柄），打开触控钢琴不挂起自由浮窗并优化钢琴乐器切换菜单与预设栏统一风格；③ 主题圆角全局生效、内部 UI 图标换为透明底光波 PNG、扩大音轨折叠热区、资源库插件按来源 APP 分组且筛选改为全部/乐器/效果器、删除当前工程自动切换新建空白工程、设置页插件列表超 5 项自动折叠、精简 AI 助手顶栏并新增 UI 设计规范文档。；光波正在微微荡漾"
                                                } else {
                                                    "[New Features] 1) Dynamic track tables (hardware-adaptive 24/32/48/64 + Unlimited toggle), C++17 parallel track DSP pool, zero-cost muted/non-solo skip, smart AAP/Return idle sleep & background Oboe stream close; 2) Multi-window non-blocking AAP floating windows, embedded rack AAP GUI (pinch-zoom, drag width, hardware SurfaceControl crop), searchable preset browser, plugin-to-host preset sync (Presets host callback + UMP Program Change + state inference), and PixelCopy content-inset + flat-color smart auto-fit; 3) OpenUtau .7z / Shift-JIS / MS932 / GBK archive extraction & Default Voicebank setting; 4) Inline press-to-audition chord tags with movable cursor, 60fps edge auto-scroll across Arrangement & Piano Roll, Piano Roll left-edge note resize & hold/glissando keys, monotonic 1-to-1 white-key mapping for all 12 heptatonic scales, and Global Scale sliding piano (C5->C4 wrap) with 12-slot spring-gliding glow; 5) Added Default New Project Track Type, Default Screen Orientation, Smooth Return/Loop Scroll, Independent Rack/Piano Roll heights, Live Audio Record Monitoring, and AI Assistant plugin parameter tuning.; [Bug Fixes] 1) Fixed Chord Generator startup crash, AAP edit + Undo crash, and external mouse hot-plug Activity recreation; 2) Fixed AAP parameter Redo after Undo, FX preset loss on load, keep-params preset sync (e.g. fablesynth), floating window resize growth loop, multi-window focus Z-order, focused border occlusion, suspended frame overlay, and embedded rack AAP overflow over AI Assistant; 3) Added R8 keep rules for commons-compress/xz (fixing Kasane Teto JP import), fixed Japanese CV/VCV silent playback, D4/G5 onset pitch glitches, and adjacent OpenUtau notes failing to render; 4) Fixed external MIDI double short+long note recording & SoundFont playback (pausing loop wrap while recording), startBeat=0 clip left-edge drag, long-clip drag auto-scroll trigger, Global Scale dropdown anchor drift, keyboard blur dismissal, missing batch track delete, and Lydian #4 snap.; [Optimizations & Adjustments] 1) Landscape extends into right display cutout, portrait AI Assistant uses a floating right drawer, Arrangement adds off-screen track virtualization, viewport-anchored Clip/Loop menus during Follow Playhead, smooth return-to-start/loop wrap, and instant placeholder clip duration; 2) Removed AAP free-window bottom size hint bar (keeping resize grip), kept floating AAP windows active when Piano Overlay opens, and unified Piano Overlay instrument/preset UI; 3) Global theme corner radius, transparent-background lightwave PNG UI icons, larger track collapse touch targets, Library plugin grouping by source App/APK with All/Instrument/Effect filter, auto-switch to blank project on active project delete, auto-collapsed Settings plugin lists, streamlined AI header, and UI design guidelines doc.; 光波正在微微荡漾"
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.4dev5",
                                                notes = if (isZh) {
                                                    "AAP 预设回传与智能裁切缩放 + UTAU VCV 音头/邻接音符修复 + 调内修音/全局调式/编曲与横竖屏体验全面打磨：① 接入 AAP Presets 宿主扩展回调、UMP Program Change 解析与插件状态智能识别，在 AAP 插件原生界面内部切换预设后自动同步回宿主 DeviceRack、浮窗与触控钢琴；② 全局调式窗口滑动到 C5 即平滑回绕至 C4，琴键调式发光升级为与钢琴卷帘一致的弹性滑移过渡动画，调式下拉改为按钮正下方内联展开彻底解决弹出偏左问题；③ 编曲窗拖拽超长 Clip 改为严格按手指当前停留位置触发边缘自动滚屏，不再一拖即误滚；④ 修复 UTAU VCV 连续音元音音头约 G5 杂音（稳态元音双向锚定音高标记 + 共振峰倍频防误锁 + 纯元音 100% 移调）与 OpenUtau 相邻音符不渲染问题（单音重叠防吞、空切片回退与平滑 VCV 交叉淡化）；⑤ 升级 AAP 插件自适应缩放为 PixelCopy 内容边距 + 大面积纯色留白双检并自动裁切缩放，同时移除 AAP 自由浮窗底部尺寸栏（保留右下角缩放手柄）；⑥ 升级全部七声音阶调内修音逻辑，7 个白键依次严格映射至当前调式 7 个完整音级；⑦ 修复贴近时间轴起点（startBeat=0）的 Clip 无法向左/内边缘拖拽问题，并为钢琴卷帘音符新增左边缘拖拽拉伸；⑧ 音轨设置新增「新建空白工程默认音轨」，外观设置新增「默认屏幕方向」（自动/横屏/竖屏），横屏向右侧挖孔区延伸、竖屏 AI 助手改为悬浮抽屉；⑨ 音频设置新增「录音实时回放监听」低延迟开关。"
                                                } else {
                                                    "AAP Preset Sync & Smart Auto-Fit + UTAU VCV/Adjacent-Note Fixes + Scale/Timeline/Layout Polish: 1) Added AAP Presets host callbacks, UMP Program Change parsing, and state preset inference so preset changes inside AAP plugin GUIs sync back to DeviceRack, floating windows, and Piano Overlay; 2) Global Scale piano now wraps at C5 -> C4, uses spring-gliding scale glow matching PianoRollEditor, and opens its scale picker directly beneath the button; 3) Clip drag auto-scroll now tracks the actual finger position instead of clip edges; 4) Fixed ~G5 VCV vowel-onset noise (steady-vowel bidirectional pitch-mark anchoring, formant subharmonic guard, full voiced onset shift) and adjacent OpenUtau notes failing to render (monophonic overlap sanitization, audible oto fallback, clean VCV crossfade); 5) Upgraded AAP auto-fit with PixelCopy content-inset + large flat-color padding detection and removed the AAP free-window bottom size hint bar (keeping the resize grip); 6) Upgraded all 7-note scales so the 7 white keys map monotonically 1-to-1 to all 7 scale degrees; 7) Fixed left-edge drag resize on clips at startBeat=0 and added left-edge note resizing in PianoRollEditor; 8) Added Default New Project Track Type (Tracks Settings), Default Screen Orientation (Appearance Settings), landscape right-cutout canvas extension, and portrait floating AI Assistant drawer; 9) Added Live Input Monitoring toggle for audio recording in Audio Settings."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.4dev4",
                                                notes = if (isZh) {
                                                    "AAP 撤回重做/预设同步/自由窗与机架硬件裁切修复 + OpenUtau 音头音准与重音 Teto 导入修复 + 交互全面升级：① 修复插件参数撤回后「重做」无反应（根治 AAP 轮询反馈误提交清空重做栈、打通原生缓存同步并补齐机架旋钮撤回检查点），以及 fablesynth 等插件保参重载后预设名称未同步的问题；② 修复多 AAP 自由浮窗切换焦点时图层堆叠未置顶、聚焦边框左右边缘被 SurfaceView 遮挡、浮层自动暂挂时自由窗框体仍盖在浮层上方的问题；③ 使用 SurfaceControl.Transaction 硬件裁切与可视控制彻底根治机架内嵌 AAP 画面溢出；④ 修复 UTAU 日语连续音/单独音/英语合成音头残留 D4 杂音（全片段 TD-PSOLA + 清浊音掩码），并为 Release 构建补齐 commons-compress/xz 的 R8 保留规则与多路径容错解压，彻底修复重音 Teto 官网 OpenUTAU 日语声库导入；⑤ 全面升级和声/律动输入框（显式编辑态+焦点吸收宿彻底解决失焦困难，移除标签内 × 防误触，支持在标签间自由落点光标，统一 √/退格/清空按钮样式）；⑥ 浮层钢琴乐器菜单改为插件名采用内置乐器样式点击直达预设弹窗，右侧放置纯图标打开插件界面按钮；⑦ 编曲窗（播放头/循环区/片段）与钢琴卷帘（播放头/音符拖动缩放）全面支持边缘自动滚动；⑧ 全局调式窗口新增纯图标调内吸附开关、补齐闭合八度（+1 半音）并升级为左滑复位动态钢琴键盘（支持持续右移升八度及高音域经 C 回绕原八度）。"
                                                } else {
                                                    "AAP Redo/Preset/Floating Window & Hardware Crop Fixes + UTAU Onset Pitch & Kasane Teto Import + Major UX Upgrades: 1) Fixed plugin parameter Redo failing after Undo (prevented post-restore AAP poll feedback from clearing redo history, wired native param cache sync, added rack knob checkpoints) and synced host-saved preset before state restore on keep-params reload (e.g. fablesynth); 2) Fixed multi-window AAP focus Z-order promotion, horizontal border inset so focused edges stay unoccluded, and hiding the entire floating frame/Popup while suspended; 3) Applied hardware SurfaceControl.Transaction crop & visibility to embedded rack AAP surfaces; 4) Fixed ~D4 pitch glitch on UTAU note onsets via full-clip TD-PSOLA with autocorrelation voicing mask, and added R8 keep rules for commons-compress/xz plus hardened archive extraction so official Kasane Teto OpenUTAU JP voicebank imports cleanly; 5) Rebuilt Chord/Groove input with explicit edit mode + focus sink for effortless blur, removed in-chip X buttons, added movable cursor between tags, and unified Check/Backspace/Clear buttons; 6) Redesigned Piano Overlay instrument menu with built-in style plugin row opening the preset dialog and an icon-only Open GUI button on the right; 7) Added 60fps edge auto-scroll for playhead/loop/clip drags & trims in ArrangementView and playhead/note drags & resizes in PianoRollEditor; 8) Added icon-only in-key snap toggle to Global Scale popover, closed-octave +1 semitone key, and sliding-animation piano with octave progression and high-range C wrap-around."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.4dev3",
                                                notes = if (isZh) {
                                                    "崩溃根治、OpenUtau 日语声库修复、多 AAP 自由浮窗与交互全面精修：① 移除冲突依赖彻底修复打开「和声与律动生成器」闪退；C++17 引擎静默安全卸载 + 原地 Undo/Redo 状态同步彻底修复 AAP 原生窗口调参后撤销崩溃；② 新增 .7z 与 Shift-JIS/MS932 压缩包智能编码解压及多层根目录识别（修复重音 Teto 等日语声库无法导入），并重构 UTAU 路径/编码匹配与 WAV 解析修复日语 CV/VCV 声库回放静音；③ 新增支持同时打开多个独立 AAP 自由浮窗（设置页可开关以提升多插件稳定性），打开触控钢琴浮层不再挂起 AAP 自由浮窗，放宽机架内嵌 AAP 宽度上限并新增右侧手动拖拽调宽，新增机架视口硬件裁切彻底防止多 AAP 内嵌界面向右溢出遮挡右侧 AI 助手，统一浮窗标题栏「自适应」与「外部」为纯图标按钮；④ 新增音轨视口虚拟化懒渲染、音轨栏折叠动画遵循动画速度、主题圆角全局生效、修复多选音轨缺失批量删除、支持机架与钢琴卷帘独立记忆高度（外观设置可开关）；⑤ 播放中回到开头与循环回绕共享平滑滚动动画（外观设置可开关），钢琴卷帘左侧琴键支持按住持续发声与上下滑动刮奏，跟随播放头模式下片段/循环菜单固定不随画面漂移；⑥ 资源库插件页顶部筛选改为乐器/效果器并保留格式文件夹、AAP 按来源 APP/APK 自动分组，删除当前工程自动切换至新建工程，隐藏 AI 助手实时上下文栏与 Token/余额显示。"
                                                } else {
                                                    "Crash Fixes, Japanese OpenUtau Fix, Multi-Window AAP & Interaction Polish: 1) Fixed immediate crash when opening Chord/Groove Generator (removed conflicting compose transitive dep) and fixed AAP native param edit + Undo crash via C++ quiesced detach and in-place Undo/Redo sync; 2) Added .7z & Shift-JIS/MS932 archive import + nested root detection (fixes Kasane Teto JP voicebank import) and fixed Japanese CV/VCV UTAU silent playback via resilient oto/WAV encoding resolution and extended WAV format support; 3) Added Multi-Window free-floating AAP plugin support (with stability toggle in Plugin Settings), kept floating AAP windows active when Piano Overlay opens, relaxed embedded AAP width with a right-edge drag handle, clipped embedded AAP surfaces against the rack viewport so they never cover the AI Assistant, and unified Auto-Fit & External titlebar buttons to icon-only style; 4) Added off-screen track lazy virtualization, Animation Speed obedience for track-header collapse, global Theme corner-radius propagation, fixed missing batch Delete in track multi-select, and added independent remembered heights for Device Rack vs Piano Roll (toggleable in Theme Settings); 5) Added smooth return-to-start (even while playing) and loop-wrap scroll animation (toggleable in Theme Settings), Piano Roll hold-sustain & glissando keys, and viewport-anchored Clip/Loop menus that never drift during Follow Playhead; 6) Switched Library Plugins filter to All/Instrument/Effect while keeping format folders and grouping AAP plugins by source App/APK, auto-switched to a new blank project when deleting the active project, and hid AI live context bar & token/balance telemetry."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.4dev2",
                                                notes = if (isZh) {
                                                    "AAP 多轨性能重构、无限动态音轨架构、MIDI 录制根治与全链路交互升级：① 多轨并发 DSP 池 + AAP 智能静音休眠 + 静音轨零消耗跳过 + 后台自动关闭 Oboe 音频流，彻底消除同时运行 3 个 AAP 合成器时的爆音与高负载，停止播放/静音轨道后 CPU 负载立即骤降；② 彻底移除原生引擎 16 轨硬编码上限并重构为动态扩容架构，默认按本机 CPU 核心与内存自适应推荐上限（24/32/48/64 轨），并在「设置 → 音轨」新增带风险警示的「关闭音轨数量限制（无限制）」开关；③ 双层去重根治外接 MIDI 键盘多端口/触点抖动导致录制出重叠短音符与长音符的问题；④ 和声与律动生成器输入框重构为内联和弦标签按钮（支持按住持续发声试听），并根治点击外部及按键无法失焦收起键盘的问题；⑤ 放大音轨标题栏与轨道组折叠/展开按钮触控热区，点击归零自动滚动时间轴至起点；⑥ 修复 AAP 自由浮窗自适应计算引发窗口不断变大的循环缺陷，新增可开关的「AAP 自由窗口不阻止外部交互」模式；⑦ 加宽机架内嵌 AAP 视图并适配插件宽高比、支持双指缩放与平移，统一 AAP 预设栏为内置乐器同款样式并新增预设试听弹窗，优化机架垂直居中与保参重载布局；⑧ 设置页插件列表超过 5 项自动折叠并支持一键展开/收起，应用内部 UI 图标全面替换为透明底光波 PNG 图标。"
                                                } else {
                                                    "AAP Multi-Track Performance Overhaul, Dynamic Track Limit, MIDI Fix & UI Polish: 1) Added parallel track DSP worker pool, smart AAP idle auto-sleep, zero-cost muted/non-solo track skip, and automatic Oboe stream close in background — eliminating crackle with 3 concurrent AAP synths and dropping CPU immediately on stop/mute; 2) Removed the hardcoded 16-track native engine cap in favor of dynamic track tables with hardware-adaptive recommended limits (24/32/48/64 tracks) plus a warning-gated Unlimited Track toggle in Settings → Tracks; 3) Two-layer MIDI deduplication & bounce filtering eliminates overlapping short+long ghost notes when recording from external MIDI keyboards; 4) Rebuilt Chord Generator input into inline playable chord tag buttons with press-and-hold sustain audition and reliable click-outside/key focus dismissal; 5) Enlarged Track Header & Group collapse/expand touch targets and added automatic timeline scroll-to-start on Return-to-Zero; 6) Fixed AAP auto-fit continuous window growth loop and added toggleable non-blocking AAP free window mode; 7) Widened embedded AAP rack views with aspect-ratio adaptation and two-finger pinch-zoom/pan, unified AAP preset bar with built-in instruments plus a searchable preset browser with auditioning, and vertically centered AAP rack cards; 8) Auto-collapsed Settings plugin lists beyond 5 items with expand/collapse toggle and switched internal UI icons to transparent-background PNG."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.4dev1",
                                                notes = if (isZh) {
                                                    "AAP 宿主稳定化与编曲体验精修版：① AAP 插件宿主全面加固——加载 AAP 效果器不再覆盖既有预设状态，新增自由浮窗自适应缩放与设置页「机架内自动内嵌 AAP 原生界面」开关（弹窗/钢琴键盘覆盖时自动暂停渲染），修复原生界面与 DeviceRack 参数实时双向同步及调节未即时下发问题，接入 AAP 原生预设切换与重新加载保留参数，并加固宿主并发与生命周期稳定性；② 88 键触控钢琴新增 AAP 插件音色信息展示；③ 音频导入与处理占位片段支持快速读取时长并即时自适应片段宽度；④ 设置页歌声引擎新增「默认声库」配置（同步作用于新建歌声轨与 AI 编曲助手，列表支持点按/星标一键设为默认），AI 编曲助手新增插件参数直接调节能力；⑤ 和声与律动生成器扩展弹窗宽度、新增进行试听播放与可点击和弦胶囊，并修复资源库与和弦输入框点击外部无法失焦收起键盘的问题；⑥ 修复利底亚调式（Lydian）升四度（#4）音阶吸附偏移缺陷；⑦ 修复外接 MIDI 键盘触发 SoundFont 音色与 MIDI 录制异常，录制期间自动暂停循环回绕防止覆盖，并修复外接鼠标热插拔触发界面重建问题。"
                                                } else {
                                                    "AAP Host Hardening & Workflow Polish: 1) Comprehensive AAP host upgrades — loading AAP FX preserves existing presets, added auto-fit floating window & Settings toggle to auto-embed AAP native GUI in Device Rack (auto-pausing under modals/piano sheet), fixed real-time parameter sync & DeviceRack parameter apply, added native AAP preset switching with parameter preservation across reloads, and hardened host stability; 2) Added active AAP plugin display on the touch piano keyboard; 3) Fast audio placeholder duration probing so newly imported/processed clips adapt length immediately; 4) Added Default Voicebank setting (used by new vocal tracks & Irides AI Assistant, with one-tap default badge/star in the bank list) and AI plugin parameter adjustment; 5) Widened the Chord & Groove Generator dialog with progression preview playback and clickable chord chips, plus fixed click-outside focus dismissal for Library & Chord inputs; 6) Fixed Lydian #4 scale snapping; 7) Fixed external MIDI SoundFont playback & MIDI recording issues, automatically disabled loop wrap while recording, and fixed mouse hot-plug configChanges recreation."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.3",
                                                notes = if (isZh) {
                                                    "正式预览版（汇集 0.4.3dev1–dev4 全部升级）：① 完成 0.4 稳定化核心里程碑（T1–T17）——修复循环回绕无声、上线崩溃自动恢复与必达日志、Schema v5 工程兼容、单文件夹工程与 .irsp 自包含归档、SAF 自定义存储目录、专业多格式音频导出（WAV 16/24/32f、MP3、M4A AAC-LC/HE-AAC/ALAC、FLAC、MIDI + UTF-8 元数据）与 5 标签层级资源库（支持拖拽归类与预览进度条）；② 钢琴窗扩容至完整 MIDI 0–127、新增单指抓手模式与音符量化、平板键盘升级为 88 键、打通全部 7 项普通参数包络实时 DSP 生效且严格前向控制点语义、收严双指/三指防误触；③ 新增公共/私有音频引用审计与异步非阻塞加载，修复 SwiftF0 Float64 输出根因，扩展分类本地 ONNX 模型中心（转 MIDI / 歌声基频 / 离线歌词 / 降噪去混响人声提取）与「音频处理」工作流，升级自适应图标与浮层弹窗视觉；④ 【重要警示】本版本中 AAP（Android Audio Plugin）等第三方插件宿主功能仍处于极不稳定状态，使用过程中可能发生爆音、参数无响应、参数丢失/重置或闪退，请勿用于重要工程并务必提前导出 .irsp 备份。"
                                                } else {
                                                    "Milestone Release (consolidates 0.4.3dev1–dev4): 1) Completed 0.4 stabilization milestones (T1–T17): fixed loop-wrap silence, crash auto-recovery & persistent logs, Schema v5 compatibility, single-folder projects & .irsp archives, SAF custom storage, multi-format export (WAV 16/24/32f, MP3, M4A AAC-LC/HE-AAC/ALAC, FLAC, MIDI + UTF-8 metadata), and 5-tab hierarchical Library with drag-to-folder & seekable previews; 2) Full MIDI 0–127 Piano Roll with Hand/Pan mode & Quantize, 88-key touch piano, all 7 ordinary parameter automation envelopes live in C++17 DSP with forward-only breakpoints & strict multi-touch rejection; 3) Media usage audits, async non-blocking audio loading, SwiftF0 Float64 root-cause fix, categorized local ONNX model hub (MIDI / Vocal Pitch / Lyrics ASR / Audio Process denoise, de-reverb & vocal extraction), unzoomed adaptive launcher icon, and unified popovers; 4) [IMPORTANT WARNING] AAP and external plugin hosting remain EXTREMELY UNSTABLE in v0.4.3 — expect potential audio popping/crackling, unresponsive controls, parameter loss/reset, or crashes. Always back up via .irsp."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.3dev4",
                                                notes = if (isZh) {
                                                    "问题修复与神经音频扩展版：① 修复 SwiftF0 输出张量为 Float64 导致音频转 MIDI / 转歌声结果为空的严重缺陷，并补齐空结果诊断日志与异常回退；② 修复音轨界面水平缩放滑条左右图标点按无步进，统一音轨与钢琴窗水平/竖直缩放滑条长度及图标样式，并在钢琴窗选择模式前新增单指平移「抓手模式」；③ 收窄公共/私有音频删除警告弹窗、音频转换算法弹窗与模型下载中心宽度，优化更新日志按条换行排版，为主页和资源库工程删除增加确认弹窗，支持主页工程卡片长按唤起菜单，资源库工程与音频支持拖拽进入/移出文件夹及预览进度条调节；④ 修复 Clip 标题文字偏底改为垂直居中，失效音频改用深猩红警示色并移除标题栏警告徽标仅正文居中展示，正常静音操作改名为「禁用片段」避免混淆，补全 MIDI Clip 类型图标，并为 PC 伴侣桥接与远端歌声合成补齐 BETA 徽标；⑤ 扩充分类可下载 ONNX 模型库（MIDI：Basic Pitch / SwiftF0 / CREPE-Tiny / PESTO / FCPE；歌词：SenseVoice / Paraformer-ZH；音频处理：GTCRN 与 DPDFNet 48k 去噪、UVR MDX-Net 去混响与人声提取），音频片段右键新增「音频处理」入口；⑥ 修复桌面自适应图标被异常裁切放大的问题；重构 AAP v0.12.2 插件原生界面承载（基于 SurfaceControlViewHost 内嵌渲染并支持外部 Activity 回退与参数回写）；⑦ 打通除音高外的全部 7 项普通参数包络曲线实时生效（增益、声像、滤波截止/共振、波表形态、延迟/混响发送），修正控制点与手绘曲线仅影响控制点之后区段，并大幅收严双指/三指点击防误触；AI 助手模型选择改为按钮下方悬浮弹窗，节拍器长按设置统一为顶部锚定玻璃浮层。"
                                                } else {
                                                    "Bugfix & Neural Audio Expansion: 1) Fixed SwiftF0 empty MIDI/Vocal output caused by Float64 pitch tensor reading and added diagnostic logs; 2) Fixed Arrangement horizontal zoom +/- icon stepping, unified H/V zoom slider lengths & icons across Arrangement and Piano Roll, and added single-finger Hand/Pan mode before Select in Piano Roll; 3) Tightened dialog widths, added per-item changelog line breaks, added delete confirmation dialogs for Home & Library projects, added long-press context menu on Home project cards, and added Library drag-to-folder + seekable preview progress bars for projects & audio; 4) Vertically centered clip titles, switched missing-media warning to deep crimson (body-only centered), renamed mute clip action to Disable, added MIDI clip icon, and added BETA badges to PC Companion Bridge & Remote Vocal Synthesis; 5) Expanded categorized downloadable ONNX models (CREPE-Tiny, PESTO, FCPE, Paraformer-ZH, GTCRN/DPDFNet48 Denoise, UVR MDX-Net De-reverb & Vocal Extraction) with new 'Audio Process' clip menu action; 6) Fixed zoomed/cropped adaptive launcher icon and implemented embedded AAP v0.12.2 native GUI hosting via SurfaceControlViewHost with external Activity fallback; 7) Wired all 7 ordinary parameter automation envelopes (Gain, Pan, Cutoff, Resonance, Morph, Delay/Reverb Sends) into C++17 real-time DSP, ensured breakpoints/freehand strokes never alter preceding curve segments, tightened 2/3-finger tap rejection, converted AI model picker to a floating popup below the button, and unified the Metronome popover style."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.3dev3",
                                                notes = if (isZh) {
                                                    "媒体安全、钢琴窗重构与本地神经识别版：① 音频导入与转 MIDI/转歌声全部异步非阻塞化，立即呈现轨道与片段框并以底部向上填充动画展示进度，崩溃自动恢复大工程改为后台异步加载带进度条；② 公共音频删除前自动扫描全部工程占用（支持打包进工程再删除/强制删除），工程私有素材删除支持自动按哈希匹配公共库重链或联动清除引用片段，失效片段显示红框警示并提供右键「清除所有失效的 clip」；资源库切换未保存工程复用「保存并切换」确认弹窗；③ 钢琴窗扩容至完整 MIDI 0–127（C-1–G9）、修复缩放后黑键与 C 标签漂移并移除多余小黑块、彻底消除轨道与面板宽度拖拽延迟；平板钢琴扩展为 88 键（A0–C8）并支持范围条平滑连续滑动；④ 音频转歌声修复乐句连贯性与音色跳变八度误判，新增 SwiftF0 / Spotify Basic Pitch / SenseVoice-Small 本地 ONNX 识别模型管理中心与转换算法选择弹窗，FlexSync 歌声模式精简为纯文字「歌声」，设置页动画速度移入主题页并为插件/歌声/识别功能加上 BETA 徽标；⑤ 无裁切替换全套应用图标并将 GitHub 默认 README 设为简体中文且置顶 Beta 风险提示。"
                                                } else {
                                                    "Media Safety, Piano Roll Overhaul & Local Neural Recognition: 1) Made audio import & Audio-to-MIDI/Vocal non-blocking with immediate clip placeholders and bottom-to-top fill animation, plus async crash-recovery loading with progress bar; 2) Added cross-project usage audit before deleting public audio (Pack into projects & delete / Force delete), private sample hash-matching relink & optional clip cleanup, missing-media clip badges + 'Clear All Broken Clips' menu action, and 'Save & Switch' confirmation when switching unsaved projects; 3) Expanded Piano Roll to full MIDI 0–127 (C-1..G9), fixed zoomed vertical drift and removed redundant mini black-key overlays, eliminated track/splitter drag lag, and expanded TabletKeyboard to 88 keys (A0–C8) with smooth animated range slider; 4) Fixed Audio-to-Vocal legato continuity & octave flips, added local ONNX Recognition Model Hub (SwiftF0, Basic Pitch, SenseVoice-Small) & conversion algorithm picker, simplified FlexSync Vocal label, moved Animation Speed into Theme settings, and added BETA badges; 5) Replaced uncropped app icons and updated bilingual READMEs with prominent Beta warning."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.3dev2",
                                                notes = if (isZh) {
                                                    "架构升级与问题修复版：① 工程全面升级为单文件夹架构（projects/<工程名>/ 含 project.irides、samples/、snapshots/、preview.wav），以自包含 .irsp 压缩包替代 .iridespkg（设置页可开关是否打包历史快照）；② 重构「文件与导出」浮层，新增格式说明框、明确区分导出文件与分享、新增采样率/位深(16/24/32f)/码率/M4A 编码器(AAC-LC/HE-AAC/ALAC)与 UTF-8 元数据写入，并内置当前工程文件结构管理器与 Collect All；③ 资源库升级为「工程/乐器/效果/插件/音频」横向 5 标签页，支持层级文件夹（与主页双向同步）、收藏星标与右侧收藏筛选、自定义颜色与多选操作，默认启动直入创作室；④ 完整接入 AAP v0.12.2 实时参数控制与原生界面；⑤ 替换全新应用图标，修复歌声渲染后卡顿与高内存占用、底栏 RAM 不刷新与文字不居中、平板钢琴控制栏与关闭键失灵、全屏底栏回弹、片段左裁音符位移、淡入淡出角标难拖拽、关于页裁切，并优化归零优先循环起点与轨道直出 MIDI。"
                                                } else {
                                                    "Architecture Upgrade & Polish: 1) Single-folder project layout (projects/<Name>/ with project.irides, samples/, snapshots/, preview.wav) and self-contained .irsp ZIP archives (configurable snapshot bundling in Settings); 2) Redesigned File & Export popover with format explanations, Export to File vs Share, configurable Sample Rate, Bit Depth (16/24/32-bit float), Bitrate, M4A codecs (AAC-LC / HE-AAC / ALAC), UTF-8 metadata, and live Project File Structure manager with Collect All; 3) Upgraded Library to 5 horizontal tabs (Projects / Synths / FX / Plugins / Audio) with synced hierarchical folders, Favorites + filter, per-item custom colors, multi-select, and default direct-to-Studio startup; 4) Wired AAP v0.12.2 parameters and native GUI; 5) Updated app icon, fixed vocal stutter/RAM spike, StudioInfoBar RAM refresh & centering, TabletKeyboard controls/close, fullscreen dock overshoot, left-edge clip trim note shift, fade handle visibility, About text clipping, loop-first Return-to-Start, and direct track MIDI export."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.3dev1",
                                                notes = if (isZh) {
                                                    "0.4 稳定化全量预览版（T1–T17）：① 修复循环回绕后播放头移动但无声的浮点边界缺陷，并新增多 BPM/块长循环压力测试；② 新增崩溃自动恢复、POSIX Native 信号崩溃日志、JVM 强刷盘日志与 API 30+ 退出原因采集；③ 工程格式升级 Schema v5（前后向兼容、未知字段透传、.bak 自动回退），新增 Collect All 资源收集、.iridespkg 工程包导出/导入与 SAF 自定义存储目录；④ 修复 AI 与 DiffSinger 歌声弯音骤降跑调；⑤ 新增音频/歌声片段淡入淡出与重叠自动等功率交叉淡化、钢琴窗音符量化（含强度/摇摆/三连音）；⑥ 保存与退出全面异步化并新增工程元数据索引缓存，彻底隔离播放期 60Hz 重组掉帧；⑦ 优化主页搜索失焦、资源浏览器插件统一归类、设置页插件/联机分组重排、导入与歌声进度迁入底栏、菜单区分「复制」与「向后复写」；⑧ 全面升级传统 UTAU 声库引擎（Shift-JIS/GBK 自动解码、prefix.map/character.yaml、.frq/YIN 基频估计与保共振峰 TD-PSOLA 合成）并配置 R8/ABI 分包 Release 构建。"
                                                } else {
                                                    "0.4 Stabilization Full Preview (T1–T17): 1) Fixed loop-wrap silence edge bug in C++17 engine with multi-BPM/block-size stress tests; 2) Added crash auto-recovery, POSIX native signal crash logger, fsync JVM crash logs, and API 30+ exit-reason capture; 3) Upgraded project format to Schema v5 (forward/backward compatibility, unknown extension passthrough, rotating .bak fallback), Collect All media bundling, .iridespkg ZIP export/import, and SAF custom storage directory; 4) Fixed AI & DiffSinger vocal pitch-bend dips; 5) Added audio/vocal clip Fade In/Out + equal-power overlap Crossfade and Piano Roll Quantize (strength/swing/triplets); 6) Made save/exit fully async with projects_index.json caching and isolated 60Hz telemetry from root Compose recomposition; 7) Fixed Home search focus dismissal, unified Resource Browser plugins tab, reorganized Settings plugins/companion groups, moved busy progress to bottom StudioInfoBar, and differentiated Copy vs Duplicate; 8) Upgraded classic UTAU backend (Shift-JIS/GBK, prefix.map/character.yaml, .frq/YIN F0, formant-preserving TD-PSOLA) and configured R8/ABI-split Release builds."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.2",
                                                notes = if (isZh) {
                                                    "正式开源版（GNU GPL v3.0）：① 新增 C++17 音频内核三道内存安全护栏——控制线程延迟回收队列（DeferredReclaimer）杜绝音频线程析构 shared_ptr、线程安全 JNI 引擎句柄注册表杜绝并发销毁 UAF、以及原生 CMake ASan/UBSan 并发压测与 GitHub Actions CI；② 补全 GPL-3.0 LICENSE、TRUST.md、SECURITY.md、THIRD_PARTY_LICENSES.md 与中英文文档；③ 汇集 0.4.2 全系列升级（DSH 风格 AI 助手与创作主权提示、23 调式可弹奏渐变光效钢琴、MIDI 增益扩容与色彩联动、横滑 BPM、无循环播完暂停与全新光波图标）。"
                                                } else {
                                                    "Official Open-Source Release (GNU GPL v3.0): 1) Added 3 C++17 audio-kernel memory safety guardrails — control-thread DeferredReclaimer (zero RT-thread shared_ptr teardown), thread-safe JNI Engine Handle Registry (eliminates concurrent close UAF), and native ASan/UBSan concurrency tests + GitHub Actions CI; 2) Published GPL-3.0 LICENSE, TRUST.md, SECURITY.md, THIRD_PARTY_LICENSES.md, and bilingual READMEs; 3) Consolidates all 0.4.2 milestones (DSH-inspired human-first Irides Assistant, playable 23-scale gradient-glow piano, -24..+12 dB gain with visual color linkage, horizontal BPM drag, auto-pause after last clip, and refreshed icon)."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.2dev7",
                                                notes = if (isZh) {
                                                    "开发预览版：① AI 编曲助手参考 DSH 全面优化：新增可展开的实时工作区上下文条与结构化工具步骤卡片，扩展 AI 可读取的播放头/选中/复选/设置/自动工程诊断信息，并新增人性化力度/微时值、连奏、仅改歌词、增益/静音、克隆/分割片段等低 Token 精细工具；② 确立「人为主导、AI 为技术助教与编曲参谋」的创作理念，快捷入口优先聚焦工程诊断、混音建议、和声参谋与技术润色，并加入创作主权与艺术操守提示；③ 全局调式钢琴改为可弹奏琴键并统一为与钢琴窗一致的琴键根部渐变光效，且两处光效均支持主音/调式切换丝滑平移；④ 片段选项区调式改为主音字母+滑条，MIDI 片段增益移至首位并扩容至 -24~+12 dB，片段色彩明度与不透明度随增益联动；⑤ 顶栏 BPM 改为左右滑动调速，点击屏幕外部自动关闭原地输入。"
                                                } else {
                                                    "Dev Preview: 1) DSH-inspired Irides Assistant overhaul with expandable live workspace context bar, structured tool cards, rich live playhead/selection/settings/auto-diagnostics context, and low-token surgical edit tools (humanize, legato, lyrics-only update, clip gain/mute, duplicate/split clip); 2) Shifted AI philosophy to human-first technical co-pilot & creative sounding board with prioritized audit/mix/harmony advice actions and subtle artistic-integrity reminders; 3) Made the global scale 1-octave piano playable with Piano-Roll-matched root-edge gradient glow and silky degree-gliding animations on both pianos; 4) Replaced Clip Inspector's redundant scale piano with a crisp root letter stepper, moved MIDI Clip Gain to #1 (-24..+12 dB), and linked clip color brightness & opacity to clip gain; 5) Switched BPM drag to horizontal slide and enabled click-outside dismissal for inline BPM input."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.2dev6",
                                                notes = if (isZh) {
                                                    "开发预览版：① 焕新应用图标设计，视觉辨识度全面升级；② 稳定顶栏 DSP CPU 负载指示器采样平滑度，减少瞬时跳变；③ 顶栏全局调式与拍号升级为按钮锚定悬浮卡片，内置动态一八度钢琴键盘预览并扩展至 23 种音阶调式（含教堂调式、中国五声、日本调式等）；④ BPM 支持顶栏直接内联编辑输入，调速更流畅；⑤ 文件与导出弹出菜单升级为零延迟即时响应；⑥ 设置新增「无循环播完末尾片段自动暂停」开关，并精简主界面工程卡片「…」二级菜单布局。"
                                                } else {
                                                    "Dev Preview: 1) Refreshed the app icon for a sharper visual identity; 2) Stabilized the Transport Bar DSP CPU load indicator with smoother readings; 3) Upgraded global Scale & Time Signature pickers to button-anchored popovers featuring an animated 1-octave piano preview and 23 scales (Church modes, Chinese pentatonic, Japanese modes, etc.); 4) Added inline BPM text input directly in the Transport Bar; 5) Upgraded the File & Export popover for zero-lag responsiveness; 6) Added an \"Auto-Pause After Last Clip (Loop Off)\" setting and streamlined the HomeScreen project \"…\" menu."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.2dev5",
                                                notes = if (isZh) {
                                                    "开发预览版：① 资源浏览器双击任意乐器/效果器/插件/声库/采样即可直接应用到当前选中音轨；② 钢琴窗选择模式下支持双击并拖动绘制音符与边缘自动扩展，并修复音符二级菜单弹出定位；③ 顶栏新增实时音频 DSP CPU 负载胶囊指示器；④ 修复 MIDI 片段循环播放逻辑，并在设置中新增「新建片段默认开启循环」与「在 MIDI 片段上显示歌词」开关；⑤ 为 MIDI 音轨标签补齐钢琴图标，统一编曲窗片段与钢琴窗音符的剪切/复制/粘贴交互；⑥ 音频片段新增增益/移调/原速微调步进器与实时弹性 FlexSync 波形渲染，和弦建议支持按下即发声。"
                                                } else {
                                                    "Dev Preview: 1) Double-tapping any instrument, FX, plugin, voicebank, or audio sample in the Resource Browser now directly applies it to the selected track; 2) Piano Roll select mode now supports double-tap & drag note drawing with auto-expansion, plus fixed note context menu positioning; 3) Added a live Audio DSP CPU load pill to the Transport Bar; 4) Fixed MIDI clip loop playback and added \"Loop New Clips by Default\" & \"Show Lyrics on MIDI Clips\" settings; 5) Added the Piano icon to MIDI track headers and unified Cut/Copy/Paste across arrangement clips and piano roll notes; 6) Added Gain/Pitch/Original BPM steppers with real-time elastic FlexSync waveform rendering on audio clips, plus instant press-to-sound chord suggestions."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.2dev4",
                                                notes = if (isZh) {
                                                    "开发预览版：① 修复电脑云端歌声渲染端口偏移导致连接失败的问题，并自动同步电脑端已下载 DiffSinger 声库（如 Chiaki）；② AI 编曲助手新增声库选择器并暴露外部插件与自定义备注，支持直接选用已下载/云端声库与电脑端 VST3/CLAP 插件；③ 全部内置与外来乐器/效果器/插件/声库支持自定义听感备注（资源浏览器与底部机架随时编辑）；④ 新增音轨标签与插件/音色独立双击设置（复选与二级菜单自由切换）；⑤ 深度优化音频转歌声管线（多特征音节切分 + 防伴奏/混响误触发 + 分乐句精确时间戳 AI 歌词识别）。"
                                                } else {
                                                    "Dev Preview: 1) Fixed PC remote cloud vocal server port offset connection failures and auto-synced PC-downloaded DiffSinger voicebanks (e.g. Chiaki); 2) Added a Voicebank picker to Irides AI Assistant and exposed external plugins & user remarks so AI can directly use downloaded/cloud voicebanks and PC VST3/CLAP plugins; 3) Added custom tone/usage remarks for all built-in & external instruments, FX, plugins, and voicebanks (editable in Resource Browser & bottom Device Rack); 4) Added independent double-tap settings for Track Headers and Plugins/Sounds (toggle Multi-Select or Secondary Menu); 5) Deeply upgraded Audio-to-Vocal conversion (multi-feature syllable segmentation, accompaniment/reverb false-trigger suppression, and phrase-timestamped AI lyric transcription)."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.2dev3",
                                                notes = if (isZh) {
                                                    "开发预览版：① 全部滑块回归极简清爽水平滑条（标签与数值位于上方、无遮挡纯滑轨，支持点按定位、平滑拖拽与双击复位）；② 优化设置页分组导航与紧凑布局，精简冗余二级文字说明，新增「音频转歌声自动按停顿拆分为多片段」开关以降低长句渲染压力；③ 电脑桥接新增「USB-C 有线直连」一键低延迟通道（自动联动插件桥接与远程歌声渲染）；④ 关于页换装正式应用图标，并将「开源致谢」与「更新日志」升级为独立悬浮弹窗。"
                                                } else {
                                                    "Dev Preview: 1) Restored clean, slim horizontal sliders with label & value cleanly above the track (tap-to-seek, smooth drag, double-tap reset, zero overlap); 2) Reorganized Settings into logical sidebar groups, stripped redundant secondary descriptions, and added an Auto-split Audio-to-Vocal phrase clips toggle to reduce render load; 3) Added one-tap USB-C Direct Connect for low-latency PC Plugin Bridge & remote vocal rendering; 4) Replaced the About logo with the real app icon and moved Open-Source Credits & Changelog into floating modals."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.2dev2",
                                                notes = if (isZh) {
                                                    "开发预览版：① 轨道标签栏支持向内折叠为 40dp 极简色条栏（与新增音轨按钮对立摆放），更适配手机等竖屏设备；② 音轨高度支持 24–150dp 连续自由调节与 MICRO 单条总览模式；③ 新增 Git 风格持久化历史快照（可配置 5–100 个上限，支持提交备注、差异对比、恢复前自动备份与一键检出）；④ 外观升级为主题引擎，支持 7 套皮肤、Android 12+ 莫奈壁纸动态取色、自定义强调色与毛玻璃/圆角/对比度微调；⑤ 钢琴窗时间轴播放头支持点按与拖动跳转；⑥ 重写虚拟钢琴 10 指独立触控修复多指干扰，并修复歌声 99% 进度条卡住及主界面预览加载完在工作室误播的问题。"
                                                } else {
                                                    "Dev Preview: 1) Inward-collapsible 40dp track header rail opposite the Add Track button for portrait/phone ergonomics; 2) Free 24–150dp continuous track height slider & MICRO single-strip overview mode; 3) Git-style persistent project snapshots (configurable 5–100 cap, commit notes, live diff badges, auto-backup before checkout); 4) Upgraded Appearance to a full Theme engine with 7 skins, Android 12+ Monet dynamic wallpaper color, custom accent swatches, and glass/radius/contrast controls; 5) Draggable & tappable Piano Roll timeline playhead; 6) Rewrote 10-finger independent virtual piano multi-touch, fixed 99% vocal progress pill stall, and prevented home preview audio leaking into Studio."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.2dev1",
                                                notes = if (isZh) {
                                                    "开发预览版：① 接入 Android ICU4J 全量 20,992+ 汉字拼音引擎彻底解决「苟/且/铁/撕/霓」等生僻/歌词汉字读错或丢辅音的问题；② 新增 200MB 歌声磁盘 LRU 缓存、独立歌声轨（TrackType.VOCAL）与四向转换、Clip 歌词预览、钢琴窗歌声波形+连续 F0 音高线；③ 新增 C++17 人声精修 WSOLA 弹性时值、3 频带自动测速、连续唱歌转 MIDI（装饰音入弯音线+动态/气声/张力/颤音提取）及 8,192 点高清波形；④ 新增用户前端和声/贝斯/鼓组进行器、AI 交互式提问卡片/随时插话/预制与自制 Skill、图标步进滑块、顶栏保存+自动保存转圈动画与 Clip 音符颜色设置；⑤ 合并 PC 伴侣服务端 IridesStudioLink（CLAP + 原生 VST3 双宿主 + RTX GPU/CPU 云端 DiffSinger 歌声渲染 + 同主题液态玻璃前端）。"
                                                } else {
                                                    "Dev Preview: 1) Integrated Android ICU4J full 20,992+ CJK Hanzi-to-Pinyin engine fixing missing/mispronounced Chinese lyrics & lost consonants; 2) Added 200MB vocal disk LRU cache, strictly isolated Vocal tracks with 4-way conversion, clip lyrics & Piano Roll waveform+F0 overlay; 3) Added C++17 WSOLA Vocal Studio FlexSync, 3-band Auto-BPM, continuous Vocal-to-MIDI (ornaments -> Pitch Bend + Dynamics/Breath/Tension/Vibrato) & 8,192-point HD waveforms; 4) Added frontend Chord & Groove Generator, AI ask_user option cards + live interjection + preset/custom Skills, compact icon stepper sliders, top-bar Save button with auto-save spinner & Clip note color mode; 5) Shipped unified PC server IridesStudioLink (CLAP + native VST3 dual host + GPU/CPU cloud DiffSinger vocal renderer + Morandi Liquid-Glass control frontend)."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.1",
                                                notes = if (isZh) {
                                                    "歌声渲染、稳定性与工作流大升级：① 彻底修复加载开源 DiffSinger 声库（如 Chiaki）及边播边渲触发的 libonnxruntime.so 段错误闪退——升级 ONNX Runtime Android 至 1.32.0、启用 BASIC_OPT 安全图优化、即用即放临时阶段会话、全局 ONNX 互斥锁与后台降权，并新增 OpenUtau 流式 YAML 词典（- {grapheme, phonemes}）分语种解析及 embeds/*.emb 路径修复；② 新增 Vocaloid 风格片段自下而上加载进度条（未满灰色、已满彩色+百分比，满载全彩）+ 静音间隔分段渲染 + 播放线优先动态调度与 C++ 多段无锁热替换；③ 48MB 乐句内容哈希缓存（支持磁盘缓存查看与清空）与编辑防抖，改片段增益/设备 Gain/非歌声参数绝不重渲、撤回秒停瞬时恢复；④ 新增严格隔离的独立歌声轨、歌词预览、MIDI↔歌声↔音频四向转换（含表情提取与 AI 识词选项）、钢琴窗歌声波形+连续 F0 音高线、IridesStudioLink 远程电脑歌声渲染与本地低 Token 和弦/节奏生成器；⑤ AI 编曲助手新增 add_clip 分段创作规范并恢复全部历史版本「重新应用」按钮。"
                                                } else {
                                                    "Major Vocal Rendering, Stability & Workflow Upgrade: 1) Fixed native libonnxruntime.so SIGSEGV crashes when loading DiffSinger voicebanks (e.g. Chiaki) or rendering during playback by upgrading ONNX Runtime Android to 1.32.0, enabling BASIC_OPT, releasing temporary stage sessions immediately, serializing ONNX via ReentrantLock + background priority, and adding OpenUtau flow-mapping YAML dictionary isolation & embeds/*.emb path fixes; 2) Added Vocaloid-style bottom-to-top per-clip render progress fill with silence-gap phrase segmentation, playhead-priority scheduling, and C++ lock-free multi-segment hot-swap; 3) Added 48MB content-hashed phrase cache (with disk cache stats & clear) and edit debounce so Gain/Clip Gain/non-synth edits never re-render and Undo cancels & restores instantly; 4) Added strictly isolated Vocal tracks with lyric previews, 4-way MIDI/Vocal/Audio conversion (with expression extraction & optional AI lyrics), Piano Roll vocal waveform + continuous F0 pitch trace, IridesStudioLink remote PC vocal rendering, and local low-token Chord/Bass/Drum generator tools; 5) Updated Irides Assistant with add_clip phrase splitting and restored the Re-apply button across all chat history versions."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.4.0",
                                                notes = if (isZh) {
                                                    "重大升级：完整规范 OpenUtau DiffSinger 神经网络歌声引擎！① 完整实现 OpenUtau 多阶段 ONNX 推理管线（linguistic / pitch / variance / acoustic + NSF-HiFiGAN 神经声码器），内置标准中文声母+韵母切分（如 晶→j+ing、亮→l+iang）与多语种语言 ID 映射，钢琴窗全部歌声表达曲线直连神经网络声学参数，并支持 6/10/20 推理步数切换；② 新增应用内「OpenUtau DiffSinger 开源声库与声码器下载中心」，一键下载 OpenVPI NSF-HiFiGAN / PC-NSF-HiFiGAN / Kouon 声码器（.oudep）与 Chiaki 多语种（中/日/英）/ SPORE 等 DiffSinger 声库，同时支持任意自定义直链与本地 .zip/.oudep 流式零 OOM 导入；③ 柔化无声库时的内置共振峰预览。"
                                                } else {
                                                    "Major v0.4.0 Release: Full Spec-Accurate OpenUtau DiffSinger Neural Singing Engine! 1) Complete multi-stage ONNX Runtime Mobile pipeline (linguistic / pitch / variance / acoustic + NSF-HiFiGAN / PC-NSF-HiFiGAN vocoders) with authentic Mandarin OpenCpop initial+final G2P, multilingual language IDs, direct Piano Roll expression curve conditioning, and adjustable 6/10/20 diffusion steps; 2) In-app Open-Source DiffSinger Voicebank & Vocoder Hub with one-click OpenVPI vocoder (.oudep) and community DiffSinger voicebank downloads, custom URL download, and streaming zero-OOM local .zip/.oudep import; 3) Softer built-in formant preview fallback."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.3.2",
                                                notes = if (isZh) {
                                                    "钢琴窗与歌声交互精修：① 修复 AI/导入音符共用 id=0 导致无法单选音符及改词覆盖整句变成同一个字的根因，并自动修复旧工程重复音符 ID，补充「晶 → jing」等百余常用演唱汉字；② 长按任意音符（含画笔模式）不再误删，弹出二级菜单支持单独编辑歌词/选中/复制/删除；③ 包络模式弯音线升级为 1:1 对齐钢琴窗实际音高行（含原音高虚线参考），所见即所得调音高；④ 彻底修复包络手绘模式变成单点的问题，支持连续手绘曲线，且曲线点分辨率实时受钢琴窗 1/4、1/8、1/16、1/32 网格分数控制。"
                                                } else {
                                                    "Piano Roll & Vocal Polish: 1) Fixed duplicate id=0 bug on AI/imported notes that prevented single-note selection and overwrote entire phrases on lyric edit, added automatic ID healing for saved projects, and expanded Chinese G2P dictionary (including 晶->jing); 2) Long-pressing any note (including Pencil mode) now opens a Note Context Menu (Edit Single Note Lyric / Select / Duplicate / Delete) instead of deleting it; 3) Pitch Bend curve in Envelope Mode now aligns 1:1 to actual Piano Roll note pitch rows with dashed base-pitch guide; 4) Fixed Freehand Envelope Draw to paint continuous interpolated curves whose horizontal point resolution follows the Piano Roll grid snap (1/4, 1/8, 1/16, 1/32, ∞)."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.3.1",
                                                notes = if (isZh) {
                                                    "歌声合成修复与体验大优化：① 修复拖入声库新建音轨先出合成器声音且无加载提示的问题，新增顶部声库加载/渲染进度条；② 重写内置声库 8 元音+复韵母滑音与 6 类调谐辅音共振峰引擎，输入中文/假名/拼音歌词发音变化清晰可辨（支持无空格自动逐字填词），并大幅校准歌声响度与乐器齐平；③ 钢琴窗包络模式与底部 VEL 栏全面加入歌声动态/气声/性别/张力/颤音/颤频/弯音参数曲线绘制并实时驱动发声；④ 播放线升级 120Hz 屏幕刷新锁相插值与同步平滑滚动，解决跟随视图卡顿；⑤ SoundFont 改为原生 16-bit 采样+按需懒加载自动卸载与内存回收，大幅降低内存占用。"
                                                } else {
                                                    "Vocal Engine Fixes, Smooth 120Hz Follow & Memory Optimization: 1) Fixed race condition where dragging a voicebank briefly created a Wavetable synth, and added a floating voicebank loading/rendering progress pill; 2) Overhauled built-in OpenUtauVocalNode with 8 vowels, diphthong formant glides, 6 tuned consonant classes, auto-split CJK lyric entry, and calibrated mix-level vocal loudness matching all other instruments; 3) Added Vocal Dynamics/Breath/Gender/Tension/Vibrato/Vib Rate & Pitch Bend parameter curves to both Envelope Mode and the bottom VEL lane with live real-time DSP modulation; 4) Added display-vsync 120Hz SmoothPlayheadClock & synchronous frame-locked follow scrolling; 5) Cut memory usage significantly via native int16 SoundFont storage, lazy SF2 loading with ref-counted auto-unload, audio-pool pruning, and idle telemetry throttling."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.3.0",
                                                notes = if (isZh) {
                                                    "全新 0.3.0 大版本发布！① 原生支持 Android ARM64 CLAP v1.2 插件宿主（基于开源 free-audio/clap MIT 规范），内置原生 CLAP 模拟复音合成器与 Shimmer 混响包并支持导入外部 ARM64 .clap 插件与全参数旋钮自动生成；② 新增局域网 / USB-C 电脑插件桥接（IridesBridgeServer.exe，架构致谢开源 AudioGridder），支持 UDP 自动发现与 USB-C 低延迟直连，平板发 MIDI/干声、电脑实时跑 Vital / FabFilter Pro-Q 4 等桌面 CLAP 插件并支持无损离线导出与一键打开电脑原厂界面；③ 新增 OpenUtau 双后端歌声合成引擎（兼容开源 stakira/OpenUtau MIT、UTAU oto.ini+.wav 与 DiffSinger dsconfig.yaml+.onnx via Microsoft ONNX Runtime MIT），内置 3 款即开即唱声库，钢琴窗新增音符歌词显示与单字/批量填词，Irides 编曲助手全面支持写歌填词；④ 换装全新 1:1 居中应用图标并完整标明所有引用开源原工程。"
                                                } else {
                                                    "Major v0.3.0 Release! 1) Native Android ARM64 CLAP v1.2 Host (implementing free-audio/clap, MIT) with bundled native CLAP PolyAnalog synth & Shimmer FX plus external ARM64 .clap import & dynamic knob racks; 2) LAN / USB-C PC Plugin Bridge (IridesBridgeServer, inspired by AudioGridder MIT) with UDP auto-discovery, live MIDI/audio streaming to desktop CLAP plugins (Vital, FabFilter Pro-Q 4, etc.), PC GUI launch & sample-accurate offline bounce; 3) OpenUtau Dual-Backend Singing Engine (compatible with stakira/OpenUtau MIT: UTAU oto.ini+.wav PSOLA resampler + DiffSinger dsconfig.yaml+.onnx via Microsoft ONNX Runtime MIT + 3 built-in vocalists, Piano Roll lyric editing & Irides Assistant lyric writing); 4) Updated uncropped 1:1 launcher icon & full open-source attributions."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.2.7",
                                                notes = if (isZh) {
                                                    "乐器管理器升级为可折叠分层乐器组（类似图层组，将 49 款合成器预设归入「IridesWave 合成器」组、78 款真实采样归入「GeneralUser GS · SF2」组，搜索自动展开）；底部钢琴顶栏新增 C0–C7 可视化音域条与乐器/预设快选入口；时间轴循环条支持长按设置选区起止点，文件/音轨导出新增小节数与可视化片段选区导出；片段菜单在失效/删除前新增「在播放线处分割片段」；全面重构播放线视图切换与跟随防抢控机制，手动滑动及滑动后 2 秒内绝不拉回，若线仍不在屏内则保持自由浏览直至播放线重新进入屏幕后自动续接。"
                                                } else {
                                                    "Upgraded Resource Browser instruments into collapsible layer-group trees (49 presets under IridesWave Synth, 78 real samples under GeneralUser GS SF2, auto-expanding on search); redesigned Bottom Piano top bar with visual C0–C7 octave range strip and direct Instrument/Preset picker; added long-press start/end selection on the Timeline Loop Bar plus numeric & visual bar-range fragment export for full song and track stems; added Split at Playhead button before Disable/Delete in the clip menu; upgraded Playhead Page-Turn & Smooth-Follow with smart manual-scroll detach & 2s grace cooldown that never yanks the viewport back until the playhead re-enters the screen."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.2.6",
                                                notes = if (isZh) {
                                                    "集成原生 C++17 SoundFont2 真实多采样音源引擎（TinySoundFont MIT + 开源免费授权 GeneralUser GS v2.0.3 真实录音音色库，内置 78 款真实采样乐器与 8 套真鼓组：立体声大钢琴、民谣/古典/电吉他、真电贝斯、交响弦乐/小提琴/大提琴、长笛、萨克斯、交响铜管、人声合唱、古筝/十三弦与原声架子鼓）；资源浏览器内将所有合成乐器统一合并为「IridesWave 合成器」并在机架内全新设计可分类、可搜索、可一键试听的预设浏览器菜单（审查去重并校准全部 49 款合成器预设，确保音色配得上名称）。"
                                                } else {
                                                    "Integrated native C++17 SoundFont2 real multi-sampled instrument engine (TinySoundFont MIT + GeneralUser GS v2.0.3 bank with 78 real recorded acoustic/electric instruments & 8 real drum kits); consolidated all synthetic engines in Resource Browser into unified IridesWave Synth with a brand-new categorized, searchable Preset Browser Menu with inline auditioning (audited & deduplicated all 49 synth presets)."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.2.5",
                                                notes = if (isZh) {
                                                    "资源浏览器全部 10 款内置乐器新增一键预览试听；支持将乐器与音频直接拖拽到无音轨的空白区域自动新建音轨；彻底持久化 AI 编曲会话记录（双写本地会话库与 `.irides` 工程文件，重启或覆盖安装不再丢失），并将轻量级撤回历史同步嵌入工程文件；新增可自定义间隔时长的定时自动保存设置；参考 DSH 缓存架构全面升级 AI 请求管线（块级固定窗口前缀保稳、Anthropic 双重 ephemeral 缓存断点、OpenAI prompt_cache_key、工程上下文无变更跳过 `[CTX_UNCHANGED]` 及四协议缓存命中率与折后计费显示）；图标改回不裁剪 1:1 居中比例。"
                                                } else {
                                                    "Added instant audition preview for all 10 built-in instruments in Resource Browser; dragging instruments or audio onto empty arrangement space now creates a new track; persisted AI chat sessions across restarts/reinstalls (standalone + embedded inside `.irides` along with compact Undo/Redo history); added configurable Auto-Save settings with presets & custom interval stepper; upgraded AI pipeline with DSH-style prompt caching (epoch-aligned history prefix, Anthropic ephemeral breakpoints, OpenAI prompt_cache_key, `[CTX_UNCHANGED]` elision & live cache hit telemetry); restored uncropped 1:1 launcher icon framing."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.2.4",
                                                notes = if (isZh) {
                                                    "内置无版权 C++17 乐器库由 6 款扩充至 10 款（新增吉他与弹拨乐、复古电钢与风琴、民族与世界乐器、808 与超重低音，共 20 个精选新音色预设）；新增音轨区与钢琴窗播放线自动视图跟随，支持在设置中自由切换「切换视图（翻页）/ 跟随视图（平滑）/ 关闭」；将 Irides 编曲助手面板统一纳入界面布局持久化设置（与资源管理器一致，不再响应系统返回键关闭）；更新全新桌面图标并清理模型服务自定义提供商表单中的第三方中转站名称占位符。"
                                                } else {
                                                    "Expanded built-in copyright-free C++17 instruments from 6 to 10 (+Guitar & Pluck, Vintage Keys & Organ, World & Folk, 808 & Sub Bass; 20 new presets); added configurable Playhead View Follow (Page Turn / Smooth Follow / Off) for both Arrangement & Piano Roll; moved Irides Assistant visibility into persistent workspace layout settings (exempt from Android Back key, matching Resource Browser); updated app launcher icon & scrubbed third-party relay brand placeholders from Models settings."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.2.3",
                                                notes = if (isZh) {
                                                    "启用全新定制桌面图标并彻底清理内部 neon 历史命名统一为 IridesWave；新增合成器/乐器音色试听给 AI、聊天框文件导入（乐谱图片/MIDI/音频）及双模语音输入（区分「说话转文字」与「哼唱/录音」双通道）；校对更新日志起始日期。"
                                                } else {
                                                    "Applied custom app launcher icon & unified all internal packages/native libs to IridesWave; added synth/instrument patch audition for AI, chat file attachments (sheet music images, MIDI, audio), and dual-mode Voice Input (Speak-to-Text vs Sing/Hum)."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.2.2",
                                                notes = if (isZh) {
                                                    "Irides 改为音轨右侧并列停靠面板（可调宽）且各工程会话完全独立；新增 SSE 实时思维链、类 Git 多版本重新生成与切换、防重复应用+回退、时间/Token/速率/花费/余额统计、紧凑协议+思考档位省流；扩展全量 DAW 控制（修改/删除音符与片段、力度/包络/曲速/拍号/调式/循环区）、工程自动命名、多模态音频输入及崩溃/AI 报错日志导出。"
                                                } else {
                                                    "Docked Irides right alongside tracks with isolated per-project sessions; added SSE Thinking Chain, Git-style multi-version regenerate & revert, telemetry/cost/balance, token optimization, full DAW edit/delete/clip/meter/loop control, auto project naming, multimodal audio input & persistent crash/AI logs."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.2.1",
                                                notes = if (isZh) {
                                                    "参考 DSH 模型选择器全面重构「模型服务」：各提供商密钥/地址/模型完全独立隔离，新增四协议支持（OpenAI / Responses / Anthropic / Gemini）、OkHttp 现代网络栈、URL 智能补全与实时预览、一键拉取 /models 模型列表及工作室快捷切模；编曲助手更名为 Irides 编曲助手。"
                                                } else {
                                                    "Rebuilt Models settings after DSH's model selector: isolated per-provider API keys & catalogs, 4 protocols (OpenAI / Responses / Anthropic / Gemini), OkHttp 4.12 stack, smart URL normalization with live preview, /models discovery, and inline Studio model switcher; renamed to Irides Assistant."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.2.0",
                                                notes = if (isZh) {
                                                    "新增内部 DAW 标准化协议与 Irides 编曲助手（和声续写、旋律灵感、合成器调音、鼓组编排、人声MIDI润色、自动扫频），支持自带密钥直连与一键撤回。"
                                                } else {
                                                    "Added Internal DAW Protocol & Irides Assistant (Harmony, Melody, Synth Design, Drum Groove, Vocal MIDI Polish, Automation) with BYOK direct API & 1-tap Undo."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.1.3",
                                                notes = if (isZh) {
                                                    "重构原生流式音频缓冲池与 RIFF/WAVE 直读管线，彻底修复大音频导入卡顿与杂音；新增主页工程直接导出、资源库试听/重命名/多选与双击菜单。"
                                                } else {
                                                    "Rebuilt native streaming PCM pool & direct RIFF/WAVE decoder to eliminate import glitches; added Home project export, Resource Browser preview/rename/multi-select."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.1.2",
                                                notes = if (isZh) {
                                                    "新增手机竖屏全面适配、钢琴卷帘调式折叠与音符归入调式、实时和弦识别与功能性下个和弦推荐。"
                                                } else {
                                                    "Added phone portrait responsive Studio layout, Piano Roll scale fold & normalize-to-scale, real-time chord recognition & harmonic progression suggestions."
                                                }
                                            )
                                            ChangelogEntryRow(
                                                version = "v0.1.1",
                                                notes = if (isZh) {
                                                    "新增 FlexSync 弹性音频变速/变调、YIN+Viterbi 人声优化转 MIDI、离线 MIDI 转音频与 6 套原生无版权乐器。"
                                                } else {
                                                    "Added FlexSync elastic audio time-stretch/pitch-shift, vocal-optimized YIN+Viterbi Audio-to-MIDI, MIDI-to-Audio bounce & 6 built-in C++17 instruments."
                                                }
                                            )
                                        }
                                    }

                                    // Persistent Crash & AI Error Diagnostic Logs Card
                                    var logRevision by remember { mutableIntStateOf(0) }
                                    val diagText = remember(logRevision) { DiagnosticLogger.readRecentLogs(12_000) }
                                    SettingsCard(title = s.aboutDiagLogsTitle) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            ActionPill(s.aboutDiagCopy, p.accentPrimary) {
                                                if (diagText.isNotBlank()) onCopyDiagLogs(diagText)
                                            }
                                            ActionPill(s.aboutDiagShare, p.accentSecondary) {
                                                onShareDiagLogs()
                                            }
                                            ActionPill(s.aboutDiagClear, p.accentArm) {
                                                DiagnosticLogger.clearLogs()
                                                logRevision++
                                            }
                                        }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 60.dp, max = 180.dp)
                                                .clip(StudioRoundedShape(10.dp))
                                                .background(p.bgCanvas)
                                                .padding(10.dp)
                                        ) {
                                            Text(
                                                text = diagText.ifBlank { s.aboutDiagLogsEmpty },
                                                color = if (diagText.isBlank()) p.textMuted else p.textSecondary,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 9.sp,
                                                lineHeight = 12.5.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
    }
}

@Composable
private fun GestureActionDropdownRow(
    label: String,
    current: GestureAction,
    onSelect: (GestureAction) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    var expanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = p.textPrimary, fontSize = 12.sp)
        Box {
            Row(
                modifier = Modifier
                    .clip(StudioRoundedShape(10.dp))
                    .background(p.bgSurface)
                    .clickable { expanded = true }
                    .padding(horizontal = 12.dp, vertical = uiSpacing(7.dp)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(s.gestureActionName(current), color = p.accentPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                Icon(Icons.Default.ArrowDropDown, null, tint = p.textSecondary, modifier = Modifier.size(16.dp))
            }
            StudioDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                GestureAction.entries.forEach { act ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = s.gestureActionName(act),
                                color = if (act == current) p.accentPrimary else p.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = if (act == current) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        onClick = { expanded = false; onSelect(act) }
                    )
                }
            }
        }
    }
}

@Composable
private fun PluginListCollapseToggleRow(
    expanded: Boolean,
    totalCount: Int,
    hiddenCount: Int,
    isZh: Boolean,
    accent: Color,
    onToggle: () -> Unit
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(accent.copy(alpha = 0.10f))
            .border(0.75.dp, accent.copy(alpha = 0.35f), shape)
            .clickable { onToggle() }
            .padding(horizontal = 12.dp, vertical = uiSpacing(7.dp)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = if (expanded) {
                if (isZh) "收起列表（仅显示前 5 项）" else "Collapse (show first 5)"
            } else {
                if (isZh) "展开其余 $hiddenCount 项（共 $totalCount 项）" else "Show $hiddenCount more ($totalCount total)"
            },
            color = accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun AboutInfoRow(
    label: String,
    value: String,
    onValueClick: (() -> Unit)? = null
) {
    val p = LocalStudioPalette.current
    val stackVertically = label.length + value.length > 36 || value.length > 28
    val valueTapMod = if (onValueClick != null) {
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onValueClick
        )
    } else {
        Modifier
    }
    if (stackVertically) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(StudioRoundedShape(10.dp))
                .background(p.bgSurface.copy(alpha = 0.72f))
                .padding(horizontal = 11.dp, vertical = uiSpacing(7.dp)),
            verticalArrangement = Arrangement.spacedBy(uiSpacing(2.dp))
        ) {
            Text(
                text = label,
                color = p.textSecondary,
                fontSize = 11.sp,
                softWrap = true
            )
            Text(
                text = value,
                color = p.textPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                softWrap = true,
                modifier = valueTapMod
            )
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(StudioRoundedShape(10.dp))
                .background(p.bgSurface.copy(alpha = 0.72f))
                .padding(horizontal = 11.dp, vertical = uiSpacing(7.dp)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                color = p.textSecondary,
                fontSize = 11.sp,
                softWrap = true,
                modifier = Modifier.padding(end = 10.dp)
            )
            Text(
                text = value,
                color = p.textPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                softWrap = true,
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .then(valueTapMod)
            )
        }
    }
}

@Composable
private fun AboutModalTriggerButton(
    icon: ImageVector,
    label: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val p = LocalStudioPalette.current
    val shape = RoundedCornerShape(p.scaledRadius(14.dp))
    Row(
        modifier = modifier
            .clip(shape)
            .background(p.bgPanel)
            .glassBorder(shape, highlightAlpha = p.glassBorderHighlightAlpha())
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = uiSpacing(11.dp)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(StudioRoundedShape(8.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(15.dp)
                )
            }
            Text(
                text = label,
                color = p.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = p.textMuted,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun SettingsFloatingModal(
    title: String,
    icon: ImageVector,
    accent: Color,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val modalShape = RoundedCornerShape(p.scaledRadius(22.dp))
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        ApplyNativeDialogWindowBlur(
            blurRadiusDp = (26f * p.glassSheenStrength).dp,
            dimAmount = if (p.isLight) 0.24f else 0.42f
        )
        // Dialog window: rescale the density so this modal follows the global UI zoom.
        ScaledUiOverlay {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() }
                ) { onDismiss() }
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            val modalW = minOf(560.dp, maxWidth)
            val modalMaxH = minOf(480.dp, maxHeight)
            Column(
                modifier = Modifier
                    .width(modalW)
                    .heightIn(max = modalMaxH)
                    .shadow(28.dp, modalShape, ambientColor = Color.Black.copy(alpha = 0.50f))
                    .clip(modalShape)
                    .background(
                        p.bgElevated.copy(
                            alpha = (0.86f + (1f - p.glassSheenStrength) * 0.12f).coerceIn(0.86f, 0.98f)
                        )
                    )
                    .glassBorder(modalShape, highlightAlpha = p.glassBorderHighlightAlpha())
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) {}
            ) {
                // Modal Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(p.bgPanel)
                        .padding(horizontal = 16.dp, vertical = uiSpacing(12.dp)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(StudioRoundedShape(8.dp))
                                .background(accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
                        }
                        Text(
                            text = title,
                            color = p.textPrimary,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconToolButton(width = 28.dp, height = 28.dp, onClick = onDismiss) { fg ->
                        Icon(Icons.Default.Close, contentDescription = s.close, tint = fg, modifier = Modifier.size(16.dp))
                    }
                }
                Box(modifier = Modifier.fillMaxWidth().height(0.5.dp).background(p.borderHairline))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = uiSpacing(14.dp)),
                    verticalArrangement = Arrangement.spacedBy(uiSpacing(8.dp)),
                    content = content
                )
            }
        }
        }
    }
}

@Composable
private fun CategoryGroupLabel(text: String) {
    val p = LocalStudioPalette.current
    Text(
        text = text,
        color = p.textMuted,
        fontSize = 9.5.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 10.dp, top = uiSpacing(4.dp), bottom = uiSpacing(2.dp))
    )
}

@Composable
private fun CategorySectionDivider() {
    val p = LocalStudioPalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = uiSpacing(5.dp))
            .height(0.5.dp)
            .background(p.borderHairline)
    )
}

@Composable
private fun CategoryNavItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .clip(shape)
            .background(if (selected) p.accentPrimary.copy(alpha = 0.16f) else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) p.accentPrimary else p.textSecondary,
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = label,
            color = if (selected) p.accentPrimary else p.textPrimary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SettingsBetaPill(label: String, accent: Color) {
    Box(
        modifier = Modifier
            .clip(StudioRoundedShape(6.dp))
            .background(accent.copy(alpha = 0.16f))
            .border(0.6.dp, accent.copy(alpha = 0.55f), StudioRoundedShape(6.dp))
            .padding(horizontal = 5.dp, vertical = uiSpacing(1.dp))
    ) {
        Text(
            text = label,
            color = accent,
            fontSize = 8.5.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp
        )
    }
}

@Composable
private fun SettingsGroupBanner(
    icon: ImageVector,
    title: String,
    accent: Color,
    badge: String? = null
) {
    val p = LocalStudioPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = uiSpacing(4.dp), bottom = uiSpacing(1.dp), start = 2.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(13.dp))
        Text(
            text = title,
            color = accent,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!badge.isNullOrBlank()) {
            SettingsBetaPill(label = badge, accent = p.accentAmber)
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .height(0.75.dp)
                .background(accent.copy(alpha = 0.28f))
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    badge: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalStudioPalette.current
    val shape = RoundedCornerShape(p.scaledRadius(StudioTokens.RadiusMd))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.bgPanel)
            .glassBorder(shape, strokeWidth = StudioTokens.BorderHairline, highlightAlpha = p.glassBorderHighlightAlpha())
            .padding(horizontal = StudioTokens.SpaceLg, vertical = uiSpacing(StudioTokens.SpaceLg)),
        verticalArrangement = Arrangement.spacedBy(uiSpacing(StudioTokens.SpaceMd))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(title, color = p.textSecondary, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
            if (!badge.isNullOrBlank()) {
                SettingsBetaPill(label = badge, accent = p.accentAmber)
            }
        }
        content()
    }
}

@Composable
private fun SettingsCompactInputField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(uiSpacing(3.dp))) {
        Text(label, color = p.textMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(RoundedCornerShape(p.scaledRadius(10.dp)))
                .background(p.bgSurface)
                .border(0.7.dp, p.borderHairline, RoundedCornerShape(p.scaledRadius(10.dp)))
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = p.textPrimary, fontSize = 11.5.sp),
                cursorBrush = SolidColor(p.accentPrimary),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun SettingsRow(label: String, control: @Composable () -> Unit) {
    val p = LocalStudioPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = p.textPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f).padding(end = 10.dp))
        control()
    }
}

@Composable
private fun SettingsSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val p = LocalStudioPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = p.textPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f).padding(end = 10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = p.onAccent,
                checkedTrackColor = p.accentPrimary,
                uncheckedThumbColor = p.textSecondary,
                uncheckedTrackColor = p.bgSurface
            )
        )
    }
}

@Composable
private fun SegmentedChoice(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val p = LocalStudioPalette.current
    val shape = RoundedCornerShape(p.scaledRadius(10.dp))
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (selected) p.accentPrimary else p.bgSurface)
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = uiSpacing(6.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (selected) p.onAccent else p.textSecondary,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ActionPill(text: String, accent: Color, onClick: () -> Unit) {
    val shape = StudioRoundedShape(10.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(accent.copy(alpha = 0.16f))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = uiSpacing(6.dp))
    ) {
        Text(text, color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun StatBadge(label: String, value: String, modifier: Modifier = Modifier) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(12.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(p.bgSurface)
            .padding(horizontal = 12.dp, vertical = uiSpacing(9.dp)),
        verticalArrangement = Arrangement.spacedBy(uiSpacing(2.dp))
    ) {
        Text(label, color = p.textMuted, fontSize = 10.sp)
        Text(value, color = p.accentPrimary, fontFamily = FontFamily.Monospace, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
    }
}

private fun formatChangelogNotes(raw: String): String {
    if (raw.contains('\n')) return raw
    return raw
        .replace(Regex("([：:])\\s*(?=[①②③④⑤⑥⑦⑧⑨⑩]|1\\))"), "$1\n")
        .replace(Regex("[；;]\\s*(?=[①②③④⑤⑥⑦⑧⑨⑩]|\\d+\\))"), "；\n")
        .replace(Regex(";\\s+(?=\\d+\\))"), ";\n")
}

@Composable
private fun ChangelogEntryRow(version: String, notes: String) {
    val p = LocalStudioPalette.current
    val formatted = remember(notes) { formatChangelogNotes(notes) }
    val lines = remember(formatted) { formatted.split('\n').map { it.trim() }.filter { it.isNotEmpty() } }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(StudioRoundedShape(12.dp))
            .background(p.bgSurface.copy(alpha = 0.52f))
            .padding(horizontal = 10.dp, vertical = uiSpacing(8.dp)),
        verticalArrangement = Arrangement.spacedBy(uiSpacing(5.dp))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(StudioRoundedShape(6.dp))
                    .background(p.accentPrimary.copy(alpha = 0.16f))
                    .padding(horizontal = 6.dp, vertical = uiSpacing(2.dp))
            ) {
                Text(version, color = p.accentPrimary, fontFamily = FontFamily.Monospace, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
            }
            if (lines.isNotEmpty() && (lines.first().endsWith("：") || lines.first().endsWith(":"))) {
                Text(
                    text = lines.first().trimEnd('：', ':'),
                    color = p.textPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        val bodyLines = if (lines.isNotEmpty() && (lines.first().endsWith("：") || lines.first().endsWith(":"))) {
            lines.drop(1)
        } else lines
        Column(verticalArrangement = Arrangement.spacedBy(uiSpacing(3.dp))) {
            bodyLines.forEach { line ->
                Text(
                    text = line,
                    color = p.textSecondary,
                    fontSize = 10.5.sp,
                    lineHeight = 15.sp
                )
            }
        }
    }
}

private val CUSTOM_ACCENT_SWATCHES = listOf(
    0xFF6B8DD6L, // Studio Cobalt
    0xFF4CA89CL, // Glacier Teal
    0xFF5FB878L, // Emerald Sage
    0xFFA3B86CL, // Olive Lime
    0xFFE2A84BL, // Analog Amber
    0xFFE07A5FL, // Terracotta Coral
    0xFFD96B84L, // Dusty Rose
    0xFFC77DBBL, // Orchid Mauve
    0xFF9B84E8L, // Electric Lavender
    0xFF56A8E8L, // Cerulean Sky
    0xFF8C9BAAL, // Titanium Slate
    0xFFD4B483L  // Champagne Gold
)

private fun colorToHueDegrees(color: Color): Float {
    val r = color.red.coerceIn(0f, 1f)
    val g = color.green.coerceIn(0f, 1f)
    val b = color.blue.coerceIn(0f, 1f)
    val cMax = max(r, max(g, b))
    val cMin = min(r, min(g, b))
    val delta = cMax - cMin
    if (delta <= 1e-5f) return 210f
    val h = when {
        cMax == r -> (((g - b) / delta) % 6f) * 60f
        cMax == g -> (((b - r) / delta) + 2f) * 60f
        else -> (((r - g) / delta) + 4f) * 60f
    }
    return ((h % 360f) + 360f) % 360f
}

@Composable
private fun SurfaceHueSliderBar(
    hue: Float,
    onHueSelected: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    val callback by rememberUpdatedState(onHueSelected)
    val isActive = hue >= 0f
    val clampedHue = if (isActive) ((hue % 360f) + 360f) % 360f else 210f
    val hueStops = remember {
        listOf(
            Color(0xFFD95B5B),
            Color(0xFFD9A95B),
            Color(0xFF7BC46E),
            Color(0xFF5BC2C4),
            Color(0xFF5B86D9),
            Color(0xFFA66ED9),
            Color(0xFFD95B9E),
            Color(0xFFD95B5B)
        )
    }
    val barShape = StudioRoundedShape(StudioTokens.RadiusSm)
    val activeThumbColor = remember(clampedHue) { Color.hsv(clampedHue, 0.58f, 0.90f) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(24.dp)
            .clip(barShape)
            .border(StudioTokens.BorderHairline, if (isActive) p.borderActive else p.borderSubtle, barShape)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val nextHue = ((offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)) * 360f
                    callback(nextHue)
                }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    change.consume()
                    val nextHue = ((change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)) * 360f
                    callback(nextHue)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(brush = Brush.horizontalGradient(hueStops))
            if (!isActive) {
                drawRect(color = p.bgCanvas.copy(alpha = 0.28f))
            } else {
                val thumbW = 9.dp.toPx()
                val usableW = (size.width - thumbW).coerceAtLeast(1f)
                val x = (clampedHue / 360f).coerceIn(0f, 1f) * usableW
                val cr = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.42f),
                    topLeft = Offset(x - 1.dp.toPx(), 1.dp.toPx()),
                    size = Size(thumbW + 2.dp.toPx(), size.height - 2.dp.toPx()),
                    cornerRadius = cr
                )
                drawRoundRect(
                    color = activeThumbColor,
                    topLeft = Offset(x + 1.dp.toPx(), 2.dp.toPx()),
                    size = Size((thumbW - 2.dp.toPx()).coerceAtLeast(2f), (size.height - 4.dp.toPx()).coerceAtLeast(2f)),
                    cornerRadius = cr
                )
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(x, 1.dp.toPx()),
                    size = Size(thumbW, (size.height - 2.dp.toPx()).coerceAtLeast(2f)),
                    cornerRadius = cr,
                    style = Stroke(width = 1.6.dp.toPx())
                )
            }
        }
    }
}

@Composable
private fun AtmospherePresetPill(
    label: String,
    selected: Boolean,
    cornerDp: Dp,
    fillAlpha: Float,
    swatchPreset: WorkspaceBackdropPreset,
    palette: StudioPalette,
    customBackdropColor1Hex: Long = 0xFF1D2842L,
    customBackdropColor2Hex: Long = 0xFF13151FL,
    customBackdropImagePath: String = "",
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val itemShape = RoundedCornerShape(palette.scaledRadius(StudioTokens.RadiusSm))
    val swatchShape = RoundedCornerShape(cornerDp)
    Column(
        modifier = modifier
            .clip(itemShape)
            .background(if (selected) palette.accentPrimary.copy(alpha = 0.14f) else palette.bgSurface)
            .border(
                width = if (selected) 1.2.dp else StudioTokens.BorderHairline,
                color = if (selected) palette.accentPrimary else palette.borderSubtle,
                shape = itemShape
            )
            .clickable(onClick = onClick)
            .padding(StudioTokens.SpaceXs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .clip(swatchShape)
                .border(StudioTokens.BorderHairline, palette.borderHairline, swatchShape),
            contentAlignment = Alignment.Center
        ) {
            StudioWorkspaceBackdrop(
                preset = swatchPreset,
                customColor1Hex = customBackdropColor1Hex,
                customColor2Hex = customBackdropColor2Hex,
                customImagePath = customBackdropImagePath,
                dimOpacity = if (swatchPreset == WorkspaceBackdropPreset.NONE) 0f else 0.30f,
                palette = palette,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 5.dp, vertical = 4.dp)
                    .clip(swatchShape)
                    .background(palette.bgPanel.copy(alpha = fillAlpha))
                    .border(
                        width = StudioTokens.BorderHairline,
                        color = if (selected) palette.accentPrimary.copy(alpha = 0.72f) else palette.glassBorder,
                        shape = swatchShape
                    )
            )
        }
        Text(
            text = label,
            color = if (selected) palette.accentPrimary else palette.textPrimary,
            fontSize = 9.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MiniDawThemePreview(
    palette: StudioPalette,
    skinLabel: String,
    isMonetBadge: Boolean,
    isCustomAccentBadge: Boolean,
    lightBadgeText: String,
    darkBadgeText: String,
    monetBadgeText: String,
    customBadgeText: String,
    semanticTitle: String,
    isZh: Boolean,
    backdropPreset: WorkspaceBackdropPreset = WorkspaceBackdropPreset.AURORA_SOFT,
    customBackdropColor1Hex: Long = 0xFF1D2842L,
    customBackdropColor2Hex: Long = 0xFF13151FL,
    customBackdropImagePath: String = "",
    backdropDimOpacity: Float = 0.45f,
    backdropBlurDp: Float = 0f,
    backdropSaturation: Float = 1.0f,
    backdropScale: Float = 1.0f,
    paneGlassOpacity: Float = 0.84f,
    paneGlassBlurDp: Float = 16f,
    cornerRadiusScale: Float = palette.cornerRadiusScale,
    glassGlowIntensity: Float = palette.glassGlowIntensity
) {
    val previewPalette = remember(palette, glassGlowIntensity) {
        palette.copy(glassGlowIntensity = glassGlowIntensity.coerceIn(0.0f, 1.0f))
    }
    val effectiveCornerScale = cornerRadiusScale.coerceIn(0.0f, 1.50f)
    fun previewRadius(baseDp: Dp): Dp = (baseDp.value * effectiveCornerScale).dp
    val outerShape = RoundedCornerShape(previewRadius(StudioTokens.RadiusMd))
    val pillShape = RoundedCornerShape(previewRadius(StudioTokens.RadiusSm))
    val clipShape = RoundedCornerShape(previewRadius(StudioTokens.RadiusSm))
    val xsShape = RoundedCornerShape(previewRadius(StudioTokens.RadiusXs))
    val clampedPaneAlpha = paneGlassOpacity.coerceIn(0.25f, 1.0f)
    val clampedPaneBlurDp = paneGlassBlurDp.coerceIn(0f, 32f).dp
    val paneFillColor = palette.bgPanel.copy(alpha = clampedPaneAlpha)
    val paneCanvasFillColor = palette.bgCanvasAlt.copy(alpha = (clampedPaneAlpha * 0.92f).coerceIn(0.20f, 1.0f))

    CompositionLocalProvider(LocalStudioPalette provides previewPalette) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(outerShape)
    ) {
        StudioWorkspaceBackdrop(
            preset = backdropPreset,
            customColor1Hex = customBackdropColor1Hex,
            customColor2Hex = customBackdropColor2Hex,
            customImagePath = customBackdropImagePath,
            dimOpacity = backdropDimOpacity,
            blurDp = backdropBlurDp,
            saturation = backdropSaturation,
            scale = backdropScale,
            palette = palette,
            modifier = Modifier.matchParentSize()
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(outerShape)
                .background(palette.bgFloating)
                .glassBorder(
                    shape = outerShape,
                    strokeWidth = StudioTokens.BorderHairline,
                    highlightAlpha = palette.glassBorderHighlightAlpha()
                )
                .padding(StudioTokens.SpaceMd),
            verticalArrangement = Arrangement.spacedBy(uiSpacing(StudioTokens.SpaceSm))
        ) {
        // Top metadata row + live accent swatch strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceSm)
            ) {
                Text(
                    text = skinLabel,
                    color = palette.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Box(
                    modifier = Modifier
                        .clip(pillShape)
                        .background(palette.bgSurface)
                        .border(StudioTokens.BorderHairline, palette.borderHairline, pillShape)
                        .padding(horizontal = StudioTokens.SpaceSm, vertical = uiSpacing(StudioTokens.SpaceXxs))
                ) {
                    Text(
                        text = if (palette.isLight) lightBadgeText else darkBadgeText,
                        color = palette.textSecondary,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                if (isMonetBadge || isCustomAccentBadge) {
                    Box(
                        modifier = Modifier
                            .clip(pillShape)
                            .background(palette.accentPrimary.copy(alpha = 0.18f))
                            .padding(horizontal = StudioTokens.SpaceSm, vertical = uiSpacing(StudioTokens.SpaceXxs))
                    ) {
                        Text(
                            text = if (isMonetBadge) monetBadgeText else customBadgeText,
                            color = palette.accentPrimary,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceXs)) {
                listOf(
                    palette.accentPrimary,
                    palette.accentSecondary,
                    palette.accentPlay,
                    palette.accentVocal,
                    palette.accentSynth,
                    palette.accentAmber
                ).forEach { dotColor ->
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                            .border(StudioTokens.BorderHairline, palette.borderActive, CircleShape)
                    )
                }
            }
        }

        // Miniature DAW Workspace Chrome (top capsule + 2 tracks + knob/switch + MIDI notes + audio wave)
        // Captured into previewBackdrop so the floating LiquidGlassBox capsule below genuinely
        // blurs, bends (SDF bezel refraction), and disperses live tracks, grid lines, and waveforms.
        val previewBackdrop = rememberStudioBackdropState()
        val paneBackdrop = rememberStudioBackdropState()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(outerShape)
                .border(StudioTokens.BorderHairline, palette.glassBorder, outerShape)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .captureStudioBackdrop(previewBackdrop)
            ) {
                StudioWorkspaceBackdrop(
                    preset = backdropPreset,
                    customColor1Hex = customBackdropColor1Hex,
                    customColor2Hex = customBackdropColor2Hex,
                    customImagePath = customBackdropImagePath,
                    dimOpacity = backdropDimOpacity,
                    blurDp = backdropBlurDp,
                    saturation = backdropSaturation,
                    scale = backdropScale,
                    palette = palette,
                    modifier = Modifier
                        .matchParentSize()
                        .captureStudioBackdrop(paneBackdrop)
                )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(StudioTokens.SpaceSm),
                verticalArrangement = Arrangement.spacedBy(StudioTokens.SpaceXs)
            ) {
            // Mini transport top bar
            LiquidGlassBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp),
                shape = pillShape,
                cornerRadiusDp = StudioTokens.RadiusSm,
                backdrop = paneBackdrop,
                tintColor = paneFillColor,
                blurRadiusDp = clampedPaneBlurDp,
                refractionDp = 2.dp,
                dispersionDp = 0.25.dp,
                strokeWidth = StudioTokens.BorderHairline,
                borderColor = palette.glassBorder
            ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = StudioTokens.SpaceSm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceXs)
                ) {
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(palette.accentArm))
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(palette.accentAmber))
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(palette.accentPlay))
                    Spacer(Modifier.width(StudioTokens.SpaceXs))
                    Box(
                        modifier = Modifier
                            .clip(xsShape)
                            .background(palette.bgSurface)
                            .padding(horizontal = StudioTokens.SpaceSm, vertical = 1.dp)
                    ) {
                        Text(
                            text = "124.0 BPM · 4/4",
                            color = palette.textPrimary,
                            fontSize = 8.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceXs)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(xsShape)
                            .background(palette.accentPrimary.copy(alpha = 0.22f))
                            .border(StudioTokens.BorderHairline, palette.accentPrimary.copy(alpha = 0.5f), xsShape)
                            .padding(horizontal = StudioTokens.SpaceXs, vertical = 1.dp)
                    ) {
                        Text(
                            text = "SYNTH",
                            color = palette.accentPrimary,
                            fontSize = 7.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(width = 16.dp, height = 9.dp)
                            .clip(CircleShape)
                            .background(palette.accentPlay)
                            .padding(1.5.dp),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(palette.onAccent))
                    }
                }
            }
            }

            // Track 1: Synth Header (with mini knob) + MIDI Notes Clip
            Row(
                modifier = Modifier.fillMaxWidth().height(26.dp),
                horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceXs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidGlassBox(
                    modifier = Modifier
                        .width(76.dp)
                        .fillMaxHeight(),
                    shape = clipShape,
                    cornerRadiusDp = StudioTokens.RadiusSm,
                    backdrop = paneBackdrop,
                    tintColor = paneFillColor,
                    blurRadiusDp = clampedPaneBlurDp,
                    refractionDp = 2.dp,
                    dispersionDp = 0.25.dp,
                    strokeWidth = StudioTokens.BorderHairline,
                    borderColor = palette.glassBorder
                ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.width(3.dp).fillMaxHeight().background(palette.accentSynth))
                    Spacer(Modifier.width(StudioTokens.SpaceXs))
                    // Mini rotary knob
                    Canvas(modifier = Modifier.size(14.dp)) {
                        val stroke = 2.dp.toPx()
                        drawArc(
                            color = palette.bgSurfaceHover,
                            startAngle = 135f,
                            sweepAngle = 270f,
                            useCenter = false,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = palette.accentSynth,
                            startAngle = 135f,
                            sweepAngle = 195f,
                            useCenter = false,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                    }
                    Spacer(Modifier.width(StudioTokens.SpaceXs))
                    Text(
                        text = if (isZh) "波表" else "Synth",
                        color = palette.textPrimary,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
                }
                LiquidGlassBox(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    shape = clipShape,
                    cornerRadiusDp = StudioTokens.RadiusSm,
                    backdrop = paneBackdrop,
                    tintColor = paneCanvasFillColor,
                    blurRadiusDp = clampedPaneBlurDp,
                    refractionDp = 2.dp,
                    dispersionDp = 0.25.dp,
                    strokeWidth = StudioTokens.BorderHairline,
                    borderColor = palette.gridSubLine
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 3.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1.35f)
                                .fillMaxHeight()
                                .clip(xsShape)
                                .background(palette.accentPrimary.copy(alpha = 0.24f))
                                .border(StudioTokens.BorderHairline, palette.accentPrimary.copy(alpha = 0.72f), xsShape)
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 3.dp)) {
                                val h = size.height
                                val w = size.width
                                val bars = listOf(
                                    Triple(0.02f, 0.26f, 0.72f),
                                    Triple(0.32f, 0.20f, 0.42f),
                                    Triple(0.56f, 0.24f, 0.22f),
                                    Triple(0.82f, 0.16f, 0.56f)
                                )
                                bars.forEach { (sx, bw, sy) ->
                                    drawRoundRect(
                                        color = palette.accentPrimary,
                                        topLeft = Offset(sx * w, sy * h),
                                        size = Size((bw * w).coerceAtLeast(3f), 3.dp.toPx()),
                                        cornerRadius = CornerRadius(2f, 2f)
                                    )
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .weight(0.65f)
                                .fillMaxHeight()
                                .clip(xsShape)
                                .background(palette.accentSecondary.copy(alpha = 0.22f))
                                .border(StudioTokens.BorderHairline, palette.accentSecondary.copy(alpha = 0.70f), xsShape)
                        )
                    }
                    // Playhead line
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 52.dp)
                            .width(1.2.dp)
                            .fillMaxHeight()
                            .background(palette.playheadLine)
                    )
                }
            }

            // Track 2: Vocal Header (with mini switch) + Audio Waveform Clip
            Row(
                modifier = Modifier.fillMaxWidth().height(26.dp),
                horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceXs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidGlassBox(
                    modifier = Modifier
                        .width(76.dp)
                        .fillMaxHeight(),
                    shape = clipShape,
                    cornerRadiusDp = StudioTokens.RadiusSm,
                    backdrop = paneBackdrop,
                    tintColor = paneFillColor,
                    blurRadiusDp = clampedPaneBlurDp,
                    refractionDp = 2.dp,
                    dispersionDp = 0.25.dp,
                    strokeWidth = StudioTokens.BorderHairline,
                    borderColor = palette.glassBorder
                ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.width(3.dp).fillMaxHeight().background(palette.accentVocal))
                    Spacer(Modifier.width(StudioTokens.SpaceXs))
                    Box(
                        modifier = Modifier
                            .size(width = 16.dp, height = 9.dp)
                            .clip(CircleShape)
                            .background(palette.accentPrimary)
                            .padding(1.5.dp),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(palette.onAccent))
                    }
                    Spacer(Modifier.width(StudioTokens.SpaceXs))
                    Text(
                        text = if (isZh) "人声" else "Vocal",
                        color = palette.textPrimary,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
                }
                LiquidGlassBox(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    shape = clipShape,
                    cornerRadiusDp = StudioTokens.RadiusSm,
                    backdrop = paneBackdrop,
                    tintColor = paneCanvasFillColor,
                    blurRadiusDp = clampedPaneBlurDp,
                    refractionDp = 2.dp,
                    dispersionDp = 0.25.dp,
                    strokeWidth = StudioTokens.BorderHairline,
                    borderColor = palette.gridSubLine
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 3.dp, vertical = 2.dp)
                            .clip(xsShape)
                            .background(palette.accentVocal.copy(alpha = 0.16f))
                            .border(StudioTokens.BorderHairline, palette.accentVocal.copy(alpha = 0.65f), xsShape)
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 2.dp)) {
                            val midY = size.height / 2f
                            val steps = 42
                            val path = Path()
                            for (i in 0..steps) {
                                val t = i.toFloat() / steps
                                val env = sin(t * Math.PI).toFloat()
                                val amp = (0.18f + 0.72f * abs(sin(t * 21.0) * cos(t * 6.5)).toFloat()) * env
                                val x = t * size.width
                                val y = midY - amp * (midY * 0.88f)
                                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            for (i in steps downTo 0) {
                                val t = i.toFloat() / steps
                                val env = sin(t * Math.PI).toFloat()
                                val amp = (0.18f + 0.72f * abs(sin(t * 21.0) * cos(t * 6.5)).toFloat()) * env
                                val x = t * size.width
                                val y = midY + amp * (midY * 0.88f)
                                path.lineTo(x, y)
                            }
                            path.close()
                            drawPath(
                                path = path,
                                brush = Brush.horizontalGradient(
                                    listOf(
                                        palette.accentVocal.copy(alpha = 0.68f),
                                        palette.accentSecondary.copy(alpha = 0.62f),
                                        palette.accentPrimary.copy(alpha = 0.65f)
                                    )
                                )
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 52.dp)
                            .width(1.2.dp)
                            .fillMaxHeight()
                            .background(palette.playheadLine)
                    )
                }
            }
            }
            }

            // Floating optical Liquid Glass capsule sibling overlay (zero recursion!)
            // Overlaps MIDI notes, vertical playhead/grid, and vocal waveform so users immediately
            // observe real Gaussian blur, SDF bezel lens refraction, RGB dispersion, and Fresnel rim.
            val floatShape = RoundedCornerShape(previewRadius(15.dp))
            LiquidGlassBox(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(top = 14.dp, end = 10.dp)
                    .height(28.dp)
                    .shadow(
                        elevation = if (palette.isLight) 4.dp else 10.dp,
                        shape = floatShape,
                        ambientColor = Color.Black.copy(alpha = 0.30f)
                    ),
                shape = floatShape,
                cornerRadiusDp = 15.dp,
                backdrop = previewBackdrop,
                tintColor = palette.bgElevated.copy(alpha = palette.liquidGlassTintAlpha(isFloatingCapsule = true)),
                blurRadiusDp = 18.dp,
                refractionDp = 7.dp,
                dispersionDp = 1.0.dp,
                strokeWidth = StudioTokens.BorderSubtle,
                borderColor = palette.glassBorder
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(horizontal = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(palette.accentPlay),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = palette.onAccent,
                            modifier = Modifier.size(11.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(palette.accentArm)
                    )
                    Text(
                        text = if (isZh) "液态玻璃" else "Liquid Glass",
                        color = palette.textPrimary,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Text(
                        text = "${(palette.glassOpacity * 100f).roundToInt()}%",
                        color = palette.accentPrimary,
                        fontSize = 8.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }

        // Semantic color tag strip (live updates with accent saturation / tone)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceXs)
        ) {
            Text(
                text = semanticTitle,
                color = palette.textMuted,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(end = 2.dp)
            )
            val tags = listOf(
                (if (isZh) "人声" else "Vocal") to palette.accentVocal,
                (if (isZh) "合成" else "Synth") to palette.accentSynth,
                "FX" to palette.accentFx,
                "CLAP" to palette.accentPluginClap,
                "AAP" to palette.accentPluginAap,
                "LAN" to palette.accentLanBridge,
                "AI" to palette.accentNeural,
                (if (isZh) "收藏" else "Fav") to palette.accentFavorite
            )
            tags.forEach { (label, color) ->
                Row(
                    modifier = Modifier
                        .clip(pillShape)
                        .background(color.copy(alpha = 0.14f))
                        .border(StudioTokens.BorderHairline, color.copy(alpha = 0.42f), pillShape)
                        .padding(horizontal = StudioTokens.SpaceSm, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Box(modifier = Modifier.size(5.dp).clip(CircleShape).background(color))
                    Text(
                        text = label,
                        color = color,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
        }
    }
    }
}
