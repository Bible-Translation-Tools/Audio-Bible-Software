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
package org.bibletranslationtools.otter.common.persistence.repositories

import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.api.persistence.repositories.ModelTake
import org.bibletranslationtools.otter.common.api.persistence.repositories.ICollectionRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IContentRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.ILanguageRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IResourceMetadataRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IResourceRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.ITakeRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IWorkbookDatabaseAccessors
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.data.workbook.Translation

class WorkbookDatabaseAccessor(
    private val collectionRepo: ICollectionRepository,
    private val contentRepo: IContentRepository,
    private val resourceRepo: IResourceRepository,
    private val resourceMetadataRepo: IResourceMetadataRepository,
    private val takeRepo: ITakeRepository,
    private val languageRepo: ILanguageRepository
) : IWorkbookDatabaseAccessors {

    private val logger = LoggerFactory.getLogger(this::class.java)

    /**
     * Deletes [chapterCollection]'s takes of [typeFilter], then purges deleted takes and the
     * collection's content of that type. Returns the takes it deleted. Not called by either app
     * today; kept for the screens still being ported.
     */
    override suspend fun clearContentForCollection(
        chapterCollection: Collection,
        typeFilter: ContentType
    ): List<ModelTake> {
        val takes = takeRepo.getByCollection(chapterCollection, true)
            .filter { take -> takeRepo.getContentType(take) == typeFilter }
        takes.forEach { takeRepo.delete(it) }
        takeRepo.deleteExpiredTakes()
        contentRepo.deleteForCollection(chapterCollection, typeFilter)
        return takes
    }

    /**
     * Inserts [chunks] into [collection], then links them to its source collection's content when
     * that has any. Not called by either app today; kept for the screens still being ported.
     */
    override suspend fun addContentForCollection(collection: Collection, chunks: List<Content>) {
        val contents = contentRepo.insertForCollection(chunks, collection)
        val sourceContents = collectionRepo.getSource(collection)
            ?.let { source -> contentRepo.getByCollection(source) }
        if (!sourceContents.isNullOrEmpty()) {
            contentRepo.linkDerivedToSource(contents, sourceContents)
        }
    }

    override suspend fun getChildren(collection: Collection) = collectionRepo.getChildren(collection)

    override suspend fun getCollectionMetaContent(collection: Collection) = contentRepo.getCollectionMetaContent(collection)
    override suspend fun getContentByCollection(collection: Collection) = contentRepo.getByCollection(collection)

    override suspend fun updateContent(content: Content) = contentRepo.update(content)

    override suspend fun getResources(content: Content, metadata: ResourceMetadata) =
        resourceRepo.getResources(content, metadata)

    override suspend fun getResources(collection: Collection, metadata: ResourceMetadata) =
        resourceRepo.getResources(collection, metadata)

    override fun getResourceMetadata(content: Content) = resourceRepo.getResourceMetadata(content)
    override fun getResourceMetadata(contents: List<Content>) = resourceRepo.getResourceMetadata(contents)
    override fun getResourceMetadata(collection: Collection) = resourceRepo.getResourceMetadata(collection)

    // Blocking, like the other metadata lookups: a workbook's book is built by blocking code.
    override fun getLinkedResourceMetadata(metadata: ResourceMetadata) = resourceRepo.getLinkedResourceMetadata(metadata)

    override fun getSubtreeResourceMetadata(collection: Collection) =
        resourceRepo.getSubtreeResourceMetadata(collection)

    override suspend fun insertTakeForContent(take: ModelTake, content: Content) = takeRepo.insertForContent(take, content)
    override suspend fun getTakeByContent(content: Content) = takeRepo.getByContent(content, includeDeleted = true)
    override suspend fun updateTake(take: ModelTake) = takeRepo.update(take)

    override suspend fun getSoftDeletedTakes(metadata: ResourceMetadata, projectSlug: String) =
        takeRepo.getSoftDeletedTakes(collectionRepo.getProjectBySlugAndMetadata(projectSlug, metadata))

    override suspend fun getDerivedProject(sourceCollection: Collection): Collection? =
        collectionRepo.getDerivedProject(sourceCollection)

    override suspend fun getDerivedProjects(): List<Collection> = collectionRepo.getDerivedProjects()

    override suspend fun getSourceProject(targetProject: Collection): Collection? = collectionRepo.getSource(targetProject)

    override suspend fun getTranslation(sourceLanguage: Language, targetLanguage: Language): Translation =
        languageRepo.getTranslation(sourceLanguage, targetLanguage)

    override suspend fun insertTranslation(translation: Translation): Int = languageRepo.insertTranslation(translation)
}
