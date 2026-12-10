package org.bibletranslationtools.bttrecorder2.ui.viewmodels

import androidx.lifecycle.viewModelScope
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.bibletranslationtools.otter.common.api.persistence.repositories.ICollectionRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IEditionFingerprintRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.ILanguageRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IResourceMetadataRepository
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.domain.collections.CreateProject
import org.bibletranslationtools.otter.common.domain.project.ImportProjectUseCase
import org.bibletranslationtools.otter.common.domain.resourcecontainer.DescribeSourceEditions
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Leaving the new-project screen while a bundled source installs cancels the view model's scope.
 * The install still runs to the end, as it did when it blocked.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProjectCreationViewModelSideloadTest {

    private val english = Language("en", "English", "English", "ltr", true, "")

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() {
        stopKoin()
        Dispatchers.resetMain()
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
        val metadata = mockk<IResourceMetadataRepository> {
            coEvery { getAllSourcesSuspend() } returns emptyList()
        }
        val languages = mockk<ILanguageRepository> {
            coEvery { getAvailableGatewaySourcesSuspend() } returns listOf(english)
            coEvery { getAllSuspend() } returns listOf(english)
        }
        val fingerprints = mockk<IEditionFingerprintRepository>(relaxed = true)
        startKoin {
            modules(module {
                single { metadata }
                single { languages }
                single<ICollectionRepository> { mockk(relaxed = true) }
                single<CreateProject> { mockk(relaxed = true) }
                single { importer }
                single { DescribeSourceEditions(metadata, fingerprints) }
            })
        }
        val viewModel = ProjectCreationViewModel()

        viewModel.selectAvailableSource(english)
        withTimeout(5_000) { started.await() }
        viewModel.viewModelScope.cancel()
        gate.complete(Unit)

        withTimeout(5_000) { finished.await() }
        assertTrue(finished.isCompleted)
    }
}
