package com.dn0ne.player.app.presentation.components.playback

import com.dn0ne.player.app.domain.lyrics.Lyrics
import com.dn0ne.player.app.domain.playback.RepeatMode
import com.dn0ne.player.app.domain.track.Playlist
import com.dn0ne.player.app.domain.track.Track

data class PlaybackState(
    val playlist: Playlist? = null,
    val currentTrack: Track? = null,
    val currentMediaItemIndex: Int = -1,
    val lyrics: Lyrics? = null,
    val isLoadingLyrics: Boolean = false,
    val isPlaying: Boolean = false,
    val playWhenReady: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.RepeatAll,
    val shuffleEnabled: Boolean = false,

    /**
     * The queue order before shuffle was enabled. Kept while shuffle is on so
     * turning shuffle off can restore the original order. Null when shuffle is
     * off or when no snapshot is available.
     */
    val originalTrackList: List<Track>? = null,
    val position: Long = 0L,

    val isPlayerExpanded: Boolean = false,
    val isLyricsSheetExpanded: Boolean = false,
)
