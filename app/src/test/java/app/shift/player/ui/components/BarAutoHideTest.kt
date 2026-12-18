package app.shift.player.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BarAutoHideTest {

    private var clock = 1_000L
    private val bar = BarAutoHide { clock }

    @Test
    fun `it is up, with nothing owed, until the page is scrolled`() {
        assertTrue(bar.visible)
        assertFalse(bar.pending)
        bar.hide()
        assertTrue(bar.visible)
    }

    @Test
    fun `scrolling down leaves it up and owes its going`() {
        bar.onScrolled(consumedY = -40f, leftoverY = 0f)
        assertTrue(bar.visible)
        assertTrue(bar.pending)
        assertEquals(1_000L, bar.lastScrollAt)
        bar.hide()
        assertFalse(bar.visible)
        assertFalse(bar.pending)
    }

    @Test
    fun `scrolling toward the top brings it back, to go again`() {
        bar.onScrolled(-40f, 0f)
        bar.hide()
        clock = 5_000L
        bar.onScrolled(consumedY = 12f, leftoverY = 0f)
        assertTrue(bar.visible)
        assertTrue(bar.pending)
        assertEquals(5_000L, bar.lastScrollAt)
    }

    @Test
    fun `scrolled back to where it started, it stays`() {
        bar.onScrolled(-40f, 0f)
        bar.hide()
        bar.onScrolled(consumedY = 15f, leftoverY = 0f)
        assertTrue(bar.pending)
        // Landed on the top exactly: nothing left over, and still the top.
        bar.onScrolled(consumedY = 25f, leftoverY = 0f)
        assertTrue(bar.visible)
        assertFalse(bar.pending)
        bar.hide()
        assertTrue(bar.visible)
    }

    @Test
    fun `at the top it is up and stays`() {
        bar.onScrolled(-40f, 0f)
        bar.hide()
        // The list took some of the drag and had no room for the rest.
        bar.onScrolled(consumedY = 6f, leftoverY = 20f)
        assertTrue(bar.visible)
        assertFalse(bar.pending)
        bar.hide()
        assertTrue(bar.visible)
    }

    @Test
    fun `a pull at the top of a page brings it back`() {
        bar.onScrolled(-40f, 0f)
        bar.hide()
        bar.onScrolled(consumedY = 0f, leftoverY = 30f)
        assertTrue(bar.visible)
        assertFalse(bar.pending)
    }

    @Test
    fun `a new page has it up with nothing owed`() {
        bar.onScrolled(-40f, 0f)
        bar.show()
        assertTrue(bar.visible)
        assertFalse(bar.pending)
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

    @Test
    fun `each scroll starts the wait again`() {
        bar.onScrolled(-40f, 0f)
        clock = 2_500L
        bar.onScrolled(-10f, 0f)
        assertEquals(2_500L, bar.lastScrollAt)
        assertTrue(bar.pending)
    }
}
