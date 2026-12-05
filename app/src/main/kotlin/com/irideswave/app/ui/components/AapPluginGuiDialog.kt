package com.irideswave.app.ui.components

import android.os.Build
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.engine.AapHostManager
import com.irideswave.model.AppLanguage
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.androidaudioplugin.hosting.AudioPluginHostHelper
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * In-app host dialog for AAP v0.12.2 native plugin GUIs rendered out-of-process via
 * `AudioPluginViewService` + `SurfaceControlViewHost` (`AudioPluginSurfaceControlClient`).
 *
 * Keeps the header bar strictly outside the SurfaceView region because `AudioPluginSurfaceView`
 * sets `setZOrderOnTop(true)`, ensuring clean compositing and touch input forwarding.
 */
@Composable
fun AapPluginGuiDialog(
    target: AapHostManager.AapGuiTarget,
    language: AppLanguage,
    onLaunchExternalActivity: () -> Boolean,
    onSyncParametersAfterClose: () -> Unit,
    onDismiss: () -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    val context = LocalContext.current
    val density = LocalDensity.current
    val canEmbedSurface = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    var isConnected by remember(target) { mutableStateOf(false) }
    var isConnecting by remember(target) { mutableStateOf(canEmbedSurface) }
    var errorMessage by remember(target) { mutableStateOf<String?>(null) }
    var preferredW by remember(target) { mutableIntStateOf(0) }
    var preferredH by remember(target) { mutableIntStateOf(0) }
    var lastRequestedW by remember(target) { mutableIntStateOf(0) }
    var lastRequestedH by remember(target) { mutableIntStateOf(0) }

    val surfaceClient = remember(target, canEmbedSurface) {
        if (canEmbedSurface) {
            runCatching { AudioPluginHostHelper.createSurfaceControl(context) }.getOrNull()
        } else {
            null
        }
    }
    val surfaceView = remember(surfaceClient) {
        surfaceClient?.surfaceView
    }

    DisposableEffect(surfaceClient) {
        if (surfaceClient != null) {
            val onConnected: () -> Unit = {
                isConnected = true
                isConnecting = false
                errorMessage = null
            }
            val onContentSize: (Int, Int) -> Unit = { w, h ->
                if (w > 0 && h > 0) {
                    preferredW = w
                    preferredH = h
                }
            }
            surfaceClient.connectedListeners.add(onConnected)
            surfaceClient.contentSizeChangedListeners.add(onContentSize)
        }
        onDispose {
            runCatching { surfaceClient?.close() }
            onSyncParametersAfterClose()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        val dialogShape = RoundedCornerShape(18.dp)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 14.dp)
                .clip(dialogShape)
                .background(p.bgElevated)
                .border(1.dp, p.borderHairline, dialogShape)
                .glassBorder(dialogShape)
        ) {
            // Top bar stays strictly above the SurfaceView (which uses setZOrderOnTop(true))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.bgPanel)
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                isConnected -> p.accentPlay
                                errorMessage != null -> p.accentArm
                                else -> p.accentAmber
                            }
                        )
                )
                Text(
                    text = target.displayName,
                    color = p.textPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "AAP Native UI",
                    color = p.accentPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(p.accentPrimary.copy(alpha = 0.14f))
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(p.bgSurface)
                        .clickable {
                            if (onLaunchExternalActivity()) {
                                onDismiss()
                            } else {
                                errorMessage = if (isZh) "该插件未提供独立 Activity 窗口" else "Plugin provides no standalone Activity window"
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        tint = p.textSecondary,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = if (isZh) "外部窗口" else "External",
                        color = p.textSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                IconToolButton(width = 26.dp, height = 26.dp, onClick = onDismiss) { fg ->
                    Icon(Icons.Default.Close, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
                }
            }

            // Embedded AAP SurfaceControlViewHost viewport
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color(0xFF0C0E13))
                    .padding(6.dp),
                contentAlignment = Alignment.Center
            ) {
                val availW = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
                val availH = with(density) { maxHeight.roundToPx() }.coerceAtLeast(1)

                val (targetW, targetH) = remember(availW, availH, preferredW, preferredH) {
                    if (preferredW > 0 && preferredH > 0) {
                        val scale = min(
                            1f,
                            min(availW.toFloat() / preferredW.toFloat(), availH.toFloat() / preferredH.toFloat())
                        )
                        val w = (preferredW * scale).roundToInt().coerceIn(240.coerceAtMost(availW), availW)
                        val h = (preferredH * scale).roundToInt().coerceIn(180.coerceAtMost(availH), availH)
                        w to h
                    } else {
                        availW to availH
                    }
                }

                if (!canEmbedSurface || surfaceClient == null || surfaceView == null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text(
                            text = if (isZh) "当前系统版本不支持内嵌 AAP 原生界面（需 Android 11+）"
                            else "Embedded AAP native GUI requires Android 11+ (API 30+)",
                            color = p.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                } else {
                    val widthDp = with(density) { targetW.toDp() }
                    val heightDp = with(density) { targetH.toDp() }

                    LaunchedEffect(surfaceClient, target) {
                        isConnecting = true
                        errorMessage = null
                        // Wait until the SurfaceView is attached to the Dialog window with a valid Display
                        var waited = 0
                        while (waited < 80 && (!surfaceView.isAttachedToWindow || surfaceView.display == null)) {
                            delay(20L)
                            waited++
                        }
                        if (!surfaceView.isAttachedToWindow || surfaceView.display == null) {
                            isConnecting = false
                            errorMessage = if (isZh) "插件视图挂载超时，请重试或点击右上角“外部窗口”"
                            else "Timed out attaching plugin surface; retry or tap External"
                            return@LaunchedEffect
                        }

                        // Query plugin's preferred GUI dimensions (non-fatal if plugin doesn't report one)
                        val pref = runCatching {
                            withTimeoutOrNull(2500L) {
                                surfaceClient.getPreferredSizeNoHandler(
                                    target.packageName,
                                    target.pluginId,
                                    target.instanceId
                                )
                            }
                        }.getOrNull()
                        if (pref != null && pref.size >= 2 && pref[0] > 0 && pref[1] > 0) {
                            preferredW = pref[0]
                            preferredH = pref[1]
                        }

                        val initW = if (preferredW > 0 && preferredH > 0) {
                            val s = min(1f, min(availW.toFloat() / preferredW, availH.toFloat() / preferredH))
                            (preferredW * s).roundToInt().coerceIn(240.coerceAtMost(availW), availW)
                        } else availW
                        val initH = if (preferredW > 0 && preferredH > 0) {
                            val s = min(1f, min(availW.toFloat() / preferredW, availH.toFloat() / preferredH))
                            (preferredH * s).roundToInt().coerceIn(180.coerceAtMost(availH), availH)
                        } else availH

                        lastRequestedW = initW
                        lastRequestedH = initH

                        val connectRes = runCatching {
                            withTimeoutOrNull(6000L) {
                                surfaceClient.connectUI(
                                    target.packageName,
                                    target.pluginId,
                                    target.instanceId,
                                    initW,
                                    initH
                                )
                                true
                            } ?: false
                        }
                        if (connectRes.isFailure) {
                            isConnecting = false
                            val msg = connectRes.exceptionOrNull()?.message ?: "unknown error"
                            errorMessage = if (isZh) {
                                "无法连接 AAP 插件原生界面：$msg"
                            } else {
                                "Could not connect to AAP native GUI: $msg"
                            }
                        } else if (connectRes.getOrNull() == false && !isConnected) {
                            isConnecting = false
                            errorMessage = if (isZh) {
                                "AAP 插件界面服务未响应，可尝试点击右上角“外部窗口”"
                            } else {
                                "AAP plugin view service did not respond; try External"
                            }
                        } else {
                            // Give SurfacePackage callback a brief grace period to arrive
                            var grace = 0
                            while (grace < 50 && !isConnected) {
                                delay(100L)
                                grace++
                            }
                            if (!isConnected) {
                                isConnecting = false
                                errorMessage = if (isZh) {
                                    "插件未返回原生画面（该插件可能未实现 AudioPluginViewFactory），可尝试“外部窗口”或使用机架参数滑块"
                                } else {
                                    "Plugin did not return a native surface; try External or rack sliders"
                                }
                            }
                        }
                    }

                    // Dynamically resize remote SurfaceControlViewHost when bounds or preferred size settle
                    LaunchedEffect(isConnected, targetW, targetH) {
                        if (isConnected && (targetW != lastRequestedW || targetH != lastRequestedH) && targetW > 64 && targetH > 64) {
                            lastRequestedW = targetW
                            lastRequestedH = targetH
                            runCatching {
                                surfaceClient.resizeUI(target.instanceId, targetW, targetH)
                            }
                        }
                    }

                    if (errorMessage == null) {
                        AndroidView(
                            factory = {
                                (surfaceView.parent as? ViewGroup)?.removeView(surfaceView)
                                surfaceView.layoutParams = FrameLayout.LayoutParams(targetW, targetH)
                                surfaceView
                            },
                            update = { view ->
                                val lp = view.layoutParams
                                if (lp == null || lp.width != targetW || lp.height != targetH) {
                                    view.layoutParams = FrameLayout.LayoutParams(targetW, targetH)
                                    view.requestLayout()
                                }
                            },
                            modifier = Modifier.size(widthDp, heightDp)
                        )
                    }

                    if (isConnecting && !isConnected && errorMessage == null) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                color = p.accentPrimary,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = if (isZh) "正在连接 ${target.displayName} 原生界面…" else "Connecting to ${target.displayName} GUI…",
                                color = p.textSecondary,
                                fontSize = 11.5.sp
                            )
                        }
                    }

                    errorMessage?.let { err ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Text(
                                text = err,
                                color = p.textSecondary,
                                fontSize = 12.sp
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(p.accentPrimary)
                                        .clickable {
                                            if (onLaunchExternalActivity()) {
                                                onDismiss()
                                            }
                                        }
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = if (isZh) "尝试外部窗口打开" else "Try External Window",
                                        color = p.onAccent,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(p.bgSurface)
                                        .clickable { onDismiss() }
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = if (isZh) "关闭" else "Close",
                                        color = p.textPrimary,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
