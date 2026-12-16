package app.shift.player.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import app.shift.player.ui.components.backdrop.Backdrop
import app.shift.player.ui.components.backdrop.backdrops.SnapshotBackdrop
import app.shift.player.ui.components.backdrop.drawBackdrop
import app.shift.player.ui.components.backdrop.effects.blur
import app.shift.player.ui.components.backdrop.effects.colorControls

/**
 * The frost of the player's drawers and popups, drawn from a recorded
 * [backdrop], in [shape] under [fill] (see [app.shift.player.ui.player.PlayerFrost]).
 */
fun Modifier.menuBackdropFrost(backdrop: Backdrop, shape: Shape, fill: Color): Modifier = drawBackdrop(
    backdrop = backdrop,
    shape = { shape },
    effects = {
        // iOS menus carry the page's hue through more strongly than the page
        // has it.
        colorControls(saturation = 1.8f)
        blur(MENU_BLUR.toPx() * MENU_BACKDROP_SCALE)
    },
    highlight = null,
    shadow = null,
    onDrawSurface = {
        // When a SnapshotBackdrop has not captured a still yet, draw an opaque slab
        // so drawers/menus never flash transparent before the blurred frost is ready.
        val opaqueFallback = backdrop is SnapshotBackdrop && !backdrop.hasStill
        drawRect(if (opaqueFallback) fill.copy(alpha = 1f) else fill)
    },
    // Sampled small: the blur hides the upscale, and the effect then runs over
    // a fraction of the pixels.
    backdropScale = MENU_BACKDROP_SCALE,
)

private val MENU_BLUR = 24.dp
private const val MENU_BACKDROP_SCALE = 0.25f
