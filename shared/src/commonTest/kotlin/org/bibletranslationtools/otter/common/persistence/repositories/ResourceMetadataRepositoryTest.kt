package org.bibletranslationtools.otter.common.persistence.repositories

import io.mockk.*
import io.reactivex.Single
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.test.runTest
import org.bibletranslationtools.otter.common.persistence.database.dao.DaoProvider
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.persistence.database.dao.ResourceMetadataDao
import org.bibletranslationtools.otter.common.persistence.database.dao.LanguageDao
import org.bibletranslationtools.otter.common.persistence.repositories.mapping.LanguageMapper
import org.bibletranslationtools.otter.common.persistence.repositories.mapping.ResourceMetadataMapper
import org.bibletranslationtools.otter.common.persistence.entities.LanguageEntity
import org.bibletranslationtools.otter.common.persistence.entities.ResourceMetadataEntity
import org.wycliffeassociates.resourcecontainer.ResourceContainer
import org.wycliffeassociates.resourcecontainer.entity.Checking
import org.wycliffeassociates.resourcecontainer.entity.Manifest
import org.wycliffeassociates.resourcecontainer.entity.dublincore
import org.wycliffeassociates.resourcecontainer.entity.language
import java.io.File
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ResourceMetadataRepositoryTest {

    private val db = mockk<DaoProvider>()
    private val resourceMetadataDao = mockk<ResourceMetadataDao>()
    private val languageDao = mockk<LanguageDao>()
    private val metadataMapper = mockk<ResourceMetadataMapper>()
    private val languageMapper = mockk<LanguageMapper>()

    private lateinit var repository: ResourceMetadataRepository

    @BeforeTest
    fun setup() {
        mockkStatic(Schedulers::class)
        every { Schedulers.io() } returns Schedulers.trampoline()

        every { db.resourceMetadataDao } returns resourceMetadataDao
        every { db.languageDao } returns languageDao

        repository = ResourceMetadataRepository(db, testWriter(db), metadataMapper, languageMapper)
    }

    @Test
    fun testExistsSuspend() = runTest {
        val metadata = mockk<ResourceMetadata>(relaxed = true)
        val languageEntity = mockk<LanguageEntity>(relaxed = true)
        
        every { metadata.language.slug } returns "en"
        every { languageDao.fetchBySlug("en") } returns languageEntity
        every { languageEntity.id } returns 1
        every { resourceMetadataDao.exists(1, any(), any(), any()) } returns true
        
        val result = repository.exists(metadata)
        assertTrue(result)
        verify { resourceMetadataDao.exists(1, any(), any(), any()) }
    }

    @Test
    fun testGetAllSuspend() = runTest {
        val entity = mockk<ResourceMetadataEntity>(relaxed = true)
        val languageEntity = mockk<LanguageEntity>(relaxed = true)
        val language = mockk<Language>()
        val metadata = mockk<ResourceMetadata>()
        
        every { resourceMetadataDao.fetchAll() } returns listOf(entity)
        every { languageDao.fetchById(any()) } returns languageEntity
        every { languageMapper.mapFromEntity(languageEntity) } returns language
        every { metadataMapper.mapFromEntity(entity, language) } returns metadata
        
        val result = repository.getAll()
        assertEquals(1, result.size)
    }

    @Test
    fun testInsertSuspend() = runTest {
        val metadata = mockk<ResourceMetadata>()
        val entity = mockk<ResourceMetadataEntity>()
        val expectedId = 123
        
        every { metadataMapper.mapToEntity(metadata) } returns entity
        every { resourceMetadataDao.insert(entity) } returns expectedId
        
        val result = repository.insert(metadata)
        assertEquals(expectedId, result)
        verify { resourceMetadataDao.insert(entity) }
    }

    private fun containerIn(languageSlug: String) = mockk<ResourceContainer> {
        every { manifest } returns Manifest(
            dublincore {
                identifier = "ulb"
                issued = "2020-01-01"
                modified = "2020-01-01"
                language = language { identifier = languageSlug; direction = "ltr"; title = languageSlug }
                type = "bundle"
                format = "text/usfm"
            },
            listOf(),
            Checking()
        )
        every { file } returns File("incoming.zip")
    }

    // Kept from Completable.blockingGet(), whose returned error was ignored: the save failure is
    // logged and dropped, and the call succeeds.
    @Test
    fun `a failed save while updating from a container is dropped`() = runTest {
        val installed = mockk<ResourceMetadata>(relaxed = true) {
            every { id } returns 3
            every { path } returns File("installed")
        }
        every { languageDao.fetchBySlug("en") } returns LanguageEntity(
            id = 1, slug = "en", name = "en", anglicizedName = "en", direction = "ltr", gateway = 1, region = ""
        )
        every { resourceMetadataDao.fetchById(3) } returns mockk(relaxed = true)
        every { metadataMapper.mapToEntity(any(), any()) } returns mockk(relaxed = true)
        every { resourceMetadataDao.update(any()) } throws IllegalStateException("disk full")

        repository.update(installed, containerIn("en"))

        verify { resourceMetadataDao.update(any()) }
    }

    @Test
    fun `an unknown container language still fails an update from it`() = runTest {
        every { languageDao.fetchBySlug("xx") } returns null

        assertFailsWith<NullPointerException> {
            repository.update(mockk<ResourceMetadata>(relaxed = true), containerIn("xx"))
        }
        verify(exactly = 0) { resourceMetadataDao.update(any()) }
    }
}
