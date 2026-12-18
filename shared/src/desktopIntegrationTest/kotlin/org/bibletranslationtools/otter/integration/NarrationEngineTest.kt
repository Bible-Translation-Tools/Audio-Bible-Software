package org.bibletranslationtools.otter.integration

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.bibletranslationtools.otter.common.api.persistence.ITempFileProvider
import org.bibletranslationtools.otter.common.data.audio.AudioMarker
import org.bibletranslationtools.otter.common.data.audio.VerseMarker
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.MimeType
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import org.bibletranslationtools.otter.common.data.workbook.Chapter
import org.bibletranslationtools.otter.common.data.workbook.Take
import org.bibletranslationtools.otter.common.data.workbook.Workbook
import org.bibletranslationtools.otter.common.device.AudioFileReader
import org.bibletranslationtools.otter.common.device.AudioPlayerEvent
import org.bibletranslationtools.otter.common.device.AudioSpec
import org.bibletranslationtools.otter.common.device.IAudioPlayer
import org.bibletranslationtools.otter.common.device.IAudioRecorder
import org.bibletranslationtools.otter.common.domain.audio.AudioBouncer
import org.bibletranslationtools.otter.common.domain.audio.OratureAudioFile
import org.bibletranslationtools.otter.common.domain.narration.AudioFileUtils
import org.bibletranslationtools.otter.common.domain.narration.Narration
import org.bibletranslationtools.otter.common.domain.narration.SplitAudioOnCues
import org.bibletranslationtools.otter.common.utils.UnhandledErrors
import java.io.File
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The narration engine's operations that load audio, against real WAV files: restoring the chapter
 * take, reloading it, importing chapter audio and editing a verse, with undo and redo. Each checks
 * where the engine places every verse afterwards. The recorder and player are fakes: these
 * operations only load audio into the player.
 */
class NarrationEngineTest {

    private lateinit var env: IntegrationEnvironment
    private lateinit var project: Collection
    private lateinit var workbook: Workbook
    private lateinit var chapter: Chapter
    private val narrations = mutableListOf<Narration>()

    @BeforeTest
    fun setUp() {
        env = IntegrationEnvironment.create()
        env.import("en_ulb.zip")
        val source = env.sourceEditions().single()
        project = env.createProject(
            env.sourceBook("jud", source.id), env.language("en"), ProjectMode.NARRATION, deriveProjectFromVerses = true
        )
        workbook = env.workbook(project)
        chapter = runBlocking { env.chapter(workbook, 1) }
    }

    @AfterTest
    fun tearDown() {
        narrations.forEach { it.close() }
        env.close()
    }

    private fun narration(recorder: IAudioRecorder = FakeRecorder()): Narration {
        val tempFiles = env.koinGet<ITempFileProvider>()
        return Narration(
            tempFiles,
            SplitAudioOnCues(tempFiles),
            AudioFileUtils(tempFiles),
            AudioBouncer(),
            recorder,
            FakePlayer(),
            workbook,
            chapter
        ).also { narrations += it }
    }

    /**
     * A mono 16-bit WAV with one marker for each of [markers], [framesPerVerse] frames apart; a
     * verse's audio is its own constant sample value, so where it landed can be told apart.
     */
    private fun chapterAudio(markers: List<AudioMarker>, framesPerVerse: (Int) -> Int = { FRAMES }): File {
        val file = File.createTempFile("chapter", ".wav", env.koinGet<ITempFileProvider>().tempDirectory)
        OratureAudioFile(file, 1, 44_100, 16).writer().use { out ->
            markers.indices.forEach { i -> out.write(samples(framesPerVerse(i), value = i + 1)) }
        }
        val audio = OratureAudioFile(file)
        var location = 0
        markers.forEachIndexed { i, marker ->
            audio.addMarker(audio.getMarkerTypeFromClass(marker::class), marker.clone(location))
            location += framesPerVerse(i)
        }
        audio.update()
        return file
    }

    private fun verseAudio(frames: Int, value: Int): File {
        val file = File.createTempFile("verse", ".wav", env.koinGet<ITempFileProvider>().tempDirectory)
        OratureAudioFile(file, 1, 44_100, 16).writer().use { it.write(samples(frames, value)) }
        return file
    }

    private fun samples(frames: Int, value: Int): ByteArray =
        ByteArray(frames * 2) { if (it % 2 == 0) (value and 0xFF).toByte() else (value shr 8).toByte() }

    /** Saves [file] as the chapter's selected take, as compiling a chapter does. */
    private suspend fun selectChapterTake(file: File): Take {
        val takes = env.projectDirectory(project).resolve(".apps/orature/takes/c01").apply { mkdirs() }
        val target = takes.resolve("chapter_c01_t1.wav")
        file.copyTo(target, overwrite = true)
        return chapter.audio.insertTake(
            Take(name = target.name, file = target, number = 1, format = MimeType.WAV, createdTimestamp = LocalDate.now())
        ).saved()
    }

    private fun Narration.locations() = activeVerses.map { it.formattedLabel to it.location }

    private fun expectedLocations(markers: List<AudioMarker>, framesPerVerse: (Int) -> Int = { FRAMES }): List<Pair<String, Int>> {
        var location = 0
        return markers.mapIndexed { i, marker -> (marker.formattedLabel to location).also { location += framesPerVerse(i) } }
    }

    @Test
    fun `a chapter with no take starts with nothing recorded`() = runBlocking<Unit> {
        val narration = narration()

        narration.initialize()

        assertTrue(narration.versesWithRecordings().none { it })
        assertEquals(emptyList(), narration.activeVerses)
    }

    @Test
    fun `initializing restores every verse from the selected chapter take`() = runBlocking<Unit> {
        val markers = narration().totalVerses
        selectChapterTake(chapterAudio(markers))
        val narration = narration()

        narration.initialize()

        assertTrue(narration.versesWithRecordings().all { it }, "every verse has audio")
        assertEquals(expectedLocations(markers), narration.locations())
        assertEquals(markers.size * FRAMES, narration.getTotalFrames())
        assertTrue(!narration.hasUndo(), "restoring is not an undoable change")
    }

    @Test
    fun `importing chapter audio places a verse at each of its markers`() = runBlocking<Unit> {
        val narration = narration()
        narration.initialize()
        val markers = narration.totalVerses
        val update = async(Dispatchers.Unconfined) { narration.onActiveVersesUpdated.first() }

        narration.importChapterAudioFile(chapterAudio(markers))

        assertEquals(expectedLocations(markers), narration.locations())
        assertEquals(
            expectedLocations(markers),
            withTimeout(5_000) { update.await() }.map { it.formattedLabel to it.location },
            "listeners hear the new verses"
        )
        assertTrue(narration.hasUndo())
    }

    @Test
    fun `importing skips markers that are not in the chapter`() = runBlocking<Unit> {
        val narration = narration()
        narration.initialize()
        val markers = narration.totalVerses
        val stray = VerseMarker(99, 99, 0)

        narration.importChapterAudioFile(chapterAudio(markers + stray))

        assertEquals(expectedLocations(markers), narration.locations())
    }

    @Test
    fun `editing a verse replaces its audio, and undo and redo switch between the two`() = runBlocking<Unit> {
        val narration = narration()
        narration.initialize()
        val markers = narration.totalVerses
        narration.importChapterAudioFile(chapterAudio(markers))
        val longer: (Int) -> Int = { if (it == 1) FRAMES * 2 else FRAMES }

        narration.onEditVerse(1, verseAudio(FRAMES * 2, value = 77))

        assertEquals(expectedLocations(markers, longer), narration.locations())
        narration.undo()
        assertEquals(expectedLocations(markers), narration.locations())
        narration.redo()
        assertEquals(expectedLocations(markers, longer), narration.locations())
    }

    /**
     * Runs [action] in a coroutine that is already cancelled, as when the user has left the screen,
     * and returns what it threw and what reached [UnhandledErrors] meanwhile.
     */
    private fun runAfterLeaving(action: suspend () -> Unit): Pair<Throwable?, List<Throwable>> = runBlocking {
        val unhandled = mutableListOf<Throwable>()
        val previous = UnhandledErrors.handler
        UnhandledErrors.handler = { synchronized(unhandled) { unhandled += it } }
        try {
            var thrown: Throwable? = null
            launch {
                cancel()
                try {
                    action()
                } catch (e: Throwable) {
                    thrown = e
                }
            }.join()
            thrown to synchronized(unhandled) { unhandled.toList() }
        } finally {
            UnhandledErrors.handler = previous
        }
    }

    @Test
    fun `an import that fails after the user left reaches the caller, not the unhandled-error hook`() {
        val narration = narration()
        runBlocking { narration.initialize() }
        val unsupported = File.createTempFile("chapter", ".xyz", env.koinGet<ITempFileProvider>().tempDirectory)
            .apply { writeText("not audio") }

        val (thrown, unhandled) = runAfterLeaving { narration.importChapterAudioFile(unsupported) }

        assertEquals(emptyList(), unhandled)
        assertTrue(thrown != null && thrown !is CancellationException, "the caller gets the failure: $thrown")
    }

    @Test
    fun `a verse edit that fails after the user left reaches the caller, not the unhandled-error hook`() {
        val narration = narration()
        runBlocking { narration.initialize() }
        val missing = File(env.koinGet<ITempFileProvider>().tempDirectory, "missing-verse.wav")
        assertFalse(missing.exists())

        val (thrown, unhandled) = runAfterLeaving { narration.onEditVerse(0, missing) }

        assertEquals(emptyList(), unhandled)
        assertTrue(thrown != null && thrown !is CancellationException, "the caller gets the failure: $thrown")
    }

    /** What the screen does when the chapter take comes back from an outside editor. */
    @Test
    fun `reloading the selected chapter take picks up a change made to it outside narration`() = runBlocking<Unit> {
        val markers = narration().totalVerses
        val take = selectChapterTake(chapterAudio(markers))
        val narration = narration()
        narration.initialize()
        val longer: (Int) -> Int = { if (it == 2) FRAMES * 3 else FRAMES }
        chapterAudio(markers, longer).copyTo(take.file, overwrite = true)

        narration.loadFromSelectedChapterFile()

        assertEquals(expectedLocations(markers, longer), narration.locations())
        assertTrue(narration.hasUndo(), "reloading can be undone")
    }

    /**
     * Leaving the page or chapter mid re-record closes the narration with the take still open. It
     * used to stay open on disk: the verse kept a start and no end, so its old audio was gone and it
     * had none of its own. Closing now ends the take as Save would.
     */
    @Test
    fun `closing mid re-record keeps the new take`() = runBlocking<Unit> {
        narration().apply { initialize(); importChapterAudioFile(chapterAudio(totalVerses)) }.close()
        val mic = MicRecorder()
        val narration = narration(mic)
        narration.initialize()
        narration.startMicrophone()
        val verse = narration.totalVerses[3].formattedLabel

        narration.onRecordAgain(3)
        repeat(20) { mic.packets.emit(samples(441, value = 99)) } // 20 packets of 441 frames
        Thread.sleep(200) // the writer collects on its own scope
        narration.close()
        narrations -= narration

        val reopened = narration().apply { initialize() }
        val node = reopened.activeVerses.single { it.formattedLabel == verse }
        val frames = reopened.getSectionAsFile(reopened.totalVerses.indexOfFirst { it.formattedLabel == verse })
            .let { OratureAudioFile(it).totalFrames }
        assertEquals(20 * 441, frames, "the re-recorded verse holds the new take ($node)")
    }

    private class MicRecorder : IAudioRecorder {
        val packets = kotlinx.coroutines.flow.MutableSharedFlow<ByteArray>(extraBufferCapacity = 64)
        override fun start(spec: AudioSpec) = Unit
        override fun pause() = Unit
        override fun stop() = Unit
        override fun getAudioStream(): Flow<ByteArray> = packets
    }

    private class FakeRecorder : IAudioRecorder {
        override fun start(spec: AudioSpec) = Unit
        override fun pause() = Unit
        override fun stop() = Unit
        override fun getAudioStream(): Flow<ByteArray> = emptyFlow()
    }

    private class FakePlayer : IAudioPlayer {
        private var reader: AudioFileReader? = null
        private var location = 0
        override var frameStart = 0
        override var frameEnd = 0
        override val events: Flow<AudioPlayerEvent> = emptyFlow()
        override fun load(reader: AudioFileReader) { this.reader = reader; frameStart = 0; frameEnd = reader.totalFrames }
        override fun loadSection(reader: AudioFileReader, frameStart: Int, frameEnd: Int) {
            this.reader = reader; this.frameStart = frameStart; this.frameEnd = frameEnd
        }
        override fun getAudioReader(): AudioFileReader? = reader
        override fun changeRate(rate: Double) = Unit
        override fun play() = Unit
        override fun pause() = Unit
        override fun toggle() = Unit
        override fun stop() = Unit
        override fun close() = Unit
        override fun release() = Unit
        override fun seek(position: Int) { location = position }
        override fun isPlaying(): Boolean = false
        override fun getDurationInFrames(): Int = frameEnd - frameStart
        override fun getDurationMs(): Int = getDurationInFrames() / 44
        override fun getLocationInFrames(): Int = location
        override fun getLocationMs(): Int = location / 44
    }

    private companion object {
        /** A tenth of a second at 44.1 kHz. */
        const val FRAMES = 4_410
    }
}
