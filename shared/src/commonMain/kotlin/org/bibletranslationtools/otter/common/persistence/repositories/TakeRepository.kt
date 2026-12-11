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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.data.primitives.Take
import org.bibletranslationtools.otter.common.api.persistence.repositories.ITakeRepository
import org.bibletranslationtools.otter.common.persistence.database.dao.DaoProvider
import org.bibletranslationtools.otter.common.persistence.entities.TakeEntity
import org.bibletranslationtools.otter.common.persistence.repositories.mapping.CollectionMapper
import org.bibletranslationtools.otter.common.persistence.repositories.mapping.MarkerMapper
import org.bibletranslationtools.otter.common.persistence.repositories.mapping.TakeMapper
import java.io.File
import java.time.LocalDate

class TakeRepository(
    private val database: DaoProvider,
    private val databaseWriter: DatabaseWriter,
    private val markerMapper: MarkerMapper,
    private val collectionMapper: CollectionMapper
) : ITakeRepository {

    private val logger = LoggerFactory.getLogger(TakeRepository::class.java)
    private val takeMapper = TakeMapper(database.checkingStatusDao)

    private val takeDao = database.takeDao
    private val markerDao = database.markerDao
    private val contentDao = database.contentDao
    private val contentTypeDao = database.contentTypeDao

    /** Delete the DB record. Instead of this, consider using {@see markDeleted} to set the deleted timestamp. */
    override suspend fun delete(obj: Take) =
        databaseWriter.loggedWrite(logger, { "Error in delete with take: $obj" }) {
            takeDao.delete(takeMapper.mapToEntity(obj))
        }

    override suspend fun deleteForContent(content: Content) =
        databaseWriter.loggedWrite(logger, { "Error in deleteForContent: $content\n" }) {
            takeDao
                .fetchByContentId(content.id, true)
                .forEach {
                    takeDao.delete(it)
                }
        }

    /** Set the deleted timestamp to now. */
    override suspend fun markDeleted(take: Take) =
        databaseWriter.loggedWrite(logger, { "Error in markDeleted with take: $take" }) {
            val withDeletionFlag = take.copy(deleted = LocalDate.now())
            takeDao.update(takeMapper.mapToEntity(withDeletionFlag))
        }

    override suspend fun getAll(): List<Take> = logger.loggedRead({ "Error in getAll" }) {
        takeDao
            .fetchAll()
            .map(this::buildTake)
    }

    override suspend fun getByContent(content: Content, includeDeleted: Boolean): List<Take> =
        logger.loggedRead({ "Error in getByContent for content: $content, includeDeleted: $includeDeleted" }) {
            takeDao
                .fetchByContentId(content.id, includeDeleted)
                .map(this::buildTake)
        }

    override suspend fun insertForContent(take: Take, content: Content): Int =
        databaseWriter.loggedWrite(logger, { "Error in insertForContent with take: $take and content $content" }) {
            val takeId = takeDao.insert(takeMapper.mapToEntity(take, content.id))
            // Insert the markers
            take.markers.forEach {
                val entity = markerMapper.mapToEntity(it, takeId)
                entity.id = 0
                markerDao.insert(entity)
            }
            takeId
        }

    override suspend fun update(obj: Take) =
        databaseWriter.loggedWrite(logger, { "Error in update for take: $obj" }) {
            val existing = takeDao.fetchById(obj.id)
            val entity = takeMapper.mapToEntity(obj, existing.contentFk)
            takeDao.update(entity)

            // Delete and replace markers
            markerDao
                .fetchByTakeId(obj.id)
                .forEach {
                    markerDao.delete(it)
                }

            obj.markers.forEach {
                val markerEntity = markerMapper.mapToEntity(it, obj.id)
                markerEntity.id = 0
                markerDao.insert(markerEntity)
            }
        }

    override suspend fun removeNonExistentTakes() =
        databaseWriter.loggedWrite(logger, { "Error in removeNonExistentTakes" }) {
            val takes = takeDao.fetchAll()
            for (take in takes) {
                val takeFile = File(take.filepath)
                if (!takeFile.exists()) {
                    // Take does not exist anymore
                    // Reset the selected take if necessary to satisfy foreign key constraints
                    val content = contentDao.fetchById(take.contentFk)
                    if (content.selectedTakeFk == take.id) content.selectedTakeFk = null
                    contentDao.update(content)
                    // Remove the take from the database
                    takeDao.delete(take)
                }
            }
        }

    override suspend fun getSoftDeletedTakes(project: Collection): List<Take> =
        logger.loggedRead({ "Error in getSoftDeletedTakes for collection: $project" }) {
            takeDao.fetchSoftDeletedTakes(collectionMapper.mapToEntity(project))
                .map(this::buildTake)
        }

    /**
     * Not logged, as before. Now one transaction: if a row can't be deleted, the rows already
     * deleted come back, though their files are gone. A take whose file is missing is cleared by
     * [removeNonExistentTakes].
     */
    override suspend fun deleteExpiredTakes(expiry: Int) = databaseWriter.write {
        val takes = takeDao.fetchSoftDeletedTakes()
        val expired = LocalDate.now().minusDays(expiry.toLong())
        logger.info("Deleting soft deleted takes on or before: $expired")
        takes.forEach { take ->
            take.deletedTs?.let { timestamp ->
                val parsed = LocalDate.parse(timestamp)
                if (parsed.isBefore(expired) || parsed.isEqual(expired)) {
                    logger.info("Deleting: ${take.filename}, soft delete date is: ${take.deletedTs}")
                    File(take.filepath).delete()
                    takeDao.delete(take)
                }
            }
        }
    }

    override suspend fun getByCollection(chapterCollection: Collection, includeDeleted: Boolean): List<Take> =
        logger.loggedRead(
            { "Error in getByCollection for collection: $chapterCollection, includeDeleted: $includeDeleted" }
        ) {
            takeDao
                .fetchByCollectionId(chapterCollection.id, includeDeleted)
                .map(this::buildTake)
        }

    // Not logged, as before.
    override suspend fun getContentType(take: Take): ContentType = withContext(Dispatchers.IO) {
        val contentId = takeDao.fetchById(take.id).contentFk
        val content = contentDao.fetchById(contentId)
        // Rx failed a null result with a NullPointerException too.
        contentTypeDao.fetchForId(content.type_fk)
            ?: throw NullPointerException("No content type ${content.type_fk} for take ${take.id}")
    }

    private fun buildTake(entity: TakeEntity): Take {
        val markers = markerDao
            .fetchByTakeId(entity.id)
            .map { markerMapper.mapFromEntity(it) }
        return takeMapper.mapFromEntity(entity, markers)
    }
}
