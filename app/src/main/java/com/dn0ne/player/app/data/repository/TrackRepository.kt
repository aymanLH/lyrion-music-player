package com.dn0ne.player.app.data.repository

import com.dn0ne.player.app.domain.track.Track
import kotlinx.coroutines.flow.Flow

interface TrackRepository {
    fun getTracks(): List<Track>
    fun getFoldersWithAudio(): Set<String>
    fun observeMediaChanges(): Flow<Unit>
}