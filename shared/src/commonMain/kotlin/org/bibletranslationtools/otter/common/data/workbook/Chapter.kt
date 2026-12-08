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
package org.bibletranslationtools.otter.common.data.workbook

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.data.primitives.MimeType
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.domain.content.Recordable
import org.bibletranslationtools.otter.common.domain.model.UndoableChange
import org.bibletranslationtools.otter.common.domain.model.UndoableChangeHistory
import org.bibletranslationtools.otter.common.utils.withLockNonCancellable
import org.slf4j.LoggerFactory

class Chapter(
    override val sort: Int,
    override val title: String,
    override val label: String,
    override val audio: AssociatedAudio,
    override val resources: List<ResourceGroup>,
    override val subtreeResources: List<ResourceMetadata>,
    private val loadChunks: suspend () -> List<Chunk>,
    private val addChunk: suspend (List<Content>) -> SaveResult<Unit>,
    private val addDraft: suspend (List<Content>) -> SaveResult<RechunkReceipt>,
    private val activateDraft: suspend (DraftId) -> SaveResult<Unit>,
    private val retireInactiveDrafts: suspend () -> SaveResult<Unit>,
    val id: ChapterId
) : BookElement, BookElementContainer, Recordable {

    override val contentType: ContentType = ContentType.META

    /** The chunks, read the first time they are asked for; [loaded] says whether they have been. */
    private val loadedChunks = MutableStateFlow<List<Chunk>>(emptyList())

    @Volatile
    private var loaded = false

    private val logger = LoggerFactory.getLogger(Chapter::class.java)

    /** Serializes loading and changing the chunks: a save and the update after it run together. */
    private val lock = Mutex()

    val observableFlowChunks: Flow<List<Chunk>> = flow {
        chunksSuspend()
        emitAll(loadedChunks)
    }
    val chunksSuspend: suspend () -> List<Chunk> = {
        if (!loaded) {
            lock.withLock {
                if (!loaded) {
                    loadedChunks.value = loadChunks()
                    loaded = true
                }
            }
        }
        loadedChunks.value
    }

    override val childrenFlow: Flow<BookElement> = flow { chunksSuspend().forEach { emit(it) } }

    suspend fun chunkCount(): Int = chunksSuspend().count { it.contentType == ContentType.TEXT }

    var text: String = ""

    /** Adds [chunks] as the chapter's chunks; the chunks in memory change only when they were saved. */
    suspend fun addChunkSuspend(chunks: List<Content>): SaveResult<Unit> = lock.withLockNonCancellable {
        addChunk(chunks).also { reloadIfSaved(it) }
    }

    /**
     * Replaces the chapter's chunks with [rows], as a new layout, in one transaction. The previous
     * layout and its takes are kept, inactive, so this can be undone with [switchDraft] until
     * [settle] runs. Chunks of the previous layout are retired. Memory changes only when it was saved.
     */
    suspend fun rechunk(rows: List<Content>): SaveResult<RechunkReceipt> = lock.withLockNonCancellable {
        addDraft(rows).also { reloadIfSaved(it) }
    }

    /** Makes [to] the active layout: undo and redo of a rechunk. The other layout's chunks are retired. */
    suspend fun switchDraft(to: DraftId): SaveResult<Unit> = lock.withLockNonCancellable {
        activateDraft(to).also { reloadIfSaved(it) }
    }

    /**
     * Shows the chunks [result] saved. The change is saved even if reading them back fails, so it
     * is still returned as saved, and recorded for undo; the chunks are then read again the next
     * time they are asked for, instead of the ones in memory, which the change has retired.
     */
    private suspend fun reloadIfSaved(result: SaveResult<*>) {
        if (result !is SaveResult.Saved) return
        try {
            loadedChunks.value = loadChunks()
            loaded = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loaded = false
            logger.error("Chapter $sort's chunks were saved but could not be read back", e)
        }
    }

    // The chapter's undo history of rechunks, made and undone from the Chunking step: a rechunk stays
    // undoable while the user moves between the chapter's steps. Recording steps keep their own
    // per-chunk histories. Its own lock: a change saves through the chunks' lock and the workbook's
    // writer, neither of which is reentrant. A change, once started, finishes with its entry even if
    // the caller is cancelled: a rechunk saved without one could not be undone.
    private val historyLock = Mutex()
    private val history = UndoableChangeHistory()
    private val _canUndo = MutableStateFlow(false)
    private val _canRedo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    /** Runs [change] and, once it is saved, adds it to the chapter's undo history. */
    suspend fun execute(change: UndoableChange): SaveResult<Unit> =
        historyLock.withLockNonCancellable { history.execute(change).also { publishHistory() } }

    suspend fun undo(): SaveResult<Unit> = historyLock.withLockNonCancellable { history.undo().also { publishHistory() } }

    suspend fun redo(): SaveResult<Unit> = historyLock.withLockNonCancellable { history.redo().also { publishHistory() } }

    /** The change the next [undo] would undo, if any. */
    fun peekUndo(): UndoableChange? = history.peekUndo()

    /** The change the next [redo] would redo, if any. */
    fun peekRedo(): UndoableChange? = history.peekRedo()

    /**
     * Ends the chapter's undo history and marks the takes of every layout but the active one deleted:
     * what makes a rechunk stick. Nothing is deleted: startup deletes the inactive layouts, with their
     * rows and files. Called when the user leaves the chapter.
     */
    suspend fun settle(): SaveResult<Unit> = historyLock.withLockNonCancellable {
        // The history ends only once the retire is saved: if it was not, the rechunk can still be
        // undone, and the next settle tries again.
        retireInactiveDrafts().also {
            if (it is SaveResult.Saved) {
                history.clear()
                publishHistory()
            }
        }
    }

    private fun publishHistory() {
        _canUndo.value = history.canUndo()
        _canRedo.value = history.canRedo()
    }

    override val textItem
        get() = textItem()

    fun hasSelectedAudio() = audio.getSelectedTake() != null

    fun getSelectedTake() = audio.getSelectedTake()

    private fun textItem(): TextItem {
        return TextItem(text, MimeType.USFM!!)
    }

    private fun verseLabel(start: Int, end: Int): String {
        return if (start != end) {
            "$start-$end"
        } else {
            "$start"
        }
    }

    override fun hashCode(): Int = id.hashCode()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Chapter) return false
        return id == other.id
    }

    override fun toString(): String = "Chapter(sort=$sort, title=$title, label=$label)"
}
