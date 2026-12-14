package org.bibletranslationtools.shared.audio.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Column c of the fake buffer holds min = -(c + 1) and max = c + 1, so the pixel that covers
 * columns [a, b] must come out as exactly (-(b + 1), b + 1), and a column nobody drew is missing
 * from the range.
 */
class PeakColumnsTest {

    private fun columns(count: Int) = FloatArray(count * 2).also {
        for (c in 0 until count) {
            it[c * 2] = -(c + 1).toFloat()
            it[c * 2 + 1] = (c + 1).toFloat()
        }
    }

    private data class Drawn(val pixel: Int, val min: Float, val max: Float)

    private fun draw(columns: FloatArray, pixels: Int): List<Drawn> {
        val drawn = mutableListOf<Drawn>()
        forEachPixelOfPeakColumns(columns, pixels) { pixel, min, max -> drawn += Drawn(pixel, min, max) }
        return drawn
    }

    @Test
    fun aScreenAsWideAsTheBufferDrawsEachColumnAtItsOwnPixel() {
        val drawn = draw(columns(8), pixels = 8)

        assertEquals((0 until 8).map { Drawn(it, -(it + 1).toFloat(), (it + 1).toFloat()) }, drawn)
    }

    /** The window was narrowed after the renderer was sized: the newest audio must still be there. */
    @Test
    fun aNarrowerScreenStillShowsEveryColumn() {
        val drawn = draw(columns(4410), pixels = 1600)

        assertEquals(1600, drawn.size)
        // Each pixel carries the peak of the last column under it, and the columns under
        // neighbouring pixels meet with none skipped: the peaks are the column ends in order.
        var nextColumn = 0
        for (pixel in drawn) {
            val lastColumn = pixel.max.toInt() - 1
            assertTrue(lastColumn >= nextColumn, "pixel ${pixel.pixel} covers no new column")
            assertEquals(-pixel.max, pixel.min)
            nextColumn = lastColumn + 1
        }
        assertEquals(4410, nextColumn, "the newest columns were not drawn")
    }

    /** The loudest column under a pixel is the one drawn, wherever it sits among them. */
    @Test
    fun aPixelShowsThePeakOfAllItsColumnsNotJustTheFirst() {
        val buffer = FloatArray(6 * 2) // six silent columns
        buffer[4 * 2] = -900f          // a peak in column 4, the middle of the second pixel's three
        buffer[4 * 2 + 1] = 700f

        val drawn = draw(buffer, pixels = 2)

        assertEquals(listOf(Drawn(0, 0f, 0f), Drawn(1, -900f, 700f)), drawn)
    }

    /** The window was widened: the audio fills it instead of stopping part-way across. */
    @Test
    fun aWiderScreenRepeatsColumnsToFillTheWidth() {
        val drawn = draw(columns(4), pixels = 10)

        assertEquals(10, drawn.size)
        assertEquals(listOf(1f, 1f, 1f, 2f, 2f, 3f, 3f, 3f, 4f, 4f), drawn.map { it.max })
    }

    @Test
    fun anEmptyBufferOrAScreenWithNoWidthDrawsNothing() {
        assertEquals(emptyList(), draw(FloatArray(0), pixels = 100))
        assertEquals(emptyList(), draw(columns(8), pixels = 0))
    }
}
