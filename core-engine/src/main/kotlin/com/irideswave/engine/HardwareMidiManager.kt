package com.irideswave.engine

import android.content.Context
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.irideswave.model.ConnectedMidiDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Native Android Hardware MIDI Input Manager (USB-C MIDI keyboards, controllers & BLE MIDI).
 * Supports automatic hot-plug discovery, full MIDI 1.0 running-status parsing, and zero-latency
 * routing directly to the audio engine + live UI callbacks.
 */
class HardwareMidiManager(context: Context) : AutoCloseable {

    interface Listener {
        fun onMidiNoteOn(pitch: Int, velocity: Float)
        fun onMidiNoteOff(pitch: Int)
        fun onMidiCc(ccNumber: Int, normalizedValue: Float)
        fun onMidiPitchBend(bipolarValue: Float)
    }

    private val tag = "HardwareMidiManager"
    private val midiManager = context.getSystemService(Context.MIDI_SERVICE) as? MidiManager
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    var listener: Listener? = null

    /** -1 = accept all connected MIDI devices; >= 0 = filter to specific Android MidiDeviceInfo.id */
    @Volatile
    var filterDeviceId: Int = -1

    /** 0 = Omni (all 16 channels); 1..16 = accept only that 1-based MIDI channel */
    @Volatile
    var filterChannel: Int = 0

    private val openedDevices = mutableMapOf<Int, Pair<MidiDevice, List<MidiOutputPort>>>()

    private val _connectedDevices = MutableStateFlow<List<ConnectedMidiDevice>>(emptyList())
    val connectedDevices: StateFlow<List<ConnectedMidiDevice>> = _connectedDevices.asStateFlow()

    private val _lastMidiActivityMs = MutableStateFlow(0L)
    val lastMidiActivityMs: StateFlow<Long> = _lastMidiActivityMs.asStateFlow()

    private val deviceCallback = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(device: MidiDeviceInfo) {
            Log.i(tag, "MIDI device attached: id=${device.id}")
            openIfInputSource(device)
            publishDeviceList()
        }

        override fun onDeviceRemoved(device: MidiDeviceInfo) {
            Log.i(tag, "MIDI device detached: id=${device.id}")
            closeDevice(device.id)
            publishDeviceList()
        }
    }

    fun start() {
        val mm = midiManager ?: return
        try {
            mm.registerDeviceCallback(deviceCallback, mainHandler)
            rescan()
        } catch (t: Throwable) {
            Log.w(tag, "MIDI Manager unavailable: ${t.message}")
        }
    }

    @Suppress("DEPRECATION")
    fun rescan() {
        val mm = midiManager ?: return
        try {
            val devices = mm.devices ?: return
            for (info in devices) {
                if (!openedDevices.containsKey(info.id)) {
                    openIfInputSource(info)
                }
            }
            publishDeviceList()
        } catch (t: Throwable) {
            Log.w(tag, "Failed to scan MIDI devices: ${t.message}")
        }
    }

    private fun openIfInputSource(info: MidiDeviceInfo) {
        // An external MIDI keyboard provides OUTPUT ports from the device's perspective
        if (info.outputPortCount <= 0) return
        val mm = midiManager ?: return
        try {
            mm.openDevice(info, { device ->
                if (device == null) return@openDevice
                val ports = mutableListOf<MidiOutputPort>()
                for (portIdx in 0 until info.outputPortCount) {
                    val port = device.openOutputPort(portIdx)
                    if (port != null) {
                        port.connect(MidiStreamParserReceiver(info.id))
                        ports.add(port)
                    }
                }
                if (ports.isNotEmpty()) {
                    synchronized(openedDevices) {
                        openedDevices[info.id] = device to ports
                    }
                    publishDeviceList()
                    Log.i(tag, "Connected MIDI input '${deviceDisplayName(info)}' (${ports.size} port(s))")
                } else {
                    runCatching { device.close() }
                }
            }, mainHandler)
        } catch (t: Throwable) {
            Log.e(tag, "Failed opening MIDI device ${info.id}", t)
        }
    }

    private fun closeDevice(id: Int) {
        val entry = synchronized(openedDevices) { openedDevices.remove(id) } ?: return
        entry.second.forEach { port -> runCatching { port.close() } }
        runCatching { entry.first.close() }
    }

    private fun publishDeviceList() {
        val snapshot = synchronized(openedDevices) {
            openedDevices.values.map { (dev, ports) ->
                val info = dev.info
                ConnectedMidiDevice(
                    id = info.id,
                    name = deviceDisplayName(info),
                    manufacturer = info.properties.getString(MidiDeviceInfo.PROPERTY_MANUFACTURER) ?: "",
                    outputPortCount = ports.size
                )
            }
        }
        _connectedDevices.value = snapshot
    }

    private fun deviceDisplayName(info: MidiDeviceInfo): String {
        val props = info.properties
        return props.getString(MidiDeviceInfo.PROPERTY_NAME)
            ?: props.getString(MidiDeviceInfo.PROPERTY_PRODUCT)
            ?: "MIDI Controller #${info.id}"
    }

    override fun close() {
        midiManager?.let { mm -> runCatching { mm.unregisterDeviceCallback(deviceCallback) } }
        val ids = synchronized(openedDevices) { openedDevices.keys.toList() }
        ids.forEach { closeDevice(it) }
        _connectedDevices.value = emptyList()
    }

    /**
     * Stateful MIDI 1.0 byte-stream parser (handles Running Status, multi-message packets,
     * and System Realtime bytes interspersed in channel messages).
     */
    private inner class MidiStreamParserReceiver(private val sourceDeviceId: Int) : MidiReceiver() {
        private var runningStatus = 0
        private var inSysEx = false
        private val dataBytes = IntArray(2)
        private var dataIndex = 0
        private var expectedDataLen = 0

        override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
            val targetDev = filterDeviceId
            if (targetDev >= 0 && targetDev != sourceDeviceId) return
            var anyChannelEvent = false
            val end = (offset + count).coerceAtMost(msg.size)
            for (i in offset until end) {
                val b = msg[i].toInt() and 0xFF

                // System Real-Time messages (0xF8..0xFF) can occur anywhere without affecting running status
                if (b >= 0xF8) continue

                if (b == 0xF0) {
                    inSysEx = true
                    runningStatus = 0
                    dataIndex = 0
                    expectedDataLen = 0
                    continue
                }
                if (b == 0xF7) {
                    inSysEx = false
                    continue
                }
                if (inSysEx) continue

                if ((b and 0x80) != 0) {
                    // New Status byte
                    if (b < 0xF0) {
                        runningStatus = b
                        dataIndex = 0
                        expectedDataLen = expectedLengthForStatus(b)
                    } else {
                        // System Common clears running status
                        runningStatus = 0
                        dataIndex = 0
                        expectedDataLen = expectedLengthForStatus(b)
                    }
                } else {
                    // Data byte
                    if (expectedDataLen == 0 && runningStatus != 0) {
                        expectedDataLen = expectedLengthForStatus(runningStatus)
                    }
                    if (expectedDataLen > 0) {
                        dataBytes[dataIndex++] = b
                        if (dataIndex >= expectedDataLen) {
                            if (dispatchChannelMessage(runningStatus, dataBytes[0], if (expectedDataLen >= 2) dataBytes[1] else 0)) {
                                anyChannelEvent = true
                            }
                            dataIndex = 0
                        }
                    }
                }
            }
            if (anyChannelEvent) {
                _lastMidiActivityMs.value = System.currentTimeMillis()
            }
        }

        private fun expectedLengthForStatus(status: Int): Int = when (status and 0xF0) {
            0x80, 0x90, 0xA0, 0xB0, 0xE0 -> 2
            0xC0, 0xD0 -> 1
            else -> when (status) {
                0xF1, 0xF3 -> 1
                0xF2 -> 2
                else -> 0
            }
        }

        private fun dispatchChannelMessage(status: Int, d1: Int, d2: Int): Boolean {
            val l = listener ?: return false
            val targetCh = filterChannel
            val msgCh1Based = (status and 0x0F) + 1
            if (targetCh in 1..16 && msgCh1Based != targetCh) return false
            return when (status and 0xF0) {
                0x90 -> {
                    if (d2 > 0) l.onMidiNoteOn(d1, d2 / 127f)
                    else l.onMidiNoteOff(d1)
                    true
                }
                0x80 -> {
                    l.onMidiNoteOff(d1)
                    true
                }
                0xB0 -> {
                    l.onMidiCc(d1, d2 / 127f)
                    true
                }
                0xE0 -> {
                    val raw14 = (d2 shl 7) or d1
                    l.onMidiPitchBend((raw14 - 8192f) / 8192f)
                    true
                }
                else -> false
            }
        }
    }
}
