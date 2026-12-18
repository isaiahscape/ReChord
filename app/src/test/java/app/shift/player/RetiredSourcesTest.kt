package app.shift.player

import app.shift.player.data.sources.SourceKind
import app.shift.player.data.sources.SourceRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reading a source list an earlier version stored.
 *
 * Earlier versions kept built-in services, module indexes and add-on servers
 * beside the user's media servers. Those entries have to go without taking a
 * single server with them.
 */
class RetiredSourcesTest {

    private val retired = listOf("YOUTUBE", "JIOSAAVN", "MODULE", "CUSTOM_MODULE", "ADDON")

    /** A Jellyfin entry, with the add-on policy keys an older version wrote on every entry. */
    private fun server(id: String, enabled: Boolean = true) =
        """{"id":"$id","kind":"JELLYFIN","label":"Mine $id","baseUrl":"https://$id.example",""" +
            """"enabled":$enabled,"allowDownloads":false,"checkValidLossless":true,""" +
            """"qualityOptions":[],"pickedQuality":"hires","serverId":"s-$id","userName":"anna"}"""

    private fun other(kind: String) =
        """{"id":"old-$kind","kind":"$kind","label":"","baseUrl":"https://old.example","enabled":true}"""

    @Test
    fun `each retired kind is dropped and the servers around it are kept`() {
        for (kind in retired) {
            val raw = "[${server("a")},${other(kind)},${server("b", enabled = false)}]"
            val read = SourceRegistry.decodeStored(raw)
            assertEquals(kind, listOf("a", "b"), read.map { it.id })
            assertEquals(kind, listOf(true, false), read.map { it.enabled })
        }
    }

    @Test
    fun `a server keeps every setting it was stored with`() {
        val raw = "[${retired.joinToString(",") { other(it) }},${server("a")}]"
        val kept = SourceRegistry.decodeStored(raw).single()
        assertEquals(SourceKind.JELLYFIN, kept.kind)
        assertEquals("Mine a", kept.label)
        assertEquals("https://a.example", kept.baseUrl)
        assertFalse(kept.allowDownloads)
        assertEquals("s-a", kept.serverId)
        assertEquals("anna", kept.userName)
    }

    @Test
    fun `a list of nothing but retired kinds reads as empty`() {
        assertTrue(SourceRegistry.decodeStored("[${retired.joinToString(",") { other(it) }}]").isEmpty())
    }

    @Test
    fun `the stored list is rewritten without its retired entries`() {
        val raw = "[${other("YOUTUBE")},${server("a")},${other("ADDON")}]"
        val cleaned = SourceRegistry.withoutRetired(raw)!!
        assertEquals(SourceRegistry.decodeStored(raw), SourceRegistry.decodeStored(cleaned))
        assertFalse(cleaned.contains("old-"))
        assertNull("a cleaned list has nothing left to rewrite", SourceRegistry.withoutRetired(cleaned))
    }

    /** Nothing this build can't read is thrown away on disk unless it is known to be retired. */
    @Test
    fun `an unreadable entry that is not retired stays in storage`() {
        val unknown = """{"id":"later","kind":"SOMETHING_NEW"}"""
        val cleaned = SourceRegistry.withoutRetired("[$unknown,${other("MODULE")},${server("a")}]")!!
        assertTrue(cleaned.contains("SOMETHING_NEW"))
        assertEquals(listOf("a"), SourceRegistry.decodeStored(cleaned).map { it.id })
    }

    @Test
    fun `damaged storage is left as it is`() {
        assertNull(SourceRegistry.withoutRetired("not json"))
        assertTrue(SourceRegistry.decodeStored("not json").isEmpty())
    }
}
