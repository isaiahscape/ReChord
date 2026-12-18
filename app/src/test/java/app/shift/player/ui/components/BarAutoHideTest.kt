package app.shift.player.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BarAutoHideTest {

    private var clock = 1_000L
    private val bar = BarAutoHide { clock }

    @Test
    fun `it is up, with nothing owed, until a page has it`() {
        assertTrue(bar.visible)
        assertFalse(bar.pending)
        bar.hide()
        assertTrue(bar.visible)
    }

    @Test
    fun `a page has it up, to go after the wait, scrolled or not`() {
        bar.show()
        assertTrue(bar.visible)
        assertTrue(bar.pending)
        assertEquals(1_000L, bar.lastMovedAt)
        bar.hide()
        assertFalse(bar.visible)
        assertFalse(bar.pending)
    }

    @Test
    fun `scrolling down leaves it up and starts the wait again`() {
        bar.show()
        clock = 2_500L
        bar.onScrolled(consumedY = -40f, leftoverY = 0f)
        assertTrue(bar.visible)
        assertTrue(bar.pending)
        assertEquals(2_500L, bar.lastMovedAt)
    }

    @Test
    fun `scrolling down does not bring it back`() {
        bar.show()
        bar.hide()
        bar.onScrolled(consumedY = -40f, leftoverY = 0f)
        assertFalse(bar.visible)
    }

    @Test
    fun `scrolling toward the top brings it back, to go again`() {
        bar.show()
        bar.hide()
        clock = 5_000L
        bar.onScrolled(consumedY = 12f, leftoverY = 0f)
        assertTrue(bar.visible)
        assertTrue(bar.pending)
        assertEquals(5_000L, bar.lastMovedAt)
        bar.hide()
        assertFalse(bar.visible)
    }

    @Test
    fun `it goes at the top of a page too, and a pull there brings it back`() {
        bar.show()
        bar.hide()
        assertFalse(bar.visible)
        // Nothing above to scroll to: the drag is all left over.
        bar.onScrolled(consumedY = 0f, leftoverY = 30f)
        assertTrue(bar.visible)
        assertTrue(bar.pending)
    }

    @Test
    fun `kept, it stays up with nothing owed until the page moves`() {
        bar.show()
        bar.keep()
        assertTrue(bar.visible)
        assertFalse(bar.pending)
        bar.hide()
        assertTrue(bar.visible)
        bar.onScrolled(consumedY = -10f, leftoverY = 0f)
        assertTrue(bar.pending)
    }

    @Test
    fun `sideways and resting fingers change nothing`() {
        bar.onScrolled(consumedY = 0f, leftoverY = 0f)
        bar.onScrolled(consumedY = 0.2f, leftoverY = -0.2f)
        assertTrue(bar.visible)
        assertFalse(bar.pending)
        // A push past the end of the page is not a scroll either.
        bar.onScrolled(consumedY = 0f, leftoverY = -30f)
        assertFalse(bar.pending)
    }
}
