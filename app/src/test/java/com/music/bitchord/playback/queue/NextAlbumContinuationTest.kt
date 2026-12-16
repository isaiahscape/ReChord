package com.music.bitchord.playback.queue

import com.music.bitchord.data.LocalGroups
import com.music.bitchord.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NextAlbumContinuationTest {

    private fun song(id: String, album: String) = Song(
        videoId = id,
        title = "Track $id",
        artist = "Artist",
        albumName = album,
        thumbnailUrl = null,
        fromAutoplay = false,
    )

    @Test
    fun isAlbumBrowseIdMatchesLocalAlbumsOnly() {
        val localAlbumId = LocalGroups.albumsOf("local:all", listOf(song("1", "Album A")), emptyList())
            .single().browseId
        val localArtistId = LocalGroups.artistsOf("local:all", listOf(song("1", "Album A")))
            .single().browseId

        assertTrue(isAlbumBrowseId(localAlbumId))
        assertFalse(isAlbumBrowseId("MPREb_abc123"))
        assertFalse(isAlbumBrowseId("OLAK5uy_xyz789"))
        assertFalse(isAlbumBrowseId(localArtistId))
        assertFalse(isAlbumBrowseId("VLPL12345"))
        assertFalse(isAlbumBrowseId("local:all"))
        assertFalse(isAlbumBrowseId(null))
    }

    @Test
    fun pickNextLocalAlbumAdvancesInOrderAndStopsWithoutLooping() {
        val albums = LocalGroups.albumsOf(
            "local:all",
            listOf(
                song("1", "Album A"),
                song("2", "Album B"),
                song("3", "Album C"),
            ),
            emptyList(),
        ).sortedBy { it.title }

        val first = albums[0]
        val second = albums[1]
        val third = albums[2]

        val next1 = pickNextLocalAlbum(first.browseId, albums, setOf(first.browseId))
        assertEquals(second.browseId, next1?.browseId)

        val next2 = pickNextLocalAlbum(second.browseId, albums, setOf(first.browseId, second.browseId))
        assertEquals(third.browseId, next2?.browseId)

        // At the end of the album list, stops cleanly (returns null) instead of looping.
        val next3 = pickNextLocalAlbum(
            third.browseId,
            albums,
            setOf(first.browseId, second.browseId, third.browseId),
        )
        assertNull(next3)
    }

    @Test
    fun isAlbumBrowseIdMatchesDownloadsFolderAlbums() {
        val dlAlbum = LocalGroups.albumsOf("local:downloads", listOf(song("1", "DL Album")), emptyList())
            .single().browseId
        assertTrue(isAlbumBrowseId(dlAlbum))
    }

    @Test
    fun shouldApplyNextAlbumResultAllowsTrackAdvanceWithinSameAlbumButRejectsDifferentAlbum() {
        // Advancing from track N-1 to track N of the same album keeps activeAlbumNow == startedAlbumId.
        assertTrue(
            shouldApplyNextAlbumResult(
                enabled = true,
                repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF,
                inParty = false,
                contextMatches = true,
                activeAlbumNow = "MPREb_1",
                startedAlbumId = "MPREb_1",
            ),
        )
        // Switching to a different album or changing repeat mode discards the stale result.
        assertFalse(
            shouldApplyNextAlbumResult(
                enabled = true,
                repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF,
                inParty = false,
                contextMatches = true,
                activeAlbumNow = "MPREb_2",
                startedAlbumId = "MPREb_1",
            ),
        )
        assertFalse(
            shouldApplyNextAlbumResult(
                enabled = true,
                repeatMode = androidx.media3.common.Player.REPEAT_MODE_ALL,
                inParty = false,
                contextMatches = true,
                activeAlbumNow = "MPREb_1",
                startedAlbumId = "MPREb_1",
            ),
        )
    }
}
