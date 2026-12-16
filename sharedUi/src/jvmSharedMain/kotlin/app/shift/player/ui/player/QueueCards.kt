package app.shift.player.ui.player

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A section's own corners, and the ones where two of its songs meet. */
internal val QUEUE_CARD_OUTER = 28.dp
internal val QUEUE_CARD_INNER = 8.dp

/**
 * The gap between two songs. Half of it is padding at each end of every row
 * rather than spacing between the list's items: a drag compares where its
 * neighbours begin and end, and needs them to touch.
 */
internal val QUEUE_CARD_GAP = 3.dp

/** How far the cards stay off the player's edges: a little less than its text does. */
internal val QUEUE_CARD_INSET = 20.dp

/** White over whatever the player is showing, so the cards have no surface of their own. */
internal val QUEUE_CARD_FILL = Color.White.copy(alpha = 0.10f)
internal val QUEUE_CARD_SELECTED = Color.White.copy(alpha = 0.22f)

/** Under the finger a card passes over others, so it is nearly solid. */
internal val QUEUE_CARD_LIFTED = Color(0xF0404040)

/** The top and bottom corners of card [index] of [count], one under the other. */
internal fun queueCardCorners(index: Int, count: Int): Pair<Dp, Dp> =
    (if (index <= 0) QUEUE_CARD_OUTER else QUEUE_CARD_INNER) to
        (if (index >= count - 1) QUEUE_CARD_OUTER else QUEUE_CARD_INNER)

private fun cardShape(corners: Pair<Dp, Dp>) = RoundedCornerShape(
    topStart = corners.first,
    topEnd = corners.first,
    bottomEnd = corners.second,
    bottomStart = corners.second,
)

internal val QueueCardAlone: Shape = RoundedCornerShape(QUEUE_CARD_OUTER)
private val QueueCardFirst = cardShape(queueCardCorners(0, 3))
private val QueueCardMiddle = cardShape(queueCardCorners(1, 3))
private val QueueCardLast = cardShape(queueCardCorners(2, 3))

internal fun queueCardShape(index: Int, count: Int): Shape = when {
    count <= 1 -> QueueCardAlone
    index <= 0 -> QueueCardFirst
    index >= count - 1 -> QueueCardLast
    else -> QueueCardMiddle
}
