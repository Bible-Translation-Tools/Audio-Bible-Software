package org.bibletranslationtools.bttrecorder2.ui.viewmodels

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.bibletranslationtools.otter.common.api.persistence.repositories.IWorkbookDescriptorRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IWorkbookRepository
import org.bibletranslationtools.otter.common.data.workbook.WorkbookDescriptor
import org.bibletranslationtools.otter.common.domain.collections.DeleteProject
import org.bibletranslationtools.otter.common.domain.resourcecontainer.DescribeSourceEditions
import org.bibletranslationtools.shared.preferences.ActiveNavState
import org.bibletranslationtools.shared.preferences.IAppPreferences
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertIs

/**
 * Deleting a book from the project list deletes the book, not only its entry in the list. It used
 * to remove the entry alone: the takes and files stayed, and creating the same book again doubled
 * its verses. What [DeleteProject] removes is covered by shared's ProjectDeletionTest.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProjectManagementViewModelDeleteTest {

    private val dispatcher = StandardTestDispatcher()

    private val sourceId = 11
    private val targetId = 22

    private val workbookRepository = mockk<IWorkbookRepository>(relaxed = true)
    private val descriptors = mockk<IWorkbookDescriptorRepository>(relaxed = true)
    private val deleteProject = mockk<DeleteProject>(relaxed = true)
    private val preferences = mockk<IAppPreferences>(relaxed = true)
    private val describeSourceEditions = mockk<DescribeSourceEditions>(relaxed = true)

    private val book = mockk<WorkbookDescriptor>(relaxed = true) {
        every { sourceCollection.id } returns sourceId
        every { targetCollection.id } returns targetId
    }

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        coEvery { descriptors.getAll(any()) } returns emptyList()
        startKoin {
            modules(
                module {
                    single { workbookRepository }
                    single { descriptors }
                    single { deleteProject }
                    single { preferences }
                    single { describeSourceEditions }
                }
            )
        }
    }

    @AfterTest
    fun tearDown() {
        stopKoin()
        Dispatchers.resetMain()
    }

    /** Deletes [book] and waits for the list to reload, the last thing a delete does. */
    private fun TestScope.delete(activeTargetId: Int) {
        every { preferences.navState } returns flowOf(ActiveNavState(sourceId, activeTargetId))
        val viewModel = ProjectManagementViewModel()
        viewModel.deleteWorkbook(book)
        repeat(200) {
            advanceUntilIdle()
            if (viewModel.uiState.value !is ProjectManagementUiState.Loading) return@repeat
            Thread.sleep(10)
        }
        assertIs<ProjectManagementUiState.Success>(viewModel.uiState.value)
    }

    @Test
    fun `deleting a book deletes its data, after closing its open workbook`() = runTest(dispatcher) {
        delete(activeTargetId = targetId)

        coVerifyOrder {
            workbookRepository.closeOpenWorkbook(targetId)
            deleteProject.deleteProjects(listOf(book))
        }
        // The descriptor goes with the rest, inside DeleteProject; not on its own, as before.
        coVerify(exactly = 0) { descriptors.delete(any()) }
    }

    @Test
    fun `deleting the active book clears the active project`() = runTest(dispatcher) {
        delete(activeTargetId = targetId)

        coVerify { preferences.clearActiveWorkbook() }
    }

    @Test
    fun `deleting another book keeps the active project`() = runTest(dispatcher) {
        delete(activeTargetId = 99)

        coVerify(exactly = 0) { preferences.clearActiveWorkbook() }
    }
}
