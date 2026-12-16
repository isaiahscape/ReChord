package com.music.bitchord.ui.player

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The surface the mini player turns into on its way to being the player. */
class GrownBarTest {
    private val player = Size(1080f, 2400f)
    private val bar = Rect(left = 44f, top = 2000f, right = 1036f, bottom = 2180f)
    private val corner = 94f

    private fun at(open: Float): RoundRect =
        grownBar(bar, corner, player, offset = bar.top * (1f - open), open = open)

    private val steps = (0..100).map { it / 100f }

    @Test
    fun startsAsTheMiniPlayer() {
        val start = at(0f)
        assertEquals(bar.left, start.left, 0.01f)
        assertEquals(bar.right, start.right, 0.01f)
        assertEquals(0f, start.top, 0.01f)
        assertEquals(bar.height, start.bottom, 0.01f)
        // As round as the bar can be: no more than half its height.
        assertEquals(bar.height / 2f, start.topLeftCornerRadius.x, 0.01f)
    }

    @Test
    fun endsAsTheWholePlayer() {
        val end = at(1f)
        assertEquals(0f, end.left, 0.01f)
        assertEquals(player.width, end.right, 0.01f)
        assertEquals(player.height, end.bottom, 0.01f)
        assertEquals(0f, end.topLeftCornerRadius.x, 0.01f)
    }

    @Test
    fun onlyEverGrows() {
        steps.zipWithNext { one, next ->
            val from = at(one)
            val to = at(next)
            assertTrue("sides at $next", to.left <= from.left && to.right >= from.right)
            assertTrue("bottom at $next", to.bottom >= from.bottom)
            assertTrue("corner at $next", to.topLeftCornerRadius.x in 0f..from.topLeftCornerRadius.x)
        }
    }

    @Test
    fun coversTheMiniPlayerAllTheWayAndNeverReachesPastTheWindow() {
        steps.forEach { open ->
            val bottomOnScreen = bar.top * (1f - open) + at(open).bottom
            assertTrue("$bottomOnScreen at $open", bottomOnScreen >= bar.bottom - 0.01f)
            assertTrue("$bottomOnScreen at $open", bottomOnScreen <= player.height + 0.01f)
        }
    }

    @Test
    fun aMiniPlayerBesideTheTabsGrowsFromWhereItIs() {
        val wide = Size(2400f, 1080f)
        val beside = Rect(left = 1300f, top = 880f, right = 2300f, bottom = 1060f)
        val start = grownBar(beside, corner, wide, offset = beside.top, open = 0f)
        assertEquals(beside.left, start.left, 0.01f)
        val end = grownBar(beside, corner, wide, offset = 0f, open = 1f)
        assertEquals(wide.width, end.width, 0.01f)
    }
}
