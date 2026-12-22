package org.bibletranslationtools.otter.integration

import kotlinx.coroutines.runBlocking
import org.bibletranslationtools.otter.common.audio.AudioFileFormat
import org.bibletranslationtools.otter.common.data.primitives.BOOK_TITLE_SORT
import org.bibletranslationtools.otter.common.data.primitives.CHAPTER_TITLE_SORT
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.MimeType
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import org.bibletranslationtools.otter.common.data.workbook.SaveResult
import org.bibletranslationtools.otter.common.data.workbook.Take
import org.bibletranslationtools.otter.common.domain.content.WorkbookFileNamerBuilder
import org.bibletranslationtools.otter.common.domain.resourcecontainer.ImportResult
import java.io.File
import java.net.URI
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Takes recorded on a book title and a chapter title go into a backup and come back from it.
 *
 * A title's take is named by its sort, which is negative (`_v-1_s-1_title_t1.wav`). The pattern the
 * backup uses to read take names took digits only, so a backup of chosen chapters left these takes
 * out, and a restore kept their files without listing them as takes.
 */
class TitleTakeBackupTest {
    private var env: IntegrationEnvironment? = null

    @AfterTest
    fun tearDown() {
        env?.close()
    }

    private fun setup(): Pair<IntegrationEnvironment, Collection> {
        val environment = IntegrationEnvironment.create().also { env = it }
        environment.import("en_ulb.zip")
        val project = environment.createProject(
            environment.sourceBook("act", environment.sourceEditions().single().id), environment.language("fr"),
            mode = ProjectMode.NARRATION, deriveProjectFromVerses = true
        )
        return environment to project
    }

    /** Records [audio] on the title with [titleSort] in chapter 1, named and saved as the recorder does it. */
    private fun recordTitle(environment: IntegrationEnvironment, project: Collection, titleSort: Int, audio: String): String =
        runBlocking {
            val workbook = environment.workbook(project)
            val chapter = workbook.target.chapters().single { it.sort == 1 }
            val title = chapter.chunksSuspend().single { it.sort == titleSort }
            val namer = WorkbookFileNamerBuilder.createFileNamer(workbook, chapter, title, title, workbook.sourceMetadataSlug)
            val dir = workbook.projectFilesAccessor.getChapterAudioDir(workbook, chapter)
            val file = File(dir, namer.generateName(1, AudioFileFormat.WAV)).apply { writeText(audio) }
            val saved = title.audio.insertTake(
                Take(name = file.name, file = file, number = 1, format = MimeType.WAV, createdTimestamp = LocalDate.now())
            )
            assertIs<SaveResult.Saved<*>>(saved, "saving the take on title $titleSort")
            environment.closeWorkbook(workbook)
            file.name
        }

    /** The takes on the title with [titleSort] in chapter 1, and the id of the selected one. */
    private fun titleTakes(environment: IntegrationEnvironment, project: Collection, titleSort: Int) =
        environment.db.contentDao.fetchByCollectionId(environment.projectChapter(project, 1).id)
            .single { it.sort == titleSort }
            .let { row -> environment.db.takeDao.fetchByContentId(row.id, includeDeleted = true) to row.selectedTakeFk }

    @Test
    fun `title takes are in a backup of chosen chapters and come back selected`() {
        val (environment, project) = setup()
        val bookTitle = recordTitle(environment, project, BOOK_TITLE_SORT, "book title")
        val chapterTitle = recordTitle(environment, project, CHAPTER_TITLE_SORT, "chapter title")

        val backup = environment.backup(project, chapters = listOf(1))

        val entries = environment.zipEntries(backup)
        assertTrue(entries.any { it.endsWith(bookTitle) }, "$bookTitle is not in the backup: $entries")
        assertTrue(entries.any { it.endsWith(chapterTitle) }, "$chapterTitle is not in the backup: $entries")

        environment.deleteAllProjects()
        assertEquals(ImportResult.SUCCESS, runBlocking { environment.importer.import(backup) })

        val restored = environment.derivedProjects().single { it.slug == "act" }
        for ((sort, audio) in listOf(BOOK_TITLE_SORT to "book title", CHAPTER_TITLE_SORT to "chapter title")) {
            val (takes, selected) = titleTakes(environment, restored, sort)
            assertEquals(1, takes.size, "takes on title $sort after the restore")
            assertEquals(audio, File(URI("file:${takes.single().filepath}")).readText())
            assertEquals(takes.single().id, selected, "the take on title $sort is selected")
        }
    }
}
