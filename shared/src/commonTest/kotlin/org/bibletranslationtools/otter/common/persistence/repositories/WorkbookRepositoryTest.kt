package org.bibletranslationtools.otter.common.persistence.repositories

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.bibletranslationtools.otter.common.api.persistence.IDirectoryProvider
import org.bibletranslationtools.otter.common.api.persistence.repositories.IWorkbookDatabaseAccessors
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.ContainerType
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.data.workbook.Translation
import org.bibletranslationtools.otter.common.data.workbook.WorkbookStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class WorkbookRepositoryTest {

    private val db = mockk<IWorkbookDatabaseAccessors>(relaxed = true)
    private val repository = WorkbookRepository(mockk<IDirectoryProvider>(relaxed = true), db, mockk<WorkbookStore>(relaxed = true))

    private val source = Language("en", "English", "English", "ltr", true, "", id = 1)
    private val target = Language("fr", "French", "French", "ltr", false, "", id = 2)

    private fun book(id: Int, language: Language) = mockk<Collection>(relaxed = true) {
        every { this@mockk.id } returns id
        every { resourceContainer } returns mockk(relaxed = true) {
            every { type } returns ContainerType.Book
            every { this@mockk.language } returns language
        }
    }

    @Test
    fun `a project without a source is left out of the workbooks`() = runTest {
        val withSource = book(20, target)
        val withoutSource = book(21, target)
        coEvery { db.getDerivedProjects() } returns listOf(withSource, withoutSource)
        coEvery { db.getSourceProject(withSource) } returns book(10, source)
        coEvery { db.getSourceProject(withoutSource) } returns null

        val workbooks = repository.getProjects()

        assertEquals(listOf(20), workbooks.map { it.target.collectionId })
    }

    // Kept: the Rx version read a missing source as null and failed on it.
    @Test
    fun `a project without a source fails the projects of a translation`() = runTest {
        val withoutSource = book(21, target)
        coEvery { db.getDerivedProjects() } returns listOf(withoutSource)
        coEvery { db.getSourceProject(withoutSource) } returns null

        assertFailsWith<NullPointerException> {
            repository.getProjects(Translation(source = source, target = target, modifiedTs = null))
        }
    }

    // Kept: a workbook opening creates a missing translation row in the background; nothing waits.
    @Test
    fun `opening a workbook creates a missing translation row`() {
        coEvery { db.getTranslation(source, target) } throws NullPointerException("Translation not found")

        repository.get(book(10, source), book(20, target))

        coVerify(timeout = 10_000) { db.insertTranslation(match { it.source == source && it.target == target }) }
    }

    // Kept: a failure to save it is only logged.
    @Test
    fun `a translation row that can't be saved doesn't stop a workbook opening`() {
        coEvery { db.getTranslation(source, target) } throws NullPointerException("Translation not found")
        coEvery { db.insertTranslation(any()) } throws IllegalStateException("disk full")

        val workbook = repository.get(book(10, source), book(20, target))

        assertEquals(20, workbook.target.collectionId)
        coVerify(timeout = 10_000) { db.insertTranslation(any()) }
    }
}
