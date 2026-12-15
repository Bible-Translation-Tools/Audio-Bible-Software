/**
 * Copyright (C) 2020-2024 Wycliffe Associates
 *
 * This file is part of Orature.
 *
 * Orature is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Orature is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Orature.  If not, see <https://www.gnu.org/licenses/>.
 */
package org.bibletranslationtools.otter.common.domain.narration

import kotlinx.coroutines.flow.Flow
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.device.AudioFileReader
import java.util.*
import kotlin.math.max
import kotlin.math.roundToInt

class AudioScene(
    private val existingAudioReader: AudioFileReader,
    private val incomingAudioStream: Flow<ByteArray>,
    private val recordingActive: Flow<Boolean>,
    private val width: Int,
    private val secondsOnScreen: Int,
    private val recordingSampleRate: Int,
    private val readerDrawable: AudioReaderDrawable = AudioReaderDrawable(
        existingAudioReader,
        width,
        secondsOnScreen,
        recordingSampleRate
    ),
    private val activeDrawable: ActiveRecordingDrawable = ActiveRecordingDrawable(
        incomingAudioStream,
        recordingActive,
        width / 2,
        secondsOnScreen / 2,
        recordingSampleRate
    )
) {
    private val logger = LoggerFactory.getLogger(AudioScene::class.java)

    val frameBuffer = FloatArray(width * 2)

    fun getReRecordNarrationDrawable(
        location: Int,
        reRecordStart: Int,
        nextVerseLocation: Int,
        framesAheadOfTake: Int = 0
    ): Pair<FloatArray, List<IntRange>> {
        // if the first item is being re-recorded, both it and the next verse locations will be 0
        // which will break rendering of the subsequent verses. Thus, we max with 1.
        val nextVerseLocation = max(1, nextVerseLocation)
        Arrays.fill(frameBuffer, 0f)
        val framesOnScreen = secondsOnScreen * recordingSampleRate

        val viewPortRange = getViewPortRange(location)
        val viewports = mutableListOf(viewPortRange)

        val hasActiveData = activeDrawable.hasData()
        val readerData = readerDrawable.getWaveformDrawable(viewPortRange.first)

        // Copy reader data
        System.arraycopy(readerData, 0, frameBuffer, 0, readerData.size)

        // If there is active data, we can apply it by overwriting the read data
        if (hasActiveData) {
            val readerEnd = reRecordStart
            val activeData = activeDrawable.getWaveformDrawable()

            if (readerEnd in viewPortRange) {
                // multiply by two because each pixel is a min and a max
                val minMaxBufferStart = framesToPixels(readerEnd - viewPortRange.first, width, framesOnScreen) * 2
                overlayActiveData(activeData, minMaxBufferStart)
            }
            else {
                fillWithActiveData(activeData, framesAheadOfTake)
            }

            if (nextVerseLocation != null) {
                val nextVerseData = readerDrawable.getWaveformDrawable(nextVerseLocation)
                System.arraycopy(nextVerseData, 0, frameBuffer, frameBuffer.size / 2, frameBuffer.size / 2)

                viewports[0] = viewPortRange.first..(viewPortRange.first + (viewPortRange.length() / 2))
                val reRecordViewPort = getViewPortRange(nextVerseLocation)
                val secondViewport = reRecordViewPort.last - (reRecordViewPort.length() / 2).. reRecordViewPort.last
                viewports.add(secondViewport)
            }
        }
        return Pair(frameBuffer, viewports)
    }

    /**
     * @param location the frame at the centre of the view: the write head while recording.
     * @param framesAheadOfTake how far [location] has been carried past the end of the live take —
     * a write head drawn between mic packets is ahead of the audio that has arrived. The take is
     * drawn that far short of the centre, so it scrolls with the head instead of standing still
     * until the next packet.
     */
    fun getNarrationDrawable(
        location: Int,
        reRecordLocation: Int? = null,
        followingVerseLocation: Int? = null,
        framesAheadOfTake: Int = 0
    ): Pair<FloatArray, List<IntRange>> {
        if (reRecordLocation != null && followingVerseLocation != null) {
            return getReRecordNarrationDrawable(
                location, reRecordLocation, followingVerseLocation, framesAheadOfTake
            )
        }

        Arrays.fill(frameBuffer, 0f)
        val framesOnScreen = secondsOnScreen * recordingSampleRate

        val viewPortRange = getViewPortRange(location)
        val viewports = mutableListOf(viewPortRange)

        val hasActiveData = activeDrawable.hasData()
        val readerData = readerDrawable.getWaveformDrawable(viewPortRange.first)

        // Copy reader data
        System.arraycopy(readerData, 0, frameBuffer, 0, readerData.size)

        // If there is active data, we can apply it by overwriting the read data
        if (hasActiveData) {
            val readerEnd = existingAudioReader.totalFrames
            val activeData = activeDrawable.getWaveformDrawable()

            if (readerEnd in viewPortRange) {
                // multiply by two because each pixel is a min and a max
                val minMaxBufferStart = framesToPixels(readerEnd - viewPortRange.first, width, framesOnScreen) * 2
                overlayActiveData(activeData, minMaxBufferStart)
            }
            else {
                fillWithActiveData(activeData, framesAheadOfTake)
            }
        }
        return Pair(frameBuffer, viewports)
    }

    /**
     * Draws the live take across the left half of the buffer, for a take that has outgrown it (the
     * recorded audio it joins is off the left edge). Its newest audio sits at the centre, less
     * however far the view has been carried ahead of it; the oldest columns fall off the left.
     */
    private fun fillWithActiveData(activeData: FloatArray, framesAheadOfTake: Int) {
        val framesOnScreen = secondsOnScreen * recordingSampleRate
        val shift = (framesToPixels(framesAheadOfTake.coerceAtLeast(0), width, framesOnScreen) * 2)
            .coerceAtMost(activeData.size)
        System.arraycopy(activeData, shift, frameBuffer, 0, activeData.size - shift)
    }

    /**
     * Draws the live take over the recorded audio, from where the recorded audio ends up to the
     * write head at the centre of the buffer.
     *
     * The length is clamped because the join is not always left of the centre. [framesToPixels]
     * divides by a whole number of frames per pixel, so when the width does not divide the frames on
     * screen evenly the join lands a few pixels late — past the centre at the instant a verse starts,
     * when the take is still empty. Unclamped, that asked arraycopy for a negative length and the
     * whole render failed, tick after tick, until enough audio had been recorded to pull the join
     * back.
     */
    private fun overlayActiveData(activeData: FloatArray, minMaxBufferStart: Int) {
        val length = ((frameBuffer.size / 2) - minMaxBufferStart).coerceAtMost(activeData.size)
        if (minMaxBufferStart < 0 || length <= 0) return
        // due to how the ring buffer works, the oldest recorded data will begin at 0
        System.arraycopy(activeData, 0, frameBuffer, minMaxBufferStart, length)
    }

    /**
     * Given an audio frame, compute the range of audio frames that will be displayed by this scene
     * Currently this is hardcoded to be from half the seconds on screen prior to the location, and half after.
     */
    fun getViewPortRange(location: Int): IntRange {
        val offset = (secondsOnScreen * recordingSampleRate) / 2
        return location - offset until location + offset
    }

    fun clear() {
        activeDrawable.clearBuffer()
    }

    fun close() {
        activeDrawable.close()
    }
}

fun framesToPixels(frames: Int, width: Int, framesOnScreen: Int): Int {
    val framesInPixel = framesOnScreen / width
    return (frames / framesInPixel.toFloat()).roundToInt()
}