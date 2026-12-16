package com.music.bitchord.data.stats

import com.music.bitchord.data.OfflinePlaylist
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.spotify.LocalPlaylist
import kotlinx.serialization.Serializable

/**
 * A playlist as a backup file holds it, for both kinds kept on the device: the
 * user's own (likes among them) and the imported ones.
 *
 * Covers picked by hand are left out: they are files inside the app that wrote
 * the backup, and no other install can read those.
 */
@Serializable
data class BackupPlaylist(
    val id: String,
    val title: String,
    val songs: List<BackupSong> = emptyList(),
    val sourceKey: String? = null,
    val sourceModifiedMs: Long? = null,
    val userModified: Boolean = false,
) {
    fun toOffline() = OfflinePlaylist(
        id = id,
        title = title,
        songs = songs.filter { it.localUri != null }.map { it.toSong() },
        sourceKey = sourceKey,
        sourceModifiedMs = sourceModifiedMs,
        userModified = userModified,
    )

    fun toImported() = LocalPlaylist(id = id, title = title, songs = songs.map { it.toSong() })

    companion object {
        fun of(playlist: OfflinePlaylist) = BackupPlaylist(
            id = playlist.id,
            title = playlist.title,
            songs = playlist.songs.map(BackupSong::of),
            sourceKey = playlist.sourceKey,
            sourceModifiedMs = playlist.sourceModifiedMs,
            userModified = playlist.userModified,
        )

        fun of(playlist: LocalPlaylist) = BackupPlaylist(
            id = playlist.id,
            title = playlist.title,
            songs = playlist.songs.map(BackupSong::of),
        )
    }
}

/** What both playlist stores keep of a song, and nothing else of it. */
@Serializable
data class BackupSong(
    val videoId: String,
    val title: String = "",
    val artist: String = "",
    val thumbnailUrl: String? = null,
    val durationText: String? = null,
    val artistId: String? = null,
    val albumId: String? = null,
    val albumName: String? = null,
    val isVideo: Boolean = false,
    val localUri: String? = null,
    val localPath: String? = null,
    val dateAddedSeconds: Long? = null,
    val dateModifiedSeconds: Long? = null,
    val trackNumber: Int? = null,
    val clipStartMs: Long? = null,
    val clipEndMs: Long? = null,
) {
    fun toSong() = Song(
        videoId = videoId,
        title = title,
        artist = artist,
        thumbnailUrl = thumbnailUrl,
        durationText = durationText,
        artistId = artistId,
        albumId = albumId,
        albumName = albumName,
        isVideo = isVideo,
        localUri = localUri,
        localPath = localPath,
        localDateAddedSeconds = dateAddedSeconds,
        localDateModifiedSeconds = dateModifiedSeconds,
        trackNumber = trackNumber,
        clipStartMs = clipStartMs,
        clipEndMs = clipEndMs,
    )

    companion object {
        fun of(song: Song) = BackupSong(
            videoId = song.videoId,
            title = song.title,
            artist = song.artist,
            thumbnailUrl = song.thumbnailUrl?.takeUnless { it.startsWith(PRIVATE_FILES) },
            durationText = song.durationText,
            artistId = song.artistId,
            albumId = song.albumId,
            albumName = song.albumName,
            isVideo = song.isVideo,
            localUri = song.localUri,
            localPath = song.localPath,
            dateAddedSeconds = song.localDateAddedSeconds,
            dateModifiedSeconds = song.localDateModifiedSeconds,
            trackNumber = song.trackNumber,
            clipStartMs = song.clipStartMs,
            clipEndMs = song.clipEndMs,
        )

        /** Where an app's own files live: a cover there can't be read by another install. */
        private const val PRIVATE_FILES = "file:///data/"
    }
}

/**
 * The user's own playlists after a restore.
 *
 * Likes are joined, so restoring on a device that already has some loses none.
 * A playlist the file also holds, by id or by the playlist file it was read
 * from, becomes the file's version; one only this device has stays.
 */
internal fun mergeOffline(current: List<OfflinePlaylist>, incoming: List<OfflinePlaylist>): List<OfflinePlaylist> {
    val left = incoming.toMutableList()
    val merged = current.map { mine ->
        val theirs = left.firstOrNull { it.id == mine.id }
            ?: left.firstOrNull { it.sourceKey != null && it.sourceKey == mine.sourceKey }
            ?: return@map mine
        left.remove(theirs)
        if (mine.isLiked) {
            val known = mine.songs.mapTo(HashSet()) { it.localUri }
            mine.copy(songs = mine.songs + theirs.songs.filter { known.add(it.localUri) })
        } else {
            theirs.copy(customCoverPath = mine.customCoverPath)
        }
    }
    return merged + left
}

/** As [mergeOffline], for the imported playlists, which have no likes and no source file. */
internal fun mergeImported(current: List<LocalPlaylist>, incoming: List<LocalPlaylist>): List<LocalPlaylist> {
    val theirs = incoming.associateBy { it.id }
    val mine = current.mapTo(HashSet()) { it.id }
    return current.map { theirs[it.id] ?: it } + theirs.values.filterNot { it.id in mine }
}
