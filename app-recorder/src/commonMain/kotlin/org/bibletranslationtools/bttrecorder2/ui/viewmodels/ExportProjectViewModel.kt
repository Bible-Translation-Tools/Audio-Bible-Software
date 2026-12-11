package org.bibletranslationtools.bttrecorder2.ui.viewmodels

import org.bibletranslationtools.shared.ui.BusyLock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.name
import io.github.vinceglb.filekit.write
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.bibletranslationtools.otter.common.api.persistence.ITempFileProvider
import org.bibletranslationtools.otter.common.api.persistence.repositories.IWorkbookRepository
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import org.bibletranslationtools.otter.common.data.workbook.Workbook
import org.bibletranslationtools.otter.common.data.workbook.WorkbookDescriptor
import org.bibletranslationtools.otter.common.domain.collections.UpgradeBookEdition
import org.bibletranslationtools.otter.common.domain.project.ProjectCompletionStatus
import org.bibletranslationtools.otter.common.domain.project.exporter.ChapterCompletion
import org.bibletranslationtools.otter.common.domain.project.exporter.ChapterStatus
import org.bibletranslationtools.otter.common.domain.project.exporter.ExportOptions
import org.bibletranslationtools.otter.common.domain.project.exporter.ExportResult
import org.bibletranslationtools.otter.common.domain.project.exporter.ExportRules
import org.bibletranslationtools.otter.common.domain.project.exporter.ExportType
import org.bibletranslationtools.otter.common.domain.project.exporter.IProjectExporter
import org.bibletranslationtools.otter.common.domain.project.exporter.ProjectExporterCallback
import org.bibletranslationtools.otter.common.domain.project.exporter.resourcecontainer.BackupProjectExporter
import org.bibletranslationtools.otter.common.domain.project.exporter.resourcecontainer.SourceProjectExporter
import org.bibletranslationtools.otter.common.domain.resourcecontainer.RcConstants
import org.bibletranslationtools.shared.resources.Res
import org.bibletranslationtools.shared.resources.export_error_generic
import org.bibletranslationtools.shared.resources.export_error_load_chapters_failed
import org.bibletranslationtools.shared.resources.export_error_no_audio
import org.bibletranslationtools.shared.resources.export_error_no_file
import org.bibletranslationtools.shared.resources.export_error_no_takes_selected
import org.bibletranslationtools.shared.resources.export_error_not_initialized
import org.bibletranslationtools.shared.resources.export_error_packaging
import org.bibletranslationtools.shared.resources.export_error_project_not_found
import org.jetbrains.compose.resources.getString
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.File
import java.util.UUID
import org.bibletranslationtools.otter.common.data.primitives.Collection as OratureCollection

/**
 * Owns three phases of project export:
 *
 *   1. **Options selection** — [openOptions] populates [options] with the
 *      workbook's chapters and lets the user pick an [ExportType] and which
 *      chapters to include. Mirrors Orature's pre-export dialog.
 *   2. **Destination picking** — handled by the UI calling `FileKit.openFileSaver`
 *      after the user taps "Export" in the options dialog; the resulting
 *      [PlatformFile] is fed into [beginExport].
 *   3. **The actual export** — [beginExport] runs on [viewModelScope] backed by
 *      [Dispatchers.IO]. Progress lands in [state]; the produced file is
 *      streamed via [PlatformFile.write] into the user-chosen destination.
 *
 * Hosted as a Koin singleton (process-lifetime) so the ProjectManagementScreen
 * and the Recorder route can share the same instance — the latter reads
 * [exportingRoute] to block recording while a backup of that workbook is in
 * flight.
 */
class ExportProjectViewModel : ViewModel(), KoinComponent {

    private val backupExporter: BackupProjectExporter by inject()
    private val busyLock: BusyLock by inject()
    private val sourceExporter: SourceProjectExporter by inject()
    private val directoryProvider: ITempFileProvider by inject()
    private val workbookRepository: IWorkbookRepository by inject()
    private val completionStatus: ProjectCompletionStatus by inject()
    private val upgradeBookEdition: UpgradeBookEdition by inject()
    private val chapterCompletion: ChapterCompletion by inject()

    private val _options = MutableStateFlow<ExportOptionsState>(ExportOptionsState.Closed)
    val options: StateFlow<ExportOptionsState> = _options.asStateFlow()

    private val _state = MutableStateFlow<ExportState>(ExportState.Idle)
    val state: StateFlow<ExportState> = _state.asStateFlow()

    private val _exportingWorkbookId = MutableStateFlow<Int?>(null)
    val exportingWorkbookId: StateFlow<Int?> = _exportingWorkbookId.asStateFlow()

    private val _exportingRoute = MutableStateFlow<Pair<Int, Int>?>(null)
    /**
     * `(sourceCollectionId, targetCollectionId)` of the workbook currently
     * being exported, or null if no export is in progress. The Recorder route
     * compares its own ids against this to block recording during export.
     */
    val exportingRoute: StateFlow<Pair<Int, Int>?> = _exportingRoute.asStateFlow()

    private var exportJob: Job? = null
    private var loadOptionsJob: Job? = null
    private var estimateJob: Job? = null
    /** The workbook the options dialog was opened for, kept to estimate the export size. */
    private var optionsWorkbook: Workbook? = null

    init {
        // Sweep orphaned temp dirs from prior killed exports.
        launchLogged(Dispatchers.IO) {
            runCatching {
                val now = System.currentTimeMillis()
                val staleAfterMs = 60L * 60L * 1000L
                directoryProvider.tempDirectory
                    .listFiles { f -> f.isDirectory && f.name.startsWith("export-") }
                    ?.filter { now - it.lastModified() > staleAfterMs }
                    ?.forEach { it.deleteRecursively() }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Options dialog
    // -------------------------------------------------------------------------

    /**
     * Begin loading the export options dialog for [descriptor]. Sets the state
     * to [ExportOptionsState.Loading] immediately, then fans out to compute
     * per-chapter progress on a background dispatcher. When loading finishes,
     * the state transitions to [ExportOptionsState.Ready] with the chapter
     * list and the default selection (all "selectable" chapters checked).
     */
    fun openOptions(descriptor: WorkbookDescriptor) {
        loadOptionsJob?.cancel()
        _options.value = ExportOptionsState.Loading(descriptor)

        loadOptionsJob = launchLogged(Dispatchers.IO) {
            try {
                val workbook = workbookRepository.get(
                    descriptor.sourceCollection,
                    descriptor.targetCollection
                ) ?: run {
                    _options.value = ExportOptionsState.Error(
                        descriptor,
                        getString(Res.string.export_error_project_not_found)
                    )
                    return@launchLogged
                }

                val chapters = workbook.target.chapters()
                val chapterDescriptors = chapters.map { chapter ->
                    val progress = when {
                        chapter.hasSelectedAudio() -> 1.0
                        else -> completionStatus.getChapterTranslationProgress(chapter)
                    }
                    ExportChapter(
                        sort = chapter.sort,
                        title = chapter.title,
                        progress = progress.toFloat().coerceIn(0f, 1f),
                        status = chapterCompletion.status(workbook, chapter, descriptor.mode)
                    )
                }.sortedBy { it.sort }

                val defaultType = ExportType.BACKUP
                val initialSelection = chapterDescriptors
                    .filter { it.isSelectable(defaultType) }
                    .map { it.sort }
                    .toSet()

                val heldBack = runCatching { upgradeBookEdition.editionState(descriptor.targetCollection.id) }
                    .onFailure { logFailure("loading the book's editions", it) }
                    .getOrNull()?.heldBackChapters.orEmpty()
                optionsWorkbook = workbook
                updateOptions(
                    ExportOptionsState.Ready(
                        descriptor = descriptor,
                        chapters = chapterDescriptors,
                        type = defaultType,
                        selectedChapterSorts = initialSelection,
                        heldBackChapters = heldBack
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logFailure("loading export options", e)
                _options.value = ExportOptionsState.Error(
                    descriptor,
                    e.message ?: getString(Res.string.export_error_load_chapters_failed)
                )
            }
        }
    }

    fun closeOptions() {
        loadOptionsJob?.cancel()
        loadOptionsJob = null
        estimateJob?.cancel()
        optionsWorkbook = null
        _options.value = ExportOptionsState.Closed
    }

    fun setExportType(type: ExportType) {
        val current = _options.value as? ExportOptionsState.Ready ?: return
        // When the type changes, drop the old selection and pre-select every
        // chapter that's selectable under the new type — matches Orature's
        // behavior so users don't have to manually re-check chapters after a
        // type switch.
        val newSelection = current.chapters
            .filter { it.isSelectable(type) }
            .map { it.sort }
            .toSet()
        updateOptions(current.copy(type = type, selectedChapterSorts = newSelection))
    }

    fun toggleChapter(sort: Int) {
        val current = _options.value as? ExportOptionsState.Ready ?: return
        val chapter = current.chapters.firstOrNull { it.sort == sort } ?: return
        if (!chapter.isSelectable(current.type)) return // non-selectable, ignore tap

        val newSelection = if (sort in current.selectedChapterSorts) {
            current.selectedChapterSorts - sort
        } else {
            current.selectedChapterSorts + sort
        }
        updateOptions(current.copy(selectedChapterSorts = newSelection))
    }

    fun selectAllChapters() {
        val current = _options.value as? ExportOptionsState.Ready ?: return
        updateOptions(
            current.copy(
                selectedChapterSorts = current.chapters
                    .filter { it.isSelectable(current.type) }
                    .map { it.sort }
                    .toSet()
            )
        )
    }

    fun deselectAllChapters() {
        val current = _options.value as? ExportOptionsState.Ready ?: return
        updateOptions(current.copy(selectedChapterSorts = emptySet()))
    }

    /** Shows [ready] with no size yet, then fills in the exporter's size estimate for its selection. */
    private fun updateOptions(ready: ExportOptionsState.Ready) {
        _options.value = ready.copy(estimatedSizeBytes = null)
        estimateJob?.cancel()
        val workbook = optionsWorkbook ?: return
        estimateJob = launchLogged(Dispatchers.IO) {
            val size = try {
                exporterFor(ready.type).estimateExportSize(workbook, ready.selectedChapterSorts.toList())
            } catch (e: CancellationException) {
                // A newer selection replaced this estimate.
                throw e
            } catch (e: Exception) {
                logFailure("estimating the export size", e)
                return@launchLogged
            }
            // Only if the selection hasn't changed since.
            _options.update { current ->
                if (current is ExportOptionsState.Ready &&
                    current.type == ready.type &&
                    current.selectedChapterSorts == ready.selectedChapterSorts
                ) current.copy(estimatedSizeBytes = size) else current
            }
        }
    }

    // -------------------------------------------------------------------------
    // Export
    // -------------------------------------------------------------------------

    /**
     * Triggered after the user has picked options AND a destination via the
     * file saver. Snapshots the current Ready options, closes the dialog,
     * and kicks off the actual export.
     */
    fun beginExport(destination: PlatformFile) {
        val current = _options.value as? ExportOptionsState.Ready ?: return
        if (_state.value is ExportState.InProgress) return

        val descriptor = current.descriptor
        val type = current.type
        val chapters = current.selectedChapterSorts.sorted().takeIf { it.isNotEmpty() }

        _options.value = ExportOptionsState.Closed
        _state.value = ExportState.InProgress(progress = 0f, statusKey = null)
        _exportingWorkbookId.value = descriptor.id
        _exportingRoute.value = descriptor.sourceCollection.id to descriptor.targetCollection.id

        exportJob = launchHolding(busyLock, Dispatchers.IO) {
            var tempDir: File? = null
            var producedFile: File? = null
            try {
                val workbook = workbookRepository.get(
                    descriptor.sourceCollection,
                    descriptor.targetCollection
                ) ?: run {
                    _state.value = ExportState.Error(getString(Res.string.export_error_project_not_found))
                    return@launchHolding
                }

                // Projects created through the in-app wizard never have their
                // on-disk resource container initialized — that only happens
                // during the version-gated startup migration (for projects that
                // predate this install) or during import. Without it,
                // BackupProjectExporter.isInitialized() is false and the export
                // bails out with a silent FAILURE. Repair it here so export works
                // for any project regardless of how it was created. Idempotent:
                // initializeResourceContainerInDir(overwrite = false) is a no-op
                // when the container is already valid.
                ensureProjectInitialized(workbook, descriptor.mode)

                tempDir = File(directoryProvider.tempDirectory, "export-${UUID.randomUUID()}")
                    .apply { mkdirs() }

                val callback = object : ProjectExporterCallback {
                    override fun onNotifyProgress(percent: Double, messageKey: String?) {
                        _state.update {
                            if (it is ExportState.InProgress) {
                                it.copy(
                                    progress = (percent / 100.0).toFloat().coerceIn(0f, 1f),
                                    statusKey = messageKey ?: it.statusKey
                                )
                            } else it
                        }
                    }

                    override fun onNotifySuccess(project: OratureCollection, file: File) {
                        producedFile = file
                    }

                    override fun onError(project: OratureCollection) {
                        // Surfaced through the export's result below.
                    }
                }

                val exporter: IProjectExporter = exporterFor(type)
                val exportOptions = chapters?.let { ExportOptions(it) }

                val result = exporter
                    .export(tempDir, workbook, callback, exportOptions)

                if (result != ExportResult.SUCCESS) {
                    // The Orature exporters swallow the underlying cause
                    // (onErrorReturnItem(FAILURE)). Inspect on-disk + workbook
                    // state to produce an actionable message. A desktop run from
                    // a terminal will also now print the real stack trace via the
                    // slf4j-simple binding.
                    _state.value = ExportState.Error(diagnoseFailure(workbook))
                    return@launchHolding
                }

                val produced = producedFile ?: tempDir.listFiles()
                    ?.firstOrNull { it.extension.equals("orature", ignoreCase = true) }
                if (produced == null || !produced.exists()) {
                    _state.value = ExportState.Error(getString(Res.string.export_error_no_file))
                    return@launchHolding
                }

                withContext(Dispatchers.IO) {
                    destination.write(PlatformFile(produced))
                }

                _state.value = ExportState.Success(
                    producedName = produced.name,
                    destinationName = destination.name
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logFailure("exporting the project", e)
                _state.value = ExportState.Error(e.message ?: getString(Res.string.export_error_generic))
            } finally {
                _exportingWorkbookId.value = null
                _exportingRoute.value = null
                tempDir?.let { runCatching { it.deleteRecursively() } }
            }
        }
    }

    /**
     * Builds a human-readable explanation after the exporter returns a swallowed
     * FAILURE, by re-checking the conditions the exporter cares about. Best-effort;
     * each probe is independently guarded so a probe failure can't mask the others.
     */
    private suspend fun diagnoseFailure(workbook: Workbook): String {
        val accessor = workbook.projectFilesAccessor

        val initialized = runCatching { accessor.isInitialized() }.getOrDefault(false)
        if (!initialized) {
            return getString(Res.string.export_error_not_initialized)
        }

        // Count audio files actually present under the project's audio directory.
        val audioFileCount = runCatching {
            accessor.audioDir
                .walkTopDown()
                .count { it.isFile && it.extension.lowercase() in setOf("wav", "mp3") }
        }.getOrDefault(-1)

        // Count selected takes across chapters + chunks.
        // The probes below suspend, so a cancel is rethrown rather than read as a failed probe.
        val selectedTakeCount = runCatching {
            var count = 0
            workbook.target.chapters().forEach { chapter ->
                if (chapter.audio.getSelectedTake() != null) count++
                val chunks = runCatching { chapter.chunksSuspend() }
                    .getOrElse { if (it is CancellationException) throw it else emptyList() }
                chunks.forEach { chunk ->
                    if (chunk.audio.getSelectedTake() != null) count++
                }
            }
            count
        }.getOrElse { if (it is CancellationException) throw it else -1 }

        return when {
            audioFileCount == 0 ->
                getString(Res.string.export_error_no_audio)
            selectedTakeCount == 0 ->
                getString(Res.string.export_error_no_takes_selected)
            else ->
                getString(Res.string.export_error_packaging, audioFileCount, selectedTakeCount)
        }
    }

    /**
     * Brings an in-app-created project's on-disk files up to what the Orature
     * exporters expect. Projects made through the wizard skip the artifacts that
     * Orature normally writes during its `InitializeProjects` migration / import,
     * so we backfill them here. Each artifact is checked independently and
     * idempotently — a project can have a valid RC dir but still be missing
     * `project_mode.json` (the original failure: BackupProjectExporter.copyProjectModeFile
     * threw FileNotFoundException at 99%).
     */
    private suspend fun ensureProjectInitialized(workbook: Workbook, mode: ProjectMode) {
        val accessor = workbook.projectFilesAccessor

        // 1. The resource container in the project dir (isInitialized precondition).
        if (!accessor.isInitialized()) {
            accessor.initializeResourceContainerInDir(overwrite = false)
            val linkedResource = workbook.source.linkedResources
                .firstOrNull { it.identifier == workbook.target.resourceMetadata.identifier }
            accessor.copySourceFiles(linkedResource)
            accessor.writeSelectedTakesFile(workbook, isBook = true)
        }

        // 2. project_mode.json — required by BackupProjectExporter.copyProjectModeFile,
        // never written by the in-app creation flow. Independent of the RC dir
        // check above (a project can be "initialized" yet still lack this file).
        val modeFile = accessor.projectDir.resolve(RcConstants.PROJECT_MODE_FILE)
        if (!modeFile.exists() || modeFile.length() == 0L) {
            accessor.setProjectMode(mode)
        }
    }

    fun cancel() {
        exportJob?.cancel()
        exportJob = null
        _exportingWorkbookId.value = null
        _exportingRoute.value = null
        _state.value = ExportState.Idle
    }

    fun acknowledge() {
        if (_state.value is ExportState.Success || _state.value is ExportState.Error) {
            _state.value = ExportState.Idle
        }
    }

    /**
     * Suggested filename to seed the save dialog with. Mirrors Orature's
     * `RCProjectExporter.makeExportFilename`: `<lang>-<resource>-<book>-<timestamp>`.
     * The extension is appended by FileKit.
     */
    fun suggestedExportName(descriptor: WorkbookDescriptor): String {
        val lang = descriptor.targetLanguage.slug
        val resource = descriptor.targetCollection.resourceContainer?.identifier ?: "rc"
        val book = descriptor.targetCollection.slug
        val timestamp = java.time.LocalDateTime.now()
            .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))
        return "$lang-$resource-$book-$timestamp"
    }

    /** Extension used in the save dialog for the current options state. */
    fun fileExtensionForType(type: ExportType): String = when (type) {
        // Both BACKUP and SOURCE_AUDIO produce a ResourceContainer renamed to
        // .orature on export — see RCProjectExporter.restoreFileExtension.
        ExportType.BACKUP, ExportType.SOURCE_AUDIO -> "orature"
        else -> "orature"
    }

    private fun exporterFor(type: ExportType): IProjectExporter = when (type) {
        ExportType.BACKUP -> backupExporter
        ExportType.SOURCE_AUDIO, ExportType.PUBLISH -> sourceExporter
        else -> backupExporter
    }

    override fun onCleared() {
        super.onCleared()
        exportJob?.cancel()
        loadOptionsJob?.cancel()
        exportJob = null
        loadOptionsJob = null
    }
}

sealed interface ExportState {
    data object Idle : ExportState
    data class InProgress(val progress: Float, val statusKey: String?) : ExportState
    data class Success(val producedName: String, val destinationName: String) : ExportState
    data class Error(val message: String) : ExportState
}

sealed interface ExportOptionsState {
    data object Closed : ExportOptionsState
    data class Loading(val descriptor: WorkbookDescriptor) : ExportOptionsState
    data class Ready(
        val descriptor: WorkbookDescriptor,
        val chapters: List<ExportChapter>,
        val type: ExportType,
        val selectedChapterSorts: Set<Int>,
        /** Chapters that keep an earlier source edition's verses: exporting them mixes verse structures (A13). */
        val heldBackChapters: List<Int> = emptyList(),
        /** What the export will roughly weigh, or null while it's being worked out. */
        val estimatedSizeBytes: Long? = null
    ) : ExportOptionsState {
        val canExport: Boolean get() = selectedChapterSorts.isNotEmpty()
    }
    data class Error(val descriptor: WorkbookDescriptor, val message: String) : ExportOptionsState
}

data class ExportChapter(
    val sort: Int,
    val title: String,
    val progress: Float,
    /** What the export rules decide selectability from. */
    val status: ChapterStatus
) {
    fun isSelectable(type: ExportType): Boolean = ExportRules.forType(type).canExport(status)
}
