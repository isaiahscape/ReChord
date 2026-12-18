package app.shift.player.ui.components

import android.os.SystemClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlin.math.abs

/**
 * Whether the navigation bar is up, as the scrolling of the page under it
 * leaves it: gone a little after the page has been scrolled down, back the
 * moment it is scrolled toward its top, and never gone from the top itself.
 *
 * It is only ever taken away by a scroll, so a page that cannot scroll keeps
 * it: there would be no gesture left to bring it back. The mini player is not
 * its business and stays where it is.
 *
 * [now] is the clock the wait is counted on, in milliseconds.
 */
@Stable
internal class BarAutoHide(internal val now: () -> Long) {
    /** Whether the bar is up. */
    var visible by mutableStateOf(true)
        private set

    /** Whether the bar is to go once [HIDE_AFTER_MS] have passed since [lastScrollAt]. */
    var pending by mutableStateOf(false)
        private set

    /** When the page last moved. Read by the wait, never in composition. */
    var lastScrollAt = 0L
        private set

    /**
     * How far down the page has been taken since it arrived or was last known
     * to be at its top, by what its scrolling has told. A page that arrives
     * part way down counts from where it stands, which errs toward the bar
     * staying.
     */
    private var depth = 0f

    /** Watches the page's scrolling and takes none of it. */
    val connection = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            onScrolled(consumed.y, available.y)
            return Offset.Zero
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            // A fling the list could not spend upward ran into its top.
            if (available.y > 0f) show()
            return Velocity.Zero
        }
    }

    /**
     * The page moved by [consumedY], with [leftoverY] it had no room for; both
     * are negative going down the page. Sideways movement is neither.
     */
    fun onScrolled(consumedY: Float, leftoverY: Float) {
        when {
            // Asked for more than the page had above it: this is its top.
            leftoverY > SLOP -> show()
            consumedY > SLOP -> {
                depth = (depth - consumedY).coerceAtLeast(0f)
                // Back where it started is the top as far as can be told, with
                // nothing left over to say so.
                if (depth <= SLOP) {
                    show()
                } else {
                    visible = true
                    owe()
                }
            }
            consumedY < -SLOP -> {
                depth -= consumedY
                owe()
            }
        }
    }

    /** Up, and staying up until the page is scrolled down again. */
    fun show() {
        visible = true
        pending = false
        depth = 0f
    }

    /** Takes the bar away if that is still owed. */
    fun hide() {
        if (!pending) return
        visible = false
        pending = false
    }

    private fun owe() {
        lastScrollAt = now()
        pending = true
    }

    companion object {
        /** How long the bar stays once the page has stopped moving. */
        const val HIDE_AFTER_MS = 3_000L

        /** Less than this is a finger resting, not a scroll. */
        private const val SLOP = 0.5f
    }
}

/** The one the app's pages and its bars share. */
internal val FloatingBarAutoHide = BarAutoHide(SystemClock::uptimeMillis)
