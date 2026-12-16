package com.music.bitchord

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.music.bitchord.data.settings.AppAccent
import com.music.bitchord.data.settings.AppBackground
import com.music.bitchord.ui.theme.CoverColors
import com.music.bitchord.ui.theme.contrastRatio
import com.music.bitchord.ui.theme.coverColors
import com.music.bitchord.ui.theme.expressiveColors
import com.music.bitchord.ui.theme.tonalScheme
import com.music.bitchord.ui.theme.towards
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every combination of the Appearance colour settings, and every kind of cover, keeps its text readable. */
class ExpressiveColorsTest {

    /** Stand-ins for what Android reads off a wallpaper; null is a phone before Android 12. */
    private val wallpapers = listOf(null, Color(0xFF3F6BE0), Color(0xFF2E8B57), Color(0xFFE0B020), Color(0xFF777777))

    private val covers = mapOf(
        "black" to Color.Black,
        "white" to Color.White,
        "grey" to Color(0xFF808080),
        "near black" to Color(0xFF0A0806),
        "cream" to Color(0xFFF6F0DC),
        "neon green" to Color(0xFF39FF14),
        "neon pink" to Color(0xFFFF10F0),
        "yellow" to Color(0xFFFFFF00),
        "blue" to Color(0xFF0000FF),
        "red" to Color(0xFFFF0000),
        "brown" to Color(0xFF5A3A22),
    )

    private fun eachScheme(check: (name: String, dark: Boolean, scheme: ColorScheme) -> Unit) {
        for (dark in listOf(true, false)) {
            for (background in AppBackground.entries) {
                for (accent in AppAccent.entries) {
                    for (seed in wallpapers) {
                        val scheme = expressiveColors(dark, background, accent, seed?.let { tonalScheme(it, dark) })
                        check("dark=$dark $background $accent $seed", dark, scheme)
                    }
                }
            }
        }
    }

    private fun assertReads(what: String, text: Color, on: Color, atLeast: Double = 4.5) {
        val contrast = contrastRatio(text, on)
        assertTrue("$what: $contrast is below $atLeast", contrast >= atLeast)
    }

    @Test
    fun textReadsOnEverySurface() = eachScheme { name, _, scheme ->
        val surfaces = mapOf(
            "background" to scheme.background,
            "surface" to scheme.surface,
            "lowest" to scheme.surfaceContainerLowest,
            "low" to scheme.surfaceContainerLow,
            "container" to scheme.surfaceContainer,
            "high" to scheme.surfaceContainerHigh,
            "highest" to scheme.surfaceContainerHighest,
        )
        surfaces.forEach { (surface, color) ->
            assertReads("$name onSurface on $surface", scheme.onSurface, color)
            assertReads("$name onBackground on $surface", scheme.onBackground, color)
            assertReads("$name onSurfaceVariant on $surface", scheme.onSurfaceVariant, color)
            assertReads("$name primary on $surface", scheme.primary, color)
            assertReads("$name error on $surface", scheme.error, color)
        }
        assertReads("$name onSurfaceVariant on surfaceVariant", scheme.onSurfaceVariant, scheme.surfaceVariant)
    }

    /** Cards are `surfaceContainerHigh`: what lies on one without being text still has to show. */
    @Test
    fun linesAndTracksShowOnACard() = eachScheme { name, _, scheme ->
        val card = scheme.surfaceContainerHigh
        val track = scheme.onSurface.copy(alpha = 0.2f).compositeOver(card)
        assertReads("$name slider track", track, card, atLeast = 1.25)
        assertReads("$name divider", scheme.outlineVariant, card, atLeast = 1.15)
        assertTrue("$name card", contrastRatio(card, scheme.background) > 1.05)
    }

    @Test
    fun textReadsOnEveryAccent() = eachScheme { name, _, scheme ->
        assertReads("$name primary", scheme.onPrimary, scheme.primary)
        assertReads("$name primaryContainer", scheme.onPrimaryContainer, scheme.primaryContainer)
        assertReads("$name secondary", scheme.onSecondary, scheme.secondary)
        assertReads("$name secondaryContainer", scheme.onSecondaryContainer, scheme.secondaryContainer)
        assertReads("$name tertiary", scheme.onTertiary, scheme.tertiary)
        assertReads("$name tertiaryContainer", scheme.onTertiaryContainer, scheme.tertiaryContainer)
        assertReads("$name inverse", scheme.inverseOnSurface, scheme.inverseSurface)
        assertReads("$name error", scheme.onError, scheme.error)
        assertReads("$name errorContainer", scheme.onErrorContainer, scheme.errorContainer)
    }

    @Test
    fun blackAndWhiteIsPlain() = eachScheme { name, dark, scheme ->
        if ("BLACK_AND_WHITE BLACK_AND_WHITE" in name) {
            assertEquals(name, if (dark) Color.Black else Color.White, scheme.background)
            assertEquals(name, if (dark) Color.White else Color.Black, scheme.primary)
            assertGrey(name, scheme.surfaceContainerHigh)
            assertGrey(name, scheme.secondaryContainer)
        }
    }

    @Test
    fun everyCoverMakesAReadableBar() {
        for (dark in listOf(true, false)) {
            covers.forEach { (name, cover) -> assertBarReads("$name dark=$dark", coverColors(cover, dark)) }
        }
    }

    @Test
    fun theBarReadsWithoutACover() = eachScheme { name, _, scheme -> assertBarReads(name, coverColors(scheme)) }

    private fun assertBarReads(name: String, colors: CoverColors) {
        assertReads("$name content", colors.content, colors.container)
        assertReads("$name content on a row", colors.content, colors.raised)
        assertReads("$name dim", colors.contentDim, colors.container)
        assertReads("$name dim on a row", colors.contentDim, colors.raised)
        assertReads("$name pill", colors.onPill, colors.pill)
        assertReads("$name value on a row", colors.progress, colors.raised)
        // Not text: what is switched on has to be told from what is not.
        assertReads("$name pill on the bar", colors.pill, colors.container, atLeast = 1.4)
        assertReads("$name pill among rows", colors.pill, colors.raised, atLeast = 1.4)
        assertReads("$name progress on its track", colors.progress, colors.progressTrack, atLeast = 2.5)

        assertReads("$name tab", colors.contentDim, colors.bar)
        assertReads("$name open tab", colors.content, colors.barPill)
        assertReads("$name tab pill on the bar", colors.barPill, colors.bar, atLeast = 1.25)
        assertReads("$name mini title", colors.content, colors.mini)
        assertReads("$name mini artist", colors.contentDim, colors.mini)
        assertReads("$name play glyph", colors.onPlay, colors.play)
        assertReads("$name play on the mini player", colors.play, colors.mini, atLeast = 3.0)
        assertReads("$name mini progress", colors.miniProgress, colors.miniTrack, atLeast = 2.0)
    }

    @Test
    fun aGreyCoverStaysGrey() {
        for (dark in listOf(true, false)) {
            for (cover in listOf(Color.Black, Color.White, Color(0xFF808080))) {
                assertGrey("$cover dark=$dark", coverColors(cover, dark).container)
                assertGrey("$cover dark=$dark", coverColors(cover, dark).pill)
            }
        }
    }

    @Test
    fun aFadeStartsAndEndsOnTheSongsOwnColours() {
        val from = coverColors(Color.Red, dark = true)
        val to = coverColors(Color.Blue, dark = true)
        assertSame(from, from.towards(to, 0f))
        assertSame(to, from.towards(to, 1f))
    }

    /** Within what blending through another colour space rounds off. */
    private fun assertSame(expected: CoverColors, actual: CoverColors) {
        fun CoverColors.all() =
            listOf(
                container, raised, content, contentDim, pill, onPill, progress, progressTrack,
                bar, barPill, mini, play, onPlay, miniProgress, miniTrack,
            )
        expected.all().zip(actual.all()).forEach { (one, other) ->
            assertEquals(one.red, other.red, 0.01f)
            assertEquals(one.green, other.green, 0.01f)
            assertEquals(one.blue, other.blue, 0.01f)
        }
    }

    private fun assertGrey(what: String, color: Color) {
        val channels = listOf(color.red, color.green, color.blue)
        assertTrue("$what: $color is tinted", channels.max() - channels.min() < 0.02f)
    }
}
