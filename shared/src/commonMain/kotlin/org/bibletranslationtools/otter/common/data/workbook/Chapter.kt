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

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.*
import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.data.primitives.MimeType
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.domain.content.Recordable
import org.bibletranslationtools.otter.common.utils.withLockNonCancellable

class Chapter(
    override val sort: Int,
    override val title: String,
    override val label: String,
    override val audio: AssociatedAudio,
    override val resources: List<ResourceGroup>,
    override val subtreeResources: List<ResourceMetadata>,
    private val loadChunks: suspend () -> List<Chunk>,
    private val addChunk: suspend (List<Content>) -> SaveResult<Unit>,
    private val reset: suspend () -> SaveResult<Unit>
) : BookElement, BookElementContainer, Recordable {

    override val contentType: ContentType = ContentType.META

    /** The chunks, read the first time they are asked for; [loaded] says whether they have been. */
    private val loadedChunks = MutableStateFlow<List<Chunk>>(emptyList())

    @Volatile
    private var loaded = false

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
        addChunk(chunks).also {
            if (it is SaveResult.Saved) {
                loadedChunks.value = loadChunks()
                loaded = true
            }
        }
    }

    /** Deletes the chapter's chunks and their takes; memory changes only when that was saved. */
    suspend fun resetSuspend(): SaveResult<Unit> = lock.withLockNonCancellable {
        reset().also {
            if (it is SaveResult.Saved) {
                loadedChunks.value = emptyList()
                loaded = true
            }
        }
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
