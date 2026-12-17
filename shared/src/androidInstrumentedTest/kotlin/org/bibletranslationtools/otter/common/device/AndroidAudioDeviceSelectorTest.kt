package org.bibletranslationtools.otter.common.device

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidAudioDeviceSelectorTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val selector = AndroidAudioDeviceSelector(context)

    private val systemRoutes = setOf(
        AudioDeviceInfo.TYPE_TELEPHONY,
        AudioDeviceInfo.TYPE_REMOTE_SUBMIX,
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE,
    )

    @Test
    fun inputDevicesHaveDistinctNames() {
        assertDistinctNames(selector.getInputDevices(AudioSpec()))
    }

    @Test
    fun outputDevicesHaveDistinctNames() {
        assertDistinctNames(selector.getOutputDevices(AudioSpec()))
    }

    @Test
    fun systemRoutesAreNotListed() {
        val listed = (selector.getInputDevices(AudioSpec()) + selector.getOutputDevices(AudioSpec()))
            .map { it.id }.toSet()
        val leaked = audioManager.getDevices(AudioManager.GET_DEVICES_ALL)
            .filter { it.type in systemRoutes && it.id.toString() in listed }
        assertTrue("system routes listed: ${leaked.map { it.type }}", leaked.isEmpty())
    }

    private fun assertDistinctNames(devices: List<AudioDevice>) {
        assertTrue("no devices listed", devices.isNotEmpty())
        val names = devices.map { it.name }
        assertEquals("duplicate names: $names", names.size, names.toSet().size)
    }
}
