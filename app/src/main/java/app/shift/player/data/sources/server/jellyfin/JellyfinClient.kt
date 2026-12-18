package app.shift.player.data.sources.server.jellyfin

import app.shift.player.data.sources.StreamFormat
import app.shift.player.data.sources.server.MediaServerClient
import app.shift.player.data.sources.server.MediaServerException
import app.shift.player.data.sources.server.MediaServerHttp
import app.shift.player.data.sources.server.ServerInfo
import app.shift.player.data.sources.server.ServerMedia
import app.shift.player.data.sources.server.ServerSession
import app.shift.player.data.sources.server.ServerStreamPlan
import app.shift.player.data.sources.server.ServerTrack
import kotlinx.serialization.KSerializer
import java.util.Locale

/**
 * One signed-in account on a Jellyfin server.
 *
 * Endpoints, from Jellyfin's OpenAPI document:
 * `GET /Users/Me`, `GET /Items` (search, lookup by `ids`),
 * `GET /Audio/{itemId}/stream?static=true` (the stored file),
 * `GET /Audio/{itemId}/universal` (transcode), `GET /Items/{itemId}/Images/Primary`,
 * `POST /Sessions/Logout`. Sign-in is [JellyfinAuth]'s.
 *
 * The token travels in the `Authorization` header, never in a URL, except
 * [castUrl], which a Cast receiver needs and which is never logged or saved.
 */
class JellyfinClient(
    baseUrl: String,
    private val session: ServerSession,
    private val appVersion: String,
) : MediaServerClient {

    override val baseUrl: String = MediaServerHttp.normalizeBase(baseUrl)

    override val authHeaders: Map<String, String> =
        mapOf("Authorization" to JellyfinAuth.header(session.deviceId, appVersion, session.token))

    override suspend fun serverInfo(): ServerInfo = JellyfinAuth.serverInfo(baseUrl, session.deviceId, appVersion)

    override suspend fun checkSession() {
        get("Users/Me", emptyMap(), JfUser.serializer())
    }

    override suspend fun search(text: String, limit: Int): List<ServerTrack> =
        get(
            "Items",
            mapOf(
                "userId" to session.userId,
                "searchTerm" to text,
                "includeItemTypes" to "Audio",
                "recursive" to "true",
                "limit" to limit.toString(),
                "fields" to TRACK_FIELDS,
                "enableTotalRecordCount" to "false",
            ),
            JfItemsResult.serializer(),
        ).items.mapNotNull(::trackOf)

    override suspend fun track(id: String): ServerTrack? =
        get(
            "Items",
            mapOf("userId" to session.userId, "ids" to id, "fields" to TRACK_FIELDS),
            JfItemsResult.serializer(),
        ).items.firstOrNull()?.let(::trackOf)

    override fun originalStream(track: ServerTrack): ServerStreamPlan = ServerStreamPlan(
        url = originalUrl(track, withToken = false),
        format = track.media?.format ?: StreamFormat(),
        headers = authHeaders,
    )

    override fun transcodedStream(track: ServerTrack, maxKbps: Int): ServerStreamPlan {
        val kbps = maxKbps.coerceIn(MIN_KBPS, MAX_TRANSCODE_KBPS)
        val url = MediaServerHttp.url(
            baseUrl,
            "Audio/${track.id}/universal",
            mapOf(
                "userId" to session.userId,
                "deviceId" to session.deviceId,
                "maxStreamingBitrate" to (kbps * 1000).toString(),
                "audioBitRate" to (kbps * 1000).toString(),
                // The stored file is sent as it is only when it already is an
                // mp3 within the cap; anything else is transcoded to one.
                "container" to "mp3",
                "transcodingContainer" to "mp3",
                "transcodingProtocol" to "http",
                "audioCodec" to "mp3",
                "enableRedirection" to "false",
            ),
        ).toString()
        return ServerStreamPlan(url, StreamFormat(codec = "mp3", kbps = kbps), authHeaders)
    }

    override fun artworkUrl(imageKey: String, maxWidth: Int): String =
        MediaServerHttp.url(
            baseUrl,
            "Items/$imageKey/Images/Primary",
            mapOf("maxWidth" to maxWidth.toString(), "quality" to "90"),
        ).toString()

    /**
     * The stored file with the token in the query, for a receiver that cannot
     * send headers. Named with its extension (`stream.flac`), which Jellyfin
     * accepts for a static stream, so the receiver is told the right type.
     */
    override fun castUrl(track: ServerTrack): String = originalUrl(track, withToken = true)

    override suspend fun logout() {
        runCatching { MediaServerHttp.post(MediaServerHttp.url(baseUrl, "Sessions/Logout"), authHeaders) }
    }

    private fun originalUrl(track: ServerTrack, withToken: Boolean): String =
        MediaServerHttp.url(
            baseUrl,
            if (withToken) "Audio/${track.id}/stream${castExtension(track)}" else "Audio/${track.id}/stream",
            mapOf(
                "static" to "true",
                "deviceId" to session.deviceId,
                "api_key" to session.token.takeIf { withToken },
            ),
        ).toString()

    private suspend fun <T> get(path: String, query: Map<String, String?>, serializer: KSerializer<T>): T {
        val body = MediaServerHttp.get(MediaServerHttp.url(baseUrl, path, query), authHeaders)
        return try {
            MediaServerHttp.json.decodeFromString(serializer, body)
        } catch (e: Exception) {
            throw MediaServerException("The server's answer could not be read")
        }
    }

    internal companion object {
        const val TRACK_FIELDS = "MediaSources"
        const val MIN_KBPS = 64
        const val MAX_TRANSCODE_KBPS = 320

        /** A Jellyfin audio item as a [ServerTrack], or null when it is not one. */
        fun trackOf(item: JfItem): ServerTrack? {
            val id = item.id?.takeIf { it.isNotBlank() } ?: return null
            if (item.type != null && item.type != "Audio") return null
            val source = item.mediaSources.firstOrNull()
            val audio = source?.mediaStreams?.firstOrNull { it.type == "Audio" }
            val codec = codecOf(audio?.codec, source?.container)
            val bitrate = audio?.bitRate ?: source?.bitrate
            return ServerTrack(
                id = id,
                title = item.name.orEmpty(),
                artist = item.artists.filter { it.isNotBlank() }.joinToString(", ")
                    .ifBlank { item.albumArtist.orEmpty() },
                album = item.album,
                albumId = item.albumId,
                durationMs = item.runTimeTicks?.let { it / TICKS_PER_MS },
                imageKey = when {
                    item.imageTags.containsKey("Primary") -> id
                    item.albumId != null && item.albumPrimaryImageTag != null -> item.albumId
                    else -> null
                },
                media = source?.let {
                    ServerMedia(
                        codec = codec,
                        kbps = bitrate?.let { b -> (b / 1000).takeIf { k -> k > 0 } },
                        sampleRateHz = audio?.sampleRate,
                        bitDepth = audio?.bitDepth,
                    )
                },
            )
        }

        /**
         * The stored file's codec, as [StreamFormat] names it.
         *
         * The audio stream's own codec wins: an `.m4a` holds either AAC or
         * ALAC, and only the codec tells lossless from lossy. Jellyfin names
         * MP4 containers as a list (`mov,mp4,m4a,3gp,3g2,mj2`); with no codec
         * to go on, that reads as `m4a`, which is ranked as lossy rather than
         * claimed lossless.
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

        /** Jellyfin counts time in 100 ns ticks. */
        const val TICKS_PER_MS = 10_000L
    }
}
