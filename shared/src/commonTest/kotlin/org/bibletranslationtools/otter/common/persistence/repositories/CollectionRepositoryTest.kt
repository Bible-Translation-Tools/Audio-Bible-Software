package org.bibletranslationtools.otter.common.persistence.repositories

import io.mockk.*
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
import org.bibletranslationtools.otter.common.persistence.entities.ResourceMetadataEntity
import org.bibletranslationtools.otter.common.data.AppInfo
import org.bibletranslationtools.otter.common.data.primitives.ContainerType
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.wycliffeassociates.resourcecontainer.ResourceContainer
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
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
            languageMapper,
            AppInfo(APP_NAME, "0")
        )
    }

    // ── the creator of derived containers ────────────────────────────────────────────────

    private val source = ResourceMetadata(
        conformsTo = "rc0.2",
        creator = "Source Publisher",
        description = "",
        format = "text/usfm",
        identifier = "src",
        issued = LocalDate.of(2026, 1, 1),
        language = Language("en", "English", "English", "ltr", true, "", id = 1),
        modified = LocalDate.of(2026, 1, 1),
        publisher = "",
        subject = "Bible",
        type = ContainerType.Book,
        title = "Source",
        version = "1",
        license = "",
        path = File("."),
        id = 5
    )
    private val targetLanguage = Language("aaf", "Target", "Target", "ltr", false, "", id = 2)

    private fun derivedRow(id: Int, creator: String) = ResourceMetadataEntity(
        id = id, conformsTo = "rc0.2", creator = creator, description = "", format = "text/usfm",
        identifier = source.identifier, issued = "2026-01-01", languageFk = targetLanguage.id,
        modified = "2026-01-01", publisher = "", subject = "Bible", type = "book", title = "Source",
        version = "1", license = "", path = "", derivedFromFk = source.id
    )

    /**
     * The directory provider names a derived container's folder after the metadata's creator
     * (`IResourceContainerDirectories.getDerivedContainerDirectory`), so the metadata it is given is
     * what decides the folder. It was "OratureInfo.SUITE_NAME" for every project.
     */
    @Test
    fun `a new project's container is created by this app, in a folder named after it`() {
        val folder = Files.createTempDirectory("derived-container").toFile()
        try {
            val givenToDirectoryProvider = slot<ResourceMetadata>()
            every { metadataDao.fetchAll() } returns emptyList()
            every { metadataDao.fetchEditionFingerprint(any()) } returns null
            every {
                directoryProvider.getDerivedContainerDirectory(capture(givenToDirectoryProvider), any(), any())
            } returns folder
            every { metadataMapper.mapToEntity(any(), any()) } answers {
                derivedRow(id = 0, creator = firstArg<ResourceMetadata>().creator)
            }
            every { metadataDao.insert(any()) } returns 12

            val derived = repository.derivedMetadataFor(source, targetLanguage)

            assertEquals(APP_NAME, givenToDirectoryProvider.captured.creator)
            assertEquals(APP_NAME, ResourceContainer.load(folder).use { it.manifest.dublinCore.creator })
            assertEquals(APP_NAME, derived.creator)
        } finally {
            folder.deleteRecursively()
        }
    }

    /** Another book in the same language joins the project's existing container: only this app's. */
    @Test
    fun `a project's existing container is reused only if this app created it`() {
        every { metadataDao.fetchAll() } returns listOf(
            derivedRow(id = 11, creator = "Another App"),
            derivedRow(id = 12, creator = APP_NAME)
        )

        assertEquals(12, repository.derivedMetadataFor(source, targetLanguage).id)
        verify(exactly = 0) { directoryProvider.getDerivedContainerDirectory(any(), any(), any()) }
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

    private companion object {
        const val APP_NAME = "Test App"
    }
}
