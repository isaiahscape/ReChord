package com.music.bitchord

import com.music.bitchord.data.model.Song
import com.music.bitchord.data.sources.TrackMatcher
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Validates playback identity preservation and duration mismatch handling.
 *
 * Specifically addresses the São Paulo (Hurry Up Tomorrow) regression where a
 * 3:29 (209s) cut was cached or substituted for a 5:02 (302s) album track.
 */
class TrackIdentityMismatchTest {

    private fun song(
        title: String,
        artist: String,
        durationText: String? = null,
        album: String? = null,
        videoId: String = "test-id",
    ) = Song(
        videoId = videoId,
        title = title,
        artist = artist,
        thumbnailUrl = null,
        durationText = durationText,
        albumName = album,
    )

    @Test
    fun `Test 2 - catalogue target 302s + candidate 302s accepted`() {
        val catalogueDuration = 302

        val target = TrackMatcher.Target(
            title = "São Paulo",
            artist = "The Weeknd",
            durationSec = catalogueDuration,
            album = "Hurry Up Tomorrow",
        )
        val albumTrack = song("São Paulo", "The Weeknd", "5:02", album = "Hurry Up Tomorrow")

        assertTrue(
            "TrackMatcher must accept 302s candidate against 302s catalogue target",
            TrackMatcher.withinSeconds(albumTrack, target, 2),
        )
    }

    @Test
    fun `Test 3 - catalogue target 302s + cached rendition 209s detects severe mismatch`() {
        val catalogueDuration = 302
        val cachedRenditionDuration = 209

        assertTrue(
            "Cached rendition drifting 93s (> 30s limit) must be flagged as severe mismatch",
            TrackMatcher.isSevereMismatch(catalogueDuration, cachedRenditionDuration),
        )
    }

    @Test
    fun `Test 4 - small legitimate duration difference is not a severe mismatch`() {
        val catalogueDuration = 302
        val runtimeDuration = 300 // 2s drift, common between audio masters

        assertFalse(
            "2s drift between masters is within tolerance and not a severe mismatch",
            TrackMatcher.isSevereMismatch(catalogueDuration, runtimeDuration),
        )

        // Test with 14s difference (typical intro/outro pad)
        val runtime14sDrift = 288
        assertFalse(
            "14s drift is within 30s canonical duration limit",
            TrackMatcher.isSevereMismatch(catalogueDuration, runtime14sDrift),
        )
    }

    @Test
    fun `Test 5 - an unknown catalogue duration is never a severe mismatch`() {
        val runtimeDuration = 209

        assertFalse(
            "Null catalogue duration cannot be flagged as a severe mismatch",
            TrackMatcher.isSevereMismatch(null, runtimeDuration),
        )
    }

    @Test
    fun `Test 6 - full Sao Paulo regression scenario`() {
        val catalogueTarget = TrackMatcher.Target(
            title = "São Paulo",
            artist = "The Weeknd, Anitta",
            durationSec = 302,
            album = "Hurry Up Tomorrow",
        )

        val cachedRuntime = 209 // a 3:29 cut

        assertTrue(
            "Cached 209s rendition must be identified as mismatched against 302s catalogue entry",
            TrackMatcher.isSevereMismatch(catalogueTarget.durationSec, cachedRuntime),
        )

        val albumTrack = song(
            title = "São Paulo",
            artist = "The Weeknd, Anitta",
            durationText = "5:02",
            album = "Hurry Up Tomorrow",
            videoId = "-rq378sI",
        )

        assertTrue(
            "TrackMatcher matches the album track against the catalogue target",
            TrackMatcher.withinSeconds(albumTrack, catalogueTarget, 2),
        )
    }
}
