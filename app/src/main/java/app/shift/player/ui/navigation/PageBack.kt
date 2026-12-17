package app.shift.player.ui.navigation

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import app.shift.player.data.model.DetailPage
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** What is on screen with [entries] and the release pages [details] over [tab]. */
internal fun pageOnTop(entries: List<RouteEntry>, details: List<String>, tab: Int): AppDestination {
    val top = entries.lastOrNull()?.takeIf { details.size <= it.detailDepth }
    val depth = entries.count { it.route !is AppRoute.ArtistShelf } + details.size
    return when {
        top != null && top.route !is AppRoute.ArtistShelf -> AppDestination.Route(top, depth)
        details.isNotEmpty() -> AppDestination.Release(details.last(), depth)
        else -> AppDestination.Tab(tab)
    }
}

/**
 * What one step back would show: the same answer [AppNavigator.pop] comes to.
 * Null when there is nothing to go back to, and where the step ends on an
 * artist's "Show all", which is that artist's page drawn another way and not a
 * page to be looked at from here.
 */
internal fun pageUnder(entries: List<RouteEntry>, details: List<String>, tab: Int, startTab: Int): AppDestination? {
    val closesRelease = details.size > (entries.lastOrNull()?.detailDepth ?: 0)
    if (!closesRelease && entries.isEmpty()) {
        return if (tab != startTab) AppDestination.Tab(startTab) else null
    }
    val left = if (closesRelease) entries else entries.dropLast(1)
    val leftDetails = if (closesRelease) details.dropLast(1) else details
    val shelf = left.lastOrNull()?.takeIf { leftDetails.size <= it.detailDepth }?.route is AppRoute.ArtistShelf
    return if (shelf) null else pageOnTop(left, leftDetails, tab)
}

/** The pages changing places, and whether a back gesture is what is moving them. */
@Stable
internal class PageBack(val transition: Transition<AppDestination>, private val hand: BackHand) {
    /**
     * For a change a finger is making, or null for any other: the page goes the way
     * the finger does, smaller as it goes, off the one it was opened from.
     */
    fun AnimatedContentTransitionScope<AppDestination>.gestureSpec(): ContentTransform? {
        if (targetState != hand.toward) return null
        val way = if (hand.fromRight) -1 else 1
        return ContentTransform(
            targetContentEnter = slideInHorizontally(tween(GESTURE_MS, easing = LinearEasing)) { -way * it / 8 },
            initialContentExit = slideOutHorizontally(tween(GESTURE_MS, easing = LinearEasing)) { way * it } +
                scaleOut(tween(GESTURE_MS, easing = LinearEasing), targetScale = 0.7f),
            // Under the page that leaves, between two tabs as well, which lie equally deep.
            targetContentZIndex = minOf(targetState.depth, initialState.depth - 1).toFloat(),
        )
    }
}

@Stable
internal class BackHand {
    /** The page a gesture is on its way to, until the pages have come to rest. */
    var toward by mutableStateOf<AppDestination?>(null)
    var fromRight = false

    /** The finger is still down, so nothing else may move the pages. */
    var down = false

    /** Counts the gestures that were let go of without going back. */
    var letGo by mutableIntStateOf(0)
}

/**
 * Switches between pages, and answers Back with [onBack] while [enabled].
 *
 * A back gesture moves the page out of the way as far as [GESTURE_REACH] and
 * shows the one under it. Let go, it goes the rest of the way; taken back, it
 * returns. A back button, and [still] for "Reduce animation", only go back.
 *
 * Composed where a plain back handler would be: whatever registers after it is
 * asked first.
 */
@Composable
internal fun rememberPageBack(
    navigator: AppNavigator,
    details: List<DetailPage>,
    tab: Int,
    startTab: Int,
    enabled: Boolean,
    still: Boolean,
    onBack: () -> Unit,
): PageBack {
    val ids = details.map { it.browseId }
    val current = pageOnTop(navigator.entries, ids, tab)
    val onTop by rememberUpdatedState(current)
    val under by rememberUpdatedState(pageUnder(navigator.entries, ids, tab, startTab))
    val goBack by rememberUpdatedState(onBack)
    val noMotion by rememberUpdatedState(still)

    val state = remember { SeekableTransitionState(current) }
    val hand = remember { BackHand() }
    val transition = rememberTransition(state, label = "content")

    PredictiveBackHandler(enabled = enabled) { events ->
        val target = under?.takeUnless { noMotion }
        val from = onTop
        var followed = false
        try {
            coroutineScope {
                // Never waited for, or a swipe could be stuck behind one that is.
                var seek: Job? = null
                events.collect { event ->
                    // A button press comes with no distance: that one keeps the usual motion.
                    if (target == null || event.progress <= 0f) return@collect
                    if (!followed) {
                        followed = true
                        hand.fromRight = event.swipeEdge == BackEventCompat.EDGE_RIGHT
                        hand.toward = target
                        hand.down = true
                    }
                    seek?.cancel()
                    seek = launch {
                        // A page goes on settling after it looks to have arrived. Swiped back by
                        // then, it is put in its place first: until it is, the one under it is
                        // still the page these are moving from, and there is nothing to go back to.
                        if (state.currentState != from) state.snapTo(from)
                        state.seekTo(event.progress.coerceAtMost(1f) * GESTURE_REACH, target)
                    }
                }
                seek?.cancel()
            }
            hand.down = false
            goBack()
        } catch (e: CancellationException) {
            hand.down = false
            if (followed) hand.letGo++
            throw e
        }
    }

    LaunchedEffect(current, hand.letGo) {
        if (state.currentState != current) {
            state.animateTo(current, if (current == hand.toward) tween(SETTLE_MS, easing = FastOutSlowInEasing) else null)
        } else if (state.targetState != current) {
            animate(state.fraction, 0f, animationSpec = tween(SETTLE_MS, easing = FastOutSlowInEasing)) { value, _ ->
                if (value > 0f && !hand.down) launch { state.seekTo(value) }
            }
            // Caught again on its way back: the new gesture has it now.
            if (hand.down) return@LaunchedEffect
            state.snapTo(current)
        }
        hand.toward = null
    }
    return remember(transition, hand) { PageBack(transition, hand) }
}

/** How far through the change a whole gesture goes; letting go does the rest. */
private const val GESTURE_REACH = 0.3f

/** Only the proportions of it count: a finger sets the pace. */
private const val GESTURE_MS = 300
private const val SETTLE_MS = 220
