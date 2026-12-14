package org.bibletranslationtools.orature.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.bibletranslationtools.orature.resources.Res
import org.bibletranslationtools.orature.resources.micGood
import org.bibletranslationtools.orature.resources.micLoud
import org.bibletranslationtools.orature.resources.micQuiet
import org.bibletranslationtools.orature.resources.microphoneLevel
import org.bibletranslationtools.orature.resources.timeMillis
import org.bibletranslationtools.orature.resources.timeMinutes
import org.bibletranslationtools.orature.resources.timeSeconds
import org.bibletranslationtools.orature.ui.OratureColors
import org.jetbrains.compose.resources.stringResource
import kotlin.math.log10

/** How loud the microphone is: too quiet, fine, or close to clipping. */
enum class MicLevel { QUIET, GOOD, LOUD }

// The JVM volume bar's thresholds: under -24 dBFS reads as quiet, from -3 dBFS as close to clipping.
private const val QUIET_BELOW = 0.063f
private const val LOUD_FROM = 0.708f

/** The level a recent peak of [peak] (0..1 amplitude) reads as; null when nothing is coming in. */
internal fun micLevel(peak: Float): MicLevel? = when {
    peak <= 0f -> null
    peak < QUIET_BELOW -> MicLevel.QUIET
    peak < LOUD_FROM -> MicLevel.GOOD
    else -> MicLevel.LOUD
}

/** Where [level] (0..1 amplitude) sits on a -60..0 dBFS scale, as 0..1. */
internal fun dbFraction(level: Float): Float =
    if (level <= 0f) 0f else ((20f * log10(level) + 60f) / 60f).coerceIn(0f, 1f)

private val DbTicks = listOf(-60, -48, -36, -24, -12, 0)

/**
 * The desktop design's microphone row (Figma desktop: Narration / Input-Good, -Quiet, -Loud): the
 * label and how the level reads, the level on a -60..0 dB scale with a clip mark at its end, and the
 * playhead's time. Read every frame from [volumeProvider] and [positionProvider].
 */
@Composable
fun OratureMicrophoneLevel(
    volumeProvider: () -> Float,
    positionProvider: () -> Int,
    sampleRate: Int,
    modifier: Modifier = Modifier
) {
    var level by remember { mutableFloatStateOf(0f) }
    // The status follows a peak that falls back over about a second, so it doesn't flicker between words.
    var peak by remember { mutableFloatStateOf(0f) }
    var positionMs by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) withFrameNanos { now ->
            val seconds = if (last == 0L) 0f else (now - last) / 1e9f
            last = now
            level = volumeProvider().coerceIn(0f, 1f)
            peak = maxOf(level, peak - seconds)
            positionMs = (positionProvider().toLong() * 1000 / sampleRate.coerceAtLeast(1)).toInt()
        }
    }
    val status = micLevel(peak)
    val loud = status == MicLevel.LOUD
    val levelColor = if (loud) MaterialTheme.colorScheme.error else OratureColors.StatusComplete

    Row(
        modifier = modifier.fillMaxWidth().background(OratureColors.Foreground).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.width(160.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(Res.string.microphoneLevel), fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, color = OratureColors.RegularText)
            if (status != null) {
                val color = if (status == MicLevel.GOOD) OratureColors.StatusComplete else MaterialTheme.colorScheme.error
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (status == MicLevel.GOOD) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                        contentDescription = null, tint = color, modifier = Modifier.size(16.dp)
                    )
                    Text(
                        stringResource(
                            when (status) {
                                MicLevel.QUIET -> Res.string.micQuiet
                                MicLevel.GOOD -> Res.string.micGood
                                MicLevel.LOUD -> Res.string.micLoud
                            }
                        ),
                        fontSize = 14.sp, lineHeight = 20.sp, color = color
                    )
                }
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val shape = RoundedCornerShape(6.dp)
                Box(modifier = Modifier.weight(1f).height(24.dp).clip(shape).background(OratureColors.SurfaceTertiary)) {
                    Box(modifier = Modifier.fillMaxWidth(dbFraction(level)).height(24.dp).background(levelColor))
                }
                // The clip mark: red once the level reaches the top.
                Box(
                    modifier = Modifier.size(16.dp, 24.dp).clip(shape)
                        .background(if (loud) MaterialTheme.colorScheme.error else OratureColors.SurfaceTertiary)
                )
            }
            BoxWithConstraints(modifier = Modifier.fillMaxWidth().padding(end = 24.dp).height(16.dp)) {
                DbTicks.forEach { db ->
                    Text(
                        "$db", fontSize = 11.sp, lineHeight = 16.sp, fontFamily = FontFamily.Monospace, color = OratureColors.RegularText80,
                        modifier = Modifier.offset(x = (maxWidth - 24.dp) * ((db + 60) / 60f))
                    )
                }
            }
        }
        Text(timeText(positionMs), color = OratureColors.RegularText)
    }
}

/** "02 m 43 s 17 ms": digits large and fixed-width, units small. The last part is hundredths, two digits as in Figma. */
@Composable
private fun timeText(ms: Int) = buildAnnotatedString {
    val digits = SpanStyle(fontSize = 22.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium)
    val unit = SpanStyle(fontSize = 12.sp, color = OratureColors.RegularText80)
    fun part(value: Int, label: String, last: Boolean = false) {
        withStyle(digits) { append(value.toString().padStart(2, '0')) }
        withStyle(unit) { append(" $label") }
        if (!last) append(" ")
    }
    part(ms / 60_000, stringResource(Res.string.timeMinutes))
    part(ms / 1000 % 60, stringResource(Res.string.timeSeconds))
    part(ms % 1000 / 10, stringResource(Res.string.timeMillis), last = true)
}
