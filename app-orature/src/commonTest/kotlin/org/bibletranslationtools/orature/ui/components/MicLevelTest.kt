package org.bibletranslationtools.orature.ui.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MicLevelTest {
    @Test
    fun `silence has no status, then quiet, good and loud by peak`() {
        assertNull(micLevel(0f))
        assertEquals(MicLevel.QUIET, micLevel(0.01f))
        assertEquals(MicLevel.GOOD, micLevel(0.3f))
        assertEquals(MicLevel.LOUD, micLevel(0.9f))
    }

    @Test
    fun `the bar maps -60 to 0 dBFS onto 0 to 1`() {
        assertEquals(0f, dbFraction(0f))
        assertEquals(0f, dbFraction(0.0005f)) // below -60 dB
        assertEquals(1f, dbFraction(1f))
        assertEquals(0.5f, dbFraction(0.031622776f), 0.001f) // -30 dB
    }
}
