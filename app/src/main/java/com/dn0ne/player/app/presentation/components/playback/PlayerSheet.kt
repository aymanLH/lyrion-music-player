package com.dn0ne.player.app.presentation.components.playback

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShapeDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntSize
import android.util.Log
import com.dn0ne.player.BuildConfig
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.dn0ne.player.R
import com.dn0ne.player.app.domain.playback.RepeatMode
import com.dn0ne.player.app.domain.track.Playlist
import com.dn0ne.player.app.domain.track.Track
import com.dn0ne.player.app.presentation.components.ArtworkMeshBackdrop
import com.dn0ne.player.app.presentation.components.CoverArt
import com.dn0ne.player.app.presentation.components.LocalAlbumCoverBackdropActive
import com.dn0ne.player.app.presentation.components.LocalArtworkBackdropDarkTheme
import com.dn0ne.player.app.presentation.components.LocalResolvedArtworkBackdrop
import com.dn0ne.player.app.presentation.components.AnimatedPlayPauseIcon
import com.dn0ne.player.app.presentation.components.pressScale
import com.dn0ne.player.app.presentation.components.artworkBottomFade
import com.dn0ne.player.app.presentation.components.TrackMenuButton
import com.dn0ne.player.app.presentation.components.isSystemInLandscapeOrientation
import com.dn0ne.player.app.presentation.components.settings.Theme
import com.dn0ne.player.core.data.Settings
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlayerSheet(
    playbackStateFlow: StateFlow<PlaybackState>,
    canShowJumpButtons: Boolean,
    onPlayerExpandedChange: (Boolean) -> Unit,
    onLyricsSheetExpandedChange: (Boolean) -> Unit,
    onPlayClick: () -> Unit,
    onPauseClick: () -> Unit,
    onSeekToNextClick: () -> Unit,
    onSeekToPreviousClick: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onReset: () -> Unit,
    onShuffleClick: () -> Unit,
    onRepeatModeClick: () -> Unit,
    onCoverArtLoaded: (String, ImageBitmap?) -> Unit,
    onSeekToQueueIndex: (Int) -> Unit,
    onPlayNextClick: () -> Unit,
    onAddToQueueClick: () -> Unit,
    onAddToPlaylistClick: () -> Unit,
    onViewTrackInfoClick: () -> Unit,
    onGoToAlbumClick: () -> Unit,
    onGoToArtistClick: () -> Unit,
    onLyricsClick: () -> Unit,
    onPasteLyricsClick: () -> Unit,
    onPickLyricsClick: () -> Unit,
    onFetchLyricsFromRemoteClick: () -> Unit,
    onRemoveFromQueueClick: (Int) -> Unit,
    onReorderingQueue: (Int, Int) -> Unit,
    onTrackClick: (Track, Playlist) -> Unit,
    settings: Settings,
    modifier: Modifier = Modifier
) {
    val playbackState by playbackStateFlow.collectAsState()
    val floatingMiniPlayer by settings.floatingMiniPlayer.collectAsState()
    val floatingMiniPlayerHeight by settings.floatingMiniPlayerHeight.collectAsState()
    val glassMiniPlayer by settings.glassMiniPlayer.collectAsState()
    val isExpanded by remember {
        derivedStateOf {
            playbackState.isPlayerExpanded
        }
    }
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val thresholdY = with(density) { 200.dp.toPx() }
    val decay = rememberSplineBasedDecay<Float>()
    val translationY = remember {
        Animatable(0f).apply {
            if (isExpanded) {
                updateBounds(
                    lowerBound = 0f,
                    upperBound = thresholdY
                )
            } else {
                updateBounds(
                    lowerBound = -thresholdY,
                    upperBound = thresholdY
                )
            }
        }
    }
    val draggableState = rememberDraggableState { dragAmount ->
        coroutineScope.launch {
            translationY.snapTo(
                translationY.value + (dragAmount * (1 - (translationY.value / thresholdY).absoluteValue))
            )
        }
    }

    AnimatedContent(
        targetState = isExpanded,
        label = "player-content",
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (!isExpanded && floatingMiniPlayer) {
                    Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                } else Modifier
            )
            .graphicsLayer {
                this.translationY = translationY.value

                val cornerRadius =
                    lerp(0.dp, 36.dp, this.translationY.absoluteValue / (thresholdY * 0.5f))
                this.clip = true
                this.shape = if (isExpanded) {
                    RoundedCornerShape(cornerRadius)
                } else {
                    RoundedCornerShape(
                        topStart = 36.dp,
                        topEnd = 36.dp,
                        bottomStart = if (floatingMiniPlayer) 36.dp else cornerRadius,
                        bottomEnd = if (floatingMiniPlayer) 36.dp else cornerRadius
                    )
                }
            }
            .draggable(
                state = draggableState,
                orientation = Orientation.Vertical,
                onDragStopped = { velocity ->
                    val decayY = decay.calculateTargetValue(
                        initialValue = translationY.value,
                        initialVelocity = velocity
                    )

                    coroutineScope.launch {
                        if (!isExpanded) {
                            val shouldStopPlayback = decayY > thresholdY * .5f
                            if (shouldStopPlayback) {
                                onReset()
                                return@launch
                            }
                        }

                        val shouldChangeExpandedState = decayY.absoluteValue > (thresholdY * 0.5f)
                        if (shouldChangeExpandedState) {
                            onPlayerExpandedChange(!isExpanded)
                            translationY.apply {
                                animateTo(0f)
                                if (isExpanded) {
                                    updateBounds(
                                        lowerBound = 0f,
                                        upperBound = thresholdY
                                    )
                                } else {
                                    updateBounds(
                                        lowerBound = -thresholdY,
                                        upperBound = thresholdY
                                    )
                                }
                            }
                        } else {
                            translationY.animateTo(0f)
                        }
                    }
                }
            )
            .background(
                color = if (isExpanded) {
                    MaterialTheme.colorScheme.surfaceContainer
                } else if (glassMiniPlayer) {
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.12f)
                } else {
                    Color.White.copy(alpha = 0.14f)
                        .compositeOver(MaterialTheme.colorScheme.background)
                }
            )

    ) { state ->
        DisposableEffect(state) {
            val layout = if (state) "expanded" else "compact"
            if (BuildConfig.DEBUG) {
                Log.d("YT_DEBUG", "PlayerSheet layout enter=$layout currentIndex=${playbackState.currentMediaItemIndex}")
            }
            onDispose {
                if (BuildConfig.DEBUG) {
                    Log.d("YT_DEBUG", "PlayerSheet layout exit=$layout")
                }
            }
        }
        when (state) {
            false -> {
                BottomPlayer(
                    playbackStateFlow = playbackStateFlow,
                    isFloating = floatingMiniPlayer,
                    glass = glassMiniPlayer,
                    floatingMiniPlayerHeight = floatingMiniPlayerHeight.dp,
                    onClick = {
                        onPlayerExpandedChange(true)
                        translationY.updateBounds(
                            lowerBound = 0f,
                            upperBound = thresholdY
                        )
                    },
                    onPlayClick = onPlayClick,
                    onPauseClick = onPauseClick,
                    onSeekToNextClick = onSeekToNextClick,
                    onSeekToPreviousClick = onSeekToPreviousClick,
                    onCoverArtLoaded = onCoverArtLoaded,
                    onSeekToQueueIndex = onSeekToQueueIndex
                )
            }

            true -> {
                val appearance by settings.appearance.collectAsState()
                val amoledDarkTheme by settings.amoledDarkTheme.collectAsState()
                val isDarkTheme = when (appearance) {
                    Theme.Appearance.System -> isSystemInDarkTheme()
                    Theme.Appearance.Light -> false
                    Theme.Appearance.Dark -> true
                }

                ExpandedPlayer(
                    playbackStateFlow = playbackStateFlow,
                    canShowJumpButtons = canShowJumpButtons,
                    onSeekTo = onSeekTo,
                    onPauseClick = onPauseClick,
                    onPlayClick = onPlayClick,
                    onSeekToNextClick = onSeekToNextClick,
                    onSeekToPreviousClick = onSeekToPreviousClick,
                    onHideClick = {
                        onPlayerExpandedChange(false)
                        translationY.updateBounds(
                            lowerBound = -thresholdY,
                            upperBound = 0f
                        )
                    },
                    onShuffleClick = onShuffleClick,
                    onRepeatModeClick = onRepeatModeClick,
                    onCoverArtLoaded = onCoverArtLoaded,
                    onSeekToQueueIndex = onSeekToQueueIndex,
                    onPlayNextClick = onPlayNextClick,
                    onAddToQueueClick = onAddToQueueClick,
                    onAddToPlaylistClick = onAddToPlaylistClick,
                    onViewTrackInfoClick = onViewTrackInfoClick,
                    onGoToAlbumClick = onGoToAlbumClick,
                    onGoToArtistClick = onGoToArtistClick,
                    onLyricsSheetExpandedChange = onLyricsSheetExpandedChange,
                    onLyricsClick = onLyricsClick,
                    onPasteLyricsClick = onPasteLyricsClick,
                    onPickLyricsClick = onPickLyricsClick,
                    onFetchLyricsFromRemoteClick = onFetchLyricsFromRemoteClick,
                    lyricsTextStyle = MaterialTheme.typography.headlineMedium
                        .copy(
                            fontSize = settings.lyricsFontSize,
                            lineHeight = settings.lyricsLineHeight,
                            letterSpacing = settings.lyricsLetterSpacing,
                            textAlign = settings.lyricsAlignment,
                            fontWeight = FontWeight(settings.lyricsFontWeight),
                        ),
                    lyricsContainerColor = when {
                        settings.useDarkPaletteOnLyricsSheet && !isDarkTheme -> {
                            MaterialTheme.colorScheme.primary
                        }

                        else -> {
                            if (!amoledDarkTheme) {
                                MaterialTheme.colorScheme.inversePrimary
                            } else {
                                MaterialTheme.colorScheme.background
                            }
                        }
                    },
                    lyricsContentColor = when {
                        settings.useDarkPaletteOnLyricsSheet && !isDarkTheme -> {
                            MaterialTheme.colorScheme.surface
                        }
                        else -> MaterialTheme.colorScheme.inverseSurface
                    },
                    onRemoveFromQueueClick = onRemoveFromQueueClick,
                    onReorderingQueue = onReorderingQueue,
                    onTrackClick = onTrackClick,
                    modifier = Modifier.clickable(
                        onClick = {},
                        interactionSource = null,
                        indication = null
                    )
                )
            }
        }
    }
}

@Composable
fun BottomPlayer(
    playbackStateFlow: StateFlow<PlaybackState>,
    isFloating: Boolean,
    glass: Boolean,
    floatingMiniPlayerHeight: Dp,
    onClick: () -> Unit,
    onPlayClick: () -> Unit,
    onPauseClick: () -> Unit,
    onSeekToNextClick: () -> Unit,
    onSeekToPreviousClick: () -> Unit,
    onCoverArtLoaded: (String, ImageBitmap?) -> Unit,
    onSeekToQueueIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    // Let the artwork follow the floating bar height so a taller bar does not
    // leave a small cover floating in empty space.
    val coverArtSize = if (isFloating) {
        (floatingMiniPlayerHeight - 24.dp).coerceIn(40.dp, 88.dp)
    } else {
        48.dp
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .pressScale(interactionSource, pressedScale = 0.985f)
            .clickable(interactionSource = interactionSource, indication = LocalIndication.current) {
                onClick()
            }
    ) {
        if (glass) {
            val backdrop = LocalResolvedArtworkBackdrop.current?.fullBlur
            if (backdrop != null) {
                Image(
                    painter = remember(backdrop) { BitmapPainter(backdrop) },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                    alpha = 0.62f,
                )
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.48f))
                    .border(
                        width = 0.7.dp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                        shape = if (isFloating) RoundedCornerShape(36.dp) else RoundedCornerShape(
                            topStart = 36.dp,
                            topEnd = 36.dp,
                        ),
                    )
            )
        }
        val playbackState by playbackStateFlow.collectAsState()
        val currentTrack by remember {
            derivedStateOf {
                playbackState.currentTrack!!
            }
        }
        val isPlaying by remember {
            derivedStateOf {
                playbackState.isPlaying
            }
        }
        val position by remember {
            derivedStateOf {
                playbackState.position
            }
        }
        val progress by animateFloatAsState(
            targetValue = (position.toFloat() / currentTrack.duration.coerceAtLeast(1)).coerceIn(0f, 1f),
            animationSpec = tween(durationMillis = 800, easing = LinearEasing),
            label = "bottom-player-progress",
        )

        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = progress
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                }
                .background(
                    color = Color.White.copy(alpha = 0.20f)
                        .compositeOver(MaterialTheme.colorScheme.background)
                )
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isFloating) {
                        Modifier.height(floatingMiniPlayerHeight)
                    } else {
                        Modifier.navigationBarsPadding()
                    }
                )
                .padding(
                    horizontal = 28.dp,
                    vertical = if (isFloating) 0.dp else 28.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(0.7f)
            ) {
                    PlayerCoverPager(
                        playbackState = playbackState,
                        onCoverArtLoaded = onCoverArtLoaded,
                        onSeekToQueueIndex = onSeekToQueueIndex,
                        modifier = Modifier.size(coverArtSize).clip(ShapeDefaults.Small)
                    )

                    Spacer(modifier = Modifier.width(16.dp))

                    Column {
                        val context = LocalContext.current
                        Text(
                            text = currentTrack.title
                                ?: context.resources.getString(R.string.unknown_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.basicMarquee()
                        )
                        Text(
                            text = currentTrack.artist
                                ?: context.resources.getString(R.string.unknown_artist),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.basicMarquee()
                        )
                    }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                val transportSource = remember { MutableInteractionSource() }
                IconButton(
                    onClick = if (isPlaying) onPauseClick else onPlayClick,
                    interactionSource = transportSource,
                    modifier = Modifier.pressScale(
                        transportSource,
                        pressedScale = 0.86f,
                        dampingRatio = 0.54f,
                        stiffness = 720f,
                    ),
                ) {
                    AnimatedPlayPauseIcon(isPlaying, MaterialTheme.colorScheme.onSurface)
                }

                val nextSource = remember { MutableInteractionSource() }
                IconButton(
                    onClick = onSeekToNextClick,
                    interactionSource = nextSource,
                    modifier = Modifier.pressScale(
                        nextSource,
                        pressedScale = 0.90f,
                        dampingRatio = 0.58f,
                        stiffness = 620f,
                    ),
                ) {
                    val layoutDirection = LocalLayoutDirection.current
                    val isRtl = layoutDirection == LayoutDirection.Rtl
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .size(36.dp)
                            .graphicsLayer {
                                if (isRtl) {
                                    rotationY = 180f
                                }
                            }
                    )
                }
            }
        }
    }
}

@Composable
fun ExpandedPlayer(
    playbackStateFlow: StateFlow<PlaybackState>,
    canShowJumpButtons: Boolean,
    onPlayClick: () -> Unit,
    onPauseClick: () -> Unit,
    onSeekToNextClick: () -> Unit,
    onSeekToPreviousClick: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onHideClick: () -> Unit,
    onShuffleClick: () -> Unit,
    onRepeatModeClick: () -> Unit,
    onCoverArtLoaded: (String, ImageBitmap?) -> Unit,
    onSeekToQueueIndex: (Int) -> Unit,
    onPlayNextClick: () -> Unit,
    onAddToQueueClick: () -> Unit,
    onAddToPlaylistClick: () -> Unit,
    onViewTrackInfoClick: () -> Unit,
    onGoToAlbumClick: () -> Unit,
    onGoToArtistClick: () -> Unit,
    onLyricsSheetExpandedChange: (Boolean) -> Unit,
    onLyricsClick: () -> Unit,
    onPasteLyricsClick: () -> Unit,
    onPickLyricsClick: () -> Unit,
    onFetchLyricsFromRemoteClick: () -> Unit,
    lyricsTextStyle: TextStyle,
    lyricsContainerColor: Color,
    lyricsContentColor: Color,
    onRemoveFromQueueClick: (Int) -> Unit,
    onReorderingQueue: (Int, Int) -> Unit,
    onTrackClick: (Track, Playlist) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler {
        onHideClick()
    }

    val playbackState by playbackStateFlow.collectAsState()
    val showLyricsSheet by remember {
        derivedStateOf {
            playbackState.isLyricsSheetExpanded
        }
    }
    var showQueue by remember {
        mutableStateOf(false)
    }
    var showSleepTimerSheet by remember {
        mutableStateOf(false)
    }

    val useAlbumCoverBackdrop = LocalAlbumCoverBackdropActive.current
    val resolvedArtworkBackdrop = LocalResolvedArtworkBackdrop.current
    val isDarkBackdrop = LocalArtworkBackdropDarkTheme.current
    val topBarIconTint = if (useAlbumCoverBackdrop) {
        if (isDarkBackdrop) Color.White.copy(alpha = 0.92f) else MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box {
        if (useAlbumCoverBackdrop && !isSystemInLandscapeOrientation()) {
            BoxWithConstraints(
                modifier = modifier
                    .fillMaxSize()
                    .clickable(
                        onClick = {},
                        interactionSource = null,
                        indication = null
                    )
            ) {
                val context = LocalContext.current
                val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                val coverTopOffset = (statusBarTop - 4.dp).coerceAtLeast(0.dp)
                val coverHeight = maxWidth * 1.06f
                val seamHeight = coverTopOffset + coverHeight * 0.90f
                val currentTrack by remember {
                    derivedStateOf { playbackState.currentTrack!! }
                }
                val topLum = resolvedArtworkBackdrop?.topLuminance ?: 0f
                val topBrightFactor = ((topLum - 0.35f) / 0.65f).coerceIn(0f, 1f)
                val topScrimPeak = if (isDarkBackdrop) 0.36f + topBrightFactor * 0.36f else 0.36f
                val topScrimMid = if (isDarkBackdrop) 0.20f + topBrightFactor * 0.34f else 0.20f
                val topScrimHeight = (128f + topBrightFactor * 36f).dp

                // 1. BitChord's seam-anchored mesh backdrop filling the entire player.
                ArtworkMeshBackdrop(
                    mesh = resolvedArtworkBackdrop?.mesh,
                    isDarkTheme = isDarkBackdrop,
                    seam = { seamHeight },
                    fallback = MaterialTheme.colorScheme.surface,
                    overallLuminance = resolvedArtworkBackdrop?.overallLuminance ?: 0f,
                    modifier = Modifier.fillMaxSize(),
                )

                // 2. Full-bleed edge-to-edge album cover aligned cleanly with the top bar
                // buttons and expanded just slightly so all sides remain visible and fade seamlessly.
                PlayerCoverPager(
                    playbackState = playbackState,
                    onCoverArtLoaded = onCoverArtLoaded,
                    onSeekToQueueIndex = onSeekToQueueIndex,
                    fillBounds = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = coverTopOffset)
                        .height(coverHeight)
                        .align(Alignment.TopCenter)
                        .artworkBottomFade(fraction = 0.40f, topFraction = 0.05f),
                )

                // Adaptive top gradient so the top buttons stay crisp even on bright/whitish covers.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(topScrimHeight)
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                0f to (if (isDarkBackdrop) Color.Black else Color.White).copy(alpha = topScrimPeak),
                                0.58f to (if (isDarkBackdrop) Color.Black else Color.White).copy(alpha = topScrimMid),
                                1f to Color.Transparent,
                            )
                        )
                )

                // 3. Exact same top bar buttons & position.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .safeDrawingPadding()
                        .padding(horizontal = 28.dp)
                        .padding(top = 16.dp)
                        .align(Alignment.TopCenter),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = onHideClick) {
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = context.resources.getString(R.string.close_player_sheet),
                            tint = topBarIconTint
                        )
                    }

                    Row {
                        IconButton(onClick = { showQueue = true }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = context.resources.getString(R.string.show_queue),
                                tint = topBarIconTint
                            )
                        }

                        IconButton(
                            onClick = {
                                onLyricsSheetExpandedChange(true)
                                onLyricsClick()
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lyrics,
                                contentDescription = context.resources.getString(R.string.show_lyrics),
                                tint = topBarIconTint
                            )
                        }

                        IconButton(onClick = onShuffleClick) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = context.resources.getString(R.string.shuffle_toggle),
                                tint = if (playbackState.shuffleEnabled) {
                                    topBarIconTint
                                } else {
                                    topBarIconTint.copy(alpha = 0.38f)
                                }
                            )
                        }

                        IconButton(onClick = onRepeatModeClick) {
                            Icon(
                                imageVector = if (playbackState.repeatMode == RepeatMode.RepeatOne) {
                                    Icons.Rounded.RepeatOne
                                } else {
                                    Icons.Rounded.Repeat
                                },
                                contentDescription = context.resources.getString(R.string.repeat_mode_toggle),
                                tint = if (playbackState.repeatMode == RepeatMode.Off) {
                                    topBarIconTint.copy(alpha = 0.38f)
                                } else {
                                    topBarIconTint
                                }
                            )
                        }

                        TrackMenuButton(
                            onPlayNextClick = onPlayNextClick,
                            onAddToQueueClick = onAddToQueueClick,
                            onAddToPlaylistClick = onAddToPlaylistClick,
                            onViewTrackInfoClick = onViewTrackInfoClick,
                            onGoToAlbumClick = onGoToAlbumClick,
                            onGoToArtistClick = onGoToArtistClick,
                            onSleepTimerClick = {
                                showSleepTimerSheet = true
                            },
                            iconTint = topBarIconTint,
                        )
                    }
                }

                // 4. Keep title, artist, slider, and controls at their EXACT original position
                // by mirroring the original centered Column geometry with a cover-sized spacer.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                        .padding(horizontal = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Spacer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                        )

                        Spacer(modifier = Modifier.height(28.dp))

                        AnimatedContent(
                            targetState = currentTrack,
                            label = "title-artist-text-animation",
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            modifier = Modifier.fillMaxWidth()
                        ) { track ->
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = track.title
                                        ?: context.resources.getString(R.string.unknown_title),
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isDarkBackdrop) Color.White else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.basicMarquee()
                                )

                                Text(
                                    text = track.artist
                                        ?: context.resources.getString(R.string.unknown_artist),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (isDarkBackdrop) {
                                        Color.White.copy(alpha = 0.78f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.basicMarquee()
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        PlaybackControl(
                            playbackStateFlow = playbackStateFlow,
                            onPlayClick = onPlayClick,
                            onPauseClick = onPauseClick,
                            onSeekTo = onSeekTo,
                            onSeekToNextClick = onSeekToNextClick,
                            onSeekToPreviousClick = onSeekToPreviousClick,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        } else {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(color = MaterialTheme.colorScheme.surface)
                .safeDrawingPadding()
                .padding(horizontal = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            val context = LocalContext.current
            if (!isSystemInLandscapeOrientation()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp)
                        .align(Alignment.TopCenter),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = onHideClick
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = context.resources.getString(R.string.close_player_sheet),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }


                    Row {
                        IconButton(
                            onClick = {
                                showQueue = true
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = context.resources.getString(R.string.show_queue),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        IconButton(
                            onClick = {
                                onLyricsSheetExpandedChange(true)
                                onLyricsClick()
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lyrics,
                                contentDescription = context.resources.getString(R.string.show_lyrics),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        IconButton(
                            onClick = onShuffleClick
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = context.resources.getString(R.string.shuffle_toggle),
                                tint = if (playbackState.shuffleEnabled) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                }
                            )
                        }

                        IconButton(
                            onClick = onRepeatModeClick
                        ) {
                            Icon(
                                imageVector = if (playbackState.repeatMode == RepeatMode.RepeatOne) {
                                    Icons.Rounded.RepeatOne
                                } else {
                                    Icons.Rounded.Repeat
                                },
                                contentDescription = context.resources.getString(R.string.repeat_mode_toggle),
                                tint = if (playbackState.repeatMode == RepeatMode.Off) {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }

                        TrackMenuButton(
                            onPlayNextClick = onPlayNextClick,
                            onAddToQueueClick = onAddToQueueClick,
                            onAddToPlaylistClick = onAddToPlaylistClick,
                            onViewTrackInfoClick = onViewTrackInfoClick,
                            onGoToAlbumClick = onGoToAlbumClick,
                            onGoToArtistClick = onGoToArtistClick,
                            onSleepTimerClick = {
                                showSleepTimerSheet = true
                            },
                            iconTint = topBarIconTint,
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    val currentTrack by remember {
                        derivedStateOf {
                            playbackState.currentTrack!!
                        }
                    }

                    PlayerCoverPager(
                        playbackState = playbackState,
                        onCoverArtLoaded = onCoverArtLoaded,
                        onSeekToQueueIndex = onSeekToQueueIndex,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(ShapeDefaults.Large)
                    )

                    Spacer(modifier = Modifier.height(28.dp))

                    AnimatedContent(
                        targetState = currentTrack,
                        label = "title-artist-text-animation",
                        transitionSpec = {
                            fadeIn() togetherWith fadeOut()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { track ->
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            val context = LocalContext.current
                            Text(
                                text = track.title
                                    ?: context.resources.getString(R.string.unknown_title),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.basicMarquee()
                            )

                            Text(
                                text = track.artist
                                    ?: context.resources.getString(R.string.unknown_artist),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.basicMarquee()
                            )
                        }

                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    PlaybackControl(
                        playbackStateFlow = playbackStateFlow,
                        onPlayClick = onPlayClick,
                        onPauseClick = onPauseClick,
                        onSeekTo = onSeekTo,
                        onSeekToNextClick = onSeekToNextClick,
                        onSeekToPreviousClick = onSeekToPreviousClick,
                        modifier = Modifier
                            .fillMaxWidth()
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {

                    val currentTrack by remember {
                        derivedStateOf {
                            playbackState.currentTrack!!
                        }
                    }
                    PlayerCoverPager(
                        playbackState = playbackState,
                        onCoverArtLoaded = onCoverArtLoaded,
                        onSeekToQueueIndex = onSeekToQueueIndex,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(start = 28.dp)
                            .padding(vertical = 28.dp)
                            .clip(ShapeDefaults.ExtraLarge)
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 16.dp)
                                .padding(horizontal = 16.dp)
                                .align(Alignment.TopCenter),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            IconButton(
                                onClick = onHideClick
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ExpandMore,
                                    contentDescription = context.resources.getString(R.string.close_player_sheet),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }


                            Row {
                                IconButton(
                                    onClick = {
                                        showQueue = true
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                        contentDescription = context.resources.getString(R.string.show_queue),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        onLyricsSheetExpandedChange(true)
                                        onLyricsClick()
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lyrics,
                                        contentDescription = context.resources.getString(R.string.show_lyrics),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                IconButton(
                                    onClick = onShuffleClick
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Shuffle,
                                        contentDescription = context.resources.getString(R.string.shuffle_toggle),
                                        tint = if (playbackState.shuffleEnabled) {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                        }
                                    )
                                }

                                IconButton(
                                    onClick = onRepeatModeClick
                                ) {
                                    Icon(
                                        imageVector = if (playbackState.repeatMode == RepeatMode.RepeatOne) {
                                            Icons.Rounded.RepeatOne
                                        } else {
                                            Icons.Rounded.Repeat
                                        },
                                        contentDescription = context.resources.getString(R.string.repeat_mode_toggle),
                                        tint = if (playbackState.repeatMode == RepeatMode.Off) {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }

                                TrackMenuButton(
                                    onPlayNextClick = onPlayNextClick,
                                    onAddToQueueClick = onAddToQueueClick,
                                    onAddToPlaylistClick = onAddToPlaylistClick,
                                    onViewTrackInfoClick = onViewTrackInfoClick,
                                    onGoToAlbumClick = onGoToAlbumClick,
                                    onGoToArtistClick = onGoToArtistClick,
                                    onSleepTimerClick = {
                                        showSleepTimerSheet = true
                                    }
                                )
                            }
                        }

                        Column(
                            modifier = Modifier
                                .offset(y = 28.dp)
                                .padding(horizontal = 28.dp)
                                .fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            AnimatedContent(
                                targetState = currentTrack,
                                label = "title-artist-text-animation",
                                transitionSpec = {
                                    fadeIn() togetherWith fadeOut()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { track ->
                                Column(
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    val context = LocalContext.current
                                    Text(
                                        text = track.title
                                            ?: context.resources.getString(R.string.unknown_title),
                                        style = MaterialTheme.typography.displaySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.basicMarquee()
                                    )

                                    Text(
                                        text = track.artist
                                            ?: context.resources.getString(R.string.unknown_artist),
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.basicMarquee()
                                    )
                                }

                            }

                            Spacer(modifier = Modifier.height(20.dp))

                            PlaybackControl(
                                playbackStateFlow = playbackStateFlow,
                                onPlayClick = onPlayClick,
                                onPauseClick = onPauseClick,
                                onSeekTo = onSeekTo,
                                onSeekToNextClick = onSeekToNextClick,
                                onSeekToPreviousClick = onSeekToPreviousClick,
                                modifier = Modifier
                                    .fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
        }

        AnimatedVisibility(
            visible = showLyricsSheet,
            enter = fadeIn(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) + slideInVertically(
                initialOffsetY = { it / 10 }),
            exit = fadeOut(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) + slideOutVertically(
                targetOffsetY = { it / 10 }),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            LyricsSheet(
                playbackStateFlow = playbackStateFlow,
                lyricsTextStyle = lyricsTextStyle,
                onBackClick = {
                    onLyricsSheetExpandedChange(false)
                },
                onPlayClick = onPlayClick,
                onPauseClick = onPauseClick,
                containerColor = lyricsContainerColor,
                contentColor = lyricsContentColor,
                onSeekTo = onSeekTo,
                onPasteLyricsClick = onPasteLyricsClick,
                onPickLyricsClick = onPickLyricsClick,
                onFetchLyricsFromRemoteClick = onFetchLyricsFromRemoteClick,
                modifier = Modifier.fillMaxSize()
            )
        }

        AnimatedVisibility(
            visible = showQueue,
            enter = fadeIn(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) + slideInVertically(
                initialOffsetY = { it / 10 }),
            exit = fadeOut(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) + slideOutVertically(
                targetOffsetY = { it / 10 }),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            val playlist by remember {
                derivedStateOf {
                    playbackState.playlist
                }
            }
            val currentTrack by remember {
                derivedStateOf {
                    playbackState.currentTrack
                }
            }

            val listState = rememberLazyListState(
                // Open the queue at the playing track so it is visible right
                // away, while still allowing the user to scroll up to previous
                // tracks and down to upcoming ones.
                initialFirstVisibleItemIndex = playbackState.currentMediaItemIndex.coerceIn(
                    0,
                    ((playlist?.trackList?.size ?: 0) - 1).coerceAtLeast(0)
                )
            )
            Queue(
                listState = listState,
                playlist = playlist,
                currentTrack = currentTrack,
                canShowJumpButtons = canShowJumpButtons,
                onRemoveFromQueueClick = onRemoveFromQueueClick,
                onReorderingQueue = onReorderingQueue,
                onTrackClick = onTrackClick,
                onBackClick = {
                    showQueue = false
                }
            )
        }

        if (showSleepTimerSheet) {
            SleepTimerBottomSheet(
                onDismissRequest = {
                    showSleepTimerSheet = false
                }
            )
        }

    }
}

/**
 * Keeps the cover pager visually stable when the queue order changes.
 *
 * Shuffle/restore reorders the queue and changes the current item index. If the
 * pager simply followed the new index it would jump to a different page, briefly
 * showing a neighbouring cover and reloading the artwork. Instead we rotate the
 * pager's data by an offset so the playing track stays on the page that is
 * already on screen. The rotation is transparent to the user because every page
 * still maps to a real queue index; only the scroll offset changes.
 */
private class PagerRotationState {
    private var lastQueueOrderSignature: String? = null
    private var lastTrackUri: String? = null
    private var offset: Int = 0

    fun offsetFor(
        queueOrderSignature: String,
        trackUri: String?,
        currentQueueIndex: Int,
        currentPage: Int,
        size: Int
    ): Int {
        if (size <= 0) {
            lastQueueOrderSignature = queueOrderSignature
            lastTrackUri = trackUri
            offset = 0
            return 0
        }

        val orderChanged =
            lastQueueOrderSignature != null && queueOrderSignature != lastQueueOrderSignature
        val trackChanged = trackUri != lastTrackUri

        if (orderChanged && !trackChanged && currentQueueIndex in 0 until size) {
            // Same song is still playing but the queue order changed: keep the
            // song on the page it is already displayed on.
            val anchorPage = currentPage.coerceIn(0, size - 1)
            offset = ((currentQueueIndex - anchorPage) % size + size) % size
        } else if (orderChanged && trackChanged) {
            // A different queue/song was loaded; align the pager with it.
            offset = 0
        }

        lastQueueOrderSignature = queueOrderSignature
        lastTrackUri = trackUri
        return offset
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlayerCoverPager(
    playbackState: PlaybackState,
    onCoverArtLoaded: (String, ImageBitmap?) -> Unit,
    onSeekToQueueIndex: (Int) -> Unit,
    fillBounds: Boolean = false,
    modifier: Modifier = Modifier
) {
    val queue = playbackState.playlist?.trackList.orEmpty()
    if (queue.isEmpty()) return

    val currentQueueIndex = playbackState.currentMediaItemIndex
        .takeIf { it in queue.indices }
        ?: queue.indexOfFirst { it.uri == playbackState.currentTrack?.uri }
            .takeIf { it >= 0 }
        ?: 0
    val currentTrackUri = playbackState.currentTrack?.uri?.toString()

    // Signature of the real queue order (does not depend on the pager rotation
    // below), used to detect when shuffle/restore reordered the queue.
    val stateQueueSignature = remember(queue) {
        queue.joinToString("\u001f") { "${it.uri}|${it.data}" }
    }

    val pagerState = rememberPagerState(
        initialPage = currentQueueIndex,
        pageCount = { queue.size }
    )

    // Shuffling reorders the queue and makes the playing track the first item.
    // If the pager followed the new indices it would jump across pages, which
    // briefly shows a neighbouring cover and reloads the artwork (the flicker).
    // Instead, rotate the pager data by an offset so the playing track stays on
    // the exact page it is already showing. The rotation is invisible: each
    // page still maps to a real queue index and swiping stays in queue order.
    val rotationState = remember { PagerRotationState() }
    val rotationOffset = remember(
        stateQueueSignature,
        currentTrackUri,
        currentQueueIndex,
        queue.size
    ) {
        rotationState.offsetFor(
            queueOrderSignature = stateQueueSignature,
            trackUri = currentTrackUri,
            currentQueueIndex = currentQueueIndex,
            currentPage = pagerState.currentPage,
            size = queue.size
        )
    }
    val normalizedOffset = if (queue.isEmpty()) {
        0
    } else {
        ((rotationOffset % queue.size) + queue.size) % queue.size
    }
    val pagerQueue = remember(queue, normalizedOffset) {
        List(queue.size) { index -> queue[(index + normalizedOffset) % queue.size] }
    }
    val pageToQueueIndex = remember(queue.size, normalizedOffset) {
        IntArray(queue.size) { index -> (index + normalizedOffset) % queue.size }
    }
    val targetIndex = if (queue.isEmpty()) {
        0
    } else {
        (currentQueueIndex - normalizedOffset + queue.size) % queue.size
    }

    val queueKeys = remember(pagerQueue) {
        val occurrences = mutableMapOf<String, Int>()
        pagerQueue.map { track ->
            val id = track.uri.toString()
            val occurrence = occurrences.getOrDefault(id, 0)
            occurrences[id] = occurrence + 1
            "$id#$occurrence"
        }
    }
    val queueSignature = remember(queueKeys) { queueKeys.joinToString("\u001f") }
    val direction = LocalLayoutDirection.current
    val context = LocalContext.current
    val imageLoader = remember(context) { SingletonImageLoader.get(context) }
    val bitmaps = remember { mutableStateMapOf<String, ImageBitmap?>() }
    var measuredSize by remember { mutableStateOf(IntSize.Zero) }
    var userDragActive by remember { mutableStateOf(false) }
    var userDragSettlePending by remember { mutableStateOf(false) }
    var dragQueueSignature by remember { mutableStateOf<String?>(null) }
    var pendingUserTarget by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val latestQueueSignature by rememberUpdatedState(queueSignature)
    val latestPagerQueue by rememberUpdatedState(pagerQueue)
    val latestPageToQueueIndex by rememberUpdatedState(pageToQueueIndex)
    val latestCurrentQueueIndex by rememberUpdatedState(currentQueueIndex)
    val callback by rememberUpdatedState(onSeekToQueueIndex)
    val coverCallback by rememberUpdatedState(onCoverArtLoaded)

    DisposableEffect(pagerState) {
        val instance = System.identityHashCode(pagerState)
        if (BuildConfig.DEBUG) {
            Log.d("YT_DEBUG", "CoverPager mounted instance=$instance page=${pagerState.settledPage} target=$targetIndex count=${queue.size}")
        }
        onDispose {
            if (BuildConfig.DEBUG) {
                Log.d("YT_DEBUG", "CoverPager disposed instance=$instance page=${pagerState.settledPage}")
            }
        }
    }

    LaunchedEffect(queueSignature, playbackState.shuffleEnabled, playbackState.repeatMode) {
        if (BuildConfig.DEBUG) {
            Log.d("YT_DEBUG", "CoverPager queue/mode changed shuffle=${playbackState.shuffleEnabled} repeat=${playbackState.repeatMode} target=$targetIndex page=${pagerState.settledPage} keys=$queueSignature")
        }
    }

    LaunchedEffect(pagerState) {
        pagerState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> {
                    userDragActive = true
                    userDragSettlePending = true
                    dragQueueSignature = latestQueueSignature
                    if (BuildConfig.DEBUG) {
                        Log.d("YT_DEBUG", "CoverPager drag start page=${pagerState.currentPage} queue=$queueSignature")
                    }
                }
                is DragInteraction.Stop -> {
                    if (BuildConfig.DEBUG) {
                        Log.d("YT_DEBUG", "CoverPager drag stop page=${pagerState.currentPage} (waiting for settle)")
                    }
                }
                is DragInteraction.Cancel -> {
                    if (BuildConfig.DEBUG) {
                        Log.d("YT_DEBUG", "CoverPager drag cancel page=${pagerState.currentPage} (waiting for settle)")
                    }
                }
            }
        }
    }

    // Commit a swipe only once the pager has actually settled. At DragInteraction.Stop the
    // settle/fling animation has not run yet, so reading settledPage there returns the page
    // the pager was on *before* the swipe. That made the callback select the previous track,
    // leaving the cover one song ahead of playback. A long-lived observer is also important:
    // a one-shot first { !isScrollInProgress } can observe a stale `false` and skip the
    // settle entirely, which delayed the track change until the next swipe.
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.isScrollInProgress }
            .distinctUntilChanged()
            .filter { !it }
            .collect {
                if (!userDragSettlePending) return@collect
                userDragSettlePending = false
                userDragActive = false
                val dragSignature = dragQueueSignature
                dragQueueSignature = null
                val settled = pagerState.currentPage
                if (
                    dragSignature == latestQueueSignature &&
                    settled in latestPageToQueueIndex.indices &&
                    latestPageToQueueIndex[settled] != latestCurrentQueueIndex
                ) {
                    pendingUserTarget = latestQueueSignature to settled
                    if (BuildConfig.DEBUG) {
                        Log.d("YT_DEBUG", "CoverPager user settle page=$settled track=${latestPagerQueue[settled].uri} queue=$latestQueueSignature")
                    }
                    callback(latestPageToQueueIndex[settled])
                } else if (BuildConfig.DEBUG) {
                    Log.d("YT_DEBUG", "CoverPager user settle ignored page=$settled current=$latestCurrentQueueIndex queueChanged=${dragSignature != latestQueueSignature}")
                }
            }
    }

    LaunchedEffect(targetIndex, queueSignature, userDragActive, pendingUserTarget) {
        if (userDragActive) return@LaunchedEffect
        val pending = pendingUserTarget
        if (pending != null) {
            if (pending.first != queueSignature) pendingUserTarget = null
            else if (targetIndex == pending.second) pendingUserTarget = null
            else return@LaunchedEffect
        }
        if (targetIndex !in pagerQueue.indices || pagerState.settledPage == targetIndex) return@LaunchedEffect
        val from = pagerState.settledPage
        val trackId = pagerQueue[targetIndex].uri
        if (kotlin.math.abs(targetIndex - from) == 1) {
            if (BuildConfig.DEBUG) {
                Log.d("YT_DEBUG", "CoverPager external adjacent from=$from to=$targetIndex track=$trackId")
            }
            pagerState.animateScrollToPage(
                targetIndex,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        } else {
            if (BuildConfig.DEBUG) {
                Log.d("YT_DEBUG", "CoverPager external jump from=$from to=$targetIndex track=$trackId")
            }
            pagerState.scrollToPage(targetIndex)
        }
    }

    val settledTrackId = pagerQueue.getOrNull(pagerState.settledPage)?.uri?.toString()
    LaunchedEffect(settledTrackId, pagerState.isScrollInProgress) {
        if (!pagerState.isScrollInProgress) {
            settledTrackId?.let { id ->
                if (bitmaps.containsKey(id)) coverCallback(id, bitmaps[id])
            }
        }
    }

    LaunchedEffect(pagerState.currentPage, measuredSize, queueSignature) {
        if (measuredSize.width <= 0 || measuredSize.height <= 0) return@LaunchedEffect
        listOf(pagerState.currentPage - 1, pagerState.currentPage + 1)
            .mapNotNull(pagerQueue::getOrNull)
            .forEach { track ->
                imageLoader.enqueue(
                    ImageRequest.Builder(context)
                        .data(track.coverArtUri)
                        .size(measuredSize.width, measuredSize.height)
                        .build()
                )
            }
    }

    val flingBehavior = PagerDefaults.flingBehavior(
        state = pagerState,
        pagerSnapDistance = PagerSnapDistance.atMost(1)
    )
    HorizontalPager(
        state = pagerState,
        modifier = modifier.onSizeChanged { measuredSize = it },
        beyondViewportPageCount = 1,
        flingBehavior = flingBehavior,
        reverseLayout = direction == LayoutDirection.Rtl,
        key = { page -> queueKeys[page] }
    ) { page ->
        val track = pagerQueue.getOrNull(page) ?: return@HorizontalPager
        val trackId = track.uri.toString()
        CoverArt(
            uri = track.coverArtUri,
            fillBounds = fillBounds,
            onCoverArtLoaded = { bitmap ->
                bitmaps[trackId] = bitmap
                if (page == pagerState.settledPage && !pagerState.isScrollInProgress) {
                    coverCallback(trackId, bitmap)
                }
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
fun PlaybackControl(
    playbackStateFlow: StateFlow<PlaybackState>,
    onPlayClick: () -> Unit,
    onPauseClick: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekToNextClick: () -> Unit,
    onSeekToPreviousClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val playbackState by playbackStateFlow.collectAsState()
        val position by remember {
            derivedStateOf {
                playbackState.position
            }
        }
        val currentTrack by remember {
            derivedStateOf {
                playbackState.currentTrack!!
            }
        }
        val isPlaying by remember {
            derivedStateOf {
                playbackState.isPlaying
            }
        }

        WavingSeekBar(
            position = position,
            duration = currentTrack.duration.toLong(),
            onPositionChange = {
                onSeekTo(it)
            },
            isPlaying = isPlaying,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val layoutDirection = LocalLayoutDirection.current
            val isRtl = layoutDirection == LayoutDirection.Rtl
            val previousSource = remember { MutableInteractionSource() }
            IconButton(
                onClick = onSeekToPreviousClick,
                interactionSource = previousSource,
                modifier = Modifier.pressScale(
                    previousSource,
                    pressedScale = 0.90f,
                    dampingRatio = 0.58f,
                    stiffness = 620f,
                ).size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(36.dp)
                        .graphicsLayer {
                            if (isRtl) {
                                rotationY = 180f
                            }
                        }
                )
            }

            val playPauseSource = remember { MutableInteractionSource() }
            IconButton(
                onClick = if (isPlaying) onPauseClick else onPlayClick,
                interactionSource = playPauseSource,
                modifier = Modifier.pressScale(
                    playPauseSource,
                    pressedScale = 0.86f,
                    dampingRatio = 0.54f,
                    stiffness = 720f,
                ).size(60.dp)
            ) {
                AnimatedPlayPauseIcon(isPlaying, MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val nextSource = remember { MutableInteractionSource() }
            IconButton(
                onClick = onSeekToNextClick,
                interactionSource = nextSource,
                modifier = Modifier.pressScale(
                    nextSource,
                    pressedScale = 0.90f,
                    dampingRatio = 0.58f,
                    stiffness = 620f,
                ).size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(36.dp)
                        .graphicsLayer {
                            if (isRtl) {
                                rotationY = 180f
                            }
                        }
                )
            }
        }
    }
}
