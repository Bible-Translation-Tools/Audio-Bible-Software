package org.bibletranslationtools.orature.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.clear
import org.bibletranslationtools.orature.ui.OratureColors
import org.jetbrains.compose.resources.stringResource

/**
 * The desktop design's search field (Figma desktop: Home, New Project / Search): white, bordered,
 * the magnifier in its own cell at the end. While it holds text its border is brand and the end
 * cell clears it.
 */
@Composable
fun OratureSearchField(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .height(56.dp)
            .clip(shape)
            .background(OratureColors.Foreground)
            .border(1.dp, if (value.isEmpty()) OratureColors.CardBorder else OratureColors.Primary, shape),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.weight(1f).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(placeholder, fontSize = 20.sp, lineHeight = 24.sp, fontStyle = FontStyle.Italic, color = OratureColors.RegularText80, maxLines = 1)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(color = OratureColors.RegularText, fontSize = 20.sp, lineHeight = 24.sp),
                cursorBrush = SolidColor(OratureColors.Primary),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (value.isEmpty()) {
            VerticalDivider(color = OratureColors.CardBorder)
            Icon(Icons.Rounded.Search, contentDescription = null, tint = OratureColors.RegularText, modifier = Modifier.padding(16.dp))
        } else {
            Icon(
                Icons.Filled.Cancel,
                contentDescription = stringResource(Res.string.clear),
                tint = OratureColors.RegularText,
                modifier = Modifier.clip(shape).clickable(role = Role.Button) { onValueChange("") }.padding(16.dp)
            )
        }
    }
}
