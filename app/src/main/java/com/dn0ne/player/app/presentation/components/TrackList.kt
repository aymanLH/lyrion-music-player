package com.dn0ne.player.app.presentation.components

import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.dn0ne.player.app.domain.track.Track
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged

val TrackListFadeInSpec = tween<Float>(
    durationMillis = 260,
    easing = FastOutSlowInEasing
)

val TrackListFadeOutSpec = tween<Float>(
    durationMillis = 180,
    easing = FastOutSlowInEasing
)

val TrackListPlacementSpec = spring<IntOffset>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = Spring.StiffnessMediumLow
)

private class TrackListTracker {
    var previousUris: List<Uri> = emptyList()
    var previousUriSet: Set<Uri> = emptySet()
    var wasAtTop: Boolean = true
}

/**
 * Tracks newly inserted songs so they can slide in smoothly without
 * scrolling the list downward when Compose anchors to the previous first item.
 */
@Composable
fun rememberNewlyAddedTrackUris(
    tracks: List<Track>,
    gridState: LazyGridState? = null,
    listState: LazyListState? = null,
): Set<Uri> {
    val tracker = remember { TrackListTracker() }
    var newlyAddedUris by remember { mutableStateOf<Set<Uri>>(emptySet()) }

    LaunchedEffect(gridState, listState) {
        if (gridState != null) {
            snapshotFlow {
                gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset == 0
            }
                .distinctUntilChanged()
                .collect { atTop -> tracker.wasAtTop = atTop }
        } else if (listState != null) {
            snapshotFlow {
                listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
            }
                .distinctUntilChanged()
                .collect { atTop -> tracker.wasAtTop = atTop }
        }
    }

    LaunchedEffect(tracks) {
        val currentUris = tracks.map { it.uri }
        val previousSet = tracker.previousUriSet
        val previousFirstUri = tracker.previousUris.firstOrNull()

        if (previousSet.isNotEmpty()) {
            val added = currentUris.filterNot { it in previousSet }
            if (added.isNotEmpty()) {
                val addedSet = added.toHashSet()
                val prependedCount = if (previousFirstUri != null) {
                    currentUris.indexOfFirst { it == previousFirstUri }
                } else {
                    -1
                }
                val isTopPrepend = prependedCount > 0 &&
                        currentUris.take(prependedCount).all { it in addedSet }

                if (isTopPrepend) {
                    if (gridState != null) {
                        val anchoredToMovedFirst =
                            gridState.firstVisibleItemIndex == prependedCount &&
                                    gridState.firstVisibleItemScrollOffset == 0
                        if (tracker.wasAtTop || anchoredToMovedFirst) {
                            gridState.scrollToItem(0, 0)
                        }
                    } else if (listState != null) {
                        val anchoredToMovedFirst =
                            listState.firstVisibleItemIndex == prependedCount &&
                                    listState.firstVisibleItemScrollOffset == 0
                        if (tracker.wasAtTop || anchoredToMovedFirst) {
                            listState.scrollToItem(0, 0)
                        }
                    }
                }

                newlyAddedUris = newlyAddedUris + addedSet
                tracker.previousUris = currentUris
                tracker.previousUriSet = currentUris.toHashSet()

                delay(550L)
                newlyAddedUris = newlyAddedUris - addedSet
                return@LaunchedEffect
            }
        }

        tracker.previousUris = currentUris
        tracker.previousUriSet = currentUris.toHashSet()
    }

    return newlyAddedUris
}

private fun Modifier.trackInsertAnimation(isNew: Boolean): Modifier = composed {
    if (!isNew) return@composed this

    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        )
    }

    graphicsLayer {
        val value = progress.value
        alpha = value.coerceIn(0f, 1f)
        translationX = -(1f - value) * 32.dp.toPx()
        val scale = 0.96f + 0.04f * value
        scaleX = scale
        scaleY = scale
    }
}

fun LazyListScope.trackList(
    trackList: List<Track>,
    currentTrack: Track?,
    onTrackClick: (Track) -> Unit,
    onPlayNextClick: (Track) -> Unit,
    onAddToQueueClick: (Track) -> Unit,
    onAddToPlaylistClick: (Track) -> Unit,
    onViewTrackInfoClick: (Track) -> Unit,
    onGoToAlbumClick: (Track) -> Unit,
    onGoToArtistClick: (Track) -> Unit,
    onLongClick: (Track) -> Unit = {},
    onDeleteTrackClick: (Track) -> Unit = {},
    newlyAddedUris: Set<Uri> = emptySet(),
) {
    if (trackList.isEmpty()) {
        item {
            NothingYet()
        }
    }

    items(
        items = trackList,
        key = { it.uri }
    ) { track ->
        val isNew = track.uri in newlyAddedUris
        TrackListItem(
            track = track,
            isCurrent = currentTrack == track,
            onClick = { onTrackClick(track) },
            onLongClick = { onLongClick(track) },
            onPlayNextClick = { onPlayNextClick(track) },
            onAddToQueueClick = { onAddToQueueClick(track) },
            onAddToPlaylistClick = { onAddToPlaylistClick(track) },
            onViewTrackInfoClick = { onViewTrackInfoClick(track) },
            onGoToAlbumClick = { onGoToAlbumClick(track) },
            onGoToArtistClick = { onGoToArtistClick(track) },
            onDeleteTrackClick = { onDeleteTrackClick(track) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .animateItem(
                    fadeInSpec = if (isNew) null else TrackListFadeInSpec,
                    placementSpec = TrackListPlacementSpec,
                    fadeOutSpec = TrackListFadeOutSpec,
                )
                .trackInsertAnimation(isNew = isNew)
        )

        Spacer(modifier = Modifier.height(8.dp))
    }
}

fun LazyGridScope.trackList(
    trackList: List<Track>,
    currentTrack: Track?,
    onTrackClick: (Track) -> Unit,
    onPlayNextClick: (Track) -> Unit,
    onAddToQueueClick: (Track) -> Unit,
    onAddToPlaylistClick: (Track) -> Unit,
    onViewTrackInfoClick: (Track) -> Unit,
    onGoToAlbumClick: (Track) -> Unit,
    onGoToArtistClick: (Track) -> Unit,
    onLongClick: (Track) -> Unit,
    onDeleteTrackClick: (Track) -> Unit = {},
    newlyAddedUris: Set<Uri> = emptySet(),
) {
    if (trackList.isEmpty()) {
        item {
            NothingYet()
        }
    }

    items(
        items = trackList,
        key = { it.uri }
    ) { track ->
        val isNew = track.uri in newlyAddedUris
        TrackListItem(
            track = track,
            isCurrent = currentTrack == track,
            onClick = { onTrackClick(track) },
            onLongClick = { onLongClick(track) },
            onPlayNextClick = { onPlayNextClick(track) },
            onAddToQueueClick = { onAddToQueueClick(track) },
            onAddToPlaylistClick = { onAddToPlaylistClick(track) },
            onViewTrackInfoClick = { onViewTrackInfoClick(track) },
            onGoToAlbumClick = { onGoToAlbumClick(track) },
            onGoToArtistClick = { onGoToArtistClick(track) },
            onDeleteTrackClick = { onDeleteTrackClick(track) },
            modifier = Modifier
                .fillMaxWidth()
                .animateItem(
                    fadeInSpec = if (isNew) null else TrackListFadeInSpec,
                    placementSpec = TrackListPlacementSpec,
                    fadeOutSpec = TrackListFadeOutSpec,
                )
                .trackInsertAnimation(isNew = isNew)
        )
    }
}
