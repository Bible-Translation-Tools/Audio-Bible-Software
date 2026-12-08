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

import org.bibletranslationtools.otter.common.data.primitives.CheckingStatus
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.domain.content.ResourceRecordable

class Chunk(
    override val sort: Int,
    override val label: String,
    override val audio: AssociatedAudio,
    override val resources: List<ResourceGroup>,

    override val textItem: TextItem,
    val start: Int,
    val end: Int,

    val bridged: Boolean = false,

    var draftNumber: Int,

    override val contentType: ContentType,

    val id: ChunkId

) : BookElement, ResourceRecordable {
    override val title
        get() = if (start != end) "${start}-${end}" else "$start"

    fun hasSelectedAudio(): Boolean {
        return audio.getSelectedTake()?.let { take ->
            !take.isDeleted()
        } ?: false
    }

    /**
     * The selected take's checking status. If the take's audio changed since it was checked (its
     * checksum no longer matches), the status is reset to unchecked and saved, as on main, so an
     * export does not carry the old status.
     */
    suspend fun checkingStatus(): CheckingStatus {
        val take = audio.getSelectedTake() ?: return CheckingStatus.UNCHECKED
        if (take.checkingState.checksum == take.checksum()) {
            return take.checkingState.status
        }
        // Saved once: an unchecked status with no checksum is already the reset state. Saving it
        // again on every read would re-emit the take to observers that read the status again.
        if (take.checkingState != UNCHECKED) {
            audio.setChecking(take, UNCHECKED)
        }
        return CheckingStatus.UNCHECKED
    }

    // By id (its content row), so a rechunk that yields chunks with the same fields is still a change.
    override fun hashCode(): Int = id.hashCode()

    override fun equals(other: Any?): Boolean = other is Chunk && other.id == id

    private companion object {
        val UNCHECKED = TakeCheckingState(CheckingStatus.UNCHECKED)
    }

    override fun toString(): String {
        return "Chunk(sort=$sort, label=$label, textItem=$textItem, start=$start, end=$end, draftNumber=$draftNumber)"
    }
}
