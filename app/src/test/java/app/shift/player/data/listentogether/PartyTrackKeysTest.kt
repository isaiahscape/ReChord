package app.shift.player.data.listentogether

import app.shift.player.data.model.Song
import app.shift.player.data.sources.SourceConfig
import app.shift.player.data.sources.SourceKind
import app.shift.player.data.sources.SourceRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PartyTrackKeysTest {

    private val address = "https://addon.example.org/user-token-123456"
    // Two accounts on one Jellyfin server, reached at different addresses.
    private val mine = SourceConfig(id = "config-a", kind = SourceKind.JELLYFIN, baseUrl = address, serverId = "server-1")
    private val theirs = SourceConfig(id = "config-b", kind = SourceKind.JELLYFIN, baseUrl = "http://192.168.1.5:8096", serverId = "server-1")
    private val identity = PartyTrackKeys.identityOf(mine)

    private fun song(id: String, title: String = "Song", artist: String = "Artist", duration: String? = "3:05") =
        Song(videoId = id, title = title, artist = artist, thumbnailUrl = null, durationText = duration)

    private fun serverSong(config: SourceConfig, trackId: String) = song(SourceRegistry.trackKey(config.id, trackId))

    @Test
    fun `two devices on the same server build the same key and each finds its own account`() {
        val sent = PartyTrackKeys.encode(serverSong(mine, "track:42/é"), listOf(mine))

        assertEquals(sent, PartyTrackKeys.encode(serverSong(theirs, "track:42/é"), listOf(theirs)))
        assertEquals(theirs to "track:42/é", PartyTrackKeys.localServer(sent, listOf(theirs)))
    }

    @Test
    fun `a server without an id is known by its address, typed any way`() {
        fun keyAt(url: String) = PartyTrackKeys.sourceKey(PartyTrackKeys.identityOf(SourceConfig(kind = SourceKind.JELLYFIN, baseUrl = url)), "1")
        val key = keyAt("https://addon.example.org/Path")

        assertEquals(key, keyAt("HTTPS://Addon.Example.org:443/Path"))
        assertEquals(key, keyAt("https://addon.example.org/Path/"))
        assertNotEquals(key, keyAt("https://addon.example.org/path"))
    }

    @Test
    fun `another server does not answer for the key`() {
        val sent = PartyTrackKeys.encode(serverSong(mine, "42"), listOf(mine))
        val other = theirs.copy(serverId = "server-2")

        assertNull(PartyTrackKeys.localServer(sent, listOf(other)))
    }

    @Test
    fun `no key holds an address, a path or a config id`() {
        val songs = listOf(
            serverSong(mine, "42"),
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
        val longest = serverSong(mine, "x".repeat(400))
        val url = serverSong(mine, "https://private.example.org/a.flac?token=1")
        val encodedUrl = serverSong(mine, "https%3A%2F%2Fprivate.example.org")

        listOf(longest, url, encodedUrl).forEach {
            val key = PartyTrackKeys.encode(it, listOf(mine))
            assertTrue(key.startsWith(PartyTrackKeys.METADATA_PREFIX))
            assertTrue(key.toByteArray().size <= PartyTrackKeys.MAX_LENGTH)
        }
        assertTrue(PartyTrackKeys.sourceKey(identity, "a".repeat(66))!!.length <= PartyTrackKeys.MAX_LENGTH)
    }

    @Test
    fun `an add-on id that holds a path or a token is never sent`() {
        listOf("/home/bob/Music/x.flac", "%2Fhome%2Fbob", "C:\\Music\\x.flac", "42?format=flac", "42&token=abc").forEach {
            assertNull(it, PartyTrackKeys.sourceKey(identity, it))
        }
        listOf("42", "album/7/track/3", "monkey-12").forEach {
            assertNotNull(it, PartyTrackKeys.sourceKey(identity, it))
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
