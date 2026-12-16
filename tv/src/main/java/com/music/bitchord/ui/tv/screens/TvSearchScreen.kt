package com.music.bitchord.ui.tv.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.media3.session.MediaController
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.UiState
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.LocalMusicScanMode
import com.music.bitchord.data.sources.SourceRegistry
import com.music.bitchord.ui.MainViewModel
import com.music.bitchord.ui.SearchSource
import com.music.bitchord.ui.tv.components.TvActivityIndicator
import com.music.bitchord.ui.tv.components.TvButton
import com.music.bitchord.ui.tv.components.TvChromeScrollEffect
import com.music.bitchord.ui.tv.components.TvEmptyState
import com.music.bitchord.ui.tv.components.TvListRow
import com.music.bitchord.ui.tv.components.TvSegmented
import com.music.bitchord.ui.tv.components.TvShelfTitle
import com.music.bitchord.ui.tv.components.TvSongRow
import com.music.bitchord.ui.tv.components.TvTextField
import com.music.bitchord.ui.tv.dialogs.TvSongMenu
import com.music.bitchord.ui.tv.theme.TvDimensions

/**
 * Search over the music on this device and, when an add-on is switched on, over
 * the add-ons. The library answers as the query is typed; add-ons are asked
 * when it is submitted.
 */
@Composable
fun TvSearchScreen(
    viewModel: MainViewModel,
    mediaController: MediaController?,
    onNavigateToDetail: (browseId: String, title: String, subtitle: String, thumbnailUrl: String?, type: BrowseType) -> Unit,
    onNavigateToNowPlaying: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val query by viewModel.query.collectAsState()
    val source by viewModel.searchSource.collectAsState()
    val libraryResults by viewModel.libraryResults.collectAsState()
    val addonResults by viewModel.addonResults.collectAsState()
    val history by viewModel.searchHistory.collectAsState()
    val sourceConfigs by SourceRegistry.configs.collectAsState()
    val scanMode by AppSettings.localMusicScanMode.collectAsState()
    val hasAddons = remember(sourceConfigs) { SourceRegistry.enabledConfigs(sourceConfigs).isNotEmpty() }
    val keyboard = LocalSoftwareKeyboardController.current
    var menuSong by remember { mutableStateOf<Song?>(null) }
    val play = rememberTvPlay(mediaController, onNavigateToNowPlaying)
    val access = rememberTvMusicAccess(onAnswered = viewModel::startLocalScanAll)

    val listState = rememberLazyListState()
    TvChromeScrollEffect(listState)

    LaunchedEffect(hasAddons, source) {
        if (!hasAddons && source == SearchSource.ADDONS) viewModel.setSearchSource(SearchSource.LIBRARY)
    }
    LaunchedEffect(source, scanMode, access.granted) {
        if (source == SearchSource.LIBRARY) viewModel.loadLibrarySongs()
    }

    val results = if (source == SearchSource.LIBRARY) libraryResults else addonResults

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = TvDimensions.ContentTop, bottom = 45.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "field") {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = TvDimensions.SafeMarginHorizontal),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TvTextField(
                    value = query,
                    onValueChange = viewModel::onQueryChange,
                    placeholder = "Songs, Artists and Albums",
                    leadingIcon = Icons.Rounded.Search,
                    imeAction = ImeAction.Search,
                    onImeAction = {
                        keyboard?.hide()
                        viewModel.submitSearch()
                    },
                    modifier = Modifier.widthIn(max = 576.dp),
                )
                if (hasAddons) {
                    Spacer(modifier = Modifier.height(14.dp))
                    TvSegmented(
                        options = SearchSource.entries.map { it.label },
                        selectedIndex = source.ordinal,
                        onSelect = { viewModel.setSearchSource(SearchSource.entries[it]) },
                    )
                }
                Spacer(modifier = Modifier.height(11.dp))
            }
        }

        when (results) {
            null -> recentSearches(
                history = history,
                onSearch = {
                    keyboard?.hide()
                    viewModel.searchFor(it)
                },
                onClear = viewModel::clearSearchHistory,
            )
            UiState.Loading -> item(key = "loading") {
                Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                    TvActivityIndicator()
                }
            }
            is UiState.Error -> item(key = "error") {
                val needsAccess = source == SearchSource.LIBRARY &&
                    (scanMode == LocalMusicScanMode.NOT_CONFIGURED || !access.granted)
                TvEmptyState(
                    title = if (needsAccess) "Find Your Music" else "Nothing to Search",
                    message = if (needsAccess) {
                        "ReChord searches the music stored on this TV and on connected USB drives."
                    } else {
                        results.message
                    },
                    modifier = Modifier.height(256.dp),
                    action = {
                        TvButton(
                            text = if (needsAccess) "Find Music" else "Try Again",
                            onClick = when {
                                needsAccess -> access.request
                                source == SearchSource.LIBRARY -> viewModel::loadLibrarySongs
                                else -> viewModel::submitSearch
                            },
                        )
                    },
                )
            }
            is UiState.Success -> if (results.data.isEmpty()) {
                item(key = "empty") {
                    TvEmptyState(
                        title = "No Results",
                        message = "Nothing matched “$query”. Check the spelling or try other words.",
                        modifier = Modifier.height(256.dp),
                    )
                }
            } else {
                songGrid(
                    songs = results.data,
                    onPlaySong = {
                        // Nothing else submits a library query, so this is what files it
                        // under Recent Searches.
                        if (source == SearchSource.LIBRARY) viewModel.submitSearch()
                        play(listOf(it), 0)
                    },
                    onSongMenu = { menuSong = it },
                )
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

private val SearchSource.label: String
    get() = when (this) {
        SearchSource.LIBRARY -> "Library"
        SearchSource.ADDONS -> "Add-ons"
    }

/** Before a search: the words searched for lately, with a Clear on the heading. */
private fun LazyListScope.recentSearches(
    history: List<String>,
    onSearch: (String) -> Unit,
    onClear: () -> Unit,
) {
    if (history.isEmpty()) {
        item(key = "idleEmpty") {
            TvEmptyState(
                title = "Search ReChord",
                message = "Find songs by title, artist or album.",
                modifier = Modifier.height(240.dp),
            )
        }
        return
    }
    item(key = "recentTitle") {
        TvShelfTitle(
            title = "Recent Searches",
            trailing = { TvButton(text = "Clear", onClick = onClear) },
            modifier = Modifier.padding(top = 6.dp, bottom = 5.dp),
        )
    }
    items(history, key = { "recent:$it" }) { term ->
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TvListRow(
                title = term,
                leadingIcon = Icons.Rounded.Search,
                resting = Color.Transparent,
                modifier = Modifier.widthIn(max = 576.dp),
                onClick = { onSearch(term) },
            )
        }
    }
}

/** Songs in three columns. */
private fun LazyListScope.songGrid(
    songs: List<Song>,
    onPlaySong: (Song) -> Unit,
    onSongMenu: (Song) -> Unit,
) {
    itemsIndexed(songs.chunked(3), key = { index, row -> "${row.first().videoId}#$index" }) { _, row ->
        Row(
            modifier = Modifier.padding(horizontal = TvDimensions.SafeMarginHorizontal - 11.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            row.forEach { song ->
                TvSongRow(
                    song = song,
                    showArtwork = true,
                    onClick = { onPlaySong(song) },
                    onLongClick = { onSongMenu(song) },
                    modifier = Modifier.weight(1f),
                )
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}
