package com.irideswave.engine

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import com.irideswave.model.AudioDeviceOption

/**
 * Enumerates real Android Audio Input (Built-in Mic, USB Audio Interface, Wired Headset, Bluetooth)
 * and Output devices (Speaker, USB DAC, Headphones, Bluetooth A2DP, HDMI) for DAW I/O routing.
 */
object AudioDeviceCatalog {

    fun listInputDevices(context: Context): List<AudioDeviceOption> {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return emptyList()
        return am.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .filter { it.isSource && isUserSelectableInput(it.type) }
            .distinctBy { it.id }
            .map { info ->
                val ch = info.channelCounts.maxOrNull()?.coerceAtLeast(1) ?: 1
                val typeStr = typeLabel(info.type)
                val prod = info.productName?.toString()?.trim().orEmpty()
                val label = if (prod.isNotBlank() && !prod.equals(typeStr, ignoreCase = true)) {
                    "$prod ($typeStr)"
                } else {
                    typeStr
                }
                AudioDeviceOption(
                    id = info.id,
                    name = label,
                    typeLabel = typeStr,
                    maxChannels = ch,
                    isInput = true
                )
            }
    }

    fun listOutputDevices(context: Context): List<AudioDeviceOption> {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return emptyList()
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { it.isSink && isUserSelectableOutput(it.type) }
            .distinctBy { it.id }
            .map { info ->
                val ch = info.channelCounts.maxOrNull()?.coerceAtLeast(2) ?: 2
                val typeStr = typeLabel(info.type)
                val prod = info.productName?.toString()?.trim().orEmpty()
                val label = if (prod.isNotBlank() && !prod.equals(typeStr, ignoreCase = true)) {
                    "$prod ($typeStr)"
                } else {
                    typeStr
                }
                AudioDeviceOption(
                    id = info.id,
                    name = label,
                    typeLabel = typeStr,
                    maxChannels = ch,
                    isInput = false
                )
            }
    }

    fun findInputDeviceInfo(context: Context, deviceId: Int): AudioDeviceInfo? {
        if (deviceId <= 0) return null
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        return am.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.id == deviceId }
    }

    fun findOutputDeviceInfo(context: Context, deviceId: Int): AudioDeviceInfo? {
        if (deviceId <= 0) return null
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.id == deviceId }
    }

    private fun isUserSelectableInput(type: Int): Boolean = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_MIC,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_ACCESSORY,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_LINE_ANALOG,
        AudioDeviceInfo.TYPE_LINE_DIGITAL -> true
        else -> Build.VERSION.SDK_INT >= 31 && type == AudioDeviceInfo.TYPE_BLE_HEADSET
    }

    private fun isUserSelectableOutput(type: Int): Boolean = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_ACCESSORY,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_HDMI,
        AudioDeviceInfo.TYPE_LINE_ANALOG,
        AudioDeviceInfo.TYPE_LINE_DIGITAL -> true
        else -> Build.VERSION.SDK_INT >= 31 && (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
    }

    private fun typeLabel(type: Int): String = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Built-in Mic"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Speaker"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired Headset"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Headphones"
        AudioDeviceInfo.TYPE_USB_DEVICE -> "USB Audio"
        AudioDeviceInfo.TYPE_USB_HEADSET -> "USB Headset"
        AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB Accessory"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth Mic"
        AudioDeviceInfo.TYPE_HDMI -> "HDMI"
        AudioDeviceInfo.TYPE_LINE_ANALOG -> "Line In/Out"
        AudioDeviceInfo.TYPE_LINE_DIGITAL -> "Digital Audio"
        else -> "Audio Device"
    }
}
