package app.shift.player.data.sources.server

import app.shift.player.data.sources.SourceRegistry

/**
 * The stream a Cast receiver can open for a media-server track.
 *
 * A receiver cannot send the auth header the phone streams with, so it is
 * given [MediaServerClient.castUrl], the one URL that carries the token. Asked
 * by the player's Cast path for a track, downloaded or not, whose id names an
 * enabled media server; null for everything else, which keeps its usual route.
 */
object MediaServerCast {

    suspend fun urlFor(mediaId: String?): String? {
        val (configId, trackId) = mediaId?.let(SourceRegistry::parseTrackKey) ?: return null
        val source = SourceRegistry.active().firstOrNull { it.configId == configId } as? MediaServerSource ?: return null
        return source.castUrl(trackId)
    }
}
