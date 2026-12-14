package org.bibletranslationtools.orature.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.window.core.layout.WindowSizeClass
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.close
import org.bibletranslationtools.orature.ui.OratureColors
import org.jetbrains.compose.resources.stringResource

/**
 * True in a window under 840dp wide (phone, small tablet in portrait): the mobile design — one
 * pane, bottom bar, bottom sheets. Wider windows get the desktop design.
 */
@Composable
fun isMobileLayout(): Boolean = !currentWindowAdaptiveInfo().windowSizeClass
    .isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND)

/**
 * A dialog's header in the desktop design (Figma desktop: Custom Export, Modify Contributors): a
 * 24sp bold title and a close-circle button, over a divider.
 */
@Composable
fun OratureDialogHeader(title: String, onClose: () -> Unit, closeEnabled: Boolean = true) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontSize = 24.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, color = OratureColors.RegularText, modifier = Modifier.weight(1f))
        IconButton(onClick = onClose, enabled = closeEnabled, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Filled.Cancel, contentDescription = stringResource(Res.string.close), tint = OratureColors.RegularText)
        }
    }
    HorizontalDivider(color = OratureColors.CardBorder)
}

/**
 * The desktop design's menu under a "⋮" button: 320dp wide, rounded, with the same rows a sheet
 * has ([OratureSheetAction]). Put it in a Box with its button so it opens under it.
 */
@Composable
fun OratureMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(16.dp),
        containerColor = OratureColors.Foreground,
        shadowElevation = 8.dp
    ) {
        Column(modifier = Modifier.width(320.dp).padding(horizontal = 16.dp, vertical = 4.dp), content = content)
    }
}

/**
 * A short list of details or actions over the current screen: a bottom sheet in the mobile
 * layout, a centered dialog in the desktop one. Same [content] in both.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OratureSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    if (isMobileLayout()) {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            // Open at full height: a half-open sheet would hide the last actions.
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            containerColor = OratureColors.Foreground,
            scrimColor = OratureColors.SheetScrim,
            dragHandle = {
                Box(
                    Modifier
                        .padding(top = 7.dp)
                        .size(width = 78.dp, height = 8.dp)
                        .background(OratureColors.SurfaceTertiary, RoundedCornerShape(20.dp))
                )
            }
        ) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 17.dp, bottom = 20.dp),
                content = content
            )
        }
    } else {
        Dialog(onDismissRequest = onDismiss) {
            Surface(
                modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = OratureColors.Foreground
            ) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), content = content)
            }
        }
    }
}

/** A sheet's heading (Figma: 24sp title, optional 16sp line under it), with the gap below it. */
@Composable
fun OratureSheetTitle(title: String, subtitle: String? = null) {
    Text(title, fontSize = 24.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, color = OratureColors.RegularText)
    if (subtitle != null) {
        Text(
            text = subtitle,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            color = OratureColors.RegularText80,
            modifier = Modifier.padding(top = 8.dp)
        )
    }
    Box(Modifier.padding(top = 24.dp))
}

/** One action in a sheet (Figma: 24dp icon, 20sp label); [color] marks a destructive one. */
@Composable
fun OratureSheetAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    color: Color = OratureColors.RegularText,
    enabled: Boolean = true
) = OratureSheetAction(rememberVectorPainter(icon), label, onClick, color, enabled)

@Composable
fun OratureSheetAction(
    icon: Painter,
    label: String,
    onClick: () -> Unit,
    color: Color = OratureColors.RegularText,
    enabled: Boolean = true
) {
    val tint = if (enabled) color else OratureColors.Disabled
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint)
        Text(label, fontSize = 20.sp, lineHeight = 40.sp, color = tint)
    }
}
