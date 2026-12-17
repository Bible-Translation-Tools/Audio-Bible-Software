package org.bibletranslationtools.orature.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import org.bibletranslationtools.orature.ui.OratureColors

private val MenuShape = RoundedCornerShape(16.dp)

// Figma effect styles: two #1F1F1F drop shadows each, both cast downward.
val OratureShadowLevel2 = listOf(
    Shadow(radius = 20.dp, color = Color(0x301F1F1F), offset = DpOffset(0.dp, 10.dp)),
    Shadow(radius = 6.dp, color = Color(0x3B1F1F1F), offset = DpOffset(0.dp, 6.dp))
)
val OratureShadowLevel3 = listOf(
    Shadow(radius = 38.dp, color = Color(0x4D1F1F1F), offset = DpOffset(0.dp, 19.dp)),
    Shadow(radius = 12.dp, color = Color(0x381F1F1F), offset = DpOffset(0.dp, 15.dp))
)

// Room on every side of the panel for the shadows to draw in: Level 3's far one reaches 19 + 38dp
// below the panel.
private val MenuShadowInset = 60.dp

/**
 * Orature's popover menu (Figma "Menu", Orature 6131:18291): a white panel with 16dp corners,
 * 16dp vertical padding and the Level 3 shadow ([shadows]). Fill it with [OratureMenuItem]s, or
 * with any content that wants the same panel.
 *
 * A popup can clip what it draws to its own bounds (Android does), so the panel sits
 * [MenuShadowInset] inside the popup and [PanelPositionProvider] places the panel, not the popup,
 * against the anchor. A click in that inset dismisses, like one outside the menu.
 */
@Composable
fun OratureMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    shadows: List<Shadow> = OratureShadowLevel3,
    content: @Composable ColumnScope.() -> Unit
) {
    val visible = remember { MutableTransitionState(false) }
    visible.targetState = expanded
    if (!visible.currentState && !visible.targetState) return

    val inset = with(LocalDensity.current) { MenuShadowInset.roundToPx() }
    Popup(
        popupPositionProvider = remember(inset) { PanelPositionProvider(inset) },
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true)
    ) {
        val focusManager = LocalFocusManager.current
        AnimatedVisibility(visibleState = visible, enter = fadeIn(tween(120)), exit = fadeOut(tween(75))) {
            Box(
                modifier = Modifier
                    .pointerInput(onDismissRequest) { detectTapGestures { onDismissRequest() } }
                    .padding(MenuShadowInset)
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(min = 320.dp)
                        .width(IntrinsicSize.Max)
                        .then(shadows.fold(Modifier as Modifier) { m, s -> m.dropShadow(MenuShape, s) })
                        .background(OratureColors.Foreground, MenuShape)
                        .clip(MenuShape)
                        // A click on the panel between items doesn't reach the dismissing inset.
                        .pointerInput(Unit) { detectTapGestures {} }
                        .onPreviewKeyEvent {
                            if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (it.key) {
                                Key.DirectionDown -> focusManager.moveFocus(FocusDirection.Next)
                                Key.DirectionUp -> focusManager.moveFocus(FocusDirection.Previous)
                                else -> false
                            }
                        }
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 16.dp),
                    content = content
                )
            }
        }
    }
}

/**
 * Places the panel (the popup less [inset] on every side) below its anchor, or above it when it
 * doesn't fit below; start-aligned with the anchor, or end-aligned when that doesn't fit.
 */
private class PanelPositionProvider(private val inset: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val width = popupContentSize.width - 2 * inset
        val height = popupContentSize.height - 2 * inset
        val ltr = layoutDirection == LayoutDirection.Ltr
        val start = if (ltr) anchorBounds.left else anchorBounds.right - width
        val end = if (ltr) anchorBounds.right - width else anchorBounds.left
        val x = listOf(start, end).firstOrNull { it >= 0 && it + width <= windowSize.width }
            ?: start.coerceIn(0, (windowSize.width - width).coerceAtLeast(0))
        val y = listOf(anchorBounds.bottom, anchorBounds.top - height)
            .firstOrNull { it >= 0 && it + height <= windowSize.height }
            ?: anchorBounds.bottom.coerceIn(0, (windowSize.height - height).coerceAtLeast(0))
        return IntOffset(x - inset, y - inset)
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
