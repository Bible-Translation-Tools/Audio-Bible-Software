package org.bibletranslationtools.otter.common.device

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A read must never be left to block inside the capture line.
 *
 * `TargetDataLine.read` waits for the bytes it is short of by sleeping a quarter of the line's buffer
 * between looks, and the line is opened at JavaSound's default of 500 ms. So a read that arrived a
 * moment before the audio did slept 125 ms, and the microphone reached the app in bursts that far
 * apart — the live waveform moved eight times a second, and a verse marker dropped at the end of a
 * word landed up to 125 ms back inside it, because the audio after that point had not been delivered
 * yet.
 */
class JvmAudioSourceReadTest {

    private val spec = AudioSpec(sampleRate = 44_100, bitDepth = 16, channels = 1)
    private val packetBytes = 1024

    @Test
    fun aReadOnlyAsksTheLineForAudioItAlreadyHolds() {
        // The line fills a little more each time it is asked, as a device delivering audio does.
        val line = FillingCaptureLine(bytesPerLook = 300)
        val source = JvmAudioSource { line }
        source.open(spec)
        source.start()

        val read = source.read(ByteArray(packetBytes), 0, packetBytes)

        assertEquals(packetBytes, read)
        assertEquals(1, line.reads.size, "one read, once the packet was there")
        assertTrue(
            line.reads.single().availableAtTheTime >= packetBytes,
            "the line was asked for $packetBytes bytes while holding only " +
                "${line.reads.single().availableAtTheTime}: that read blocks in the line"
        )
    }

    @Test
    fun aStoppedLineHandsControlBackInsteadOfWaitingForever() {
        val line = FillingCaptureLine(bytesPerLook = 0)
        val source = JvmAudioSource { line }
        source.open(spec)
        // Never started: no audio is coming, and the caller may be waiting to stop.

        val read = source.read(ByteArray(packetBytes), 0, packetBytes)

        assertEquals(0, read)
    }

    /**
     * A line whose available() cannot be trusted still has to record. The first read finds that out
     * the slow way; after that the source reads it the old, blocking way rather than waiting out
     * every packet.
     */
    @Test
    fun aLineThatHidesItsAudioIsReadInBlockingModeFromThenOn() {
        val line = FakeTargetDataLine(ExclusiveCaptureDevice()) // available() is always 0
        val source = JvmAudioSource { line }
        source.open(spec)
        source.start()

        assertEquals(packetBytes, source.read(ByteArray(packetBytes), 0, packetBytes))

        val started = System.nanoTime()
        repeat(20) { assertEquals(packetBytes, source.read(ByteArray(packetBytes), 0, packetBytes)) }
        val elapsedMillis = (System.nanoTime() - started) / 1_000_000

        assertTrue(
            elapsedMillis < 200,
            "20 packets took ${elapsedMillis}ms: the source is still waiting on available() for each"
        )
    }
}

/** A capture line that holds [bytesPerLook] more audio each time it is asked how much it has. */
private class FillingCaptureLine(
    private val bytesPerLook: Int
) : FakeTargetDataLine(ExclusiveCaptureDevice()) {

    class Read(val requested: Int, val availableAtTheTime: Int)

    val reads = mutableListOf<Read>()
    private var held = 0

    override fun available(): Int {
        if (isRunning) held += bytesPerLook
        return held
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (!isRunning) return 0
        reads.add(Read(len, held))
        val given = minOf(len, held)
        held -= given
        return given
    }
}
