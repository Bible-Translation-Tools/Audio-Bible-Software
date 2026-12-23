package org.bibletranslationtools.otter.integration

import kotlinx.coroutines.runBlocking
import org.bibletranslationtools.otter.common.data.workbook.SaveResult
import org.bibletranslationtools.otter.common.data.workbook.Take
import org.bibletranslationtools.otter.common.domain.audio.OratureAudioFile
import org.bibletranslationtools.otter.common.domain.content.ChapterTranslationBuilder
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals

/**
 * Compiling a chapter again after one of its verses was re-recorded. A compiled take is saved as
 * verified, and a verified take is kept whatever the verses hold now, so the recorder's Compile
 * did nothing the second time. Its Compile now asks for a recompile.
 */
class ChapterRecompileTest {

    private var env: IntegrationEnvironment? = null

    @AfterTest
    fun tearDown() {
        env?.close()
        env = null
    }

    @Test
    fun `a recompile takes in a verse recorded again, and a plain compile keeps the verified take`() = runBlocking {
        val environment = IntegrationEnvironment.create().also { env = it }
        environment.import("en_ulb.zip")
        val project = environment.createProject(
            environment.sourceBook("jud", environment.sourceEditions().single().id),
            environment.language("fr"),
            deriveProjectFromVerses = true
        )
        val workbook = environment.workbook(project)
        val chapter = environment.chapter(workbook, 1)
        val verse = environment.verseChunk(workbook, 1, 1)
        val builder = environment.koinForTests.get<ChapterTranslationBuilder>()

        /** A take of verse 1 holding real audio, every sample [sample], so two takes differ. */
        fun recording(number: Int, sample: Byte): Take =
            environment.newTake(project, 1, "v01_t$number.wav", number).also { take ->
                take.file.delete()
                OratureAudioFile(take.file, 1, 44100, 16).writer(append = true).use {
                    it.write(ByteArray(4410) { sample })
                }
            }

        suspend fun compile(recompile: Boolean): Take =
            assertIs<SaveResult.Saved<Take>>(builder.getOrCompile(workbook, chapter, recompile)).value

        assertIs<SaveResult.Saved<Take>>(verse.audio.insertTake(recording(1, sample = 1)))
        val first = compile(recompile = false)

        assertIs<SaveResult.Saved<Take>>(verse.audio.insertTake(recording(2, sample = 2)))

        // As before: what Orature's Chapter Review gets when it opens.
        assertEquals(first.name, compile(recompile = false).name)

        val second = compile(recompile = true)
        assertNotEquals(first.name, second.name)
        assertNotEquals(first.checksum(), second.checksum())
        assertEquals(second.name, chapter.audio.getSelectedTake()?.name)

        // Nothing changed since: no third take.
        assertEquals(second.name, compile(recompile = true).name)
        assertEquals(2, chapter.audio.getAllTakes().count { !it.isDeleted() })
    }
}
