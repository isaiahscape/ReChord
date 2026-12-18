package app.shift.player.ui.expressive

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shift.player.R
import app.shift.player.data.model.Song
import app.shift.player.data.settings.AppSettings
import app.shift.player.playback.PlaybackPosition
import app.shift.player.ui.components.BarAutoHide
import app.shift.player.ui.components.BottomTab
import app.shift.player.ui.components.ExplicitSongTitle
import app.shift.player.ui.components.FadingLine
import app.shift.player.ui.components.FloatingBarAutoHide
import app.shift.player.ui.components.LIST_CARD_OUTER
import app.shift.player.ui.components.MiniPlayerArtwork
import app.shift.player.ui.components.MiniPlayerNextGlyph
import app.shift.player.ui.components.MiniPlayerPull
import app.shift.player.ui.components.floatingBarInsets
import app.shift.player.ui.components.miniPlayerGestures
import app.shift.player.ui.components.playerDockArt
import app.shift.player.ui.haptics.Haptic
import app.shift.player.ui.haptics.rememberHaptics
import app.shift.player.ui.player.PlayerDock
import app.shift.player.ui.player.PlayerPlayPauseGlyph
import app.shift.player.ui.player.rememberPlayerPlayPauseMotion
import app.shift.player.ui.player.rememberPlayerSkipMotion
import app.shift.player.ui.theme.CoverColors
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Either side of the floating bar and the mini player. */
private val BARS_GUTTER = 16.dp
private val BARS_GAP = 8.dp

/** How far the bar stands off [floatingBarInsets]. */
private val BARS_LIFT = 6.dp
private val BARS_SHADOW = 10.dp

/** What the mini player shows and does. One object, so the bars below take it whole. */
internal class MiniPlayerControls(
    val song: Song?,
    val isPlaying: Boolean,
    val isLoading: Boolean,
    val position: PlaybackPosition,
    val durationMs: Long,
    val onPlayPause: () -> Unit,
    val onNext: () -> Unit,
    val onPrevious: () -> Unit,
    val onExpand: () -> Unit,
    /** Listening in a party whose host holds the controls. */
    val locked: Boolean,
    val onBlocked: () -> Unit,
    val dock: PlayerDock?,
    val pull: MiniPlayerPull?,
    /** False while the open player covers the bars. */
    val active: Boolean,
    val autoMixArtwork: (@Composable (String?, Modifier) -> Unit)?,
)

/**
 * The floating navigation bar and the mini player over it, both in the colours
 * of the cover. [sideBySide] puts them in one row on a wide, short window.
 *
 * The navigation bar goes when it has stood a while and comes back with the
 * page's scrolling (see [BarAutoHide]), and is not drawn at all where
 * [showTabs] is false. The mini player stays, and takes the room the bar leaves.
 */
@Composable
internal fun ExpressiveBars(
    tabs: List<BottomTab>,
    selectedIndex: Int,
    onTabSelected: (Int) -> Unit,
    onActiveTabTap: () -> Unit,
    mini: MiniPlayerControls,
    sideBySide: Boolean,
    /** False on Settings and the pages opened from it, which are left by going back. */
    showTabs: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = rememberCoverColors(mini.song)
    val tabsUp = tabsShown(showTabs)
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val frame = modifier
        .fillMaxWidth()
        .windowInsetsPadding(floatingBarInsets)
        .padding(start = BARS_GUTTER, end = BARS_GUTTER, bottom = BARS_LIFT)
    // The gap to the mini player goes and comes with the bar, as padding on it:
    // spacing between the two would stay behind when the bar has gone. Unclipped,
    // or the bar's shadow would be cut square while it folds.
    if (sideBySide && mini.song != null) {
        Row(
            modifier = frame,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedVisibility(
                visible = tabsUp,
                enter = if (reduceAnimation) {
                    EnterTransition.None
                } else {
                    expandHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec(), clip = false) +
                        fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec())
                },
                exit = if (reduceAnimation) {
                    ExitTransition.None
                } else {
                    shrinkHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec(), clip = false) +
                        fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec())
                },
            ) {
                NavigationPill(
                    tabs, selectedIndex, onTabSelected, onActiveTabTap, colors,
                    Modifier.padding(end = BARS_GAP),
                )
            }
            ExpressiveMiniPlayer(mini.song, mini, colors, Modifier.weight(1f))
        }
    } else {
        Column(
            modifier = frame,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            mini.song?.let { ExpressiveMiniPlayer(it, mini, colors, Modifier.fillMaxWidth()) }
            AnimatedVisibility(
                visible = tabsUp,
                enter = if (reduceAnimation) {
                    EnterTransition.None
                } else {
                    expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec(), clip = false) +
                        fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec())
                },
                exit = if (reduceAnimation) {
                    ExitTransition.None
                } else {
                    shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec(), clip = false) +
                        fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec())
                },
            ) {
                NavigationPill(
                    tabs, selectedIndex, onTabSelected, onActiveTabTap, colors,
                    Modifier.padding(top = if (mini.song != null) BARS_GAP else 0.dp),
                )
            }
        }
    }
}

/**
 * Whether the navigation bar is up: never where it is not [allowed], and
 * otherwise until it has stood for a while with the page still. Counts out
 * that wait, and composes its caller again only when the bar comes or goes.
 */
@Composable
private fun tabsShown(allowed: Boolean): Boolean {
    val bar = FloatingBarAutoHide
    val context = LocalContext.current
    LaunchedEffect(bar.pending) {
        if (!bar.pending) return@LaunchedEffect
        // Every scroll moves the time it is counted from, so it is read again
        // after each sleep rather than once.
        while (true) {
            val left = bar.lastMovedAt + BarAutoHide.HIDE_AFTER_MS - bar.now()
            if (left <= 0L) break
            delay(left)
        }
        // Someone finding their way by touch needs the tabs where they were.
        val byTouch = context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
        if (byTouch) bar.keep() else bar.hide()
    }
    return allowed && bar.visible
}

/** A floating slab in [color], read as it is drawn. */
private fun Modifier.barSurface(shape: RoundedCornerShape, color: () -> Color): Modifier =
    shadow(BARS_SHADOW, shape)
        .clip(shape)
        .drawBehind { drawRect(color()) }

private val NAV_SHAPE = RoundedCornerShape(percent = 50)
private val NAV_PADDING = 7.dp
private val TAB_HEIGHT = 48.dp

/** A tab with only its glyph showing. */
private val TAB_CLOSED = 52.dp
private val TAB_GLYPH = 24.dp

/**
 * The tabs, in a bar only as wide as they are. The selected one opens into a
 * pill with its name; the others are a glyph.
 *
 * One number, where the pill is, drives all of it: the tabs either side of it
 * open and close by how near it is, and the pill lies across the two. It travels
 * on the theme's spring and can be dragged along. Read in layout and drawing
 * only, so nothing is composed again on the way.
 */
@Composable
private fun NavigationPill(
    tabs: List<BottomTab>,
    selectedIndex: Int,
    onTabSelected: (Int) -> Unit,
    onActiveTabTap: () -> Unit,
    colors: State<CoverColors>,
    modifier: Modifier = Modifier,
) {
    if (tabs.isEmpty()) return
    val haptics = rememberHaptics()
    var rowWidth by remember { mutableIntStateOf(0) }
    val step = rowWidth / tabs.size.toFloat()
    val rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl

    // Where a finger has taken the pill, in tabs, while one is on it.
    var dragged by remember { mutableFloatStateOf(Float.NaN) }
    val place = animateFloatAsState(
        targetValue = if (dragged.isNaN()) selectedIndex.toFloat() else dragged,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "tabPill",
    )
    val currentStep by rememberUpdatedState(step)
    val currentIndex by rememberUpdatedState(selectedIndex)
    val currentSelect by rememberUpdatedState(onTabSelected)
    val last = tabs.lastIndex

    Layout(
        content = {
            Box(
                Modifier.drawBehind {
                    drawRoundRect(colors.value.barPill, cornerRadius = CornerRadius(size.height / 2))
                },
            )
            tabs.forEachIndexed { index, tab ->
                NavigationTab(
                    tab = tab,
                    selected = index == selectedIndex,
                    openness = { (1f - abs(place.value - index)).coerceIn(0f, 1f) },
                    colors = colors,
                    onClick = {
                        if (index == selectedIndex) onActiveTabTap() else haptics.play(Haptic.Select)
                        onTabSelected(index)
                    },
                )
            }
        },
        modifier = modifier
            .barSurface(NAV_SHAPE) { colors.value.bar }
            .padding(NAV_PADDING)
            .selectableGroup()
            .onSizeChanged { rowWidth = it.width }
            .pointerInput(last, rightToLeft) {
                var at = 0f
                var ticked = 0
                detectHorizontalDragGestures(
                    onDragStart = {
                        at = currentIndex.toFloat()
                        ticked = currentIndex
                    },
                    onDragCancel = { dragged = Float.NaN },
                    onDragEnd = {
                        val landed = at.roundToInt()
                        if (landed != currentIndex) currentSelect(landed)
                        dragged = Float.NaN
                    },
                ) { change, delta ->
                    if (currentStep <= 0f) return@detectHorizontalDragGestures
                    change.consume()
                    val forward = if (rightToLeft) -delta else delta
                    at = (at + forward / currentStep).coerceIn(0f, last.toFloat())
                    dragged = at
                    if (at.roundToInt() != ticked) {
                        ticked = at.roundToInt()
                        haptics.play(Haptic.Tick)
                    }
                }
            },
    ) { measurables, constraints ->
        val height = TAB_HEIGHT.roundToPx()
        val closed = TAB_CLOSED.roundToPx()
        val room = (constraints.maxWidth - closed * last).coerceAtLeast(closed)
        val open = measurables.drop(1).map { it.maxIntrinsicWidth(height).coerceIn(closed, room) }
        // The spring passes both ends; the tabs can't, so past them only the pill moves.
        val at = place.value.coerceIn(0f, last.toFloat())
        val widths = open.mapIndexed { index, width -> lerp(closed, width, (1f - abs(at - index)).coerceIn(0f, 1f)) }
        val starts = widths.runningFold(0, Int::plus)

        val before = at.toInt()
        val after = (before + 1).coerceAtMost(last)
        val between = at - before
        val pillX = lerp(starts[before], starts[after], between) + ((place.value - at) * closed).roundToInt()
        val pill = measurables[0].measure(Constraints.fixed(lerp(open[before], open[after], between), height))
        val placed = measurables.drop(1).mapIndexed { index, tab -> tab.measure(Constraints.fixed(widths[index], height)) }
        layout(starts.last(), height) {
            pill.placeRelative(pillX, 0)
            placed.forEachIndexed { index, tab -> tab.placeRelative(starts[index], 0) }
        }
    }
}

/** A glyph with its name after it, showing as much of the name as [openness] has made room for. */
@Composable
private fun NavigationTab(
    tab: BottomTab,
    selected: Boolean,
    openness: () -> Float,
    colors: State<CoverColors>,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(NAV_SHAPE)
            .selectable(
                selected = selected,
                interactionSource = remember { MutableInteractionSource() },
                // The travelling pill is the answer to a tap; a ripple under it is a second one.
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .semantics { contentDescription = tab.label }
            .wrapContentWidth(Alignment.Start, unbounded = true)
            .padding(start = (TAB_CLOSED - TAB_GLYPH) / 2, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = rememberVectorPainter(tab.icon),
            tint = { lerp(colors.value.contentDim, colors.value.content, openness()) },
            contentDescription = null,
            modifier = Modifier.size(TAB_GLYPH),
        )
        Text(
            text = tab.label,
            color = { colors.value.content },
            style = MaterialTheme.typography.labelLargeEmphasized,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .padding(start = 8.dp)
                .graphicsLayer { alpha = openness() }
                // The tab says it already, open or not.
                .clearAndSetSemantics { },
        )
    }
}

/** The same corner as a list of cards; the cover inside runs parallel to it. */
private val MINI_CORNER = LIST_CARD_OUTER
private val MINI_SHAPE = RoundedCornerShape(MINI_CORNER)
private val MINI_ART = 46.dp
private val MINI_ART_CORNER = 10.dp

/**
 * The mini player as what the player grows out of and shrinks back into: says
 * where it is and in what [color], and gives a little as the player lands in it.
 */
@Composable
private fun Modifier.playerDockBar(dock: PlayerDock?, color: () -> Color): Modifier {
    if (dock == null) return this
    val placed = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val give = remember { Animatable(1f) }
    DisposableEffect(dock) {
        onDispose { placed[0]?.let(dock::releaseMiniBar) }
    }
    val before = remember(dock) { dock.landings }
    LaunchedEffect(dock.landings) {
        if (dock.landings == before) return@LaunchedEffect
        // Pushed rather than set to a size, so it leaves from where the player left it.
        give.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = 0.45f, stiffness = 520f, visibilityThreshold = 0.0005f),
            initialVelocity = LANDING_PUSH,
        )
    }
    return this
        .onGloballyPositioned { coordinates ->
            placed[0] = coordinates
            dock.reportMiniBar(coordinates, MINI_CORNER, color)
        }
        .graphicsLayer {
            scaleX = give.value
            scaleY = give.value
        }
}

/** How hard the player lands in the bar, in its own sizes a second: a dip of about two hundredths. */
private const val LANDING_PUSH = -0.8f

/** The song playing now: tap or pull it up for the player, swipe it for the next song. */
@Composable
private fun ExpressiveMiniPlayer(
    song: Song,
    mini: MiniPlayerControls,
    colorState: State<CoverColors>,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val nextMotion = rememberPlayerSkipMotion(active = mini.active, reduceMotion = reduceAnimation)
    val playPauseMotion = rememberPlayerPlayPauseMotion(
        isPlaying = mini.isPlaying,
        active = mini.active && !mini.isLoading,
        reduceMotion = reduceAnimation,
    )
    val colors = colorState.value
    Row(
        modifier = modifier
            // Ahead of the surface, so a pull lifts the whole of it.
            .miniPlayerGestures(
                pull = mini.pull,
                onNext = {
                    haptics.play(Haptic.SkipNext)
                    mini.onNext()
                },
                onPrevious = {
                    haptics.play(Haptic.SkipPrevious)
                    mini.onPrevious()
                },
                locked = mini.locked,
                onBlocked = mini.onBlocked,
                lifts = mini.dock == null,
            )
            .playerDockBar(mini.dock) { colorState.value.mini }
            .barSurface(MINI_SHAPE) { colorState.value.mini }
            .clickable(onClick = mini.onExpand)
            .padding(start = 11.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val artShape = RoundedCornerShape(MINI_ART_CORNER)
        Box(
            Modifier
                .size(MINI_ART)
                .playerDockArt(mini.dock, MINI_ART_CORNER)
                .clip(artShape)
                .background(colors.raised),
        ) {
            MiniPlayerArtwork(song, mini.autoMixArtwork, dock = mini.dock)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            ExplicitSongTitle(
                song = song,
                style = MaterialTheme.typography.titleSmall,
                color = colors.content,
                badgeColor = colors.contentDim,
                fadeOverflow = true,
            )
            FadingLine(
                text = song.artist,
                style = MaterialTheme.typography.bodySmall,
                color = colors.contentDim,
            )
            Spacer(Modifier.height(3.dp))
            MiniProgress(mini, colors, still = reduceAnimation)
        }
        Spacer(Modifier.width(8.dp))
        PlayButton(mini, colors, onTap = playPauseMotion::onTap) {
            PlayerPlayPauseGlyph(
                motion = playPauseMotion,
                play = Icons.Rounded.PlayArrow,
                pause = Icons.Rounded.Pause,
                playPainter = rememberVectorPainter(Icons.Rounded.PlayArrow),
                pausePainter = rememberVectorPainter(Icons.Rounded.Pause),
                contentDescription = stringResource(if (mini.isPlaying) R.string.pause else R.string.play),
                tint = colors.onPlay,
                modifier = Modifier.size(28.dp),
            )
        }
        Spacer(Modifier.width(2.dp))
        // Faded and inert rather than gone while the host holds the controls.
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(
                    enabled = !mini.locked,
                    role = Role.Button,
                    onClick = {
                        haptics.play(Haptic.SkipNext)
                        nextMotion.onTap()
                        mini.onNext()
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            MiniPlayerNextGlyph(
                motion = nextMotion,
                tint = colors.content.copy(alpha = if (mini.locked) 0.3f else 1f),
            )
        }
    }
}

/** Round at rest, squarer while a song plays, and squarer still under a finger. */
@Composable
private fun PlayButton(
    mini: MiniPlayerControls,
    colors: CoverColors,
    onTap: () -> Unit,
    glyph: @Composable () -> Unit,
) {
    val haptics = rememberHaptics()
    val interaction = remember { MutableInteractionSource() }
    val resting by animateFloatAsState(
        targetValue = if (mini.isPlaying) 16f else 24f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "playCorner",
    )
    val shape = pressShape(interaction, resting = resting.coerceAtLeast(0f).dp, pressed = 9.dp)
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(shape)
            .background(colors.play)
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                enabled = !mini.isLoading,
                role = Role.Button,
                onClick = {
                    haptics.play(if (mini.isPlaying) Haptic.Pause else Haptic.Resume)
                    onTap()
                    mini.onPlayPause()
                },
            ),
        contentAlignment = Alignment.Center,
    ) { glyph() }
}

/**
 * How far into the song it is, under its name: a wave that runs while it plays
 * and lies flat when it is paused. While the song is still on its way the wave
 * travels the line from end to end instead.
 */
@Composable
private fun MiniProgress(mini: MiniPlayerControls, colors: CoverColors, still: Boolean) {
    val stroke = with(LocalDensity.current) { Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round) }
    val line = Modifier
        .fillMaxWidth()
        .height(10.dp)
    // Nothing is left running behind the open player, or with animations off.
    if (mini.isLoading && mini.active && !still) {
        LinearWavyProgressIndicator(
            modifier = line,
            color = colors.miniProgress,
            trackColor = colors.miniTrack,
            stroke = stroke,
            trackStroke = stroke,
            wavelength = MINI_WAVE,
        )
        return
    }
    val waving = mini.isPlaying && !still
    LinearWavyProgressIndicator(
        // Read as it is drawn: a tick of the clock redraws this line and nothing else.
        progress = {
            if (mini.durationMs > 0L) {
                (mini.position.positionMs / mini.durationMs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
        },
        modifier = line,
        color = colors.miniProgress,
        trackColor = colors.miniTrack,
        stroke = stroke,
        trackStroke = stroke,
        stopSize = 0.dp,
        amplitude = { if (waving) 1f else 0f },
        wavelength = MINI_WAVE,
        waveSpeed = if (waving && mini.active) 12.dp else 0.dp,
    )
}

private val MINI_WAVE = 20.dp
