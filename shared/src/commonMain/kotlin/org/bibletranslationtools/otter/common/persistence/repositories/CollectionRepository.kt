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

import org.bibletranslationtools.otter.common.persistence.database.DatabaseWriter
import io.reactivex.Completable
import io.reactivex.Maybe
import io.reactivex.Single
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.rx2.await
import kotlinx.coroutines.rx2.awaitSingleOrNull
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.ContainerType
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.data.primitives.MimeType
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.domain.mapper.mapToMetadata
import org.bibletranslationtools.otter.common.api.persistence.IResourceContainerDirectories
import org.bibletranslationtools.otter.common.api.persistence.repositories.ICollectionRepository
import org.bibletranslationtools.otter.common.persistence.database.dao.DaoProvider
import org.bibletranslationtools.otter.common.persistence.entities.WorkbookDescriptorEntity
import org.bibletranslationtools.otter.common.persistence.entities.CollectionEntity
import org.bibletranslationtools.otter.common.persistence.entities.ResourceMetadataEntity
import org.bibletranslationtools.otter.common.persistence.repositories.mapping.CollectionMapper
import org.bibletranslationtools.otter.common.persistence.repositories.mapping.LanguageMapper
import org.bibletranslationtools.otter.common.persistence.repositories.mapping.ResourceMetadataMapper
import org.wycliffeassociates.resourcecontainer.ResourceContainer
import org.wycliffeassociates.resourcecontainer.entity.Checking
import org.wycliffeassociates.resourcecontainer.entity.Manifest
import org.wycliffeassociates.resourcecontainer.entity.dublincore
import org.wycliffeassociates.resourcecontainer.entity.project
import java.io.File
import java.lang.Exception
import java.time.LocalDate
import java.time.LocalDateTime

class CollectionRepository(
    private val database: DaoProvider,
    private val databaseWriter: DatabaseWriter,
    private val directoryProvider: IResourceContainerDirectories,
    private val collectionMapper: CollectionMapper,
    private val metadataMapper: ResourceMetadataMapper,
    private val languageMapper: LanguageMapper
) : ICollectionRepository {

    val log = LoggerFactory.getLogger(CollectionRepository::class.java)

    private val dublinCoreCreator: String = "OratureInfo.SUITE_NAME"
    private val collectionDao = database.collectionDao
    private val contentDao = database.contentDao
    private val metadataDao = database.resourceMetadataDao
    private val languageDao = database.languageDao
    private val resourceMetadataDao = database.resourceMetadataDao
    private val takeDao = database.takeDao
    private val resourceLinkDao = database.resourceLinkDao
    private val workbookTypeDao = database.workbookTypeDao


    private fun deleteRx(obj: Collection): Completable {
        return Completable
            .fromAction {
                collectionDao.delete(collectionMapper.mapToEntity(obj))
            }
            .doOnError { e ->
                log.error("Error in delete for collection $obj", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    private fun deleteProjectRx(project: Collection, deleteAudio: Boolean): Completable {
        return Maybe
            .fromCallable<File> {
                // 1. Delete the project collection from the database. The associated chunks, takes, and links
                //    should be cascade deleted
                collectionDao.delete(collectionMapper.mapToEntity(project))
                // 2. Load the resource container
                val metadata = project.resourceContainer ?: return@fromCallable null
                try {
                    ResourceContainer.load(metadata.path).use { container ->
                        // 3. Remove the project from the manifest
                        container.manifest.projects = container
                            .manifest
                            .projects
                            .filter { it.identifier != project.slug }
                        // 4a. If the manifest has more projects, write out the new manifest
                        if (container.manifest.projects.isNotEmpty()) {
                            container.writeManifest()
                            null
                        } else {
                            // 4b. If the manifest has no projects left, delete the metadata from
                            // the database; the RC folder goes after the write queue is released.
                            metadataDao.delete(metadataMapper.mapToEntity(metadata))
                            metadata.path
                        }
                    }
                } catch (e: Exception) {
                    log.info("Delete project - Manifest doesn't exist, no changes committed for ${project.slug}")
                    null
                }
            }
            .subscribeOn(databaseWriter.scheduler)
            // The folder can hold a project's audio and take minutes to delete; saves elsewhere
            // must not wait behind it. Rows first, then files, as everywhere else.
            .observeOn(Schedulers.io())
            .doOnSuccess { folder -> folder.deleteRecursively() }
            .ignoreElement()
            .doOnError { e ->
                log.error("Error in delete project, collection: $project, deleteAudio: $deleteAudio", e)
            }
    }

    private fun deleteResourcesRx(project: Collection, deleteAudio: Boolean): Completable {
        return Completable
            .fromAction {
                database.transaction {
                    takeDao.deleteResourceTakesForProject(project.id, project.slug)
                }
            }
            .doOnError { e ->
                log.error("Error in deleteResources for collection: $project, deleteAudio: $deleteAudio", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    private fun collectionsWithoutTakesRx(project: Collection): Single<List<Collection>> {
        return Single.fromCallable {
            collectionDao
                .collectionsWithoutTakes(collectionMapper.mapToEntity(project))
                .map {
                    val collection = collectionMapper.mapFromEntity(it, project.resourceContainer)
                    collection
                }
        }
    }

    override suspend fun getAll(): List<Collection> = getAllRx().await()
    override suspend fun update(obj: Collection) = updateRx(obj).await()
    override suspend fun delete(obj: Collection) = deleteRx(obj).await()

    override suspend fun insert(collection: Collection): Int = insertRx(collection).await()
    override suspend fun getProject(id: Int): Collection? = getProjectRx(id).awaitSingleOrNull()
    override suspend fun getDerivedProject(sourceProject: Collection): Collection? =
        getDerivedProjectRx(sourceProject).awaitSingleOrNull()

    override suspend fun getDerivedProjects(): List<Collection> = getDerivedProjectsRx().await()
    override suspend fun getSourceProjects(): List<Collection> = getSourceProjectsRx().await()
    override suspend fun getRootSources(): List<Collection> = getRootSourcesRx().await()
    override suspend fun getSource(project: Collection): Collection? = getSourceRx(project).awaitSingleOrNull()
    override suspend fun getChildren(collection: Collection): List<Collection> = getChildrenRx(collection).await()
    override suspend fun getProjectBySlugAndMetadata(slug: String, metadata: ResourceMetadata): Collection =
        getProjectBySlugAndMetadataRx(slug, metadata).await()

    override suspend fun updateSource(collection: Collection, newSource: Collection) =
        updateSourceRx(collection, newSource).await()

    override suspend fun updateParent(collection: Collection, newParent: Collection) =
        updateParentRx(collection, newParent).await()

    override suspend fun deriveProject(
        sourceMetadatas: List<ResourceMetadata>,
        sourceCollection: Collection,
        language: Language,
        verseByVerse: Boolean,
        mode: ProjectMode
    ): Collection = deriveProjectRx(sourceMetadatas, sourceCollection, language, verseByVerse, mode).await()

    override suspend fun deriveProjects(
        rootCollection: Collection,
        language: Language,
        verseByVerse: Boolean,
        mode: ProjectMode
    ): List<Collection> = deriveProjectsRx(rootCollection, language, verseByVerse, mode).await()

    override suspend fun deleteProject(project: Collection, deleteAudio: Boolean) =
        deleteProjectRx(project, deleteAudio).await()

    override suspend fun deleteResources(project: Collection, deleteAudio: Boolean) =
        deleteResourcesRx(project, deleteAudio).await()

    override suspend fun collectionsWithoutTakes(project: Collection): List<Collection> =
        collectionsWithoutTakesRx(project).await()

    private fun getAllRx(): Single<List<Collection>> {
        return Single
            .fromCallable {
                collectionDao
                    .fetchAll()
                    .map(this::buildCollection)
            }
            .doOnError { e ->
                log.error("Error in getAll", e)
            }
            .subscribeOn(Schedulers.io())
    }

    private fun getDerivedProjectRx(sourceProject: Collection): Maybe<Collection> {
        return Maybe
            .fromCallable {
                collectionDao
                    .fetchByLabel("project")
                    .find { it.sourceFk == sourceProject.id }
                    ?.let(this::buildCollection)!!
            }
            .doOnError { e ->
                if (e !is java.lang.NullPointerException) {
                    log.error("Error in getDerivedProject", e)
                }
            }
            .onErrorComplete()
            .subscribeOn(Schedulers.io())
    }

    private fun getDerivedProjectsRx(): Single<List<Collection>> {
        return Single
            .fromCallable {
                collectionDao
                    .fetchByLabel("project")
                    .filter { it.sourceFk != null }
                    .map(this::buildCollection)
            }
            .doOnError { e ->
                log.error("Error in getDerivedProjects", e)
            }
            .subscribeOn(Schedulers.io())
    }

    private fun getProjectRx(id: Int): Maybe<Collection> {
        return Maybe
            .fromCallable {
                buildCollection(
                    collectionDao.fetchById(id)
                )
            }
            .doOnError { e ->
                log.error("Error in getProject, id: $id", e)
            }
            .subscribeOn(Schedulers.io())
    }

    private fun getProjectsRx(ids: List<Int>): Single<Map<Int, Collection>> {
        return Single
            .fromCallable { buildCollections(ids) }
            .doOnError { e -> log.error("Error in getProjects", e) }
            .subscribeOn(Schedulers.io())
    }

    /**
     * Build many collections in ~3 queries instead of ~3-per-id. Batch-fetch the collection rows,
     * then their (shared) dublin_core metadata rows, then those metadata's (shared) language rows,
     * and assemble in memory with the same mappers [buildCollection] uses. Returns id -> Collection
     * (missing ids simply absent).
     */
    private fun buildCollections(ids: List<Int>): Map<Int, Collection> {
        if (ids.isEmpty()) return emptyMap()
        val collectionEntities = collectionDao.fetchByIds(ids.distinct())
        val metadataIds = collectionEntities.mapNotNull { it.dublinCoreFk }.distinct()
        val metadataEntities = resourceMetadataDao.fetchByIds(metadataIds)
        val languageIds = metadataEntities.map { it.languageFk }.distinct()
        val languageById = languageDao.fetchByIds(languageIds).associateBy { it.id }

        val metadataById = metadataEntities.associate { me ->
            val language = languageMapper.mapFromEntity(languageById.getValue(me.languageFk))
            me.id to metadataMapper.mapFromEntity(me, language)
        }
        return collectionEntities.associate { ce ->
            val metadata = ce.dublinCoreFk?.let { metadataById[it] }
            ce.id to collectionMapper.mapFromEntity(ce, metadata)
        }
    }

    private fun getSourceProjectsRx(): Single<List<Collection>> {
        return Single
            .fromCallable {
                collectionDao
                    .fetchByLabel("project")
                    .filter { it.sourceFk == null }
                    .map(this::buildCollection)
            }
            .doOnError { e ->
                log.error("Error in getSourceProjects", e)
            }
            .subscribeOn(Schedulers.io())
    }

    private fun getRootSourcesRx(): Single<List<Collection>> {
        return Single
            .fromCallable {
                collectionDao
                    .fetchAll()
                    .filter { it.parentFk == null && it.sourceFk == null }
                    .map(this::buildCollection)
            }
            .doOnError { e ->
                log.error("Error in getRootSources", e)
            }
            .subscribeOn(Schedulers.io())
    }

    private fun getSourceRx(project: Collection): Maybe<Collection> {
        return Maybe
            .fromCallable {
                collectionDao.fetchSource(collectionDao.fetchById(project.id))?.let {
                    buildCollection(it)
                }
            }
            .doOnError { e ->
                log.error("Error in getSource for collection: $project", e)
            }
            .onErrorComplete()
            .subscribeOn(Schedulers.io())
    }

    private fun getChildrenRx(collection: Collection): Single<List<Collection>> {
        return Single
            .fromCallable {
                collectionDao
                    .fetchChildren(collectionMapper.mapToEntity(collection))
                    .map(this::buildCollection)
            }
            .doOnError { e ->
                log.error("Error in getChildren for collection: $collection", e)
            }
            .subscribeOn(Schedulers.io())
    }

    private fun getProjectBySlugAndMetadataRx(slug: String, metadata: ResourceMetadata): Single<Collection> {
        return Single
            .fromCallable {
                collectionDao.fetch(slug, metadata.id)?.let {
                    buildCollection(it)
                } ?: throw NullPointerException(
                    "A collection matching slug: $slug and metadata: [$metadata] was not found."
                )
            }
            .doOnError { e ->
                log.error("Error in getProjectBySlugAndMetadata for slug: $slug and metadata $metadata", e)
            }
            .subscribeOn(Schedulers.io())
    }

    private fun updateSourceRx(collection: Collection, newSource: Collection): Completable {
        return Completable
            .fromAction {
                val entity = collectionDao.fetchById(collection.id)
                entity.sourceFk = newSource.id
                collectionDao.update(entity)
            }
            .doOnError { e ->
                log.error("Error in update source for collection: $collection, new source: $newSource", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    private fun updateParentRx(collection: Collection, newParent: Collection): Completable {
        return Completable
            .fromAction {
                val entity = collectionDao.fetchById(collection.id)
                entity.parentFk = newParent.id
                collectionDao.update(entity)
            }
            .doOnError { e ->
                log.error("Error in updateParent for collection: $collection, new parent: $collection", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    private fun insertRx(collection: Collection): Single<Int> {
        return Single
            .fromCallable {
                collectionDao.insert(collectionMapper.mapToEntity(collection))
            }
            .doOnError { e ->
                log.error("Error in insert for collection: $collection", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    private fun updateRx(obj: Collection): Completable {
        return Completable
            .fromAction {
                val entity = collectionDao.fetchById(obj.id)
                val newEntity = collectionMapper.mapToEntity(obj, entity.parentFk, entity.sourceFk)
                collectionDao.update(newEntity)
            }
            .doOnError { e ->
                log.error("Error in update for collection: $obj", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    private fun deriveProjectsRx(
        rootCollection: Collection,
        language: Language,
        verseByVerse: Boolean,
        mode: ProjectMode
    ): Single<List<Collection>> {
        return getChildrenRx(rootCollection)
            .flattenAsObservable {
                it
            }
            .map { sourceCollection ->
                val sourceMetadata = sourceCollection.resourceContainer!!
                deriveProjectRx(
                    listOf(sourceMetadata),
                    sourceCollection,
                    language,
                    verseByVerse,
                    mode
                ).blockingGet()
            }
            .toList()
    }

    private fun deriveProjectRx(
        sourceMetadatas: List<ResourceMetadata>,
        sourceCollection: Collection,
        language: Language,
        verseByVerse: Boolean,
        mode: ProjectMode
    ): Single<Collection> {
        return Single
            .fromCallable {
                database.transactionResult {

                    val derivedMetadata = deriveAndLinkMetadata(sourceMetadatas, language)
                    val mainDerivedMetadata = derivedMetadata.first()

                    val sourceCollectionEntity = collectionDao.fetchById(sourceCollection.id)
                    // Try to find existent project
                    var projectEntity = findProjectCollection(sourceCollectionEntity, mainDerivedMetadata)
                    projectEntity?.let {
                        it.modifiedTs = LocalDateTime.now().toString()
                        collectionDao.update(it)
                    }

                    if (projectEntity == null) {
                        // Insert the derived project
                        projectEntity = deriveProjectCollection(sourceCollectionEntity, mainDerivedMetadata)

                        // Copy the chapters
                        copyChapters(sourceCollectionEntity.id, projectEntity.id, mainDerivedMetadata.id)

                        val metadataSourceToDerivedMap = sourceMetadatas.zip(derivedMetadata).associate { it }
                        copyResourceLinks(projectEntity, metadataSourceToDerivedMap)

                        addToDerivedManifest(mainDerivedMetadata, projectEntity)
                    }

                    val workbookDescriptor = database.workbookDescriptorDao.fetch(
                        sourceCollection.id,
                        projectEntity.id,
                        workbookTypeDao.fetchId(mode)
                    )
                    if (workbookDescriptor == null) {
                        // copy the content under chapter-level
                        if (verseByVerse) {
                            copyContent(sourceCollectionEntity.id, mainDerivedMetadata.id)
                            linkDerivativeContent(sourceCollectionEntity.id, projectEntity.id)
                        } else {
                            copyMetaContent(sourceCollectionEntity.id, mainDerivedMetadata.id)
                        }
                        insertWorkbookDescriptor(sourceCollection.id, projectEntity.id, mode)
                    }


                    return@transactionResult collectionMapper.mapFromEntity(
                        projectEntity,
                        metadataMapper.mapFromEntity(mainDerivedMetadata, language)
                    )
                }
            }
            .doOnError { e ->
                log.error("Error in deriveProject for source collection: $sourceCollection, language: $language")
                log.error("With:")
                sourceMetadatas.forEach {
                    log.error("Metadata: $it")
                }
                log.error("End Metadata", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    /** Adds project book [book] to derived container [derived]'s manifest, if it isn't listed yet. */
    internal fun addToDerivedManifest(derived: ResourceMetadataEntity, book: CollectionEntity) {
        ResourceContainer.load(File(derived.path)).use { container ->
            if (container.manifest.projects.none { it.identifier == book.slug }) {
                container.manifest.projects = container.manifest.projects.plus(
                    project {
                        sort = if (derived.subject.lowercase() == "bible" && book.sort > 39) book.sort + 1 else book.sort
                        identifier = book.slug
                        path = "./${book.slug}"
                        // This title will not be localized into the target language
                        title = book.title
                        // Unable to get categories and versification from the source collection
                    }
                )
                container.write()
            }
        }
    }

    /**
     * Removes [bookSlug] from derived container [derived]'s manifest. When no book is left, the
     * container's folder and row are deleted too.
     */
    internal fun removeFromDerivedManifest(derived: ResourceMetadataEntity, bookSlug: String) {
        ResourceContainer.load(File(derived.path)).use { container ->
            container.manifest.projects = container.manifest.projects.filter { it.identifier != bookSlug }
            if (container.manifest.projects.isNotEmpty()) {
                container.writeManifest()
            } else {
                File(derived.path).deleteRecursively()
                metadataDao.delete(derived)
            }
        }
    }

    /** The derived row (a target container) for source edition [source] in [language], created if needed. */
    internal fun derivedMetadataFor(source: ResourceMetadata, language: Language): ResourceMetadataEntity =
        findOrInsertMetadataEntity(source, language)

    private fun findProjectCollection(
        sourceEntity: CollectionEntity,
        derivedMetadata: ResourceMetadataEntity
    ): CollectionEntity? {
        return collectionDao.fetch(
            slug = sourceEntity.slug,
            containerId = derivedMetadata.id
        )
    }

    private fun deriveProjectCollection(
        sourceEntity: CollectionEntity,
        derivedMetadata: ResourceMetadataEntity
    ): CollectionEntity {
        return sourceEntity
            .copy(
                id = 0,
                parentFk = null,
                dublinCoreFk = derivedMetadata.id,
                sourceFk = sourceEntity.id
            )
            .let { derivedProject ->
                derivedProject.modifiedTs = LocalDateTime.now().toString()
                val id = collectionDao.insert(derivedProject)
                derivedProject.copy(id = id)
            }
    }

    private fun deriveAndLinkMetadata(
        sourceMetadatas: List<ResourceMetadata>,
        newLanguage: Language
    ): List<ResourceMetadataEntity> {
        val derivedMetadata = sourceMetadatas.map {
            findOrInsertMetadataEntity(it, newLanguage)
        }

        val mainDerived = derivedMetadata.first()
        val linkDerived = derivedMetadata.drop(1)
        linkDerived.forEach {
            resourceMetadataDao.addLink(mainDerived.id, it.id)
        }
        return derivedMetadata
    }

    private fun findOrInsertMetadataEntity(
        source: ResourceMetadata,
        language: Language
    ): ResourceMetadataEntity {
        // Check for existing resource containers
        val existingMetadata = metadataDao.fetchAll()
        // Keyed by the source edition's id, not its version label: a re-imported edition can have
        // its label updated, and its books must still share one derived row per target language.
        val matches = existingMetadata.filter {
            it.identifier == source.identifier &&
                    it.languageFk == language.id &&
                    it.creator == dublinCoreCreator &&
                    it.derivedFromFk == source.id
        }

        val metadataEntity = if (matches.isEmpty()) {
            // This combination of identifier and language does not already exist; create it
            createResourceContainer(source, language).use { container ->
                // Convert DublinCore to ResourceMetadata
                val metadata = container.manifest.dublinCore
                    .mapToMetadata(container.file, language)

                // Insert ResourceMetadata into database
                val entity = metadataMapper.mapToEntity(metadata)
                entity.derivedFromFk = source.id
                entity.id = metadataDao.insert(entity)
                entity
            }
        } else {
            // Use the existing metadata. Before derived rows were keyed by edition id alone, a
            // relabelled edition could get a second one; the first created wins.
            matches.minBy { it.id }
        }
        return metadataEntity
    }

    private fun createResourceContainer(source: ResourceMetadata, targetLanguage: Language): ResourceContainer {
        val derivedContainerType = when (source.type) {
            ContainerType.Bundle -> ContainerType.Book // Sources can be bundles, but not our derived containers.
            else -> source.type
        }
        val dublinCore = dublincore {
            identifier = source.identifier
            issued = LocalDate.now().toString()
            modified = LocalDate.now().toString()
            language = org.wycliffeassociates.resourcecontainer.entity.language {
                identifier = targetLanguage.slug
                direction = targetLanguage.direction
                title = targetLanguage.name
            }
            creator = dublinCoreCreator
            version = source.version
            rights = source.license
            format = MimeType.of(source.format).norm
            subject = source.subject
            type = derivedContainerType.slug
            title = source.title
        }
        val directory = directoryProvider.getDerivedContainerDirectory(
            // A placeholder file is needed here for the mapping function
            // The file is never used, since the DP doesn't look at the directory
            // to generate the derived directory.
            dublinCore.mapToMetadata(File("."), targetLanguage),
            source,
            // A source without a fingerprint yet (the backfill hasn't reached it) still needs a
            // folder of its own.
            database.loadEditionFingerprint(source.id)?.shortCode ?: "id${source.id}"
        )
        val container = ResourceContainer.create(directory) {
            // Set up the manifest
            manifest = Manifest(
                dublinCore,
                listOf(),
                Checking()
            )
        }
        container.write()
        return container
    }

    private fun copyChapters(sourceId: Int, projectId: Int, metadataId: Int) {
        collectionDao.copyChapters(sourceId, projectId, metadataId)
    }

    private fun copyContent(sourceId: Int, metadataId: Int) {
        contentDao.copyContent(sourceId, metadataId)
    }

    private fun copyMetaContent(sourceId: Int, metadataId: Int) {
        contentDao.copyMetaContent(sourceId, metadataId)
    }

    private fun copyResourceLinks(
        project: CollectionEntity,
        metadataSourceToDerived: Map<ResourceMetadata, ResourceMetadataEntity>
    ) {
        metadataSourceToDerived.forEach { (sourceMetadata, derivedMetadata) ->
            resourceLinkDao.copyResourceLinks(
                sourceMetadataId = sourceMetadata.id,
                derivedMetadataId = derivedMetadata.id,
                projectId = project.id,
                projectDublinCoreFk = project.dublinCoreFk ?: -1
            )
        }
    }

    private fun linkDerivativeContent(sourceId: Int, projectId: Int) {
        contentDao.linkDerivativeContent(sourceId, projectId)
    }

    private fun insertWorkbookDescriptor(
        sourceCollectionId: Int,
        targetCollectionId: Int,
        mode: ProjectMode
    ) {
        try {
            database.workbookDescriptorDao.insert(
                WorkbookDescriptorEntity(
                    0,
                    sourceCollectionId,
                    targetCollectionId,
                    workbookTypeDao.fetchId(mode)
                )
            )
        } catch (_: Exception) { /* ignore duplicate */ }
    }

    private fun buildCollection(entity: CollectionEntity): Collection {
        var metadata: ResourceMetadata? = null
        entity.dublinCoreFk?.let {
            val metadataEntity = metadataDao.fetchById(it)!!
            val languageEntity = languageDao.fetchById(metadataEntity.languageFk)!!

            val language = languageMapper.mapFromEntity(languageEntity)
            metadata = metadataMapper.mapFromEntity(metadataEntity, language)
        }

        return collectionMapper.mapFromEntity(entity, metadata)
    }

    override suspend fun getProjects(ids: List<Int>): Map<Int, Collection> = getProjectsRx(ids).await()
}
