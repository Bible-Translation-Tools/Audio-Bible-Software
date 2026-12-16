package org.bibletranslationtools.orature.ui.viewmodels

import org.bibletranslationtools.orature.resources.errUnknown
import org.bibletranslationtools.otter.common.domain.content.RechunkAction
import org.bibletranslationtools.otter.common.domain.model.UndoableChange
import org.bibletranslationtools.otter.common.domain.collections.UpgradeBookEdition
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import org.bibletranslationtools.shared.logging.launchLogged as launchLoggedIn
import kotlinx.coroutines.withContext
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.errOpenProject
import kotlinx.coroutines.CoroutineScope
import org.bibletranslationtools.orature.services.OratureProjectEvents
import org.bibletranslationtools.orature.services.OratureSaveMessages
import org.bibletranslationtools.orature.services.OratureWorkbookDataStore
import org.bibletranslationtools.orature.ui.translation.ChunkingStep
import org.jetbrains.compose.resources.getString
import org.bibletranslationtools.otter.common.domain.project.InitializeProjectFiles
import org.bibletranslationtools.otter.common.domain.project.OpenWorkbook
import org.bibletranslationtools.otter.common.data.primitives.CheckingStatus
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import org.bibletranslationtools.otter.common.data.workbook.Chapter
import org.bibletranslationtools.otter.common.data.workbook.Chunk
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** One chunk in the steps-drawer sub-list (JVM: `ChunkViewData`). */
data class OratureChunkViewData(
    val number: Int,
    val completed: Boolean,
    val selected: Boolean
)

/** UI state for the oral-translation page shell (JVM: `TranslationViewModel2` + header/drawer). */
/** What a requested step change should do — see [chunkNavAction]. */
internal enum class ChunkNavAction {
    /** Switch steps without touching chunks (never destructive). */
    NAVIGATE,
    /** Commit chunk edits (one undoable rechunk in the chapter's undo history) and then switch. */
    SAVE_THEN_NAVIGATE,
    /** Ask first — committing would lose existing recordings once the rechunk sticks. */
    CONFIRM_DATA_LOSS
}

/**
 * The chunk-navigation rules, mirroring the JVM (`ChunkingViewModel.requestToNavigate` +
 * `undock`). Committing chunk edits is a rechunk: the old layout and its takes stay, inactive and
 * undoable from Chunking, until the user leaves the chapter, when the rechunk sticks and they are
 * lost. So:
 *  - only moving FORWARD out of Chunking may commit (going back to Consume must not);
 *  - and if that commit would replace a layout with recordings ([existingChunkCount] > 0) while
 *    there are unsaved edits, the user must confirm first — cancelling leaves the edits unsaved so
 *    they can be undone with the takes intact.
 */
internal fun chunkNavAction(
    current: ChunkingStep,
    target: ChunkingStep,
    hasUnsavedChunkEdits: Boolean,
    existingChunkCount: Int
): ChunkNavAction {
    val leavingChunkingForward =
        current == ChunkingStep.CHUNKING && target.ordinal > ChunkingStep.CHUNKING.ordinal
    if (!leavingChunkingForward) return ChunkNavAction.NAVIGATE
    if (hasUnsavedChunkEdits && existingChunkCount > 0) return ChunkNavAction.CONFIRM_DATA_LOSS
    return ChunkNavAction.SAVE_THEN_NAVIGATE
}

data class OratureTranslationUiState(
    val isLoading: Boolean = true,
    val bookTitle: String = "",
    val activeChapterTitle: String = "",
    val activeChapterSort: Int? = null,
    val chapters: List<OratureChapterGridItem> = emptyList(),
    val editionNotice: OratureEditionNotice? = null,
    val hasPreviousChapter: Boolean = false,
    val hasNextChapter: Boolean = false,
    /** The step whose screen is shown in the center. */
    val selectedStep: ChunkingStep = ChunkingStep.CONSUME_AND_VERBALIZE,
    /**
     * The furthest step the user may open; later steps are locked (JVM: reachableStep, computed
     * from chapter/chunk progress in [updateReachableStep]). Starts at CHUNKING (only Consume +
     * Chunking open) until chunks exist and gain audio/checking status.
     */
    val reachableStep: ChunkingStep = ChunkingStep.CHUNKING,
    /** The chapter's chunks (populated once chunking is done); drives the drawer sub-lists. */
    val chunks: List<OratureChunkViewData> = emptyList(),
    /** The active chunk's sort number (the chunk shown in Blind Draft / later steps), or null. */
    val activeChunkSort: Int? = null,
    /** True when the source has no audio for this chapter (Consume → SourceAudioMissing). */
    val noSourceAudio: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    /**
     * Set when the user tried to navigate FORWARD out of Chunking with unsaved chunk edits while the
     * chapter already has chunks (and therefore recordings) that the rechunk would replace. Holds the
     * step they asked for until they confirm or cancel (JVM: `ChunkingViewModel.requestToNavigate`'s
     * `rechunk_data_loss_warning` ConfirmDialog). Cancelling leaves the chunk edits unsaved, so the
     * user can undo them and keep their existing takes.
     */
    val pendingChunkNavStep: ChunkingStep? = null,
    /**
     * Set when the header's undo or redo would switch away from a chunk layout that has recordings:
     * how many. The layout becomes inactive, and it is deleted with them when the user leaves the
     * chapter (unless they switch back first), so the user confirms
     * ([OratureTranslationViewModel.confirmUndoRechunk]) or cancels first.
     */
    val undoRechunkRecordings: Int? = null,
    /** Source scripture text for the right-hand drawer. */
    val sourceText: String = "",
    /** The source resource's title (JVM: `SourceTextDrawer.sourceInfoProperty`), e.g.
     *  "English Unlocked Literal Bible (Audio)" — shown as the drawer's content heading. */
    val sourceTitle: String = "",
    /** The source resource's license identifier (JVM: `licenseProperty`), e.g. "CC BY-SA 4.0". */
    val sourceLicense: String = "",
    /** The verse label (e.g. "3" or "3-4") to highlight in the source-text drawer, tracking
     *  whichever step's playhead is active right now (JVM: `SourceTextDrawer.highlightedChunk`,
     *  fed via `TranslationViewModel2.currentMarkerProperty` from Consume/Final Review). Null when
     *  no step with a full-chapter source view is active, or the playhead precedes any verse. */
    val highlightedVerseLabel: String? = null,
    /** True while an external editor plugin has a take open (JVM: `shouldBlockWindowCloseRequest`/
     *  `externalPluginOpenedProperty` — there it blocks the OS window close; here, since there's no
     *  separate window, it blocks in-app navigation instead: switching steps, chapters, or leaving
     *  the translation page). Set by whichever step has a plugin open (currently Final Review). */
    val pluginOpen: Boolean = false,
    val error: String? = null
)

/**
 * The furthest step that may be opened: what the chapter's saved chunks allow
 * ([fromSavedChunks]), or Blind Draft while Chunking holds placed markers it has not saved.
 *
 * A translation chapter starts with no chunks, and Chunking's markers become chunks only when the
 * user moves forward out of Chunking (see [chunkNavAction]). Going by the saved chunks alone, a
 * chapter that was never chunked could not open Blind Draft, and so could never save its markers.
 */
internal fun reachableStep(fromSavedChunks: ChunkingStep, unsavedChunkMarkers: Boolean): ChunkingStep =
    if (unsavedChunkMarkers && fromSavedChunks.ordinal < ChunkingStep.BLIND_DRAFT.ordinal) {
        ChunkingStep.BLIND_DRAFT
    } else {
        fromSavedChunks
    }

/**
 * Drives the Orature oral-translation page shell (Phase 6a): loads the workbook for a clicked
 * (translation-mode) book, publishes it to the shared [OratureWorkbookDataStore], and exposes the
 * header state (book/chapter, prev/next), the steps-drawer state (selected/reachable step, chunks,
 * no-source-audio), and step navigation. The step BODIES (Consume, Chunking, …) arrive in 6b/6c.
 */
class OratureTranslationViewModel(
    private val workbookDescriptorId: Int
) : ViewModel(), KoinComponent {

    private val openWorkbook: OpenWorkbook by inject()
    private val upgradeBookEdition: UpgradeBookEdition by inject()
    private val projectEvents: OratureProjectEvents by inject()
    private val workbookDataStore: OratureWorkbookDataStore by inject()
    private val saveMessages: OratureSaveMessages by inject()
    // :shared's app-lifetime scope: leaving the chapter must finish after this ViewModel is cleared.
    private val appScope: CoroutineScope by inject()

    private val _uiState = MutableStateFlow(OratureTranslationUiState())
    val uiState: StateFlow<OratureTranslationUiState> = _uiState.asStateFlow()

    private var chapters: List<Chapter> = emptyList()
    private var chunkJob: kotlinx.coroutines.Job? = null
    private var reachableJob: kotlinx.coroutines.Job? = null

    private data class LoadResult(
        val bookTitle: String,
        val mode: ProjectMode,
        val chapters: List<Chapter>,
        val completed: Map<Int, Boolean>,
        val noSourceAudio: Boolean,
        val sourceTitle: String,
        val sourceLicense: String
    )

    /** True when the source has no audio for [sort] (drives Consume → SourceAudioMissing). */
    private fun hasNoSourceAudio(sort: Int?): Boolean {
        if (sort == null) return true
        val wb = workbookDataStore.activeWorkbook.value ?: return true
        return runCatching { wb.sourceAudioAccessor.getChapter(sort, wb.target) }.getOrNull() == null
    }

    init {
        load()
        // The header's undo and redo follow the active chapter's history (and the step's own
        // unsaved edits, see publishUndoRedo).
        launchLogged { undoRedoOf(workbookDataStore.activeChapter).collect { publishUndoRedo() } }
        // Keep the right-hand source-text drawer in sync with the active chunk (JVM: sourceTextBinding
        // → getChunkSourceText). Shown on Peer-Edit-and-later steps and when source audio is missing.
        launchLogged {
            workbookDataStore.activeChunk.collect { chunk -> updateSourceText(chunk) }
        }
    }

    /** Load the source scripture text for [chunk] (or the chapter when null) into the drawer. */
    private fun updateSourceText(chunk: org.bibletranslationtools.otter.common.data.workbook.Chunk?) {
        val wb = workbookDataStore.activeWorkbook.value ?: return
        val chapterSort = _uiState.value.activeChapterSort
            ?: workbookDataStore.activeChapter.value?.sort ?: return
        launchLogged {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    val accessor = wb.projectFilesAccessor
                    val slug = wb.source.slug
                    val verses = if (chunk != null) {
                        accessor.getChunkText(slug, chapterSort, chunk.start, chunk.end)
                    } else {
                        accessor.getChapterText(slug, chapterSort)
                    }
                    buildString { verses.forEach { append(it); append("\n") } }
                }.getOrDefault("")
            }
            _uiState.value = _uiState.value.copy(sourceText = text)
        }
    }

    private fun load() {
        launchLogged {
            // A reload drops a rechunk warning still showing, and the undo or redo waiting on it.
            if (_uiState.value.undoRechunkRecordings != null) chapterStepInProgress = false
            _uiState.value = OratureTranslationUiState(isLoading = true)
            try {
                // Descriptor lookup, workbook resolution, chapter ordering and completion come
                // from OpenWorkbook, which dispatches to IO itself. What stays here is the
                // app-side work that is still file I/O: scaffolding the project files and
                // probing the source RC for chapter audio.
                val opened = openWorkbook.openWithChapters(workbookDescriptorId)
                val scaffolded = workbookDataStore.open(opened.workbook, opened.mode)
                if (scaffolded is InitializeProjectFiles.Result.Failed) {
                    logFailure("scaffolding project files (${scaffolded.step})", scaffolded.cause)
                    // Chunking loads the project RC to copy source audio, so a missing manifest.yaml
                    // would surface there instead of here, looking like an unrelated failure.
                    if (!scaffolded.projectUsable) {
                        _uiState.value = OratureTranslationUiState(
                            isLoading = false,
                            error = getString(Res.string.errOpenProject)
                        )
                        return@launchLogged
                    }
                }
                val loaded = withContext(Dispatchers.IO) {
                    val workbook = opened.workbook
                    val restoredSort = workbookDataStore.lastChapterSort(workbookDescriptorId)
                    val activeSort = (opened.chapters.firstOrNull { it.sort == restoredSort }
                        ?: opened.chapters.firstOrNull())?.sort
                    val noSource = runCatching {
                        activeSort != null &&
                            workbook.sourceAudioAccessor.getChapter(activeSort, workbook.target) == null
                    }.getOrDefault(true)
                    LoadResult(
                        workbook.target.title.ifEmpty { workbook.target.slug.uppercase() },
                        opened.mode,
                        opened.chapters,
                        opened.completedByChapterSort,
                        noSource,
                        sourceTitle = workbook.source.resourceMetadata.title,
                        sourceLicense = workbook.source.resourceMetadata.license
                    )
                }

                chapters = loaded.chapters
                val restoredSort = workbookDataStore.lastChapterSort(workbookDescriptorId)
                val active = chapters.firstOrNull { it.sort == restoredSort } ?: chapters.firstOrNull()
                if (active != null) workbookDataStore.setActiveChapter(active, workbookDescriptorId)

                _uiState.value = OratureTranslationUiState(
                    isLoading = false,
                    bookTitle = loaded.bookTitle,
                    activeChapterTitle = active?.title.orEmpty(),
                    activeChapterSort = active?.sort,
                    chapters = buildGrid(active?.sort, loaded.completed),
                    hasPreviousChapter = hasNeighbor(active?.sort, step = -1),
                    hasNextChapter = hasNeighbor(active?.sort, step = +1),
                    noSourceAudio = loaded.noSourceAudio,
                    sourceTitle = loaded.sourceTitle,
                    sourceLicense = loaded.sourceLicense
                )
                publishUndoRedo() // the fresh state above dropped the header's undo/redo flags
                loadEditionNotice { opened.workbook.target.collectionId }
                updateReachableStep()
                if (active != null) resumeStepForChapter(active, active.sort)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logFailure("loading the translation screen", e)
                _uiState.value = OratureTranslationUiState(isLoading = false, error = e.message ?: getString(Res.string.errUnknown))
            }
        }
    }

    /**
     * Jump to the furthest step this chapter's chunks have actually reached (JVM: navigateChapter →
     * `updateStep { selectedStepProperty.set(if (reachable == CHUNKING) CONSUME_AND_VERBALIZE else
     * reachable) }`), instead of always opening on Consume. Runs ONCE per chapter (re)load — not on
     * every later [updateReachableStep] recomputation — so it doesn't yank the user back to an
     * earlier step mid-work just because chunk progress changed underneath them.
     */
    private fun resumeStepForChapter(chapter: Chapter, sort: Int) {
        launchLogged {
            val reachable = withContext(Dispatchers.IO) {
                val chunkList = runCatching {
                    chapter.chunksSuspend().filter { it.contentType == ContentType.TEXT }
                }.getOrDefault(emptyList())
                computeReachableStep(chunkList)
            }
            if (_uiState.value.activeChapterSort != sort) return@launchLogged // chapter changed again meanwhile
            val resumedStep = if (reachable == ChunkingStep.CHUNKING) {
                ChunkingStep.CONSUME_AND_VERBALIZE
            } else {
                reachable
            }
            _uiState.value = _uiState.value.copy(selectedStep = resumedStep)
            if (resumedStep.ordinal >= ChunkingStep.BLIND_DRAFT.ordinal) loadChunks()
        }
    }

    // The active step's undo/redo registers handlers here so the page header's undo/redo drive it
    // (JVM: the chunking VM writes translationViewModel's can-undo/redo). Each step keeps its own
    // history (Blind Draft and Peer Edit per chunk). On Chunking, once its unsaved marker edits are
    // undone, the header drives the chapter's history of rechunks: only there can a rechunk be
    // undone. [beforeChapterUndoHandler] and [afterChapterUndoHandler] run around a chapter undo or
    // redo.
    private var undoHandler: (() -> Unit)? = null
    private var redoHandler: (() -> Unit)? = null
    private var beforeChapterUndoHandler: () -> Unit = {}
    private var afterChapterUndoHandler: () -> Unit = {}
    private var stepCanUndo = false
    private var stepCanRedo = false

    fun setUndoRedoHandlers(
        undo: () -> Unit = {},
        redo: () -> Unit = {},
        beforeChapterUndo: () -> Unit = {},
        afterChapterUndo: () -> Unit = {}
    ) {
        undoHandler = undo
        redoHandler = redo
        beforeChapterUndoHandler = beforeChapterUndo
        afterChapterUndoHandler = afterChapterUndo
    }

    fun clearUndoRedoHandlers() {
        undoHandler = null
        redoHandler = null
        beforeChapterUndoHandler = {}
        afterChapterUndoHandler = {}
        stepCanUndo = false
        stepCanRedo = false
        publishUndoRedo()
    }

    fun updateChunkUndoRedo(canUndo: Boolean, canRedo: Boolean) {
        stepCanUndo = canUndo
        stepCanRedo = canRedo
        publishUndoRedo()
    }

    /** The chapter's history of rechunks, while Chunking is the step on screen; null elsewhere. */
    private fun rechunkHistory(): Chapter? =
        workbookDataStore.activeChapter.value?.takeIf { _uiState.value.selectedStep == ChunkingStep.CHUNKING }

    private fun publishUndoRedo() {
        val chapter = rechunkHistory()
        val canUndo = stepCanUndo || chapter?.canUndo?.value == true
        val canRedo = stepCanRedo || chapter?.canRedo?.value == true
        val s = _uiState.value
        if (s.canUndo != canUndo || s.canRedo != canRedo) {
            _uiState.value = s.copy(canUndo = canUndo, canRedo = canRedo)
        }
    }

    /**
     * The step's unsaved edits first, newest last in, then the chapter's history. (Redo takes the
     * step's edits first too; an undone chapter change is redone once those are.)
     */
    fun onUndo() {
        val undo = undoHandler
        if (undo != null && stepCanUndo) { undo(); return }
        val chapter = rechunkHistory() ?: return
        if (!chapter.canUndo.value) return
        startChapterStep(redo = false) { chapter.peekUndo() }
    }

    fun onRedo() {
        val redo = redoHandler
        if (redo != null && stepCanRedo) { redo(); return }
        val chapter = rechunkHistory() ?: return
        if (!chapter.canRedo.value) return
        startChapterStep(redo = true) { chapter.peekRedo() }
    }

    // A chapter undo or redo in progress, from its click until it is saved or the user cancels its
    // warning. Clicks meanwhile are ignored: a second click would check the same history entry while
    // the first one's step is still saving, then undo the entry after it without asking. Main only.
    private var chapterStepInProgress = false

    // The undo or redo waiting on the rechunk warning, if one is showing.
    private var warnedChapterStepIsRedo = false

    /**
     * Undoing or redoing a rechunk makes the active layout inactive, and it is deleted with its
     * recordings when the user leaves the chapter (unless they switch back first): ask first.
     */
    private fun startChapterStep(redo: Boolean, next: () -> UndoableChange?) {
        if (chapterStepInProgress) return
        chapterStepInProgress = true
        launchLogged {
            var started = false
            try {
                val atRisk = (next() as? RechunkAction)?.recordingsAtRisk() ?: 0
                if (atRisk > 0) {
                    warnedChapterStepIsRedo = redo
                    _uiState.value = _uiState.value.copy(undoRechunkRecordings = atRisk)
                } else {
                    runChapterStep(redo)
                }
                started = true
            } finally {
                if (!started) chapterStepInProgress = false
            }
        }
    }

    /** The user accepted the rechunk warning: undo or redo it. */
    fun confirmUndoRechunk() {
        if (_uiState.value.undoRechunkRecordings == null) return
        _uiState.value = _uiState.value.copy(undoRechunkRecordings = null)
        runChapterStep(warnedChapterStepIsRedo)
    }

    /** The user kept the layout: nothing is undone or redone. */
    fun cancelUndoRechunk() {
        if (_uiState.value.undoRechunkRecordings == null) return
        _uiState.value = _uiState.value.copy(undoRechunkRecordings = null)
        chapterStepInProgress = false
    }

    private fun runChapterStep(redo: Boolean) {
        val chapter = rechunkHistory()
        if (chapter == null) { chapterStepInProgress = false; return }
        val after = afterChapterUndoHandler
        launchLogged {
            try {
                beforeChapterUndoHandler()
                saveMessages.report(if (redo) chapter.redo() else chapter.undo())
                afterChapterUndoRedo(after)
            } finally {
                chapterStepInProgress = false
            }
        }
    }

    /** The step on screen and the steps drawer show what the chapter undo or redo saved. */
    private fun afterChapterUndoRedo(after: () -> Unit) {
        // Only while the step that started the undo or redo is still the registered one.
        if (afterChapterUndoHandler === after) after()
        onChunkTakesChanged()
    }

    /**
     * Dock: the page entered composition, e.g. back from narration, which settled the chapter when
     * it opened the book. Points the shared active chapter back at the one this page shows.
     */
    fun onDock() {
        val sort = _uiState.value.activeChapterSort ?: return
        val chapter = chapters.firstOrNull { it.sort == sort } ?: return
        launchLogged {
            if (workbookDataStore.activeChapter.value != chapter) {
                workbookDataStore.setActiveChapter(chapter, workbookDescriptorId)
                if (_uiState.value.selectedStep.ordinal >= ChunkingStep.BLIND_DRAFT.ordinal) loadChunks()
            }
        }
    }

    // Final Review registers its "open in external editor" action here so the header's Open-In
    // button (JVM: OpenInPluginEvent) drives it, mirroring the undo/redo handler pattern above.
    private var openInHandler: (() -> Unit)? = null

    fun setOpenInHandler(handler: () -> Unit) {
        openInHandler = handler
    }

    fun clearOpenInHandler() {
        openInHandler = null
    }

    fun onOpenIn() { openInHandler?.invoke() }

    /** Lock/unlock in-app navigation while an external editor plugin has a take open (JVM:
     *  the window-close guard, adapted — see [OratureTranslationUiState.pluginOpen]). */
    fun setPluginOpen(open: Boolean) {
        _uiState.value = _uiState.value.copy(pluginOpen = open)
    }

    /** Set by whichever step tracks a full-chapter playhead (JVM: binding `currentMarkerProperty`
     *  to that step's `highlightedMarkerIndexProperty`) so the source-text drawer's highlight
     *  follows along. Pass null to clear (e.g. when that step unmounts). */
    fun setHighlightedVerse(label: String?) {
        if (_uiState.value.highlightedVerseLabel != label) {
            _uiState.value = _uiState.value.copy(highlightedVerseLabel = label)
        }
    }

    // The active Chunking VM registers an awaited save here so leaving the step forward saves its
    // marker edits as a rechunk (committed + readable) BEFORE the next step loads — matching
    // Orature's undock save. It returns whether the layout was saved (or there was nothing to save);
    // the step changes only when it was.
    private var chunkSaveHandler: (suspend () -> Boolean)? = null
    fun setChunkSaveHandler(handler: suspend () -> Boolean) { chunkSaveHandler = handler }
    fun clearChunkSaveHandler() { chunkSaveHandler = null }

    /** What the chapter's saved chunks allow, before [unsavedChunkMarkers] is taken into account. */
    private var reachableFromSavedChunks = ChunkingStep.CHUNKING
    private var unsavedChunkMarkers = false

    /**
     * Chunking reports whether it holds placed markers that are not saved yet; it reports false
     * when its screen leaves, since only leaving Chunking forward saves them. See [reachableStep].
     */
    fun updateUnsavedChunkMarkers(unsaved: Boolean) {
        unsavedChunkMarkers = unsaved
        publishReachableStep(reachableFromSavedChunks)
    }

    private fun publishReachableStep(fromSavedChunks: ChunkingStep) {
        reachableFromSavedChunks = fromSavedChunks
        val reachable = reachableStep(fromSavedChunks, unsavedChunkMarkers)
        if (_uiState.value.reachableStep != reachable) {
            _uiState.value = _uiState.value.copy(reachableStep = reachable)
        }
    }

    /**
     * Whether the open project was closed underneath this screen: an import of this same book's
     * project file closes it, and a closed workbook refuses every change. The user then opens the
     * project again from the project list.
     */
    fun projectClosed(): Boolean = workbookDataStore.activeWorkbook.value?.isClosed == true

    /** Reload after an import (source audio may now exist → recompute noSourceAudio). */
    fun refresh() {
        // Re-fetch the workbook so the source-audio accessor rescans (its cache is per-instance).
        load()
    }

    /**
     * Navigate to a step (JVM: navigateStep) — only if it is reachable and no plugin is open. Always
     * resets the active chunk back to the first one: switching steps (e.g. Blind Draft chunk 3 →
     * Peer Edit) should start fresh at chunk 1 rather than carry over whichever chunk the previous
     * step happened to be on (clearing `activeChunkSort` makes [applyChunkState]'s fallback resolve
     * to the first chunk once [loadChunks] re-subscribes).
     */
    fun selectStep(step: ChunkingStep) {
        val s = _uiState.value
        if (s.pluginOpen) return
        if (step.ordinal > s.reachableStep.ordinal) return

        // Committing chunk edits replaces the chapter's layout and, once the rechunk sticks, its
        // recordings, so navigating FORWARD out of Chunking with unsaved edits must be confirmed when
        // the chapter already has chunks. Until the user confirms we neither save nor navigate —
        // that's what lets them cancel, undo the chunk move, and keep their takes. chunkCount is only
        // read when it can matter (a forward leave with unsaved edits), so the common path stays
        // synchronous.
        val mayNeedConfirm = chunkNavAction(s.selectedStep, step, stepCanUndo, existingChunkCount = 1) ==
            ChunkNavAction.CONFIRM_DATA_LOSS
        if (mayNeedConfirm) {
            launchLogged {
                val action = chunkNavAction(s.selectedStep, step, stepCanUndo, activeChapterChunkCount())
                if (action == ChunkNavAction.CONFIRM_DATA_LOSS) {
                    _uiState.value = _uiState.value.copy(pendingChunkNavStep = step)
                } else {
                    commitStepNavigation(step) // nothing recorded yet — nothing to lose
                }
            }
            return
        }
        commitStepNavigation(step)
    }

    /** Proceed with a step change, saving Chunking's edits first when moving FORWARD past it. */
    private fun commitStepNavigation(step: ChunkingStep) {
        val s = _uiState.value
        // Save ONLY when navigating forward past Chunking (JVM `undock()`'s
        // `selectedStep.ordinal > CHUNKING.ordinal`). Going backward (e.g. to Consume) must not
        // rechunk. The handler itself no-ops when there are no edits.
        val save = chunkSaveHandler
        val leavingForward = chunkNavAction(s.selectedStep, step, hasUnsavedChunkEdits = false, existingChunkCount = 0) ==
            ChunkNavAction.SAVE_THEN_NAVIGATE
        if (leavingForward && save != null) {
            // Persist and WAIT before switching, so the next step reads committed chunk content
            // (JVM saves synchronously in undock before navigating).
            launchLogged {
                // Save-first: stay on Chunking with the edits when it did not save.
                val saved = runCatching { save() }
                    .onFailure { logFailure("saving chunks before leaving the step", it) }
                    .getOrDefault(false)
                if (!saved) {
                    // The failure has been shown.
                    _uiState.value = _uiState.value.copy(pendingChunkNavStep = null)
                    return@launchLogged
                }
                _uiState.value = _uiState.value.copy(selectedStep = step, activeChunkSort = null, pendingChunkNavStep = null)
                publishUndoRedo() // the chapter's rechunk history shows on Chunking only
                if (step.ordinal >= ChunkingStep.BLIND_DRAFT.ordinal) loadChunks()
            }
        } else {
            _uiState.value = s.copy(selectedStep = step, activeChunkSort = null, pendingChunkNavStep = null)
            publishUndoRedo() // the chapter's rechunk history shows on Chunking only
            if (step.ordinal >= ChunkingStep.BLIND_DRAFT.ordinal) loadChunks()
        }
    }

    /** The user accepted replacing this chapter's recordings — commit the chunk edits and navigate. */
    fun confirmPendingChunkNav() {
        val step = _uiState.value.pendingChunkNavStep ?: return
        commitStepNavigation(step)
    }

    /** Dismiss the warning and stay on Chunking with the edits still UNSAVED (so undo can restore
     *  the previous chunk layout and the existing takes remain intact). */
    fun cancelPendingChunkNav() {
        _uiState.value = _uiState.value.copy(pendingChunkNavStep = null)
    }

    /** The active chapter's existing chunk count (JVM: `workbookDataStore.chapter.chunkCount`) —
     *  non-zero means there are chunks whose takes a rechunk would replace. */
    private suspend fun activeChapterChunkCount(): Int {
        val chapterSort = _uiState.value.activeChapterSort ?: return 0
        val chapter = chapters.firstOrNull { it.sort == chapterSort } ?: return 0
        return withContext(Dispatchers.IO) {
            runCatching { chapter.chunkCount() }.getOrDefault(0)
        }
    }

    /**
     * Subscribe to the active chapter's TEXT chunks (JVM: subscribeToChunks). Reactive because chunks
     * are created asynchronously when Chunking saves — a one-shot read would race that and find none.
     * Keeps the current chunk selected across emissions; auto-selects the first (unrecorded) chunk
     * when nothing is selected yet.
     */
    fun loadChunks() {
        val chapterSort = _uiState.value.activeChapterSort ?: return
        val chapter = chapters.firstOrNull { it.sort == chapterSort } ?: return
        chunkJob?.cancel()
        chunkJob = launchLogged {
            chapter.observableFlowChunks
                .map { list -> list.filter { it.contentType == ContentType.TEXT } }
                .collect { chunkList -> applyChunkState(chunkList) }
        }
    }

    /**
     * A take was recorded / selected / deleted on a chunk step (JVM: refreshChunkList). Take
     * selection doesn't change content rows, so [observableFlowChunks] won't re-emit — re-read the
     * current chunk state so the drawer completion + reachable step update.
     */
    fun onChunkTakesChanged() {
        val chapterSort = _uiState.value.activeChapterSort ?: return
        val chapter = chapters.firstOrNull { it.sort == chapterSort } ?: return
        launchLogged {
            val chunkList = withContext(Dispatchers.IO) {
                runCatching { chapter.chunksSuspend().filter { it.contentType == ContentType.TEXT } }
                    .getOrDefault(emptyList())
            }
            applyChunkState(chunkList)
        }
    }

    /** Publish the drawer chunk list (step-aware completion), keep a chunk active, and recompute the
     *  reachable step from the chunks' audio/checking status (JVM: loadChunks + updateStep). */
    private suspend fun applyChunkState(chunkList: List<Chunk>) {
        val activeSort = _uiState.value.activeChunkSort
        val active = chunkList.firstOrNull { it.sort == activeSort }
            ?: chunkList.firstOrNull { !it.hasSelectedAudio() }
            ?: chunkList.firstOrNull()
        // The same object, not only the same sort: after a layout reload (a rechunk undone or redone)
        // the chunks are new objects, and the steps must act on those.
        workbookDataStore.setActiveChunk(active)
        val step = _uiState.value.selectedStep
        _uiState.value = _uiState.value.copy(
            chunks = chunkList.map {
                OratureChunkViewData(it.sort, stepCompleted(it, step), it.sort == active?.sort)
            },
            activeChunkSort = active?.sort
        )
        publishReachableStep(computeReachableStep(chunkList))
    }

    /** Whether a chunk counts as "done" for the drawer checkmark at [step] (JVM: loadChunks.completed). */
    private suspend fun stepCompleted(chunk: Chunk, step: ChunkingStep): Boolean = when (step) {
        ChunkingStep.BLIND_DRAFT -> chunk.hasSelectedAudio()
        ChunkingStep.PEER_EDIT -> chunk.checkingStatus().ordinal >= CheckingStatus.PEER_EDIT.ordinal
        ChunkingStep.KEYWORD_CHECK -> chunk.checkingStatus().ordinal >= CheckingStatus.KEYWORD.ordinal
        ChunkingStep.VERSE_CHECK -> chunk.checkingStatus().ordinal >= CheckingStatus.VERSE.ordinal
        else -> false
    }

    /**
     * Keep [OratureTranslationUiState.reachableStep] current for the active chapter (JVM: updateStep).
     * Runs independently of the selected step so the steps drawer unlocks Blind Draft the moment
     * chunks are created, then Peer Edit once every chunk has selected audio, and so on. Re-created on
     * each chapter change; take-selection changes (which don't re-emit here) go through
     * [onChunkTakesChanged].
     */
    private fun updateReachableStep() {
        val chapterSort = _uiState.value.activeChapterSort ?: return
        val chapter = chapters.firstOrNull { it.sort == chapterSort } ?: return
        reachableJob?.cancel()
        reachableJob = launchLogged {
            chapter.observableFlowChunks
                .map { list -> list.filter { it.contentType == ContentType.TEXT } }
                .collect { chunkList ->
                    publishReachableStep(computeReachableStep(chunkList))
                }
        }
    }

    /** The furthest reachable step given the chunks' progress (JVM: updateStep). */
    private suspend fun computeReachableStep(chunkList: List<Chunk>): ChunkingStep = when {
        chunkList.isEmpty() -> ChunkingStep.CHUNKING
        chunkList.all { it.checkingStatus() == CheckingStatus.VERSE } -> ChunkingStep.FINAL_REVIEW
        chunkList.all { it.checkingStatus().ordinal >= CheckingStatus.KEYWORD.ordinal } -> ChunkingStep.VERSE_CHECK
        chunkList.all { it.checkingStatus().ordinal >= CheckingStatus.PEER_EDIT.ordinal } -> ChunkingStep.KEYWORD_CHECK
        chunkList.all { it.hasSelectedAudio() } -> ChunkingStep.PEER_EDIT
        else -> ChunkingStep.BLIND_DRAFT
    }

    /** Select a chunk by sort (JVM: selectChunk) — drives the Blind Draft / later step bodies. */
    fun selectChunk(sort: Int) {
        if (_uiState.value.pluginOpen) return
        val chapterSort = _uiState.value.activeChapterSort ?: return
        val chapter = chapters.firstOrNull { it.sort == chapterSort } ?: return
        launchLogged {
            val chunk = withContext(Dispatchers.IO) {
                runCatching { chapter.chunksSuspend().firstOrNull { it.sort == sort } }.getOrNull()
            } ?: return@launchLogged
            workbookDataStore.setActiveChunk(chunk)
            _uiState.value = _uiState.value.copy(
                chunks = _uiState.value.chunks.map { it.copy(selected = it.number == sort) },
                activeChunkSort = sort
            )
        }
    }

    fun selectChapter(sort: Int) {
        if (_uiState.value.pluginOpen) return
        val chapter = chapters.firstOrNull { it.sort == sort } ?: return
        // Settle the chapter on screen (its undo history ends, a rechunk sticks) before showing the
        // next one, so no step acts on the new chapter while the old one is still unsettled.
        launchLogged {
            workbookDataStore.activeChapter.value?.takeIf { it != chapter }?.let { workbookDataStore.settle(it) }
            showChapter(chapter, sort)
        }
    }

    private fun showChapter(chapter: Chapter, sort: Int) {
        workbookDataStore.setActiveChapter(chapter, workbookDescriptorId)
        val current = _uiState.value
        _uiState.value = current.copy(
            activeChapterTitle = chapter.title,
            activeChapterSort = chapter.sort,
            chapters = current.chapters.map { it.copy(selected = it.sort == sort) },
            hasPreviousChapter = hasNeighbor(sort, step = -1),
            hasNextChapter = hasNeighbor(sort, step = +1),
            // Transient placeholder while the resumed step is computed below (JVM: navigateChapter
            // clears selectedStepProperty, then updateStep's callback sets it once chunk progress
            // is known) — resumeStepForChapter corrects this to wherever the chapter's progress
            // actually left off, matching JVM instead of always reopening on Consume.
            selectedStep = ChunkingStep.CONSUME_AND_VERBALIZE
        )
        updateReachableStep()
        launchLogged {
            val noSource = withContext(Dispatchers.IO) { hasNoSourceAudio(sort) }
            if (_uiState.value.activeChapterSort == sort) {
                _uiState.value = _uiState.value.copy(noSourceAudio = noSource)
            }
        }
        resumeStepForChapter(chapter, sort)
    }

    fun selectPreviousChapter() = stepChapter(step = -1)
    fun selectNextChapter() = stepChapter(step = +1)

    private fun stepChapter(step: Int) {
        val activeSort = _uiState.value.activeChapterSort ?: return
        val index = chapters.indexOfFirst { it.sort == activeSort }
        chapters.getOrNull(index + step)?.let { selectChapter(it.sort) }
    }

    private fun hasNeighbor(activeSort: Int?, step: Int): Boolean {
        if (activeSort == null) return false
        val index = chapters.indexOfFirst { it.sort == activeSort }
        return index >= 0 && chapters.getOrNull(index + step) != null
    }

    /**
     * Whether a newer edition is installed and which chapters keep an earlier edition's verses,
     * for the banner and the chapter grid. Changing edition happens from home (O1-Q4).
     */
    private fun loadEditionNotice(projectBookId: () -> Int) = launchLogged {
        val book = try {
            withContext(Dispatchers.IO) { upgradeBookEdition.editionState(projectBookId()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFailure("loading the book's source editions", e)
            null
        } ?: return@launchLogged
        val held = book.heldBackChapters.toSet()
        val newest = book.choices.firstOrNull { it.newer }
        _uiState.value = _uiState.value.copy(
            editionNotice = OratureEditionNotice(newest?.edition, newest?.distinguishingCode, book.heldBackChapters)
                .takeIf { newest != null || held.isNotEmpty() },
            chapters = _uiState.value.chapters.map { it.copy(heldBack = it.sort in held) }
        )
    }

    private fun buildGrid(activeSort: Int?, completed: Map<Int, Boolean>): List<OratureChapterGridItem> =
        chapters.map { chapter ->
            OratureChapterGridItem(
                sort = chapter.sort,
                title = chapter.title,
                completed = completed[chapter.sort] ?: false,
                selected = chapter.sort == activeSort
            )
        }

    override fun onCleared() {
        // Leaving the book settles its chapter. This ViewModel's scope is gone, so it runs in the
        // app's scope, and only while that chapter is still the active one: another screen that
        // made a different chapter active has settled this one already.
        val sort = _uiState.value.activeChapterSort
        chapters.firstOrNull { it.sort == sort }?.let { leaving ->
            appScope.launchLoggedIn(owner = this) {
                if (workbookDataStore.activeChapter.value == leaving) workbookDataStore.settle(leaving)
            }
        }
        // See OratureNarrationViewModel.onCleared — the home ring is stale until someone says the
        // book changed, and the translation steps (chunking, blind draft, peer edit, chapter
        // review) all move this book's progress.
        projectEvents.notifyProgressChanged(workbookDescriptorId)
        super.onCleared()
    }
}

/** Emits whenever the active chapter, or whether its history can undo or redo, changes. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private fun undoRedoOf(active: StateFlow<Chapter?>): kotlinx.coroutines.flow.Flow<Unit> =
    active.flatMapLatest { chapter ->
        if (chapter == null) flowOf(Unit) else combine(chapter.canUndo, chapter.canRedo) { _, _ -> }
    }
