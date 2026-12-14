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
package org.bibletranslationtools.otter.common.recorder

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.bibletranslationtools.otter.common.domain.audio.OratureAudioFile
import org.slf4j.LoggerFactory
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean

class WavFileWriter(
    private val oratureAudioFile: OratureAudioFile,
    private val audioStream: Flow<ByteArray>,
    private val append: Boolean = false,
    private val onComplete: () -> Unit,
    private val scope: CoroutineScope
) {
    private val logger = LoggerFactory.getLogger(WavFileWriter::class.java)

    private var record = AtomicBoolean(false)
    private val _isWriting = MutableStateFlow(false)
    val isWriting = _isWriting.asStateFlow()

    private var writerJob: Job? = null

    // The open output stream, and the lock that orders its writes against [flush].
    private val streamLock = Any()
    private var stream: OutputStream? = null

    fun start() {
        record.set(true)
        _isWriting.value = true
    }

    fun pause() {
        record.set(false)
        _isWriting.value = false
    }

    /**
     * Starts listening to the audio stream and writing to the file.
     * Call this after initialization.
     */
    fun listen() {
        writerJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val writer = oratureAudioFile.writer(append = append, buffered = true)
            synchronized(streamLock) { stream = writer }
            try {
                audioStream.collect { byteArray ->
                    // The check is inside the lock so that pause() followed by flush() is final:
                    // no packet that passed the check can still be written after that flush.
                    synchronized(streamLock) {
                        if (record.get()) {
                            // No per-packet flush: it's a syscall on every ~12ms packet, which slows
                            // the writer enough to backpressure the mic SharedFlow and drop input
                            // samples. The BufferedOutputStream flushes itself when full;
                            // close()/closeAndJoin() flushes the tail before anything reads the
                            // file, and [flush] is there for a caller that reads it sooner.
                            writer.write(byteArray)
                        }
                    }
                }
            } catch (e: CancellationException) {
                // close()/closeAndJoin() cancel this collector; the finally below still closes the
                // file. Logging it as an error put a stack trace in the log on every screen exit.
                throw e
            } catch (e: Exception) {
                logger.error("Error in WavFileWriter", e)
            } finally {
                synchronized(streamLock) {
                    stream = null
                    writer.close()
                }
                _isWriting.value = false
                onComplete()
            }
        }
    }

    /**
     * Writes out everything received so far, so the file on disk is as long as the recording is.
     *
     * For a caller that measures the file while it is still being recorded into — narration takes
     * each verse boundary from the length of its scratch audio. The stream buffers 8 KB, so without
     * this that length only ever moved in 8 KB steps: 93 ms of mono 44.1 kHz audio, the last of which
     * had been recorded but was not yet in the file.
     *
     * Cheap enough at a verse boundary; it is the per-packet flush that was not (see [listen]).
     */
    fun flush() {
        synchronized(streamLock) { stream?.flush() }
    }

    fun close() {
        writerJob?.cancel()
    }

    /**
     * Cancels the writer and waits until the output stream is fully closed.
     * Use this before consuming or copying the target WAV file so header lengths are finalized.
     */
    suspend fun closeAndJoin() {
        record.set(false)
        _isWriting.value = false
        val job = writerJob ?: return
        job.cancelAndJoin()
        writerJob = null
    }
}
