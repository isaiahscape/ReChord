package com.music.bitchord.data.listentogether

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PartyArtworkTest {

    private val own = listOf("https://api.addons.org/token-abcdef123456", "nas", "")

    @Test
    fun `a plain public cover is shared`() {
        val url = "https://covers.images.com/a/b/500x500.jpg"
        assertEquals(url, PartyArtwork.shareable(url, own))
    }

    @Test
    fun `nothing that could name a private server or carry a token is shared`() {
        listOf(
            null,
            "",
            "content://media/external/audio/albumart/1",
            "file:///storage/emulated/0/cover.jpg",
            "smb://nas/music/cover.jpg",
            "http://covers.images.com/a.jpg",
            "https://covers.images.com/a.jpg?token=1",
            "https://covers.images.com:8443/a.jpg",
            "https://me:secret@covers.images.com/a.jpg",
            "https://192.168.1.4/a.jpg",
            "https://[fd00::1]/a.jpg",
            "https://nas/a.jpg",
            "https://music.lan/a.jpg",
            "https://music.local/a.jpg",
            "https://img.addons.org/a.jpg",
            "https://covers.images.com/token-abcdef123456/a.jpg",
            "https://covers.images.com/fetch/https%3A%2F%2Fprivate.org%2Fa.jpg",
        ).forEach { assertNull(it, PartyArtwork.shareable(it, own)) }
    }
}
