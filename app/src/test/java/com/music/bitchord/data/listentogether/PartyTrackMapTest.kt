package com.music.bitchord.data.listentogether

import com.music.bitchord.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PartyTrackMapTest {

    private var now = 1_000L
    private fun newMap() = PartyTrackMap(encode = { PartyTrackKeys.metadataKey(it) }, nowMs = { now })

    private fun song(id: String, title: String = id, localUri: String? = null) =
        Song(videoId = id, title = title, artist = "Artist", thumbnailUrl = null, localUri = localUri)

    private fun PartyTrackMap.same(song: Song, wireId: String) = isSame(song.videoId, wireId) { song }
    private fun item(song: Song) = PartyTrackMap.Item(song.videoId) { song }

    @Test
    fun `the sender recognises its own track when the party echoes it`() {
        val map = newMap()
        val mine = song("content://media/1")
        val wire = map.wireIdOf(mine.videoId, emptyList()) { mine }

        assertTrue(map.same(mine, wire))
        assertEquals(listOf(wire), map.wireIds(listOf(item(mine)), listOf(wire)))
    }

    @Test
    fun `a length learned after sending does not rename the track`() {
        val map = newMap()
        val mine = song("content://media/1")
        val wire = map.wireIdOf(mine.videoId, emptyList()) { mine }

        assertEquals(wire, map.wireIdOf(mine.videoId, emptyList()) { mine.copy(durationText = "3:05") })
    }

    @Test
    fun `a copy found elsewhere keeps the name the party uses`() {
        val map = newMap()
        val copy = song("smb:host/share/a.flac", title = "Other spelling")
        assertFalse(map.same(copy, "rcp1m.theirs"))

        map.remember("rcp1m.theirs", copy)

        assertTrue(map.same(copy, "rcp1m.theirs"))
        assertEquals("rcp1m.theirs", map.wireIdOf(copy.videoId, listOf("rcp1m.x", "rcp1m.theirs")) { copy })
    }

    @Test
    fun `one copy standing in for two party tracks keeps both names`() {
        val map = newMap()
        val copy = song("content://media/1")
        map.remember("rcp1m.first", copy)
        map.remember("rcp1m.second", copy)

        assertEquals(
            listOf("rcp1m.first", "rcp1m.second"),
            map.wireIds(listOf(item(copy), item(copy)), listOf("rcp1m.first", "rcp1m.second")),
        )
    }

    @Test
    fun `an old id in the party is kept, and is unresolved until a copy is found`() {
        val map = newMap()
        val standIn = song("dQw4w9WgXcQ")
        map.remember("dQw4w9WgXcQ", standIn)

        assertEquals("dQw4w9WgXcQ", map.wireIdOf(standIn.videoId, listOf("dQw4w9WgXcQ")) { standIn })
        assertTrue(map.isUnresolved("dQw4w9WgXcQ", "dQw4w9WgXcQ"))

        map.remember("dQw4w9WgXcQ", standIn.copy(localUri = "file:///music/a.opus"))
        assertFalse(map.isUnresolved("dQw4w9WgXcQ", "dQw4w9WgXcQ"))
    }

    @Test
    fun `not found and would not play both expire`() {
        val map = newMap()
        map.markMissing("a")
        map.reject("b", "local")
        assertTrue(map.isMissing("a"))
        assertEquals(setOf("local"), map.rejectedFor("b"))

        now += PartyTrackMap.RETRY_AFTER_MS + 1
        assertFalse(map.isMissing("a"))
        assertTrue(map.rejectedFor("b").isEmpty())
    }

    @Test
    fun `leaving forgets everything, and an answer from before is dropped`() {
        val map = newMap()
        val before = map.generation
        map.remember("a", song("content://1"))
        map.clear()
        map.remember("a", song("content://1"), before)

        assertNull(map.resolvedSong("a"))
    }

    @Test
    fun `the number of remembered tracks is bounded`() {
        val map = newMap()
        repeat(PartyTrackMap.MAX_ENTRIES + 1) { map.remember("wire-$it", song("content://$it")) }

        assertNull(map.resolvedSong("wire-0"))
        assertEquals("content://1", map.resolvedSong("wire-1")?.videoId)
    }
}
