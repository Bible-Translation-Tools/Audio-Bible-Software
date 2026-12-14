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

import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.data.workbook.Translation

typealias ModelTake = org.bibletranslationtools.otter.common.data.primitives.Take

interface IWorkbookDatabaseAccessors {
    suspend fun addContentForCollection(collection: Collection, chunks: List<Content>)
    suspend fun getChildren(collection: Collection): List<Collection>
    suspend fun getCollectionMetaContent(collection: Collection): Content
    suspend fun getContentByCollection(collection: Collection): List<Content>
    suspend fun updateContent(content: Content)
    suspend fun getResources(content: Content, metadata: ResourceMetadata): List<Content>
    suspend fun getResources(collection: Collection, metadata: ResourceMetadata): List<Content>
    fun getResourceMetadata(content: Content): List<ResourceMetadata>
    fun getResourceMetadata(contents: List<Content>): Map<Int, List<ResourceMetadata>>
    fun getResourceMetadata(collection: Collection): List<ResourceMetadata>
    fun getLinkedResourceMetadata(metadata: ResourceMetadata): List<ResourceMetadata>
    fun getSubtreeResourceMetadata(collection: Collection): List<ResourceMetadata>
    suspend fun insertTakeForContent(take: ModelTake, content: Content): Int
    suspend fun getTakeByContent(content: Content): List<ModelTake>
    suspend fun updateTake(take: ModelTake)
    suspend fun getSoftDeletedTakes(metadata: ResourceMetadata, projectSlug: String): List<ModelTake>
    suspend fun getDerivedProject(sourceCollection: Collection): Collection?
    suspend fun getDerivedProjects(): List<Collection>
    suspend fun getSourceProject(targetProject: Collection): Collection?
    suspend fun getTranslation(sourceLanguage: Language, targetLanguage: Language): Translation
    suspend fun insertTranslation(translation: Translation): Int
    suspend fun clearContentForCollection(
        chapterCollection: Collection,
        typeFilter: ContentType
    ): List<ModelTake>
}
