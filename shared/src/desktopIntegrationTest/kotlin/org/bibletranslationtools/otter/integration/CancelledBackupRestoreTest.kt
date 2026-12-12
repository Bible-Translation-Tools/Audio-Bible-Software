package org.bibletranslationtools.otter.integration

import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import org.bibletranslationtools.otter.common.data.workbook.WorkbookDescriptor
import org.bibletranslationtools.otter.common.domain.project.importer.ImportCallbackParameter
import org.bibletranslationtools.otter.common.domain.project.importer.ImportOptions
import org.bibletranslationtools.otter.common.domain.project.importer.ProjectImporterCallback
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.URI
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Leaving the screen that started a backup restore cancels it. Once the restore has started creating
 * the project, it finishes: stopped partway, the project was left without its recordings. Before
 * then, a cancel leaves no project.
 */
class CancelledBackupRestoreTest {

    private var env: IntegrationEnvironment? = null

    @AfterTest
    fun tearDown() {
        env?.close()
        env = null
    }

    private class Restore(val success: Boolean, val takesOn1941: Int?)

    /** Restores a backup of Acts, with a take on 19:41, cancelling it when progress reaches [cancelAt]. */
    private fun restoreCancelledAt(cancelAt: String): Restore {
        val environment = IntegrationEnvironment.create().also { env = it }
        environment.import("en_ulb.zip")
        val project = environment.createProject(
            environment.sourceBook("act", environment.sourceEditions().single().id), environment.language("fr"),
            mode = ProjectMode.NARRATION, deriveProjectFromVerses = true
        )
        val take = environment.take(environment.recordTake(project, sort = 19, verse = 41))
        File(URI("file:${take.filepath}")).writeText("local recording")
        val backup = environment.backup(project)
        environment.deleteAllProjects()

        var success = false
        lateinit var job: Job
        val callback = object : ProjectImporterCallback {
            override suspend fun onRequestUserInput() = ImportOptions(confirmed = true)
            override suspend fun onRequestUserInput(parameter: ImportCallbackParameter) = onRequestUserInput()
            override fun onNotifyProgress(localizeKey: String?, message: String?, percent: Double?) {
                if (localizeKey == cancelAt) job.cancel()
            }
            override fun onNotifySuccess(language: String?, project: String?, workbookDescriptor: WorkbookDescriptor?) {
                success = true
            }
            override fun onError(filePath: String) = Unit
        }
        runBlocking {
            job = launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
                environment.importer.import(backup, callback)
            }
            job.start()
            job.join()
        }
        assertTrue(job.isCancelled)

        val restored = environment.derivedProjects().singleOrNull { it.slug == "act" }
        return Restore(success, restored?.let { environment.takesOn(it, 19, 41).size })
    }

    @Test
    fun `cancelled while copying the project's files, the restore still brings back its takes`() {
        val restore = restoreCancelledAt("copyingSource")

        assertEquals(1, restore.takesOn1941, "the take on 19:41 is restored")
        assertTrue(restore.success, "the restore reports success")
    }

    @Test
    fun `cancelled while importing takes, the restore still brings them all back`() {
        val restore = restoreCancelledAt("importingTakes")

        assertEquals(1, restore.takesOn1941, "the take on 19:41 is restored")
        assertTrue(restore.success, "the restore reports success")
    }

    @Test
    fun `cancelled while importing sources, before the project is created, no project is left`() {
        val restore = restoreCancelledAt("importingSource")

        assertEquals(null, restore.takesOn1941, "no Acts project")
        assertFalse(restore.success)
    }
}
