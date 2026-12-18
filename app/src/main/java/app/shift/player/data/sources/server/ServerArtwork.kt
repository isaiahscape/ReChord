package app.shift.player.data.sources.server

import app.shift.player.data.sources.SourceRegistry
import coil3.intercept.Interceptor
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageResult
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Covers from a media server, saved without credentials.
 *
 * A song's [thumbnailUrl][app.shift.player.data.model.Song.thumbnailUrl] is
 * kept in history, playlists and backups, and is shared in Listen Together. A
 * server cover URL can need the access token, so what is saved is
 * `shift-art://server?s=<configId>&k=<imageKey>`, and [Auth] turns it into the
 * real address, with the auth headers, only when Coil loads it.
 */
object ServerArtwork {

    const val SCHEME = "shift-art"
    private const val PREFIX = "$SCHEME://server?"

    /** Covers are asked for at this width; rows, sleeve and widget all scale down from it. */
    const val WIDTH = 1000

    fun uri(configId: String, imageKey: String): String =
        PREFIX + "s=" + encode(configId) + "&k=" + encode(imageKey)

    fun isServerArt(url: String?): Boolean = url?.startsWith(PREFIX) == true

    /** The `(configId, imageKey)` in a [uri], or null for any other address. */
    fun parse(url: String): Pair<String, String>? {
        if (!url.startsWith(PREFIX)) return null
        val params = url.removePrefix(PREFIX).split('&').mapNotNull { part ->
            val eq = part.indexOf('=')
            if (eq <= 0) null else part.substring(0, eq) to decode(part.substring(eq + 1))
        }.toMap()
        val configId = params["s"]?.takeIf { it.isNotBlank() } ?: return null
        val key = params["k"]?.takeIf { it.isNotBlank() } ?: return null
        return configId to key
    }

    /** The real address and headers for [url], or null when its server is gone. */
    fun resolve(url: String): Pair<String, Map<String, String>>? {
        val (configId, key) = parse(url) ?: return null
        val source = SourceRegistry.instance(configId) as? MediaServerSource ?: return null
        return source.artwork(key, WIDTH)
    }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
    private fun decode(value: String) = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    /**
     * Coil interceptor: swaps a `shift-art://` cover for its real address with
     * the server's headers. Every other request passes through untouched.
     * Registered next to [WebDavCoilAuth][app.shift.player.data.webdav.WebDavCoilAuth].
     */
    class Auth : Interceptor {
        override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
            val request = chain.request
            val data = request.data.toString()
            if (!isServerArt(data)) return chain.proceed()
            val (url, headers) = resolve(data) ?: return chain.proceed()
            val merged = NetworkHeaders.Builder(request.httpHeaders)
                .apply { headers.forEach { (k, v) -> set(k, v) } }
                .build()
            return chain.withRequest(
                request.newBuilder()
                    .data(url)
                    // Cached under the saved address, so a cover stays cached
                    // across sign-ins that change the token.
                    .memoryCacheKey(data)
                    .diskCacheKey(data)
                    .httpHeaders(merged)
                    .build(),
            ).proceed()
        }
    }
}
