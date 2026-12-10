package org.bibletranslationtools.otter.integration

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.bibletranslationtools.otter.common.data.workbook.WorkbookDescriptor
import org.bibletranslationtools.otter.common.domain.project.importer.ImportOptions
import org.bibletranslationtools.otter.common.domain.project.importer.ImportCallbackParameter
import org.bibletranslationtools.otter.common.domain.project.importer.ProjectImporterCallback
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Leaving the screen that started a source import cancels it. Wherever that lands, the import
 * leaves nothing behind it can't account for: no unpacked source in staging, and no edition folder
 * without its database row.
 */
class SourceImportCancellationTest {

    private val env = IntegrationEnvironment.create()

    @AfterTest
    fun tearDown() {
        env.close()
    }

    /** Cancels the importing coroutine the first time the import reports [atKey]. */
    private class CancelAt(private val atKey: String) : ProjectImporterCallback {
        val job = CompletableDeferred<Job>()
        var cancelled = false
        override suspend fun onRequestUserInput() = ImportOptions(confirmed = false)
        override suspend fun onRequestUserInput(parameter: ImportCallbackParameter) = ImportOptions(confirmed = false)
        override fun onNotifyProgress(localizeKey: String?, message: String?, percent: Double?) {
            if (localizeKey == atKey && !cancelled) {
                cancelled = true
                job.getCompleted().cancel()
            }
        }
        override fun onNotifySuccess(language: String?, project: String?, workbookDescriptor: WorkbookDescriptor?) = Unit
        override fun onError(filePath: String) = Unit
    }

    private fun staged(): List<File> =
        env.directoryProvider.sourceStagingDirectory.listFiles()?.toList().orEmpty()

    /** Edition folders under the internal source directory that no source row points into. */
    private fun orphanedEditions(): List<File> {
        val stored = env.sourceEditions().map { File(it.path).canonicalFile }
        return env.sourceRoot.walkTopDown()
            .filter { it.isDirectory && it.resolve("manifest.yaml").isFile }
            .filter { dir -> stored.none { it.startsWith(dir.canonicalFile) || dir.canonicalFile.startsWith(it) } }
            .toList()
    }

    @Test
    fun `leaving once the source is read leaves no staging folder and no edition without a row`() = runBlocking {
        val callback = CancelAt("importingSource")
        val job = launch { env.importer.import(IntegrationEnvironment.rcResourceFile("en_ulb.zip"), callback) }
        callback.job.complete(job)
        withTimeout(60_000) { job.join() }

        assertTrue(callback.cancelled, "the import was cancelled partway")
        assertEquals(emptyList(), staged(), "nothing left in staging")
        assertEquals(emptyList(), orphanedEditions(), "no edition folder without its row")
    }
}
