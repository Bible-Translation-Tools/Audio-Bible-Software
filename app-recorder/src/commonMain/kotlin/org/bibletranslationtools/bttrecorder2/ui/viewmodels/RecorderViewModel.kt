package org.bibletranslationtools.bttrecorder2.ui.viewmodels

import org.bibletranslationtools.otter.common.domain.resourcecontainer.structure.ReferenceAlignment
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import org.bibletranslationtools.otter.common.device.AudioConfig
import org.jetbrains.compose.resources.getString
import org.bibletranslationtools.shared.resources.Res
import org.bibletranslationtools.shared.resources.err_record_device_start
import org.bibletranslationtools.shared.resources.err_record_device_resume
import org.bibletranslationtools.shared.resources.err_save_recording
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext
import org.bibletranslationtools.otter.common.audio.AudioFileFormat
import org.bibletranslationtools.otter.common.data.primitives.MimeType
import org.bibletranslationtools.otter.common.data.workbook.AssociatedAudio
import org.bibletranslationtools.otter.common.data.workbook.Chapter
import org.bibletranslationtools.otter.common.data.workbook.Chunk
import org.bibletranslationtools.otter.common.data.workbook.Take
import org.bibletranslationtools.otter.common.data.workbook.SaveResult
import org.bibletranslationtools.otter.common.data.workbook.Workbook
import org.bibletranslationtools.shared.ui.failureMessage
import org.bibletranslationtools.shared.audio.engine.SourceAudioPlayerController
import org.bibletranslationtools.otter.common.device.AudioPlayerConnectionFactory
import org.bibletranslationtools.otter.common.device.AudioRecorderConnection
import org.bibletranslationtools.otter.common.device.AudioRecorderConnectionFactory
import org.bibletranslationtools.otter.common.device.AudioSpec
import org.bibletranslationtools.otter.common.domain.audio.OratureAudioFile
import org.bibletranslationtools.otter.common.domain.content.Recordable
import org.bibletranslationtools.otter.common.domain.content.WorkbookFileNamerBuilder
import org.bibletranslationtools.otter.common.recorder.ActiveRecordingRenderer
import org.bibletranslationtools.otter.common.recorder.RecordingTimer
import org.bibletranslationtools.otter.common.recorder.WavFileWriter
import org.bibletranslationtools.bttrecorder2.services.UnitTarget
import org.bibletranslationtools.bttrecorder2.services.UnitTargetLoader
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate

class RecorderViewModel(
    private val unitTargetLoader: UnitTargetLoader,
    private val audioRecorderFactory: AudioRecorderConnectionFactory,
    audioPlayerFactory: AudioPlayerConnectionFactory,
    referenceAlignment: ReferenceAlignment,
    /** The format to capture at. See [AudioConfig.spec] — this is the one place it is decided. */
    private val audioConfig: AudioConfig = AudioConfig()
) : ViewModel() {

    private val sourceAudioController = SourceAudioPlayerController(
        factory = audioPlayerFactory,
        scope = viewModelScope,
        referenceAlignment = referenceAlignment
    )

    /**
     * This screen's claim on the microphone.
     *
     * Goes through a connection rather than [AudioRecorderConnectionFactory.getRecorderWorker] so the
     * hardware has one owner across both apps: the factory arbitrates by id, and this screen's teardown
     * can no longer release a microphone that the playback page's insert has already taken over — the
     * two overlap for the length of a navigation transition.
     */
    private val recorder = AudioRecorderConnection(
        id = RECORDER_ID,
        factory = audioRecorderFactory,
        scope = viewModelScope
    )

    val sourceAudioState: StateFlow<SourceAudioPlayerController.UiState> = sourceAudioController.uiState
    enum class RecordingUiState {
        Idle,
        Recording,
        Paused,
        Review
    }

    data class TargetUiState(
        val sourceLabel: String = "",
        val bookLabel: String = "",
        val chapterValue: String = "",
        val unitValue: String = "",
        val title: String = "",
        val subtitle: String = "",
        val canGoPreviousChapter: Boolean = false,
        val canGoNextChapter: Boolean = false,
        val canGoPreviousUnit: Boolean = false,
        val canGoNextUnit: Boolean = false
    )

    private var workbook: Workbook? = null
    private var targets: List<UnitTarget> = emptyList()
    private var currentTargetIndex = -1

    private var associatedAudio: AssociatedAudio? = null

    /**
     * The format to capture in, and to write the WAV header with.
     *
     * Normally [AudioConfig.spec]. But a re-record replaces an existing take, and the replacement has to
     * be in that take's format: the two are read back through the same reader, and a take recorded at a
     * different rate plays at the wrong speed while its waveform and marker frames land in the wrong
     * places. So an existing take wins over the configured default.
     *
     * The mic and the WAV header must agree, which is the other half of this. They previously could not:
     * the mic opened at the configured spec while the header was hardcoded to 1/44100/16, so any change
     * to the default would have written files whose header said one thing and whose samples were another
     * — silent corruption, since nothing downstream can tell.
     */
    @Volatile
    private var captureSpec: AudioSpec = audioConfig.spec

    private var wavFileWriter: WavFileWriter? = null
    private var currentTempAudioFile: File? = null
    private var recorderJob: Job? = null
    private var timerTickerJob: Job? = null
    private var volumeTickerJob: Job? = null
    private var takeStreamJob: Job? = null

    private val timer = RecordingTimer()
    private var hasRecordedAudio = false
    private var recorderInitialized = false

    private val _recordingState = MutableStateFlow(RecordingUiState.Idle)
    val recordingState: StateFlow<RecordingUiState> = _recordingState.asStateFlow()

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _timerText = MutableStateFlow("00:00:00")
    val timerText: StateFlow<String> = _timerText.asStateFlow()

    private val _volumeLevel = MutableStateFlow(0f)
    val volumeLevel: StateFlow<Float> = _volumeLevel.asStateFlow()

    private val _audioError = MutableStateFlow<String?>(null)
    val audioError: StateFlow<String?> = _audioError.asStateFlow()

    private val _waveformRenderer = MutableStateFlow<ActiveRecordingRenderer?>(null)
    val waveformRenderer: StateFlow<ActiveRecordingRenderer?> = _waveformRenderer.asStateFlow()

    private val _targetUi = MutableStateFlow(TargetUiState())
    val targetUi: StateFlow<TargetUiState> = _targetUi.asStateFlow()

    private val _savedTakeEvents = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val savedTakeEvents: SharedFlow<Int> = _savedTakeEvents.asSharedFlow()

    fun loadTarget(
        sourceId: Int,
        targetId: Int,
        chapterNumber: Int,
        unitNumber: Int?
    ) {
        launchLogged(Dispatchers.IO) {
            val loaded = unitTargetLoader.load(sourceId, targetId, chapterNumber, unitNumber)
                ?: return@launchLogged

            // When the requested target isn't found (e.g. entering from the
            // project-list mic or the home Record button with no specific verse),
            // fall back to the first *verse* rather than the chapter-meta target,
            // matching the original recorder which opened on the first recordable
            // unit. Chapter-level entry (unitNumber == null + matching chapter)
            // still resolves explicitly in the loader, so this only affects no-match.
            val safeInitialIndex = when {
                loaded.requestedIndex >= 0 -> loaded.requestedIndex
                else -> loaded.targets.indexOfFirst { it.chunk != null }.takeIf { it >= 0 } ?: 0
            }

            // Only the load runs on IO. The session state below (the target, and through
            // resetSessionForTarget the temp writer and its file) is changed only on the main thread,
            // where initializeAudio also sets up that writer. Set up here on an IO thread, the two
            // could overlap, leaving the view model with one setup's writer and the other's file: the
            // recording went into a file nothing saved, and the saved take was empty.
            withContext(Dispatchers.Main) {
                workbook = loaded.workbook
                targets = loaded.targets
                switchToTarget(safeInitialIndex, force = true)
            }
        }
    }

    fun goPreviousTarget() {
        val previousIndex = currentTargetIndex - 1
        if (canNavigateTo(previousIndex)) {
            switchToTarget(previousIndex)
        }
    }

    fun goNextTarget() {
        val nextIndex = currentTargetIndex + 1
        if (canNavigateTo(nextIndex)) {
            switchToTarget(nextIndex)
        }
    }

    fun goPreviousChapter() {
        if (_recordingState.value != RecordingUiState.Idle) return
        val current = currentTarget() ?: return
        val targetChunkSort = current.chunk?.sort
        val prevChapterSort = targets
            .map { it.chapter.sort }
            .distinct()
            .sorted()
            .lastOrNull { it < current.chapter.sort }
            ?: return

        val nextIndex = targets.indexOfFirst {
            it.chapter.sort == prevChapterSort && (
                if (targetChunkSort == null) it.chunk == null else it.chunk?.sort == targetChunkSort
            )
        }.let { idx ->
            if (idx >= 0) idx else targets.indexOfFirst { it.chapter.sort == prevChapterSort && it.chunk == null }
        }
        if (nextIndex >= 0) switchToTarget(nextIndex)
    }

    fun goNextChapter() {
        if (_recordingState.value != RecordingUiState.Idle) return
        val current = currentTarget() ?: return
        val targetChunkSort = current.chunk?.sort
        val nextChapterSort = targets
            .map { it.chapter.sort }
            .distinct()
            .sorted()
            .firstOrNull { it > current.chapter.sort }
            ?: return

        val nextIndex = targets.indexOfFirst {
            it.chapter.sort == nextChapterSort && (
                if (targetChunkSort == null) it.chunk == null else it.chunk?.sort == targetChunkSort
            )
        }.let { idx ->
            if (idx >= 0) idx else targets.indexOfFirst { it.chapter.sort == nextChapterSort && it.chunk == null }
        }
        if (nextIndex >= 0) switchToTarget(nextIndex)
    }

    fun goPreviousUnit() {
        if (_recordingState.value != RecordingUiState.Idle) return
        val current = currentTarget() ?: return
        val currentChunk = current.chunk ?: return
        val chapterChunkTargets = targets
            .withIndex()
            .filter { it.value.chapter.sort == current.chapter.sort && it.value.chunk != null }
            .sortedBy { it.value.chunk?.sort }
        val currentPos = chapterChunkTargets.indexOfFirst { it.value.chunk?.sort == currentChunk.sort }
        if (currentPos > 0) {
            switchToTarget(chapterChunkTargets[currentPos - 1].index)
        }
    }

    fun goNextUnit() {
        if (_recordingState.value != RecordingUiState.Idle) return
        val current = currentTarget() ?: return
        val currentChunk = current.chunk ?: return
        val chapterChunkTargets = targets
            .withIndex()
            .filter { it.value.chapter.sort == current.chapter.sort && it.value.chunk != null }
            .sortedBy { it.value.chunk?.sort }
        val currentPos = chapterChunkTargets.indexOfFirst { it.value.chunk?.sort == currentChunk.sort }
        if (currentPos >= 0 && currentPos < chapterChunkTargets.lastIndex) {
            switchToTarget(chapterChunkTargets[currentPos + 1].index)
        }
    }

    private fun currentTarget(): UnitTarget? = targets.getOrNull(currentTargetIndex)

    private fun canNavigateTo(index: Int): Boolean {
        return index in targets.indices && _recordingState.value == RecordingUiState.Idle
    }

    private fun switchToTarget(index: Int, force: Boolean = false) {
        if (!force && !canNavigateTo(index)) return

        val wb = workbook ?: return
        val target = targets.getOrNull(index) ?: return
        currentTargetIndex = index

        associatedAudio = target.recordable.audio

        val title = if (target.chunk == null) {
            "Chapter ${target.chapter.label}"
        } else {
            "Unit ${target.chunk.label}"
        }
        val subtitle = "Chapter ${target.chapter.label}"
        val chapterValue = target.chapter.sort.toString()
        val unitValue = (target.chunk?.sort ?: 0).toString()
        val chapterSorts = targets.map { it.chapter.sort }.distinct().sorted()
        val chunkSortsInChapter = targets
            .mapNotNull { if (it.chapter.sort == target.chapter.sort) it.chunk?.sort else null }
            .distinct()
            .sorted()

        _targetUi.value = TargetUiState(
            sourceLabel = wb.source.resourceMetadata.identifier.uppercase(),
            bookLabel = wb.target.label,
            chapterValue = chapterValue,
            unitValue = unitValue,
            title = title,
            subtitle = subtitle,
            canGoPreviousChapter = chapterSorts.any { it < target.chapter.sort } && _recordingState.value == RecordingUiState.Idle,
            canGoNextChapter = chapterSorts.any { it > target.chapter.sort } && _recordingState.value == RecordingUiState.Idle,
            canGoPreviousUnit = target.chunk != null && chunkSortsInChapter.any { it < target.chunk.sort } && _recordingState.value == RecordingUiState.Idle,
            canGoNextUnit = target.chunk != null && chunkSortsInChapter.any { it > target.chunk.sort } && _recordingState.value == RecordingUiState.Idle
        )

        // Before anything opens the mic or the writer: a re-record must match what it replaces.
        captureSpec = audioConfig.spec
        launchLogged(Dispatchers.IO) { captureSpec = specOfExistingTake() ?: audioConfig.spec }

        takeStreamJob?.cancel()
        takeStreamJob = launchLogged {
            associatedAudio?.takesFlow?.collect {
                // No-op: the flow keeps this target's take stream hot and up to date for future numbering.
            }
        }

        // Load source audio for the new target. Done off the IO dispatcher because
        // the accessor reads from disk (and possibly extracts from a Resource Container).
        launchLogged(Dispatchers.IO) {
            sourceAudioController.load(wb, target.chapter, target.chunk)
        }

        resetSessionForTarget()
    }

    /**
     * The format of the take this target already has, or null if it has none (or the file cannot be read,
     * in which case the configured default is the safer answer than a guess).
     *
     * Prefers the selected take, falling back to the most recent, because that is the one a re-record is
     * standing in for. Touches the disk, so callers keep it off the main thread.
     */
    private fun specOfExistingTake(): AudioSpec? {
        val audio = associatedAudio ?: return null
        val take = audio.getSelectedTake()
            ?: audio.getAllTakes().maxByOrNull { it.number }
        val file = take?.file ?: return null
        return runCatching {
            val audioFile = OratureAudioFile(file)
            AudioSpec(
                sampleRate = audioFile.sampleRate,
                bitDepth = audioFile.bitsPerSample,
                channels = audioFile.channels
            )
        }.getOrNull()
    }

    fun toggleSourcePlayback() {
        sourceAudioController.togglePlayPause()
    }

    fun seekSourceToProgress(progress: Float) {
        sourceAudioController.seekToProgress(progress)
    }

    fun initializeAudio(width: Int) {
        val renderer = ActiveRecordingRenderer(
            recorder.getAudioStream(),
            isRecording,
            width,
            10,
            viewModelScope
        )
        _waveformRenderer.value = renderer
        // Start volume monitor BEFORE starting recorder so we don't miss any
        // SharedFlow packets during the brief gap before our subscription registers.
        startVolumeMonitor()

        if (!recorderInitialized) {
            recorderJob = launchLogged(Dispatchers.IO) {
                try {
                    // Keep the recorder running while the screen is visible so the
                    // volume meter shows live mic input even before recording starts.
                    // startAndJoin, not start: a device that will not open has to reach the banner
                    // below rather than vanish into a launched coroutine.
                    recorder.startAndJoin(captureSpec)
                    recorderInitialized = true
                    _audioError.value = null
                } catch (e: Exception) {
                    logFailure("initializing audio", e)
                    _audioError.value = e.message ?: getString(Res.string.err_record_device_start)
                }
            }
        }

        if (currentTempAudioFile == null) {
            setupTempWriter(recorder.getAudioStream())
        }
    }

    private fun setupTempWriter(audioStream: kotlinx.coroutines.flow.Flow<ByteArray>) {
        try {
            wavFileWriter?.close()
            currentTempAudioFile?.delete()

            val tempFile = File.createTempFile("rec_", ".wav")
            currentTempAudioFile = tempFile

            // Explicit format so a valid WAV header is created on first write — and the SAME format the
            // mic was opened with, or the header describes audio the file does not contain.
            val oratureFile = OratureAudioFile(
                tempFile, captureSpec.channels, captureSpec.sampleRate, captureSpec.bitDepth
            )

            wavFileWriter = WavFileWriter(
                oratureAudioFile = oratureFile,
                audioStream = audioStream,
                append = false,
                onComplete = { },
                // Writes every mic packet to disk, so it runs on IO rather than the UI thread. Still
                // viewModelScope's job, so it ends with the screen.
                scope = viewModelScope + Dispatchers.IO
            )
            wavFileWriter?.listen()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun startRecording() {
        if (associatedAudio == null || _recordingState.value == RecordingUiState.Review) return
        // Flip UI to Recording immediately so Stop is available even while the
        // recorder worker starts on a background dispatcher.
        _isRecording.value = true
        _recordingState.value = RecordingUiState.Recording
        hasRecordedAudio = true
        timer.start()
        startTimerTicker()
        updateNavigationAvailability()
        wavFileWriter?.start()
        launchLogged(Dispatchers.IO) {
            try {
                recorder.startAndJoin(captureSpec)
                withContext(Dispatchers.Main) {
                    _audioError.value = null
                }
            } catch (e: Exception) {
                logFailure("starting the recording", e)
                wavFileWriter?.pause()
                withContext(Dispatchers.Main) {
                    _isRecording.value = false
                    _recordingState.value = RecordingUiState.Idle
                    timer.pause()
                    stopTimerTicker()
                    updateNavigationAvailability()
                    _audioError.value = e.message ?: getString(Res.string.err_record_device_start)
                }
            }
        }
    }

    fun pauseRecording() {
        if (_recordingState.value != RecordingUiState.Recording) return
        // Don't pause the recorder itself — keep mic live so the volume meter
        // still reflects what the user would be recording. Only pause the writer.
        _isRecording.value = false
        _recordingState.value = RecordingUiState.Paused
        wavFileWriter?.pause()
        timer.pause()
        updateNavigationAvailability()
    }

    fun resumeRecording() {
        if (_recordingState.value != RecordingUiState.Paused) return
        wavFileWriter?.start()
        launchLogged(Dispatchers.IO) {
            try {
                recorder.startAndJoin(captureSpec)
                withContext(Dispatchers.Main) {
                    _isRecording.value = true
                    _recordingState.value = RecordingUiState.Recording
                    timer.start()
                    startTimerTicker()
                    updateNavigationAvailability()
                    _audioError.value = null
                }
            } catch (e: Exception) {
                logFailure("resuming the recording", e)
                wavFileWriter?.pause()
                withContext(Dispatchers.Main) {
                    _audioError.value = e.message ?: getString(Res.string.err_record_device_resume)
                }
            }
        }
    }

    fun stopRecording() {
        if (_recordingState.value != RecordingUiState.Recording && _recordingState.value != RecordingUiState.Paused) return
        _isRecording.value = false
        // Enter the transient "committing" state (Review) and immediately persist
        // the take, then navigate to Playback for review/edit. This mirrors the
        // original recorder: Stop writes + commits the take, and the *Playback*
        // screen is the single review/edit step — there is no separate in-recorder
        // Save/Cancel gate.
        _recordingState.value = RecordingUiState.Review
        wavFileWriter?.pause()
        timer.pause()
        stopTimerTicker()
        updateNavigationAvailability()
        saveRecording()
    }

    fun saveRecording() {
        if (_recordingState.value != RecordingUiState.Review || !hasRecordedAudio) return
        val sessionFile = currentTempAudioFile ?: return
        val audio = associatedAudio ?: return
        val wb = workbook ?: return
        val target = currentTarget() ?: return

        launchLogged(Dispatchers.IO) {
            try {
                // Built here rather than on navigation: naming reads the chapter and chunk counts.
                val namer = WorkbookFileNamerBuilder.createFileNamer(
                    workbook = wb,
                    chapter = target.chapter,
                    chunk = target.chunk,
                    recordable = target.recordable,
                    rcSlug = wb.sourceMetadataSlug
                )
                val dir = wb.projectFilesAccessor.getChapterAudioDir(wb, target.chapter)
                // Finalize WAV header before copying. Without this, saved takes can report 0 duration.
                wavFileWriter?.pause()
                wavFileWriter?.closeAndJoin()

                if (sessionFrames(sessionFile) <= 0) {
                    // Nothing was recorded, so there is no take to save: a take here would be a row
                    // pointing at silence, and would use up a take number. Stay on this screen so the
                    // user can record again.
                    logFailure(
                        "saving the recording",
                        IllegalStateException("${sessionFile.name} holds no audio")
                    )
                    withContext(Dispatchers.Main) {
                        _audioError.value = getString(Res.string.err_save_recording)
                        resetSessionForTarget()
                    }
                    return@launchLogged
                }

                val newTakeNumber = audio.getNewTakeNumber()
                val filename = namer.generateName(newTakeNumber, AudioFileFormat.WAV)
                val takeFile = File(dir, filename)
                val newTake = Take(
                    name = takeFile.name,
                    file = takeFile,
                    number = newTakeNumber,
                    format = MimeType.WAV,
                    createdTimestamp = LocalDate.now()
                )

                val stagedTakeFile = File(dir, "${filename}.staging.wav")
                runCatching { stagedTakeFile.delete() }
                sessionFile.copyTo(stagedTakeFile, overwrite = true)
                val stagedFrames = runCatching { OratureAudioFile(stagedTakeFile).totalFrames }.getOrDefault(0)
                if (stagedFrames <= 0) {
                    runCatching { stagedTakeFile.delete() }
                    throw IllegalStateException("Saved recording is invalid.")
                }
                commitStagedTake(stagedTakeFile, takeFile)

                withContext(Dispatchers.Main) {
                    val result = audio.insertTake(newTake)
                    if (result is SaveResult.Saved) {
                        _savedTakeEvents.tryEmit(newTake.number)
                    } else {
                        // A take that was not saved has no row, so its file goes rather than
                        // lingering as a take.
                        withContext(Dispatchers.IO) { runCatching { takeFile.delete() } }
                        _audioError.value = result.failureMessage() ?: getString(Res.string.err_save_recording)
                    }
                    resetSessionForTarget()
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    _audioError.value = e.message ?: getString(Res.string.err_save_recording)
                    // Don't leave the recorder stuck in the committing state; reset
                    // to a fresh idle session so the user can re-record.
                    resetSessionForTarget()
                }
            }
        }
    }

    /**
     * The frames the closed session file holds; 0 means nothing was recorded.
     *
     * If the writer's close failed before it finalized the header, the audio is in the file but the
     * header says there is none. That audio is recovered first, and recovery has to come before the
     * file is read at all (see [OratureAudioFile.recoverUnfinishedWrite]).
     *
     * This replaced a step that padded an empty file with one silent sample so the save would pass.
     * That turned "nothing was recorded" into an empty take, and on a file whose header was never
     * finalized it was worse: appending truncated the file to the length its header claimed, which
     * deleted the audio it then reported as missing.
     */
    private fun sessionFrames(sessionFile: File): Int {
        val recovered = runCatching { OratureAudioFile.recoverUnfinishedWrite(sessionFile) }
            .getOrDefault(0)
        if (recovered > 0) {
            logFailure(
                "finalizing the recording's header",
                IllegalStateException("recovered $recovered frames from ${sessionFile.name}")
            )
        }
        return runCatching { OratureAudioFile(sessionFile).totalFrames }.getOrDefault(0)
    }

    private fun commitStagedTake(stagedTakeFile: File, takeFile: File) {
        takeFile.parentFile?.mkdirs()
        runCatching {
            Files.move(
                stagedTakeFile.toPath(),
                takeFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        }.onFailure {
            stagedTakeFile.copyTo(takeFile, overwrite = true)
            runCatching { stagedTakeFile.delete() }
        }

        val committedFrames = runCatching { OratureAudioFile(takeFile).totalFrames }.getOrDefault(0)
        if (committedFrames <= 0) {
            runCatching { takeFile.delete() }
            throw IllegalStateException("Saved recording is invalid.")
        }
    }

    fun cancelRecording() {
        resetSessionForTarget()
    }

    private fun resetSessionForTarget() {
        _isRecording.value = false
        _recordingState.value = RecordingUiState.Idle
        hasRecordedAudio = false
        stopTimerTicker()
        timer.pause()
        timer.reset()
        _timerText.value = "00:00:00"
        _volumeLevel.value = 0f

        wavFileWriter?.pause()
        setupTempWriter(recorder.getAudioStream())
        _waveformRenderer.value?.clearData()
        updateNavigationAvailability()
    }

    private fun startTimerTicker() {
        if (timerTickerJob?.isActive == true) return
        timerTickerJob = launchLogged {
            while (_recordingState.value == RecordingUiState.Recording) {
                _timerText.value = formatElapsed(timer.timeElapsed)
                delay(100)
            }
        }
    }

    private fun stopTimerTicker() {
        timerTickerJob?.cancel()
        timerTickerJob = null
        _timerText.value = formatElapsed(timer.timeElapsed)
    }

    private fun startVolumeMonitor() {
        if (volumeTickerJob?.isActive == true) return
        // Read raw audio bytes from the SharedFlow and compute peak amplitude per packet.
        // SharedFlow allows multiple collectors, so this runs alongside the renderer and writer.
        volumeTickerJob = launchLogged(Dispatchers.IO) {
            try {
                recorder.getAudioStream().collect { bytes ->
                    var peak = 0
                    var i = 0
                    while (i + 1 < bytes.size) {
                        // 16-bit little-endian signed PCM
                        val low = bytes[i].toInt() and 0xFF
                        val high = bytes[i + 1].toInt()
                        val sample = (high shl 8) or low
                        val a = if (sample < 0) -sample else sample
                        if (a > peak) peak = a
                        i += 2
                    }
                    _volumeLevel.value = (peak / 32768f).coerceIn(0f, 1f)
                }
            } catch (_: Exception) {
                // ignore collector errors; cleanup() will cancel the job
            }
        }
    }

    private fun formatElapsed(ms: Long): String {
        return String.format(
            "%02d:%02d:%02d",
            ms / 3600000,
            (ms / 60000) % 60,
            (ms / 1000) % 60
        )
    }

    private fun updateNavigationAvailability() {
        val state = _targetUi.value
        val canNavigate = _recordingState.value == RecordingUiState.Idle
        val current = currentTarget()
        val currentChapterSort = current?.chapter?.sort
        val currentChunkSort = current?.chunk?.sort
        val chapterSorts = targets.map { it.chapter.sort }.distinct().sorted()
        val chunkSortsInChapter = targets
            .mapNotNull { if (it.chapter.sort == currentChapterSort) it.chunk?.sort else null }
            .distinct()
            .sorted()

        _targetUi.value = state.copy(
            canGoPreviousChapter = canNavigate && currentChapterSort != null && chapterSorts.any { it < currentChapterSort },
            canGoNextChapter = canNavigate && currentChapterSort != null && chapterSorts.any { it > currentChapterSort },
            canGoPreviousUnit = canNavigate && currentChunkSort != null && chunkSortsInChapter.any { it < currentChunkSort },
            canGoNextUnit = canNavigate && currentChunkSort != null && chunkSortsInChapter.any { it > currentChunkSort }
        )
    }

    fun cleanup() {
        _waveformRenderer.value?.close()
        _waveformRenderer.value = null
        wavFileWriter?.close()
        takeStreamJob?.cancel()
        stopTimerTicker()
        volumeTickerJob?.cancel()
        recorderJob?.cancel()
        sourceAudioController.release()
        // Runs from `onDispose`, with the ViewModel cleared moments later — so the release must not be
        // launched on viewModelScope, where it was cancelled part-way through and left the capture line
        // open for Windows to refuse on the next visit. The connection's stop() owns that: released on a
        // scope that outlives this screen, and skipped entirely if another connection already took the
        // microphone over.
        recorder.stop()
        currentTempAudioFile?.delete()
        recorderInitialized = false
    }

    private companion object {
        /** This screen's connection id. Distinct from `InsertRecorder`'s, which competes for the mic. */
        const val RECORDER_ID = 80_010
    }
}
