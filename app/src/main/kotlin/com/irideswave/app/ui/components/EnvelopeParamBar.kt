package com.irideswave.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.StudioTokens

/** Optional icon toggle rendered left of the Clear button (device automation enable/disable). */
data class EnvelopeBarToggle(
    val enabled: Boolean,
    val contentDescription: String,
    val onToggle: () -> Unit
)

/** One entry of the unified envelope parameter menu. */
data class EnvParamChoice(
    val id: String,
    val label: String,
    val section: String,
    val hasPoints: Boolean = false,
    val accent: Color? = null
)

/**
 * Shared envelope parameter bar used by both the piano roll ENVELOPE mode and the arrangement
 * envelope mode. It mirrors the piano roll's original sub-bar exactly: icon block, parameter
 * dropdown, control-point / freehand switch, point count and the clear action.
 */
@Composable
internal fun EnvelopeParamBar(
    paramLabel: String,
    choices: List<EnvParamChoice>,
    onPickParam: (EnvParamChoice) -> Unit,
    freehand: Boolean,
    onFreehandChange: (Boolean) -> Unit,
    gridLabel: String,
    pointCount: Int,
    onClear: (() -> Unit)?,
    toggle: EnvelopeBarToggle? = null,
    onInfoHint: (String) -> Unit,
    modifier: Modifier = Modifier,
    iconLeadingWidth: Dp = 46.dp
) {
    val p = LocalStudioPalette.current
    val s = LocalStrings.current
    val isZh = s.cancel == "取消"
    var menuOpen by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(StudioTokens.BorderHairline).background(p.borderHairline))
        Row(Modifier.fillMaxWidth().height(32.dp).background(p.bgPanel)) {
            Box(
                modifier = Modifier.width(iconLeadingWidth).fillMaxHeight().background(p.bgCanvasAlt),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.ShowChart, contentDescription = null, tint = p.accentPlay, modifier = Modifier.size(16.dp))
            }
            Row(
                modifier = Modifier.weight(1f).fillMaxHeight()
                    .background(p.bgCanvasAlt.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box {
                    Row(
                        modifier = Modifier
                            .height(24.dp)
                            .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                            .background(p.bgSurface)
                            .clickable { menuOpen = true }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(paramLabel, color = p.accentPlay, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Icon(Icons.Default.ArrowDropDown, null, tint = p.textSecondary, modifier = Modifier.size(15.dp))
                    }
                    StudioDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        var lastSection = ""
                        choices.forEach { choice ->
                            if (choice.section != lastSection) {
                                lastSection = choice.section
                                Text(
                                    choice.section,
                                    color = p.textMuted, fontSize = 9.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                )
                            }
                            val itemAccent = choice.accent ?: p.accentPlay
                            DropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = choice.label,
                                            color = if (choice.label == paramLabel) itemAccent else p.textPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = if (choice.label == paramLabel) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis
                                        )
                                        if (choice.hasPoints) Text("●", color = itemAccent, fontSize = 8.sp)
                                    }
                                },
                                onClick = { menuOpen = false; onPickParam(choice) }
                            )
                        }
                    }
                }

                // Sub-mode: control points vs freehand draw — icon-only buttons (no text labels).
                Row(
                    modifier = Modifier
                        .height(24.dp)
                        .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                        .background(p.bgSurface)
                        .padding(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconToolButton(
                        active = !freehand,
                        activeColor = p.accentPlay,
                        width = 26.dp,
                        height = 20.dp,
                        cornerRadius = StudioTokens.RadiusXs,
                        onClick = { onFreehandChange(false); onInfoHint(s.envSubPoints) }
                    ) { fg ->
                        Icon(Icons.Default.Timeline, contentDescription = s.envSubPoints, tint = fg, modifier = Modifier.size(13.dp))
                    }
                    IconToolButton(
                        active = freehand,
                        activeColor = p.accentPlay,
                        width = 26.dp,
                        height = 20.dp,
                        cornerRadius = StudioTokens.RadiusXs,
                        onClick = { onFreehandChange(true); onInfoHint("${s.envSubDraw} · $gridLabel") }
                    ) { fg ->
                        Icon(Icons.Default.Gesture, contentDescription = s.envSubDraw, tint = fg, modifier = Modifier.size(13.dp))
                    }
                }

                Text(
                    text = if (isZh) "$pointCount 个点" else "$pointCount pts",
                    color = p.textMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )

                Spacer(Modifier.weight(1f))

                if (toggle != null) {
                    IconToolButton(
                        active = toggle.enabled,
                        activeColor = p.accentPlay,
                        width = 26.dp,
                        height = 24.dp,
                        cornerRadius = StudioTokens.RadiusSm,
                        onClick = toggle.onToggle
                    ) { fg ->
                        Icon(Icons.Default.PowerSettingsNew, contentDescription = toggle.contentDescription, tint = fg, modifier = Modifier.size(13.dp))
                    }
                }

                if (pointCount > 0 && onClear != null) {
                    Box(
                        modifier = Modifier
                            .height(24.dp)
                            .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                            .background(p.accentArm.copy(alpha = 0.16f))
                            .clickable { onClear() }
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(s.envClear, color = p.accentArm, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
