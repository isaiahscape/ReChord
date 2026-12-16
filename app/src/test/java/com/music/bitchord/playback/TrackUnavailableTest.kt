package com.music.bitchord.playback

import com.music.bitchord.playback.resolve.TrackUnavailableException
import com.music.bitchord.playback.resolve.trackUnavailableIn
import com.music.bitchord.playback.resolve.unavailableAhead
import java.io.IOException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackUnavailableTest {
    @Test
    fun `the verdict is found under what the player wraps it in`() {
        val verdict = TrackUnavailableException("dQw4w9WgXcQ")
        assertSame(verdict, trackUnavailableIn(verdict))
        assertSame(verdict, trackUnavailableIn(RuntimeException(IOException(verdict))))
    }

    @Test
    fun `the next track being unavailable is not held against the one playing`() {
        val next = RuntimeException(TrackUnavailableException("dQw4w9WgXcQ"))
        assertTrue(unavailableAhead(next, "content://1"))
        assertFalse(unavailableAhead(next, "dQw4w9WgXcQ"))
        assertFalse(unavailableAhead(TrackUnavailableException(null), "content://1"))
        assertFalse(unavailableAhead(IOException("timeout"), "content://1"))
        assertFalse(unavailableAhead(null, "content://1"))
    }

    @Test
    fun `a dropped connection is not a verdict`() {
        assertNull(trackUnavailableIn(RuntimeException(IOException("timeout"))))
        assertNull(trackUnavailableIn(null))
    }
}
