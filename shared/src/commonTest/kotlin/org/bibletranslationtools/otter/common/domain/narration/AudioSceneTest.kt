package org.bibletranslationtools.otter.common.domain.narration

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.bibletranslationtools.otter.common.device.IndexedAudioFileReader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class AudioSceneTest {

    /**
     * The instant a verse starts recording, the write head is exactly where the recorded audio ends,
     * so the live take joins it at the centre of the buffer. With a width that does not divide the
     * frames on screen (441,000 / 4096 is 107.67, used as 107) the join was computed 13 columns past
     * the centre, the copy was asked for a negative length, and the render threw — on every tick
     * until the take had grown enough to pull the join back. Seen in the field as
     * "arraycopy: length -26 is negative", three ticks in a row at each verse boundary.
     */
    @Test
    fun aLiveTakeJoiningAtTheWriteHeadStillRenders() = runBlocking {
        val width = 4096
        val reader = IndexedAudioFileReader(totalFrames = SAMPLE_RATE * 3).apply { open() }
        val mic = MutableSharedFlow<ByteArray>(extraBufferCapacity = 64)
        val recording = MutableStateFlow(true)
        val liveTake = ActiveRecordingDrawable(mic, recording, width / 2, SECONDS_ON_SCREEN / 2, SAMPLE_RATE)
        val scene = AudioScene(
            reader, mic, recording, width, SECONDS_ON_SCREEN, SAMPLE_RATE,
            activeDrawable = liveTake
        )

        try {
            // The scene only overlays a take that has data, and the take is fed asynchronously.
            eventually {
                mic.tryEmit(ByteArray(1024) { 1 })
                liveTake.hasData()
            }

            val (buffer, viewports) = scene.getNarrationDrawable(location = reader.totalFrames)

            assertEquals(width * 2, buffer.size)
            assertEquals(listOf(scene.getViewPortRange(reader.totalFrames)), viewports)
        } finally {
            scene.close()
        }
    }

    /**
     * A write head drawn between mic packets is ahead of the audio that has arrived, and the take
     * has to be drawn that far short of the centre — otherwise a long take stands still until the
     * next packet while the markers and the rest of the view move on without it.
     */
    @Test
    fun aTakeThatFillsTheViewIsDrawnShortOfTheCentreByHowFarTheHeadIsAhead() = runBlocking {
        val width = 4410 // 100 frames per column
        val reader = IndexedAudioFileReader(totalFrames = 1_000).apply { open() }
        val mic = MutableSharedFlow<ByteArray>(extraBufferCapacity = 4096)
        val recording = MutableStateFlow(true)
        val liveTake = ActiveRecordingDrawable(mic, recording, width / 2, SECONDS_ON_SCREEN / 2, SAMPLE_RATE)
        val scene = AudioScene(
            reader, mic, recording, width, SECONDS_ON_SCREEN, SAMPLE_RATE,
            activeDrawable = liveTake
        )
        // Well past five seconds into the take: the recorded audio is off the left edge.
        val writeHead = reader.totalFrames + SAMPLE_RATE * 7
        val centre = width // index of the centre column's min, in (min, max) pairs

        try {
            // Fill the take's five-second window with a constant, audible level.
            val loudPacket = ByteArray(1024) { i -> if (i % 2 == 0) 0x10 else 0x27 } // 10,000
            eventually(timeoutMs = 8000) {
                repeat(64) { mic.tryEmit(loudPacket) }
                liveTake.getWaveformDrawable()[centre - 4] != 0f
            }

            val (level, _) = scene.getNarrationDrawable(location = writeHead)
            assertTrue(level[centre - 4] != 0f, "with the head on the take's end, the take reaches the centre")

            // 500 frames ahead is five columns.
            val (ahead, _) = scene.getNarrationDrawable(location = writeHead + 500, framesAheadOfTake = 500)
            assertTrue(ahead[centre - 16] != 0f, "the take is still there, further back")
            for (i in centre - 10 until centre) {
                assertEquals(0f, ahead[i], "column value $i is past the end of the take")
            }
        } finally {
            scene.close()
        }
    }

    /** What the narration page relies on: at its width a column is a whole number of frames, so the
     *  write head — half a window in — is the centre column exactly. */
    @Test
    fun aWidthThatDividesTheWindowPutsTheWriteHeadOnTheCentreColumn() {
        val framesOnScreen = SECONDS_ON_SCREEN * SAMPLE_RATE

        assertEquals(2205, framesToPixels(framesOnScreen / 2, 4410, framesOnScreen))
    }

    private suspend fun eventually(timeoutMs: Long = 4000, condition: () -> Boolean) {
        val started = System.currentTimeMillis()
        while (System.currentTimeMillis() - started < timeoutMs) {
            if (condition()) return
            delay(10)
        }
        fail("Condition was not met within ${timeoutMs}ms")
    }

    private companion object {
        const val SAMPLE_RATE = 44_100
        const val SECONDS_ON_SCREEN = 10
    }
}
