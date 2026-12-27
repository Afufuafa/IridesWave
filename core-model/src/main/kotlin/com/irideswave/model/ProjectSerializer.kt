package com.irideswave.model

/**
 * Versioned zero-dependency JSON serializer, schema migrator & parser for IridesWave `.irides`
 * project files (Schema v5, backward-compatible with v1..v4 and forward-resilient with unknown
 * top-level extension passthrough) and `DawSettingsModel` user preferences.
 */
data class ProjectDecodeReport(
    val bundle: ProjectBundle,
    val sourceSchemaVersion: Int,
    val migratedFromLegacy: Boolean,
    val createdByNewerVersion: Boolean,
    val fileMinReaderVersion: Int,
    val fileAppVersion: String
)

object ProjectSerializer {

    const val CURRENT_SCHEMA_VERSION = 8
    const val APP_VERSION_TAG = "0.5.0"
    private const val MAX_PERSISTED_HISTORY_ENTRIES = 24

    private val KNOWN_PROJECT_ROOT_KEYS = setOf(
        "version", "schemaVersion", "minReaderVersion", "appVersion", "app", "name", "bpm",
        "timeSigNumerator", "timeSigDenominator", "scaleEnabled", "scaleRoot", "scaleType",
        "totalBars", "loopEnabled", "loopStartBeat", "loopEndBeat", "metronomeEnabled",
        "masterVolume", "workTimeSeconds", "editCount", "createdAtMs", "tracks", "masterInserts", "mixBuses",
        "aiChatHistory", "editHistory", "editHistoryCursor"
    )

    fun encodeProject(project: DawProjectModel): String =
        encodeProjectBundle(ProjectBundle(project = project))

    fun encodeProjectBundle(bundle: ProjectBundle): String = buildString {
        appendProjectObject(
            project = bundle.project,
            includeWaveformPeaks = true,
            aiChatHistory = bundle.aiChatHistory,
            editHistory = bundle.editHistory,
            editHistoryCursor = bundle.editHistoryCursor
        )
    }

    private fun StringBuilder.appendProjectObject(
        project: DawProjectModel,
        includeWaveformPeaks: Boolean,
        aiChatHistory: List<SavedAiChatMessage> = emptyList(),
        editHistory: List<HistoryEntry> = emptyList(),
        editHistoryCursor: Int = 0
    ) {
        append("{")
        append("\"version\":$CURRENT_SCHEMA_VERSION,")
        append("\"schemaVersion\":$CURRENT_SCHEMA_VERSION,")
        append("\"minReaderVersion\":${project.minReaderVersion.coerceAtLeast(if ((project.tracks.asSequence().map { it.mixRoute } + project.mixBuses.asSequence().map { it.route }).any { it.detectors.isNotEmpty() || it.lanes.isNotEmpty() || it.sends.any { s -> s.pan != 0f } }) 8 else if (project.mixBuses.isNotEmpty() || project.masterInserts.isNotEmpty() || project.tracks.any { it.mixRoute != MixRoute() }) 6 else 1)},")
        append("\"appVersion\":${jsonStr(APP_VERSION_TAG)},")
        append("\"app\":\"IridesWave\",")
        append("\"name\":${jsonStr(project.name)},")
        append("\"bpm\":${project.bpm},")
        append("\"timeSigNumerator\":${project.timeSigNumerator},")
        append("\"timeSigDenominator\":${project.timeSigDenominator},")
        append("\"scaleEnabled\":${project.scaleEnabled},")
        append("\"scaleRoot\":${project.scaleRoot},")
        append("\"scaleType\":${jsonStr(project.scaleType.name)},")
        append("\"totalBars\":${project.totalBars},")
        append("\"loopEnabled\":${project.loopEnabled},")
        append("\"loopStartBeat\":${project.loopStartBeat},")
        append("\"loopEndBeat\":${project.loopEndBeat},")
        append("\"metronomeEnabled\":${project.metronomeEnabled},")
        append("\"masterVolume\":${project.masterVolume},")
        append("\"workTimeSeconds\":${project.workTimeSeconds},")
        append("\"editCount\":${project.editCount},")
        append("\"createdAtMs\":${project.createdAtMs},")
        append("\"masterInserts\":["); appendDeviceItems(project.masterInserts); append("],")
        append("\"mixBuses\":[")
        project.mixBuses.forEachIndexed { i, bus ->
            if (i > 0) append(",")
            append("{\"id\":${jsonStr(bus.id)},\"name\":${jsonStr(bus.name)},\"kind\":${jsonStr(bus.kind.name)},")
            append("\"route\":${routeJson(bus.route)},\"volume\":${bus.volume},\"pan\":${bus.pan},")
            append("\"muted\":${bus.muted},\"solo\":${bus.solo},")
            append("\"colorHex\":${bus.colorHex},\"collapsed\":${bus.collapsed},\"devices\":[")
            appendDeviceItems(bus.devices); append("]}")
        }
        append("],\"tracks\":[")
        project.tracks.forEachIndexed { ti, t ->
            if (ti > 0) append(",")
            append("{")
            append("\"index\":${t.index},")
            append("\"trackUid\":${jsonStr(t.trackUid)},")
            if (t.mixRoute != MixRoute()) append("\"mixRoute\":${routeJson(t.mixRoute)},")
            append("\"trackType\":${jsonStr(t.trackType.name)},")
            if (t.groupId != null) append("\"groupId\":${jsonStr(t.groupId)},")
            append("\"groupCollapsed\":${t.groupCollapsed},")
            append("\"name\":${jsonStr(t.name)},")
            append("\"colorHex\":${t.colorHex},")
            append("\"volume\":${t.volume},")
            append("\"pan\":${t.pan},")
            append("\"muted\":${t.muted},")
            append("\"solo\":${t.solo},")
            append("\"armed\":${t.armed},")
            append("\"sendDelay\":${t.sendDelay},")
            append("\"sendReverb\":${t.sendReverb},")
            append("\"clips\":[")
            t.clips.forEachIndexed { ci, c ->
                if (ci > 0) append(",")
                append("{")
                append("\"id\":${jsonStr(c.id)},")
                append("\"name\":${jsonStr(c.name)},")
                append("\"colorHex\":${c.colorHex},")
                append("\"startBeat\":${c.startBeat},")
                append("\"lengthBeats\":${c.lengthBeats},")
                append("\"loopLengthBeats\":${c.loopLengthBeats},")
                append("\"looping\":${c.looping},")
                append("\"muted\":${c.muted},")
                append("\"clipGain\":${c.clipGain},")
                if (c.fadeInBeats > 1e-6) append("\"fadeInBeats\":${c.fadeInBeats},")
                if (c.fadeOutBeats > 1e-6) append("\"fadeOutBeats\":${c.fadeOutBeats},")
                if (kotlin.math.abs(c.fadeInCurve) > 1e-4f) append("\"fadeInCurve\":${c.fadeInCurve},")
                if (kotlin.math.abs(c.fadeOutCurve) > 1e-4f) append("\"fadeOutCurve\":${c.fadeOutCurve},")
                append("\"scaleEnabled\":${c.scaleEnabled},")
                append("\"scaleRoot\":${c.scaleRoot},")
                append("\"scaleType\":${jsonStr(c.scaleType.name)},")
                append("\"timeSigNumerator\":${c.timeSigNumerator},")
                append("\"timeSigDenominator\":${c.timeSigDenominator},")
                if (c.envelopes.isNotEmpty()) {
                    append("\"envelopes\":[")
                    c.envelopes.forEachIndexed { ei, lane ->
                        if (ei > 0) append(",")
                        append("{\"param\":${jsonStr(lane.param.name)},\"points\":[")
                        lane.points.forEachIndexed { pi, pt ->
                            if (pi > 0) append(",")
                            append("[${pt.beat},${pt.value}]")
                        }
                        append("]}")
                    }
                    append("],")
                }
                if (!c.audioFilePath.isNullOrBlank()) {
                    append("\"audioFilePath\":${jsonStr(c.audioFilePath)},")
                    append("\"audioOffsetSec\":${c.audioOffsetSec},")
                    append("\"audioDurationSec\":${c.audioDurationSec},")
                    append("\"flexEnabled\":${c.flexEnabled},")
                    append("\"flexMode\":${jsonStr(c.flexMode.name)},")
                    append("\"flexOriginalBpm\":${c.flexOriginalBpm},")
                    append("\"flexPitchSemitones\":${c.flexPitchSemitones},")
                    if (c.flexMarkers.isNotEmpty()) {
                        append("\"flexMarkers\":[")
                        c.flexMarkers.forEachIndexed { fi, fm ->
                            if (fi > 0) append(",")
                            append("[${fm.sourceSec},${fm.targetBeat}]")
                        }
                        append("],")
                    }
                    if (includeWaveformPeaks) {
                        append("\"waveformPeaks\":[")
                        c.waveformPeaks.forEachIndexed { wi, v ->
                            if (wi > 0) append(",")
                            append(v)
                        }
                        append("],")
                    }
                }
                append("\"notes\":[")
                c.notes.forEachIndexed { ni, n ->
                    if (ni > 0) append(",")
                    if (n.lyric.isNotEmpty()) {
                        append("[${n.id},${n.pitch},${n.startBeat},${n.durationBeats},${n.velocity},${n.channel},${jsonStr(n.lyric)}]")
                    } else {
                        append("[${n.id},${n.pitch},${n.startBeat},${n.durationBeats},${n.velocity},${n.channel}]")
                    }
                }
                append("]}")
            }
            append("],")
            append("\"devices\":[")
            appendDeviceItems(t.devices)
            append("]}")
        }
        append("]")
        if (aiChatHistory.isNotEmpty()) {
            append(",\"aiChatHistory\":")
            appendAiMessagesList(aiChatHistory)
        }
        if (editHistory.size > 1) {
            val safeCursor = editHistoryCursor.coerceIn(0, editHistory.lastIndex)
            val startIdx = (editHistory.size - MAX_PERSISTED_HISTORY_ENTRIES).coerceAtLeast(0)
            val trimmed = editHistory.subList(startIdx, editHistory.size)
            val adjCursor = (safeCursor - startIdx).coerceIn(0, trimmed.lastIndex)
            append(",\"editHistoryCursor\":$adjCursor,\"editHistory\":[")
            trimmed.forEachIndexed { hi, entry ->
                if (hi > 0) append(",")
                append("{\"id\":${entry.id},\"label\":${jsonStr(entry.label)},\"timestampMs\":${entry.timestampMs},\"snapshot\":")
                appendProjectObject(
                    project = entry.snapshot,
                    includeWaveformPeaks = false
                )
                append("}")
            }
            append("]")
        }
        if (project.unknownExtensionsJson.isNotEmpty()) {
            project.unknownExtensionsJson.forEach { (k, rawJsonVal) ->
                if (k !in KNOWN_PROJECT_ROOT_KEYS && rawJsonVal.isNotBlank()) {
                    append(",${jsonStr(k)}:$rawJsonVal")
                }
            }
        }
        append("}")
    }

    private fun StringBuilder.appendDeviceItems(devices: List<DeviceModel>) {
        devices.forEachIndexed { di, d ->
            if (di > 0) append(",")
            append("{")
            append("\"slotIndex\":${d.slotIndex},")
            append("\"pluginId\":${jsonStr(d.pluginId)},")
            append("\"packageName\":${jsonStr(d.packageName)},")
            if (d.sourcePath.isNotEmpty()) append("\"sourcePath\":${jsonStr(d.sourcePath)},")
            append("\"displayName\":${jsonStr(d.displayName)},")
            append("\"isInstrument\":${d.isInstrument},")
            append("\"bypassed\":${d.bypassed},")
            if (d.hasNativeGui) append("\"hasNativeGui\":true,")
            if (d.aapStateBase64.isNotEmpty()) append("\"aapStateBase64\":${jsonStr(d.aapStateBase64)},")
            if (d.aapPresetIndex >= 0) append("\"aapPresetIndex\":${d.aapPresetIndex},")
            if (d.aapPresetName.isNotEmpty()) append("\"aapPresetName\":${jsonStr(d.aapPresetName)},")
            append("\"backend\":${jsonStr(d.backend.name)},")
            val persistMeta = d.backend == DeviceBackend.LOCAL_CLAP_PLUGIN ||
                d.backend == DeviceBackend.REMOTE_LAN_BRIDGE ||
                d.backend == DeviceBackend.REMOTE_AAP_PLUGIN
            append("\"params\":[")
            d.parameters.forEachIndexed { pi, p ->
                if (pi > 0) append(",")
                if (persistMeta) {
                    append("[${p.id},${p.value},${p.minValue},${p.maxValue},${jsonStr(p.name)},${jsonStr(p.group)}]")
                } else {
                    append("[${p.id},${p.value}]")
                }
            }
            append("]}")
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun decodeDevices(raw: Any?): List<DeviceModel> {
        val devicesRaw = raw as? List<Map<String, Any?>> ?: emptyList()
        return devicesRaw.map { dm ->
            val paramsRaw = dm["params"] as? List<List<Any?>> ?: emptyList()
            val paramMap = paramsRaw.mapNotNull { arr ->
                if (arr.size < 2) null else arr[0].asInt(-1) to arr[1].asFloat(0f)
            }.toMap()
            val pluginId = dm["pluginId"] as? String ?: DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID
            val presetIdx = paramMap[27]?.toInt() ?: 0
            val backendName = dm["backend"] as? String ?: DeviceBackend.BUILTIN_WAVETABLE_AAP.name
            val backend = runCatching { DeviceBackend.valueOf(backendName) }
                .getOrDefault(DeviceBackend.BUILTIN_WAVETABLE_AAP)
            val baseParams = if (
                backend == DeviceBackend.LOCAL_CLAP_PLUGIN ||
                backend == DeviceBackend.REMOTE_LAN_BRIDGE ||
                backend == DeviceBackend.REMOTE_AAP_PLUGIN
            ) {
                paramsRaw.mapNotNull { arr ->
                    if (arr.size < 2) null else ParameterModel(
                        id = arr[0].asInt(0),
                        name = (arr.getOrNull(4) as? String)?.ifBlank { null } ?: "Param ${arr[0].asInt(0)}",
                        group = (arr.getOrNull(5) as? String)?.ifBlank { null } ?: "Plugin",
                        minValue = arr.getOrNull(2).asFloat(0f),
                        maxValue = arr.getOrNull(3).asFloat(1f).let { mx ->
                            val mn = arr.getOrNull(2).asFloat(0f)
                            if (mx > mn) mx else mn + 1f
                        },
                        value = arr[1].asFloat(0f)
                    )
                }
            } else if (backend == DeviceBackend.OPENUTAU_VOCAL) {
                val prof = paramMap[0]?.toInt() ?: 0
                DemoProjectFactory.defaultOpenUtauVocalParams(prof).map { base ->
                    val savedVal = paramMap[base.id]
                    if (savedVal != null) base.copy(value = savedVal) else base
                }
            } else {
                DemoProjectFactory.defaultParamsForPlugin(pluginId, presetIdx).map { base ->
                    val savedVal = paramMap[base.id]
                    if (savedVal != null) base.copy(value = savedVal) else base
                }
            }
            DeviceModel(
                slotIndex = dm["slotIndex"].asInt(0),
                pluginId = pluginId,
                packageName = dm["packageName"] as? String ?: "",
                sourcePath = dm["sourcePath"] as? String ?: "",
                displayName = dm["displayName"] as? String ?: "IridesWave Synth",
                isInstrument = dm["isInstrument"].asBool(true),
                bypassed = dm["bypassed"].asBool(false),
                hasNativeGui = dm["hasNativeGui"].asBool(false),
                backend = backend,
                parameters = baseParams,
                aapStateBase64 = dm["aapStateBase64"] as? String ?: "",
                aapPresetIndex = dm["aapPresetIndex"].asInt(-1),
                aapPresetName = dm["aapPresetName"] as? String ?: ""
            )
        }
    }

    private fun routeJson(r: MixRoute) = encodeAnyJson(mapOf("output" to r.output, "trim" to r.trim,
        "lanes" to r.lanes.map { l -> mapOf("param" to l.parameter.name,"send" to l.sendBusId,"read" to l.enabled,"points" to l.points.map { listOf(it.beat,it.value) }) },
        "detectors" to r.detectors.map { mapOf("busId" to it.busId,"slot" to it.slot,"gain" to it.gain,"pre" to it.preFader) },
        "sends" to r.sends.map { mapOf("busId" to it.busId, "level" to it.level, "preFader" to it.preFader, "pan" to it.pan) },
        "deviceLanes" to r.deviceLanes.map { l -> mapOf("slot" to l.slotIndex, "param" to l.paramId, "read" to l.enabled, "key" to l.deviceKey, "pname" to l.paramName, "dname" to l.deviceName, "points" to l.points.map { listOf(it.beat, it.value) }) }))

    private fun decodeRoute(raw: Any?): MixRoute {
        val r = raw as? Map<*, *> ?: return MixRoute()
        return MixRoute(r["output"] as? String, (r["sends"] as? List<*>).orEmpty().map { item ->
            val m = item as Map<*, *>
            MixSend(m["busId"] as String, m["level"].asFloat(0f), m["preFader"].asBool(false), m["pan"].asFloat(0f).coerceIn(-1f, 1f))
        }, r["trim"].asFloat(1f), (r["detectors"] as? List<*>).orEmpty().map { entry ->
            val d = entry as Map<*, *>
            DetectorSend(d["busId"] as String,d["slot"].asInt(-1),d["gain"].asFloat(1f),d["pre"].asBool(true))
        }, (r["lanes"] as? List<*>).orEmpty().map { item ->
            val l=item as Map<*, *>
            MixLane(MixParameter.valueOf(l["param"] as String),l["send"] as? String,(l["points"] as List<*>).map { pair ->
                val pt=pair as List<*>; MixPoint((pt[0] as Number).toDouble(),(pt[1] as Number).toFloat())
            }, l["read"].asBool(true))
        }, (r["deviceLanes"] as? List<*>).orEmpty().map { item ->
            val l = item as Map<*, *>
            DeviceParamLane(l["slot"].asInt(-1), l["param"].asInt(-1), (l["points"] as? List<*>).orEmpty().map { pair ->
                val pt = pair as List<*>; MixPoint((pt[0] as Number).toDouble(), (pt[1] as Number).toFloat())
            }, l["read"].asBool(true), (l["key"] as? String).orEmpty(), (l["pname"] as? String).orEmpty(), (l["dname"] as? String).orEmpty())
        })
    }

    fun decodeProject(json: String): DawProjectModel = decodeProjectBundle(json).project

    fun decodeProjectBundle(json: String): ProjectBundle = decodeProjectBundleWithReport(json).bundle

    @Suppress("UNCHECKED_CAST")
    fun decodeProjectBundleWithReport(json: String): ProjectDecodeReport {
        val rawRoot = MiniJsonParser(json).parseObject()
        val sourceVersion = (rawRoot["schemaVersion"] as? Number)?.toInt()
            ?: (rawRoot["version"] as? Number)?.toInt()
            ?: 1
        val fileMinReader = rawRoot["minReaderVersion"].asInt(1).coerceAtLeast(1)
        val fileAppVersion = (rawRoot["appVersion"] as? String)?.trim().orEmpty()
        val root = migrateLegacyRootMap(rawRoot, sourceVersion)
        val project = decodeProjectObject(root, emptyMap(), sourceVersion, fileMinReader, fileAppVersion)
        val peaksByPath = HashMap<String, List<Float>>()
        project.tracks.forEach { t ->
            t.clips.forEach { c ->
                val p = c.audioFilePath
                if (!p.isNullOrBlank() && c.waveformPeaks.isNotEmpty() && p !in peaksByPath) {
                    peaksByPath[p] = c.waveformPeaks
                }
            }
        }
        val aiChatHistory = decodeAiMessagesRaw(root["aiChatHistory"] as? List<Map<String, Any?>>)
        val rawHist = root["editHistory"] as? List<Map<String, Any?>> ?: emptyList()
        val editHistory = rawHist.mapNotNull { hm ->
            val snapMap = hm["snapshot"] as? Map<String, Any?> ?: return@mapNotNull null
            HistoryEntry(
                id = hm["id"].asLong(0L),
                label = hm["label"] as? String ?: "Edit",
                timestampMs = hm["timestampMs"].asLong(0L),
                snapshot = decodeProjectObject(migrateLegacyRootMap(snapMap, sourceVersion), peaksByPath, sourceVersion, 1, fileAppVersion)
            )
        }
        val histCursor = if (editHistory.isNotEmpty()) {
            root["editHistoryCursor"].asInt(editHistory.lastIndex).coerceIn(0, editHistory.lastIndex)
        } else 0
        val bundle = ProjectBundle(
            project = project,
            aiChatHistory = aiChatHistory,
            editHistory = editHistory,
            editHistoryCursor = histCursor
        )
        return ProjectDecodeReport(
            bundle = bundle,
            sourceSchemaVersion = sourceVersion,
            migratedFromLegacy = sourceVersion < CURRENT_SCHEMA_VERSION,
            createdByNewerVersion = sourceVersion > CURRENT_SCHEMA_VERSION,
            fileMinReaderVersion = fileMinReader,
            fileAppVersion = fileAppVersion
        )
    }

    /**
     * Explicit schema migration pipeline (v1 -> v2 -> v3 -> v4 -> v5).
     * Mutates only a shallow copy of the parsed JSON map so legacy projects upgrade deterministically.
     */
    @Suppress("UNCHECKED_CAST")
    private fun migrateLegacyRootMap(raw: Map<String, Any?>, sourceVersion: Int): Map<String, Any?> {
        if (sourceVersion >= CURRENT_SCHEMA_VERSION) return raw
        val out = LinkedHashMap<String, Any?>(raw)
        // v1 -> v2: ensure time signature & scale defaults exist
        if (sourceVersion < 2) {
            out.putIfAbsent("timeSigNumerator", 4)
            out.putIfAbsent("timeSigDenominator", 4)
            out.putIfAbsent("scaleEnabled", false)
            out.putIfAbsent("scaleRoot", 0)
            out.putIfAbsent("scaleType", ScaleType.MAJOR.name)
        }
        // v2 -> v3: ensure loop bounds and work metadata are valid
        if (sourceVersion < 3) {
            out.putIfAbsent("loopStartBeat", 0.0)
            out.putIfAbsent("loopEndBeat", 32.0)
            out.putIfAbsent("workTimeSeconds", 0L)
            out.putIfAbsent("editCount", 0)
        }
        // v3 -> v4: ensure tracks carry trackUid and inferred trackType (AUDIO/VOCAL/MIDI)
        val rawTracks = (out["tracks"] as? List<Map<String, Any?>>).orEmpty()
        if (sourceVersion < 4 && rawTracks.isNotEmpty()) {
            out["tracks"] = rawTracks.mapIndexed { idx, tm ->
                val tCopy = LinkedHashMap<String, Any?>(tm)
                tCopy.putIfAbsent("trackUid", "trk_$idx")
                if (tCopy["trackType"] == null) {
                    val clips = (tCopy["clips"] as? List<Map<String, Any?>>).orEmpty()
                    val devs = (tCopy["devices"] as? List<Map<String, Any?>>).orEmpty()
                    val hasVocal = devs.any { (it["backend"] as? String) == DeviceBackend.OPENUTAU_VOCAL.name }
                    val hasAudio = clips.isNotEmpty() && clips.all { !(it["audioFilePath"] as? String).isNullOrBlank() }
                    tCopy["trackType"] = when {
                        hasVocal -> TrackType.VOCAL.name
                        hasAudio -> TrackType.AUDIO.name
                        else -> TrackType.MIDI.name
                    }
                }
                tCopy
            }
        }
        // v4 -> v5: schemaVersion & minReaderVersion normalization (fades default to 0.0)
        out["schemaVersion"] = CURRENT_SCHEMA_VERSION
        out["version"] = CURRENT_SCHEMA_VERSION
        out.putIfAbsent("minReaderVersion", 1)
        return out
    }

    @Suppress("UNCHECKED_CAST")
    private fun decodeProjectObject(
        root: Map<String, Any?>,
        peakFallbackByPath: Map<String, List<Float>>,
        sourceSchemaVersion: Int = CURRENT_SCHEMA_VERSION,
        fileMinReaderVersion: Int = 1,
        fileAppVersion: String = APP_VERSION_TAG
    ): DawProjectModel {
        val tracksRaw = root["tracks"] as? List<Map<String, Any?>> ?: emptyList()
        val tracks = tracksRaw.mapIndexed { idx, tm ->
            val clipsRaw = tm["clips"] as? List<Map<String, Any?>> ?: emptyList()
            val clips = clipsRaw.map { cm ->
                val notesRaw = cm["notes"] as? List<List<Any?>> ?: emptyList()
                val notes = MidiNoteIdGenerator.ensureUnique(
                    notesRaw.mapNotNull { arr ->
                        if (arr.size < 5) null else MidiNoteModel(
                            id = arr[0].asLong(0L),
                            pitch = arr[1].asInt(60).coerceIn(0, 127),
                            startBeat = arr[2].asDouble(0.0).coerceAtLeast(0.0),
                            durationBeats = arr[3].asDouble(0.25).coerceAtLeast(0.0625),
                            velocity = arr[4].asFloat(0.85f).coerceIn(0.05f, 1f),
                            channel = if (arr.size > 5) arr[5].asInt(0) else 0,
                            lyric = (arr.getOrNull(6) as? String)?.take(16) ?: ""
                        )
                    }
                )
                val peaksRaw = cm["waveformPeaks"] as? List<Any?> ?: emptyList()
                val audioPath = cm["audioFilePath"] as? String
                val peaks = if (peaksRaw.isNotEmpty()) {
                    peaksRaw.map { it.asFloat(0f).coerceIn(0f, 1f) }
                } else if (!audioPath.isNullOrBlank()) {
                    peakFallbackByPath[audioPath].orEmpty()
                } else {
                    emptyList()
                }
                val envRaw = cm["envelopes"] as? List<Map<String, Any?>> ?: emptyList()
                val envelopes = envRaw.mapNotNull { em ->
                    val paramName = em["param"] as? String ?: return@mapNotNull null
                    val param = runCatching { EnvelopeParamType.valueOf(paramName) }.getOrNull() ?: return@mapNotNull null
                    val ptsRaw = em["points"] as? List<List<Any?>> ?: emptyList()
                    val pts = ptsRaw.mapNotNull { arr ->
                        if (arr.size < 2) null
                        else EnvelopePoint(arr[0].asDouble(0.0).coerceAtLeast(0.0), arr[1].asFloat(0.5f).coerceIn(0f, 1f))
                    }.sortedBy { it.beat }
                    ClipEnvelopeLane(param, pts)
                }
                MidiClipModel(
                    id = cm["id"] as? String ?: "clip_${idx}_${System.nanoTime()}",
                    name = cm["name"] as? String ?: "Clip",
                    colorHex = cm["colorHex"].asLong(0xFF879ED1),
                    startBeat = cm["startBeat"].asDouble(0.0).coerceAtLeast(0.0),
                    lengthBeats = cm["lengthBeats"].asDouble(4.0).coerceAtLeast(0.125),
                    loopLengthBeats = cm["loopLengthBeats"].asDouble(4.0).coerceAtLeast(0.125),
                    looping = cm["looping"].asBool(true),
                    muted = cm["muted"].asBool(false),
                    clipGain = cm["clipGain"].asFloat(1.0f).coerceIn(0.1f, 2.0f),
                    fadeInBeats = cm["fadeInBeats"].asDouble(0.0).coerceAtLeast(0.0),
                    fadeOutBeats = cm["fadeOutBeats"].asDouble(0.0).coerceAtLeast(0.0),
                    fadeInCurve = cm["fadeInCurve"].asFloat(0.0f).coerceIn(-1f, 1f),
                    fadeOutCurve = cm["fadeOutCurve"].asFloat(0.0f).coerceIn(-1f, 1f),
                    scaleEnabled = cm["scaleEnabled"].asBool(false),
                    scaleRoot = cm["scaleRoot"].asInt(0).coerceIn(0, 11),
                    scaleType = runCatching { ScaleType.valueOf(cm["scaleType"] as String) }.getOrDefault(ScaleType.MAJOR),
                    timeSigNumerator = cm["timeSigNumerator"].asInt(4).coerceIn(1, 16),
                    timeSigDenominator = cm["timeSigDenominator"].asInt(4).coerceIn(2, 16),
                    envelopes = envelopes,
                    audioFilePath = cm["audioFilePath"] as? String,
                    audioOffsetSec = cm["audioOffsetSec"].asDouble(0.0).coerceAtLeast(0.0),
                    audioDurationSec = cm["audioDurationSec"].asDouble(0.0).coerceAtLeast(0.0),
                    flexEnabled = cm["flexEnabled"].asBool(false),
                    flexMode = runCatching { FlexSyncMode.valueOf(cm["flexMode"] as String) }.getOrDefault(FlexSyncMode.BEAT_SLICE),
                    flexOriginalBpm = cm["flexOriginalBpm"].asDouble(120.0).coerceIn(40.0, 240.0),
                    flexPitchSemitones = cm["flexPitchSemitones"].asFloat(0.0f).coerceIn(-12f, 12f),
                    flexMarkers = (cm["flexMarkers"] as? List<List<Any?>>).orEmpty().mapNotNull { arr ->
                        if (arr.size < 2) null else FlexMarker(
                            sourceSec = arr[0].asDouble(0.0).coerceAtLeast(0.0),
                            targetBeat = arr[1].asDouble(0.0).coerceAtLeast(0.0)
                        )
                    }.sortedBy { it.targetBeat },
                    waveformPeaks = peaks,
                    notes = notes
                )
            }

            val trackType = runCatching { TrackType.valueOf(tm["trackType"] as String) }.getOrDefault(TrackType.MIDI)
            val devices = decodeDevices(tm["devices"]).let { list ->
                if (list.isNotEmpty() || trackType != TrackType.MIDI) list
                else listOf(
                    DeviceModel(
                        slotIndex = 0,
                        pluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID,
                        displayName = "IridesWave Synth",
                        isInstrument = true,
                        backend = DeviceBackend.BUILTIN_WAVETABLE_AAP,
                        parameters = DemoProjectFactory.defaultWavetableParams(1)
                    )
                )
            }

            val effectiveTrackType = if (trackType == TrackType.MIDI && devices.any { it.backend == DeviceBackend.OPENUTAU_VOCAL }) {
                TrackType.VOCAL
            } else {
                trackType
            }

            TrackModel(
                index = idx,
                name = tm["name"] as? String ?: "Track ${idx + 1}",
                colorHex = tm["colorHex"].asLong(0xFF879ED1),
                trackUid = tm["trackUid"] as? String ?: "trk_$idx",
                trackType = effectiveTrackType,
                groupId = tm["groupId"] as? String,
                groupCollapsed = tm["groupCollapsed"].asBool(false),
                volume = tm["volume"].asFloat(0.85f).coerceIn(0f, 1.5f),
                pan = tm["pan"].asFloat(0f).coerceIn(-1f, 1f),
                muted = tm["muted"].asBool(false),
                solo = tm["solo"].asBool(false),
                armed = tm["armed"].asBool(false),
                sendDelay = tm["sendDelay"].asFloat(0.0f).coerceIn(0f, 1f),
                sendReverb = tm["sendReverb"].asFloat(0.0f).coerceIn(0f, 1f),
                clips = clips,
                devices = devices, mixRoute = decodeRoute(tm["mixRoute"])
            )
        }

        val buses = (root["mixBuses"] as? List<*>).orEmpty().map { item ->
            val b = item as Map<*, *>
            MixBus(b["id"] as String, b["name"] as String, MixBusKind.valueOf(b["kind"] as String),
                decodeRoute(b["route"]), b["volume"].asFloat(1f), b["pan"].asFloat(0f),
                b["muted"].asBool(false), b["solo"].asBool(false), decodeDevices(b["devices"]),
                b["colorHex"].asLong(0xFFA296D4L), b["collapsed"].asBool(false))
        }
        require(MixerRouting.orderedBuses(buses, tracks.map { it.mixRoute }) != null) { "Invalid mixer routing" }
        val unknownExts = LinkedHashMap<String, String>()
        root.forEach { (k, v) ->
            if (k !in KNOWN_PROJECT_ROOT_KEYS && v != null) {
                unknownExts[k] = encodeAnyJson(v)
            }
        }

        // Legacy GROUP tracks become real group buses here, so the rest of the app only ever sees
        // tracks plus buses (single source of truth for submixes, no double gain staging).
        return MixerRouting.migrateGroupTracks(DawProjectModel(
            name = root["name"] as? String ?: "Untitled",
            bpm = root["bpm"].asDouble(124.0).coerceIn(40.0, 240.0),
            timeSigNumerator = root["timeSigNumerator"].asInt(4).coerceIn(1, 16),
            timeSigDenominator = root["timeSigDenominator"].asInt(4).coerceIn(2, 16),
            scaleEnabled = root["scaleEnabled"].asBool(false),
            scaleRoot = root["scaleRoot"].asInt(0).coerceIn(0, 11),
            scaleType = runCatching { ScaleType.valueOf(root["scaleType"] as String) }.getOrDefault(ScaleType.MAJOR),
            totalBars = root["totalBars"].asInt(16).coerceAtLeast(4),
            loopEnabled = root["loopEnabled"].asBool(true),
            loopStartBeat = root["loopStartBeat"].asDouble(0.0).coerceAtLeast(0.0),
            loopEndBeat = root["loopEndBeat"].asDouble(32.0).coerceAtLeast(1.0),
            metronomeEnabled = root["metronomeEnabled"].asBool(false),
            masterVolume = root["masterVolume"].asFloat(0.90f).coerceIn(0f, 1.5f),
            workTimeSeconds = root["workTimeSeconds"].asLong(0L).coerceAtLeast(0L),
            editCount = root["editCount"].asInt(0).coerceAtLeast(0),
            createdAtMs = root["createdAtMs"].asLong(0L).coerceAtLeast(0L),
            schemaVersion = sourceSchemaVersion,
            minReaderVersion = fileMinReaderVersion,
            appVersion = fileAppVersion.ifBlank { APP_VERSION_TAG },
            unknownExtensionsJson = unknownExts,
            tracks = tracks, mixBuses = buses, masterInserts = decodeDevices(root["masterInserts"])
        ))
    }

    fun encodeFolders(folders: List<ProjectFolder>, assignments: Map<String, String>): String = buildString {
        append("{\"folders\":[")
        folders.forEachIndexed { idx, f ->
            if (idx > 0) append(",")
            append("{\"id\":${jsonStr(f.id)},\"name\":${jsonStr(f.name)},\"colorHex\":${f.colorHex}")
            if (!f.parentId.isNullOrBlank()) append(",\"parentId\":${jsonStr(f.parentId)}")
            append("}")
        }
        append("],\"assignments\":{")
        var first = true
        assignments.forEach { (fileName, folderId) ->
            if (!first) append(",")
            first = false
            append("${jsonStr(fileName)}:${jsonStr(folderId)}")
        }
        append("}}")
    }

    @Suppress("UNCHECKED_CAST")
    fun decodeFolders(json: String): Pair<List<ProjectFolder>, Map<String, String>> {
        val root = MiniJsonParser(json).parseObject()
        val fRaw = root["folders"] as? List<Map<String, Any?>> ?: emptyList()
        val folders = fRaw.mapNotNull { fm ->
            val id = fm["id"] as? String ?: return@mapNotNull null
            val name = fm["name"] as? String ?: "Folder"
            val parentId = (fm["parentId"] as? String)?.takeIf { it.isNotBlank() }
            ProjectFolder(id = id, name = name, colorHex = fm["colorHex"].asLong(0xFF879ED1), parentId = parentId)
        }
        val aRaw = root["assignments"] as? Map<String, Any?> ?: emptyMap()
        val assigns = LinkedHashMap<String, String>()
        aRaw.forEach { (k, v) -> if (v is String) assigns[k] = v }
        return folders to assigns
    }

    fun encodeSnapshotMetas(list: List<ProjectSnapshotMeta>): String = buildString {
        append("{\"snapshots\":[")
        list.forEachIndexed { idx, s ->
            if (idx > 0) append(",")
            append("{")
            append("\"id\":${jsonStr(s.id)},")
            append("\"label\":${jsonStr(s.label)},")
            append("\"timestampMs\":${s.timestampMs},")
            append("\"bpm\":${s.bpm},")
            append("\"trackCount\":${s.trackCount},")
            append("\"clipCount\":${s.clipCount},")
            append("\"noteCount\":${s.noteCount},")
            append("\"isAuto\":${s.isAuto}")
            append("}")
        }
        append("]}")
    }

    @Suppress("UNCHECKED_CAST")
    fun decodeSnapshotMetas(json: String): List<ProjectSnapshotMeta> {
        val root = runCatching { MiniJsonParser(json).parseObject() }.getOrNull() ?: return emptyList()
        val raw = root["snapshots"] as? List<Map<String, Any?>> ?: return emptyList()
        return raw.mapNotNull { sm ->
            val id = (sm["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            ProjectSnapshotMeta(
                id = id,
                label = (sm["label"] as? String)?.trim()?.ifBlank { "Snapshot" } ?: "Snapshot",
                timestampMs = sm["timestampMs"].asLong(0L),
                bpm = sm["bpm"].asDouble(124.0),
                trackCount = sm["trackCount"].asInt(0),
                clipCount = sm["clipCount"].asInt(0),
                noteCount = sm["noteCount"].asInt(0),
                isAuto = sm["isAuto"].asBool(false)
            )
        }
    }

    fun encodeSettings(s: DawSettingsModel): String = buildString {
        append("{")
        append("\"version\":$CURRENT_SCHEMA_VERSION,")
        append("\"language\":${jsonStr(s.language.name)},")
        append("\"surfaceSkin\":${jsonStr(s.surfaceSkin.name)},")
        append("\"accentPreset\":${jsonStr(s.accentPreset.name)},")
        append("\"useDynamicMonetColor\":${s.useDynamicMonetColor},")
        if (s.customAccentColorHex != null) append("\"customAccentColorHex\":${s.customAccentColorHex},")
        append("\"glassOpacity\":${s.glassOpacity},")
        append("\"glassGlowIntensity\":${s.glassGlowIntensity},")
        append("\"cornerRadiusScale\":${s.cornerRadiusScale},")
        append("\"surfaceContrast\":${s.surfaceContrast},")
        append("\"surfaceTintHue\":${s.surfaceTintHue},")
        append("\"surfaceTintStrength\":${s.surfaceTintStrength},")
        append("\"surfaceWarmth\":${s.surfaceWarmth},")
        append("\"surfaceBrightness\":${s.surfaceBrightness},")
        append("\"accentSaturation\":${s.accentSaturation},")
        if (s.customSecondaryAccentHex != null) append("\"customSecondaryAccentHex\":${s.customSecondaryAccentHex},")
        append("\"backdropPreset\":${jsonStr(s.backdropPreset.name)},")
        append("\"customBackdropColor1Hex\":${s.customBackdropColor1Hex},")
        append("\"customBackdropColor2Hex\":${s.customBackdropColor2Hex},")
        append("\"customBackdropImagePath\":${jsonStr(s.customBackdropImagePath)},")
        append("\"backdropDimOpacity\":${s.backdropDimOpacity},")
        append("\"backdropBlurDp\":${s.backdropBlurDp},")
        append("\"backdropSaturation\":${s.backdropSaturation},")
        append("\"backdropScale\":${s.backdropScale},")
        append("\"paneGlassOpacity\":${s.paneGlassOpacity},")
        append("\"paneGlassBlurDp\":${s.paneGlassBlurDp},")
        append("\"uiScale\":${s.uiScale},")
        append("\"uiButtonScale\":${s.uiButtonScale},")
        append("\"uiSpacingScale\":${s.uiSpacingScale},")
        append("\"recordOnlyMetronome\":${s.recordOnlyMetronome},")
        append("\"skipCountInWhenPlaying\":${s.skipCountInWhenPlaying},")
        append("\"animationSpeed\":${jsonStr(s.animationSpeed.name)},")
        append("\"trackColorMode\":${jsonStr(s.trackColorMode.name)},")
        append("\"fixedTrackColorHex\":${s.fixedTrackColorHex},")
        append("\"trackColorPalette\":${jsonStr(s.trackColorPalette.name)},")
        append("\"clipNotePreviewColorMode\":${jsonStr(s.clipNotePreviewColorMode.name)},")
        append("\"pianoRollShowVocalWaveform\":${s.pianoRollShowVocalWaveform},")
        append("\"bufferMultiplier\":${s.bufferMultiplier},")
        append("\"defaultGridSnap\":${jsonStr(s.defaultGridSnap.name)},")
        append("\"clipGridSnap\":${jsonStr(s.clipGridSnap.name)},")
        append("\"clipSnapEnabled\":${s.clipSnapEnabled},")
        append("\"noteSnapEnabled\":${s.noteSnapEnabled},")
        append("\"snapSensitivity\":${s.snapSensitivity},")
        append("\"trackHeightMode\":${jsonStr(s.trackHeightMode.name)},")
        append("\"trackHeightDp\":${s.trackHeightDp},")
        append("\"playheadFollowMode\":${jsonStr(s.playheadFollowMode.name)},")
        append("\"auditionNotes\":${s.auditionNotesInPianoRoll},")
        append("\"showKeyLabels\":${s.showKeyLabelsOnPiano},")
        append("\"pianoSustainMode\":${jsonStr(s.pianoSustainMode.name)},")
        append("\"pianoAftertouchEnabled\":${s.pianoAftertouchEnabled},")
        append("\"pianoAftertouchYTarget\":${jsonStr(s.pianoAftertouchYTarget.name)},")
        append("\"pianoAftertouchXTarget\":${jsonStr(s.pianoAftertouchXTarget.name)},")
        append("\"pianoVibratoRangeSemitones\":${s.pianoVibratoRangeSemitones},")
        append("\"pianoAftertouchSensitivity\":${s.pianoAftertouchSensitivity},")
        append("\"clipDoubleTapAction\":${jsonStr(s.clipDoubleTapAction.name)},")
        append("\"trackDoubleTapAction\":${jsonStr(s.trackDoubleTapAction.name)},")
        append("\"pluginDoubleTapAction\":${jsonStr(s.pluginDoubleTapAction.name)},")
        append("\"newClipLoopByDefault\":${s.newClipLoopByDefault},")
        append("\"showLyricsOnMidiClips\":${s.showLyricsOnMidiClips},")
        append("\"autoPauseAfterLastClip\":${s.autoPauseAfterLastClip},")
        append("\"twoFingerTapAction\":${jsonStr(s.twoFingerTapAction.name)},")
        append("\"threeFingerTapAction\":${jsonStr(s.threeFingerTapAction.name)},")
        append("\"multiFingerSwipeAction\":${jsonStr(s.multiFingerSwipeAction.name)},")
        append("\"fourFingerSwipeAction\":${jsonStr(s.fourFingerSwipeAction.name)},")
        append("\"audioOutputDeviceId\":${s.audioOutputDeviceId},")
        append("\"audioInputDeviceId\":${s.audioInputDeviceId},")
        append("\"audioInputChannelMode\":${jsonStr(s.audioInputChannelMode.name)},")
        append("\"midiInputDeviceId\":${s.midiInputDeviceId},")
        append("\"midiInputChannel\":${s.midiInputChannel},")
        append("\"countInBeats\":${s.countInBeats},")
        append("\"countInSoundType\":${jsonStr(s.countInSoundType.name)},")
        append("\"recordOverdub\":${s.recordOverdub},")
        append("\"maxUndoSteps\":${s.maxUndoSteps},")
        append("\"maxProjectSnapshots\":${s.maxProjectSnapshots},")
        append("\"autoSaveEnabled\":${s.autoSaveEnabled},")
        append("\"autoSaveIntervalSec\":${s.autoSaveIntervalSec},")
        append("\"launchDirectlyToStudio\":${s.launchDirectlyToStudio},")
        if (s.lastOpenedProjectFileName.isNotBlank()) append("\"lastOpenedProjectFileName\":${jsonStr(s.lastOpenedProjectFileName)},")
        append("\"includeSnapshotsInIrsp\":${s.includeSnapshotsInIrsp},")
        if (s.defaultExportArtist.isNotBlank()) append("\"defaultExportArtist\":${jsonStr(s.defaultExportArtist)},")
        if (s.defaultExportAlbum.isNotBlank()) append("\"defaultExportAlbum\":${jsonStr(s.defaultExportAlbum)},")
        if (s.defaultExportCopyright.isNotBlank()) append("\"defaultExportCopyright\":${jsonStr(s.defaultExportCopyright)},")
        append("\"waveformStyle\":${jsonStr(s.waveformStyle.name)},")
        append("\"waveformDetail\":${jsonStr(s.waveformDetail.name)},")
        append("\"resourceGroups\":[")
        s.resourceGroups.forEachIndexed { gi, gn -> if (gi > 0) append(","); append(jsonStr(gn)) }
        append("],\"resourceGroupAssignments\":{")
        var firstRg = true
        s.resourceGroupAssignments.forEach { (k, v) ->
            if (!firstRg) append(",")
            firstRg = false
            append("${jsonStr(k)}:${jsonStr(v)}")
        }
        append("},\"resourceFavorites\":[")
        s.resourceFavorites.forEachIndexed { fi, fav -> if (fi > 0) append(","); append(jsonStr(fav)) }
        append("],\"resourceCustomColors\":{")
        var firstRc = true
        s.resourceCustomColors.forEach { (k, col) ->
            if (!firstRc) append(",")
            firstRc = false
            append("${jsonStr(k)}:$col")
        }
        append("},\"audioFolders\":[")
        s.audioFolders.forEachIndexed { afi, af ->
            if (afi > 0) append(",")
            append("{\"id\":${jsonStr(af.id)},\"name\":${jsonStr(af.name)},\"colorHex\":${af.colorHex}")
            if (!af.parentId.isNullOrBlank()) append(",\"parentId\":${jsonStr(af.parentId)}")
            append("}")
        }
        append("],\"audioFolderAssignments\":{")
        var firstAf = true
        s.audioFolderAssignments.forEach { (k, v) ->
            if (!firstAf) append(",")
            firstAf = false
            append("${jsonStr(k)}:${jsonStr(v)}")
        }
        append("},\"pluginNotes\":{")
        var firstPn = true
        s.pluginNotes.forEach { (k, v) ->
            val trimmed = v.trim()
            if (trimmed.isNotEmpty()) {
                if (!firstPn) append(",")
                firstPn = false
                append("${jsonStr(k)}:${jsonStr(trimmed)}")
            }
        }
        append("},")
        append("\"lanBridgeHost\":${jsonStr(s.lanBridgeHost)},")
        append("\"lanBridgePort\":${s.lanBridgePort},")
        append("\"remoteVocalServerEnabled\":${s.remoteVocalServerEnabled},")
        append("\"remoteVocalServerHost\":${jsonStr(s.remoteVocalServerHost)},")
        append("\"remoteVocalServerPort\":${s.remoteVocalServerPort},")
        append("\"diffSingerSteps\":${s.diffSingerSteps},")
        append("\"audioToVocalExtractExpression\":${s.audioToVocalExtractExpression},")
        append("\"audioToVocalAutoLyrics\":${s.audioToVocalAutoLyrics},")
        append("\"audioToVocalSplitClips\":${s.audioToVocalSplitClips},")
        if (s.customStorageTreeUri.isNotBlank()) append("\"customStorageTreeUri\":${jsonStr(s.customStorageTreeUri)},")
        if (s.customStorageDisplayLabel.isNotBlank()) append("\"customStorageDisplayLabel\":${jsonStr(s.customStorageDisplayLabel)},")
        append("\"autoEmbedAapGuiInRack\":${s.autoEmbedAapGuiInRack},")
        append("\"aapFreeWindowAllowOutsideTouch\":${s.aapFreeWindowAllowOutsideTouch},")
        append("\"aapMultiWindowEnabled\":${s.aapMultiWindowEnabled},")
        append("\"smoothReturnAndLoopScrollAnimation\":${s.smoothReturnAndLoopScrollAnimation},")
        append("\"independentDockHeights\":${s.independentDockHeights},")
        append("\"unlimitedTrackLimit\":${s.unlimitedTrackLimit},")
        if (s.defaultVocalVoicebankId.isNotBlank()) append("\"defaultVocalVoicebankId\":${jsonStr(s.defaultVocalVoicebankId)},")
        append("\"defaultBlankProjectTrackType\":${jsonStr(s.defaultBlankProjectTrackType.name)},")
        append("\"screenOrientation\":${jsonStr(s.screenOrientation.name)},")
        append("\"recordAudioMonitorEnabled\":${s.recordAudioMonitorEnabled},")
        append("\"enableDockingWorkspace\":${s.enableDockingWorkspace},")
        append("\"rackLayoutOrientation\":${jsonStr(s.rackLayoutOrientation.name)},")
        if (s.dockLayoutEncoded.isNotBlank()) append("\"dockLayout\":${jsonStr(s.dockLayoutEncoded)},")
        append("\"dockPresets\":[")
        s.dockPresets.forEachIndexed { idx, preset ->
            if (idx > 0) append(',')
            append("{\"n\":${jsonStr(preset.name)},\"d\":${jsonStr(preset.encoded)}}")
        }
        append("],")
        append("\"aiGeneratorToolsEnabled\":${s.aiGeneratorToolsEnabled},")
        append("\"enabledAiSkillIds\":[")
        s.enabledAiSkillIds.forEachIndexed { si, sid -> if (si > 0) append(','); append(jsonStr(sid)) }
        append("],")
        val customSkills = s.aiSkills.filterNot { it.isBuiltIn }
        append("\"customAiSkills\":[")
        customSkills.forEachIndexed { si, sk ->
            if (si > 0) append(',')
            append("{\"id\":${jsonStr(sk.id)},\"nameZh\":${jsonStr(sk.nameZh)},\"nameEn\":${jsonStr(sk.nameEn)},\"summaryZh\":${jsonStr(sk.summaryZh)},\"summaryEn\":${jsonStr(sk.summaryEn)},\"prompt\":${jsonStr(sk.prompt)}}")
        }
        append("],")
        append("\"trackHeaderWidthDp\":${s.layout.trackHeaderWidthDp},")
        append("\"trackHeaderCollapsed\":${s.layout.trackHeaderCollapsed},")
        append("\"resourceBrowserWidthDp\":${s.layout.resourceBrowserWidthDp},")
        append("\"bottomPanelRatio\":${s.layout.bottomPanelRatio},")
        append("\"deviceRackPanelRatio\":${s.layout.deviceRackPanelRatio},")
        append("\"pianoRollPanelRatio\":${s.layout.pianoRollPanelRatio},")
        append("\"velocityLaneHeightDp\":${s.layout.velocityLaneHeightDp},")
        append("\"pianoHeightDp\":${s.layout.pianoHeightDp},")
        append("\"pianoWhiteKeyCount\":${s.layout.pianoWhiteKeyCount},")
        append("\"pianoDualRow\":${s.layout.pianoDualRow},")
        append("\"showResourceBrowser\":${s.layout.showResourceBrowser},")
        append("\"showAiAssistant\":${s.layout.showAiAssistant},")
        append("\"showBottomDock\":${s.layout.showBottomDock},")
        append("\"showKeyboardDock\":${s.layout.showKeyboardDock},")
        append("\"showInfoBar\":${s.layout.showInfoBar},")
        append("\"showMixerPanSliders\":${s.layout.showMixerPanSliders},")
        append("\"showStereoMeters\":${s.layout.showStereoMeters},")
        append("\"aiEnabled\":${s.aiConfig.enabled},")
        append("\"aiActiveProviderId\":${jsonStr(s.aiConfig.activeProviderId)},")
        append("\"aiActiveModelId\":${jsonStr(s.aiConfig.activeModelId)},")
        append("\"aiTemperature\":${s.aiConfig.temperature},")
        append("\"aiThinkingMode\":${jsonStr(s.aiConfig.thinkingMode.name)},")
        append("\"aiAutoNameProject\":${s.aiConfig.autoNameProject},")
        append("\"aiEnableAudioInput\":${s.aiConfig.enableAudioInput},")
        append("\"aiProviders\":[")
        s.aiConfig.providers.forEachIndexed { idx, prov ->
            if (idx > 0) append(',')
            append('{')
            append("\"id\":${jsonStr(prov.id)},")
            append("\"displayName\":${jsonStr(prov.displayName)},")
            append("\"protocol\":${jsonStr(prov.protocol.name)},")
            append("\"baseUrl\":${jsonStr(prov.baseUrl)},")
            append("\"apiKey\":${jsonStr(prov.apiKey)},")
            append("\"isCustom\":${prov.isCustom},")
            append("\"requiresApiKey\":${prov.requiresApiKey},")
            append("\"models\":[")
            prov.models.forEachIndexed { mIdx, mId ->
                if (mIdx > 0) append(',')
                append(jsonStr(mId))
            }
            append("]}")
        }
        append("]")
        append("}")
    }

    fun decodeSettings(json: String): DawSettingsModel {
        val m = MiniJsonParser(json).parseObject()
        return DawSettingsModel(
            language = runCatching { AppLanguage.valueOf(m["language"] as String) }.getOrDefault(AppLanguage.ZH_CN),
            surfaceSkin = runCatching { SurfaceSkin.valueOf(m["surfaceSkin"] as String) }.getOrDefault(SurfaceSkin.MORANDI_DARK),
            accentPreset = runCatching { AccentPreset.valueOf(m["accentPreset"] as String) }.getOrDefault(AccentPreset.MORANDI_BLUE),
            useDynamicMonetColor = m["useDynamicMonetColor"].asBool(false),
            customAccentColorHex = (m["customAccentColorHex"] as? Number)?.toLong(),
            glassOpacity = m["glassOpacity"].asFloat(0.88f).coerceIn(0.55f, 1.0f),
            glassGlowIntensity = m["glassGlowIntensity"].asFloat(0.38f).coerceIn(0.0f, 1.0f),
            cornerRadiusScale = m["cornerRadiusScale"].asFloat(1.0f).coerceIn(0.0f, 1.50f),
            surfaceContrast = m["surfaceContrast"].asFloat(1.0f).coerceIn(0.60f, 1.50f),
            surfaceTintHue = m["surfaceTintHue"].asFloat(-1f).let { h ->
                if (!h.isFinite() || h < 0f) -1f else h.coerceIn(0f, 360f)
            },
            surfaceTintStrength = m["surfaceTintStrength"].asFloat(0.0f).coerceIn(0f, 1.0f),
            surfaceWarmth = m["surfaceWarmth"].asFloat(0.0f).coerceIn(-1.0f, 1.0f),
            surfaceBrightness = m["surfaceBrightness"].asFloat(0.0f).coerceIn(-0.25f, 0.25f),
            accentSaturation = m["accentSaturation"].asFloat(1.0f).coerceIn(0.35f, 1.45f),
            customSecondaryAccentHex = (m["customSecondaryAccentHex"] as? Number)?.toLong(),
            backdropPreset = runCatching { WorkspaceBackdropPreset.valueOf(m["backdropPreset"] as String) }.getOrDefault(WorkspaceBackdropPreset.AURORA_SOFT),
            customBackdropColor1Hex = m["customBackdropColor1Hex"].asLong(0xFF1D2842L),
            customBackdropColor2Hex = m["customBackdropColor2Hex"].asLong(0xFF13151FL),
            customBackdropImagePath = (m["customBackdropImagePath"] as? String) ?: "",
            backdropDimOpacity = m["backdropDimOpacity"].asFloat(0.45f).coerceIn(0.0f, 0.85f),
            backdropBlurDp = m["backdropBlurDp"].asFloat(0f).coerceIn(0f, 36f),
            backdropSaturation = m["backdropSaturation"].asFloat(1.0f).coerceIn(0.0f, 1.6f),
            backdropScale = m["backdropScale"].asFloat(1.0f).coerceIn(1.0f, 1.4f),
            paneGlassOpacity = m["paneGlassOpacity"].asFloat(0.84f).coerceIn(0.25f, 1.0f),
            paneGlassBlurDp = m["paneGlassBlurDp"].asFloat(16f).coerceIn(0f, 32f),
            uiScale = m["uiScale"].asFloat(1.0f).coerceIn(0.60f, 1.25f),
            uiButtonScale = m["uiButtonScale"].asFloat(1.0f).coerceIn(0.70f, 1.20f),
            uiSpacingScale = m["uiSpacingScale"].asFloat(1.0f).coerceIn(0.60f, 1.20f),
            recordOnlyMetronome = m["recordOnlyMetronome"].asBool(false),
            skipCountInWhenPlaying = m["skipCountInWhenPlaying"].asBool(false),
            animationSpeed = runCatching { AnimationSpeed.valueOf(m["animationSpeed"] as String) }.getOrDefault(AnimationSpeed.NORMAL),
            trackColorMode = runCatching { TrackColorMode.valueOf(m["trackColorMode"] as String) }.getOrDefault(TrackColorMode.RANDOM_PALETTE),
            fixedTrackColorHex = m["fixedTrackColorHex"].asLong(0xFF879ED1),
            trackColorPalette = runCatching { TrackColorPalette.valueOf(m["trackColorPalette"] as String) }.getOrDefault(TrackColorPalette.MORANDI),
            clipNotePreviewColorMode = runCatching { ClipNotePreviewColorMode.valueOf(m["clipNotePreviewColorMode"] as String) }.getOrDefault(ClipNotePreviewColorMode.FOLLOW_CLIP),
            pianoRollShowVocalWaveform = m["pianoRollShowVocalWaveform"].asBool(true),
            bufferMultiplier = m["bufferMultiplier"].asInt(2).coerceIn(1, 3),
            defaultGridSnap = runCatching { GridSnap.valueOf(m["defaultGridSnap"] as String) }.getOrDefault(GridSnap.SIXTEENTH_1_16),
            clipGridSnap = runCatching { ClipGridSnap.valueOf(m["clipGridSnap"] as String) }.getOrDefault(ClipGridSnap.BEAT_1),
            clipSnapEnabled = m["clipSnapEnabled"].asBool(true),
            noteSnapEnabled = m["noteSnapEnabled"].asBool(true),
            snapSensitivity = m["snapSensitivity"].asFloat(0.75f).coerceIn(0.15f, 1.0f),
            trackHeightMode = runCatching { TrackHeightMode.valueOf(m["trackHeightMode"] as String) }.getOrDefault(TrackHeightMode.STANDARD),
            trackHeightDp = m["trackHeightDp"].asFloat(
                runCatching { TrackHeightMode.valueOf(m["trackHeightMode"] as String).rowDp.toFloat() }.getOrDefault(92f)
            ).coerceIn(24f, 150f),
            playheadFollowMode = runCatching { PlayheadFollowMode.valueOf(m["playheadFollowMode"] as String) }.getOrDefault(PlayheadFollowMode.PAGE_TURN),
            auditionNotesInPianoRoll = m["auditionNotes"].asBool(true),
            showKeyLabelsOnPiano = m["showKeyLabels"].asBool(true),
            pianoSustainMode = runCatching { PianoSustainMode.valueOf(m["pianoSustainMode"] as String) }.getOrDefault(PianoSustainMode.HOLD),
            pianoAftertouchEnabled = m["pianoAftertouchEnabled"].asBool(false),
            pianoAftertouchYTarget = runCatching { PianoAftertouchYTarget.valueOf(m["pianoAftertouchYTarget"] as String) }.getOrDefault(PianoAftertouchYTarget.CHANNEL_PRESSURE),
            pianoAftertouchXTarget = runCatching { PianoAftertouchXTarget.valueOf(m["pianoAftertouchXTarget"] as String) }.getOrDefault(PianoAftertouchXTarget.PITCH_BEND_VIBRATO),
            pianoVibratoRangeSemitones = m["pianoVibratoRangeSemitones"].asFloat(0.75f).coerceIn(0.25f, 2.0f),
            pianoAftertouchSensitivity = m["pianoAftertouchSensitivity"].asFloat(1.0f).coerceIn(0.5f, 2.0f),
            clipDoubleTapAction = runCatching { ClipDoubleTapAction.valueOf(m["clipDoubleTapAction"] as String) }.getOrDefault(ClipDoubleTapAction.TOGGLE_SELECT),
            trackDoubleTapAction = runCatching { ClipDoubleTapAction.valueOf(m["trackDoubleTapAction"] as String) }.getOrDefault(ClipDoubleTapAction.TOGGLE_SELECT),
            pluginDoubleTapAction = runCatching { ClipDoubleTapAction.valueOf(m["pluginDoubleTapAction"] as String) }.getOrDefault(ClipDoubleTapAction.TOGGLE_SELECT),
            newClipLoopByDefault = m["newClipLoopByDefault"].asBool(true),
            showLyricsOnMidiClips = m["showLyricsOnMidiClips"].asBool(true),
            autoPauseAfterLastClip = m["autoPauseAfterLastClip"].asBool(false),
            twoFingerTapAction = runCatching { GestureAction.valueOf(m["twoFingerTapAction"] as String) }.getOrDefault(GestureAction.UNDO),
            threeFingerTapAction = runCatching { GestureAction.valueOf(m["threeFingerTapAction"] as String) }.getOrDefault(GestureAction.REDO),
            multiFingerSwipeAction = runCatching { GestureAction.valueOf(m["multiFingerSwipeAction"] as String) }.getOrDefault(GestureAction.TOGGLE_PIANO),
            fourFingerSwipeAction = runCatching { GestureAction.valueOf(m["fourFingerSwipeAction"] as String) }.getOrDefault(GestureAction.TOGGLE_BOTTOM_DOCK),
            audioOutputDeviceId = m["audioOutputDeviceId"].asInt(0),
            audioInputDeviceId = m["audioInputDeviceId"].asInt(0),
            audioInputChannelMode = runCatching { AudioInputChannelMode.valueOf(m["audioInputChannelMode"] as String) }.getOrDefault(AudioInputChannelMode.MONO_SUM),
            midiInputDeviceId = m["midiInputDeviceId"].asInt(-1),
            midiInputChannel = m["midiInputChannel"].asInt(0).coerceIn(0, 16),
            countInBeats = m["countInBeats"].asInt(4).coerceIn(0, 16),
            countInSoundType = runCatching { CountInSoundType.valueOf(m["countInSoundType"] as String) }.getOrDefault(CountInSoundType.CLASSIC_CLICK),
            recordOverdub = m["recordOverdub"].asBool(false),
            maxUndoSteps = m["maxUndoSteps"].asInt(64).coerceIn(8, 256),
            maxProjectSnapshots = m["maxProjectSnapshots"].asInt(20).coerceIn(5, 100),
            autoSaveEnabled = m["autoSaveEnabled"].asBool(true),
            autoSaveIntervalSec = m["autoSaveIntervalSec"].asInt(60).coerceIn(15, 1800),
            launchDirectlyToStudio = m["launchDirectlyToStudio"].asBool(true),
            lastOpenedProjectFileName = (m["lastOpenedProjectFileName"] as? String)?.trim() ?: "",
            includeSnapshotsInIrsp = m["includeSnapshotsInIrsp"].asBool(true),
            defaultExportArtist = (m["defaultExportArtist"] as? String)?.trim() ?: "",
            defaultExportAlbum = (m["defaultExportAlbum"] as? String)?.trim() ?: "",
            defaultExportCopyright = (m["defaultExportCopyright"] as? String)?.trim() ?: "",
            waveformStyle = runCatching { WaveformStyle.valueOf(m["waveformStyle"] as String) }.getOrDefault(WaveformStyle.IRIDES_GLOW),
            waveformDetail = runCatching { WaveformDetail.valueOf(m["waveformDetail"] as String) }.getOrDefault(WaveformDetail.HIGH),
            resourceGroups = (m["resourceGroups"] as? List<*>)?.mapNotNull { it as? String }?.ifEmpty { null }
                ?: listOf("Favorites", "Leads & Pads", "FX Rack"),
            resourceGroupAssignments = (m["resourceGroupAssignments"] as? Map<*, *>)
                ?.entries
                ?.mapNotNull { (k, v) -> if (k is String && v is String) k to v else null }
                ?.toMap()
                ?: emptyMap(),
            resourceFavorites = (m["resourceFavorites"] as? List<*>)
                ?.mapNotNull { (it as? String)?.takeIf { s -> s.isNotBlank() } }
                ?.toSet()
                ?: emptySet(),
            resourceCustomColors = (m["resourceCustomColors"] as? Map<*, *>)
                ?.entries
                ?.mapNotNull { (k, v) -> if (k is String && v is Number) k to v.toLong() else null }
                ?.toMap()
                ?: emptyMap(),
            audioFolders = (m["audioFolders"] as? List<*>)
                ?.mapNotNull { item ->
                    val fm = item as? Map<*, *> ?: return@mapNotNull null
                    val id = fm["id"] as? String ?: return@mapNotNull null
                    val name = fm["name"] as? String ?: "Folder"
                    val parentId = (fm["parentId"] as? String)?.takeIf { it.isNotBlank() }
                    ProjectFolder(id = id, name = name, colorHex = fm["colorHex"].asLong(0xFF879ED1), parentId = parentId)
                }
                ?: emptyList(),
            audioFolderAssignments = (m["audioFolderAssignments"] as? Map<*, *>)
                ?.entries
                ?.mapNotNull { (k, v) -> if (k is String && v is String) k to v else null }
                ?.toMap()
                ?: emptyMap(),
            pluginNotes = (m["pluginNotes"] as? Map<*, *>)
                ?.entries
                ?.mapNotNull { (k, v) ->
                    if (k is String && v is String && v.isNotBlank()) k to v.trim() else null
                }
                ?.toMap()
                ?: emptyMap(),
            lanBridgeHost = (m["lanBridgeHost"] as? String)?.trim() ?: "",
            lanBridgePort = m["lanBridgePort"].asInt(24860).coerceIn(1024, 65535),
            remoteVocalServerEnabled = m["remoteVocalServerEnabled"].asBool(false),
            remoteVocalServerHost = (m["remoteVocalServerHost"] as? String)?.trim() ?: "",
            remoteVocalServerPort = m["remoteVocalServerPort"].asInt(24861).coerceIn(1024, 65535),
            diffSingerSteps = m["diffSingerSteps"].asInt(10).coerceIn(4, 50),
            audioToVocalExtractExpression = m["audioToVocalExtractExpression"].asBool(true),
            audioToVocalAutoLyrics = m["audioToVocalAutoLyrics"].asBool(false),
            audioToVocalSplitClips = m["audioToVocalSplitClips"].asBool(true),
            customStorageTreeUri = (m["customStorageTreeUri"] as? String)?.trim() ?: "",
            customStorageDisplayLabel = (m["customStorageDisplayLabel"] as? String)?.trim() ?: "",
            aiGeneratorToolsEnabled = m["aiGeneratorToolsEnabled"].asBool(true),
            aiSkills = DefaultAiSkills.presets + decodeCustomAiSkills(m["customAiSkills"]),
            enabledAiSkillIds = ((m["enabledAiSkillIds"] as? List<*>)?.mapNotNull { it as? String }?.toSet() ?: emptySet()),
            aiConfig = decodeAiConfig(m),
            layout = WorkspaceLayoutConfig(
                trackHeaderWidthDp = m["trackHeaderWidthDp"].asFloat(246f).coerceIn(140f, 420f),
                trackHeaderCollapsed = m["trackHeaderCollapsed"].asBool(false),
                resourceBrowserWidthDp = m["resourceBrowserWidthDp"].asFloat(216f).coerceIn(160f, 340f),
                bottomPanelRatio = m["bottomPanelRatio"].asFloat(0.38f).coerceIn(0.15f, 1.0f),
                deviceRackPanelRatio = m["deviceRackPanelRatio"].asFloat(m["bottomPanelRatio"].asFloat(0.36f)).coerceIn(0.15f, 1.0f),
                pianoRollPanelRatio = m["pianoRollPanelRatio"].asFloat(m["bottomPanelRatio"].asFloat(0.48f)).coerceIn(0.15f, 1.0f),
                velocityLaneHeightDp = m["velocityLaneHeightDp"].asFloat(56f).coerceIn(28f, 180f),
                pianoHeightDp = m["pianoHeightDp"].asFloat(210f).coerceIn(120f, 760f),
                pianoWhiteKeyCount = m["pianoWhiteKeyCount"].asInt(16).coerceIn(10, 28),
                pianoDualRow = m["pianoDualRow"].asBool(false),
                showResourceBrowser = m["showResourceBrowser"].asBool(true),
                showAiAssistant = m["showAiAssistant"].asBool(false),
                showBottomDock = m["showBottomDock"].asBool(true),
                showKeyboardDock = m["showKeyboardDock"].asBool(false),
                showInfoBar = m["showInfoBar"].asBool(true),
                showMixerPanSliders = m["showMixerPanSliders"].asBool(true),
                showStereoMeters = m["showStereoMeters"].asBool(true)
            ),
            autoEmbedAapGuiInRack = m["autoEmbedAapGuiInRack"].asBool(false),
            aapFreeWindowAllowOutsideTouch = m["aapFreeWindowAllowOutsideTouch"].asBool(true),
            aapMultiWindowEnabled = m["aapMultiWindowEnabled"].asBool(true),
            smoothReturnAndLoopScrollAnimation = m["smoothReturnAndLoopScrollAnimation"].asBool(true),
            independentDockHeights = m["independentDockHeights"].asBool(true),
            unlimitedTrackLimit = m["unlimitedTrackLimit"].asBool(false),
            defaultVocalVoicebankId = (m["defaultVocalVoicebankId"] as? String)?.trim() ?: "",
            defaultBlankProjectTrackType = runCatching {
                val parsed = TrackType.valueOf(m["defaultBlankProjectTrackType"] as String)
                if (parsed == TrackType.GROUP) TrackType.MIDI else parsed
            }.getOrDefault(TrackType.MIDI),
            screenOrientation = runCatching {
                AppScreenOrientation.valueOf(m["screenOrientation"] as String)
            }.getOrDefault(AppScreenOrientation.AUTO),
            recordAudioMonitorEnabled = m["recordAudioMonitorEnabled"].asBool(false),
            enableDockingWorkspace = m["enableDockingWorkspace"].asBool(true),
            rackLayoutOrientation = runCatching {
                RackLayoutOrientation.valueOf(m["rackLayoutOrientation"] as String)
            }.getOrDefault(RackLayoutOrientation.AUTO),
            dockLayoutEncoded = (m["dockLayout"] as? String)?.trim().orEmpty(),
            dockPresets = (m["dockPresets"] as? List<*>)
                ?.mapNotNull { item ->
                    val pm = item as? Map<*, *> ?: return@mapNotNull null
                    val name = (pm["n"] as? String)?.trim().orEmpty()
                    val data = (pm["d"] as? String)?.trim().orEmpty()
                    if (name.isEmpty() || data.isEmpty()) null else DockLayoutPreset(name, data)
                }
                ?: emptyList()
        )
    }

    private fun decodeCustomAiSkills(raw: Any?): List<AiSkillModel> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            val sm = item as? Map<*, *> ?: return@mapNotNull null
            val id = (sm["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val nameZh = (sm["nameZh"] as? String)?.trim().orEmpty()
            val nameEn = (sm["nameEn"] as? String)?.trim().orEmpty()
            val prompt = (sm["prompt"] as? String)?.trim().orEmpty()
            if (nameZh.isEmpty() && nameEn.isEmpty()) return@mapNotNull null
            AiSkillModel(
                id = id,
                nameZh = nameZh.ifEmpty { nameEn },
                nameEn = nameEn.ifEmpty { nameZh },
                summaryZh = (sm["summaryZh"] as? String)?.trim().orEmpty(),
                summaryEn = (sm["summaryEn"] as? String)?.trim().orEmpty(),
                prompt = prompt,
                isBuiltIn = false
            )
        }
    }

    private fun decodeAiConfig(m: Map<String, Any?>): AiApiConfig {
        val enabled = m["aiEnabled"].asBool(true)
        val temperature = m["aiTemperature"].asFloat(0.7f).coerceIn(0.0f, 1.5f)
        val thinkingMode = runCatching { AiThinkingMode.valueOf(m["aiThinkingMode"] as String) }
            .getOrDefault(AiThinkingMode.BALANCED)
        val autoNameProject = m["aiAutoNameProject"].asBool(false)
        val enableAudioInput = m["aiEnableAudioInput"].asBool(false)
        val rawProviders = m["aiProviders"] as? List<*>
        if (rawProviders != null) {
            val parsed = rawProviders.mapNotNull { item ->
                val pm = item as? Map<*, *> ?: return@mapNotNull null
                val id = (pm["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val name = (pm["displayName"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: id
                val proto = runCatching { LlmApiProtocol.valueOf(pm["protocol"] as String) }
                    .getOrDefault(LlmApiProtocol.OPENAI_COMPLETIONS)
                val baseUrl = (pm["baseUrl"] as? String) ?: ""
                val apiKey = (pm["apiKey"] as? String) ?: ""
                val isCustom = pm["isCustom"].asBool(false)
                val reqKey = pm["requiresApiKey"].asBool(true)
                val models = (pm["models"] as? List<*>)?.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }?.distinct()
                    ?: emptyList()
                LlmProviderProfile(
                    id = id,
                    displayName = name,
                    protocol = proto,
                    baseUrl = baseUrl,
                    apiKey = apiKey,
                    models = models,
                    isCustom = isCustom,
                    requiresApiKey = reqKey
                )
            }
            val finalProviders = parsed.ifEmpty { LlmProviderCatalog.defaultInitialProviders() }
            val activeProvId = (m["aiActiveProviderId"] as? String)?.takeIf { id -> finalProviders.any { it.id == id } }
                ?: finalProviders.first().id
            val activeProv = finalProviders.first { it.id == activeProvId }
            val activeModelId = (m["aiActiveModelId"] as? String)?.takeIf { it.isNotBlank() }
                ?: activeProv.models.firstOrNull()
                ?: ""
            return AiApiConfig(
                enabled = enabled,
                activeProviderId = activeProvId,
                activeModelId = activeModelId,
                temperature = temperature,
                thinkingMode = thinkingMode,
                autoNameProject = autoNameProject,
                enableAudioInput = enableAudioInput,
                providers = finalProviders
            )
        }
        // Seamless migration from v0.2.0 flat settings format
        val legacyKey = (m["aiApiKey"] as? String) ?: ""
        val legacyUrl = (m["aiBaseUrl"] as? String)?.trim() ?: ""
        val legacyModel = (m["aiModelName"] as? String)?.trim() ?: ""
        val legacyPreset = (m["aiProviderPreset"] as? String)?.uppercase() ?: "DEEPSEEK"
        if (legacyKey.isBlank() && legacyUrl.isBlank()) {
            return AiApiConfig(enabled = enabled, temperature = temperature)
        }
        val mappedId = when (legacyPreset) {
            "DEEPSEEK" -> "deepseek"
            "OPENAI" -> "openai"
            "GEMINI" -> "gemini"
            "OPENROUTER" -> "openrouter"
            "SILICONFLOW" -> "siliconflow"
            "OLLAMA_LOCAL" -> "ollama"
            else -> "custom-1"
        }
        val baseTemplate = LlmProviderCatalog.builtInTemplates.firstOrNull { it.id == mappedId }
        val migrated = if (baseTemplate != null) {
            baseTemplate.copy(
                baseUrl = legacyUrl.ifBlank { baseTemplate.baseUrl },
                apiKey = legacyKey,
                models = if (legacyModel.isNotBlank() && legacyModel !in baseTemplate.models) listOf(legacyModel) + baseTemplate.models else baseTemplate.models
            )
        } else {
            LlmProviderProfile(
                id = "custom-1",
                displayName = "Custom API",
                protocol = LlmApiProtocol.OPENAI_COMPLETIONS,
                baseUrl = legacyUrl.ifBlank { "https://api.openai.com/v1" },
                apiKey = legacyKey,
                models = if (legacyModel.isNotBlank()) listOf(legacyModel) else listOf("gpt-4.1-mini"),
                isCustom = true
            )
        }
        return AiApiConfig(
            enabled = enabled,
            activeProviderId = migrated.id,
            activeModelId = legacyModel.ifBlank { migrated.models.firstOrNull() ?: "" },
            temperature = temperature,
            providers = listOf(migrated)
        )
    }

    fun encodeAiSessionsMap(sessions: Map<String, List<SavedAiChatMessage>>): String = buildString {
        append("{\"version\":$CURRENT_SCHEMA_VERSION,\"sessions\":{")
        var first = true
        sessions.forEach { (key, msgs) ->
            if (msgs.isEmpty()) return@forEach
            if (!first) append(",")
            first = false
            append(jsonStr(key))
            append(":")
            appendAiMessagesList(msgs)
        }
        append("}}")
    }

    @Suppress("UNCHECKED_CAST")
    fun decodeAiSessionsMap(json: String): Map<String, List<SavedAiChatMessage>> {
        val root = MiniJsonParser(json).parseObject()
        val sessionsObj = root["sessions"] as? Map<String, Any?> ?: return emptyMap()
        val out = LinkedHashMap<String, List<SavedAiChatMessage>>()
        sessionsObj.forEach { (k, v) ->
            val list = decodeAiMessagesRaw(v as? List<Map<String, Any?>>)
            if (list.isNotEmpty()) out[k] = list
        }
        return out
    }

    private fun StringBuilder.appendAiMessagesList(messages: List<SavedAiChatMessage>) {
        append("[")
        messages.forEachIndexed { mi, msg ->
            if (mi > 0) append(",")
            append("{")
            append("\"id\":${msg.id},")
            append("\"isUser\":${msg.isUser},")
            append("\"timestampMs\":${msg.timestampMs},")
            append("\"text\":${jsonStr(msg.text)},")
            if (msg.audioAttachedSec != null) append("\"audioAttachedSec\":${msg.audioAttachedSec},")
            if (msg.attachmentLabels.isNotEmpty()) {
                append("\"attachmentLabels\":[")
                msg.attachmentLabels.forEachIndexed { li, lbl ->
                    if (li > 0) append(",")
                    append(jsonStr(lbl))
                }
                append("],")
            }
            append("\"activeVersionIndex\":${msg.activeVersionIndex},")
            append("\"versions\":[")
            msg.versions.forEachIndexed { vi, ver ->
                if (vi > 0) append(",")
                append("{")
                append("\"id\":${ver.id},")
                append("\"timestampMs\":${ver.timestampMs},")
                append("\"providerName\":${jsonStr(ver.providerName)},")
                append("\"modelId\":${jsonStr(ver.modelId)},")
                if (ver.thinkingText.isNotEmpty()) append("\"thinkingText\":${jsonStr(ver.thinkingText)},")
                append("\"rawText\":${jsonStr(ver.rawText)},")
                if (ver.error != null) append("\"error\":${jsonStr(ver.error)},")
                append("\"isApplied\":${ver.isApplied},")
                append("\"usage\":{")
                append("\"p\":${ver.usage.promptTokens},")
                append("\"c\":${ver.usage.completionTokens},")
                append("\"r\":${ver.usage.reasoningTokens},")
                append("\"ch\":${ver.usage.cachedTokens},")
                append("\"t\":${ver.usage.totalTokens},")
                append("\"est\":${ver.usage.isEstimated},")
                append("\"ms\":${ver.usage.elapsedMs},")
                append("\"tps\":${ver.usage.tokensPerSec}")
                if (ver.usage.costUsd != null) append(",\"usd\":${ver.usage.costUsd}")
                if (ver.usage.costCny != null) append(",\"cny\":${ver.usage.costCny}")
                append("}}")
            }
            append("]}")
        }
        append("]")
    }

    @Suppress("UNCHECKED_CAST")
    private fun decodeAiMessagesRaw(rawList: List<Map<String, Any?>>?): List<SavedAiChatMessage> {
        if (rawList.isNullOrEmpty()) return emptyList()
        return rawList.map { mm ->
            val labels = (mm["attachmentLabels"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
            val versRaw = mm["versions"] as? List<Map<String, Any?>> ?: emptyList()
            val versions = versRaw.map { vm ->
                val um = vm["usage"] as? Map<String, Any?> ?: emptyMap()
                val usage = AiUsageStats(
                    promptTokens = um["p"].asInt(0),
                    completionTokens = um["c"].asInt(0),
                    reasoningTokens = um["r"].asInt(0),
                    cachedTokens = um["ch"].asInt(0),
                    totalTokens = um["t"].asInt(0),
                    isEstimated = um["est"].asBool(false),
                    elapsedMs = um["ms"].asLong(0L),
                    tokensPerSec = um["tps"].asDouble(0.0),
                    costUsd = (um["usd"] as? Number)?.toDouble(),
                    costCny = (um["cny"] as? Number)?.toDouble()
                )
                SavedAiPlanVersion(
                    id = vm["id"].asLong(0L),
                    timestampMs = vm["timestampMs"].asLong(0L),
                    providerName = vm["providerName"] as? String ?: "",
                    modelId = vm["modelId"] as? String ?: "",
                    thinkingText = vm["thinkingText"] as? String ?: "",
                    rawText = vm["rawText"] as? String ?: "",
                    error = vm["error"] as? String,
                    usage = usage,
                    isApplied = vm["isApplied"].asBool(false)
                )
            }
            SavedAiChatMessage(
                id = mm["id"].asLong(0L),
                isUser = mm["isUser"].asBool(false),
                timestampMs = mm["timestampMs"].asLong(0L),
                text = mm["text"] as? String ?: "",
                audioAttachedSec = (mm["audioAttachedSec"] as? Number)?.toDouble(),
                attachmentLabels = labels,
                versions = versions,
                activeVersionIndex = mm["activeVersionIndex"].asInt(0).coerceAtLeast(0)
            )
        }
    }

    private fun encodeAnyJson(v: Any?): String = when (v) {
        null -> "null"
        is Boolean -> v.toString()
        is Number -> v.toString()
        is String -> jsonStr(v)
        is List<*> -> buildString {
            append('[')
            v.forEachIndexed { idx, item ->
                if (idx > 0) append(',')
                append(encodeAnyJson(item))
            }
            append(']')
        }
        is Map<*, *> -> buildString {
            append('{')
            var first = true
            v.forEach { (k, item) ->
                if (k is String) {
                    if (!first) append(',')
                    first = false
                    append(jsonStr(k))
                    append(':')
                    append(encodeAnyJson(item))
                }
            }
            append('}')
        }
        else -> jsonStr(v.toString())
    }

    private fun jsonStr(s: String): String = buildString {
        append('"')
        for (ch in s) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> if (ch.code < 0x20) {
                    append("\\u%04x".format(ch.code))
                } else {
                    append(ch)
                }
            }
        }
        append('"')
    }

    private fun Any?.asInt(def: Int): Int = (this as? Number)?.toInt() ?: def
    private fun Any?.asLong(def: Long): Long = (this as? Number)?.toLong() ?: def
    private fun Any?.asFloat(def: Float): Float = (this as? Number)?.toFloat() ?: def
    private fun Any?.asDouble(def: Double): Double = (this as? Number)?.toDouble() ?: def
    private fun Any?.asBool(def: Boolean): Boolean = (this as? Boolean) ?: def
}

internal class MiniJsonParser(private val src: String) {
    private var i = 0

    fun parseObject(): Map<String, Any?> {
        skipWs()
        expect('{')
        val map = LinkedHashMap<String, Any?>()
        skipWs()
        if (peek() == '}') {
            i++
            return map
        }
        while (true) {
            skipWs()
            val key = parseString()
            skipWs()
            expect(':')
            val value = parseValue()
            map[key] = value
            skipWs()
            when (peek()) {
                ',' -> i++
                '}' -> { i++; return map }
                else -> throw IllegalArgumentException("Unexpected char at $i in JSON object")
            }
        }
    }

    private fun parseArray(): List<Any?> {
        expect('[')
        val list = ArrayList<Any?>()
        skipWs()
        if (peek() == ']') {
            i++
            return list
        }
        while (true) {
            list.add(parseValue())
            skipWs()
            when (peek()) {
                ',' -> i++
                ']' -> { i++; return list }
                else -> throw IllegalArgumentException("Unexpected char at $i in JSON array")
            }
        }
    }

    private fun parseValue(): Any? {
        skipWs()
        return when (peek()) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't' -> { i += 4; true }
            'f' -> { i += 5; false }
            'n' -> { i += 4; null }
            else -> parseNumber()
        }
    }

    private fun parseString(): String {
        expect('"')
        val sb = StringBuilder()
        while (i < src.length) {
            val c = src[i++]
            if (c == '"') return sb.toString()
            if (c == '\\' && i < src.length) {
                when (val esc = src[i++]) {
                    '"', '\\', '/' -> sb.append(esc)
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'u' -> {
                        if (i + 4 <= src.length) {
                            val hex = src.substring(i, i + 4)
                            val code = hex.toIntOrNull(16)
                            if (code != null) {
                                sb.append(code.toChar())
                                i += 4
                            }
                        }
                    }
                    else -> sb.append(esc)
                }
            } else {
                sb.append(c)
            }
        }
        throw IllegalArgumentException("Unterminated JSON string")
    }

    private fun parseNumber(): Number {
        val start = i
        if (peek() == '-') i++
        while (i < src.length && src[i] in '0'..'9') i++
        var isFloat = false
        if (i < src.length && src[i] == '.') {
            isFloat = true
            i++
            while (i < src.length && src[i] in '0'..'9') i++
        }
        if (i < src.length && (src[i] == 'e' || src[i] == 'E')) {
            isFloat = true
            i++
            if (i < src.length && (src[i] == '+' || src[i] == '-')) i++
            while (i < src.length && src[i] in '0'..'9') i++
        }
        val token = src.substring(start, i)
        return if (isFloat) token.toDouble() else token.toLong()
    }

    private fun skipWs() {
        while (i < src.length && src[i] <= ' ') i++
    }

    private fun peek(): Char = if (i < src.length) src[i] else '\u0000'

    private fun expect(c: Char) {
        if (peek() != c) throw IllegalArgumentException("Expected '$c' at $i")
        i++
    }
}
