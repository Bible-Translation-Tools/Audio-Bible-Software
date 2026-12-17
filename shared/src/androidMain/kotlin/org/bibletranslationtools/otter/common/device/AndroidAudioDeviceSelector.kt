package org.bibletranslationtools.otter.common.device

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import org.bibletranslationtools.shared.resources.Res
import org.bibletranslationtools.shared.resources.audio_device_bluetooth
import org.bibletranslationtools.shared.resources.audio_device_builtin_back_mic
import org.bibletranslationtools.shared.resources.audio_device_builtin_mic
import org.bibletranslationtools.shared.resources.audio_device_builtin_speaker
import org.bibletranslationtools.shared.resources.audio_device_earpiece
import org.bibletranslationtools.shared.resources.audio_device_hearing_aid
import org.bibletranslationtools.shared.resources.audio_device_numbered
import org.bibletranslationtools.shared.resources.audio_device_usb
import org.bibletranslationtools.shared.resources.audio_device_wired_headphones
import org.bibletranslationtools.shared.resources.audio_device_wired_headset
import org.jetbrains.compose.resources.getString

class AndroidAudioDeviceSelector(private val context: Context) : AudioDeviceSelector {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _activeOutputDevice = MutableStateFlow<AudioDevice?>(null)
    override val activeOutputDevice = _activeOutputDevice.asStateFlow()

    private val _activeInputDevice = MutableStateFlow<AudioDevice?>(null)
    override val activeInputDevice = _activeInputDevice.asStateFlow()

    override fun getOutputDevices(spec: AudioSpec): List<AudioDevice> {
        return audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .toPickerDevices(AudioDevice.DeviceType.OUTPUT, OUTPUT_TYPES)
    }

    override fun getInputDevices(spec: AudioSpec): List<AudioDevice> {
        return audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .toPickerDevices(AudioDevice.DeviceType.INPUT, INPUT_TYPES)
    }

    override fun selectOutputDevice(device: AudioDevice?) {
        _activeOutputDevice.value = device
        // On Android, simply selecting the device in our flow doesn't
        // route the audio. Routing is handled by the Communication strategy
        // or by passing the device to the AudioTrack/AudioRecord in the HardwareProvider.
    }

    override fun selectInputDevice(device: AudioDevice?) {
        _activeInputDevice.value = device
    }

    private fun Array<AudioDeviceInfo>.toPickerDevices(
        kind: AudioDevice.DeviceType,
        pickable: Set<Int>
    ): List<AudioDevice> = runBlocking {
        val labeled = filter { it.type in pickable }.map { it to it.label() }
        val totals = labeled.groupingBy { it.second }.eachCount()
        val seen = HashMap<String, Int>()
        labeled.map { (info, label) ->
            val n = (seen[label] ?: 0) + 1
            seen[label] = n
            val name = if (totals.getValue(label) > 1) getString(Res.string.audio_device_numbered, label, n) else label
            AudioDevice(id = info.id.toString(), name = name, type = kind)
        }
    }

    private suspend fun AudioDeviceInfo.label(): String {
        val external = productName?.toString()?.takeIf { it.isNotBlank() }
        return when (type) {
            AudioDeviceInfo.TYPE_BUILTIN_MIC -> getString(
                if (Build.VERSION.SDK_INT >= 28 && address == "back") Res.string.audio_device_builtin_back_mic
                else Res.string.audio_device_builtin_mic
            )
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> getString(Res.string.audio_device_builtin_speaker)
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> getString(Res.string.audio_device_earpiece)
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> getString(Res.string.audio_device_wired_headset)
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> getString(Res.string.audio_device_wired_headphones)
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET ->
                external ?: getString(Res.string.audio_device_usb)
            AudioDeviceInfo.TYPE_HEARING_AID -> external ?: getString(Res.string.audio_device_hearing_aid)
            else -> external ?: getString(Res.string.audio_device_bluetooth)
        }
    }

    private companion object {
        val INPUT_TYPES = setOf(
            AudioDeviceInfo.TYPE_BUILTIN_MIC,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
        )

        val OUTPUT_TYPES = setOf(
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_HEARING_AID,
        )
    }
}