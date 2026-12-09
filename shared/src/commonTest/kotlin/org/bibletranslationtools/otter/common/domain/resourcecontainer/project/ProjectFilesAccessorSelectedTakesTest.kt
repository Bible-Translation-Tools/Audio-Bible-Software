package org.bibletranslationtools.otter.common.domain.resourcecontainer.project

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.reactivex.functions.Consumer
import io.reactivex.plugins.RxJavaPlugins
import kotlinx.coroutines.test.runTest
import org.bibletranslationtools.otter.common.api.persistence.IDirectoryProvider
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.workbook.Book
import org.bibletranslationtools.otter.common.data.workbook.Workbook
import org.bibletranslationtools.otter.common.domain.resourcecontainer.RcConstants
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProjectFilesAccessorSelectedTakesTest {

    private val previousErrorHandler: Consumer<in Throwable>? = RxJavaPlugins.getErrorHandler()
    private val reported = mutableListOf<Throwable>()

    @AfterTest
    fun restoreErrorHandler() {
        RxJavaPlugins.setErrorHandler(previousErrorHandler)
    }

    // Kept (a dropped error): a failure reading the selected takes is logged and sent to the
    // global Rx handler, and the caller sees success with selected.txt left empty.
    @Test
    fun `a failure reading the selected takes leaves selected txt empty and doesn't reach the caller`() = runTest {
        RxJavaPlugins.setErrorHandler { reported.add(it) }
        val projectDir = Files.createTempDirectory("selected-takes").toFile().apply { deleteOnExit() }
        File(projectDir, RcConstants.SELECTED_TAKES_FILE).parentFile.mkdirs()
        val directoryProvider = mockk<IDirectoryProvider>(relaxed = true) {
            every { getProjectDirectory(any(), any(), any<Collection>()) } returns projectDir
        }
        val accessor = ProjectFilesAccessor(directoryProvider, mockk(relaxed = true), mockk(relaxed = true), mockk<Collection>(relaxed = true))
        val failure = IllegalStateException("the chapters can't be read")
        val target = mockk<Book>(relaxed = true) { coEvery { chapters() } throws failure }
        val workbook = mockk<Workbook>(relaxed = true) { every { this@mockk.target } returns target }

        accessor.writeSelectedTakesFile(workbook, isBook = true)

        assertEquals("", File(projectDir, RcConstants.SELECTED_TAKES_FILE).readText())
        assertEquals(1, reported.size, "reported: $reported")
        assertTrue(generateSequence(reported.single()) { it.cause }.any { it === failure }, "reported: $reported")
    }
}
