package com.music.bitchord.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoplayResumeTest {
    @Test
    fun resumesOnlyWhenEndedAndListenerStillWantsPlayback() {
        assertTrue(shouldResumeAutoplay(ended = true, playWhenReady = true, hasNext = true))
        assertFalse(shouldResumeAutoplay(ended = true, playWhenReady = false, hasNext = true))
        assertFalse(shouldResumeAutoplay(ended = false, playWhenReady = true, hasNext = true))
        assertFalse(shouldResumeAutoplay(ended = true, playWhenReady = true, hasNext = false))
    }
}
