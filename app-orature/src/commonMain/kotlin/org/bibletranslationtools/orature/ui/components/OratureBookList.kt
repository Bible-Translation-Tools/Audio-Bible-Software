package org.bibletranslationtools.orature.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.all
import org.bibletranslationtools.orature.resources.applyFilter
import org.bibletranslationtools.orature.resources.ascending
import org.bibletranslationtools.orature.resources.backup
import org.bibletranslationtools.orature.resources.canonicalOrder
import org.bibletranslationtools.orature.resources.changeEdition
import org.bibletranslationtools.orature.resources.completed
import org.bibletranslationtools.orature.resources.deleteBook
import org.bibletranslationtools.orature.resources.descending
import org.bibletranslationtools.orature.resources.exportOptions
import org.bibletranslationtools.orature.resources.filter
import org.bibletranslationtools.orature.resources.inProgress
import org.bibletranslationtools.orature.resources.newTestament
import org.bibletranslationtools.orature.resources.notStarted
import org.bibletranslationtools.orature.resources.oldTestament
import org.bibletranslationtools.orature.resources.openBook
import org.bibletranslationtools.orature.resources.options
import org.bibletranslationtools.orature.resources.percentRecorded
import org.bibletranslationtools.orature.resources.reset
import org.bibletranslationtools.orature.resources.sectionWithCount
import org.bibletranslationtools.orature.resources.sortName
import org.bibletranslationtools.orature.resources.sorting
import org.bibletranslationtools.orature.resources.status
import org.bibletranslationtools.orature.ui.OratureColors
import org.bibletranslationtools.orature.ui.viewmodels.OratureBookUiModel
import org.bibletranslationtools.otter.common.data.primitives.Anthology
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** Localized label for an [Anthology], mirroring the JVM app's `messages[anthology.titleKey]`. */
@Composable
fun anthologyLabel(anthology: Anthology): String = when (anthology) {
    Anthology.OLD_TESTAMENT -> stringResource(Res.string.oldTestament)
    Anthology.NEW_TESTAMENT -> stringResource(Res.string.newTestament)
    Anthology.OTHER -> ""
}

enum class BookSort { NAME_ASCENDING, NAME_DESCENDING, CANONICAL }

enum class BookStatus { COMPLETED, IN_PROGRESS, NOT_STARTED }

/** How the book list is ordered and narrowed; no [statuses] means every status. */
data class BookFilter(val sort: BookSort = BookSort.CANONICAL, val statuses: Set<BookStatus> = emptySet())

private val OratureBookUiModel.status
    get() = when {
        progress >= 1.0 -> BookStatus.COMPLETED
        progress > 0.0 -> BookStatus.IN_PROGRESS
        else -> BookStatus.NOT_STARTED
    }

/** The books of [anthology] (all when null) that pass [filter], in its order. */
internal fun List<OratureBookUiModel>.filtered(anthology: Anthology?, filter: BookFilter): List<OratureBookUiModel> {
    val kept = filter { book ->
        (anthology == null || book.anthology == anthology) &&
            (filter.statuses.isEmpty() || book.status in filter.statuses)
    }
    return when (filter.sort) {
        BookSort.CANONICAL -> kept.sortedBy { it.sort }
        BookSort.NAME_ASCENDING -> kept.sortedBy { it.title.lowercase() }
        BookSort.NAME_DESCENDING -> kept.sortedByDescending { it.title.lowercase() }
    }
}

/** [filtered], by testament. */
internal fun List<OratureBookUiModel>.sections(
    anthology: Anthology?,
    filter: BookFilter
): Map<Anthology, List<OratureBookUiModel>> = filtered(anthology, filter).groupBy { it.anthology }.toSortedMap()

private val ListCardShape = RoundedCornerShape(12.dp)

/**
 * A project's books (Figma: Narration / Body): per testament, a "{TESTAMENT} • {count}" label over
 * a card of book rows. Tapping a row opens the book; its "…" opens the book's actions.
 */
@Composable
fun OratureBookList(
    sections: Map<Anthology, List<OratureBookUiModel>>,
    onBookClick: (OratureBookUiModel) -> Unit,
    onBookOptions: (OratureBookUiModel) -> Unit,
    /** The edition most of the project's books are on; a book on another shows its own (O1-Q2). */
    groupEditionId: Int?,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    Box(modifier = modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            items(sections.entries.toList(), key = { it.key.name }) { (anthology, books) ->
                Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    Text(
                        text = stringResource(Res.string.sectionWithCount, anthologyLabel(anthology).uppercase(), books.size),
                        fontSize = 14.sp,
                        lineHeight = 28.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = OratureColors.RegularText80
                    )
                    // One card per testament: at most 39 rows, so they are not lazy.
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ListCardShape)
                            .background(OratureColors.Foreground)
                            .border(1.dp, OratureColors.CardBorder, ListCardShape)
                    ) {
                        books.forEachIndexed { index, book ->
                            if (index > 0) HorizontalDivider(color = OratureColors.CardBorder)
                            BookRow(
                                book = book,
                                showEdition = groupEditionId != null && book.edition != null && book.edition.id != groupEditionId,
                                onClick = { onBookClick(book) },
                                onOptions = { onBookOptions(book) }
                            )
                        }
                    }
                }
            }
        }
        OratureVerticalScrollbar(listState = listState, modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
private fun BookRow(book: OratureBookUiModel, showEdition: Boolean, onClick: () -> Unit, onOptions: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, top = 16.dp, bottom = 16.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = book.title,
                    fontSize = 16.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = OratureColors.RegularText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Text(book.slug, fontSize = 14.sp, lineHeight = 28.sp, color = OratureColors.RegularText80)
                if (book.hasSourceAudio) {
                    Icon(
                        Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = null,
                        tint = OratureColors.RegularText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            // Only a book on another edition than the rest of the project says which (O1-Q2).
            if (showEdition && book.edition != null) {
                Text(sourceEditionText(book.edition), style = MaterialTheme.typography.bodySmall, color = OratureColors.NoteText)
            }
            BookProgress(book.progress, Modifier.fillMaxWidth())
        }
        IconButton(onClick = onOptions) {
            Icon(Icons.Rounded.MoreHoriz, contentDescription = stringResource(Res.string.options), tint = OratureColors.RegularText)
        }
    }
}

/** A book's progress bar: 4dp high unless [modifier] sets a height first. */
@Composable
internal fun BookProgress(progress: Double, modifier: Modifier = Modifier) {
    LinearProgressIndicator(
        progress = { progress.toFloat().coerceIn(0f, 1f) },
        modifier = modifier.height(4.dp).clip(RoundedCornerShape(percent = 50)),
        color = OratureColors.Primary,
        trackColor = OratureColors.PrimaryLight,
        strokeCap = StrokeCap.Butt,
        gapSize = 0.dp,
        drawStopIndicator = {}
    )
}

/** A book's actions (Figma: Book-Info-Bottom-Sheet), plus Change Edition where the book has one. */
@Composable
fun OratureBookSheet(
    book: OratureBookUiModel,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onBackup: () -> Unit,
    onExport: () -> Unit,
    onChangeEdition: () -> Unit,
    onDelete: () -> Unit
) {
    OratureSheet(onDismiss = onDismiss) {
        OratureSheetTitle(
            book.title,
            stringResource(Res.string.percentRecorded, (book.progress.coerceIn(0.0, 1.0) * 100).roundToInt())
        )
        OratureBookActions(book, onDismiss, onOpen, onBackup, onExport, onChangeEdition, onDelete)
    }
}

/**
 * A book's actions, in its sheet (mobile) or its menu (desktop; Figma desktop: Menu): Open Book,
 * Backup, Export, Change Edition where the book has one, Delete Book. Each closes first, then runs.
 */
@Composable
fun OratureBookActions(
    book: OratureBookUiModel,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onBackup: () -> Unit,
    onExport: () -> Unit,
    onChangeEdition: () -> Unit,
    onDelete: () -> Unit
) {
    fun then(action: () -> Unit): () -> Unit = { onDismiss(); action() }
    OratureSheetAction(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(Res.string.openBook), then(onOpen))
    // Quick Backup: pick a directory and export a Backup archive immediately, no dialog.
    OratureSheetAction(Icons.Rounded.Backup, stringResource(Res.string.backup), then(onBackup))
    OratureSheetAction(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(Res.string.exportOptions), then(onExport))
    // Change Edition: move this book to another installed edition, up or down (O1-Q1).
    if (book.edition != null) {
        OratureSheetAction(Icons.Rounded.SwapHoriz, stringResource(Res.string.changeEdition), then(onChangeEdition))
    }
    // Delete Book resets the book to its initial state (JVM: deleteBook — deletes takes).
    OratureSheetAction(
        Icons.Outlined.Delete, stringResource(Res.string.deleteBook), then(onDelete),
        color = MaterialTheme.colorScheme.error
    )
}

/** Sort order and status filter for the book list (Figma: Filter-Bottom-Sheet). */
@Composable
fun OratureBookFilterSheet(current: BookFilter, onApply: (BookFilter) -> Unit, onDismiss: () -> Unit) {
    var draft by remember { mutableStateOf(current) }
    OratureSheet(onDismiss = onDismiss) {
        Text(
            stringResource(Res.string.filter),
            fontSize = 24.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, color = OratureColors.RegularText,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        GroupLabel(stringResource(Res.string.sorting))
        SortOption(BookSort.NAME_ASCENDING, draft, stringResource(Res.string.sortName), Icons.Rounded.ArrowUpward, stringResource(Res.string.ascending)) { draft = it }
        SortOption(BookSort.NAME_DESCENDING, draft, stringResource(Res.string.sortName), Icons.Rounded.ArrowDownward, stringResource(Res.string.descending)) { draft = it }
        SortOption(BookSort.CANONICAL, draft, stringResource(Res.string.canonicalOrder)) { draft = it }

        GroupLabel(stringResource(Res.string.status))
        StatusOption(BookStatus.COMPLETED, draft, stringResource(Res.string.completed)) { draft = it }
        StatusOption(BookStatus.IN_PROGRESS, draft, stringResource(Res.string.inProgress)) { draft = it }
        StatusOption(BookStatus.NOT_STARTED, draft, stringResource(Res.string.notStarted)) { draft = it }
        ChoiceRow(
            selected = draft.statuses.isEmpty(),
            checkbox = true,
            label = stringResource(Res.string.all),
            onClick = { draft = draft.copy(statuses = emptySet()) }
        )

        Button(
            onClick = { onApply(draft); onDismiss() },
            modifier = Modifier.padding(top = 10.dp).fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = OratureColors.Primary, contentColor = OratureColors.OnPrimary)
        ) {
            Text(stringResource(Res.string.applyFilter), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(
            text = stringResource(Res.string.reset),
            fontSize = 20.sp,
            lineHeight = 40.sp,
            color = OratureColors.Primary,
            textDecoration = TextDecoration.Underline,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .padding(top = 8.dp)
                .fillMaxWidth()
                .clickable(role = Role.Button) { onApply(BookFilter()); onDismiss() }
        )
    }
}

@Composable
private fun GroupLabel(text: String) {
    Text(
        text, fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, color = OratureColors.TextTertiary,
        modifier = Modifier.padding(top = 10.dp, bottom = 10.dp)
    )
}

@Composable
private fun SortOption(
    sort: BookSort,
    draft: BookFilter,
    label: String,
    arrow: ImageVector? = null,
    arrowDescription: String? = null,
    onChange: (BookFilter) -> Unit
) = ChoiceRow(draft.sort == sort, checkbox = false, label, arrow, arrowDescription) { onChange(draft.copy(sort = sort)) }

@Composable
private fun StatusOption(status: BookStatus, draft: BookFilter, label: String, onChange: (BookFilter) -> Unit) {
    val checked = status in draft.statuses
    ChoiceRow(checked, checkbox = true, label) {
        onChange(draft.copy(statuses = if (checked) draft.statuses - status else draft.statuses + status))
    }
}

/** A radio or checkbox row (Figma: 24dp mark, 20sp label, optional arrow after it). */
@Composable
internal fun ChoiceRow(
    selected: Boolean,
    checkbox: Boolean,
    label: String,
    arrow: ImageVector? = null,
    arrowDescription: String? = null,
    onClick: () -> Unit
) {
    val mark = when {
        checkbox -> if (selected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank
        else -> if (selected) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (checkbox) Modifier.toggleable(selected, role = Role.Checkbox, onValueChange = { onClick() })
                else Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick)
            )
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(mark, contentDescription = null, tint = if (selected) OratureColors.Primary else OratureColors.RegularText)
        Text(label, fontSize = 20.sp, lineHeight = 40.sp, color = OratureColors.RegularText)
        if (arrow != null) Icon(arrow, contentDescription = arrowDescription, tint = OratureColors.RegularText)
    }
}
