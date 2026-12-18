package app.shift.player.data.sources.server.plex

import app.shift.player.data.lyrics.LyricLine
import app.shift.player.data.sources.BrowseNode
import app.shift.player.data.sources.PageRequest
import app.shift.player.data.sources.StreamFormat
import app.shift.player.data.sources.server.MediaServerClient
import app.shift.player.data.sources.server.MediaServerException
import app.shift.player.data.sources.server.MediaServerHttp
import app.shift.player.data.sources.server.PlayReport
import app.shift.player.data.sources.server.PlayState
import app.shift.player.data.sources.server.ServerBrowsePage
import app.shift.player.data.sources.server.ServerCodecs
import app.shift.player.data.sources.server.ServerFolder
import app.shift.player.data.sources.server.ServerInfo
import app.shift.player.data.sources.server.ServerMedia
import app.shift.player.data.sources.server.ServerSession
import app.shift.player.data.sources.server.ServerStreamPlan
import app.shift.player.data.sources.server.ServerTrack
import kotlinx.serialization.KSerializer

/**
 * One Plex Media Server, reached with a server token.
 *
 * Endpoints, from Plex's developer documentation: `GET /identity`,
 * `GET /library/sections`, `GET /library/sections/{key}/all?type=8|9|10`
 * (artists, albums, tracks), `GET /library/sections/{key}/search?type=10`,
 * `GET /library/metadata/{id}` with `/children` and `/allLeaves`,
 * `GET /playlists?playlistType=audio`, `GET /playlists/{id}/items`, the stored
 * file at its part key (`/library/parts/…/file.flac`),
 * `GET /photo/:/transcode` for covers, `GET /:/timeline` and `GET /:/scrobble`
 * for play reports. Pages are asked for with the `X-Plex-Container-Start` and
 * `X-Plex-Container-Size` headers.
 *
 * The token travels in the `X-Plex-Token` header, never in a URL, except
 * [castUrl]. A server found through a Plex account keeps the list of its addresses
 * in its [ServerSession]; when the one in use stops answering, the next that
 * does is used instead (see [PlexConnections]).
 *
 * Not done, as nothing confirms how on a real server yet: transcoding (every
 * request plays the stored file, its format stated honestly) and lyrics
 * (the usual lyrics services are asked instead).
 */
class PlexClient(
    baseUrl: String,
    private val session: ServerSession,
    private val appVersion: String,
    /** Whether Plex's relay may be used when nothing direct answers. */
    private val allowRelay: Boolean,
) : MediaServerClient {

    @Volatile
    private var base: String = MediaServerHttp.normalizeBase(baseUrl).let { stored ->
        // A relay saved while it was allowed is not used once it isn't: start
        // from the best other address, and let the first call find one that answers.
        if (!allowRelay && PlexConnections.isRelay(session.connections, stored)) {
            PlexConnections.order(session.connections, allowRelay = false).firstOrNull()?.uri ?: stored
        } else {
            stored
        }
    }

    /** Until when another address is not looked for, after a look found none. */
    @Volatile
    private var noOtherUntilMs = 0L

    override val baseUrl: String get() = base

    override val authHeaders: Map<String, String> =
        headers(session.deviceId, appVersion, session.token.ifBlank { null })

    /** Keys of the server's music libraries, read once per source. */
    @Volatile
    private var musicSections: List<String>? = null

    override suspend fun serverInfo(): ServerInfo {
        val root = get("", emptyMap(), PxEnvelope.serializer()).container
        val id = root.machineIdentifier?.takeIf { it.isNotBlank() } ?: identity(base, authHeaders, quick = false)
        return ServerInfo(id = id, name = root.friendlyName?.ifBlank { null } ?: base, version = root.version)
    }

    override suspend fun checkSession() {
        get("library/sections", emptyMap(), PxEnvelope.serializer())
    }

    private suspend fun sections(): List<String> = musicSections ?: get("library/sections", emptyMap(), PxEnvelope.serializer())
        .container.directories
        .filter { it.type == "artist" }
        .mapNotNull { it.key?.takeIf(String::isNotBlank) }
        // An empty answer is not kept: a library added later should show up.
        .also { if (it.isNotEmpty()) musicSections = it }

    override suspend fun search(text: String, limit: Int): List<ServerTrack> =
        sections().flatMap { key ->
            get(
                "library/sections/$key/search",
                mapOf("type" to TYPE_TRACK, "query" to text),
                PxEnvelope.serializer(),
                extraHeaders = mapOf("X-Plex-Container-Start" to "0", "X-Plex-Container-Size" to limit.coerceIn(1, MAX_PAGE).toString()),
            ).container.metadata.mapNotNull(::trackOf)
        }.take(limit)

    override suspend fun track(id: String): ServerTrack? =
        get("library/metadata/$id", emptyMap(), PxEnvelope.serializer()).container.metadata.firstOrNull()?.let(::trackOf)

    override suspend fun browse(node: BrowseNode, page: PageRequest): ServerBrowsePage = when (node) {
        BrowseNode.Root, BrowseNode.AllSongs -> acrossSections(TYPE_TRACK, page).let { (items, total) ->
            ServerBrowsePage(items.mapNotNull(::trackOf), emptyList(), total)
        }
        BrowseNode.Albums -> acrossSections(TYPE_ALBUM, page).let { (items, total) ->
            ServerBrowsePage(emptyList(), items.mapNotNull(::folderOf), total)
        }
        BrowseNode.Artists -> acrossSections(TYPE_ARTIST, page).let { (items, total) ->
            ServerBrowsePage(emptyList(), items.mapNotNull(::folderOf), total)
        }
        BrowseNode.Playlists -> paged("playlists", mapOf("playlistType" to "audio"), page).let { c ->
            ServerBrowsePage(emptyList(), c.metadata.mapNotNull(::folderOf), c.totalSize ?: c.size)
        }
        is BrowseNode.Album -> paged("library/metadata/${node.id}/children", emptyMap(), page).let { c ->
            ServerBrowsePage(c.metadata.mapNotNull(::trackOf), emptyList(), c.totalSize ?: c.size)
        }
        is BrowseNode.Playlist -> paged("playlists/${node.id}/items", emptyMap(), page).let { c ->
            ServerBrowsePage(c.metadata.mapNotNull(::trackOf), emptyList(), c.totalSize ?: c.size)
        }
        is BrowseNode.Artist -> {
            val songs = paged("library/metadata/${node.id}/allLeaves", emptyMap(), page)
            // The albums only with the first page: later pages are more songs.
            val albums = if (page.start > 0) emptyList() else
                get("library/metadata/${node.id}/children", emptyMap(), PxEnvelope.serializer())
                    .container.metadata.mapNotNull(::folderOf)
            ServerBrowsePage(songs.metadata.mapNotNull(::trackOf), albums, songs.totalSize ?: songs.size)
        }
    }

    /**
     * One page of every music library's items of [type], as if they were one
     * list: libraries in the server's order, each counted by its `totalSize`.
     * Returns the page and the count across all of them.
     */
    private suspend fun acrossSections(type: String, page: PageRequest): Pair<List<PxMetadata>, Int?> {
        var skip = page.start.coerceAtLeast(0)
        var need = page.size.coerceIn(1, MAX_PAGE)
        var total = 0
        val out = mutableListOf<PxMetadata>()
        for (key in sections()) {
            // A library already passed, or one after the page is full, is
            // asked for nothing but its count.
            val container = paged(
                "library/sections/$key/all",
                mapOf("type" to type, "sort" to "titleSort"),
                PageRequest(skip, need),
                allowEmpty = true,
            )
            val count = container.totalSize ?: container.size ?: container.metadata.size
            total += count
            if (skip >= count) {
                skip -= count
            } else {
                out += container.metadata.take(need)
                need -= container.metadata.size.coerceAtMost(need)
                skip = 0
            }
        }
        return out to total
    }

    private suspend fun paged(path: String, query: Map<String, String>, page: PageRequest, allowEmpty: Boolean = false): PxContainer {
        val size = if (allowEmpty) page.size.coerceIn(0, MAX_PAGE) else page.size.coerceIn(1, MAX_PAGE)
        return get(
            path,
            query,
            PxEnvelope.serializer(),
            extraHeaders = mapOf(
                "X-Plex-Container-Start" to page.start.coerceAtLeast(0).toString(),
                "X-Plex-Container-Size" to size.toString(),
            ),
        ).container
    }

    /**
     * `GET /:/timeline` for every state change and every progress tick, and
     * `GET /:/scrobble` when a stopped track counts as listened to; Plex marks
     * it played on the scrobble.
     */
    override suspend fun report(report: PlayReport) {
        val state = when (report.state) {
            PlayState.PAUSED -> "paused"
            PlayState.STOPPED -> "stopped"
            PlayState.STARTED, PlayState.PROGRESS -> "playing"
        }
        send(
            ":/timeline",
            mapOf(
                "ratingKey" to report.trackId,
                "key" to "/library/metadata/${report.trackId}",
                "state" to state,
                "time" to report.positionMs.coerceAtLeast(0L).toString(),
                "duration" to report.durationMs?.toString(),
            ),
        )
        if (report.state == PlayState.STOPPED && report.finished) {
            send(":/scrobble", mapOf("key" to report.trackId, "identifier" to LIBRARY_IDENTIFIER))
        }
    }

    /** Not confirmed on a real server yet; the lyrics services are asked instead. */
    override suspend fun lyrics(trackId: String): List<LyricLine>? = null

    override fun originalStream(track: ServerTrack): ServerStreamPlan = ServerStreamPlan(
        url = partUrl(track, mapOf()),
        format = track.media?.format ?: StreamFormat(),
        headers = authHeaders,
    )

    /**
     * The stored file: Plex's audio transcoder is not confirmed on a real
     * server yet, so a cap is not applied. The format says what the file is,
     * so the player and Stats for nerds show the truth.
     */
    override fun transcodedStream(track: ServerTrack, maxKbps: Int): ServerStreamPlan = originalStream(track)

    override fun download(track: ServerTrack): ServerStreamPlan =
        originalStream(track).copy(url = partUrl(track, mapOf("download" to "1")))

    override fun artworkUrl(imageKey: String, maxWidth: Int): String =
        MediaServerHttp.url(
            base,
            "photo/:/transcode",
            mapOf(
                "url" to imageKey,
                "width" to maxWidth.toString(),
                "height" to maxWidth.toString(),
                "minSize" to "1",
                "upscale" to "1",
            ),
        ).toString()

    override fun castUrl(track: ServerTrack): String =
        partUrl(track, mapOf("X-Plex-Token" to session.token.ifBlank { null }))

    /** A server token can't be ended from here; removing the server forgets it. */
    override suspend fun logout() = Unit

    private fun partUrl(track: ServerTrack, query: Map<String, String?>): String {
        val key = track.streamKey?.substringBefore('?')?.takeIf { it.startsWith("/") } ?: return ""
        return MediaServerHttp.url(base, key, query).toString()
    }

    /** A call whose answer is not read: a play report. */
    private suspend fun send(path: String, query: Map<String, String?>) {
        reconnecting { MediaServerHttp.get(MediaServerHttp.url(base, path, query), authHeaders) }
    }

    private suspend fun <T> get(
        path: String,
        query: Map<String, String?>,
        serializer: KSerializer<T>,
        extraHeaders: Map<String, String> = emptyMap(),
    ): T {
        val body = reconnecting { MediaServerHttp.get(MediaServerHttp.url(base, path, query), authHeaders + extraHeaders) }
        return try {
            MediaServerHttp.json.decodeFromString(serializer, body)
        } catch (e: Exception) {
            throw MediaServerException("The server's answer could not be read")
        }
    }

    /**
     * [block] against the address in use; when it doesn't answer and the
     * server has other addresses, against the first of those that does.
     */
    private suspend fun <T> reconnecting(block: suspend () -> T): T = try {
        block()
    } catch (e: MediaServerException) {
        // Only when the address itself didn't answer: a server that answered
        // with an error would answer the same at any address.
        if (e.httpStatus != null || session.connections.size < 2 || System.currentTimeMillis() < noOtherUntilMs) throw e
        val next = PlexConnections.choose(session.connections, allowRelay, session.serverId, authHeaders)
            ?.uri?.let(MediaServerHttp::normalizeBase)
        if (next == null || next == base) {
            noOtherUntilMs = System.currentTimeMillis() + NO_OTHER_BACKOFF_MS
            throw e
        }
        base = next
        block()
    }

    internal companion object {
        const val PRODUCT = "Shift"
        const val TYPE_ARTIST = "8"
        const val TYPE_ALBUM = "9"
        const val TYPE_TRACK = "10"
        const val MAX_PAGE = 500
        const val LIBRARY_IDENTIFIER = "com.plexapp.plugins.library"
        const val NO_OTHER_BACKOFF_MS = 30_000L

        /** The headers every Plex call carries; [token] is left out when there is none. */
        fun headers(clientId: String, appVersion: String, token: String?): Map<String, String> = buildMap {
            put("X-Plex-Product", PRODUCT)
            put("X-Plex-Version", appVersion)
            put("X-Plex-Client-Identifier", clientId)
            put("X-Plex-Platform", "Android")
            put("X-Plex-Device", deviceName())
            put("X-Plex-Device-Name", deviceName())
            if (!token.isNullOrBlank()) put("X-Plex-Token", token)
        }

        /** The `machineIdentifier` the server at [base] answers with. Needs no token. */
        suspend fun identity(base: String, headers: Map<String, String>, quick: Boolean): String {
            val body = MediaServerHttp.get(MediaServerHttp.url(MediaServerHttp.normalizeBase(base), "identity"), headers, quick)
            val id = try {
                MediaServerHttp.json.decodeFromString(PxEnvelope.serializer(), body).container.machineIdentifier
            } catch (e: Exception) {
                null
            }
            return id?.takeIf { it.isNotBlank() } ?: throw MediaServerException("That address is not a Plex server")
        }

        /** A Plex track as a [ServerTrack], or null when it is not one. */
        fun trackOf(item: PxMetadata): ServerTrack? {
            val id = item.ratingKey?.takeIf { it.isNotBlank() } ?: return null
            if (item.type != null && item.type != "track") return null
            val media = item.media.firstOrNull()
            val part = media?.parts?.firstOrNull()
            val audio = part?.streams?.firstOrNull { it.streamType == 2 }
            return ServerTrack(
                id = id,
                title = item.title.orEmpty(),
                artist = item.originalTitle?.ifBlank { null } ?: item.grandparentTitle.orEmpty(),
                album = item.parentTitle,
                albumId = item.parentRatingKey,
                durationMs = item.duration,
                imageKey = item.thumb?.ifBlank { null } ?: item.parentThumb?.ifBlank { null },
                media = media?.let {
                    ServerMedia(
                        // The same ALAC / AAC rule as Jellyfin: the codec decides, not the box.
                        codec = ServerCodecs.codecOf(audio?.codec ?: it.audioCodec, part?.container ?: it.container),
                        kbps = (audio?.bitrate ?: it.bitrate)?.takeIf { k -> k > 0 },
                        sampleRateHz = audio?.samplingRate,
                        bitDepth = audio?.bitDepth,
                    )
                },
                streamKey = part?.key,
            )
        }

        /** An album, artist or music playlist as a [ServerFolder], or null for anything else. */
        fun folderOf(item: PxMetadata): ServerFolder? {
            val id = item.ratingKey?.takeIf { it.isNotBlank() } ?: return null
            val title = item.title?.takeIf { it.isNotBlank() } ?: return null
            return when (item.type) {
                "album" -> ServerFolder(
                    node = BrowseNode.Album(id),
                    title = title,
                    subtitle = listOfNotNull(item.parentTitle?.ifBlank { null }, item.year?.toString())
                        .joinToString(" • ").ifBlank { null },
                    imageKey = item.thumb?.ifBlank { null },
                )
                "artist" -> ServerFolder(BrowseNode.Artist(id), title, null, item.thumb?.ifBlank { null })
                "playlist" -> if (item.playlistType == null || item.playlistType == "audio") {
                    ServerFolder(BrowseNode.Playlist(id), title, null, item.composite?.ifBlank { null } ?: item.thumb?.ifBlank { null })
                } else null
                else -> null
            }
        }

        private fun deviceName(): String =
            runCatching { android.os.Build.MODEL }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Android"
    }
}
