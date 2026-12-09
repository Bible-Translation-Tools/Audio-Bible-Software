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
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.domain.mapper.mapToMetadata
import org.bibletranslationtools.otter.common.api.persistence.repositories.IResourceMetadataRepository
import org.bibletranslationtools.otter.common.persistence.database.dao.DaoProvider
import org.bibletranslationtools.otter.common.persistence.entities.ResourceMetadataEntity
import org.bibletranslationtools.otter.common.persistence.repositories.mapping.LanguageMapper
import org.bibletranslationtools.otter.common.persistence.repositories.mapping.ResourceMetadataMapper
import org.wycliffeassociates.resourcecontainer.ResourceContainer

class ResourceMetadataRepository(
    database: DaoProvider,
    private val databaseWriter: DatabaseWriter,
    private val metadataMapper: ResourceMetadataMapper = ResourceMetadataMapper(),
    private val languageMapper: LanguageMapper = LanguageMapper()
) : IResourceMetadataRepository {
    private val logger = LoggerFactory.getLogger(ResourceMetadataRepository::class.java)

    private val resourceMetadataDao = database.resourceMetadataDao
    private val languageDao = database.languageDao

    override suspend fun exists(metadata: ResourceMetadata): Boolean =
        logger.loggedRead({ "Error in exists for metadata: $metadata" }) {
            val languageSlug = metadata.language.slug
            val languageFk = languageDao.fetchBySlug(languageSlug)?.id
                ?: throw NullPointerException("Could not find language with slug $$languageSlug.")
            resourceMetadataDao.exists(languageFk, metadata.identifier, metadata.version, metadata.creator)
        }

    override suspend fun exists(predicate: (ResourceMetadata) -> Boolean): Boolean =
        logFailure(logger, { "Error in checking metadata exists." }) {
            getAll().any(predicate)
        }

    override suspend fun get(metadata: ResourceMetadata): ResourceMetadata =
        logger.loggedRead({ "Error in get for metadata: $metadata" }) {
            val languageEntity = languageDao.fetchBySlug(metadata.language.slug)
                ?: throw NullPointerException("Could not find language with slug ${metadata.language.slug}.")

            val metadataEntity = resourceMetadataDao.fetch(
                languageEntity.id,
                metadata.identifier,
                metadata.version,
                metadata.creator
            )!!
            metadataMapper.mapFromEntity(metadataEntity, languageMapper.mapFromEntity(languageEntity))
        }

    override suspend fun insert(metadata: ResourceMetadata): Int =
        databaseWriter.loggedWrite(logger, { "Error in insert for metadata: $metadata" }) {
            resourceMetadataDao.insert(metadataMapper.mapToEntity(metadata))
        }

    override suspend fun getAll(): List<ResourceMetadata> = logger.loggedRead({ "Error in getAll" }) {
        resourceMetadataDao
            .fetchAll()
            .map(this::buildMetadata)
    }

    override suspend fun getAllSources(): List<ResourceMetadata> = logger.loggedRead({ "Error in getAllSources" }) {
        resourceMetadataDao
            .fetchAll()
            .filter { it.derivedFromFk == null }
            .map(this::buildMetadata)
    }

    override suspend fun getAllDerivatives(metadata: ResourceMetadata): List<ResourceMetadata> =
        logger.loggedRead({ "Error in getAllDerivatives" }) {
            resourceMetadataDao
                .fetchAll()
                .filter { it.derivedFromFk == metadata.id }
                .map(this::buildMetadata)
        }

    override suspend fun getSource(metadata: ResourceMetadata): ResourceMetadata? =
        logger.loggedRead({ "Error in getSource for metadata: $metadata" }) {
            resourceMetadataDao.fetchById(metadata.id)!!.derivedFromFk
                ?.let { buildMetadata(resourceMetadataDao.fetchById(it)!!) }
        }

    override suspend fun getLinked(metadata: ResourceMetadata): List<ResourceMetadata> =
        logger.loggedRead({ "Error in getLinked for metadata: $metadata" }) {
            resourceMetadataDao
                .fetchLinks(metadata.id)
                .map(this::buildMetadata)
        }

    override suspend fun updateSource(metadata: ResourceMetadata, source: ResourceMetadata?) =
        databaseWriter.loggedWrite(logger, { "Error in updateSource for metadata: $metadata, source: $source" }) {
            val updated = metadataMapper.mapToEntity(metadata, source?.id)
            resourceMetadataDao.update(updated)
        }

    override suspend fun update(obj: ResourceMetadata) =
        databaseWriter.loggedWrite(logger, { "Error in update for metadata: $obj" }) {
            val existing = resourceMetadataDao.fetchById(obj.id)
                ?: throw NullPointerException("Resource metadata id ${obj.id} not found.")
            val updated = metadataMapper.mapToEntity(obj, existing.derivedFromFk)
            resourceMetadataDao.update(updated)
        }

    /**
     * A failure to read [rc]'s language fails the call. A failure to save the update is logged by
     * [update] and then dropped, as it was when this ignored what Completable.blockingGet() returned.
     */
    override suspend fun update(metadata: ResourceMetadata, rc: ResourceContainer) {
        val updatedMetadata = withContext(Dispatchers.IO) {
            val language = LanguageMapper()
                .mapFromEntity(languageDao.fetchBySlug(rc.manifest.dublinCore.language.identifier)!!)
            val mappedMetadata = rc.manifest.dublinCore.mapToMetadata(rc.file, language)
            mappedMetadata.copy(
                id = metadata.id,
                path = metadata.path // Don't update the path, the RC could be a different file from the internal RC
            )
        }
        try {
            update(updatedMetadata)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }

    override suspend fun addLink(firstMetadata: ResourceMetadata, secondMetadata: ResourceMetadata) =
        databaseWriter.loggedWrite(
            logger,
            { "Error in addLink for first: $firstMetadata, second: $secondMetadata" }
        ) {
            resourceMetadataDao.addLink(firstMetadata.id, secondMetadata.id)
        }

    override suspend fun removeLink(firstMetadata: ResourceMetadata, secondMetadata: ResourceMetadata) =
        databaseWriter.loggedWrite(
            logger,
            { "Error in removeLink for first: $firstMetadata, second: $secondMetadata" }
        ) {
            resourceMetadataDao.removeLink(firstMetadata.id, secondMetadata.id)
        }

    override suspend fun delete(obj: ResourceMetadata) =
        databaseWriter.loggedWrite(logger, { "Error in delete for metadata: $obj" }) {
            resourceMetadataDao.delete(metadataMapper.mapToEntity(obj))
        }

    private fun buildMetadata(entity: ResourceMetadataEntity): ResourceMetadata {
        val languageEntity = languageDao.fetchById(entity.languageFk)
            ?: throw NullPointerException("Could not find language with id ${entity.languageFk}.")
        val language = languageMapper
            .mapFromEntity(languageEntity)
        return metadataMapper.mapFromEntity(entity, language)
    }
}
