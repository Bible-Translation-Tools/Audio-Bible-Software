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

import io.reactivex.Completable
import io.reactivex.Maybe
import io.reactivex.Observable
import io.reactivex.Single
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.api.persistence.repositories.ICollectionRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IContentRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.ILanguageRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IResourceMetadataRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IResourceRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.ITakeRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IWorkbookDatabaseAccessors
import org.bibletranslationtools.otter.common.api.persistence.repositories.ModelTake
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.data.workbook.Translation
import org.bibletranslationtools.otter.common.utils.portCompletable
import org.bibletranslationtools.otter.common.utils.portMaybe
import org.bibletranslationtools.otter.common.utils.portObservable
import org.bibletranslationtools.otter.common.utils.portSingle

class WorkbookDatabaseAccessor(
    private val collectionRepo: ICollectionRepository,
    private val contentRepo: IContentRepository,
    private val resourceRepo: IResourceRepository,
    private val resourceMetadataRepo: IResourceMetadataRepository,
    private val takeRepo: ITakeRepository,
    private val languageRepo: ILanguageRepository
) : IWorkbookDatabaseAccessors {

    private val logger = LoggerFactory.getLogger(this::class.java)

    override fun clearContentForCollection(
        chapterCollection: Collection,
        typeFilter: ContentType
    ): Single<List<ModelTake>> {
        return portSingle { takeRepo
            .getByCollection(chapterCollection, true) }
            .map {
                it.filter { take ->
                    portSingle { takeRepo.getContentType(take) }.blockingGet() == typeFilter
                }
            }
            .map {
                it.forEach {
                    portCompletable { takeRepo.delete(it) }.blockingAwait()
                }
                portCompletable { takeRepo.deleteExpiredTakes() }.blockingAwait()
                portCompletable { contentRepo.deleteForCollection(chapterCollection, typeFilter) }.blockingAwait()
                it
            }
    }

    override fun addContentForCollection(collection: Collection, chunks: List<Content>): Completable {
        return Observable.just(chunks)
            .map { contents ->
                portSingle { contentRepo.insertForCollection(contents, collection) }
                    .blockingGet()
            }
            .flatMapCompletable { contents ->
                val sourceContents = portMaybe { collectionRepo.getSource(collection) }
                    .blockingGet()
                    ?.let { collection ->
                        portSingle { contentRepo.getByCollection(collection) }.blockingGet()
                    }

                if (sourceContents == null || sourceContents.isEmpty()) {
                    Completable.complete()
                } else {
                    portCompletable { contentRepo.linkDerivedToSource(contents, sourceContents) }
                }
            }
    }

    override fun getChildren(collection: Collection) = portSingle { collectionRepo.getChildren(collection) }

    override fun getCollectionMetaContent(collection: Collection) = portSingle { contentRepo.getCollectionMetaContent(collection) }
    override fun getContentByCollection(collection: Collection) = portSingle { contentRepo.getByCollection(collection) }

    override fun updateContent(content: Content) = portCompletable { contentRepo.update(content) }

    override fun getResources(content: Content, metadata: ResourceMetadata) =
        portObservable { resourceRepo.getResources(content, metadata) }

    override fun getResources(collection: Collection, metadata: ResourceMetadata) =
        portObservable { resourceRepo.getResources(collection, metadata) }

    override fun getResourceMetadata(content: Content) = resourceRepo.getResourceMetadata(content)
    override fun getResourceMetadata(collection: Collection) = resourceRepo.getResourceMetadata(collection)

    override fun getLinkedResourceMetadata(metadata: ResourceMetadata) =
        portSingle { resourceMetadataRepo.getLinked(metadata) }.blockingGet()

    override fun getSubtreeResourceMetadata(collection: Collection) =
        resourceRepo.getSubtreeResourceMetadata(collection)

    override fun insertTakeForContent(take: ModelTake, content: Content) = portSingle { takeRepo.insertForContent(take, content) }
    override fun getTakeByContent(content: Content) = portSingle { takeRepo.getByContent(content, includeDeleted = true) }
    override fun updateTake(take: ModelTake) = portCompletable { takeRepo.update(take) }

    override fun getSoftDeletedTakes(metadata: ResourceMetadata, projectSlug: String) =
        portSingle { takeRepo.getSoftDeletedTakes(collectionRepo.getProjectBySlugAndMetadata(projectSlug, metadata)) }

    override fun getDerivedProject(sourceCollection: Collection): Maybe<Collection> {
        return portMaybe { collectionRepo.getDerivedProject(sourceCollection) }
    }

    override fun getDerivedProjects(): Single<List<Collection>> = portSingle { collectionRepo.getDerivedProjects() }

    override fun getSourceProject(targetProject: Collection): Maybe<Collection> =
        portMaybe { collectionRepo.getSource(targetProject) }

    override fun getTranslation(sourceLanguage: Language, targetLanguage: Language): Single<Translation> {
        return portSingle { languageRepo.getTranslation(sourceLanguage, targetLanguage) }
    }

    override fun insertTranslation(translation: Translation): Single<Int> {
        return portSingle { languageRepo.insertTranslation(translation) }
    }
}
