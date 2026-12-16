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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.bibletranslationtools.orature.ui.OratureColors

private val MenuShape = RoundedCornerShape(16.dp)

// Figma effect style "Level 3": two #1F1F1F drop shadows, both cast downward.
private val MenuShadowFar = Shadow(radius = 38.dp, color = Color(0x4D1F1F1F), offset = DpOffset(0.dp, 19.dp))
private val MenuShadowNear = Shadow(radius = 12.dp, color = Color(0x381F1F1F), offset = DpOffset(0.dp, 15.dp))

// Room around the panel for those shadows to draw in: the far one reaches ~38dp sideways and
// 19 + 38dp below.
private val MenuShadowInset = 40.dp
private val MenuShadowInsetBottom = 60.dp

/**
 * Orature's popover menu (Figma "Menu", Orature 6131:18291): a white panel with 16dp corners,
 * 16dp vertical padding and the Level 3 shadow. Fill it with [OratureMenuItem]s, or with any
 * content that wants the same panel.
 *
 * M3's own surface only has a generic elevation shadow and clips anything drawn outside it, so it
 * is made invisible and the panel is drawn inside it, inset far enough for the shadow to show. A
 * click in that inset dismisses, like one outside the menu.
 */
@Composable
fun OratureMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = RectangleShape,
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Box(
            modifier = Modifier
                .clickable(interactionSource = null, indication = null, onClick = onDismissRequest)
                .padding(start = MenuShadowInset, end = MenuShadowInset, bottom = MenuShadowInsetBottom)
        ) {
            Column(
                modifier = Modifier
                    .widthIn(min = 320.dp)
                    .dropShadow(MenuShape, MenuShadowFar)
                    .dropShadow(MenuShape, MenuShadowNear)
                    .background(OratureColors.Foreground, MenuShape)
                    .clip(MenuShape)
                    .padding(vertical = 16.dp),
                content = content
            )
        }
    }
}

/**
 * One row of an [OratureMenu] (Figma "Menu Item"): 24dp icon, 16dp gap, 20sp medium label, 16dp
 * padding. Pass [OratureColors.Error] as [color] for a destructive action.
 */
@Composable
fun OratureMenuItem(
    label: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    color: Color = OratureColors.OnSurfacePrimary
) {
    val tint = if (enabled) color else OratureColors.Disabled
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        }
        Text(
            text = label,
            color = tint,
            fontSize = 20.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
