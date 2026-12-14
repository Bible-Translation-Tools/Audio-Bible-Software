package org.bibletranslationtools.orature.ui.viewmodels

import org.bibletranslationtools.otter.common.device.AudioFileReader
import org.bibletranslationtools.shared.audio.engine.PcmSource
import org.bibletranslationtools.shared.audio.engine.WaveformPeakCache
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ChapterPeaksTest {

    /** A chapter's audio at one revision. Nothing here reads it. */
    private class Revision(revision: Int, override val totalFrames: Int) : PcmSource {
        override val id = "chapter-$revision"
        override val sampleRate = 44_100
        override fun openReader(): AudioFileReader = error("these tests do not read audio")
    }

    private fun staged(peaks: ChapterPeaks, revision: Int, frames: Int): Pair<Revision, WaveformPeakCache> {
        val source = Revision(revision, frames)
        val cache = WaveformPeakCache(frames)
        peaks.stage(source, cache)
        return source to cache
    }

    /** A chapter's first waveform has nothing to wait behind, so it is drawn as it fills. */
    @Test
    fun theFirstWaveformIsOnScreenWhileItIsStillBeingBuilt() {
        val peaks = ChapterPeaks()

        val (source, cache) = staged(peaks, revision = 1, frames = 1_000)

        assertEquals(1_000, peaks.timeline?.totalFrames)
        assertSame(cache, peaks.cacheFor(source))
    }

    /** The regression: a marker move blanked the waveform until the rebuild had filled it in. */
    @Test
    fun theWaveformOnScreenStaysWhileItsReplacementIsBuilt() {
        val peaks = ChapterPeaks()
        val (first, firstCache) = staged(peaks, revision = 1, frames = 1_000)
        peaks.complete(first)
        val shown = peaks.timeline

        val (second, _) = staged(peaks, revision = 2, frames = 1_500)

        assertSame(shown, peaks.timeline, "the view switched to a cache with nothing in it yet")
        assertSame(firstCache, peaks.cacheFor(first))
        assertNull(peaks.cacheFor(second), "the unfinished cache must not be drawn from")
    }

    @Test
    fun theReplacementGoesOnScreenWhenItIsBuilt() {
        val peaks = ChapterPeaks()
        val (first, _) = staged(peaks, revision = 1, frames = 1_000)
        peaks.complete(first)
        val (second, secondCache) = staged(peaks, revision = 2, frames = 1_500)

        assertTrue(peaks.complete(second))

        assertEquals(1_500, peaks.timeline?.totalFrames)
        assertSame(secondCache, peaks.cacheFor(second))
        assertNull(peaks.cacheFor(first), "the old cache was still being handed out")
    }

    /** Two changes in quick succession: the first rebuild is cancelled and must not be shown. */
    @Test
    fun aBuildThatWasReplacedBeforeItFinishedIsNeverShown() {
        val peaks = ChapterPeaks()
        val (first, _) = staged(peaks, revision = 1, frames = 1_000)
        peaks.complete(first)
        val shown = peaks.timeline
        val (second, _) = staged(peaks, revision = 2, frames = 1_500)
        val (third, thirdCache) = staged(peaks, revision = 3, frames = 2_000)

        assertFalse(peaks.complete(second))
        assertSame(shown, peaks.timeline)

        assertTrue(peaks.complete(third))
        assertEquals(2_000, peaks.timeline?.totalFrames)
        assertSame(thirdCache, peaks.cacheFor(third))
    }

    /** Undoing the only verse leaves no audio; a build still running must not bring it back. */
    @Test
    fun clearingLeavesNothingOnScreenAndNothingOnItsWay() {
        val peaks = ChapterPeaks()
        val (first, _) = staged(peaks, revision = 1, frames = 1_000)
        peaks.complete(first)
        val (second, _) = staged(peaks, revision = 2, frames = 1_500)

        peaks.clear()

        assertNull(peaks.timeline)
        assertNull(peaks.cacheFor(first))
        assertFalse(peaks.complete(second))
        assertNull(peaks.timeline)
    }
}
