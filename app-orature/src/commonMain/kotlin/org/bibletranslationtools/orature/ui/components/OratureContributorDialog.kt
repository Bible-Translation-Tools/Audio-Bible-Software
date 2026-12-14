package org.bibletranslationtools.orature.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import org.bibletranslationtools.orature.platform.openUrl
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.addContributor
import org.bibletranslationtools.orature.resources.cancel
import org.bibletranslationtools.orature.resources.contributorDescription
import org.bibletranslationtools.orature.resources.contributorName
import org.bibletranslationtools.orature.resources.delete
import org.bibletranslationtools.orature.resources.exportLicenseDescription
import org.bibletranslationtools.orature.resources.licenseCCBYSA
import org.bibletranslationtools.orature.resources.modifyContributors
import org.bibletranslationtools.orature.resources.save
import org.bibletranslationtools.orature.ui.OratureColors
import org.bibletranslationtools.orature.ui.viewmodels.OratureContributorUiState
import org.bibletranslationtools.orature.ui.viewmodels.OratureContributorViewModel
import org.jetbrains.compose.resources.stringResource

private const val CC_BY_SA_URL = "https://creativecommons.org/licenses/by-sa/4.0/"
private val FieldShape = RoundedCornerShape(16.dp)
private val FieldHeight = 56.dp

/**
 * The "Modify Contributors" modal (Figma desktop: Modify Contributors; JVM: `ContributorDialog`):
 * the add-contributor row (field + "+"), the contributors as editable fields each with a delete
 * button, then Cancel and Save. The description and the export-license notice with its CC BY-SA
 * link are not in the frame and stay, under the header and above the buttons.
 */
@Composable
fun OratureContributorDialog(
    workbookDescriptorId: Int,
    onDismiss: () -> Unit
) {
    val vm = viewModel(key = "contributors-$workbookDescriptorId") { OratureContributorViewModel(workbookDescriptorId) }
    val state by vm.uiState.collectAsState()
    OratureContributorContent(
        state = state,
        onAdd = vm::addContributor,
        onEdit = vm::editContributor,
        onRemove = vm::removeContributor,
        onSave = vm::save,
        onDismiss = onDismiss
    )
}

/** The contributors dialog for [state]; Save calls [onSave] and closes. */
@Composable
fun OratureContributorContent(
    state: OratureContributorUiState,
    onAdd: (String) -> Unit,
    onEdit: (index: Int, name: String) -> Unit,
    onRemove: (index: Int) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    var newName by remember { mutableStateOf("") }
    val add = {
        onAdd(newName)
        newName = ""
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.padding(16.dp).widthIn(max = 800.dp),
            shape = RoundedCornerShape(16.dp),
            // No tonalElevation — see OratureInfoDrawer for why (avoids the M3 blue-gray tint on white).
            color = MaterialTheme.colorScheme.surface
        ) {
            Column {
                OratureDialogHeader(stringResource(Res.string.modifyContributors), onDismiss)

                if (state.isLoading) {
                    Row(modifier = Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) {
                        CircularProgressIndicator(color = OratureColors.Primary)
                    }
                    return@Column
                }
                Column(
                    modifier = Modifier.weight(1f, fill = false).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(stringResource(Res.string.contributorDescription), fontSize = 16.sp, lineHeight = 24.sp, color = OratureColors.RegularText80)

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        OutlinedTextField(
                            value = newName,
                            onValueChange = { newName = it },
                            singleLine = true,
                            placeholder = { Text(stringResource(Res.string.contributorName)) },
                            shape = FieldShape,
                            colors = fieldColors(),
                            keyboardActions = KeyboardActions(onDone = { add() }),
                            modifier = Modifier.weight(1f).height(FieldHeight)
                        )
                        Box(
                            modifier = Modifier
                                .size(FieldHeight)
                                .clip(FieldShape)
                                .background(OratureColors.Primary)
                                .clickable(role = Role.Button, onClick = add),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = stringResource(Res.string.addContributor), tint = OratureColors.OnPrimary)
                        }
                    }

                    // Existing contributors (editable rows): scrolls past 320dp, and gives way on a
                    // short screen so the license and the buttons below stay in reach.
                    Column(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        state.contributors.forEachIndexed { index, name ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                OutlinedTextField(
                                    value = name,
                                    onValueChange = { onEdit(index, it) },
                                    singleLine = true,
                                    shape = FieldShape,
                                    colors = fieldColors(),
                                    modifier = Modifier.weight(1f).height(FieldHeight)
                                )
                                IconButton(onClick = { onRemove(index) }, modifier = Modifier.size(FieldHeight)) {
                                    Icon(Icons.Outlined.Delete, contentDescription = stringResource(Res.string.delete), tint = OratureColors.RegularText)
                                }
                            }
                        }
                    }

                    // License notice + CC BY-SA link.
                    Column {
                        Text(stringResource(Res.string.exportLicenseDescription), fontSize = 14.sp, color = OratureColors.RegularText80)
                        Text(
                            text = stringResource(Res.string.licenseCCBYSA),
                            fontSize = 14.sp,
                            color = OratureColors.Primary,
                            textDecoration = TextDecoration.Underline,
                            modifier = Modifier.clickable(role = Role.Button) { openUrl(CC_BY_SA_URL) }
                        )
                    }
                }
                HorizontalDivider(color = OratureColors.CardBorder)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.End)
                ) {
                    NarrationButton(stringResource(Res.string.cancel), Icons.Filled.Cancel, NarrationButtonStyle.SECONDARY, onDismiss, horizontalPadding = 16.dp)
                    NarrationButton(
                        stringResource(Res.string.save), Icons.Filled.CheckCircle, NarrationButtonStyle.PRIMARY,
                        onClick = {
                            onSave()
                            onDismiss()
                        },
                        modifier = Modifier.widthIn(min = 200.dp),
                        horizontalPadding = 16.dp
                    )
                }
            }
        }
    }
}

/** Figma desktop: white fields with a light border that turns brand while typing. */
@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = OratureColors.Primary,
    unfocusedBorderColor = OratureColors.CardBorder,
    focusedContainerColor = OratureColors.Foreground,
    unfocusedContainerColor = OratureColors.Foreground
)
