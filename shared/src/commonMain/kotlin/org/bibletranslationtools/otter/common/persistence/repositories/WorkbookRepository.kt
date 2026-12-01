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

import io.reactivex.Maybe
import io.reactivex.Single
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.rx2.await
import kotlinx.coroutines.rx2.awaitSingleOrNull
import kotlinx.coroutines.withContext
import org.bibletranslationtools.otter.common.api.persistence.repositories.ICollectionRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IContentRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IResourceMetadataRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IResourceRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.ITakeRepository
import org.bibletranslationtools.otter.common.api.persistence.IDirectoryProvider
import org.bibletranslationtools.otter.common.api.persistence.repositories.IWorkbookDatabaseAccessors
import org.bibletranslationtools.otter.common.domain.resourcecontainer.artwork.ArtworkAccessor
import org.bibletranslationtools.otter.common.domain.resourcecontainer.SourceAudioAccessor
import org.bibletranslationtools.otter.common.domain.resourcecontainer.project.ProjectFilesAccessor
import org.bibletranslationtools.otter.common.api.persistence.repositories.IWorkbookRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.ModelTake
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.ContainerType
import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.data.primitives.MimeType
import org.bibletranslationtools.otter.common.data.workbook.Chapter
import org.bibletranslationtools.otter.common.data.workbook.AssociatedAudio
import org.bibletranslationtools.otter.common.data.workbook.AudioState
import org.bibletranslationtools.otter.common.data.workbook.Book
import org.bibletranslationtools.otter.common.data.workbook.Resource
import org.bibletranslationtools.otter.common.data.workbook.ResourceGroup
import org.bibletranslationtools.otter.common.data.workbook.TextItem
import org.bibletranslationtools.otter.common.data.workbook.Translation
import org.bibletranslationtools.otter.common.data.workbook.Workbook
import java.util.concurrent.ConcurrentHashMap

/**
 * Opens workbooks: builds a project's node tree and keeps one live copy per project, so every screen
 * that opens a project gets the same objects.
 *
 * Nothing here subscribes to anything or saves anything. The nodes save themselves through [db], as
 * their [org.bibletranslationtools.otter.common.data.workbook.WorkbookStore].
 */
class WorkbookRepository(
    private val directoryProvider: IDirectoryProvider,
    private val db: IWorkbookDatabaseAccessors
) : IWorkbookRepository {

    constructor(
        directoryProvider: IDirectoryProvider,
        collectionRepository: ICollectionRepository,
        contentRepository: IContentRepository,
        resourceRepository: IResourceRepository,
        resourceMetadataRepo: IResourceMetadataRepository,
        takeRepository: ITakeRepository
    ) : this(
        directoryProvider,
        WorkbookDatabaseAccessor(
            collectionRepository,
            contentRepository,
            resourceRepository,
            resourceMetadataRepo,
            takeRepository
        )
    )

    /** The open workbooks, by source and target book collection ids. */
    private val open = ConcurrentHashMap<Pair<Int, Int>, Workbook>()

    override fun get(source: Collection, target: Collection): Workbook =
        open.computeIfAbsent(source.id to target.id) { build(source, target) }

    override fun closeWorkbook(workbook: Workbook) {
        open.values.remove(workbook)
    }

    override fun getSoftDeletedTakes(book: Book): Single<List<ModelTake>> =
        db.getSoftDeletedTakes(book.resourceMetadata, book.slug)

    override fun getProjects(): Single<List<Workbook>> {
        return db.getDerivedProjects()
            .map { projects -> projects.filter { it.resourceContainer?.type == ContainerType.Book } }
            .flattenAsObservable { it }
            .flatMapMaybe(::getWorkbook)
            .toList()
    }

    override fun getProjects(translation: Translation): Single<List<Workbook>> {
        return db.getDerivedProjects()
            .map { projects ->
                projects
                    .filter { it.resourceContainer?.type == ContainerType.Book }
                    .filter { it.resourceContainer?.language == translation.target }
                    .filter {
                        val sourceProject = db.getSourceProject(it).blockingGet()
                        sourceProject.resourceContainer?.language == translation.source
                    }
            }
            .flattenAsObservable { it }
            .flatMapMaybe(::getWorkbook)
            .toList()
    }

    override fun getWorkbook(project: Collection): Maybe<Workbook> =
        db.getSourceProject(project).map { sourceProject -> get(sourceProject, project) }

    override suspend fun getSoftDeletedTakesSuspend(book: Book): List<ModelTake> = getSoftDeletedTakes(book).await()
    override suspend fun getProjectsSuspend(): List<Workbook> = getProjects().await()
    override suspend fun getProjectsSuspend(translation: Translation): List<Workbook> = getProjects(translation).await()
    override suspend fun getWorkbookSuspend(project: Collection): Workbook? = getWorkbook(project).awaitSingleOrNull()

    // ── building ──────────────────────────────────────────────────────────────────────────────

    private fun build(source: Collection, target: Collection): Workbook {
        checkNotNull(source.resourceContainer) { "Book collection with id=${source.id} has null resource container" }
        checkNotNull(target.resourceContainer) { "Book collection with id=${target.id} has null resource container" }
        val sourceBook = book(source)
        val targetBook = book(target)
        return Workbook(
            sourceBook,
            targetBook,
            sourceAudioAccessor = {
                SourceAudioAccessor(directoryProvider, sourceBook.resourceMetadata, sourceBook.slug)
            },
            projectFilesAccessor = {
                ProjectFilesAccessor(
                    directoryProvider,
                    sourceBook.resourceMetadata,
                    targetBook.resourceMetadata,
                    targetBook.toCollection()
                )
            },
            artworkAccessor = {
                // Named, because the one provider satisfies two of the accessor's ports: artwork is
                // looked up in the images RCs and cached under the app cache directory.
                ArtworkAccessor(
                    appDirectories = directoryProvider,
                    rcDirectories = directoryProvider,
                    metadata = sourceBook.resourceMetadata,
                    projectSlug = sourceBook.slug
                )
            }
        )
    }

    private fun book(bookCollection: Collection): Book {
        val resourceMetadata = bookCollection.resourceContainer
            ?: throw IllegalStateException("Book collection with id=${bookCollection.id} has null resource container")
        return Book(
            collectionId = bookCollection.id,
            title = bookCollection.titleKey,
            label = bookCollection.labelKey,
            sort = bookCollection.sort,
            slug = bookCollection.slug,
            loadChapters = { chapters(bookCollection) },
            resourceMetadata = resourceMetadata,
            linkedResources = db.getLinkedResourceMetadata(resourceMetadata),
            subtreeResources = db.getSubtreeResourceMetadata(bookCollection),
            modifiedTs = bookCollection.modifiedTs
        )
    }

    private suspend fun chapters(bookCollection: Collection) = withContext(Dispatchers.IO) {
        db.getChildren(bookCollection).blockingGet().map { chapterCollection ->
            val meta = db.getCollectionMetaContent(chapterCollection).blockingGet()
            Chapter(
                id = chapterCollection.id,
                sort = chapterCollection.sort,
                title = chapterCollection.titleKey,
                label = chapterCollection.labelKey,
                audio = associatedAudio(meta),
                resources = resourceGroups(db.getResourceMetadata(chapterCollection)) { meta ->
                    db.getResources(chapterCollection, meta)
                },
                subtreeResources = db.getSubtreeResourceMetadata(chapterCollection),
                store = db,
                chunkResources = { chunk ->
                    resourceGroups(db.getResourceMetadata(chunk)) { meta -> db.getResources(chunk, meta) }
                }
            )
        }
    }

    /** [content]'s takes and selection, as stored. */
    private suspend fun associatedAudio(content: Content) =
        AssociatedAudio(content, AudioState(db.getTakes(content), content.selectedTake?.id), db)

    /** One group per resource container, each loading its resources the first time it is read. */
    private fun resourceGroups(
        metadata: List<org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata>,
        contentsOf: (org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata) -> io.reactivex.Observable<Content>
    ): List<ResourceGroup> = metadata.map { meta ->
        ResourceGroup(meta) {
            val contents = withContext(Dispatchers.IO) { contentsOf(meta).toList().blockingGet() }
            resources(contents, meta.identifier)
        }
    }

    /** Each title, with the body that follows it if there is one. */
    private suspend fun resources(contents: List<Content>, identifier: String): List<Resource> =
        contents.mapIndexedNotNull { i, item ->
            if (item.type != ContentType.TITLE) return@mapIndexedNotNull null
            val body = contents.getOrNull(i + 1)?.takeIf { it.type == ContentType.BODY }
            Resource(
                title = component(item, ContentType.TITLE, identifier),
                body = body?.let { component(it, ContentType.BODY, identifier) }
            )
        }

    private suspend fun component(content: Content, type: ContentType, identifier: String): Resource.Component {
        return Resource.Component(
            sort = content.sort,
            textItem = textItem(content),
            audio = associatedAudio(content),
            contentType = type,
            label = resourceLabel(type, identifier)
        )
    }

    private fun textItem(content: Content): TextItem {
        return content.format?.let { format ->
            content.text?.let { text ->
                TextItem(text, MimeType.of(format))
            }
        } ?: TextItem("", MimeType.USFM)
    }

    private fun resourceLabel(contentType: ContentType, identifier: String): String = when (identifier) {
        "tn" -> when (contentType) {
            ContentType.TITLE -> "snippet"
            ContentType.BODY -> "note"
            else -> ""
        }
        "tq" -> when (contentType) {
            ContentType.TITLE -> "question"
            ContentType.BODY -> "answer"
            else -> ""
        }
        else -> ""
    }
}
