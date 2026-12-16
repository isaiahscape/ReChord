package com.music.bitchord.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp

/**
 * What the floating bar, the mini player and the song menu paint themselves in:
 * one set, so a song's colours arrive everywhere at once.
 */
@Immutable
data class CoverColors(
    val container: Color,
    /** A row or button resting on [container]. */
    val raised: Color,
    val content: Color,
    val contentDim: Color,
    /** The selected tab, and whatever else is switched on. */
    val pill: Color,
    val onPill: Color,
    val progress: Color,
    val progressTrack: Color,
    /** The navigation bar: the deepest of them, so the mini player over it stands out. */
    val bar: Color,
    val barPill: Color,
    /** The mini player, a step up from [bar]. */
    val mini: Color,
    /** Its play button, the strongest thing on it. */
    val play: Color,
    val onPlay: Color,
    val miniProgress: Color,
    val miniTrack: Color,
)

/**
 * [CoverColors] out of a cover's main colour.
 *
 * Only the hue and how strong it is come from the cover. How light each part is
 * is fixed, so a black sleeve, a white one and a neon one all come out as a bar
 * with readable text on it, and a grey sleeve stays grey.
 */
fun coverColors(cover: Color, dark: Boolean): CoverColors {
    val hue = TonalPalette.of(cover, minChroma = 22.0)
    return if (dark) {
        CoverColors(
            container = hue.tone(18, maxChroma = 20.0),
            raised = hue.tone(25, maxChroma = 22.0),
            content = hue.tone(95, maxChroma = 6.0),
            contentDim = hue.tone(80, maxChroma = 12.0),
            pill = hue.tone(40, maxChroma = 34.0),
            onPill = hue.tone(98, maxChroma = 4.0),
            progress = hue.tone(82, maxChroma = 46.0),
            progressTrack = hue.tone(34, maxChroma = 22.0),
            bar = hue.tone(14, maxChroma = 14.0),
            barPill = hue.tone(31, maxChroma = 20.0),
            mini = hue.tone(30, maxChroma = 22.0),
            play = hue.tone(92, maxChroma = 16.0),
            onPlay = hue.tone(16, maxChroma = 14.0),
            miniProgress = hue.tone(92, maxChroma = 16.0),
            miniTrack = hue.tone(50, maxChroma = 18.0),
        )
    } else {
        CoverColors(
            container = hue.tone(90, maxChroma = 18.0),
            raised = hue.tone(95, maxChroma = 12.0),
            content = hue.tone(12, maxChroma = 14.0),
            contentDim = hue.tone(32, maxChroma = 16.0),
            pill = hue.tone(76, maxChroma = 34.0),
            onPill = hue.tone(8, maxChroma = 12.0),
            progress = hue.tone(38, maxChroma = 52.0),
            progressTrack = hue.tone(80, maxChroma = 20.0),
            bar = hue.tone(95, maxChroma = 10.0),
            barPill = hue.tone(82, maxChroma = 24.0),
            mini = hue.tone(87, maxChroma = 20.0),
            play = hue.tone(30, maxChroma = 36.0),
            onPlay = hue.tone(98, maxChroma = 4.0),
            miniProgress = hue.tone(30, maxChroma = 36.0),
            miniTrack = hue.tone(70, maxChroma = 20.0),
        )
    }
}

/** [CoverColors] with no song, or with Match album art off: the app's own. */
fun coverColors(scheme: ColorScheme): CoverColors = CoverColors(
    container = scheme.surfaceContainerHigh,
    raised = scheme.surfaceContainerHighest,
    content = scheme.onSurface,
    contentDim = scheme.onSurfaceVariant,
    // The accent itself: in Light its container is hardly darker than a row.
    pill = scheme.primary,
    onPill = scheme.onPrimary,
    progress = scheme.primary,
    progressTrack = scheme.outlineVariant,
    bar = scheme.surfaceContainer,
    // Not the accent's container, which in Light is hardly darker than the bar.
    barPill = scheme.outlineVariant,
    mini = scheme.surfaceContainerHighest,
    play = scheme.primary,
    onPlay = scheme.onPrimary,
    miniProgress = scheme.primary,
    miniTrack = scheme.onSurface.copy(alpha = 0.25f).compositeOver(scheme.surfaceContainerHighest),
)

/** Every part [fraction] of the way to [to] together, so no frame mixes two songs' colours. */
fun CoverColors.towards(to: CoverColors, fraction: Float): CoverColors = CoverColors(
    container = lerp(container, to.container, fraction),
    raised = lerp(raised, to.raised, fraction),
    content = lerp(content, to.content, fraction),
    contentDim = lerp(contentDim, to.contentDim, fraction),
    pill = lerp(pill, to.pill, fraction),
    onPill = lerp(onPill, to.onPill, fraction),
    progress = lerp(progress, to.progress, fraction),
    progressTrack = lerp(progressTrack, to.progressTrack, fraction),
    bar = lerp(bar, to.bar, fraction),
    barPill = lerp(barPill, to.barPill, fraction),
    mini = lerp(mini, to.mini, fraction),
    play = lerp(play, to.play, fraction),
    onPlay = lerp(onPlay, to.onPlay, fraction),
    miniProgress = lerp(miniProgress, to.miniProgress, fraction),
    miniTrack = lerp(miniTrack, to.miniTrack, fraction),
)
