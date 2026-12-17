package app.shift.player.ui.screens

import app.shift.player.R
import app.shift.player.data.OfflinePlaylist
import app.shift.player.data.OfflinePlaylists
import app.shift.player.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeDashboardTest {

    @Test
    fun `the greeting changes at five, noon and six`() {
        val morning = R.string.greeting_morning
        val afternoon = R.string.greeting_afternoon
        val evening = R.string.greeting_evening
        val expected = mapOf(
            0 to evening, 4 to evening, 5 to morning, 11 to morning,
            12 to afternoon, 17 to afternoon, 18 to evening, 23 to evening,
        )
        assertEquals(expected, expected.keys.associateWith(::greetingFor))
    }

    @Test
    fun `Liked is counted by its songs and not as a playlist`() {
        val songs = List(3) { Song(videoId = "v$it", title = "t$it", artist = "a", thumbnailUrl = null) }
        val playlists = listOf(
            OfflinePlaylist(OfflinePlaylists.LIKED_ID, "Liked songs", songs),
            OfflinePlaylist("p1", "Road", songs.take(1)),
        )
        assertEquals(HomeCounts(tracks = 16, liked = 3, playlists = 3), homeCounts(16, playlists, imported = 2))
        assertEquals(HomeCounts(tracks = 0, liked = 0, playlists = 0), homeCounts(0, emptyList(), imported = 0))
    }

    @Test
    fun `a category hidden in Library has no shortcut`() {
        val all = homeShortcuts(emptySet())
        assertEquals(LocalFolderTab.ALBUMS, all.first())
        assertEquals(all - LocalFolderTab.GENRES, homeShortcuts(setOf(LocalFolderTab.GENRES.name)))
        assertEquals(emptyList<LocalFolderTab>(), homeShortcuts(LocalFolderTab.entries.map { it.name }.toSet()))
    }

    @Test
    fun `every shortcut has the icon Library gives it`() {
        val known = ALL_LOCAL_HUB_CATEGORIES.map { it.tab }
        assertTrue(known.containsAll(homeShortcuts(emptySet())))
    }

    @Test
    fun `Downloads stands after the rows that lead Library`() {
        val all = ALL_LOCAL_HUB_CATEGORIES
        assertEquals(4, hubRows(all, hasDownloads = true).indexOf(null))
        assertEquals(all.size + 1, hubRows(all, hasDownloads = true).size)
        val noSongs = all.filter { it.tab != LocalFolderTab.SONGS }
        assertEquals(3, hubRows(noSongs, hasDownloads = true).indexOf(null))
        assertEquals(all, hubRows(all, hasDownloads = false))
    }
}
