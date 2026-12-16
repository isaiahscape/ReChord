package app.shift.player.ui.player

import app.shift.player.data.model.QueueTier
import app.shift.player.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpNextTest {
    private fun song(
        id: String,
        tier: QueueTier = QueueTier.CONTEXT,
        source: String? = null,
        album: String? = null,
    ) = Song(
        videoId = id, title = id, artist = "Artist", thumbnailUrl = null,
        queueTier = tier, playbackSource = source, albumName = album,
    )

    @Test
    fun `the song after the playing one is next`() {
        val queue = listOf(song("a"), song("b"), song("c", QueueTier.AUTOPLAY))
        assertEquals("b", upNextOf(queue, 0).song?.videoId)
        assertEquals(QueueTier.AUTOPLAY, upNextOf(queue, 1).tier)
    }

    @Test
    fun `nothing is next at the end, in an empty queue, or before anything plays`() {
        assertNull(upNextOf(listOf(song("a")), 0).song)
        assertNull(upNextOf(emptyList(), 0).song)
        assertNull(upNextOf(listOf(song("a")), -1).song)
    }

    @Test
    fun `the source is the list, then the album, and never blank`() {
        assertEquals("List", queueSourceOf(song("a", source = "List", album = "Album")))
        assertEquals("Album", queueSourceOf(song("a", source = " ", album = "Album")))
        assertNull(queueSourceOf(song("a", source = "", album = " ")))
        assertNull(queueSourceOf(null))
    }
}
