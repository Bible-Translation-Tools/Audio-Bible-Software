package org.bibletranslationtools.shared.audio.engine

import kotlinx.coroutines.runBlocking
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A marker drawn over the waveform has to sit on the waveform column that holds its frame, at
 * every scroll position. These place a marker with [waveformPixelOfFrame] and find the column the
 * real renderer, [fillWindow], put that frame in.
 */
class WaveformWindowTest {

    /**
     * The fake's sample value is its frame index, and with 512 frames to a pixel every column is
     * eight whole cache buckets: the column that holds frame F is the one whose min..max spans F.
     */
    @Test
    fun aMarkerStaysOnTheColumnThatHoldsItsFrameWhileTheViewScrolls() {
        val width = 20f
        val framesOnScreen = 20 * 512
        val markerFrame = 12_345

        val source = FakeFrameValueSource(30_000)
        val cache = WaveformPeakCache(source.totalFrames)
        runBlocking { buildPeakCache(source, cache, EmptyCoroutineContext) }
        val timeline = AudioTimeline.ofWholeSource(source)
        val columns = width.toInt() + 1
        val mins = FloatArray(columns)
        val maxs = FloatArray(columns)

        var checked = 0
        for (displayFrame in 8_000L..17_000L step 37) {
            val first = waveformFirstColumn(displayFrame, framesOnScreen, width)
            val shift = waveformColumnShift(displayFrame, framesOnScreen, width)
            timeline.fillWindow(
                first, columns, waveformFramesPerPixel(framesOnScreen, width), { cache }, mins, maxs
            )
            val index = (0 until columns).singleOrNull { markerFrame >= mins[it] && markerFrame <= maxs[it] }
                ?: continue // the marker's column has scrolled out of the window
            checked++

            assertEquals(
                index + shift,
                waveformPixelOfFrame(markerFrame, displayFrame, framesOnScreen, width),
                "the marker left its waveform column with the playhead at $displayFrame"
            )
        }
        assertTrue(checked > 100, "the scroll barely had the marker in view ($checked positions)")
    }

    /** The widths real windows have: 441,000 frames never divide evenly into the pixels. */
    @Test
    fun aFrameBelongsToTheColumnWhoseRangeTheRendererGivesIt() {
        val framesOnScreen = 441_000
        for (width in listOf(1_237f, 1_600f, 3_200f)) {
            val fpp = waveformFramesPerPixel(framesOnScreen, width)
            for (frame in 0..200_000 step 7) {
                val column = waveformColumnOfFrame(frame, framesOnScreen, width)
                // fillWindow's own bounds for column k.
                val first = floor(column * fpp).toInt()
                val end = floor((column + 1) * fpp).toInt()
                assertTrue(frame in first until end, "frame $frame is not in column $column at width $width")
            }
        }
    }

    @Test
    fun theWindowMovesAWholePixelAtATimeAndNeverBackwards() {
        val framesOnScreen = 441_000
        val width = 1_600f
        val markerFrame = 1_000_003

        var previous = waveformPixelOfFrame(markerFrame, 900_000L, framesOnScreen, width)
        for (displayFrame in 900_001L..910_000L) {
            val pixel = waveformPixelOfFrame(markerFrame, displayFrame, framesOnScreen, width)
            assertTrue(previous - pixel in 0..1, "the marker jumped from $previous to $pixel at $displayFrame")
            previous = pixel
        }
    }

    @Test
    fun aFrameFarOutOfViewIsOffScreenWithoutOverflowing() {
        // A hundred pixels to the frame: the last frame an Int can hold is 2 × 10¹¹ pixels away.
        val pixel = waveformPixelOfFrame(Int.MAX_VALUE, 0L, framesOnScreen = 10, widthPx = 1_000f)

        assertEquals(1_000_000, pixel)
    }
}
