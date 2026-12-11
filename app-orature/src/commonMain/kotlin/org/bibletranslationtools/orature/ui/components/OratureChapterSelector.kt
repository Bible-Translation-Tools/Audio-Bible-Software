package org.bibletranslationtools.orature.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.earlierVerses
import org.bibletranslationtools.orature.resources.next
import org.bibletranslationtools.orature.resources.ofTotal
import org.bibletranslationtools.orature.resources.previous
import org.bibletranslationtools.orature.ui.OratureColors
import org.bibletranslationtools.orature.ui.viewmodels.OratureChapterGridItem
import org.jetbrains.compose.resources.stringResource

private const val GRID_COLUMNS = 6

/**
 * Orature's chapter selector (Figma: Narration / Header, second row): previous, a "Chapter 1 of 50"
 * pill, next. The pill opens the chapter grid as a sheet. With [fill] the pill takes the width
 * left between the two buttons; without, it is as wide as its text.
 */
@Composable
fun OratureChapterSelector(
    chapterTitle: String,
    hasPrevious: Boolean,
    hasNext: Boolean,
    chapters: List<OratureChapterGridItem>,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSelectChapter: (Int) -> Unit,
    modifier: Modifier = Modifier,
    fill: Boolean = false,
    /** Heading of the chapter grid (the book), or blank for none. */
    gridTitle: String = ""
) {
    var gridOpen by remember { mutableStateOf(false) }
    val pillShape = RoundedCornerShape(16.dp)

    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OratureIconButton(
            Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(Res.string.previous), onPrevious,
            enabled = hasPrevious
        )
        Row(
            modifier = Modifier
                .then(if (fill) Modifier.weight(1f) else Modifier)
                .height(48.dp)
                .clip(pillShape)
                .background(OratureColors.Foreground)
                .border(1.dp, OratureColors.ControlBorder, pillShape)
                .clickable(enabled = chapters.isNotEmpty(), role = Role.Button) { gridOpen = true }
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = if (fill) Modifier.weight(1f) else Modifier,
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.Description, contentDescription = null, tint = OratureColors.RegularText)
                Text(
                    chapterTitle, fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold,
                    color = OratureColors.RegularText, maxLines = 1
                )
                Text(
                    stringResource(Res.string.ofTotal, chapters.size), fontSize = 16.sp, lineHeight = 24.sp,
                    color = OratureColors.RegularText, maxLines = 1
                )
            }
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = OratureColors.RegularText)
        }
        OratureIconButton(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(Res.string.next), onNext,
            enabled = hasNext
        )
    }

    if (gridOpen) {
        OratureSheet(onDismiss = { gridOpen = false }) {
            if (gridTitle.isNotBlank()) {
                Text(
                    gridTitle, fontSize = 24.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold,
                    color = OratureColors.RegularText, modifier = Modifier.padding(bottom = 16.dp)
                )
            }
            ChapterGrid(
                chapters = chapters,
                onSelect = {
                    gridOpen = false
                    onSelectChapter(it)
                }
            )
        }
    }
}

/** Figma: Chapter-Navigation-Bottom-Sheet — six chapters to a row. */
@Composable
private fun ChapterGrid(chapters: List<OratureChapterGridItem>, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        chapters.chunked(GRID_COLUMNS).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { item -> ChapterCell(item, onSelect, Modifier.weight(1f)) }
                // Pad the final row so its cells keep the same width.
                repeat(GRID_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ChapterCell(item: OratureChapterGridItem, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(4.dp)
    val background = if (item.selected) OratureColors.PrimaryLight else OratureColors.Foreground
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(shape)
            .background(background)
            .border(1.dp, if (item.selected) OratureColors.Primary else OratureColors.SurfaceTertiary, shape)
            .clickable(role = Role.Button) { onSelect(item.sort) },
        contentAlignment = Alignment.Center
    ) {
        Text(item.title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = OratureColors.RegularText)
        // Keeps an earlier source edition's verses (held back on an upgrade, O1-Q2).
        if (item.heldBack) {
            Icon(
                Icons.Filled.History,
                contentDescription = stringResource(Res.string.earlierVerses),
                tint = OratureColors.Primary,
                modifier = Modifier.align(Alignment.TopStart).padding(2.dp).size(12.dp).background(background, CircleShape)
            )
        }
        if (item.completed) {
            Icon(
                Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = OratureColors.Primary,
                modifier = Modifier.align(Alignment.TopEnd).padding(2.dp).size(12.dp).background(background, CircleShape)
            )
        }
    }
}
