package org.bibletranslationtools.orature.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.next
import org.bibletranslationtools.orature.resources.pause
import org.bibletranslationtools.orature.resources.playAll
import org.bibletranslationtools.orature.resources.previous
import org.bibletranslationtools.orature.ui.OratureColors
import org.jetbrains.compose.resources.stringResource

/**
 * The narration transport row (Figma: Narration / Header, under the waveform): Play all at the
 * start, previous / next verse at the end. Grey until there is something to play ([enabled]).
 */
@Composable
fun OratureNarrationToolBar(
    isPlaying: Boolean,
    enabled: Boolean,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val shape = RoundedCornerShape(16.dp)
        val color = if (enabled) OratureColors.Primary else OratureColors.TextTertiary
        Row(
            modifier = Modifier
                .height(48.dp)
                .clip(shape)
                .background(OratureColors.Foreground)
                .border(1.dp, if (enabled) OratureColors.Primary else OratureColors.ControlBorder, shape)
                .clickable(enabled = enabled, role = Role.Button, onClick = onPlayPause)
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = null, tint = color)
            Text(
                stringResource(if (isPlaying) Res.string.pause else Res.string.playAll),
                fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, color = color
            )
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OratureIconButton(Icons.Rounded.SkipPrevious, stringResource(Res.string.previous), onPrevious, enabled = enabled)
            OratureIconButton(Icons.Rounded.SkipNext, stringResource(Res.string.next), onNext, enabled = enabled)
        }
    }
}
