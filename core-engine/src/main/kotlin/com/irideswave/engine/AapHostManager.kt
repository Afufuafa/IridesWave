package com.irideswave.engine

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import com.irideswave.model.DiscoveredAapPlugin
import com.irideswave.model.ParameterModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.androidaudioplugin.AudioPluginException
import org.androidaudioplugin.PluginInformation
import org.androidaudioplugin.hosting.AudioPluginClientBase
import org.androidaudioplugin.hosting.AudioPluginHostHelper
import org.androidaudioplugin.hosting.NativeRemotePluginInstance

/**
 * Sandboxed Android Audio Plugin (AAP v0.12.2) Host Manager.
 *
 * Responsibilities:
 *  - Discovers all installed AAP v0.12.2 plugins on the tablet (Vitaloid, Surge, Sfizz, Odin2, etc.)
 *  - Maintains per-(track, slot) isolated AudioPluginClientBase connections
 *  - Detects remote plugin service crashes cleanly without crashing the DAW audio engine
 *  - Exposes hooks for native AAP plugin GUI hosting (SurfaceControlViewHost / Compose)
 */
class AapHostManager(
    private val context: Context,
    private val onPluginCrashed: (trackIndex: Int, slotIndex: Int, pluginId: String) -> Unit
) : AutoCloseable {

    data class BoundAapSlot(
        val pluginInfo: PluginInformation,
        val client: AudioPluginClientBase,
        val instance: NativeRemotePluginInstance
    )

    data class AapGuiTarget(
        val trackIndex: Int,
        val slotIndex: Int,
        val packageName: String,
        val pluginId: String,
        val instanceId: Int,
        val displayName: String,
        val hasEmbeddedView: Boolean,
        val uiActivity: String?,
        val uiWeb: String?
    )

    private val tag = "AapHostManager"
    private val slots = mutableMapOf<Pair<Int, Int>, BoundAapSlot>()
    private var cachedPlugins: List<PluginInformation> = emptyList()

    suspend fun scanInstalledPlugins(): List<DiscoveredAapPlugin> = withContext(Dispatchers.IO) {
        val services = AudioPluginHostHelper.queryAudioPluginServices(context)
        val allPlugins = services.flatMap { it.plugins }
        cachedPlugins = allPlugins
        allPlugins.map { info ->
            val declaresGuiExt = info.extensions.any {
                it.uri?.contains("extensions/gui", ignoreCase = true) == true
            }
            DiscoveredAapPlugin(
                pluginId = info.pluginId ?: "",
                packageName = info.packageName,
                displayName = info.displayName,
                developer = info.developer ?: "",
                isInstrument = info.category?.contains("Instrument", ignoreCase = true) == true,
                hasGui = !info.uiViewFactory.isNullOrBlank() ||
                    !info.uiActivity.isNullOrBlank() ||
                    !info.uiWeb.isNullOrBlank() ||
                    declaresGuiExt
            )
        }
    }

    suspend fun instantiateForSlot(
        trackIndex: Int,
        slotIndex: Int,
        pluginId: String,
        sampleRate: Int
    ): BoundAapSlot? = withContext(Dispatchers.IO) {
        val info = cachedPlugins.firstOrNull { it.pluginId == pluginId }
            ?: run {
                scanInstalledPlugins()
                cachedPlugins.firstOrNull { it.pluginId == pluginId }
            } ?: return@withContext null

        releaseSlot(trackIndex, slotIndex)

        val client = AudioPluginClientBase(context)
        val instance = try {
            Log.i(tag, "Connecting to AAP service ${info.packageName} for ${info.displayName}")
            client.connectToPluginService(info.packageName)
            client.instantiateNativePlugin(info)
        } catch (e: AudioPluginException) {
            Log.e(tag, "Failed to instantiate AAP plugin ${info.pluginId}", e)
            client.dispose()
            return@withContext null
        }

        val key = trackIndex to slotIndex
        client.onDisconnectingListeners.add {
            if (slots[key]?.client === client) {
                Log.w(tag, "AAP plugin process died: ${info.packageName} (${info.displayName})")
                onPluginCrashed(trackIndex, slotIndex, pluginId)
            }
        }

        instance.prepare(4096, sampleRate, 0x10000)
        val bound = BoundAapSlot(info, client, instance)
        slots[key] = bound
        bound
    }

    fun getSlot(trackIndex: Int, slotIndex: Int): BoundAapSlot? = slots[trackIndex to slotIndex]

    fun readParameters(bound: BoundAapSlot, maxParams: Int = 48): List<ParameterModel> {
        val out = ArrayList<ParameterModel>()
        runCatching {
            val count = bound.instance.getParameterCount().coerceIn(0, maxParams)
            for (i in 0 until count) {
                val pi = bound.instance.getParameter(i) ?: continue
                val minV = pi.minimumValue.toFloat()
                val maxV = pi.maximumValue.toFloat().let { if (it > minV) it else minV + 1f }
                val rawCur = runCatching { bound.instance.getParameterValue(pi.id).toFloat() }
                    .getOrDefault(pi.defaultValue.toFloat())
                val cur = if (rawCur.isFinite()) rawCur.coerceIn(minV, maxV) else pi.defaultValue.toFloat().coerceIn(minV, maxV)
                out.add(
                    ParameterModel(
                        id = pi.id,
                        name = pi.name.ifBlank { "Param ${pi.id}" },
                        group = "AAP",
                        minValue = minV,
                        maxValue = maxV,
                        value = cur,
                        unit = ""
                    )
                )
            }
        }
        if (out.isEmpty()) {
            runCatching {
                bound.pluginInfo.parameters.take(maxParams).forEach { pi ->
                    val minV = pi.minimumValue.toFloat()
                    val maxV = pi.maximumValue.toFloat().let { if (it > minV) it else minV + 1f }
                    val cur = pi.defaultValue.toFloat().coerceIn(minV, maxV)
                    out.add(
                        ParameterModel(
                            id = pi.id,
                            name = pi.name.ifBlank { "Param ${pi.id}" },
                            group = "AAP",
                            minValue = minV,
                            maxValue = maxV,
                            value = cur,
                            unit = ""
                        )
                    )
                }
            }
        }
        return out
    }

    fun getGuiTarget(trackIndex: Int, slotIndex: Int): AapGuiTarget? {
        val bound = slots[trackIndex to slotIndex] ?: return null
        val info = bound.pluginInfo
        val pluginId = info.pluginId?.takeIf { it.isNotBlank() } ?: return null
        return AapGuiTarget(
            trackIndex = trackIndex,
            slotIndex = slotIndex,
            packageName = info.packageName,
            pluginId = pluginId,
            instanceId = bound.instance.instanceId,
            displayName = info.displayName.ifBlank { pluginId },
            hasEmbeddedView = !info.uiViewFactory.isNullOrBlank(),
            uiActivity = info.uiActivity?.takeIf { it.isNotBlank() },
            uiWeb = info.uiWeb?.takeIf { it.isNotBlank() }
        )
    }

    fun readParametersForSlot(trackIndex: Int, slotIndex: Int, maxParams: Int = 48): List<ParameterModel> {
        val bound = slots[trackIndex to slotIndex] ?: return emptyList()
        return readParameters(bound, maxParams)
    }

    /**
     * Launches the plugin's declared UI Activity (or its primary exported Activity as fallback)
     * with `pluginId` and `instanceId` extras.
     */
    fun launchActivityGui(
        launchContext: Context,
        trackIndex: Int,
        slotIndex: Int,
        allowFallbackMainActivity: Boolean = false
    ): Boolean {
        val bound = slots[trackIndex to slotIndex] ?: return false
        val pkg = bound.pluginInfo.packageName
        val declared = bound.pluginInfo.uiActivity?.takeIf { it.isNotBlank() }
        val activityClassName = declared ?: if (allowFallbackMainActivity) {
            runCatching {
                @Suppress("DEPRECATION")
                val pkgInfo = launchContext.packageManager.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES)
                pkgInfo.activities?.firstOrNull { it.exported }?.name
                    ?: pkgInfo.activities?.firstOrNull()?.name
            }.getOrNull()
        } else {
            null
        } ?: return false

        return runCatching {
            val resolvedCls = if (activityClassName.startsWith(".")) pkg + activityClassName else activityClassName
            val intent = Intent().apply {
                component = ComponentName(pkg, resolvedCls)
                putExtra("pluginId", bound.pluginInfo.pluginId)
                putExtra("instanceId", bound.instance.instanceId)
                if (launchContext !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            launchContext.startActivity(intent)
            true
        }.onFailure {
            Log.w(tag, "Failed to launch AAP Activity GUI for ${bound.pluginInfo.displayName}: ${it.message}")
        }.getOrDefault(false)
    }

    /**
     * Opens the remote AAP plugin's non-embedded UI fallback:
     *  1. If the plugin declares an AAP UI Activity (`uiActivity`), launches it cleanly with `pluginId` + `instanceId`.
     *  2. Otherwise triggers the AAP v0.12.2 remote GUI extension (`createGui` + `showGui`).
     */
    fun openPluginGui(trackIndex: Int, slotIndex: Int, launchContext: Context = context): Boolean {
        val bound = slots[trackIndex to slotIndex] ?: return false
        if (launchActivityGui(launchContext, trackIndex, slotIndex, allowFallbackMainActivity = false)) {
            return true
        }
        return runCatching {
            val guiId = bound.instance.createGui()
            if (guiId >= 0) {
                bound.instance.showGui(guiId)
                true
            } else {
                false
            }
        }.onFailure {
            Log.w(tag, "AAP native GUI open failed for ${bound.pluginInfo.displayName}: ${it.message}")
        }.getOrDefault(false)
    }

    fun releaseSlot(trackIndex: Int, slotIndex: Int) {
        slots.remove(trackIndex to slotIndex)?.let { bound ->
            try {
                bound.client.dispose()
            } catch (t: Throwable) {
                Log.e(tag, "Error disposing AAP client", t)
            }
        }
    }

    override fun close() {
        slots.keys.toList().forEach { (t, s) -> releaseSlot(t, s) }
    }
}
