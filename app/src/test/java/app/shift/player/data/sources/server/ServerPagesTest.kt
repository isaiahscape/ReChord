package app.shift.player.data.sources.server

import app.shift.player.data.model.BrowseType
import app.shift.player.data.sources.BrowseNode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerPagesTest {

    @Test
    fun `page ids round-trip`() {
        val nodes = listOf(
            BrowseNode.Root,
            BrowseNode.Album("a-1"),
            BrowseNode.Artist("ar:with:colons"),
            BrowseNode.Playlist("42"),
        )
        nodes.forEach { node ->
            val id = ServerPages.idOf("jf-0123", node)
            assertTrue(ServerPages.isServerPage(id))
            assertEquals("jf-0123" to node, ServerPages.parse(id))
        }
    }

    @Test
    fun `the front page id is the bare config id`() {
        assertEquals("server:jf-0123", ServerPages.rootId("jf-0123"))
        assertEquals("server:jf-0123", ServerPages.idOf("jf-0123", BrowseNode.AllSongs))
    }

    @Test
    fun `other ids are not server pages`() {
        listOf("local:smb", "server:", "server:jf-1:album:", "server:jf-1:song:x", "server:jf-1:album").forEach {
            assertNull(it, ServerPages.parse(it))
        }
        assertFalse(ServerPages.isServerPage("local:webdav"))
    }

    @Test
    fun `an album numbers its tracks, the rest are lists`() {
        assertEquals(BrowseType.ALBUM, ServerPages.typeOf("server:jf-1:album:a"))
        assertEquals(BrowseType.PLAYLIST, ServerPages.typeOf("server:jf-1:playlist:p"))
        assertEquals(BrowseType.PLAYLIST, ServerPages.typeOf("server:jf-1"))
    }

    @Test
    fun `a page of a server that is not set up loads nothing`() = runBlocking {
        assertNull(ServerPages.first("server:jf-missing") { "" })
        assertNull(ServerPages.first("local:smb") { "" })
        assertTrue(ServerPages.more("server:jf-missing", 200).getOrThrow().isEmpty())
    }
}
