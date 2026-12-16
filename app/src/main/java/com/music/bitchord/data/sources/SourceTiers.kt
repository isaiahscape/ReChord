package com.music.bitchord.data.sources

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

/**
 * The quality vocabulary catalogue rows are tagged with, and the checks a
 * stream URL has to pass before the player is handed it.
 */
internal object SourceTiers {

    const val LOSSLESS = "LOSSLESS"
    const val HIGH = "HIGH"
    const val LOW = "LOW"

    /**
     * A row holding the immersive mix. Not a rung of the ladder above: which
     * mix a row is and how good its encoding is are separate questions.
     */
    const val DOLBY = "DOLBY"

    /** The highest cap, in kbps, still answered by the [LOW] tier. */
    const val LOW_CEILING_KBPS = 128

    /**
     * The tier a catalogue's own quality label names, or null when it names
     * none. Lossless is tested first, because a label such as "FLAC 1411kbps
     * high" carries hints for more than one tier.
     */
    fun qualityTier(label: String): String? {
        val text = label.uppercase(Locale.ROOT)
        return when {
            text.isBlank() -> null
            LOSSLESS_HINTS.any { it in text } -> LOSSLESS
            LOW_HINTS.any { it in text } -> LOW
            HIGH_HINTS.any { it in text } -> HIGH
            else -> null
        }
    }

    /**
     * Whether a stream URL is one no server could answer, decided without
     * asking one: OkHttp's own parser refuses it, or it carries a second copy
     * of its own origin, which is what joining a URL to the wrong base
     * produces. A URL that passes a *different* origin to a proxy is fine.
     *
     * Restricting streams to http(s) is deliberate too: a source cannot hand
     * the player a `file://` path and have it read local storage.
     */
    fun malformed(url: String): Boolean {
        if (url.toHttpUrlOrNull() == null) return true
        val schemeEnd = url.indexOf("://")
        if (schemeEnd < 0) return false
        val originEnd = url.indexOf('/', schemeEnd + 3)
        if (originEnd < 0) return false
        return url.indexOf(url.substring(0, originEnd), originEnd) >= 0
    }

    /**
     * Whether [format] is an immersive rendition this device or this listener
     * cannot use. Refusing it here lets another source be heard, where the
     * player would skip the track without an error.
     */
    fun unplayable(format: StreamFormat, atmosAllowed: Boolean): Boolean =
        format.isDolbyAtmos && !atmosAllowed

    private val LOSSLESS_HINTS =
        listOf("LOSSLESS", "FLAC", "ALAC", "HI-RES", "HI_RES", "HIRES", "24-BIT", "16-BIT", "WAV")
    private val LOW_HINTS = listOf("LOW", "128", "96KBPS", "64")
    private val HIGH_HINTS = listOf("HIGH", "320", "MP3", "AAC", "M4A", "OPUS", "OGG")
}
