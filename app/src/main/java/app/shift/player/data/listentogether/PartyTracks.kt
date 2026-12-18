package app.shift.player.data.listentogether

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import app.shift.player.data.DebugLog as Log
import app.shift.player.data.LocalLibraryIndex
import app.shift.player.data.model.QueueTier
import app.shift.player.data.model.Song
import app.shift.player.data.settings.AppSettings
import app.shift.player.data.smb.SmbAuth
import app.shift.player.data.smb.SmbClient
import app.shift.player.data.smb.SmbConfig
import app.shift.player.data.smb.SmbRepository
import app.shift.player.data.smb.SmbTagCache
import app.shift.player.data.sources.MusicSource
import app.shift.player.data.sources.SourceRegistry
import app.shift.player.data.sources.SourceResolver
import app.shift.player.data.sources.StreamRequest
import app.shift.player.data.sources.TrackMatcher
import app.shift.player.data.webdav.WebDavConfig
import app.shift.player.data.webdav.WebDavRepository
import app.shift.player.download.Downloads
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Translates between this device's songs and the party's tracks, both ways.
 *
 * The only place a song becomes a [PartyTrack] or a party track becomes a song,
 * and the only place the two are compared. See [PartyTrackKeys] for what is
 * sent, [PartyTrackResolver] for how a received track is found here, and
 * [PartyTrackMap] for the comparison.
 */
internal object PartyTracks {

    private const val TAG = "PartyTracks"
    private const val MATCH_CANDIDATES = 15
    private const val SERVER_TIMEOUT_MS = 12_000L

    /** The application context, which is never outlived. */
    @SuppressLint("StaticFieldLeak")
    private var appContext: Context? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val map = PartyTrackMap(
        encode = { song -> PartyTrackKeys.encode(song, SourceRegistry.configs.value) },
        nowMs = { SystemClock.elapsedRealtime() },
    )

    private val lookups = object : PartyTrackResolver.Lookups {
        override fun sameServer(track: PartyTrack): Song? {
            // Among the enabled ones only: two accounts on one server may both be set up.
            val enabled = SourceRegistry.active().mapNotNull { SourceRegistry.config(it.configId) }
            val (config, trackId) = PartyTrackKeys.localServer(track.videoId, enabled) ?: return null
            return placeholder(track).copy(videoId = SourceRegistry.trackKey(config.id, trackId))
        }

        override suspend fun servers(target: TrackMatcher.Target): List<Song> = coroutineScope {
            val request = SourceResolver.requestForNow()
            SourceRegistry.active()
                .map { source ->
                    async {
                        withTimeoutOrNull(SERVER_TIMEOUT_MS) { searchServer(source, target, request) }.orEmpty()
                    }
                }
                .awaitAll()
                .flatten()
        }

        override val libraries = listOf(
            PartyLibrary(scope, { SystemClock.elapsedRealtime() }) { deviceSongs() },
            PartyLibrary(scope, { SystemClock.elapsedRealtime() }) { smbSongs() },
            PartyLibrary(scope, { SystemClock.elapsedRealtime() }) { webDavSongs() },
        )
    }

    private val resolver = PartyTrackResolver(map, lookups)

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    // ------------------------------------------------------------- sending --

    /**
     * [song] as the party should see it. A track the party already has keeps
     * the party's own entry, with this device's place for it in the queue.
     */
    fun toPartyTrack(
        song: Song,
        durationMs: Long,
        party: List<PartyTrack> = emptyList(),
        wireId: String = map.wireIdOf(song.videoId, party.map(PartyTrack::videoId)) { song },
    ): PartyTrack {
        map.remember(wireId, song)
        val length = durationMs.takeIf { it > 0L }
        party.firstOrNull { it.videoId == wireId }?.let { known ->
            return known.copy(durationMs = length ?: known.durationMs, fromAutoplay = song.fromAutoplay)
        }
        return PartyTrack(
            videoId = wireId,
            title = song.title,
            artist = song.artist,
            thumbnailUrl = artworkOf(song),
            // The player's own figure when it has one, since it comes from the
            // decoder; otherwise what the row that queued the track claimed.
            durationMs = length ?: TrackMatcher.secondsOf(song.durationText)?.let { it * 1000L },
            fromAutoplay = song.fromAutoplay,
        )
    }

    private fun artworkOf(song: Song): String? {
        val id = song.videoId
        val privateCopy = SmbConfig.isSmbId(id) || WebDavConfig.isWebDavId(id) ||
            id.startsWith("content://") || id.startsWith("file://") ||
            app.shift.player.data.sources.server.ServerArtwork.isServerArt(song.thumbnailUrl)
        return if (privateCopy) null else PartyArtwork.shareable(song.thumbnailUrl, ownServers())
    }

    private fun ownServers(): List<String> =
        SourceRegistry.configs.value.map { it.baseUrl } + AppSettings.webdavUrl.value + AppSettings.smbHost.value

    // ----------------------------------------------------------- comparing --

    /** The party's ids for a running order on this device. See [PartyTrackMap.wireIds]. */
    fun wireIds(items: List<PartyTrackMap.Item>, party: List<String>): List<String> = map.wireIds(items, party)

    /** For anything that shows something about the party's track beside [song]. */
    fun isSame(song: Song, track: PartyTrack): Boolean = isSame(song.videoId, track) { song }

    fun isSame(mediaId: String, track: PartyTrack, song: () -> Song): Boolean =
        map.isSame(mediaId, track.videoId, song)

    // ----------------------------------------------------------- receiving --

    /**
     * [track] as a song for this device's queue: its own copy when that is
     * already known, else a [placeholder] that shows the title and cannot play.
     * Asks nobody, so it is safe on the main thread.
     */
    fun songFor(track: PartyTrack): Song =
        resolver.known(track)?.let { queued(it, track) } ?: placeholder(track)

    /** Looks for this device's copy of [track]. Null when there is none for now. */
    suspend fun resolve(track: PartyTrack): Song? = withContext(Dispatchers.Default) {
        resolver.resolve(track)?.let { queued(it, track) }
    }

    /** Whether [resolve] is worth calling: nothing found yet, and not looked for a moment ago. */
    fun needsLookup(track: PartyTrack): Boolean =
        resolver.known(track) == null && !map.isMissing(track.videoId)

    /** Whether the item [mediaId] only stands in for [track] and has nothing to play. */
    fun isPlaceholder(mediaId: String, track: PartyTrack): Boolean = map.isUnresolved(mediaId, track.videoId)

    /** The copy playing as [mediaId] failed for [track], so the next lookup tries another. */
    fun markFailed(track: PartyTrack, mediaId: String) = map.reject(track.videoId, mediaId)

    /** Cleans what arrived from the server before anything shows or compares it. */
    fun received(track: PartyTrack): PartyTrack =
        track.copy(thumbnailUrl = PartyArtwork.shareable(track.thumbnailUrl, ownServers()))

    fun received(playback: PartyPlayback): PartyPlayback = playback.copy(track = playback.track?.let { received(it) })

    fun received(queue: PartyQueue): PartyQueue = queue.copy(items = queue.items.map { received(it) })

    /** Forgets everything looked up for a party that is over. */
    fun clear() {
        map.clear()
        lookups.libraries.forEach(PartyLibrary::clear)
    }

    /** Drops the library listings; the next track that needs one lists it again. */
    fun trimMemory() = lookups.libraries.forEach(PartyLibrary::trim)

    private fun queued(song: Song, track: PartyTrack): Song = song.copy(
        thumbnailUrl = song.thumbnailUrl ?: track.thumbnailUrl,
        queueTier = tierOf(track),
        queueEntryId = null,
    )

    private fun placeholder(track: PartyTrack) = Song(
        videoId = PartyTrackKeys.standInId(track.videoId),
        title = track.title,
        artist = track.artist,
        thumbnailUrl = track.thumbnailUrl,
        // Not cosmetic: a match on another source is made on it.
        durationText = track.durationMs?.let { ms ->
            val total = ms / 1000
            "%d:%02d".format(total / 60, total % 60)
        },
        queueTier = tierOf(track),
    )

    private fun tierOf(track: PartyTrack) = if (track.fromAutoplay) QueueTier.AUTOPLAY else QueueTier.USER_QUEUE

    // ------------------------------------------------------------- lookups --

    private suspend fun searchServer(
        source: MusicSource,
        target: TrackMatcher.Target,
        request: StreamRequest,
    ): List<Song> {
        for (query in SourceResolver.matchQueries(target)) {
            val rows = try {
                source.searchForMatch(query, MATCH_CANDIDATES, request)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w(TAG, "a server could not be searched: ${failure.javaClass.simpleName}")
                return emptyList()
            }
            val matches = PartyTrackResolver.matching(rows, target)
            if (matches.isNotEmpty()) {
                return SourceResolver.preferred(matches, target, request == StreamRequest.Lossless)
            }
        }
        return emptyList()
    }

    private suspend fun deviceSongs(): List<Song> {
        val context = appContext ?: return emptyList()
        return Downloads.getDownloadedSongs(context) + LocalLibraryIndex.get(context)
    }

    /**
     * The share's files with the tags already cached from browsing it. Files
     * never read are named from their path: reading each one's header here
     * would be a full scan of the share.
     */
    private suspend fun smbSongs(): List<Song> {
        if (!SmbRepository.isConfigured()) return emptyList()
        val host = SmbAuth.host
        val share = SmbAuth.share
        val basePath = SmbAuth.basePath
        return SmbClient.listLibrary().getOrThrow().audio.map { entry ->
            val tags = SmbTagCache.get(SmbConfig.idFor(host, share, entry.path), entry.size, entry.lastModifiedMs)
            SmbRepository.mergeSmbTags(host, share, basePath, entry, coverUrl = null, fastTags = tags)
        }
    }

    private suspend fun webDavSongs(): List<Song> {
        if (!WebDavRepository.isConfigured()) return emptyList()
        // It answers a failure with an empty list, which must not be kept as
        // "this server holds nothing" for the rest of the party.
        return WebDavRepository.getSongs().ifEmpty { error("nothing listed") }
    }
}
