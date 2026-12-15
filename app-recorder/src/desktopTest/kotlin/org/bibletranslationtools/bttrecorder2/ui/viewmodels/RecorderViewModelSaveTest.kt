package org.bibletranslationtools.bttrecorder2.ui.viewmodels

import androidx.lifecycle.viewModelScope
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.bibletranslationtools.bttrecorder2.services.UnitTarget
import org.bibletranslationtools.bttrecorder2.services.UnitTargetLoader
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.data.workbook.AssociatedAudio
import org.bibletranslationtools.otter.common.data.workbook.AudioState
import org.bibletranslationtools.otter.common.data.workbook.Book
import org.bibletranslationtools.otter.common.data.workbook.Chapter
import org.bibletranslationtools.otter.common.data.workbook.ChapterAudioId
import org.bibletranslationtools.otter.common.data.workbook.Take
import org.bibletranslationtools.otter.common.data.workbook.TakeId
import org.bibletranslationtools.otter.common.data.workbook.Workbook
import org.bibletranslationtools.otter.common.data.workbook.WorkbookStore
import org.bibletranslationtools.otter.common.data.workbook.WorkbookWriter
import org.bibletranslationtools.otter.common.device.AudioConfig
import org.bibletranslationtools.otter.common.device.AudioPlayerConnectionFactory
import org.bibletranslationtools.otter.common.device.AudioRecorder
import org.bibletranslationtools.otter.common.device.AudioRecorderConnectionFactory
import org.bibletranslationtools.otter.common.domain.audio.OratureAudioFile
import org.bibletranslationtools.otter.common.domain.resourcecontainer.project.ProjectFilesAccessor
import org.bibletranslationtools.otter.common.domain.resourcecontainer.structure.ReferenceAlignment
import org.bibletranslationtools.shared.resources.Res
import org.bibletranslationtools.shared.resources.err_save_recording
import org.jetbrains.compose.resources.getString
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * What the record screen saves when the user stops: every recorded frame, or no take at all.
 *
 * The first test is a regression for an empty take: the waveform drew during recording, but the
 * saved file was a WAV header and one silent sample. The screen sets up its temp WAV writer twice on
 * open, once from `initializeAudio` (main thread, once the waveform has a width) and once from
 * `loadTarget`, via `switchToTarget` and `resetSessionForTarget`. `loadTarget` ran that on an IO
 * thread, so when the two overlapped, the view model could keep one setup's writer and the other's
 * file: the audio went into a temp file that nothing saved, and the save copied an empty one. A step
 * that padded empty recordings with one silent sample then let that empty file save as a take.
 *
 * The overlap depends on timing, so that test opens the screen many times with both setups released
 * together; without the fix, a run fails only if one of its attempts hits the overlap. With both
 * setups on the main thread they cannot overlap, and every attempt must save every recorded frame.
 *
 * desktopTest rather than commonTest for the same reason as `UnitListViewModelTest`: a failed save
 * resolves a localized message through Compose resources, which a plain Android unit test cannot.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RecorderViewModelSaveTest {

    /** A real single thread standing in for the UI thread, so the race is between real threads. */
    private lateinit var mainThread: ExecutorCoroutineDispatcher
    private lateinit var takesRoot: File

    private val spec = AudioConfig().spec
    private val frameBytes = spec.channels * spec.bitDepth / 8
    private val framesPerPacket = 256
    private val packetCount = 20

    @BeforeTest
    fun setup() {
        mainThread = Executors.newSingleThreadExecutor { Thread(it, "test-main") }
            .asCoroutineDispatcher()
        Dispatchers.setMain(mainThread)
        takesRoot = Files.createTempDirectory("recorder-save-test").toFile()
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
        mainThread.close()
        takesRoot.deleteRecursively()
    }

    @Test
    fun `a saved take holds every recorded frame when the screen's two writer setups coincide`() = runBlocking {
        repeat(ATTEMPTS) { attempt ->
            val screen = openScreen("attempt$attempt")
            try {
                withContext(Dispatchers.Main) { screen.vm.startRecording() }
                repeat(packetCount) { screen.mic.emit(ByteArray(framesPerPacket * frameBytes) { 1 }) }
                // Empty, so it adds no frames; once it is taken, the last real packet has been written.
                screen.mic.emit(ByteArray(0))

                val takeNumber = screen.stopAndAwaitTake()
                    ?: fail(
                        "attempt ${attempt + 1} of $ATTEMPTS saved no take " +
                            "(error: ${screen.vm.audioError.value}); the audio went to another file"
                    )
                val takeFile = screen.takeDir.listFiles { f -> f.name.endsWith("_t$takeNumber.wav") }
                    ?.singleOrNull()
                assertNotNull(takeFile, "attempt ${attempt + 1}: no take file in ${screen.takeDir}")
                assertEquals(
                    packetCount * framesPerPacket,
                    OratureAudioFile(takeFile).totalFrames,
                    "attempt ${attempt + 1} of $ATTEMPTS"
                )
            } finally {
                closeScreen(screen)
            }
        }
    }

    @Test
    fun `stopping before any audio arrives saves no take and says the recording was not saved`() = runBlocking {
        val screen = openScreen("empty")
        try {
            withContext(Dispatchers.Main) { screen.vm.startRecording() }

            assertNull(screen.stopAndAwaitTake(), "a take was saved from a recording with no audio")
            assertEquals(getString(Res.string.err_save_recording), screen.vm.audioError.value)
            assertEquals(RecorderViewModel.RecordingUiState.Idle, screen.vm.recordingState.value)
            assertTrue(screen.audio.getAllTakes().isEmpty(), "a take row was added")
            assertTrue(screen.takeDir.listFiles().isNullOrEmpty(), "a take file was left behind")
        } finally {
            closeScreen(screen)
        }
    }

    // ── the screen ───────────────────────────────────────────────────────────────────────

    private class Screen(
        val vm: RecorderViewModel,
        /** Rendezvous: emit() returns only once every collector has taken the packet, which a
         *  collector does only after it has finished with the one before. */
        val mic: MutableSharedFlow<ByteArray>,
        val takeDir: File,
        val audio: AssociatedAudio
    )

    /**
     * Opens the record screen on chapter 1 and returns once its session is ready to record.
     *
     * The load is held until the screen is laid out, so `loadTarget`'s writer setup and
     * `initializeAudio`'s start at the same moment, as they can in the app.
     */
    private suspend fun openScreen(name: String): Screen {
        val takeDir = File(takesRoot, name).apply { mkdirs() }
        val mic = MutableSharedFlow<ByteArray>()
        val bothSetupsReady = CyclicBarrier(2)

        val audio = emptyAudio()
        val chapter = chapter(audio)
        val workbook = workbook(chapter, takeDir)
        val loader = mockk<UnitTargetLoader> {
            coEvery { load(any(), any(), any(), any()) } coAnswers {
                bothSetupsReady.await(5, TimeUnit.SECONDS)
                UnitTargetLoader.LoadedTargets(workbook, listOf(UnitTarget(chapter, null)), 0)
            }
        }
        val vm = RecorderViewModel(
            unitTargetLoader = loader,
            audioRecorderFactory = recorderFactory(mic),
            audioPlayerFactory = mockk<AudioPlayerConnectionFactory>(relaxed = true),
            referenceAlignment = mockk<ReferenceAlignment>(relaxed = true)
        )

        vm.loadTarget(sourceId = 1, targetId = 2, chapterNumber = 1, unitNumber = null)
        withContext(Dispatchers.Main) {
            bothSetupsReady.await(5, TimeUnit.SECONDS)
            vm.initializeAudio(100)
        }
        withTimeout(5_000) { while (vm.targetUi.value.chapterValue != "1") delay(5) }
        // Let whichever thread loaded the target finish resetting the session.
        delay(50)
        return Screen(vm, mic, takeDir, audio)
    }

    /**
     * Stops recording and waits for the save to finish.
     *
     * @return the saved take's number, or null if the save ended without one (with an error shown)
     */
    private suspend fun Screen.stopAndAwaitTake(): Int? = coroutineScope {
        // Subscribed before the stop, so the event the save emits has someone to reach.
        val saved = async(start = CoroutineStart.UNDISPATCHED) { vm.savedTakeEvents.first() }
        withContext(Dispatchers.Main) { vm.stopRecording() }
        withTimeoutOrNull(5_000) {
            // A save that fails shows an error and emits nothing, so watch for either.
            while (!saved.isCompleted && vm.audioError.value == null) delay(5)
        }
        // The save reports its outcome and resets the session in one block on the main thread;
        // queueing behind it means that block has finished before anything is checked.
        withContext(Dispatchers.Main) { }
        if (saved.isCompleted) saved.await() else null.also { saved.cancel() }
    }

    private suspend fun closeScreen(screen: Screen) {
        withContext(Dispatchers.Main) { screen.vm.cleanup() }
        screen.vm.viewModelScope.cancel()
    }

    // ── fixtures ─────────────────────────────────────────────────────────────────────────

    private fun recorderFactory(mic: MutableSharedFlow<ByteArray>): AudioRecorderConnectionFactory {
        val worker = mockk<AudioRecorder>(relaxed = true) {
            every { audioStream } returns mic
        }
        return mockk(relaxed = true) {
            every { getRecorderWorker() } returns worker
        }
    }

    /** No takes yet, saving to a store that accepts every take. */
    private fun emptyAudio(): AssociatedAudio {
        val store = mockk<WorkbookStore>(relaxed = true) {
            coEvery { addTake(any(), any()) } answers { secondArg<Take>().copy(id = TakeId(1)) }
        }
        return AssociatedAudio(ChapterAudioId(1), AudioState(emptyList(), null), store, WorkbookWriter())
    }

    private fun chapter(audio: AssociatedAudio): Chapter = mockk(relaxed = true) {
        every { sort } returns 1
        every { title } returns "1"
        every { label } returns "1"
        every { contentType } returns ContentType.META
        every { this@mockk.audio } returns audio
        coEvery { chunkCount() } returns 0
    }

    private fun workbook(chapter: Chapter, takeDir: File): Workbook {
        val sourceBook = mockk<Book>(relaxed = true) {
            every { language } returns languageWithSlug("en")
        }
        val targetBook = mockk<Book>(relaxed = true) {
            every { slug } returns "rut"
            every { label } returns "Ruth"
            every { language } returns languageWithSlug("aaf")
            coEvery { chapters() } returns listOf(chapter)
        }
        val files = mockk<ProjectFilesAccessor> {
            every { getChapterAudioDir(any(), any()) } returns takeDir
        }
        return mockk(relaxed = true) {
            every { source } returns sourceBook
            every { target } returns targetBook
            every { projectFilesAccessor } returns files
        }
    }

    private fun languageWithSlug(slug: String): Language = mockk(relaxed = true) {
        every { this@mockk.slug } returns slug
    }

    private companion object {
        const val ATTEMPTS = 50
    }
}
