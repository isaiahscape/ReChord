package app.shift.player.ui.expressive

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import app.shift.player.ui.components.LIST_CARD_GAP
import app.shift.player.ui.components.LIST_CARD_INNER
import app.shift.player.ui.components.LIST_CARD_OUTER

/**
 * A column of rows drawn as joined cards: one card for every stretch between
 * two [CardGap]s. Rows with no gap between them share a card.
 *
 * The gaps say where they ended up and the cards are drawn around them, so a
 * gap may sit at any depth in the column, in a list or a part that folds away.
 */
@Stable
internal class JoinedCards {
    internal var column: LayoutCoordinates? = null
    internal val gaps = mutableStateMapOf<Any, Span>()

    /** A row is being dragged across the others, so nothing may be cut off at the gaps. */
    var lifted by mutableStateOf(false)
}

/** From [top] to [bottom], in the column's pixels. */
internal data class Span(val top: Float, val bottom: Float)

/** The stretches of a column [height] tall that [gaps] leave over, top to bottom. */
internal fun cardSpans(height: Float, gaps: Collection<Span>): List<Span> {
    val cards = mutableListOf<Span>()
    var top = 0f
    for (gap in gaps.sortedBy { it.top }) {
        if (gap.bottom <= gap.top) continue
        if (gap.top > top) cards += Span(top, gap.top.coerceAtMost(height))
        top = maxOf(top, gap.bottom)
    }
    if (height > top) cards += Span(top, height)
    return cards
}

/** The [JoinedCards] a [CardGap] cuts, or none outside them. */
internal val LocalJoinedCards = staticCompositionLocalOf<JoinedCards?> { null }

/** Draws [cards] in [color] behind the column, and cuts the rows to them. */
internal fun Modifier.joinedCards(cards: JoinedCards, color: Color): Modifier = this
    .onPlaced { cards.column = it }
    .drawWithCache {
        val outer = CornerRadius(LIST_CARD_OUTER.toPx())
        val inner = CornerRadius(LIST_CARD_INNER.toPx())
        val spans = cardSpans(size.height, cards.gaps.values)
        val path = Path()
        spans.forEachIndexed { index, span ->
            val above = if (index == 0) outer else inner
            val below = if (index == spans.lastIndex) outer else inner
            path.addRoundRect(
                RoundRect(
                    rect = Rect(0f, span.top, size.width, span.bottom),
                    topLeft = above,
                    topRight = above,
                    bottomRight = below,
                    bottomLeft = below,
                ),
            )
        }
        val whole = Path().apply { addRoundRect(RoundRect(Rect(0f, 0f, size.width, size.height), outer)) }
        onDrawWithContent {
            drawPath(path, color)
            clipPath(if (cards.lifted) whole else path) { this@onDrawWithContent.drawContent() }
        }
    }

/** Ends one card and starts the next. */
@Composable
internal fun CardGap() {
    val cards = LocalJoinedCards.current
    val key = remember { Any() }
    if (cards != null) {
        DisposableEffect(cards) {
            onDispose { cards.gaps.remove(key) }
        }
    }
    Spacer(
        Modifier
            .fillMaxWidth()
            .height(LIST_CARD_GAP)
            .onGloballyPositioned { gap ->
                val column = cards?.column?.takeIf { it.isAttached } ?: return@onGloballyPositioned
                val place = column.localBoundingBoxOf(gap)
                cards.gaps[key] = Span(place.top, place.bottom)
            },
    )
}
