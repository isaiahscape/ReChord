package app.shift.player.data.sources.server

import app.shift.player.data.TrackLog
import app.shift.player.data.model.Song
import app.shift.player.data.lyrics.LyricLine
import app.shift.player.data.sources.BrowseFolder
import app.shift.player.data.sources.BrowseNode
import app.shift.player.data.sources.BrowsePage
import app.shift.player.data.sources.BrowsableSource
import app.shift.player.data.sources.MusicSource
import app.shift.player.data.sources.PageRequest
import app.shift.player.data.sources.PlayReportingSource
import app.shift.player.data.sources.TrackLyricsSource
import app.shift.player.data.sources.SourceConfig
import app.shift.player.data.sources.SourceHealth
import app.shift.player.data.sources.SourceKind
import app.shift.player.data.sources.SourceRegistry
import app.shift.player.data.sources.SourceStream
import app.shift.player.data.sources.SourceTiers
import app.shift.player.data.sources.StreamRequest
import app.shift.player.data.sources.TrackSearchQuery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Collections
import java.util.Locale

/**
 * A [MusicSource] backed by one signed-in account on a Jellyfin or Plex server.
 *
 * The one place that turns a server's tracks into [Song]s and picks which
 * stream to open for a [StreamRequest]. The protocol itself is [client]'s; this
 * class never builds a server URL.
 */
class MediaServerSource(
    override val config: SourceConfig,
    private val client: MediaServerClient,
) : MusicSource, BrowsableSource, PlayReportingSource, TrackLyricsSource, SourceRegistry.ConfigBacked {

    override val configId: String get() = config.id
    override val kind: SourceKind get() = config.kind
    override val displayName: String get() = config.displayName

    /**
     * Tracks this source recently handed out, by id, so playing one needs no
     * second lookup. Bounded; a miss costs one request, not a track.
     */
    private val rows = Collections.synchronizedMap(
        object : LinkedHashMap<String, ServerTrack>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<String, ServerTrack>) = size > MAX_ROWS
        },
    )

    /**
     * Until when this server is skipped after it could not be reached.
     *
     * A LAN address away from home costs a full connect timeout per request,
     * and a cross-source match makes several in a row; without this, one
     * unreachable server would hold every search and fallback for tens of
     * seconds. A refusal or an unknown item is an answer, not an outage, and
     * does not start it. [health] ignores it, so the sources screen always
     * asks for real.
     */
    @Volatile
    private var downUntilMs = 0L

    private val isDown: Boolean get() = System.currentTimeMillis() < downUntilMs

    /** [block] against the server, noting whether it could be reached. */
    private suspend fun <T> reach(block: suspend () -> T): T = try {
        block().also { downUntilMs = 0L }
    } catch (e: MediaServerException) {
        if (!e.rejected && !e.notFound) downUntilMs = System.currentTimeMillis() + DOWN_BACKOFF_MS
        throw e
    }

    override suspend fun health(): SourceHealth = withContext(Dispatchers.IO) {
        try {
            reach { client.checkSession() }
            SourceHealth.Ok(config.userName)
        } catch (e: CancellationException) {
            throw e
        } catch (e: MediaServerException) {
            if (e.rejected) SourceHealth.Rejected(e.message.orEmpty()) else SourceHealth.Unreachable(e.message.orEmpty())
        } catch (e: Exception) {
            SourceHealth.Unreachable(e.message ?: e.javaClass.simpleName)
        }
    }

    /** What the user typed in Search: a failure is an empty answer from this server, not an error. */
    override suspend fun search(query: String, limit: Int, request: StreamRequest?): List<Song> =
        try {
            searchOrThrow(query, limit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TrackLog.w(TAG, "${config.displayName}: search failed (${e.javaClass.simpleName})")
            emptyList()
        }

    /**
     * A search on behalf of a track: a failure is thrown, so the resolver stops
     * asking this server for the rest of its queries instead of trying each.
     */
    override suspend fun searchForMatch(query: TrackSearchQuery, limit: Int, request: StreamRequest): List<Song> =
        searchOrThrow(query.text, limit)

    private suspend fun searchOrThrow(query: String, limit: Int): List<Song> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        if (isDown) throw MediaServerException("Server not reachable")
        reach { client.search(query.trim(), limit) }.asSequence()
            .filter { it.id.isNotBlank() && it.title.isNotBlank() }
            .take(limit)
            .map { remember(it); songOf(it) }
            .toList()
    }

    override suspend fun stream(trackId: String, request: StreamRequest): SourceStream? =
        withContext(Dispatchers.IO) {
            val track = rows[trackId] ?: try {
                if (isDown) throw MediaServerException("Server not reachable")
                reach { client.track(trackId) }?.also(::remember)
            } catch (e: MediaServerException) {
                // A server that answers "no such item" has nothing to stream;
                // anything else is a failure the resolver steps over.
                if (e.notFound) return@withContext null
                throw e
            } ?: return@withContext null
            val plan = planFor(track, request)
            if (SourceTiers.malformed(plan.url)) return@withContext null
            SourceStream(
                url = plan.url,
                format = plan.format,
                headers = plan.headers,
                durationSec = track.durationMs?.let { (it / 1000).toInt() },
            )
        }

    /**
     * Which stream answers [request]: the stored file whenever it already fits,
     * a transcode only when it does not.
     *
     * - Lossless: always the stored file, so a FLAC reaches the DAC bit for bit.
     *   A lossy original is still the best the server has.
     * - Capped: the stored file when it is lossy and within the cap, else a
     *   transcode at the cap.
     * - Best: the stored file when it is lossy, a 320 kbps transcode when it is
     *   lossless (Best is what a metered-but-uncapped connection asks for).
     */
    internal fun planFor(track: ServerTrack, request: StreamRequest): ServerStreamPlan {
        val format = track.media?.format
        val lossless = format?.isLossless == true
        return when (request) {
            StreamRequest.Lossless -> client.originalStream(track)
            StreamRequest.Best -> if (lossless) client.transcodedStream(track, BEST_KBPS) else client.originalStream(track)
            is StreamRequest.Capped -> {
                val kbps = format?.kbps
                if (!lossless && kbps != null && kbps <= request.maxKbps) {
                    client.originalStream(track)
                } else {
                    client.transcodedStream(track, request.maxKbps)
                }
            }
        }
    }

    override suspend fun browse(node: BrowseNode, page: PageRequest): BrowsePage = withContext(Dispatchers.IO) {
        if (isDown) throw MediaServerException("Server not reachable")
        val answer = reach { client.browse(node, page) }
        BrowsePage(
            songs = answer.tracks.asSequence()
                .filter { it.id.isNotBlank() && it.title.isNotBlank() }
                .map { remember(it); songOf(it) }
                .toList(),
            folders = answer.folders.filter { it.title.isNotBlank() }.map { folder ->
                BrowseFolder(
                    node = folder.node,
                    title = folder.title,
                    subtitle = folder.subtitle?.ifBlank { null },
                    artwork = folder.imageKey?.let { ServerArtwork.uri(config.id, it) },
                )
            },
            total = answer.total,
        )
    }

    override suspend fun reportStart(trackId: String, positionMs: Long) =
        report(PlayReport(trackId, PlayState.STARTED, positionMs, durationOf(trackId)))

    override suspend fun reportProgress(trackId: String, positionMs: Long, paused: Boolean) =
        report(PlayReport(trackId, if (paused) PlayState.PAUSED else PlayState.PROGRESS, positionMs, durationOf(trackId)))

    override suspend fun reportStop(trackId: String, positionMs: Long, finished: Boolean) =
        report(PlayReport(trackId, PlayState.STOPPED, positionMs, durationOf(trackId), finished))

    private fun durationOf(trackId: String): Long? = rows[trackId]?.durationMs

    /**
     * Best effort, bounded, never thrown: a report that can't get through is
     * dropped rather than queued, since "now playing" means nothing later.
     * Skipped while the server is known to be down, so a phone away from home
     * doesn't wait on a LAN address with every progress report.
     */
    private suspend fun report(report: PlayReport) {
        if (isDown) return
        try {
            val sent = withContext(Dispatchers.IO) {
                withTimeoutOrNull(REPORT_TIMEOUT_MS) { client.report(report) }
            }
            // A server that can't take a report in time (a LAN address away
            // from home waits out the connect timeout) is treated as down, so the
            // next reports are skipped rather than each waiting out the limit.
            if (sent == null) downUntilMs = System.currentTimeMillis() + DOWN_BACKOFF_MS
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TrackLog.w(TAG, "${config.displayName}: play report failed (${e.javaClass.simpleName})")
        }
    }

    /**
     * Lyrics answered for recent tracks, by id; an empty list is a server that
     * has none for it. Asked by the player, the lock screen and the loop mix
     * for the same track within seconds, so one request serves all three.
     * Failures are not kept: the next ask tries again.
     */
    private val lyricsAnswers = Collections.synchronizedMap(
        object : LinkedHashMap<String, List<LyricLine>>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<String, List<LyricLine>>) = size > MAX_LYRICS
        },
    )

    override suspend fun lyrics(trackId: String): List<LyricLine>? {
        lyricsAnswers[trackId]?.let { return it.ifEmpty { null } }
        if (isDown) return null
        return try {
            val lines = withContext(Dispatchers.IO) {
                withTimeoutOrNull(LYRICS_TIMEOUT_MS) { client.lyrics(trackId).orEmpty() }
            } ?: return null
            lyricsAnswers[trackId] = lines
            lines.ifEmpty { null }
        } catch (e: CancellationException) {
            throw e
        } catch (e: MediaServerException) {
            if (e.notFound) lyricsAnswers[trackId] = emptyList()
            null
        } catch (e: Exception) {
            null
        }
    }

    /** A stream URL a Cast receiver can open without headers, or null when the track is unknown. */
    suspend fun castUrl(trackId: String): String? = withContext(Dispatchers.IO) {
        val track = rows[trackId] ?: runCatching { client.track(trackId) }.getOrNull() ?: return@withContext null
        client.castUrl(track)
    }

    /** The real URL and headers behind a `shift-art://` cover of this source. */
    fun artwork(imageKey: String, maxWidth: Int): Pair<String, Map<String, String>> =
        client.artworkUrl(imageKey, maxWidth) to client.authHeaders

    internal fun songOf(track: ServerTrack): Song {
        val media = track.media
        val tier = media?.let { SourceTiers.qualityTier(listOfNotNull(it.codec, it.kbps?.let { k -> "${k}kbps" }).joinToString(" ")) }
        return Song(
            videoId = SourceRegistry.trackKey(config.id, track.id),
            title = track.title,
            artist = track.artist,
            albumName = track.album?.ifBlank { null },
            thumbnailUrl = track.imageKey?.let { ServerArtwork.uri(config.id, it) },
            durationText = track.durationMs?.let { ms ->
                val s = ms / 1000
                "${s / 60}:${"%02d".format(Locale.ROOT, s % 60)}"
            },
            sourceQuality = tier,
            sourceHiRes = media?.format?.isLossless == true &&
                ((media.bitDepth ?: 0) > 16 || (media.sampleRateHz ?: 0) > 48_000),
        )
    }

    private fun remember(track: ServerTrack) {
        rows[track.id] = track
    }

    /** Ends this account's session on the server. Best effort; never throws. */
    suspend fun logout() {
        runCatching { client.logout() }
    }

    /** Dropped along with the source; see [SourceRegistry.publish] and [SourceRegistry.trimMemory]. */
    fun release() {
        rows.clear()
        lyricsAnswers.clear()
    }

    private companion object {
        const val TAG = "Shift"
        const val MAX_ROWS = 512
        const val BEST_KBPS = 320
        const val DOWN_BACKOFF_MS = 30_000L
        const val REPORT_TIMEOUT_MS = 5_000L
        // Short: the lyrics services wait on this answer before they are asked.
        const val LYRICS_TIMEOUT_MS = 3_000L
        const val MAX_LYRICS = 16
    }
}
