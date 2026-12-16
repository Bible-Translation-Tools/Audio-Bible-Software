package org.bibletranslationtools.orature.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.History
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.earlierVerses
import org.bibletranslationtools.orature.ui.OratureColors
import org.bibletranslationtools.orature.ui.viewmodels.OratureChapterGridItem
import org.jetbrains.compose.resources.stringResource

private const val GRID_COLUMNS = 4

// JVM: `.btn { -fx-pref-height: 48px; }` — the prev/title/next segments all share this height.
private val CONTROL_HEIGHT = 48.dp
private val CONTROL_BORDER = 2.dp

/**
 * Orature's chapter selector (JVM: `ChapterSelector` + `ChapterSelectorPopup`/`ChapterGrid`): a
 * single connected segmented control — previous / title / next — where the title button opens a
 * 4-column grid popup of chapter numbers. The selected chapter is highlighted; completed chapters
 * show a check. The three segments are packed edge-to-edge with matching border color/width so
 * they read as one continuous pill (JVM: `chapter-selector__btn-prev/next` round only their outer
 * corners; `chapter-selector__title` borders only its top/bottom, letting the neighboring
 * segments' full borders form the shared seams).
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
    modifier: Modifier = Modifier
) {
    var gridOpen by remember { mutableStateOf(false) }
    val outerRadius = CONTROL_HEIGHT / 2

    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .height(CONTROL_HEIGHT)
                .widthIn(min = CONTROL_HEIGHT)
                .border(
                    CONTROL_BORDER,
                    OratureColors.SurfaceTertiary,
                    RoundedCornerShape(topStart = outerRadius, bottomStart = outerRadius)
                )
                .clickable(enabled = hasPrevious, onClick = onPrevious),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.ChevronLeft,
                contentDescription = null,
                tint = if (hasPrevious) OratureColors.RegularText else OratureColors.RegularText.copy(alpha = 0.3f),
                modifier = Modifier.size(28.dp)
            )
        }

        Box {
            // JVM: `.chapter-selector__title { -fx-border-width: 2 0 2 0; }` — top/bottom border
            // only, drawn directly (not `HorizontalDivider`, which defaults to filling the whole
            // row's width and would stretch this segment across the entire header).
            Row(
                modifier = Modifier
                    .height(CONTROL_HEIGHT)
                    .background(OratureColors.Foreground)
                    .drawBehind {
                        val strokeWidth = CONTROL_BORDER.toPx()
                        drawLine(
                            OratureColors.SurfaceTertiary,
                            Offset(0f, strokeWidth / 2),
                            Offset(size.width, strokeWidth / 2),
                            strokeWidth
                        )
                        drawLine(
                            OratureColors.SurfaceTertiary,
                            Offset(0f, size.height - strokeWidth / 2),
                            Offset(size.width, size.height - strokeWidth / 2),
                            strokeWidth
                        )
                    }
                    .clickable(enabled = chapters.isNotEmpty()) { gridOpen = true }
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    Icons.Filled.Description,
                    contentDescription = null,
                    tint = OratureColors.Primary,
                    modifier = Modifier.size(24.dp)
                )
                Text(text = chapterTitle, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = OratureColors.RegularText)
            }

            OratureMenu(
                expanded = gridOpen,
                onDismissRequest = { gridOpen = false },
                shadows = OratureShadowLevel2
            ) {
                ChapterGrid(
                    chapters = chapters,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                    onSelect = {
                        gridOpen = false
                        onSelectChapter(it)
                    }
                )
            }
        }

        Box(
            modifier = Modifier
                .height(CONTROL_HEIGHT)
                .widthIn(min = CONTROL_HEIGHT)
                .border(
                    CONTROL_BORDER,
                    OratureColors.SurfaceTertiary,
                    RoundedCornerShape(topEnd = outerRadius, bottomEnd = outerRadius)
                )
                .clickable(enabled = hasNext, onClick = onNext),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = if (hasNext) OratureColors.RegularText else OratureColors.RegularText.copy(alpha = 0.3f),
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

// Figma "Chapter Selector" (Orature 6281:8984): 4 columns of 96dp cells, no gaps.
private val CellWidth = 96.dp
private val CellShape = RoundedCornerShape(12.dp)

@Composable
private fun ChapterGrid(
    chapters: List<OratureChapterGridItem>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.padding(horizontal = 16.dp)) {
        chapters.chunked(GRID_COLUMNS).forEach { row ->
            Row { row.forEach { item -> ChapterCell(item, onSelect) } }
        }
    }
}

/**
 * One chapter: a 20sp number. The current chapter is outlined on a light brand fill, a hovered one
 * gets a light gray fill, and a completed one a check badge in its top-right corner.
 */
@Composable
private fun ChapterCell(
    item: OratureChapterGridItem,
    onSelect: (Int) -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val fill = when {
        item.selected -> Modifier
            .background(OratureColors.PrimaryLight, CellShape)
            .border(1.dp, OratureColors.Primary, CellShape)
        hovered -> Modifier.background(OratureColors.SurfaceSecondary, CellShape)
        else -> Modifier
    }

    Box(
        modifier = Modifier
            .width(CellWidth)
            .then(fill)
            .clip(CellShape)
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interaction, indication = null) { onSelect(item.sort) },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = item.title,
            color = if (item.selected) OratureColors.Primary else OratureColors.OnSurfaceSecondary,
            fontSize = 20.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(16.dp)
        )
        // Keeps an earlier source edition's verses (held back on an upgrade, O1-Q2). Not in the
        // Figma; mirrors the check badge in the other top corner.
        if (item.heldBack) {
            Icon(
                Icons.Filled.History,
                contentDescription = stringResource(Res.string.earlierVerses),
                tint = OratureColors.Primary,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp).size(24.dp)
            )
        }
        if (item.completed) {
            Icon(
                Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = OratureColors.Primary,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp)
            )
        }
    }
}
