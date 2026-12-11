package org.bibletranslationtools.orature.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.compose.rememberFileSaverLauncher
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.exportProjectMessage
import org.bibletranslationtools.orature.resources.exportProjectTitle
import org.bibletranslationtools.orature.resources.exporting
import org.bibletranslationtools.orature.ui.OratureColors
import org.bibletranslationtools.orature.ui.viewmodels.OratureExportProjectViewModel
import org.jetbrains.compose.resources.stringResource
import java.io.File

/**
 * Headless "quick backup" flow (JVM: row menu's Backup → `WorkbookQuickBackupEvent` → choose a
 * directory → export straight into a Backup archive, with no options dialog — Backup ignores
 * chapter selection so there's nothing to configure). It opens the OS save dialog once the
 * workbook loads, shows the export's progress, and reports the result.
 */
@Composable
fun OratureQuickBackup(
    workbookDescriptorId: Int,
    onCancelled: () -> Unit,
    onFinished: (success: Boolean, location: File?) -> Unit
) {
    val vm = viewModel(key = "quick-backup-$workbookDescriptorId") { OratureExportProjectViewModel(workbookDescriptorId) }
    val state by vm.uiState.collectAsState()
    var destination by remember { mutableStateOf<PlatformFile?>(null) }
    var exportStarted by remember { mutableStateOf(false) }

    val saver = rememberFileSaverLauncher { picked ->
        if (picked == null) onCancelled() else destination = picked
    }
    // The suggested name needs the workbook, so open the save dialog once it has loaded
    // (selectedType defaults to ExportType.BACKUP already).
    LaunchedEffect(state.isLoading) {
        if (!state.isLoading && state.error == null) saver.launch(vm.suggestedExportName(), vm.exportExtension())
    }

    LaunchedEffect(destination) {
        val file = destination
        if (!exportStarted && file != null) {
            exportStarted = true
            vm.export(file)
        }
    }

    LaunchedEffect(state.done, state.error) {
        if (state.done) onFinished(true, vm.exportedLocation())
        else if (state.error != null) onFinished(false, null)
    }

    if (exportStarted && !state.done && state.error == null) {
        BackupProgressDialog(bookTitle = state.bookTitle, progress = state.progress)
    }
}

/**
 * The backup's progress (JVM: HomePage2's export `ProgressDialog`: "Exporting {book}", the
 * please-wait message and a progress bar). It can't be closed; the backup finishes first.
 */
@Composable
private fun BackupProgressDialog(bookTitle: String, progress: Float?) {
    Dialog(
        onDismissRequest = { /* the backup finishes first */ },
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    text = stringResource(Res.string.exportProjectTitle, stringResource(Res.string.exporting), bookTitle),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(Res.string.exportProjectMessage),
                    fontSize = 14.sp,
                    color = OratureColors.NoteText
                )
                if (progress == null) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = OratureColors.Primary)
                } else {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = OratureColors.Primary
                    )
                }
            }
        }
    }
}
