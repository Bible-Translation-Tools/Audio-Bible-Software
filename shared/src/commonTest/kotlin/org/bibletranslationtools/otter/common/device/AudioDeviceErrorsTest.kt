package org.bibletranslationtools.otter.common.device

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * A device that will not open reaches [AudioDeviceErrors], for the app to tell the user (JVM: the
 * factories' errorRelay, which opened `AudioErrorDialog`). The failure is still thrown, so the
 * connection logs it and the transport does not happen, as before. Other failures are not reported.
 */
class AudioDeviceErrorsTest {

    private val spec = AudioSpec(sampleRate = 44_100, bitDepth = 16, channels = 1)

    private class FailingSink(private val failure: Exception) : AudioSink by MockAudioSink() {
        override fun open(spec: AudioSpec) = throw failure
    }

    private class FailingSource(private val failure: Exception) : AudioSource by MockAudioSource() {
        override fun open(spec: AudioSpec) = throw failure
    }

    @Test
    fun aPlaybackDeviceThatWillNotOpenIsReportedAndStillThrown() = runTest {
        val errors = AudioDeviceErrors()
        val reported = mutableListOf<AudioError>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { errors.errors.toList(reported) }
        val failure = AudioDeviceUnavailableException("Unable to open SourceDataLine")
        val factory = AudioPlayerConnectionFactory(FailingSink(failure), IdentityAudioProcessor(), errors)

        val thrown = assertFailsWith<AudioDeviceUnavailableException> {
            factory.connect(connectionId = 1, MockAudioFileReader(totalFrames = 1000), 0)
        }

        assertSame(failure, thrown)
        assertEquals(listOf(AudioErrorType.PLAYBACK), reported.map { it.type })
        assertSame(failure, reported.single().cause)
    }

    @Test
    fun theNextPlayTriesTheDeviceAgain() = runTest {
        val errors = AudioDeviceErrors()
        val reported = mutableListOf<AudioError>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { errors.errors.toList(reported) }
        val factory = AudioPlayerConnectionFactory(
            FailingSink(AudioDeviceUnavailableException("Unable to open SourceDataLine")),
            IdentityAudioProcessor(),
            errors
        )
        val reader = MockAudioFileReader(totalFrames = 1000)

        repeat(2) {
            assertFailsWith<AudioDeviceUnavailableException> { factory.connect(connectionId = 1, reader, 0) }
        }

        assertEquals(2, reported.size, "a failed open must not count as connected, or the retry would be skipped")
    }

    @Test
    fun otherPlaybackFailuresAreNotReported() = runTest {
        val errors = AudioDeviceErrors()
        val reported = mutableListOf<AudioError>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { errors.errors.toList(reported) }
        val factory = AudioPlayerConnectionFactory(
            FailingSink(IllegalStateException("not a device problem")),
            IdentityAudioProcessor(),
            errors
        )

        assertFailsWith<IllegalStateException> {
            factory.connect(connectionId = 1, MockAudioFileReader(totalFrames = 1000), 0)
        }

        assertTrue(reported.isEmpty())
    }

    @Test
    fun aRecordingDeviceThatWillNotOpenIsReportedAndStillThrown() = runTest {
        val errors = AudioDeviceErrors()
        val reported = mutableListOf<AudioError>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { errors.errors.toList(reported) }
        val failure = AudioDeviceUnavailableException("Unable to open TargetDataLine")
        val factory = AudioRecorderConnectionFactory(FailingSource(failure), backgroundScope, errors)

        val thrown = assertFailsWith<AudioDeviceUnavailableException> {
            factory.startRecording(connectionId = 1, spec)
        }

        assertSame(failure, thrown)
        assertEquals(listOf(AudioErrorType.RECORDING), reported.map { it.type })
    }
}
