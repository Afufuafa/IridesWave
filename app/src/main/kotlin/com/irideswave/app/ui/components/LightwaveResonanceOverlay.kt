package com.irideswave.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

internal class LightwaveLyricSelector(
    private val random: Random = Random.Default
) {
    private val mainPool = listOf(
        "绕起我们的光波，不闪不躲",
        "光是遇见过，已是最美丽的诗歌",
        "珠玉还沉浮在泥沙",
        "谁去明天遇见我，别让今天叫住我",
        "为我爱上这淬火的声音，再也难辜负自己"
    )
    private val shortPool = listOf("她是她")
    private val lightPool = listOf("一天一游戏，有趣到不露痕迹")

    private val mainQueue = ArrayDeque<String>()
    private val recentHistory = ArrayDeque<String>()
    private var lastPicked: String? = null

    private fun refillMainQueue() {
        val shuffled = mainPool.shuffled(random).toMutableList()
        if (shuffled.size > 1 && shuffled.first() == lastPicked) {
            val swapIdx = 1 + random.nextInt(shuffled.size - 1)
            val tmp = shuffled[0]
            shuffled[0] = shuffled[swapIdx]
            shuffled[swapIdx] = tmp
        }
        mainQueue.clear()
        shuffled.forEach { mainQueue.addLast(it) }
    }

    private fun nextFromMain(avoidRecent: Boolean): String? {
        if (mainQueue.isEmpty()) refillMainQueue()
        if (avoidRecent) {
            val idx = mainQueue.indexOfFirst { it !in recentHistory }
            if (idx >= 0) {
                return mainQueue.removeAt(idx)
            }
            val unseen = mainPool.filter { it !in recentHistory }
            if (unseen.isNotEmpty()) {
                val chosen = unseen[random.nextInt(unseen.size)]
                mainQueue.remove(chosen)
                return chosen
            }
            return null
        }
        return mainQueue.removeFirst()
    }

    fun nextLine(): String {
        val mainAvailable = mainPool.any { it !in recentHistory }
        val shortAvailable = shortPool.any { it !in recentHistory }
        val lightAvailable = lightPool.any { it !in recentHistory }

        val chosen: String = if (mainAvailable || shortAvailable || lightAvailable) {
            // Tiered weighted draw (70% Main / 20% Short / 10% Light) restricted to unseen lines
            val wMain = if (mainAvailable) 70 else 0
            val wShort = if (shortAvailable) 20 else 0
            val wLight = if (lightAvailable) 10 else 0
            val total = wMain + wShort + wLight
            val roll = random.nextInt(total)
            when {
                roll < wMain -> nextFromMain(avoidRecent = true) ?: mainPool.first()
                roll < wMain + wShort -> shortPool.first { it !in recentHistory }
                else -> lightPool.first { it !in recentHistory }
            }
        } else {
            // All lines recently seen: allow fresh cycle without immediate consecutive repeat
            val roll = random.nextInt(100)
            val picked = when {
                roll < 70 -> nextFromMain(avoidRecent = false) ?: mainPool.first()
                roll < 90 -> shortPool.first()
                else -> lightPool.first()
            }
            if (picked == lastPicked) {
                nextFromMain(avoidRecent = false)?.takeIf { it != lastPicked }
                    ?: mainPool.first { it != lastPicked }
            } else {
                picked
            }
        }

        lastPicked = chosen
        recentHistory.remove(chosen)
        recentHistory.addLast(chosen)
        while (recentHistory.size > 4) {
            recentHistory.removeFirst()
        }
        return chosen
    }
}

/**
 * Non-blocking boxless kinetic typography overlay riding iridescent purple harmonic light-waves.
 * Characters emerge in a staggered harmonic wave, shimmer with gliding prism light, and drift away cleanly.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LightwaveResonanceOverlay(
    triggerNonce: Long,
    lyric: String,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (triggerNonce <= 0L || lyric.isBlank()) return

    val chars = remember(lyric) { lyric.toList() }
    val timeline = remember(triggerNonce) { Animatable(0f) }
    val wavePhase = remember(triggerNonce) { Animatable(0f) }
    val hueShift = remember(triggerNonce) { Animatable(0f) }

    LaunchedEffect(triggerNonce) {
        val phaseJob = launch {
            wavePhase.animateTo(
                targetValue = (5.0 * PI).toFloat(),
                animationSpec = tween(durationMillis = 4400, easing = LinearEasing)
            )
        }
        val hueJob = launch {
            hueShift.animateTo(
                targetValue = 1.4f,
                animationSpec = tween(durationMillis = 4400, easing = LinearEasing)
            )
        }
        // Single normalized kinetic timeline: 0..0.30 staggered enter, 0.30..0.76 harmonic hold, 0.76..1.0 drift exit
        timeline.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 4300, easing = LinearEasing)
        )
        phaseJob.cancel()
        hueJob.cancel()
        onFinished()
    }

    val tNorm = timeline.value.coerceIn(0f, 1f)
    val phase = wavePhase.value
    val shift = hueShift.value

    val backdropAlpha = when {
        tNorm < 0.14f -> FastOutSlowInEasing.transform((tNorm / 0.14f).coerceIn(0f, 1f))
        tNorm > 0.80f -> 1f - FastOutSlowInEasing.transform(((tNorm - 0.80f) / 0.20f).coerceIn(0f, 1f))
        else -> 1f
    }.coerceIn(0f, 1f)

    val c1 = lerpIridescentPurple(shift, 0.0f)
    val c2 = lerpIridescentPurple(shift, 0.33f)
    val c3 = lerpIridescentPurple(shift, 0.66f)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        // Ambient boxless radial veil + iridescent harmonic light ribbons + floating prism sparks
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = backdropAlpha }
        ) {
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@Canvas

            val centerY = h * 0.50f
            val auraR = maxOf(w, h) * 0.52f

            // Soft feathered dark-violet halo for glyph legibility (zero rectangular edges)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xB80E0A1D),
                        Color(0x6617102E),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.5f, centerY),
                    radius = auraR
                ),
                radius = auraR,
                center = Offset(w * 0.5f, centerY)
            )

            // Iridescent inner bloom
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        c2.copy(alpha = 0.28f),
                        c1.copy(alpha = 0.11f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.5f, centerY),
                    radius = auraR * 0.72f
                ),
                radius = auraR * 0.72f,
                center = Offset(w * 0.5f, centerY)
            )

            // Three flowing harmonic iridescent light waves
            val waveConfigs = listOf(
                Triple(0.0f, h * 0.062f, 3.0.dp.toPx()),
                Triple(1.40f, h * 0.045f, 2.0.dp.toPx()),
                Triple(2.75f, h * 0.032f, 1.35.dp.toPx())
            )
            waveConfigs.forEachIndexed { idx, (phaseOff, amp, strokeW) ->
                val path = Path()
                val steps = 56
                for (i in 0..steps) {
                    val u = i.toFloat() / steps.toFloat()
                    val x = u * w
                    val env = sin(u * PI).toFloat()
                    val y = centerY +
                        sin((u * 2.5 * PI + phase + phaseOff).toDouble()).toFloat() * amp * env +
                        cos((u * 4.4 * PI - phase * 0.75 + idx).toDouble()).toFloat() * (amp * 0.34f) * env
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            c1.copy(alpha = 0.58f - idx * 0.11f),
                            c2.copy(alpha = 0.84f - idx * 0.12f),
                            c3.copy(alpha = 0.62f - idx * 0.11f),
                            Color.Transparent
                        )
                    ),
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )
            }

            // Drifting prism sparks riding the central wave
            val sparkCount = 14
            for (k in 0 until sparkCount) {
                val u = ((k.toFloat() / sparkCount) + tNorm * 0.18f) % 1f
                val env = sin(u * PI).toFloat()
                val sx = u * w
                val sy = centerY +
                    sin((u * 2.5 * PI + phase + k * 0.6).toDouble()).toFloat() * (h * 0.075f) * env +
                    cos((phase * 1.1 + k * 1.7).toDouble()).toFloat() * (14.dp.toPx())
                val sparkR = (1.6f + (k % 3) * 0.8f).dp.toPx()
                val twinkle = (0.35f + 0.65f * ((sin((phase * 1.8 + k * 1.3).toDouble()).toFloat() + 1f) * 0.5f)) * env
                drawCircle(
                    color = (if (k % 2 == 0) c2 else c3).copy(alpha = (twinkle * 0.85f).coerceIn(0f, 1f)),
                    radius = sparkR,
                    center = Offset(sx, sy)
                )
            }
        }

        // Pure boxless kinetic typography: staggered per-character wave emergence, iridescent glint, and buoyant drift
        val charCount = chars.size.coerceAtLeast(1)
        val isShortLine = charCount <= 6
        val fontSizeSp = if (isShortLine) 30.sp else 23.sp
        val letterBrush = Brush.linearGradient(
            colors = listOf(
                Color(0xFFFDFBFF),
                lerpIridescentPurple(shift, 0.25f).copy(alpha = 0.96f),
                Color(0xFFFFFFFF),
                lerpIridescentPurple(shift, 0.65f).copy(alpha = 0.96f),
                Color(0xFFF6EEFF)
            )
        )

        FlowRow(
            modifier = Modifier
                .padding(horizontal = 28.dp)
                .widthIn(max = 520.dp),
            horizontalArrangement = Arrangement.spacedBy(if (isShortLine) 8.dp else 2.5.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)
        ) {
            chars.forEachIndexed { idx, ch ->
                val frac = idx.toFloat() / charCount.toFloat()
                val enterStart = 0.04f + frac * 0.19f
                val enterEnd = enterStart + 0.13f
                val enterP = FastOutSlowInEasing.transform(
                    ((tNorm - enterStart) / (enterEnd - enterStart)).coerceIn(0f, 1f)
                )

                val exitStart = 0.72f + frac * 0.14f
                val exitEnd = (exitStart + 0.14f).coerceAtMost(1f)
                val exitP = FastOutSlowInEasing.transform(
                    ((tNorm - exitStart) / (exitEnd - exitStart).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
                )

                val glyphAlpha = (enterP * (1f - exitP)).coerceIn(0f, 1f)
                // Gentle harmonic float along the light-wave + overshoot pop on entrance + upward mist exit
                val waveFloatPx = sin((phase * 1.15f + idx * 0.52f).toDouble()).toFloat() * 5.5f * enterP * (1f - exitP)
                val enterOffsetY = (1f - enterP) * 26f
                val exitOffsetY = -exitP * 24f
                val enterScale = 0.68f + 0.32f * enterP + sin(enterP * PI).toFloat() * 0.08f
                val exitScale = 1f + exitP * 0.10f
                val tiltDeg = (1f - enterP) * (if (idx % 2 == 0) -9f else 9f) +
                    sin((phase * 0.9f + idx * 0.45f).toDouble()).toFloat() * 1.8f * (1f - exitP)
                val glintBoost = ((sin((shift * 6.0 - idx * 0.55)).toFloat() + 1f) * 0.5f).coerceIn(0f, 1f)

                Text(
                    text = ch.toString(),
                    style = TextStyle(
                        brush = letterBrush,
                        fontSize = fontSizeSp,
                        fontWeight = if (isShortLine) FontWeight.Bold else FontWeight.SemiBold,
                        shadow = Shadow(
                            color = lerpIridescentPurple(shift, frac * 0.5f).copy(alpha = 0.55f + 0.35f * glintBoost),
                            offset = Offset(0f, 2f),
                            blurRadius = 18f + 10f * glintBoost
                        )
                    ),
                    modifier = Modifier.graphicsLayer {
                        alpha = glyphAlpha
                        translationY = enterOffsetY + exitOffsetY + waveFloatPx
                        scaleX = enterScale * exitScale
                        scaleY = enterScale * exitScale
                        rotationZ = tiltDeg
                    }
                )
            }
        }
    }
}

private fun lerpIridescentPurple(progress: Float, offset: Float): Color {
    val stops = listOf(
        Color(0xFF7C4DFF), // Deep Violet
        Color(0xFFA855F7), // Luminous Purple
        Color(0xFFE879F9), // Iridescent Orchid
        Color(0xFF818CF8), // Indigo Prism
        Color(0xFFC084FC), // Soft Lavender
        Color(0xFF7C4DFF)
    )
    val t = ((progress + offset) % 1f + 1f) % 1f
    val scaled = t * (stops.size - 1)
    val i0 = scaled.toInt().coerceIn(0, stops.size - 2)
    val frac = (scaled - i0).coerceIn(0f, 1f)
    val a = stops[i0]
    val b = stops[i0 + 1]
    return Color(
        red = a.red + (b.red - a.red) * frac,
        green = a.green + (b.green - a.green) * frac,
        blue = a.blue + (b.blue - a.blue) * frac,
        alpha = 1f
    )
}
