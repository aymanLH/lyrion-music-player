package com.dn0ne.player.app.data.repository

import com.dn0ne.player.app.domain.track.Playlist
import com.dn0ne.player.app.domain.track.Track
import io.realm.kotlin.Realm
import io.realm.kotlin.UpdatePolicy
import io.realm.kotlin.ext.query
import io.realm.kotlin.types.RealmObject
import io.realm.kotlin.types.annotations.PrimaryKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class RealmPlaylistRepository(
    private val realm: Realm
): PlaylistRepository {
    override fun getPlaylists(): Flow<List<Playlist>> {
        return realm.query<PlaylistJson>().asFlow().map { results ->
            results.list.reversed().mapNotNull { it.toPlaylist() }
        }
    }

    override suspend fun insertPlaylist(playlist: Playlist) {
        val name = playlist.name ?: return
        realm.write {
            copyToRealm(instance = playlist.toPlaylistJson(name), updatePolicy = UpdatePolicy.ALL)
        }
    }

    override suspend fun updatePlaylistTrackList(playlist: Playlist, trackList: List<Track>) {
        val name = playlist.name ?: return
        realm.write {
            val queryResult = query<PlaylistJson>(query = "name = $0", name).find().firstOrNull()
            queryResult?.let {
                findLatest(it)?.json = playlist.copy(trackList = trackList).toPlaylistJson(name).json
            }
        }
    }

    override suspend fun deletePlaylist(playlist: Playlist) {
        val name = playlist.name ?: return
        realm.write {
            val queryResult = query<PlaylistJson>(query = "name = $0", name)
            delete(queryResult)
        }
    }

    override suspend fun renamePlaylist(playlist: Playlist, name: String) {
        deletePlaylist(playlist)
        insertPlaylist(playlist.copy(name = name))
    }
}

private val playlistJsonFormat = Json { ignoreUnknownKeys = true }

class PlaylistJson(): RealmObject {
    @PrimaryKey
    var name: String = ""
    var json: String = ""

    fun toPlaylist(): Playlist? = runCatching {
        playlistJsonFormat.decodeFromString<Playlist>(json)
    }.getOrNull()
}

fun Playlist.toPlaylistJson(overrideName: String? = null): PlaylistJson = PlaylistJson().apply {
    this.name = overrideName ?: this@toPlaylistJson.name ?: ""
    json = playlistJsonFormat.encodeToString(this@toPlaylistJson)
}