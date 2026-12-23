package org.bibletranslationtools.bttrecorder2.ui.viewmodels

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.bibletranslationtools.bttrecorder2.services.UnitTarget
import org.bibletranslationtools.bttrecorder2.services.UnitTargetLoader
import org.bibletranslationtools.otter.common.data.primitives.MimeType
import org.bibletranslationtools.otter.common.data.workbook.AssociatedAudio
import org.bibletranslationtools.otter.common.data.workbook.AudioState
import org.bibletranslationtools.otter.common.data.workbook.Chapter
import org.bibletranslationtools.otter.common.data.workbook.ChunkId
import org.bibletranslationtools.otter.common.data.workbook.Take
import org.bibletranslationtools.otter.common.data.workbook.TakeId
import org.bibletranslationtools.otter.common.data.workbook.WorkbookWriter
import org.bibletranslationtools.otter.common.domain.audio.OratureAudioFile
import org.bibletranslationtools.shared.resources.Res
import org.bibletranslationtools.shared.resources.err_markers_pending_edits
import org.jetbrains.compose.resources.getString
import java.io.File
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Verse marker mode and unsaved edits. Markers are placed on the audio as shown and written into
 * the take's file as it is; with a cut pending the two differ, and every marker after the cut
 * landed early by its length. The mode now refuses to open until the edits are saved or undone.
 *
 * desktopTest for the same reason as UnitListViewModelTest: the message is resolved with Compose's
 * `getString`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackViewModelMarkerModeTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var takeFile: File

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        // One second of real audio: the edit session reads the file's length to place a cut.
        takeFile = File.createTempFile("take_", ".wav").also { it.delete() }
        OratureAudioFile(takeFile, 1, 44100, 16).writer(append = true).use { it.write(ByteArray(88200)) }
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
        takeFile.delete()
    }

    private fun TestScope.settle(done: () -> Boolean) {
        repeat(300) {
            advanceUntilIdle()
            if (done()) return
            Thread.sleep(10)
        }
        assertTrue(done(), "timed out")
    }

    /** A playback page opened on a chapter whose selected take is [takeFile]. */
    private fun TestScope.openedViewModel(): PlaybackViewModel {
        val take = Take(
            name = takeFile.name, file = takeFile, number = 1, format = MimeType.WAV,
            createdTimestamp = LocalDate.of(2026, 1, 1), id = TakeId(1)
        )
        val audio = AssociatedAudio(ChunkId(1), AudioState(listOf(take), take.id), mockk(relaxed = true), WorkbookWriter())
        val chapter = mockk<Chapter>(relaxed = true) {
            every { this@mockk.audio } returns audio
            every { sort } returns 1
        }
        val loader = mockk<UnitTargetLoader> {
            coEvery { load(any(), any(), any(), any()) } returns
                UnitTargetLoader.LoadedTargets(mockk(relaxed = true), listOf(UnitTarget(chapter, null)), 0)
        }
        val viewModel = PlaybackViewModel(
            loader, mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
            mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true)
        )
        viewModel.loadTarget(sourceId = 1, targetId = 2, chapterNumber = 1, unitNumber = -1, takeNumber = null)
        settle { viewModel.uiState.value.selectedTake != null }
        return viewModel
    }

    @Test
    fun `verse marker mode opens when nothing is edited`() = runTest(dispatcher) {
        val viewModel = openedViewModel()

        viewModel.enterVerseMarkerMode()

        assertTrue(viewModel.uiState.value.isVerseMarkerMode)
    }

    @Test
    fun `verse marker mode stays closed while a cut is not saved, and opens once it is undone`() = runTest(dispatcher) {
        val viewModel = openedViewModel()
        viewModel.setSelectionStartAtProgress(0.2f)
        viewModel.setSelectionEndAtProgress(0.5f)
        viewModel.cutSelection()
        assertTrue(viewModel.uiState.value.canUndoEdit, "the cut was not made")

        viewModel.enterVerseMarkerMode()

        val message = getString(Res.string.err_markers_pending_edits)
        settle { viewModel.uiState.value.error == message }
        assertEquals(message, viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isVerseMarkerMode)

        viewModel.undoEdit()
        viewModel.enterVerseMarkerMode()

        assertTrue(viewModel.uiState.value.isVerseMarkerMode)
    }
}
