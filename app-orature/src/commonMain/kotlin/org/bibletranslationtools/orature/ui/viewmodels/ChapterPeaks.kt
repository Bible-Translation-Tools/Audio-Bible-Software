package org.bibletranslationtools.orature.ui.viewmodels

import org.bibletranslationtools.shared.audio.engine.AudioTimeline
import org.bibletranslationtools.shared.audio.engine.PcmSource
import org.bibletranslationtools.shared.audio.engine.WaveformPeakCache

/**
 * The chapter waveform the idle narration view draws, and the one being built to replace it.
 *
 * The peaks are rebuilt from the chapter's audio every time its verses change. The new cache used
 * to go on screen the moment its build started, empty: the waveform vanished and was drawn back in
 * as the cache filled, after every marker move, undo and redo. Here the waveform that is on screen
 * stays there until its replacement is complete, and the two change places in one step.
 *
 * Main thread only, except [timeline], which the waveform ticker reads from its own thread.
 */
internal class ChapterPeaks {

    /** What the view draws; null when the chapter has no audio, or none has been built yet. */
    @Volatile
    var timeline: AudioTimeline? = null
        private set
    private var cache: WaveformPeakCache? = null
    private var source: PcmSource? = null

    private var stagedTimeline: AudioTimeline? = null
    private var stagedCache: WaveformPeakCache? = null
    private var stagedSource: PcmSource? = null

    /** The cache to draw [source] from: the one on screen's, and no other. */
    fun cacheFor(source: PcmSource): WaveformPeakCache? =
        if (source.id == this.source?.id) cache else null

    /**
     * A build of [cache] from [source] is starting. It replaces whatever was staged before.
     *
     * With nothing on screen there is nothing to keep, so it is shown straight away and fills in
     * as it is built, which is how a chapter first appears.
     */
    fun stage(source: PcmSource, cache: WaveformPeakCache) {
        stagedTimeline = AudioTimeline.ofWholeSource(source)
        stagedCache = cache
        stagedSource = source
        if (timeline == null) showStaged()
    }

    /**
     * The build of [source] is over, and its waveform goes on screen.
     *
     * @return false, changing nothing, when a newer build has been staged since: that one will
     * replace what is on screen when it finishes.
     */
    fun complete(source: PcmSource): Boolean {
        if (stagedSource !== source) return false
        showStaged()
        stagedTimeline = null
        stagedCache = null
        stagedSource = null
        return true
    }

    /** The chapter has no audio: nothing on screen and nothing on its way. */
    fun clear() {
        timeline = null
        cache = null
        source = null
        stagedTimeline = null
        stagedCache = null
        stagedSource = null
    }

    private fun showStaged() {
        cache = stagedCache
        source = stagedSource
        // Last: the ticker takes a timeline to mean there is something to draw.
        timeline = stagedTimeline
    }
}
