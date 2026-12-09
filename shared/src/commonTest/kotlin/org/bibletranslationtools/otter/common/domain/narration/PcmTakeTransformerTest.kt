package org.bibletranslationtools.otter.common.domain.narration

import io.mockk.every
import io.mockk.mockk
import org.bibletranslationtools.otter.common.api.persistence.ITempFileProvider
import org.bibletranslationtools.otter.common.data.primitives.MimeType
import org.bibletranslationtools.otter.common.data.workbook.Take
import org.bibletranslationtools.otter.common.domain.audio.AudioConverter
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertSame

class PcmTakeTransformerTest {

    private val dir = Files.createTempDirectory("pcm-take").toFile()

    private val tempFiles = mockk<ITempFileProvider> {
        every { createTempFile(any(), any()) } answers {
            File.createTempFile(firstArg(), secondArg(), dir)
        }
    }

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun take(file: File) = Take(
        name = file.name,
        file = file,
        number = 3,
        format = MimeType.WAV,
        createdTimestamp = LocalDate.of(2024, 1, 2)
    )

    @Test
    fun `a PCM take is edited as WAV, then written back to its PCM file`() {
        val samples = ByteArray(4000) { (it % 251).toByte() }
        val pcm = dir.resolve("take.pcm").apply { writeBytes(samples) }
        val transformer = PcmTakeTransformer(tempFiles, AudioConverter())

        val original = take(pcm)
        val wavTake = transformer.preTransform(original)
        assertEquals("wav", wavTake.file.extension)
        assertEquals(3, wavTake.number)

        pcm.writeBytes(ByteArray(0))
        assertSame(original, transformer.postTransform(wavTake))
        assertContentEquals(samples, pcm.readBytes())
    }

    @Test
    fun `a take that isn't PCM is passed through untouched`() {
        val wav = dir.resolve("take.wav").apply { writeBytes(ByteArray(10)) }
        val transformer = PcmTakeTransformer(tempFiles, mockk())
        val original = take(wav)

        assertSame(original, transformer.preTransform(original))
        assertSame(original, transformer.postTransform(original))
    }

    @Test
    fun `a failed conversion is dropped and the take is still handed over`() {
        val pcm = dir.resolve("take.pcm").apply { writeBytes(ByteArray(10)) }
        val converter = mockk<AudioConverter> {
            every { pcmToWav(any(), any()) } throws IOException("disk full")
            every { wavToPcm(any(), any()) } throws IOException("disk full")
        }
        val transformer = PcmTakeTransformer(tempFiles, converter)
        val original = take(pcm)

        val wavTake = transformer.preTransform(original)
        assertNotEquals(original.file, wavTake.file)
        assertSame(original, transformer.postTransform(wavTake))
    }

    @Test
    fun `postTransform before preTransform is refused`() {
        val transformer = PcmTakeTransformer(tempFiles, mockk())
        assertFailsWith<IllegalArgumentException> {
            transformer.postTransform(take(dir.resolve("take.wav")))
        }
    }
}
