package org.bibletranslationtools.orature.ui.viewmodels

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.bibletranslationtools.otter.common.data.primitives.Contributor
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import org.bibletranslationtools.otter.common.data.workbook.Workbook
import org.bibletranslationtools.otter.common.domain.project.OpenWorkbook
import org.bibletranslationtools.otter.common.domain.resourcecontainer.project.ProjectFilesAccessor
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OratureContributorViewModelTest {

    private val openWorkbook = mockk<OpenWorkbook>()
    private val accessors = (1..3).associateWith { mockk<ProjectFilesAccessor>(relaxed = true) }

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        accessors.forEach { (id, accessor) ->
            val workbook = mockk<Workbook> { every { projectFilesAccessor } returns accessor }
            coEvery { openWorkbook.open(id) } returns OpenWorkbook.OpenedProject(workbook, ProjectMode.TRANSLATION)
        }
        startKoin { modules(module { single { openWorkbook } }) }
    }

    @AfterTest
    fun tearDown() {
        stopKoin()
        Dispatchers.resetMain()
    }

    @Test
    fun saveWritesTheListToEveryBookInTheGroup() {
        every { accessors.getValue(1).getContributorInfo() } returns listOf(Contributor("Ann"))
        val vm = OratureContributorViewModel(listOf(1, 2, 3))
        awaitLoaded(vm)

        vm.addContributor("Bob")
        vm.save()

        val expected = listOf(Contributor("Ann"), Contributor("Bob"))
        accessors.values.forEach { verify(timeout = 5_000) { it.setContributorInfo(expected) } }
    }

    @Test
    fun aFailedLoadSavesNothing() {
        every { accessors.getValue(1).getContributorInfo() } throws IllegalStateException("no manifest")
        val vm = OratureContributorViewModel(listOf(1, 2, 3))
        awaitLoaded(vm)

        vm.save()

        Thread.sleep(200) // nothing to wait on when nothing should happen
        accessors.values.forEach { verify(exactly = 0) { it.setContributorInfo(any()) } }
    }

    // The load reads on Dispatchers.IO, a real thread the test dispatcher can't advance.
    private fun awaitLoaded(vm: OratureContributorViewModel) {
        val deadline = System.currentTimeMillis() + 5_000
        while (vm.uiState.value.isLoading) {
            check(System.currentTimeMillis() < deadline) { "contributors never loaded" }
            Thread.sleep(10)
        }
    }
}
