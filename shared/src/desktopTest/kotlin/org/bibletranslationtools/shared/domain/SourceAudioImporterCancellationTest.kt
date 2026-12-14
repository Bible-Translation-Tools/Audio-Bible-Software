package org.bibletranslationtools.shared.domain

import io.github.vinceglb.filekit.PlatformFile
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.bibletranslationtools.otter.common.api.persistence.ITempFileProvider
import org.bibletranslationtools.otter.common.data.workbook.WorkbookDescriptor
import org.bibletranslationtools.otter.common.domain.project.ImportProjectUseCase
import org.bibletranslationtools.otter.common.domain.resourcecontainer.ImportResult
import org.bibletranslationtools.otter.common.api.persistence.IProjectDirectories
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Closing the dialog that started a source-audio import cancels its coroutine. The import still
 * runs to the end, as it did when it blocked, and the staged archive is deleted only after it.
 */
class SourceAudioImporterCancellationTest {

    private val dir = Files.createTempDirectory("source-audio-import").toFile()

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun `cancelling the caller lets the import finish before the archive is deleted`() = runBlocking {
        val started = CompletableDeferred<File>()
        val gate = CompletableDeferred<Unit>()
        var archiveExistedAtTheEnd: Boolean? = null
        val useCase = mockk<ImportProjectUseCase> {
            coEvery { import(any(), any(), any()) } coAnswers {
                val archive = firstArg<File>()
                started.complete(archive)
                gate.await()
                archiveExistedAtTheEnd = archive.exists()
                ImportResult.SUCCESS
            }
        }
        val temp = mockk<ITempFileProvider> { every { tempDirectory } returns dir }
        val importer = SourceAudioImporter(mockk<IProjectDirectories>(relaxed = true), temp, useCase)
        val picked = File(dir, "source.orature").apply { writeText("archive") }

        val job = launch(Dispatchers.IO) {
            importer.importForWorkbook(mockk<WorkbookDescriptor>(relaxed = true), listOf(PlatformFile(picked)))
        }
        val staged = withTimeout(5_000) { started.await() }
        job.cancel()
        gate.complete(Unit)
        withTimeout(5_000) { job.join() }

        assertEquals(true, archiveExistedAtTheEnd, "the import ran to the end with its archive in place")
        assertFalse(staged.exists(), "the staged archive is still deleted afterwards")
        assertTrue(picked.exists())
    }
}
