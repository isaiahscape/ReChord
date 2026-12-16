package com.music.bitchord.ui.tv.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.media3.session.MediaController
import com.music.bitchord.data.LocalGroups
import com.music.bitchord.data.LocalLibraryIndex
import com.music.bitchord.data.OfflinePlaylists
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.download.Downloads
import com.music.bitchord.playback.SleepTimer
import com.music.bitchord.playback.toMediaItem
import com.music.bitchord.ui.LocalPages
import com.music.bitchord.ui.isUnavailable
import com.music.bitchord.ui.tv.components.TvArtwork
import com.music.bitchord.ui.tv.components.TvDialog
import com.music.bitchord.ui.tv.components.TvDialogButton
import com.music.bitchord.ui.tv.components.TvListRow
import com.music.bitchord.ui.tv.components.TvTextField
import com.music.bitchord.ui.tv.components.tvInitialFocus

/**
 * A song's actions from anywhere outside the player: works out which pages of
 * the local library its album and artist have, then shows the menu.
 */
@Composable
fun TvSongMenu(
    song: Song,
    mediaController: MediaController?,
    onNavigateToDetail: (browseId: String, title: String, subtitle: String, thumbnailUrl: String?, type: BrowseType) -> Unit,
    onDismiss: () -> Unit,
) {
    val library by LocalLibraryIndex.songs.collectAsState()
    val albumId = remember(song, library) { song.albumPage(library) }
    val artistId = remember(song, library) { song.artistPage(library) }
    TvSongActionMenuDialog(
        song = song,
        mediaController = mediaController,
        onOpenAlbum = albumId?.let { id ->
            { onNavigateToDetail(id, song.albumName.orEmpty(), song.artist, song.thumbnailUrl, BrowseType.ALBUM) }
        },
        onOpenArtist = artistId?.let { id ->
            { onNavigateToDetail(id, song.artist, "", null, BrowseType.ARTIST) }
        },
        onDismiss = onDismiss,
    )
}

/** Whether this is a file on the TV or a drive, whose album and artist always have a page. */
private val Song.isDeviceFile: Boolean
    get() = localUri != null && (videoId.startsWith("content://") || videoId.startsWith("file://"))

private fun Song.albumPage(library: List<Song>): String? =
    if (isDeviceFile) {
        albumName?.takeIf { it.isNotBlank() }?.let { LocalGroups.albumPageId(LocalPages.LIBRARY, it) }
    } else {
        LocalPages.album(albumName, library)
    }

private fun Song.artistPage(library: List<Song>): String? =
    if (isDeviceFile) {
        artist.takeIf { it.isNotBlank() && !it.equals("Unknown Artist", ignoreCase = true) }
            ?.let { LocalGroups.artistPageId(LocalPages.LIBRARY, it) }
    } else {
        LocalPages.artist(artist, library)
    }

/**
 * The tvOS action sheet for a track: the song itself at the top, then a short
 * list of plain actions — one line each, a glyph on the right, the white
 * platter on whichever has focus. Likes and playlists hold files, so a song that
 * is only an add-on's stream does not offer them.
 */
@Composable
fun TvSongActionMenuDialog(
    song: Song,
    mediaController: MediaController?,
    onOpenAlbum: (() -> Unit)? = null,
    onOpenArtist: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val saved by Downloads.saved.collectAsState()
    val liked by OfflinePlaylists.liked.collectAsState()
    // A song kept from an online catalogue, with no copy here, has nothing to queue.
    val queueable = !isUnavailable(song, saved.keys)
    val isFile = song.localUri != null
    val isLiked = song.localUri?.let { it in liked } == true
    var sheet by remember { mutableStateOf(SongSheet.Actions) }
    val sleepDeadline by SleepTimer.deadline.collectAsState()
    val sleepAfterTrack by SleepTimer.afterTrack.collectAsState()
    val nerdStats by AppSettings.showNerdStats.collectAsState()

    when (sheet) {
        SongSheet.Playlist -> {
            TvAddToPlaylistDialog(song = song, onDismiss = onDismiss)
            return
        }
        SongSheet.Sleep -> {
            TvSleepTimerDialog(onDismiss = onDismiss)
            return
        }
        SongSheet.Equalizer -> {
            TvEqualizerDialog(onDismiss = onDismiss)
            return
        }
        SongSheet.Actions -> Unit
    }

    TvDialog(title = song.title, message = song.artist.ifBlank { null }, onDismissRequest = onDismiss) {
        TvArtwork(
            url = song.thumbnailUrl,
            px = 320,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .padding(bottom = 18.dp)
                .size(77.dp),
        )
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 288.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (queueable) {
                item {
                    TvListRow(
                        title = "Play Next",
                        trailingIcon = Icons.AutoMirrored.Rounded.QueueMusic,
                        modifier = Modifier.tvInitialFocus(),
                        onClick = {
                            mediaController?.let { it.addMediaItem(it.currentMediaItemIndex + 1, song.toMediaItem()) }
                            onDismiss()
                        },
                    )
                }
                item {
                    TvListRow(
                        title = "Play Last",
                        trailingIcon = Icons.Rounded.PlaylistPlay,
                        onClick = {
                            mediaController?.addMediaItem(song.toMediaItem())
                            onDismiss()
                        },
                    )
                }
            }
            if (isFile) {
                item {
                    TvListRow(
                        title = if (isLiked) "Unlove" else "Love",
                        trailingIcon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        onClick = {
                            OfflinePlaylists.toggleLike(song)
                            onDismiss()
                        },
                    )
                }
                item {
                    TvListRow(
                        title = "Add to Playlist…",
                        trailingIcon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        onClick = { sheet = SongSheet.Playlist },
                    )
                }
            }
            if (onOpenAlbum != null) {
                item {
                    TvListRow(
                        title = "Go to Album",
                        trailingIcon = Icons.Rounded.Album,
                        onClick = {
                            onDismiss()
                            onOpenAlbum()
                        },
                    )
                }
            }
            if (onOpenArtist != null) {
                item {
                    TvListRow(
                        title = "Go to Artist",
                        trailingIcon = Icons.Rounded.Person,
                        onClick = {
                            onDismiss()
                            onOpenArtist()
                        },
                    )
                }
            }
            item {
                TvListRow(
                    title = "Equalizer",
                    trailingIcon = Icons.Rounded.Equalizer,
                    modifier = Modifier.tvInitialFocus(enabled = !queueable),
                    onClick = { sheet = SongSheet.Equalizer },
                )
            }
            item {
                TvListRow(
                    title = "Sleep Timer",
                    value = if (sleepDeadline != null || sleepAfterTrack) "On" else "Off",
                    trailingIcon = Icons.Rounded.Timer,
                    onClick = { sheet = SongSheet.Sleep },
                )
            }
            item {
                TvListRow(
                    title = "Stats for Nerds",
                    value = if (nerdStats) "On" else "Off",
                    trailingIcon = Icons.Rounded.Info,
                    onClick = { AppSettings.setShowNerdStats(!nerdStats) },
                )
            }
        }
    }
}

private enum class SongSheet { Actions, Playlist, Sleep, Equalizer }

/** Picks one of the playlists kept on this TV for the song, or names a new one for it. */
@Composable
fun TvAddToPlaylistDialog(
    song: Song,
    onDismiss: () -> Unit,
) {
    val stored by OfflinePlaylists.playlists.collectAsState()
    val playlists = remember(stored) { stored.filterNot { it.isLiked } }
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<String?>(null) }

    val done = result
    when {
        done != null -> TvDialog(title = done, onDismissRequest = onDismiss) {
            TvDialogButton(text = "OK", onClick = onDismiss, initialFocus = true)
        }
        creating -> TvDialog(
            title = "New Playlist",
            message = "It will be kept on this TV, with this song in it.",
            onDismissRequest = { creating = false },
        ) {
            val create = {
                if (name.isNotBlank()) {
                    OfflinePlaylists.create(name, listOf(song))
                    result = "Added to “${name.trim()}”"
                }
            }
            TvTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = "Playlist Name",
                capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Done,
                onImeAction = create,
                modifier = Modifier.tvInitialFocus(),
            )
            Spacer(modifier = Modifier.size(16.dp))
            TvDialogButton(text = "Create", enabled = name.isNotBlank(), onClick = create)
            Spacer(modifier = Modifier.size(6.dp))
            TvDialogButton(text = "Cancel", onClick = { creating = false })
        }
        else -> TvDialog(title = "Add to Playlist", message = song.title, onDismissRequest = onDismiss) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 272.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                item {
                    TvListRow(
                        title = "New Playlist…",
                        trailingIcon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        modifier = Modifier.tvInitialFocus(),
                        onClick = { creating = true },
                    )
                }
                items(playlists, key = { it.id }) { playlist ->
                    TvListRow(
                        title = playlist.title,
                        value = if (playlist.songs.size == 1) "1 song" else "${playlist.songs.size} songs",
                        onClick = {
                            val added = OfflinePlaylists.add(listOf(playlist.id), listOf(song)).added
                            result = if (added > 0) "Added to “${playlist.title}”" else "Already in “${playlist.title}”"
                        },
                    )
                }
            }
        }
    }
}

/** Stop playback after a while, or at the end of this song. */
@Composable
fun TvSleepTimerDialog(onDismiss: () -> Unit) {
    val deadline by SleepTimer.deadline.collectAsState()
    val afterTrack by SleepTimer.afterTrack.collectAsState()
    val active = deadline != null || afterTrack

    TvDialog(title = "Sleep Timer", message = "Stop playing music after", onDismissRequest = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf(15, 30, 45, 60).forEachIndexed { index, minutes ->
                TvListRow(
                    title = "$minutes Minutes",
                    modifier = if (index == 0) Modifier.tvInitialFocus() else Modifier,
                    onClick = {
                        SleepTimer.start(minutes)
                        onDismiss()
                    },
                )
            }
            TvListRow(
                title = "End of Current Song",
                trailingIcon = if (afterTrack) Icons.Rounded.Check else null,
                onClick = {
                    SleepTimer.startAfterTrack()
                    onDismiss()
                },
            )
            if (active) {
                TvListRow(
                    title = "Turn Off Timer",
                    destructive = true,
                    onClick = {
                        SleepTimer.cancel()
                        onDismiss()
                    },
                )
            }
        }
    }
}
