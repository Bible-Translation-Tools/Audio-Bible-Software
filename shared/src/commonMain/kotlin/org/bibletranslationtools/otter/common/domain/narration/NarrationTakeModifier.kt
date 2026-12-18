package org.bibletranslationtools.otter.common.domain.narration

import org.bibletranslationtools.otter.common.utils.UnhandledErrors
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.device.AudioFileReader
import org.bibletranslationtools.otter.common.data.audio.AudioMarker
import org.bibletranslationtools.otter.common.data.workbook.Take
import org.bibletranslationtools.otter.common.domain.audio.AudioBouncer
import org.bibletranslationtools.otter.common.domain.audio.WriteTakeMarkers
import java.io.File


enum class TaskRunnerStatus {
    MODIFYING_AUDIO,
    MODIFYING_METADATA,
    IDLE
}


// Manages audio and metadata modifications for chapter takes by fully executing the most relevant modification
internal object NarrationTakeModifier {

    private val logger = LoggerFactory.getLogger(NarrationTakeModifier::class.java)

    private val audioBouncer = AudioBouncer()
    private val writeTakeMarkers = WriteTakeMarkers()

    /**
     * Where the bounces and marker writes run. Nothing waits for them. A failure goes to
     * [UnhandledErrors], as their bare Rx subscribe() sent it to Rx's global handler, and leaves the
     * status where it was.
     */
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
            UnhandledErrors.report(e)
        }
    )

    private var currentAudioBounceTask: Job? = null

    private var currentMarkerUpdateTask: Job? = null

    // The most recent marker update, waiting for the bounce in progress to finish before it runs
    private var waitingMarkerUpdate: Pair<File, List<AudioMarker>>? = null

    private val statusUpdates = MutableSharedFlow<TaskRunnerStatus>(
        extraBufferCapacity = STATUS_BUFFER,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    /**
     * Each status change, as it happens. Like the published Observable it was, it holds no current
     * value: a collector sees only the changes made after it starts. Nothing collects it today; kept
     * for the screens still being ported.
     */
    val status: SharedFlow<TaskRunnerStatus> = statusUpdates.asSharedFlow()

    private var isBouncingAudio = false

    /**
     * Called when we need to update chapter take audio.
     *
     * Immediately cancels any ongoing audio modifications and metadata modifications.
     *
     * @param take the take to modify
     * @param reader the reader to retrieve new audio data
     * @param markers the markers that correspond to the new audio data
     */
    @Synchronized
    fun modifyAudioData(take: Take?, reader: AudioFileReader, markers: List<AudioMarker>) {

        if (take == null) {
            // Cancels any previous modify audio requests, but does not bounce audio since no take was given
            cancelMarkerUpdateTask()
            cancelPreviousAudioBounceTask()
            updateStatus(TaskRunnerStatus.IDLE)
            return
        }

        val takeFile = take.file

        updateStatus(TaskRunnerStatus.MODIFYING_AUDIO)

        // Prevents waiting marker update task from executing after ongoing audio bounce tasks are canceled.
        cancelMarkerUpdateTask()

        cancelPreviousAudioBounceTask()
        currentAudioBounceTask = bounceAudioTask(takeFile, reader, markers)
    }

    /**
     * [modifyAudioData], waiting for the bounce it starts: it returns when that bounce finishes, fails
     * or is cancelled by a later audio change. A failure still goes to [UnhandledErrors],
     * not to the caller. Returns at once if there is no take. Cancelling the caller leaves the bounce
     * running, as disposing the Completable it was did. Not called by either app today; kept for the
     * screens still being ported.
     *
     * @param take the take to modify
     * @param reader the reader to retrieve new audio data
     * @param markers the markers that correspond to the new audio data
     */
    suspend fun modifyAudioDataTask(take: Take?, reader: AudioFileReader, markers: List<AudioMarker>) {
        if (take == null) {
            logger.info("Tried to modify audio data without an existing take")
            return
        }

        val bounce = synchronized(this) {
            updateStatus(TaskRunnerStatus.MODIFYING_AUDIO)

            // Prevents waiting marker update task from executing after ongoing audio bounce tasks are canceled.
            cancelMarkerUpdateTask()

            cancelPreviousAudioBounceTask()

            bounceAudioTask(take.file, reader, markers).also { currentAudioBounceTask = it }
        }
        bounce.join()
    }

    /**
     * [modifyAudioData] on the caller's thread: returns once the take is written. For a caller about
     * to close [reader]'s source, which a background bounce would still be reading.
     */
    fun modifyAudioDataNow(take: Take?, reader: AudioFileReader, markers: List<AudioMarker>) {
        if (take == null) return modifyAudioData(null, reader, markers)
        synchronized(this) {
            cancelMarkerUpdateTask()
            cancelPreviousAudioBounceTask()
            currentAudioBounceTask = null
            updateStatus(TaskRunnerStatus.MODIFYING_AUDIO)
        }
        // Synchronized: waits for the bounce canceled above to let go of the take file.
        audioBouncer.bounceAudio(take.file, reader, markers)
        synchronized(this) { updateStatus(TaskRunnerStatus.IDLE) }
    }

    private fun updateStatus(status: TaskRunnerStatus) {
        isBouncingAudio =
            (status == TaskRunnerStatus.MODIFYING_AUDIO)
        statusUpdates.tryEmit(status)
    }

    private fun cancelMarkerUpdateTask() {
        // Drops the waiting marker update before cancelling
        if (waitingMarkerUpdate != null) logger.info("Cancelling stale update markers task")
        waitingMarkerUpdate = null

        // Cancels the current marker update task (if any)
        currentMarkerUpdateTask?.cancel()
        currentMarkerUpdateTask = null
    }

    private fun cancelPreviousAudioBounceTask() {
        if (currentAudioBounceTask != null) {
            audioBouncer.interrupt()
            currentAudioBounceTask?.let { if (it.isActive) logger.info("Canceling audio bounce task") }
            currentAudioBounceTask?.cancel()
        }
    }

    /** Starts the bounce. A cancelled bounce leaves the status alone; the request that cancelled it sets it. */
    private fun bounceAudioTask(
        file: File,
        reader: AudioFileReader,
        markers: List<AudioMarker>
    ): Job = scope.launch {
        runInterruptible { audioBouncer.bounceAudio(file, reader, markers) }

        synchronized(this@NarrationTakeModifier) {
            if (!isActive) return@launch
            val waiting = waitingMarkerUpdate
            if (waiting == null) {
                // Only set status to IDLE when we do not have a waiting update marker task
                updateStatus(TaskRunnerStatus.IDLE)
            } else {
                // Sets status to MODIFYING_METADATA so the waiting update marker task can start executing
                updateStatus(TaskRunnerStatus.MODIFYING_METADATA)
                waitingMarkerUpdate = null
                currentMarkerUpdateTask = updateMarkersTask(waiting.first, waiting.second)
            }
        }
    }


    /**
     * Called when we need to update chapter take audio metadata.
     *
     * This happens for actions that involve chapter take audio metadata (i.e. moving a verse marker).
     *
     * Waits for any ongoing audio modifications to finish, before executing the most recent metadata modification
     *
     * @param take the take to modify
     * @param markers the markers that correspond to the audio data
     */
    @Synchronized
    fun modifyMetadata(take: Take?, markers: List<AudioMarker>) {

        if (take == null) return

        val takeFile = take.file

        if (isBouncingAudio) {
            if (waitingMarkerUpdate != null) logger.info("Cancelling stale update markers task")
            currentMarkerUpdateTask?.cancel()
            waitingMarkerUpdate = takeFile to markers
        } else {
            updateStatus(TaskRunnerStatus.MODIFYING_METADATA)

            // Cancels the current marker update task (if any) since it now contains outdated markers
            currentMarkerUpdateTask?.cancel()

            currentMarkerUpdateTask = updateMarkersTask(takeFile, markers)
        }

    }


    private fun updateMarkersTask(file: File, markers: List<AudioMarker>): Job = scope.launch {
        logger.info("Started updating markers")

        runInterruptible {
            // NARRATION_CUE_TYPES, not every type: this must leave any CHUNK and LICENSE
            // cues on the file alone, which is what the local clearNarrationMarkers() here
            // used to guarantee.
            writeTakeMarkers.execute(file, markers, WriteTakeMarkers.NARRATION_CUE_TYPES)
        }

        // Checked under the lock the cancelling requests take, so a cancelled write can't mark a
        // bounce that has since started as finished.
        synchronized(this@NarrationTakeModifier) {
            if (!isActive) return@launch
            logger.info("Finished updating markers")
            // Emits IDLE because this is only reached if no new update marker or bounce audio tasks are received
            updateStatus(TaskRunnerStatus.IDLE)
        }
    }
}

/** Status changes a slow collector of [NarrationTakeModifier.status] can fall behind by before the oldest are dropped. */
private const val STATUS_BUFFER = 64
