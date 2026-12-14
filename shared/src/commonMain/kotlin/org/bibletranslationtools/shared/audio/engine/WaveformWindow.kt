package org.bibletranslationtools.shared.audio.engine

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round

/*
 * Where the scrolling waveform puts things on screen.
 *
 * The waveform shows [framesOnScreen] frames across the view with the playhead at the centre. It
 * is drawn in columns one pixel wide on an absolute grid — column k always covers frames
 * [floor(k * fpp), floor((k + 1) * fpp)), see [fillWindow] — and the whole window is moved in whole
 * pixels as the playhead advances, which is what keeps the lines crisp.
 *
 * Anything drawn over the waveform has to be placed by the same arithmetic. A verse marker placed
 * by its own, at round((frame - left) / fpp), agrees with the waveform to within a pixel but rounds
 * at different moments, so it shook by a pixel against the wave for as long as the view scrolled.
 */

/** Frames per one-pixel column. Double: at Float precision the grid drifts past ~6 minutes. */
fun waveformFramesPerPixel(framesOnScreen: Int, widthPx: Float): Double =
    framesOnScreen.toDouble() / widthPx.coerceAtLeast(1f)

/** The grid column that holds [frame], whatever the view is showing. */
fun waveformColumnOfFrame(frame: Int, framesOnScreen: Int, widthPx: Float): Long {
    val fpp = waveformFramesPerPixel(framesOnScreen, widthPx)
    // The first column whose end is past the frame. Not floor(frame / fpp): a column ends on a
    // whole frame, floor((k + 1) * fpp), so the frame at that boundary belongs to the next one.
    return ceil((frame + 1.0) / fpp).toLong() - 1
}

/** The grid column drawn at the left edge of the view when the playhead is at [displayFrame]. */
fun waveformFirstColumn(displayFrame: Long, framesOnScreen: Int, widthPx: Float): Long {
    val fpp = waveformFramesPerPixel(framesOnScreen, widthPx)
    return floor(leftFrame(displayFrame, framesOnScreen) / fpp).toLong()
}

/**
 * How many whole pixels the first column is drawn from the left edge of the view: 0 or -1. Column
 * `first + i` is drawn at pixel `i + shift` (a hairline's centre is half a pixel further on).
 */
fun waveformColumnShift(displayFrame: Long, framesOnScreen: Int, widthPx: Float): Int {
    val fpp = waveformFramesPerPixel(framesOnScreen, widthPx)
    val left = leftFrame(displayFrame, framesOnScreen)
    val firstColumn = floor(left / fpp)
    return round((firstColumn * fpp - left) / fpp).toInt()
}

/**
 * The pixel the waveform draws [frame] at when the playhead is at [displayFrame]: the left edge
 * of the column that holds it. Negative, or past the width, when the frame is out of view.
 */
fun waveformPixelOfFrame(frame: Int, displayFrame: Long, framesOnScreen: Int, widthPx: Float): Int {
    val column = waveformColumnOfFrame(frame, framesOnScreen, widthPx)
    val first = waveformFirstColumn(displayFrame, framesOnScreen, widthPx)
    val pixel = column - first + waveformColumnShift(displayFrame, framesOnScreen, widthPx)
    return pixel.coerceIn(-OFF_SCREEN_PIXELS, OFF_SCREEN_PIXELS).toInt()
}

private fun leftFrame(displayFrame: Long, framesOnScreen: Int): Double =
    displayFrame.toDouble() - framesOnScreen / 2.0

// Far enough to be off any screen, small enough to add a node's width to without overflowing.
private const val OFF_SCREEN_PIXELS = 1_000_000L
