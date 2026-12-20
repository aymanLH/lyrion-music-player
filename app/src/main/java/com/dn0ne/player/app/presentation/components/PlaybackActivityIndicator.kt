package com.dn0ne.player.app.presentation.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp

val LocalTrackPlaybackIsPlaying = compositionLocalOf { false }

@Composable
fun AnimatedPlayPauseIcon(
    isPlaying: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    AnimatedContent(
        targetState = isPlaying,
        transitionSpec = {
            (fadeIn(tween(140)) + scaleIn(initialScale = 0.78f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow))) togetherWith
                    (fadeOut(tween(100)) + scaleOut(targetScale = 0.88f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)))
        },
        label = "play-pause-icon",
        modifier = modifier,
    ) { playing ->
        Icon(
            imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(48.dp),
        )
    }
}

@Composable
fun PlaybackActivityIndicator(
    isPlaying: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    AnimatedContent(
        targetState = isPlaying,
        transitionSpec = {
            fadeIn(tween(140)) togetherWith fadeOut(tween(100))
        },
        label = "playback-activity-indicator",
        modifier = modifier.size(24.dp),
    ) { playing ->
        if (playing) {
            val transition = rememberInfiniteTransition(label = "track-equalizer")
            val bars = List(4) { index ->
                transition.animateFloat(
                    initialValue = 0.18f,
                    targetValue = 0.92f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(
                            durationMillis = 430 + index * 65,
                            delayMillis = index * 85,
                            easing = LinearEasing,
                        ),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "equalizer-bar-$index",
                )
            }
            Canvas(Modifier.size(24.dp)) {
                val barWidth = size.width * 0.13f
                val gap = (size.width - barWidth * bars.size) / (bars.size - 1)
                val stroke = barWidth
                bars.forEachIndexed { index, heightState ->
                    val barHeight = (size.height * 0.78f * heightState.value).coerceAtLeast(stroke)
                    val x = index * (barWidth + gap) + barWidth / 2f
                    drawLine(
                        color = color,
                        start = androidx.compose.ui.geometry.Offset(x, (size.height - barHeight) / 2f),
                        end = androidx.compose.ui.geometry.Offset(x, (size.height + barHeight) / 2f),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                }
            }
        } else {
            Icon(
                imageVector = Icons.Rounded.Stop,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
