package org.bibletranslationtools.otter.common.data.workbook

import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import java.time.LocalDate

/**
 * What the workbook needs from storage: the one port between the workbook's nodes and the database
 * and project files. The nodes call it from their own methods, so saving stays automatic for the code
 * that uses the workbook, and the node changes its in-memory state only after a call here returns.
 *
 * Every write is one transaction. A write that fails throws, and the node turns that into a
 * [SaveResult.Failed].
 *
 * Implemented in `persistence/` over SQLite and the project's files.
 */
interface WorkbookStore {

    /** The takes of [owner], deleted ones included, and which one is selected. */
    suspend fun loadAudio(owner: ElementId): AudioState

    /** The rows of [chapter]'s current chunk layout, each with its takes. */
    suspend fun loadChunks(chapter: ChapterId): ChapterLayout

    /** Saves [take] as [owner]'s and selects it, in one transaction. */
    suspend fun addTake(owner: ElementId, take: Take): Take

    /**
     * Sets [owner]'s selected take; null clears it. Like every take change below, throws if [take]
     * is not one of [owner]'s stored takes: a stale element must not write another row's take.
     */
    suspend fun setSelected(owner: ElementId, take: TakeId?)

    /**
     * Marks [owner]'s [take] deleted [on] that date, and clears [owner]'s selection in the same
     * transaction when [clearSelection] is set and the take was selected there.
     */
    suspend fun markDeleted(owner: ElementId, take: TakeId, on: LocalDate, clearSelection: Boolean)

    /** Undoes [markDeleted]. */
    suspend fun restore(owner: ElementId, take: TakeId)

    /** Sets [owner]'s [take]'s checking status and the checksum it was given for. */
    suspend fun setChecking(owner: ElementId, take: TakeId, checking: TakeCheckingState)

    /** Adds [rows] to [chapter]'s active chunk layout, linked to their source rows, in one transaction. */
    suspend fun addChunks(chapter: ChapterId, rows: List<Content>)

    /**
     * Adds [rows] as a new chunk layout (draft) of [chapter], linked to their source rows, and makes it
     * the active one, in one transaction. The previous layout's rows and takes are kept, inactive, so
     * the rechunk can be undone with [switchDraft].
     */
    suspend fun rechunk(chapter: ChapterId, rows: List<Content>): RechunkReceipt

    /** Makes [to] the active chunk layout of [chapter]; nothing is deleted. */
    suspend fun switchDraft(chapter: ChapterId, to: DraftId)

    /**
     * Marks the takes of every chunk layout of [chapter] but the active one deleted [on] that date,
     * in one transaction, deleting nothing: what makes a rechunk stick while the app runs. The takes
     * then leave backups like any deleted take, and [deleteInactiveDrafts] removes the layouts, rows
     * and files at the next startup.
     */
    suspend fun retireInactiveDrafts(chapter: ChapterId, on: LocalDate)

    /**
     * Deletes every chunk layout of [chapter] except the active one: their rows and their takes' rows
     * in one transaction, then the takes' audio files. The chapter then has one layout again. Run at
     * startup, when no workbook is open.
     */
    suspend fun deleteInactiveDrafts(chapter: ChapterId)

    /** Chapters that may have inactive chunk layouts, for the clean-up at startup. */
    suspend fun chaptersWithDrafts(): List<ChapterId>
}

/** The layouts before and after a rechunk: what undo and redo switch between. */
data class RechunkReceipt(val previous: DraftId, val next: DraftId)

/** An element's takes and its selection, as one value: the two must always agree. */
data class AudioState(
    val takes: List<Take> = emptyList(),
    val selected: TakeId? = null
) {
    /** The selected take, if it is in [takes]. */
    val selectedTake: Take? get() = selected?.let { id -> takes.firstOrNull { it.id == id } }

    companion object {
        val EMPTY = AudioState()
    }
}

/**
 * One chunk layout of a chapter, as storage holds it. [draft] is the active layout's draft, or null
 * while the chapter has only one layout, all of it current.
 */
data class ChapterLayout(
    val draft: DraftId?,
    val chunks: List<ChunkRecord>
)

/** A chunk's row and its takes, as storage holds them; the workbook builds a [Chunk] from it. */
data class ChunkRecord(
    val id: ChunkId,
    val sort: Int,
    val label: String,
    val start: Int,
    val end: Int,
    val bridged: Boolean,
    val draftNumber: Int,
    val contentType: ContentType,
    val textItem: TextItem,
    val audio: AudioState
)
