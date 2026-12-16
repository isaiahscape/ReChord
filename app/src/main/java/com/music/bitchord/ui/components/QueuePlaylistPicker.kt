package com.music.bitchord.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.music.bitchord.R
import com.music.bitchord.data.OfflinePlaylists
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.UserPlaylist

/**
 * One picker transaction over a frozen queue selection: [onComplete] once the
 * songs are filed, [onDismiss] when the sheet is closed without picking.
 *
 * A playlist on this device holds files, so a selected row that has none — an
 * add-on's stream — is left out and counted in the notice.
 */
@Composable
fun QueuePlaylistPicker(
    songs: List<Song>,
    onNotice: (String) -> Unit,
    onComplete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val selected = remember { songs.toList() }
    val compatible = remember { selected.filter { it.localUri != null } }
    val incompatible = selected.size - compatible.size
    var finished by remember { mutableStateOf(false) }

    val cancel: () -> Unit = {
        if (!finished) {
            finished = true
            onDismiss()
        }
    }
    val complete: (Int, Int, Int) -> Unit = { added, alreadyThere, failed ->
        if (!finished) {
            finished = true
            val base = context.getString(R.string.queue_playlist_added, added, selected.size)
            onNotice(
                if (incompatible == 0 && alreadyThere == 0 && failed == 0) base else context.getString(
                    R.string.queue_playlist_partial, base, incompatible, alreadyThere, failed,
                ),
            )
            onComplete()
        }
    }

    LaunchedEffect(Unit) { if (selected.isEmpty()) cancel() }
    // Keep the transaction composed even though the picker is no longer drawn.
    if (finished || selected.isEmpty()) return

    PlaylistPickerSheet(
        playlists = devicePlaylistChoices(),
        songs = selected,
        onDismiss = cancel,
        onAdd = { picked ->
            if (!finished) {
                val (added, alreadyThere, failed) = addToDevicePlaylists(picked, compatible)
                complete(added, alreadyThere, failed)
            }
        },
        onCreate = { title ->
            if (!finished) {
                // A new playlist holds each file once; a repeated queue row is already there.
                val created = compatible.isNotEmpty() &&
                    runCatching { OfflinePlaylists.create(title, compatible) }.isSuccess
                val distinct = compatible.distinctBy { it.localUri }.size
                if (created) complete(distinct, compatible.size - distinct, 0)
                else complete(0, 0, compatible.size)
            }
        },
    )
}

/** This device's playlists as the picker lists them, Liked first. */
@Composable
internal fun devicePlaylistChoices(): List<UserPlaylist> {
    val context = LocalContext.current
    val playlists by OfflinePlaylists.playlists.collectAsState()
    return remember(playlists, context) {
        playlists.map { playlist ->
            UserPlaylist(
                playlistId = playlist.id,
                title = playlist.title,
                subtitle = context.resources.getQuantityString(
                    R.plurals.song_count_plural, playlist.songs.size, playlist.songs.size,
                ),
                thumbnailUrl = playlist.songs.firstNotNullOfOrNull { it.thumbnailUrl }
                    .takeUnless { playlist.isLiked },
            )
        }
    }
}

/**
 * Adds [songs] to the device playlists picked, counting songs rather than
 * playlists: one every picked playlist already held is already there, and a
 * repeated queue row counts once.
 */
private fun addToDevicePlaylists(
    picked: List<UserPlaylist>,
    songs: List<Song>,
): Triple<Int, Int, Int> {
    val ids = picked.map { it.playlistId }.distinct()
    if (ids.isEmpty()) return Triple(0, 0, songs.size)
    val held = OfflinePlaylists.playlists.value.filter { it.id in ids }
        .map { playlist -> playlist.songs.mapNotNullTo(HashSet()) { it.localUri } }
    val distinct = songs.distinctBy { it.localUri }
    val alreadyThere = distinct.count { song -> held.isNotEmpty() && held.all { song.localUri in it } }
    if (runCatching { OfflinePlaylists.add(ids, songs) }.isFailure) return Triple(0, 0, songs.size)
    return Triple(distinct.size - alreadyThere, alreadyThere + songs.size - distinct.size, 0)
}
