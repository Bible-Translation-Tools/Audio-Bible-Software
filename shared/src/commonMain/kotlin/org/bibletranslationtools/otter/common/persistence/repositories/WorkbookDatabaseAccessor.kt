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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.rx2.await
import kotlinx.coroutines.rx2.awaitSingle
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.api.persistence.repositories.ICollectionRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IContentRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IResourceMetadataRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IResourceRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.ITakeRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IWorkbookDatabaseAccessors
import org.bibletranslationtools.otter.common.api.persistence.repositories.ModelTake
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.data.primitives.MimeType
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.data.workbook.Take
import org.bibletranslationtools.otter.common.data.workbook.TakeCheckingState

class WorkbookDatabaseAccessor(
    private val collectionRepo: ICollectionRepository,
    private val contentRepo: IContentRepository,
    private val resourceRepo: IResourceRepository,
    private val resourceMetadataRepo: IResourceMetadataRepository,
    private val takeRepo: ITakeRepository
) : IWorkbookDatabaseAccessors {

    private val logger = LoggerFactory.getLogger(this::class.java)

    override fun addContentForCollection(collection: Collection, chunks: List<Content>): Completable {
        return Observable.just(chunks)
            .map { contents ->
                contentRepo.insertForCollection(contents, collection)
                    .blockingGet()
            }
            .flatMapCompletable { contents ->
                val sourceContents = collectionRepo.getSource(collection)
                    .blockingGet()
                    ?.let { collection ->
                        contentRepo.getByCollection(collection).blockingGet()
                    }

                if (sourceContents == null || sourceContents.isEmpty()) {
                    Completable.complete()
                } else {
                    contentRepo.linkDerivedToSource(contents, sourceContents)
                }
            }
    }

    override fun getChildren(collection: Collection) = collectionRepo.getChildren(collection)

    override fun getCollectionMetaContent(collection: Collection) = contentRepo.getCollectionMetaContent(collection)
    override fun getContentByCollection(collection: Collection) = contentRepo.getByCollection(collection)

    override fun updateContent(content: Content) = contentRepo.update(content)

    override fun getResources(content: Content, metadata: ResourceMetadata) =
        resourceRepo.getResources(content, metadata)

    override fun getResources(collection: Collection, metadata: ResourceMetadata) =
        resourceRepo.getResources(collection, metadata)

    override fun getResourceMetadata(content: Content) = resourceRepo.getResourceMetadata(content)
    override fun getResourceMetadata(collection: Collection) = resourceRepo.getResourceMetadata(collection)

    override fun getLinkedResourceMetadata(metadata: ResourceMetadata) =
        resourceMetadataRepo.getLinked(metadata).blockingGet()

    override fun getSubtreeResourceMetadata(collection: Collection) =
        resourceRepo.getSubtreeResourceMetadata(collection)

    override fun insertTakeForContent(take: ModelTake, content: Content) = takeRepo.insertForContent(take, content)
    override fun getTakeByContent(content: Content) = takeRepo.getByContent(content, includeDeleted = true)
    override fun updateTake(take: ModelTake) = takeRepo.update(take)

    override fun getSoftDeletedTakes(metadata: ResourceMetadata, projectSlug: String) =
        takeRepo.getSoftDeletedTakes(collectionRepo.getProjectBySlugAndMetadata(projectSlug, metadata).blockingGet())

    override fun getDerivedProject(sourceCollection: Collection): Maybe<Collection> {
        return collectionRepo.getDerivedProject(sourceCollection)
    }

    override fun getDerivedProjects(): Single<List<Collection>> = collectionRepo.getDerivedProjects()

    override fun getSourceProject(targetProject: Collection): Maybe<Collection> =
        collectionRepo.getSource(targetProject)

    // ── WorkbookStore: what the workbook's nodes save through ──────────────────────────────────
    //
    // Each call runs on Dispatchers.IO and returns once its writes are done. The repositories have
    // no shared transaction, so a call that writes several rows writes them one after another.

    override suspend fun getTakes(content: Content): List<Take> = withContext(Dispatchers.IO) {
        getTakeByContent(content).await()
            .sortedBy { it.number }
            .map(::workbookTake)
    }

    override suspend fun getChunks(chapter: Int): List<Content> = withContext(Dispatchers.IO) {
        getContentByCollection(chapterCollection(chapter)).await()
            .filter { it.type == ContentType.TEXT || it.type == ContentType.TITLE }
    }

    override suspend fun insertTake(content: Content, take: Take): Take = withContext(Dispatchers.IO) {
        val modelTake = modelTake(take)
        modelTake.id = insertTakeForContent(modelTake, content).await()
        updateContent(content.copy(selectedTake = modelTake)).await()
        take.copy(id = modelTake.id)
    }

    override suspend fun selectTake(content: Content, take: Take?) = withContext(Dispatchers.IO) {
        val selected = take?.let { storedTake(content, it) }
        updateContent(content.copy(selectedTake = selected)).await()
    }

    override suspend fun updateTake(content: Content, take: Take, deselect: Boolean) = withContext(Dispatchers.IO) {
        // The stored row supplies what the workbook's take does not hold (markers, played); the
        // fields the workbook changes come from the take as the workbook holds it now.
        val stored = storedTake(content, take)
        if (deselect) {
            updateContent(content.copy(selectedTake = null)).await()
        }
        updateTake(
            stored.copy(
                deleted = take.deletedTimestamp,
                checkingStatus = take.checkingState.status,
                checksum = take.checkingState.checksum
            )
        ).await()
    }

    override suspend fun clearChunks(chapter: Int) = withContext(Dispatchers.IO) {
        val chapterCollection = chapterCollection(chapter)
        val takes = takeRepo.getByCollection(chapterCollection, true).await()
            .filter { take -> takeRepo.getContentType(take).await() == ContentType.TEXT }
        takes.forEach { takeRepo.delete(it).await() }
        contentRepo.deleteForCollection(chapterCollection, ContentType.TEXT).await()
        // Files after rows: a file left behind by a failure here is harmless, a row pointing at a
        // deleted file is not.
        takes.forEach { take ->
            if (take.path.exists() && !take.path.delete()) {
                logger.warn("Could not delete the audio of a cleared take: ${take.path}")
            }
        }
    }

    override suspend fun addChunks(chapter: Int, chunks: List<Content>) = withContext(Dispatchers.IO) {
        addContentForCollection(chapterCollection(chapter), chunks).await()
    }

    /** The chapter's collection, by its id. */
    private suspend fun chapterCollection(id: Int): Collection = collectionRepo.getProject(id).awaitSingle()

    /** [take]'s row as stored, with its markers. */
    private suspend fun storedTake(content: Content, take: Take): ModelTake {
        val id = requireNotNull(take.id) { "The take has not been saved, so it has no row" }
        return getTakeByContent(content).await().firstOrNull { it.id == id }
            ?: throw IllegalStateException("Take $id is not stored for content ${content.id}")
    }

    private fun workbookTake(modelTake: ModelTake): Take {
        return Take(
            name = modelTake.filename,
            file = modelTake.path,
            number = modelTake.number,
            format = MimeType.WAV, // TODO
            createdTimestamp = modelTake.created,
            deletedTimestamp = modelTake.deleted,
            checkingState = TakeCheckingState(modelTake.checkingStatus, modelTake.checksum),
            id = modelTake.id
        )
    }

    private fun modelTake(take: Take): ModelTake {
        return ModelTake(
            filename = take.file.name,
            path = take.file,
            number = take.number,
            created = take.createdTimestamp,
            deleted = take.deletedTimestamp,
            played = false,
            checkingStatus = take.checkingState.status,
            checksum = take.getSavedChecksum(),
            markers = listOf()
        )
    }
}
