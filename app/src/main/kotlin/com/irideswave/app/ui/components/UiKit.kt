package com.irideswave.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape

/**
 * Pinned entry banner used at the top of an expanded library folder (SoundFont library hub,
 * DiffSinger hub, ...). One implementation so every folder entry shares the same spacing,
 * radius, tint (accent @ 20%) and typography.
 */
@Composable
internal fun PinnedEntryBanner(
    title: String,
    subtitle: String,
    accent: Color,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val p = LocalStudioPalette.current
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 4.dp)
            .clip(StudioRoundedShape(10.dp))
            .background(accent.copy(alpha = 0.20f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = accent,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = p.textMuted,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
    }
}

/**
 * Shared modal frame for resource managers (SoundFont library, voicebank manager, neural model
 * manager): 520 dp max width, 620 dp max height, icon + title + subtitle + close, 0.5 dp divider.
 * Content is a ColumnScope so the body can use weight(1f) for the scrolling list.
 */
@Composable
internal fun ManagerDialogFrame(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(20.dp)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth(0.9f)
                .heightIn(max = 620.dp)
                .clip(shape)
                .background(p.bgElevated)
                .glassBorder(shape)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 14.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(icon, null, tint = accent, modifier = Modifier.size(20.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(
                        subtitle, color = p.textMuted, fontSize = 9.5.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    Modifier.size(30.dp).clip(StudioRoundedShape(15.dp)).clickable { onDismiss() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Close, null, tint = p.textMuted, modifier = Modifier.size(17.dp))
                }
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(p.borderHairline))
            content()
        }
    }
}

/**
 * Shared settings row inside a settings panel: label (+ optional caption) on the left, control on
 * the right. New settings entries should use this instead of hand-rolling a Row so label size,
 * caption size, spacing and truncation stay identical across panels.
 */
@Composable
internal fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    control: @Composable RowScope.() -> Unit
) {
    val p = LocalStudioPalette.current
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title, color = p.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (caption != null) {
                Text(caption, color = p.textMuted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        control()
    }
}
