package com.dn0ne.player.app.presentation.components.playback

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos

@Composable
fun WavingSeekBar(
    position: Long,
    duration: Long,
    isPlaying: Boolean,
    onPositionChange: (Long) -> Unit,
    enableWaving: Boolean = true,
    waveHeight: Dp = 6.dp,
    waveWidth: Dp = 14.dp,
    strokeWidth: Dp = 3.dp,
    handleSize: Dp = 16.dp,
    modifier: Modifier = Modifier
) {
    var progressFraction by remember {
        mutableFloatStateOf(0f)
    }
    var handleOffset by remember {
        mutableFloatStateOf(0f)
    }
    var isHandleInDrag by remember {
        mutableStateOf(false)
    }
    var barWidth by remember {
        mutableFloatStateOf(0f)
    }
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val isLtr = layoutDirection == LayoutDirection.Ltr
    val handlePadding = 12.dp
    val touchTargetSize = handleSize + handlePadding * 2
    val progressBarHeight = maxOf(waveHeight, strokeWidth)

    LaunchedEffect(position, duration, isLtr) {
        if (!isHandleInDrag) {
            progressFraction = if (duration <= 0L) 0f else {
                (position.toDouble() / duration.toDouble()).toFloat().coerceIn(0f, 1f)
            }
            handleOffset = progressToOffset(progressFraction, barWidth, isLtr)
        }
    }

    val animatedProgress = animateFloatAsState(
        targetValue = progressFraction,
        animationSpec = if (isHandleInDrag) {
            snap()
        } else {
            tween(durationMillis = 180, easing = LinearEasing)
        },
        label = "seek-bar-progress",
    )

    val updatePositionFromX: (Float) -> Unit = { x ->
        if (barWidth > 0f) {
            handleOffset = x.coerceIn(0f, barWidth)
            progressFraction = offsetToProgress(handleOffset, barWidth, isLtr)
        }
    }
    val commitSeek: () -> Unit = {
        if (duration > 0L) {
            onPositionChange((duration.toDouble() * progressFraction).toLong())
        }
    }

    Column(
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(maxOf(touchTargetSize, progressBarHeight))
                .onGloballyPositioned {
                    barWidth = it.size.width.toFloat()
                    handleOffset = progressToOffset(progressFraction, barWidth, isLtr)
                }
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .pointerInput(isLtr, duration, onPositionChange) {
                        detectTapGestures(
                            onTap = {
                                updatePositionFromX(it.x)
                                commitSeek()
                            }
                        )
                    }
                    .pointerInput(isLtr, duration, onPositionChange) {
                        detectDragGestures(
                            onDragStart = {
                                isHandleInDrag = true
                                updatePositionFromX(it.x)
                            },
                            onDragEnd = {
                                isHandleInDrag = false
                                commitSeek()
                            },
                            onDragCancel = { isHandleInDrag = false },
                        ) { _, dragAmount ->
                            updatePositionFromX(handleOffset + dragAmount.x)
                        }
                    }
            ) {
                RestSeekBarSegment(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    strokeWidth = with(density) {
                        strokeWidth.toPx()
                    },
                    progressFraction = animatedProgress,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(progressBarHeight)
                        .align(Alignment.CenterStart)
                )
                FilledSeekBarSegment(
                    color = MaterialTheme.colorScheme.primary,
                    enableWaving = enableWaving && isPlaying && !isHandleInDrag,
                    waveBackwards = !isLtr,
                    waveWidth = with(density) { waveWidth.toPx() },
                    strokeWidth = with(density) { strokeWidth.toPx() },
                    progressFraction = animatedProgress,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(progressBarHeight)
                        .align(Alignment.CenterStart)
                )
            }

            Box(
                modifier = Modifier
                    .size(touchTargetSize)
                    .align(Alignment.CenterStart)
                    .graphicsLayer {
                        val displayedProgress = animatedProgress.value.coerceIn(0f, 1f)
                        val displayedOffset = if (isHandleInDrag) {
                            handleOffset
                        } else {
                            progressToOffset(displayedProgress, barWidth, isLtr)
                        }
                        translationX = displayedOffset - size.width / 2f
                    },
                contentAlignment = Alignment.Center,
            ) {
                SeekBarHandle(
                    modifier = Modifier
                        .size(handleSize)
                        .clip(CircleShape)
                        .background(color = MaterialTheme.colorScheme.primary)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatSeekTime((duration.coerceAtLeast(0L).toDouble() * progressFraction).toLong()),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = formatSeekTime(duration.coerceAtLeast(0L)),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun FilledSeekBarSegment(
    color: Color,
    progressFraction: State<Float>,
    enableWaving: Boolean = true,
    waveBackwards: Boolean = false,
    waveWidth: Float? = null,
    strokeWidth: Float = 10f,
    modifier: Modifier = Modifier
) {
    var canvasHeight by remember {
        mutableFloatStateOf(0f)
    }
    val waveHeight = animateFloatAsState(
        targetValue = if (enableWaving) canvasHeight * 0.45f else 0f,
        animationSpec = tween(durationMillis = 180, easing = LinearEasing),
        label = "wave-height"
    )

    val offset = if (enableWaving) {
        val infiniteTransition = rememberInfiniteTransition(label = "infinite-transition")
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = (if (waveBackwards) {
                waveWidth ?: canvasHeight / 1.5f
            } else {
                -(waveWidth ?: canvasHeight / 1.5f)
            }) * 2 * PI.toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(2000, easing = LinearEasing)
            ),
            label = "wave-offset"
        )
    } else {
        remember { mutableFloatStateOf(0f) }
    }

    val path = remember { Path() }

    Canvas(modifier = modifier
        .onGloballyPositioned {
            canvasHeight = it.size.height.toFloat()
        }
    ) {

        path.rewind()
        val currentWaveWidth = (waveWidth ?: size.height / 1.5f).coerceAtLeast(1f)
        val currentWaveHeight = waveHeight.value
        val currentOffset = offset.value
        path.moveTo(
            x = 0f,
            y = size.height / 2 + currentWaveHeight * cos(-currentOffset / currentWaveWidth) / 2
        )
        for (i in 0..size.width.toInt()) {
            path.lineTo(
                x = i.toFloat(),
                y = size.height / 2 + currentWaveHeight *
                        cos((i.toFloat() - currentOffset) / currentWaveWidth) / 2
            )
        }

        clipRect(right = size.width * progressFraction.value.coerceIn(0f, 1f)) {
            drawPath(
                path = path,
                color = color,
                style = Stroke(
                    width = strokeWidth,
                    cap = StrokeCap.Round
                )
            )
        }
    }
}

@Composable
fun RestSeekBarSegment(
    color: Color,
    progressFraction: State<Float>,
    strokeWidth: Float = 10f,
    modifier: Modifier = Modifier
) {
    val path = remember { Path() }
    Canvas(modifier = modifier) {
        path.rewind()
        path.moveTo(x = size.width * progressFraction.value.coerceIn(0f, 1f), y = size.height / 2)
        path.lineTo(x = size.width, y = size.height / 2)

        drawPath(
            path = path,
            color = color,
            style = Stroke(
                width = strokeWidth,
                cap = StrokeCap.Round
            )
        )
    }
}

@Composable
fun SeekBarHandle(modifier: Modifier = Modifier) {
    Box(modifier = modifier)
}

private fun progressToOffset(progress: Float, width: Float, isLtr: Boolean): Float =
    if (isLtr) progress.coerceIn(0f, 1f) * width
    else (1f - progress.coerceIn(0f, 1f)) * width

private fun offsetToProgress(offset: Float, width: Float, isLtr: Boolean): Float {
    if (width <= 0f) return 0f
    val physicalFraction = (offset / width).coerceIn(0f, 1f)
    return if (isLtr) physicalFraction else 1f - physicalFraction
}

private fun formatSeekTime(milliseconds: Long): String {
    val totalSeconds = milliseconds.coerceAtLeast(0L) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds / 60L) % 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "${hours.toString().padStart(2, '0')}:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    } else {
        "${(totalSeconds / 60L).toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    }
}
