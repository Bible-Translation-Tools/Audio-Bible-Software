package org.bibletranslationtools.otter.common.device

import javax.sound.sampled.LineUnavailableException
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

/**
 * A device that will not open comes out of the sink as [AudioDeviceUnavailableException], which is
 * what the player factory reports so the app can show the user. The JDK's own error stays the cause,
 * so the log still says what the device said.
 */
class JvmAudioSinkUnavailableTest {

    private val spec = AudioSpec(sampleRate = 44_100, bitDepth = 16, channels = 1)

    @Test
    fun aLineThatWillNotOpenIsReportedAsAnUnavailableDevice() {
        val refusal = LineUnavailableException("line with format PCM_SIGNED 44100.0 Hz not supported.")
        val sink = JvmAudioSink { FakeSourceDataLine(openFailure = refusal) }

        val thrown = assertFailsWith<AudioDeviceUnavailableException> { sink.open(spec) }

        assertSame(refusal, thrown.cause)
    }

    @Test
    fun aDeviceThatCannotBeFoundIsReportedAsAnUnavailableDevice() {
        val missing = IllegalArgumentException("Line unsupported: interface SourceDataLine")
        val sink = JvmAudioSink { throw missing }

        val thrown = assertFailsWith<AudioDeviceUnavailableException> { sink.open(spec) }

        assertSame(missing, thrown.cause)
    }

    @Test
    fun noLineAtAllIsReportedAsAnUnavailableDevice() {
        val sink = JvmAudioSink { null }

        assertFailsWith<AudioDeviceUnavailableException> { sink.open(spec) }
    }
}
