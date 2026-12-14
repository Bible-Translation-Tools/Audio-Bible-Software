package org.bibletranslationtools.orature.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowRight
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.booksStarted
import org.bibletranslationtools.orature.resources.chooseLanguage
import org.bibletranslationtools.orature.resources.dialect
import org.bibletranslationtools.orature.resources.edition
import org.bibletranslationtools.orature.resources.editionUpdateAvailable
import org.bibletranslationtools.orature.resources.info
import org.bibletranslationtools.orature.resources.languageWithCode
import org.bibletranslationtools.orature.resources.mixedEditions
import org.bibletranslationtools.orature.resources.narration
import org.bibletranslationtools.orature.resources.newProject
import org.bibletranslationtools.orature.resources.projectCardSubtitle
import org.bibletranslationtools.orature.resources.projectOfMode
import org.bibletranslationtools.orature.resources.resource
import org.bibletranslationtools.orature.resources.source
import org.bibletranslationtools.orature.resources.sourceLanguage
import org.bibletranslationtools.orature.resources.target
import org.bibletranslationtools.orature.resources.targetLanguage
import org.bibletranslationtools.orature.resources.translation
import org.bibletranslationtools.orature.ui.OratureColors
import org.bibletranslationtools.orature.ui.viewmodels.OratureGroupEdition
import org.bibletranslationtools.orature.ui.viewmodels.OratureProjectGroupUiModel
import org.bibletranslationtools.orature.ui.viewmodels.WizardStep
import org.bibletranslationtools.orature.ui.viewmodels.WizardUiState
import org.bibletranslationtools.otter.common.data.primitives.Language
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import org.jetbrains.compose.resources.stringResource

private val CardShape = RoundedCornerShape(12.dp)

/** Localized label for a [ProjectMode], mirroring the JVM app's `messages[mode.titleKey]`. */
@Composable
fun projectModeLabel(mode: ProjectMode): String = when (mode) {
    ProjectMode.TRANSLATION -> stringResource(Res.string.translation)
    ProjectMode.NARRATION -> stringResource(Res.string.narration)
    ProjectMode.DIALECT -> stringResource(Res.string.dialect)
}

@Composable
private fun OratureProjectGroupUiModel.title() = "${resourceSlug.uppercase()} ${projectModeLabel(mode)}"

/** The source's full name ("Unlocked Literal Bible"); its slug when the source has no container. */
private fun OratureProjectGroupUiModel.resourceName() = edition?.main?.title ?: resourceSlug.uppercase()

/**
 * A project-GROUP card (Figma: Projects / Body-Project): "{resourceSlug} {mode}" with an info
 * button, "{mode} • {resource}", the source and target languages, and how far the project's books
 * are recorded. The selected project has a brand border.
 */
@Composable
fun OratureProjectGroupCard(
    group: OratureProjectGroupUiModel,
    isSelected: Boolean,
    onClick: () -> Unit,
    onInfoClick: () -> Unit,
    onUpdateEdition: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val borderColor = if (isSelected) OratureColors.Primary else OratureColors.SurfaceTertiary

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .clickable(onClick = onClick)
            .background(OratureColors.Foreground)
            .border(BorderStroke(2.dp, borderColor), CardShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = group.title(),
                    fontSize = 24.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = OratureColors.RegularText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = stringResource(Res.string.info),
                    tint = OratureColors.RegularText,
                    modifier = Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onInfoClick)
                )
            }
            Text(
                text = stringResource(Res.string.projectCardSubtitle, projectModeLabel(group.mode), group.resourceName()),
                fontSize = 16.sp,
                lineHeight = 32.sp,
                color = OratureColors.RegularText80
            )
            // Not in the Figma card: shown only when there is something to act on or to explain.
            group.edition?.takeIf { it.mixed || it.updateAvailable }?.let { EditionLine(it, onUpdateEdition) }
        }

        Row(
            modifier = Modifier.fillMaxWidth().background(OratureColors.CardInset, CardShape).padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            LanguageBlock(
                stringResource(Res.string.source), group.sourceLanguageName, Icons.Filled.Hearing,
                Modifier.weight(1f, fill = false)
            )
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                tint = OratureColors.RegularText80,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
            LanguageBlock(
                stringResource(Res.string.target), group.targetLanguageName, Icons.Rounded.RecordVoiceOver,
                Modifier.weight(1f, fill = false)
            )
        }

        val progress = group.books.map { it.progress }.average().takeUnless { it.isNaN() } ?: 0.0
        LinearProgressIndicator(
            progress = { progress.toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(percent = 50)),
            color = OratureColors.Primary,
            trackColor = OratureColors.PrimaryLight,
            strokeCap = StrokeCap.Butt,
            gapSize = 0.dp,
            drawStopIndicator = {}
        )
    }
}

/**
 * A project-group card in the desktop design (Figma desktop: Project Card): "{resourceSlug} {mode}"
 * with an info button, then the source and target language codes. The selected one has a brand
 * border and spells out Source Language and Target Language instead.
 */
@Composable
fun OratureProjectGroupTile(
    group: OratureProjectGroupUiModel,
    isSelected: Boolean,
    onClick: () -> Unit,
    onInfoClick: () -> Unit,
    onUpdateEdition: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    // A narration's source is the text; the other modes hear the source audio.
    val sourceIcon = if (group.mode == ProjectMode.NARRATION) Icons.Outlined.Description else Icons.Filled.Hearing
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(TileShape)
            .clickable(onClick = onClick)
            .background(OratureColors.Foreground)
            .border(
                if (isSelected) BorderStroke(2.dp, OratureColors.Primary) else BorderStroke(1.dp, OratureColors.CardBorder),
                TileShape
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = group.title(),
                    fontSize = 20.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isSelected) OratureColors.RegularText else OratureColors.RegularText80,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = stringResource(Res.string.info),
                    tint = OratureColors.RegularText80,
                    modifier = Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onInfoClick)
                )
            }
            group.edition?.takeIf { it.mixed || it.updateAvailable }?.let { EditionLine(it, onUpdateEdition) }
        }
        if (isSelected) {
            TileLanguage(stringResource(Res.string.sourceLanguage), group.sourceLanguageName, sourceIcon)
            HorizontalDivider(color = OratureColors.CardBorder)
            TileLanguage(stringResource(Res.string.targetLanguage), group.targetLanguageName, Icons.Rounded.RecordVoiceOver)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TileCode(group.key.sourceLanguageSlug, sourceIcon, Modifier.weight(1f))
                Icon(Icons.Rounded.KeyboardDoubleArrowRight, contentDescription = null, tint = OratureColors.RegularText80)
                TileCode(group.key.targetLanguageSlug, Icons.Rounded.RecordVoiceOver, Modifier.weight(1f), alignEnd = true)
            }
        }
    }
}

private val TileShape = RoundedCornerShape(16.dp)

/**
 * The project the new-project wizard is making, as a selected desktop card (Figma desktop: New
 * Project): its mode once chosen, and each language as it is picked. The language being picked
 * says "Choose a Language"; one not reached yet a dash.
 */
@Composable
fun OratureWizardProjectTile(state: WizardUiState, modifier: Modifier = Modifier) {
    val sourceIcon = if (state.mode == ProjectMode.NARRATION) Icons.Outlined.Description else Icons.Filled.Hearing
    val choose = stringResource(Res.string.chooseLanguage)
    fun name(language: Language?, picking: Boolean) = language?.name ?: if (picking) choose else "—"
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(TileShape)
            .background(OratureColors.Foreground)
            .border(BorderStroke(2.dp, OratureColors.Primary), TileShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = state.mode?.let { projectModeLabel(it) } ?: stringResource(Res.string.newProject),
            fontSize = 20.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.SemiBold,
            color = OratureColors.RegularText
        )
        TileLanguage(
            stringResource(Res.string.sourceLanguage),
            name(state.selectedSourceLanguage, state.step == WizardStep.SELECT_SOURCE_LANGUAGE),
            sourceIcon
        )
        HorizontalDivider(color = OratureColors.CardBorder)
        TileLanguage(
            stringResource(Res.string.targetLanguage),
            name(state.selectedTargetLanguage, state.step == WizardStep.SELECT_TARGET_LANGUAGE),
            Icons.Rounded.RecordVoiceOver
        )
    }
}

@Composable
private fun TileCode(code: String, icon: ImageVector, modifier: Modifier, alignEnd: Boolean = false) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp, if (alignEnd) Alignment.End else Alignment.Start),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = OratureColors.RegularText80)
        Text(code, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, color = OratureColors.RegularText80, maxLines = 1)
    }
}

@Composable
private fun TileLanguage(label: String, languageName: String, icon: ImageVector) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, color = OratureColors.RegularText80)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = OratureColors.RegularText)
            Text(
                languageName, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium,
                color = OratureColors.RegularText, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LanguageBlock(label: String, languageName: String, icon: ImageVector, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(label, fontSize = 14.sp, lineHeight = 28.sp, color = OratureColors.RegularText80)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = OratureColors.RegularText, modifier = Modifier.size(20.dp))
            Text(
                text = languageName,
                fontSize = 20.sp,
                fontWeight = FontWeight.Medium,
                color = OratureColors.RegularText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * The source edition the project's books are on, or "Mixed editions", and "Update available"
 * when a newer edition is installed; tapping it opens the edition change (O1-Q2).
 */
@Composable
private fun EditionLine(edition: OratureGroupEdition, onUpdateEdition: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = if (edition.mixed) stringResource(Res.string.mixedEditions) else sourceEditionText(edition.main, edition.mainCode),
            fontSize = 13.sp,
            color = OratureColors.NoteText,
            modifier = Modifier.weight(1f)
        )
        if (edition.updateAvailable) {
            Text(
                text = stringResource(Res.string.editionUpdateAvailable),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = OratureColors.Primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClick = onUpdateEdition)
                    .background(OratureColors.PrimaryLight)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

/**
 * What a project is (Figma: Project-Page / Info-Bottom-Sheet): its languages, source and how many
 * of its books have recordings.
 */
@Composable
fun OratureProjectInfoSheet(group: OratureProjectGroupUiModel, onDismiss: () -> Unit) {
    OratureSheet(onDismiss = onDismiss) {
        Text(
            text = group.title(),
            fontSize = 24.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.SemiBold,
            color = OratureColors.RegularText
        )
        Text(
            text = stringResource(Res.string.projectOfMode, projectModeLabel(group.mode)),
            fontSize = 16.sp,
            lineHeight = 32.sp,
            color = OratureColors.RegularText80,
            modifier = Modifier.padding(bottom = 24.dp)
        )
        InfoRow(
            stringResource(Res.string.sourceLanguage),
            stringResource(Res.string.languageWithCode, group.sourceLanguageName, group.key.sourceLanguageSlug)
        )
        InfoRow(
            stringResource(Res.string.targetLanguage),
            stringResource(Res.string.languageWithCode, group.targetLanguageName, group.key.targetLanguageSlug)
        )
        InfoRow(stringResource(Res.string.resource), group.resourceName())
        group.edition?.let {
            InfoRow(
                stringResource(Res.string.edition),
                if (it.mixed) stringResource(Res.string.mixedEditions) else sourceEditionText(it.main, it.mainCode)
            )
        }
        InfoRow(
            stringResource(Res.string.booksStarted),
            group.books.count { it.progress > 0.0 }.toString(),
            divider = false
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String, divider: Boolean = true) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(label, fontSize = 20.sp, lineHeight = 40.sp, color = OratureColors.RegularText80)
        Text(
            text = value,
            fontSize = 20.sp,
            lineHeight = 40.sp,
            color = OratureColors.RegularText,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
    if (divider) HorizontalDivider(color = OratureColors.SurfaceTertiary, modifier = Modifier.padding(bottom = 12.dp))
}
