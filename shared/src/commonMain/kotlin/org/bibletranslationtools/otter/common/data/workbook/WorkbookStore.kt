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

    /**
     * Deletes [chapter]'s rows of [type] and their takes' rows in one transaction, then the takes'
     * audio files.
     */
    suspend fun clearChunks(chapter: ChapterId, type: ContentType = ContentType.TEXT)

    /** Adds [rows] to [chapter], linked to their source rows, in one transaction. */
    suspend fun addChunks(chapter: ChapterId, rows: List<Content>)
}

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

/** One chunk layout of a chapter, as storage holds it. */
data class ChapterLayout(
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
