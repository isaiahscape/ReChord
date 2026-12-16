package com.music.bitchord.ui.tv.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.media3.session.MediaController
import com.music.bitchord.data.LocalLibraryIndex
import com.music.bitchord.data.OfflinePlaylists
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.UiState
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.LocalMusicScanMode
import com.music.bitchord.data.smb.SmbConfig
import com.music.bitchord.data.spotify.LocalPlaylistStore
import com.music.bitchord.data.webdav.WebDavConfig
import com.music.bitchord.playback.PlayerState
import com.music.bitchord.ui.LocalPages
import com.music.bitchord.ui.MainViewModel
import com.music.bitchord.ui.playableOrAll
import com.music.bitchord.ui.tv.components.TvActivityIndicator
import com.music.bitchord.ui.tv.components.TvButton
import com.music.bitchord.ui.tv.components.TvChromePinned
import com.music.bitchord.ui.tv.components.TvEmptyState
import com.music.bitchord.ui.tv.components.TvListRow
import com.music.bitchord.ui.tv.components.TvLockup
import com.music.bitchord.ui.tv.components.TvSongRow
import com.music.bitchord.ui.tv.dialogs.TvSongMenu
import com.music.bitchord.ui.tv.theme.TvDimensions

/** The sidebar entries whose contents show beside it. */
private enum class LibraryCategory(val title: String) {
    Device("On This Device"),
    Recent("Recently Played"),
    Playlists("Playlists"),
}

/** A sidebar entry that opens a page of its own. */
private class LibraryPage(val browseId: String, val title: String)

/** A playlist as the grid draws it, whichever of the two stores holds it. */
private class PlaylistCard(val browseId: String, val title: String, val count: Int, val artworkUrl: String?)

/**
 * Library, and the page the app opens on: categories down the left, the focused
 * one's contents on the right. The sidebar follows focus, so moving down it
 * previews each category; the entries with an arrow open pages. The file
 * servers are listed once they are set up.
 */
@Composable
fun TvLibraryScreen(
    viewModel: MainViewModel,
    mediaController: MediaController?,
    playerState: PlayerState,
    onNavigateToDetail: (browseId: String, title: String, subtitle: String, thumbnailUrl: String?, type: BrowseType) -> Unit,
    onNavigateToNowPlaying: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TvChromePinned()
    var menuSong by remember { mutableStateOf<Song?>(null) }
    var selected by rememberSaveable { mutableStateOf(LibraryCategory.Device) }
    val smbHost by AppSettings.smbHost.collectAsState()
    val smbShare by AppSettings.smbShare.collectAsState()
    val webdavUrl by AppSettings.webdavUrl.collectAsState()
    val pages = remember(smbHost, smbShare, webdavUrl) {
        buildList {
            add(LibraryPage(OfflinePlaylists.PREFIX + OfflinePlaylists.LIKED_ID, "Liked Songs"))
            add(LibraryPage("local:downloads", "Downloaded"))
            if (SmbConfig.isConfigured(smbHost, smbShare)) add(LibraryPage(SmbConfig.BROWSE_ID, "SMB"))
            if (WebDavConfig.isConfigured(webdavUrl)) add(LibraryPage(WebDavConfig.BROWSE_ID, "WebDAV"))
        }
    }
    val play = rememberTvPlay(mediaController, onNavigateToNowPlaying)

    Row(
        modifier = modifier
            .fillMaxSize()
            .padding(top = TvDimensions.ContentTop),
    ) {
        LazyColumn(
            modifier = Modifier
                .width(240.dp)
                .fillMaxHeight(),
            contentPadding = PaddingValues(start = TvDimensions.SafeMarginHorizontal - 10.dp, end = 6.dp, bottom = 32.dp, top = 5.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            items(LibraryCategory.entries, key = { it.name }) { category ->
                TvListRow(
                    title = category.title,
                    resting = if (category == selected) Color.White.copy(alpha = 0.12f) else Color.Transparent,
                    onFocused = { selected = category },
                    onClick = { selected = category },
                )
            }
            items(pages, key = { it.browseId }) { page ->
                TvListRow(
                    title = page.title,
                    resting = Color.Transparent,
                    trailingIcon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    onClick = { onNavigateToDetail(page.browseId, page.title, "", null, BrowseType.PLAYLIST) },
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        ) {
            when (selected) {
                LibraryCategory.Device -> TvDeviceMusic(
                    viewModel = viewModel,
                    playingId = playerState.song?.videoId,
                    isPlaying = playerState.isPlaying,
                    onPlay = play,
                    onSongMenu = { menuSong = it },
                )
                LibraryCategory.Recent -> TvRecentlyPlayed(
                    viewModel = viewModel,
                    playingId = playerState.song?.videoId,
                    isPlaying = playerState.isPlaying,
                    onPlay = play,
                    onSongMenu = { menuSong = it },
                )
                LibraryCategory.Playlists -> TvPlaylists(onNavigateToDetail = onNavigateToDetail)
            }
        }
    }

    menuSong?.let { song ->
        TvSongMenu(
            song = song,
            mediaController = mediaController,
            onNavigateToDetail = onNavigateToDetail,
            onDismiss = { menuSong = null },
        )
    }
}

/**
 * The music on this TV and on drives plugged into it. Nothing is read until the
 * user asks for it once; from then on the list is brought up to date each time
 * this pane opens.
 */
@Composable
private fun TvDeviceMusic(
    viewModel: MainViewModel,
    playingId: String?,
    isPlaying: Boolean,
    onPlay: (List<Song>, Int) -> Unit,
    onSongMenu: (Song) -> Unit,
) {
    val scanMode by AppSettings.localMusicScanMode.collectAsState()
    val progress by LocalLibraryIndex.progress.collectAsState()
    val indexed by LocalLibraryIndex.songs.collectAsState()
    val page by viewModel.localRootPage.collectAsState()
    val access = rememberTvMusicAccess(onAnswered = viewModel::startLocalScanAll)
    val configured = scanMode != LocalMusicScanMode.NOT_CONFIGURED

    LaunchedEffect(Unit) { viewModel.refreshLocalLibraryIfConfigured() }
    // The index knows nothing of the drives TvUsbMusic adds, so every list it
    // publishes is followed by a read that includes them.
    LaunchedEffect(configured, progress.isActive, indexed) {
        if (configured && !progress.isActive) viewModel.reloadLocalDetail(LocalPages.LIBRARY)
    }

    // A drive plugged in changes nothing in the index, so its files are read directly too.
    val scanAgain: () -> Unit = {
        viewModel.refreshLocalLibrary()
        viewModel.reloadLocalDetail(LocalPages.LIBRARY)
    }

    val songs = (page.songs as? UiState.Success)?.data.orEmpty()
    when {
        songs.isNotEmpty() -> TvLibrarySongs(
            songs = songs,
            playingId = playingId,
            isPlaying = isPlaying,
            onPlay = onPlay,
            onSongMenu = onSongMenu,
            onScan = scanAgain,
        )
        !configured -> TvEmptyState(
            title = "Your Music Lives Here",
            message = "ReChord plays the music stored on this TV and on connected USB drives.",
            action = { TvButton(text = "Find Music", onClick = access.request) },
        )
        progress.isActive -> TvPaneLoading()
        !access.granted -> TvEmptyState(
            title = "Allow Access to Music",
            message = "ReChord needs permission to read music on this TV and on connected USB drives.",
            action = { TvButton(text = "Allow Access", onClick = access.request) },
        )
        else -> TvEmptyState(
            title = "No Music Found",
            message = "Copy songs to this TV or connect a USB drive, then scan again.",
            action = { TvButton(text = "Scan Again", onClick = scanAgain) },
        )
    }
}

@Composable
private fun TvRecentlyPlayed(
    viewModel: MainViewModel,
    playingId: String?,
    isPlaying: Boolean,
    onPlay: (List<Song>, Int) -> Unit,
    onSongMenu: (Song) -> Unit,
) {
    LaunchedEffect(Unit) { viewModel.loadHistory() }
    val history by viewModel.history.collectAsState()
    when (val state = history) {
        UiState.Loading -> TvPaneLoading()
        // The one error the history has is being empty.
        is UiState.Error -> TvEmptyState(title = "Nothing Played Yet", message = "Songs you play show up here.")
        is UiState.Success -> TvLibrarySongs(state.data, playingId, isPlaying, onPlay, onSongMenu)
    }
}

@Composable
private fun TvLibrarySongs(
    songs: List<Song>,
    playingId: String?,
    isPlaying: Boolean,
    onPlay: (List<Song>, Int) -> Unit,
    onSongMenu: (Song) -> Unit,
    onScan: (() -> Unit)? = null,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = TvDimensions.SafeMarginHorizontal, top = 5.dp, bottom = 38.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "actions") {
            Row(
                modifier = Modifier.padding(start = 11.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TvButton(text = "Play", onClick = { onPlay(songs.playableOrAll(), 0) })
                TvButton(text = "Shuffle", onClick = { onPlay(songs.playableOrAll().shuffled(), 0) })
                if (onScan != null) TvButton(text = "Scan Again", onClick = onScan)
            }
        }
        itemsIndexed(songs, key = { index, song -> "${song.videoId}#$index" }) { index, song ->
            TvSongRow(
                song = song,
                isCurrent = song.videoId == playingId,
                isPlaying = isPlaying,
                showArtwork = true,
                onClick = { onPlay(songs, index) },
                onLongClick = { onSongMenu(song) },
            )
        }
    }
}

/** The playlists kept on this device: the ones made here and the ones imported from files. */
@Composable
private fun TvPlaylists(
    onNavigateToDetail: (browseId: String, title: String, subtitle: String, thumbnailUrl: String?, type: BrowseType) -> Unit,
) {
    val offline by OfflinePlaylists.playlists.collectAsState()
    val imported by LocalPlaylistStore.playlists.collectAsState()
    val playlists = remember(offline, imported) {
        offline.filterNot { it.isLiked }.map {
            PlaylistCard(it.browseId, it.title, it.songs.size, it.customCoverUrl() ?: it.songs.cover())
        } + imported.map { PlaylistCard(it.browseId, it.title, it.songs.size, it.songs.cover()) }
    }
    if (playlists.isEmpty()) {
        TvEmptyState(
            title = "No Playlists",
            message = "Hold Select on a song and choose Add to Playlist to start one.",
        )
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(120.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 22.dp, end = TvDimensions.SafeMarginHorizontal, top = 11.dp, bottom = 38.dp),
        horizontalArrangement = Arrangement.spacedBy(TvDimensions.CardSpacing),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        items(playlists, key = { it.browseId }) { playlist ->
            TvLockup(
                title = playlist.title,
                subtitle = if (playlist.count == 1) "1 song" else "${playlist.count} songs",
                artworkUrl = playlist.artworkUrl,
                width = 120.dp,
                onClick = {
                    onNavigateToDetail(playlist.browseId, playlist.title, "", playlist.artworkUrl, BrowseType.PLAYLIST)
                },
            )
        }
    }
}

private fun List<Song>.cover(): String? = firstNotNullOfOrNull { it.thumbnailUrl?.takeIf(String::isNotBlank) }

@Composable
private fun TvPaneLoading() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        TvActivityIndicator()
    }
}
