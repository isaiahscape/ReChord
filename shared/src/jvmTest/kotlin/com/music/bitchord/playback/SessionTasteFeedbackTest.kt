package com.music.bitchord.playback

import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.TopPick
import com.music.bitchord.data.model.TopPickKind
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SessionTasteFeedbackTest {

    @AfterTest
    fun tearDown() {
        SessionTasteFeedback.reset()
    }

    private fun song(id: String, artist: String, title: String = "Track $id") = Song(
        videoId = id,
        title = title,
        artist = artist,
        thumbnailUrl = null,
        durationText = "3:30",
    )

    @Test
    fun twoEarlySkipsCoolArtistAndCompletionClearsCooldown() {
        val s1 = song("aaaaaaaaaaa", "Artist One")
        val s2 = song("bbbbbbbbbbb", "Artist One")

        assertFalse(SessionTasteFeedback.recordEarlySkip(s1))
        assertFalse(SessionTasteFeedback.isArtistCooled("Artist One"))

        assertTrue(SessionTasteFeedback.recordEarlySkip(s2))
        assertTrue(SessionTasteFeedback.isArtistCooled("Artist One"))
        assertTrue(SessionTasteFeedback.isSongCooled(s1))

        SessionTasteFeedback.recordCompletedOrLiked(s1)
        assertFalse(SessionTasteFeedback.isArtistCooled("Artist One"))
        assertEquals(s1, SessionTasteFeedback.lastGoodAnchorSong())
    }

    @Test
    fun dismissFeaturedPickCoolsArtistAndSeed() {
        val pick = TopPick(
            kind = TopPickKind.RELATED_SONG,
            title = "Quiet Song",
            subtitle = "Sleepy Band",
            artistName = "Sleepy Band",
            seedTitle = "Quiet Song",
        )
        SessionTasteFeedback.dismissFeaturedPick(pick)
        assertTrue(SessionTasteFeedback.isArtistCooled("Sleepy Band"))
        assertTrue(pick.carouselKey in SessionTasteFeedback.dismissedSeedKeys())
        assertTrue("quiet song" in SessionTasteFeedback.dismissedSeedKeys())
    }

    @Test
    fun recordDislikeImmediatelyCoolsArtist() {
        val s = song("ccccccccccc", "Disliked Band")
        val cooledKey = SessionTasteFeedback.recordDislike(s)
        assertEquals("disliked band", cooledKey)
        assertTrue(SessionTasteFeedback.isArtistCooled("Disliked Band"))
        assertTrue(SessionTasteFeedback.isSongCooled(s))
    }

    @Test
    fun queuedIntentClearsCooldownWithoutOverwritingAnchorAndUndoRevertsSkip() {
        val anchor = song("anchor00001", "Main Vibe")
        val target = song("queued00001", "Queued Band")
        SessionTasteFeedback.recordCompletedOrLiked(anchor)

        assertFalse(SessionTasteFeedback.recordEarlySkip(target))
        assertTrue(SessionTasteFeedback.recordEarlySkip(target))
        assertTrue(SessionTasteFeedback.isArtistCooled("Queued Band"))

        // Queuing an online track clears cooldown and boosts affinity without changing anchor.
        SessionTasteFeedback.recordQueuedIntent(target)
        assertFalse(SessionTasteFeedback.isArtistCooled("Queued Band"))
        assertTrue(SessionTasteFeedback.artistAffinity("Queued Band") > 0.0)
        assertEquals(anchor, SessionTasteFeedback.lastGoodAnchorSong())

        // Undo early skip restores prior state cleanly.
        val s3 = song("skipundo001", "Undo Band")
        assertFalse(SessionTasteFeedback.recordEarlySkip(s3))
        assertTrue(SessionTasteFeedback.recordEarlySkip(s3))
        assertTrue(SessionTasteFeedback.isArtistCooled("Undo Band"))
        SessionTasteFeedback.undoEarlySkip(s3)
        assertFalse(SessionTasteFeedback.isArtistCooled("Undo Band"))
    }
}
