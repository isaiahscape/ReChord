package com.music.bitchord

import com.music.bitchord.data.LocalGroups
import com.music.bitchord.data.OfflinePlaylists
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.download.Downloads
import com.music.bitchord.ui.MainViewModel
import org.junit.Assert.assertEquals
import org.junit.Test

class BrowseTypeTest {

    @Test
    fun `an album grouped out of a folder is an album`() {
        val id = LocalGroups.albumPageId("local:all", "Discovery")
        assertEquals(BrowseType.ALBUM, MainViewModel.browseTypeOf(id))
    }

    @Test
    fun `device and downloaded playlists are playlists`() {
        assertEquals(BrowseType.PLAYLIST, MainViewModel.browseTypeOf(OfflinePlaylists.PREFIX + OfflinePlaylists.LIKED_ID))
        assertEquals(BrowseType.PLAYLIST, MainViewModel.browseTypeOf("${Downloads.PLAYLIST_PREFIX}local_downloads"))
    }

    @Test
    fun `preserves fallback when browse ID prefix is unknown`() {
        assertEquals(BrowseType.ALBUM, MainViewModel.browseTypeOf("unknown_id", fallback = BrowseType.ALBUM))
        assertEquals(BrowseType.ARTIST, MainViewModel.browseTypeOf("custom_source", fallback = BrowseType.ARTIST))
        assertEquals(BrowseType.OTHER, MainViewModel.browseTypeOf("unrecognized_prefix"))
    }
}
