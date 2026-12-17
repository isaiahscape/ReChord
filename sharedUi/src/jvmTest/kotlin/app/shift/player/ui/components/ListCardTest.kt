package app.shift.player.ui.components

import androidx.compose.ui.unit.dp
import org.junit.Test
import org.junit.Assert.assertEquals

class ListCardTest {

    @Test
    fun `only the ends of a list are round`() {
        assertEquals(28.dp to 8.dp, listCardCorners(0, 3))
        assertEquals(8.dp to 8.dp, listCardCorners(1, 3))
        assertEquals(8.dp to 28.dp, listCardCorners(2, 3))
        assertEquals(28.dp to 28.dp, listCardCorners(0, 1))
    }

    @Test
    fun `each disc is a set of cards of its own`() {
        assertEquals(listOf(0 to 2, 1 to 2, 0 to 1, 0 to 1), runsOf(listOf(1, 1, 2, 1)))
        assertEquals(emptyList<Pair<Int, Int>>(), runsOf(emptyList<Int>()))
    }

    @Test
    fun `an index keeps its own room`() {
        assertEquals(PAGE_GUTTER, listCardEnd(0.dp))
        assertEquals(32.dp, listCardEnd(32.dp))
    }
}
