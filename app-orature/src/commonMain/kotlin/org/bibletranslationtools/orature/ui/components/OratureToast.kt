package org.bibletranslationtools.orature.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.close
import org.bibletranslationtools.orature.ui.OratureColors
import org.jetbrains.compose.resources.stringResource

/** What a toast reports: done, a loss (Project Deleted), or news. */
enum class ToastKind { INFO, SUCCESS, WARNING }

/** A snackbar message with its [kind], drawn by [OratureToast]. */
class OratureToastVisuals(
    override val message: String,
    val kind: ToastKind,
    override val actionLabel: String? = null,
    override val duration: SnackbarDuration = if (actionLabel == null) SnackbarDuration.Short else SnackbarDuration.Indefinite,
    override val withDismissAction: Boolean = true
) : SnackbarVisuals

/** Shows [message] as an [OratureToast] of [kind]; the result says whether its action was taken. */
suspend fun SnackbarHostState.showToast(
    message: String,
    kind: ToastKind,
    actionLabel: String? = null,
    duration: SnackbarDuration = if (actionLabel == null) SnackbarDuration.Short else SnackbarDuration.Indefinite
): SnackbarResult = showSnackbar(OratureToastVisuals(message, kind, actionLabel, duration))

private val ToastShape = RoundedCornerShape(16.dp)

/**
 * A snackbar as a toast: a white card up to 800dp wide with a tinted block and icon for its kind,
 * the message, the action as an outlined button, and a close button. Plain snackbars show as
 * [ToastKind.INFO].
 */
@Composable
fun OratureToast(data: SnackbarData) {
    val kind = (data.visuals as? OratureToastVisuals)?.kind ?: ToastKind.INFO
    val (icon, tint, block) = when (kind) {
        ToastKind.SUCCESS -> Triple(Icons.Filled.CheckCircle, OratureColors.Primary, OratureColors.PrimaryLight)
        ToastKind.INFO -> Triple(Icons.Filled.Info, OratureColors.Primary, OratureColors.PrimaryLight)
        ToastKind.WARNING -> Triple(Icons.Filled.Warning, MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.errorContainer)
    }
    Row(
        modifier = Modifier
            .padding(16.dp)
            .widthIn(max = 800.dp)
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .shadow(8.dp, ToastShape)
            .clip(ToastShape)
            .background(OratureColors.Foreground),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.width(80.dp).fillMaxHeight().background(block), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint)
        }
        val message: @Composable (Modifier) -> Unit = { modifier ->
            Text(
                data.visuals.message,
                fontSize = 16.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.Medium,
                color = OratureColors.RegularText,
                modifier = modifier
            )
        }
        val buttons: @Composable (Modifier) -> Unit = { modifier ->
            Row(
                modifier = modifier,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                data.visuals.actionLabel?.let { label ->
                    NarrationButton(label, null, NarrationButtonStyle.SECONDARY, onClick = data::performAction, horizontalPadding = 16.dp)
                }
                if (data.visuals.withDismissAction) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(ToastShape)
                            .border(BorderStroke(1.dp, OratureColors.ControlBorder), ToastShape)
                            .clickable(role = Role.Button, onClick = data::dismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.Cancel, contentDescription = stringResource(Res.string.close), tint = OratureColors.RegularText)
                    }
                }
            }
        }
        // A phone has no room for the message beside the buttons: they go under it.
        if (isMobileLayout()) {
            Column(modifier = Modifier.weight(1f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                message(Modifier)
                buttons(Modifier.align(Alignment.End))
            }
        } else {
            message(Modifier.weight(1f).padding(16.dp))
            buttons(Modifier.padding(end = 16.dp))
        }
    }
}
