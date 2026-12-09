package org.bibletranslationtools.orature.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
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
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 17.dp, bottom = 20.dp), content = content)
        }
    } else {
        Dialog(onDismissRequest = onDismiss) {
            Surface(
                modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = OratureColors.Foreground
            ) {
                Column(Modifier.padding(24.dp), content = content)
            }
        }
    }
}
