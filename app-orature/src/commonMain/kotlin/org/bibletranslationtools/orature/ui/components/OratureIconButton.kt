package org.bibletranslationtools.orature.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.bibletranslationtools.orature.ui.OratureColors

/**
 * The 44dp square icon button of the mobile design (Figma: header and transport actions): white
 * with a hairline border by default; [label] is what a screen reader says.
 */
@Composable
fun OratureIconButton(
    icon: Painter,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = OratureColors.Foreground,
    contentColor: Color = OratureColors.RegularText,
    border: BorderStroke? = BorderStroke(1.dp, OratureColors.ControlBorder)
) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(shape)
            .background(containerColor)
            .then(if (border != null) Modifier.border(border, shape) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = if (enabled) contentColor else OratureColors.TextTertiary)
    }
}

@Composable
fun OratureIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = OratureColors.Foreground,
    contentColor: Color = OratureColors.RegularText,
    border: BorderStroke? = BorderStroke(1.dp, OratureColors.ControlBorder)
) = OratureIconButton(rememberVectorPainter(icon), label, onClick, modifier, enabled, containerColor, contentColor, border)
