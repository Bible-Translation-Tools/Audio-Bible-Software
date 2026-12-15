package org.bibletranslationtools.shared.audio.engine

/**
 * Walks [columns] — interleaved `[min0, max0, min1, max1, …]`, as a live recording's renderer fills
 * them — as [pixels] screen columns, left to right, and hands each one's lowest and highest value
 * to [draw].
 *
 * The buffer and the screen are rarely the same width: the buffer is sized once, and the window is
 * resized afterwards. Every buffer column lands under exactly one pixel, so no audio is left out
 * when the screen is the narrower of the two, and a pixel repeats its column when the screen is the
 * wider. Drawing buffer column N at pixel N instead showed only the oldest part of the audio in a
 * narrowed window, and left the right of a widened one empty.
 *
 * Inline, and it allocates nothing: this runs once per display frame.
 */
inline fun forEachPixelOfPeakColumns(
    columns: FloatArray,
    pixels: Int,
    draw: (pixel: Int, min: Float, max: Float) -> Unit
) {
    val columnCount = columns.size / 2
    if (columnCount <= 0 || pixels <= 0) return
    for (pixel in 0 until pixels) {
        val first = (pixel.toLong() * columnCount / pixels).toInt()
        // At least one column, for a screen wider than the buffer.
        val end = ((pixel + 1).toLong() * columnCount / pixels).toInt().coerceAtLeast(first + 1)
        var min = columns[first * 2]
        var max = columns[first * 2 + 1]
        for (column in first + 1 until end) {
            val columnMin = columns[column * 2]
            val columnMax = columns[column * 2 + 1]
            if (columnMin < min) min = columnMin
            if (columnMax > max) max = columnMax
        }
        draw(pixel, min, max)
    }
}
