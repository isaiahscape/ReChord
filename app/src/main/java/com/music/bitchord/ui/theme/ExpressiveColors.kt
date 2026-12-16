package com.music.bitchord.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.music.bitchord.data.settings.AppAccent
import com.music.bitchord.data.settings.AppBackground

/** ReChord's own rose, for phones with no wallpaper colours and for whoever prefers it. */
internal val ReChordRose = Color(0xFFE8466B)

/**
 * The app's colours outside Now Playing, from the two choices under Appearance.
 *
 * [wallpaper] is Android's own scheme off the wallpaper, null before Android 12.
 * [background] decides the surfaces and [accent] everything that stands out on
 * them, and neither leans on the other: black and white surfaces with a
 * wallpaper accent, or tinted ones with none, are both real answers.
 */
internal fun expressiveColors(
    dark: Boolean,
    background: AppBackground,
    accent: AppAccent,
    wallpaper: ColorScheme?,
): ColorScheme {
    val tonal = if (accent == AppAccent.RECHORD) {
        tonalScheme(ReChordRose, dark)
    } else {
        wallpaper ?: tonalScheme(ReChordRose, dark)
    }
    val accented = if (accent == AppAccent.BLACK_AND_WHITE) tonal.withoutAccent(dark) else tonal
    return if (background == AppBackground.BLACK_AND_WHITE) accented.onPlainSurfaces(dark) else accented
}

/** A whole scheme grown from one colour, at Material's own tones. */
internal fun tonalScheme(seed: Color, dark: Boolean): ColorScheme {
    val primary = TonalPalette.of(seed, minChroma = 48.0)
    val secondary = primary.withChroma(18.0)
    val tertiary = primary.rotated(60.0, chroma = 26.0)
    val neutral = primary.withChroma(if (dark) 7.0 else 6.0)
    val variant = primary.withChroma(10.0)
    return if (dark) {
        darkColorScheme(
            primary = primary.tone(80),
            onPrimary = primary.tone(20),
            primaryContainer = primary.tone(30),
            onPrimaryContainer = primary.tone(90),
            inversePrimary = primary.tone(40),
            secondary = secondary.tone(80),
            onSecondary = secondary.tone(20),
            secondaryContainer = secondary.tone(30),
            onSecondaryContainer = secondary.tone(90),
            tertiary = tertiary.tone(80),
            onTertiary = tertiary.tone(20),
            tertiaryContainer = tertiary.tone(30),
            onTertiaryContainer = tertiary.tone(90),
            background = neutral.tone(6),
            onBackground = neutral.tone(90),
            surface = neutral.tone(6),
            onSurface = neutral.tone(90),
            surfaceVariant = variant.tone(30),
            onSurfaceVariant = variant.tone(80),
            surfaceTint = primary.tone(80),
            inverseSurface = neutral.tone(90),
            inverseOnSurface = neutral.tone(20),
            outline = variant.tone(60),
            outlineVariant = variant.tone(30),
            surfaceBright = neutral.tone(24),
            surfaceDim = neutral.tone(6),
            surfaceContainerLowest = neutral.tone(4),
            surfaceContainerLow = neutral.tone(10),
            surfaceContainer = neutral.tone(12),
            surfaceContainerHigh = neutral.tone(17),
            surfaceContainerHighest = neutral.tone(22),
        )
    } else {
        lightColorScheme(
            primary = primary.tone(40),
            onPrimary = primary.tone(100),
            primaryContainer = primary.tone(90),
            onPrimaryContainer = primary.tone(10),
            inversePrimary = primary.tone(80),
            secondary = secondary.tone(40),
            onSecondary = secondary.tone(100),
            secondaryContainer = secondary.tone(90),
            onSecondaryContainer = secondary.tone(10),
            tertiary = tertiary.tone(40),
            onTertiary = tertiary.tone(100),
            tertiaryContainer = tertiary.tone(90),
            onTertiaryContainer = tertiary.tone(10),
            background = neutral.tone(98),
            onBackground = neutral.tone(10),
            surface = neutral.tone(98),
            onSurface = neutral.tone(10),
            surfaceVariant = variant.tone(90),
            onSurfaceVariant = variant.tone(30),
            surfaceTint = primary.tone(40),
            inverseSurface = neutral.tone(20),
            inverseOnSurface = neutral.tone(95),
            outline = variant.tone(50),
            outlineVariant = variant.tone(80),
            surfaceBright = neutral.tone(98),
            surfaceDim = neutral.tone(87),
            surfaceContainerLowest = neutral.tone(100),
            surfaceContainerLow = neutral.tone(96),
            surfaceContainer = neutral.tone(94),
            surfaceContainerHigh = neutral.tone(92),
            surfaceContainerHighest = neutral.tone(90),
        )
    }
}

/** Pure black in Dark, pure white in Light; cards and bars in plain greys. */
private fun ColorScheme.onPlainSurfaces(dark: Boolean): ColorScheme {
    fun grey(tone: Int) = TonalPalette.grey(tone)
    return if (dark) {
        copy(
            background = Color.Black,
            onBackground = Color.White,
            surface = Color.Black,
            onSurface = Color.White,
            surfaceVariant = grey(17),
            onSurfaceVariant = grey(76),
            inverseSurface = grey(92),
            inverseOnSurface = grey(10),
            outline = grey(56),
            outlineVariant = grey(24),
            surfaceBright = grey(22),
            surfaceDim = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = grey(8),
            surfaceContainer = grey(11),
            surfaceContainerHigh = grey(15),
            surfaceContainerHighest = grey(20),
        )
    } else {
        copy(
            background = Color.White,
            onBackground = Color.Black,
            surface = Color.White,
            onSurface = Color.Black,
            surfaceVariant = grey(92),
            onSurfaceVariant = grey(34),
            inverseSurface = grey(16),
            inverseOnSurface = grey(96),
            outline = grey(50),
            outlineVariant = grey(82),
            surfaceBright = Color.White,
            surfaceDim = grey(88),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = grey(97),
            surfaceContainer = grey(95),
            surfaceContainerHigh = grey(93),
            surfaceContainerHighest = grey(90),
        )
    }
}

/** No accent colour at all: what would be coloured is the strongest grey instead. Errors stay red. */
private fun ColorScheme.withoutAccent(dark: Boolean): ColorScheme {
    fun grey(tone: Int) = TonalPalette.grey(tone)
    return if (dark) {
        copy(
            primary = Color.White,
            onPrimary = Color.Black,
            primaryContainer = grey(30),
            onPrimaryContainer = Color.White,
            inversePrimary = grey(20),
            secondary = grey(82),
            onSecondary = grey(10),
            secondaryContainer = grey(26),
            onSecondaryContainer = grey(96),
            tertiary = grey(74),
            onTertiary = grey(10),
            tertiaryContainer = grey(24),
            onTertiaryContainer = grey(94),
            surfaceTint = Color.White,
        )
    } else {
        copy(
            primary = Color.Black,
            onPrimary = Color.White,
            primaryContainer = grey(86),
            onPrimaryContainer = Color.Black,
            inversePrimary = grey(90),
            secondary = grey(30),
            onSecondary = Color.White,
            secondaryContainer = grey(88),
            onSecondaryContainer = grey(6),
            tertiary = grey(38),
            onTertiary = Color.White,
            tertiaryContainer = grey(90),
            onTertiaryContainer = grey(8),
            surfaceTint = Color.Black,
        )
    }
}
