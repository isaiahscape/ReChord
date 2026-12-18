package app.shift.player.data.sources

import app.shift.player.data.lyrics.LyricLine
import app.shift.player.data.model.Song

/*
 * What a source can do beyond searching and streaming. Optional, so a source
 * that has no library to walk, no play count to keep or no lyrics of its own
 * never has to pretend: callers ask with `as?` and skip the ones that can't.
 */

/** A source whose library can be walked: songs, albums, artists, playlists. */
interface BrowsableSource : MusicSource {
    /**
     * One page of [node]. May throw; the caller shows the failure on the page
     * rather than an empty listing.
     */
    suspend fun browse(node: BrowseNode, page: PageRequest): BrowsePage
}

/** A place in a server's library. Ids are the server's own. */
sealed interface BrowseNode {
    /** The server's front page: its albums, artists and playlists, then every song. */
    data object Root : BrowseNode
    data object AllSongs : BrowseNode
    data object Albums : BrowseNode
    data object Artists : BrowseNode
    data object Playlists : BrowseNode
    data class Album(val id: String) : BrowseNode
    data class Artist(val id: String) : BrowseNode
    data class Playlist(val id: String) : BrowseNode
}

data class PageRequest(val start: Int, val size: Int = DEFAULT_SIZE) {
    companion object {
        const val DEFAULT_SIZE = 200
    }
}

/**
 * One page of a listing: the songs on it, the folders (albums, artists,
 * playlists) it leads to, and how many songs there are in all when the server
 * says, so the caller knows whether to ask for the next page.
 */
data class BrowsePage(
    val songs: List<Song>,
    val folders: List<BrowseFolder> = emptyList(),
    val total: Int? = null,
)

data class BrowseFolder(
    val node: BrowseNode,
    val title: String,
    val subtitle: String?,
    /** A token-free cover address, as songs carry; see `ServerArtwork`. */
    val artwork: String?,
)

/**
 * A source that wants to know what was played from it, so the server's own
 * "recently played" and play counts stay true. Every call is best effort and
 * never throws: a missed report is not worth interrupting playback for.
 */
interface PlayReportingSource : MusicSource {
    suspend fun reportStart(trackId: String, positionMs: Long)
    suspend fun reportProgress(trackId: String, positionMs: Long, paused: Boolean)

    /** [finished] is true when the track counts as listened to (played to the end or past the listen threshold). */
    suspend fun reportStop(trackId: String, positionMs: Long, finished: Boolean)
}

/**
 * A source that keeps lyrics for its own tracks. Asked before the lyrics
 * services; null means it has none, and the usual providers are asked as
 * before. Never throws.
 *
 * Not called `LyricsSource`: that name is the lyrics services' own enum.
 */
interface TrackLyricsSource : MusicSource {
    suspend fun lyrics(trackId: String): List<LyricLine>?
}
