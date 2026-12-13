package com.irideswave.app.ui.components

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.irideswave.model.SoundFontFileReader
import com.irideswave.model.SoundFontPresetInfo
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import java.io.File

/** One .sf2 file the user imported. The folder on disk is the library, so there is nothing to persist. */
data class ImportedSoundFont(
    val id: String,
    val displayName: String,
    val path: String,
    val sizeBytes: Long,
    val modifiedMs: Long,
    /** Presets declared by this file (its own patches, not the bundled catalog). */
    val presets: List<SoundFontPresetInfo> = emptyList()
)

/**
 * Scans, imports and deletes user SoundFont2 banks. Files live in filesDir/soundfonts next to the
 * bundled GeneralUser GS bank; the management dialog and the instrument library both read [scan].
 */
object SoundFontStore {
    const val FOLDER = "soundfonts"
    const val BUILTIN_NAME = "GeneralUser-GS.sf2"

    fun folder(context: Context): File = File(context.filesDir, FOLDER).apply { mkdirs() }

    fun scan(context: Context): List<ImportedSoundFont> = runCatching {
        folder(context).listFiles { f -> f.isFile && f.name.endsWith(".sf2", ignoreCase = true) }
            .orEmpty()
            .filterNot { it.name.equals(BUILTIN_NAME, ignoreCase = true) }
            .sortedBy { it.name.lowercase() }
            .map { f ->
                ImportedSoundFont(
                    id = f.absolutePath,
                    displayName = f.nameWithoutExtension,
                    path = f.absolutePath,
                    sizeBytes = f.length(),
                    modifiedMs = f.lastModified(),
                    presets = SoundFontFileReader.readPresets(f)
                )
            }
    }.getOrDefault(emptyList())

    /** Copies the picked document into the library folder and returns the stored file, or null. */
    fun import(context: Context, uri: Uri, preferredName: String? = null): File? = runCatching {
        val raw = preferredName?.takeIf { it.endsWith(".sf2", true) }
            ?: queryDisplayName(context, uri)?.takeIf { it.endsWith(".sf2", true) }
            ?: "Imported.sf2"
        var target = File(folder(context), sanitize(raw))
        var n = 2
        while (target.exists()) {
            target = File(folder(context), sanitize(raw).let { "$n-" + it })
            n++
        }
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { out -> input.copyTo(out) }
        } ?: return null
        // A .sf2 must start with the RIFF/sfbk header; reject anything else instead of listing junk.
        val head = target.inputStream().use { s -> ByteArray(12).also { b -> s.read(b) } }
        val ok = String(head, Charsets.US_ASCII).let { it.startsWith("RIFF") && it.contains("sfbk") }
        if (!ok) {
            target.delete()
            null
        } else {
            target
        }
    }.getOrNull()

    fun delete(path: String): Boolean = runCatching { File(path).delete() }.getOrDefault(false)

    private fun sanitize(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "Imported.sf2" }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        } ?: uri.lastPathSegment
    }.getOrNull()

    fun formatSize(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
        bytes >= 1024L -> "%.0f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }
}

/**
 * SoundFont library manager. Mirrors the OpenUTAU voicebank manager and the neural model manager:
 * accent header, counted subtitle, glass surface, one card per bank with its own actions, and an
 * empty state that points at the import button.
 */
@Composable
fun SoundFontManagerDialog(
    fonts: List<ImportedSoundFont>,
    isZh: Boolean,
    onImport: () -> Unit,
    onDelete: (ImportedSoundFont) -> Unit,
    onDismiss: () -> Unit
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(20.dp)
    var pendingDelete by remember { mutableStateOf<ImportedSoundFont?>(null) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth(0.9f).heightIn(max = 620.dp)
                .clip(shape).background(p.bgElevated).glassBorder(shape)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 14.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.MusicNote, null, tint = p.accentPlay, modifier = Modifier.size(20.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (isZh) "SoundFont 音源管理" else "SoundFont Library",
                        color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1
                    )
                    Text(
                        if (isZh) "${fonts.size} 个音源 · 导入后可在乐器库按文件夹展开"
                        else "${fonts.size} bank(s) · imported banks appear as folders in the instrument library",
                        color = p.textMuted, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    Modifier.size(30.dp).clip(StudioRoundedShape(15.dp)).clickable { onDismiss() },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.Close, null, tint = p.textMuted, modifier = Modifier.size(17.dp)) }
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(p.borderHairline))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SecondaryPill(
                    label = if (isZh) "导入 .sf2" else "Import .sf2",
                    icon = Icons.Default.Add,
                    accent = p.accentPlay,
                    onClick = onImport
                )
                Spacer(Modifier.weight(1f))
                Text(
                    if (isZh) "支持 SoundFont2（RIFF/sfbk）" else "SoundFont2 (RIFF/sfbk) only",
                    color = p.textMuted, fontSize = 9.sp, maxLines = 1
                )
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(p.borderHairline))
            if (fonts.isEmpty()) {
                Column(
                    Modifier.fillMaxWidth().weight(1f).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        if (isZh) "还没有导入任何 SoundFont 音源" else "No SoundFont banks imported yet",
                        color = p.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium
                    )
                    Text(
                        if (isZh) "点上方「导入 .sf2」选择文件，导入后会以文件夹形式出现在乐器库里"
                        else "Tap Import .sf2 above; each bank shows up as a folder in the instrument library",
                        color = p.textMuted, fontSize = 10.sp
                    )
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(fonts, key = { it.id }) { font ->
                        Row(
                            Modifier.fillMaxWidth().clip(StudioRoundedShape(12.dp))
                                .background(p.bgDeepest.copy(alpha = 0.30f))
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                Modifier.size(width = 3.dp, height = 26.dp)
                                    .clip(StudioRoundedShape(2.dp)).background(p.accentPlay)
                            )
                            Column(Modifier.weight(1f)) {
                                Text(font.displayName, color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${SoundFontStore.formatSize(font.sizeBytes)} · ${font.presets.size} presets",
                                    color = p.textMuted, fontSize = 9.sp, fontFamily = FontFamily.Monospace, maxLines = 1
                                )
                            }
                            Box(
                                Modifier.size(30.dp).clip(StudioRoundedShape(15.dp))
                                    .clickable { pendingDelete = font },
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Default.Delete, null, tint = p.textMuted, modifier = Modifier.size(16.dp)) }
                        }
                    }
                }
            }
            pendingDelete?.let { target ->
                AlertDialog(
                    onDismissRequest = { pendingDelete = null },
                    containerColor = p.bgElevated,
                    shape = StudioRoundedShape(18.dp),
                    title = { Text(if (isZh) "删除音源" else "Delete bank", color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) },
                    text = {
                        Text(
                            if (isZh) "将删除「${target.displayName}」，使用它的音轨会退回默认音源。"
                            else "Removes \"${target.displayName}\"; tracks using it fall back to the default bank.",
                            color = p.textSecondary, fontSize = 12.sp
                        )
                    },
                    confirmButton = {
                        androidx.compose.material3.TextButton(onClick = {
                            onDelete(target)
                            pendingDelete = null
                        }) { Text(if (isZh) "删除" else "Delete", color = p.accentArm, fontWeight = FontWeight.Bold) }
                    },
                    dismissButton = {
                        androidx.compose.material3.TextButton(onClick = { pendingDelete = null }) {
                            Text(if (isZh) "取消" else "Cancel", color = p.textSecondary)
                        }
                    }
                )
            }
        }
    }
}

/** Small glass pill with an icon, matching the library / settings secondary actions. */
@Composable
private fun SecondaryPill(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, accent: Color, onClick: () -> Unit) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(13.dp)
    Row(
        Modifier.height(28.dp).clip(shape).background(accent.copy(alpha = 0.16f)).glassBorder(shape)
            .clickable(onClick = onClick).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(icon, null, tint = accent, modifier = Modifier.size(14.dp))
        Text(label, color = p.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** Preset picker for one imported .sf2: lists the file's own presets instead of the bundled catalog. */
@Composable
fun ImportedSoundFontPresetDialog(
    bankName: String,
    presets: List<SoundFontPresetInfo>,
    activeBank: Int,
    activeProgram: Int,
    isZh: Boolean,
    onSelect: (SoundFontPresetInfo) -> Unit,
    onDismiss: () -> Unit
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(20.dp)
    var search by remember { mutableStateOf("") }
    val filtered = remember(presets, search) {
        val q = search.trim().lowercase()
        if (q.isEmpty()) presets else presets.filter { it.name.lowercase().contains(q) || it.program.toString() == q }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth(0.92f).heightIn(max = 620.dp)
                .clip(shape).background(p.bgElevated).glassBorder(shape)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.MusicNote, null, tint = p.accentPlay, modifier = Modifier.size(18.dp))
                Column(Modifier.weight(1f)) {
                    Text(bankName, color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (isZh) "${presets.size} 个预设 · 来自导入的 .sf2" else "${presets.size} presets · from the imported .sf2",
                        color = p.textMuted, fontSize = 9.5.sp, maxLines = 1
                    )
                }
                Box(Modifier.size(30.dp).clip(StudioRoundedShape(15.dp)).clickable { onDismiss() }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Close, null, tint = p.textMuted, modifier = Modifier.size(17.dp))
                }
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(p.borderHairline))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                singleLine = true,
                placeholder = { Text(if (isZh) "搜索预设" else "Search presets", color = p.textMuted, fontSize = 11.sp) },
                shape = StudioRoundedShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = p.textPrimary, unfocusedTextColor = p.textPrimary,
                    focusedBorderColor = p.accentPlay, unfocusedBorderColor = p.borderSubtle,
                    focusedContainerColor = p.bgPanel, unfocusedContainerColor = p.bgPanel
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)
            )
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(filtered, key = { "${it.bank}_${it.program}_${it.name}" }) { preset ->
                    val active = preset.bank == activeBank && preset.program == activeProgram
                    Row(
                        Modifier.fillMaxWidth().clip(StudioRoundedShape(10.dp))
                            .background(if (active) p.accentPlay.copy(alpha = 0.18f) else p.bgDeepest.copy(alpha = 0.30f))
                            .clickable { onSelect(preset); onDismiss() }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            if (preset.bank >= 128) (if (isZh) "鼓组" else "DRUM") else "GM",
                            color = if (preset.bank >= 128) p.accentAmber else p.accentSecondary,
                            fontSize = 8.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(30.dp)
                        )
                        Text(preset.name, color = p.textPrimary, fontSize = 11.5.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("${preset.bank}/${preset.program}", color = p.textMuted, fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
}
