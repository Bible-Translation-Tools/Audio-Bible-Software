package org.bibletranslationtools.orature.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.`continue`
import org.bibletranslationtools.orature.resources.actionWithTarget
import org.bibletranslationtools.orature.resources.addVerseMarker
import org.bibletranslationtools.orature.resources.atTime
import org.bibletranslationtools.orature.resources.chapterTitle
import org.bibletranslationtools.orature.resources.deleteMarker
import org.bibletranslationtools.orature.resources.goBack
import org.bibletranslationtools.orature.resources.markerTitle
import org.bibletranslationtools.orature.resources.next
import org.bibletranslationtools.orature.resources.pause
import org.bibletranslationtools.orature.resources.play
import org.bibletranslationtools.orature.resources.previous
import org.bibletranslationtools.orature.resources.redo
import org.bibletranslationtools.orature.resources.sourceText
import org.bibletranslationtools.orature.resources.undo
import org.bibletranslationtools.orature.resources.verse
import org.bibletranslationtools.orature.resources.zoomIn
import org.bibletranslationtools.orature.resources.zoomOut
import org.bibletranslationtools.orature.ui.OratureColors
import org.bibletranslationtools.orature.ui.components.NarrationButton
import org.bibletranslationtools.orature.ui.components.NarrationButtonStyle
import org.bibletranslationtools.orature.ui.components.OratureIconButton
import org.bibletranslationtools.orature.ui.components.OratureSheet
import org.bibletranslationtools.orature.ui.components.OratureSheetAction
import org.bibletranslationtools.orature.ui.components.OratureSheetTitle
import org.bibletranslationtools.orature.ui.components.OratureTimeBadge
import org.bibletranslationtools.orature.ui.components.OratureVerticalScrollbar
import org.bibletranslationtools.orature.ui.components.clockText
import org.bibletranslationtools.orature.ui.components.isMobileLayout
import org.bibletranslationtools.orature.ui.viewmodels.OratureMarkerInfo
import org.bibletranslationtools.orature.ui.viewmodels.OratureVerseMarkerUiState
import org.bibletranslationtools.orature.ui.viewmodels.OratureVerseMarkerViewModel
import org.bibletranslationtools.shared.ui.platform.PlatformBackHandler
import org.jetbrains.compose.resources.stringResource

/** What the verse marker editor can ask for. */
data class VerseMarkerActions(
    /** Leave without saving. */
    val onBack: () -> Unit = {},
    val onUndo: () -> Unit = {},
    val onRedo: () -> Unit = {},
    /** Place a marker at the playhead. */
    val onAddMarker: () -> Unit = {},
    /** Write the markers to the take and leave. */
    val onContinue: () -> Unit = {},
    val onTogglePlay: () -> Unit = {},
    val onPrevious: () -> Unit = {},
    val onNext: () -> Unit = {}
)

/**
 * The built-in Verse Marker editor (JVM: `MarkerView`): the ViewModel-bound wrapper around
 * [OratureVerseMarkerContent]. It owns the waveform, which reads the ViewModel every frame, and the
 * sheet a tapped marker opens.
 */
@Composable
fun OratureVerseMarkerScreen(
    viewModel: OratureVerseMarkerViewModel,
    onClose: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()

    // System back leaves like the header's back arrow does, so the editor is closed properly.
    PlatformBackHandler(enabled = true) { viewModel.cancel(onClose) }

    // Redraws the scrollbar thumb each frame, as the playhead moves.
    var frameTick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) withFrameNanos { frameTick = it } }

    // The marker whose sheet is open, or null.
    var sheetMarkerId by remember { mutableStateOf<Int?>(null) }
    uiState.markers.firstOrNull { it.verseIndex == sheetMarkerId }?.let { marker ->
        OratureMarkerSheet(
            marker = marker,
            sampleRate = viewModel.waveformSampleRate(),
            onDelete = { viewModel.deleteMarker(marker.verseIndex) },
            onDismiss = { sheetMarkerId = null }
        )
    }

    OratureVerseMarkerContent(
        uiState = uiState,
        actions = VerseMarkerActions(
            onBack = { viewModel.cancel(onClose) },
            onUndo = viewModel::undo,
            onRedo = viewModel::redo,
            onAddMarker = viewModel::placeMarker,
            onContinue = { viewModel.saveAndClose(onClose) },
            onTogglePlay = viewModel::togglePlay,
            onPrevious = viewModel::seekPrevious,
            onNext = viewModel::seekNext
        ),
        waveform = { modifier ->
            Column(modifier = modifier) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    OratureSourceWaveform(
                        timelineProvider = viewModel::currentTimeline,
                        peakCacheFor = viewModel::peakCacheFor,
                        clock = viewModel.clock,
                        sampleRate = viewModel.waveformSampleRate(),
                        totalFramesProvider = viewModel::currentTotalFrames,
                        markers = uiState.markers,
                        editable = true,
                        onSeek = viewModel::seekToFrame,
                        onClick = viewModel::pause,
                        onMoveMarker = viewModel::moveMarker,
                        onMarkerClick = { sheetMarkerId = it }
                    )
                    // Figma: how many markers are placed, and where the playhead is in the take. The
                    // desktop frame shows neither.
                    if (isMobileLayout()) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp)
                                .background(OratureColors.SurfaceSecondary, CircleShape)
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Bookmark, contentDescription = null, tint = OratureColors.Primary, modifier = Modifier.size(16.dp))
                            Text(
                                "${uiState.placedCount}/${uiState.totalCount}", fontSize = 14.sp, lineHeight = 14.sp,
                                fontWeight = FontWeight.SemiBold, color = OratureColors.RegularText
                            )
                        }
                        OratureTimeBadge(
                            positionProvider = viewModel::currentPosition,
                            sampleRate = viewModel.waveformSampleRate(),
                            totalFramesProvider = viewModel::currentTotalFrames,
                            containerColor = OratureColors.SurfaceSecondary,
                            modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
                        )
                    }
                }
                WaveformScrollbarReadOnly(
                    positionProvider = viewModel::currentPosition,
                    totalFramesProvider = viewModel::currentTotalFrames,
                    onSeekToFrame = viewModel::seekToFrame,
                    frameClock = { frameTick }
                )
            }
        }
    )
}

/**
 * The verse marker editor (Figma: Narration / Add-Verse): a header with undo and redo; the source
 * text with the current verse outlined; the take as a [waveform] with its markers; then previous /
 * play / next, Add Verse and Continue.
 *
 * The mobile layout (under 840dp) stacks these. The desktop layout follows the desktop design
 * (Figma desktop: Verse Edit): "Edit Verse Markers: 1 John" with back, undo and redo; the verses
 * beside the waveform — placed ones dark, ones still to place grey, the one at the playhead in
 * brand; then Add Verse and Continue in the middle, previous / play / next at the end.
 */
@Composable
fun OratureVerseMarkerContent(
    uiState: OratureVerseMarkerUiState,
    actions: VerseMarkerActions,
    waveform: @Composable (Modifier) -> Unit
) {
    val wide = !isMobileLayout()

    Column(modifier = Modifier.fillMaxSize().background(OratureColors.Background)) {
        if (wide) DesktopHeader(uiState, actions) else Row(
            modifier = Modifier.fillMaxWidth().background(OratureColors.Foreground).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                contentDescription = stringResource(Res.string.goBack),
                tint = OratureColors.RegularText,
                modifier = Modifier.size(32.dp).clip(CircleShape).clickable(role = Role.Button, onClick = actions.onBack)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (uiState.contentTitle.isNotEmpty()) {
                    Text(
                        uiState.contentTitle, fontSize = 14.sp, lineHeight = 14.sp, color = OratureColors.RegularText80,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    uiState.actionTitle, fontSize = 20.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold,
                    color = OratureColors.RegularText, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            val quietBorder = BorderStroke(1.dp, OratureColors.SurfaceTertiary)
            OratureIconButton(
                Icons.AutoMirrored.Rounded.Undo, stringResource(Res.string.undo), actions.onUndo,
                enabled = uiState.canUndo, border = quietBorder
            )
            OratureIconButton(
                Icons.AutoMirrored.Rounded.Redo, stringResource(Res.string.redo), actions.onRedo,
                enabled = uiState.canRedo, border = quietBorder
            )
        }
        HorizontalDivider(color = OratureColors.CardBorder)

        when {
            uiState.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = OratureColors.Primary)
            }
            !uiState.hasContent -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(Res.string.addVerseMarker), color = OratureColors.RegularText)
            }
            uiState.error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(uiState.error, color = MaterialTheme.colorScheme.error)
            }
            wide -> Row(modifier = Modifier.fillMaxSize()) {
                DesktopVerses(uiState, Modifier.width(360.dp).fillMaxHeight().background(OratureColors.Foreground))
                VerticalDivider(color = OratureColors.CardBorder)
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    waveform(Modifier.weight(1f).fillMaxWidth())
                    HorizontalDivider(color = OratureColors.CardBorder)
                    Row(
                        modifier = Modifier.fillMaxWidth().background(OratureColors.Foreground).padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Spacer(Modifier.weight(1f))
                        AddVerseButton(actions, Modifier.widthIn(min = 200.dp))
                        ContinueButton(actions, Modifier.widthIn(min = 200.dp))
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { Transport(uiState.isPlaying, actions) }
                    }
                }
            }
            else -> {
                SourceTextPanel(uiState, Modifier.weight(1f).fillMaxWidth())
                HorizontalDivider(color = OratureColors.CardBorder)
                waveform(Modifier.weight(1.1f).fillMaxWidth())
                HorizontalDivider(color = OratureColors.CardBorder)
                Column(
                    modifier = Modifier.fillMaxWidth().background(OratureColors.Foreground).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Transport(uiState.isPlaying, actions)
                    AddVerseButton(actions, Modifier.fillMaxWidth())
                    ContinueButton(actions, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** Figma desktop: back, "Edit Verse Markers: 1 John", undo and redo. */
@Composable
private fun DesktopHeader(uiState: OratureVerseMarkerUiState, actions: VerseMarkerActions) {
    Row(
        modifier = Modifier.fillMaxWidth().background(OratureColors.Foreground).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OratureIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(Res.string.goBack), actions.onBack)
        Text(
            if (uiState.contentTitle.isEmpty()) uiState.actionTitle
            else stringResource(Res.string.actionWithTarget, uiState.actionTitle, uiState.contentTitle),
            fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Medium, color = OratureColors.RegularText,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
        )
        val quietBorder = BorderStroke(1.dp, OratureColors.SurfaceTertiary)
        OratureIconButton(Icons.AutoMirrored.Rounded.Undo, stringResource(Res.string.undo), actions.onUndo, enabled = uiState.canUndo, border = quietBorder)
        OratureIconButton(Icons.AutoMirrored.Rounded.Redo, stringResource(Res.string.redo), actions.onRedo, enabled = uiState.canRedo, border = quietBorder)
    }
}

/**
 * Figma desktop: Verse Edit's verse column (cards Default, Complete, Active): verses in 20sp, dark
 * once their marker is placed, grey until then, in brand at the playhead, which they follow.
 */
@Composable
private fun DesktopVerses(uiState: OratureVerseMarkerUiState, modifier: Modifier) {
    val listState = rememberLazyListState()
    LaunchedEffect(uiState.highlightedIndex) {
        val target = uiState.sourceText.indexOfFirst { it.index == uiState.highlightedIndex }
        if (target >= 0) runCatching { listState.animateScrollToItem(target) }
    }
    val placed = remember(uiState.markers) { uiState.markers.map { it.label }.toSet() }
    Box(modifier = modifier) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 16.dp)) {
            items(uiState.sourceText, key = { it.index }) { verse ->
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, baselineShift = BaselineShift.Superscript)) {
                            append(verse.label)
                        }
                        append(" ")
                        append(verse.text)
                    },
                    fontSize = 20.sp,
                    lineHeight = 44.sp,
                    color = when {
                        verse.index == uiState.highlightedIndex -> OratureColors.Primary
                        verse.label in placed -> OratureColors.RegularText
                        else -> OratureColors.TextTertiary
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
        OratureVerticalScrollbar(listState = listState, modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

/** Figma: previous / play / next — 48dp squares, the play one outlined in the brand colour. */
@Composable
private fun Transport(isPlaying: Boolean, actions: VerseMarkerActions) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val quietBorder = BorderStroke(1.dp, OratureColors.SurfaceTertiary)
        OratureIconButton(
            Icons.Rounded.SkipPrevious, stringResource(Res.string.previous), actions.onPrevious,
            modifier = Modifier.size(48.dp), border = quietBorder
        )
        OratureIconButton(
            if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            stringResource(if (isPlaying) Res.string.pause else Res.string.play),
            actions.onTogglePlay,
            modifier = Modifier.size(48.dp), border = BorderStroke(1.dp, OratureColors.Primary)
        )
        OratureIconButton(
            Icons.Rounded.SkipNext, stringResource(Res.string.next), actions.onNext,
            modifier = Modifier.size(48.dp), border = quietBorder
        )
    }
}

@Composable
private fun AddVerseButton(actions: VerseMarkerActions, modifier: Modifier) = NarrationButton(
    stringResource(Res.string.addVerseMarker), Icons.Outlined.BookmarkAdd, NarrationButtonStyle.ACCENT,
    onClick = actions.onAddMarker, modifier = modifier
)

@Composable
private fun ContinueButton(actions: VerseMarkerActions, modifier: Modifier) = NarrationButton(
    stringResource(Res.string.`continue`), Icons.Rounded.Check, NarrationButtonStyle.PRIMARY,
    onClick = actions.onContinue, modifier = modifier
)

private val ZOOM_STEPS = listOf(75, 100, 125, 150, 175, 200)

/** Figma: "SOURCE TEXT" with text zoom, over the verses; the verse at the playhead is outlined. */
@Composable
private fun SourceTextPanel(uiState: OratureVerseMarkerUiState, modifier: Modifier = Modifier) {
    var zoom by remember { mutableIntStateOf(100) }
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(Res.string.sourceText).uppercase(), fontSize = 14.sp, lineHeight = 28.sp,
                fontWeight = FontWeight.SemiBold, color = OratureColors.RegularText80, modifier = Modifier.weight(1f)
            )
            ZoomButton(Icons.Rounded.ZoomIn, stringResource(Res.string.zoomIn), enabled = zoom < ZOOM_STEPS.last()) {
                zoom = ZOOM_STEPS.first { it > zoom }
            }
            Text("$zoom%", fontSize = 14.sp, lineHeight = 28.sp, color = OratureColors.RegularText80)
            ZoomButton(Icons.Rounded.ZoomOut, stringResource(Res.string.zoomOut), enabled = zoom > ZOOM_STEPS.first()) {
                zoom = ZOOM_STEPS.last { it < zoom }
            }
        }

        // Follow the playhead: scroll the highlighted verse into view as it changes (JVM: the
        // source-text panel tracks highlightedChunkNumberProperty).
        val listState = rememberLazyListState()
        LaunchedEffect(uiState.highlightedIndex) {
            val target = uiState.sourceText.indexOfFirst { it.index == uiState.highlightedIndex }
            if (target >= 0) runCatching { listState.animateScrollToItem(target) }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(uiState.sourceText, key = { it.index }) { verse ->
                val shape = RoundedCornerShape(16.dp)
                val highlighted = verse.index == uiState.highlightedIndex
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(fontSize = (10.32 * zoom / 100).sp, fontWeight = FontWeight.SemiBold, baselineShift = BaselineShift.Superscript)) {
                            append(verse.label)
                        }
                        append(" ")
                        append(verse.text)
                    },
                    fontSize = (16 * zoom / 100).sp,
                    lineHeight = (24 * zoom / 100).sp,
                    color = OratureColors.RegularText,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (highlighted) Modifier.background(OratureColors.Highlight, shape).border(2.dp, OratureColors.Primary, shape)
                            else Modifier
                        )
                        .padding(horizontal = 16.dp, vertical = if (highlighted) 12.dp else 0.dp)
                )
            }
        }
    }
}

@Composable
private fun ZoomButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Icon(
        icon,
        contentDescription = label,
        tint = if (enabled) OratureColors.RegularText80 else OratureColors.TextTertiary,
        modifier = Modifier.clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    )
}

/** Figma: Add-Verse marker sheet — which marker, where in the take, and Delete Marker. */
@Composable
internal fun OratureMarkerSheet(marker: OratureMarkerInfo, sampleRate: Int, onDelete: () -> Unit, onDismiss: () -> Unit) {
    OratureSheet(onDismiss = onDismiss) {
        // A verse marker's label is its number; book and chapter markers have a name of their own.
        val name = if (marker.label.firstOrNull()?.isDigit() == true) {
            stringResource(Res.string.chapterTitle, stringResource(Res.string.verse), marker.label)
        } else marker.label
        OratureSheetTitle(
            stringResource(Res.string.markerTitle, name),
            stringResource(Res.string.atTime, clockText(marker.location / sampleRate.coerceAtLeast(1)))
        )
        OratureSheetAction(
            Icons.Outlined.Delete, stringResource(Res.string.deleteMarker),
            onClick = { onDismiss(); onDelete() },
            color = MaterialTheme.colorScheme.error
        )
    }
}
