package org.bibletranslationtools.otter.common.device

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
}
