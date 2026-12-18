package app.shift.player.data.sources.server

import app.shift.player.data.lyrics.LyricLine
import app.shift.player.data.sources.BrowseNode
import app.shift.player.data.sources.PageRequest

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

    /**
     * One page of [node]. [BrowseNode.Root] is never asked for: the caller
     * builds the front page out of the other nodes. An artist answers with its
     * songs and, on the first page, its albums as folders.
     */
    suspend fun browse(node: BrowseNode, page: PageRequest): ServerBrowsePage

    /** Tells the server what is playing. May throw; the caller swallows it. */
    suspend fun report(report: PlayReport)

    /**
     * The lyrics the server keeps for a track: timed when it has times, null
     * when it has none. Throws [MediaServerException] on failure, with
     * `notFound` for a server that has no lyrics for it.
     */
    suspend fun lyrics(trackId: String): List<LyricLine>?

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
