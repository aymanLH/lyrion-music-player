package com.dn0ne.player.app.presentation.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp

val LocalTrackPlaybackIsPlaying = compositionLocalOf { false }

@Composable
fun AnimatedPlayPauseIcon(
    isPlaying: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    // Keep the animated state read in Canvas's draw phase so each frame skips
    // composition and layout. Rewind the paths instead of allocating per frame.
    val morph = animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 620f),
        label = "play-pause-icon",
    )
    val leftPath = remember { Path() }
    val rightPath = remember { Path() }

    Canvas(modifier = modifier.size(48.dp)) {
        val progress = morph.value
        val scaleX = size.width / 24f
        val scaleY = size.height / 24f

        leftPath.rewind()
        leftPath.moveTo((8f + (6f - 8f) * progress) * scaleX, 5f * scaleY)
        leftPath.lineTo((8f + (6f - 8f) * progress) * scaleX, 19f * scaleY)
        leftPath.lineTo((13.5f + (10f - 13.5f) * progress) * scaleX, (15.5f + (19f - 15.5f) * progress) * scaleY)
        leftPath.lineTo((13.5f + (10f - 13.5f) * progress) * scaleX, (8.5f + (5f - 8.5f) * progress) * scaleY)
        leftPath.close()

        rightPath.rewind()
        rightPath.moveTo((13.5f + (14f - 13.5f) * progress) * scaleX, (8.5f + (5f - 8.5f) * progress) * scaleY)
        rightPath.lineTo((13.5f + (14f - 13.5f) * progress) * scaleX, (15.5f + (19f - 15.5f) * progress) * scaleY)
        rightPath.lineTo((19f + (18f - 19f) * progress) * scaleX, (12f + (19f - 12f) * progress) * scaleY)
        rightPath.lineTo((19f + (18f - 19f) * progress) * scaleX, (12f + (5f - 12f) * progress) * scaleY)
        rightPath.close()

        drawPath(leftPath, tint)
        drawPath(rightPath, tint)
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
        transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(100)) },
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
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
