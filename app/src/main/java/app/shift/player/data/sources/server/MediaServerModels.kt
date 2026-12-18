package app.shift.player.data.sources.server

import app.shift.player.data.sources.BrowseNode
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
    /**
     * Every address the server can be reached at, when an account service
     * listed them (Plex). The one in use is the config's `baseUrl`; the rest
     * are tried when it stops answering. Empty for an address the user typed.
     */
    val connections: List<ServerConnection> = emptyList(),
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
    /** The server's own handle on the stored file, where it has one (Plex's part key). */
    val streamKey: String? = null,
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

/** An album, artist or playlist a listing leads to, as the server describes it. */
data class ServerFolder(
    val node: BrowseNode,
    val title: String,
    val subtitle: String?,
    /** The key [MediaServerClient.artworkUrl] takes, or null when the server has no picture. */
    val imageKey: String?,
)

/** One page of a listing: tracks, folders, and the server's count of all tracks when it gives one. */
data class ServerBrowsePage(
    val tracks: List<ServerTrack>,
    val folders: List<ServerFolder> = emptyList(),
    val total: Int? = null,
)

/** What a play report says happened. */
enum class PlayState { STARTED, PROGRESS, PAUSED, STOPPED }

/** One play report, in the words both servers are translated from. */
data class PlayReport(
    val trackId: String,
    val state: PlayState,
    val positionMs: Long,
    /** The track's length when known; Plex wants it with every report. */
    val durationMs: Long?,
    /** On [PlayState.STOPPED]: whether the track counts as listened to. */
    val finished: Boolean = false,
)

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
    /** The HTTP status the server answered with; null when it could not be reached at all. */
    val httpStatus: Int? = null,
) : Exception(message)

/** One address a server can be reached at, as its account service lists it. */
@Serializable
data class ServerConnection(
    val uri: String,
    /** On the same network as the server when it was listed. */
    val local: Boolean = false,
    /** Through the server maker's relay: slow, and tried last. */
    val relay: Boolean = false,
)
