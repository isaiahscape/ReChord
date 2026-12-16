package com.music.bitchord.ui.expressive

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp

/** The corners of one piece of a group: large where it is the group's own edge, small where it meets a neighbour. */
@Immutable
data class Corners(val topStart: Dp, val topEnd: Dp, val bottomEnd: Dp, val bottomStart: Dp) {
    constructor(all: Dp) : this(all, all, all, all)
}

/** A group's outer corner, and the one between its pieces. */
val GroupOuter = 28.dp
val GroupInner = 8.dp

/** The gap between the pieces of a group. */
val GroupGap = 4.dp

/** Corners for piece [index] of [count] side by side in a row. */
fun rowCorners(index: Int, count: Int, outer: Dp = GroupOuter, inner: Dp = GroupInner): Corners {
    val start = if (index == 0) outer else inner
    val end = if (index == count - 1) outer else inner
    return Corners(topStart = start, topEnd = end, bottomEnd = end, bottomStart = start)
}

/** Corners for piece [index] of [count] laid out [columns] to a row. */
fun gridCorners(index: Int, count: Int, columns: Int, outer: Dp = GroupOuter, inner: Dp = GroupInner): Corners {
    val column = index % columns
    val firstRow = index < columns
    val nothingBelow = index + columns >= count
    val first = column == 0
    val last = column == columns - 1 || index == count - 1
    return Corners(
        topStart = if (firstRow && first) outer else inner,
        topEnd = if (firstRow && last) outer else inner,
        bottomEnd = if (nothingBelow && last) outer else inner,
        bottomStart = if (nothingBelow && first) outer else inner,
    )
}

/**
 * The expressive answer to a finger: a shape that goes from its [resting]
 * corners to [pressed] ones the moment it is touched, and springs back when let
 * go. Past half the height a corner is a full round, so a large number means a
 * pill.
 *
 * Under "Reduce animation" the theme's springs are cuts, and so is this.
 */
@Composable
fun pressShape(interaction: InteractionSource, resting: Corners, pressed: Dp): Shape {
    val down by interaction.collectIsPressedAsState()
    val fraction by animateFloatAsState(
        targetValue = if (down) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "pressShape",
    )
    return remember(resting, pressed, fraction) {
        RoundedCornerShape(
            topStart = MorphingCorner(resting.topStart, pressed, fraction),
            topEnd = MorphingCorner(resting.topEnd, pressed, fraction),
            bottomEnd = MorphingCorner(resting.bottomEnd, pressed, fraction),
            bottomStart = MorphingCorner(resting.bottomStart, pressed, fraction),
        )
    }
}

@Composable
fun pressShape(interaction: InteractionSource, resting: Dp, pressed: Dp): Shape =
    pressShape(interaction, remember(resting) { Corners(resting) }, pressed)

/**
 * Between two corners as they are really drawn: both are brought under half the
 * height first, or a pill would spend most of the way out not moving at all.
 */
private data class MorphingCorner(val from: Dp, val to: Dp, val fraction: Float) : CornerSize {
    override fun toPx(shapeSize: Size, density: Density): Float = with(density) {
        val limit = shapeSize.minDimension / 2f
        lerp(from.toPx().coerceAtMost(limit), to.toPx().coerceAtMost(limit), fraction).coerceIn(0f, limit)
    }
}
