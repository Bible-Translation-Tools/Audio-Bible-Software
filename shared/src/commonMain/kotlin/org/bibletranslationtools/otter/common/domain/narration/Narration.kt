/**
 * Copyright (C) 2020-2024 Wycliffe Associates
 *
 * This file is part of Orature.
 *
 * Orature is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Orature is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Orature.  If not, see <https://www.gnu.org/licenses/>.
 */
package org.bibletranslationtools.otter.common.domain.narration

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.bibletranslationtools.otter.common.data.workbook.SaveResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.audio.AudioFile
import org.bibletranslationtools.otter.common.audio.DEFAULT_SAMPLE_RATE
import org.bibletranslationtools.otter.common.audio.AudioFileFormat
import org.bibletranslationtools.otter.common.device.AudioFileReader
import org.bibletranslationtools.otter.common.data.audio.AudioMarker
import org.bibletranslationtools.otter.common.data.primitives.MimeType
import org.bibletranslationtools.otter.common.data.workbook.Chapter
import org.bibletranslationtools.otter.common.data.workbook.Take
import org.bibletranslationtools.otter.common.data.workbook.Workbook
import org.bibletranslationtools.otter.common.device.IAudioPlayer
import org.bibletranslationtools.otter.common.device.IAudioRecorder
import org.bibletranslationtools.otter.common.domain.audio.AudioBouncer
import org.bibletranslationtools.otter.common.domain.content.WorkbookFileNamerBuilder
import org.bibletranslationtools.otter.common.api.persistence.ITempFileProvider
import org.bibletranslationtools.otter.common.recorder.WavFileWriter
import java.io.File
import java.lang.Integer.max
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class Narration(
    private val directoryProvider: ITempFileProvider,
    private val splitAudioOnCues: SplitAudioOnCues,
    private val audioFileUtils: AudioFileUtils,
    private val audioBouncer: AudioBouncer,
    private val recorder: IAudioRecorder,
    private val player: IAudioPlayer,
    private val workbook: Workbook,
    private val chapter: Chapter
) {

    private val DEFAULT_FRAME_SIZE_BYTES = 2
    private val logger = LoggerFactory.getLogger(Narration::class.java)

    private val history = NarrationHistory()
    private var chapterRepresentation = ChapterRepresentation(workbook, chapter)
    private val chapterReaderConnection =
        chapterRepresentation.getAudioFileReader() as ChapterRepresentation.ChapterRepresentationConnection

    private var audioLoaded = false

    private val isRecording = AtomicBoolean(false)
    private val uncommittedRecordedFrames = AtomicInteger(0)
    // When the count above last moved. See [framesRecordedSinceLastPacket].
    @Volatile
    private var lastRecordedPacketNanos = 0L
    // The relative-chapter frame the write head sits at when the current recording began (the seek
    // target set right before writer.start()). Orature's player is a synchronous position pointer,
    // so getLocationInFrames() = seekedPosition + uncommitted naturally. The port's player is an
    // ASYNC sink worker whose reported position is unreliable while we're recording (not playing),
    // so during recording we anchor to this known frame instead of reading the player.
    private var recordingAnchorFrame = 0

    // The scratch-audio byte the next verse starts on, while the recording that just finished a
    // verse is still running; null whenever the recording has stopped since. See [onNewVerse].
    private var nextVerseStartIndex: Int? = null

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    /**
     * Where the chapter-take changes of narration's own (synchronous) undo history are saved: one at
     * a time, in the order the actions ran. Not cancelled by [close], so a reset that was just made is
     * still saved; a failure is logged.
     */
    private val saveScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    // Held for a whole save, across its suspensions (a single-threaded dispatcher is not: another save
    // runs while one waits). The lock serves waiters first come, first served, and each save starts
    // undispatched, so it queues in the order [saveInOrder] was called. The chapter-take saves the
    // screen makes take it too: a reset queued behind another save reads the selected take when it
    // runs, and must find the take the screen deletes or creates after it still unchanged.
    private val saveLock = Mutex()

    private fun saveInOrder(change: suspend () -> Unit) {
        saveScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            saveLock.withLock {
                try {
                    change()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.error("Failed to save a chapter take change", e)
                }
            }
        }
    }

    val audioReader: AudioFileReader
        get() = chapterRepresentation.getAudioFileReader()

    val totalVerses: List<AudioMarker>
        get() {
            val verses = chapterRepresentation
                .totalVerses
                .map {
                    it.marker
                }
            return verses
        }

    val activeVerses: List<AudioMarker>
        get() = chapterRepresentation.getActiveMarkers()

    fun versesWithRecordings(): List<Boolean> {
        return chapterRepresentation.versesWithRecordings()
    }

    /**
     * The active verses, each time they change. A collector hears only the changes made while it
     * collects.
     */
    val onActiveVersesUpdated: Flow<List<AudioMarker>>
        get() = chapterRepresentation.onActiveVersesUpdated

    private val activeVersesChanges = AtomicInteger(0)

    /**
     * How many times the active verses have changed since [initialize].
     *
     * It has already moved when the call that changed them returns, which [onActiveVersesUpdated]
     * cannot promise: a collector hears a change whenever its dispatcher next runs it. So this is
     * what to compare when the question is "is what I built from the verses still current?", asked
     * by the same code that may just have changed them.
     */
    val activeVersesRevision: Int
        get() = activeVersesChanges.get()

    private val firstVerse: AudioMarker

    private var writer: WavFileWriter? = null

    private var lockedVerseIndex: Int? = null

    private var takeToModify: Take? = null

    init {
        firstVerse = getFirstVerseMarker()
    }

    /** Loads the chapter: its selected take when narration has no audio yet, then the saved verses. */
    suspend fun initialize() = withContext(Dispatchers.IO) {
        // Cancelling the caller interrupts the restore and skips the rest, as disposing the Rx chain did.
        runInterruptible { restoreFromExistingChapterAudio() }
        ensureActive()
        chapterRepresentation.loadFromSerializedVerses()
        resetUncommittedFramesOnUpdatedVerses()
        loadChapterIntoPlayer()
        takeToModify = chapter.getSelectedTake()
    }

    fun startMicrophone() {
        val writer = initializeWavWriter()
        recorder.start()
        countActiveRecordingFrames(writer)
    }

    fun lockToVerse(verseIndex: Int?) {
        lockedVerseIndex = verseIndex
        chapterReaderConnection.lockToVerse(verseIndex)
    }

    /**
     * Counts the number of audio frames that have been recorded since activating a recording, until
     * [close].
     */
    private fun countActiveRecordingFrames(writer: WavFileWriter) {
        // Count EVERY mic packet — the count drives the live-take draw position, so it must track
        // real time exactly. `combine` conflates its faster source (drops intermediate packets when
        // they arrive faster than the combine loop iterates), which undercounted frames by ~20% and
        // made the waveform lag ~1s behind the voice. A plain collect gated on isWriting.value sees
        // every packet, same as the WavFileWriter that actually captures the audio.
        scope.launch {
            getRecorderAudioStream().collect { bytes ->
                if (writer.isWriting.value) {
                    uncommittedRecordedFrames.addAndGet(bytes.size / DEFAULT_FRAME_SIZE_BYTES)
                    lastRecordedPacketNanos = System.nanoTime()
                }
            }
        }
    }

    /**
     * Resets the count of recorded frames when the writer pauses and thus the active verse list gets
     * updated, until [close]. It runs as the verses change, before anything collecting them hears it.
     * Counts the change for [activeVersesRevision] in the same step.
     */
    private fun resetUncommittedFramesOnUpdatedVerses() {
        chapterRepresentation.activeVersesListener = {
            uncommittedRecordedFrames.set(0)
            activeVersesChanges.incrementAndGet()
        }
    }

    private fun getFirstVerseMarker(): AudioMarker {
        return chapterRepresentation.totalVerses.first().marker
    }

    /**
     * Replaces the verses with those of the chapter's selected take, as an undoable change. Once
     * started it finishes even if the caller is cancelled: stopping it partway would leave the
     * verses half replaced.
     */
    suspend fun loadFromSelectedChapterFile() {
        withContext(NonCancellable + Dispatchers.IO) { restoreFromExistingChapterAudio(true) }
    }


    /**
     * Places the verses marked in [chapterAudioFile], as an undoable change. Runs on the calling
     * thread. Once started it finishes even if the caller is cancelled, and a failure still reaches
     * the caller: stopped between its steps, the scratch audio and the verses would disagree.
     */
    suspend fun importChapterAudioFile(chapterAudioFile: File) {
        withContext(NonCancellable) {
            if (!chapterAudioFile.exists()) {
                logger.error("Tried to import a chapter file that does not exists.")
                return@withContext
            }

            var newSegments = splitAudioOnCues.execute(chapterAudioFile, firstVerse)

            // Removes marker with duplicate label
            newSegments = newSegments
                .entries
                .distinctBy { it.key.formattedLabel }
                .associate { it.toPair() }

            // Only uses markers that correspond to the current chapter
            val totalVerseLabels = totalVerses.map { it.formattedLabel }
            newSegments = newSegments.filterKeys { it.formattedLabel in totalVerseLabels }


            val verseNodes = createVersesFromVerseSegments(newSegments)
            appendVerseSegmentsToScratchAudio(newSegments)
            onChapterAudioImported(verseNodes)
        }
    }

    fun getPlayer(): IAudioPlayer {
        return player
    }

    fun getRecorderAudioStream(): Flow<ByteArray> {
        return recorder.getAudioStream()
    }

    fun closeRecorder() {
        isRecording.set(false)
        recorder.stop()

        writer?.close()
        writer = null
    }

    fun closeChapterRepresentation() {
        chapterRepresentation.closeConnections()
    }

    fun undo() {
        // Ensures we are not locked to a verse and that the location is in the relative chapter space
        seek(getFrameInChapter(), true)
        history.undo(chapterRepresentation.totalVerses)
        chapterRepresentation.onVersesUpdated()

        NarrationTakeModifier.modifyAudioData(
            takeToModify,
            chapterRepresentation.getAudioFileReader(),
            activeVerses
        )
    }

    fun redo() {
        // Ensures we are not locked to a verse and that the location is in the relative chapter space
        seek(getFrameInChapter(), true)
        history.redo(chapterRepresentation.totalVerses)
        chapterRepresentation.onVersesUpdated()

        NarrationTakeModifier.modifyAudioData(
            takeToModify,
            chapterRepresentation.getAudioFileReader(),
            activeVerses
        )
    }

    fun finalizeVerse(verseIndex: Int) {
        // The verse ends where the recording is, not where the file happened to be.
        flushRecording()
        val endIndex = chapterRepresentation.finalizeVerse(verseIndex, history)
        // Still recording: whatever comes next carries straight on from here.
        nextVerseStartIndex = if (writer?.isWriting?.value == true) endIndex + 1 else null
        val absoluteFrame = endIndex / chapterRepresentation.frameSizeInBytes
        val relLoc = chapterRepresentation.absoluteFrameToRelativeChapterFrame(absoluteFrame)

        audioLoaded = false
        loadChapterIntoPlayer()
        seek(relLoc)
    }

    fun onNewVerse(verseIndex: Int) {
        // "Next" while recording finalizes one verse and starts another without the recording ever
        // stopping, so the new verse starts on the byte after the old one. Reading the start from
        // the file's length instead — as this did — left out whatever was recorded between the two
        // calls, and that audio then belonged to no verse at all.
        val continuingFrom = nextVerseStartIndex.takeIf { writer?.isWriting?.value == true }
        nextVerseStartIndex = null
        val action = NewVerseAction(verseIndex, chapterRepresentation.frameSizeInBytes, continuingFrom)
        execute(action)

        audioLoaded = false
        loadChapterIntoPlayer()

        seek(totalVerses[verseIndex].location)
        recordingAnchorFrame = totalVerses[verseIndex].location

        writer?.start()
        isRecording.set(true)
    }

    fun onRecordAgain(verseIndex: Int) {
        nextVerseStartIndex = null
        val action = RecordAgainAction(verseIndex, chapterRepresentation.frameSizeInBytes)
        execute(action)

        audioLoaded = false
        loadChapterIntoPlayer()

        seek(totalVerses[verseIndex].location)
        recordingAnchorFrame = totalVerses[verseIndex].location
        writer?.start()
        isRecording.set(true)
    }

    fun onSaveRecording(verseIndex: Int) {
        // Stop writing BEFORE measuring the verse, then flush. The other way round — as this was —
        // the verse was measured against a file still missing the buffered tail of the recording,
        // and that tail was written out later, at the front of whatever was recorded next.
        writer?.pause()
        nextVerseStartIndex = null
        flushRecording()
        val absoluteFrame =
            chapterRepresentation.finalizeVerse(verseIndex, history) / chapterRepresentation.frameSizeInBytes
        val relLoc = chapterRepresentation.absoluteFrameToRelativeChapterFrame(absoluteFrame)

        audioLoaded = false
        loadChapterIntoPlayer()

        seek(relLoc)

        uncommittedRecordedFrames.set(0)
        isRecording.set(false)

        NarrationTakeModifier.modifyAudioData(
            takeToModify,
            chapterRepresentation.getAudioFileReader(),
            activeVerses
        )
    }

    fun onVerseMarkerMoved(verseIndex: Int, deltaFrames: Int) {
        val deltaIndexes = deltaFrames * chapterRepresentation.frameSizeInBytes
        val action = MoveMarkerAction(verseIndex, deltaIndexes)
        execute(action)

        NarrationTakeModifier.modifyMetadata(takeToModify, activeVerses)
    }

    /**
     * Replaces verse [verseIndex]'s audio with [editedFile], as an undoable change. Runs on the
     * calling thread. Once started it finishes even if the caller is cancelled, and a failure still
     * reaches the caller: stopped between its steps, the scratch audio and the verses would disagree.
     */
    suspend fun onEditVerse(verseIndex: Int, editedFile: File) {
        withContext(NonCancellable) {
            val scratchAudio = chapterRepresentation.scratchAudio
            val start = if (scratchAudio.totalFrames == 0) 0 else scratchAudio.totalFrames
            audioFileUtils.appendFile(chapterRepresentation.scratchAudio, editedFile)
            val verseAudio = AudioFile(editedFile)
            val end = max(start + verseAudio.totalFrames, 0)

            /* When a new verse recorded with an EXTERNAL plugin comes back empty,
            {start} could be greater than {end} by 1, which is invalid and may cause a crash.
            */
            if (start < end) {
                val frameSize = chapterRepresentation.frameSizeInBytes
                val action = EditVerseAction(verseIndex, start * frameSize, end * frameSize)
                execute(action)
            }

            NarrationTakeModifier.modifyAudioData(
                takeToModify,
                chapterRepresentation.getAudioFileReader(),
                activeVerses
            )

            audioLoaded = false
            loadSectionIntoPlayer(totalVerses[verseIndex])
        }
    }

    fun onResetAll() {
        val action = ResetAllAction(chapter.audio, ::saveInOrder)
        execute(action)
    }

    fun onPlaybackFinished() {
        if (lockedVerseIndex != null) {
            player.pause()
            seek(0)
        }
    }

    private fun onChapterEdited(newVerses: List<VerseNode>) {
        val action = ChapterEditedAction(newVerses)
        execute(action)

        val hasAllVersesRecorded = newVerses.any { !it.placed }.not()

        if (hasAllVersesRecorded) {
            NarrationTakeModifier.modifyAudioData(
                takeToModify,
                chapterRepresentation.getAudioFileReader(),
                activeVerses
            )
        }
    }

    private fun onChapterAudioImported(newVerses: List<VerseNode>) {
        val action = ChapterImportedAction(newVerses)
        execute(action)

        val hasAllVersesRecorded = newVerses.any { !it.placed }.not()

        if (hasAllVersesRecorded) {
            NarrationTakeModifier.modifyAudioData(
                takeToModify,
                chapterRepresentation.getAudioFileReader(),
                activeVerses
            )
        }
    }

    fun pauseRecording() {
        writer?.pause()
        nextVerseStartIndex = null
        isRecording.set(false)
    }

    fun resumeRecording(index: Int) {
        // Ensures that the entire chapter is loaded into the player
        lockToVerse(null)
        audioLoaded = false
        loadChapterIntoPlayer()

        val lastAbsoluteFrame =
            chapterRepresentation.totalVerses[index].lastIndex() / chapterRepresentation.frameSizeInBytes
        val seekFrame = chapterRepresentation.absoluteFrameToRelativeChapterFrame(lastAbsoluteFrame)
        seek(seekFrame)
        recordingAnchorFrame = seekFrame

        writer?.start()
        isRecording.set(true)
    }

    fun resumeRecordingAgain() {
        // Seeks to the end of the scratchAudio, since the re-record has not yet been finalized.
        val lastRecordingPosition = chapterRepresentation.scratchAudio.totalFrames - 1
        val relLoc = chapterRepresentation.absoluteFrameToRelativeChapterFrame(lastRecordingPosition)
        player.seek(relLoc)
        recordingAnchorFrame = relLoc
        writer?.start()
        isRecording.set(true)
    }

    fun hasUndo(): Boolean {
        return history.hasUndo()
    }

    fun hasRedo(): Boolean {
        return history.hasRedo()
    }

    fun getSectionAsFile(index: Int): File {
        return if (totalVerses[index] !in activeVerses) {
            // create new file for unrecorded item
            chapterReaderConnection.seek(0)
            File.createTempFile(
                "tempAudio",
                ".pcm",
                directoryProvider.tempDirectory
            )
        } else {
            lockToVerse(index)
            chapterReaderConnection.seek(0)
            audioFileUtils.getSectionAsFile(
                chapterRepresentation.scratchAudio,
                chapterReaderConnection
            )
        }
    }

    fun loadSectionIntoPlayer(verse: AudioMarker) {
        if (!audioLoaded) {
            player.load(chapterReaderConnection)
            audioLoaded = true
        }
        logger.info("Loading ${verse.formattedLabel} into player")
        val range: IntRange? = chapterRepresentation.getRangeOfMarker(verse)
        logger.info("Playback range is ${range?.start}-${range?.last}")
        range?.let {
            val wasPlaying = player.isPlaying()
            player.pause()
            // Match by formattedLabel, not the whole marker and not the plain label:
            // activeVerses carry RELATIVE locations (getActiveMarkers copies them), so
            // `indexOf(verse)` against a marker with its ORIGINAL location returns -1 and the
            // lock silently fails. The plain `label` is ALSO ambiguous — a ChapterMarker and a
            // VerseMarker can both be "1" — so verse 1 would lock to the chapter title. The
            // formattedLabel ("orature-vm-1" vs "orature-chapter-1") is unique per marker.
            lockToVerse(activeVerses.indexOfFirst { it.formattedLabel == verse.formattedLabel })
            chapterReaderConnection.start = range.first
            chapterReaderConnection.end = range.last
            seek(0)
            if (wasPlaying) player.play()
        }
    }

    fun loadChapterIntoPlayer() {
        if (!audioLoaded) {
            player.load(chapterReaderConnection)
            audioLoaded = true
        }

        val wasPlaying = player.isPlaying()
        player.pause()
        lockToVerse(null)
        chapterReaderConnection.start = null
        chapterReaderConnection.end = null

        if (player.getLocationInFrames() == player.getDurationInFrames()) {
            player.seek(0)
            chapterReaderConnection.seek(0)
        }

        if (wasPlaying) player.play()
    }

    private fun initializeWavWriter(): WavFileWriter {
        val flow = recorder.getAudioStream()
        writer = WavFileWriter(
            chapterRepresentation.scratchAudio,
            flow,
            true,
            { /* no op */ },
            scope
        )
        // Launch the collector that writes mic bytes to scratchAudio (gated by start()/pause()).
        // The port's WavFileWriter requires an explicit listen() — the recorder calls it too;
        // without it, start() only flips the record flag and NO audio is ever written (silent
        // recordings → zero-length verse sectors → silent playback).
        writer!!.listen()
        return writer!!
    }

    private fun execute(action: NarrationAction) {
        if (!audioLoaded) {
            player.load(chapterReaderConnection)
            audioLoaded = true
        }
        // Ensures we are not locked to a verse and that the location is in the relative chapter space
        seek(getFrameInChapter(), true)
        // Actions place audio by the length of the scratch file, so it has to be up to date.
        flushRecording()
        history.execute(action, chapterRepresentation.totalVerses, chapterRepresentation.scratchAudio)
        chapterRepresentation.onVersesUpdated()
    }

    /**
     * Writes the recording's buffered audio out, so the scratch file's length is where the recording
     * is. Every verse boundary is read from that length, and the writer buffers 8 KB: unflushed, a
     * boundary could only fall on a multiple of 8,192 bytes, up to 93 ms before the audio it was
     * meant to mark.
     */
    private fun flushRecording() {
        try {
            writer?.flush()
        } catch (e: java.io.IOException) {
            logger.error("Could not flush the narration recording", e)
        }
    }

    /** Blocking; logs a failure and rethrows it. */
    private fun restoreFromExistingChapterAudio(forceUpdate: Boolean = false) {
        try {
            val chapterFile = chapter.getSelectedTake()?.file
            val chapterFileExists = chapterFile?.exists() ?: false

            val narrationEmpty = chapterRepresentation.scratchAudio.totalFrames == 0
            val narrationFromChapter = chapterFileExists && narrationEmpty

            if (narrationFromChapter || forceUpdate) {
                val segments = splitAudioOnCues.execute(chapterFile!!, firstVerse)
                val verseNodes = createVersesFromVerseSegments(segments)
                appendVerseSegmentsToScratchAudio(segments)
                onChapterEdited(verseNodes)
                if (!forceUpdate) {
                    history.clear()
                }
            }
        } catch (e: Throwable) {
            logger.error("Error while restoring chapter audio.", e)
            throw e
        }
    }

    private fun appendVerseSegmentsToScratchAudio(segments: VerseSegments) {
        segments.forEach {
            audioFileUtils.appendFile(chapterRepresentation.scratchAudio, it.value)
        }
    }

    private fun createVersesFromVerseSegments(segments: VerseSegments): List<VerseNode> {
        val nodes = mutableListOf<VerseNode>()

        val segmentLabels = segments.keys.map { it.formattedLabel }
        totalVerses
            .filter { marker -> marker.formattedLabel !in segmentLabels }
            .forEach {
                // inserts inactive nodes
                nodes.add(
                    VerseNode(
                        placed = false,
                        marker = it
                    )
                )
            }

        val scratchAudio = chapterRepresentation.scratchAudio
        var start = if (scratchAudio.totalFrames == 0) 0 else scratchAudio.totalFrames
        var end: Int
        val frameSizeInBytes = chapterRepresentation.frameSizeInBytes

        segments.forEach { (marker, file) ->
            val verseAudio = AudioFile(file)
            end = max(start + verseAudio.totalFrames, 0)

            val node = VerseNode(
                true,
                marker,
                mutableListOf(start * frameSizeInBytes until end * frameSizeInBytes)
            )
            nodes.add(node)
            start = end
        }

        return nodes.sortedBy { it.marker.sort } // sort order of book-chapter-verse
    }


    /**
     * Bounces the narrated chapter into a new take and saves it, selected. The take is returned once
     * its audio is in place and it is saved.
     */
    suspend fun createChapterTakeWithAudio(): SaveResult<Take> = saveLock.withLock { withContext(Dispatchers.IO) {
        val takeNumber = chapter.audio.getNewTakeNumber()
        val namer = WorkbookFileNamerBuilder.createFileNamer(workbook, chapter, null, chapter, workbook.sourceMetadataSlug)
        val takeName = namer.generateName(takeNumber, AudioFileFormat.WAV)

        val parentDir = workbook.projectFilesAccessor.getChapterAudioDir(workbook, chapter)
        val takeFile = File(parentDir, takeName)

        // bounce to a temp file to avoid Windows file-locking issue when editing with external app
        val tempFile = directoryProvider.createTempFile("bounced-${takeFile.name}", ".wav")
        audioBouncer.bounceAudio(tempFile, chapterRepresentation.getAudioFileReader(), activeVerses)
        tempFile.copyTo(takeFile, overwrite = true)
        tempFile.deleteOnExit()

        val newTake = Take(takeFile.name, takeFile, takeNumber, MimeType.WAV, LocalDate.now())
        // The audio is in place before the take is saved; a failed save removes it.
        val result = chapter.audio.insertTake(newTake)
        if (result is SaveResult.Saved) {
            takeToModify = result.value
        } else {
            newTake.file.delete()
        }
        result
    } }

    /**
     * Saves a new, selected chapter take and starts writing the narrated audio into it in the
     * background; the take is returned without waiting for that.
     */
    suspend fun createChapterTake(): SaveResult<Take> = saveLock.withLock {
        val take = withContext(Dispatchers.IO) {
            val takeNumber = chapter.audio.getNewTakeNumber()
            val namer = WorkbookFileNamerBuilder.createFileNamer(workbook, chapter, null, chapter, workbook.sourceMetadataSlug)
            val takeName = namer.generateName(takeNumber, AudioFileFormat.WAV)
            val parentDir = workbook.projectFilesAccessor.getChapterAudioDir(workbook, chapter)
            val takeFile = File(parentDir, takeName)
            Take(takeFile.name, takeFile, takeNumber, MimeType.WAV, LocalDate.now())
        }
        val result = chapter.audio.insertTake(take)
        if (result is SaveResult.Saved) {
            takeToModify = result.value
            NarrationTakeModifier.modifyAudioData(result.value, chapterRepresentation.getAudioFileReader(), activeVerses)
        }
        result
    }

    suspend fun deleteChapterTake(deleteAudioFile: Boolean = false): SaveResult<Unit> = saveLock.withLock {
        val selected = chapter.audio.getSelectedTake() ?: return@withLock SaveResult.Saved(Unit)

        if (deleteAudioFile) {
            withContext(Dispatchers.IO) { selected.file.delete() }
        }

        logger.info("Deleting chapter take")
        val result = chapter.audio.deleteTake(selected)
        // Save-first: the take being modified is forgotten only once its own deletion is saved.
        if (result is SaveResult.Saved && takeToModify?.id == selected.id) takeToModify = null
        result
    }

    fun scrollAudio(delta: Int) {
        chapterReaderConnection.seek(delta.toLong())
    }

    /**
     * Seeks the player and chapterReaderConnection to a relative chapter location or relative verse location, and
     * allows the caller to specify when to unlock from all verses before seeking to the specified location.
     */
    fun seek(location: Int, unlockFromVerse: Boolean = false) {
        if (unlockFromVerse) {
            lockToVerse(null)
        }
        player.seek(location)
        chapterReaderConnection.seek(location.toLong())
    }

    /**
     * Gets the duration of the relative chapter space in frames
     */
    fun getDurationInFrames(): Int {
        return chapterRepresentation.totalFrames
    }

    fun getTotalFrames(): Int {
        return chapterReaderConnection.totalFrames + uncommittedRecordedFrames.get()
    }

    private fun getFrameInChapter(): Int {
        // While recording, the async sink-worker player position is unreliable (we're not playing);
        // use the deterministic anchor captured at record start (recording always unlocks first, so
        // the anchor is already in relative-chapter space).
        if (isRecording.get()) {
            return recordingAnchorFrame
        }
        return if (lockedVerseIndex != null) {
            chapterReaderConnection
                .frameInVerseToFrameInChapter(player.getLocationInFrames(), lockedVerseIndex!!)
        } else {
            player.getLocationInFrames()
        }
    }

    fun getLocationInFrames(): Int {
        val chapterLocation = getFrameInChapter()
        return chapterLocation + uncommittedRecordedFrames.get()
    }

    /**
     * How far the recording has run on since the last mic packet was counted, at most [maxFrames].
     *
     * The recorded-frame count only moves when a packet arrives, so a view that follows it moves in
     * packet-sized steps, and one drawn at a different rate from the packets gets one step on some
     * frames and two on others. Adding this to [getTotalFrames] / [getLocationInFrames] gives a write
     * head that advances with time in between. The cap is what keeps it honest: pass the size of one
     * packet, and the head can never be drawn further ahead than audio that is already on its way.
     *
     * For drawing only — nothing is recorded at the frames this adds until the packet lands.
     */
    fun framesRecordedSinceLastPacket(maxFrames: Int): Int {
        if (!isRecording.get()) return 0
        val elapsedNanos = System.nanoTime() - lastRecordedPacketNanos
        val frames = elapsedNanos * DEFAULT_SAMPLE_RATE / 1_000_000_000L
        return frames.coerceIn(0L, maxFrames.toLong()).toInt()
    }

    fun close() {
        // A take still being recorded ends here, as Save ends it. Left open, its verse stayed placed
        // with no end: the take was lost, and a re-record had already dropped the verse's old audio.
        if (isRecording.get()) {
            writer?.pause()
            flushRecording()
            // The index isn't used: this finalizes the history's last action, the open take.
            chapterRepresentation.finalizeVerse(0, history)
            // Before the reader is closed and the scratch file trimmed below.
            NarrationTakeModifier.modifyAudioDataNow(
                takeToModify,
                chapterRepresentation.getAudioFileReader(),
                activeVerses
            )
        }
        scope.cancel()
        chapterRepresentation.activeVersesListener = null
        player.stop()
        player.close()
        recorder.stop()
        chapterRepresentation.closeConnections()

        if (history.hasRedo() || history.hasUndo()) {
            chapterRepresentation.trim()
        }
        history.clear()
    }

    fun seekToPrevious() {
        player.pause()
        val loc = getFrameInChapter()
        lockToVerse(null)
        val seekLoc = activeVerses.lastOrNull() { it.location < loc }
        seekLoc?.let {
            logger.info("Seeking to previous: ${it.formattedLabel}")
            seek(it.location)
        } ?: run {
            logger.info("Previous marker not found, seeking to 0")
            seek(0)
        }
    }

    fun seekToNext() {
        player.pause()
        val loc = getFrameInChapter()
        lockToVerse(null)

        activeVerses
            .firstOrNull { it.location > loc }
            ?.let {
                logger.info("Seeking to next: ${it.formattedLabel}")
                seek(it.location)
            }
            ?: chapterRepresentation.apply {
                if (activeVerses.isNotEmpty()) {
                    val lastFrame =
                        absoluteFrameToRelativeChapterFrame(activeVerses.last().lastIndex() / frameSizeInBytes)
                    logger.info("Next marker not found, seeking to end of audio; frame: $lastFrame")
                    seek(lastFrame)
                }
            }
    }

    fun findMarkerAtFrame(frame: Int): AudioMarker? {
        val frame =
            chapterRepresentation.relativeChapterFrameToAbsoluteIndex(frame) / chapterRepresentation.frameSizeInBytes
        return chapterRepresentation.findVerse(frame)?.marker
    }
}
