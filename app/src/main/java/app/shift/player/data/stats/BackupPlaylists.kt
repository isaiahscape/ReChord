package app.shift.player.data.stats

import app.shift.player.data.OfflinePlaylist
import app.shift.player.data.model.Song
import app.shift.player.data.model.normalizedArtistName
import app.shift.player.data.playlistKey
import app.shift.player.data.spotify.LocalPlaylist
import kotlinx.serialization.Serializable
import java.net.URI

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
            val known = mine.songs.mapTo(HashSet()) { it.playlistKey() }
            mine.copy(songs = mine.songs + theirs.songs.filter { known.add(it.playlistKey()) })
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

/** A song file as this device lists it, for [relinked]. */
internal class DeviceFile(
    val uri: String,
    val path: String?,
    val title: String,
    val artist: String,
    val artworkUrl: String?,
)

/**
 * These playlists with every song pointing at its file on this device.
 *
 * A song is saved by the number Android gave its file, and another phone gives
 * the same number to another file. So the number is believed only when the file
 * behind it is in the same place or carries the same title and artist.
 * Otherwise the song is looked for by its place, then by title and artist. One
 * that isn't here keeps its row under the place it had: it stays hidden, and
 * never plays something else.
 */
internal fun List<BackupPlaylist>.relinked(files: List<DeviceFile>): List<BackupPlaylist> {
    fun tags(title: String, artist: String) = normalizedArtistName(title) to normalizedArtistName(artist)
    val byUri = files.associateBy { it.uri }
    val byPath = files.filter { it.path != null }.associateBy { it.path }
    val byTags = files.groupBy { tags(it.title, it.artist) }

    fun relink(song: BackupSong): BackupSong {
        val uri = song.localUri ?: return song
        val wanted = tags(song.title, song.artist)
        val same = byUri[uri]?.takeIf { it.path == song.localPath || tags(it.title, it.artist) == wanted }
        if (same != null) return song
        val alike = byTags[wanted].orEmpty()
        val name = song.localPath?.substringAfterLast('/')
        val found = song.localPath?.let(byPath::get)
            ?: alike.firstOrNull { name != null && it.path?.endsWith("/$name") == true }
            ?: alike.singleOrNull()
        val newUri = when {
            found != null -> found.uri
            uri.startsWith("content://") -> "file://" + URI(null, null, song.localPath ?: "/${song.title}", null).rawPath
            else -> return song
        }
        return song.copy(
            videoId = if (song.videoId == uri) newUri else song.videoId,
            localUri = newUri,
            localPath = found?.path ?: song.localPath,
            // Covers are numbered by the device too.
            thumbnailUrl = found?.artworkUrl ?: song.thumbnailUrl?.takeUnless { it.startsWith("content://media/") },
        )
    }
    return map { playlist -> playlist.copy(songs = playlist.songs.map(::relink)) }
}
