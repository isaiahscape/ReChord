package com.music.bitchord.data.sources

import com.music.bitchord.data.model.Song

/**
 * A URL the player can open, and what is expected to come back out of it.
 *
 * [headers] travel with the fetch because some sources bind the stream URL to
 * the request that asks for it. Sources that don't care leave it empty.
 */
data class SourceStream(
    val url: String,
    val format: StreamFormat = StreamFormat(),
    val headers: Map<String, String> = emptyMap(),
    /**
     * Whether this is less than was asked for, taken because nothing better
     * turned up in time.
     *
     * Playing it is the right call: a track that plays at 128kbps beats a
     * track that doesn't play.
     */
    val belowRequest: Boolean = false,
    /** How long the catalogue says this recording is, when it says. */
    val durationSec: Int? = null,
    /**
     * Which [MusicSource.configId] this came from, when the caller knows.
     *
     * Set by [SourceResolver] once a source has actually answered — never by a
     * source itself, since it has no reason to know its own id.
     */
    val sourceConfigId: String? = null,
)

/**
 * How much of the stream the caller is willing to pay for.
 *
 * Not a quality *setting* — the setting lives in
 * [AppSettings][com.music.bitchord.data.settings.AppSettings] and is turned
 * into one of these per request, because the answer depends on the connection
 * in hand at the moment a track starts, not on what was chosen in Settings
 * an hour ago on a different network.
 */
sealed interface StreamRequest {
    /** Bit-exact, whatever it costs. Sources that can't do it should say so rather than substitute. */
    data object Lossless : StreamRequest

    /** A transcode at or below [maxKbps]. What a metered connection asks for. */
    data class Capped(val maxKbps: Int) : StreamRequest

    /** Whatever the source considers its best lossy rendition. */
    data object Best : StreamRequest
}

/**
 * Whether a source is reachable and usable, asked before it is trusted with a
 * track.
 *
 * The distinction between [Unreachable] and [Rejected] is the whole point:
 * a server that is down is worth retrying and worth leaving enabled, and one
 * that refused the credentials is neither. Both look identical at the call
 * site otherwise, and a sources screen that renders them the same way sends
 * people to re-type a password that was never wrong.
 */
sealed interface SourceHealth {
    data class Ok(val detail: String? = null) : SourceHealth
    data class Unreachable(val reason: String) : SourceHealth
    data class Rejected(val reason: String) : SourceHealth

    val isOk: Boolean get() = this is Ok
}

data class TrackSearchQuery(
    val text: String,
    val title: String? = null,
    val artist: String? = null,
    val addonQuery: String = text,
)

/**
 * One place tracks can come from.
 *
 * Deliberately small: a source is asked to search its own catalogue and to turn
 * one of its own track ids into something openable.
 *
 * Implementations are constructed by [SourceRegistry] from a stored
 * [SourceConfig] and are expected to be cheap to build and safe to hold: no
 * connections are opened until something is actually asked for.
 *
 * All three methods run on IO and may throw; [SourceResolver] and the sources
 * screen are the only callers, and both treat a throw as "this one didn't
 * work" rather than letting it reach the user as a crash.
 */
interface MusicSource {

    /** The configured instance this was built from — unique across the registry. */
    val configId: String

    val kind: SourceKind

    /** What the user named it, falling back to the server's own hostname. */
    val displayName: String

    /** Reachability and credentials, for the sources screen and for skipping dead sources. */
    suspend fun health(): SourceHealth

    /**
     * Tracks matching [query], as [Song]s already tagged with this source's id
     * so that playing one comes back here — see [SourceRegistry.trackUri].
     *
     * @param request the stream this search is being made on behalf of, when it
     *   is being made on behalf of one. A catalogue that describes its rows by
     *   tier — most of them do, in the `audioQuality` a row advertises —
     *   answers a different question at each one, and a search made to find
     *   something to play at 128kbps should not be ranked on FLAC rows the
     *   caller is never going to ask for. Null is a search nobody is about to
     *   stream from: the user typing in the search box, where the best the
     *   catalogue has is exactly what should be shown.
     */
    suspend fun search(
        query: String,
        limit: Int = 25,
        request: StreamRequest? = null,
    ): List<Song>

    suspend fun searchForMatch(
        query: TrackSearchQuery,
        limit: Int,
        request: StreamRequest,
    ): List<Song> = search(query.text, limit, request)

    /**
     * @param trackId this source's own id for the track, as issued by [search].
     * @return an openable stream, or null when this source turns out not to
     *   have the track after all — which is a miss, not an error, and lets
     *   [SourceResolver] move to the next source without logging a failure.
     */
    suspend fun stream(trackId: String, request: StreamRequest): SourceStream?
}
