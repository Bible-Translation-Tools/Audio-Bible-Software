package org.bibletranslationtools.otter.common.audio.wav

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val RIFF = "RIFF"
private const val WAVE = "WAVE"
private const val FMT = "fmt "
private const val DATA = "data"

/** Where the block align (bytes per frame) sits in a PCM fmt chunk: after format, channels, rate, byte rate. */
private const val FMT_BLOCK_ALIGN_OFFSET = 12

/**
 * Recovers the audio of a WAV whose writer never finished, by making its header describe the audio
 * the file already holds.
 *
 * [WavOutputStream] writes the header first with a data length of 0, appends the audio, and only
 * corrects the lengths in `close()`. If that close fails part-way (a full disk during the final
 * flush, say), the audio is on disk but the header still says there is none. Every reader trusts the
 * header, so the file reads as empty, and appending to it truncates it back to that length,
 * destroying the audio.
 *
 * Only a header that declares NO audio is treated as unfinished. A writer that appends to existing
 * audio leaves the old, non-zero length behind instead, and that cannot be told apart from audio
 * followed by metadata chunks, so such a file is left alone. A file this applies to must also have
 * had no metadata written: anything after the data chunk is taken to be audio.
 *
 * A partial frame at the end (the write cut off mid-sample) is dropped.
 *
 * Reads the header itself, stopping at the data chunk, rather than through [WavHeader.parse]: that
 * parser keeps going after a zero-length data chunk and reads the audio as chunk headers, whose sizes
 * are then arbitrary, including negative ones that make it skip backwards. On a file like this it can
 * loop forever, so call this BEFORE anything else opens the file.
 *
 * @return the number of whole frames recovered, or 0 when nothing was: not a readable WAV, a header
 *   that already declares its audio, or no audio after it. The file is changed only when the return
 *   value is positive.
 */
internal fun recoverUnfinishedWav(file: File): Int =
    runCatching { RandomAccessFile(file, "rw").use { recover(it) } }.getOrDefault(0)

private fun recover(raf: RandomAccessFile): Int {
    val length = raf.length()
    if (length < RIFF_HEADER_SIZE) return 0
    if (raf.readLabel() != RIFF) return 0
    raf.skipBytes(DWORD_SIZE)
    if (raf.readLabel() != WAVE) return 0

    var frameSize = 0
    while (raf.filePointer + CHUNK_HEADER_SIZE <= length) {
        val label = raf.readLabel()
        val size = raf.readIntLittleEndian()
        val start = raf.filePointer

        if (label == DATA) {
            if (size != 0 || frameSize <= 0) return 0
            val audioBytes = (length - start) / frameSize * frameSize
            // The header holds lengths as 32-bit signed ints everywhere in this package.
            if (audioBytes <= 0 || start + audioBytes > Int.MAX_VALUE) return 0

            raf.setLength(start + audioBytes)
            // The same two fields WavOutputStream.updateHeader writes: the RIFF size, which counts
            // everything after its own 8-byte chunk header, and the data chunk's size.
            raf.seek(CHUNK_LABEL_SIZE.toLong())
            raf.write(littleEndian(start + audioBytes - CHUNK_HEADER_SIZE))
            raf.seek(start - DWORD_SIZE)
            raf.write(littleEndian(audioBytes))
            return (audioBytes / frameSize).toInt()
        }

        if (size < 0 || start + size > length) return 0
        if (label == FMT && size >= FMT_BLOCK_ALIGN_OFFSET + 2) {
            raf.seek(start + FMT_BLOCK_ALIGN_OFFSET)
            frameSize = raf.readShortLittleEndian()
        }
        raf.seek(start + wordAlign(size))
    }
    return 0
}

private fun RandomAccessFile.readLabel(): String {
    val bytes = ByteArray(CHUNK_LABEL_SIZE)
    readFully(bytes)
    return String(bytes, Charsets.US_ASCII)
}

private fun RandomAccessFile.readIntLittleEndian(): Int {
    val bytes = ByteArray(DWORD_SIZE)
    readFully(bytes)
    return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).int
}

private fun RandomAccessFile.readShortLittleEndian(): Int {
    val bytes = ByteArray(2)
    readFully(bytes)
    return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).short.toInt()
}

private fun littleEndian(value: Long): ByteArray =
    ByteBuffer.allocate(DWORD_SIZE).order(ByteOrder.LITTLE_ENDIAN).putInt(value.toInt()).array()
