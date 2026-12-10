package org.bibletranslationtools.bttrecorder2.ui.viewmodels

import org.bibletranslationtools.shared.ui.BusyLock
import androidx.lifecycle.viewModelScope
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.bibletranslationtools.otter.common.api.persistence.repositories.ICollectionRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IEditionFingerprintRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.ILanguageRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IResourceMetadataRepository
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.ContainerType
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.domain.collections.CreateProject
import org.bibletranslationtools.otter.common.domain.project.ImportProjectUseCase
import org.bibletranslationtools.otter.common.domain.resourcecontainer.DescribeSourceEditions
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.io.File
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Leaving the new-project wizard cancels the view model's scope. A source install or a project
 * creation already under way still runs to the end, as it did when it blocked.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProjectCreationViewModelLeavingTest {

    private val english = Language("en", "English", "English", "ltr", true, "")
    private val french = Language("fr", "Français", "French", "ltr", true, "")
    private val busyLock = BusyLock()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() {
        stopKoin()
        Dispatchers.resetMain()
    }

    private fun startWith(importer: ImportProjectUseCase, createProject: CreateProject, vararg sources: ResourceMetadata) {
        val metadata = mockk<IResourceMetadataRepository> {
            coEvery { getAllSources() } returns sources.toList()
        }
        val languages = mockk<ILanguageRepository> {
            coEvery { getAvailableGatewaySources() } returns listOf(english)
            coEvery { getAll() } returns listOf(english, french)
        }
        val fingerprints = mockk<IEditionFingerprintRepository>(relaxed = true)
        startKoin {
            modules(module {
                single { metadata }
                single { languages }
                single<ICollectionRepository> { mockk(relaxed = true) }
                single { createProject }
                single { importer }
                single { busyLock }
                single { DescribeSourceEditions(metadata, fingerprints) }
            })
        }
    }

    @Test
    fun `leaving the screen mid-install lets the install finish`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<Unit>()
        val importer = mockk<ImportProjectUseCase> {
            coEvery { sideloadSource(english) } coAnswers {
                started.complete(Unit)
                gate.await()
                finished.complete(Unit)
            }
        }
        startWith(importer, mockk(relaxed = true))
        val viewModel = ProjectCreationViewModel()

        viewModel.selectAvailableSource(english)
        withTimeout(5_000) { started.await() }
        assertTrue(busyLock.isBusy, "the app is locked while it runs")
        viewModel.viewModelScope.cancel()
        gate.complete(Unit)

        withTimeout(5_000) { finished.await() }
        assertTrue(finished.isCompleted)
        withTimeout(5_000) { while (busyLock.isBusy) delay(10) }
    }

    @Test
    fun `leaving the wizard while the project is created lets the creation finish`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<Unit>()
        val createProject = mockk<CreateProject> {
            coEvery { create(any(), any(), any(), any(), any()) } coAnswers {
                started.complete(Unit)
                gate.await()
                finished.complete(Unit)
                firstArg()
            }
        }
        val source = ResourceMetadata(
            conformsTo = "rc0.2", creator = "WA", description = "", format = "text/usfm", identifier = "ulb",
            issued = LocalDate.parse("2017-11-29"), language = english, modified = LocalDate.parse("2017-11-29"),
            publisher = "", subject = "Bible", type = ContainerType.Bundle, title = "ulb", version = "12",
            license = "", path = File("/rc/1"), id = 1
        )
        startWith(mockk(relaxed = true), createProject, source)
        val viewModel = ProjectCreationViewModel()
        viewModel.selectSource(source)
        withTimeout(5_000) {
            while (viewModel.uiState.value.currentStep != WizardStep.TARGET_LANGUAGE) delay(10)
        }
        viewModel.selectTarget(french)

        viewModel.selectBook(mockk<Collection>(relaxed = true))
        withTimeout(5_000) { started.await() }
        assertTrue(busyLock.isBusy, "the app is locked while it runs")
        viewModel.viewModelScope.cancel()
        gate.complete(Unit)

        withTimeout(5_000) { finished.await() }
        assertTrue(finished.isCompleted)
        withTimeout(5_000) { while (busyLock.isBusy) delay(10) }
    }
}
