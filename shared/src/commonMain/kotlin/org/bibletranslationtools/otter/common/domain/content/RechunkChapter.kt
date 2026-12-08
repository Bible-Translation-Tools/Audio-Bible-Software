package org.bibletranslationtools.otter.common.domain.content

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.bibletranslationtools.otter.common.api.persistence.ITempFileProvider
import org.bibletranslationtools.otter.common.audio.AudioCue
import org.bibletranslationtools.otter.common.data.audio.ChunkMarker
import org.bibletranslationtools.otter.common.data.audio.VerseMarker
import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.data.workbook.Chapter
import org.bibletranslationtools.otter.common.data.workbook.Chunk
import org.bibletranslationtools.otter.common.data.workbook.DraftId
import org.bibletranslationtools.otter.common.data.workbook.RechunkReceipt
import org.bibletranslationtools.otter.common.data.workbook.SaveResult
import org.bibletranslationtools.otter.common.data.workbook.Workbook
import org.bibletranslationtools.otter.common.domain.audio.OratureAudioFile
import org.bibletranslationtools.otter.common.domain.translation.ChunkAudioUseCase
import org.slf4j.LoggerFactory
import java.io.File

/**
 * Rechunks a chapter, and switches between its layouts for undo and redo.
 *
 * The rows change through the chapter, in one transaction each. The files derived from the active
 * layout (the project's chunk file and the chunk markers in the chapter's source audio copy) are
 * rebuilt from the active layout after every change, never edited in place. A change and its rebuild
 * finish together even if the caller is cancelled, so the files always follow the saved layout. A
 * rebuild that fails leaves the layout saved and is passed to [reportFailure], for the user to see.
 */
class RechunkChapter(
    private val createChunks: CreateChunks,
    private val tempFiles: ITempFileProvider,
    private val reportFailure: suspend (Throwable) -> Unit = {}
) {
    private val logger = LoggerFactory.getLogger(RechunkChapter::class.java)

    /**
     * Makes the layout marked by [cues] in [sourceAudio] (the project's copy of the chapter's source
     * audio) the chapter's active one, keeping the old layout for undo.
     */
    suspend fun rechunk(workbook: Workbook, chapter: Chapter, cues: List<AudioCue>, sourceAudio: File): SaveResult<RechunkReceipt> {
        val rows = createChunks.createUserDefinedChunks(workbook, chapter, cues)
        return withContext(NonCancellable) {
            chapter.rechunk(rows).also {
                if (it is SaveResult.Saved) rebuildDerivedFiles(workbook, chapter, sourceAudio, cues)
            }
        }
    }

    /**
     * Makes layout [to] active again (undo or redo of a rechunk) and rebuilds the derived files, with
     * [cues] as that layout's chunk markers when they are known.
     */
    suspend fun switchDraft(workbook: Workbook, chapter: Chapter, to: DraftId, sourceAudio: File?, cues: List<AudioCue>?): SaveResult<Unit> =
        withContext(NonCancellable) {
            chapter.switchDraft(to).also {
                if (it is SaveResult.Saved) rebuildDerivedFiles(workbook, chapter, sourceAudio, cues)
            }
        }

    /** The chunk markers in [sourceAudio] now: the active layout's, before it changes. */
    suspend fun currentCues(sourceAudio: File): List<AudioCue> = withContext(Dispatchers.IO) {
        if (!sourceAudio.exists()) return@withContext emptyList()
        OratureAudioFile(sourceAudio).getMarker<ChunkMarker>().map { it.toCue() }
    }

    /**
     * Rewrites the chunk file and the source audio's chunk markers from the active layout. [cues] are
     * the layout's markers; without them, each chunk's marker goes where its first verse starts.
     * Runs while the workbook is open, so closing it waits for the files; once it is closed, the
     * project is being reset, deleted or moved, and its files are left alone.
     */
    private suspend fun rebuildDerivedFiles(workbook: Workbook, chapter: Chapter, sourceAudio: File?, cues: List<AudioCue>?) {
        // Read before the workbook's lock: loading the chunks takes the chapter's lock, which is held
        // while saving, so it must not be taken under the workbook's. The change is saved even if
        // they can't be read: it must still return as saved, to be recorded for undo.
        val chunks = try {
            chapter.chunksSuspend().filter { it.contentType == ContentType.TEXT }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error("Could not read chapter ${chapter.sort}'s chunks to rewrite its files", e)
            reportFailure(e)
            return
        }
        var failure: Throwable? = null
        workbook.runWhileOpen { failure = rewriteDerivedFiles(workbook, chapter, chunks, sourceAudio, cues) }
        failure?.let { reportFailure(it) }
    }

    private suspend fun rewriteDerivedFiles(
        workbook: Workbook,
        chapter: Chapter,
        chunks: List<Chunk>,
        sourceAudio: File?,
        cues: List<AudioCue>?
    ): Throwable? =
        withContext(Dispatchers.IO) {
            val chunkFile = runCatching {
                createChunks.writeChunkFile(
                    workbook,
                    chapter.sort,
                    chunks.map {
                        Content(
                            sort = it.sort, labelKey = it.label, start = it.start, end = it.end,
                            text = it.textItem.text, format = "usfm", type = ContentType.TEXT, draftNumber = 2
                        )
                    }
                )
            }.onFailure { logger.error("Could not rewrite the chunk file for chapter ${chapter.sort}", it) }

            val markers = if (sourceAudio != null && sourceAudio.exists()) {
                runCatching {
                    val markers = cues ?: run {
                        val verses = OratureAudioFile(sourceAudio).getMarker<VerseMarker>()
                        chunks.mapNotNull { chunk -> verses.firstOrNull { it.start == chunk.start }?.let { AudioCue(it.location, chunk.title) } }
                    }
                    ChunkAudioUseCase(tempFiles, workbook.projectFilesAccessor).createChunkedSourceAudio(sourceAudio, markers)
                }.onFailure { logger.error("Could not rewrite the chunk markers for chapter ${chapter.sort}", it) }
            } else {
                Result.success(Unit)
            }
            chunkFile.exceptionOrNull() ?: markers.exceptionOrNull()
        }
}
