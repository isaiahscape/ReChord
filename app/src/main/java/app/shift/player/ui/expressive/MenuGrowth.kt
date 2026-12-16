package app.shift.player.ui.expressive

import androidx.compose.animation.core.spring
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.lerp

/**
 * How a menu comes out of the button it hangs off: a plain box that starts as
 * the button and grows into the panel, with the rows inside at their full size
 * all along, held to the box's bottom edge and uncovered as it opens.
 *
 * Everything is in the window's own pixels. Written by the menu's layout and
 * read while drawing.
 */
internal class MenuGrowth {
    var button: Rect = Rect.Zero
    var panel: Rect = Rect.Zero
    var panelCorner: Float = 0f

    fun box(progress: Float): Rect = lerp(button, panel, progress.coerceIn(0f, 1f))

    /** From the button's own round end to the panel's corner, never more than the box has room for. */
    fun corner(progress: Float): Float {
        val box = box(progress)
        return lerp(button.minDimension / 2f, panelCorner, progress.coerceIn(0f, 1f))
            .coerceIn(0f, (box.minDimension / 2f).coerceAtLeast(0f))
    }

    /** How far the rows are from where they come to rest. */
    fun rowsOffset(progress: Float): Offset {
        val box = box(progress)
        return Offset(box.center.x - panel.center.x, box.bottom - panel.bottom)
    }

    /** [box] as a shape of the panel, which it starts outside of when the button is elsewhere. */
    fun shape(progress: Float): Shape {
        val outline = Outline.Rounded(
            RoundRect(box(progress).translate(-panel.topLeft), CornerRadius(corner(progress))),
        )
        return object : Shape {
            override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = outline
        }
    }
}

/** The box shows itself while it is still about the size of the button, and goes the same way. */
internal fun menuBoxAlpha(progress: Float): Float = (progress / 0.12f).coerceIn(0f, 1f)

/** Quick off the button and slow into place, without a bounce. The same both ways. */
internal val MenuGrowthSpec = spring(dampingRatio = 1f, stiffness = 460f, visibilityThreshold = 0.001f)

/** The rows come in while the box is opening, and are gone before it has closed by a quarter. */
internal const val MENU_ROWS_IN_DELAY_MS = 20
internal const val MENU_ROWS_IN_MS = 120
internal const val MENU_ROWS_OUT_MS = 60
