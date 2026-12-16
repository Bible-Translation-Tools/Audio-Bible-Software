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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.data.AppInfo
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
    private val languageMapper: LanguageMapper,
    appInfo: AppInfo
) : ICollectionRepository {

    val log = LoggerFactory.getLogger(CollectionRepository::class.java)

    /**
     * The creator of the containers this app derives for its projects: the app's own name. It is
     * written to each derived manifest and names the folder the project's files live in, under the
     * app's data directory.
     *
     * Was the quoted string "OratureInfo.SUITE_NAME", from code where a constant had been inlined as
     * text, so every project was created under a folder of that name.
     */
    private val dublinCoreCreator: String = appInfo.appName
    private val collectionDao = database.collectionDao
    private val contentDao = database.contentDao
    private val metadataDao = database.resourceMetadataDao
    private val languageDao = database.languageDao
    private val resourceMetadataDao = database.resourceMetadataDao
    private val takeDao = database.takeDao
    private val resourceLinkDao = database.resourceLinkDao
    private val workbookTypeDao = database.workbookTypeDao


    override suspend fun delete(obj: Collection) =
        databaseWriter.loggedWrite(log, { "Error in delete for collection $obj" }) {
            collectionDao.delete(collectionMapper.mapToEntity(obj))
        }

    override suspend fun deleteProject(project: Collection, deleteAudio: Boolean) =
        logFailure(log, { "Error in delete project, collection: $project, deleteAudio: $deleteAudio" }) {
            val folder = databaseWriter.write {
                // 1. Delete the project collection from the database. The associated chunks, takes, and links
                //    should be cascade deleted
                collectionDao.delete(collectionMapper.mapToEntity(project))
                // 2. Load the resource container
                val metadata = project.resourceContainer ?: return@write null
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
            // The folder can hold a project's audio and take minutes to delete; saves elsewhere
            // must not wait behind it. Rows first, then files, as everywhere else.
            if (folder != null) withContext(Dispatchers.IO) { folder.deleteRecursively() }
            Unit
        }

    override suspend fun deleteResources(project: Collection, deleteAudio: Boolean) =
        databaseWriter.loggedWrite(log, { "Error in deleteResources for collection: $project, deleteAudio: $deleteAudio" }) {
            takeDao.deleteResourceTakesForProject(project.id, project.slug)
        }

    // Not logged, as before.
    override suspend fun collectionsWithoutTakes(project: Collection): List<Collection> = withContext(Dispatchers.IO) {
        collectionDao
            .collectionsWithoutTakes(collectionMapper.mapToEntity(project))
            .map { collectionMapper.mapFromEntity(it, project.resourceContainer) }
    }

    override suspend fun getAll(): List<Collection> = log.loggedRead({ "Error in getAll" }) {
        collectionDao
            .fetchAll()
            .map(this::buildCollection)
    }

    /**
     * Any failure reads as "not found", as it did under Rx (onErrorComplete). A failure other than
     * a NullPointerException is logged.
     */
    override suspend fun getDerivedProject(sourceProject: Collection): Collection? = withContext(Dispatchers.IO) {
        try {
            collectionDao
                .fetchByLabel("project")
                .find { it.sourceFk == sourceProject.id }
                ?.let(this@CollectionRepository::buildCollection)
        } catch (e: Throwable) {
            if (e !is NullPointerException) {
                log.error("Error in getDerivedProject", e)
            }
            null
        }
    }

    override suspend fun getDerivedProjects(): List<Collection> = log.loggedRead({ "Error in getDerivedProjects" }) {
        collectionDao
            .fetchByLabel("project")
            .filter { it.sourceFk != null }
            .map(this::buildCollection)
    }

    override suspend fun getProject(id: Int): Collection? = log.loggedRead({ "Error in getProject, id: $id" }) {
        buildCollection(
            collectionDao.fetchById(id)
        )
    }

    override suspend fun getProjects(ids: List<Int>): Map<Int, Collection> =
        log.loggedRead({ "Error in getProjects" }) { buildCollections(ids) }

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

    override suspend fun getSourceProjects(): List<Collection> = log.loggedRead({ "Error in getSourceProjects" }) {
        collectionDao
            .fetchByLabel("project")
            .filter { it.sourceFk == null }
            .map(this::buildCollection)
    }

    override suspend fun getRootSources(): List<Collection> = log.loggedRead({ "Error in getRootSources" }) {
        collectionDao
            .fetchAll()
            .filter { it.parentFk == null && it.sourceFk == null }
            .map(this::buildCollection)
    }

    /** Any failure is logged and reads as "not found", as it did under Rx (onErrorComplete). */
    override suspend fun getSource(project: Collection): Collection? = withContext(Dispatchers.IO) {
        try {
            collectionDao.fetchSource(collectionDao.fetchById(project.id))?.let {
                buildCollection(it)
            }
        } catch (e: Throwable) {
            log.error("Error in getSource for collection: $project", e)
            null
        }
    }

    override suspend fun getChildren(collection: Collection): List<Collection> =
        log.loggedRead({ "Error in getChildren for collection: $collection" }) {
            collectionDao
                .fetchChildren(collectionMapper.mapToEntity(collection))
                .map(this::buildCollection)
        }

    override suspend fun getProjectBySlugAndMetadata(slug: String, metadata: ResourceMetadata): Collection =
        log.loggedRead({ "Error in getProjectBySlugAndMetadata for slug: $slug and metadata $metadata" }) {
            collectionDao.fetch(slug, metadata.id)?.let {
                buildCollection(it)
            } ?: throw NullPointerException(
                "A collection matching slug: $slug and metadata: [$metadata] was not found."
            )
        }

    override suspend fun updateSource(collection: Collection, newSource: Collection) =
        databaseWriter.loggedWrite(
            log,
            { "Error in update source for collection: $collection, new source: $newSource" }
        ) {
            val entity = collectionDao.fetchById(collection.id)
            entity.sourceFk = newSource.id
            collectionDao.update(entity)
        }

    override suspend fun updateParent(collection: Collection, newParent: Collection) =
        databaseWriter.loggedWrite(
            log,
            { "Error in updateParent for collection: $collection, new parent: $collection" }
        ) {
            val entity = collectionDao.fetchById(collection.id)
            entity.parentFk = newParent.id
            collectionDao.update(entity)
        }

    override suspend fun insert(collection: Collection): Int =
        databaseWriter.loggedWrite(log, { "Error in insert for collection: $collection" }) {
            collectionDao.insert(collectionMapper.mapToEntity(collection))
        }

    override suspend fun update(obj: Collection) =
        databaseWriter.loggedWrite(log, { "Error in update for collection: $obj" }) {
            val entity = collectionDao.fetchById(obj.id)
            val newEntity = collectionMapper.mapToEntity(obj, entity.parentFk, entity.sourceFk)
            collectionDao.update(newEntity)
        }

    /** One book at a time, in order, as before. */
    override suspend fun deriveProjects(
        rootCollection: Collection,
        language: Language,
        verseByVerse: Boolean,
        mode: ProjectMode
    ): List<Collection> = getChildren(rootCollection).map { sourceCollection ->
        val sourceMetadata = sourceCollection.resourceContainer!!
        deriveProject(
            listOf(sourceMetadata),
            sourceCollection,
            language,
            verseByVerse,
            mode
        )
    }

    override suspend fun deriveProject(
        sourceMetadatas: List<ResourceMetadata>,
        sourceCollection: Collection,
        language: Language,
        verseByVerse: Boolean,
        mode: ProjectMode
    ): Collection = try {
        databaseWriter.write {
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

            collectionMapper.mapFromEntity(
                projectEntity,
                metadataMapper.mapFromEntity(mainDerivedMetadata, language)
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        log.error("Error in deriveProject for source collection: $sourceCollection, language: $language")
        log.error("With:")
        sourceMetadatas.forEach {
            log.error("Metadata: $it")
        }
        log.error("End Metadata", e)
        throw e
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
}
