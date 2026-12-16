package com.music.bitchord.playback

import com.music.bitchord.playback.resolve.TrackUnavailableException
import com.music.bitchord.playback.resolve.trackUnavailableIn
import java.io.IOException
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class TrackUnavailableTest {
    @Test
    fun `the verdict is found under what the player wraps it in`() {
        val verdict = TrackUnavailableException("dQw4w9WgXcQ")
        assertSame(verdict, trackUnavailableIn(verdict))
        assertSame(verdict, trackUnavailableIn(RuntimeException(IOException(verdict))))
    }

    @Test
    fun `a dropped connection is not a verdict`() {
        assertNull(trackUnavailableIn(RuntimeException(IOException("timeout"))))
        assertNull(trackUnavailableIn(null))
    }
}
