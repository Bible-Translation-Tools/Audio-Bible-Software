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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.api.persistence.repositories.IContentRepository
import org.bibletranslationtools.otter.common.persistence.database.dao.DaoProvider
import org.bibletranslationtools.otter.common.persistence.entities.ContentEntity
import org.bibletranslationtools.otter.common.persistence.repositories.mapping.ContentMapper
import org.bibletranslationtools.otter.common.persistence.repositories.mapping.MarkerMapper
import org.bibletranslationtools.otter.common.persistence.repositories.mapping.TakeMapper
import java.lang.IllegalStateException
import org.bibletranslationtools.otter.common.persistence.repositories.mapping.CollectionMapper

class ContentRepository(
    database: DaoProvider,
    private val databaseWriter: DatabaseWriter
) : IContentRepository {
    private val logger = LoggerFactory.getLogger(ContentRepository::class.java)

    /**
     * The persistent connections, by chapter. Each replays its latest list and emits every update,
     * equal or not, and has nothing until its first load, as the BehaviorRelay it replaces did.
     */
    private val activeConnections = mutableMapOf<Collection, MutableSharedFlow<List<Content>>>()

    /** Where a connection's first load runs: nothing waits for it, as nothing waited for its subscribe(). */
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val contentDao = database.contentDao
    private val takeDao = database.takeDao
    private val markerDao = database.markerDao
    private val contentTypeDao = database.contentTypeDao
    private val contentMapper: ContentMapper = ContentMapper(contentTypeDao)
    private val collectionMapper = CollectionMapper()
    private val takeMapper: TakeMapper = TakeMapper(database.checkingStatusDao)
    private val markerMapper: MarkerMapper = MarkerMapper()

    override suspend fun getByCollection(collection: Collection): List<Content> =
        logger.loggedRead({ getByCollectionError(collection) }) { loadByCollection(collection) }

    private fun loadByCollection(collection: Collection): List<Content> =
        contentDao
            .fetchByCollectionId(collection.id)
            .map(this::buildContent)
            .filter { !it.bridged }

    private fun getByCollectionError(collection: Collection) = "Error in getByCollection for collection: $collection"

    override fun getByCollectionFlow(collection: Collection): Flow<List<Content>> {
        activeConnections.getOrDefault(collection, null)?.let { return it }

        val connection = connection()
        activeConnections[collection] = connection
        // A failed load is logged, and leaves the connection empty.
        background.launch {
            try {
                connection.tryEmit(loadByCollection(collection))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logger.error(getByCollectionError(collection), e)
            }
        }

        return connection
    }

    /** Keeps only the latest list for a slow collector, so an update never waits on one. */
    private fun connection() = MutableSharedFlow<List<Content>>(
        replay = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    /** The connection's current list, as BehaviorRelay.value gave it: null before the first load. */
    private val MutableSharedFlow<List<Content>>.current: List<Content>?
        get() = replayCache.lastOrNull()

    override suspend fun getCollectionMetaContent(collection: Collection): Content =
        logger.loggedRead({ "Error in getByCollectionMetaContent for collection: $collection" }) {
            contentDao
                .fetchByCollectionIdAndType(collection.id, ContentType.META)
                .map(this::buildContent)
                .minByOrNull { it.start }
                ?: throw IllegalStateException("Missing meta info for chapter.")
        }

    override suspend fun getSources(content: Content): List<Content> =
        logger.loggedRead({ "Error in getSources for content: $content" }) {
            contentDao
                .fetchSources(contentMapper.mapToEntity(content))
                .map(this::buildContent)
        }

    override suspend fun updateSources(content: Content, sourceContents: List<Content>) =
        try {
            databaseWriter.write {
                contentDao.updateSources(
                    contentMapper.mapToEntity(content),
                    sourceContents.map { contentMapper.mapToEntity(it) }
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.error("Error in updateSources for content: $content")
            logger.error("Source Content, Begin:")
            sourceContents.forEach {
                logger.error("$it")
            }
            logger.error("End source content", e)
            throw e
        }

    // Not logged, as before.
    override suspend fun deleteForCollection(chapterCollection: Collection, typeFilter: ContentType?) {
        val typeId = typeFilter?.let {
            contentTypeDao.fetchId(typeFilter)
        }

        activeConnections.getOrDefault(chapterCollection, null)
            ?.let { it.current?.forEach { chunk -> chunk.draftNumber = -1 } }

        databaseWriter.write {
            contentDao.deleteForCollection(
                collectionMapper.mapToEntity(chapterCollection),
                typeId
            )
        }
    }

    override suspend fun delete(obj: Content) =
        databaseWriter.loggedWrite(logger, { "Error in delete for content: $obj" }) {
            contentDao.delete(contentMapper.mapToEntity(obj))
        }

    override suspend fun getAll(): List<Content> = logger.loggedRead({ "Error in getAll" }) {
        contentDao
            .fetchAll()
            .map(this::buildContent)
            .filter {
                if (it.bridged) {
                    logger.info("Ignoring bridged content: ${it}")
                }
                !it.bridged
            }
    }

    override suspend fun insertForCollection(contentList: List<Content>, collection: Collection): List<Content> {
        val contentsAfterInsertion =
            databaseWriter.loggedWrite(logger, { "Error in insertForCollection for collection: $collection" }) {
                contentList.forEach { content ->
                    val id = contentDao.insert(
                        contentMapper
                            .mapToEntity(content, collection.id)
                            .apply { collectionFk = collection.id }
                    )
                    content.id = id
                }
                // Read back in the same transaction. Logged as a read too, as before.
                try {
                    loadByCollection(collection)
                } catch (e: Throwable) {
                    logger.error(getByCollectionError(collection), e)
                    throw e
                }
            }
        activeConnections.getOrDefault(collection, null)
            ?.tryEmit(contentsAfterInsertion)

        return contentsAfterInsertion
    }

    /**
     * Bulk update. The entities are mapped without a `collectionFk`, which leaves
     * `ContentMapper.mapToEntity`'s default of 0 in the entity — harmless here, because
     * [ContentDao.updateAll] deliberately does not write `collection_fk` (unlike [ContentDao.update],
     * which does, and which is why [update] re-reads the existing row before mapping).
     */
    override suspend fun updateAll(content: List<Content>) =
        databaseWriter.loggedWrite(logger, { "Error in updateAll for ${content.size} content row(s)" }) {
            val entities = content.map { obj ->
                contentMapper.mapToEntity(obj)
            }
            contentDao.updateAll(entities)
        }

    // Not logged, as before.
    override suspend fun linkDerivedToSource(derivedContents: List<Content>, sourceContents: List<Content>) =
        databaseWriter.write {
            derivedContents.forEach { derived ->
                sourceContents.forEach { source ->
                    if (derived.labelKey == source.labelKey && derived.type == source.type) {
                        contentDao.linkDerivative(derived.id, source.id)
                    }
                }
            }
        }

    override suspend fun update(obj: Content) {
        val collectionFk = databaseWriter.loggedWrite(logger, { "Error in update for content: $obj" }) {
            val existing = contentDao.fetchById(obj.id)
            val entity = contentMapper.mapToEntity(obj)
            // Make sure we don't overwrite the collection relationship
            entity.collectionFk = existing.collectionFk
            contentDao.update(entity)
            entity.collectionFk
        }
        updateConnection(obj, collectionFk)
    }

    /**
     * Updates the content stored inside the active connections.
     * Calls this method when making a change to the content in the database
     * to avoid out-of-sync between the database and connections.
     */
    private fun updateConnection(
        newContent: Content,
        collectionId: Int
    ) {
        activeConnections.keys.find { it.id == collectionId }?.let { collection ->
            activeConnections[collection]?.let { connection ->
                connection.current?.find {
                    it.id == newContent.id
                }?.let { contentInRelay ->
                    contentInRelay.apply {
                        sort = newContent.sort
                        labelKey = newContent.labelKey
                        start = newContent.start
                        end = newContent.end
                        selectedTake = newContent.selectedTake
                        text = newContent.text
                        format = newContent.format
                        type = newContent.type
                        draftNumber = newContent.draftNumber
                        bridged = newContent.bridged
                    }
                }
            }
        }
    }

    private fun buildContent(entity: ContentEntity): Content {
        // No fetchSources() here. It ran TWO queries per content row — one over CONTENT_DERIVATIVE
        // and one over CONTENT_ENTITY — and assigned the result to a local that was never read;
        // mapFromEntity takes only (entity, selectedTake). That made loading a chapter O(rows)
        // round trips for nothing, and this database is configured with
        // StatementType.STATIC_STATEMENT, so every one of them was a fresh SQL parse rather than a
        // reused prepared statement.
        val selectedTake = entity
            .selectedTakeFk?.let { selectedTakeFk ->
                // Retrieve the markers
                val markers = markerDao
                    .fetchByTakeId(selectedTakeFk)
                    .map(markerMapper::mapFromEntity)
                takeMapper.mapFromEntity(takeDao.fetchById(selectedTakeFk), markers)
            }
        return contentMapper.mapFromEntity(entity, selectedTake)
    }
}
