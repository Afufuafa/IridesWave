package com.irideswave.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalAnimationSpeed
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioMotion
import com.irideswave.model.AiApiConfig
import com.irideswave.model.AiAskQuestion
import com.irideswave.model.AiAttachmentKind
import com.irideswave.model.AiMediaAttachment
import com.irideswave.model.AiSkillModel
import com.irideswave.model.AiThinkingMode
import com.irideswave.model.AiUsageStats
import com.irideswave.model.AppLanguage
import com.irideswave.model.DawAiAction
import com.irideswave.model.DawAiPlan
import com.irideswave.model.DawProjectModel
import com.irideswave.model.DefaultAiSkills
import com.irideswave.model.OpenUtauBuiltinVoicebanks
import com.irideswave.model.OpenUtauVoicebank
import com.irideswave.model.PluginNoteKeys
import com.irideswave.model.ProviderBalanceInfo
import com.irideswave.model.VocalBackendKind
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class IridesPlanVersion(
    val id: Long = System.nanoTime(),
    val timestampMs: Long = System.currentTimeMillis(),
    val providerName: String = "",
    val modelId: String = "",
    val thinkingText: String = "",
    val rawText: String = "",
    val plan: DawAiPlan? = null,
    val error: String? = null,
    val usage: AiUsageStats = AiUsageStats(),
    val isApplied: Boolean = false,
    val preApplySnapshot: DawProjectModel? = null
)

data class AiCopilotMessage(
    val id: Long = System.nanoTime(),
    val isUser: Boolean,
    val timestampMs: Long = System.currentTimeMillis(),
    val text: String,
    val audioAttachedSec: Double? = null,
    val attachmentLabels: List<String> = emptyList(),
    val versions: List<IridesPlanVersion> = emptyList(),
    val activeVersionIndex: Int = 0
) {
    val activeVersion: IridesPlanVersion?
        get() = versions.getOrNull(activeVersionIndex) ?: versions.lastOrNull()
}

data class IridesStreamingState(
    val targetMessageId: Long? = null, // null = new assistant message; non-null = regenerating new version on existing message
    val modelId: String = "",
    val thinkingText: String = "",
    val contentText: String = "",
    val approxOutputTokens: Int = 0,
    val elapsedMs: Long = 0L,
    val tokensPerSec: Double = 0.0
)

private data class QuickPromptItem(
    val label: String,
    val icon: ImageVector,
    val isAdvisory: Boolean,
    val prompt: String
)

private data class AiActionPresentation(
    val categoryLabel: String,
    val icon: ImageVector,
    val tintKey: Int, // 0 = primary, 1 = secondary, 2 = play/sage, 3 = amber, 4 = arm/warn
    val summary: String
)

/**
 * Docked Right-Sidebar Irides Arrangement Assistant (side-by-side next to ArrangementView, zero floating scrim!):
 *  - DSH-inspired live Chain-of-Thought (Thinking) stream box + live token speed (tok/s) + Stop button.
 *  - Git-style multi-version Regenerate: each regeneration appends a selectable version (< 1 / 2 >).
 *  - Idempotent Apply (locks once applied to prevent duplicate tracks) + 1-tap Revert / Branch Checkout.
 *  - Timestamps, token counts, estimated turn/session cost, provider balance/quota badge & Economy/Balanced/Deep mode.
 */
@Composable
fun IridesAssistantPanel(
    language: AppLanguage,
    aiConfig: AiApiConfig,
    activeTrackName: String,
    activeClipName: String?,
    messages: List<AiCopilotMessage>,
    streaming: IridesStreamingState?,
    balanceInfo: ProviderBalanceInfo?,
    balanceLoading: Boolean,
    pendingAttachments: List<AiMediaAttachment> = emptyList(),
    attachmentBusy: Boolean = false,
    isDictating: Boolean = false,
    isHumRecording: Boolean = false,
    humRecordSeconds: Int = 0,
    dictatedTextEvent: Pair<Long, String>? = null,
    canUndo: Boolean,
    onSelectModel: (providerId: String, modelId: String) -> Unit,
    onCycleThinkingMode: (AiThinkingMode) -> Unit,
    onToggleAudioInput: (Boolean) -> Unit,
    onRefreshBalance: () -> Unit,
    onPickAttachmentFile: () -> Unit = {},
    onAuditionCurrentPatch: () -> Unit = {},
    onRemoveAttachment: (Long) -> Unit = {},
    onStartDictation: () -> Unit = {},
    onStopDictation: () -> Unit = {},
    onStartHumRecording: () -> Unit = {},
    onStopHumRecording: () -> Unit = {},
    onSendPrompt: (String) -> Unit,
    onStopGenerating: () -> Unit,
    onRegenerate: (messageId: Long) -> Unit,
    onSelectVersion: (messageId: Long, versionIndex: Int) -> Unit,
    onApplyVersion: (messageId: Long, versionId: Long) -> Unit,
    onRevertVersion: (messageId: Long, versionId: Long) -> Unit,
    onCopyError: (String) -> Unit,
    onUndo: () -> Unit,
    onClearChat: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onClose: () -> Unit,
    aiSkills: List<AiSkillModel> = DefaultAiSkills.presets,
    enabledSkillIds: Set<String> = emptySet(),
    onToggleSkill: (String) -> Unit = {},
    onSaveCustomSkill: (AiSkillModel) -> Unit = {},
    onDeleteCustomSkill: (String) -> Unit = {},
    onSubmitQuestionAnswers: (String) -> Unit = {},
    availableVoicebanks: List<OpenUtauVoicebank> = emptyList(),
    selectedVocalVoicebankId: String? = null,
    onSelectVocalVoicebank: (String?) -> Unit = {},
    pluginNotes: Map<String, String> = emptyMap(),
    liveContextBadge: String = "",
    liveContextDetails: List<String> = emptyList(),
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    val density = LocalDensity.current
    val isZh = language == AppLanguage.ZH_CN
    var promptText by remember { mutableStateOf("") }
    var showModelPicker by remember { mutableStateOf(false) }
    var showLiveContext by remember { mutableStateOf(false) }
    var showVoiceBar by remember { mutableStateOf(false) }
    var showSkillManager by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val isBusy = streaming != null

    LaunchedEffect(dictatedTextEvent?.first) {
        val text = dictatedTextEvent?.second?.trim().orEmpty()
        if (text.isNotEmpty()) {
            promptText = if (promptText.isBlank()) text else "$promptText $text"
        }
    }

    LaunchedEffect(messages.size, streaming != null) {
        val targetIdx = messages.size + (if (streaming != null) 1 else 0) - 1
        if (targetIdx >= 0) {
            listState.animateScrollToItem(targetIdx)
        }
    }

    // Aggregate session tokens & cost across all generated versions
    val sessionTotals = remember(messages) {
        var totalTok = 0
        var totalUsd = 0.0
        var hasCost = false
        messages.forEach { m ->
            m.versions.forEach { v ->
                totalTok += v.usage.totalTokens
                v.usage.costUsd?.let {
                    totalUsd += it
                    hasCost = true
                }
            }
        }
        Triple(totalTok, totalUsd, hasCost)
    }

    val quickPrompts = remember(language, activeTrackName, activeClipName) {
        val clipFocusZh = activeClipName?.let { "选中片段「$it」" } ?: "当前选中片段"
        val clipFocusEn = activeClipName?.let { "selected clip '$it'" } ?: "the selected clip"
        if (language == AppLanguage.ZH_CN) {
            listOf(
                QuickPromptItem(
                    label = s.aiQuickAudit,
                    icon = Icons.Default.Analytics,
                    isAdvisory = true,
                    prompt = "请全面诊断当前工程：分析各轨编配分工、和声进行、调式冲突、音量平衡与动态余量以及段落推进，按优先级给出具体可落地的改进建议。仅做诊断与建议，不要改动或覆盖任何片段（actions: []）。"
                ),
                QuickPromptItem(
                    label = s.aiQuickMixAdvice,
                    icon = Icons.Default.Tune,
                    isAdvisory = true,
                    prompt = "请评估当前音轨($activeTrackName)与整体混音的电平、声像分布、EQ/效果器链及动态余量，指出潜在频段遮蔽或增益问题，并给出针对性的技术微调建议（先解释原因，必要时再提供可选微调步骤）。"
                ),
                QuickPromptItem(
                    label = s.aiQuickHarmonyReview,
                    icon = Icons.Default.MusicNote,
                    isAdvisory = true,
                    prompt = "请结合当前调式与上下文，审视${clipFocusZh}的和弦与旋律线条，提出 2–3 种不同色彩的声部排列或和声进行方向并说明各自音乐效果，由我决定取舍（先不直接改写片段，actions: []）。"
                ),
                QuickPromptItem(
                    label = s.aiQuickTechPolish,
                    icon = Icons.Default.AutoFixHigh,
                    isAdvisory = false,
                    prompt = "请对${clipFocusZh}做精细技术润色：使用低 Token 变换工具清理碎音、修正明显调外错音、微调时值/连奏与力度呼吸感或人声分句，尽量保留我原有的旋律与律动意图。"
                ),
                QuickPromptItem(
                    label = s.aiQuickSketchRef,
                    icon = Icons.Default.Lightbulb,
                    isAdvisory = false,
                    prompt = "请结合当前工程氛围与调式，草拟一段 4 小节、便于我自由改写或弃用的局部动机/伴奏参考草稿，并简要说明设计思路。"
                )
            )
        } else {
            listOf(
                QuickPromptItem(
                    label = s.aiQuickAudit,
                    icon = Icons.Default.Analytics,
                    isAdvisory = true,
                    prompt = "Audit the current project: analyze track roles, harmony, scale clashes, gain staging, balance, and arrangement flow. Give concrete prioritized advice WITHOUT overwriting or modifying any clips (actions: [])."
                ),
                QuickPromptItem(
                    label = s.aiQuickMixAdvice,
                    icon = Icons.Default.Tune,
                    isAdvisory = true,
                    prompt = "Review levels, panning, EQ/FX chain, and headroom for the active track ($activeTrackName) and overall mix, highlight masking or balance issues, and suggest targeted technical tweaks with rationale."
                ),
                QuickPromptItem(
                    label = s.aiQuickHarmonyReview,
                    icon = Icons.Default.MusicNote,
                    isAdvisory = true,
                    prompt = "Examine the chords and melody of $clipFocusEn in context of the current scale and tracks, and propose 2–3 voicing or progression directions explaining why each works so I can choose (advice first, actions: [])."
                ),
                QuickPromptItem(
                    label = s.aiQuickTechPolish,
                    icon = Icons.Default.AutoFixHigh,
                    isAdvisory = false,
                    prompt = "Surgically polish $clipFocusEn using low-token transform tools: clean stray glitches, fix obvious out-of-scale errors, and refine timing, legato, velocity feel, or vocal phrasing while preserving my original musical intent."
                ),
                QuickPromptItem(
                    label = s.aiQuickSketchRef,
                    icon = Icons.Default.Lightbulb,
                    isAdvisory = false,
                    prompt = "Draft a small, editable 4-bar reference motif or accompaniment idea matching the current key and vibe for me to tweak, build on, or discard, and briefly explain the idea."
                )
            )
        }
    }

    val activeProvider = aiConfig.activeProvider
    val activeModelLabel = aiConfig.resolvedModelId.ifBlank { "-" }
    val panelShape = RoundedCornerShape(18.dp)

    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(panelShape)
            .background(p.bgPanel)
            .glassBorder(panelShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // 1. Header Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Brush.linearGradient(listOf(p.accentPrimary, p.accentSecondary))),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = p.onAccent, modifier = Modifier.size(14.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = s.aiTitle,
                    color = p.textPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = activeTrackName + (activeClipName?.let { " / $it" } ?: ""),
                    color = p.textMuted,
                    fontSize = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (canUndo) {
                IconToolButton(width = 24.dp, height = 24.dp, onClick = onUndo) { fg ->
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = s.aiUndoLast, tint = fg, modifier = Modifier.size(14.dp))
                }
            }
            if (messages.isNotEmpty() && !isBusy) {
                IconToolButton(width = 24.dp, height = 24.dp, onClick = onClearChat) { fg ->
                    Icon(Icons.Default.DeleteSweep, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
                }
            }
            IconToolButton(width = 24.dp, height = 24.dp, onClick = onOpenAiSettings) { fg ->
                Icon(Icons.Default.Settings, contentDescription = s.settings, tint = fg, modifier = Modifier.size(14.dp))
            }
            IconToolButton(width = 24.dp, height = 24.dp, onClick = onClose) { fg ->
                Icon(Icons.Default.Close, contentDescription = s.close, tint = fg, modifier = Modifier.size(14.dp))
            }
        }

        // 2. Model Switcher + Thinking Mode (Token Saver) Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(9.dp))
                        .background(p.bgSurface)
                        .clickable { showModelPicker = !showModelPicker }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (aiConfig.isConfigured) p.accentPlay else p.accentAmber)
                    )
                    Text(
                        text = "${activeProvider?.displayName ?: "-"} · $activeModelLabel",
                        color = p.textPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        if (showModelPicker) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = s.modelsPickerTitle,
                        tint = p.textSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                }

                // Floating Grouped Model Picker Popover anchored directly beneath the Model Switcher
                val modelPickerVisibleState = remember { MutableTransitionState(false) }
                modelPickerVisibleState.targetState = showModelPicker
                if (modelPickerVisibleState.currentState || modelPickerVisibleState.targetState) {
                    val popupShape = RoundedCornerShape(16.dp)
                    Popup(
                        alignment = Alignment.TopStart,
                        offset = IntOffset(0, with(density) { 34.dp.roundToPx() }),
                        onDismissRequest = { showModelPicker = false },
                        properties = PopupProperties(focusable = true)
                    ) {
                        androidx.compose.animation.AnimatedVisibility(
                            visibleState = modelPickerVisibleState,
                            enter = StudioMotion.topAnchoredPopoverEnter(animSpeed),
                            exit = StudioMotion.topAnchoredPopoverExit(animSpeed)
                        ) {
                            Column(
                                modifier = Modifier
                                    .padding(top = 4.dp, start = 2.dp, end = 12.dp, bottom = 14.dp)
                                    .widthIn(min = 240.dp, max = 340.dp)
                                    .heightIn(max = 340.dp)
                                    .shadow(20.dp, popupShape, ambientColor = Color.Black, spotColor = Color.Black)
                                    .clip(popupShape)
                                    .background(p.bgElevated.copy(alpha = 0.97f))
                                    .glassBorder(popupShape)
                                    .verticalScroll(rememberScrollState())
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                aiConfig.providers.forEach { prov ->
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(5.dp)
                                                    .clip(CircleShape)
                                                    .background(if (prov.isReady) p.accentPlay else p.accentAmber.copy(alpha = 0.7f))
                                            )
                                            Text(
                                                text = "${prov.displayName} (${prov.protocol.shortBadge})",
                                                color = p.textMuted,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            prov.models.forEach { mId ->
                                                val sel = aiConfig.activeProviderId == prov.id && aiConfig.resolvedModelId == mId
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(7.dp))
                                                        .background(if (sel) p.accentPrimary else p.bgSurface)
                                                        .clickable {
                                                            onSelectModel(prov.id, mId)
                                                            showModelPicker = false
                                                        }
                                                        .padding(horizontal = 7.dp, vertical = 3.dp)
                                                ) {
                                                    Text(
                                                        text = mId,
                                                        color = if (sel) p.onAccent else p.textPrimary,
                                                        fontFamily = FontFamily.Monospace,
                                                        fontSize = 9.sp,
                                                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(p.accentPrimary.copy(alpha = 0.14f))
                                        .clickable {
                                            showModelPicker = false
                                            onOpenAiSettings()
                                        }
                                        .padding(vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(Icons.Default.Tune, null, tint = p.accentPrimary, modifier = Modifier.size(12.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(s.aiOpenSettingsBtn, color = p.accentPrimary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }

            // 1-Tap Thinking Budget Mode Pill (Eco / Balanced / Deep -> prevents runaway thinking costs!)
            val modeLabel = when (aiConfig.thinkingMode) {
                AiThinkingMode.ECONOMY -> s.iridesModeEconomy
                AiThinkingMode.BALANCED -> s.iridesModeBalanced
                AiThinkingMode.DEEP -> s.iridesModeDeep
            }
            val modeColor = when (aiConfig.thinkingMode) {
                AiThinkingMode.ECONOMY -> p.accentPlay
                AiThinkingMode.BALANCED -> p.accentPrimary
                AiThinkingMode.DEEP -> p.accentSecondary
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(modeColor.copy(alpha = 0.16f))
                    .clickable {
                        val next = when (aiConfig.thinkingMode) {
                            AiThinkingMode.ECONOMY -> AiThinkingMode.BALANCED
                            AiThinkingMode.BALANCED -> AiThinkingMode.DEEP
                            AiThinkingMode.DEEP -> AiThinkingMode.ECONOMY
                        }
                        onCycleThinkingMode(next)
                    }
                    .padding(horizontal = 7.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(Icons.Default.Bolt, null, tint = modeColor, modifier = Modifier.size(11.dp))
                Text(modeLabel, color = modeColor, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
            }

            // 1-Tap Multimodal Audio Listen Toggle Pill
            val audioOn = aiConfig.enableAudioInput
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (audioOn) p.accentSecondary.copy(alpha = 0.22f) else p.bgSurface)
                    .clickable { onToggleAudioInput(!audioOn) }
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    Icons.Default.Headphones,
                    contentDescription = s.iridesAudioPill,
                    tint = if (audioOn) p.accentSecondary else p.textMuted,
                    modifier = Modifier.size(11.dp)
                )
                Text(
                    text = s.iridesAudioPill,
                    color = if (audioOn) p.accentSecondary else p.textMuted,
                    fontSize = 9.sp,
                    fontWeight = if (audioOn) FontWeight.SemiBold else FontWeight.Normal
                )
            }
        }

        // 2b. DSH-Style Live Studio Context Peek Strip (Transparently shows what AI currently observes)
        val contextSummaryLine = liveContextBadge.trim().ifBlank {
            activeTrackName + (activeClipName?.let { " · $it" } ?: "")
        }
        val effectiveContextDetails = remember(
            liveContextDetails,
            activeTrackName,
            activeClipName,
            aiConfig.thinkingMode,
            aiConfig.enableAudioInput,
            isZh
        ) {
            if (liveContextDetails.isNotEmpty()) {
                liveContextDetails
            } else {
                buildList {
                    add(
                        if (isZh) "当前焦点：$activeTrackName" + (activeClipName?.let { " / $it" } ?: "")
                        else "Focus: $activeTrackName" + (activeClipName?.let { " / $it" } ?: "")
                    )
                    add(
                        if (isZh) "思考预算：${aiConfig.thinkingMode.name} · 多模态听音频：${if (aiConfig.enableAudioInput) "开启" else "关闭"}"
                        else "Reasoning: ${aiConfig.thinkingMode.name} · Audio Listen: ${if (aiConfig.enableAudioInput) "On" else "Off"}"
                    )
                }
            }
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val stripShape = RoundedCornerShape(9.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(stripShape)
                    .background(if (showLiveContext) p.accentPlay.copy(alpha = 0.11f) else p.bgCanvas.copy(alpha = 0.78f))
                    .border(
                        width = 0.6.dp,
                        color = if (showLiveContext) p.accentPlay.copy(alpha = 0.40f) else p.borderHairline,
                        shape = stripShape
                    )
                    .clickable { showLiveContext = !showLiveContext }
                    .padding(horizontal = 8.dp, vertical = 4.5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(p.accentPlay)
                )
                Icon(
                    imageVector = Icons.Default.Visibility,
                    contentDescription = s.aiLiveContextTitle,
                    tint = p.accentPlay,
                    modifier = Modifier.size(11.5.dp)
                )
                Text(
                    text = contextSummaryLine,
                    color = p.textPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (effectiveContextDetails.isNotEmpty()) {
                    Text(
                        text = "${effectiveContextDetails.size}",
                        color = p.accentPlay,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(p.accentPlay.copy(alpha = 0.14f))
                            .padding(horizontal = 4.5.dp, vertical = 0.5.dp)
                    )
                }
                Icon(
                    imageVector = if (showLiveContext) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = p.textMuted,
                    modifier = Modifier.size(13.dp)
                )
            }

            AnimatedVisibility(
                visible = showLiveContext,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                val cardShape = RoundedCornerShape(10.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(p.bgCanvas.copy(alpha = 0.92f))
                        .border(0.6.dp, p.accentPlay.copy(alpha = 0.28f), cardShape)
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Visibility,
                            contentDescription = null,
                            tint = p.accentPlay,
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = s.aiLiveContextTitle,
                            color = p.accentPlay,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    effectiveContextDetails.forEach { detailLine ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 4.5.dp)
                                    .size(4.dp)
                                    .clip(CircleShape)
                                    .background(p.accentPlay.copy(alpha = 0.65f))
                            )
                            Text(
                                text = detailLine,
                                color = p.textSecondary,
                                fontSize = 9.sp,
                                lineHeight = 12.5.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // 3. Account Balance / Quota + Session Token & Cost Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(p.bgCanvas.copy(alpha = 0.72f))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val (sessTok, sessUsd, hasCost) = sessionTotals
            val costText = if (hasCost) {
                if (language == AppLanguage.ZH_CN) "≈¥${formatMoney(sessUsd * 7.25)}"
                else "≈$${formatMoney(sessUsd)}"
            } else ""
            Text(
                text = "${s.iridesSessionCost}: ${formatTokCount(sessTok)} tok" + (if (costText.isNotEmpty()) " · $costText" else ""),
                color = p.textMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(p.bgSurface.copy(alpha = 0.8f))
                    .clickable(enabled = !balanceLoading) { onRefreshBalance() }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (balanceLoading) {
                    CircularProgressIndicator(color = p.accentPrimary, strokeWidth = 1.5.dp, modifier = Modifier.size(9.dp))
                } else {
                    Icon(Icons.Default.AccountBalanceWallet, null, tint = p.accentSecondary, modifier = Modifier.size(10.dp))
                }
                Text(
                    text = balanceInfo?.displayText ?: s.iridesBalanceRefresh,
                    color = if (balanceInfo != null) p.accentSecondary else p.textMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Unconfigured Banner
        if (!aiConfig.isConfigured) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.accentAmber.copy(alpha = 0.14f))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(s.aiNotConfiguredHint, color = p.textPrimary, fontSize = 10.5.sp, lineHeight = 14.5.sp)
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(p.accentPrimary)
                        .clickable { onOpenAiSettings() }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Default.Tune, null, tint = p.onAccent, modifier = Modifier.size(13.dp))
                    Text(s.aiOpenSettingsBtn, color = p.onAccent, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Quick Action Chips (Advisor & Technical Assistant Priority)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            quickPrompts.forEach { item ->
                val chipShape = RoundedCornerShape(12.dp)
                val iconTint = if (item.isAdvisory) p.accentPrimary else p.accentSecondary
                Row(
                    modifier = Modifier
                        .height(25.dp)
                        .clip(chipShape)
                        .background(if (item.isAdvisory) p.accentPrimary.copy(alpha = 0.11f) else p.bgSurface)
                        .border(
                            width = 0.6.dp,
                            color = if (item.isAdvisory) p.accentPrimary.copy(alpha = 0.30f) else p.borderHairline,
                            shape = chipShape
                        )
                        .clickable(enabled = !isBusy) { onSendPrompt(item.prompt) }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(item.icon, null, tint = iconTint, modifier = Modifier.size(11.5.dp))
                    Text(
                        text = item.label,
                        color = p.textPrimary,
                        fontSize = 10.sp,
                        fontWeight = if (item.isAdvisory) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }

        // 4. Conversation, Live Streaming CoT & Git-Style Multi-Version Plan Cards
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(p.bgDeepest.copy(alpha = 0.65f))
        ) {
            if (messages.isEmpty() && streaming == null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Editorial Hero Header
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            p.accentPrimary.copy(alpha = 0.22f),
                                            p.accentSecondary.copy(alpha = 0.22f)
                                        )
                                    )
                                )
                                .border(0.75.dp, p.accentPrimary.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = p.accentPrimary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        Text(
                            text = s.aiSubtitle,
                            color = p.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                    }

                    // 3 Concise Human-First Collaboration Pillars
                    val pillarCardShape = RoundedCornerShape(11.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(pillarCardShape)
                            .background(p.bgCanvas.copy(alpha = 0.85f))
                            .glassBorder(pillarCardShape, strokeWidth = 0.55.dp)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        WelcomePillarRow(
                            icon = Icons.Default.Analytics,
                            accent = p.accentPrimary,
                            title = s.aiWelcomePillarAuditTitle,
                            description = s.aiWelcomePillarAuditDesc
                        )
                        HorizontalDivider(color = p.borderHairline, thickness = 0.5.dp)
                        WelcomePillarRow(
                            icon = Icons.Default.Tune,
                            accent = p.accentPlay,
                            title = s.aiWelcomePillarTechTitle,
                            description = s.aiWelcomePillarTechDesc
                        )
                        HorizontalDivider(color = p.borderHairline, thickness = 0.5.dp)
                        WelcomePillarRow(
                            icon = Icons.Default.Lightbulb,
                            accent = p.accentSecondary,
                            title = s.aiWelcomePillarRefTitle,
                            description = s.aiWelcomePillarRefDesc
                        )
                    }

                    // Artistic Autonomy & Creative Integrity Callout
                    val integrityShape = RoundedCornerShape(11.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(integrityShape)
                            .background(p.accentSecondary.copy(alpha = 0.11f))
                            .border(0.75.dp, p.accentSecondary.copy(alpha = 0.34f), integrityShape)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Palette,
                            contentDescription = null,
                            tint = p.accentSecondary,
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .size(14.dp)
                        )
                        Text(
                            text = s.aiAutonomyBanner,
                            color = p.textPrimary,
                            fontSize = 9.5.sp,
                            lineHeight = 14.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Text(
                        text = s.aiPrivacyNote,
                        color = p.textMuted,
                        fontSize = 8.5.sp,
                        lineHeight = 12.5.sp,
                        textAlign = TextAlign.Start,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp)
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(messages, key = { _, m -> m.id }) { _, msg ->
                        if (msg.isUser) {
                            UserMessageBubble(msg)
                        } else {
                            AssistantVersionedBubble(
                                msg = msg,
                                language = language,
                                isBusy = isBusy,
                                isRegeneratingThis = streaming?.targetMessageId == msg.id,
                                onSelectVersion = { idx -> onSelectVersion(msg.id, idx) },
                                onRegenerate = { onRegenerate(msg.id) },
                                onApplyVersion = { verId -> onApplyVersion(msg.id, verId) },
                                onRevertVersion = { verId -> onRevertVersion(msg.id, verId) },
                                onSubmitQuestionAnswers = onSubmitQuestionAnswers,
                                onCopyError = onCopyError
                            )
                        }
                    }

                    if (streaming != null) {
                        item(key = "irides_streaming_live") {
                            LiveStreamingBubble(
                                state = streaming,
                                onStop = onStopGenerating
                            )
                        }
                    }
                }
            }
        }

        // 4b. Pending Attachments Strip (Sheet Music Images / MIDI / Audio / Synth Patch Audition / Hum Recording)
        if (pendingAttachments.isNotEmpty() || attachmentBusy) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (attachmentBusy) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(p.bgSurface)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        CircularProgressIndicator(color = p.accentPrimary, strokeWidth = 1.6.dp, modifier = Modifier.size(10.dp))
                        Text("...", color = p.textMuted, fontSize = 9.5.sp)
                    }
                }
                pendingAttachments.forEach { att ->
                    val attIcon = when (att.kind) {
                        AiAttachmentKind.IMAGE -> Icons.Default.Image
                        AiAttachmentKind.MIDI -> Icons.Default.MusicNote
                        AiAttachmentKind.AUDIO -> Icons.Default.GraphicEq
                        AiAttachmentKind.PATCH_AUDITION -> Icons.Default.Piano
                        AiAttachmentKind.HUM_RECORDING -> Icons.Default.Mic
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(p.accentSecondary.copy(alpha = 0.16f))
                            .padding(horizontal = 7.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(attIcon, null, tint = p.accentSecondary, modifier = Modifier.size(11.dp))
                        Text(
                            text = att.displayName.take(20),
                            color = p.textPrimary,
                            fontSize = 9.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            Icons.Default.Close,
                            contentDescription = null,
                            tint = p.textMuted,
                            modifier = Modifier
                                .size(12.dp)
                                .clickable { onRemoveAttachment(att.id) }
                        )
                    }
                }
            }
        }

        // 4c. Dual-Mode Voice Input Bar (Clearly separates Speech-to-Text vs Sing/Hum Melody Recording!)
        if (showVoiceBar || isDictating || isHumRecording) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.bgCanvas)
                    .glassBorder(RoundedCornerShape(10.dp), strokeWidth = 0.5.dp)
                    .padding(horizontal = 7.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Mode A: Speak-to-Text Dictation
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isDictating) p.accentArm.copy(alpha = 0.22f) else p.bgSurface)
                        .clickable(enabled = !isHumRecording) {
                            if (isDictating) onStopDictation() else onStartDictation()
                        }
                        .padding(horizontal = 7.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        if (isDictating) Icons.Default.Stop else Icons.Default.RecordVoiceOver,
                        contentDescription = null,
                        tint = if (isDictating) p.accentArm else p.accentPrimary,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (isDictating) s.iridesVoiceListening else s.iridesVoiceDictate,
                        color = if (isDictating) p.accentArm else p.textPrimary,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Mode B: Sing / Hum Audio + Local Pitch-to-MIDI Capture
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isHumRecording) p.accentArm.copy(alpha = 0.22f) else p.bgSurface)
                        .clickable(enabled = !isDictating) {
                            if (isHumRecording) onStopHumRecording() else onStartHumRecording()
                        }
                        .padding(horizontal = 7.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        if (isHumRecording) Icons.Default.Stop else Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = if (isHumRecording) p.accentArm else p.accentSecondary,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    val humText = if (isHumRecording) "${s.iridesStopGen} (${humRecordSeconds}s)" else s.iridesVoiceHum
                    Text(
                        text = humText,
                        color = if (isHumRecording) p.accentArm else p.textPrimary,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // 4d. Compact Horizontal AI Voicebank + Skill Chip Bar (Vocal Selector + Built-in/Custom Skills + "+ Skill" Manager)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AiVocalVoicebankSelectorChip(
                    isZh = isZh,
                    availableVoicebanks = availableVoicebanks,
                    selectedVocalVoicebankId = selectedVocalVoicebankId,
                    pluginNotes = pluginNotes,
                    onSelectVocalVoicebank = onSelectVocalVoicebank
                )

                aiSkills.forEach { skill ->
                    val enabled = skill.id in enabledSkillIds
                    val skillName = if (isZh) {
                        skill.nameZh.ifBlank { skill.nameEn }
                    } else {
                        skill.nameEn.ifBlank { skill.nameZh }
                    }
                    val chipShape = RoundedCornerShape(10.dp)
                    Row(
                        modifier = Modifier
                            .height(23.dp)
                            .clip(chipShape)
                            .background(if (enabled) p.accentPrimary else p.bgSurface)
                            .border(
                                width = 0.75.dp,
                                color = if (enabled) p.accentPrimary else p.borderHairline,
                                shape = chipShape
                            )
                            .clickable { onToggleSkill(skill.id) }
                            .padding(horizontal = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = when {
                                enabled -> Icons.Default.Check
                                skill.isBuiltIn -> Icons.Default.AutoAwesome
                                else -> Icons.Default.Tune
                            },
                            contentDescription = null,
                            tint = if (enabled) p.onAccent else p.accentPrimary.copy(alpha = 0.78f),
                            modifier = Modifier.size(10.dp)
                        )
                        Text(
                            text = skillName,
                            color = if (enabled) p.onAccent else p.textSecondary,
                            fontSize = 9.5.sp,
                            fontWeight = if (enabled) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Pinned "+ Skill" chip opening the in-panel AI Skill Manager Dialog
            val addSkillShape = RoundedCornerShape(10.dp)
            Row(
                modifier = Modifier
                    .height(23.dp)
                    .clip(addSkillShape)
                    .background(p.accentSecondary.copy(alpha = 0.16f))
                    .border(0.75.dp, p.accentSecondary.copy(alpha = 0.45f), addSkillShape)
                    .clickable { showSkillManager = true }
                    .padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = null,
                    tint = p.accentSecondary,
                    modifier = Modifier.size(11.dp)
                )
                Text(
                    text = "Skill",
                    color = p.accentSecondary,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }

        // 5. Bottom Prompt Input / Attachments / Voice / Always-Available Interjection / Stop Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(p.bgSurface)
                .glassBorder(RoundedCornerShape(14.dp))
                .padding(start = 6.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconToolButton(width = 24.dp, height = 24.dp, enabled = !isBusy && !attachmentBusy, onClick = onPickAttachmentFile) { fg ->
                Icon(Icons.Default.AttachFile, contentDescription = s.iridesAttachFile, tint = fg, modifier = Modifier.size(14.dp))
            }
            IconToolButton(width = 24.dp, height = 24.dp, enabled = !isBusy && !attachmentBusy, onClick = onAuditionCurrentPatch) { fg ->
                Icon(Icons.Default.Piano, contentDescription = s.iridesAuditionPatch, tint = fg, modifier = Modifier.size(14.dp))
            }
            IconToolButton(
                width = 24.dp,
                height = 24.dp,
                active = showVoiceBar || isDictating || isHumRecording,
                activeColor = if (isDictating || isHumRecording) p.accentArm else p.accentSecondary,
                enabled = !isBusy,
                onClick = { showVoiceBar = !showVoiceBar }
            ) { fg ->
                Icon(Icons.Default.Mic, contentDescription = s.iridesVoiceInput, tint = fg, modifier = Modifier.size(14.dp))
            }

            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (promptText.isEmpty()) {
                    Text(
                        text = if (isBusy) {
                            if (isZh) "生成中，输入内容可直接插话打断..." else "Generating... type to interject..."
                        } else {
                            s.aiPromptHint
                        },
                        color = if (isBusy) p.accentAmber.copy(alpha = 0.85f) else p.textMuted,
                        fontSize = 10.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = promptText,
                    onValueChange = { promptText = it },
                    maxLines = 3,
                    textStyle = TextStyle(color = p.textPrimary, fontSize = 11.5.sp, lineHeight = 15.sp),
                    cursorBrush = SolidColor(if (isBusy) p.accentAmber else p.accentPrimary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (isBusy && promptText.isBlank()) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(p.accentArm)
                        .clickable { onStopGenerating() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Stop, contentDescription = s.iridesStopGen, tint = p.onAccent, modifier = Modifier.size(14.dp))
                }
            } else {
                val isInterjecting = isBusy && promptText.isNotBlank()
                val canSend = promptText.isNotBlank() || (!isBusy && pendingAttachments.isNotEmpty())
                val actionBg = when {
                    isInterjecting -> p.accentAmber
                    canSend -> p.accentPrimary
                    else -> p.bgPanel
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(actionBg)
                        .clickable(enabled = canSend) {
                            val text = promptText.trim()
                            promptText = ""
                            showVoiceBar = false
                            onSendPrompt(text)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        contentDescription = if (isInterjecting) {
                            if (isZh) "插话发送" else "Interject & Send"
                        } else null,
                        tint = if (canSend) p.onAccent else p.textMuted,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }

        // 5b. Subtle Artistic Autonomy Micro-Footer
        Text(
            text = s.aiAutonomyFooter,
            color = p.textMuted.copy(alpha = 0.85f),
            fontSize = 8.5.sp,
            lineHeight = 11.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
        )
    }

    if (showSkillManager) {
        AiSkillManagerDialog(
            language = language,
            skills = aiSkills,
            enabledSkillIds = enabledSkillIds,
            onToggleSkill = onToggleSkill,
            onSaveCustomSkill = onSaveCustomSkill,
            onDeleteCustomSkill = onDeleteCustomSkill,
            onDismiss = { showSkillManager = false }
        )
    }
}

@Composable
private fun WelcomePillarRow(
    icon: ImageVector,
    accent: Color,
    title: String,
    description: String
) {
    val p = LocalStudioPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .padding(top = 1.dp)
                .size(22.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(12.5.dp))
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.5.dp)
        ) {
            Text(
                text = title,
                color = p.textPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 13.sp
            )
            Text(
                text = description,
                color = p.textMuted,
                fontSize = 9.sp,
                lineHeight = 12.5.sp
            )
        }
    }
}

@Composable
private fun DshReasoningDrawer(
    title: String,
    content: String,
    expanded: Boolean,
    isStreaming: Boolean,
    onToggle: () -> Unit
) {
    val p = LocalStudioPalette.current
    val stripeColor = p.accentSecondary.copy(alpha = if (expanded || isStreaming) 0.78f else 0.42f)
    val drawerShape = RoundedCornerShape(8.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(drawerShape)
            .background(p.bgSurface.copy(alpha = 0.56f))
            .drawBehind {
                val barW = 2.5.dp.toPx()
                val inset = 4.dp.toPx()
                drawRoundRect(
                    color = stripeColor,
                    topLeft = Offset(0f, inset),
                    size = Size(barW, (size.height - inset * 2f).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius(barW, barW)
                )
            }
            .padding(start = 9.dp, end = 7.dp, top = 5.5.dp, bottom = 5.5.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggle() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.Psychology,
                    contentDescription = null,
                    tint = p.accentSecondary,
                    modifier = Modifier.size(11.5.dp)
                )
                Text(
                    text = title,
                    color = p.accentSecondary,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isStreaming) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(p.accentPlay)
                    )
                }
            }
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
                tint = p.textMuted,
                modifier = Modifier.size(13.dp)
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Text(
                text = content,
                color = p.textSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                lineHeight = 13.sp,
                modifier = Modifier.padding(top = 1.dp)
            )
        }
    }
}

@Composable
private fun DshActionStepsCard(
    actions: List<DawAiAction>,
    language: AppLanguage,
    versionId: Long
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    var expanded by remember(versionId) { mutableStateOf(actions.size <= 5) }
    val cardShape = RoundedCornerShape(9.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(p.bgSurface.copy(alpha = 0.52f))
            .border(0.55.dp, p.borderHairline, cardShape)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Build,
                    contentDescription = null,
                    tint = p.textSecondary,
                    modifier = Modifier.size(11.dp)
                )
                Text(
                    text = s.aiProposedStepsLabel(actions.size),
                    color = p.textSecondary,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
                tint = p.textMuted,
                modifier = Modifier.size(13.dp)
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                actions.forEach { act ->
                    val pres = presentAiAction(act, isZh)
                    val tintColor = when (pres.tintKey) {
                        0 -> p.accentPrimary
                        1 -> p.accentSecondary
                        2 -> p.accentPlay
                        3 -> p.accentAmber
                        else -> p.accentArm
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .background(p.bgCanvas.copy(alpha = 0.72f))
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(tintColor.copy(alpha = 0.14f))
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = pres.icon,
                                contentDescription = null,
                                tint = tintColor,
                                modifier = Modifier.size(10.dp)
                            )
                            Text(
                                text = pres.categoryLabel,
                                color = tintColor,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                        Text(
                            text = pres.summary,
                            color = p.textPrimary,
                            fontSize = 9.5.sp,
                            lineHeight = 13.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(top = 1.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UserMessageBubble(msg: AiCopilotMessage) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.End
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 290.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(p.accentPrimary.copy(alpha = 0.22f))
                .glassBorder(RoundedCornerShape(12.dp), strokeWidth = 0.5.dp)
                .padding(horizontal = 9.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = msg.text,
                color = p.textPrimary,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
            if (msg.attachmentLabels.isNotEmpty()) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    msg.attachmentLabels.forEach { lbl ->
                        Text(
                            text = lbl,
                            color = p.accentSecondary,
                            fontSize = 8.5.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(p.accentSecondary.copy(alpha = 0.16f))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.align(Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                msg.audioAttachedSec?.let { sec ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(p.accentSecondary.copy(alpha = 0.2f))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(Icons.Default.Headphones, null, tint = p.accentSecondary, modifier = Modifier.size(9.dp))
                        Text(
                            text = s.iridesAudioAttached("${"%.1f".format(sec)}s"),
                            color = p.accentSecondary,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Text(
                    text = formatTimestamp(msg.timestampMs),
                    color = p.textMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 8.5.sp
                )
            }
        }
    }
}

@Composable
private fun LiveStreamingBubble(
    state: IridesStreamingState,
    onStop: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    var thinkingExpanded by remember { mutableStateOf(true) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(p.bgCanvas)
            .glassBorder(RoundedCornerShape(12.dp), strokeWidth = 0.6.dp)
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Live Speed & Elapsed Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CircularProgressIndicator(color = p.accentPrimary, strokeWidth = 1.8.dp, modifier = Modifier.size(12.dp))
            Text(
                text = state.modelId.ifBlank { s.aiSending },
                color = p.accentPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${"%.1f".format(state.tokensPerSec)} tok/s · ${"%.1f".format(state.elapsedMs / 1000.0)}s",
                color = p.accentSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(p.accentArm.copy(alpha = 0.18f))
                    .clickable { onStop() }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(s.iridesStopGen, color = p.accentArm, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Real-time Chain-of-Thought (Reasoning) Drawer — live-expanding while streaming
        if (state.thinkingText.isNotEmpty()) {
            DshReasoningDrawer(
                title = "${s.iridesThinkingLabel} (${state.thinkingText.length} chars)",
                content = state.thinkingText.takeLast(600),
                expanded = thinkingExpanded,
                isStreaming = true,
                onToggle = { thinkingExpanded = !thinkingExpanded }
            )
        }

        // Live Output Preview
        if (state.contentText.isNotEmpty()) {
            Text(
                text = state.contentText.takeLast(320),
                color = p.textMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                lineHeight = 12.sp,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis
            )
        } else if (state.thinkingText.isEmpty()) {
            Text(s.aiSending, color = p.textMuted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun AssistantVersionedBubble(
    msg: AiCopilotMessage,
    language: AppLanguage,
    isBusy: Boolean,
    isRegeneratingThis: Boolean,
    onSelectVersion: (Int) -> Unit,
    onRegenerate: () -> Unit,
    onApplyVersion: (Long) -> Unit,
    onRevertVersion: (Long) -> Unit,
    onSubmitQuestionAnswers: (String) -> Unit,
    onCopyError: (String) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val ver = msg.activeVersion ?: return
    val versionCount = msg.versions.size
    val activeIdx = msg.activeVersionIndex.coerceIn(0, (versionCount - 1).coerceAtLeast(0))
    val anotherVersionApplied = msg.versions.any { it.id != ver.id && it.isApplied }
    var thinkingExpanded by remember(ver.id) { mutableStateOf(false) }

    val bubbleBg = if (ver.error != null) p.accentArm.copy(alpha = 0.14f) else p.bgCanvas

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bubbleBg)
            .glassBorder(RoundedCornerShape(12.dp), strokeWidth = 0.5.dp)
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Card Meta Header: Model + Timestamp + Git Version Switcher (< 1/2 >) + Regenerate
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = ver.modelId.ifBlank { "Irides" },
                color = p.textMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 8.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = formatTimestamp(ver.timestampMs),
                color = p.textMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 8.5.sp
            )
            if (versionCount > 1) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(p.bgSurface)
                        .padding(horizontal = 3.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        Icons.Default.ChevronLeft,
                        contentDescription = null,
                        tint = if (activeIdx > 0) p.textPrimary else p.textMuted.copy(alpha = 0.35f),
                        modifier = Modifier
                            .size(13.dp)
                            .clickable(enabled = activeIdx > 0) { onSelectVersion(activeIdx - 1) }
                    )
                    Text(
                        text = "${activeIdx + 1}/$versionCount",
                        color = p.accentPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Icon(
                        Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = if (activeIdx < versionCount - 1) p.textPrimary else p.textMuted.copy(alpha = 0.35f),
                        modifier = Modifier
                            .size(13.dp)
                            .clickable(enabled = activeIdx < versionCount - 1) { onSelectVersion(activeIdx + 1) }
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(p.bgSurface)
                    .clickable(enabled = !isBusy) { onRegenerate() }
                    .padding(horizontal = 5.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Refresh,
                    contentDescription = s.iridesRegenerate,
                    tint = if (isBusy || isRegeneratingThis) p.textMuted.copy(alpha = 0.4f) else p.textSecondary,
                    modifier = Modifier.size(12.dp)
                )
            }
        }

        // Collapsible Reasoning Drawer (collapsed cleanly once answered)
        if (ver.thinkingText.isNotBlank()) {
            val rInfo = if (ver.usage.reasoningTokens > 0) " · ${ver.usage.reasoningTokens} tok" else " · ${ver.thinkingText.length} chars"
            DshReasoningDrawer(
                title = "${s.iridesThinkingLabel}$rInfo",
                content = ver.thinkingText,
                expanded = thinkingExpanded,
                isStreaming = false,
                onToggle = { thinkingExpanded = !thinkingExpanded }
            )
        }

        // Error or Structured Plan Body
        if (ver.error != null) {
            Text(
                text = ver.error,
                color = p.accentArm,
                fontSize = 10.5.sp,
                lineHeight = 15.sp
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(p.accentArm.copy(alpha = 0.16f))
                    .clickable {
                        val report = "[${ver.providerName}/${ver.modelId}] ${ver.error}" +
                            (if (ver.rawText.isNotBlank()) "\nRaw: ${ver.rawText.take(600)}" else "")
                        onCopyError(report)
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Default.ContentCopy, null, tint = p.accentArm, modifier = Modifier.size(11.dp))
                Text(s.iridesCopyError, color = p.accentArm, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
            }
        } else if (ver.plan != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = ver.plan.summary,
                    color = p.accentPrimary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (ver.plan.actions.isEmpty() && ver.plan.questions.isEmpty()) {
                    Text(
                        text = s.aiAdvisoryOnlyBadge,
                        color = p.accentPlay,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(p.accentPlay.copy(alpha = 0.13f))
                            .padding(horizontal = 5.dp, vertical = 1.5.dp)
                    )
                }
            }
            if (ver.plan.explanation.isNotBlank()) {
                Text(
                    text = ver.plan.explanation,
                    color = p.textPrimary,
                    fontSize = 11.sp,
                    lineHeight = 16.5.sp
                )
            }
            if (ver.plan.questions.isNotEmpty()) {
                AskUserQuestionnaireCard(
                    versionId = ver.id,
                    questions = ver.plan.questions,
                    language = language,
                    onSubmitAnswers = onSubmitQuestionAnswers
                )
            }
            if (ver.plan.actions.isNotEmpty()) {
                DshActionStepsCard(
                    actions = ver.plan.actions,
                    language = language,
                    versionId = ver.id
                )

                // Idempotent Apply + Git-Style Revert / Checkout Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (ver.isApplied) {
                        // Applied indicator + Re-apply button (essential to recover lost edits from AI chat history!)
                        Row(
                            modifier = Modifier
                                .height(30.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(p.accentPlay.copy(alpha = 0.16f))
                                .padding(horizontal = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Default.CheckCircle, null, tint = p.accentPlay, modifier = Modifier.size(12.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(s.aiAppliedBadge, color = p.accentPlay, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(30.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(p.accentPrimary.copy(alpha = 0.18f))
                                .clickable { onApplyVersion(ver.id) }
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Default.Replay, null, tint = p.accentPrimary, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(s.iridesReapplyChange, color = p.accentPrimary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (ver.preApplySnapshot != null) {
                            Row(
                                modifier = Modifier
                                    .height(30.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(p.accentArm.copy(alpha = 0.16f))
                                    .clickable { onRevertVersion(ver.id) }
                                    .padding(horizontal = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Undo, null, tint = p.accentArm, modifier = Modifier.size(13.dp))
                                Text(s.iridesRevertChange, color = p.accentArm, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(30.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(p.accentPrimary)
                                .clickable { onApplyVersion(ver.id) },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                if (anotherVersionApplied) Icons.Default.SwapHoriz else Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = p.onAccent,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (anotherVersionApplied) s.iridesSwitchAndApply else s.aiApplyPlan,
                                color = p.onAccent,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        } else {
            Text(ver.rawText, color = p.textPrimary, fontSize = 10.5.sp, lineHeight = 14.5.sp)
        }

        // Telemetry Footer: Tokens, Cache Hit Rate, Speed (tok/s), Elapsed, Estimated Cost
        if (ver.usage.totalTokens > 0 || ver.usage.elapsedMs > 0) {
            val u = ver.usage
            val prefix = if (u.isEstimated) "~" else ""
            val cacheStr = if (u.cachedTokens > 0 && u.promptTokens > 0) {
                val pct = ((u.cachedTokens * 100.0) / u.promptTokens).toInt().coerceIn(1, 100)
                " ⚡${u.cachedTokens}($pct%)"
            } else ""
            val costStr = if (u.costUsd != null) {
                if (language == AppLanguage.ZH_CN) " · ≈¥${formatMoney(u.costCny ?: (u.costUsd!! * 7.25))}"
                else " · ≈$${formatMoney(u.costUsd!!)}"
            } else ""
            val speedStr = if (u.tokensPerSec > 0.1) " · ${"%.1f".format(u.tokensPerSec)} t/s" else ""
            val timeStr = if (u.elapsedMs > 0) " · ${"%.1f".format(u.elapsedMs / 1000.0)}s" else ""
            Text(
                text = "${prefix}↑${u.promptTokens}$cacheStr ↓${u.completionTokens}$speedStr$timeStr$costStr",
                color = p.textMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 8.5.sp,
                lineHeight = 11.5.sp
            )
        }
    }
}

private fun presentAiAction(act: DawAiAction, isZh: Boolean): AiActionPresentation = when (act) {
    is DawAiAction.ModifyClipNotes -> AiActionPresentation(
        categoryLabel = if (isZh) "调音/润色" else "Polish",
        icon = Icons.Default.AutoFixHigh,
        tintKey = 0,
        summary = buildString {
            append(if (isZh) "精修轨 #${act.trackIndex} 音符" else "Polish notes on Track#${act.trackIndex}")
            if (act.deleteMatching || act.deleteIndices.isNotEmpty()) append(if (isZh) " · 清理碎音" else " · clean")
            if (act.normalizeToScale) append(if (isZh) " · 调内修音" else " · scale-fit")
            act.quantizeBeats?.let { append(if (isZh) " · 量化" else " · quantize") }
            act.transpose?.let { append(" ${if (it >= 0) "+$it" else "$it"}st") }
            if (act.velocitySet != null || act.velocityScale != null || act.velocityOffset != null) {
                append(if (isZh) " · 力度" else " · velocity")
            }
            if (act.humanizeVelocity != null || act.humanizeTimingBeats != null) {
                append(if (isZh) " · 人性化" else " · humanize")
            }
            if (act.legato) append(if (isZh) " · 连奏" else " · legato")
            act.timeScaleFactor?.let { append(if (isZh) " · 时值×${"%.2f".format(it)}" else " · time×${"%.2f".format(it)}") }
            act.setLyrics?.let { append(if (isZh) " · 歌词(${it.size}字)" else " · lyrics(${it.size})") }
        }
    )
    is DawAiAction.UpdateClipOptions -> AiActionPresentation(
        categoryLabel = if (isZh) "片段属性" else "Clip Opts",
        icon = Icons.Default.Edit,
        tintKey = 1,
        summary = (if (isZh) "更新轨 #${act.trackIndex} 片段属性" else "Update clip opts on Track#${act.trackIndex}") +
            (act.clipName?.let { " '$it'" } ?: "") +
            (act.lengthBeats?.let { " (${it.toInt()}b)" } ?: "") +
            (act.clipGain?.let { g ->
                val db = (20.0 * kotlin.math.log10(g.toDouble().coerceAtLeast(0.05)))
                " %+.1fdB".format(db)
            } ?: "") +
            (act.muted?.let { if (it) (if (isZh) " · 静音" else " · mute") else (if (isZh) " · 启用" else " · unmute") } ?: "")
    )
    is DawAiAction.DuplicateClip -> AiActionPresentation(
        categoryLabel = if (isZh) "克隆/分割" else "Clone",
        icon = Icons.Default.ContentCopy,
        tintKey = 0,
        summary = if (isZh) "克隆轨 #${act.trackIndex} 片段 ×${act.count}" else "Duplicate clip ×${act.count} on Track#${act.trackIndex}"
    )
    is DawAiAction.SplitClip -> AiActionPresentation(
        categoryLabel = if (isZh) "克隆/分割" else "Split",
        icon = Icons.Default.ContentCut,
        tintKey = 0,
        summary = if (isZh) "在 ${"%.1f".format(act.splitBeat)} 拍分割轨 #${act.trackIndex} 片段" else "Split clip @${"%.1f".format(act.splitBeat)}b on Track#${act.trackIndex}"
    )
    is DawAiAction.SeekPlayhead -> AiActionPresentation(
        categoryLabel = if (isZh) "播放定位" else "Transport",
        icon = Icons.Default.PlayArrow,
        tintKey = 2,
        summary = if (isZh) "跳转播放头至 ${"%.1f".format(act.beat)} 拍" else "Seek playhead to beat ${"%.1f".format(act.beat)}"
    )
    is DawAiAction.ReplaceClipNotes -> AiActionPresentation(
        categoryLabel = if (isZh) "参考草稿" else "Ref Sketch",
        icon = Icons.Default.MusicNote,
        tintKey = 1,
        summary = if (isZh) "替换轨 #${act.trackIndex} 音符 (${act.notes.size} 音符)" else "Replace Track#${act.trackIndex} (${act.notes.size} notes)"
    )
    is DawAiAction.AppendClipNotes -> AiActionPresentation(
        categoryLabel = if (isZh) "参考草稿" else "Ref Sketch",
        icon = Icons.Default.MusicNote,
        tintKey = 1,
        summary = if (isZh) "向轨 #${act.trackIndex} 追加 +${act.notes.size} 音符" else "Append +${act.notes.size} notes to Track#${act.trackIndex}"
    )
    is DawAiAction.AddMidiClip -> AiActionPresentation(
        categoryLabel = if (isZh) "参考草稿" else "Ref Sketch",
        icon = Icons.Default.Lightbulb,
        tintKey = 1,
        summary = if (isZh) "在轨 #${act.trackIndex} @${act.startBeat.toInt()}b 新建片段「${act.clipName}」(${act.notes.size} 音符)"
        else "New clip '${act.clipName}' @${act.startBeat.toInt()}b on Track#${act.trackIndex} (${act.notes.size} notes)"
    )
    is DawAiAction.CreateMidiTrackWithClip -> AiActionPresentation(
        categoryLabel = if (isZh) "参考草稿" else "Ref Sketch",
        icon = Icons.Default.LibraryMusic,
        tintKey = 1,
        summary = if (isZh) "新建「${act.trackName}」[${act.instrumentKey}] (${act.notes.size} 音符)"
        else "New '${act.trackName}' [${act.instrumentKey}] (${act.notes.size} notes)"
    )
    is DawAiAction.GenerateChords -> {
        val chordList = act.chords.take(6).joinToString("-") + if (act.chords.size > 6) "…" else ""
        val dest = if (act.createNewTrack) {
            if (isZh) "新轨「${act.trackName ?: act.clipName}」[${act.instrumentKey}]" else "New '${act.trackName ?: act.clipName}' [${act.instrumentKey}]"
        } else {
            if (isZh) "轨 #${act.trackIndex}" else "Track#${act.trackIndex}"
        }
        AiActionPresentation(
            categoryLabel = if (isZh) "参考草稿" else "Ref Sketch",
            icon = Icons.Default.Lightbulb,
            tintKey = 1,
            summary = (if (isZh) "和声参考 ($chordList) [${act.texture.name}] → " else "Chords ($chordList) [${act.texture.name}] → ") + dest
        )
    }
    is DawAiAction.GenerateBassline -> {
        val chordList = act.chords.take(6).joinToString("-") + if (act.chords.size > 6) "…" else ""
        val dest = if (act.createNewTrack) {
            if (isZh) "新轨「${act.trackName ?: act.clipName}」[${act.instrumentKey}]" else "New '${act.trackName ?: act.clipName}' [${act.instrumentKey}]"
        } else {
            if (isZh) "轨 #${act.trackIndex}" else "Track#${act.trackIndex}"
        }
        AiActionPresentation(
            categoryLabel = if (isZh) "参考草稿" else "Ref Sketch",
            icon = Icons.Default.Lightbulb,
            tintKey = 1,
            summary = (if (isZh) "贝斯参考 ($chordList) [${act.style.name}] → " else "Bass ($chordList) [${act.style.name}] → ") + dest
        )
    }
    is DawAiAction.GenerateDrumPattern -> {
        val dest = if (act.createNewTrack) {
            if (isZh) "新轨「${act.trackName ?: act.clipName}」[${act.instrumentKey}]" else "New '${act.trackName ?: act.clipName}' [${act.instrumentKey}]"
        } else {
            if (isZh) "轨 #${act.trackIndex}" else "Track#${act.trackIndex}"
        }
        AiActionPresentation(
            categoryLabel = if (isZh) "参考草稿" else "Ref Sketch",
            icon = Icons.Default.Lightbulb,
            tintKey = 1,
            summary = (if (isZh) "鼓组参考 [${act.style.name}] ${act.bars}小节" else "Drums [${act.style.name}] ${act.bars} bars") +
                (if (act.addFillOnLastBar) " +fill" else "") + " → $dest"
        )
    }
    is DawAiAction.SetDeviceParameters -> AiActionPresentation(
        categoryLabel = if (isZh) "混音/效果" else "Mix & FX",
        icon = Icons.Default.Tune,
        tintKey = 2,
        summary = if (isZh) "调校轨 #${act.trackIndex} 槽位 ${act.deviceSlot} (${act.parameters.size} 项参数)"
        else "Tune Track#${act.trackIndex} slot ${act.deviceSlot} (${act.parameters.size} params)"
    )
    is DawAiAction.AddBuiltinFx -> AiActionPresentation(
        categoryLabel = if (isZh) "混音/效果" else "Mix & FX",
        icon = Icons.Default.Equalizer,
        tintKey = 2,
        summary = if (isZh) "在轨 #${act.trackIndex} 加载效果器 '${act.fxKey}'" else "Add FX '${act.fxKey}' on Track#${act.trackIndex}"
    )
    is DawAiAction.ToggleDeviceBypass -> AiActionPresentation(
        categoryLabel = if (isZh) "混音/效果" else "Mix & FX",
        icon = Icons.Default.Tune,
        tintKey = 2,
        summary = if (isZh) "轨 #${act.trackIndex} 槽位 ${act.deviceSlot} ${if (act.bypassed) "旁通" else "启用"}"
        else "Track#${act.trackIndex} slot ${act.deviceSlot} ${if (act.bypassed) "bypass" else "active"}"
    )
    is DawAiAction.SetTrackMixer -> AiActionPresentation(
        categoryLabel = if (isZh) "混音/效果" else "Mix & FX",
        icon = Icons.Default.Equalizer,
        tintKey = 2,
        summary = (if (isZh) "调整轨 #${act.trackIndex} 混音台" else "Mixer Track#${act.trackIndex}") +
            (act.name?.let { " '$it'" } ?: "") +
            (act.volume?.let { " vol=${"%.0f".format(it * 100)}%" } ?: "") +
            (act.pan?.let { " pan=${"%.2f".format(it)}" } ?: "")
    )
    is DawAiAction.SetClipAutomation -> AiActionPresentation(
        categoryLabel = if (isZh) "自动化" else "Automation",
        icon = Icons.Default.Timeline,
        tintKey = 0,
        summary = if (isZh) "绘制 ${act.param.name} 包络 (${act.points.size} 个控制点)"
        else "Draw ${act.param.name} automation (${act.points.size} pts)"
    )
    is DawAiAction.ClearClipAutomation -> AiActionPresentation(
        categoryLabel = if (isZh) "自动化" else "Automation",
        icon = Icons.Default.Timeline,
        tintKey = 3,
        summary = if (isZh) "清空 ${act.param?.name ?: "全部"} 自动化包络" else "Clear ${act.param?.name ?: "ALL"} automation"
    )
    is DawAiAction.SetProjectMeta -> AiActionPresentation(
        categoryLabel = if (isZh) "工程设置" else "Project",
        icon = Icons.Default.Settings,
        tintKey = 2,
        summary = buildString {
            append(if (isZh) "工程参数" else "Project Meta")
            act.projectName?.let { append(" '$it'") }
            act.bpm?.let { append(" ${it.toInt()} BPM") }
            if (act.timeSigNumerator != null) append(" ${act.timeSigNumerator}/${act.timeSigDenominator ?: 4}")
            if (act.loopStartBeat != null || act.loopEndBeat != null || act.loopEnabled != null) {
                append(if (isZh) " [循环区]" else " [loop]")
            }
        }
    )
    is DawAiAction.DeleteClip -> AiActionPresentation(
        categoryLabel = if (isZh) "移除" else "Remove",
        icon = Icons.Default.Delete,
        tintKey = 4,
        summary = if (isZh) "删除轨 #${act.trackIndex} 片段" else "Delete clip on Track#${act.trackIndex}"
    )
    is DawAiAction.DeleteTrack -> AiActionPresentation(
        categoryLabel = if (isZh) "移除" else "Remove",
        icon = Icons.Default.Delete,
        tintKey = 4,
        summary = if (isZh) "删除轨 #${act.trackIndex}" else "Delete Track#${act.trackIndex}"
    )
    is DawAiAction.RemoveDevice -> AiActionPresentation(
        categoryLabel = if (isZh) "移除" else "Remove",
        icon = Icons.Default.Delete,
        tintKey = 4,
        summary = if (isZh) "移除轨 #${act.trackIndex} 槽位 ${act.deviceSlot} 效果器" else "Remove FX on Track#${act.trackIndex} slot ${act.deviceSlot}"
    )
}

private fun presentFallbackAiAction(act: DawAiAction, isZh: Boolean): AiActionPresentation {
    val rawName = act.javaClass.simpleName.ifBlank { "DawAction" }
    val prettyName = rawName.replace(Regex("([a-z0-9])([A-Z])"), "$1 $2")
    val lower = rawName.lowercase(Locale.ROOT)
    val (category, icon, tint) = when {
        "split" in lower || "cut" in lower -> Triple(if (isZh) "克隆/分割" else "Split/Cut", Icons.Default.ContentCut, 0)
        "duplicate" in lower || "clone" in lower || "copy" in lower || "merge" in lower || "move" in lower ->
            Triple(if (isZh) "克隆/分割" else "Clone/Edit", Icons.Default.ContentCopy, 0)
        "playhead" in lower || "seek" in lower || "loop" in lower || "transport" in lower ->
            Triple(if (isZh) "播放定位" else "Transport", Icons.Default.PlayArrow, 2)
        "vocal" in lower || "lyric" in lower || "voice" in lower ->
            Triple(if (isZh) "歌声/人声" else "Vocal", Icons.Default.RecordVoiceOver, 1)
        "humanize" in lower || "polish" in lower || "quantize" in lower || "scale" in lower ->
            Triple(if (isZh) "调音/润色" else "Polish", Icons.Default.AutoFixHigh, 0)
        "fx" in lower || "mix" in lower || "eq" in lower || "device" in lower || "param" in lower || "audio" in lower ->
            Triple(if (isZh) "混音/效果" else "Mix & FX", Icons.Default.Tune, 2)
        "delete" in lower || "remove" in lower || "clear" in lower ->
            Triple(if (isZh) "移除" else "Remove", Icons.Default.Delete, 4)
        else -> Triple(if (isZh) "工程操作" else "Action", Icons.Default.Build, 0)
    }
    val detailHint = act.toString()
        .substringAfter('(', "")
        .substringBeforeLast(')', "")
        .split(',')
        .asSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.endsWith("=null") && !it.endsWith("=[]") && !it.contains('[') }
        .take(3)
        .joinToString(" · ")
        .take(64)
    val summary = if (detailHint.isNotEmpty()) "$prettyName ($detailHint)" else prettyName
    return AiActionPresentation(
        categoryLabel = category,
        icon = icon,
        tintKey = tint,
        summary = summary
    )
}

@Composable
private fun AskUserQuestionnaireCard(
    versionId: Long,
    questions: List<AiAskQuestion>,
    language: AppLanguage,
    onSubmitAnswers: (String) -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    val selectedByQuestion = remember(versionId) { mutableStateMapOf<String, Set<String>>() }
    val customByQuestion = remember(versionId) { mutableStateMapOf<String, String>() }
    var customCardNote by remember(versionId) { mutableStateOf("") }
    var hasSubmitted by remember(versionId) { mutableStateOf(false) }

    val hasAnyInput = selectedByQuestion.values.any { it.isNotEmpty() } ||
        customByQuestion.values.any { it.isNotBlank() } ||
        customCardNote.isNotBlank()

    val cardShape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(p.bgSurface.copy(alpha = 0.86f))
            .border(0.75.dp, p.accentPrimary.copy(alpha = 0.36f), cardShape)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Card Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    Icons.Default.QuestionAnswer,
                    contentDescription = null,
                    tint = p.accentPrimary,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = if (isZh) "请确认你的偏好" else "Quick Clarification",
                    color = p.accentPrimary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            if (hasSubmitted) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(p.accentPlay.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(Icons.Default.CheckCircle, null, tint = p.accentPlay, modifier = Modifier.size(10.dp))
                    Text(
                        text = if (isZh) "已提交" else "Submitted",
                        color = p.accentPlay,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Question blocks
        questions.forEachIndexed { idx, q ->
            val selectedSet = selectedByQuestion[q.id].orEmpty()
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = if (questions.size > 1) "${idx + 1}. ${q.question}" else q.question,
                        color = p.textPrimary,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 14.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (q.options.isNotEmpty()) {
                        Text(
                            text = if (q.multiSelect) {
                                if (isZh) "多选" else "Multi"
                            } else {
                                if (isZh) "单选" else "Single"
                            },
                            color = p.textMuted,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(p.bgCanvas)
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }

                if (q.options.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        q.options.forEach { opt ->
                            val isSelected = opt.label in selectedSet
                            val optShape = RoundedCornerShape(8.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(optShape)
                                    .background(
                                        if (isSelected) p.accentPrimary.copy(alpha = 0.20f)
                                        else p.bgCanvas.copy(alpha = 0.85f)
                                    )
                                    .border(
                                        width = 0.75.dp,
                                        color = if (isSelected) p.accentPrimary else p.borderHairline,
                                        shape = optShape
                                    )
                                    .clickable {
                                        val next = if (q.multiSelect) {
                                            if (isSelected) selectedSet - opt.label else selectedSet + opt.label
                                        } else {
                                            if (isSelected) emptySet() else setOf(opt.label)
                                        }
                                        selectedByQuestion[q.id] = next
                                        hasSubmitted = false
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (q.multiSelect) {
                                        if (isSelected) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank
                                    } else {
                                        if (isSelected) Icons.Default.RadioButtonChecked else Icons.Default.RadioButtonUnchecked
                                    },
                                    contentDescription = null,
                                    tint = if (isSelected) p.accentPrimary else p.textMuted,
                                    modifier = Modifier.size(13.dp)
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(1.dp)
                                ) {
                                    Text(
                                        text = opt.label,
                                        color = if (isSelected) p.accentPrimary else p.textPrimary,
                                        fontSize = 10.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        lineHeight = 13.5.sp
                                    )
                                    if (opt.description.isNotBlank()) {
                                        Text(
                                            text = opt.description,
                                            color = p.textMuted,
                                            fontSize = 9.sp,
                                            lineHeight = 12.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // Open-ended question with no predefined options
                    val qVal = customByQuestion[q.id].orEmpty()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(p.bgCanvas)
                            .border(0.75.dp, p.borderHairline, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        if (qVal.isEmpty()) {
                            Text(
                                text = if (isZh) "请输入你的回答..." else "Type your answer...",
                                color = p.textMuted,
                                fontSize = 9.5.sp
                            )
                        }
                        BasicTextField(
                            value = qVal,
                            onValueChange = {
                                customByQuestion[q.id] = it
                                hasSubmitted = false
                            },
                            maxLines = 3,
                            textStyle = TextStyle(color = p.textPrimary, fontSize = 10.sp, lineHeight = 13.5.sp),
                            cursorBrush = SolidColor(p.accentPrimary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // Per-card custom free-text input field
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(p.bgCanvas)
                .border(0.75.dp, p.borderHairline, RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                Icons.Default.Edit,
                contentDescription = null,
                tint = p.textMuted,
                modifier = Modifier.size(12.dp)
            )
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (customCardNote.isEmpty()) {
                    Text(
                        text = if (isZh) "自定义补充回答（选填）..." else "Custom answer / extra notes (optional)...",
                        color = p.textMuted,
                        fontSize = 9.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = customCardNote,
                    onValueChange = {
                        customCardNote = it
                        hasSubmitted = false
                    },
                    maxLines = 3,
                    textStyle = TextStyle(color = p.textPrimary, fontSize = 10.sp, lineHeight = 13.5.sp),
                    cursorBrush = SolidColor(p.accentPrimary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Submit Choices button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(if (hasAnyInput) p.accentPrimary else p.bgPanel)
                .clickable(enabled = hasAnyInput) {
                    val lines = mutableListOf<String>()
                    questions.forEach { q ->
                        val chosen = selectedByQuestion[q.id].orEmpty().toList()
                        val qCustom = customByQuestion[q.id].orEmpty().trim()
                        val parts = buildList {
                            if (chosen.isNotEmpty()) add(chosen.joinToString(", "))
                            if (qCustom.isNotEmpty()) add(qCustom)
                        }
                        if (parts.isNotEmpty()) {
                            lines += "- ${q.question}: ${parts.joinToString(" | ")}"
                        }
                    }
                    val note = customCardNote.trim()
                    if (note.isNotEmpty()) {
                        lines += if (isZh) "- 补充说明: $note" else "- Additional notes: $note"
                    }
                    if (lines.isNotEmpty()) {
                        val header = if (isZh) "我的选择与确认：" else "My choices:"
                        hasSubmitted = true
                        onSubmitAnswers("$header\n${lines.joinToString("\n")}")
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                if (hasSubmitted) Icons.Default.CheckCircle else Icons.AutoMirrored.Filled.Send,
                contentDescription = null,
                tint = if (hasAnyInput) p.onAccent else p.textMuted,
                modifier = Modifier.size(13.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = if (isZh) {
                    if (hasSubmitted) "已提交 · 重新发送" else "提交选择"
                } else {
                    if (hasSubmitted) "Submitted · Send Again" else "Submit Choices"
                },
                color = if (hasAnyInput) p.onAccent else p.textMuted,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun AiSkillManagerDialog(
    language: AppLanguage,
    skills: List<AiSkillModel>,
    enabledSkillIds: Set<String>,
    onToggleSkill: (String) -> Unit,
    onSaveCustomSkill: (AiSkillModel) -> Unit,
    onDeleteCustomSkill: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN

    var isEditing by remember { mutableStateOf(false) }
    var editingSkillId by remember { mutableStateOf<String?>(null) }
    var draftName by remember { mutableStateOf("") }
    var draftSummary by remember { mutableStateOf("") }
    var draftPrompt by remember { mutableStateOf("") }

    fun openEditor(existing: AiSkillModel? = null, asDuplicate: Boolean = false) {
        editingSkillId = if (existing == null || asDuplicate) null else existing.id
        draftName = when {
            existing == null -> ""
            asDuplicate -> {
                val base = if (isZh) existing.nameZh.ifBlank { existing.nameEn } else existing.nameEn.ifBlank { existing.nameZh }
                if (isZh) "$base (自定义)" else "$base (Custom)"
            }
            else -> if (isZh) existing.nameZh.ifBlank { existing.nameEn } else existing.nameEn.ifBlank { existing.nameZh }
        }
        draftSummary = existing?.let {
            if (isZh) it.summaryZh.ifBlank { it.summaryEn } else it.summaryEn.ifBlank { it.summaryZh }
        }.orEmpty()
        draftPrompt = existing?.prompt.orEmpty()
        isEditing = true
    }

    val customSkills = remember(skills) { skills.filter { !it.isBuiltIn } }
    val builtInSkills = remember(skills) { skills.filter { it.isBuiltIn } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val dialogShape = RoundedCornerShape(20.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 560.dp)
                .heightIn(max = 600.dp)
                .clip(dialogShape)
                .background(p.bgElevated)
                .glassBorder(dialogShape)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                if (isEditing) {
                    IconToolButton(width = 28.dp, height = 28.dp, onClick = { isEditing = false }) { fg ->
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(Brush.linearGradient(listOf(p.accentPrimary, p.accentSecondary))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.AutoAwesome, null, tint = p.onAccent, modifier = Modifier.size(16.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            isEditing && editingSkillId != null -> if (isZh) "编辑自定义 Skill" else "Edit Custom Skill"
                            isEditing -> if (isZh) "新建自定义 Skill" else "New Custom Skill"
                            else -> if (isZh) "AI 技能库 (Skills)" else "AI Skill Manager"
                        },
                        color = p.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isEditing) {
                            if (isZh) "自定义风格与编曲规则，启用后自动注入系统提示词" else "Define reusable style & arrangement rules injected into prompts"
                        } else {
                            if (isZh) "已启用 ${enabledSkillIds.size} 项 · 点按卡片切换激活状态" else "${enabledSkillIds.size} active · tap chips or toggles to enable"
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

            if (isEditing) {
                // Create / Edit Custom Skill Form
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SkillFormField(
                        label = if (isZh) "技能名称 *" else "Skill Name *",
                        placeholder = if (isZh) "例如：赛博朋克合成波 / 古风弦乐" else "e.g. Synthwave 80s / Cinematic Strings",
                        value = draftName,
                        onValueChange = { draftName = it },
                        singleLine = true
                    )
                    SkillFormField(
                        label = if (isZh) "简短说明（选填）" else "Short Summary (optional)",
                        placeholder = if (isZh) "一句话概括该技能的音乐风格或职责" else "One-line summary of this skill's focus",
                        value = draftSummary,
                        onValueChange = { draftSummary = it },
                        singleLine = true
                    )
                    SkillFormField(
                        label = if (isZh) "提示词指令 (Prompt Instructions) *" else "Prompt Instructions *",
                        placeholder = if (isZh) "编写给 Irides 助手的具体指令，如调式偏好、BPM 区间、配器与自动化习惯..." else "Instructions injected into Irides Assistant when enabled...",
                        value = draftPrompt,
                        onValueChange = { draftPrompt = it },
                        singleLine = false,
                        minHeightDp = 110
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.bgSurface)
                            .border(0.75.dp, p.borderHairline, RoundedCornerShape(10.dp))
                            .clickable { isEditing = false },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isZh) "取消" else "Cancel",
                            color = p.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    val canSave = draftName.isNotBlank() && draftPrompt.isNotBlank()
                    Row(
                        modifier = Modifier
                            .weight(1.4f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (canSave) p.accentPrimary else p.bgPanel)
                            .clickable(enabled = canSave) {
                                val trimmedName = draftName.trim()
                                val trimmedSummary = draftSummary.trim()
                                val trimmedPrompt = draftPrompt.trim()
                                val model = AiSkillModel(
                                    id = editingSkillId ?: "custom_skill_${System.currentTimeMillis()}",
                                    nameZh = trimmedName,
                                    nameEn = trimmedName,
                                    summaryZh = trimmedSummary,
                                    summaryEn = trimmedSummary,
                                    prompt = trimmedPrompt,
                                    isBuiltIn = false
                                )
                                onSaveCustomSkill(model)
                                isEditing = false
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.Check, null, tint = if (canSave) p.onAccent else p.textMuted, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (isZh) "保存技能" else "Save Skill",
                            color = if (canSave) p.onAccent else p.textMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else {
                // New Custom Skill CTA
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(p.accentPrimary.copy(alpha = 0.16f))
                        .border(0.75.dp, p.accentPrimary.copy(alpha = 0.45f), RoundedCornerShape(11.dp))
                        .clickable { openEditor(null) }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Default.Add, null, tint = p.accentPrimary, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (isZh) "新建自定义 Skill" else "Create Custom Skill",
                        color = p.accentPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Scrollable Skill List (Custom + Built-in Presets)
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (customSkills.isNotEmpty()) {
                        Text(
                            text = if (isZh) "自定义技能 (${customSkills.size})" else "Custom Skills (${customSkills.size})",
                            color = p.accentSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        customSkills.forEach { skill ->
                            SkillManagerCard(
                                skill = skill,
                                isZh = isZh,
                                isEnabled = skill.id in enabledSkillIds,
                                onToggle = { onToggleSkill(skill.id) },
                                onEdit = { openEditor(skill, asDuplicate = false) },
                                onDuplicate = null,
                                onDelete = { onDeleteCustomSkill(skill.id) }
                            )
                        }
                    }

                    Text(
                        text = if (isZh) "内置预设技能 (${builtInSkills.size})" else "Built-in Preset Skills (${builtInSkills.size})",
                        color = p.textSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                    builtInSkills.forEach { skill ->
                        SkillManagerCard(
                            skill = skill,
                            isZh = isZh,
                            isEnabled = skill.id in enabledSkillIds,
                            onToggle = { onToggleSkill(skill.id) },
                            onEdit = null,
                            onDuplicate = { openEditor(skill, asDuplicate = true) },
                            onDelete = null
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SkillManagerCard(
    skill: AiSkillModel,
    isZh: Boolean,
    isEnabled: Boolean,
    onToggle: () -> Unit,
    onEdit: (() -> Unit)?,
    onDuplicate: (() -> Unit)?,
    onDelete: (() -> Unit)?
) {
    val p = LocalStudioPalette.current
    val name = if (isZh) skill.nameZh.ifBlank { skill.nameEn } else skill.nameEn.ifBlank { skill.nameZh }
    val summary = if (isZh) skill.summaryZh.ifBlank { skill.summaryEn } else skill.summaryEn.ifBlank { skill.summaryZh }
    val shape = RoundedCornerShape(11.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (isEnabled) p.accentPrimary.copy(alpha = 0.12f) else p.bgSurface)
            .border(
                width = 0.75.dp,
                color = if (isEnabled) p.accentPrimary.copy(alpha = 0.55f) else p.borderHairline,
                shape = shape
            )
            .clickable { onToggle() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (isEnabled) p.accentPrimary else p.bgCanvas)
                    .border(0.5.dp, if (isEnabled) p.accentPrimary else p.borderHairline, RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = if (isEnabled) "ON" else "OFF",
                    color = if (isEnabled) p.onAccent else p.textMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = name,
                color = p.textPrimary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (skill.isBuiltIn) {
                    if (isZh) "预设" else "Preset"
                } else {
                    if (isZh) "自定义" else "Custom"
                },
                color = if (skill.isBuiltIn) p.textMuted else p.accentSecondary,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (skill.isBuiltIn) p.bgCanvas else p.accentSecondary.copy(alpha = 0.14f))
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            )
            onDuplicate?.let { dup ->
                IconToolButton(width = 22.dp, height = 22.dp, onClick = dup) { fg ->
                    Icon(Icons.Default.ContentCopy, contentDescription = null, tint = fg, modifier = Modifier.size(12.dp))
                }
            }
            onEdit?.let { edit ->
                IconToolButton(width = 22.dp, height = 22.dp, onClick = edit) { fg ->
                    Icon(Icons.Default.Edit, contentDescription = null, tint = fg, modifier = Modifier.size(12.dp))
                }
            }
            onDelete?.let { del ->
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(p.accentArm.copy(alpha = 0.14f))
                        .clickable { del() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = p.accentArm, modifier = Modifier.size(12.dp))
                }
            }
        }
        if (summary.isNotBlank()) {
            Text(
                text = summary,
                color = p.textSecondary,
                fontSize = 10.sp,
                lineHeight = 13.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (skill.prompt.isNotBlank()) {
            Text(
                text = skill.prompt,
                color = p.textMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 8.5.sp,
                lineHeight = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SkillFormField(
    label: String,
    placeholder: String,
    value: String,
    onValueChange: (String) -> Unit,
    singleLine: Boolean,
    minHeightDp: Int = 34
) {
    val p = LocalStudioPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            color = p.textSecondary,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = minHeightDp.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(p.bgCanvas)
                .border(0.75.dp, p.borderHairline, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = p.textMuted,
                    fontSize = 10.5.sp,
                    lineHeight = 14.sp
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                maxLines = if (singleLine) 1 else 8,
                textStyle = TextStyle(color = p.textPrimary, fontSize = 11.sp, lineHeight = 15.sp),
                cursorBrush = SolidColor(p.accentPrimary),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

private fun OpenUtauVoicebank.isBuiltInVoicebank(): Boolean =
    isBundled || backend == VocalBackendKind.BUILTIN_FORMANT

private fun OpenUtauVoicebank.isPcCloudVoicebank(): Boolean =
    !isBuiltInVoicebank() && rootDir.isEmpty()

private fun OpenUtauVoicebank.shortChipName(): String {
    val trimmed = name.trim()
    val base = if (isBuiltInVoicebank()) {
        trimmed.substringBefore(" · ").trim().ifBlank { trimmed }
    } else {
        trimmed
    }
    return if (isPcCloudVoicebank() && !base.endsWith("PC", ignoreCase = true)) {
        "$base · PC"
    } else {
        base
    }
}

@Composable
private fun AiVocalVoicebankSelectorChip(
    isZh: Boolean,
    availableVoicebanks: List<OpenUtauVoicebank>,
    selectedVocalVoicebankId: String?,
    pluginNotes: Map<String, String>,
    onSelectVocalVoicebank: (String?) -> Unit
) {
    val p = LocalStudioPalette.current
    var menuExpanded by remember { mutableStateOf(false) }

    val resolvedVoicebanks = remember(availableVoicebanks) {
        (if (availableVoicebanks.isNotEmpty()) availableVoicebanks else OpenUtauBuiltinVoicebanks.bundled)
            .distinctBy { it.id }
    }
    val externalVoicebanks = remember(resolvedVoicebanks) {
        resolvedVoicebanks.filter { !it.isBuiltInVoicebank() }
    }
    val builtInVoicebanks = remember(resolvedVoicebanks) {
        resolvedVoicebanks.filter { it.isBuiltInVoicebank() }
    }
    val explicitVoicebank = remember(selectedVocalVoicebankId, resolvedVoicebanks) {
        selectedVocalVoicebankId?.let { id -> resolvedVoicebanks.firstOrNull { it.id == id } }
    }
    val autoPreferredVoicebank = remember(externalVoicebanks) {
        externalVoicebanks.firstOrNull { it.backend == VocalBackendKind.OPENUTAU_DIFFSINGER }
            ?: externalVoicebanks.firstOrNull()
    }

    val chipLabel = when {
        explicitVoicebank != null -> explicitVoicebank.shortChipName()
        autoPreferredVoicebank != null -> if (isZh) {
            "自动 · ${autoPreferredVoicebank.shortChipName()}"
        } else {
            "Auto · ${autoPreferredVoicebank.shortChipName()}"
        }
        else -> if (isZh) "AI 声库" else "AI Voice"
    }
    val isAccentActive = explicitVoicebank != null || autoPreferredVoicebank != null
    val chipAccent = when {
        explicitVoicebank != null && !explicitVoicebank.isBuiltInVoicebank() -> p.accentSecondary
        explicitVoicebank != null -> p.accentPrimary
        autoPreferredVoicebank != null -> p.accentSecondary
        else -> p.textSecondary
    }
    val chipShape = RoundedCornerShape(10.dp)

    Box {
        Row(
            modifier = Modifier
                .height(23.dp)
                .widthIn(max = 156.dp)
                .clip(chipShape)
                .background(if (isAccentActive) chipAccent.copy(alpha = 0.16f) else p.bgSurface)
                .border(
                    width = 0.75.dp,
                    color = if (isAccentActive) chipAccent.copy(alpha = 0.48f) else p.borderHairline,
                    shape = chipShape
                )
                .clickable { menuExpanded = true }
                .padding(start = 7.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = Icons.Default.RecordVoiceOver,
                contentDescription = if (isZh) "AI 人声声库" else "AI Vocal Voicebank",
                tint = if (isAccentActive) chipAccent else p.textSecondary,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = chipLabel,
                color = if (isAccentActive) chipAccent else p.textSecondary,
                fontSize = 9.5.sp,
                fontWeight = if (isAccentActive) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = null,
                tint = if (isAccentActive) chipAccent else p.textMuted,
                modifier = Modifier.size(13.dp)
            )
        }

        StudioDropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            modifier = Modifier
                .widthIn(min = 236.dp, max = 304.dp)
                .heightIn(max = 340.dp)
        ) {
            val autoSelected = explicitVoicebank == null
            DropdownMenuItem(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = if (autoSelected) p.accentPrimary else p.textSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = if (isZh) "自动优先已下载声库" else "Auto (Downloaded First)",
                            color = if (autoSelected) p.accentPrimary else p.textPrimary,
                            fontSize = 11.5.sp,
                            fontWeight = if (autoSelected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (autoPreferredVoicebank != null) {
                                if (isZh) "当前优先：${autoPreferredVoicebank.shortChipName()}"
                                else "Currently: ${autoPreferredVoicebank.shortChipName()}"
                            } else {
                                if (isZh) "暂无已下载声库，使用内置声库"
                                else "Uses built-in when none installed"
                            },
                            color = p.textMuted,
                            fontSize = 9.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                trailingIcon = if (autoSelected) {
                    {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = p.accentPrimary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                } else null,
                onClick = {
                    menuExpanded = false
                    onSelectVocalVoicebank(null)
                }
            )

            if (externalVoicebanks.isNotEmpty()) {
                HorizontalDivider(
                    color = p.borderHairline,
                    modifier = Modifier.padding(vertical = 3.dp)
                )
                Text(
                    text = if (isZh) "已下载 / 电脑云端声库" else "Installed & PC Voicebanks",
                    color = p.textMuted,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
                externalVoicebanks.forEach { vb ->
                    val isSelected = explicitVoicebank?.id == vb.id
                    val isPcCloud = vb.isPcCloudVoicebank()
                    val badgeText = when {
                        isPcCloud -> if (isZh) "PC 云端" else "PC Cloud"
                        vb.backend == VocalBackendKind.OPENUTAU_DIFFSINGER -> "DiffSinger"
                        vb.backend == VocalBackendKind.OPENUTAU_UTAU -> "UTAU"
                        else -> "Vocal"
                    }
                    val badgeColor = when {
                        isPcCloud -> p.accentSecondary
                        vb.backend == VocalBackendKind.OPENUTAU_DIFFSINGER -> p.accentPrimary
                        else -> p.accentPlay
                    }
                    val userNote = pluginNotes[PluginNoteKeys.forVoicebank(vb.id)]
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?: pluginNotes[PluginNoteKeys.forVoicebank(vb.name)]
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }

                    DropdownMenuItem(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = vb.name,
                                        color = if (isSelected) p.accentPrimary else p.textPrimary,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Text(
                                        text = badgeText,
                                        color = badgeColor,
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(badgeColor.copy(alpha = 0.14f))
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                                if (userNote != null) {
                                    Text(
                                        text = userNote,
                                        color = p.textMuted,
                                        fontSize = 9.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        },
                        trailingIcon = if (isSelected) {
                            {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = p.accentPrimary,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        } else null,
                        onClick = {
                            menuExpanded = false
                            onSelectVocalVoicebank(vb.id)
                        }
                    )
                }
            }

            if (builtInVoicebanks.isNotEmpty()) {
                HorizontalDivider(
                    color = p.borderHairline,
                    modifier = Modifier.padding(vertical = 3.dp)
                )
                Text(
                    text = if (isZh) "内置声库" else "Built-in",
                    color = p.textMuted,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
                builtInVoicebanks.forEach { vb ->
                    val isSelected = explicitVoicebank?.id == vb.id
                    val userNote = pluginNotes[PluginNoteKeys.forVoicebank(vb.id)]
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?: pluginNotes[PluginNoteKeys.forVoicebank(vb.name)]
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }

                    DropdownMenuItem(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = vb.name,
                                    color = if (isSelected) p.accentPrimary else p.textPrimary,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (userNote != null) {
                                    Text(
                                        text = userNote,
                                        color = p.textMuted,
                                        fontSize = 9.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        },
                        trailingIcon = if (isSelected) {
                            {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = p.accentPrimary,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        } else null,
                        onClick = {
                            menuExpanded = false
                            onSelectVocalVoicebank(vb.id)
                        }
                    )
                }
            }
        }
    }
}

private fun formatTimestamp(ms: Long): String {
    return runCatching {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ms))
    }.getOrDefault("")
}

private fun formatTokCount(n: Int): String = when {
    n >= 1000 -> "${"%.1f".format(n / 1000.0)}k"
    else -> n.toString()
}

private fun formatMoney(v: Double): String = when {
    v <= 0.0 -> "0"
    v < 0.001 -> "%.5f".format(v)
    v < 0.01 -> "%.4f".format(v)
    v < 0.1 -> "%.3f".format(v)
    else -> "%.2f".format(v)
}
