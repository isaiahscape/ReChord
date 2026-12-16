package com.music.bitchord.data.listentogether

import com.music.bitchord.data.model.Song
import com.music.bitchord.data.sources.TrackMatcher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PartyTrackResolverTest {

    private var now = 1_000L
    private val asked = mutableListOf<String>()
    private val track = PartyTrack("rcp1m.track", "Midnight Garden", "Nora Vale", durationMs = 200_000L)

    private fun copy(id: String, duration: String? = "3:20", artist: String = "Nora Vale") =
        Song(videoId = id, title = "Midnight Garden", artist = artist, thumbnailUrl = null, durationText = duration)

    private fun library(name: String, songs: () -> List<Song>) =
        PartyLibrary(CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), { now }) { asked += name; songs() }

    private fun resolver(
        map: PartyTrackMap,
        same: Song? = null,
        addons: List<Song> = emptyList(),
        device: () -> List<Song> = { emptyList() },
        smb: () -> List<Song> = { emptyList() },
        webDav: () -> List<Song> = { emptyList() },
    ) = PartyTrackResolver(
        map,
        object : PartyTrackResolver.Lookups {
            override fun sameAddon(track: PartyTrack) = same
            override suspend fun addons(target: TrackMatcher.Target): List<Song> {
                asked += "addons"
                return addons
            }
            override val libraries = listOf(library("device", device), library("smb", smb), library("webdav", webDav))
        },
    )

    private fun newMap() = PartyTrackMap({ PartyTrackKeys.metadataKey(it) }, { now })

    @Test
    fun `the same add-on answers first and nobody else is asked`() = runBlocking {
        val found = resolver(newMap(), same = copy("same"), addons = listOf(copy("other"))).resolve(track)

        assertEquals("same", found?.videoId)
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun `then other add-ons, the device, SMB and WebDAV in that order`() = runBlocking {
        val all = resolver(newMap(), addons = listOf(copy("addon")), device = { listOf(copy("device")) }).resolve(track)
        assertEquals("addon", all?.videoId)
        assertEquals(listOf("addons"), asked)

        asked.clear()
        val last = resolver(newMap(), webDav = { listOf(copy("webdav")) }).resolve(track)
        assertEquals("webdav", last?.videoId)
        assertEquals(listOf("addons", "device", "smb", "webdav"), asked)
    }

    @Test
    fun `a copy that would not play is passed over for the next one`() = runBlocking {
        val map = newMap()
        val resolver = resolver(map, same = copy("same"), device = { listOf(copy("device")) })
        assertEquals("same", resolver.resolve(track)?.videoId)

        map.reject(track.videoId, "same")

        assertEquals("device", resolver.resolve(track)?.videoId)
    }

    @Test
    fun `a library is listed once for many tracks and a miss is not looked for again at once`() = runBlocking {
        val resolver = resolver(newMap())
        assertNull(resolver.resolve(track))
        assertNull(resolver.resolve(track))
        assertNull(resolver.resolve(track.copy(videoId = "rcp1m.next", title = "Another Road")))

        assertEquals(1, asked.count { it == "smb" })
        assertEquals(2, asked.count { it == "addons" })
    }

    @Test
    fun `a listing that fails is tried again later and does not stop the next library`() = runBlocking {
        var online = false
        val map = newMap()
        val resolver = resolver(
            map,
            smb = { if (online) listOf(copy("smb")) else error("offline") },
            webDav = { emptyList() },
        )
        assertNull(resolver.resolve(track))
        assertEquals("webdav", asked.last())

        online = true
        now += PartyTrackMap.RETRY_AFTER_MS + 1
        assertEquals("smb", resolver.resolve(track)?.videoId)
    }

    @Test
    fun `length and artist must agree where both are known`() {
        val target = PartyTrackResolver.targetOf(track)
        val rows = listOf(
            copy("other cut", duration = "3:45"),
            copy("someone else", artist = "Another Band"),
            copy("unread file", duration = null),
        )

        assertEquals(listOf("unread file"), PartyTrackResolver.matching(rows, target).map { it.videoId })
    }

    @Test
    fun `a memory trim lets a running listing answer and drops a finished one`() = runBlocking {
        val gate = CompletableDeferred<List<Song>>()
        var listings = 0
        val library = PartyLibrary(CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), { now }) {
            listings++
            gate.await()
        }
        val waiting = async(Dispatchers.Unconfined) { library.songs() }

        library.trim()
        gate.complete(listOf(copy("found")))
        assertEquals(listOf("found"), waiting.await().map { it.videoId })
        library.songs()
        assertEquals(1, listings)

        library.trim()
        library.songs()
        assertEquals(2, listings)
    }
}
