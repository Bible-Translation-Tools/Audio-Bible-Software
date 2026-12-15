package org.bibletranslationtools.orature.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.launch
import org.bibletranslationtools.orature.resources.currentVerseTitle
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.chapterTitle
import org.bibletranslationtools.orature.resources.ic_import
import org.bibletranslationtools.orature.resources.`import`
import org.bibletranslationtools.orature.resources.next
import org.bibletranslationtools.orature.resources.openIn
import org.bibletranslationtools.orature.resources.options
import org.bibletranslationtools.orature.resources.pause
import org.bibletranslationtools.orature.resources.play
import org.bibletranslationtools.orature.resources.reRecord
import org.bibletranslationtools.orature.resources.record
import org.bibletranslationtools.orature.resources.resume
import org.bibletranslationtools.orature.resources.save
import org.bibletranslationtools.orature.resources.verse
import org.bibletranslationtools.orature.ui.OratureColors
import org.bibletranslationtools.orature.ui.viewmodels.OratureVerseItem
import org.bibletranslationtools.otter.common.domain.narration.teleprompter.TeleprompterItemState
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** What a verse row or the action bar can ask for (each takes the verse index). */
data class TeleprompterActions(
    val onRecord: (Int) -> Unit = {},
    val onNext: (Int) -> Unit = {},
    val onPauseRecording: (Int) -> Unit = {},
    val onResumeRecording: (Int) -> Unit = {},
    val onRecordAgain: (Int) -> Unit = {},
    val onSave: (Int) -> Unit = {},
    val onPlay: (Int) -> Unit = {},
    val onPausePlayback: (Int) -> Unit = {},
    /** Open a recorded verse in the configured external editor (desktop only). */
    val onEditExternally: (Int) -> Unit = {},
    /** Replace a recorded verse with an audio file. */
    val onImport: (Int) -> Unit = {}
)

/**
 * The states in which a row owns the record/next/save action — see [OratureNarrationActionBar],
 * where exactly these give a Record, or a Pause/Resume paired with Next/Save.
 *
 * PLAYING is deliberately absent, and it is the one that matters: playing back a finished verse
 * must not drag the page off the verse being recorded. RECORD_AGAIN_ACTIVE means re-recording a
 * verse further up scrolls to it for free.
 */
private val ACTIVE_ITEM_STATES = setOf(
    TeleprompterItemState.BEGIN_RECORDING,
    TeleprompterItemState.RECORD,
    TeleprompterItemState.RECORD_ACTIVE,
    TeleprompterItemState.RECORDING_PAUSED,
    TeleprompterItemState.PLAYING_WHILE_RECORDING_PAUSED,
    TeleprompterItemState.RECORD_AGAIN_ACTIVE,
    TeleprompterItemState.RECORD_AGAIN_PAUSED
)

/** A verse with a recording: it can be played, picked for re-recording, and has options. */
private val RECORDED_STATES = setOf(
    TeleprompterItemState.RECORD_AGAIN,
    TeleprompterItemState.RECORD_AGAIN_DISABLED,
    TeleprompterItemState.PLAYING,
    TeleprompterItemState.RECORD_AGAIN_ACTIVE,
    TeleprompterItemState.RECORD_AGAIN_PAUSED
)

/**
 * The row the action bar acts on: the one being recorded or next to record, otherwise the recorded
 * row the narrator tapped ([selectedIndex]), otherwise none. A paused first recording gives way to a
 * tapped row: re-recording another verse then finishes the paused one first.
 */
internal fun actionRow(verses: List<OratureVerseItem>, selectedIndex: Int?): OratureVerseItem? {
    val recording = verses.firstOrNull {
        it.state in ACTIVE_ITEM_STATES && it.state != TeleprompterItemState.BEGIN_RECORDING &&
            it.state != TeleprompterItemState.RECORD
    }
    val picked = verses.firstOrNull { it.index == selectedIndex && it.state in RECORDED_STATES }
    if (recording?.state == TeleprompterItemState.RECORDING_PAUSED && picked != null) return picked
    return recording ?: picked ?: verses.firstOrNull { it.state in ACTIVE_ITEM_STATES }
}

/**
 * The narration verse list: book and chapter titles, then the verses. Each row has play/pause; a
 * recorded row can be tapped to pick it for re-recording and has a "⋮" for its options. The row the
 * action bar acts on is outlined. [header] scrolls with the rows, for windows too short to keep it
 * on screen.
 *
 * [desktop] draws the rows for the desktop layout, each with its own record buttons and Open In, so
 * rows aren't picked by tapping there and [selectedIndex] is unused. A bar over the list names the
 * verse being recorded while it is scrolled out of view, with Resume to scroll back to it.
 */
@Composable
fun OratureTeleprompter(
    verses: List<OratureVerseItem>,
    highlightedIndex: Int,
    selectedIndex: Int?,
    onSelect: (Int) -> Unit,
    actions: TeleprompterActions,
    actionsEnabled: Boolean,
    canEditExternally: Boolean = false,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
    desktop: Boolean = false
) {
    val listState = rememberLazyListState()
    val acting = actionRow(verses, selectedIndex)

    // Follow the row being recorded, so a narrator can record a whole chapter without scrolling
    // (JVM: TeleprompterView scrolled to the active verse on every change).
    val activeIndex = verses.indexOfFirst { it.state in ACTIVE_ITEM_STATES }.takeIf { it >= 0 }
    val headerItems = if (header != null) 1 else 0
    LaunchedEffect(activeIndex) {
        if (activeIndex != null) listState.animateScrollToItem(activeIndex + headerItems)
    }

    // The recorded verse whose options sheet is open, or null.
    var optionsFor by remember { mutableStateOf<Int?>(null) }
    verses.firstOrNull { it.index == optionsFor }?.let { verse ->
        OratureSheet(onDismiss = { optionsFor = null }) {
            OratureSheetTitle(
                if (verse.isTitle) verse.text
                else stringResource(Res.string.chapterTitle, stringResource(Res.string.verse), verse.label)
            )
            if (canEditExternally) {
                OratureSheetAction(
                    Icons.AutoMirrored.Rounded.OpenInNew, stringResource(Res.string.openIn),
                    enabled = actionsEnabled && verse.isRecordAgainEnabled,
                    onClick = { optionsFor = null; actions.onEditExternally(verse.index) }
                )
            }
            OratureSheetAction(
                painterResource(Res.drawable.ic_import), stringResource(Res.string.`import`),
                enabled = actionsEnabled && verse.isRecordAgainEnabled,
                onClick = { optionsFor = null; actions.onImport(verse.index) }
            )
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
    val active = activeIndex?.let { verses[it] }
    val scrolledAway by remember(active?.index) {
        derivedStateOf {
            val visible = listState.layoutInfo.visibleItemsInfo
            active != null && visible.isNotEmpty() && visible.none { it.key == active.index }
        }
    }
    // Outside the if: the bar goes once the verse comes into view, and the scroll must outlive it.
    val scope = rememberCoroutineScope()
    if (desktop && active != null && scrolledAway) {
        CurrentVerseBar(active) { scope.launch { listState.animateScrollToItem(activeIndex + headerItems) } }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.weight(1f).fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (desktop) 0.dp else 4.dp)
    ) {
        if (header != null) item(key = "header") { header() }
        if (desktop) {
            items(verses, key = { it.index }) { verse ->
                DesktopVerseRow(
                    verse = verse,
                    verses = verses,
                    highlighted = verse.index == highlightedIndex,
                    actions = actions,
                    actionsEnabled = actionsEnabled,
                    canEditExternally = canEditExternally
                )
            }
            return@LazyColumn
        }
        items(verses, key = { it.index }) { verse ->
            VerseRow(
                verse = verse,
                acting = verse.index == acting?.index,
                highlighted = verse.index == highlightedIndex,
                actions = actions,
                actionsEnabled = actionsEnabled,
                onSelect = { onSelect(verse.index) },
                onOptions = { optionsFor = verse.index },
                // Scripture stays a readable width in a wide window instead of running edge to edge.
                modifier = Modifier.widthIn(max = 840.dp).padding(horizontal = 16.dp)
            )
        }
        item(key = "end") { Box(Modifier.padding(top = 8.dp)) }
    }
    }
}

@Composable
private fun VerseRow(
    verse: OratureVerseItem,
    acting: Boolean,
    highlighted: Boolean,
    actions: TeleprompterActions,
    actionsEnabled: Boolean,
    onSelect: () -> Unit,
    onOptions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val recorded = verse.state in RECORDED_STATES
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .then(if (acting) Modifier.background(OratureColors.Highlight).border(2.dp, OratureColors.Primary, shape) else Modifier)
            .then(if (recorded) Modifier.selectable(selected = acting, role = Role.RadioButton, onClick = onSelect) else Modifier)
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = if (verse.isTitle) Alignment.CenterVertically else Alignment.Top
    ) {
        val playing = verse.state == TeleprompterItemState.PLAYING ||
            verse.state == TeleprompterItemState.PLAYING_WHILE_RECORDING_PAUSED
        PlayPauseButton(
            isPlaying = playing,
            enabled = actionsEnabled && (verse.isPlayEnabled || verse.state == TeleprompterItemState.PLAYING),
            boxed = recorded,
            onPlay = { actions.onPlay(verse.index) },
            onPause = { actions.onPausePlayback(verse.index) }
        )

        // The verse being played reads in the brand colour.
        val color = if (highlighted) OratureColors.Primary else OratureColors.RegularText
        Text(
            text = if (verse.isTitle) buildAnnotatedString { append(verse.text) } else buildAnnotatedString {
                withStyle(SpanStyle(fontSize = 10.32.sp, fontWeight = FontWeight.SemiBold, baselineShift = BaselineShift.Superscript)) {
                    append(verse.label)
                }
                append(" ")
                append(verse.text)
            },
            fontSize = 16.sp,
            lineHeight = 24.sp,
            fontWeight = if (verse.isTitle) FontWeight.SemiBold else FontWeight.Normal,
            color = color,
            modifier = Modifier.weight(1f).padding(top = if (verse.isTitle) 0.dp else 4.dp)
        )

        if (recorded) {
            val optionsShape = RoundedCornerShape(9.dp)
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(optionsShape)
                    .background(OratureColors.Foreground)
                    .border(1.dp, OratureColors.ControlBorder, optionsShape)
                    .clickable(role = Role.Button, onClick = onOptions),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.MoreVert, contentDescription = stringResource(Res.string.options),
                    tint = OratureColors.RegularText, modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/** The verse being recorded, or next to record, with Resume to scroll back to it. */
@Composable
private fun CurrentVerseBar(verse: OratureVerseItem, onResume: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().background(OratureColors.Foreground).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            if (verse.isTitle) verse.text
            else stringResource(Res.string.currentVerseTitle, stringResource(Res.string.verse), verse.label),
            fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, color = OratureColors.RegularText,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
        )
        NarrationButton(
            stringResource(Res.string.resume), Icons.AutoMirrored.Rounded.ArrowForward, NarrationButtonStyle.PRIMARY,
            onClick = onResume, horizontalPadding = 16.dp
        )
    }
    HorizontalDivider(color = OratureColors.CardBorder)
}

/**
 * A verse row in the desktop layout: play, the verse in large type, the record buttons for its
 * state, and Open In once it is recorded.
 */
@Composable
private fun DesktopVerseRow(
    verse: OratureVerseItem,
    verses: List<OratureVerseItem>,
    highlighted: Boolean,
    actions: TeleprompterActions,
    actionsEnabled: Boolean,
    canEditExternally: Boolean
) {
    val recorded = verse.state in RECORDED_STATES
    Row(
        modifier = Modifier.widthIn(max = 1400.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val playing = verse.state == TeleprompterItemState.PLAYING ||
            verse.state == TeleprompterItemState.PLAYING_WHILE_RECORDING_PAUSED
        PlayPauseButton(
            isPlaying = playing,
            enabled = actionsEnabled && (verse.isPlayEnabled || verse.state == TeleprompterItemState.PLAYING),
            boxed = recorded,
            onPlay = { actions.onPlay(verse.index) },
            onPause = { actions.onPausePlayback(verse.index) },
            size = 48.dp
        )
        Text(
            text = if (verse.isTitle) buildAnnotatedString { append(verse.text) } else buildAnnotatedString {
                withStyle(SpanStyle(fontSize = 15.sp, color = OratureColors.TextTertiary, baselineShift = BaselineShift.Superscript)) {
                    append(verse.label)
                }
                append(" ")
                append(verse.text)
            },
            fontSize = 24.sp,
            lineHeight = 36.sp,
            fontWeight = if (verse.isTitle) FontWeight.SemiBold else FontWeight.Normal,
            // The verse being played reads in the brand colour.
            color = if (highlighted) OratureColors.Primary else OratureColors.RegularText,
            modifier = Modifier.weight(1f)
        )
        Row(modifier = Modifier.width(260.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NarrationActionButtons(verse, verses, actions, actionsEnabled)
        }
        if (canEditExternally) {
            val enabled = actionsEnabled && recorded && verse.isRecordAgainEnabled
            OratureIconButton(
                Icons.AutoMirrored.Rounded.OpenInNew, stringResource(Res.string.openIn),
                onClick = { actions.onEditExternally(verse.index) }, enabled = enabled,
                border = if (enabled) BorderStroke(1.dp, OratureColors.ControlBorder) else null
            )
        }
    }
}

/** A play mark, 32dp unless [size] says — boxed and dark once the verse has a recording, bare grey before. */
@Composable
private fun PlayPauseButton(
    isPlaying: Boolean,
    enabled: Boolean,
    boxed: Boolean,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    size: Dp = 32.dp
) {
    val shape = RoundedCornerShape(if (size > 32.dp) 16.dp else 8.dp)
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .then(if (boxed) Modifier.background(OratureColors.Foreground).border(1.dp, OratureColors.ControlBorder, shape) else Modifier)
            .clickable(enabled = enabled, role = Role.Button) { if (isPlaying) onPause() else onPlay() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = stringResource(if (isPlaying) Res.string.pause else Res.string.play),
            tint = if (enabled && boxed) OratureColors.RegularText else OratureColors.TextTertiary
        )
    }
}

/**
 * The record bar: the buttons for the row [actionRow] picks — Record; Pause or Resume with Next
 * (Save on the last verse); Re-Record; and Pause or Resume with Save while re-recording. Nothing
 * when no row is picked.
 */
@Composable
fun OratureNarrationActionBar(
    verses: List<OratureVerseItem>,
    selectedIndex: Int?,
    actions: TeleprompterActions,
    actionsEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    val verse = actionRow(verses, selectedIndex) ?: return
    Box(modifier = modifier.fillMaxWidth().background(OratureColors.Foreground), contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            NarrationActionButtons(verse, verses, actions, actionsEnabled)
        }
    }
}

/** The record buttons for [verse]'s state, sharing the row they are put in. */
@Composable
fun RowScope.NarrationActionButtons(
    verse: OratureVerseItem,
    verses: List<OratureVerseItem>,
    actions: TeleprompterActions,
    actionsEnabled: Boolean
) {
    val i = verse.index
    val isLast = i == verses.lastOrNull { !it.isTitle }?.index
    val nextOrSaveText = stringResource(if (isLast) Res.string.save else Res.string.next)
    val nextOrSaveIcon = if (isLast) Icons.Rounded.CheckCircle else Icons.Rounded.ArrowDownward
    val nextOrSave = { if (isLast) actions.onSave(i) else actions.onNext(i) }
    val pauseText = stringResource(Res.string.pause)

    val half = Modifier.weight(1f)
    when (verse.state) {
        TeleprompterItemState.BEGIN_RECORDING,
        TeleprompterItemState.RECORD ->
            NarrationButton(
                stringResource(Res.string.record), Icons.Rounded.Mic, NarrationButtonStyle.PRIMARY,
                onClick = { actions.onRecord(i) }, enabled = actionsEnabled, modifier = half
            )

        TeleprompterItemState.RECORD_DISABLED ->
            NarrationButton(
                stringResource(Res.string.record), Icons.Rounded.Mic, NarrationButtonStyle.PRIMARY,
                onClick = {}, enabled = false, modifier = half
            )

        TeleprompterItemState.RECORD_ACTIVE -> {
            NarrationButton(
                pauseText, Icons.Rounded.Pause, NarrationButtonStyle.SECONDARY,
                onClick = { actions.onPauseRecording(i) }, enabled = actionsEnabled, active = true, modifier = half
            )
            NarrationButton(
                nextOrSaveText, nextOrSaveIcon, NarrationButtonStyle.SECONDARY,
                onClick = nextOrSave, enabled = actionsEnabled, modifier = half
            )
        }

        TeleprompterItemState.RECORDING_PAUSED,
        TeleprompterItemState.PLAYING_WHILE_RECORDING_PAUSED -> {
            // Nothing can be recorded while a finished verse plays back.
            val enabled = actionsEnabled && verse.state == TeleprompterItemState.RECORDING_PAUSED
            NarrationButton(
                stringResource(Res.string.resume), Icons.Rounded.Mic, NarrationButtonStyle.PRIMARY,
                onClick = { actions.onResumeRecording(i) }, enabled = enabled, modifier = half
            )
            NarrationButton(
                nextOrSaveText, nextOrSaveIcon, NarrationButtonStyle.SECONDARY,
                onClick = nextOrSave, enabled = enabled, modifier = half
            )
        }

        TeleprompterItemState.RECORD_AGAIN,
        TeleprompterItemState.PLAYING,
        TeleprompterItemState.RECORD_AGAIN_DISABLED ->
            NarrationButton(
                stringResource(Res.string.reRecord), Icons.Rounded.Mic, NarrationButtonStyle.SECONDARY,
                onClick = { actions.onRecordAgain(i) },
                enabled = actionsEnabled && verse.isRecordAgainEnabled &&
                    verse.state != TeleprompterItemState.RECORD_AGAIN_DISABLED,
                modifier = half
            )

        TeleprompterItemState.RECORD_AGAIN_ACTIVE -> {
            NarrationButton(
                pauseText, Icons.Rounded.Pause, NarrationButtonStyle.SECONDARY,
                onClick = { actions.onPauseRecording(i) }, enabled = actionsEnabled, active = true, modifier = half
            )
            NarrationButton(
                stringResource(Res.string.save), Icons.Rounded.CheckCircle, NarrationButtonStyle.PRIMARY,
                onClick = { actions.onSave(i) }, enabled = actionsEnabled, modifier = half
            )
        }

        TeleprompterItemState.RECORD_AGAIN_PAUSED -> {
            NarrationButton(
                stringResource(Res.string.resume), Icons.Rounded.Mic, NarrationButtonStyle.SECONDARY,
                onClick = { actions.onResumeRecording(i) }, enabled = actionsEnabled, modifier = half
            )
            NarrationButton(
                stringResource(Res.string.save), Icons.Rounded.CheckCircle, NarrationButtonStyle.PRIMARY,
                onClick = { actions.onSave(i) }, enabled = actionsEnabled, modifier = half
            )
        }
    }
}
