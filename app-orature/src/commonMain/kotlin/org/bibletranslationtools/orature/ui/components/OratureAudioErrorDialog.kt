package org.bibletranslationtools.orature.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.audioErrorMessage
import org.bibletranslationtools.orature.resources.audio_error
import org.bibletranslationtools.orature.resources.close
import org.bibletranslationtools.orature.resources.error
import org.bibletranslationtools.orature.resources.noDevicesFound
import org.bibletranslationtools.orature.resources.playbackSettings
import org.bibletranslationtools.orature.resources.recordSettings
import org.bibletranslationtools.orature.resources.systemDefault
import org.bibletranslationtools.orature.resources.unableToPlaySound
import org.bibletranslationtools.orature.resources.unableToRecord
import org.bibletranslationtools.orature.ui.OratureColors
import org.bibletranslationtools.orature.ui.viewmodels.OratureSettingsViewModel
import org.bibletranslationtools.otter.common.device.AudioErrorType
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * Shown when the output or input device will not open (JVM: `AudioErrorDialog`, opened from
 * `RootView`). It says which half failed and offers that half's device picker, the same one as the
 * settings drawer, so the user knows why nothing played or recorded and can choose another device.
 * Choosing applies at once, as in the drawer; [onClose] only dismisses.
 */
@Composable
fun OratureAudioErrorDialog(
    type: AudioErrorType,
    onClose: () -> Unit,
    viewModel: OratureSettingsViewModel = viewModel { OratureSettingsViewModel() }
) {
    val ui by viewModel.uiState.collectAsState()

    // Re-scan when shown, so the picker lists what is connected now (JVM: refreshDevices on open).
    LaunchedEffect(type) { viewModel.loadDevices() }

    val subtitle = stringResource(
        if (type == AudioErrorType.PLAYBACK) Res.string.unableToPlaySound else Res.string.unableToRecord
    )

    AlertDialog(
        onDismissRequest = onClose,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.error))
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onClose) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.close))
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.width(DIALOG_WIDTH),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    painter = painterResource(Res.drawable.audio_error),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().height(IMAGE_HEIGHT)
                )
                Text(subtitle, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(Res.string.audioErrorMessage))
                if (type == AudioErrorType.PLAYBACK) {
                    OratureDropdown(
                        label = stringResource(Res.string.playbackSettings),
                        leadingIcon = Icons.Filled.VolumeUp,
                        options = ui.outputDevices.map { it.id to it.name },
                        selectedId = ui.selectedOutputId,
                        placeholder = stringResource(Res.string.systemDefault),
                        emptyText = stringResource(Res.string.noDevicesFound),
                        onSelect = { id ->
                            ui.outputDevices.firstOrNull { it.id == id }?.let(viewModel::selectOutputDevice)
                        }
                    )
                } else {
                    OratureDropdown(
                        label = stringResource(Res.string.recordSettings),
                        leadingIcon = Icons.Filled.Mic,
                        options = ui.inputDevices.map { it.id to it.name },
                        selectedId = ui.selectedInputId,
                        placeholder = stringResource(Res.string.systemDefault),
                        emptyText = stringResource(Res.string.noDevicesFound),
                        onSelect = { id ->
                            ui.inputDevices.firstOrNull { it.id == id }?.let(viewModel::selectInputDevice)
                        }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onClose,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = OratureColors.Primary)
            ) {
                Icon(Icons.Filled.Close, contentDescription = null)
                Text(stringResource(Res.string.close), modifier = Modifier.padding(start = 6.dp))
            }
        }
    )
}

private val DIALOG_WIDTH = 480.dp
private val IMAGE_HEIGHT = 200.dp
