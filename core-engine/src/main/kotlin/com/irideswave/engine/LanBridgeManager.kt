package com.irideswave.engine

import com.irideswave.model.DiscoveredLanPlugin
import com.irideswave.model.LanBridgeServerInfo
import com.irideswave.model.VocalSegmentSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap

data class RemoteStudioStatus(
    val host: String,
    val bridgePort: Int,
    val controlPort: Int,
    val hostName: String,
    val pluginBridgeEnabled: Boolean,
    val vocalRenderEnabled: Boolean,
    val vocalProvider: String,
    val voicebanks: List<String>
)

/**
 * Kotlin LAN / USB-C Client for desktop IridesBridgeServer:
 *  - UDP LAN broadcast auto-discovery on port 24861 (finds Windows/macOS/Linux PCs running IridesBridgeServer).
 *  - Binary TCP framing (`IRBG`) to query PC host info, ping RTT, and fetch installed desktop CLAP plugins.
 *  - Works both over Wi-Fi LAN (`192.168.x.x:24860`) and USB-C (`adb reverse tcp:24860 tcp:24860` -> `127.0.0.1:24860`).
 */
object LanBridgeManager {
    const val DEFAULT_TCP_PORT = 24860
    const val DEFAULT_UDP_PORT = 24861
    const val DEFAULT_CONTROL_PORT = 24861

    private val resolvedControlPortByHost = ConcurrentHashMap<String, Int>()

    private const val MSG_HELLO_REQ: Byte = 0x01
    private const val MSG_HELLO_RESP: Byte = 0x02
    private const val MSG_PING_REQ: Byte = 0x03
    private const val MSG_PONG_RESP: Byte = 0x04
    private const val MSG_LIST_PLUGINS_REQ: Byte = 0x05
    private const val MSG_LIST_PLUGINS_RESP: Byte = 0x06

    internal fun candidateControlPorts(host: String, configuredPort: Int): List<Int> {
        val cleanHost = host.trim()
        val safePort = configuredPort.coerceIn(1, 65535)
        val ports = LinkedHashSet<Int>(4)
        resolvedControlPortByHost[cleanHost]?.takeIf { it in 1..65535 }?.let { ports.add(it) }
        if (safePort == DEFAULT_TCP_PORT) {
            ports.add(DEFAULT_CONTROL_PORT)
            ports.add(DEFAULT_TCP_PORT)
        } else {
            ports.add(safePort)
            ports.add((safePort + 1).coerceAtMost(65535))
        }
        return ports.toList()
    }

    suspend fun discoverLanServers(timeoutMs: Int = 1100): List<LanBridgeServerInfo> = withContext(Dispatchers.IO) {
        val found = LinkedHashMap<String, LanBridgeServerInfo>()

        // 1. Check localhost first (USB-C `adb reverse tcp:24860 tcp:24860` super-low-latency mode!)
        probeServer("127.0.0.1", DEFAULT_TCP_PORT, connectTimeoutMs = 350)?.let { usbSrv ->
            found["127.0.0.1:${usbSrv.port}"] = usbSrv.copy(
                hostName = "${usbSrv.hostName.ifBlank { "PC" }} (USB-C)"
            )
        }

        // 2. UDP LAN Broadcast Discovery on port 24861
        runCatching {
            DatagramSocket().use { sock ->
                sock.broadcast = true
                sock.soTimeout = 300
                val probeBytes = "IRIDES_BRIDGE_DISCOVER".toByteArray(Charsets.UTF_8)
                val bcastAddr = InetAddress.getByName("255.255.255.255")
                sock.send(DatagramPacket(probeBytes, probeBytes.size, bcastAddr, DEFAULT_UDP_PORT))

                val deadline = System.currentTimeMillis() + timeoutMs
                val rxBuf = ByteArray(512)
                while (System.currentTimeMillis() < deadline) {
                    val pkt = DatagramPacket(rxBuf, rxBuf.size)
                    try {
                        sock.receive(pkt)
                        val text = String(pkt.data, 0, pkt.length, Charsets.UTF_8).trim()
                        val cols = text.split('\t')
                        if (cols.size >= 5 && cols[0] == "IRIDES_BRIDGE_HERE") {
                            val ip = pkt.address.hostAddress ?: continue
                            val port = cols[2].toIntOrNull() ?: DEFAULT_TCP_PORT
                            val key = "$ip:$port"
                            found[key] = LanBridgeServerInfo(
                                host = ip,
                                port = port,
                                hostName = cols[1].ifBlank { ip },
                                pluginCount = cols[3].toIntOrNull() ?: 0,
                                osName = cols[4]
                            )
                        }
                    } catch (_: Exception) {
                        // Receive slice timeout; continue until deadline
                    }
                }
            }
        }
        found.values.toList()
    }

    suspend fun probeServer(
        host: String,
        port: Int = DEFAULT_TCP_PORT,
        connectTimeoutMs: Int = 1800
    ): LanBridgeServerInfo? = withContext(Dispatchers.IO) {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) return@withContext null
        runCatching {
            Socket().use { sock ->
                sock.tcpNoDelay = true
                sock.soTimeout = connectTimeoutMs
                sock.connect(InetSocketAddress(cleanHost, port), connectTimeoutMs)
                val out = DataOutputStream(sock.getOutputStream())
                val inp = DataInputStream(sock.getInputStream())

                val t0 = System.nanoTime()
                writeFrame(out, MSG_HELLO_REQ, 0, ByteArray(0))
                val (type, payload) = readFrame(inp) ?: return@runCatching null
                val rttMs = ((System.nanoTime() - t0) / 1_000_000L).toInt().coerceAtLeast(1)
                if (type != MSG_HELLO_RESP) return@runCatching null
                val cols = String(payload, Charsets.UTF_8).trim().split('\t')
                if (cols.size < 5 || cols[0] != "IRIDES_BRIDGE") return@runCatching null

                // Ping roundtrip measurement
                val p0 = System.nanoTime()
                writeFrame(out, MSG_PING_REQ, 0, byteArrayOf(1, 2, 3, 4))
                val pingResp = readFrame(inp)
                val pingRtt = if (pingResp?.first == MSG_PONG_RESP) {
                    ((System.nanoTime() - p0) / 1_000_000L).toInt().coerceAtLeast(1)
                } else rttMs

                LanBridgeServerInfo(
                    host = cleanHost,
                    port = port,
                    hostName = cols[2].ifBlank { cleanHost },
                    pluginCount = cols[3].toIntOrNull() ?: 0,
                    osName = cols[4],
                    rttMs = pingRtt
                )
            }
        }.getOrNull()
    }

    suspend fun fetchRemotePlugins(
        host: String,
        port: Int = DEFAULT_TCP_PORT,
        timeoutMs: Int = 2500
    ): Pair<LanBridgeServerInfo, List<DiscoveredLanPlugin>>? = withContext(Dispatchers.IO) {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) return@withContext null
        runCatching {
            Socket().use { sock ->
                sock.tcpNoDelay = true
                sock.soTimeout = timeoutMs
                sock.connect(InetSocketAddress(cleanHost, port), timeoutMs)
                val out = DataOutputStream(sock.getOutputStream())
                val inp = DataInputStream(sock.getInputStream())

                val t0 = System.nanoTime()
                writeFrame(out, MSG_HELLO_REQ, 0, ByteArray(0))
                val hello = readFrame(inp) ?: return@runCatching null
                val rttMs = ((System.nanoTime() - t0) / 1_000_000L).toInt().coerceAtLeast(1)
                if (hello.first != MSG_HELLO_RESP) return@runCatching null
                val hCols = String(hello.second, Charsets.UTF_8).trim().split('\t')
                if (hCols.size < 5 || hCols[0] != "IRIDES_BRIDGE") return@runCatching null
                val srvName = hCols[2].ifBlank { cleanHost }

                writeFrame(out, MSG_LIST_PLUGINS_REQ, 0, ByteArray(0))
                val listFrame = readFrame(inp) ?: return@runCatching null
                if (listFrame.first != MSG_LIST_PLUGINS_RESP) return@runCatching null
                val text = String(listFrame.second, Charsets.UTF_8)
                val plugins = text.lineSequence()
                    .map { it.trimEnd('\r') }
                    .filter { it.isNotBlank() }
                    .mapNotNull { line ->
                        val cols = line.split('\t')
                        if (cols.size < 6) null else DiscoveredLanPlugin(
                            pluginId = cols[0],
                            displayName = cols[1],
                            vendor = cols[2],
                            isInstrument = cols[3] == "1",
                            hasGui = cols[4] == "1",
                            formatLabel = cols[5].ifBlank { "CLAP" },
                            serverHost = cleanHost,
                            serverPort = port,
                            serverName = srvName
                        )
                    }
                    .toList()

                val info = LanBridgeServerInfo(
                    host = cleanHost,
                    port = port,
                    hostName = srvName,
                    osName = hCols[4],
                    pluginCount = plugins.size,
                    rttMs = rttMs
                )
                info to plugins
            }
        }.getOrNull()
    }

    /**
     * Probes the PC companion Studio HTTP control API (`GET http://<host>:<controlPort>/api/status`).
     * Automatically resolves whether the caller passed the HTTP control port (e.g. 24861) or the TCP
     * bridge port (e.g. 24860 -> 24861), caching the working control port per host.
     * Works seamlessly over LAN, Virtual LAN IPs (10.x / 100.x), and USB-C (`127.0.0.1`).
     */
    suspend fun probeRemoteStudioStatus(
        host: String,
        port: Int = DEFAULT_CONTROL_PORT
    ): RemoteStudioStatus? = withContext(Dispatchers.IO) {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) return@withContext null
        val hostPart = if (cleanHost.contains(':') && !cleanHost.startsWith("[")) "[$cleanHost]" else cleanHost
        for (controlPort in candidateControlPorts(cleanHost, port)) {
            val status = runCatching {
                val url = URL("http://$hostPart:$controlPort/api/status")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 2500
                    readTimeout = 3000
                    useCaches = false
                    setRequestProperty("Accept", "application/json")
                }
                try {
                    if (conn.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val json = JSONObject(body)
                    val banks = mutableListOf<String>()
                    val arr = json.optJSONArray("voicebanks")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val item = arr.opt(i)
                            when (item) {
                                is String -> if (item.isNotBlank()) banks.add(item)
                                is JSONObject -> {
                                    val n = item.optString("name", "").trim()
                                    if (n.isNotEmpty()) banks.add(n)
                                }
                            }
                        }
                    }
                    val respHostName = json.optString("hostName", json.optString("host_name", cleanHost)).ifBlank { cleanHost }
                    val fallbackBridge = if (controlPort > 1 && controlPort == DEFAULT_CONTROL_PORT) DEFAULT_TCP_PORT else port
                    val respBridgePort = json.optInt("bridgePort", json.optInt("bridge_port", fallbackBridge))
                    val respControlPort = json.optInt("controlPort", json.optInt("control_port", controlPort))
                        .takeIf { it in 1..65535 } ?: controlPort
                    val pluginEnabled = json.optBoolean("pluginBridgeEnabled", json.optBoolean("plugin_bridge_enabled", true))
                    val vocalEnabled = json.optBoolean("vocalRenderEnabled", json.optBoolean("vocal_render_enabled", false))
                    val vocalProvider = json.optString("vocalProvider", json.optString("vocal_provider", ""))
                    resolvedControlPortByHost[cleanHost] = respControlPort
                    RemoteStudioStatus(
                        host = cleanHost,
                        bridgePort = respBridgePort,
                        controlPort = respControlPort,
                        hostName = respHostName,
                        pluginBridgeEnabled = pluginEnabled,
                        vocalRenderEnabled = vocalEnabled,
                        vocalProvider = vocalProvider,
                        voicebanks = banks
                    )
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
            if (status != null) return@withContext status
        }
        null
    }

    /**
     * Offloads DiffSinger vocal phrase rendering to a remote PC Studio server
     * (`POST http://<host>:<controlPort>/api/vocal/render`).
     * Automatically resolves the control port (cached -> direct port -> port + 1).
     * Expects HTTP 200 raw `application/octet-stream` little-endian signed 16-bit mono PCM at `sampleRate`.
     * Returns `null` on any network or non-200 error so Android transparently falls back to local ONNX.
     */
    suspend fun renderVocalSegmentRemote(
        host: String,
        bridgePort: Int = DEFAULT_CONTROL_PORT,
        voicebankName: String,
        segment: VocalSegmentSpec,
        bpm: Double,
        sampleRate: Int,
        params: VocalExpressionParams
    ): RenderedVocalPhraseResult? = withContext(Dispatchers.IO) {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) return@withContext null
        val hostPart = if (cleanHost.contains(':') && !cleanHost.startsWith("[")) "[$cleanHost]" else cleanHost
        val bodyBytes = runCatching {
            val payload = JSONObject().apply {
                put("voicebankName", voicebankName)
                put("bpm", bpm)
                put("sampleRate", sampleRate)
                put("steps", params.diffSingerSteps.coerceIn(4, 50))
                put("params", JSONObject().apply {
                    put("breath", params.breath.toDouble())
                    put("gender", params.gender.toDouble())
                    put("tension", params.tension.toDouble())
                    put("vibratoDepth", params.vibratoDepth.toDouble())
                    put("vibratoRateHz", params.vibratoRateHz.toDouble())
                })
                val notesArr = JSONArray()
                for (n in segment.syntheticClip.notes) {
                    val resolvedPinyin = com.irideswave.model.OpenUtauPhonemizer.analyze(n.lyric).normalizedAlias
                    notesArr.put(JSONObject().apply {
                        put("startBeat", n.startBeat)
                        put("durationBeats", n.durationBeats)
                        put("pitch", n.pitch)
                        put("velocity", n.velocity.toDouble())
                        put("lyric", n.lyric)
                        put("pinyin", resolvedPinyin)
                    })
                }
                put("notes", notesArr)

                val envsObj = JSONObject()
                for (lane in segment.syntheticClip.envelopes) {
                    if (lane.points.isEmpty()) continue
                    val ptsArr = JSONArray()
                    for (pt in lane.points) {
                        ptsArr.put(JSONArray().apply {
                            put(pt.beat)
                            put(pt.value.toDouble())
                        })
                    }
                    envsObj.put(lane.param.name, ptsArr)
                }
                put("envelopes", envsObj)
            }
            payload.toString().toByteArray(Charsets.UTF_8)
        }.getOrNull() ?: return@withContext null

        for (controlPort in candidateControlPorts(cleanHost, bridgePort)) {
            val rendered = runCatching {
                val url = URL("http://$hostPart:$controlPort/api/vocal/render")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    doInput = true
                    connectTimeout = 3000
                    readTimeout = 45000
                    useCaches = false
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/octet-stream")
                    setFixedLengthStreamingMode(bodyBytes.size)
                }
                try {
                    conn.outputStream.use { os ->
                        os.write(bodyBytes)
                        os.flush()
                    }
                    if (conn.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null

                    val maxBytes = 64 * 1024 * 1024 // 64 MiB safety cap
                    val pcmBytes = conn.inputStream.use { inp ->
                        val baos = ByteArrayOutputStream(65536)
                        val buf = ByteArray(16384)
                        var total = 0
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            total += n
                            if (total > maxBytes) return@runCatching null
                            baos.write(buf, 0, n)
                        }
                        baos.toByteArray()
                    }
                    val frameCount = pcmBytes.size / 2
                    if (frameCount <= 0) return@runCatching null

                    resolvedControlPortByHost[cleanHost] = controlPort
                    val respSr = conn.getHeaderField("X-Sample-Rate")?.toIntOrNull()?.coerceIn(8000, 192000) ?: sampleRate
                    val left = FloatArray(frameCount)
                    val bb = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN)
                    for (i in 0 until frameCount) {
                        left[i] = bb.getShort(i * 2) / 32768f
                    }
                    RenderedVocalPhraseResult(
                        startBeat = segment.startBeat,
                        bpm = bpm,
                        sampleRate = respSr,
                        left = left,
                        right = left.copyOf(),
                        engineSummary = "Remote PC DiffSinger ($cleanHost:$controlPort)"
                    )
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
            if (rendered != null) return@withContext rendered
        }
        null
    }

    private fun writeFrame(out: DataOutputStream, type: Byte, sessionId: Int, payload: ByteArray) {
        val hdr = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
        hdr.put('I'.code.toByte())
        hdr.put('R'.code.toByte())
        hdr.put('B'.code.toByte())
        hdr.put('G'.code.toByte())
        hdr.put(type)
        hdr.put(0.toByte())
        hdr.putShort(sessionId.toShort())
        hdr.putInt(payload.size)
        out.write(hdr.array())
        if (payload.isNotEmpty()) {
            out.write(payload)
        }
        out.flush()
    }

    private fun readFrame(inp: DataInputStream): Pair<Byte, ByteArray>? {
        val hdr = ByteArray(12)
        inp.readFully(hdr)
        if (hdr[0] != 'I'.code.toByte() || hdr[1] != 'R'.code.toByte() ||
            hdr[2] != 'B'.code.toByte() || hdr[3] != 'G'.code.toByte()
        ) {
            return null
        }
        val bb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
        val type = hdr[4]
        val payloadSize = bb.getInt(8)
        if (payloadSize < 0 || payloadSize > 4 * 1024 * 1024) return null
        val payload = ByteArray(payloadSize)
        if (payloadSize > 0) {
            inp.readFully(payload)
        }
        return type to payload
    }
}
