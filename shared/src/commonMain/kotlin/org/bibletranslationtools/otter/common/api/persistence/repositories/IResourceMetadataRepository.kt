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

import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.wycliffeassociates.resourcecontainer.ResourceContainer

interface IResourceMetadataRepository : IRepository<ResourceMetadata> {
    suspend fun exists(metadata: ResourceMetadata): Boolean
    suspend fun exists(predicate: (ResourceMetadata) -> Boolean): Boolean
    suspend fun get(metadata: ResourceMetadata): ResourceMetadata
    suspend fun insert(metadata: ResourceMetadata): Int
    suspend fun update(metadata: ResourceMetadata, rc: ResourceContainer)
    suspend fun updateSource(metadata: ResourceMetadata, source: ResourceMetadata?)
    suspend fun getSource(metadata: ResourceMetadata): ResourceMetadata?
    suspend fun getAllSources(): List<ResourceMetadata>
    suspend fun getAllDerivatives(metadata: ResourceMetadata): List<ResourceMetadata>
    // These functions are commutative
    suspend fun addLink(firstMetadata: ResourceMetadata, secondMetadata: ResourceMetadata)
    suspend fun removeLink(firstMetadata: ResourceMetadata, secondMetadata: ResourceMetadata)
    suspend fun getLinked(metadata: ResourceMetadata): List<ResourceMetadata>
}
