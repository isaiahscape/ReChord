package com.music.bitchord.data.model

import kotlin.test.Test
import kotlin.test.assertEquals

class VersionTimeMapTest {
    @Test
    fun landsWhereTheMusicResumesOutsideAStretch() {
        val map = VersionTimeMap(
            listOf(
                VersionTimeMap.Segment(fromStartMs = 10_000, toStartMs = 0, durationMs = 60_000),
                // A 20s skit in the video between the two halves.
                VersionTimeMap.Segment(fromStartMs = 90_000, toStartMs = 60_000, durationMs = 60_000),
            ),
        )

        assertEquals(0L, map.map(3_000L))            // intro
        assertEquals(50_000L, map.map(60_000L))      // first half
        assertEquals(60_000L, map.map(80_000L))      // skit
        assertEquals(90_000L, map.map(120_000L))     // second half
        assertEquals(120_000L, map.map(200_000L))    // outro
        assertEquals(120_000L, map.inverted().map(90_000L))
    }
}
