package app.shift.player.data.sources.server.plex

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * The parts of Plex's JSON this app reads (asked for with
 * `Accept: application/json`), named as Plex names them. Everything is
 * optional: a field one server version leaves out must not fail the answer.
 * Shapes from Plex's developer documentation and its
 * forum guide to authenticating ("Authenticating with Plex").
 */

// ── Plex accounts: sign-in and server discovery (used by PlexAuth only) ──────

@Serializable
internal data class PxPin(
    val id: Long? = null,
    val code: String? = null,
    val authToken: String? = null,
)

@Serializable
internal data class PxAccount(
    val id: Long? = null,
    val uuid: String? = null,
    val username: String? = null,
    val title: String? = null,
)

/** One entry of the account's resource list (see PlexAuth): a server or player on the account. */
@Serializable
internal data class PxResource(
    val name: String? = null,
    val clientIdentifier: String? = null,
    /** Comma-separated roles: `server`, `player`, ... */
    val provides: String? = null,
    val accessToken: String? = null,
    val owned: Boolean = false,
    val connections: List<PxConnection> = emptyList(),
)

@Serializable
internal data class PxConnection(
    val uri: String? = null,
    val protocol: String? = null,
    val local: Boolean = false,
    val relay: Boolean = false,
)

// ── A Plex Media Server ─────────────────────────────────────────────────

@Serializable
internal data class PxEnvelope(
    @SerialName("MediaContainer") val container: PxContainer = PxContainer(),
)

@Serializable
internal data class PxContainer(
    val size: Int? = null,
    val totalSize: Int? = null,
    val machineIdentifier: String? = null,
    val friendlyName: String? = null,
    val version: String? = null,
    @SerialName("Metadata") val metadata: List<PxMetadata> = emptyList(),
    @SerialName("Directory") val directories: List<PxDirectory> = emptyList(),
)

/** A library section (`GET /library/sections`); music ones have `type == "artist"`. */
@Serializable
internal data class PxDirectory(
    val key: String? = null,
    val type: String? = null,
    val title: String? = null,
)

/** A track, album, artist or playlist. */
@Serializable
internal data class PxMetadata(
    val ratingKey: String? = null,
    val key: String? = null,
    val type: String? = null,
    val title: String? = null,
    /** On a track: the album. */
    val parentTitle: String? = null,
    val parentRatingKey: String? = null,
    /** On a track: the album artist. On an album: its artist. */
    val grandparentTitle: String? = null,
    /** On a track: its own artist, when it differs from the album artist. */
    val originalTitle: String? = null,
    val duration: Long? = null,
    val year: Int? = null,
    val thumb: String? = null,
    val parentThumb: String? = null,
    /** A playlist's cover, made of its tracks' covers. */
    val composite: String? = null,
    val playlistType: String? = null,
    val leafCount: Int? = null,
    @SerialName("Media") val media: List<PxMedia> = emptyList(),
)

@Serializable
internal data class PxMedia(
    val bitrate: Int? = null,
    val audioCodec: String? = null,
    val container: String? = null,
    @SerialName("Part") val parts: List<PxPart> = emptyList(),
)

@Serializable
internal data class PxPart(
    /** `/library/parts/<id>/<stamp>/file.flac`: the stored file. */
    val key: String? = null,
    val container: String? = null,
    @SerialName("Stream") val streams: List<PxStream> = emptyList(),
)

/** One stream of a part; `streamType == 2` is audio. */
@Serializable
internal data class PxStream(
    val streamType: Int? = null,
    val codec: String? = null,
    val bitrate: Int? = null,
    val bitDepth: Int? = null,
    val samplingRate: Int? = null,
)
