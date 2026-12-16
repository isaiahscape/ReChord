package com.music.bitchord

import com.music.bitchord.data.LikeState
import com.music.bitchord.data.model.LikeStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** A rating that says nothing must never downgrade a LIKE already known. */
class LikeStateTest {

    @After
    fun tearDown() {
        LikeState.clear()
    }

    @Test
    fun `an existing like survives a rating that was not stated`() {
        LikeState.clear()
        LikeState.set("abc123", LikeStatus.LIKE)

        LikeState.rememberStated("abc123", null)

        assertEquals(LikeStatus.LIKE, LikeState.overrides.value["abc123"])
    }

    @Test
    fun `a stated indifferent rating does not downgrade an existing like`() {
        LikeState.clear()
        LikeState.set("abc123", LikeStatus.LIKE)

        LikeState.rememberStated("abc123", LikeStatus.INDIFFERENT)

        assertEquals(LikeStatus.LIKE, LikeState.overrides.value["abc123"])
    }
}
