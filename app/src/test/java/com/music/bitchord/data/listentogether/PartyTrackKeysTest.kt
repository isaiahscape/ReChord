package com.music.bitchord.data.listentogether

import com.music.bitchord.data.model.Song
import com.music.bitchord.data.sources.SourceConfig
import com.music.bitchord.data.sources.SourceKind
import com.music.bitchord.data.sources.SourceRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PartyTrackKeysTest {

    private val address = "https://addon.example.org/user-token-123456"
    private val mine = SourceConfig(id = "config-a", kind = SourceKind.ADDON, baseUrl = address)
    private val theirs = SourceConfig(id = "config-b", kind = SourceKind.ADDON, baseUrl = address)

    private fun song(id: String, title: String = "Song", artist: String = "Artist", duration: String? = "3:05") =
        Song(videoId = id, title = title, artist = artist, thumbnailUrl = null, durationText = duration)

    private fun addonSong(config: SourceConfig, trackId: String) = song(SourceRegistry.trackKey(config.id, trackId))

    @Test
    fun `two devices with the same add-on build the same key and each finds its own add-on`() {
        val sent = PartyTrackKeys.encode(addonSong(mine, "track:42/é"), listOf(mine))

        assertEquals(sent, PartyTrackKeys.encode(addonSong(theirs, "track:42/é"), listOf(theirs)))
        assertEquals(theirs to "track:42/é", PartyTrackKeys.localAddon(sent, listOf(theirs)))
    }

    @Test
    fun `an address typed two ways is one add-on`() {
        val key = PartyTrackKeys.addonKey("https://addon.example.org/Path", "1")

        assertEquals(key, PartyTrackKeys.addonKey("HTTPS://Addon.Example.org:443/Path/manifest.json", "1"))
        assertEquals(key, PartyTrackKeys.addonKey("https://addon.example.org/Path/", "1"))
        assertNotEquals(key, PartyTrackKeys.addonKey("https://addon.example.org/path", "1"))
    }

    @Test
    fun `another add-on does not answer for the key`() {
        val sent = PartyTrackKeys.encode(addonSong(mine, "42"), listOf(mine))
        val other = theirs.copy(baseUrl = "https://elsewhere.example.org")

        assertNull(PartyTrackKeys.localAddon(sent, listOf(other)))
    }

    @Test
    fun `no key holds an address, a path or a config id`() {
        val songs = listOf(
            addonSong(mine, "42"),
            song("smb:192.168.1.20/music/Private/Song.flac"),
            song("webdav:https://me:secret@nas.example.org/dav/Song.flac"),
            song("content://media/external/audio/media/77"),
            song("file:///storage/emulated/0/Music/Song.flac"),
        )
        val forbidden = listOf(
            "://", "/", ":", "addon.example", "nas.example", "192.168", "token", "secret", "Private", "config-a", "flac",
        )
        songs.forEach { song ->
            val key = PartyTrackKeys.encode(song, listOf(mine))
            forbidden.forEach { assertFalse("$it in $key", key.contains(it, ignoreCase = true)) }
        }
    }

    @Test
    fun `a file's key comes from its details and not from where it is`() {
        val here = PartyTrackKeys.encode(song("smb:host/share/a.flac"), emptyList())

        assertEquals(here, PartyTrackKeys.encode(song("content://media/1"), emptyList()))
        assertEquals(here, PartyTrackKeys.encode(song("webdav:https://x.org/b.flac", title = " SONG "), emptyList()))
        assertNotEquals(here, PartyTrackKeys.encode(song("content://media/1", duration = "3:06"), emptyList()))
        assertNotEquals(
            PartyTrackKeys.metadataKey("ab", "c", 1),
            PartyTrackKeys.metadataKey("a", "bc", 1),
        )
    }

    @Test
    fun `keys fit the server's limit, and an id that does not or is an address is never sent`() {
        val longest = addonSong(mine, "x".repeat(400))
        val url = addonSong(mine, "https://private.example.org/a.flac?token=1")
        val encodedUrl = addonSong(mine, "https%3A%2F%2Fprivate.example.org")

        listOf(longest, url, encodedUrl).forEach {
            val key = PartyTrackKeys.encode(it, listOf(mine))
            assertTrue(key.startsWith(PartyTrackKeys.METADATA_PREFIX))
            assertTrue(key.toByteArray().size <= PartyTrackKeys.MAX_LENGTH)
        }
        assertTrue(PartyTrackKeys.addonKey(address, "a".repeat(66))!!.length <= PartyTrackKeys.MAX_LENGTH)
    }

    @Test
    fun `an add-on id that holds a path or a token is never sent`() {
        listOf("/home/bob/Music/x.flac", "%2Fhome%2Fbob", "C:\\Music\\x.flac", "42?format=flac", "42&token=abc").forEach {
            assertNull(it, PartyTrackKeys.addonKey(address, it))
        }
        listOf("42", "album/7/track/3", "monkey-12").forEach {
            assertNotNull(it, PartyTrackKeys.addonKey(address, it))
        }
    }

    @Test
    fun `an id from an older version is not read as a key`() {
        listOf("dQw4w9WgXcQ", "src:config::42", "smb:host/share/a.flac", "", "rcp1a.", "rcp1a.hash").forEach {
            assertNull(it, PartyTrackKeys.decode(it))
        }
    }

    @Test
    fun `an id that could mean something on this device is replaced in the queue`() {
        assertEquals("dQw4w9WgXcQ", PartyTrackKeys.standInId("dQw4w9WgXcQ"))
        listOf("file:///data/secret", "content://media/1", "src:config::42", "smb:h/s/a.flac", "a&b=c").forEach {
            assertTrue(PartyTrackKeys.standInId(it).matches(Regex("[A-Za-z0-9._-]+")))
        }
    }
}
