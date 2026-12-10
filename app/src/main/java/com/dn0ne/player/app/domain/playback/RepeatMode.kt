package com.dn0ne.player.app.domain.playback

/**
 * Repeat behaviour. Shuffle is an independent on/off mode
 * ([com.dn0ne.player.app.presentation.components.playback.PlaybackState.shuffleEnabled]),
 * so the two can be combined freely.
 *
 * The declaration order is the order the repeat button cycles through:
 * repeat current -> repeat the whole queue -> stop after the queue ends.
 */
enum class RepeatMode {
    RepeatOne,
    RepeatAll,
    Off
}
