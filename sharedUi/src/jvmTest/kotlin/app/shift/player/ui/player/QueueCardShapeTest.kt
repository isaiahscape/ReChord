package app.shift.player.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class QueueCardShapeTest {
    @Test
    fun `a song alone is round at both ends`() {
        assertEquals(QUEUE_CARD_OUTER to QUEUE_CARD_OUTER, queueCardCorners(0, 1))
        assertSame(QueueCardAlone, queueCardShape(0, 1))
    }

    @Test
    fun `only a section's ends are round`() {
        assertEquals(
            listOf(
                QUEUE_CARD_OUTER to QUEUE_CARD_INNER,
                QUEUE_CARD_INNER to QUEUE_CARD_INNER,
                QUEUE_CARD_INNER to QUEUE_CARD_OUTER,
            ),
            (0..2).map { queueCardCorners(it, 3) },
        )
    }
}
