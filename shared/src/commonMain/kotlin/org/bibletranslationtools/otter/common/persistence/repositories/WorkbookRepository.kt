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

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.ContainerType
import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.data.primitives.MimeType
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.data.workbook.AssociatedAudio
import org.bibletranslationtools.otter.common.data.workbook.Book
import org.bibletranslationtools.otter.common.data.workbook.ChapterAudioId
import org.bibletranslationtools.otter.common.data.workbook.ChapterId
import org.bibletranslationtools.otter.common.data.workbook.Chapter
import org.bibletranslationtools.otter.common.data.workbook.Chunk
import org.bibletranslationtools.otter.common.data.workbook.ChunkId
import org.bibletranslationtools.otter.common.data.workbook.DraftId
import org.bibletranslationtools.otter.common.data.workbook.ElementId
import org.bibletranslationtools.otter.common.data.workbook.RejectReason
import org.bibletranslationtools.otter.common.data.workbook.Resource
import org.bibletranslationtools.otter.common.data.workbook.ResourceComponentId
import org.bibletranslationtools.otter.common.data.workbook.ResourceGroup
import org.bibletranslationtools.otter.common.data.workbook.TextItem
import org.bibletranslationtools.otter.common.data.workbook.Translation
import org.bibletranslationtools.otter.common.data.workbook.Workbook
import org.bibletranslationtools.otter.common.data.workbook.WorkbookStore
import org.bibletranslationtools.otter.common.data.workbook.WorkbookWriter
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
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class WorkbookRepository(
    private val directoryProvider: IDirectoryProvider,
    private val db: IWorkbookDatabaseAccessors,
    private val store: WorkbookStore
) : IWorkbookRepository {

    constructor(
        directoryProvider: IDirectoryProvider,
        collectionRepository: ICollectionRepository,
        contentRepository: IContentRepository,
        resourceRepository: IResourceRepository,
        resourceMetadataRepo: IResourceMetadataRepository,
        takeRepository: ITakeRepository,
        languageRepository: ILanguageRepository,
        store: WorkbookStore
    ) : this(
        directoryProvider,
        WorkbookDatabaseAccessor(
            collectionRepository,
            contentRepository,
            resourceRepository,
            resourceMetadataRepo,
            takeRepository,
            languageRepository
        ),
        store
    )

    private val logger = LoggerFactory.getLogger(javaClass)

    /** Where [ensureTranslation] runs: nothing waits for it, as nothing waited for its subscribe(). */
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The open workbooks, by source and target book collection ids: one live copy per project. */
    private val open = ConcurrentHashMap<Pair<Int, Int>, Workbook>()

    override fun get(source: Collection, target: Collection): Workbook {
        // A closed copy is never handed out: it refuses every change. The next copy is built from
        // storage, which by then has everything the closed one saved.
        return open.compute(source.id to target.id) { _, existing ->
            existing?.takeUnless { it.isClosed } ?: build(source, target)
        }!!
    }

    private fun build(source: Collection, target: Collection): Workbook {
        val sourceResourceMetadata = source.resourceContainer
            ?: throw IllegalStateException("Book collection with id=${source.id} has null resource container")
        val targetResourceMetadata = target.resourceContainer
            ?: throw IllegalStateException("Book collection with id=${source.id} has null resource container")
        ensureTranslation(sourceResourceMetadata.language, targetResourceMetadata.language)
        // Every node of one workbook saves through the same writer.
        val writer = WorkbookWriter()
        val sourceBook = book(source, writer)
        val targetBook = book(target, writer)
        return Workbook(
            sourceBook,
            targetBook,
            writer,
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

    /**
     * Creates the source-to-target translation row if it is missing, in the background, as main's
     * workbook did on open. Startup and project creation normally make it; this repairs a project
     * opened without one. Nothing waits for it, and a failure is only logged.
     */
    private fun ensureTranslation(source: Language, target: Language) {
        background.launch {
            try {
                try {
                    db.getTranslation(source, target)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    db.insertTranslation(Translation(source = source, target = target, modifiedTs = LocalDateTime.now()))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logger.error("Error ensuring the translation, source: $source, target: $target", e)
            }
        }
    }

    override suspend fun closeWorkbook(workbook: Workbook) = withContext(NonCancellable) {
        // Closed before it leaves the cache: until the change being saved has finished, a fresh
        // copy built from storage would miss it. Once closed, get() builds a fresh one anyway.
        workbook.close()
        // By identity: a copy built for the same project after this one closed is equal to it, and
        // is the live one now. Closing this one again must not drop that copy from the cache.
        open.keys.forEach { key -> open.computeIfPresent(key) { _, cached -> cached.takeUnless { it === workbook } } }
    }

    override suspend fun closeOpenWorkbook(projectBookId: Int) {
        open.filterKeys { (_, target) -> target == projectBookId }.values.forEach { closeWorkbook(it) }
    }

    override suspend fun getSoftDeletedTakes(book: Book): List<ModelTake> {
        return db.getSoftDeletedTakes(book.resourceMetadata, book.slug)
    }

    override suspend fun getProjects(): List<Workbook> {
        val projects = db.getDerivedProjects()
            .filter { it.resourceContainer?.type == ContainerType.Book }
        return workbooksFor(projects)
    }

    /**
     * A project whose source can't be found fails the whole call with a NullPointerException, as
     * it did when the Rx version read a missing source as null.
     */
    override suspend fun getProjects(translation: Translation): List<Workbook> {
        val projects = db.getDerivedProjects()
            .filter { it.resourceContainer?.type == ContainerType.Book }
            .filter { it.resourceContainer?.language == translation.target }
            .filter { db.getSourceProject(it)!!.resourceContainer?.language == translation.source }
        return workbooksFor(projects)
    }

    /**
     * The workbooks for [projects], opened at the same time, as flatMapMaybe did; a project
     * without a source is left out. They come back in [projects]' order, where Rx gave them in the
     * order they finished.
     */
    private suspend fun workbooksFor(projects: List<Collection>): List<Workbook> = withContext(Dispatchers.IO) {
        projects
            .map { async { workbookFor(it) } }
            .awaitAll()
            .filterNotNull()
    }

    override suspend fun getWorkbook(project: Collection): Workbook? = withContext(Dispatchers.IO) {
        workbookFor(project)
    }

    /** Opening a workbook runs blocking queries; callers run this on the io dispatcher. */
    private suspend fun workbookFor(project: Collection): Workbook? =
        db.getSourceProject(project)?.let { sourceProject -> get(sourceProject, project) }

    private fun book(bookCollection: Collection, writer: WorkbookWriter): Book {
        val resourceMetadata = bookCollection.resourceContainer
            ?: throw IllegalStateException("Book collection with id=${bookCollection.id} has null resource container")

        return Book(
            collectionId = bookCollection.id,
            title = bookCollection.titleKey,
            label = bookCollection.labelKey,
            sort = bookCollection.sort,
            slug = bookCollection.slug,
            loadChapters = { constructBookChapters(bookCollection, writer) },
            resourceMetadata = resourceMetadata,
            linkedResources = db.getLinkedResourceMetadata(resourceMetadata),
            subtreeResources = db.getSubtreeResourceMetadata(bookCollection),
            modifiedTs = bookCollection.modifiedTs
        )
    }

    /** Builds the chapters concurrently, in order, as main's concatMapEager did. */
    private suspend fun constructBookChapters(bookCollection: Collection, writer: WorkbookWriter): List<Chapter> {
        return withContext(Dispatchers.IO) {
            db.getChildren(bookCollection)
                .map { async { constructChapter(it, writer) } }
                .awaitAll()
        }
    }

    private suspend fun constructChapter(chapterCollection: Collection, writer: WorkbookWriter): Chapter {
        val metaContent = db.getCollectionMetaContent(chapterCollection)
        val chapterId = ChapterId(chapterCollection.id)
        // The chapter's active chunk layout, as last loaded or saved; null while it has only one. It
        // changes inside the writer, so a chunk's change checks its layout against what is saved.
        val activeDraft = AtomicReference<DraftId?>(null)
        // Counts saved changes to the chapter's chunks, each followed by a reload that builds new
        // chunk objects. Objects from before the last one are retired even when their layout is
        // active again (a rechunk undone), so one chunk row never has two live copies.
        val chunkChanges = AtomicInteger(0)
        return Chapter(
            title = chapterCollection.titleKey,
            label = chapterCollection.labelKey,
            sort = chapterCollection.sort,
            resources = constructResourceGroups(chapterCollection, writer),
            audio = constructAssociatedAudio(ChapterAudioId(metaContent.id), writer),
            subtreeResources = db.getSubtreeResourceMetadata(chapterCollection),
            loadChunks = { constructChunks(chapterId, activeDraft, chunkChanges, writer) },
            // Each is one transaction, run on the workbook's writer.
            addChunk = { writer.save { store.addChunks(chapterId, it); chunkChanges.incrementAndGet(); Unit } },
            addDraft = { rows ->
                writer.save { store.rechunk(chapterId, rows).also { activeDraft.set(it.next); chunkChanges.incrementAndGet() } }
            },
            activateDraft = { to -> writer.save { store.switchDraft(chapterId, to); activeDraft.set(to); chunkChanges.incrementAndGet(); Unit } },
            // Leaves activeDraft as it is, so chunks of the deleted layouts stay retired.
            retireInactiveDrafts = { writer.save { store.retireInactiveDrafts(chapterId, LocalDate.now()) } },
            id = chapterId
        ).also { it.text = metaContent.text ?: "" }
    }

    /**
     * [chapterId]'s chunks. A text chunk is retired once [activeDraft] is another layout than its own,
     * or once [chunkChanges] has counted a change since it was built and the chunks were rebuilt:
     * its audio then refuses every change rather than write to a layout nobody sees, or beside the
     * chunk's newer copy. Runs on [Dispatchers.IO] as a whole: the chunks' resource lookup is a
     * blocking query, made once for the whole chapter rather than once per chunk.
     */
    private suspend fun constructChunks(
        chapterId: ChapterId,
        activeDraft: AtomicReference<DraftId?>,
        chunkChanges: AtomicInteger,
        writer: WorkbookWriter
    ): List<Chunk> = withContext(Dispatchers.IO) {
        val built = chunkChanges.get()
        val layout = store.loadChunks(chapterId)
        activeDraft.set(layout.draft)
        val metadataByChunk = db.getResourceMetadata(layout.chunks.map { contentStub(it.id.contentRaw) })
        layout.chunks.map { record ->
            val retired = {
                val active = activeDraft.get()
                record.contentType == ContentType.TEXT &&
                    (chunkChanges.get() != built || (active != null && record.draftNumber != active.raw))
            }
            Chunk(
                sort = record.sort,
                label = record.label,
                audio = AssociatedAudio(record.id, record.audio, store, writer) { if (retired()) RejectReason.RETIRED else null },
                resources = constructResourceGroups(record.id, metadataByChunk.getValue(record.id.contentRaw), writer),
                textItem = record.textItem,
                start = record.start,
                end = record.end,
                contentType = record.contentType,
                draftNumber = record.draftNumber,
                bridged = record.bridged,
                id = record.id
            )
        }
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
        identifier: String,
        writer: WorkbookWriter
    ): Resource? {

        val bodyComponent = body?.let {
            Resource.Component(
                sort = it.sort,
                textItem = textItem(it),
                audio = constructAssociatedAudio(ResourceComponentId(it.id), writer),
                contentType = ContentType.BODY,
                label = resourceLabel(ContentType.BODY, identifier)
            )
        }

        val titleComponent = Resource.Component(
            sort = title.sort,
            textItem = textItem(title),
            audio = constructAssociatedAudio(ResourceComponentId(title.id), writer),
            contentType = ContentType.TITLE,
            label = resourceLabel(ContentType.TITLE, identifier)
        )

        return Resource(
            title = titleComponent,
            body = bodyComponent
        )
    }

    private fun constructResourceGroups(
        chunk: ChunkId,
        resourceMetadataList: List<ResourceMetadata>,
        writer: WorkbookWriter
    ): List<ResourceGroup> {
        val content = contentStub(chunk.contentRaw)
        return constructResourceGroups(
            resourceMetadataList = resourceMetadataList,
            getResourceContents = { db.getResources(content, it) },
            writer = writer
        )
    }

    private fun constructResourceGroups(
        collection: Collection,
        writer: WorkbookWriter
    ) = constructResourceGroups(
        resourceMetadataList = db.getResourceMetadata(collection),
        getResourceContents = { db.getResources(collection, it) },
        writer = writer
    )

    private fun constructResourceGroups(
        resourceMetadataList: List<ResourceMetadata>,
        getResourceContents: suspend (ResourceMetadata) -> List<Content>,
        writer: WorkbookWriter
    ): List<ResourceGroup> {
        return resourceMetadataList.map {
            ResourceGroup(it) {
                withContext(Dispatchers.IO) {
                    getResourceContents(it)
                        .contentsToResources(it.identifier, writer)
                }
            }
        }
    }

    private suspend fun List<Content>.contentsToResources(
        identifier: String,
        writer: WorkbookWriter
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
                    b?.type != ContentType.BODY -> constructResource(a, null, identifier, writer)

                    // Else, we have a title/body pair, so use it.
                    else -> constructResource(a, b, identifier, writer)
                }
            }
    }

    /** [owner]'s takes and selection, as stored, saving through the store on the workbook's [writer]. */
    private suspend fun constructAssociatedAudio(owner: ElementId, writer: WorkbookWriter): AssociatedAudio {
        return AssociatedAudio(owner, store.loadAudio(owner), store, writer)
    }

    /** The content row with [id], for the resource lookups that take a [Content]; they read only its id. */
    private fun contentStub(id: Int) = Content(
        sort = 0, labelKey = "", start = 0, end = 0, text = null, format = null,
        type = ContentType.TEXT, draftNumber = 0, id = id
    )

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
