package com.irideswave.app.ui.components

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * Reads true live process PSS (KB) directly in-process without Android 10+
 * ActivityManager.getProcessMemoryInfo() throttling (which caches stale values for minutes).
 */
private fun readLiveProcessPssKb(): Int {
    // 1. Fast path: /proc/self/smaps_rollup (Android 10+ kernels, <0.5ms, exact kernel PSS)
    runCatching {
        val rollup = File("/proc/self/smaps_rollup")
        if (rollup.canRead()) {
            rollup.bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (line.startsWith("Pss:")) {
                        val kb = line.substringAfter(':').trim().substringBefore(' ').toIntOrNull()
                        if (kb != null && kb > 0) return kb
                    }
                }
            }
        }
    }
    // 2. Direct Debug.getMemoryInfo (unthrottled in-process PSS)
    runCatching {
        val dbg = Debug.MemoryInfo()
        Debug.getMemoryInfo(dbg)
        if (dbg.totalPss > 0) return dbg.totalPss
    }
    // 3. Fallback: JVM heap + native heap
    val rt = Runtime.getRuntime()
    val jvmKb = ((rt.totalMemory() - rt.freeMemory()) / 1024L).toInt().coerceAtLeast(0)
    val nativeKb = (Debug.getNativeHeapAllocatedSize() / 1024L).toInt().coerceAtLeast(0)
    return jvmKb + nativeKb
}

/**
 * Slim Ableton-style Bottom Info Bar:
 *  - Left: brief contextual hint describing whatever control/area was last tapped.
 *  - Right: live Audio DSP CPU load pill + true Android Process PSS memory footprint & system RAM.
 */
@Composable
fun StudioInfoBar(
    hintText: String?,
    cpuLoadPercent: Float = 0f,
    cpuLoadProvider: () -> Float = { cpuLoadPercent },
    activeTaskLabel: String? = null,
    activeTaskAccent: Color? = null,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val context = LocalContext.current

    var appPssMb by remember { mutableIntStateOf(0) }
    var sysAvailGb by remember { mutableFloatStateOf(0f) }
    var sysTotalGb by remember { mutableFloatStateOf(0f) }

    // Throttled CPU readout (~700ms cadence) + fixed-width pill so 1-digit <-> 2-digit transitions never jitter layout!
    val latestCpuProvider by rememberUpdatedState(cpuLoadProvider)
    var displayedCpuPct by remember { mutableFloatStateOf(cpuLoadProvider().coerceIn(0f, 100f)) }
    LaunchedEffect(Unit) {
        while (true) {
            displayedCpuPct = latestCpuProvider().coerceIn(0f, 100f)
            delay(700L)
        }
    }

    LaunchedEffect(context) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        while (true) {
            val (pssMb, availGb, totalGb) = withContext(Dispatchers.IO) {
                var pss = 0
                var avail = 0f
                var total = 0f
                runCatching {
                    val pssKb = readLiveProcessPssKb()
                    pss = (pssKb / 1024).coerceAtLeast(1)
                    am?.getMemoryInfo(memInfo)
                    if (memInfo.totalMem > 0L) {
                        total = memInfo.totalMem / (1024f * 1024f * 1024f)
                        avail = memInfo.availMem / (1024f * 1024f * 1024f)
                    }
                }
                Triple(pss, avail, total)
            }
            if (pssMb > 0) appPssMb = pssMb
            if (totalGb > 0f) {
                sysTotalGb = totalGb
                sysAvailGb = availGb
            }
            delay(2000L)
        }
    }

    val sysUsedFrac = if (sysTotalGb > 0.1f) (1f - (sysAvailGb / sysTotalGb)).coerceIn(0f, 1f) else 0f
    val memColor = when {
        sysUsedFrac > 0.85f || appPssMb > 900 -> p.accentArm
        sysUsedFrac > 0.68f || appPssMb > 450 -> p.accentAmber
        else -> p.accentPlay
    }

    val barShape = StudioRoundedShape(14.dp)
    val chipShape = StudioRoundedShape(10.dp)
    val glassFill = Brush.verticalGradient(
        colors = listOf(
            p.bgElevated.copy(alpha = if (p.isLight) 0.90f else 0.78f),
            p.bgPanel.copy(alpha = if (p.isLight) 0.95f else 0.90f)
        )
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .shadow(if (p.isLight) 4.dp else 8.dp, barShape, ambientColor = Color.Black.copy(alpha = 0.25f))
            .clip(barShape)
            .background(glassFill)
            .glassBorder(barShape)
            .padding(start = 10.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            if (!activeTaskLabel.isNullOrBlank()) {
                val taskColor = activeTaskAccent ?: p.accentPrimary
                CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 1.6.dp,
                    color = taskColor
                )
                Text(
                    text = activeTaskLabel,
                    color = taskColor,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(p.accentPrimary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Info,
                        contentDescription = null,
                        tint = p.accentPrimary,
                        modifier = Modifier.size(11.dp)
                    )
                }
                Text(
                    text = hintText?.takeIf { it.isNotBlank() } ?: s.infoBarDefault,
                    color = p.textSecondary,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        val safeCpuPct = displayedCpuPct.coerceIn(0f, 100f)
        val cpuInt = safeCpuPct.roundToInt().coerceIn(0, 99)
        val cpuColor = when {
            safeCpuPct > 80f -> p.accentArm
            safeCpuPct >= 55f -> p.accentAmber
            else -> p.accentPlay
        }

        val badgeTextStyle = remember {
            TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 9.5.sp,
                lineHeight = 10.sp,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.Both
                )
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .width(68.dp)
                    .height(20.dp)
                    .clip(chipShape)
                    .background(p.bgSurface.copy(alpha = if (p.isLight) 0.82f else 0.72f))
                    .glassBorder(chipShape, strokeWidth = 0.5.dp)
                    .padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(cpuColor.copy(alpha = 0.24f)),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(cpuColor)
                    )
                }
                Text(
                    text = "${s.cpuLoadLabel} %2d%%".format(cpuInt),
                    color = if (safeCpuPct >= 55f) cpuColor else p.textMuted,
                    style = badgeTextStyle,
                    fontWeight = if (safeCpuPct >= 55f) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false
                )
            }

            Row(
                modifier = Modifier
                    .height(20.dp)
                    .clip(chipShape)
                    .background(p.bgSurface.copy(alpha = if (p.isLight) 0.82f else 0.72f))
                    .glassBorder(chipShape, strokeWidth = 0.5.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(memColor.copy(alpha = 0.24f)),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(memColor)
                    )
                }
                val memStr = if (sysTotalGb > 0.1f) {
                    "APP ${appPssMb}MB · FREE %.1f/%.0fGB".format(sysAvailGb, sysTotalGb)
                } else {
                    "APP ${appPssMb}MB"
                }
                Text(
                    text = memStr,
                    color = p.textMuted,
                    style = badgeTextStyle,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}
