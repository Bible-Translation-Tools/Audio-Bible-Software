package org.bibletranslationtools.otter.common.persistence.repositories

import io.mockk.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.bibletranslationtools.otter.common.domain.project.ProjectCompletionStatus
import org.bibletranslationtools.otter.common.persistence.database.dao.DaoProvider
import org.bibletranslationtools.otter.common.api.persistence.repositories.ICollectionRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IContentRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IWorkbookRepository
import org.bibletranslationtools.otter.common.persistence.database.dao.WorkbookDescriptorDao
import org.bibletranslationtools.otter.common.persistence.database.dao.WorkbookTypeDao
import org.bibletranslationtools.otter.common.persistence.entities.WorkbookDescriptorEntity
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import org.bibletranslationtools.otter.common.data.workbook.WorkbookDescriptor
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class WorkbookDescriptorRepositoryTest {

    private val db = mockk<DaoProvider>()
    private val collectionRepository = mockk<ICollectionRepository>()
    private val contentRepository = mockk<IContentRepository>()
    private val workbookRepository = mockk<IWorkbookRepository>()
    private val projectCompletionStatus = mockk<ProjectCompletionStatus>(relaxed = true)
    
    private val workbookDescriptorDao = mockk<WorkbookDescriptorDao>()
    private val workbookTypeDao = mockk<WorkbookTypeDao>()

    private lateinit var repository: WorkbookDescriptorRepository

    @BeforeTest
    fun setup() {
        every { db.workbookDescriptorDao } returns workbookDescriptorDao
        every { db.workbookTypeDao } returns workbookTypeDao

        repository = WorkbookDescriptorRepository(
            db,
            collectionRepository,
            contentRepository,
            workbookRepository,
            projectCompletionStatus,
            testWriter(db)
        )
    }

    @Test
    fun testGetAllSuspend() = runTest {
        val entity = mockk<WorkbookDescriptorEntity>(relaxed = true)

        every { workbookDescriptorDao.fetchAll() } returns listOf(entity)
        // getAll now batch-resolves the referenced collections up front.
        val collection = mockk<Collection>(relaxed = true)
        coEvery { collectionRepository.getProjects(any()) } returns
            mapOf(entity.sourceFk to collection, entity.targetFk to collection)

        val spy = spyk(repository, recordPrivateCalls = true)
        val descriptor = mockk<WorkbookDescriptor>()
        every {
            spy["buildWorkbookDescriptor"](
                any<WorkbookDescriptorEntity>(),
                any<Collection>(),
                any<Collection>(),
                any<Map<String, Boolean>>(),
                any<MutableMap<Int, ProjectMode>>()
            )
        } returns descriptor

        // computeSourceAudio=false skips the resource-container open (the relaxed mock has no real
        // RC to load); the mapping/fetch behavior under test is identical.
        val result = spy.getAll(computeSourceAudio = false)
        assertEquals(1, result.size)
        verify { workbookDescriptorDao.fetchAll() }
    }

    @Test
    fun testDeleteSuspend() = runTest {
        val descriptor = mockk<WorkbookDescriptor>(relaxed = true)
        
        every { workbookDescriptorDao.delete(any<WorkbookDescriptorEntity>()) } just Runs
        every { workbookTypeDao.fetchId(any()) } returns 1

        repository.delete(listOf(descriptor))
        verify { workbookDescriptorDao.delete(any<WorkbookDescriptorEntity>()) }
    }

    /**
     * flatMapSingle read every chapter's meta content at the same time. The first chapter's read
     * here waits for the second's to start, so reading them one at a time would never finish.
     */
    @Test
    fun `translation progress reads its chapters at the same time`() = runBlocking {
        every { workbookDescriptorDao.fetchAll() } returns listOf(WorkbookDescriptorEntity(1, 10, 20, 5))
        every { workbookTypeDao.fetchById(5) } returns ProjectMode.TRANSLATION
        val target = mockk<Collection>(relaxed = true)
        coEvery { collectionRepository.getProjects(any()) } returns mapOf(10 to mockk(relaxed = true), 20 to target)
        val first = mockk<Collection>(relaxed = true)
        val second = mockk<Collection>(relaxed = true)
        coEvery { collectionRepository.getChildren(target) } returns listOf(first, second)
        val secondStarted = CompletableDeferred<Unit>()
        coEvery { contentRepository.getCollectionMetaContent(first) } coAnswers {
            secondStarted.await()
            mockk(relaxed = true) { every { selectedTake } returns mockk() }
        }
        coEvery { contentRepository.getCollectionMetaContent(second) } coAnswers {
            secondStarted.complete(Unit)
            mockk(relaxed = true) { every { selectedTake } returns null }
        }

        val descriptor = repository.getAll(computeSourceAudio = false).single()

        assertEquals(0.5, withTimeout(10_000) { descriptor.progress() })
    }
}
