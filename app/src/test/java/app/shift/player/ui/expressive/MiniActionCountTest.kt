package app.shift.player.ui.expressive

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class MiniActionCountTest {

    @Test
    fun `a wide phone has all four of the card's buttons`() {
        // 411dp across: the card's inside is 282dp.
        assertEquals(4, miniActionCount(282.dp))
        assertEquals(4, miniActionCount(1000.dp))
    }

    @Test
    fun `a button gives way before the song's name is squeezed`() {
        // 393dp and 360dp across.
        assertEquals(3, miniActionCount(264.dp))
        assertEquals(2, miniActionCount(231.dp))
    }

    @Test
    fun `the queue's button is always there`() {
        assertEquals(1, miniActionCount(150.dp))
        assertEquals(1, miniActionCount(0.dp))
    }
}
