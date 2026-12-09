package org.bibletranslationtools.otter.common.domain.resourcecontainer.project

import kotlinx.coroutines.launch
import kotlinx.coroutines.CompletableDeferred
import java.time.LocalDate
import java.io.Writer
import java.io.StringWriter
import java.io.IOException
import java.io.BufferedWriter
import org.bibletranslationtools.otter.common.data.workbook.Take
import org.bibletranslationtools.otter.common.data.workbook.Chapter
import org.bibletranslationtools.otter.common.data.workbook.AssociatedAudio
import org.bibletranslationtools.otter.common.data.primitives.MimeType
import org.bibletranslationtools.otter.common.api.io.zip.IFileWriter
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

    private val projectDir = Files.createTempDirectory("selected-takes-paths").toFile().apply { deleteOnExit() }
    private val audioDir = projectDir.resolve(".apps/orature/takes").apply { mkdirs() }

    private fun accessor(): ProjectFilesAccessor {
        File(projectDir, RcConstants.SELECTED_TAKES_FILE).parentFile.mkdirs()
        val directoryProvider = mockk<IDirectoryProvider>(relaxed = true) {
            every { getProjectDirectory(any(), any(), any<Collection>()) } returns projectDir
            every { getProjectAudioDirectory(any(), any(), any<Collection>()) } returns audioDir
        }
        return ProjectFilesAccessor(directoryProvider, mockk(relaxed = true), mockk(relaxed = true), mockk<Collection>(relaxed = true))
    }

    private fun take(name: String) = Take(name, audioDir.resolve("c01/$name"), 1, MimeType.WAV, LocalDate.of(2024, 1, 2))

    /** A book whose chapters' selected takes are [takes], in order, with no chunks. */
    private fun workbookSelecting(vararg takes: Take): Workbook {
        val chapters = takes.map { selected ->
            mockk<Chapter>(relaxed = true) {
                every { audio } returns mockk<AssociatedAudio> { every { getSelectedTake() } returns selected }
                coEvery { chunksSuspend() } returns emptyList()
            }
        }
        val target = mockk<Book>(relaxed = true) { coEvery { chapters() } returns chapters }
        return mockk<Workbook>(relaxed = true) { every { this@mockk.target } returns target }
    }

    // Kept: a failure forming a path stops the file there, is sent to the global Rx handler, and
    // doesn't reach the caller.
    @Test
    fun `a failure forming a path keeps the paths before it and doesn't reach the caller`() = runTest {
        RxJavaPlugins.setErrorHandler { reported.add(it) }
        val failure = IllegalStateException("no file")
        // The takes are read (and filtered by file name) before any path is formed, so it fails
        // only on its second look.
        val broken = mockk<Take> { every { file } returns audioDir.resolve("c01/broken.wav") andThenThrows failure }

        accessor().writeSelectedTakesFile(workbookSelecting(take("first.wav"), broken, take("last.wav")), isBook = true)

        assertEquals("c01/first.wav\n", File(projectDir, RcConstants.SELECTED_TAKES_FILE).readText())
        assertEquals(1, reported.size, "reported: $reported")
        assertTrue(generateSequence(reported.single()) { it.cause }.any { it === failure }, "reported: $reported")
    }

    // Kept: through the writer a backup uses, a failed write stops the file there, is sent to the
    // global Rx handler, and doesn't reach the caller.
    @Test
    fun `a failed write keeps the lines before it and doesn't reach the caller`() = runTest {
        RxJavaPlugins.setErrorHandler { reported.add(it) }
        val failure = IOException("disk full")
        val written = StringWriter()
        val writer = object : BufferedWriter(written) {
            private var paths = 0
            override fun append(csq: CharSequence?): Writer {
                if (++paths == 2) throw failure
                return super.append(csq)
            }
        }
        val fileWriter = mockk<IFileWriter> { every { bufferedWriter(RcConstants.SELECTED_TAKES_FILE) } returns writer }

        accessor().writeSelectedTakesFile(fileWriter, workbookSelecting(take("first.wav"), take("second.wav")), isBook = true)

        assertEquals("c01/first.wav\n", written.toString())
        assertEquals(1, reported.size, "reported: $reported")
        assertTrue(generateSequence(reported.single()) { it.cause }.any { it === failure }, "reported: $reported")
    }

    // Kept: an error that isn't an Exception, reading the takes, is handled like any other failure.
    @Test
    fun `an Error reading the selected takes is reported, not thrown`() = runTest {
        RxJavaPlugins.setErrorHandler { reported.add(it) }
        val failure = NotImplementedError("chapters")
        val target = mockk<Book>(relaxed = true) { coEvery { chapters() } throws failure }
        val workbook = mockk<Workbook>(relaxed = true) { every { this@mockk.target } returns target }

        accessor().writeSelectedTakesFile(workbook, isBook = true)

        assertEquals("", File(projectDir, RcConstants.SELECTED_TAKES_FILE).readText())
        assertTrue(generateSequence(reported.single()) { it.cause }.any { it === failure }, "reported: $reported")
    }

    // Kept: once started, the write runs to the end, as the blocking stream did, even if the
    // caller is cancelled while the takes are read.
    @Test
    fun `cancelling the caller while the takes are read still writes the whole file`() = runTest {
        val readMayFinish = CompletableDeferred<Unit>()
        val reading = CompletableDeferred<Unit>()
        val chapter = mockk<Chapter>(relaxed = true) {
            every { audio } returns mockk<AssociatedAudio> { every { getSelectedTake() } returns take("first.wav") }
            coEvery { chunksSuspend() } returns emptyList()
        }
        val target = mockk<Book>(relaxed = true) {
            coEvery { chapters() } coAnswers {
                reading.complete(Unit)
                readMayFinish.await()
                listOf(chapter)
            }
        }
        val workbook = mockk<Workbook>(relaxed = true) { every { this@mockk.target } returns target }
        val accessor = accessor()

        val writing = launch { accessor.writeSelectedTakesFile(workbook, isBook = true) }
        reading.await()
        writing.cancel()
        readMayFinish.complete(Unit)
        writing.join()

        assertEquals("c01/first.wav\n", File(projectDir, RcConstants.SELECTED_TAKES_FILE).readText())
    }
}
