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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.*
import org.bibletranslationtools.otter.common.data.primitives.CheckingStatus
import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.data.primitives.MimeType
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.domain.content.Recordable
import org.slf4j.LoggerFactory

/**
 * A chapter: its own takes, and its chunks.
 *
 * The chunks load the first time they are asked for ([chunks], [loadedState]); a large book opens
 * without reading every chapter's rows. After that, [state] holds the chapter's chunks as one value.
 */
class Chapter(
    val id: Int,
    override val sort: Int,
    override val title: String,
    override val label: String,
    override val audio: AssociatedAudio,
    override val resources: List<ResourceGroup>,
    override val subtreeResources: List<ResourceMetadata>,
    private val store: WorkbookStore,
    /** The resources of the chunk with this row; a chunk built after a rechunk looks its own up. */
    private val chunkResources: (Content) -> List<ResourceGroup> = { emptyList() }
) : BookElement, BookElementContainer, Recordable {

    override val contentType: ContentType = ContentType.META

    override val textItem: TextItem get() = TextItem("", MimeType.USFM)

    private val _state = MutableStateFlow(ChapterState.NOT_LOADED)

    /** The active chunk layout; [ChapterState.loaded] is false until the chunks are first read. */
    val state: StateFlow<ChapterState> = _state.asStateFlow()

    /** Serializes loading and changing the chunks: a save and the state update after it run together. */
    private val lock = Mutex()

    /** The chapter's state, loading the chunks first if nothing has read them yet. */
    suspend fun loadedState(): ChapterState {
        if (!_state.value.loaded) {
            val loadedNow = lock.withLock {
                if (_state.value.loaded) {
                    false
                } else {
                    _state.value = chunksState(store.getChunks(id))
                    true
                }
            }
            if (loadedNow) resetStaleChecking(_state.value)
        }
        return _state.value
    }

    /**
     * A checking status belongs to the audio it was given for. Once per load, any chunk whose selected
     * take's audio has changed since (an edit in an external program) goes back to unchecked. Reading
     * a status never writes; this is the one place a stale one is reset.
     */
    private suspend fun resetStaleChecking(state: ChapterState) {
        state.chunks.forEach { chunk ->
            val take = chunk.audio.getSelectedTake() ?: return@forEach
            if (take.checkingState.status == CheckingStatus.UNCHECKED) return@forEach
            val current = withContext(Dispatchers.IO) { take.checksum() }
            if (current != take.checkingState.checksum) {
                try {
                    chunk.audio.setChecking(take, TakeCheckingState(CheckingStatus.UNCHECKED, null))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    LoggerFactory.getLogger(Chapter::class.java).error("Failed to reset a stale checking status", e)
                }
            }
        }
    }

    /** The active layout's chunks, loading them if needed. */
    suspend fun chunks(): List<Chunk> = loadedState().chunks

    /** How many text chunks (or verses) the active layout has. */
    suspend fun chunkCount(): Int = chunks().count { it.contentType == ContentType.TEXT }

    /** Deletes the chapter's chunks and their takes. */
    suspend fun resetChunks(): Unit = lock.withLock {
        store.clearChunks(id)
        _state.value = ChapterState(chunks = emptyList(), loaded = true)
    }

    /** Adds [rows] as the chapter's chunks, linked to their source rows. */
    suspend fun addChunks(rows: List<Content>): Unit = lock.withLock {
        store.addChunks(id, rows)
        _state.value = chunksState(store.getChunks(id))
    }

    fun hasSelectedAudio() = audio.getSelectedTake() != null

    fun getSelectedTake() = audio.getSelectedTake()

    /** The chunks of [rows], each with its takes. */
    private suspend fun chunksState(rows: List<Content>): ChapterState =
        ChapterState(
            chunks = rows.map { row ->
                Chunk(
                    id = row.id,
                    sort = row.sort,
                    label = row.labelKey,
                    start = row.start,
                    end = row.end,
                    bridged = row.bridged,
                    contentType = row.type,
                    textItem = textItem(row),
                    resources = chunkResources(row),
                    audio = AssociatedAudio(row, AudioState(store.getTakes(row), row.selectedTake?.id), store)
                )
            },
            loaded = true
        )

    private fun textItem(content: Content): TextItem {
        return content.format?.let { format ->
            content.text?.let { text ->
                TextItem(text, MimeType.of(format))
            }
        } ?: TextItem("", MimeType.USFM)
    }

    override fun hashCode(): Int {
        return Objects.hash(
            sort,
            title,
            label,
            contentType
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as Chapter

        if (sort != other.sort) return false
        if (title != other.title) return false
        if (label != other.label) return false
        if (contentType != other.contentType) return false

        return true
    }

    override fun toString(): String {
        return "Chapter(sort=$sort, title=$title, label=$label, textItem=$textItem, contentType=$contentType)"
    }
}

/** A chapter's chunks, as one value. */
data class ChapterState(
    val chunks: List<Chunk>,
    val loaded: Boolean
) {
    companion object {
        val NOT_LOADED = ChapterState(chunks = emptyList(), loaded = false)
    }
}
