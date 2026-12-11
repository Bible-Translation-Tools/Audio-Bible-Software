package org.bibletranslationtools.otter.common.domain.collections

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.bibletranslationtools.otter.common.api.persistence.IProjectDirectories
import org.bibletranslationtools.otter.common.api.persistence.repositories.ICollectionRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IWorkbookDescriptorRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IWorkbookRepository
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.data.workbook.Workbook
import org.bibletranslationtools.otter.common.data.workbook.WorkbookDescriptor
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * What [DeleteProject] does, pinned when its bodies moved from Rx to coroutines: the order of
 * the deletes, what a failure stops, and that group deletes run one at a time.
 */
class DeleteProjectTest {

    private val projectDir = Files.createTempDirectory("delete-project").toFile()
    private val targetCollection = mockk<Collection>(relaxed = true)
    private val sourceCollection = mockk<Collection>(relaxed = true) {
        every { resourceContainer } returns mockk<ResourceMetadata>(relaxed = true)
    }
    private val workbook = mockk<Workbook>(relaxed = true) {
        every { target.toCollection() } returns targetCollection
        every { target.linkedResources } returns emptyList()
    }
    private val descriptor = mockk<WorkbookDescriptor>(relaxed = true) {
        every { sourceCollection } returns this@DeleteProjectTest.sourceCollection
        every { mode } returns ProjectMode.NARRATION
    }
    private val collectionRepository = mockk<ICollectionRepository>(relaxed = true)
    private val directories = mockk<IProjectDirectories> {
        every { getProjectDirectory(any(), any(), any<String>()) } returns projectDir
    }
    private val workbookRepository = mockk<IWorkbookRepository> {
        every { get(any(), any()) } returns workbook
    }
    private val descriptorRepository = mockk<IWorkbookDescriptorRepository>(relaxed = true)

    private val deleteProject = DeleteProject(
        collectionRepository, directories, workbookRepository, descriptorRepository
    )

    @AfterTest
    fun cleanUp() {
        projectDir.deleteRecursively()
    }

    @Test
    fun `resetting a project deletes its files, takes and project, then derives it again`() = runBlocking {
        deleteProject.delete(descriptor)

        assertFalse(projectDir.exists(), "the project's files are deleted")
        coVerifyOrder {
            collectionRepository.deleteResources(targetCollection, true)
            collectionRepository.deleteProject(targetCollection, true)
            collectionRepository.deriveProject(any(), sourceCollection, any(), true, ProjectMode.NARRATION)
        }
    }

    @Test
    fun `a failed delete is passed on and the project is not derived again`() {
        coEvery { collectionRepository.deleteProject(any(), any()) } throws IllegalStateException("no")

        assertFailsWith<IllegalStateException> { runBlocking { deleteProject.delete(descriptor) } }
        coVerify(exactly = 0) { collectionRepository.deriveProject(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a source without metadata fails before anything is deleted`() {
        every { sourceCollection.resourceContainer } returns null

        assertFailsWith<NullPointerException> { runBlocking { deleteProject.delete(descriptor) } }
        assertTrue(projectDir.exists(), "nothing was deleted")
        coVerify(exactly = 0) { collectionRepository.deleteResources(any(), any()) }
    }

    @Test
    fun `deleting projects removes their descriptors after the projects`() = runBlocking {
        deleteProject.deleteProjects(listOf(descriptor))

        coVerifyOrder {
            collectionRepository.deleteProject(targetCollection, true)
            descriptorRepository.delete(listOf(descriptor))
        }
    }

    @Test
    fun `two group deletes run one after the other, even from different instances`() = runBlocking {
        val firstEntered = CompletableDeferred<Unit>()
        val secondEntered = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        coEvery { collectionRepository.deleteResources(any(), any()) } coAnswers {
            if (firstEntered.complete(Unit)) releaseFirst.await() else secondEntered.complete(Unit)
        }
        val other = DeleteProject(collectionRepository, directories, workbookRepository, descriptorRepository)

        withTimeout(10_000) {
            val first = async(Dispatchers.Default) { deleteProject.deleteProjects(listOf(descriptor)) }
            firstEntered.await()
            val second = async(Dispatchers.Default) { other.deleteProjects(listOf(descriptor)) }
            // Without the lock, the second reaches its delete at once; give it ample time to.
            delay(500)
            assertFalse(secondEntered.isCompleted, "the second group delete waited for the first")
            assertTrue(second.isActive, "the second group delete is still waiting")
            releaseFirst.complete(Unit)
            first.await()
            second.await()
        }
        assertTrue(secondEntered.isCompleted, "the second group delete ran once the first was done")
        coVerify(exactly = 2) { descriptorRepository.delete(any()) }
    }

    @Test
    fun `a timed delete waits, calls back, then deletes the projects`() = runBlocking {
        val events = mutableListOf<String>()
        coEvery { descriptorRepository.delete(listOf(descriptor)) } answers { events += "deleted" }
        val start = System.nanoTime()

        deleteProject.deleteProjectsWithTimer(listOf(descriptor), timeoutMillis = 200) {
            events += "callback after ${(System.nanoTime() - start) / 1_000_000 >= 200}"
        }

        assertEquals(listOf("callback after true", "deleted"), events)
        coVerifyOrder {
            collectionRepository.deleteProject(targetCollection, true)
            descriptorRepository.delete(listOf(descriptor))
        }
    }
}
