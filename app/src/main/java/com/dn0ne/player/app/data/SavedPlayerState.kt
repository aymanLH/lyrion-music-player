package com.dn0ne.player.app.data

import android.content.Context
import com.dn0ne.player.app.domain.playback.RepeatMode
import com.dn0ne.player.app.domain.track.Playlist
import com.dn0ne.player.app.domain.track.Track
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class SavedPlayerState(context: Context) {
    private val sharedPreferences = context.getSharedPreferences("saved-player-state", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val playlistKey = "playlist"
    private val repeatModeKey = "repeat-mode"
    private val shuffleEnabledKey = "shuffle-enabled"
    private val originalQueueKey = "original-queue"
    private val legacyPlaybackModeKey = "playback-mode"
    private val trackKey = "track"

    var playlist: Playlist?
        get() = sharedPreferences.getString(playlistKey, null)
            ?.let { raw -> runCatching { json.decodeFromString<Playlist>(raw) }.getOrNull() }
        set(value) {
            with(sharedPreferences.edit()) {
                if (value == null) remove(playlistKey) else putString(playlistKey, json.encodeToString(value))
                apply()
            }
        }

    var repeatMode: RepeatMode
        get() {
            if (sharedPreferences.contains(repeatModeKey)) {
                return RepeatMode.entries.getOrElse(
                    sharedPreferences.getInt(repeatModeKey, RepeatMode.RepeatAll.ordinal)
                ) { RepeatMode.RepeatAll }
            }

            // Migrate from the old three-state "playback mode" (repeat, repeat
            // one, shuffle). Shuffle is now its own toggle, so map it to
            // repeat-all plus shuffle enabled.
            return when (sharedPreferences.getInt(legacyPlaybackModeKey, 0)) {
                1 -> RepeatMode.RepeatOne
                else -> RepeatMode.RepeatAll
            }
        }
        set(value) {
            with(sharedPreferences.edit()) {
                putInt(repeatModeKey, value.ordinal)
                apply()
            }
        }

    var shuffleEnabled: Boolean
        get() {
            if (sharedPreferences.contains(shuffleEnabledKey)) {
                return sharedPreferences.getBoolean(shuffleEnabledKey, false)
            }

            return sharedPreferences.getInt(legacyPlaybackModeKey, -1) == 2
        }
        set(value) {
            with(sharedPreferences.edit()) {
                putBoolean(shuffleEnabledKey, value)
                apply()
            }
        }

    var track: Track?
        get() = sharedPreferences.getString(trackKey, null)
            ?.let { raw -> runCatching { json.decodeFromString<Track>(raw) }.getOrNull() }
        set(value) {
            with(sharedPreferences.edit()) {
                if (value == null) remove(trackKey) else putString(trackKey, json.encodeToString(value))
                apply()
            }
        }

    /**
     * The queue order before shuffle was enabled, persisted so that turning
     * shuffle off restores it even after the app was restarted.
     */
    var originalQueue: List<Track>?
        get() = sharedPreferences.getString(originalQueueKey, null)
            ?.let { raw -> runCatching { json.decodeFromString<List<Track>>(raw) }.getOrNull() }
        set(value) {
            with(sharedPreferences.edit()) {
                if (value == null) {
                    remove(originalQueueKey)
                } else {
                    putString(originalQueueKey, json.encodeToString(value))
                }
                apply()
            }
        }
}
