package app.shift.player.data.sources.server

/**
 * One media server's protocol: what to ask it and how to read the answer.
 *
 * Implemented once per server kind (Jellyfin, Plex). Everything that is not
 * protocol (turning tracks into songs, choosing a stream for a quality,
 * caching) lives in [MediaServerSource], so each implementation stays a thin
 * translator.
 *
 * Every suspend call runs on IO, may throw [MediaServerException], and must
 * never put the access token in a URL it returns, except [castUrl].
 */
interface MediaServerClient {

    /** The server's address as stored, without a trailing slash. */
    val baseUrl: String

    /** The headers that prove who is asking. Sent with every call and every stream. */
    val authHeaders: Map<String, String>

    /** What the server says about itself. Needs no sign-in. */
    suspend fun serverInfo(): ServerInfo

    /** Whether the stored session still works; throws [MediaServerException] when not. */
    suspend fun checkSession()

    suspend fun search(text: String, limit: Int): List<ServerTrack>

    /** One track by its id, or null when the server no longer has it. */
    suspend fun track(id: String): ServerTrack?

    /** The stored file itself, untouched. */
    fun originalStream(track: ServerTrack): ServerStreamPlan

    /** A transcode at or below [maxKbps]. */
    fun transcodedStream(track: ServerTrack, maxKbps: Int): ServerStreamPlan

    /** The original file as a download. */
    fun download(track: ServerTrack): ServerStreamPlan = originalStream(track)

    /**
     * The real picture URL for [imageKey], without credentials.
     *
     * Covers are saved on songs as a token-free `shift-art://` address and
     * turned into this only at load time; see [ServerArtwork].
     */
    fun artworkUrl(imageKey: String, maxWidth: Int): String

    /**
     * A stream URL that works without headers, for a Cast receiver.
     *
     * The only URL that carries the token. Never log it or store it.
     */
    fun castUrl(track: ServerTrack): String

    /** Ends the session on the server. Best effort. */
    suspend fun logout()
}
