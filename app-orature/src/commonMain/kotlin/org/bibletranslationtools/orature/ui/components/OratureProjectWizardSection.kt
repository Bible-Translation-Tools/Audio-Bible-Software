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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.anglicized
import org.bibletranslationtools.orature.resources.code
import org.bibletranslationtools.orature.resources.dialect
import org.bibletranslationtools.orature.resources.dialectDesc
import org.bibletranslationtools.orature.resources.gateway
import org.bibletranslationtools.orature.resources.goBack
import org.bibletranslationtools.orature.resources.language
import org.bibletranslationtools.orature.resources.narration
import org.bibletranslationtools.orature.resources.narrationDesc
import org.bibletranslationtools.orature.resources.newestEdition
import org.bibletranslationtools.orature.resources.no
import org.bibletranslationtools.orature.resources.olderEdition
import org.bibletranslationtools.orature.resources.oralTranslation
import org.bibletranslationtools.orature.resources.oralTranslationDesc
import org.bibletranslationtools.orature.resources.resource
import org.bibletranslationtools.orature.resources.sameDateEdition
import org.bibletranslationtools.orature.resources.search
import org.bibletranslationtools.orature.resources.select
import org.bibletranslationtools.orature.resources.selectProjectTypeStep1
import org.bibletranslationtools.orature.resources.selectSourceEditionHint
import org.bibletranslationtools.orature.resources.selectSourceEditionStep
import org.bibletranslationtools.orature.resources.selectSourceLanguageStep2
import org.bibletranslationtools.orature.resources.selectSourceVersionStep4
import org.bibletranslationtools.orature.resources.selectTargetLanguageStep3
import org.bibletranslationtools.orature.resources.yes
import org.bibletranslationtools.orature.ui.OratureColors
import org.bibletranslationtools.orature.ui.viewmodels.OratureEditionOption
import org.bibletranslationtools.orature.ui.viewmodels.OratureResourceVersion
import org.bibletranslationtools.orature.ui.viewmodels.WizardStep
import org.bibletranslationtools.orature.ui.viewmodels.WizardUiState
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import org.bibletranslationtools.otter.common.domain.collections.EditionRelation
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Orature's project-creation wizard, docked in the home center pane in place of the book table
 * (Figma desktop: New Project; JVM `ProjectWizardSection`). Each step has a header (back, the step
 * title and, for the language steps, a search field) over a white card: the project types, or a
 * table to pick from. There is no mobile frame, so phones get the same look, the search under the
 * title and the narrow columns left out.
 */
@Composable
fun OratureProjectWizardSection(
    state: WizardUiState,
    onModeSelected: (ProjectMode) -> Unit,
    onBack: () -> Unit,
    onLanguageSelected: (Language) -> Unit,
    onResourceVersionSelected: (OratureResourceVersion) -> Unit,
    onSourceSearchQueryChange: (String) -> Unit,
    onEditionSelected: (OratureEditionOption) -> Unit = {},
    onTargetSearchQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize().background(OratureColors.Background)) {
        // Figma: 48dp sides at 1920; narrower windows keep more room for the table.
        val sides = if (maxWidth >= 1000.dp) 48.dp else 16.dp
        // Figma: the search takes up to 400dp at the end, the title the rest (at least half).
        val searchWidth = minOf(400.dp, (maxWidth - sides * 2) / 2)
        Column(
            modifier = Modifier.fillMaxSize().padding(start = sides, end = sides, top = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val card = Modifier.weight(1f).fillMaxWidth()
            when (state.step) {
                WizardStep.SELECT_TYPE -> {
                    WizardHeader(Res.string.selectProjectTypeStep1, onBack)
                    WizardCard(card) { ProjectTypes(onModeSelected) }
                }
                WizardStep.SELECT_SOURCE_LANGUAGE -> {
                    WizardHeader(Res.string.selectSourceLanguageStep2, onBack, searchWidth, state.sourceLanguageSearchQuery, onSourceSearchQueryChange)
                    WizardCard(card) { LanguageTable(state.visibleSourceLanguages, onLanguageSelected) }
                }
                WizardStep.SELECT_TARGET_LANGUAGE -> {
                    WizardHeader(Res.string.selectTargetLanguageStep3, onBack, searchWidth, state.targetLanguageSearchQuery, onTargetSearchQueryChange)
                    WizardCard(card) { LanguageTable(state.visibleTargetLanguages, onLanguageSelected) }
                }
                WizardStep.SELECT_VERSION -> {
                    WizardHeader(Res.string.selectSourceVersionStep4, onBack)
                    WizardCard(card) {
                        PickTable(
                            headers = listOf(stringResource(Res.string.resource), stringResource(Res.string.code)),
                            rows = state.resourceVersions,
                            key = { it.slug },
                            cells = { listOf(it.title, it.slug.uppercase()) },
                            onPick = onResourceVersionSelected
                        )
                    }
                }
                WizardStep.SELECT_EDITION -> {
                    WizardHeader(Res.string.selectSourceEditionStep, onBack)
                    Text(stringResource(Res.string.selectSourceEditionHint), fontSize = 16.sp, lineHeight = 24.sp, color = OratureColors.RegularText80)
                    WizardCard(card) {
                        val relations = mapOf(
                            EditionRelation.NEWER to stringResource(Res.string.newestEdition),
                            EditionRelation.OLDER to stringResource(Res.string.olderEdition),
                            EditionRelation.SAME_DATES to stringResource(Res.string.sameDateEdition)
                        )
                        PickTable(
                            headers = null,
                            rows = state.editionOptions,
                            key = { it.edition.id },
                            cells = { listOf(sourceEditionText(it.edition, it.code), relations.getValue(it.relation)) },
                            onPick = onEditionSelected
                        )
                    }
                }
            }
        }

        if (state.isLoading) {
            Box(
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = OratureColors.Primary)
            }
        }
    }
}

/** Figma desktop: back, "Pick a … (n of 4)", and the search field at the end (under it on a phone). */
@Composable
private fun WizardHeader(
    title: StringResource,
    onBack: () -> Unit,
    searchWidth: Dp = 0.dp,
    searchQuery: String? = null,
    onSearchQueryChange: ((String) -> Unit)? = null
) {
    val compact = isMobileLayout()
    val search: @Composable (Modifier) -> Unit = { fieldModifier ->
        if (searchQuery != null && onSearchQueryChange != null) {
            OratureSearchField(searchQuery, onSearchQueryChange, stringResource(Res.string.search), fieldModifier)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OratureIconButton(icon = Icons.AutoMirrored.Rounded.ArrowBack, label = stringResource(Res.string.goBack), onClick = onBack)
            Text(
                text = stringResource(title),
                fontSize = 20.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.SemiBold,
                color = OratureColors.RegularText,
                modifier = Modifier.weight(1f)
            )
            if (!compact) search(Modifier.width(searchWidth))
        }
        if (compact) search(Modifier.fillMaxWidth())
    }
}

private val CardShape = RoundedCornerShape(16.dp)

/** Figma desktop: the white, bordered card the wizard's steps sit in. */
@Composable
private fun WizardCard(modifier: Modifier, content: @Composable () -> Unit) {
    Box(
        modifier = modifier.clip(CardShape).background(OratureColors.Foreground).border(1.dp, OratureColors.CardBorder, CardShape)
    ) { content() }
}

/** Figma desktop: New Project / Start — each type with its description and Select. */
@Composable
private fun ProjectTypes(onModeSelected: (ProjectMode) -> Unit) {
    val types = listOf(
        Triple(ProjectMode.TRANSLATION, Res.string.oralTranslation, Res.string.oralTranslationDesc),
        Triple(ProjectMode.NARRATION, Res.string.narration, Res.string.narrationDesc),
        Triple(ProjectMode.DIALECT, Res.string.dialect, Res.string.dialectDesc)
    )
    val compact = isMobileLayout()
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        types.forEachIndexed { index, (mode, title, description) ->
            if (index > 0) HorizontalDivider(color = OratureColors.CardBorder, modifier = Modifier.padding(horizontal = 16.dp))
            val select = stringResource(Res.string.select)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = { onModeSelected(mode) })
                    .padding(horizontal = 16.dp, vertical = if (compact) 16.dp else 48.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Figma draws a placeholder image here; the type's icon stands in for it.
                Box(
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(OratureColors.PrimaryLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(projectModeIcon(mode), contentDescription = null, tint = OratureColors.Primary)
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(title), fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, color = OratureColors.Primary)
                    Text(stringResource(description), fontSize = 16.sp, lineHeight = 24.sp, color = OratureColors.RegularText80)
                }
                if (!compact) {
                    NarrationButton(select, Icons.AutoMirrored.Rounded.ArrowForward, NarrationButtonStyle.PRIMARY, { onModeSelected(mode) }, horizontalPadding = 16.dp)
                }
            }
        }
    }
}

/** The icon of a project mode: a narration reads text, the others hear the source; as on the project cards. */
internal fun projectModeIcon(mode: ProjectMode): ImageVector = when (mode) {
    ProjectMode.NARRATION -> Icons.Outlined.Description
    ProjectMode.TRANSLATION -> Icons.Filled.Hearing
    ProjectMode.DIALECT -> Icons.Rounded.RecordVoiceOver
}

private enum class LanguageColumn { NAME, ANGLICIZED, CODE, GATEWAY }

/**
 * A language table (Figma desktop: New Project / Source Language; JVM `languageTableView`):
 * Language, Anglicized, Code and Gateway. A header click sorts by it, again reverses, a third time
 * returns to the search's order. A narrow table drops Gateway, then Anglicized.
 */
@Composable
private fun LanguageTable(languages: List<Language>, onLanguageSelected: (Language) -> Unit) {
    var sortColumn by remember { mutableStateOf<LanguageColumn?>(null) }
    var ascending by remember { mutableStateOf(true) }
    val rows = remember(languages, sortColumn, ascending) {
        val sorted = when (sortColumn) {
            null -> languages
            LanguageColumn.NAME -> languages.sortedBy { it.name.lowercase() }
            LanguageColumn.ANGLICIZED -> languages.sortedBy { it.anglicizedName.lowercase() }
            LanguageColumn.CODE -> languages.sortedBy { it.slug }
            LanguageColumn.GATEWAY -> languages.sortedBy { it.isGateway }
        }
        if (sortColumn != null && !ascending) sorted.reversed() else sorted
    }
    fun sortBy(column: LanguageColumn) {
        when {
            sortColumn != column -> { sortColumn = column; ascending = true }
            ascending -> ascending = false
            else -> sortColumn = null
        }
    }
    val yes = stringResource(Res.string.yes)
    val no = stringResource(Res.string.no)
    BoxWithConstraints {
        val showAnglicized = maxWidth >= 560.dp
        val showGateway = maxWidth >= 720.dp
        val codeWidth = 120.dp
        val gatewayWidth = 160.dp
        val listState = rememberLazyListState()
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            stickyHeader {
                Row(modifier = Modifier.fillMaxWidth().background(OratureColors.Background)) {
                    fun up(column: LanguageColumn) = sortColumn == column && ascending
                    OratureTableHeaderCell(stringResource(Res.string.language), Modifier.weight(1f), arrowUp = up(LanguageColumn.NAME)) { sortBy(LanguageColumn.NAME) }
                    if (showAnglicized) {
                        OratureTableHeaderCell(stringResource(Res.string.anglicized), Modifier.weight(1f), arrowUp = up(LanguageColumn.ANGLICIZED)) {
                            sortBy(LanguageColumn.ANGLICIZED)
                        }
                    }
                    OratureTableHeaderCell(stringResource(Res.string.code), Modifier.width(codeWidth), arrowUp = up(LanguageColumn.CODE)) { sortBy(LanguageColumn.CODE) }
                    if (showGateway) {
                        OratureTableHeaderCell(stringResource(Res.string.gateway), Modifier.width(gatewayWidth), arrowUp = up(LanguageColumn.GATEWAY)) {
                            sortBy(LanguageColumn.GATEWAY)
                        }
                    }
                }
            }
            items(rows, key = { it.slug }) { lang ->
                Row(
                    modifier = Modifier.fillMaxWidth().height(82.dp).clickable { onLanguageSelected(lang) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OratureTableCell(lang.name, Modifier.weight(1f), strong = true)
                    if (showAnglicized) OratureTableCell(lang.anglicizedName, Modifier.weight(1f))
                    OratureTableCell(lang.slug, Modifier.width(codeWidth))
                    if (showGateway) OratureTableCell(if (lang.isGateway) yes else no, Modifier.width(gatewayWidth))
                }
                HorizontalDivider(color = OratureColors.CardBorder)
            }
        }
        OratureVerticalScrollbar(listState = listState, modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

/**
 * A table to pick one row from (Figma desktop: New Project / Translation Version): the first cell
 * strong and wide, the second at the end. [headers] null leaves the header row out.
 */
@Composable
private fun <T> PickTable(
    headers: List<String>?,
    rows: List<T>,
    key: (T) -> Any,
    cells: @Composable (T) -> List<String>,
    onPick: (T) -> Unit
) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        if (headers != null) {
            item {
                Row(modifier = Modifier.fillMaxWidth().background(OratureColors.Background)) {
                    headers.forEach { header ->
                        Text(
                            header, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, color = OratureColors.RegularText80,
                            modifier = Modifier.weight(1f).padding(16.dp)
                        )
                    }
                }
            }
        }
        items(rows, key = key) { row ->
            val values = cells(row)
            Row(
                modifier = Modifier.fillMaxWidth().height(82.dp).clickable { onPick(row) },
                verticalAlignment = Alignment.CenterVertically
            ) {
                values.forEachIndexed { index, value ->
                    OratureTableCell(value, Modifier.weight(1f), strong = index == 0)
                }
            }
            HorizontalDivider(color = OratureColors.CardBorder)
        }
    }
}
