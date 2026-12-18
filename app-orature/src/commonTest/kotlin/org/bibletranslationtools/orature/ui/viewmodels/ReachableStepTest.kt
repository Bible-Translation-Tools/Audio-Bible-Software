package org.bibletranslationtools.orature.ui.viewmodels

import org.bibletranslationtools.orature.ui.translation.ChunkingStep
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Guards the way out of Chunking for a chapter that was never chunked.
 *
 * Its markers are saved only by moving forward out of Chunking, and a step opens only when it is
 * reachable. Going by the saved chunks alone such a chapter has none, so Blind Draft stayed locked
 * and the markers could never be saved.
 */
class ReachableStepTest {
    @Test
    fun `a chapter with no chunks stays at chunking until markers are placed`() {
        assertEquals(ChunkingStep.CHUNKING, reachableStep(ChunkingStep.CHUNKING, unsavedChunkMarkers = false))
    }

    @Test
    fun `unsaved markers open blind draft, the step that saves them`() {
        assertEquals(ChunkingStep.BLIND_DRAFT, reachableStep(ChunkingStep.CHUNKING, unsavedChunkMarkers = true))
    }

    @Test
    fun `unsaved markers never open more than blind draft, nor lock what the chunks already allow`() {
        ChunkingStep.entries.filter { it.ordinal >= ChunkingStep.BLIND_DRAFT.ordinal }.forEach { saved ->
            assertEquals(saved, reachableStep(saved, unsavedChunkMarkers = true))
            assertEquals(saved, reachableStep(saved, unsavedChunkMarkers = false))
        }
    }
}
