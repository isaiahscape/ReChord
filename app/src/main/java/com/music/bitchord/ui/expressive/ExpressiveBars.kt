package com.music.bitchord.ui.expressive

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.playback.PlaybackPosition
import com.music.bitchord.ui.components.BottomTab
import com.music.bitchord.ui.components.ExplicitSongTitle
import com.music.bitchord.ui.components.FadingLine
import com.music.bitchord.ui.components.MiniPlayerArtwork
import com.music.bitchord.ui.components.MiniPlayerNextGlyph
import com.music.bitchord.ui.components.MiniPlayerPull
import com.music.bitchord.ui.components.floatingBarInsets
import com.music.bitchord.ui.components.miniPlayerGestures
import com.music.bitchord.ui.components.playerDockArt
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.haptics.rememberHaptics
import com.music.bitchord.ui.player.PlayerDock
import com.music.bitchord.ui.player.PlayerPlayPauseGlyph
import com.music.bitchord.ui.player.rememberPlayerPlayPauseMotion
import com.music.bitchord.ui.player.rememberPlayerSkipMotion
import com.music.bitchord.ui.theme.CoverColors
import kotlin.math.abs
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
 */
@Composable
internal fun ExpressiveBars(
    tabs: List<BottomTab>,
    selectedIndex: Int,
    onTabSelected: (Int) -> Unit,
    onActiveTabTap: () -> Unit,
    mini: MiniPlayerControls,
    sideBySide: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = rememberCoverColors(mini.song)
    val frame = modifier
        .fillMaxWidth()
        .windowInsetsPadding(floatingBarInsets)
        .padding(start = BARS_GUTTER, end = BARS_GUTTER, bottom = BARS_LIFT)
    if (sideBySide && mini.song != null) {
        Row(
            modifier = frame,
            horizontalArrangement = Arrangement.spacedBy(BARS_GAP),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavigationPill(tabs, selectedIndex, onTabSelected, onActiveTabTap, colors, Modifier.weight(1f))
            ExpressiveMiniPlayer(mini.song, mini, colors, Modifier.weight(1f))
        }
    } else {
        Column(modifier = frame, verticalArrangement = Arrangement.spacedBy(BARS_GAP)) {
            mini.song?.let { ExpressiveMiniPlayer(it, mini, colors, Modifier.fillMaxWidth()) }
            NavigationPill(tabs, selectedIndex, onTabSelected, onActiveTabTap, colors, Modifier.fillMaxWidth())
        }
    }
}

/** A floating slab in the bar's colour, read as it is drawn. */
private fun Modifier.barSurface(colors: State<CoverColors>, shape: RoundedCornerShape): Modifier =
    shadow(BARS_SHADOW, shape)
        .clip(shape)
        .drawBehind { drawRect(colors.value.container) }

private val NAV_SHAPE = RoundedCornerShape(percent = 50)
private val TAB_HEIGHT = 56.dp
private val TAB_PILL_WIDTH = 60.dp
private val TAB_PILL_HEIGHT = 32.dp

/**
 * The tabs. One pill travels between them on the theme's spring, drawing out
 * along the way and gathering itself at the end, and can be dragged along.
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
    val haptics = rememberHaptics()
    var rowWidth by remember { mutableIntStateOf(0) }
    val step = if (tabs.isEmpty()) 0f else rowWidth / tabs.size.toFloat()
    val rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl

    // Where a finger has taken the pill, in tabs, while one is on it.
    var dragged by remember { mutableFloatStateOf(Float.NaN) }
    val target = if (dragged.isNaN()) selectedIndex.toFloat() else dragged
    val place = animateFloatAsState(
        targetValue = target,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "tabPill",
    )
    val currentTarget by rememberUpdatedState(target)
    val currentStep by rememberUpdatedState(step)
    val currentIndex by rememberUpdatedState(selectedIndex)
    val currentSelect by rememberUpdatedState(onTabSelected)
    val last = tabs.lastIndex

    Row(
        modifier = modifier
            .barSurface(colors, NAV_SHAPE)
            .padding(horizontal = 8.dp, vertical = 6.dp)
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
            }
            .drawBehind {
                if (tabs.isEmpty()) return@drawBehind
                val slot = size.width / tabs.size
                val at = place.value
                // Widest half way there, itself once it has arrived.
                val behind = abs(currentTarget - at).coerceIn(0f, 1f)
                val width = TAB_PILL_WIDTH.toPx() * (1f + behind * 0.35f)
                val height = TAB_PILL_HEIGHT.toPx() * (1f - behind * 0.12f)
                val centre = slot * (at + 0.5f)
                val x = if (rightToLeft) size.width - centre else centre
                drawRoundRect(
                    color = colors.value.pill,
                    topLeft = Offset(x - width / 2, TAB_PILL_TOP.toPx() + (TAB_PILL_HEIGHT.toPx() - height) / 2),
                    size = Size(width, height),
                    cornerRadius = CornerRadius(height / 2),
                )
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEachIndexed { index, tab ->
            NavigationTab(
                tab = tab,
                selected = index == selectedIndex,
                colors = colors,
                onClick = {
                    if (index == selectedIndex) onActiveTabTap() else haptics.play(Haptic.Select)
                    onTabSelected(index)
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private val TAB_PILL_TOP = 4.dp

@Composable
private fun NavigationTab(
    tab: BottomTab,
    selected: Boolean,
    colors: State<CoverColors>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lit by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "tabIcon",
    )
    Column(
        modifier = modifier
            // Taller with large text rather than cutting the name off.
            .heightIn(min = TAB_HEIGHT)
            .clip(RoundedCornerShape(24.dp))
            .selectable(
                selected = selected,
                interactionSource = remember { MutableInteractionSource() },
                // The travelling pill is the answer to a tap; a ripple under it is a second one.
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(top = TAB_PILL_TOP),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.height(TAB_PILL_HEIGHT), contentAlignment = Alignment.Center) {
            Icon(
                painter = rememberVectorPainter(tab.icon),
                tint = { if (selected) colors.value.onPill else colors.value.contentDim },
                contentDescription = null,
                modifier = Modifier
                    .size(24.dp)
                    .graphicsLayer {
                        val scale = 1f + 0.12f * lit
                        scaleX = scale
                        scaleY = scale
                    },
            )
        }
        Text(
            text = tab.label,
            color = { if (selected) colors.value.content else colors.value.contentDim },
            style = if (selected) {
                MaterialTheme.typography.labelSmallEmphasized
            } else {
                MaterialTheme.typography.labelSmall
            },
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp, start = 2.dp, end = 2.dp),
        )
    }
}

private val MINI_SHAPE = RoundedCornerShape(28.dp)
private val MINI_ART = 46.dp
private val MINI_ART_CORNER = 14.dp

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
    Column(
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
            )
            .barSurface(colorState, MINI_SHAPE)
            .clickable(onClick = mini.onExpand)
            .padding(start = 10.dp, end = 10.dp, top = 9.dp, bottom = 7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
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
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.content,
                    badgeColor = colors.contentDim,
                    fadeOverflow = true,
                )
                FadingLine(
                    text = song.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.contentDim,
                )
            }
            Spacer(Modifier.width(8.dp))
            PlayButton(mini, colors, onTap = playPauseMotion::onTap) {
                if (mini.isLoading) {
                    ExpressiveLoading(color = colors.onPill, size = 34.dp)
                } else {
                    PlayerPlayPauseGlyph(
                        motion = playPauseMotion,
                        play = Icons.Rounded.PlayArrow,
                        pause = Icons.Rounded.Pause,
                        playPainter = rememberVectorPainter(Icons.Rounded.PlayArrow),
                        pausePainter = rememberVectorPainter(Icons.Rounded.Pause),
                        contentDescription = stringResource(if (mini.isPlaying) R.string.pause else R.string.play),
                        tint = colors.onPill,
                        modifier = Modifier.size(28.dp),
                    )
                }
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
        Spacer(Modifier.height(6.dp))
        MiniProgress(mini, colors, still = reduceAnimation)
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
            .background(colors.pill)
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

/** How far into the song it is: a wave that runs while it plays and lies flat when it is paused. */
@Composable
private fun MiniProgress(mini: MiniPlayerControls, colors: CoverColors, still: Boolean) {
    val stroke = with(LocalDensity.current) { Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round) }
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
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .padding(horizontal = 4.dp),
        color = colors.progress,
        trackColor = colors.progressTrack,
        stroke = stroke,
        trackStroke = stroke,
        stopSize = 0.dp,
        amplitude = { if (waving) 1f else 0f },
        wavelength = 28.dp,
        // Nothing is left running behind the open player.
        waveSpeed = if (waving && mini.active) 14.dp else 0.dp,
    )
}
