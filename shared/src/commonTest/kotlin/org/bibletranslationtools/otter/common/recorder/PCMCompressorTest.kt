package org.bibletranslationtools.otter.common.recorder

import org.bibletranslationtools.otter.common.collections.FloatRingBuffer
import kotlin.test.Test
import kotlin.test.assertEquals

class PCMCompressorTest {

    /**
     * A column whose samples all sit below zero has a negative maximum. The max used to start from
     * Float.MIN_VALUE — the smallest POSITIVE float — so it came out as ~0 and the column was drawn
     * from its trough all the way up to the centre line: a low, slow swing below zero rendered as a
     * filled block instead of a line.
     */
    @Test
    fun aColumnOfNegativeSamplesReportsANegativeMax() {
        val columns = FloatRingBuffer(8)
        val compressor = PCMCompressor(columns, framesToCompress = 4)

        compressor.add(floatArrayOf(-100f, -200f, -300f, -400f))
        // A column is sent on once the next one starts.
        compressor.add(-1f)

        assertEquals(-400f, columns[0], "min")
        assertEquals(-100f, columns[1], "max")
    }

    @Test
    fun aColumnOfPositiveSamplesReportsAPositiveMin() {
        val columns = FloatRingBuffer(8)
        val compressor = PCMCompressor(columns, framesToCompress = 4)

        compressor.add(floatArrayOf(100f, 200f, 300f, 400f))
        compressor.add(1f)

        assertEquals(100f, columns[0], "min")
        assertEquals(400f, columns[1], "max")
    }
}
