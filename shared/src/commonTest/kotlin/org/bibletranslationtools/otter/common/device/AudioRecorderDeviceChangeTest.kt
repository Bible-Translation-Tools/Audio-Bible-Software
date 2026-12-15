package org.bibletranslationtools.otter.common.device

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.fail

/**
 * Choosing another input device in settings has to move a running recorder onto it.
 *
 * Narration starts the microphone when its screen opens and keeps it running until the screen
 * closes, so a device picked from the settings drawer always arrives mid-recording.
 */
class AudioRecorderDeviceChangeTest {

    private val spec = AudioSpec()

    @Test
    fun changingTheDeviceWhileRecordingDeliversAudioFromTheNewDevice() = runTest {
        val first = CaptureDevice(tag = 1)
        val second = CaptureDevice(tag = 2)
        val factory = AudioRecorderConnectionFactory(first)
        val recorder = AudioRecorderConnection(id = 1, factory = factory, scope = this)
        recorder.startAndJoin(spec)

        factory.updateHardwareSource(second)

        assertEquals(2.toByte(), nextPacketTag(recorder), "audio after the change comes from the new device")
        assertFalse(first.isOpen, "the old device is released")
        recorder.stopAndJoin()
    }

    @Test
    fun changingTheDeviceWhilePausedResumesOnTheNewDevice() = runTest {
        val first = CaptureDevice(tag = 1)
        val second = CaptureDevice(tag = 2)
        val factory = AudioRecorderConnectionFactory(first)
        val recorder = AudioRecorderConnection(id = 1, factory = factory, scope = this)
        recorder.startAndJoin(spec)
        recorder.pause()
        awaitReal("the paused recorder to stop its device") { !first.isStarted }

        factory.updateHardwareSource(second)
        recorder.startAndJoin(spec)

        assertEquals(2.toByte(), nextPacketTag(recorder), "resuming records from the new device")
        recorder.stopAndJoin()
    }

    @Test
    fun aDeviceThatFailsToOpenDoesNotStopTheNextChange() = runTest {
        val broken = AudioDevice("broken", "Unplugged", AudioDevice.DeviceType.INPUT)
        val working = AudioDevice("working", "Headset", AudioDevice.DeviceType.INPUT)
        val brokenSource = UnopenableDevice()
        val workingSource = CaptureDevice(tag = 2)
        val sources = mapOf(broken to brokenSource, working to workingSource)
        val factory = AudioRecorderConnectionFactory(CaptureDevice(tag = 1))
        val selector = FakeSelector()
        val configScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        AudioSystemConfig(
            scope = configScope,
            selector = selector,
            playerFactory = AudioPlayerConnectionFactory(MockAudioSink(), IdentityAudioProcessor()),
            recorderFactory = factory,
            hardwareProvider = object : AudioHardwareProvider {
                override fun createSink(device: AudioDevice): AudioSink = error("no output device is selected")
                override fun createSource(device: AudioDevice): AudioSource = sources.getValue(device)
            }
        ).start()
        val recorder = AudioRecorderConnection(id = 1, factory = factory, scope = this)
        recorder.startAndJoin(spec)

        selector.selectInputDevice(broken)
        awaitReal("the broken device to be tried") { brokenSource.openAttempts > 0 }
        selector.selectInputDevice(working)
        awaitReal("the working device to start") { workingSource.isStarted }

        assertEquals(2.toByte(), nextPacketTag(recorder), "the recorder moves on to the working device")
        recorder.stopAndJoin()
        configScope.cancel()
    }

    @Test
    fun aRecorderWhoseDeviceWouldNotOpenStartsOnTheNextDevice() = runTest {
        val factory = AudioRecorderConnectionFactory(UnopenableDevice())
        val recorder = AudioRecorderConnection(id = 1, factory = factory, scope = this)
        runCatching { recorder.startAndJoin(spec) }

        factory.updateHardwareSource(CaptureDevice(tag = 2))

        assertEquals(2.toByte(), nextPacketTag(recorder), "choosing a working device starts recording")
        recorder.stopAndJoin()
    }

    /** The first byte of the next packet the recorder emits, or a failure if none arrives. */
    private suspend fun nextPacketTag(recorder: AudioRecorderConnection): Byte =
        withContext(Dispatchers.Default) {
            withTimeoutOrNull(2_000) { recorder.getAudioStream().first()[0] }
                ?: fail("no audio arrived within 2s")
        }

    private suspend fun awaitReal(what: String, predicate: () -> Boolean) =
        withContext(Dispatchers.Default) {
            withTimeoutOrNull(5_000) { while (!predicate()) delay(5) }
                ?: fail("timed out waiting for $what")
        }

    /** Like a real capture line, it delivers audio only once opened and started; every byte is [tag]. */
    private class CaptureDevice(private val tag: Byte) : AudioSource {
        @Volatile var isOpen = false
        @Volatile var isStarted = false

        override fun open(spec: AudioSpec) { isOpen = true }
        override fun start() { isStarted = true }
        override fun stop() { isStarted = false }
        override fun close() { isOpen = false; isStarted = false }

        override fun read(data: ByteArray, offset: Int, size: Int): Int {
            if (!isOpen || !isStarted) return 0
            data.fill(tag, offset, offset + size)
            return size
        }
    }

    /** A device that is busy or unplugged: opening it throws, as a real capture line does. */
    private class UnopenableDevice : AudioSource {
        @Volatile var openAttempts = 0

        override fun open(spec: AudioSpec) {
            openAttempts++
            throw IllegalStateException("line unavailable")
        }
        override fun start() {}
        override fun stop() {}
        override fun close() {}
        override fun read(data: ByteArray, offset: Int, size: Int) = 0
    }

    private class FakeSelector : AudioDeviceSelector {
        override val activeOutputDevice = MutableStateFlow<AudioDevice?>(null)
        override val activeInputDevice = MutableStateFlow<AudioDevice?>(null)
        override fun getOutputDevices(spec: AudioSpec) = emptyList<AudioDevice>()
        override fun getInputDevices(spec: AudioSpec) = emptyList<AudioDevice>()
        override fun selectOutputDevice(device: AudioDevice?) { activeOutputDevice.value = device }
        override fun selectInputDevice(device: AudioDevice?) { activeInputDevice.value = device }
    }
}
