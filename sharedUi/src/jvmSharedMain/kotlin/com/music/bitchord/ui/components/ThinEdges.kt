package com.music.bitchord.ui.components

import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp

/**
 * Whether surfaces carry the thin line round their edge. Now Playing's do; the
 * rest of the app tells one surface from the next by its fill alone.
 */
val LocalThinEdges = staticCompositionLocalOf { true }

/**
 * The colour of a line between two rows. The player's scheme has its quiet grey
 * under `outline` and never sets `outlineVariant`; in the app's it is the other
 * way round, and `outline` is the strong one.
 */
@Composable
fun lineColor(): Color =
    if (LocalThinEdges.current) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.outlineVariant

/**
 * A decorative line round [shape], drawn only where [LocalThinEdges] says so. A
 * line that means something, such as a selection ring, is a plain `border`.
 */
@Composable
fun Modifier.thinEdge(width: Dp, color: Color, shape: Shape): Modifier =
    if (LocalThinEdges.current) border(width, color, shape) else this
