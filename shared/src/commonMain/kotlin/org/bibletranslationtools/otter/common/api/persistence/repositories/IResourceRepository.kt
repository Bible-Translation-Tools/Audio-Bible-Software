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

import kotlinx.coroutines.flow.Flow
import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata

interface IResourceRepository : IRepository<Content> {
    suspend fun getResources(collection: Collection, resourceMetadata: ResourceMetadata): List<Content>
    suspend fun getResources(content: Content, resourceMetadata: ResourceMetadata): List<Content>
    fun getSubtreeResourceMetadata(collection: Collection): List<ResourceMetadata>
    fun getResourceMetadata(content: Content): List<ResourceMetadata>

    /** [getResourceMetadata] for each of [contents] at once, keyed by content id. */
    fun getResourceMetadata(contents: List<Content>): Map<Int, List<ResourceMetadata>>
    fun getResourceMetadata(collection: Collection): List<ResourceMetadata>
    /** The containers linked to [metadata]; blocking, like the lookups above. */
    fun getLinkedResourceMetadata(metadata: ResourceMetadata): List<ResourceMetadata>
    suspend fun linkToContent(resource: Content, content: Content, dublinCoreFk: Int)
    suspend fun linkToCollection(resource: Content, collection: Collection, dublinCoreFk: Int)

    // Prepare SubtreeHasResources table
    fun calculateAndSetSubtreeHasResources(collectionId: Int)

    fun getResourcesFlow(collection: Collection, resourceMetadata: ResourceMetadata): Flow<Content>
    fun getResourcesFlow(content: Content, resourceMetadata: ResourceMetadata): Flow<Content>
}
