package org.bibletranslationtools.orature.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.compose.rememberFileSaverLauncher
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.exportProjectMessage
import org.bibletranslationtools.orature.ui.OratureColors
import org.bibletranslationtools.orature.ui.viewmodels.OratureExportProjectViewModel
import org.jetbrains.compose.resources.stringResource
import java.io.File

/**
 * Headless "quick backup" flow (JVM: row menu's Backup → `WorkbookQuickBackupEvent` → choose a
 * directory → export straight into a Backup archive, with no options dialog — Backup ignores
 * chapter selection so there's nothing to configure). It opens the OS save dialog once the
 * workbook loads, shows a progress dialog while it exports, and reports the result.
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

    if (state.progress != null) OratureProgressDialog(stringResource(Res.string.exportProjectMessage))
}

/**
 * Work that can't be left until it ends (Figma desktop: Progress): a message over a running bar,
 * in a dialog that back and outside clicks don't close.
 */
@Composable
fun OratureProgressDialog(message: String) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false)
    ) {
        Surface(modifier = Modifier.padding(16.dp).widthIn(max = 800.dp), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 96.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    message, fontSize = 20.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold,
                    color = OratureColors.RegularText80, textAlign = TextAlign.Center
                )
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(percent = 50)),
                    color = OratureColors.Primary,
                    trackColor = OratureColors.PrimaryLight,
                    strokeCap = StrokeCap.Butt,
                    gapSize = 0.dp
                )
            }
        }
    }
}
