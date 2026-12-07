package com.irideswave.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.model.AiApiConfig
import com.irideswave.model.LlmApiProtocol
import com.irideswave.model.LlmEndpointResolver
import com.irideswave.model.LlmProviderCatalog
import com.irideswave.model.LlmProviderProfile
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * DSH-inspired Multi-Provider & Model Manager Section for Settings:
 *  - Every provider keeps completely isolated API key, Base URL, protocol, and model list.
 *  - One expanded editor card at a time; switching providers never leaks or overwrites another provider's key.
 *  - Supports Built-in Catalog adoption AND unlimited Custom API / Relay providers (e.g., OneAPI, NewAPI, Ollama).
 *  - Supports live resolved endpoint preview, /models discovery with searchable picker, and full diagnostic connection testing.
 */
@Composable
fun ModelsSettingsSection(
    aiConfig: AiApiConfig,
    onUpdateAiConfig: (AiApiConfig) -> Unit,
    onTestConnection: (suspend (LlmProviderProfile, String) -> Result<String>)?,
    onFetchModels: (suspend (LlmProviderProfile) -> Result<List<String>>)?
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current

    // First-run ergonomics (like DSH): if no provider is ready yet, open the first provider editor automatically!
    var expandedProviderId by remember {
        mutableStateOf(
            if (aiConfig.providers.none { it.isReady }) aiConfig.providers.firstOrNull()?.id else null
        )
    }
    var showAddCard by remember { mutableStateOf(false) }
    var addModeIsCustom by remember { mutableStateOf(false) }

    fun updateProvider(updated: LlmProviderProfile) {
        val nextList = aiConfig.providers.map { if (it.id == updated.id) updated else it }
        val nextActiveModel = if (aiConfig.activeProviderId == updated.id) {
            if (aiConfig.activeModelId in updated.models) aiConfig.activeModelId
            else updated.models.firstOrNull() ?: aiConfig.activeModelId
        } else {
            aiConfig.activeModelId
        }
        onUpdateAiConfig(aiConfig.copy(providers = nextList, activeModelId = nextActiveModel))
    }

    fun selectActiveRoute(providerId: String, modelId: String) {
        onUpdateAiConfig(aiConfig.copy(activeProviderId = providerId, activeModelId = modelId))
    }

    fun removeProvider(providerId: String) {
        val remaining = aiConfig.providers.filterNot { it.id == providerId }
        val safeList = remaining.ifEmpty { LlmProviderCatalog.defaultInitialProviders() }
        val nextActiveProv = if (aiConfig.activeProviderId == providerId) safeList.first() else {
            safeList.firstOrNull { it.id == aiConfig.activeProviderId } ?: safeList.first()
        }
        val nextActiveModel = if (aiConfig.activeProviderId == providerId) {
            nextActiveProv.models.firstOrNull().orEmpty()
        } else {
            aiConfig.activeModelId
        }
        if (expandedProviderId == providerId) expandedProviderId = null
        onUpdateAiConfig(
            aiConfig.copy(
                activeProviderId = nextActiveProv.id,
                activeModelId = nextActiveModel,
                providers = safeList
            )
        )
    }

    // 1. Assistant Toggle + Temperature + Privacy Card
    ModelsCard(title = s.aiTitle) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(s.aiTitle, color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Switch(
                checked = aiConfig.enabled,
                onCheckedChange = { onUpdateAiConfig(aiConfig.copy(enabled = it)) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = p.onAccent,
                    checkedTrackColor = p.accentPrimary,
                    uncheckedThumbColor = p.textSecondary,
                    uncheckedTrackColor = p.bgSurface
                )
            )
        }
        StudioCompactSlider(
            icon = Icons.Default.Thermostat,
            label = s.aiTempLabel,
            value = aiConfig.temperature,
            valueRange = 0.0f..1.5f,
            step = 0.05f,
            valueText = "%.2f".format(aiConfig.temperature),
            accentColor = p.accentPrimary,
            defaultValue = 0.70f,
            onValueChange = { raw ->
                val snapped = (raw * 20f).roundToInt() / 20f
                onUpdateAiConfig(aiConfig.copy(temperature = snapped.coerceIn(0f, 1.5f)))
            },
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(s.iridesAutoNameToggle, color = p.textPrimary, fontSize = 11.5.sp, modifier = Modifier.weight(1f).padding(end = 8.dp))
            Switch(
                checked = aiConfig.autoNameProject,
                onCheckedChange = { onUpdateAiConfig(aiConfig.copy(autoNameProject = it)) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = p.onAccent,
                    checkedTrackColor = p.accentPrimary,
                    uncheckedThumbColor = p.textSecondary,
                    uncheckedTrackColor = p.bgSurface
                )
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(s.iridesAudioInputToggle, color = p.textPrimary, fontSize = 11.5.sp, modifier = Modifier.weight(1f).padding(end = 8.dp))
            Switch(
                checked = aiConfig.enableAudioInput,
                onCheckedChange = { onUpdateAiConfig(aiConfig.copy(enableAudioInput = it)) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = p.onAccent,
                    checkedTrackColor = p.accentSecondary,
                    uncheckedThumbColor = p.textSecondary,
                    uncheckedTrackColor = p.bgSurface
                )
            )
        }
        Text(
            text = s.aiPrivacyNote,
            color = p.textMuted,
            fontSize = 10.sp,
            lineHeight = 14.5.sp
        )
    }

    // 2. Provider Rows (Each with isolated key, endpoint, protocol & model catalog)
    ModelsCard(title = s.aiProviderLabel) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            aiConfig.providers.forEach { prov ->
                val isExpanded = expandedProviderId == prov.id
                val isActiveProv = aiConfig.activeProviderId == prov.id
                val shape = StudioRoundedShape(13.dp)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(if (isExpanded) p.bgSurface.copy(alpha = 0.92f) else p.bgSurface.copy(alpha = 0.58f))
                        .glassBorder(
                            shape = shape,
                            strokeWidth = if (isActiveProv) 1.dp else 0.5.dp
                        )
                        .padding(11.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    // Provider Header Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                expandedProviderId = if (isExpanded) null else prov.id
                                showAddCard = false
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Configured / Missing Status Dot (DSH style)
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (prov.isReady) p.accentPlay else p.accentAmber.copy(alpha = 0.72f))
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = prov.displayName,
                                    color = p.textPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(StudioRoundedShape(6.dp))
                                        .background(p.accentSecondary.copy(alpha = 0.16f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = prov.protocol.shortBadge,
                                        color = p.accentSecondary,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                if (isActiveProv) {
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = p.accentPrimary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                            Text(
                                text = (if (prov.isReady) s.modelsConfiguredTag else s.modelsMissingKeyTag) +
                                    " · ${prov.models.size} ${s.aiModelLabel}" +
                                    (if (isActiveProv && aiConfig.resolvedModelId.isNotBlank()) " · ${aiConfig.resolvedModelId}" else ""),
                                color = p.textMuted,
                                fontSize = 9.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (aiConfig.providers.size > 1) {
                            IconToolButton(width = 26.dp, height = 26.dp, onClick = { removeProvider(prov.id) }) { fg ->
                                Icon(Icons.Default.DeleteOutline, contentDescription = s.modelsDeleteProvider, tint = fg, modifier = Modifier.size(15.dp))
                            }
                        }
                        Icon(
                            imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = p.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    // Expanded Isolated Provider Editor Card
                    if (isExpanded) {
                        key(prov.id) {
                            ProviderEditorBody(
                                provider = prov,
                                activeProviderId = aiConfig.activeProviderId,
                                activeModelId = aiConfig.resolvedModelId,
                                onProviderChange = { updateProvider(it) },
                                onSelectActiveModel = { modelId -> selectActiveRoute(prov.id, modelId) },
                                onTestConnection = onTestConnection,
                                onFetchModels = onFetchModels
                            )
                        }
                    }
                }
            }

            // 3. "+ Add Model Provider" Button & Inline DSH-Style Add Card
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(StudioRoundedShape(11.dp))
                    .background(p.accentPrimary.copy(alpha = 0.14f))
                    .clickable {
                        showAddCard = !showAddCard
                        if (showAddCard) expandedProviderId = null
                    }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    if (showAddCard) Icons.Default.Close else Icons.Default.Add,
                    contentDescription = null,
                    tint = p.accentPrimary,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = s.modelsAddProvider,
                    color = p.accentPrimary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (showAddCard) {
                AddProviderCard(
                    existingProviders = aiConfig.providers,
                    isCustomMode = addModeIsCustom,
                    onModeChange = { addModeIsCustom = it },
                    onAdoptCatalogProvider = { template ->
                        val nextProviders = aiConfig.providers + template
                        onUpdateAiConfig(aiConfig.copy(providers = nextProviders))
                        showAddCard = false
                        expandedProviderId = template.id
                    },
                    onCreateCustomProvider = { customProv ->
                        val nextProviders = aiConfig.providers + customProv
                        onUpdateAiConfig(
                            aiConfig.copy(
                                providers = nextProviders,
                                activeProviderId = customProv.id,
                                activeModelId = customProv.models.firstOrNull().orEmpty()
                            )
                        )
                        showAddCard = false
                        expandedProviderId = customProv.id
                    },
                    onFetchModels = onFetchModels
                )
            }
        }
    }
}

@Composable
private fun ProviderEditorBody(
    provider: LlmProviderProfile,
    activeProviderId: String,
    activeModelId: String,
    onProviderChange: (LlmProviderProfile) -> Unit,
    onSelectActiveModel: (String) -> Unit,
    onTestConnection: (suspend (LlmProviderProfile, String) -> Result<String>)?,
    onFetchModels: (suspend (LlmProviderProfile) -> Result<List<String>>)?
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val scope = rememberCoroutineScope()

    var showKey by remember { mutableStateOf(false) }
    var manualModelInput by remember { mutableStateOf("") }
    var testBusy by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    var fetchBusy by remember { mutableStateOf(false) }
    var fetchError by remember { mutableStateOf<String?>(null) }
    var fetchedCandidates by remember { mutableStateOf<List<String>?>(null) }
    var fetchedSelected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var fetchSearch by remember { mutableStateOf("") }

    val previewModel = if (activeProviderId == provider.id && activeModelId.isNotBlank()) {
        activeModelId
    } else {
        provider.models.firstOrNull().orEmpty()
    }
    val resolvedEndpoint = remember(provider.baseUrl, provider.protocol, previewModel) {
        LlmEndpointResolver.resolveRequestUrl(provider.baseUrl, provider.protocol, previewModel)
    }

    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Box(modifier = Modifier.fillMaxWidth().height(0.5.dp).background(p.borderHairline))

        if (provider.isCustom) {
            ModelsTextField(
                label = s.modelsDisplayNameLabel,
                value = provider.displayName,
                placeholder = "My Custom API",
                onValueChange = { onProviderChange(provider.copy(displayName = it)) }
            )
        }

        // API Protocol Selector (4 protocols: OpenAI Completions / Responses / Anthropic / Gemini)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(s.modelsProtocolLabel, color = p.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LlmApiProtocol.entries.forEach { proto ->
                    val sel = provider.protocol == proto
                    Box(
                        modifier = Modifier
                            .clip(StudioRoundedShape(9.dp))
                            .background(if (sel) p.accentPrimary else p.bgPanel)
                            .clickable {
                                testStatus = null
                                onProviderChange(provider.copy(protocol = proto))
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = proto.displayName,
                            color = if (sel) p.onAccent else p.textSecondary,
                            fontSize = 10.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
        }

        // Base URL + Live Resolved Endpoint Preview
        ModelsTextField(
            label = s.aiBaseUrlLabel,
            value = provider.baseUrl,
            placeholder = when (provider.protocol) {
                LlmApiProtocol.ANTHROPIC_MESSAGES -> "https://api.anthropic.com"
                LlmApiProtocol.GOOGLE_GEMINI -> "https://generativelanguage.googleapis.com/v1beta"
                else -> "https://api.example.com/v1"
            },
            onValueChange = {
                testStatus = null
                onProviderChange(provider.copy(baseUrl = it))
            }
        )
        if (resolvedEndpoint.isNotBlank()) {
            Text(
                text = "${s.modelsEndpointPreview}: $resolvedEndpoint",
                color = p.textMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                lineHeight = 12.5.sp
            )
        }

        // Isolated API Key Field
        ModelsTextField(
            label = s.aiApiKeyLabel,
            value = provider.apiKey,
            placeholder = if (provider.requiresApiKey) "sk-..." else "(Optional for local server)",
            isSecret = !showKey,
            trailingIcon = if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
            onTrailingClick = { showKey = !showKey },
            onValueChange = {
                testStatus = null
                onProviderChange(provider.copy(apiKey = it))
            }
        )

        // Model List + Fetch Available Models + Manual Add
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(s.aiModelLabel, color = p.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                Row(
                    modifier = Modifier
                        .clip(StudioRoundedShape(8.dp))
                        .background(p.accentSecondary.copy(alpha = if (fetchBusy) 0.08f else 0.16f))
                        .clickable(enabled = !fetchBusy && onFetchModels != null) {
                            val fetcher = onFetchModels ?: return@clickable
                            fetchBusy = true
                            fetchError = null
                            scope.launch {
                                val res = fetcher(provider)
                                fetchBusy = false
                                res.fold(
                                    onSuccess = { list ->
                                        fetchedCandidates = list
                                        val existing = provider.models.toSet()
                                        fetchedSelected = list.filter { it in existing }.toSet()
                                            .ifEmpty { list.take(5).toSet() }
                                        fetchSearch = ""
                                    },
                                    onFailure = { err ->
                                        fetchError = err.message ?: "Fetch failed"
                                    }
                                )
                            }
                        }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (fetchBusy) {
                        CircularProgressIndicator(color = p.accentSecondary, strokeWidth = 1.8.dp, modifier = Modifier.size(11.dp))
                    } else {
                        Icon(Icons.Default.CloudDownload, null, tint = p.accentSecondary, modifier = Modifier.size(12.dp))
                    }
                    Text(
                        text = if (fetchBusy) s.modelsFetching else s.modelsFetchModels,
                        color = p.accentSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            fetchError?.let { err ->
                Text(err, color = p.accentArm, fontSize = 9.5.sp, lineHeight = 13.sp)
            }

            // Configured model chips (tap to activate, tap × to delete)
            if (provider.models.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    provider.models.forEach { mId ->
                        val isCurrent = activeProviderId == provider.id && activeModelId == mId
                        Row(
                            modifier = Modifier
                                .clip(StudioRoundedShape(9.dp))
                                .background(if (isCurrent) p.accentPrimary else p.bgPanel)
                                .clickable { onSelectActiveModel(mId) }
                                .padding(start = 9.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (isCurrent) {
                                Icon(Icons.Default.Check, null, tint = p.onAccent, modifier = Modifier.size(11.dp))
                            }
                            Text(
                                text = mId,
                                color = if (isCurrent) p.onAccent else p.textPrimary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal
                            )
                            Icon(
                                Icons.Default.Close,
                                contentDescription = null,
                                tint = if (isCurrent) p.onAccent.copy(alpha = 0.8f) else p.textMuted,
                                modifier = Modifier
                                    .size(12.dp)
                                    .clickable {
                                        val nextModels = provider.models.filterNot { it == mId }
                                        onProviderChange(provider.copy(models = nextModels))
                                    }
                            )
                        }
                    }
                }
            }

            // Manual Model ID Quick Add
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    ModelsTextField(
                        label = "",
                        value = manualModelInput,
                        placeholder = s.modelsAddModelHint,
                        onValueChange = { manualModelInput = it }
                    )
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(StudioRoundedShape(9.dp))
                        .background(if (manualModelInput.isNotBlank()) p.accentPrimary else p.bgPanel)
                        .clickable(enabled = manualModelInput.isNotBlank()) {
                            val clean = manualModelInput.trim()
                            if (clean.isNotEmpty() && clean !in provider.models) {
                                onProviderChange(provider.copy(models = provider.models + clean))
                                onSelectActiveModel(clean)
                            }
                            manualModelInput = ""
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = null,
                        tint = if (manualModelInput.isNotBlank()) p.onAccent else p.textMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // Inline Searchable Fetched Models Checklist (DSH "Choose models")
            val candidates = fetchedCandidates
            if (candidates != null) {
                FetchedModelsChecklist(
                    candidates = candidates,
                    selected = fetchedSelected,
                    searchQuery = fetchSearch,
                    onSearchChange = { fetchSearch = it },
                    onToggle = { id ->
                        fetchedSelected = if (id in fetchedSelected) fetchedSelected - id else fetchedSelected + id
                    },
                    onApply = {
                        val merged = (fetchedSelected.toList() + provider.models.filter { it !in candidates }).distinct()
                        if (merged.isNotEmpty()) {
                            onProviderChange(provider.copy(models = merged))
                            if (activeProviderId == provider.id && activeModelId !in merged) {
                                onSelectActiveModel(merged.first())
                            }
                        }
                        fetchedCandidates = null
                    },
                    onCancel = { fetchedCandidates = null }
                )
            }
        }

        // Test Connection Row with Full Diagnostic Readout
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(StudioRoundedShape(10.dp))
                        .background(p.accentPrimary.copy(alpha = if (testBusy) 0.08f else 0.16f))
                        .clickable(enabled = !testBusy && onTestConnection != null) {
                            val tester = onTestConnection ?: return@clickable
                            testBusy = true
                            testStatus = null
                            scope.launch {
                                val res = tester(provider, previewModel)
                                testBusy = false
                                testStatus = res.fold(
                                    onSuccess = {
                                        if (previewModel.isNotBlank()) onSelectActiveModel(previewModel)
                                        true to "${s.aiTestSuccess}: $it"
                                    },
                                    onFailure = { false to (it.message ?: "Connection failed") }
                                )
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (testBusy) {
                        CircularProgressIndicator(color = p.accentPrimary, strokeWidth = 2.dp, modifier = Modifier.size(13.dp))
                    } else {
                        Icon(Icons.Default.WifiTethering, null, tint = p.accentPrimary, modifier = Modifier.size(14.dp))
                    }
                    Text(
                        text = if (testBusy) s.aiTestingConn else s.aiTestConn,
                        color = p.accentPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (previewModel.isNotBlank()) {
                    Text(
                        text = previewModel,
                        color = p.textMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            testStatus?.let { (ok, msg) ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(StudioRoundedShape(9.dp))
                        .background((if (ok) p.accentPlay else p.accentArm).copy(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = msg,
                        color = if (ok) p.accentPlay else p.accentArm,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        lineHeight = 14.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun AddProviderCard(
    existingProviders: List<LlmProviderProfile>,
    isCustomMode: Boolean,
    onModeChange: (Boolean) -> Unit,
    onAdoptCatalogProvider: (LlmProviderProfile) -> Unit,
    onCreateCustomProvider: (LlmProviderProfile) -> Unit,
    onFetchModels: (suspend (LlmProviderProfile) -> Result<List<String>>)?
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val scope = rememberCoroutineScope()

    var customName by remember { mutableStateOf("") }
    var customProtocol by remember { mutableStateOf(LlmApiProtocol.OPENAI_COMPLETIONS) }
    var customBaseUrl by remember { mutableStateOf("") }
    var customApiKey by remember { mutableStateOf("") }
    var customShowKey by remember { mutableStateOf(false) }
    var customModelInput by remember { mutableStateOf("") }
    var customModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var fetchBusy by remember { mutableStateOf(false) }
    var fetchErr by remember { mutableStateOf<String?>(null) }
    var fetchedList by remember { mutableStateOf<List<String>?>(null) }
    var fetchedChecked by remember { mutableStateOf<Set<String>>(emptySet()) }
    var fetchSearch by remember { mutableStateOf("") }

    val existingIds = remember(existingProviders) { existingProviders.map { it.id }.toSet() }
    val dormantTemplates = remember(existingIds) {
        LlmProviderCatalog.builtInTemplates.filter { it.id !in existingIds }
    }

    val shape = StudioRoundedShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.bgElevated.copy(alpha = 0.94f))
            .glassBorder(shape, strokeWidth = 0.8.dp)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // DSH Mode Switch: Built-in Catalog vs Custom API / Relay
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(StudioRoundedShape(9.dp))
                    .background(if (!isCustomMode) p.accentPrimary else p.bgSurface)
                    .clickable { onModeChange(false) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = s.modelsAddCatalog,
                    color = if (!isCustomMode) p.onAccent else p.textSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(StudioRoundedShape(9.dp))
                    .background(if (isCustomMode) p.accentPrimary else p.bgSurface)
                    .clickable { onModeChange(true) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = s.modelsAddCustom,
                    color = if (isCustomMode) p.onAccent else p.textSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (!isCustomMode) {
            if (dormantTemplates.isEmpty()) {
                Text(s.modelsCatalogExhausted, color = p.textMuted, fontSize = 11.sp)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    dormantTemplates.forEach { tpl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(StudioRoundedShape(10.dp))
                                .background(p.bgSurface)
                                .clickable { onAdoptCatalogProvider(tpl) }
                                .padding(horizontal = 11.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(tpl.displayName, color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                Text(tpl.baseUrl, color = p.textMuted, fontFamily = FontFamily.Monospace, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(tpl.protocol.shortBadge, color = p.accentSecondary, fontSize = 9.5.sp, fontFamily = FontFamily.Monospace)
                                Icon(Icons.Default.AddCircleOutline, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        } else {
            // Custom Model API / Relay Form (OpenAI-compatible, OneAPI, NewAPI, Self-Hosted)
            ModelsTextField(
                label = s.modelsDisplayNameLabel,
                value = customName,
                placeholder = "My Custom API",
                onValueChange = { customName = it }
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(s.modelsProtocolLabel, color = p.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LlmApiProtocol.entries.forEach { proto ->
                        val sel = customProtocol == proto
                        Box(
                            modifier = Modifier
                                .clip(StudioRoundedShape(9.dp))
                                .background(if (sel) p.accentPrimary else p.bgSurface)
                                .clickable { customProtocol = proto }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = proto.displayName,
                                color = if (sel) p.onAccent else p.textSecondary,
                                fontSize = 10.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            }
            ModelsTextField(
                label = s.aiBaseUrlLabel,
                value = customBaseUrl,
                placeholder = when (customProtocol) {
                    LlmApiProtocol.ANTHROPIC_MESSAGES -> "https://api.example.com"
                    LlmApiProtocol.GOOGLE_GEMINI -> "https://api.example.com/v1beta"
                    else -> "https://api.example.com/v1"
                },
                onValueChange = { customBaseUrl = it }
            )
            val resolved = remember(customBaseUrl, customProtocol, customModels, customModelInput) {
                val sampleModel = customModels.firstOrNull() ?: customModelInput.trim().ifBlank { "gpt-4.1-mini" }
                LlmEndpointResolver.resolveRequestUrl(customBaseUrl, customProtocol, sampleModel)
            }
            if (resolved.isNotBlank()) {
                Text(
                    text = "${s.modelsEndpointPreview}: $resolved",
                    color = p.textMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    lineHeight = 12.5.sp
                )
            }
            ModelsTextField(
                label = s.aiApiKeyLabel,
                value = customApiKey,
                placeholder = "sk-...",
                isSecret = !customShowKey,
                trailingIcon = if (customShowKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                onTrailingClick = { customShowKey = !customShowKey },
                onValueChange = { customApiKey = it }
            )

            // Fetch models directly while creating custom provider (DSH single-pass flow!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("${s.aiModelLabel} (${customModels.size})", color = p.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                Row(
                    modifier = Modifier
                        .clip(StudioRoundedShape(8.dp))
                        .background(p.accentSecondary.copy(alpha = if (fetchBusy) 0.08f else 0.16f))
                        .clickable(enabled = !fetchBusy && customBaseUrl.isNotBlank() && onFetchModels != null) {
                            val fetcher = onFetchModels ?: return@clickable
                            fetchBusy = true
                            fetchErr = null
                            val probeProfile = LlmProviderProfile(
                                id = "draft",
                                displayName = customName.ifBlank { "Custom" },
                                protocol = customProtocol,
                                baseUrl = customBaseUrl,
                                apiKey = customApiKey,
                                isCustom = true
                            )
                            scope.launch {
                                val res = fetcher(probeProfile)
                                fetchBusy = false
                                res.fold(
                                    onSuccess = { list ->
                                        fetchedList = list
                                        fetchedChecked = list.take(5).toSet()
                                        fetchSearch = ""
                                    },
                                    onFailure = { fetchErr = it.message ?: "Fetch failed" }
                                )
                            }
                        }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (fetchBusy) {
                        CircularProgressIndicator(color = p.accentSecondary, strokeWidth = 1.8.dp, modifier = Modifier.size(11.dp))
                    } else {
                        Icon(Icons.Default.CloudDownload, null, tint = p.accentSecondary, modifier = Modifier.size(12.dp))
                    }
                    Text(if (fetchBusy) s.modelsFetching else s.modelsFetchModels, color = p.accentSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            fetchErr?.let { Text(it, color = p.accentArm, fontSize = 9.5.sp) }

            val fList = fetchedList
            if (fList != null) {
                FetchedModelsChecklist(
                    candidates = fList,
                    selected = fetchedChecked,
                    searchQuery = fetchSearch,
                    onSearchChange = { fetchSearch = it },
                    onToggle = { id ->
                        fetchedChecked = if (id in fetchedChecked) fetchedChecked - id else fetchedChecked + id
                    },
                    onApply = {
                        customModels = (customModels + fetchedChecked.toList()).distinct()
                        fetchedList = null
                    },
                    onCancel = { fetchedList = null }
                )
            }

            if (customModels.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    customModels.forEach { mId ->
                        Row(
                            modifier = Modifier
                                .clip(StudioRoundedShape(8.dp))
                                .background(p.bgSurface)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(mId, color = p.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                            Icon(
                                Icons.Default.Close,
                                null,
                                tint = p.textMuted,
                                modifier = Modifier
                                    .size(12.dp)
                                    .clickable { customModels = customModels.filterNot { it == mId } }
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    ModelsTextField(
                        label = "",
                        value = customModelInput,
                        placeholder = s.modelsAddModelHint,
                        onValueChange = { customModelInput = it }
                    )
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(StudioRoundedShape(9.dp))
                        .background(if (customModelInput.isNotBlank()) p.accentSecondary else p.bgSurface)
                        .clickable(enabled = customModelInput.isNotBlank()) {
                            val clean = customModelInput.trim()
                            if (clean.isNotEmpty() && clean !in customModels) {
                                customModels = customModels + clean
                            }
                            customModelInput = ""
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Add, null, tint = if (customModelInput.isNotBlank()) p.onAccent else p.textMuted, modifier = Modifier.size(16.dp))
                }
            }

            val finalModels = remember(customModels, customModelInput) {
                val extra = customModelInput.trim().takeIf { it.isNotEmpty() }
                (if (extra != null) customModels + extra else customModels).distinct()
            }
            val canCreate = customBaseUrl.isNotBlank() && finalModels.isNotEmpty()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(StudioRoundedShape(10.dp))
                    .background(if (canCreate) p.accentPrimary else p.bgSurface)
                    .clickable(enabled = canCreate) {
                        val disp = customName.trim().ifBlank {
                            LlmEndpointResolver.normalizeBaseUrl(customBaseUrl)
                                .removePrefix("https://")
                                .removePrefix("http://")
                                .substringBefore('/')
                                .take(24)
                                .ifBlank { "Custom API" }
                        }
                        val slug = disp.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "custom" }
                        val uniqueId = "custom-$slug-${System.currentTimeMillis() % 10000}"
                        onCreateCustomProvider(
                            LlmProviderProfile(
                                id = uniqueId,
                                displayName = disp,
                                protocol = customProtocol,
                                baseUrl = customBaseUrl.trim(),
                                apiKey = customApiKey,
                                models = finalModels,
                                isCustom = true,
                                requiresApiKey = customApiKey.isNotBlank()
                            )
                        )
                    }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = s.modelsCreateProvider,
                    color = if (canCreate) p.onAccent else p.textMuted,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun FetchedModelsChecklist(
    candidates: List<String>,
    selected: Set<String>,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onToggle: (String) -> Unit,
    onApply: () -> Unit,
    onCancel: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val filtered = remember(candidates, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) candidates else candidates.filter { it.lowercase().contains(q) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(StudioRoundedShape(11.dp))
            .background(p.bgCanvas)
            .glassBorder(StudioRoundedShape(11.dp), strokeWidth = 0.6.dp)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("${s.modelsSelectModel} (${selected.size}/${candidates.size})", color = p.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Icon(Icons.Default.Close, null, tint = p.textMuted, modifier = Modifier.size(15.dp).clickable { onCancel() })
        }
        ModelsTextField(label = "", value = searchQuery, placeholder = s.modelsSearchHint, onValueChange = onSearchChange)

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            filtered.take(24).forEach { id ->
                val checked = id in selected
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(StudioRoundedShape(8.dp))
                        .background(if (checked) p.accentPrimary.copy(alpha = 0.14f) else p.bgSurface.copy(alpha = 0.6f))
                        .clickable { onToggle(id) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(
                        if (checked) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                        contentDescription = null,
                        tint = if (checked) p.accentPrimary else p.textMuted,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = id,
                        color = p.textPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (filtered.size > 24) {
                Text("… +${filtered.size - 24} (filter by search)", color = p.textMuted, fontSize = 9.5.sp)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(StudioRoundedShape(9.dp))
                .background(if (selected.isNotEmpty()) p.accentPrimary else p.bgSurface)
                .clickable(enabled = selected.isNotEmpty()) { onApply() }
                .padding(vertical = 7.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(s.modelsApplySelection, color = if (selected.isNotEmpty()) p.onAccent else p.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ModelsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.bgPanel)
            .glassBorder(shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title, color = p.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        content()
    }
}

@Composable
private fun ModelsTextField(
    label: String,
    value: String,
    placeholder: String,
    isSecret: Boolean = false,
    trailingIcon: ImageVector? = null,
    onTrailingClick: (() -> Unit)? = null,
    onValueChange: (String) -> Unit
) {
    val p = LocalStudioPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        if (label.isNotEmpty()) {
            Text(label, color = p.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(StudioRoundedShape(9.dp))
                .background(p.bgCanvas)
                .glassBorder(StudioRoundedShape(9.dp), strokeWidth = 0.5.dp)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(placeholder, color = p.textMuted.copy(alpha = 0.7f), fontFamily = FontFamily.Monospace, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    visualTransformation = if (isSecret) PasswordVisualTransformation() else VisualTransformation.None,
                    textStyle = TextStyle(color = p.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                    cursorBrush = SolidColor(p.accentPrimary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (trailingIcon != null && onTrailingClick != null) {
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    tint = p.textSecondary,
                    modifier = Modifier
                        .size(15.dp)
                        .clickable { onTrailingClick() }
                )
            }
        }
    }
}
