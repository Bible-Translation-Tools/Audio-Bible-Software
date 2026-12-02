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

    fun checkingStatus(): CheckingStatus {
        return audio.getSelectedTake()?.let { take ->
            if (take.checkingState.checksum == take.checksum()) {
                take.checkingState.status
            } else {
                null
            }
        } ?: CheckingStatus.UNCHECKED
    }

    // By id (its content row), so a rechunk that yields chunks with the same fields is still a change.
    override fun hashCode(): Int = id.hashCode()

    override fun equals(other: Any?): Boolean = other is Chunk && other.id == id

    override fun toString(): String {
        return "Chunk(sort=$sort, label=$label, textItem=$textItem, start=$start, end=$end, draftNumber=$draftNumber)"
    }
}
