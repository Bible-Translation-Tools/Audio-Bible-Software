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
import io.reactivex.Observable
import io.reactivex.Single
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.rx2.await
import kotlinx.coroutines.rx2.awaitSingleOrNull
import kotlinx.coroutines.withContext
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.ContainerType
import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.data.primitives.MimeType
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.data.workbook.AssociatedAudio
import org.bibletranslationtools.otter.common.data.workbook.AudioState
import org.bibletranslationtools.otter.common.data.workbook.Book
import org.bibletranslationtools.otter.common.data.workbook.Chapter
import org.bibletranslationtools.otter.common.data.workbook.Chunk
import org.bibletranslationtools.otter.common.data.workbook.Resource
import org.bibletranslationtools.otter.common.data.workbook.ResourceGroup
import org.bibletranslationtools.otter.common.data.workbook.TakeCheckingState
import org.bibletranslationtools.otter.common.data.workbook.TextItem
import org.bibletranslationtools.otter.common.data.workbook.Translation
import org.bibletranslationtools.otter.common.data.workbook.Workbook
import org.bibletranslationtools.otter.common.domain.resourcecontainer.SourceAudioAccessor
import org.bibletranslationtools.otter.common.domain.resourcecontainer.artwork.ArtworkAccessor
import org.bibletranslationtools.otter.common.domain.resourcecontainer.project.ProjectFilesAccessor
import org.bibletranslationtools.otter.common.api.persistence.IDirectoryProvider
import org.bibletranslationtools.otter.common.api.persistence.repositories.ICollectionRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IContentRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.ILanguageRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IResourceMetadataRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IResourceRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.ITakeRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IWorkbookDatabaseAccessors
import org.bibletranslationtools.otter.common.api.persistence.repositories.IWorkbookRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.ModelTake
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.slf4j.LoggerFactory
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap

private typealias WorkbookTake = org.bibletranslationtools.otter.common.data.workbook.Take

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
        takeRepository: ITakeRepository,
        languageRepository: ILanguageRepository
    ) : this(
        directoryProvider,
        WorkbookDatabaseAccessor(
            collectionRepository,
            contentRepository,
            resourceRepository,
            resourceMetadataRepo,
            takeRepository,
            languageRepository
        )
    )

    private val logger = LoggerFactory.getLogger(javaClass)

    /** The open workbooks, by source and target book collection ids: one live copy per project. */
    private val open = ConcurrentHashMap<Pair<Int, Int>, Workbook>()

    override fun get(source: Collection, target: Collection): Workbook {
        return open.computeIfAbsent(source.id to target.id) {
            val sourceResourceMetadata = source.resourceContainer
                ?: throw IllegalStateException("Book collection with id=${source.id} has null resource container")
            val targetResourceMetadata = target.resourceContainer
                ?: throw IllegalStateException("Book collection with id=${source.id} has null resource container")
            ensureTranslation(sourceResourceMetadata.language, targetResourceMetadata.language)
            val sourceBook = book(source)
            val targetBook = book(target)
            Workbook(
                sourceBook,
                targetBook,
                sourceAudioAccessor = {
                    SourceAudioAccessor(directoryProvider, sourceResourceMetadata, sourceBook.slug)
                },
                projectFilesAccessor = {
                    ProjectFilesAccessor(
                        directoryProvider,
                        sourceResourceMetadata,
                        targetResourceMetadata,
                        targetBook.toCollection()
                    )
                },
                artworkAccessor = {
                    // Named, because the one provider satisfies two of the accessor's ports: artwork is
                    // looked up in the images RCs and cached under the app cache directory.
                    ArtworkAccessor(
                        appDirectories = directoryProvider,
                        rcDirectories = directoryProvider,
                        metadata = sourceResourceMetadata,
                        projectSlug = sourceBook.slug
                    )
                }
            )
        }
    }

    /**
     * Creates the source-to-target translation row if it is missing, in the background, as main's
     * workbook did on open. Startup and project creation normally make it; this repairs a project
     * opened without one.
     */
    private fun ensureTranslation(source: Language, target: Language) {
        db.getTranslation(source, target)
            .map { it.id }
            .onErrorResumeNext {
                db.insertTranslation(Translation(source = source, target = target, modifiedTs = LocalDateTime.now()))
            }
            .subscribeOn(Schedulers.io())
            .subscribe({}, { e ->
                logger.error("Error ensuring the translation, source: $source, target: $target", e)
            })
    }

    override fun closeWorkbook(workbook: Workbook) {
        open.values.remove(workbook)
    }

    override fun getSoftDeletedTakes(book: Book): Single<List<ModelTake>> {
        return db.getSoftDeletedTakes(book.resourceMetadata, book.slug)
    }

    override fun getProjects(): Single<List<Workbook>> {
        return db.getDerivedProjects()
            .map { projects ->
                projects.filter {
                    it.resourceContainer?.type == ContainerType.Book
                }
            }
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

    override fun getWorkbook(project: Collection): Maybe<Workbook> {
        return db.getSourceProject(project)
            .map { sourceProject ->
                get(sourceProject, project)
            }
    }

    override suspend fun getSoftDeletedTakesSuspend(book: Book): List<ModelTake> {
        return getSoftDeletedTakes(book).await()
    }

    override suspend fun getProjectsSuspend(): List<Workbook> {
        return getProjects().await()
    }

    override suspend fun getProjectsSuspend(translation: Translation): List<Workbook> {
        return getProjects(translation).await()
    }

    override suspend fun getWorkbookSuspend(project: Collection): Workbook? {
        return getWorkbook(project).awaitSingleOrNull()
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
            loadChapters = { constructBookChapters(bookCollection) },
            resourceMetadata = resourceMetadata,
            linkedResources = db.getLinkedResourceMetadata(resourceMetadata),
            subtreeResources = db.getSubtreeResourceMetadata(bookCollection),
            modifiedTs = bookCollection.modifiedTs
        )
    }

    /** Builds the chapters concurrently, in order, as main's concatMapEager did. */
    private suspend fun constructBookChapters(bookCollection: Collection): List<Chapter> {
        return withContext(Dispatchers.IO) {
            db.getChildren(bookCollection).await()
                .map { async { constructChapter(it) } }
                .awaitAll()
        }
    }

    private suspend fun constructChapter(chapterCollection: Collection): Chapter {
        val metaContent = db.getCollectionMetaContent(chapterCollection).await()
        return Chapter(
            title = chapterCollection.titleKey,
            label = chapterCollection.labelKey,
            sort = chapterCollection.sort,
            resources = constructResourceGroups(chapterCollection),
            audio = constructAssociatedAudio(metaContent),
            subtreeResources = db.getSubtreeResourceMetadata(chapterCollection),
            loadChunks = { constructChunks(chapterCollection) },
            addChunk = {
                withContext(Dispatchers.IO) { db.addContentForCollection(chapterCollection, it).await() }
            },
            reset = {
                withContext(Dispatchers.IO) {
                    db.clearContentForCollection(chapterCollection, ContentType.TEXT).await()
                }
            }
        ).also { it.text = metaContent.text ?: "" }
    }

    /** Builds the chunks concurrently, in order: main read each chunk's takes in the background. */
    private suspend fun constructChunks(chapterCollection: Collection): List<Chunk> {
        return withContext(Dispatchers.IO) {
            db.getContentByCollection(chapterCollection).await()
                .filter { it.type == ContentType.TEXT || it.type == ContentType.TITLE }
                .map { async { chunk(it) } }
                .awaitAll()
        }
    }

    private suspend fun chunk(content: Content): Chunk {
        return Chunk(
            sort = content.sort,
            label = content.labelKey,
            audio = constructAssociatedAudio(content),
            resources = constructResourceGroups(content),
            textItem = textItem(content),
            start = content.start,
            end = content.end,
            contentType = content.type,
            draftNumber = content.draftNumber,
            bridged = content.bridged,
            id = content.id
        )
    }

    private fun textItem(content: Content): TextItem {
        return content.format?.let { format ->
            content.text?.let { text ->
                TextItem(text, MimeType.of(format))
            }
        } ?: TextItem("", MimeType.USFM)
    }

    private suspend fun constructResource(
        title: Content,
        body: Content?,
        identifier: String
    ): Resource? {

        val bodyComponent = body?.let {
            Resource.Component(
                sort = it.sort,
                textItem = textItem(it),
                audio = constructAssociatedAudio(it),
                contentType = ContentType.BODY,
                label = resourceLabel(ContentType.BODY, identifier)
            )
        }

        val titleComponent = Resource.Component(
            sort = title.sort,
            textItem = textItem(title),
            audio = constructAssociatedAudio(title),
            contentType = ContentType.TITLE,
            label = resourceLabel(ContentType.TITLE, identifier)
        )

        return Resource(
            title = titleComponent,
            body = bodyComponent
        )
    }

    private fun constructResourceGroups(
        content: Content
    ) = constructResourceGroups(
        resourceMetadataList = db.getResourceMetadata(content),
        getResourceContents = { db.getResources(content, it) }
    )

    private fun constructResourceGroups(
        collection: Collection
    ) = constructResourceGroups(
        resourceMetadataList = db.getResourceMetadata(collection),
        getResourceContents = { db.getResources(collection, it) }
    )

    private fun constructResourceGroups(
        resourceMetadataList: List<ResourceMetadata>,
        getResourceContents: (ResourceMetadata) -> Observable<Content>
    ): List<ResourceGroup> {
        return resourceMetadataList.map {
            ResourceGroup(it) {
                withContext(Dispatchers.IO) {
                    getResourceContents(it).toList().await()
                        .contentsToResources(it.identifier)
                }
            }
        }
    }

    private suspend fun List<Content>.contentsToResources(
        identifier: String
    ): List<Resource> {
        return this
            .windowed(2, 1, partialWindows = true) // create a rolling window of size 2
            .mapNotNull { list ->
                val a = list.getOrNull(0)
                val b = list.getOrNull(1)
                when {
                    // If the first element isn't a title, skip this pair, because the body
                    // was already used by the previous window.
                    a?.type != ContentType.TITLE -> null

                    // If the second element isn't a body, just use the title. (The second
                    // element will appear again in the next window.)
                    b?.type != ContentType.BODY -> constructResource(a, null, identifier)

                    // Else, we have a title/body pair, so use it.
                    else -> constructResource(a, b, identifier)
                }
            }
    }

    private fun workbookTake(modelTake: ModelTake): WorkbookTake {
        return WorkbookTake(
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

    private suspend fun constructAssociatedAudio(content: Content): AssociatedAudio {
        /** Takes read from the DB. */
        val takesFromDb = withContext(Dispatchers.IO) { db.getTakeByContent(content).await() }
            .sortedBy { it.number }
            .map { workbookTake(it) }

        return AssociatedAudio(content, AudioState(takesFromDb, content.selectedTake?.id), db)
    }

    private fun resourceLabel(contentType: ContentType, identifier: String): String {
        return when (identifier) {
            "tn" -> {
                when (contentType) {
                    ContentType.TITLE -> "snippet"
                    ContentType.BODY -> "note"
                    else -> ""
                }
            }
            "tq" -> {
                when (contentType) {
                    ContentType.TITLE -> "question"
                    ContentType.BODY -> "answer"
                    else -> ""
                }
            }
            else -> ""
        }
    }
}
