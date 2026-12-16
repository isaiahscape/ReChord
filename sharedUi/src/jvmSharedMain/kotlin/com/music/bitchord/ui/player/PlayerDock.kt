package com.music.bitchord.ui.player

import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize

/**
 * The mini player the expanded player docks into, for a host that has one.
 *
 * Opening and closing the player is one movement on screen: the sheet's
 * artwork travels between its own place and the mini player's cover while the
 * rest of the player fades — see the sleeve in [NowPlayingScreen]. The two are
 * in different windows on a phone (the player is a modal sheet over the page),
 * so nothing here is shared layout; it is the two ends of the movement, each
 * reported by the side that owns it, and met in screen coordinates.
 *
 * Read in layout and draw only. Nothing in it is worth a recomposition: a
 * frame of the sheet's travel moves the artwork and re-tints a layer, and that
 * is all it does.
 */
@Stable
class PlayerDock {
    /**
     * The mini player's cover, as last laid out. Held as coordinates rather than
     * as a rect, and only turned into one when the player asks: the bar moves
     * on every scroll that folds it, and working out a screen position for each
     * of those frames would be paid for by a player that isn't open.
     */
    private var miniArt: LayoutCoordinates? = null
    private var miniArtCorner: Dp = 8.dp
    private var miniImage by mutableStateOf<Pair<String, Painter>?>(null)
    private var fullImage by mutableStateOf<Pair<String, Painter>?>(null)

    /** The decoded cover the mini player can hand to the opening sheet. */
    fun reportMiniImage(trackId: String, painter: Painter) {
        miniImage = trackId to painter
    }

    /** Full-resolution cover decoded by Now Playing so re-expanding stays sharp on frame 0. */
    fun reportFullImage(trackId: String, painter: Painter) {
        fullImage = trackId to painter
    }

    internal fun miniPainterFor(trackId: String): Painter? =
        fullImage?.takeIf { it.first == trackId }?.second
            ?: miniImage?.takeIf { it.first == trackId }?.second

    /**
     * How far the player sheet sits below fully open, in pixels. Set by the
     * host while the sheet is up, null while it is not. `NaN` before the sheet
     * has been laid out.
     */
    var sheetOffset: (() -> Float)? by mutableStateOf(null)

    /** The sheet's height, which without a [miniBar] is the whole of its travel. */
    var sheetHeight by mutableFloatStateOf(0f)

    /** Where the fully open player's top left corner is on screen. */
    var sheetOrigin by mutableStateOf(Offset.Zero)

    /**
     * The mini player itself, on screen, for a host whose mini player grows into
     * the player: the player starts as a surface lying exactly over it and
     * spreads from there ([growFromMiniBar]), rather than coming up from under
     * the screen. Null for one that doesn't, or while there is none.
     */
    private var miniBar by mutableStateOf<Rect?>(null)
    private var miniBarCoordinates: LayoutCoordinates? = null
    private var miniBarCorner: Dp = 0.dp
    private var miniBarColor: () -> Color = { Color.Transparent }

    /** Goes up each time the player has shrunk back into the mini player. */
    var landings by mutableIntStateOf(0)
        private set

    /** Reported by the mini player wherever it moves to. [color] is read as it is drawn. */
    fun reportMiniBar(coordinates: LayoutCoordinates, corner: Dp, color: () -> Color) {
        miniBarCoordinates = coordinates
        miniBarCorner = corner
        miniBarColor = color
        val size = coordinates.size.toSize()
        miniBar = Rect(coordinates.localToScreen(Offset.Zero), size).takeIf { size.height > 0f }
    }

    fun releaseMiniBar(coordinates: LayoutCoordinates) {
        if (miniBarCoordinates === coordinates) {
            miniBarCoordinates = null
            miniBar = null
        }
    }

    /** Whether the player grows out of the mini player, and shrinks back into it. */
    val grows: Boolean get() = miniBar != null

    fun reportLanding() {
        if (grows) landings++
    }

    /**
     * How far the player travels from fully open to gone, in pixels: down to the
     * top of the mini player it grows out of, or else off the screen.
     */
    val sheetTravel: Float
        get() {
            val top = miniBar?.let { it.top - sheetOrigin.y } ?: return sheetHeight
            if (top <= 0f) return sheetHeight
            return if (sheetHeight > 0f) top.coerceAtMost(sheetHeight) else top
        }

    /**
     * Whether the player on screen takes part. Only its portrait shape does —
     * a landscape player has no sleeve that could become a cover, and keeps
     * the plain slide.
     */
    var attached by mutableStateOf(false)
        internal set

    /** Reported by the mini player's cover whenever it is placed. */
    fun reportMiniArt(coordinates: LayoutCoordinates, corner: Dp) {
        miniArt = coordinates
        miniArtCorner = corner
    }

    /** From the cover leaving composition, so a stale rect is never flown to. */
    fun releaseMiniArt(coordinates: LayoutCoordinates) {
        if (miniArt === coordinates) {
            miniArt = null
            miniImage = null
        }
    }

    fun hasMiniArt(): Boolean = miniArt?.isAttached == true

    /**
     * The mini player's cover as the player flies to it.
     *
     * Where the mini player grows, the cover is a part of what is growing: it
     * rides up with the surface's top edge, so the artwork goes from its place
     * in the one to its place in the other and never leaves the surface.
     */
    internal fun miniArtOnScreen(): Rect? {
        val art = laidOutMiniArt() ?: return null
        val offset = offset()
        if (!grows || offset == null) return art
        return art.translate(0f, offset.toInt().toFloat() - sheetTravel)
    }

    /**
     * Both corners mapped through every transform above the cover, not its
     * position plus its laid-out size: the glass bar draws its player scaled,
     * and the artwork landed on a cover a fifth bigger than the one on screen.
     */
    private fun laidOutMiniArt(): Rect? {
        val coordinates = miniArt?.takeIf { it.isAttached } ?: return null
        val size = coordinates.size.toSize()
        return Rect(
            coordinates.localToScreen(Offset.Zero),
            coordinates.localToScreen(Offset(size.width, size.height)),
        )
    }

    /** [eased] for a cover that is handed over just before the end, and so has to be there by then. */
    internal fun artworkInFlight(expandedOnScreen: Rect, eased: Boolean = true): Rect? {
        val mini = miniArtOnScreen() ?: return null
        val offset = offset()?.toInt()?.toFloat() ?: return null
        if (sheetTravel <= 0f) return null
        val f = openFraction()
        // Ease-out toward the live rising sheet position so the flying cover catches up
        // quickly and locks dead-center onto the vinyl label / poster frame before handoff.
        // Growing, it has less to catch up with, and any faster it would outgrow
        // the surface it is on.
        val inv = 1f - f
        val t = when {
            !grows -> 1f - inv * inv * inv
            eased -> 1f - inv * inv
            else -> f
        }
        val liveTarget = expandedOnScreen.translate(0f, offset)
        return androidx.compose.ui.geometry.lerp(mini, liveTarget, t)
    }

    internal fun miniArtCorner(): Dp = miniArtCorner

    /** The surface the mini player has grown into this frame, in the player's own pixels; null fully open. */
    internal fun grownBar(player: Size, density: Density): RoundRect? {
        val bar = miniBar ?: return null
        val offset = offset() ?: return null
        val open = openFraction()
        if (open >= 1f) return null
        return grownBar(
            bar = bar.translate(-sheetOrigin),
            corner = with(density) { miniBarCorner.toPx() },
            player = player,
            offset = offset,
            open = open,
        )
    }

    internal fun miniBarColor(): Color = miniBarColor.invoke()

    /** The sheet's offset this frame, or null with no sheet laid out. */
    internal fun offset(): Float? = sheetOffset?.invoke()?.takeUnless { it.isNaN() }

    /**
     * 1 with the player fully open, 0 down on the mini player. 0 too while
     * there is no sheet yet, which is where an opening player starts.
     */
    fun openFraction(): Float {
        val travel = sheetTravel
        val offset = offset() ?: return 0f
        if (travel <= 0f) return 0f
        return (1f - offset / travel).coerceIn(0f, 1f)
    }

    /**
     * Whether the mini player's own cover should stand aside, because the
     * player's is on its way to or from it. Not before the sheet has moved at
     * all: the sheet's window can land a frame after the page's, and a cover
     * hidden in that frame is a hole in the bar.
     */
    val coversMiniArt: Boolean
        get() = coversMiniArtState.value

    // Derived, so a reader hears about it twice a transition — when it flips
    // — rather than on every frame of the sheet's travel. Read straight off
    // the fraction, the cover's layer re-ran every frame of an open or a close,
    // and every one of those invalidated the page's whole window behind the
    // player: a full redraw, liquid glass and all, for a cover that hadn't
    // changed.
    private val coversMiniArtState = derivedStateOf { attached && openFraction() > 0f }
}

/**
 * The mini player's outline on its way to being the whole player, in the
 * player's own pixels: its top is the player's top, which is moving already.
 *
 * The sides and the bottom are there well before the top is, so it reads as the
 * bar opening up over the page rather than as a page being zoomed; the corners
 * straighten last.
 *
 * [bar] is where the bar rests in the window, [offset] how far below fully open
 * the player is, and [open] the same as a fraction.
 */
internal fun grownBar(bar: Rect, corner: Float, player: Size, offset: Float, open: Float): RoundRect {
    val sides = smooth(open / SIDES_DONE)
    // Worked out where it is on screen, where it only ever goes down: measured
    // off the player's top, which is rising, it lifted off the bar at first and
    // left the bottom of it showing underneath.
    val bottom = (between(bar.bottom, player.height, smooth(open / BOTTOM_DONE)) - offset).coerceAtLeast(bar.height)
    return RoundRect(
        left = between(bar.left, 0f, sides),
        top = 0f,
        right = between(bar.right, player.width, sides),
        bottom = bottom,
        cornerRadius = CornerRadius(corner.coerceAtMost(bar.height / 2f) * (1f - smooth(open / CORNERS_DONE))),
    )
}

private fun between(from: Float, to: Float, at: Float): Float = from + (to - from) * at

/** Starts and stops gently; held at either end outside 0 to 1. */
private fun smooth(x: Float): Float {
    val at = x.coerceIn(0f, 1f)
    return at * at * (3f - 2f * at)
}

private const val SIDES_DONE = 0.4f
private const val BOTTOM_DONE = 0.35f
private const val CORNERS_DONE = 0.65f

/** How soon the surface has covered the mini player's own words and buttons: before it can be seen through. */
private const val SURFACE_SHOWN = 0.035f

/** Next to nothing, but drawn: a player skipped until it moves has its heaviest frame as its first. */
private const val UNSEEN = 0.004f

/**
 * Cuts the player to what its mini player has grown into, on a surface of the
 * mini player's own colour that the player fades in on. Nothing at all with the
 * player fully open, or for a [dock] whose mini player doesn't grow.
 */
fun Modifier.growFromMiniBar(dock: PlayerDock?): Modifier = if (dock == null) {
    this
} else {
    graphicsLayer {
        val bounds = dock.grownBar(size, this) ?: return@graphicsLayer
        clip = true
        shape = GrownBarShape(bounds)
        // Closed, the mini player is there to be seen and this is lying over it.
        if (dock.openFraction() <= 0f) alpha = UNSEEN
    }.drawBehind {
        if (dock.grownBar(size, this) == null) return@drawBehind
        drawRect(dock.miniBarColor(), alpha = (dock.openFraction() / SURFACE_SHOWN).coerceIn(0f, 1f))
    }
}

private data class GrownBarShape(val bounds: RoundRect) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(bounds)
}

/** The [PlayerDock] around the player, if its host has a mini player to dock into. */
val LocalPlayerDock = staticCompositionLocalOf<PlayerDock?> { null }
