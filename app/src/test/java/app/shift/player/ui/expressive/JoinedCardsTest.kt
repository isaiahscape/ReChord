package app.shift.player.ui.expressive

import org.junit.Assert.assertEquals
import org.junit.Test

class JoinedCardsTest {

    @Test
    fun `without a gap it is one card`() {
        assertEquals(listOf(Span(0f, 100f)), cardSpans(100f, emptyList()))
    }

    @Test
    fun `gaps cut it, in whatever order they report`() {
        val gaps = listOf(Span(60f, 64f), Span(20f, 24f))
        assertEquals(listOf(Span(0f, 20f), Span(24f, 60f), Span(64f, 100f)), cardSpans(100f, gaps))
    }

    @Test
    fun `a gap at either end, or two together, leaves no empty card`() {
        val gaps = listOf(Span(0f, 4f), Span(50f, 54f), Span(54f, 58f), Span(96f, 100f))
        assertEquals(listOf(Span(4f, 50f), Span(58f, 96f)), cardSpans(100f, gaps))
    }

    @Test
    fun `a gap folded away does not cut`() {
        assertEquals(listOf(Span(0f, 100f)), cardSpans(100f, listOf(Span(40f, 40f))))
    }
}
