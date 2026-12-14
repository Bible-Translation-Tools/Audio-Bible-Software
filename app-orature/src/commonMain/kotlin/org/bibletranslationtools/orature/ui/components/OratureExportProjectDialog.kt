package org.bibletranslationtools.orature.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Publish
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.vinceglb.filekit.dialogs.compose.rememberFileSaverLauncher
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.backup
import org.bibletranslationtools.orature.resources.bookNameExportTitle
import org.bibletranslationtools.orature.resources.chapter
import org.bibletranslationtools.orature.resources.estimatedFileSize
import org.bibletranslationtools.orature.resources.exportMixedEditionsWarning
import org.bibletranslationtools.orature.resources.exportProject
import org.bibletranslationtools.orature.resources.listen
import org.bibletranslationtools.orature.resources.progress
import org.bibletranslationtools.orature.resources.publish
import org.bibletranslationtools.orature.resources.sourceAudio
import org.bibletranslationtools.orature.ui.OratureColors
import org.bibletranslationtools.orature.ui.viewmodels.OratureExportChapter
import org.bibletranslationtools.orature.ui.viewmodels.OratureExportProjectViewModel
import org.bibletranslationtools.orature.ui.viewmodels.OratureExportUiState
import org.bibletranslationtools.otter.common.domain.project.exporter.ExportType
import org.jetbrains.compose.resources.stringResource
import java.io.File

/**
 * The project-export modal (JVM: `ExportProjectDialog`). A two-pane dialog: a left rail of
 * export-type cards (Backup / Source Audio / Listen / Publish) and a right chapter table (select-all
 * + per-chapter progress), with a footer showing the estimated size and an Export button. Backup
 * includes any chapter with audio; the other types only fully-complete chapters.
 *
 * (The JVM's 5th type, Burrito Wrapper, is intentionally omitted — its exporter isn't in :shared.)
 */
@Composable
fun OratureExportProjectDialog(
    workbookDescriptorId: Int,
    onDismiss: () -> Unit,
    onFinished: (success: Boolean, location: File?) -> Unit
) {
    val vm = viewModel(key = "export-$workbookDescriptorId") { OratureExportProjectViewModel(workbookDescriptorId) }
    val state by vm.uiState.collectAsState()

    val saver = rememberFileSaverLauncher { file -> file?.let(vm::export) }

    LaunchedEffect(state.done, state.error) {
        if (state.done) onFinished(true, vm.exportedLocation())
        else if (state.error != null) onFinished(false, null)
    }

    OratureExportProjectContent(
        state = state,
        onDismiss = onDismiss,
        onSelectType = vm::selectType,
        onToggleChapter = vm::toggleChapter,
        onToggleAll = vm::toggleAll,
        onExport = {
            vm.acknowledgeError()
            saver.launch(vm.suggestedExportName(), vm.exportExtension())
        }
    )
}

/** The export dialog for [state]; [onExport] asks where to save and exports there. */
@Composable
fun OratureExportProjectContent(
    state: OratureExportUiState,
    onDismiss: () -> Unit,
    onSelectType: (ExportType) -> Unit,
    onToggleChapter: (Int) -> Unit,
    onToggleAll: (Boolean) -> Unit,
    onExport: () -> Unit
) {
    val exporting = state.progress != null
    // Figma desktop: Custom Export, up to 970dp wide; on a phone it fills the width.
    Dialog(onDismissRequest = { if (!exporting) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.padding(16.dp).widthIn(max = 970.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column {
                OratureDialogHeader(stringResource(Res.string.bookNameExportTitle, state.bookTitle), onDismiss, closeEnabled = !exporting)

                if (state.isLoading) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(48.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(color = OratureColors.Primary)
                    }
                } else {
                    // ---- Body: the export kinds and the chapter table ----
                    val compact = isMobileLayout()
                    val kinds: @Composable () -> Unit = {
                        val kindNames = listOf(
                            ExportType.SOURCE_AUDIO to Res.string.sourceAudio,
                            ExportType.BACKUP to Res.string.backup,
                            ExportType.LISTEN to Res.string.listen,
                            ExportType.PUBLISH to Res.string.publish
                        )
                        for ((type, name) in kindNames) {
                            ExportTypeCard(stringResource(name), state.selectedType == type, dense = compact) { onSelectType(type) }
                        }
                    }
                    // Both arrangements give way on a short screen, so the footer stays in reach.
                    if (compact) {
                        // A phone has no room for them side by side: the kinds go above the chapters.
                        Column(modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) {
                            kinds()
                            HorizontalDivider(color = OratureColors.CardBorder)
                            ChapterTable(
                                chapters = state.chapters,
                                rowHeight = 56.dp,
                                progressWidth = 120.dp,
                                onToggleChapter = onToggleChapter,
                                onToggleAll = onToggleAll,
                                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 280.dp)
                            )
                        }
                    } else {
                        Row(modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 540.dp)) {
                            Column(modifier = Modifier.width(240.dp).fillMaxHeight().verticalScroll(rememberScrollState())) { kinds() }
                            VerticalDivider(color = OratureColors.CardBorder)
                            ChapterTable(
                                chapters = state.chapters,
                                rowHeight = 88.dp,
                                progressWidth = 213.dp,
                                onToggleChapter = onToggleChapter,
                                onToggleAll = onToggleAll,
                                modifier = Modifier.weight(1f).fillMaxHeight()
                            )
                        }
                    }
                    HorizontalDivider(color = OratureColors.CardBorder)

                    // ---- Footer (estimated size + Export) ----
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                        // A13's fallback: allowed, with a warning.
                        if (state.mixedEditionChapters.isNotEmpty()) {
                            Text(
                                stringResource(Res.string.exportMixedEditionsWarning, localizedList(state.mixedEditionChapters.map { it.toString() })),
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }
                        if (exporting) {
                            BookProgress(state.progress?.toDouble() ?: 0.0, Modifier.fillMaxWidth().height(8.dp))
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Text(
                                    stringResource(Res.string.estimatedFileSize, formatSize(state.estimatedSizeBytes)),
                                    fontSize = 16.sp,
                                    lineHeight = 24.sp,
                                    color = OratureColors.TextTertiary,
                                    modifier = Modifier.weight(1f)
                                )
                                NarrationButton(
                                    stringResource(Res.string.exportProject),
                                    Icons.Rounded.Publish,
                                    NarrationButtonStyle.PRIMARY,
                                    onClick = onExport,
                                    enabled = state.chapters.any { it.selected },
                                    horizontalPadding = 16.dp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * An export kind (Figma desktop: Custom Export): the name and a radio mark at the end; the chosen
 * one on the brand tint, in brand. [dense] narrows its padding for the phone layout.
 */
@Composable
private fun ExportTypeCard(label: String, selected: Boolean, dense: Boolean = false, onSelect: () -> Unit) {
    val color = if (selected) OratureColors.Primary else OratureColors.RegularText80
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .background(if (selected) OratureColors.PrimaryLight else MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp, vertical = if (dense) 8.dp else 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, color = color, modifier = Modifier.weight(1f))
        Icon(if (selected) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked, contentDescription = null, tint = color)
    }
}

/**
 * The chapter table (Figma desktop: Custom Export): a header with select-all, Chapter and Progress,
 * then a row per chapter with its checkbox, number and progress. Chapters the kind can't export are
 * dimmed and can't be ticked.
 */
@Composable
private fun ChapterTable(
    chapters: List<OratureExportChapter>,
    rowHeight: Dp,
    progressWidth: Dp,
    onToggleChapter: (Int) -> Unit,
    onToggleAll: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val checkboxColors = CheckboxDefaults.colors(checkedColor = OratureColors.Primary, uncheckedColor = OratureColors.RegularText80)
    Column(modifier = modifier) {
        val selectable = chapters.filter { it.selectable }
        val allSelected = selectable.isNotEmpty() && selectable.all { it.selected }
        Row(
            modifier = Modifier.fillMaxWidth().background(OratureColors.Background).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.width(72.dp), contentAlignment = Alignment.Center) {
                Checkbox(checked = allSelected, onCheckedChange = { onToggleAll(it) }, enabled = selectable.isNotEmpty(), colors = checkboxColors)
            }
            HeaderLabel(stringResource(Res.string.chapter), Modifier.weight(1f))
            HeaderLabel(stringResource(Res.string.progress), Modifier.width(progressWidth))
        }
        Column(modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
            for (ch in chapters) {
                Row(modifier = Modifier.fillMaxWidth().height(rowHeight), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.width(72.dp), contentAlignment = Alignment.Center) {
                        Checkbox(checked = ch.selected, onCheckedChange = { onToggleChapter(ch.sort) }, enabled = ch.selectable, colors = checkboxColors)
                    }
                    Text(
                        "${ch.sort}",
                        fontSize = 20.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (ch.selectable) OratureColors.RegularText else OratureColors.Disabled,
                        modifier = Modifier.weight(1f).padding(horizontal = 16.dp)
                    )
                    BookProgress(ch.progress, Modifier.width(progressWidth).padding(horizontal = 16.dp).height(8.dp))
                }
                HorizontalDivider(color = OratureColors.CardBorder)
            }
        }
    }
}

@Composable
private fun HeaderLabel(text: String, modifier: Modifier) {
    Text(
        text, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, color = OratureColors.RegularText80,
        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier.padding(horizontal = 16.dp, vertical = 12.dp)
    )
}

/**
 * The megabyte COUNT only — the unit belongs to the `estimatedFileSize` string, which is where a
 * translator can localize it (ru "МБ", fr "Mo"). This used to append " MB" itself while the
 * template appended it too, so the dialog read "Estimated File Size: 8 MB MB".
 */
private fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "0"
    val mb = bytes.toDouble() / (1024 * 1024)
    return if (mb < 1) "< 1" else "${mb.toLong()}"
}
