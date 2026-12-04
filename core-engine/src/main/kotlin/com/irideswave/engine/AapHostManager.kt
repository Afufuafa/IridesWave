package com.irideswave.engine

import android.content.Context
import android.util.Log
import com.irideswave.model.DiscoveredAapPlugin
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

    private val tag = "AapHostManager"
    private val slots = mutableMapOf<Pair<Int, Int>, BoundAapSlot>()
    private var cachedPlugins: List<PluginInformation> = emptyList()

    suspend fun scanInstalledPlugins(): List<DiscoveredAapPlugin> = withContext(Dispatchers.IO) {
        val services = AudioPluginHostHelper.queryAudioPluginServices(context)
        val allPlugins = services.flatMap { it.plugins }
        cachedPlugins = allPlugins
        allPlugins.map { info ->
            DiscoveredAapPlugin(
                pluginId = info.pluginId ?: "",
                packageName = info.packageName,
                displayName = info.displayName,
                developer = info.developer ?: "",
                isInstrument = info.category?.contains("Instrument", ignoreCase = true) == true,
                hasGui = info.uiViewFactory != null || info.uiActivity != null || info.uiWeb != null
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
