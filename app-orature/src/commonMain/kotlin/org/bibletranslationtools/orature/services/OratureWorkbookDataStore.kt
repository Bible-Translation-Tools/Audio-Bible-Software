package org.bibletranslationtools.orature.services

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.bibletranslationtools.otter.common.api.persistence.repositories.IWorkbookRepository
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import org.bibletranslationtools.otter.common.data.workbook.Chapter
import org.bibletranslationtools.otter.common.data.workbook.Chunk
import org.bibletranslationtools.otter.common.data.workbook.SaveResult
import org.bibletranslationtools.otter.common.data.workbook.Workbook
import org.bibletranslationtools.otter.common.data.workbook.WorkbookDescriptor
import org.bibletranslationtools.otter.common.domain.project.InitializeProjectFiles
import org.slf4j.LoggerFactory

/**
 * Orature's central open-project state, shared across the mode-page components (header,
 * chapter grid, and — from Phase 5 — the audio workspace / teleprompter). This is the
 * Compose port of the JVM app's `WorkbookDataStore` (a scoped singleton holding the active
 * workbook / chapter / chunk / mode). Registered as a Koin `single`; the narration screen's
 * ViewModel writes it, downstream components read it.
 *
 * Unlike the JavaFX original (JavaFX `SimpleObjectProperty`), state is exposed as
 * [StateFlow] for Compose collection. Only the active *selection* lives here; per-screen UI
 * derivations (titles, grid rows) belong in the screen ViewModel.
 */
class OratureWorkbookDataStore(
    private val workbookRepository: IWorkbookRepository,
    private val initializeProjectFiles: InitializeProjectFiles
) {
    private val logger = LoggerFactory.getLogger(OratureWorkbookDataStore::class.java)

    private val _activeWorkbook = MutableStateFlow<Workbook?>(null)
    val activeWorkbook: StateFlow<Workbook?> = _activeWorkbook.asStateFlow()

    private val _activeChapter = MutableStateFlow<Chapter?>(null)
    val activeChapter: StateFlow<Chapter?> = _activeChapter.asStateFlow()

    // Held by identity, not by the chunk's id: when a chunk layout is reloaded (a rechunk undone),
    // its chunks are new objects equal to the old ones, and the steps must switch to them.
    private class HeldChunk(val chunk: Chunk?)

    private val _activeChunk = MutableStateFlow(HeldChunk(null))

    /** The active chunk; emits whenever the chunk object changes, even for an equal one. */
    val activeChunk: Flow<Chunk?> = _activeChunk.map { it.chunk }

    /** The active chunk now. */
    val currentChunk: Chunk? get() = _activeChunk.value.chunk

    private val _currentMode = MutableStateFlow<ProjectMode?>(null)
    val currentMode: StateFlow<ProjectMode?> = _currentMode.asStateFlow()

    /** Last-viewed chapter sort per workbook-descriptor id (JVM: `workbookRecentChapterMap`). */
    private val recentChapterByWorkbook = mutableMapOf<Int, Int>()

    /** The active workbook, or throw — mirrors the JVM `workbook` getter used by bound views. */
    val workbook: Workbook get() = _activeWorkbook.value ?: error("No active workbook")

    /** The active chapter, or throw. */
    val chapter: Chapter get() = _activeChapter.value ?: error("No active chapter")

    /**
     * Set the active workbook + mode (JVM: `activeWorkbookProperty` / `currentModeProperty`) and
     * make sure the project's on-disk files exist.
     *
     * Closes the previously-open workbook when switching projects,
     * matching the JVM app's cached `workbookRepo` lifecycle.
     *
     * Every open first settles the active chapter ([Chapter.settle]), before the previous workbook
     * closes: opening a project, switching to another, and opening narration on the book all end
     * the chapter's undo history and make its rechunk stick.
     *
     * The scaffolding stays wired to this call rather than being left to each screen: two screens
     * open projects today, and anything that reaches `ResourceContainer.load(projectDir)` depends
     * on it having run. A caller that forgot would not fail here — it would fail later, elsewhere,
     * with a missing `manifest.yaml`. The work itself lives in [InitializeProjectFiles]; this only
     * decides when it runs.
     *
     * @return whether the scaffolding succeeded, and if not which step failed. Callers must not
     *   discard it: on a [InitializeProjectFiles.Result.Failed] with `projectUsable == false` the
     *   project should not be presented as open.
     */
    suspend fun open(workbook: Workbook, mode: ProjectMode): InitializeProjectFiles.Result {
        _activeChapter.value?.let { settle(it) }
        val previous = _activeWorkbook.value
        if (previous != null && previous !== workbook) {
            workbookRepository.closeWorkbook(previous)
        }
        _activeWorkbook.value = workbook
        _currentMode.value = mode
        _activeChapter.value = null
        setActiveChunk(null)
        return initializeProjectFiles.execute(workbook, mode)
    }

    /**
     * Closes the open project: settles the active chapter, then closes its workbook, which waits
     * for a change being saved and refuses any after it. For closing the app.
     */
    suspend fun close() = withContext(NonCancellable) {
        _activeChapter.value?.let { settle(it) }
        _activeWorkbook.value?.let { workbookRepository.closeWorkbook(it) }
        _activeWorkbook.value = null
        _activeChapter.value = null
        setActiveChunk(null)
    }

    /**
     * Closes [project]'s workbook, if it is open, before its files are deleted or reset, so nothing
     * writes to the project while it goes.
     */
    suspend fun closeProject(project: WorkbookDescriptor) = closeProjectBooks(listOf(project.targetCollection.id))

    /**
     * Closes the open workbooks of [projectBookIds] (target collections), so each saves what it has,
     * writes no more, and is built again from storage when next opened. For changes made underneath
     * them: deleting, resetting, or moving to another source edition. Builds none, so a project
     * whose books cannot be built is still handled.
     */
    suspend fun closeProjectBooks(projectBookIds: Collection<Int>) = withContext(NonCancellable) {
        if (_activeWorkbook.value?.target?.collectionId in projectBookIds) {
            _activeWorkbook.value = null
            _activeChapter.value = null
            setActiveChunk(null)
        }
        projectBookIds.forEach { workbookRepository.closeOpenWorkbook(it) }
    }

    /**
     * Ends [chapter]'s undo history and makes its rechunk stick ([Chapter.settle]). For leaving a
     * chapter: before another one becomes active, and when its project closes.
     */
    suspend fun settle(chapter: Chapter) {
        val result = chapter.settle()
        if (result !is SaveResult.Saved) logger.error("Could not settle chapter ${chapter.sort}'s chunk layouts: $result")
    }

    /** Set the active chapter and remember it for [workbookDescriptorId] (JVM: `updateLastSelectedChapter`). */
    fun setActiveChapter(chapter: Chapter, workbookDescriptorId: Int) {
        _activeChapter.value = chapter
        setActiveChunk(null)
        recentChapterByWorkbook[workbookDescriptorId] = chapter.sort
    }

    /** Makes [chunk] the active one, unless it already is (the same object). */
    fun setActiveChunk(chunk: Chunk?) {
        if (_activeChunk.value.chunk !== chunk) _activeChunk.value = HeldChunk(chunk)
    }

    /** The chapter sort last viewed for this workbook, if any (restored on reopen). */
    fun lastChapterSort(workbookDescriptorId: Int): Int? = recentChapterByWorkbook[workbookDescriptorId]
}
