package app.shift.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import app.shift.player.ui.expressive.MenuGrowth
import app.shift.player.ui.expressive.menuBoxAlpha
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuGrowthTest {
    private val growth = MenuGrowth().apply {
        button = Rect(900f, 600f, 1020f, 720f)
        panel = Rect(40f, 1200f, 1040f, 2300f)
        panelCorner = 100f
    }

    @Test
    fun `it starts as the button and ends as the panel`() {
        assertEquals(growth.button, growth.box(0f))
        assertEquals(60f, growth.corner(0f), 0.01f)
        assertEquals(growth.panel, growth.box(1f))
        assertEquals(100f, growth.corner(1f), 0.01f)
    }

    @Test
    fun `the rows hang from the bottom of the box and come to rest`() {
        val box = growth.box(0.5f)
        val offset = growth.rowsOffset(0.5f)
        assertEquals(box.bottom, growth.panel.bottom + offset.y, 0.01f)
        assertEquals(box.center.x, growth.panel.center.x + offset.x, 0.01f)
        assertEquals(Offset.Zero, growth.rowsOffset(1f))
    }

    @Test
    fun `the box only grows, and its corner always fits`() {
        val steps = (0..20).map { it / 20f }
        steps.zipWithNext { a, b -> assertTrue(growth.box(b).width >= growth.box(a).width) }
        steps.forEach { assertTrue(growth.corner(it) <= growth.box(it).minDimension / 2f + 0.01f) }
    }

    @Test
    fun `nothing is left of it at the button`() {
        assertEquals(0f, menuBoxAlpha(0f), 0f)
        assertEquals(1f, menuBoxAlpha(0.2f), 0f)
    }
}
