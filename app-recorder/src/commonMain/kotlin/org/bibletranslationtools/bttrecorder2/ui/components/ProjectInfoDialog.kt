package org.bibletranslationtools.bttrecorder2.ui.components

import org.bibletranslationtools.shared.ui.BusyLock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.FileKitMode
import org.bibletranslationtools.shared.ui.platform.importPickerType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.bibletranslationtools.otter.common.data.workbook.WorkbookDescriptor
import org.bibletranslationtools.otter.common.domain.resourcecontainer.DescribeSourceEditions
import org.bibletranslationtools.otter.common.domain.resourcecontainer.SourceEditionSummary
import org.bibletranslationtools.shared.domain.SourceAudioImporter
import org.bibletranslationtools.shared.resources.Res
import org.bibletranslationtools.shared.resources.action_cancel
import org.bibletranslationtools.shared.resources.action_close
import org.bibletranslationtools.shared.resources.action_delete
import org.bibletranslationtools.shared.resources.action_dismiss
import org.bibletranslationtools.shared.resources.cd_back_up_project
import org.bibletranslationtools.shared.resources.cd_delete_project
import org.bibletranslationtools.shared.resources.cd_edit_label
import org.bibletranslationtools.shared.resources.info_delete_project_message
import org.bibletranslationtools.shared.resources.info_delete_project_title
import org.bibletranslationtools.shared.resources.info_dialog_title
import org.bibletranslationtools.shared.resources.info_import_none
import org.bibletranslationtools.shared.resources.info_import_partial
import org.bibletranslationtools.shared.resources.info_import_source_audio_title
import org.bibletranslationtools.shared.resources.info_import_success
import org.bibletranslationtools.shared.resources.info_importing_source_audio
import org.bibletranslationtools.shared.resources.info_row_mode
import org.bibletranslationtools.shared.resources.info_row_newer_edition
import org.bibletranslationtools.shared.resources.info_row_project
import org.bibletranslationtools.shared.resources.info_row_source_audio
import org.bibletranslationtools.shared.resources.info_row_source_audio_language
import org.bibletranslationtools.shared.resources.info_row_source_edition
import org.bibletranslationtools.shared.resources.info_row_target_language
import org.bibletranslationtools.shared.resources.info_row_translation_type
import org.bibletranslationtools.shared.resources.info_source_audio_available
import org.bibletranslationtools.shared.resources.info_source_audio_imported
import org.bibletranslationtools.shared.resources.info_source_audio_not_available
import org.bibletranslationtools.shared.resources.info_translation_type_regular
import org.bibletranslationtools.shared.resources.info_translation_type_udb
import org.bibletranslationtools.shared.resources.info_translation_type_ulb
import org.bibletranslationtools.shared.resources.info_value_unknown
import org.bibletranslationtools.shared.resources.value_name_with_code
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform.getKoin
import java.util.Locale

/**
 * Modal info dialog matching the original BTT-Recorder ProjectInfoDialog.
 *
 * Shows project metadata (book, target language, translation type, mode, source-audio info),
 * a delete action, and a pencil affordance on the Source Audio row that triggers the file
 * picker to import per-chapter source audio. The Source Audio Language pencil is preserved
 * for visual fidelity but inert until the language editor screen is ported. Export/share
 * buttons from the original dialog are deliberately omitted for now.
 */
@Composable
fun ProjectInfoDialog(
    workbook: WorkbookDescriptor,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onBackup: () -> Unit = {},
    isExportingThisWorkbook: Boolean = false,
    /** Opens the flow that moves the book to another installed edition of its source. */
    onChangeEdition: () -> Unit = {}
) {
    val importer = remember { getKoin().get<SourceAudioImporter>() }
    val busyLock = remember { getKoin().get<BusyLock>() }
    val scope = rememberCoroutineScope()

    var pendingDelete by remember { mutableStateOf(false) }
    // Recompute on each (re)open so freshly-imported files are reflected. The
    // result is also force-refreshed after a successful import below.
    var hasUserImportedAudio by remember(workbook.id) {
        mutableStateOf(importer.hasUserImportedSourceAudio(workbook))
    }
    var importStatus by remember { mutableStateOf<ImportStatus?>(null) }
    // Which source edition this book uses, and whether a newer one is installed.
    val sourceEdition by produceState<SourceEditionSummary?>(null, workbook.id) {
        val edition = workbook.sourceCollection.resourceContainer ?: return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching { getKoin().get<DescribeSourceEditions>().describe(edition) }.getOrNull()
        }
    }
    var isImporting by remember { mutableStateOf(false) }

    val picker = rememberFilePickerLauncher(
        type = importPickerType(SourceAudioImporter.pickerExtensions),
        mode = FileKitMode.Multiple(),
        title = stringResource(Res.string.info_import_source_audio_title)
    ) { selectedFiles: List<PlatformFile>? ->
        val files = selectedFiles.orEmpty()
        if (files.isEmpty()) return@rememberFilePickerLauncher
        isImporting = true
        // Held until the import ends: nothing outside this dialog can be used meanwhile, and the
        // dialog itself stays open (see its dismiss handling below).
        busyLock.acquire()
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    importer.importForWorkbook(workbook, files)
                }
                hasUserImportedAudio = importer.hasUserImportedSourceAudio(workbook)
                importStatus = ImportStatus.from(result)
            } finally {
                isImporting = false
            }
        }.invokeOnCompletion { busyLock.release() }
    }

    if (pendingDelete) {
        AlertDialog(
            onDismissRequest = { pendingDelete = false },
            title = { Text(stringResource(Res.string.info_delete_project_title)) },
            text = {
                Text(
                    stringResource(
                        Res.string.info_delete_project_message,
                        workbook.title,
                        workbook.targetLanguage.anglicizedName
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = false
                    onDelete()
                }) { Text(stringResource(Res.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = false }) { Text(stringResource(Res.string.action_cancel)) }
            }
        )
    }

    Dialog(
        // While source audio is imported the dialog can't be closed: not by back, Escape, a click
        // outside or its own buttons, so the import finishes before the user leaves.
        onDismissRequest = { if (!isImporting) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !isImporting,
            dismissOnClickOutside = !isImporting
        )
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 691.dp)
                .fillMaxWidth(0.92f)
                .heightIn(max = 600.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(28.dp)
            ) {
                // Title — "{Book} - {Language}"
                Text(
                    text = stringResource(
                        Res.string.info_dialog_title,
                        workbook.title,
                        workbook.targetLanguage.anglicizedName
                    ),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                // Scrollable info area
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    InfoRow(
                        label = stringResource(Res.string.info_row_project),
                        value = stringResource(Res.string.value_name_with_code, workbook.title, workbook.slug)
                    )

                    InfoRow(
                        label = stringResource(Res.string.info_row_target_language),
                        value = stringResource(
                            Res.string.value_name_with_code,
                            workbook.targetLanguage.anglicizedName,
                            workbook.targetLanguage.slug
                        )
                    )

                    InfoRow(
                        label = stringResource(Res.string.info_row_translation_type),
                        value = formatTranslationType(workbook.targetCollection.resourceContainer?.identifier)
                    )

                    sourceEdition?.let { summary ->
                        InfoRowWithEdit(
                            label = stringResource(Res.string.info_row_source_edition),
                            value = sourceEditionText(summary.edition, summary.distinguishingCode),
                            onEdit = onChangeEdition,
                            editEnabled = !isExportingThisWorkbook && !isImporting
                        )
                        summary.newerEdition?.let { newer ->
                            InfoRow(
                                label = stringResource(Res.string.info_row_newer_edition),
                                value = sourceEditionText(newer)
                            )
                        }
                    }

                    InfoRow(
                        label = stringResource(Res.string.info_row_mode),
                        value = workbook.mode.name.lowercase().replaceFirstChar { it.uppercase() }
                    )

                    InfoRowWithEdit(
                        label = stringResource(Res.string.info_row_source_audio_language),
                        value = formatSourceLanguage(workbook),
                        onEdit = { /* TODO: source-audio language editor not yet ported */ },
                        editEnabled = false
                    )

                    InfoRowWithEdit(
                        label = stringResource(Res.string.info_row_source_audio),
                        value = sourceAudioStatus(workbook, hasUserImportedAudio),
                        onEdit = { picker.launch() },
                        editEnabled = !isImporting
                    )

                    importStatus?.let { status ->
                        ImportStatusBanner(
                            status = status,
                            onDismiss = { importStatus = null }
                        )
                    }
                    if (isImporting) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(Res.string.info_importing_source_audio),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Action row — delete + backup on the left, close on the right.
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { pendingDelete = true },
                            enabled = !isExportingThisWorkbook && !isImporting
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = stringResource(Res.string.cd_delete_project),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        IconButton(
                            onClick = onBackup,
                            enabled = !isExportingThisWorkbook && !isImporting
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = stringResource(Res.string.cd_back_up_project),
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        TextButton(onClick = onDismiss, enabled = !isImporting) {
                            Text(
                                stringResource(Res.string.action_close),
                                style = MaterialTheme.typography.titleLarge,
                                // Dimmed like the other disabled buttons while an import runs.
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isImporting) 0.38f else 1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String, trailing: @Composable () -> Unit = {}) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(36.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(270.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        trailing()
    }
}

@Composable
private fun InfoRowWithEdit(
    label: String,
    value: String,
    onEdit: () -> Unit,
    editEnabled: Boolean = true
) {
    InfoRow(label, value) {
        IconButton(onClick = onEdit, enabled = editEnabled) {
            Icon(
                imageVector = Icons.Filled.Edit,
                contentDescription = stringResource(Res.string.cd_edit_label, label),
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
private fun ImportStatusBanner(status: ImportStatus, onDismiss: () -> Unit) {
    val (containerColor, contentColor) = when (status.severity) {
        Severity.SUCCESS -> MaterialTheme.colorScheme.secondaryContainer to
            MaterialTheme.colorScheme.onSecondaryContainer
        Severity.PARTIAL -> MaterialTheme.colorScheme.tertiaryContainer to
            MaterialTheme.colorScheme.onTertiaryContainer
        Severity.ERROR -> MaterialTheme.colorScheme.errorContainer to
            MaterialTheme.colorScheme.onErrorContainer
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        color = containerColor,
        shape = RoundedCornerShape(6.dp)
    ) {
        val headline = when (status.severity) {
            Severity.SUCCESS -> stringResource(Res.string.info_import_success, status.importedCount)
            Severity.PARTIAL -> stringResource(Res.string.info_import_partial, status.importedCount, status.total)
            Severity.ERROR -> stringResource(Res.string.info_import_none)
        }
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                text = headline,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = contentColor
            )
            if (status.detailLines.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                status.detailLines.forEach { line ->
                    Text(
                        text = "• $line",
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            TextButton(
                onClick = onDismiss,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.align(Alignment.End)
            ) {
                Text(stringResource(Res.string.action_dismiss), color = contentColor, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

private enum class Severity { SUCCESS, PARTIAL, ERROR }

private data class ImportStatus(
    val severity: Severity,
    val importedCount: Int,
    val total: Int,
    val detailLines: List<String>
) {
    companion object {
        fun from(result: SourceAudioImporter.Result): ImportStatus {
            val anyImported = result.imported.isNotEmpty()
            val anyProblems = result.skipped.isNotEmpty() || result.errors.isNotEmpty()
            val severity = when {
                anyImported && !anyProblems -> Severity.SUCCESS
                anyImported && anyProblems -> Severity.PARTIAL
                else -> Severity.ERROR
            }
            // The localized headline is composed in ImportStatusBanner from the
            // severity + counts; detail lines are file-level diagnostics from the
            // importer (filenames/format hints) and pass through verbatim.
            return ImportStatus(
                severity = severity,
                importedCount = result.imported.size,
                total = result.total,
                detailLines = result.skipped + result.errors
            )
        }
    }
}

@Composable
private fun sourceAudioStatus(
    workbook: WorkbookDescriptor,
    hasUserImported: Boolean
): String {
    return when {
        hasUserImported -> stringResource(Res.string.info_source_audio_imported)
        workbook.hasSourceAudio -> stringResource(Res.string.info_source_audio_available)
        else -> stringResource(Res.string.info_source_audio_not_available)
    }
}

@Composable
private fun formatTranslationType(identifier: String?): String {
    if (identifier == null) return stringResource(Res.string.info_value_unknown)
    return when (identifier.lowercase()) {
        "ulb" -> stringResource(Res.string.info_translation_type_ulb, identifier)
        "udb" -> stringResource(Res.string.info_translation_type_udb, identifier)
        else -> stringResource(Res.string.info_translation_type_regular, identifier.uppercase(Locale.getDefault()))
    }
}

@Composable
private fun formatSourceLanguage(workbook: WorkbookDescriptor): String {
    // Resolve the (throwing) data access outside any composable call, then pick
    // the localized form — Compose disallows composable calls inside try/catch.
    val lang = remember(workbook.id) { runCatching { workbook.sourceLanguage }.getOrNull() }
    return if (lang != null) {
        stringResource(Res.string.value_name_with_code, lang.anglicizedName, lang.slug)
    } else {
        stringResource(Res.string.info_value_unknown)
    }
}
