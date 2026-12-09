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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import org.bibletranslationtools.orature.ui.OratureColors

/** True in a phone-width window (under 600dp): one pane, bottom bar, bottom sheets. */
@Composable
fun isCompactWidth(): Boolean = !currentWindowAdaptiveInfo().windowSizeClass
    .isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)

// Figma overlay: rgba(0, 38, 95, 0.5).
private val SheetScrim = Color(0x8000265F)

/**
 * A short list of details or actions over the current screen: a bottom sheet in a phone-width
 * window (the mobile design), a centered dialog in wider ones. Same [content] in both.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OratureSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    if (isCompactWidth()) {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            // Open at full height: a half-open sheet would hide the last actions.
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            containerColor = OratureColors.Foreground,
            scrimColor = SheetScrim,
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
