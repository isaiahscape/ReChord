package app.shift.player.data.sources.server

import java.util.Locale

/**
 * What a media server's stored file is, in the words
 * [StreamFormat][app.shift.player.data.sources.StreamFormat] uses: one rule for
 * Jellyfin and Plex, so an ALAC file is lossless and an AAC one lossy on both.
 */
object ServerCodecs {

    /**
     * The stored file's codec.
     *
     * The audio stream's own codec wins: an `.m4a` holds either AAC or ALAC,
     * and only the codec tells lossless from lossy. Containers may come as a
     * list (Jellyfin names MP4 `mov,mp4,m4a,3gp,3g2,mj2`); with no codec to go
     * on, any MP4 container reads as `m4a`, which is ranked as lossy rather
     * than claimed lossless.
     */
    fun codecOf(audioCodec: String?, container: String?): String? {
        audioCodec?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }?.let { codec ->
            return when (codec) {
                "mp4a" -> "aac"
                else -> codec
            }
        }
        val parts = container?.lowercase(Locale.ROOT)?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?: return null
        return when {
            parts.any { it in MP4_CONTAINERS } -> "m4a"
            else -> parts.first()
        }
    }

    private val MP4_CONTAINERS = setOf("m4a", "mp4", "m4b", "mov")

    /** The stored file's extension for a Cast URL, so the receiver is told its type. */
    fun castExtension(track: ServerTrack): String = when (track.media?.codec) {
        "flac" -> ".flac"
        "mp3" -> ".mp3"
        "wav" -> ".wav"
        "ogg", "opus", "vorbis" -> ".ogg"
        // AAC and ALAC both live in MP4; Cast reads `.m4a` as audio/mp4.
        "alac", "aac", "m4a" -> ".m4a"
        else -> ""
    }
}
