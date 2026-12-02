package org.bibletranslationtools.otter.common.domain.content

import org.bibletranslationtools.otter.common.audio.AudioCue
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.data.workbook.Chapter
import org.bibletranslationtools.otter.common.data.workbook.DraftId
import org.bibletranslationtools.otter.common.data.workbook.RechunkReceipt
import org.bibletranslationtools.otter.common.data.workbook.SaveResult
import org.bibletranslationtools.otter.common.data.workbook.Workbook
import org.bibletranslationtools.otter.common.domain.model.UndoableChange
import java.io.File

/**
 * A rechunk, as an entry in the chapter's undo history. Undo makes the previous layout active again
 * with its takes; redo makes the new one active. Neither deletes anything: the layout that is not
 * active is deleted when the rechunk sticks, which is when the user leaves the chapter.
 */
class RechunkAction(
    private val rechunk: RechunkChapter,
    private val workbook: Workbook,
    private val chapter: Chapter,
    private val cues: List<AudioCue>,
    private val sourceAudio: File
) : UndoableChange {

    /** The two layouts, once [execute] has saved the rechunk. */
    var receipt: RechunkReceipt? = null
        private set

    // Whether the new layout is the active one: after execute and redo, not after undo.
    private var applied = false

    override suspend fun execute(): SaveResult<Unit> =
        when (val result = rechunk.rechunk(workbook, chapter, cues, sourceAudio)) {
            is SaveResult.Saved -> { receipt = result.value; applied = true; SaveResult.Saved(Unit) }
            is SaveResult.Failed -> result
            is SaveResult.Rejected -> result
        }

    override suspend fun undo(): SaveResult<Unit> =
        receipt?.let { switchTo(it.previous, applied = false) } ?: SaveResult.Saved(Unit)

    override suspend fun redo(): SaveResult<Unit> =
        receipt?.let { switchTo(it.next, applied = true) } ?: SaveResult.Saved(Unit)

    private suspend fun switchTo(draft: DraftId, applied: Boolean): SaveResult<Unit> =
        rechunk.switchDraft(workbook, chapter, draft, sourceAudio).also {
            if (it is SaveResult.Saved) this.applied = applied
        }

    /**
     * How many recordings were made into the new layout since the rechunk. Undoing moves them into
     * an inactive layout, and leaving the chapter then deletes them, so the screen should warn first.
     */
    suspend fun recordingsAtRisk(): Int {
        if (!applied) return 0
        return chapter.chunksSuspend()
            .filter { it.contentType == ContentType.TEXT }
            .sumOf { chunk -> chunk.audio.getAllTakes().count { !it.isDeleted() } }
    }
}
