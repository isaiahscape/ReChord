package app.shift.player.data.sources.server.jellyfin

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * The parts of Jellyfin's JSON this app reads, named as the server names them
 * (PascalCase). Checked against the server's OpenAPI document
 * (api.jellyfin.org, `jellyfin-openapi-stable.json`). Everything is optional:
 * a field a server version leaves out must not fail the whole answer.
 */

@Serializable
internal data class JfPublicSystemInfo(
    @SerialName("ServerName") val serverName: String? = null,
    @SerialName("Version") val version: String? = null,
    @SerialName("Id") val id: String? = null,
)

@Serializable
internal data class JfAuthenticateByName(
    @SerialName("Username") val username: String,
    @SerialName("Pw") val password: String,
)

@Serializable
internal data class JfQuickConnectSecret(@SerialName("Secret") val secret: String)

@Serializable
internal data class JfAuthenticationResult(
    @SerialName("User") val user: JfUser? = null,
    @SerialName("AccessToken") val accessToken: String? = null,
    @SerialName("ServerId") val serverId: String? = null,
)

@Serializable
internal data class JfUser(
    @SerialName("Id") val id: String? = null,
    @SerialName("Name") val name: String? = null,
    @SerialName("Policy") val policy: JfUserPolicy? = null,
)

@Serializable
internal data class JfUserPolicy(
    @SerialName("EnableContentDownloading") val enableContentDownloading: Boolean = true,
)

@Serializable
internal data class JfQuickConnectResult(
    @SerialName("Authenticated") val authenticated: Boolean = false,
    @SerialName("Secret") val secret: String? = null,
    @SerialName("Code") val code: String? = null,
)

@Serializable
internal data class JfItemsResult(
    @SerialName("Items") val items: List<JfItem> = emptyList(),
    @SerialName("TotalRecordCount") val total: Int? = null,
)

@Serializable
internal data class JfItem(
    @SerialName("Id") val id: String? = null,
    @SerialName("Name") val name: String? = null,
    @SerialName("Type") val type: String? = null,
    @SerialName("Album") val album: String? = null,
    @SerialName("AlbumId") val albumId: String? = null,
    @SerialName("AlbumArtist") val albumArtist: String? = null,
    @SerialName("Artists") val artists: List<String> = emptyList(),
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("ImageTags") val imageTags: Map<String, String> = emptyMap(),
    @SerialName("AlbumPrimaryImageTag") val albumPrimaryImageTag: String? = null,
    @SerialName("MediaSources") val mediaSources: List<JfMediaSource> = emptyList(),
    /** `Audio` on a music playlist, `Video` on a film one. */
    @SerialName("MediaType") val mediaType: String? = null,
    @SerialName("ProductionYear") val productionYear: Int? = null,
    @SerialName("ChildCount") val childCount: Int? = null,
)

@Serializable
internal data class JfMediaSource(
    @SerialName("Id") val id: String? = null,
    @SerialName("Container") val container: String? = null,
    @SerialName("Bitrate") val bitrate: Int? = null,
    @SerialName("MediaStreams") val mediaStreams: List<JfMediaStream> = emptyList(),
)

@Serializable
internal data class JfMediaStream(
    @SerialName("Type") val type: String? = null,
    @SerialName("Codec") val codec: String? = null,
    @SerialName("BitRate") val bitRate: Int? = null,
    @SerialName("SampleRate") val sampleRate: Int? = null,
    @SerialName("BitDepth") val bitDepth: Int? = null,
)

/** `GET /Audio/{itemId}/Lyrics`: the lines, each with its start in ticks when timed. */
@Serializable
internal data class JfLyricDto(
    @SerialName("Lyrics") val lyrics: List<JfLyricLine> = emptyList(),
)

@Serializable
internal data class JfLyricLine(
    @SerialName("Text") val text: String? = null,
    @SerialName("Start") val start: Long? = null,
)

/**
 * The body of `POST /Sessions/Playing`, `/Sessions/Playing/Progress` and
 * `/Sessions/Playing/Stopped` (Jellyfin's PlaybackStartInfo,
 * PlaybackProgressInfo and PlaybackStopInfo share these fields).
 */
@Serializable
internal data class JfPlaybackReport(
    @SerialName("ItemId") val itemId: String,
    @SerialName("PositionTicks") val positionTicks: Long,
    @SerialName("IsPaused") val isPaused: Boolean? = null,
    @SerialName("CanSeek") val canSeek: Boolean? = null,
    @SerialName("PlayMethod") val playMethod: String? = null,
    @SerialName("EventName") val eventName: String? = null,
)
