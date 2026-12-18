package app.shift.player.data.lyrics

import android.content.Context
import app.shift.player.data.sources.SourceRegistry
import app.shift.player.data.sources.TrackLyricsSource

/**
 * The lyrics a track brings with it, asked before any lyrics service: the
 * words written into its downloaded file ([EmbeddedLyrics]), or the ones the
 * media server it plays from keeps for it ([TrackLyricsSource]).
 *
 * Timed lines win: a file's plain words give way to a server's timed ones,
 * and are kept when the server has none. Null when neither has any, and the
 * caller asks the lyrics services as before. Never throws.
 *
 * The one place the player, the lock screen and the loop mix read these, so
 * the three can't disagree about what a track already has.
 */
object OwnLyrics {

    suspend fun forTrack(context: Context, videoId: String?, localUri: String?): List<LyricLine>? {
        val embedded = localUri?.let { EmbeddedLyrics.forUri(context, it) }
        if (embedded != null && EmbeddedLyrics.isSynced(embedded)) return embedded
        return videoId?.let { fromServer(it) } ?: embedded
    }

    /** The server's lyrics for a track of an enabled media server, or null. */
    suspend fun fromServer(videoId: String): List<LyricLine>? {
        val (configId, trackId) = SourceRegistry.parseTrackKey(videoId) ?: return null
        if (SourceRegistry.config(configId)?.enabled != true) return null
        val source = SourceRegistry.instance(configId) as? TrackLyricsSource ?: return null
        return runCatching { source.lyrics(trackId) }.getOrNull()
    }
}
