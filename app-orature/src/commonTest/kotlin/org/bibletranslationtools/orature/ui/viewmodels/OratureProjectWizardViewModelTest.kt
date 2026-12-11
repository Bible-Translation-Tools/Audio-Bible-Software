package org.bibletranslationtools.orature.ui.viewmodels

import org.bibletranslationtools.shared.ui.BusyLock
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.just
import org.bibletranslationtools.otter.common.domain.collections.EditionRelation
import org.bibletranslationtools.otter.common.domain.resourcecontainer.DescribeSourceEditions
import org.koin.core.context.loadKoinModules
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.bibletranslationtools.otter.common.api.persistence.repositories.ICollectionRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.ILanguageRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IResourceMetadataRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.IWorkbookDescriptorRepository
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.ContainerType
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import org.bibletranslationtools.otter.common.data.primitives.ResourceMetadata
import org.bibletranslationtools.otter.common.data.workbook.WorkbookDescriptor
import org.bibletranslationtools.otter.common.domain.collections.CreateProject
import org.bibletranslationtools.otter.common.domain.collections.DeleteProject
import org.bibletranslationtools.otter.common.domain.project.ImportProjectUseCase
import org.bibletranslationtools.orature.di.oratureViewModelModule
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.test.KoinTest
import java.io.File
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class OratureProjectWizardViewModelTest : KoinTest {

    private val createProject: CreateProject = mockk(relaxed = true)
    private val deleteProject: DeleteProject = mockk(relaxed = true)
    private val languageRepo: ILanguageRepository = mockk(relaxed = true)
    private val collectionRepo: ICollectionRepository = mockk(relaxed = true)
    private val resourceMetadataRepo: IResourceMetadataRepository = mockk(relaxed = true)
    private val workbookDescriptorRepo: IWorkbookDescriptorRepository = mockk(relaxed = true)
    private val importer: ImportProjectUseCase = mockk(relaxed = true)
    private val busyLock = BusyLock()

    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        startKoin {
            modules(
                // Compose the REAL app-scoped module so the graph under test is the production
                // one. Hand-listing app singles here is what let OratureProjectDeletion go
                // unbound: Koin's `by inject()` is lazy, so the omission surfaced only as
                // create-path tests timing out. Stub ONLY the backend ports below.
                oratureViewModelModule,
                module {
                    single { createProject }
                    single { deleteProject }
                    single { languageRepo }
                    single { collectionRepo }
                    single { resourceMetadataRepo }
                    single { workbookDescriptorRepo }
                    single { importer }
                    single { busyLock }
                }
            )
        }
        // Sensible defaults; individual tests override as needed.
        coEvery { collectionRepo.getRootSources() } returns emptyList()
        coEvery { languageRepo.getAvailableGatewaySources() } returns emptyList()
        coEvery { languageRepo.getAll() } returns emptyList()
        coEvery { workbookDescriptorRepo.getAll(any()) } returns emptyList()
        coEvery { resourceMetadataRepo.getAllSources() } returns emptyList()
        coEvery { resourceMetadataRepo.exists(any<(ResourceMetadata) -> Boolean>()) } returns true
        coEvery { importer.sideloadSource(any()) } just Runs
        coEvery { createProject.createAllBooks(any(), any(), any(), any()) } just Runs
    }

    @AfterTest
    fun tearDown() {
        stopKoin()
        Dispatchers.resetMain()
    }

    // ---- helpers ------------------------------------------------------------------------

    private fun lang(slug: String, name: String, anglicized: String = name) = Language(
        slug = slug,
        name = name,
        anglicizedName = anglicized,
        direction = "ltr",
        isGateway = true,
        region = "US"
    )

    private fun metadata(identifier: String, title: String, language: Language) = ResourceMetadata(
        conformsTo = "rc0.2",
        creator = "WA",
        description = "Test",
        format = "audio/wav",
        identifier = identifier,
        issued = LocalDate.now(),
        language = language,
        modified = LocalDate.now(),
        publisher = "WA",
        subject = "Bible",
        type = ContainerType.Bundle,
        title = title,
        version = "1",
        license = "CC BY-SA 4.0",
        path = File("")
    )

    private fun collection(language: Language, resourceSlug: String) = Collection(
        sort = 1,
        slug = "gen",
        labelKey = "Genesis",
        titleKey = "Genesis",
        resourceContainer = metadata(resourceSlug, resourceSlug.uppercase(), language)
    )

    private fun descriptor(
        source: Language,
        target: Language,
        resourceSlug: String,
        mode: ProjectMode = ProjectMode.TRANSLATION
    ) = WorkbookDescriptor(
        id = 1,
        sourceCollection = collection(source, resourceSlug),
        targetCollection = collection(target, resourceSlug),
        mode = mode,
        progress = { 0.0 }
    )

    private fun newVm(onComplete: () -> Unit = {}) =
        OratureProjectWizardViewModel(onComplete, testDispatcher)

    /**
     * Suspends until the VM publishes a state matching [predicate].
     *
     * The timeout is in VIRTUAL time: everything here runs on [testDispatcher], so it advances only
     * when no task can run, and expiring means the predicate is genuinely unreachable rather than
     * that the machine was busy.
     */
    private suspend fun OratureProjectWizardViewModel.awaitState(
        predicate: (WizardUiState) -> Boolean
    ): WizardUiState = withTimeout(5000) { uiState.first(predicate) }

    /**
     * Runs the body on [testDispatcher] — the same dispatcher the VM sends its DB/IO work to, now
     * that it takes one as a constructor parameter.
     *
     * This replaces a `runReal` helper that called `Dispatchers.resetMain()` and awaited state
     * transitions on a real wall clock, which is why "existing workbook emits a bookmark for the
     * matched group" failed about one full-suite run in three with a 5000ms timeout: nothing was
     * wrong, the machine was just loaded. Virtual time cannot lose that race.
     */
    private fun runVmTest(block: suspend TestScope.() -> Unit) = runTest(testDispatcher) { block() }

    // ---- step state machine -------------------------------------------------------------

    @Test
    fun `selecting a type advances to source language step`() = runVmTest {
        val english = lang("eng", "English")
        coEvery { collectionRepo.getRootSources() } returns listOf(collection(english, "ulb"))

        val vm = newVm()
        vm.onModeSelected(ProjectMode.TRANSLATION)

        val state = vm.awaitState { it.step == WizardStep.SELECT_SOURCE_LANGUAGE }
        assertEquals(ProjectMode.TRANSLATION, state.mode)
    }

    @Test
    fun `back navigation clears the right selection at each step`() = runVmTest {
        val english = lang("eng", "English")
        val spanish = lang("spa", "Spanish")
        // Two versions -> forces the multi-step (no quick-create) path.
        coEvery { collectionRepo.getRootSources() } returns listOf(collection(english, "ulb"))
        coEvery { resourceMetadataRepo.getAllSources() } returns 
            listOf(metadata("ulb", "ULB", english), metadata("udb", "UDB", english))
        
        coEvery { languageRepo.getAll() } returns listOf(english, spanish)

        val vm = newVm()
        vm.onModeSelected(ProjectMode.TRANSLATION)
        vm.awaitState { it.step == WizardStep.SELECT_SOURCE_LANGUAGE }

        // Pick source -> advances to target with 2 versions stashed.
        vm.onLanguageSelected(english)
        vm.awaitState { it.step == WizardStep.SELECT_TARGET_LANGUAGE && it.selectedSourceLanguage == english }

        // Pick target -> advances to version step.
        vm.onLanguageSelected(spanish)
        vm.awaitState { it.step == WizardStep.SELECT_VERSION && it.selectedTargetLanguage == spanish }

        // Back from version clears target -> target step.
        assertTrue(vm.onBack())
        var s = vm.uiState.value
        assertEquals(WizardStep.SELECT_TARGET_LANGUAGE, s.step)
        assertNull(s.selectedTargetLanguage)

        // Back from target clears source -> source step.
        assertTrue(vm.onBack())
        s = vm.uiState.value
        assertEquals(WizardStep.SELECT_SOURCE_LANGUAGE, s.step)
        assertNull(s.selectedSourceLanguage)

        // Back from source clears mode -> type step.
        assertTrue(vm.onBack())
        s = vm.uiState.value
        assertEquals(WizardStep.SELECT_TYPE, s.step)
        assertNull(s.mode)

        // Back from type returns false (cancel).
        assertFalse(vm.onBack())
    }

    // ---- language search filter ---------------------------------------------------------

    @Test
    fun `language search filters by slug, name, and anglicized name`() {
        val languages = listOf(
            lang("eng", "English", "English"),
            lang("spa", "Español", "Spanish"),
            lang("fra", "Français", "French")
        )

        // slug match
        assertEquals(listOf("eng"), filterAndSortLanguages(languages, "eng").map { it.slug })
        // name (native) match
        assertEquals(listOf("spa"), filterAndSortLanguages(languages, "Español").map { it.slug })
        // anglicized match
        assertEquals(listOf("fra"), filterAndSortLanguages(languages, "French").map { it.slug })
        // empty query returns all, sorted by slug
        assertEquals(listOf("eng", "fra", "spa"), filterAndSortLanguages(languages, "").map { it.slug })
    }

    @Test
    fun `exact slug match sorts ahead of partial matches`() {
        val languages = listOf(
            lang("en-x-partial", "Partial", "Partial"),
            lang("en", "English", "English")
        )
        // Query "en" matches both; exact slug "en" surfaces first.
        assertEquals("en", filterAndSortLanguages(languages, "en").first().slug)
    }

    // ---- quick-create paths -------------------------------------------------------------

    @Test
    fun `single version narration quick-creates with source equal target`() = runVmTest {
        val english = lang("eng", "English")
        coEvery { collectionRepo.getRootSources() } returns listOf(collection(english, "ulb"))
        // Exactly one version for the selected language.
        coEvery { resourceMetadataRepo.getAllSources() } returns listOf(metadata("ulb", "ULB", english))

        val srcSlot = slot<Language>()
        val tgtSlot = slot<Language>()
        val modeSlot = slot<ProjectMode>()
        val versionSlot = slot<String?>()
        coEvery {
            createProject.createAllBooks(capture(srcSlot), capture(tgtSlot), capture(modeSlot), captureNullable(versionSlot))
        } just Runs

        val done = CompletableDeferred<Unit>()
        val vm = newVm(onComplete = { done.complete(Unit) })
        vm.onModeSelected(ProjectMode.NARRATION)
        vm.awaitState { it.step == WizardStep.SELECT_SOURCE_LANGUAGE }

        vm.onLanguageSelected(english)
        done.await() // create completed -> onComplete invoked

        coVerify { createProject.createAllBooks(english, english, ProjectMode.NARRATION, null) }
        assertEquals(english, srcSlot.captured)
        assertEquals(english, tgtSlot.captured)
        assertNull(versionSlot.captured)
    }

    @Test
    fun `single version with source already chosen quick-creates`() = runVmTest {
        val english = lang("eng", "English")
        val spanish = lang("spa", "Spanish")
        coEvery { collectionRepo.getRootSources() } returns listOf(collection(english, "ulb"))
        // One version -> selecting the source quick-creates immediately (no target step needed
        // in the JVM flow only when source already set). Here we drive TRANSLATION: source pick
        // with a single version sets the source, then the target pick quick-creates.
        coEvery { resourceMetadataRepo.getAllSources() } returns listOf(metadata("ulb", "ULB", english))
        coEvery { languageRepo.getAll() } returns listOf(english, spanish)

        val done = CompletableDeferred<Unit>()
        val vm = newVm(onComplete = { done.complete(Unit) })
        vm.onModeSelected(ProjectMode.TRANSLATION)
        vm.awaitState { it.step == WizardStep.SELECT_SOURCE_LANGUAGE }

        // First selection: no source yet, single version -> sets source, advances to target.
        vm.onLanguageSelected(english)
        vm.awaitState { it.step == WizardStep.SELECT_TARGET_LANGUAGE && it.selectedSourceLanguage == english }

        // Second selection: source set, single version -> quick-create (source=eng, target=spa).
        vm.onLanguageSelected(spanish)
        done.await()

        coVerify { createProject.createAllBooks(english, spanish, ProjectMode.TRANSLATION, null) }
    }

    @Test
    fun `the app is locked while the project is created`() = runVmTest {
        val english = lang("eng", "English")
        val spanish = lang("spa", "Spanish")
        coEvery { collectionRepo.getRootSources() } returns listOf(collection(english, "ulb"))
        coEvery { resourceMetadataRepo.getAllSources() } returns listOf(metadata("ulb", "ULB", english))
        coEvery { languageRepo.getAll() } returns listOf(english, spanish)
        val creating = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        coEvery { createProject.createAllBooks(any(), any(), any(), any(), any()) } coAnswers {
            creating.complete(Unit)
            gate.await()
        }

        val done = CompletableDeferred<Unit>()
        val vm = newVm(onComplete = { done.complete(Unit) })
        vm.onModeSelected(ProjectMode.TRANSLATION)
        vm.awaitState { it.step == WizardStep.SELECT_SOURCE_LANGUAGE }
        vm.onLanguageSelected(english)
        vm.awaitState { it.step == WizardStep.SELECT_TARGET_LANGUAGE }
        assertFalse(busyLock.isBusy, "choosing languages doesn't lock the app")

        vm.onLanguageSelected(spanish)
        creating.await()
        assertTrue(busyLock.isBusy, "locked while the books are created")

        gate.complete(Unit)
        done.await()
        testScheduler.advanceUntilIdle()
        assertFalse(busyLock.isBusy, "free again once created")
    }

    @Test
    fun `multiple versions require version selection to create`() = runVmTest {
        val english = lang("eng", "English")
        val spanish = lang("spa", "Spanish")
        coEvery { collectionRepo.getRootSources() } returns listOf(collection(english, "ulb"))
        coEvery { resourceMetadataRepo.getAllSources() } returns 
            listOf(metadata("ulb", "ULB", english), metadata("udb", "UDB", english))
        
        coEvery { languageRepo.getAll() } returns listOf(english, spanish)

        val done = CompletableDeferred<Unit>()
        val vm = newVm(onComplete = { done.complete(Unit) })
        vm.onModeSelected(ProjectMode.TRANSLATION)
        vm.awaitState { it.step == WizardStep.SELECT_SOURCE_LANGUAGE }
        vm.onLanguageSelected(english)
        vm.awaitState { it.step == WizardStep.SELECT_TARGET_LANGUAGE }
        vm.onLanguageSelected(spanish)
        val versionState = vm.awaitState { it.step == WizardStep.SELECT_VERSION }

        // Not created yet.
        coVerify(exactly = 0) { createProject.createAllBooks(any(), any(), any(), any()) }
        assertEquals(2, versionState.resourceVersions.size)

        // Selecting a version creates with that version slug.
        vm.onResourceVersionSelected(versionState.resourceVersions.first { it.slug == "udb" })
        done.await()
        coVerify { createProject.createAllBooks(english, spanish, ProjectMode.TRANSLATION, "udb") }
    }

    // ---- createProject wiring & existing-workbook bookmark ------------------------------

    @Test
    fun `existing workbook is not recreated but still completes`() = runVmTest {
        val english = lang("eng", "English")
        coEvery { collectionRepo.getRootSources() } returns listOf(collection(english, "ulb"))
        coEvery { resourceMetadataRepo.getAllSources() } returns listOf(metadata("ulb", "ULB", english))
        // A workbook for (eng, eng, ulb-derived) already exists -> bookmark path, no createAllBooks.
        coEvery { workbookDescriptorRepo.getAll(any()) } returns 
            listOf(descriptor(english, english, "ulb", ProjectMode.NARRATION))
        

        val done = CompletableDeferred<Unit>()
        val vm = newVm(onComplete = { done.complete(Unit) })
        vm.onModeSelected(ProjectMode.NARRATION)
        vm.awaitState { it.step == WizardStep.SELECT_SOURCE_LANGUAGE }

        vm.onLanguageSelected(english)
        done.await()

        coVerify(exactly = 0) { createProject.createAllBooks(any(), any(), any(), any()) }
    }

    // ---- projectCreated bookmark (home reselects the created/matched group) -------------

    @Test
    fun `create emits a bookmark carrying the created group key`() = runVmTest {
        val english = lang("eng", "English")
        val spanish = lang("spa", "Spanish")
        coEvery { collectionRepo.getRootSources() } returns listOf(collection(english, "ulb"))
        coEvery { resourceMetadataRepo.getAllSources() } returns 
            listOf(metadata("ulb", "ULB", english), metadata("udb", "UDB", english))
        
        coEvery { languageRepo.getAll() } returns listOf(english, spanish)

        val vm = newVm()
        coroutineScope {
            // Subscribe before triggering: the async body subscribes when the first
            // awaitState below suspends this coroutine, long before the create emits.
            val bookmark = async { vm.projectCreated.first() }

            vm.onModeSelected(ProjectMode.TRANSLATION)
            vm.awaitState { it.step == WizardStep.SELECT_SOURCE_LANGUAGE }
            vm.onLanguageSelected(english)
            vm.awaitState { it.step == WizardStep.SELECT_TARGET_LANGUAGE }
            vm.onLanguageSelected(spanish)
            val versionState = vm.awaitState { it.step == WizardStep.SELECT_VERSION }
            vm.onResourceVersionSelected(versionState.resourceVersions.first { it.slug == "udb" })

            val created = withTimeout(5000) { bookmark.await() }
            assertEquals("eng", created.sourceLanguageSlug)
            assertEquals("spa", created.targetLanguageSlug)
            assertEquals(ProjectMode.TRANSLATION, created.mode)
            assertEquals("udb", created.resourceSlug)
        }
    }

    @Test
    fun `existing workbook emits a bookmark for the matched group`() = runVmTest {
        val english = lang("eng", "English")
        coEvery { collectionRepo.getRootSources() } returns listOf(collection(english, "ulb"))
        coEvery { resourceMetadataRepo.getAllSources() } returns listOf(metadata("ulb", "ULB", english))
        coEvery { workbookDescriptorRepo.getAll(any()) } returns 
            listOf(descriptor(english, english, "ulb", ProjectMode.NARRATION))
        

        val vm = newVm()
        coroutineScope {
            val bookmark = async { vm.projectCreated.first() }

            vm.onModeSelected(ProjectMode.NARRATION)
            vm.awaitState { it.step == WizardStep.SELECT_SOURCE_LANGUAGE }
            vm.onLanguageSelected(english)

            val created = withTimeout(5000) { bookmark.await() }
            assertEquals("eng", created.sourceLanguageSlug)
            assertEquals("eng", created.targetLanguageSlug)
            assertEquals(ProjectMode.NARRATION, created.mode)
            assertEquals("ulb", created.resourceSlug)
        }
        coVerify(exactly = 0) { createProject.createAllBooks(any(), any(), any(), any()) }
    }

    @Test
    fun `createProject sideloads source when metadata is missing`() = runVmTest {
        val english = lang("eng", "English")
        val spanish = lang("spa", "Spanish")
        // No root sources -> source metadata missing -> sideload before createAllBooks.
        coEvery { collectionRepo.getRootSources() } returns emptyList()
        coEvery { resourceMetadataRepo.getAllSources() } returns listOf(metadata("ulb", "ULB", english))
        coEvery { languageRepo.getAll() } returns listOf(english, spanish)

        val done = CompletableDeferred<Unit>()
        val vm = newVm(onComplete = { done.complete(Unit) })
        vm.onModeSelected(ProjectMode.TRANSLATION)
        vm.awaitState { it.step == WizardStep.SELECT_SOURCE_LANGUAGE }
        vm.onLanguageSelected(english)
        vm.awaitState { it.step == WizardStep.SELECT_TARGET_LANGUAGE }
        vm.onLanguageSelected(spanish)
        done.await()

        coVerify { importer.sideloadSource(english) }
        coVerify { createProject.createAllBooks(english, spanish, ProjectMode.TRANSLATION, null) }
    }

    // ---- edition step (O1) --------------------------------------------------------------

    private fun edition(id: Int, version: String, issued: String, language: Language) =
        metadata("ulb", "ULB", language).copy(
            id = id, version = version, issued = LocalDate.parse(issued), modified = LocalDate.parse(issued)
        )

    @Test
    fun `a resource with two editions asks which, newest first, and creates from the chosen one`() = runVmTest {
        val english = lang("eng", "English")
        val spanish = lang("spa", "Spanish")
        val v12 = edition(1, "12", "2017-11-29", english)
        val v2407 = edition(2, "24-07", "2024-07-12", english)
        coEvery { collectionRepo.getRootSources() } returns listOf(collection(english, "ulb"))
        coEvery { resourceMetadataRepo.getAllSources() } returns listOf(v12, v2407)
        coEvery { languageRepo.getAll() } returns listOf(english, spanish)
        coEvery { createProject.createAllBooks(any(), any(), any(), any(), any()) } just Runs
        val describe = mockk<DescribeSourceEditions>()
        coEvery { describe.describeAll(any()) } returns emptyMap()
        loadKoinModules(module { single { describe } })

        val done = CompletableDeferred<Unit>()
        val vm = newVm(onComplete = { done.complete(Unit) })
        vm.onModeSelected(ProjectMode.TRANSLATION)
        vm.awaitState { it.step == WizardStep.SELECT_SOURCE_LANGUAGE }
        vm.onLanguageSelected(english)
        vm.awaitState { it.step == WizardStep.SELECT_TARGET_LANGUAGE }
        vm.onLanguageSelected(spanish)
        val editionState = vm.awaitState { it.step == WizardStep.SELECT_EDITION }

        assertEquals(listOf(2, 1), editionState.editionOptions.map { it.edition.id })
        assertTrue(editionState.editionOptions.first().isNewest)
        coVerify(exactly = 0) { createProject.createAllBooks(any(), any(), any(), any(), any()) }

        vm.onEditionSelected(editionState.editionOptions.last())
        done.await()
        coVerify { createProject.createAllBooks(english, spanish, ProjectMode.TRANSLATION, null, v12) }
    }

    @Test
    fun `back from the edition step returns to the step it came from`() = runVmTest {
        val english = lang("eng", "English")
        val spanish = lang("spa", "Spanish")
        coEvery { collectionRepo.getRootSources() } returns listOf(collection(english, "ulb"))
        coEvery { resourceMetadataRepo.getAllSources() } returns 
            listOf(edition(1, "12", "2017-11-29", english), edition(2, "24-07", "2024-07-12", english))
        
        coEvery { languageRepo.getAll() } returns listOf(english, spanish)
        val describe = mockk<DescribeSourceEditions>()
        coEvery { describe.describeAll(any()) } returns emptyMap()
        loadKoinModules(module { single { describe } })

        val vm = newVm()
        vm.onModeSelected(ProjectMode.TRANSLATION)
        vm.awaitState { it.step == WizardStep.SELECT_SOURCE_LANGUAGE }
        vm.onLanguageSelected(english)
        vm.awaitState { it.step == WizardStep.SELECT_TARGET_LANGUAGE }
        vm.onLanguageSelected(spanish)
        vm.awaitState { it.step == WizardStep.SELECT_EDITION }

        assertTrue(vm.onBack())
        val back = vm.uiState.value
        assertEquals(WizardStep.SELECT_TARGET_LANGUAGE, back.step)
        assertEquals(null, back.pendingCreate)
    }

    @Test
    fun `two editions with the same dates are both labelled as such, neither as newest`() = runVmTest {
        val english = lang("eng", "English")
        val spanish = lang("spa", "Spanish")
        coEvery { collectionRepo.getRootSources() } returns listOf(collection(english, "ulb"))
        coEvery { resourceMetadataRepo.getAllSources() } returns 
            listOf(edition(1, "12", "2017-11-29", english), edition(2, "12", "2017-11-29", english))
        
        coEvery { languageRepo.getAll() } returns listOf(english, spanish)
        val describe = mockk<DescribeSourceEditions>()
        coEvery { describe.describeAll(any()) } returns emptyMap()
        loadKoinModules(module { single { describe } })

        val vm = newVm()
        vm.onModeSelected(ProjectMode.TRANSLATION)
        vm.awaitState { it.step == WizardStep.SELECT_SOURCE_LANGUAGE }
        vm.onLanguageSelected(english)
        vm.awaitState { it.step == WizardStep.SELECT_TARGET_LANGUAGE }
        vm.onLanguageSelected(spanish)
        val state = vm.awaitState { it.step == WizardStep.SELECT_EDITION }

        assertEquals(
            listOf(EditionRelation.SAME_DATES, EditionRelation.SAME_DATES),
            state.editionOptions.map { it.relation }
        )
    }
}
