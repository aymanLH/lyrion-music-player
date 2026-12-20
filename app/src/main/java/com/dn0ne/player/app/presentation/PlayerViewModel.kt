package com.dn0ne.player.app.presentation

import android.net.Uri
import android.util.Log
import androidx.compose.ui.util.fastFilter
import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastMap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.dn0ne.player.EqualizerController
import com.dn0ne.player.R
import com.dn0ne.player.app.data.LyricsReader
import com.dn0ne.player.app.data.SavedPlayerState
import com.dn0ne.player.app.data.download.YtDlpUpdater
import com.dn0ne.player.app.data.preview.PlaybackLink
import com.dn0ne.player.app.data.preview.PreviewPlayer
import com.dn0ne.player.app.data.remote.lyrics.LyricsProvider
import com.dn0ne.player.app.data.remote.metadata.MetadataProvider
import com.dn0ne.player.app.data.repository.LyricsRepository
import com.dn0ne.player.app.data.repository.PlaylistRepository
import com.dn0ne.player.app.data.repository.TrackRepository
import com.dn0ne.player.app.domain.lyrics.Lyrics
import com.dn0ne.player.app.domain.lyrics.toSyncedLyrics
import com.dn0ne.player.app.domain.metadata.Metadata
import com.dn0ne.player.app.domain.playback.RepeatMode
import com.dn0ne.player.app.domain.result.DataError
import com.dn0ne.player.app.domain.result.Result
import com.dn0ne.player.app.domain.sort.sortedBy
import com.dn0ne.player.app.domain.track.Playlist
import com.dn0ne.player.app.domain.track.Track
import com.dn0ne.player.app.domain.track.format
import com.dn0ne.player.app.presentation.PlayerScreenEvent.*
import com.dn0ne.player.app.presentation.components.playback.PlaybackState
import com.dn0ne.player.app.presentation.components.settings.SettingsSheetState
import com.dn0ne.player.app.presentation.components.settings.LyricsFetchProgress
import com.dn0ne.player.app.presentation.components.settings.LyricsFetchStopReason
import com.dn0ne.player.app.presentation.components.snackbar.SnackbarController
import com.dn0ne.player.app.presentation.components.snackbar.SnackbarEvent
import com.dn0ne.player.app.presentation.components.trackinfo.ChangesSheetState
import com.dn0ne.player.app.presentation.components.trackinfo.InfoSearchSheetState
import com.dn0ne.player.app.presentation.components.trackinfo.LyricsControlSheetState
import com.dn0ne.player.app.presentation.components.trackinfo.ManualInfoEditSheetState
import com.dn0ne.player.app.presentation.components.trackinfo.TrackInfoSheetState
import com.dn0ne.player.core.data.MusicScanner
import com.dn0ne.player.core.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PlayerViewModel(
    private val savedPlayerState: SavedPlayerState,
    private val trackRepository: TrackRepository,
    private val metadataProvider: MetadataProvider,
    private val lyricsProvider: LyricsProvider,
    private val lyricsRepository: LyricsRepository,
    private val lyricsReader: LyricsReader,
    private val playlistRepository: PlaylistRepository,
    private val unsupportedArtworkEditFormats: List<String>,
    val settings: Settings,
    private val musicScanner: MusicScanner,
    private val equalizerController: EqualizerController,
    private val ytDlpUpdater: YtDlpUpdater,
    private val playbackLink: PlaybackLink,
    private val previewPlayer: PreviewPlayer
) : ViewModel() {
    private val _playerFlow = MutableStateFlow<Player?>(null)
    private val playerListener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            _playbackState.update {
                it.copy(playWhenReady = playWhenReady)
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _playbackState.update {
                it.copy(
                    isPlaying = isPlaying
                )
            }

            // The preview and the main player must never play together.
            if (isPlaying) {
                previewPlayer.pause()
            }

            positionUpdateJob?.cancel()
            if (isPlaying) {
                positionUpdateJob = startPositionUpdate()
            }
        }

        override fun onMediaItemTransition(
            mediaItem: MediaItem?,
            reason: Int
        ) {
            if (isReorderingQueue) return

            val mediaItemUri = mediaItem?.localConfiguration?.uri
            _playbackState.update {
                it.copy(
                    currentTrack = it.playlist?.trackList?.fastFirstOrNull { track ->
                        track.uri == mediaItemUri || track.mediaItem == mediaItem
                    }.also { savedPlayerState.track = it },
                    currentMediaItemIndex = player?.currentMediaItemIndex ?: -1,
                    position = 0L
                )
            }

            if (_playbackState.value.isLyricsSheetExpanded) {
                loadLyrics()
            }

            positionUpdateJob?.cancel()
            positionUpdateJob = startPositionUpdate()
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (isReorderingQueue) return

            val currentIndex = player?.currentMediaItemIndex ?: -1
            _playbackState.update { state ->
                state.copy(
                    currentMediaItemIndex = currentIndex,
                    currentTrack = state.playlist?.trackList?.firstOrNull {
                        it.mediaItem == player?.currentMediaItem
                    } ?: state.currentTrack
                )
            }
        }
    }

    var player: Player? = null
        set(value) {
            if (field === value) return
            field?.removeListener(playerListener)
            field = value
            playbackLink.mainPlayer = value
            value?.addListener(playerListener)
            positionUpdateJob?.cancel()
            if (value?.isPlaying == true) {
                positionUpdateJob = startPositionUpdate()
            }
            _playerFlow.value = value
        }

    private val _settingsSheetState = MutableStateFlow(
        SettingsSheetState(
            settings = settings,
            musicScanner = musicScanner,
            equalizerController = equalizerController,
            ytDlpUpdater = ytDlpUpdater
        )
    )
    val settingsSheetState = _settingsSheetState.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = _settingsSheetState.value
    )

    private val _trackSort = MutableStateFlow(settings.trackSort)
    val trackSort = _trackSort.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = _trackSort.value
    )

    private val _trackSortOrder = MutableStateFlow(settings.trackSortOrder)
    val trackSortOrder = _trackSortOrder.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = _trackSortOrder.value
    )

    private val _playlistSort = MutableStateFlow(settings.playlistSort)
    val playlistSort = _playlistSort.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = _playlistSort.value
    )

    private val _playlistSortOrder = MutableStateFlow(settings.playlistSortOrder)
    val playlistSortOrder = _playlistSortOrder.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = _playlistSortOrder.value
    )

    private val _trackList = MutableStateFlow(emptyList<Track>())
    val trackList = _trackList.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = emptyList()
    )

    suspend fun refreshTracksForHistory(): List<Track> {
        val tracks = withContext(Dispatchers.IO) { trackRepository.getTracks() }
        val sortedTracks = tracks.sortedBy(_trackSort.value, _trackSortOrder.value)
        _trackList.update { sortedTracks }
        return sortedTracks
    }

    fun onTracksDeleted(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            val deletedUris = tracks.mapTo(mutableSetOf()) { it.uri }
            playlists.value.forEach { playlist ->
                val remainingTracks = playlist.trackList.filterNot { it.uri in deletedUris }
                if (remainingTracks.size != playlist.trackList.size) {
                    playlistRepository.updatePlaylistTrackList(playlist, remainingTracks)
                }
            }
            _selectedPlaylist.update { selected ->
                selected?.copy(trackList = selected.trackList.filterNot { it.uri in deletedUris })
            }
            refreshTracksForHistory()
        }
    }

    val albumPlaylists = _trackList.map { tracks ->
        tracks.groupBy { it.album }.entries.map {
            Playlist(
                name = it.key,
                trackList = it.value
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )
    val artistPlaylists = _trackList.map { tracks ->
        tracks.groupBy { it.artist }.entries.map {
            Playlist(
                name = it.key,
                trackList = it.value
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )
    val genrePlaylists = _trackList.map { tracks ->
        tracks.groupBy { it.genre }.entries.map {
            Playlist(
                name = it.key,
                trackList = it.value
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )
    val folderPlaylists = _trackList.map { tracks ->
        tracks.groupBy { it.data.substringBeforeLast('/') }.entries.map {
            Playlist(
                name = it.key.substringAfterLast('/'),
                trackList = it.value
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val playlists = playlistRepository.getPlaylists().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = emptyList()
    )

    private val _selectedPlaylist = MutableStateFlow<Playlist?>(null)
    val selectedPlaylist = _selectedPlaylist.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = null
    )

    private val _playbackState = MutableStateFlow(PlaybackState())
    val playbackState = _playbackState
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = PlaybackState()
        )

    private var positionUpdateJob: Job? = null

    /**
     * True while the queue is being reordered in bulk. Player callbacks are
     * ignored during this window so a single reorder does not trigger dozens
     * of state updates and Compose recompositions (which made shuffle feel
     * frozen for several seconds on large queues).
     */
    private var isReorderingQueue = false

    private val _infoSearchSheetState = MutableStateFlow(InfoSearchSheetState())
    private val _changesSheetState = MutableStateFlow(ChangesSheetState())
    private val _manualInfoEditSheetState = MutableStateFlow(ManualInfoEditSheetState())
    private val _lyricsControlSheetState = MutableStateFlow(LyricsControlSheetState())
    private val _trackInfoSheetState = MutableStateFlow(
        TrackInfoSheetState(
            showRisksOfMetadataEditingDialog = !settings.areRisksOfMetadataEditingAccepted
        )
    )
    val trackInfoSheetState = combine(
        _trackInfoSheetState,
        _infoSearchSheetState,
        _changesSheetState,
        _manualInfoEditSheetState,
        _lyricsControlSheetState
    ) { trackInfoSheetState,
        infoSearchSheetState,
        changesSheetState,
        manualInfoEditSheetState,
        lyricsControlSheetState ->

        trackInfoSheetState.copy(
            infoSearchSheetState = infoSearchSheetState,
            changesSheetState = changesSheetState,
            manualInfoEditSheetState = manualInfoEditSheetState,
            lyricsControlSheetState = lyricsControlSheetState
        )
    }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = TrackInfoSheetState()
        )

    private val _pendingMetadata = Channel<Pair<Track, Metadata>>()
    val pendingMetadata = _pendingMetadata.receiveAsFlow()

    private val _pendingTrackUris = Channel<Uri>()
    private var lyricsFetchAllJob: Job? = null

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun observeLibraryChanges() {
        viewModelScope.launch(Dispatchers.IO) {
            merge(
                trackRepository.observeMediaChanges(),
                settings.isScanModeInclusive.map { },
                settings.scanMusicFolder.map { },
                settings.extraScanFolders.map { },
                settings.excludedScanFolders.map { },
            )
                .onStart { emit(Unit) }
                .debounce(400L)
                .collectLatest {
                    syncLibraryTracks()
                }
        }
    }

    private suspend fun syncLibraryTracks() {
        val tracks = trackRepository.getTracks()
        val existing = _trackList.value

        if (existing.size != tracks.size || existing.toHashSet() != tracks.toHashSet()) {
            val sortedTracks = tracks.sortedBy(_trackSort.value, _trackSortOrder.value)
            _trackList.update { sortedTracks }

            val refreshedTracksByUri = sortedTracks.associateBy { it.uri }

            if (_trackInfoSheetState.value.track != null) {
                _trackInfoSheetState.update { state ->
                    state.copy(
                        track = state.track?.let { refreshedTracksByUri[it.uri] }
                    )
                }
            }

            // Editing metadata changes the track object but keeps the same
            // URI. Only invalidate playback when the playing track actually
            // disappeared from the library (e.g. the file was deleted or moved).
            val stalePlaybackState = _playbackState.value
            val currentTrackStillExists = stalePlaybackState.currentTrack
                ?.let { refreshedTracksByUri.containsKey(it.uri) } == true

            if (stalePlaybackState.currentTrack != null && !currentTrackStillExists) {
                _playbackState.update {
                    PlaybackState()
                }

                withContext(Dispatchers.Main) {
                    player?.stop()
                    player?.clearMediaItems()
                }
            } else {
                _playbackState.update { state ->
                    state.copy(
                        playlist = state.playlist?.copy(
                            trackList = state.playlist.trackList.map { track ->
                                refreshedTracksByUri[track.uri] ?: track
                            }
                        ),
                        currentTrack = state.currentTrack?.let { track ->
                            refreshedTracksByUri[track.uri] ?: track
                        },
                        originalTrackList = state.originalTrackList?.map { track ->
                            refreshedTracksByUri[track.uri] ?: track
                        }
                    )
                }
            }
        }
    }

    init {
        observeLibraryChanges()

        viewModelScope.launch {
            val currentPlayer = _playerFlow.filterNotNull().first()

            val playlist = savedPlayerState.playlist
            playlist?.let { playlist ->
                val trackMediaItem = currentPlayer.currentMediaItem ?: savedPlayerState.track?.mediaItem
                val index = playlist.trackList.indexOfFirst { trackMediaItem == it.mediaItem }
                val track = playlist.trackList.getOrNull(index)

                if (currentPlayer.mediaItemCount == 0) {
                    currentPlayer.addMediaItems(playlist.trackList.fastMap { it.mediaItem })
                    if (index >= 0) {
                        currentPlayer.seekTo(index, 0L)
                    }
                }

                _playbackState.update {
                    it.copy(
                        playlist = playlist,
                        currentTrack = track,
                        currentMediaItemIndex = index,
                        isPlaying = currentPlayer.isPlaying,
                        playWhenReady = currentPlayer.playWhenReady,
                        position = currentPlayer.currentPosition
                    )
                }

                if (currentPlayer.isPlaying) {
                    positionUpdateJob = startPositionUpdate()
                }
            }

            val repeatMode = savedPlayerState.repeatMode
            val shuffleEnabled = savedPlayerState.shuffleEnabled
            val originalTrackList = if (shuffleEnabled) {
                savedPlayerState.originalQueue
            } else {
                null
            }
            applyRepeatMode(repeatMode)
            _playbackState.update {
                it.copy(
                    repeatMode = repeatMode,
                    shuffleEnabled = shuffleEnabled,
                    originalTrackList = originalTrackList
                )
            }
        }

        viewModelScope.launch {
            combine(_trackList, _playerFlow) { tracks, currentPlayer ->
                tracks.isNotEmpty() && currentPlayer != null
            }.first { it }

            _pendingTrackUris.receiveAsFlow().collectLatest { uri ->
                val path = "/storage" + Uri.decode(uri.toString().substringAfter("storage"))
                val track = _trackList.value.fastFirstOrNull { it.data == path || it.uri == uri }
                track?.let {
                    onEvent(
                        OnTrackClick(
                            track = it,
                            playlist = Playlist(
                                name = null,
                                trackList = _trackList.value
                            )
                        )
                    )
                } ?: run {
                    SnackbarController.sendEvent(
                        SnackbarEvent(
                            message = R.string.track_is_not_found_in_media_store
                        )
                    )
                }
            }
        }
    }

    fun onEvent(event: PlayerScreenEvent) {

        when (event) {
            is OnTrackClick -> {
                player?.let { player ->
                    val isNewQueue = _playbackState.value.playlist != event.playlist
                    val shuffleEnabled = _playbackState.value.shuffleEnabled
                    val clickedIndex = event.playlist.trackList.indexOfFirst { it == event.track }
                    val trackList = if (
                        isNewQueue &&
                        shuffleEnabled &&
                        clickedIndex >= 0
                    ) {
                        shuffleAround(event.playlist.trackList, clickedIndex)
                    } else {
                        event.playlist.trackList
                    }
                    val playlist = event.playlist.copy(trackList = trackList)
                    // A genuinely new queue starts from the pristine order of
                    // the clicked list, so that is the order to restore when
                    // shuffle is turned off. Clicking inside the current queue
                    // keeps the existing snapshot.
                    val originalTrackList = if (shuffleEnabled && isNewQueue) {
                        event.playlist.trackList
                    } else {
                        _playbackState.value.originalTrackList
                            .takeIf { shuffleEnabled }
                    }

                    if (isNewQueue) {
                        player.clearMediaItems()
                        player.addMediaItems(
                            trackList.fastMap { track -> track.mediaItem }
                        )
                        player.prepare()
                    }
                    player.seekTo(
                        trackList.indexOfFirst { it == event.track },
                        0L
                    )
                    player.play()

                    _playbackState.update {
                        it.copy(
                            playlist = playlist,
                            currentTrack = event.track,
                            currentMediaItemIndex = trackList.indexOfFirst { track ->
                                track == event.track
                            },
                            originalTrackList = originalTrackList,
                            position = 0
                        )
                    }

                    viewModelScope.launch(Dispatchers.IO) {
                        savedPlayerState.playlist = playlist
                        savedPlayerState.track = event.track
                        savedPlayerState.originalQueue = originalTrackList
                    }
                }
            }

            is OnShufflePlayClick -> {
                if (event.tracks.isEmpty()) return

                player?.let { player ->
                    val shuffledTracks = event.tracks.shuffled()
                    val playlist = Playlist(name = null, trackList = shuffledTracks)

                    player.clearMediaItems()
                    player.addMediaItems(shuffledTracks.fastMap { it.mediaItem })
                    player.prepare()
                    player.seekTo(0, 0L)
                    player.play()

                    _playbackState.update {
                        it.copy(
                            playlist = playlist,
                            currentTrack = shuffledTracks.first(),
                            currentMediaItemIndex = 0,
                            originalTrackList = event.tracks,
                            position = 0,
                            shuffleEnabled = true
                        )
                    }

                    viewModelScope.launch(Dispatchers.IO) {
                        savedPlayerState.playlist = playlist
                        savedPlayerState.track = shuffledTracks.first()
                        savedPlayerState.shuffleEnabled = true
                        savedPlayerState.originalQueue = event.tracks
                    }
                }
            }

            OnPauseClick -> {
                player?.run {
                    pause()
                }
            }

            OnPlayClick -> {
                player?.let { player ->
                    if (player.currentMediaItem == null) return

                    player.play()
                }
            }

            OnSeekToNextClick -> {
                player?.let { player ->
                    if (!player.hasNextMediaItem()) return

                    player.seekToNextMediaItem()
                }
            }

            OnSeekToPreviousClick -> {
                player?.let { player ->
                    if (settings.jumpToBeginning && player.currentPosition >= 3000) {
                        player.seekTo(0)
                        _playbackState.update {
                            it.copy(
                                position = 0
                            )
                        }
                    } else {
                        player.seekToPreviousMediaItem()
                    }
                }
            }

            is OnSeekTo -> {
                player?.let { player ->
                    if (player.currentMediaItem == null) return

                    player.seekTo(event.position)
                    _playbackState.update {
                        it.copy(
                            position = event.position
                        )
                    }
                }
            }

            is OnSeekToQueueIndex -> {
                player?.let { activePlayer ->
                    if (event.index in 0 until activePlayer.mediaItemCount) {
                        activePlayer.seekTo(event.index, 0L)
                    }
                }
            }

            OnResetPlayback -> {
                player?.clearMediaItems()
                _playbackState.update {
                    PlaybackState(
                        repeatMode = it.repeatMode,
                        shuffleEnabled = it.shuffleEnabled
                    )
                }

                viewModelScope.launch(Dispatchers.IO) {
                    savedPlayerState.playlist = null
                    savedPlayerState.track = null
                    savedPlayerState.originalQueue = null
                }
            }

            OnShuffleClick -> {
                val shuffleEnabled = !_playbackState.value.shuffleEnabled
                savedPlayerState.shuffleEnabled = shuffleEnabled

                if (shuffleEnabled) {
                    // Remember the pristine queue order before reordering the
                    // tail so it can be restored when shuffle is turned off.
                    val originalTracks = _playbackState.value.playlist?.trackList
                    _playbackState.update {
                        it.copy(
                            shuffleEnabled = true,
                            originalTrackList = originalTracks
                        )
                    }
                    viewModelScope.launch(Dispatchers.IO) {
                        savedPlayerState.originalQueue = originalTracks
                    }
                    shuffleTracksAfterCurrent()
                } else {
                    _playbackState.update {
                        it.copy(shuffleEnabled = false)
                    }
                    restoreOriginalQueue()
                }
            }

            OnRepeatModeClick -> {
                val repeatMode = _playbackState.value.repeatMode.let {
                    RepeatMode.entries.nextAfterOrNull(it.ordinal)
                }
                repeatMode?.let { mode ->
                    applyRepeatMode(mode)
                    _playbackState.update {
                        it.copy(
                            repeatMode = mode
                        )
                    }
                    savedPlayerState.repeatMode = mode
                }
            }

            is OnPlayerExpandedChange -> {
                _playbackState.update {
                    it.copy(
                        isPlayerExpanded = event.isExpanded,
                        isLyricsSheetExpanded = false
                    )
                }
            }

            is OnLyricsSheetExpandedChange -> {
                _playbackState.update {
                    it.copy(
                        isLyricsSheetExpanded = event.isExpanded
                    )
                }
            }

            OnLyricsClick -> {
                loadLyrics()
            }

            is OnRemoveFromQueueClick -> {
                player?.let { player ->
                    if (event.index == player.currentMediaItemIndex) {
                        onEvent(OnSeekToNextClick)
                    }

                    player.removeMediaItem(event.index)

                    _playbackState.update {
                        it.copy(
                            playlist = it.playlist?.copy(
                                trackList = it.playlist.trackList.toMutableList().apply {
                                    removeAt(event.index)
                                }
                            )
                        )
                    }

                    if (_playbackState.value.playlist?.trackList?.isEmpty() == true) {
                        _playbackState.update {
                            it.copy(
                                isPlayerExpanded = false,
                                isLyricsSheetExpanded = false
                            )
                        }
                    }

                    viewModelScope.launch(Dispatchers.IO) {
                        savedPlayerState.playlist = _playbackState.value.playlist
                    }
                }
            }

            is OnReorderingQueue -> {
                player?.let { player ->
                    player.moveMediaItem(event.from, event.to)

                    _playbackState.update {
                        it.copy(
                            playlist = it.playlist?.copy(
                                trackList = it.playlist.trackList.toMutableList().apply {
                                    add(event.to, removeAt(event.from))
                                }
                            )
                        )
                    }

                    viewModelScope.launch(Dispatchers.IO) {
                        savedPlayerState.playlist = _playbackState.value.playlist
                    }
                }
            }

            is OnPlayNextClick -> {
                if (_playbackState.value.currentTrack == event.track) return

                _playbackState.value.playlist?.let { playlist ->
                    val trackIndex = playlist.trackList.indexOf(event.track)
                    val currentTrackIndex = _playbackState.value.currentTrack?.let {
                        playlist.trackList.indexOf(it)
                    } ?: 0

                    if (trackIndex >= 0) {
                        onEvent(
                            OnReorderingQueue(
                                trackIndex,
                                (currentTrackIndex).coerceAtMost(playlist.trackList.lastIndex)
                            )
                        )
                        return
                    } else {
                        player?.let { player ->
                            player.addMediaItem(
                                player.currentMediaItemIndex + 1,
                                event.track.mediaItem
                            )

                            _playbackState.update {
                                it.copy(
                                    playlist = playlist.copy(
                                        trackList = playlist.trackList.toMutableList().apply {
                                            add(currentTrackIndex + 1, event.track)
                                        }
                                    )
                                )
                            }
                        }

                    }
                } ?: run {
                    onEvent(
                        OnTrackClick(
                            track = event.track,
                            playlist = Playlist(
                                name = null,
                                trackList = listOf(event.track)
                            )
                        )
                    )
                }

                viewModelScope.launch(Dispatchers.IO) {
                    savedPlayerState.playlist = _playbackState.value.playlist
                }
            }

            is OnAddToQueueClick -> {
                event.tracks.fastForEach { track ->
                    if (_playbackState.value.currentTrack != track) {
                        _playbackState.value.playlist?.let { playlist ->
                            val trackIndex = playlist.trackList.indexOf(track)

                            if (trackIndex < 0) {
                                player?.let { player ->
                                    player.addMediaItem(track.mediaItem)

                                    _playbackState.update {
                                        it.copy(
                                            playlist = playlist.copy(
                                                trackList = playlist.trackList.toMutableList()
                                                    .apply {
                                                        add(track)
                                                    }
                                            )
                                        )
                                    }
                                }
                            }
                        } ?: run {
                            onEvent(
                                OnTrackClick(
                                    track = track,
                                    playlist = Playlist(
                                        name = null,
                                        trackList = listOf(track)
                                    )
                                )
                            )
                        }
                    }
                }

                viewModelScope.launch(Dispatchers.IO) {
                    savedPlayerState.playlist = _playbackState.value.playlist
                }
            }

            is OnViewTrackInfoClick -> {
                _trackInfoSheetState.update {
                    it.copy(
                        isShown = true,
                        track = event.track,
                        isCoverArtEditable = event.track.format !in unsupportedArtworkEditFormats
                    )
                }

                _manualInfoEditSheetState.update {
                    it.copy(
                        pickedCoverArtBytes = null
                    )
                }
            }

            is OnGoToAlbumClick -> {
                _selectedPlaylist.update {
                    albumPlaylists.value.fastFirstOrNull {
                        it.name == event.track.album
                    }
                }
            }

            is OnGoToArtistClick -> {
                _selectedPlaylist.update {
                    artistPlaylists.value.fastFirstOrNull {
                        it.name == event.track.artist
                    }
                }
            }

            OnCloseTrackInfoSheetClick -> {
                _trackInfoSheetState.update {
                    it.copy(
                        isShown = false
                    )
                }
            }

            OnAcceptingRisksOfMetadataEditing -> {
                settings.areRisksOfMetadataEditingAccepted = true
                _trackInfoSheetState.update {
                    it.copy(
                        showRisksOfMetadataEditingDialog = false
                    )
                }
            }

            OnMatchDurationWhenSearchMetadataClick -> {
                settings.matchDurationWhenSearchMetadata = !settings.matchDurationWhenSearchMetadata
            }

            is OnSearchInfo -> {
                viewModelScope.launch {
                    _infoSearchSheetState.update {
                        it.copy(
                            isLoading = true
                        )
                    }

                    val result = metadataProvider.searchMetadata(
                        query = event.query,
                        trackDuration = _trackInfoSheetState.value.track?.duration?.toLong()
                            ?: return@launch
                    )
                    when (result) {
                        is Result.Error -> {
                            when (result.error) {
                                DataError.Network.BadRequest -> {
                                    SnackbarController.sendEvent(
                                        SnackbarEvent(
                                            message = R.string.query_was_corrupted
                                        )
                                    )
                                    Log.d("Metadata Search", "${result.error} - ${event.query}")
                                }

                                DataError.Network.InternalServerError -> {
                                    SnackbarController.sendEvent(
                                        SnackbarEvent(
                                            message = R.string.musicbrainz_server_error
                                        )
                                    )
                                }

                                DataError.Network.ServiceUnavailable -> {
                                    SnackbarController.sendEvent(
                                        SnackbarEvent(
                                            message = R.string.musicbrainz_is_unavailable
                                        )
                                    )
                                }

                                DataError.Network.ParseError -> {
                                    SnackbarController.sendEvent(
                                        SnackbarEvent(
                                            message = R.string.failed_to_parse_response
                                        )
                                    )
                                    Log.d("Metadata Search", "${result.error} - ${event.query}")
                                }

                                DataError.Network.NoInternet -> {
                                    SnackbarController.sendEvent(
                                        SnackbarEvent(
                                            message = R.string.no_internet
                                        )
                                    )
                                }

                                else -> {
                                    SnackbarController.sendEvent(
                                        SnackbarEvent(
                                            message = R.string.unknown_error_occurred
                                        )
                                    )
                                    Log.d("Metadata Search", "${result.error} - ${event.query}")
                                }
                            }
                        }

                        is Result.Success -> {
                            _infoSearchSheetState.update {
                                it.copy(
                                    searchResults = result.data
                                )
                            }
                        }
                    }

                    _infoSearchSheetState.update {
                        it.copy(
                            isLoading = false
                        )
                    }
                }
            }

            is OnMetadataSearchResultPick -> {
                viewModelScope.launch {
                    if (_trackInfoSheetState.value.isCoverArtEditable) {
                        _changesSheetState.update {
                            it.copy(
                                isLoadingArt = true
                            )
                        }
                        val result = metadataProvider.getCoverArtBytes(event.searchResult)
                        var coverArtBytes: ByteArray? = null
                        when (result) {
                            is Result.Success -> {
                                coverArtBytes = result.data
                                _changesSheetState.update {
                                    it.copy(
                                        isLoadingArt = false,
                                        metadata = it.metadata.copy(
                                            coverArtBytes = coverArtBytes
                                        )
                                    )
                                }
                            }

                            is Result.Error -> {
                                when (result.error) {
                                    DataError.Network.BadRequest -> {
                                        SnackbarController.sendEvent(
                                            SnackbarEvent(
                                                message = R.string.failed_to_load_cover_art_album_id_corrupted,
                                            )
                                        )
                                    }

                                    DataError.Network.NotFound -> {
                                        SnackbarController.sendEvent(
                                            SnackbarEvent(
                                                message = R.string.cover_art_not_found
                                            )
                                        )
                                    }

                                    DataError.Network.ServiceUnavailable -> {
                                        SnackbarController.sendEvent(
                                            SnackbarEvent(
                                                message = R.string.cover_art_archive_is_unavailable
                                            )
                                        )
                                    }

                                    DataError.Network.NoInternet -> {
                                        SnackbarController.sendEvent(
                                            SnackbarEvent(
                                                message = R.string.no_internet
                                            )
                                        )
                                    }

                                    DataError.Network.RequestTimeout -> {
                                        SnackbarController.sendEvent(
                                            SnackbarEvent(
                                                message = R.string.failed_to_load_cover_art_request_timeout
                                            )
                                        )
                                    }

                                    else -> {
                                        SnackbarController.sendEvent(
                                            SnackbarEvent(
                                                message = R.string.unknown_error_occurred
                                            )
                                        )
                                    }
                                }
                                _changesSheetState.update {
                                    it.copy(
                                        isLoadingArt = false
                                    )
                                }
                                return@launch
                            }
                        }
                    }
                }

                _changesSheetState.update {
                    it.copy(
                        metadata = Metadata(
                            title = event.searchResult.title,
                            album = event.searchResult.album,
                            artist = event.searchResult.artist,
                            albumArtist = event.searchResult.albumArtist,
                            genre = event.searchResult.genres?.joinToString(" / "),
                            year = event.searchResult.year,
                            trackNumber = event.searchResult.trackNumber
                        ),
                        isArtFromGallery = false
                    )
                }
            }

            is OnOverwriteMetadataClick -> {
                _manualInfoEditSheetState.update {
                    it.copy(
                        pickedCoverArtBytes = null
                    )
                }
                viewModelScope.launch {
                    _trackInfoSheetState.value.track?.let { track ->
                        _pendingMetadata.send(track to event.metadata)
                    }
                }
            }

            OnRestoreCoverArtClick -> {
                _manualInfoEditSheetState.update {
                    it.copy(
                        pickedCoverArtBytes = null
                    )
                }
            }

            is OnConfirmMetadataEditClick -> {
                _changesSheetState.update {
                    it.copy(
                        metadata = event.metadata,
                        isArtFromGallery = event.metadata.coverArtBytes != null
                    )
                }
            }

            is OnPlaylistSelection -> {
                _selectedPlaylist.update {
                    event.playlist
                }
            }

            is OnTrackSortChange -> {
                event.sort?.let { sort ->
                    settings.trackSort = sort
                    _trackSort.update {
                        sort
                    }
                }

                event.order?.let { order ->
                    settings.trackSortOrder = order
                    _trackSortOrder.update {
                        order
                    }
                }

                _trackList.update {
                    it.sortedBy(
                        sort = _trackSort.value,
                        order = _trackSortOrder.value
                    )
                }

                _selectedPlaylist.update {
                    it?.copy(
                        trackList = it.trackList.sortedBy(
                            sort = _trackSort.value,
                            order = _trackSortOrder.value
                        )
                    )
                }
            }

            is OnPlaylistSortChange -> {
                event.sort?.let { sort ->
                    settings.playlistSort = sort
                    _playlistSort.update {
                        sort
                    }
                }

                event.order?.let { order ->
                    settings.playlistSortOrder = order
                    _playlistSortOrder.update {
                        order
                    }
                }
            }

            is OnCreatePlaylistClick -> {
                viewModelScope.launch {
                    if (playlists.value.map { it.name }.contains(event.name)) return@launch
                    playlistRepository.insertPlaylist(
                        Playlist(
                            name = event.name,
                            trackList = emptyList()
                        )
                    )
                }
            }

            is OnRenamePlaylistClick -> {
                viewModelScope.launch {
                    if (playlists.value.map { it.name }.contains(event.name)) return@launch
                    playlistRepository.renamePlaylist(
                        playlist = event.playlist,
                        name = event.name
                    )

                    _selectedPlaylist.update {
                        it?.copy(
                            name = event.name
                        )
                    }
                }
            }

            is OnDeletePlaylistClick -> {
                viewModelScope.launch {
                    playlistRepository.deletePlaylist(
                        playlist = event.playlist
                    )

                    _selectedPlaylist.update { null }
                }
            }

            is OnAddToPlaylist -> {
                viewModelScope.launch {
                    if (event.playlist.trackList.any { it in event.tracks }) {
                        SnackbarController.sendEvent(
                            SnackbarEvent(
                                message = R.string.track_is_already_on_playlist
                            )
                        )
                    }

                    val newTrackList =
                        (event.playlist.trackList.toMutableSet() + event.tracks).toList()
                    playlistRepository.updatePlaylistTrackList(
                        playlist = event.playlist,
                        trackList = newTrackList
                    )
                }
            }

            is OnRemoveFromPlaylist -> {
                viewModelScope.launch {
                    val newTrackList = event.playlist.trackList.toMutableList().apply {
                        removeAll(event.tracks)
                    }

                    playlistRepository.updatePlaylistTrackList(
                        playlist = event.playlist,
                        trackList = newTrackList
                    )

                    _selectedPlaylist.update {
                        it?.copy(
                            trackList = newTrackList
                        )
                    }
                }
            }

            is OnPlaylistReorder -> {
                if (event.playlist.trackList != event.trackList) {
                    viewModelScope.launch {
                        playlistRepository.updatePlaylistTrackList(
                            playlist = event.playlist,
                            trackList = event.trackList
                        )
                    }

                    _selectedPlaylist.update {
                        it?.copy(
                            trackList = event.trackList
                        )
                    }
                }
            }

            OnSettingsClick -> {
                _settingsSheetState.update {
                    it.copy(
                        isShown = true
                    )
                }
            }

            OnCloseSettingsClick -> {
                _settingsSheetState.update {
                    it.copy(
                        isShown = false
                    )
                }
            }

            OnScanFoldersClick -> {
                _settingsSheetState.update {
                    it.copy(
                        foldersWithAudio = trackRepository.getFoldersWithAudio()
                    )
                }
            }

            OnFetchLyricsForAllTracksClick -> fetchLyricsForAllTracks()

            OnCancelFetchLyricsForAllTracksClick -> lyricsFetchAllJob?.cancel()

            OnLyricsControlClick -> {
                viewModelScope.launch(Dispatchers.IO) {
                    val track = lyricsTargetTrack() ?: return@launch

                    val lyricsFromRepository = lyricsRepository.getLyricsByUri(track.uri.toString())
                    var lyricsFromTag: Lyrics? = readLyricsFromTag(track)

                    _lyricsControlSheetState.update {
                        it.copy(
                            lyricsFromTag = lyricsFromTag,
                            lyricsFromRepository = lyricsFromRepository
                        )
                    }
                }
            }

            OnDeleteLyricsClick -> {
                viewModelScope.launch {
                    _lyricsControlSheetState.value.lyricsFromRepository?.let {
                        lyricsRepository.deleteLyrics(it)
                    }
                }

                _lyricsControlSheetState.update {
                    it.copy(
                        lyricsFromRepository = null
                    )
                }

                _playbackState.update {
                    it.copy(
                        lyrics = null
                    )
                }
            }

            OnCopyLyricsFromTagClick -> {
                _lyricsControlSheetState.value.lyricsFromTag?.let { lyrics ->
                    viewModelScope.launch {
                        lyricsRepository.insertLyrics(lyrics)
                    }

                    _lyricsControlSheetState.update {
                        it.copy(
                            lyricsFromRepository = lyrics
                        )
                    }

                    _playbackState.update {
                        it.copy(
                            lyrics = null
                        )
                    }
                }
            }

            OnWriteLyricsToTagClick -> {
                val track = lyricsTargetTrack() ?: return

                _lyricsControlSheetState.value.lyricsFromRepository?.let { lyrics ->
                    val plain = lyrics.plain?.joinToString("\n")
                        ?: return

                    viewModelScope.launch {
                        _lyricsControlSheetState.update {
                            it.copy(
                                isWritingToTag = true
                            )
                        }
                        _pendingMetadata.send(
                            track to Metadata(lyrics = plain)
                        )

                        delay(5000)

                        val fromTag = readLyricsFromTag(track)
                        _lyricsControlSheetState.update {
                            it.copy(
                                lyricsFromTag = fromTag,
                                isWritingToTag = false
                            )
                        }
                    }
                }
            }

            OnFetchLyricsFromRemoteClick -> {
                val track = lyricsTargetTrack() ?: return
                viewModelScope.launch {
                    _lyricsControlSheetState.update {
                        it.copy(
                            isFetchingFromRemote = true
                        )
                    }
                    val lyrics = fetchLyrics(track)

                    _lyricsControlSheetState.update {
                        it.copy(
                            lyricsFromRepository = lyrics ?: it.lyricsFromRepository,
                            isFetchingFromRemote = false
                        )
                    }

                    if (
                        lyrics != null &&
                        _playbackState.value.currentTrack?.uri == track.uri
                    ) {
                        _playbackState.update {
                            it.copy(
                                lyrics = lyrics,
                                isLoadingLyrics = false
                            )
                        }
                    }
                }
            }

            OnPublishLyricsOnRemoteClick -> {
                val track = lyricsTargetTrack() ?: return

                if (
                    track.title == null ||
                    track.artist == null ||
                    track.album == null ||
                    track.artist == "<unknown>" ||
                    track.title.contains(".mp3")
                ) {
                    viewModelScope.launch {
                        SnackbarController.sendEvent(
                            SnackbarEvent(
                                message = R.string.unable_to_publish
                            )
                        )
                    }
                    return
                }

                _lyricsControlSheetState.value.lyricsFromRepository?.let { lyrics ->
                    viewModelScope.launch(Dispatchers.IO) {
                        _lyricsControlSheetState.update {
                            it.copy(
                                isPublishingOnRemote = true
                            )
                        }

                        val result = lyricsProvider.postLyrics(track, lyrics)
                        when (result) {
                            is Result.Success -> {
                                SnackbarController.sendEvent(
                                    SnackbarEvent(
                                        message = R.string.published_successfully
                                    )
                                )
                            }

                            is Result.Error -> {
                                when (result.error) {
                                    DataError.Network.BadRequest -> {
                                        SnackbarController.sendEvent(
                                            SnackbarEvent(
                                                message = R.string.unable_to_publish
                                            )
                                        )
                                    }

                                    DataError.Network.ParseError -> {
                                        SnackbarController.sendEvent(
                                            SnackbarEvent(
                                                message = R.string.failed_to_parse_response
                                            )
                                        )
                                    }

                                    DataError.Network.NoInternet -> {
                                        SnackbarController.sendEvent(
                                            SnackbarEvent(
                                                message = R.string.no_internet
                                            )
                                        )
                                    }

                                    else -> {
                                        SnackbarController.sendEvent(
                                            SnackbarEvent(
                                                message = R.string.unknown_error_occurred
                                            )
                                        )
                                    }
                                }
                            }
                        }

                        _lyricsControlSheetState.update {
                            it.copy(
                                isPublishingOnRemote = false
                            )
                        }
                    }
                }
            }
        }
    }

    fun playTrackFromUri(uri: Uri) {
        viewModelScope.launch {
            _pendingTrackUris.send(uri)
        }
    }

    /**
     * Writing metadata rewrites the playing file in place, which interrupts
     * ExoPlayer. Recreate the current media source and restore the position so
     * the track keeps playing after the edit.
     */
    fun resumeAfterMetadataChange(track: Track, position: Long) {
        val player = player ?: run {
            Log.w(TAG, "Resume after metadata change: player is null")
            return
        }

        val state = _playbackState.value
        val queueIndex = state.playlist?.trackList?.indexOfFirst { it.uri == track.uri } ?: -1
        val currentIndex = player.currentMediaItemIndex
        val index = if (player.currentMediaItem?.localConfiguration?.uri == track.uri) {
            currentIndex
        } else {
            queueIndex
        }

        if (index < 0) {
            Log.w(TAG, "Resume after metadata change: track is not in the queue")
            return
        }

        val resumePosition = position.coerceAtLeast(0L)
        player.replaceMediaItem(index, track.mediaItem)
        player.prepare()
        player.seekTo(index, resumePosition)
        player.play()

        _playbackState.update {
            it.copy(
                currentTrack = track,
                currentMediaItemIndex = index,
                position = resumePosition,
                isPlaying = true
            )
        }
    }

    fun setPickedCoverArtBytes(bytes: ByteArray) {
        _manualInfoEditSheetState.update {
            it.copy(
                pickedCoverArtBytes = bytes
            )
        }
    }

    fun onFolderPicked(path: String) {
        if (settings.isScanModeInclusive.value) {
            settings.updateExtraScanFolders(settings.extraScanFolders.value + path)
        } else {
            settings.updateExcludedScanFolders(settings.extraScanFolders.value + path)
        }
    }

    fun onLyricsPicked(lyrics: String) {
        lyricsTargetTrack()?.let { track ->
            val lyrics = try {
                val syncedLyrics = lyrics.toSyncedLyrics()

                Lyrics(
                    uri = track.uri.toString(),
                    synced = syncedLyrics,
                    plain = syncedLyrics.map { it.second },
                    areFromRemote = false
                )
            } catch (_: IllegalArgumentException) {
                Lyrics(
                    uri = track.uri.toString(),
                    plain = lyrics.split('\n'),
                    areFromRemote = false
                )
            }
            viewModelScope.launch {
                lyricsRepository.insertLyrics(lyrics)
            }

            _lyricsControlSheetState.update {
                it.copy(
                    lyricsFromRepository = lyrics
                )
            }

            if (_playbackState.value.currentTrack?.uri == track.uri) {
                _playbackState.update {
                    it.copy(
                        lyrics = lyrics,
                        isLoadingLyrics = false
                    )
                }
            }
        }
    }

    fun onLyricsPasted(lyrics: String?) {
        if (lyrics.isNullOrBlank()) {
            viewModelScope.launch {
                SnackbarController.sendEvent(
                    SnackbarEvent(
                        message = R.string.clipboard_is_empty
                    )
                )
            }
            return
        }

        onLyricsPicked(lyrics)
    }

    private fun lyricsTargetTrack(): Track? {
        return if (_trackInfoSheetState.value.isShown) {
            _trackInfoSheetState.value.track
        } else _playbackState.value.currentTrack
    }

    private fun startPositionUpdate(): Job {
        return viewModelScope.launch {
            player?.let { player ->
                while (_playbackState.value.isPlaying) {
                    _playbackState.update {
                        it.copy(
                            position = player.currentPosition
                        )
                    }
                    delay(200)
                }
            }
        }
    }

    /**
     * Shuffles the queue so the playing song becomes the first item and every
     * other song is shuffled after it. The current song keeps playing from the
     * same position: it is never removed or re-prepared, only the items around
     * it are replaced.
     *
     * The reorder uses a few bulk [Player] calls instead of one call per track,
     * which keeps it fast even for very large queues.
     */
    private fun shuffleTracksAfterCurrent() {
        val activePlayer = player ?: return
        val playlist = _playbackState.value.playlist ?: return
        val tracks = playlist.trackList
        if (tracks.size < 2) return

        val currentIndex = activePlayer.currentMediaItemIndex
            .takeIf { it in tracks.indices }
            ?: _playbackState.value.currentMediaItemIndex.takeIf { it in tracks.indices }
            ?: return
        val currentTrack = tracks[currentIndex]
        val others = tracks.toMutableList().apply { removeAt(currentIndex) }.shuffled()
        val shuffledTracks = buildList(tracks.size) {
            add(currentTrack)
            addAll(others)
        }
        val position = activePlayer.currentPosition

        val reordered = if (activePlayer.mediaItemCount == tracks.size) {
            reorderAroundCurrentItem(before = emptyList(), after = others)
        } else {
            // Rare desync between the UI queue and the player queue.
            replaceQueueAtomically(shuffledTracks, 0, position)
        }
        if (!reordered) return

        val shuffledPlaylist = playlist.copy(trackList = shuffledTracks)
        _playbackState.update {
            it.copy(
                playlist = shuffledPlaylist,
                currentTrack = currentTrack,
                currentMediaItemIndex = 0,
                position = position
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            savedPlayerState.playlist = shuffledPlaylist
        }
    }

    /**
     * Returns a copy of [tracks] with the item at [currentIndex] first and all
     * other items shuffled after it. Used when a queue is started while shuffle
     * is already enabled.
     */
    private fun shuffleAround(tracks: List<Track>, currentIndex: Int): List<Track> {
        if (currentIndex !in tracks.indices) return tracks

        val currentTrack = tracks[currentIndex]
        val others = tracks.toMutableList().apply { removeAt(currentIndex) }.shuffled()
        return buildList(tracks.size) {
            add(currentTrack)
            addAll(others)
        }
    }

    /**
     * Reorders the live queue around the currently playing item by removing
     * every other item and re-inserting [before] ahead of it and [after] behind
     * it. The playing item itself is never removed, so playback is not
     * interrupted or re-buffered.
     */
    private fun reorderAroundCurrentItem(before: List<Track>, after: List<Track>): Boolean {
        val activePlayer = player ?: return false
        val count = activePlayer.mediaItemCount
        val currentIndex = activePlayer.currentMediaItemIndex
        if (currentIndex !in 0 until count) return false

        isReorderingQueue = true
        try {
            // Remove everything after the playing item, then everything before
            // it, leaving the playing item as the only item at index 0.
            if (currentIndex + 1 < count) {
                activePlayer.removeMediaItems(currentIndex + 1, count)
            }
            if (currentIndex > 0) {
                activePlayer.removeMediaItems(0, currentIndex)
            }

            if (before.isNotEmpty()) {
                activePlayer.addMediaItems(0, before.map { it.mediaItem })
            }
            if (after.isNotEmpty()) {
                activePlayer.addMediaItems(activePlayer.mediaItemCount, after.map { it.mediaItem })
            }
        } finally {
            isReorderingQueue = false
        }

        return true
    }

    /**
     * Replaces the whole queue in one atomic operation. Only used as a fallback
     * when the player queue and the UI queue have drifted apart.
     */
    private fun replaceQueueAtomically(
        tracks: List<Track>,
        currentIndex: Int,
        position: Long
    ): Boolean {
        val activePlayer = player ?: return false
        if (tracks.isEmpty()) return false

        val startIndex = currentIndex.coerceIn(0, tracks.lastIndex)
        isReorderingQueue = true
        try {
            activePlayer.setMediaItems(
                tracks.map { it.mediaItem },
                startIndex,
                position
            )
            activePlayer.prepare()
        } finally {
            isReorderingQueue = false
        }

        return true
    }

    /**
     * Puts the queue back into the order it had before shuffle was enabled.
     *
     * The snapshot is reconciled with the live queue first: tracks that were
     * removed while shuffle was on are dropped and tracks that were added are
     * appended, so restoring never loses songs. Reordering removes and
     * re-inserts the items around the playing one in bulk, so the current song
     * keeps playing and even huge queues restore instantly.
     */
    private fun restoreOriginalQueue() {
        val activePlayer = player ?: return
        val state = _playbackState.value
        val playlist = state.playlist ?: return
        val originalTracks = state.originalTrackList ?: return
        val currentTracks = playlist.trackList
        if (currentTracks.isEmpty()) return

        // Keep the saved original order for tracks that still exist and append
        // anything that was added after the snapshot was taken. Grouping by key
        // keeps this linear even for very large queues (and duplicate tracks).
        val currentKeys = currentTracks.map(::trackKey)
        val availableByKey = HashMap<String, ArrayDeque<Track>>(currentTracks.size)
        currentTracks.forEachIndexed { index, track ->
            availableByKey.getOrPut(currentKeys[index]) { ArrayDeque() }.addLast(track)
        }

        val restored = ArrayList<Track>(currentTracks.size)
        val matchedByKey = HashMap<String, Int>()
        originalTracks.forEach { original ->
            val key = trackKey(original)
            val match = availableByKey[key]?.removeFirstOrNull() ?: return@forEach
            restored.add(match)
            matchedByKey[key] = (matchedByKey[key] ?: 0) + 1
        }

        val seenByKey = HashMap<String, Int>()
        currentTracks.forEachIndexed { index, track ->
            val key = currentKeys[index]
            val seen = seenByKey[key] ?: 0
            seenByKey[key] = seen + 1
            if (seen >= (matchedByKey[key] ?: 0)) {
                restored.add(track)
            }
        }
        if (restored.isEmpty()) return

        val playingItem = activePlayer.currentMediaItem
        val targetCurrentIndex = restored.indexOfFirst { it.mediaItem == playingItem }
            .takeIf { it >= 0 }
            ?: state.currentTrack
                ?.let { track -> restored.indexOfFirst { trackKey(it) == trackKey(track) } }
                ?.takeIf { it >= 0 }
            ?: activePlayer.currentMediaItemIndex.coerceIn(0, restored.lastIndex)

        if (activePlayer.mediaItemCount == currentTracks.size && targetCurrentIndex in restored.indices) {
            val before = restored.subList(0, targetCurrentIndex)
            val after = restored.subList(targetCurrentIndex + 1, restored.size)
            if (!reorderAroundCurrentItem(before, after)) return
        } else {
            // Rare desync between the UI queue and the player queue. Reload
            // the queue while keeping the current track and position.
            val position = activePlayer.currentPosition
            if (!replaceQueueAtomically(restored, targetCurrentIndex, position)) return
        }

        val restoredPlaylist = playlist.copy(trackList = restored)
        _playbackState.update {
            it.copy(
                playlist = restoredPlaylist,
                currentTrack = restored[targetCurrentIndex],
                currentMediaItemIndex = targetCurrentIndex,
                originalTrackList = null,
                position = activePlayer.currentPosition
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            savedPlayerState.playlist = restoredPlaylist
            savedPlayerState.originalQueue = null
        }
    }

    /**
     * Stable identity of a track across queue refreshes and app restarts.
     * Two occurrences of the same file share a key on purpose; restore matches
     * them by position.
     */
    private fun trackKey(track: Track): String = "${track.uri}|${track.data}"

    private fun applyRepeatMode(repeatMode: RepeatMode) {
        // Shuffle is implemented by reordering the queue itself, so ExoPlayer's
        // own shuffle mode must stay off. Otherwise the played order and the
        // queue shown in the UI would disagree.
        player?.shuffleModeEnabled = false

        when (repeatMode) {
            RepeatMode.RepeatOne -> {
                player?.repeatMode = Player.REPEAT_MODE_ONE
            }

            RepeatMode.RepeatAll -> {
                player?.repeatMode = Player.REPEAT_MODE_ALL
            }

            RepeatMode.Off -> {
                player?.repeatMode = Player.REPEAT_MODE_OFF
            }
        }
    }

    private fun readLyricsFromTag(track: Track): Lyrics? {
        var lyrics: Lyrics? = null

        val readResult = lyricsReader.readFromTag(track)
        when (readResult) {
            is Result.Success -> {
                lyrics = readResult.data
            }

            is Result.Error -> {
                viewModelScope.launch {
                    when (readResult.error) {
                        DataError.Local.NoReadPermission -> {
                            SnackbarController.sendEvent(
                                SnackbarEvent(
                                    message = R.string.no_read_permission
                                )
                            )
                        }

                        DataError.Local.FailedToRead -> {
                            SnackbarController.sendEvent(
                                SnackbarEvent(
                                    message = R.string.failed_to_read
                                )
                            )
                        }

                        else -> {
                            SnackbarController.sendEvent(
                                SnackbarEvent(
                                    message = R.string.unknown_error_occurred
                                )
                            )
                        }
                    }
                }
            }
        }

        return lyrics
    }

    private fun fetchLyricsForAllTracks() {
        if (lyricsFetchAllJob?.isActive == true) return

        val tracks = _trackList.value
        _settingsSheetState.update {
            it.copy(
                lyricsFetchProgress = LyricsFetchProgress(
                    isRunning = tracks.isNotEmpty(),
                    isFinished = tracks.isEmpty(),
                    total = tracks.size
                )
            )
        }

        lyricsFetchAllJob = viewModelScope.launch(Dispatchers.IO) {
            var processed = 0
            var found = 0
            var shouldStop = false
            var stopReason: LyricsFetchStopReason? = null
            var hasMadeRequest = false

            try {
                for (track in tracks) {
                    coroutineContext.ensureActive()
                    val cachedLyrics = lyricsRepository.getLyricsByUri(track.uri.toString())
                    if (cachedLyrics != null) {
                        found++
                    } else if (track.title != null && track.artist != null) {
                        if (hasMadeRequest) delay(300)
                        hasMadeRequest = true

                        when (val result = lyricsProvider.getLyrics(track)) {
                            is Result.Success -> {
                                lyricsRepository.insertLyrics(result.data)
                                found++
                                if (_playbackState.value.currentTrack?.uri == track.uri) {
                                    _playbackState.update {
                                        it.copy(
                                            lyrics = result.data,
                                            isLoadingLyrics = false
                                        )
                                    }
                                }
                            }

                            is Result.Error -> {
                                when (result.error) {
                                    DataError.Network.BadRequest,
                                    DataError.Network.NotFound,
                                    DataError.Network.ParseError -> Unit

                                    else -> {
                                        shouldStop = true
                                        stopReason = when (result.error) {
                                            DataError.Network.NoInternet,
                                            DataError.Network.RequestTimeout -> LyricsFetchStopReason.Network

                                            DataError.Network.ServiceUnavailable -> LyricsFetchStopReason.RateLimited
                                            else -> LyricsFetchStopReason.Other
                                        }
                                    }
                                }
                            }
                        }
                    }

                    processed++
                    _settingsSheetState.update {
                        it.copy(
                            lyricsFetchProgress = LyricsFetchProgress(
                                isRunning = !shouldStop && processed < tracks.size,
                                isFinished = shouldStop || processed == tracks.size,
                                stoppedEarly = shouldStop,
                                processed = processed,
                                total = tracks.size,
                                found = found,
                                stopReason = stopReason
                            )
                        )
                    }

                    if (shouldStop || processed == tracks.size) break
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                shouldStop = true
                stopReason = LyricsFetchStopReason.Other
            } finally {
                _settingsSheetState.update {
                    it.copy(
                        lyricsFetchProgress = it.lyricsFetchProgress.copy(
                            isRunning = false,
                            isFinished = true,
                            stoppedEarly = shouldStop ||
                                    (processed < tracks.size && !coroutineContext.isActive),
                            processed = processed,
                            total = tracks.size,
                            found = found,
                            stopReason = stopReason
                        )
                    )
                }
            }
        }
    }

    private suspend fun fetchLyrics(track: Track): Lyrics? {
        return withContext(Dispatchers.IO) {
            if (track.title == null || track.artist == null) {
                SnackbarController.sendEvent(
                    SnackbarEvent(
                        message = R.string.cant_look_for_lyrics_title_or_artist_is_missing
                    )
                )
                return@withContext null
            }

            var lyrics: Lyrics? = null
            val result = lyricsProvider.getLyrics(track)

            when (result) {
                is Result.Success -> {
                    lyrics = result.data
                    lyricsRepository.insertLyrics(lyrics)
                }

                is Result.Error -> {
                    when (result.error) {
                        DataError.Network.BadRequest -> {
                            SnackbarController.sendEvent(
                                SnackbarEvent(
                                    message = R.string.cant_look_for_lyrics_title_or_artist_is_missing
                                )
                            )
                        }

                        DataError.Network.NotFound -> {
                            SnackbarController.sendEvent(
                                SnackbarEvent(
                                    message = R.string.lyrics_not_found
                                )
                            )
                        }

                        DataError.Network.ParseError -> {
                            SnackbarController.sendEvent(
                                SnackbarEvent(
                                    message = R.string.failed_to_parse_response
                                )
                            )
                        }

                        DataError.Network.NoInternet -> {
                            SnackbarController.sendEvent(
                                SnackbarEvent(
                                    message = R.string.no_internet
                                )
                            )
                        }

                        else -> {
                            SnackbarController.sendEvent(
                                SnackbarEvent(
                                    message = R.string.unknown_error_occurred
                                )
                            )
                        }
                    }
                }
            }

            lyrics
        }
    }

    private fun loadLyrics() {
        _playbackState.value.currentTrack?.let { currentTrack ->
            if (currentTrack.uri.toString() == _playbackState.value.lyrics?.uri) return

            viewModelScope.launch {
                _playbackState.update {
                    it.copy(
                        lyrics = null,
                        isLoadingLyrics = true
                    )
                }

                var lyrics: Lyrics? = lyricsRepository.getLyricsByUri(currentTrack.uri.toString())
                    ?: readLyricsFromTag(currentTrack)
                        ?.also { lyricsRepository.insertLyrics(it) }

                // Nothing cached locally: fetch on demand when the user opens the lyrics
                // screen, instead of automatically looking up every track at app start.
                if (lyrics == null) {
                    lyrics = fetchLyrics(currentTrack)
                }

                _playbackState.update {
                    it.copy(
                        lyrics = lyrics,
                        isLoadingLyrics = false
                    )
                }
            }
        }
    }

    fun parseM3U(playlistName: String, fileContent: String) {
        viewModelScope.launch {
            val paths = fileContent.lines().fastFilter { it.startsWith("/") }
            val tracks = paths.map { path ->
                _trackList.value.fastFirstOrNull { path == it.data }
            }.filterNotNull()
            val name = playlistName.filter { it.isDigit() || it.isLetter() || it.isWhitespace() }

            playlistRepository.insertPlaylist(
                Playlist(
                    name = name,
                    trackList = tracks
                )
            )

            SnackbarController.sendEvent(
                SnackbarEvent(
                    message = R.string.imported_successfully
                )
            )
        }
    }

    /**
     * Returns next element after [index]. If next element index is out of bounds returns first element.
     * If index is negative returns `null`
     */
    override fun onCleared() {
        positionUpdateJob?.cancel()
        player?.removeListener(playerListener)
        player = null
        super.onCleared()
    }

    private fun <T> List<T>.nextAfterOrNull(index: Int): T? {
        if (isEmpty()) return null
        return getOrNull((index + 1) % size)
    }

    private companion object {
        const val TAG = "PlayerViewModel"
    }
}
