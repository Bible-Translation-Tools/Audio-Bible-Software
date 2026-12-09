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

    private fun existsRx(metadata: ResourceMetadata): Single<Boolean> {
        return Single
            .fromCallable {
                val languageSlug = metadata.language.slug
                val languageFk = languageDao.fetchBySlug(languageSlug)?.id
                    ?: throw NullPointerException("Could not find language with slug $$languageSlug.")
                resourceMetadataDao.exists(languageFk, metadata.identifier, metadata.version, metadata.creator)
            }
            .doOnError { e ->
                logger.error("Error in exists for metadata: $metadata", e)
            }
            .subscribeOn(Schedulers.io())
    }

    private fun existsRx(predicate: (ResourceMetadata) -> Boolean): Single<Boolean> {
        return getAllRx()
            .map { list -> list.any(predicate) }
            .doOnError { e ->
                logger.error("Error in checking metadata exists.", e)
            }
            .subscribeOn(Schedulers.io())
    }

    private fun getRx(metadata: ResourceMetadata): Single<ResourceMetadata> {
        return Single
            .fromCallable {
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
            .doOnError { e ->
                logger.error("Error in get for metadata: $metadata", e)
            }
            .subscribeOn(Schedulers.io())
    }

    private fun insertRx(metadata: ResourceMetadata): Single<Int> {
        return Single
            .fromCallable {
                resourceMetadataDao.insert(metadataMapper.mapToEntity(metadata))
            }
            .doOnError { e ->
                logger.error("Error in insert for metadata: $metadata", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    private fun getAllRx(): Single<List<ResourceMetadata>> {
        return Single
            .fromCallable {
                resourceMetadataDao
                    .fetchAll()
                    .map(this::buildMetadata)
            }
            .doOnError { e ->
                logger.error("Error in getAll", e)
            }
            .subscribeOn(Schedulers.io())
    }

    private fun getAllSourcesRx(): Single<List<ResourceMetadata>> {
        return Single
            .fromCallable {
                resourceMetadataDao
                    .fetchAll()
                    .filter { it.derivedFromFk == null }
                    .map(this::buildMetadata)
            }
            .doOnError { e ->
                logger.error("Error in getAllSources", e)
            }
            .subscribeOn(Schedulers.io())
    }

    private fun getAllDerivativesRx(metadata: ResourceMetadata): Single<List<ResourceMetadata>> {
        return Single
            .fromCallable {
                resourceMetadataDao
                    .fetchAll()
                    .filter { it.derivedFromFk == metadata.id }
                    .map(this::buildMetadata)
            }
            .doOnError { e ->
                logger.error("Error in getAllDerivatives", e)
            }
            .subscribeOn(Schedulers.io())
    }

    private fun getSourceRx(metadata: ResourceMetadata): Maybe<ResourceMetadata> {
        return Maybe
            .fromCallable {
                resourceMetadataDao.fetchById(metadata.id)!!.derivedFromFk
            }
            .map { buildMetadata(resourceMetadataDao.fetchById(it)!!) }
            .doOnError { e ->
                logger.error("Error in getSource for metadata: $metadata", e)
            }
            .subscribeOn(Schedulers.io())
    }

    private fun getLinkedRx(metadata: ResourceMetadata): Single<List<ResourceMetadata>> {
        return Single
            .fromCallable {
                resourceMetadataDao
                    .fetchLinks(metadata.id)
                    .map(this::buildMetadata)
            }
            .doOnError { e ->
                logger.error("Error in getLinked for metadata: $metadata", e)
            }
            .subscribeOn(Schedulers.io())
    }

    private fun updateSourceRx(metadata: ResourceMetadata, source: ResourceMetadata?): Completable {
        return Completable
            .fromAction {
                val updated = metadataMapper.mapToEntity(metadata, source?.id)
                resourceMetadataDao.update(updated)
            }
            .doOnError { e ->
                logger.error("Error in updateSource for metadata: $metadata, source: $source", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    private fun updateRx(obj: ResourceMetadata): Completable {
        return Completable
            .fromAction {
                val existing = resourceMetadataDao.fetchById(obj.id)
                    ?: throw NullPointerException("Resource metadata id ${obj.id} not found.")
                val updated = metadataMapper.mapToEntity(obj, existing.derivedFromFk)
                resourceMetadataDao.update(updated)
            }
            .doOnError { e ->
                logger.error("Error in update for metadata: $obj", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    private fun updateRx(metadata: ResourceMetadata, rc: ResourceContainer): Completable {
        return Completable.fromAction {
            val language = LanguageMapper()
                .mapFromEntity(languageDao.fetchBySlug(rc.manifest.dublinCore.language.identifier)!!)
            val mappedMetadata = rc.manifest.dublinCore.mapToMetadata(rc.file, language)
            val updatedMetadata = mappedMetadata.copy(
                id = metadata.id,
                path = metadata.path // Don't update the path, the RC could be a different file from the internal RC
            )
            updateRx(updatedMetadata).blockingGet()
        }
    }

    private fun addLinkRx(firstMetadata: ResourceMetadata, secondMetadata: ResourceMetadata): Completable {
        return Completable
            .fromAction {
                resourceMetadataDao.addLink(firstMetadata.id, secondMetadata.id)
            }
            .doOnError { e ->
                logger.error("Error in addLink for first: $firstMetadata, second: $secondMetadata", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    private fun removeLinkRx(firstMetadata: ResourceMetadata, secondMetadata: ResourceMetadata): Completable {
        return Completable
            .fromAction {
                resourceMetadataDao.removeLink(firstMetadata.id, secondMetadata.id)
            }
            .doOnError { e ->
                logger.error("Error in removeLink for first: $firstMetadata, second: $secondMetadata", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    private fun deleteRx(obj: ResourceMetadata): Completable {
        return Completable
            .fromAction {
                resourceMetadataDao.delete(metadataMapper.mapToEntity(obj))
            }
            .doOnError { e ->
                logger.error("Error in delete for metadata: $obj", e)
            }
            .subscribeOn(databaseWriter.scheduler)
    }

    override suspend fun getAll(): List<ResourceMetadata> = getAllRx().await()
    override suspend fun update(obj: ResourceMetadata) = updateRx(obj).await()
    override suspend fun delete(obj: ResourceMetadata) = deleteRx(obj).await()

    override suspend fun exists(metadata: ResourceMetadata): Boolean = existsRx(metadata).await()
    override suspend fun exists(predicate: (ResourceMetadata) -> Boolean): Boolean = existsRx(predicate).await()
    override suspend fun get(metadata: ResourceMetadata): ResourceMetadata = getRx(metadata).await()
    override suspend fun insert(metadata: ResourceMetadata): Int = insertRx(metadata).await()
    override suspend fun update(metadata: ResourceMetadata, rc: ResourceContainer) = updateRx(metadata, rc).await()
    override suspend fun updateSource(metadata: ResourceMetadata, source: ResourceMetadata?) = updateSourceRx(metadata, source).await()
    override suspend fun getSource(metadata: ResourceMetadata): ResourceMetadata? = getSourceRx(metadata).awaitSingleOrNull()
    override suspend fun getAllSources(): List<ResourceMetadata> = getAllSourcesRx().await()
    override suspend fun getAllDerivatives(metadata: ResourceMetadata): List<ResourceMetadata> = getAllDerivativesRx(metadata).await()
    override suspend fun addLink(firstMetadata: ResourceMetadata, secondMetadata: ResourceMetadata) = addLinkRx(firstMetadata, secondMetadata).await()
    override suspend fun removeLink(firstMetadata: ResourceMetadata, secondMetadata: ResourceMetadata) = removeLinkRx(firstMetadata, secondMetadata).await()
    override suspend fun getLinked(metadata: ResourceMetadata): List<ResourceMetadata> = getLinkedRx(metadata).await()

    private fun buildMetadata(entity: ResourceMetadataEntity): ResourceMetadata {
        val languageEntity = languageDao.fetchById(entity.languageFk)
            ?: throw NullPointerException("Could not find language with id ${entity.languageFk}.")
        val language = languageMapper
            .mapFromEntity(languageEntity)
        return metadataMapper.mapFromEntity(entity, language)
    }
}
