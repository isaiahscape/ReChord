package app.shift.player

import app.shift.player.ui.screens.summaryOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsSummaryTest {
    @Test
    fun `values are joined in order`() {
        assertEquals("Dark · Wallpaper", summaryOf("Dark", "Wallpaper"))
    }

    @Test
    fun `missing, blank and repeated values are left out`() {
        assertEquals("Lossless", summaryOf("Lossless", null, " ", "Lossless"))
    }

    @Test
    fun `nothing to say is no line at all`() {
        assertNull(summaryOf())
        assertNull(summaryOf(null, ""))
    }
}
