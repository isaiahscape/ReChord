package app.shift.player

import app.shift.player.ui.player.fluidFrameSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FluidFrameSizeTest {
    @Test
    fun `a screen keeps its shape and its longer side comes down to the limit`() {
        assertEquals(324 to 720, fluidFrameSize(1080, 2400))
        assertEquals(720 to 324, fluidFrameSize(2400, 1080))
    }

    @Test
    fun `a small window is not enlarged`() {
        assertEquals(320 to 480, fluidFrameSize(320, 480))
    }

    @Test
    fun `nothing to draw on gives no size, and no side is ever zero`() {
        assertNull(fluidFrameSize(0, 2400))
        assertEquals(1 to 720, fluidFrameSize(1, 5000))
    }
}
