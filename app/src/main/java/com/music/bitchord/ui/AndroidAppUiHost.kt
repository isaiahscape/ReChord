package com.music.bitchord.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.download.Downloads

/** The shared pages' settings and downloads, answered from the phone's own stores. */
object AndroidAppUiHost : AppUiHost {
    override val swipeToPlayNext = AppSettings.swipeToPlayNext
    override val pinnedPlaylists = AppSettings.pinnedPlaylists
    override val librarySort = AppSettings.librarySort

    // One process-lifetime observer, rather than a lifecycle collector for each visible row.
    private val savedIds: State<Set<String>> by lazy(LazyThreadSafetyMode.NONE) {
        val state = mutableStateOf(Downloads.saved.value.keys.toSet())
        MainScope().launch { Downloads.saved.collect { state.value = it.keys.toSet() } }
        state
    }

    @Composable
    override fun downloadedIds(): Set<String> = savedIds.value
}
