package org.bibletranslationtools.orature.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.timeOfTotal
import org.bibletranslationtools.orature.ui.OratureColors
import org.jetbrains.compose.resources.stringResource

/** Seconds as minutes and seconds: "0:14". */
internal fun clockText(seconds: Int) = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

/**
 * The time pill on a waveform ("0:01", or "0:14 / 4:42" with [totalFramesProvider]): where the
 * playhead is. It reads the position every frame but redraws only when the second changes.
 */
@Composable
fun OratureTimeBadge(
    positionProvider: () -> Int,
    sampleRate: Int,
    modifier: Modifier = Modifier,
    totalFramesProvider: (() -> Int)? = null,
    containerColor: Color = OratureColors.Foreground
) {
    val rate = sampleRate.coerceAtLeast(1)
    var seconds by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) withFrameNanos {
            seconds = positionProvider() / rate
            total = (totalFramesProvider?.invoke() ?: 0) / rate
        }
    }
    Text(
        text = if (totalFramesProvider == null) clockText(seconds) else stringResource(Res.string.timeOfTotal, clockText(seconds), clockText(total)),
        fontSize = 14.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = OratureColors.RegularText,
        modifier = modifier.background(containerColor, CircleShape).padding(horizontal = 8.dp, vertical = 4.dp)
    )
}
