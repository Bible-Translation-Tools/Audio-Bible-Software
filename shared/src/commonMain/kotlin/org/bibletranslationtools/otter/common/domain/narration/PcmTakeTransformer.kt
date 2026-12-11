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

import org.bibletranslationtools.otter.common.audio.AudioFileFormat
import org.bibletranslationtools.otter.common.data.workbook.Take
import org.bibletranslationtools.otter.common.domain.audio.AudioConverter
import org.bibletranslationtools.otter.common.api.persistence.ITempFileProvider
import java.lang.IllegalArgumentException

/**
 * Not called by either app today; kept for the screens still being ported.
 */
class PcmTakeTransformer(
    private val directoryProvider: ITempFileProvider,
    private val audioConverter: AudioConverter
) {

    private var originalTake: Take? = null

    /**
     * Converts take's audio if it's a PCM file to WAV.
     * Otherwise, returns unmodified take
     */
    fun preTransform(take: Take): Take {
        originalTake = take

        val format = AudioFileFormat.of(take.file.extension)

        if (format == AudioFileFormat.PCM) {
            val wav = directoryProvider.createTempFile(
                "take${take.number}",
                ".${AudioFileFormat.WAV.extension}"
            )
            ignoringFailure { audioConverter.pcmToWav(take.file, wav) }
            return Take(
                name = wav.name,
                file = wav,
                number = take.number,
                format = take.format,
                createdTimestamp = take.createdTimestamp,
                deletedOn = take.deletedOn
            )
        }

        return take
    }

    /**
     * Converts take's WAV audio back to PCM if original file was PCM.
     * Otherwise, returns unmodified take
     */
    @Throws(IllegalArgumentException::class)
    fun postTransform(take: Take): Take {
        return originalTake?.let { origTake ->
            val format = AudioFileFormat.of(origTake.file.extension)
            if (format == AudioFileFormat.PCM) {
                ignoringFailure { audioConverter.wavToPcm(take.file, origTake.file) }
            }
            origTake
        } ?: throw IllegalArgumentException("postTransform is called before preTransform")
    }

    /**
     * Runs [convert] and drops any failure but a fatal one, as Completable.blockingGet did: it
     * returned the error instead of throwing it, and this class never looked at what it returned.
     */
    private inline fun ignoringFailure(convert: () -> Unit) {
        try {
            convert()
        } catch (e: VirtualMachineError) {
            throw e
        } catch (e: LinkageError) {
            throw e
        } catch (_: Throwable) {
        }
    }
}