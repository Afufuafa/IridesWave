package com.irideswave.engine

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import com.irideswave.model.DiscoveredAapPlugin
import com.irideswave.model.ParameterModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.androidaudioplugin.AudioPluginException
import org.androidaudioplugin.PluginInformation
import org.androidaudioplugin.hosting.AudioPluginClientBase
import org.androidaudioplugin.hosting.AudioPluginHostHelper
import org.androidaudioplugin.hosting.InstanceState
import org.androidaudioplugin.hosting.NativeRemotePluginInstance
import java.util.concurrent.ConcurrentHashMap

/**
 * Sandboxed Android Audio Plugin (AAP v0.12.2) Host Manager.
 *
 * Responsibilities:
 *  - Discovers all installed AAP v0.12.2 plugins on the tablet (Vitaloid, Surge, Sfizz, Odin2, etc.)
 *  - Maintains per-(track, slot) isolated AudioPluginClientBase connections with per-slot locks
 *  - Detects remote plugin service crashes cleanly without crashing the DAW audio engine
 *  - Exposes preset enumeration/selection, binary state capture/restore, and GUI hosting hooks
 */
class AapHostManager(
    private val context: Context,
    private val onPluginCrashed: (trackIndex: Int, slotIndex: Int, pluginId: String) -> Unit
) : AutoCloseable {

    data class AapPresetInfo(
        val index: Int,
        val name: String
    )

    companion object {
        private val PRESET_NAME_ATTR_REGEX = Regex(
            """(?:preset_?name|program_?name|patch_?name|current_?preset_?name|current_?program_?name|voice_?name|bank_?preset|presetName|programName|patchName|preset|patch)\s*[:=]\s*["']([^"'<>\r\n]{1,96})["']""",
            RegexOption.IGNORE_CASE
        )
        private val PRESET_XML_TAG_REGEX = Regex(
            """<(?:preset|patch|program|voice)[^>]{0,120}\bname\s*=\s*["']([^"'<>\r\n]{1,96})["']""",
            RegexOption.IGNORE_CASE
        )
        private val PRESET_INDEX_ATTR_REGEX = Regex(
            """(?:current_?program|current_?preset|preset_?index|program_?index|currentProgram|currentPreset|presetIndex|programIndex)\s*[:=]\s*["']?(-?\d{1,4})["']?""",
            RegexOption.IGNORE_CASE
        )
        private val PRESET_TRIM_PREFIX_REGEX = Regex("""^\s*\d+\s*[:.\-/]\s*""")

        /**
         * Infers the currently active preset from raw AAP plugin state bytes (XML/JSON/text/binary/DX7).
         * Matches against the plugin's known preset list first, and falls back to explicit name tags.
         */
        fun inferPresetFromStateBytes(
            stateBytes: ByteArray?,
            presets: List<AapPresetInfo>
        ): AapPresetInfo? {
            if (stateBytes == null || stateBytes.isEmpty()) return null
            val limit = minOf(stateBytes.size, 256 * 1024)
            val text = String(stateBytes, 0, limit, Charsets.ISO_8859_1)

            fun normalizeName(s: String): String = s
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .trim()
                .replace(Regex("\\s+"), " ")

            fun matchByName(rawCandidate: String): AapPresetInfo? {
                val cand = normalizeName(rawCandidate)
                if (cand.isEmpty()) return null
                val candStripped = cand.replace(PRESET_TRIM_PREFIX_REGEX, "").trim()
                presets.firstOrNull { normalizeName(it.name).equals(cand, ignoreCase = true) }?.let { return it }
                if (candStripped.isNotEmpty()) {
                    presets.firstOrNull {
                        val pn = normalizeName(it.name)
                        val pnStripped = pn.replace(PRESET_TRIM_PREFIX_REGEX, "").trim()
                        pn.equals(candStripped, ignoreCase = true) ||
                            pnStripped.equals(candStripped, ignoreCase = true)
                    }?.let { return it }
                }
                return null
            }

            // 1. Explicit XML/JSON preset name attributes
            var extractedLabel: String? = null
            for (regex in listOf(PRESET_NAME_ATTR_REGEX, PRESET_XML_TAG_REGEX)) {
                for (m in regex.findAll(text)) {
                    val v = normalizeName(m.groupValues.getOrElse(1) { "" })
                    if (v.isBlank() || v.equals("true", true) || v.equals("false", true) || v.toIntOrNull() != null) continue
                    if (extractedLabel == null) extractedLabel = v
                    matchByName(v)?.let { return it }
                }
            }

            // 2. Explicit numeric program/preset index attribute
            PRESET_INDEX_ATTR_REGEX.find(text)?.let { m ->
                val idx = m.groupValues.getOrNull(1)?.toIntOrNull()
                if (idx != null && idx >= 0) {
                    presets.firstOrNull { it.index == idx }?.let { return it }
                    presets.getOrNull(idx)?.let { return it }
                }
            }

            // 3. Direct substring scan of known preset names inside state blob (works for binary/DX7/Vital/Surge states)
            if (presets.isNotEmpty()) {
                val lowerText = text.lowercase()
                var bestMatch: AapPresetInfo? = null
                var bestScore = 0
                for (preset in presets) {
                    val full = normalizeName(preset.name)
                    val stripped = full.replace(PRESET_TRIM_PREFIX_REGEX, "").trim()
                    val candidateKeys = listOf(full, stripped).filter { it.length >= 3 }.distinct()
                    for (key in candidateKeys) {
                        val keyLower = key.lowercase()
                        val pos = lowerText.indexOf(keyLower)
                        if (pos >= 0) {
                            val beforeOk = pos == 0 || !lowerText[pos - 1].isLetterOrDigit()
                            val endPos = pos + keyLower.length
                            val afterOk = endPos >= lowerText.length || !lowerText[endPos].isLetterOrDigit()
                            if (beforeOk && afterOk) {
                                val score = keyLower.length * 4 + (if (key == full) 2 else 0)
                                if (score > bestScore) {
                                    bestScore = score
                                    bestMatch = preset
                                }
                            }
                        }
                    }
                }
                if (bestMatch != null) return bestMatch
            }

            // 4. Fallback: explicit preset name found in state even if preset list is empty or user preset
            if (!extractedLabel.isNullOrBlank()) {
                return AapPresetInfo(index = -1, name = extractedLabel)
            }
            return null
        }
    }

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
    private val slots = ConcurrentHashMap<Pair<Int, Int>, BoundAapSlot>()
    private val slotLocks = ConcurrentHashMap<Pair<Int, Int>, Mutex>()
    @Volatile
    private var cachedPlugins: List<PluginInformation> = emptyList()

    private fun lockFor(trackIndex: Int, slotIndex: Int): Mutex =
        slotLocks.computeIfAbsent(trackIndex to slotIndex) { Mutex() }

    private fun disposeQuietly(instance: NativeRemotePluginInstance?, client: AudioPluginClientBase?) {
        if (instance != null) {
            runCatching {
                if (instance.state == InstanceState.ACTIVE) {
                    instance.deactivate()
                }
            }
            runCatching {
                if (instance.state != InstanceState.DESTROYED) {
                    instance.destroy()
                }
            }
        }
        if (client != null) {
            runCatching { client.dispose() }
                .onFailure { Log.e(tag, "Error disposing AAP client", it) }
        }
    }

    fun isSlotAlive(trackIndex: Int, slotIndex: Int): Boolean {
        val bound = slots[trackIndex to slotIndex] ?: return false
        return runCatching {
            val st = bound.instance.state
            bound.instance.instanceId >= 0 &&
                st != InstanceState.DESTROYED &&
                st != InstanceState.ERROR
        }.getOrDefault(false)
    }

    fun hasMatchingAliveSlot(trackIndex: Int, slotIndex: Int, pluginId: String): Boolean {
        val bound = slots[trackIndex to slotIndex] ?: return false
        return bound.pluginInfo.pluginId == pluginId && isSlotAlive(trackIndex, slotIndex)
    }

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
        lockFor(trackIndex, slotIndex).withLock {
            val info = cachedPlugins.firstOrNull { it.pluginId == pluginId }
                ?: run {
                    scanInstalledPlugins()
                    cachedPlugins.firstOrNull { it.pluginId == pluginId }
                } ?: return@withLock null

            releaseSlot(trackIndex, slotIndex)

            var created: BoundAapSlot? = null
            for (attempt in 0..1) {
                var client: AudioPluginClientBase? = null
                var instance: NativeRemotePluginInstance? = null
                try {
                    val attemptResult = withTimeoutOrNull(8000L) {
                        val c = AudioPluginClientBase(context)
                        client = c
                        Log.i(tag, "Connecting to AAP service ${info.packageName} for ${info.displayName} (attempt ${attempt + 1})")
                        c.connectToPluginService(info.packageName)
                        val inst = c.instantiateNativePlugin(info)
                        instance = inst
                        inst.prepare(4096, sampleRate, 0x10000)
                        BoundAapSlot(info, c, inst)
                    }
                    if (attemptResult != null) {
                        created = attemptResult
                        break
                    } else {
                        Log.w(tag, "Timed out connecting/instantiating AAP plugin ${info.pluginId} (attempt ${attempt + 1})")
                        disposeQuietly(instance, client)
                    }
                } catch (e: AudioPluginException) {
                    Log.w(tag, "Failed to instantiate AAP plugin ${info.pluginId} (attempt ${attempt + 1})", e)
                    disposeQuietly(instance, client)
                } catch (t: Throwable) {
                    if (t is CancellationException) {
                        disposeQuietly(instance, client)
                        throw t
                    }
                    Log.w(tag, "Transient error instantiating AAP plugin ${info.pluginId} (attempt ${attempt + 1})", t)
                    disposeQuietly(instance, client)
                }
                if (attempt == 0) {
                    delay(250L)
                }
            }

            val bound = created ?: return@withLock null
            val key = trackIndex to slotIndex
            bound.client.onDisconnectingListeners.add {
                val entry = slots.entries.firstOrNull { it.value.client === bound.client }
                if (entry != null) {
                    val (curTrack, curSlot) = entry.key
                    Log.w(tag, "AAP plugin process died: ${info.packageName} (${info.displayName})")
                    runCatching { bound.instance.state = InstanceState.ERROR }
                    slots.remove(entry.key, entry.value)
                    onPluginCrashed(curTrack, curSlot, pluginId)
                }
            }

            slots[key] = bound
            bound
        }
    }

    fun getSlot(trackIndex: Int, slotIndex: Int): BoundAapSlot? = slots[trackIndex to slotIndex]

    suspend fun listPresets(trackIndex: Int, slotIndex: Int): List<AapPresetInfo> = withContext(Dispatchers.IO) {
        lockFor(trackIndex, slotIndex).withLock {
            val bound = slots[trackIndex to slotIndex] ?: return@withLock emptyList()
            if (!isSlotAlive(trackIndex, slotIndex)) return@withLock emptyList()
            val count = runCatching { bound.instance.getPresetCount() }
                .getOrDefault(0)
                .coerceIn(0, 512)
            val result = ArrayList<AapPresetInfo>(count)
            for (i in 0 until count) {
                val name = runCatching { bound.instance.getPresetName(i) }
                    .getOrNull()
                    .orEmpty()
                    .ifBlank { "Preset ${i + 1}" }
                result.add(AapPresetInfo(index = i, name = name))
            }
            result
        }
    }

    suspend fun selectPreset(
        trackIndex: Int,
        slotIndex: Int,
        presetIndex: Int
    ): Pair<String?, List<ParameterModel>> = withContext(Dispatchers.IO) {
        lockFor(trackIndex, slotIndex).withLock {
            val bound = slots[trackIndex to slotIndex] ?: return@withLock (null to emptyList())
            if (!isSlotAlive(trackIndex, slotIndex)) return@withLock (null to emptyList())
            if (presetIndex < 0) return@withLock (null to readParameters(bound))
            val ok = runCatching {
                bound.instance.setCurrentPresetIndex(presetIndex)
                true
            }.onFailure {
                Log.w(tag, "Failed to select AAP preset $presetIndex on ($trackIndex,$slotIndex): ${it.message}")
            }.getOrDefault(false)
            if (!ok) return@withLock (null to readParameters(bound))
            val presetName = runCatching { bound.instance.getPresetName(presetIndex) }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
            delay(40L)
            presetName to readParameters(bound)
        }
    }

    suspend fun captureState(trackIndex: Int, slotIndex: Int): ByteArray? = withContext(Dispatchers.IO) {
        lockFor(trackIndex, slotIndex).withLock {
            val bound = slots[trackIndex to slotIndex] ?: return@withLock null
            if (!isSlotAlive(trackIndex, slotIndex)) return@withLock null
            runCatching {
                val sz = bound.instance.getStateSize()
                if (sz in 1..(4 * 1024 * 1024)) {
                    val buf = ByteArray(sz)
                    bound.instance.getState(buf)
                    buf
                } else {
                    null
                }
            }.onFailure {
                Log.w(tag, "Failed to capture AAP state on ($trackIndex,$slotIndex): ${it.message}")
            }.getOrNull()
        }
    }

    suspend fun restoreState(trackIndex: Int, slotIndex: Int, stateBytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
        if (stateBytes.isEmpty()) return@withContext false
        lockFor(trackIndex, slotIndex).withLock {
            val bound = slots[trackIndex to slotIndex] ?: return@withLock false
            if (!isSlotAlive(trackIndex, slotIndex)) return@withLock false
            runCatching {
                bound.instance.setState(stateBytes)
                true
            }.onFailure {
                Log.w(tag, "Failed to restore AAP state on ($trackIndex,$slotIndex): ${it.message}")
            }.getOrDefault(false)
        }
    }

    fun notifyParameterChanged(trackIndex: Int, slotIndex: Int, paramId: Int, value: Float) {
        val bound = slots[trackIndex to slotIndex] ?: return
        if (!isSlotAlive(trackIndex, slotIndex)) return
        runCatching {
            bound.instance.setCachedParameterValue(paramId, value.toDouble())
        }
    }

    fun getParameterValue(trackIndex: Int, slotIndex: Int, paramId: Int): Float? {
        val bound = slots[trackIndex to slotIndex] ?: return null
        if (!isSlotAlive(trackIndex, slotIndex)) return null
        return runCatching {
            val v = bound.instance.getParameterValue(paramId).toFloat()
            if (v.isFinite()) v else null
        }.getOrNull()
    }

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
            disposeQuietly(bound.instance, bound.client)
        }
    }

    fun releaseTrackSlots(trackIndex: Int) {
        slots.keys.toList()
            .filter { it.first == trackIndex }
            .forEach { (t, s) -> releaseSlot(t, s) }
    }

    /**
     * Releases all AAP slots on [removedTrackIndex] and shifts any higher track indices down by 1
     * to stay aligned with native `DawEngine::removeTrack`.
     */
    fun onTrackRemoved(removedTrackIndex: Int) {
        releaseTrackSlots(removedTrackIndex)
        val shifted = slots.keys.toList()
            .filter { it.first > removedTrackIndex }
            .sortedWith(compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second })
        for (oldKey in shifted) {
            val bound = slots.remove(oldKey) ?: continue
            val newKey = (oldKey.first - 1) to oldKey.second
            slots[newKey] = bound
            slotLocks.remove(oldKey)?.let { mutex ->
                slotLocks.putIfAbsent(newKey, mutex)
            }
        }
    }

    fun releaseAllSlots() {
        slots.keys.toList().forEach { (t, s) -> releaseSlot(t, s) }
    }

    override fun close() {
        releaseAllSlots()
    }
}
