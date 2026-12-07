package com.irideswave.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.model.AudioProcessAlgorithm
import com.irideswave.model.AudioProcessTask
import com.irideswave.model.AudioToMidiAlgorithm
import com.irideswave.model.AudioToVocalPitchAlgorithm
import com.irideswave.model.InstalledRecognitionModel
import com.irideswave.model.RecognitionAlgorithmInfo
import com.irideswave.model.RecognitionModelCatalog
import com.irideswave.model.RecognitionModelCategory
import com.irideswave.model.RecognitionModelKind
import com.irideswave.model.VocalLyricsAlgorithm

sealed interface PendingAudioConvertRequest {
    val clipKeys: Set<Pair<Int, String>>

    data class ToMidi(override val clipKeys: Set<Pair<Int, String>>) : PendingAudioConvertRequest
    data class ToVocal(override val clipKeys: Set<Pair<Int, String>>) : PendingAudioConvertRequest
    data class ProcessAudio(override val clipKeys: Set<Pair<Int, String>>) : PendingAudioConvertRequest
}

/**
 * Algorithm picker dialog shown before Audio-to-MIDI, Audio-to-Vocal, or Audio Process
 * (Denoise / De-reverb / Vocal Extraction).
 */
@Composable
fun AudioConvertDialog(
    request: PendingAudioConvertRequest,
    isZh: Boolean,
    installedModels: List<InstalledRecognitionModel>,
    cloudAiConfigured: Boolean,
    defaultAutoLyrics: Boolean,
    onOpenRecognitionHub: (RecognitionModelCategory?) -> Unit,
    onStartMidiConvert: (AudioToMidiAlgorithm) -> Unit,
    onStartVocalConvert: (AudioToVocalPitchAlgorithm, VocalLyricsAlgorithm) -> Unit,
    onStartAudioProcess: (AudioProcessAlgorithm) -> Unit = {},
    onDismiss: () -> Unit
) {
    val p = LocalStudioPalette.current
    val s = LocalStrings.current
    val installedKinds = remember(installedModels) { installedModels.map { it.kind }.toSet() }

    var selectedMidiAlgo by remember(request, installedKinds) {
        mutableStateOf(
            when {
                RecognitionModelKind.MIDI_BASIC_PITCH in installedKinds -> AudioToMidiAlgorithm.ONNX_BASIC_PITCH
                RecognitionModelKind.PITCH_SWIFT_F0 in installedKinds -> AudioToMidiAlgorithm.ONNX_SWIFT_F0
                RecognitionModelKind.PITCH_FCPE in installedKinds -> AudioToMidiAlgorithm.ONNX_FCPE
                RecognitionModelKind.PITCH_PESTO in installedKinds -> AudioToMidiAlgorithm.ONNX_PESTO
                RecognitionModelKind.PITCH_CREPE_TINY in installedKinds -> AudioToMidiAlgorithm.ONNX_CREPE_TINY
                else -> AudioToMidiAlgorithm.BUILTIN_YIN_VITERBI
            }
        )
    }
    var selectedVocalPitchAlgo by remember(request, installedKinds) {
        mutableStateOf(
            when {
                RecognitionModelKind.PITCH_SWIFT_F0 in installedKinds -> AudioToVocalPitchAlgorithm.ONNX_SWIFT_F0
                RecognitionModelKind.PITCH_FCPE in installedKinds -> AudioToVocalPitchAlgorithm.ONNX_FCPE
                RecognitionModelKind.PITCH_PESTO in installedKinds -> AudioToVocalPitchAlgorithm.ONNX_PESTO
                RecognitionModelKind.PITCH_CREPE_TINY in installedKinds -> AudioToVocalPitchAlgorithm.ONNX_CREPE_TINY
                else -> AudioToVocalPitchAlgorithm.BUILTIN_YIN_VITERBI
            }
        )
    }
    var selectedLyricsAlgo by remember(request, installedKinds, cloudAiConfigured, defaultAutoLyrics) {
        mutableStateOf(
            when {
                !defaultAutoLyrics -> VocalLyricsAlgorithm.NONE
                RecognitionModelKind.LYRICS_SENSEVOICE in installedKinds -> VocalLyricsAlgorithm.LOCAL_SENSEVOICE_ONNX
                RecognitionModelKind.LYRICS_PARAFORMER_ZH in installedKinds -> VocalLyricsAlgorithm.LOCAL_PARAFORMER_ZH_ONNX
                cloudAiConfigured -> VocalLyricsAlgorithm.CLOUD_AI_MULTIMODAL
                else -> VocalLyricsAlgorithm.NONE
            }
        )
    }
    var selectedProcessAlgo by remember(request, installedKinds) {
        mutableStateOf(
            AudioProcessAlgorithm.entries.firstOrNull { it.requiredModelKind in installedKinds }
                ?: AudioProcessAlgorithm.DENOISE_GTCRN
        )
    }

    val accent = when (request) {
        is PendingAudioConvertRequest.ToMidi -> p.accentPrimary
        is PendingAudioConvertRequest.ToVocal -> Color(0xFFD492B4L)
        is PendingAudioConvertRequest.ProcessAudio -> Color(0xFFD4A276L)
    }
    val hubCategory = when (request) {
        is PendingAudioConvertRequest.ToMidi -> RecognitionModelCategory.MIDI
        is PendingAudioConvertRequest.ToVocal -> RecognitionModelCategory.VOCAL_PITCH
        is PendingAudioConvertRequest.ProcessAudio -> RecognitionModelCategory.AUDIO_PROCESS
    }

    fun missingModelHint(kind: RecognitionModelKind?): String {
        if (kind == null) return ""
        val spec = RecognitionModelCatalog.specForKind(kind)
        return if (spec != null) {
            if (isZh) "需先下载 ${spec.titleZh} (${spec.sizeLabel})" else "Download ${spec.titleEn} (${spec.sizeLabel})"
        } else {
            if (isZh) "需先下载本地模型" else "Model download required"
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val shape = StudioRoundedShape(20.dp)
        Column(
            modifier = Modifier
                .widthIn(max = 410.dp)
                .fillMaxWidth(0.88f)
                .heightIn(max = 580.dp)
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
                    Icon(
                        imageVector = when (request) {
                            is PendingAudioConvertRequest.ToMidi -> Icons.Default.MusicNote
                            is PendingAudioConvertRequest.ToVocal -> Icons.Default.RecordVoiceOver
                            is PendingAudioConvertRequest.ProcessAudio -> Icons.Default.AutoFixHigh
                        },
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = when (request) {
                                is PendingAudioConvertRequest.ToMidi ->
                                    if (isZh) "音频转 MIDI · 选择算法" else "Audio to MIDI · Algorithm"
                                is PendingAudioConvertRequest.ToVocal ->
                                    if (isZh) "音频转歌声 · 基频与歌词" else "Audio to Vocal · Pitch & Lyrics"
                                is PendingAudioConvertRequest.ProcessAudio ->
                                    if (isZh) "音频处理 · 去噪 / 去混响 / 提取人声" else "Audio Process · Neural FX"
                            },
                            color = p.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isZh) {
                                "已选 ${request.clipKeys.size} 个片段 · 即时新建轨道并异步填充"
                            } else {
                                "${request.clipKeys.size} clip(s) · Creates track now & fills async"
                            },
                            color = p.textMuted,
                            fontSize = 10.sp
                        )
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, contentDescription = s.close, tint = p.textSecondary, modifier = Modifier.size(16.dp))
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (request) {
                    is PendingAudioConvertRequest.ToMidi -> {
                        AudioToMidiAlgorithm.entries.forEach { algo ->
                            val info = RecognitionModelCatalog.describeMidiAlgorithm(algo)
                            val reqKind = algo.requiredModelKind
                            val ready = reqKind == null || reqKind in installedKinds
                            AlgorithmOptionCard(
                                info = info,
                                isZh = isZh,
                                selected = selectedMidiAlgo == algo,
                                ready = ready,
                                accent = accent,
                                missingHint = missingModelHint(reqKind),
                                onSelect = { selectedMidiAlgo = algo },
                                onDownloadClick = { onOpenRecognitionHub(RecognitionModelCategory.MIDI) }
                            )
                        }
                    }

                    is PendingAudioConvertRequest.ToVocal -> {
                        Text(
                            text = if (isZh) "1. 音高与连音提取引擎" else "1. Pitch & Legato Extraction Engine",
                            color = p.textSecondary,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        AudioToVocalPitchAlgorithm.entries.forEach { algo ->
                            val info = RecognitionModelCatalog.describeVocalPitchAlgorithm(algo)
                            val reqKind = algo.requiredModelKind
                            val ready = reqKind == null || reqKind in installedKinds
                            AlgorithmOptionCard(
                                info = info,
                                isZh = isZh,
                                selected = selectedVocalPitchAlgo == algo,
                                ready = ready,
                                accent = accent,
                                missingHint = missingModelHint(reqKind),
                                onSelect = { selectedVocalPitchAlgo = algo },
                                onDownloadClick = { onOpenRecognitionHub(RecognitionModelCategory.VOCAL_PITCH) }
                            )
                        }

                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (isZh) "2. 歌词自动识别（可选）" else "2. Automatic Lyrics Recognition (Optional)",
                            color = p.textSecondary,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        VocalLyricsAlgorithm.entries.forEach { algo ->
                            val info = RecognitionModelCatalog.describeLyricsAlgorithm(algo)
                            val reqKind = algo.requiredModelKind
                            val ready = when (algo) {
                                VocalLyricsAlgorithm.NONE -> true
                                VocalLyricsAlgorithm.LOCAL_SENSEVOICE_ONNX,
                                VocalLyricsAlgorithm.LOCAL_PARAFORMER_ZH_ONNX -> reqKind in installedKinds
                                VocalLyricsAlgorithm.CLOUD_AI_MULTIMODAL -> cloudAiConfigured
                            }
                            val hint = when (algo) {
                                VocalLyricsAlgorithm.LOCAL_SENSEVOICE_ONNX,
                                VocalLyricsAlgorithm.LOCAL_PARAFORMER_ZH_ONNX -> missingModelHint(reqKind)
                                VocalLyricsAlgorithm.CLOUD_AI_MULTIMODAL ->
                                    if (isZh) "未配置 AI API Key" else "AI API Key not configured"
                                else -> ""
                            }
                            AlgorithmOptionCard(
                                info = info,
                                isZh = isZh,
                                selected = selectedLyricsAlgo == algo,
                                ready = ready,
                                accent = Color(0xFF8AB4A8L),
                                missingHint = hint,
                                onSelect = { selectedLyricsAlgo = algo },
                                onDownloadClick = if (reqKind != null) {
                                    { onOpenRecognitionHub(RecognitionModelCategory.LYRICS) }
                                } else null
                            )
                        }
                    }

                    is PendingAudioConvertRequest.ProcessAudio -> {
                        val groups = listOf(
                            AudioProcessTask.DENOISE to (if (isZh) "降噪净化" else "Denoise"),
                            AudioProcessTask.DEREVERB to (if (isZh) "去除混响" else "De-Reverb"),
                            AudioProcessTask.VOCAL_EXTRACT to (if (isZh) "人声提取" else "Vocal Extraction")
                        )
                        groups.forEach { (task, groupTitle) ->
                            val algos = AudioProcessAlgorithm.entries.filter { it.task == task }
                            if (algos.isNotEmpty()) {
                                Text(
                                    text = groupTitle,
                                    color = p.textSecondary,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                algos.forEach { algo ->
                                    val info = RecognitionModelCatalog.describeAudioProcessAlgorithm(algo)
                                    val ready = algo.requiredModelKind in installedKinds
                                    AlgorithmOptionCard(
                                        info = info,
                                        isZh = isZh,
                                        selected = selectedProcessAlgo == algo,
                                        ready = ready,
                                        accent = accent,
                                        missingHint = missingModelHint(algo.requiredModelKind),
                                        onSelect = { selectedProcessAlgo = algo },
                                        onDownloadClick = { onOpenRecognitionHub(RecognitionModelCategory.AUDIO_PROCESS) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom action bar
            val canStart = when (request) {
                is PendingAudioConvertRequest.ToMidi -> {
                    val req = selectedMidiAlgo.requiredModelKind
                    req == null || req in installedKinds
                }
                is PendingAudioConvertRequest.ToVocal -> {
                    val pitchOk = selectedVocalPitchAlgo.requiredModelKind == null ||
                        selectedVocalPitchAlgo.requiredModelKind in installedKinds
                    val lyricsOk = when (selectedLyricsAlgo) {
                        VocalLyricsAlgorithm.NONE -> true
                        VocalLyricsAlgorithm.LOCAL_SENSEVOICE_ONNX -> RecognitionModelKind.LYRICS_SENSEVOICE in installedKinds
                        VocalLyricsAlgorithm.LOCAL_PARAFORMER_ZH_ONNX -> RecognitionModelKind.LYRICS_PARAFORMER_ZH in installedKinds
                        VocalLyricsAlgorithm.CLOUD_AI_MULTIMODAL -> cloudAiConfigured
                    }
                    pitchOk && lyricsOk
                }
                is PendingAudioConvertRequest.ProcessAudio -> {
                    selectedProcessAlgo.requiredModelKind in installedKinds
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { onOpenRecognitionHub(hubCategory) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null, tint = Color(0xFF8AB4A8L), modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isZh) "管理模型" else "Models",
                        color = Color(0xFF8AB4A8L),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(
                    onClick = onDismiss,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(s.cancel, color = p.textSecondary, fontSize = 11.5.sp)
                }
                Button(
                    onClick = {
                        when (request) {
                            is PendingAudioConvertRequest.ToMidi -> onStartMidiConvert(selectedMidiAlgo)
                            is PendingAudioConvertRequest.ToVocal -> onStartVocalConvert(selectedVocalPitchAlgo, selectedLyricsAlgo)
                            is PendingAudioConvertRequest.ProcessAudio -> onStartAudioProcess(selectedProcessAlgo)
                        }
                    },
                    enabled = canStart,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = Color.White,
                        disabledContainerColor = p.bgSurface,
                        disabledContentColor = p.textMuted
                    ),
                    shape = StudioRoundedShape(11.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = when (request) {
                            is PendingAudioConvertRequest.ProcessAudio -> if (isZh) "开始处理" else "Process"
                            else -> if (isZh) "开始转换" else "Convert"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun AlgorithmOptionCard(
    info: RecognitionAlgorithmInfo,
    isZh: Boolean,
    selected: Boolean,
    ready: Boolean,
    accent: Color,
    missingHint: String,
    onSelect: () -> Unit,
    onDownloadClick: (() -> Unit)?
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(12.dp)
    val borderColor = if (selected) accent.copy(alpha = 0.85f) else p.borderHairline
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.12f) else p.bgPanel)
            .border(if (selected) 1.2.dp else 0.7.dp, borderColor, shape)
            .clickable { onSelect() }
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = info.title(isZh),
                color = if (ready) p.textPrimary else p.textSecondary,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .clip(StudioRoundedShape(5.dp))
                    .background(accent.copy(alpha = 0.14f))
                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
            ) {
                Text(
                    text = info.badge(isZh),
                    color = accent,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (ready && selected) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
            }
        }

        Text(
            text = info.specialty(isZh),
            color = p.textSecondary,
            fontSize = 10.3.sp,
            lineHeight = 14.sp
        )

        if (!ready) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = missingHint,
                    color = p.accentAmber,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (onDownloadClick != null) {
                    Text(
                        text = if (isZh) "去下载 →" else "Download →",
                        color = accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(StudioRoundedShape(5.dp))
                            .clickable { onDownloadClick() }
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}
