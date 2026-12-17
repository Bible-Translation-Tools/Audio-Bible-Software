package org.bibletranslationtools.otter.common.domain.audio

import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/**
 * [OratureAudioFile.recoverUnfinishedWrite]: audio a writer left on disk without finalizing the
 * header comes back, and nothing else is touched.
 *
 * An unfinished write is built by hand as the state the WAV writer leaves before its `close()`: a
 * header declaring no audio, followed by the audio it appended.
 */
class RecoverUnfinishedWriteTest {

    private val files = mutableListOf<File>()

    @AfterTest
    fun cleanup() {
        files.forEach { it.delete() }
    }

    private fun tempFile(extension: String = "wav") =
        File.createTempFile("recover-unfinished", ".$extension").also { files += it }

    /** A WAV header declaring no audio, as the writer creates it, followed by [audio]. */
    private fun unfinishedWav(channels: Int, audio: ByteArray): File {
        val file = tempFile()
        OratureAudioFile(file, channels, 44100, 16)
        val headerBytes = file.length()
        file.appendBytes(audio)
        check(file.length() == headerBytes + audio.size)
        return file
    }

    /**
     * Near-silence, which is most of a real recording: samples -8 and -1, repeated. Read as a chunk
     * header, these bytes declare a size of -8, which sends the full WAV parser back to where it
     * started reading — it loops forever on this file until the header is recovered.
     */
    private fun quietMonoAudio(frames: Int): ByteArray =
        ByteArray(frames * 2) { i -> if (i % 4 == 0) 0xF8.toByte() else 0xFF.toByte() }

    @Test
    fun `recovers every frame of an unfinished write, audio intact`() {
        val audio = quietMonoAudio(1000)
        val file = unfinishedWav(channels = 1, audio = audio)

        assertEquals(1000, OratureAudioFile.recoverUnfinishedWrite(file))

        assertEquals(1000, OratureAudioFile(file).totalFrames)
        assertContentEquals(audio, file.readBytes().copyOfRange((file.length() - audio.size).toInt(), file.length().toInt()))
    }

    @Test
    fun `drops a partial frame the write was cut off in`() {
        // Stereo 16-bit: four bytes a frame. 100 whole frames, then three bytes of the next.
        val file = unfinishedWav(channels = 2, audio = ByteArray(100 * 4 + 3) { 1 })
        val headerBytes = file.length() - (100 * 4 + 3)

        assertEquals(100, OratureAudioFile.recoverUnfinishedWrite(file))

        assertEquals(headerBytes + 100 * 4, file.length())
        assertEquals(100, OratureAudioFile(file).totalFrames)
    }

    @Test
    fun `leaves a finished file alone`() {
        val file = tempFile()
        OratureAudioFile(file, 1, 44100, 16).writer().use { it.write(ByteArray(1000 * 2) { 3 }) }
        val before = file.readBytes()

        assertEquals(0, OratureAudioFile.recoverUnfinishedWrite(file))

        assertContentEquals(before, file.readBytes())
    }

    @Test
    fun `adds nothing to a file with no audio`() {
        val file = unfinishedWav(channels = 1, audio = ByteArray(0))
        val before = file.readBytes()

        assertEquals(0, OratureAudioFile.recoverUnfinishedWrite(file))

        assertContentEquals(before, file.readBytes())
        assertEquals(0, OratureAudioFile(file).totalFrames)
    }

    @Test
    fun `leaves a file that is not a WAV alone`() {
        val file = tempFile().apply { writeText("this is not audio, just a file named .wav") }
        val before = file.readBytes()

        assertEquals(0, OratureAudioFile.recoverUnfinishedWrite(file))

        assertContentEquals(before, file.readBytes())
    }

    @Test
    fun `has nothing to recover in a PCM file, whose length is its audio`() {
        val file = tempFile("pcm").apply { writeBytes(ByteArray(64) { 5 }) }

        assertEquals(0, OratureAudioFile.recoverUnfinishedWrite(file))

        assertEquals(64, file.length())
    }
}
