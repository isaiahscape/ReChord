package app.shift.player.data.sources.server

import app.shift.player.data.sources.StreamFormat
import kotlinx.serialization.Serializable

/**
 * The words every media server (Jellyfin, Plex) is translated into before the
 * rest of the app sees it.
 *
 * A protocol client speaks its own server's JSON and hands back these; only
 * [MediaServerSource] turns them into [app.shift.player.data.model.Song]s. That
 * split is what keeps the two servers from each growing their own copy of the
 * row-building, quality and caching rules.
 */

/** What a server says about itself before anyone has signed in. */
data class ServerInfo(
    /** The server's own stable id: Jellyfin `Id`, Plex `machineIdentifier`. */
    val id: String,
    val name: String,
    val version: String?,
)

/**
 * A signed-in account on one server, as kept in [MediaServerTokens].
 *
 * The password that produced it is never part of this and never stored.
 */
@Serializable
data class ServerSession(
    val token: String,
    val userId: String,
    val userName: String,
    val serverId: String,
    /** Whether the server lets this account download files. */
    val allowDownloads: Boolean = true,
    /**
     * The device id this session was opened with. Servers keep one session per
     * device id, so each signed-in account gets its own rather than replacing
     * another account's on the same phone.
     */
    val deviceId: String = "",
)

/** One audio track, as the server describes it. */
data class ServerTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String?,
    val albumId: String?,
    val durationMs: Long?,
    /** The key [MediaServerClient.artworkUrl] takes, or null when the server has no picture. */
    val imageKey: String?,
    val media: ServerMedia?,
)

/** The stored file behind a track, when the server says. */
data class ServerMedia(
    /** The file's own container or codec, lowercased: `flac`, `mp3`, `m4a`. */
    val codec: String?,
    val kbps: Int?,
    val sampleRateHz: Int?,
    val bitDepth: Int?,
) {
    val format: StreamFormat
        get() = StreamFormat(codec = codec, kbps = kbps, sampleRateHz = sampleRateHz, bitDepth = bitDepth)
}

/** A URL to open and how to open it, as one server decided. */
data class ServerStreamPlan(
    val url: String,
    val format: StreamFormat,
    val headers: Map<String, String>,
)

/** One page of a server's search answer. */
data class ServerPage(val tracks: List<ServerTrack>, val total: Int?)

/**
 * A server refused or failed a call.
 *
 * [rejected] is the line the sources screen cares about: a refused token needs
 * a new sign-in, a server that is down does not.
 */
class MediaServerException(
    message: String,
    val rejected: Boolean = false,
    /** The server answered that the item does not exist. */
    val notFound: Boolean = false,
) : Exception(message)
