package org.bibletranslationtools.orature.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowDropUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.all
import org.bibletranslationtools.orature.resources.anthology
import org.bibletranslationtools.orature.resources.bookName
import org.bibletranslationtools.orature.resources.booksHidden
import org.bibletranslationtools.orature.resources.code
import org.bibletranslationtools.orature.resources.labelWithCount
import org.bibletranslationtools.orature.resources.newTestament
import org.bibletranslationtools.orature.resources.oldTestament
import org.bibletranslationtools.orature.resources.options
import org.bibletranslationtools.orature.resources.progress
import org.bibletranslationtools.orature.resources.removeSomeFilters
import org.bibletranslationtools.orature.resources.toSeeMoreBooks
import org.bibletranslationtools.orature.ui.OratureColors
import org.bibletranslationtools.orature.ui.viewmodels.OratureBookUiModel
import org.bibletranslationtools.otter.common.data.primitives.Anthology
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import java.text.Collator

/** The table columns a click sorts by. */
enum class BookSortColumn { NAME, CODE, PROGRESS }

private val TableShape = RoundedCornerShape(16.dp)

/**
 * A project's books as a table: Book Name, Code, Anthology and Progress over 88dp rows, each with a
 * "⋮" opening [bookMenu]. Clicking Book Name, Code or Progress sorts by it, again reverses, a third
 * time returns to [books]' own order. The Anthology header filters by testament. A narrow table
 * drops Code, then Anthology.
 *
 * Under the rows, how many books the filters hide ([hiddenCount]), with a link that clears them.
 */
@Composable
fun OratureBookTable(
    books: List<OratureBookUiModel>,
    hiddenCount: Int,
    anthology: Anthology?,
    onAnthologyChange: (Anthology?) -> Unit,
    onRemoveFilters: () -> Unit,
    onBookClick: (OratureBookUiModel) -> Unit,
    /** The edition most of the project's books are on; a book on another shows its own. */
    groupEditionId: Int?,
    bookMenu: @Composable (book: OratureBookUiModel, expanded: Boolean, onDismiss: () -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    var sortColumn by remember { mutableStateOf<BookSortColumn?>(null) }
    var ascending by remember { mutableStateOf(true) }
    val rows = remember(books, sortColumn, ascending) {
        val sorted = when (sortColumn) {
            null -> books
            // A collator, so accented titles sort with their letter ("Éxodo" with the E's, not after Z).
            BookSortColumn.NAME -> books.sortedWith(compareBy(Collator.getInstance()) { it.title })
            BookSortColumn.CODE -> books.sortedBy { it.slug.lowercase() }
            BookSortColumn.PROGRESS -> books.sortedBy { it.progress }
        }
        if (sortColumn != null && !ascending) sorted.reversed() else sorted
    }
    fun sortBy(column: BookSortColumn) {
        when {
            sortColumn != column -> { sortColumn = column; ascending = true }
            ascending -> ascending = false
            else -> sortColumn = null
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .clip(TableShape)
            .background(OratureColors.Foreground)
            .border(1.dp, OratureColors.CardBorder, TableShape)
    ) {
        // 213dp columns on a wide table; narrower tables get narrower columns, then fewer.
        val full = maxWidth >= 1000.dp
        val columns = Columns(
            code = if (maxWidth >= 800.dp) (if (full) 213.dp else 120.dp) else null,
            anthology = if (maxWidth >= 640.dp) (if (full) 213.dp else 200.dp) else null,
            progress = when {
                full -> 213.dp
                maxWidth >= 640.dp -> 170.dp
                else -> 120.dp
            }
        )
        val listState = rememberLazyListState()
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            stickyHeader {
                HeaderRow(columns, sortColumn, ascending, ::sortBy, anthology, onAnthologyChange)
            }
            items(rows, key = { it.id }) { book ->
                BookTableRow(
                    book = book,
                    columns = columns,
                    showEdition = groupEditionId != null && book.edition != null && book.edition.id != groupEditionId,
                    onClick = { onBookClick(book) },
                    bookMenu = bookMenu
                )
                HorizontalDivider(color = OratureColors.CardBorder)
            }
            if (hiddenCount > 0) {
                item { HiddenBooks(hiddenCount, onRemoveFilters) }
            }
        }
        OratureVerticalScrollbar(listState = listState, modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

/** Widths of the fixed columns; null drops that column. Book Name takes the rest. */
private data class Columns(val code: Dp?, val anthology: Dp?, val progress: Dp)

@Composable
private fun HeaderRow(
    columns: Columns,
    sortColumn: BookSortColumn?,
    ascending: Boolean,
    onSort: (BookSortColumn) -> Unit,
    anthology: Anthology?,
    onAnthologyChange: (Anthology?) -> Unit
) {
    fun up(column: BookSortColumn) = ascending.takeIf { sortColumn == column }
    Row(modifier = Modifier.fillMaxWidth().background(OratureColors.Background)) {
        OratureTableHeaderCell(stringResource(Res.string.bookName), Modifier.weight(1f), Icons.Outlined.Book, up(BookSortColumn.NAME)) {
            onSort(BookSortColumn.NAME)
        }
        columns.code?.let {
            OratureTableHeaderCell(stringResource(Res.string.code), Modifier.width(it), arrowUp = up(BookSortColumn.CODE)) { onSort(BookSortColumn.CODE) }
        }
        columns.anthology?.let { width ->
            var open by remember { mutableStateOf(false) }
            Box(modifier = Modifier.width(width)) {
                val label = stringResource(Res.string.anthology)
                OratureTableHeaderCell(
                    if (anthology == null) label else stringResource(Res.string.labelWithCount, label, 1),
                    Modifier.fillMaxWidth()
                ) { open = true }
                OratureMenu(expanded = open, onDismiss = { open = false }) {
                    fun choose(value: Anthology?) { onAnthologyChange(value); open = false }
                    ChoiceRow(anthology == null, checkbox = false, stringResource(Res.string.all)) { choose(null) }
                    ChoiceRow(anthology == Anthology.OLD_TESTAMENT, checkbox = false, stringResource(Res.string.oldTestament)) {
                        choose(Anthology.OLD_TESTAMENT)
                    }
                    ChoiceRow(anthology == Anthology.NEW_TESTAMENT, checkbox = false, stringResource(Res.string.newTestament)) {
                        choose(Anthology.NEW_TESTAMENT)
                    }
                }
            }
        }
        OratureTableHeaderCell(stringResource(Res.string.progress), Modifier.width(columns.progress), arrowUp = up(BookSortColumn.PROGRESS)) {
            onSort(BookSortColumn.PROGRESS)
        }
        Box(modifier = Modifier.width(88.dp)) // over the rows' "⋮"
    }
}

/**
 * A column header of the wide layout's tables: label and sort arrow, optional icon first. [arrowUp] is
 * null for a column the rows aren't sorted by: its arrow stays grey, only saying the column sorts.
 */
@Composable
internal fun OratureTableHeaderCell(
    label: String,
    modifier: Modifier,
    icon: ImageVector? = null,
    arrowUp: Boolean? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .clickable(role = Role.Button, onClick = onClick)
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon?.let { Icon(it, contentDescription = null, tint = OratureColors.RegularText80) }
        Text(
            label, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, color = OratureColors.RegularText80,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
        )
        Icon(
            if (arrowUp == true) Icons.Rounded.ArrowDropUp else Icons.Rounded.ArrowDropDown,
            contentDescription = null,
            tint = if (arrowUp == null) OratureColors.TextTertiary else OratureColors.Primary
        )
    }
}

@Composable
private fun BookTableRow(
    book: OratureBookUiModel,
    columns: Columns,
    showEdition: Boolean,
    onClick: () -> Unit,
    bookMenu: @Composable (book: OratureBookUiModel, expanded: Boolean, onDismiss: () -> Unit) -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().height(88.dp).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(16.dp), verticalArrangement = Arrangement.Center) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    book.title, fontSize = 20.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold,
                    color = OratureColors.RegularText, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (book.hasSourceAudio) {
                    Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, tint = OratureColors.RegularText, modifier = Modifier.size(20.dp))
                }
            }
            if (showEdition && book.edition != null) {
                Text(
                    sourceEditionText(book.edition), style = MaterialTheme.typography.bodySmall, color = OratureColors.NoteText,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
        columns.code?.let { OratureTableCell(book.slug, it) }
        columns.anthology?.let { OratureTableCell(anthologyLabel(book.anthology), it) }
        Box(modifier = Modifier.width(columns.progress).padding(16.dp)) {
            BookProgress(book.progress, Modifier.fillMaxWidth().height(8.dp))
        }
        Box(modifier = Modifier.width(88.dp), contentAlignment = Alignment.Center) {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(Res.string.options), tint = OratureColors.RegularText)
            }
            bookMenu(book, menuOpen) { menuOpen = false }
        }
    }
}

@Composable
private fun OratureTableCell(text: String, width: Dp) = OratureTableCell(text, Modifier.width(width))

/** A plain cell of the wide layout's tables; [strong] for the row's name. */
@Composable
internal fun OratureTableCell(text: String, modifier: Modifier, strong: Boolean = false) {
    Text(
        text, fontSize = 20.sp, lineHeight = if (strong) 32.sp else 24.sp,
        fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Medium,
        color = if (strong) OratureColors.RegularText else OratureColors.RegularText80,
        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier.padding(16.dp)
    )
}

/** "40 Books Hidden" over "Remove some filters to see more books.", the first part a link. */
@Composable
private fun HiddenBooks(count: Int, onRemoveFilters: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            pluralStringResource(Res.plurals.booksHidden, count, count),
            fontSize = 20.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, color = OratureColors.RegularText80
        )
        val link = stringResource(Res.string.removeSomeFilters)
        val sentence = stringResource(Res.string.toSeeMoreBooks, link)
        // The link is the "%1$s" of the sentence; a translation without it gets the link after it.
        val start = sentence.indexOf(link).takeIf { it >= 0 } ?: sentence.length
        val end = if (start < sentence.length) start + link.length else start
        Text(
            buildAnnotatedString {
                append(sentence.substring(0, start))
                if (start == sentence.length) append(" ")
                withLink(
                    LinkAnnotation.Clickable(
                        tag = "removeFilters",
                        styles = TextLinkStyles(SpanStyle(color = OratureColors.Primary, textDecoration = TextDecoration.Underline)),
                        linkInteractionListener = { onRemoveFilters() }
                    )
                ) { append(link) }
                append(sentence.substring(end))
            },
            fontSize = 20.sp, lineHeight = 32.sp, color = OratureColors.RegularText80, textAlign = TextAlign.Center
        )
    }
}
