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
package org.bibletranslationtools.otter.common.api.persistence.repositories

import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.ContentType

import kotlinx.coroutines.flow.Flow

interface IContentRepository : IRepository<Content> {
    // Insert for a collection
    suspend fun insertForCollection(contentList: List<Content>, collection: Collection): List<Content>
    // Get all the chunks for a collection
    suspend fun getByCollection(collection: Collection): List<Content>
    // Get the collection meta-chunk
    suspend fun getCollectionMetaContent(collection: Collection): Content
    // Get sources this content is derived from
    suspend fun getSources(content: Content): List<Content>
    // Update the sources for a content
    suspend fun updateSources(content: Content, sourceContents: List<Content>)
    suspend fun deleteForCollection(
        chapterCollection: Collection,
        typeFilter: ContentType? = null
    )
    suspend fun linkDerivedToSource(
        derivedContents: List<Content>,
        sourceContents: List<Content>
    )
    suspend fun updateAll(content: List<Content>)
    fun getByCollectionFlow(collection: Collection): Flow<List<Content>>
}
