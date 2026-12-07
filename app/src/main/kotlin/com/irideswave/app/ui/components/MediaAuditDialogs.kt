package com.irideswave.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.irideswave.app.storage.PublicAudioReference
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import java.io.File

/**
 * State model for public-audio deletion audit when one or more projects still reference the file(s).
 */
data class PendingPublicAudioDeleteAudit(
    val files: List<File>,
    val references: List<PublicAudioReference>
)

/**
 * State model for deleting a private sample inside `projects/<name>/samples/`.
 * - `noPublicMatchFound == false` -> Step 1 warning (Cancel / Search public library & relink)
 * - `noPublicMatchFound == true`  -> Step 2 warning (Cancel / Force delete + Delete referencing clips checkbox)
 */
data class PendingPrivateSampleDeleteAudit(
    val relPath: String,
    val displayName: String,
    val clipCount: Int,
    val noPublicMatchFound: Boolean = false
)

@Composable
fun PublicAudioDeleteAuditDialog(
    audit: PendingPublicAudioDeleteAudit,
    isZh: Boolean,
    busy: Boolean,
    onCancel: () -> Unit,
    onPackThenDelete: () -> Unit,
    onForceDelete: () -> Unit
) {
    val p = LocalStudioPalette.current
    val s = LocalStrings.current
    val distinctProjects = remember(audit.references) {
        audit.references.groupBy { it.projectName }.map { (projName, refs) ->
            projName to refs.sumOf { it.clipCount }
        }
    }

    Dialog(
        onDismissRequest = { if (!busy) onCancel() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val shape = StudioRoundedShape(20.dp)
        Column(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .fillMaxWidth(0.88f)
                .clip(shape)
                .background(p.bgElevated)
                .glassBorder(shape)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Warning, contentDescription = null, tint = p.accentAmber, modifier = Modifier.size(20.dp))
                Text(
                    text = if (isZh) "公共音频正在被工程使用" else "Public Audio In Use",
                    color = p.textPrimary,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            val fileSummary = if (audit.files.size == 1) {
                audit.files.first().name
            } else {
                if (isZh) "${audit.files.size} 个公共音频文件" else "${audit.files.size} public audio files"
            }
            Text(
                text = if (isZh) {
                    "「$fileSummary」仍被以下 ${distinctProjects.size} 个工程引用。直接删除会导致对应音频片段失效并提示缺失素材。"
                } else {
                    "'$fileSummary' is still referenced by ${distinctProjects.size} project(s). Deleting it directly will break those audio clips."
                },
                color = p.textSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 140.dp)
                    .clip(StudioRoundedShape(12.dp))
                    .background(p.bgPanel)
                    .border(0.6.dp, p.borderHairline, StudioRoundedShape(12.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                distinctProjects.forEach { (projName, clipCount) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = projName,
                            color = p.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (isZh) "$clipCount 个片段" else "$clipCount clip(s)",
                            color = p.accentAmber,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp
                        )
                    }
                }
            }

            if (busy) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = p.accentPrimary)
                    Text(
                        text = if (isZh) "正在打包素材到受影响的工程…" else "Packing audio into affected projects…",
                        color = p.accentPrimary,
                        fontSize = 12.sp
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Primary safe action: Pack into projects then delete
                Button(
                    onClick = onPackThenDelete,
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = p.accentPrimary, contentColor = Color.White),
                    shape = StudioRoundedShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isZh) "打包到工程中然后删除" else "Pack Into Projects & Delete",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        enabled = !busy,
                        shape = StudioRoundedShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(s.cancel, color = p.textSecondary, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = onForceDelete,
                        enabled = !busy,
                        shape = StudioRoundedShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = if (isZh) "强制删除" else "Force Delete",
                            color = p.accentArm,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PrivateSampleDeleteAuditDialog(
    audit: PendingPrivateSampleDeleteAudit,
    isZh: Boolean,
    searching: Boolean,
    onCancel: () -> Unit,
    onSearchPublicAndRelink: () -> Unit,
    onForceDelete: (deleteReferencingClips: Boolean) -> Unit
) {
    val p = LocalStudioPalette.current
    val s = LocalStrings.current
    var deleteClipsChecked by remember(audit.relPath, audit.noPublicMatchFound) { mutableStateOf(false) }

    Dialog(
        onDismissRequest = { if (!searching) onCancel() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val shape = StudioRoundedShape(20.dp)
        Column(
            modifier = Modifier
                .widthIn(max = 370.dp)
                .fillMaxWidth(0.88f)
                .clip(shape)
                .background(p.bgElevated)
                .glassBorder(shape)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = null,
                    tint = if (audit.noPublicMatchFound) p.accentArm else p.accentAmber,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = if (!audit.noPublicMatchFound) {
                        if (isZh) "素材正在当前工程中使用" else "Sample Used by Current Project"
                    } else {
                        if (isZh) "未在公共音频库找到相同素材" else "No Matching Public Audio Found"
                    },
                    color = p.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Text(
                text = if (!audit.noPublicMatchFound) {
                    if (isZh) {
                        "「${audit.displayName}」正被当前工程的 ${audit.clipCount} 个音频片段使用。可先在公共音频库中按文件内容检索相同素材并自动重新链接后再删除私有副本。"
                    } else {
                        "'${audit.displayName}' is used by ${audit.clipCount} clip(s) in this project. You can search the public audio library for an identical file and relink before deleting this private copy."
                    }
                } else {
                    if (isZh) {
                        "公共音频库中未检索到与「${audit.displayName}」完全相同的音频文件。强制删除将导致 ${audit.clipCount} 个片段失去音频源。"
                    } else {
                        "No identical audio file matching '${audit.displayName}' was found in the public library. Force-deleting will leave ${audit.clipCount} clip(s) without audio."
                    }
                },
                color = p.textSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )

            if (!audit.noPublicMatchFound) {
                if (searching) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = p.accentPrimary)
                        Text(
                            text = if (isZh) "正在比对公共音频库文件哈希…" else "Matching audio hash in public library…",
                            color = p.accentPrimary,
                            fontSize = 12.sp
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onSearchPublicAndRelink,
                        enabled = !searching,
                        colors = ButtonDefaults.buttonColors(containerColor = p.accentPrimary, contentColor = Color.White),
                        shape = StudioRoundedShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (isZh) "搜索公共音频库中相同素材并重新链接" else "Search Public Library & Relink",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    OutlinedButton(
                        onClick = onCancel,
                        enabled = !searching,
                        shape = StudioRoundedShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(s.cancel, color = p.textSecondary, fontSize = 12.sp)
                    }
                }
            } else {
                // Secondary dialog: Force Delete / Cancel + bottom checkbox "删除所有用到此素材的 clip"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(StudioRoundedShape(10.dp))
                        .background(p.bgPanel)
                        .clickable { deleteClipsChecked = !deleteClipsChecked }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Checkbox(
                        checked = deleteClipsChecked,
                        onCheckedChange = { deleteClipsChecked = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = p.accentArm,
                            uncheckedColor = p.textMuted,
                            checkmarkColor = Color.White
                        )
                    )
                    Text(
                        text = if (isZh) "删除所有用到此素材的 clip（${audit.clipCount} 个）" else "Delete all clips using this sample (${audit.clipCount})",
                        color = p.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        shape = StudioRoundedShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(s.cancel, color = p.textSecondary, fontSize = 12.sp)
                    }
                    Button(
                        onClick = { onForceDelete(deleteClipsChecked) },
                        colors = ButtonDefaults.buttonColors(containerColor = p.accentArm, contentColor = Color.White),
                        shape = StudioRoundedShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = if (isZh) "强制删除" else "Force Delete",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun RecoveryLoadingOverlay(
    projectName: String,
    progress: Float,
    detail: String,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    val s = LocalStrings.current
    val shape = StudioRoundedShape(18.dp)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.28f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 240.dp, max = 330.dp)
                .shadow(18.dp, shape)
                .clip(shape)
                .background(p.bgElevated.copy(alpha = 0.97f))
                .glassBorder(shape)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = s.recoveryLoadingTitle,
                    color = p.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${(progress.coerceIn(0f, 1f) * 100f).toInt()}%",
                    color = p.accentPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = projectName,
                color = p.textSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(StudioRoundedShape(4.dp)),
                color = p.accentPrimary,
                trackColor = p.bgSurface
            )
            if (detail.isNotBlank()) {
                Text(
                    text = detail,
                    color = p.textMuted,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Confirmation dialog before permanently deleting one or more projects from Home or Library.
 */
@Composable
fun ProjectDeleteConfirmDialog(
    projectNames: List<String>,
    isZh: Boolean,
    onCancel: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    val p = LocalStudioPalette.current
    val s = LocalStrings.current
    val count = projectNames.size

    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val shape = StudioRoundedShape(20.dp)
        Column(
            modifier = Modifier
                .widthIn(max = 350.dp)
                .fillMaxWidth(0.88f)
                .clip(shape)
                .background(p.bgElevated)
                .glassBorder(shape)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Warning, contentDescription = null, tint = p.accentArm, modifier = Modifier.size(20.dp))
                Text(
                    text = if (isZh) {
                        if (count <= 1) "确认删除工程" else "确认删除 $count 个工程"
                    } else {
                        if (count <= 1) "Delete Project?" else "Delete $count Projects?"
                    },
                    color = p.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Text(
                text = if (isZh) {
                    if (count <= 1) {
                        "确定要永久删除工程「${projectNames.firstOrNull().orEmpty()}」吗？此操作无法撤销。"
                    } else {
                        "确定要永久删除以下 $count 个工程吗？工程及其私有音频素材将被一并移除，无法撤销。"
                    }
                } else {
                    if (count <= 1) {
                        "Permanently delete '${projectNames.firstOrNull().orEmpty()}'? This action cannot be undone."
                    } else {
                        "Permanently delete these $count projects and their private samples? This action cannot be undone."
                    }
                },
                color = p.textSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )

            if (count > 1) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(StudioRoundedShape(10.dp))
                        .background(p.bgSurface.copy(alpha = 0.72f))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    projectNames.take(4).forEach { name ->
                        Text(
                            text = "• $name",
                            color = p.textPrimary,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (count > 4) {
                        Text(
                            text = if (isZh) "… 等共 $count 个工程" else "… and ${count - 4} more",
                            color = p.textMuted,
                            fontSize = 10.5.sp
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    shape = StudioRoundedShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(s.cancel, color = p.textSecondary, fontSize = 12.sp)
                }
                Button(
                    onClick = onConfirmDelete,
                    shape = StudioRoundedShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accentArm, contentColor = Color.White),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = if (isZh) "确认删除" else "Delete",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
