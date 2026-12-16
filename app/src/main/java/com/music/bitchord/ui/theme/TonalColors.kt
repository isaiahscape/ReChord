package com.music.bitchord.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/**
 * One hue at any lightness, the way Material builds a scheme: pick a [tone] from
 * 0 (black) to 100 (white) and the hue stays put. Tone is CIE L*, so two colours
 * a fixed number of tones apart keep the same contrast whatever the hue — which
 * is what lets a cover of any colour carry readable text.
 *
 * [chroma] is how strong the colour is; a tone that cannot hold that much gives
 * as much as the screen can show.
 */
internal class TonalPalette private constructor(private val a: Double, private val b: Double, val chroma: Double) {

    fun tone(tone: Int, maxChroma: Double = chroma): Color {
        val l = tone.coerceIn(0, 100).toDouble()
        val wanted = minOf(maxChroma, chroma)
        labToColor(l, a * wanted, b * wanted)?.let { return it }
        // Out of the screen's range: the strongest version that fits.
        var low = 0.0
        var high = wanted
        repeat(GAMUT_STEPS) {
            val mid = (low + high) / 2
            if (labToColor(l, a * mid, b * mid) != null) low = mid else high = mid
        }
        return labToColor(l, a * low, b * low) ?: grey(tone)
    }

    /** The same hue, at [chroma] instead. */
    fun withChroma(chroma: Double) = TonalPalette(a, b, chroma)

    /** A hue [degrees] further round the wheel. */
    fun rotated(degrees: Double, chroma: Double = this.chroma): TonalPalette {
        val turn = Math.toRadians(degrees)
        return TonalPalette(a * cos(turn) - b * sin(turn), a * sin(turn) + b * cos(turn), chroma)
    }

    companion object {
        /** The hue of [seed], at its own strength or at least [minChroma]. A grey seed stays grey. */
        fun of(seed: Color, minChroma: Double = 0.0): TonalPalette {
            val lab = seed.toLab()
            val strength = hypot(lab[1], lab[2])
            // Below this a hue is noise: raising it would invent a colour the seed never had.
            if (strength < GREY_CHROMA) return TonalPalette(0.0, 0.0, 0.0)
            return TonalPalette(lab[1] / strength, lab[2] / strength, maxOf(strength, minChroma))
        }

        fun grey(tone: Int): Color = labToColor(tone.coerceIn(0, 100).toDouble(), 0.0, 0.0) ?: Color.Gray
    }
}

/** How light [this] is, 0 to 100. */
internal fun Color.toneOf(): Double = toLab()[0]

/** WCAG contrast between two opaque colours: 1 is none, 21 is black on white, 4.5 reads as text. */
internal fun contrastRatio(one: Color, other: Color): Double {
    val first = one.linearLuminance()
    val second = other.linearLuminance()
    return (maxOf(first, second) + 0.05) / (minOf(first, second) + 0.05)
}

private const val GREY_CHROMA = 6.0
private const val GAMUT_STEPS = 14

private const val WHITE_X = 0.95047
private const val WHITE_Z = 1.08883
private const val EPSILON = 216.0 / 24389.0
private const val KAPPA = 24389.0 / 27.0

private fun linear(channel: Float): Double {
    val c = channel.toDouble()
    return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
}

private fun encoded(linear: Double): Double =
    if (linear <= 0.0031308) linear * 12.92 else 1.055 * linear.pow(1 / 2.4) - 0.055

private fun Color.linearLuminance(): Double =
    0.2126729 * linear(red) + 0.7151522 * linear(green) + 0.0721750 * linear(blue)

private fun Color.toLab(): DoubleArray {
    val r = linear(red)
    val g = linear(green)
    val b = linear(blue)
    fun f(t: Double) = if (t > EPSILON) cbrt(t) else (KAPPA * t + 16) / 116
    val x = f((0.4124564 * r + 0.3575761 * g + 0.1804375 * b) / WHITE_X)
    val y = f(0.2126729 * r + 0.7151522 * g + 0.0721750 * b)
    val z = f((0.0193339 * r + 0.1191920 * g + 0.9503041 * b) / WHITE_Z)
    return doubleArrayOf(116 * y - 16, 500 * (x - y), 200 * (y - z))
}

/** Null when no screen colour is that light and that strong at once. */
private fun labToColor(l: Double, a: Double, b: Double): Color? {
    val fy = (l + 16) / 116
    val fx = fy + a / 500
    val fz = fy - b / 200
    fun inverse(t: Double) = (t * t * t).let { if (it > EPSILON) it else (116 * t - 16) / KAPPA }
    val x = inverse(fx) * WHITE_X
    val y = if (l > KAPPA * EPSILON) fy * fy * fy else l / KAPPA
    val z = inverse(fz) * WHITE_Z
    val r = 3.2404542 * x - 1.5371385 * y - 0.4985314 * z
    val g = -0.9692660 * x + 1.8760108 * y + 0.0415560 * z
    val blue = 0.0556434 * x - 0.2040259 * y + 1.0572252 * z
    if (minOf(r, g, blue) < -SLACK || maxOf(r, g, blue) > 1 + SLACK) return null
    fun channel(v: Double) = encoded(v.coerceIn(0.0, 1.0)).toFloat().coerceIn(0f, 1f)
    return Color(channel(r), channel(g), channel(blue))
}

/** Rounding at the edges of the range; without it plain white counts as out of it. */
private const val SLACK = 0.0005
