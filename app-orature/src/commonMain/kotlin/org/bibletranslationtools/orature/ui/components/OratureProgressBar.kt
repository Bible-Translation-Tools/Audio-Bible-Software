package org.bibletranslationtools.orature.ui.components

import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.bibletranslationtools.orature.ui.OratureColors

/**
 * Orature's determinate progress bar: M3's linear indicator without its stop dot and track gap.
 * At 0% (an empty project, an export that hasn't started) the dot reads as stray progress.
 */
@Composable
fun OratureProgressBar(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = OratureColors.Primary,
    trackColor: Color = ProgressIndicatorDefaults.linearTrackColor
) {
    LinearProgressIndicator(
        progress = progress,
        modifier = modifier,
        color = color,
        trackColor = trackColor,
        gapSize = 0.dp,
        drawStopIndicator = {}
    )
}
