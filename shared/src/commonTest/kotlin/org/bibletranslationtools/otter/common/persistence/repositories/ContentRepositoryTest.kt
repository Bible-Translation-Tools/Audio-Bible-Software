package org.bibletranslationtools.otter.common.persistence.repositories

import io.mockk.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.test.runTest
import org.bibletranslationtools.otter.common.persistence.database.dao.DaoProvider
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.persistence.database.dao.ContentTypeDao
import org.bibletranslationtools.otter.common.persistence.database.dao.CheckingStatusDao
import org.bibletranslationtools.otter.common.persistence.database.dao.ContentDao
import org.bibletranslationtools.otter.common.persistence.database.dao.MarkerDao
import org.bibletranslationtools.otter.common.persistence.database.dao.TakeDao
import org.bibletranslationtools.otter.common.persistence.entities.ContentEntity
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ContentRepositoryTest {

    private val db = mockk<DaoProvider>()
    private val contentDao = mockk<ContentDao>()
    private val takeDao = mockk<TakeDao>()
    private val markerDao = mockk<MarkerDao>()
    private val contentTypeDao = mockk<ContentTypeDao>()
    private val checkingStatusDao = mockk<CheckingStatusDao>()

    private lateinit var repository: ContentRepository

    @BeforeTest
    fun setup() {
        every { db.contentDao } returns contentDao
        every { db.takeDao } returns takeDao
        every { db.markerDao } returns markerDao
        every { db.contentTypeDao } returns contentTypeDao
        every { db.checkingStatusDao } returns checkingStatusDao
        
        every { contentTypeDao.fetchId(any()) } returns 1
        every { contentTypeDao.fetchForId(any()) } returns org.bibletranslationtools.otter.common.data.primitives.ContentType.TEXT
        every { checkingStatusDao.fetchId(any()) } returns 1
        
        repository = ContentRepository(db, testWriter(db))
    }

    @Test
    fun testByCollectionSuspend() = runTest {
        val collection = mockk<Collection>(relaxed = true)
        val entity = mockk<ContentEntity>(relaxed = true)
        
        every { collection.id } returns 1
        every { contentDao.fetchByCollectionId(any()) } returns listOf(entity)
        every { contentDao.fetchSources(any()) } returns emptyList()
        every { entity.selectedTakeFk } returns null
        
        val result = repository.getByCollection(collection)
        assertEquals(1, result.size)
        verify { contentDao.fetchByCollectionId(any()) }
    }

    @Test
    fun testGetByCollectionFlow() = runTest {
        val collection = mockk<Collection>(relaxed = true)
        val entity = mockk<ContentEntity>(relaxed = true)
        
        every { collection.id } returns 1
        every { contentDao.fetchByCollectionId(any()) } returns listOf(entity)
        every { contentDao.fetchSources(any()) } returns emptyList()
        every { entity.selectedTakeFk } returns null

        val flow = repository.getByCollectionFlow(collection)
        val result = flow.first()
        
        assertEquals(1, result.size)
    }

    @Test
    fun testUpdateSuspend() = runTest {
        val content = mockk<Content>(relaxed = true)
        val entity = mockk<ContentEntity>(relaxed = true)
        
        every { content.id } returns 1
        every { contentDao.fetchById(any()) } returns entity
        every { contentDao.update(any()) } just Runs

        repository.update(content)
        verify { contentDao.update(any()) }
    }

    private fun chapter() = mockk<Collection>(relaxed = true) { every { id } returns 1 }

    private fun row() = mockk<ContentEntity>(relaxed = true) { every { selectedTakeFk } returns null }

    // As with the relay: a failed first load is logged and leaves the connection with nothing.
    @Test
    fun `a failed first load leaves the connection empty`() = runBlocking {
        every { contentDao.fetchByCollectionId(any()) } throws IllegalStateException("database closed")

        val flow = repository.getByCollectionFlow(chapter())

        assertNull(withTimeoutOrNull(500) { flow.first() })
    }

    @Test
    fun `inserting into a chapter updates its connection`() = runBlocking {
        val chapter = chapter()
        every { contentDao.fetchByCollectionId(any()) } returnsMany listOf(listOf(row()), listOf(row(), row()))
        every { contentDao.insert(any()) } returns 5
        val flow = repository.getByCollectionFlow(chapter)
        withTimeout(10_000) { flow.first() }

        repository.insertForCollection(
            listOf(Content(sort = 2, labelKey = "verse", start = 2, end = 2, text = null, format = null,
                type = org.bibletranslationtools.otter.common.data.primitives.ContentType.TEXT, draftNumber = 1)),
            chapter
        )

        assertEquals(2, withTimeout(10_000) { flow.first() }.size)
    }
}
