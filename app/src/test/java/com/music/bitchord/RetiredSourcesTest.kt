package com.music.bitchord

import com.music.bitchord.data.sources.SourceKind
import com.music.bitchord.data.sources.SourceRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reading a source list an earlier version stored.
 *
 * Earlier versions kept built-in services and module indexes beside the user's
 * addons. Those entries have to go without taking a single addon with them.
 */
class RetiredSourcesTest {

    private val retired = listOf("YOUTUBE", "JIOSAAVN", "MODULE", "CUSTOM_MODULE")

    private fun addon(id: String, enabled: Boolean = true) =
        """{"id":"$id","kind":"ADDON","label":"Mine $id","baseUrl":"https://$id.example/token",""" +
            """"enabled":$enabled,"allowDownloads":false,"checkValidLossless":true,""" +
            """"qualityOptions":[],"pickedQuality":"hires"}"""

    private fun other(kind: String) =
        """{"id":"old-$kind","kind":"$kind","label":"","baseUrl":"https://old.example","enabled":true}"""

    @Test
    fun `each retired kind is dropped and the addons around it are kept`() {
        for (kind in retired) {
            val raw = "[${addon("a")},${other(kind)},${addon("b", enabled = false)}]"
            val read = SourceRegistry.decodeStored(raw)
            assertEquals(kind, listOf("a", "b"), read.map { it.id })
            assertEquals(kind, listOf(true, false), read.map { it.enabled })
        }
    }

    @Test
    fun `an addon keeps every setting it was stored with`() {
        val raw = "[${retired.joinToString(",") { other(it) }},${addon("a")}]"
        val kept = SourceRegistry.decodeStored(raw).single()
        assertEquals(SourceKind.ADDON, kept.kind)
        assertEquals("Mine a", kept.label)
        assertEquals("https://a.example/token", kept.baseUrl)
        assertFalse(kept.allowDownloads)
        assertTrue(kept.checkValidLossless)
        assertEquals("hires", kept.pickedQuality)
    }

    @Test
    fun `a list of nothing but retired kinds reads as empty`() {
        assertTrue(SourceRegistry.decodeStored("[${retired.joinToString(",") { other(it) }}]").isEmpty())
    }

    @Test
    fun `the stored list is rewritten without its retired entries`() {
        val raw = "[${other("YOUTUBE")},${addon("a")},${other("CUSTOM_MODULE")}]"
        val cleaned = SourceRegistry.withoutRetired(raw)!!
        assertEquals(SourceRegistry.decodeStored(raw), SourceRegistry.decodeStored(cleaned))
        assertFalse(cleaned.contains("old-"))
        assertNull("a cleaned list has nothing left to rewrite", SourceRegistry.withoutRetired(cleaned))
    }

    /** Nothing this build can't read is thrown away on disk unless it is known to be retired. */
    @Test
    fun `an unreadable entry that is not retired stays in storage`() {
        val unknown = """{"id":"later","kind":"SOMETHING_NEW"}"""
        val cleaned = SourceRegistry.withoutRetired("[$unknown,${other("MODULE")},${addon("a")}]")!!
        assertTrue(cleaned.contains("SOMETHING_NEW"))
        assertEquals(listOf("a"), SourceRegistry.decodeStored(cleaned).map { it.id })
    }

    @Test
    fun `damaged storage is left as it is`() {
        assertNull(SourceRegistry.withoutRetired("not json"))
        assertTrue(SourceRegistry.decodeStored("not json").isEmpty())
    }
}
