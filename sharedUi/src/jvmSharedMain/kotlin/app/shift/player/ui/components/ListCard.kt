package app.shift.player.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// The rows of a long list as joined cards, the way Library's categories and
// Settings are drawn. Made for lazy lists: a row knows only its own place.

/** A set of cards' own corners, the ones where two of them meet, and the gap there. */
val LIST_CARD_OUTER = 20.dp
val LIST_CARD_INNER = 6.dp
val LIST_CARD_GAP = 3.dp

/** The top and bottom corners of card [index] of [count], one under the other. */
internal fun listCardCorners(index: Int, count: Int): Pair<Dp, Dp> =
    (if (index <= 0) LIST_CARD_OUTER else LIST_CARD_INNER) to (if (index >= count - 1) LIST_CARD_OUTER else LIST_CARD_INNER)

private fun cardShape(corners: Pair<Dp, Dp>): Shape = RoundedCornerShape(
    topStart = corners.first,
    topEnd = corners.first,
    bottomEnd = corners.second,
    bottomStart = corners.second,
)

// Made once: a fling asks for one on every row that comes up.
private val Alone = cardShape(listCardCorners(0, 1))
private val First = cardShape(listCardCorners(0, 3))
private val Middle = cardShape(listCardCorners(1, 3))
private val Last = cardShape(listCardCorners(2, 3))

/**
 * Makes a row card [index] of [count] in [color], set in from the page's edges.
 * [endInset] is the room kept on its right: an A–Z index's, where there is one.
 */
fun Modifier.listCard(index: Int, count: Int, color: Color, endInset: Dp = PAGE_GUTTER): Modifier {
    val shape = when {
        count <= 1 -> Alone
        index <= 0 -> First
        index >= count - 1 -> Last
        else -> Middle
    }
    return padding(start = PAGE_GUTTER, end = endInset, bottom = if (index < count - 1) LIST_CARD_GAP else 0.dp)
        .clip(shape)
        .background(color)
}

/** [gutter] where the page keeps one for its index, else the page's own edge. */
fun listCardEnd(gutter: Dp): Dp = if (gutter > 0.dp) gutter else PAGE_GUTTER

/**
 * Where each of [groups] stands in its run of equal neighbours, and how long
 * that run is: the cards of an album with a heading over every disc.
 */
fun <T> runsOf(groups: List<T>): List<Pair<Int, Int>> {
    val places = ArrayList<Pair<Int, Int>>(groups.size)
    var start = 0
    while (start < groups.size) {
        var end = start + 1
        while (end < groups.size && groups[end] == groups[start]) end++
        for (i in start until end) places += (i - start) to (end - start)
        start = end
    }
    return places
}
