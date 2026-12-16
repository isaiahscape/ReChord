package com.music.bitchord.playback

import com.music.bitchord.data.model.Song
import com.music.bitchord.playback.library.songsMatching
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoSearchTest {
    private val songs = listOf(
        Song(videoId = "1", title = "Blue Sky", artist = "Ada", thumbnailUrl = null, albumName = "Weather"),
        Song(videoId = "2", title = "Red Sky", artist = "Bea", thumbnailUrl = null),
    )

    @Test
    fun `every word has to be somewhere in the song`() {
        assertEquals(listOf("1", "2"), songsMatching(songs, "sky").map { it.videoId })
        assertEquals(listOf("1"), songsMatching(songs, " SKY  ada ").map { it.videoId })
        assertEquals(listOf("1"), songsMatching(songs, "weather blue").map { it.videoId })
        assertEquals(emptyList<String>(), songsMatching(songs, "blue bea").map { it.videoId })
    }

    @Test
    fun `an empty search finds nothing`() {
        assertEquals(emptyList<Song>(), songsMatching(songs, "  "))
    }
}
