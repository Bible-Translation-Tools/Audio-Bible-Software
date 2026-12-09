package org.bibletranslationtools.otter.common.persistence.repositories

import io.mockk.*
import io.reactivex.Single
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.test.runTest
import org.bibletranslationtools.otter.common.persistence.database.dao.DaoProvider
import org.bibletranslationtools.otter.common.api.persistence.IDirectoryProvider
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.persistence.database.dao.CollectionDao
import org.bibletranslationtools.otter.common.persistence.database.dao.ContentDao
import org.bibletranslationtools.otter.common.persistence.database.dao.ResourceMetadataDao
import org.bibletranslationtools.otter.common.persistence.database.dao.LanguageDao
import org.bibletranslationtools.otter.common.persistence.database.dao.WorkbookTypeDao
import org.bibletranslationtools.otter.common.persistence.repositories.mapping.CollectionMapper
import org.bibletranslationtools.otter.common.persistence.repositories.mapping.LanguageMapper
import org.bibletranslationtools.otter.common.persistence.repositories.mapping.ResourceMetadataMapper
import org.bibletranslationtools.otter.common.persistence.entities.CollectionEntity
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CollectionRepositoryTest {

    private val db = mockk<DaoProvider>()
    private val directoryProvider = mockk<IDirectoryProvider>()
    private val collectionMapper = mockk<CollectionMapper>()
    private val metadataMapper = mockk<ResourceMetadataMapper>()
    private val languageMapper = mockk<LanguageMapper>()

    private val collectionDao = mockk<CollectionDao>()
    private val contentDao = mockk<ContentDao>()
    private val metadataDao = mockk<ResourceMetadataDao>()
    private val languageDao = mockk<LanguageDao>()
    private val workbookTypeDao = mockk<WorkbookTypeDao>()
    private val takeDao = mockk<org.bibletranslationtools.otter.common.persistence.database.dao.TakeDao>()
    private val resourceLinkDao = mockk<org.bibletranslationtools.otter.common.persistence.database.dao.ResourceLinkDao>()

    private lateinit var repository: CollectionRepository

    @BeforeTest
    fun setup() {
        mockkStatic(Schedulers::class)
        every { Schedulers.io() } returns Schedulers.trampoline()

        every { db.collectionDao } returns collectionDao
        every { db.contentDao } returns contentDao
        every { db.resourceMetadataDao } returns metadataDao
        every { db.languageDao } returns languageDao
        every { db.workbookTypeDao } returns workbookTypeDao
        every { db.takeDao } returns takeDao
        every { db.resourceLinkDao } returns resourceLinkDao

        repository = CollectionRepository(
            db,
            testWriter(db),
            directoryProvider,
            collectionMapper,
            metadataMapper,
            languageMapper
        )
    }

    @Test
    fun testGetAllSuspend() = runTest {
        val entity = mockk<CollectionEntity>(relaxed = true)
        val collection = mockk<Collection>()
        
        every { collectionDao.fetchAll() } returns listOf(entity)
        // buildCollection uses multiple DAOs and mappers internally.
        // We can just spy buildCollection or mock all its internal calls.
        
        val spy = spyk(repository, recordPrivateCalls = true)
        // Need to use internal call mocking or mock everything buildCollection calls.
        // Let's mock the mapper call instead.
        
        every { collectionMapper.mapFromEntity(entity, any()) } returns collection
        every { metadataDao.fetchById(any()) } returns mockk(relaxed = true)
        every { metadataMapper.mapFromEntity(any(), any()) } returns mockk(relaxed = true)
        every { languageDao.fetchById(any()) } returns mockk(relaxed = true)
        every { languageMapper.mapFromEntity(any()) } returns mockk(relaxed = true)

        val result = repository.getAll()
        assertEquals(1, result.size)
        verify { collectionDao.fetchAll() }
    }

    @Test
    fun testInsertSuspend() = runTest {
        val collection = mockk<Collection>()
        val entity = mockk<CollectionEntity>()
        val expectedId = 1
        
        every { collectionMapper.mapToEntity(collection) } returns entity
        every { collectionDao.insert(entity) } returns expectedId
        
        val result = repository.insert(collection)
        assertEquals(expectedId, result)
        verify { collectionDao.insert(entity) }
    }

    // Kept from Rx's onErrorComplete(): a failed lookup reads as "no derived project".
    @Test
    fun `a failed derived project lookup reads as not found`() = runTest {
        val source = mockk<Collection> { every { id } returns 7 }
        every { collectionDao.fetchByLabel("project") } throws IllegalStateException("database closed")

        assertNull(repository.getDerivedProject(source))
    }

    // Kept from Rx's onErrorComplete(): a failed lookup reads as "no source".
    @Test
    fun `a failed source lookup reads as not found`() = runTest {
        val project = mockk<Collection>(relaxed = true) { every { id } returns 7 }
        every { collectionDao.fetchById(7) } throws IllegalStateException("database closed")

        assertNull(repository.getSource(project))
    }
}
