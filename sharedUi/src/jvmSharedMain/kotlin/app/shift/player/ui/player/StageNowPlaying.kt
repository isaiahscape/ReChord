/*
 * Stage layout and inline diffuse lyrics concept inspired by Mornye by zarzet
 * (https://github.com/mornyeapp/Mornye, LGPL-3.0-only).
 * Implemented independently in Jetpack Compose / Compose Multiplatform for Shift.
 * Licensed under the GNU General Public License v3.0 (see LICENSE and NOTICE).
 */
package app.shift.player.ui.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shift.player.data.NerdStats
import app.shift.player.data.lyrics.LyricLine
import app.shift.player.data.model.Song
import app.shift.player.sharedui.resources.Res
import app.shift.player.sharedui.resources.audio_output
import app.shift.player.sharedui.resources.close
import app.shift.player.sharedui.resources.close_lyrics
import app.shift.player.sharedui.resources.lyrics_not_available
import app.shift.player.sharedui.resources.more
import app.shift.player.sharedui.resources.no_lyrics_for_track
import app.shift.player.sharedui.resources.open_lyrics
import app.shift.player.sharedui.resources.pause
import app.shift.player.sharedui.resources.play
import app.shift.player.sharedui.resources.queue
import app.shift.player.sharedui.resources.repeat_all
import app.shift.player.sharedui.resources.repeat_off
import app.shift.player.sharedui.resources.repeat_one
import app.shift.player.sharedui.resources.shuffle_off
import app.shift.player.sharedui.resources.shuffle_on
import app.shift.player.sharedui.resources.translate_lyrics
import app.shift.player.ui.components.menuAnchor
import app.shift.player.ui.haptics.Haptic
import app.shift.player.ui.haptics.rememberHaptics
import app.shift.player.ui.icons.ShiftIcons
import app.shift.player.ui.theme.stableStatusBarInsets
import coil3.compose.AsyncImage
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/** Extra state supplied only when [NowPlayingLayout.STAGE] is active. */
@Immutable
internal class StageNowPlayingData(
    val shuffleEnabled: Boolean,
    val repeatMode: Int,
    val onToggleShuffle: () -> Unit,
    val onCycleRepeat: () -> Unit,
    val onOpenOutput: () -> Unit,
    val onOpenFullLyrics: () -> Unit,
    val onSeekMs: (Long) -> Unit,
    val volumeLevel: () -> Float,
    val onVolumeChange: (Float) -> Unit,
    val onVolumeChangeFinished: () -> Unit,
    val showVolumeBar: Boolean,
    val lyricsLines: List<LyricLine>,
    val lyricsSubLines: List<LyricLine>?,
    val lyricsPlayhead: LyricPlayhead?,
    val lyricsAdvancing: Boolean,
    val lyricsUnavailable: Boolean,
    val lyricsLoadingText: String,
    val showingTranslation: Boolean,
    val translationLoading: Boolean,
    val onToggleTranslation: (() -> Unit)?,
)

/** Palette derived strictly from the active artwork color so Stage never uses hardcoded purple. */
@Immutable
private class StagePalette(
    val base: Color,
    val accentPill: Color,
    val onAccentPill: Color,
    val tonalButton: Color,
    val onTonalButton: Color,
    val subtlePill: Color,
    val subtleText: Color,
    val activeTrack: Color,
    val inactiveTrack: Color,
    val dimText: Color,
)

private fun stagePaletteFrom(raw: Color, solidPills: Boolean): StagePalette {
    val usable = raw.takeUnless { it == Color.Unspecified || it == Color.Transparent } ?: Color(0xFFC46D61)
    val deep = lerp(Color(0xFF0A0505), usable, 0.14f)
    val accent = lerp(usable, Color(0xFFFFD8D1), 0.68f)
    val onAccent = if (accent.luminance() > 0.45f) Color(0xFF2D110E) else Color.White
    val tonal = lerp(deep, usable, 0.34f).copy(alpha = if (solidPills) 1f else 0.72f)
    val subtleAlpha = if (solidPills) 1f else 0.12f
    val subtle = if (solidPills) lerp(deep, Color.White, 0.14f) else Color.White.copy(alpha = subtleAlpha)
    return StagePalette(
        base = deep,
        accentPill = accent,
        onAccentPill = onAccent,
        tonalButton = tonal,
        onTonalButton = Color.White.copy(alpha = 0.94f),
        subtlePill = subtle,
        subtleText = Color.White.copy(alpha = 0.88f),
        activeTrack = accent,
        inactiveTrack = Color.White.copy(alpha = 0.22f),
        dimText = Color.White.copy(alpha = 0.70f),
    )
}

/**
 * Formats measured decoder telemetry for the Stage pill badge (e.g. "FLAC · 24-bit · 96 kHz").
 * Returns blank when no measurement exists so the pill stays hidden instead of guessing.
 */
internal fun formatStageQualityLabel(snapshot: NerdStats.Snapshot?): String {
    snapshot ?: return ""
    val parts = ArrayList<String>(3)
    val primary = when {
        snapshot.isDolbyAtmos -> "Dolby Atmos"
        !snapshot.container.isNullOrBlank() -> snapshot.container!!.uppercase()
        else -> NerdStats.codecLabel(snapshot.mimeType)
    }
    if (!primary.isNullOrBlank()) parts.add(primary)
    if (snapshot.isLossless) {
        snapshot.bitDepth?.takeIf { it > 0 }?.let { parts.add("$it-bit") }
        snapshot.sampleRateHz?.takeIf { it > 0 }?.let { hz ->
            parts.add(NerdStats.megahertzLabel(hz) ?: formatKhz(hz))
        }
    } else {
        snapshot.bitrateKbps?.takeIf { it > 0 }?.let { parts.add("$it kbps") }
            ?: snapshot.sampleRateHz?.takeIf { it > 0 }?.let { hz ->
                parts.add(NerdStats.megahertzLabel(hz) ?: formatKhz(hz))
            }
    }
    return parts.joinToString(" \u00B7 ")
}

private fun formatKhz(hz: Int): String {
    val tenths = (hz / 100.0).roundToInt()
    return if (tenths % 10 == 0) "${tenths / 10} kHz" else "${tenths / 10}.${tenths % 10} kHz"
}

private const val REPEAT_MODE_OFF = 0
private const val REPEAT_MODE_ALL = 2
private const val WIDE_LANDSCAPE_MIN_WIDTH_DP = 560
private const val COMPACT_LANDSCAPE_HEIGHT_DP = 440
private const val SCROLL_FALLBACK_HEIGHT_DP = 360
private const val COMPACT_PORTRAIT_WIDTH_DP = 360
private const val TABLET_MAX_WIDTH_DP = 1100

/**
 * Full-bleed Now Playing skin with a single shared horizontal margin grid,
 * clean title-free header, tonal pill transport, live audio badge, and inline
 * diffuse-backdrop synced lyrics.
 */
@Composable
internal fun StageNowPlaying(
    args: AlternateNowPlayingArgs,
    data: StageNowPlayingData,
) {
    val reduceDynamicBlur by PlayerSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val showTotalDuration by PlayerSettings.showTotalDuration.collectAsStateWithLifecycle()
    val nerdStats by NerdStats.current.collectAsStateWithLifecycle()
    val palette = remember(args.artworkBackdrop, reduceDynamicBlur) {
        stagePaletteFrom(args.artworkBackdrop, solidPills = reduceDynamicBlur)
    }
    var inlineLyricsOpen by remember(args.song.videoId) { mutableStateOf(false) }
    val safeInsets = WindowInsets.safeDrawing.union(stableStatusBarInsets())
    PlayerBackHandler(enabled = inlineLyricsOpen && args.pane == PlayerPane.Main) {
        inlineLyricsOpen = false
    }

    // Respect full-screen lyrics / queue panes when opened from long-press or Shift controls.
    if (args.pane == PlayerPane.Lyrics) {
        StageFullLyricsPane(args = args, palette = palette)
        return
    }
    if (args.pane == PlayerPane.Queue) {
        Box(Modifier.fillMaxSize().background(palette.base)) {
            args.queuePane(true)
        }
        return
    }

    val openQueue: () -> Unit = {
        if (!PlayerPlatform.host.openPlayerQueue()) {
            // Preview / non-host fallback does nothing silently.
        }
    }
    val dismiss: () -> Unit = {
        PlayerPlatform.host.dismissPlayer()
    }
    val qualityLabel = remember(nerdStats) { formatStageQualityLabel(nerdStats) }

    BoxWithConstraints(
        modifier = args.modifier
            .fillMaxSize()
            .background(palette.base)
            .openLayoutOnHold(args.onOpenPicker),
    ) {
        val isWideLandscape = maxWidth > maxHeight && maxWidth >= WIDE_LANDSCAPE_MIN_WIDTH_DP.dp
        val isCompactPortrait = !isWideLandscape && maxWidth < COMPACT_PORTRAIT_WIDTH_DP.dp
        val isCompactLandscape = isWideLandscape && maxHeight < COMPACT_LANDSCAPE_HEIGHT_DP.dp
        val needsVerticalScroll = maxHeight < SCROLL_FALLBACK_HEIGHT_DP.dp
        val gutter = when {
            isWideLandscape -> 20.dp
            isCompactPortrait -> 16.dp
            else -> 24.dp
        }
        val frameWidth = if (maxWidth > TABLET_MAX_WIDTH_DP.dp) TABLET_MAX_WIDTH_DP.dp else maxWidth

        if (isWideLandscape) {
            StageLandscapeLayout(
                args = args,
                data = data,
                palette = palette,
                safeInsets = safeInsets,
                gutter = gutter,
                compact = isCompactLandscape,
                scrollable = needsVerticalScroll,
                frameWidth = frameWidth,
                inlineLyricsOpen = inlineLyricsOpen,
                onToggleInlineLyrics = { inlineLyricsOpen = !inlineLyricsOpen },
                qualityLabel = qualityLabel,
                showTotalDuration = showTotalDuration,
                reduceDynamicBlur = reduceDynamicBlur,
                onDismiss = dismiss,
                onOpenQueue = openQueue,
            )
        } else {
            StagePortraitLayout(
                args = args,
                data = data,
                palette = palette,
                safeInsets = safeInsets,
                gutter = gutter,
                compact = isCompactPortrait,
                scrollable = needsVerticalScroll,
                inlineLyricsOpen = inlineLyricsOpen,
                onToggleInlineLyrics = { inlineLyricsOpen = !inlineLyricsOpen },
                qualityLabel = qualityLabel,
                showTotalDuration = showTotalDuration,
                reduceDynamicBlur = reduceDynamicBlur,
                onDismiss = dismiss,
                onOpenQueue = openQueue,
            )
        }
    }
}

@Composable
private fun StageFullLyricsPane(
    args: AlternateNowPlayingArgs,
    palette: StagePalette,
) {
    Box(Modifier.fillMaxSize().background(palette.base)) {
        args.lyricsBackdrop()
        args.lyricsPane(true)
    }
}

@Composable
private fun StagePortraitLayout(
    args: AlternateNowPlayingArgs,
    data: StageNowPlayingData,
    palette: StagePalette,
    safeInsets: WindowInsets,
    gutter: Dp,
    compact: Boolean,
    scrollable: Boolean,
    inlineLyricsOpen: Boolean,
    onToggleInlineLyrics: () -> Unit,
    qualityLabel: String,
    showTotalDuration: Boolean,
    reduceDynamicBlur: Boolean,
    onDismiss: () -> Unit,
    onOpenQueue: () -> Unit,
) {
    val contentModifier = Modifier
        .fillMaxSize()
        .windowInsetsPadding(safeInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
        .let { if (scrollable) it.verticalScroll(rememberScrollState()) else it }

    Box(Modifier.fillMaxSize()) {
        // Diffuse full-screen blurred artwork behind lyrics mode; solid deep fade behind artwork mode.
        if (inlineLyricsOpen && !reduceDynamicBlur) {
            args.lyricsBackdrop()
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to palette.base.copy(alpha = 0.25f),
                            0.55f to palette.base.copy(alpha = 0.65f),
                            0.72f to palette.base.copy(alpha = 0.94f),
                            1.0f to palette.base,
                        ),
                    ),
            )
        } else {
            Crossfade(
                targetState = inlineLyricsOpen,
                animationSpec = if (args.reduceAnimation) snap() else tween(260),
                label = "stageUpperArt",
                modifier = Modifier.fillMaxWidth().fillMaxHeight(0.60f),
            ) { showingLyrics ->
                if (showingLyrics) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to lerp(palette.base, palette.accentPill, 0.14f),
                                    1f to palette.base,
                                ),
                            ),
                    )
                } else {
                    StageArtworkHero(
                        song = args.song,
                        artwork = args.artwork,
                        baseColor = palette.base,
                        fadeFromRight = false,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        Column(modifier = contentModifier) {
            StageTopHeader(
                gutter = gutter,
                compact = compact,
                onDismiss = onDismiss,
                onOpenQueue = onOpenQueue,
                onMenu = args.onMenu,
                modifier = Modifier.fillMaxWidth(),
            )
            // Upper flexible stage: open artwork breathing room or inline synced lyrics.
            Box(
                modifier = if (scrollable) {
                    Modifier.fillMaxWidth().height(180.dp)
                } else {
                    Modifier.fillMaxWidth().weight(1f)
                },
            ) {
                Crossfade(
                    targetState = inlineLyricsOpen,
                    animationSpec = if (args.reduceAnimation) snap() else tween(240),
                    label = "stageLyricsSlot",
                    modifier = Modifier.fillMaxSize(),
                ) { showingLyrics ->
                    if (showingLyrics) {
                        StageInlineLyrics(
                            data = data,
                            gutter = gutter,
                            compact = compact,
                            reduceAnimation = args.reduceAnimation,
                            palette = palette,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Spacer(Modifier.fillMaxSize())
                    }
                }
            }
            StageControlDeck(
                args = args,
                data = data,
                palette = palette,
                gutter = gutter,
                compact = compact,
                inlineLyricsOpen = inlineLyricsOpen,
                onToggleInlineLyrics = onToggleInlineLyrics,
                qualityLabel = qualityLabel,
                showTotalDuration = showTotalDuration,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = gutter)
                    .padding(top = 6.dp, bottom = if (compact) 14.dp else 20.dp),
            )
        }
    }
}

@Composable
private fun StageLandscapeLayout(
    args: AlternateNowPlayingArgs,
    data: StageNowPlayingData,
    palette: StagePalette,
    safeInsets: WindowInsets,
    gutter: Dp,
    compact: Boolean,
    scrollable: Boolean,
    frameWidth: Dp,
    inlineLyricsOpen: Boolean,
    onToggleInlineLyrics: () -> Unit,
    qualityLabel: String,
    showTotalDuration: Boolean,
    reduceDynamicBlur: Boolean,
    onDismiss: () -> Unit,
    onOpenQueue: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        if (inlineLyricsOpen && !reduceDynamicBlur) {
            args.lyricsBackdrop()
            Box(Modifier.fillMaxSize().background(palette.base.copy(alpha = 0.55f)))
        }
        Row(
            modifier = Modifier
                .widthIn(max = frameWidth)
                .fillMaxSize()
                .windowInsetsPadding(safeInsets.only(WindowInsetsSides.Horizontal)),
        ) {
            // Left visual stage: artwork or inline synced lyrics.
            Box(
                modifier = Modifier
                    .weight(0.45f)
                    .fillMaxHeight(),
            ) {
                Crossfade(
                    targetState = inlineLyricsOpen,
                    animationSpec = if (args.reduceAnimation) snap() else tween(240),
                    label = "stageLandscapeVisual",
                    modifier = Modifier.fillMaxSize(),
                ) { showingLyrics ->
                    if (showingLyrics) {
                        StageInlineLyrics(
                            data = data,
                            gutter = gutter,
                            compact = compact,
                            reduceAnimation = args.reduceAnimation,
                            palette = palette,
                            modifier = Modifier
                                .fillMaxSize()
                                .windowInsetsPadding(safeInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom))
                                .padding(top = if (compact) 40.dp else 52.dp),
                        )
                    } else {
                        StageArtworkHero(
                            song = args.song,
                            artwork = args.artwork,
                            baseColor = palette.base,
                            fadeFromRight = true,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Box(
                    Modifier
                        .windowInsetsPadding(safeInsets.only(WindowInsetsSides.Top))
                        .padding(start = (gutter - 12.dp).coerceAtLeast(0.dp), top = 4.dp),
                ) {
                    StageIconTap(
                        icon = Icons.Rounded.KeyboardArrowDown,
                        description = stringResource(Res.string.close),
                        size = if (compact) 40.dp else 48.dp,
                        onClick = onDismiss,
                    )
                }
            }
            // Right aligned control stack.
            Column(
                modifier = Modifier
                    .weight(0.55f)
                    .fillMaxHeight()
                    .windowInsetsPadding(safeInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom))
                    .let { if (scrollable) it.verticalScroll(rememberScrollState()) else it }
                    .padding(end = gutter, start = 12.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (compact) 40.dp else 48.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StageIconTap(
                        icon = ShiftIcons.Queue,
                        description = stringResource(Res.string.queue),
                        size = if (compact) 40.dp else 48.dp,
                        onClick = onOpenQueue,
                    )
                    StageIconTap(
                        icon = Icons.Rounded.MoreVert,
                        description = stringResource(Res.string.more),
                        size = if (compact) 40.dp else 48.dp,
                        onClick = args.onMenu,
                        modifier = Modifier.menuAnchor(),
                    )
                }
                if (!scrollable) Spacer(Modifier.weight(1f))
                StageControlDeck(
                    args = args,
                    data = data,
                    palette = palette,
                    gutter = gutter,
                    compact = compact,
                    inlineLyricsOpen = inlineLyricsOpen,
                    onToggleInlineLyrics = onToggleInlineLyrics,
                    qualityLabel = qualityLabel,
                    showTotalDuration = showTotalDuration,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = if (compact) 10.dp else 18.dp),
                )
                if (!scrollable) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun StageArtworkHero(
    song: Song,
    artwork: Any?,
    baseColor: Color,
    fadeFromRight: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        if (artwork != null) {
            AsyncImage(
                model = artwork,
                contentDescription = null,
                alignment = Alignment.TopCenter,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            PlayerPlatform.host.CoverMotion(
                song = song,
                tall = true,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(Modifier.fillMaxSize().background(lerp(baseColor, Color.White, 0.08f)))
        }
        // Soft top scrim so collapse/queue/menu icons remain legible over bright covers.
        Box(
            Modifier
                .fillMaxWidth()
                .height(112.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.56f),
                        0.6f to Color.Black.copy(alpha = 0.20f),
                        1f to Color.Transparent,
                    ),
                ),
        )
        // Edge fade into the deep artwork-matched background.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    if (fadeFromRight) {
                        Brush.horizontalGradient(
                            0.55f to Color.Transparent,
                            0.85f to baseColor.copy(alpha = 0.72f),
                            1.0f to baseColor,
                        )
                    } else {
                        Brush.verticalGradient(
                            0.48f to Color.Transparent,
                            0.78f to baseColor.copy(alpha = 0.74f),
                            1.0f to baseColor,
                        )
                    },
                ),
        )
    }
}

@Composable
private fun StageTopHeader(
    gutter: Dp,
    compact: Boolean,
    onDismiss: () -> Unit,
    onOpenQueue: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val touchSize = if (compact) 44.dp else 48.dp
    // Offset touch box so the 24dp glyph center aligns visually with the shared gutter line.
    val edgePad = (gutter - 12.dp).coerceAtLeast(0.dp)
    Row(
        modifier = modifier
            .height(if (compact) 48.dp else 56.dp)
            .padding(horizontal = edgePad),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StageIconTap(
            icon = Icons.Rounded.KeyboardArrowDown,
            description = stringResource(Res.string.close),
            size = touchSize,
            onClick = onDismiss,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            StageIconTap(
                icon = ShiftIcons.Queue,
                description = stringResource(Res.string.queue),
                size = touchSize,
                onClick = onOpenQueue,
            )
            StageIconTap(
                icon = Icons.Rounded.MoreVert,
                description = stringResource(Res.string.more),
                size = touchSize,
                onClick = onMenu,
                modifier = Modifier.menuAnchor(),
            )
        }
    }
}

@Composable
private fun StageIconTap(
    icon: ImageVector,
    description: String,
    size: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = Color.White.copy(alpha = 0.94f),
            modifier = Modifier.size(24.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StageInlineLyrics(
    data: StageNowPlayingData,
    gutter: Dp,
    compact: Boolean,
    reduceAnimation: Boolean,
    palette: StagePalette,
    modifier: Modifier = Modifier,
) {
    val lines = data.lyricsLines
    if (lines.isEmpty()) {
        Box(modifier.padding(horizontal = gutter), contentAlignment = Alignment.CenterStart) {
            Text(
                text = if (data.lyricsUnavailable) {
                    stringResource(Res.string.no_lyrics_for_track)
                } else {
                    data.lyricsLoadingText.ifBlank { stringResource(Res.string.lyrics_not_available) }
                },
                style = MaterialTheme.typography.titleMedium,
                color = palette.dimText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        return
    }

    val listState = rememberLazyListState()
    var activeIndex by remember(lines) { mutableIntStateOf(-1) }
    val playhead = data.lyricsPlayhead
    LaunchedEffect(lines, playhead, data.lyricsAdvancing) {
        if (playhead == null) return@LaunchedEffect
        while (true) {
            val pos = playhead.positionMs
            val idx = lines.indexOfLast { it.timeMs <= pos }
            if (idx != activeIndex) activeIndex = idx
            if (!data.lyricsAdvancing) {
                delay(400L)
            } else {
                delay(120L)
            }
        }
    }
    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0 && !listState.isScrollInProgress) {
            val target = (activeIndex - 2).coerceAtLeast(0)
            if (reduceAnimation) listState.scrollToItem(target) else listState.animateScrollToItem(target)
        }
    }

    Box(modifier) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(
                start = gutter,
                end = gutter,
                top = 28.dp,
                bottom = 52.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 16.dp),
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.12f to Color.Black,
                            0.84f to Color.Black,
                            1.0f to Color.Transparent,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                },
        ) {
            itemsIndexed(
                items = lines,
                key = { i, line -> "${line.timeMs}_$i" },
            ) { index, line ->
                val isCurrent = index == activeIndex
                val isPast = activeIndex >= 0 && index < activeIndex
                val alpha by animateFloatAsState(
                    targetValue = when {
                        isCurrent -> 1f
                        isPast -> 0.34f
                        else -> 0.56f
                    },
                    animationSpec = if (reduceAnimation) snap() else tween(220),
                    label = "stageLyricAlpha",
                )
                val sub = data.lyricsSubLines?.getOrNull(index)?.text?.takeIf { it.isNotBlank() }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = { data.onSeekMs(line.timeMs) },
                            onLongClick = data.onOpenFullLyrics,
                        ),
                ) {
                    Text(
                        text = line.text,
                        fontSize = if (compact) 19.sp else 22.sp,
                        lineHeight = if (compact) 25.sp else 28.sp,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                        color = Color.White.copy(alpha = alpha),
                    )
                    if (sub != null) {
                        Text(
                            text = sub,
                            fontSize = if (compact) 13.sp else 14.sp,
                            lineHeight = if (compact) 18.sp else 20.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White.copy(alpha = (alpha * 0.78f).coerceAtLeast(0.28f)),
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
        }

        // Bottom-right circular translate button aligned to the shared gutter.
        val toggleTranslation = data.onToggleTranslation
        if (toggleTranslation != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = gutter, bottom = 10.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (data.showingTranslation) palette.accentPill else palette.subtlePill)
                    .clickable(role = Role.Button, onClick = toggleTranslation),
                contentAlignment = Alignment.Center,
            ) {
                if (data.translationLoading) {
                    CircularProgressIndicator(
                        color = if (data.showingTranslation) palette.onAccentPill else palette.subtleText,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Translate,
                        contentDescription = stringResource(Res.string.translate_lyrics),
                        tint = if (data.showingTranslation) palette.onAccentPill else palette.subtleText,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StageControlDeck(
    args: AlternateNowPlayingArgs,
    data: StageNowPlayingData,
    palette: StagePalette,
    gutter: Dp,
    compact: Boolean,
    inlineLyricsOpen: Boolean,
    onToggleInlineLyrics: () -> Unit,
    qualityLabel: String,
    showTotalDuration: Boolean,
    modifier: Modifier = Modifier,
) {
    val gap = if (compact) 10.dp else 14.dp
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        // Title & artist aligned strictly to the gutter.
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = args.song.title,
                style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White.copy(alpha = 0.96f),
                maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable(enabled = !args.song.albumId.isNullOrBlank()) {
                    args.song.albumId?.let(args.onOpenAlbum)
                },
            )
            if (args.song.artist.isNotBlank()) {
                Text(
                    text = args.song.artist,
                    style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                    color = palette.dimText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .clickable { args.onOpenArtist(null, args.song.artist) },
                )
            }
        }

        // Scrubber + timestamps + measured format pill.
        StageScrubberBlock(
            shown = args.shown,
            durationMs = args.durationMs,
            canSeek = args.canSeek,
            onScrub = args.onScrub,
            onScrubFinished = args.onScrubFinished,
            onScrubCanceled = args.onScrubCanceled,
            qualityLabel = qualityLabel,
            showTotalDuration = showTotalDuration,
            palette = palette,
            controlsLocked = args.controlsLocked,
            onBlockedControl = args.onBlockedControl,
        )

        // Large tonal pill transport row.
        StageTransportRow(
            isPlaying = args.isPlaying,
            isLoading = args.isLoading,
            previousEnabled = args.previousEnabled,
            nextEnabled = args.nextEnabled,
            controlsLocked = args.controlsLocked,
            onBlockedControl = args.onBlockedControl,
            onPrevious = args.onPrevious,
            onPlayPause = args.onPlayPause,
            onNext = args.onNext,
            compact = compact,
            reduceAnimation = args.reduceAnimation,
            palette = palette,
        )

        // Optional volume bar aligned edge-to-edge with speaker glyphs.
        if (data.showVolumeBar) {
            StageVolumeRow(
                volumeLevel = data.volumeLevel,
                onVolumeChange = data.onVolumeChange,
                onVolumeChangeFinished = data.onVolumeChangeFinished,
                palette = palette,
            )
        }

        // Bottom pill action bar (Lyrics | Shuffle + Repeat | Audio output).
        StageBottomBar(
            compact = compact,
            inlineLyricsOpen = inlineLyricsOpen,
            shuffleEnabled = data.shuffleEnabled,
            repeatMode = data.repeatMode,
            controlsLocked = args.controlsLocked,
            reduceAnimation = args.reduceAnimation,
            palette = palette,
            onToggleLyrics = onToggleInlineLyrics,
            onToggleShuffle = {
                if (args.controlsLocked) args.onBlockedControl() else data.onToggleShuffle()
            },
            onCycleRepeat = {
                if (args.controlsLocked) args.onBlockedControl() else data.onCycleRepeat()
            },
            onOpenOutput = data.onOpenOutput,
        )
    }
}

@Composable
private fun StageScrubberBlock(
    shown: () -> Float,
    durationMs: Long,
    canSeek: Boolean,
    onScrub: (Float) -> Unit,
    onScrubFinished: () -> Unit,
    onScrubCanceled: () -> Unit,
    qualityLabel: String,
    showTotalDuration: Boolean,
    palette: StagePalette,
    controlsLocked: Boolean,
    onBlockedControl: () -> Unit,
) {
    val fraction = shown().coerceIn(0f, 1f)
    val elapsedMs = if (durationMs > 0L) (fraction * durationMs).toLong() else 0L
    val rightMs = if (showTotalDuration || durationMs <= 0L) durationMs else (durationMs - elapsedMs).coerceAtLeast(0L)
    val rightLabel = if (showTotalDuration || durationMs <= 0L) {
        formatTime(rightMs)
    } else {
        "-${formatTime(rightMs)}"
    }
    Column(Modifier.fillMaxWidth()) {
        StagePillSlider(
            value = fraction,
            enabled = canSeek,
            onValueChange = { if (controlsLocked) onBlockedControl() else onScrub(it) },
            onValueChangeFinished = onScrubFinished,
            onValueChangeCanceled = onScrubCanceled,
            activeColor = palette.activeTrack,
            inactiveColor = palette.inactiveTrack,
            thumbColor = palette.accentPill,
            cutoutColor = palette.base,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatTime(elapsedMs),
                style = MaterialTheme.typography.labelSmall,
                color = palette.dimText,
                maxLines = 1,
                softWrap = false,
            )
            if (qualityLabel.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(palette.subtlePill)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = palette.subtleText,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = qualityLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = palette.subtleText,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                text = rightLabel,
                style = MaterialTheme.typography.labelSmall,
                color = palette.dimText,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun StagePillSlider(
    value: Float,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    activeColor: Color,
    inactiveColor: Color,
    thumbColor: Color,
    cutoutColor: Color,
    modifier: Modifier = Modifier,
    onValueChangeCanceled: () -> Unit = {},
) {
    val currentOnChange by rememberUpdatedState(onValueChange)
    val currentOnFinish by rememberUpdatedState(onValueChangeFinished)
    val currentOnCancel by rememberUpdatedState(onValueChangeCanceled)
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(value) }
    val shownValue = if (dragging) dragFraction else value.coerceIn(0f, 1f)
    val density = LocalDensity.current
    val thumbWidthPx = with(density) { 4.dp.toPx() }
    val thumbGapPx = with(density) { 3.dp.toPx() }
    val thumbHeightPx = with(density) { (if (dragging) 26.dp else 22.dp).toPx() }
    val trackHeightPx = with(density) { 4.dp.toPx() }

    Canvas(
        modifier = modifier
            .height(44.dp)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(shownValue, 0f..1f)
                if (enabled) {
                    setProgress { target ->
                        currentOnChange(target.coerceIn(0f, 1f))
                        currentOnFinish()
                        true
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val half = thumbWidthPx / 2f
                    fun fractionAt(x: Float): Float {
                        val span = (size.width - thumbWidthPx).coerceAtLeast(1f)
                        return ((x - half) / span).coerceIn(0f, 1f)
                    }
                    dragging = true
                    dragFraction = fractionAt(down.position.x)
                    currentOnChange(dragFraction)
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            change.consume()
                            dragFraction = fractionAt(change.position.x)
                            currentOnChange(dragFraction)
                        }
                        currentOnFinish()
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        currentOnCancel()
                        throw e
                    } finally {
                        dragging = false
                    }
                }
            },
    ) {
        val w = size.width
        val cy = size.height / 2f
        val halfW = thumbWidthPx / 2f
        val usable = (w - thumbWidthPx).coerceAtLeast(1f)
        val thumbCenter = (halfW + shownValue * usable).coerceIn(halfW, w - halfW)
        val trackTop = cy - trackHeightPx / 2f
        val trackRadius = CornerRadius(trackHeightPx / 2f, trackHeightPx / 2f)

        // Inactive right track.
        val rightStart = (thumbCenter + halfW + thumbGapPx).coerceAtMost(w)
        if (w - rightStart > 1f) {
            drawRoundRect(
                color = inactiveColor,
                topLeft = Offset(rightStart, trackTop),
                size = Size(w - rightStart, trackHeightPx),
                cornerRadius = trackRadius,
            )
            // Subtle end dot matching the pill slider language.
            drawCircle(
                color = activeColor.copy(alpha = 0.7f),
                radius = trackHeightPx / 2f,
                center = Offset(w - trackHeightPx / 2f, cy),
            )
        }

        // Active left track.
        val leftEnd = (thumbCenter - halfW - thumbGapPx).coerceAtLeast(0f)
        if (leftEnd > 1f) {
            drawRoundRect(
                color = activeColor,
                topLeft = Offset(0f, trackTop),
                size = Size(leftEnd, trackHeightPx),
                cornerRadius = trackRadius,
            )
        }

        // Vertical pill thumb with crisp cutout ring.
        drawRoundRect(
            color = cutoutColor,
            topLeft = Offset(thumbCenter - halfW - 1.5f, cy - thumbHeightPx / 2f - 1.5f),
            size = Size(thumbWidthPx + 3f, thumbHeightPx + 3f),
            cornerRadius = CornerRadius((thumbWidthPx + 3f) / 2f, (thumbWidthPx + 3f) / 2f),
        )
        drawRoundRect(
            color = thumbColor,
            topLeft = Offset(thumbCenter - halfW, cy - thumbHeightPx / 2f),
            size = Size(thumbWidthPx, thumbHeightPx),
            cornerRadius = CornerRadius(halfW, halfW),
        )
    }
}

@Composable
private fun StageTransportRow(
    isPlaying: Boolean,
    isLoading: Boolean,
    previousEnabled: Boolean,
    nextEnabled: Boolean,
    controlsLocked: Boolean,
    onBlockedControl: () -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    compact: Boolean,
    reduceAnimation: Boolean,
    palette: StagePalette,
) {
    val haptics = rememberHaptics()
    val height = if (compact) 54.dp else 72.dp
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StagePillTransportButton(
            icon = Icons.Rounded.SkipPrevious,
            description = "Previous",
            containerColor = palette.tonalButton,
            contentColor = palette.onTonalButton,
            height = height,
            enabled = previousEnabled || controlsLocked,
            reduceAnimation = reduceAnimation,
            onClick = {
                if (controlsLocked) onBlockedControl() else {
                    haptics.play(Haptic.SkipPrevious)
                    onPrevious()
                }
            },
            modifier = Modifier.weight(1f),
        )
        StagePillTransportButton(
            icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            description = stringResource(if (isPlaying) Res.string.pause else Res.string.play),
            containerColor = palette.accentPill,
            contentColor = palette.onAccentPill,
            height = height,
            iconSize = if (compact) 28.dp else 34.dp,
            loading = isLoading,
            enabled = true,
            reduceAnimation = reduceAnimation,
            onClick = {
                if (controlsLocked) onBlockedControl() else {
                    haptics.play(if (isPlaying) Haptic.Pause else Haptic.Resume)
                    onPlayPause()
                }
            },
            modifier = Modifier.weight(1.48f),
        )
        StagePillTransportButton(
            icon = Icons.Rounded.SkipNext,
            description = "Next",
            containerColor = palette.tonalButton,
            contentColor = palette.onTonalButton,
            height = height,
            enabled = nextEnabled || controlsLocked,
            reduceAnimation = reduceAnimation,
            onClick = {
                if (controlsLocked) onBlockedControl() else {
                    haptics.play(Haptic.SkipNext)
                    onNext()
                }
            },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun StagePillTransportButton(
    icon: ImageVector,
    description: String,
    containerColor: Color,
    contentColor: Color,
    height: Dp,
    enabled: Boolean,
    reduceAnimation: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 26.dp,
    loading: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = if (pressed) 16.dp else height / 2f,
        animationSpec = if (reduceAnimation) snap() else spring(dampingRatio = 0.72f, stiffness = 500f),
        label = "stageTransportCorner",
    )
    Box(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(corner))
            .background(containerColor.copy(alpha = if (enabled) containerColor.alpha else containerColor.alpha * 0.45f))
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled && !loading,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(
                color = contentColor,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(22.dp),
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = contentColor.copy(alpha = if (enabled) 1f else 0.45f),
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@Composable
private fun StageVolumeRow(
    volumeLevel: () -> Float,
    onVolumeChange: (Float) -> Unit,
    onVolumeChangeFinished: () -> Unit,
    palette: StagePalette,
) {
    val level = volumeLevel().coerceIn(0f, 1f)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (level <= 0.01f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeDown,
            contentDescription = null,
            tint = palette.dimText,
            modifier = Modifier.size(18.dp),
        )
        StagePillSlider(
            value = level,
            enabled = true,
            onValueChange = onVolumeChange,
            onValueChangeFinished = onVolumeChangeFinished,
            activeColor = palette.activeTrack,
            inactiveColor = palette.inactiveTrack,
            thumbColor = palette.accentPill,
            cutoutColor = palette.base,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
            contentDescription = null,
            tint = palette.dimText,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun StageBottomBar(
    compact: Boolean,
    inlineLyricsOpen: Boolean,
    shuffleEnabled: Boolean,
    repeatMode: Int,
    controlsLocked: Boolean,
    reduceAnimation: Boolean,
    palette: StagePalette,
    onToggleLyrics: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onOpenOutput: () -> Unit,
) {
    val haptics = rememberHaptics()
    val height = if (compact) 40.dp else 46.dp
    val sideWidth = if (compact) 46.dp else 52.dp
    val midWidth = if (compact) 46.dp else 54.dp
    val lyricsBg by animateDpAsState(if (inlineLyricsOpen) 16.dp else height / 2f, if (reduceAnimation) snap() else tween(180), label = "stageLyricsCorner")

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(width = sideWidth, height = height)
                .clip(RoundedCornerShape(lyricsBg))
                .background(if (inlineLyricsOpen) palette.tonalButton else palette.subtlePill)
                .clickable(role = Role.Button) {
                    haptics.play(Haptic.Tap)
                    onToggleLyrics()
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = ShiftIcons.LyricsQuote,
                contentDescription = stringResource(if (inlineLyricsOpen) Res.string.close_lyrics else Res.string.open_lyrics),
                tint = if (inlineLyricsOpen) palette.onTonalButton else palette.subtleText,
                modifier = Modifier.size(20.dp),
            )
        }

        // Joined Shuffle + Repeat split pill pair.
        Row(
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val shuffleShape = RoundedCornerShape(topStart = height / 2f, bottomStart = height / 2f, topEnd = 6.dp, bottomEnd = 6.dp)
            Box(
                modifier = Modifier
                    .size(width = midWidth, height = height)
                    .clip(shuffleShape)
                    .background(if (shuffleEnabled) palette.tonalButton else palette.subtlePill)
                    .clickable(enabled = true, role = Role.Button) {
                        haptics.play(Haptic.Tap)
                        onToggleShuffle()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = stringResource(if (shuffleEnabled) Res.string.shuffle_on else Res.string.shuffle_off),
                    tint = (if (shuffleEnabled) palette.onTonalButton else palette.subtleText)
                        .copy(alpha = if (controlsLocked) 0.45f else 1f),
                    modifier = Modifier.size(20.dp),
                )
            }

            val repeatActive = repeatMode != REPEAT_MODE_OFF
            val repeatShape = RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp, topEnd = height / 2f, bottomEnd = height / 2f)
            Box(
                modifier = Modifier
                    .size(width = midWidth, height = height)
                    .clip(repeatShape)
                    .background(if (repeatActive) palette.tonalButton else palette.subtlePill)
                    .clickable(enabled = true, role = Role.Button) {
                        haptics.play(Haptic.Tap)
                        onCycleRepeat()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (repeatMode == 1) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    contentDescription = stringResource(
                        when (repeatMode) {
                            1 -> Res.string.repeat_one
                            REPEAT_MODE_ALL -> Res.string.repeat_all
                            else -> Res.string.repeat_off
                        },
                    ),
                    tint = (if (repeatActive) palette.onTonalButton else palette.subtleText)
                        .copy(alpha = if (controlsLocked) 0.45f else 1f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Box(
            modifier = Modifier
                .size(width = sideWidth, height = height)
                .clip(RoundedCornerShape(height / 2f))
                .background(palette.subtlePill)
                .clickable(role = Role.Button) {
                    haptics.play(Haptic.Tap)
                    onOpenOutput()
                },
            contentAlignment = Alignment.Center,
        ) {
            val output = rememberOutputGlyph()
            Icon(
                imageVector = output.icon,
                contentDescription = stringResource(Res.string.audio_output),
                tint = palette.subtleText,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
