package org.bibletranslationtools.orature.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.closeKeepWaiting
import org.bibletranslationtools.orature.resources.closeQuitAnyway
import org.bibletranslationtools.orature.resources.closeStillSavingMessage
import org.bibletranslationtools.orature.resources.closeStillSavingTitle
import org.bibletranslationtools.orature.resources.savingProjectWait
import org.bibletranslationtools.orature.ui.OratureColors
import org.jetbrains.compose.resources.stringResource

/**
 * Shown while the app closes the open project before quitting, so the window does not look done
 * while a change is still being saved. It cannot be dismissed, and blocks the screen underneath.
 * Once [slow], it says so and lets the user [onKeepWaiting] or [onQuitAnyway].
 */
@Composable
fun OratureClosingDialog(slow: Boolean, onKeepWaiting: () -> Unit, onQuitAnyway: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = if (slow) {
            { Text(stringResource(Res.string.closeStillSavingTitle)) }
        } else {
            null
        },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = OratureColors.Primary)
                Text(stringResource(if (slow) Res.string.closeStillSavingMessage else Res.string.savingProjectWait))
            }
        },
        confirmButton = {
            if (slow) TextButton(onClick = onKeepWaiting) { Text(stringResource(Res.string.closeKeepWaiting)) }
        },
        dismissButton = {
            if (slow) TextButton(onClick = onQuitAnyway) { Text(stringResource(Res.string.closeQuitAnyway)) }
        }
    )
}
