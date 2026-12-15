package org.bibletranslationtools.orature.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.window.core.layout.WindowSizeClass
import io.github.vinceglb.filekit.dialogs.FileKitMode
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import io.github.vinceglb.filekit.path
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.`import`
import org.bibletranslationtools.orature.resources.chapter
import org.bibletranslationtools.orature.resources.chapterTitle
import org.bibletranslationtools.orature.resources.editVerseMarkers
import org.bibletranslationtools.orature.resources.goBack
import org.bibletranslationtools.orature.resources.ic_import
import org.bibletranslationtools.orature.resources.narrating
import org.bibletranslationtools.orature.resources.next
import org.bibletranslationtools.orature.resources.openChapterIn
import org.bibletranslationtools.orature.resources.options
import org.bibletranslationtools.orature.resources.pause
import org.bibletranslationtools.orature.resources.playAll
import org.bibletranslationtools.orature.resources.previous
import org.bibletranslationtools.orature.resources.redo
import org.bibletranslationtools.orature.resources.restartChapter
import org.bibletranslationtools.orature.resources.undo
import org.bibletranslationtools.orature.ui.OratureColors
import org.bibletranslationtools.orature.ui.components.NarrationButton
import org.bibletranslationtools.orature.ui.components.NarrationButtonStyle
import org.bibletranslationtools.orature.ui.components.OratureAudioWorkspace
import org.bibletranslationtools.orature.ui.components.OratureChapterSelector
import org.bibletranslationtools.orature.ui.components.OratureEditionBanner
import org.bibletranslationtools.orature.ui.components.OratureIconButton
import org.bibletranslationtools.orature.ui.components.OratureNarrationActionBar
import org.bibletranslationtools.orature.ui.components.OratureNarrationToolBar
import org.bibletranslationtools.orature.ui.components.OraturePluginOpenedCover
import org.bibletranslationtools.orature.ui.components.OratureSheet
import org.bibletranslationtools.orature.ui.components.OratureSheetAction
import org.bibletranslationtools.orature.ui.components.OratureSheetTitle
import org.bibletranslationtools.orature.ui.components.OratureTeleprompter
import org.bibletranslationtools.orature.ui.components.OratureTimeBadge
import org.bibletranslationtools.orature.ui.components.TeleprompterActions
import org.bibletranslationtools.orature.ui.components.isMobileLayout
import org.bibletranslationtools.orature.ui.viewmodels.OratureNarrationUiState
import org.bibletranslationtools.orature.ui.viewmodels.OratureNarrationViewModel
import org.bibletranslationtools.otter.common.domain.narration.teleprompter.NarrationStateType
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** What the narration page can ask for, beyond the per-verse [TeleprompterActions]. */
data class NarrationActions(
    val onBack: () -> Unit = {},
    val onUndo: () -> Unit = {},
    val onRedo: () -> Unit = {},
    val onRestartChapter: () -> Unit = {},
    val onOpenChapterInEditor: () -> Unit = {},
    val onEditVerseMarkers: () -> Unit = {},
    /** Pick an audio file to become the chapter's recording. */
    val onImportChapterAudio: () -> Unit = {},
    val onPreviousChapter: () -> Unit = {},
    val onNextChapter: () -> Unit = {},
    val onSelectChapter: (Int) -> Unit = {},
    val onTogglePlayAll: () -> Unit = {},
    val onPreviousVerse: () -> Unit = {},
    val onNextVerse: () -> Unit = {}
)

/**
 * Orature's narration page: the ViewModel-bound wrapper around [OratureNarrationContent]. It owns
 * the file pickers and the audio workspace, which read the ViewModel every frame.
 */
@Composable
fun OratureNarrationScreen(
    viewModel: OratureNarrationViewModel,
    onBack: () -> Unit,
    onOpenVerseMarkerEditor: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()

    // The built-in Verse Marker editor opens as its own route once the VM has compiled the chapter
    // take and populated the handoff (JVM: the marker plugin window opening).
    LaunchedEffect(Unit) {
        viewModel.openVerseMarkerEditor.collect { onOpenVerseMarkerEditor() }
    }

    // While a plugin is open, the whole page is replaced by the plugin-opened cover — no header,
    // no chapter selector, no teleprompter (JVM: `workspace.dock(pluginOpenedPage)` replaces the
    // ENTIRE page). Narration has no source-audio-player concept, so the cover always shows
    // "Source Audio Not Available" (sourceDurationMs = 0) — a real architectural fact, not a stub.
    if (uiState.isPluginOpen) {
        OraturePluginOpenedCover(
            contentTitle = "${uiState.bookTitle} ${uiState.activeChapterTitle}".trim(),
            sourceText = uiState.sourceText,
            sourceLicense = uiState.sourceLicense,
            isSourcePlaying = false,
            sourcePositionMs = 0,
            sourceDurationMs = 0,
            sourceRate = 1.0,
            onToggleSource = {},
            onSeekSource = {},
            onSetSourceRate = {}
        )
        return
    }

    // Audio-file picker for "Import" in the options sheet (JVM: NarrationOpenImportAudioDialogEvent).
    val chapterAudioPicker = rememberFilePickerLauncher(
        type = FileKitType.File(extensions = listOf("wav", "mp3")),
        mode = FileKitMode.Single
    ) { file -> file?.let { viewModel.onImportChapterAudio(it.path) } }

    // A verse's "Import" (row options or marker menu) opens a file picker; the chosen file is
    // spliced into whichever verse was pending when picked.
    var pendingImportVerseIndex by remember { mutableStateOf<Int?>(null) }
    val verseAudioPicker = rememberFilePickerLauncher(
        type = FileKitType.File(extensions = listOf("wav", "mp3")),
        mode = FileKitMode.Single
    ) { file ->
        val index = pendingImportVerseIndex
        pendingImportVerseIndex = null
        if (file != null && index != null) viewModel.importVerseAudio(index, java.io.File(file.path))
    }
    val importVerse = { index: Int -> pendingImportVerseIndex = index; verseAudioPicker.launch() }

    OratureNarrationContent(
        uiState = uiState,
        editorConfiguredForChapter = viewModel.editorConfiguredForChapter(),
        markerConfigured = viewModel.markerConfigured(),
        canEditExternally = viewModel.editorConfigured(),
        actions = NarrationActions(
            onBack = onBack,
            onUndo = viewModel::onUndo,
            onRedo = viewModel::onRedo,
            onRestartChapter = viewModel::onRestartChapter,
            onOpenChapterInEditor = viewModel::openChapterInEditor,
            onEditVerseMarkers = viewModel::editVerseMarkers,
            onImportChapterAudio = { chapterAudioPicker.launch() },
            onPreviousChapter = viewModel::selectPreviousChapter,
            onNextChapter = viewModel::selectNextChapter,
            onSelectChapter = viewModel::selectChapter,
            onTogglePlayAll = viewModel::onTogglePlayAll,
            onPreviousVerse = viewModel::onSeekPreviousMarker,
            onNextVerse = viewModel::onSeekNextMarker
        ),
        verseActions = TeleprompterActions(
            onRecord = viewModel::onRecord,
            onNext = viewModel::onNext,
            onPauseRecording = viewModel::onPauseRecording,
            onResumeRecording = viewModel::onResumeRecording,
            onRecordAgain = viewModel::onRecordAgain,
            onSave = viewModel::onSave,
            onPlay = viewModel::onPlayVerse,
            onPausePlayback = { viewModel.onPausePlayback() },
            onEditExternally = viewModel::editVerseExternally,
            onImport = importVerse
        ),
        workspace = { modifier ->
            Box(modifier = modifier) {
                // Audio workspace: the AudioScene composite (recorded chapter + live take) + verse
                // markers + centered playhead + volume bar. Reads the VM's double-buffered snapshot.
                OratureAudioWorkspace(
                    waveformProvider = viewModel::currentWaveform,
                    viewportsProvider = viewModel::currentViewports,
                    splitPivotProvider = viewModel::currentSplitPivot,
                    markerInfos = uiState.markerInfos,
                    volumeProvider = viewModel::currentVolume,
                    positionProvider = viewModel::currentAudioPosition,
                    totalFramesProvider = viewModel::currentTotalFrames,
                    timelineProvider = viewModel::currentTimeline,
                    peakCacheFor = viewModel::peakCacheFor,
                    clock = viewModel.clock,
                    waveformSampleRate = viewModel.waveformSampleRate(),
                    isRecordingView = viewModel::isRecordingView,
                    scrollEnabled = uiState.scrollEnabled,
                    markersEditable = uiState.markersEditable,
                    onSeekToFrame = viewModel::seekToFrame,
                    onMarkerDragStart = viewModel::onStartMoveMarker,
                    onMarkerDragEnd = viewModel::onFinishMoveMarker,
                    onPlayVerse = viewModel::onPlayVerse,
                    onRecordAgain = viewModel::onRecordAgain,
                    onEditVerse = viewModel::editVerseExternally,
                    onImportVerse = importVerse,
                    background = OratureColors.CardInset
                )
                // The desktop design has no time on the waveform.
                if (isMobileLayout()) {
                    OratureTimeBadge(
                        positionProvider = viewModel::currentAudioPosition,
                        sampleRate = viewModel.waveformSampleRate(),
                        // Clear of the volume bar at the workspace's end edge.
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 24.dp)
                    )
                }
            }
        }
    )
}

/**
 * The narration page: a white header — title with undo, redo and options; the chapter selector; the
 * waveform ([workspace]); the transport row — over the verse list, with the record bar at the
 * bottom.
 *
 * This is the mobile layout (under 840dp); the desktop layout is [DesktopNarration]. In a window
 * too short for both, the waveform and transport scroll with the verses.
 */
@Composable
fun OratureNarrationContent(
    uiState: OratureNarrationUiState,
    editorConfiguredForChapter: Boolean,
    markerConfigured: Boolean,
    canEditExternally: Boolean,
    actions: NarrationActions,
    verseActions: TeleprompterActions,
    workspace: @Composable (Modifier) -> Unit
) {
    val wide = !isMobileLayout()
    val short = !currentWindowAdaptiveInfo().windowSizeClass
        .isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)

    // The recorded verse the narrator tapped, for the record bar; forgotten with the chapter.
    var selectedVerse by remember(uiState.activeChapterSort) { mutableStateOf<Int?>(null) }
    // Tapping the picked verse again lets it go; a re-record or a save lets it go too, so the bar
    // returns to the verse waiting to be recorded (one being recorded outranks a picked one anyway).
    val selectVerse = { index: Int -> selectedVerse = index.takeIf { it != selectedVerse } }
    val rowActions = verseActions.copy(
        onRecordAgain = { selectedVerse = null; verseActions.onRecordAgain(it) },
        onSave = { selectedVerse = null; verseActions.onSave(it) }
    )
    var showOptions by remember { mutableStateOf(false) }

    val selector: @Composable (Modifier, Boolean) -> Unit = { modifier, fill ->
        if (uiState.chapters.isNotEmpty()) {
            OratureChapterSelector(
                chapterTitle = if (uiState.activeChapterSort != null) {
                    stringResource(Res.string.chapterTitle, stringResource(Res.string.chapter), uiState.activeChapterTitle)
                } else "",
                hasPrevious = uiState.hasPreviousChapter,
                hasNext = uiState.hasNextChapter,
                chapters = uiState.chapters,
                onPrevious = actions.onPreviousChapter,
                onNext = actions.onNextChapter,
                onSelectChapter = actions.onSelectChapter,
                modifier = modifier,
                fill = fill,
                gridTitle = uiState.bookTitle
            )
        }
    }

    if (wide) {
        DesktopNarration(
            uiState = uiState, short = short,
            canEditExternally = canEditExternally, editorConfiguredForChapter = editorConfiguredForChapter,
            markerConfigured = markerConfigured, actions = actions, verseActions = rowActions,
            selector = selector, workspace = workspace
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize().background(OratureColors.Background)) {
        Column(
            modifier = Modifier.fillMaxWidth().background(OratureColors.Foreground).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = stringResource(Res.string.goBack),
                    tint = OratureColors.RegularText,
                    modifier = Modifier.size(32.dp).clip(CircleShape).clickable(role = Role.Button, onClick = actions.onBack)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(stringResource(Res.string.narrating), fontSize = 14.sp, lineHeight = 14.sp, color = OratureColors.RegularText80)
                    Text(
                        uiState.bookTitle, fontSize = 20.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold,
                        color = OratureColors.RegularText, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                if (wide) selector(Modifier, false)
                // Undo / redo enabled by history + narration state (JVM: hasUndo/hasRedo && not mid-record).
                val quietBorder = BorderStroke(1.dp, OratureColors.SurfaceTertiary)
                OratureIconButton(
                    Icons.AutoMirrored.Rounded.Undo, stringResource(Res.string.undo), actions.onUndo,
                    enabled = uiState.canUndo, border = quietBorder
                )
                OratureIconButton(
                    Icons.AutoMirrored.Rounded.Redo, stringResource(Res.string.redo), actions.onRedo,
                    enabled = uiState.canRedo, border = quietBorder
                )
                OratureIconButton(Icons.Rounded.MoreVert, stringResource(Res.string.options), { showOptions = true })
            }
            if (!wide) selector(Modifier.fillMaxWidth(), true)
        }
        uiState.editionNotice?.let { OratureEditionBanner(it) }

        when {
            uiState.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = OratureColors.Primary)
            }
            uiState.error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(text = uiState.error, color = MaterialTheme.colorScheme.error)
            }
            else -> {
                // Transport disabled only while actively recording (NOT while paused) — you can play
                // finished verses before the whole chapter is done.
                val state = uiState.narrationState
                val transportEnabled = uiState.actionsEnabled &&
                    state != NarrationStateType.RECORDING &&
                    state != NarrationStateType.RECORDING_AGAIN
                val audio: @Composable (Modifier) -> Unit = { waveformHeight ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(OratureColors.Foreground)
                            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        workspace(Modifier.fillMaxWidth().then(waveformHeight).clip(RoundedCornerShape(20.dp)))
                        OratureNarrationToolBar(
                            isPlaying = uiState.isPlaying,
                            enabled = transportEnabled,
                            onPlayPause = actions.onTogglePlayAll,
                            onPrevious = actions.onPreviousVerse,
                            onNext = actions.onNextVerse
                        )
                    }
                }
                // A 132dp waveform; a wide window that is tall enough gives it a third instead.
                if (!short) {
                    audio(if (wide) Modifier.fillMaxHeight(0.33f) else Modifier.height(132.dp))
                    HorizontalDivider(color = OratureColors.CardBorder)
                }
                OratureTeleprompter(
                    verses = uiState.verses,
                    highlightedIndex = uiState.highlightedVerseIndex,
                    selectedIndex = selectedVerse,
                    onSelect = selectVerse,
                    actions = rowActions,
                    actionsEnabled = uiState.actionsEnabled,
                    canEditExternally = canEditExternally,
                    modifier = Modifier.weight(1f).padding(top = 8.dp),
                    header = if (short) ({ audio(Modifier.height(132.dp)) }) else null
                )
                OratureNarrationActionBar(
                    verses = uiState.verses,
                    selectedIndex = selectedVerse,
                    actions = rowActions,
                    actionsEnabled = uiState.actionsEnabled
                )
            }
        }
    }

    // The options sheet (JVM: NarrationMenu).
    if (showOptions) {
        OratureSheet(onDismiss = { showOptions = false }) {
            OratureSheetTitle(stringResource(Res.string.options))
            NarrationOptions(uiState, editorConfiguredForChapter, markerConfigured, actions) { showOptions = false }
        }
    }
}

/**
 * The narration options (JVM: NarrationMenu): Open Chapter In and Edit Verse Markers when a plugin
 * of that type is configured (always enabled — the chapter take is compiled on demand), Restart
 * Chapter, and Import, which isn't offered while recording or playing. Each closes first.
 */
@Composable
private fun NarrationOptions(
    uiState: OratureNarrationUiState,
    editorConfiguredForChapter: Boolean,
    markerConfigured: Boolean,
    actions: NarrationActions,
    close: () -> Unit
) {
    fun then(action: () -> Unit): () -> Unit = { close(); action() }
    if (editorConfiguredForChapter) {
        OratureSheetAction(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(Res.string.openChapterIn), then(actions.onOpenChapterInEditor))
    }
    if (markerConfigured) {
        OratureSheetAction(Icons.Rounded.BookmarkBorder, stringResource(Res.string.editVerseMarkers), then(actions.onEditVerseMarkers))
    }
    OratureSheetAction(
        Icons.Outlined.Delete, stringResource(Res.string.restartChapter), then(actions.onRestartChapter),
        enabled = uiState.canRestartChapter
    )
    OratureSheetAction(
        painterResource(Res.drawable.ic_import), stringResource(Res.string.`import`), then(actions.onImportChapterAudio),
        enabled = importAllowed(uiState.narrationState)
    )
}

/** Import is available except while actively recording or playing (JVM: NarrationMenu disableWhen). */
private fun importAllowed(state: NarrationStateType?) = state != NarrationStateType.RECORDING &&
    state != NarrationStateType.RECORDING_AGAIN && state != NarrationStateType.RECORDING_AGAIN_PAUSED &&
    state != NarrationStateType.PLAYING

/**
 * The narration page in the desktop layout: the book and chapter selector with the chapter's
 * actions as icon buttons; the waveform edge to edge; Play All with previous / next; then the
 * verses, each with its own record buttons.
 */
@Composable
private fun DesktopNarration(
    uiState: OratureNarrationUiState,
    short: Boolean,
    canEditExternally: Boolean,
    editorConfiguredForChapter: Boolean,
    markerConfigured: Boolean,
    actions: NarrationActions,
    verseActions: TeleprompterActions,
    selector: @Composable (Modifier, Boolean) -> Unit,
    workspace: @Composable (Modifier) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().background(OratureColors.Background)) {
        Row(
            modifier = Modifier.fillMaxWidth().background(OratureColors.Foreground).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                uiState.bookTitle, fontSize = 32.sp, lineHeight = 48.sp, fontWeight = FontWeight.Medium,
                color = OratureColors.RegularText, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            selector(Modifier, false)
            // Undo / redo enabled by history + narration state (JVM: hasUndo/hasRedo && not mid-record).
            OratureIconButton(Icons.AutoMirrored.Rounded.Undo, stringResource(Res.string.undo), actions.onUndo, enabled = uiState.canUndo)
            OratureIconButton(Icons.AutoMirrored.Rounded.Redo, stringResource(Res.string.redo), actions.onRedo, enabled = uiState.canRedo)
            if (editorConfiguredForChapter) {
                OratureIconButton(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(Res.string.openChapterIn), actions.onOpenChapterInEditor)
            }
            if (markerConfigured) {
                OratureIconButton(Icons.Outlined.BookmarkAdd, stringResource(Res.string.editVerseMarkers), actions.onEditVerseMarkers)
            }
            OratureIconButton(
                painterResource(Res.drawable.ic_import), stringResource(Res.string.`import`), actions.onImportChapterAudio,
                enabled = importAllowed(uiState.narrationState)
            )
            OratureIconButton(
                Icons.Outlined.Delete, stringResource(Res.string.restartChapter), actions.onRestartChapter,
                enabled = uiState.canRestartChapter
            )
        }
        HorizontalDivider(color = OratureColors.CardBorder)
        uiState.editionNotice?.let { OratureEditionBanner(it) }

        when {
            uiState.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = OratureColors.Primary)
            }
            uiState.error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(text = uiState.error, color = MaterialTheme.colorScheme.error)
            }
            else -> {
                val state = uiState.narrationState
                val transportEnabled = uiState.actionsEnabled &&
                    state != NarrationStateType.RECORDING &&
                    state != NarrationStateType.RECORDING_AGAIN
                val audio: @Composable (Modifier) -> Unit = { waveformHeight ->
                    Column(modifier = Modifier.fillMaxWidth().background(OratureColors.Foreground)) {
                        workspace(Modifier.fillMaxWidth().then(waveformHeight))
                        DesktopTransport(uiState.isPlaying, transportEnabled, actions)
                        HorizontalDivider(color = OratureColors.CardBorder)
                    }
                }
                if (!short) audio(Modifier.fillMaxHeight(0.37f))
                OratureTeleprompter(
                    verses = uiState.verses,
                    highlightedIndex = uiState.highlightedVerseIndex,
                    selectedIndex = null,
                    onSelect = {},
                    actions = verseActions,
                    actionsEnabled = uiState.actionsEnabled,
                    canEditExternally = canEditExternally,
                    modifier = Modifier.weight(1f).background(OratureColors.Foreground),
                    header = if (short) ({ audio(Modifier.height(160.dp)) }) else null,
                    desktop = true
                )
            }
        }
    }
}

/** Play All (Pause while playing) with previous / next verse. */
@Composable
private fun DesktopTransport(isPlaying: Boolean, enabled: Boolean, actions: NarrationActions) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NarrationButton(
            stringResource(if (isPlaying) Res.string.pause else Res.string.playAll),
            if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            NarrationButtonStyle.SECONDARY, actions.onTogglePlayAll,
            enabled = enabled, active = isPlaying, horizontalPadding = 16.dp
        )
        OratureIconButton(Icons.Rounded.SkipPrevious, stringResource(Res.string.previous), actions.onPreviousVerse, enabled = enabled)
        OratureIconButton(Icons.Rounded.SkipNext, stringResource(Res.string.next), actions.onNextVerse, enabled = enabled)
    }
}
