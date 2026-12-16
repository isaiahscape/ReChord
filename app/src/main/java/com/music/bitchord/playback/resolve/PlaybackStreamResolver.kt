package com.music.bitchord.playback.resolve

import android.net.Uri
import androidx.media3.datasource.ResolvingDataSource
import com.music.bitchord.data.NerdStats
import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.sources.SourceRegistry
import com.music.bitchord.data.sources.SourceResolver
import com.music.bitchord.playback.DirectSourceGate
import com.music.bitchord.playback.mediaIdIn
import java.io.IOException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * Turns a queue item's `bitchord://source` address into the stream to read, at
 * the moment it is opened: stream addresses expire, so none is kept in the
 * queue. Runs on the loader thread, where blocking is safe.
 *
 * Everything else passes through untouched, except the `bitchord://watch`
 * address an item queued by an older version can still carry. Nothing can
 * stream those any more — see [TrackUnavailableException].
 */
internal class PlaybackStreamResolver {
    val resolver = ResolvingDataSource.Resolver { dataSpec ->
        val uri = dataSpec.uri
        if (uri.scheme != "bitchord") return@Resolver dataSpec
        val mediaId = mediaIdIn(uri)
        if (uri.authority != "source") throw TrackUnavailableException(mediaId)
        // Which track everything below is for, said once, because none of
        // it would otherwise know: this runs on ExoPlayer's loader thread
        // with a DataSpec and nothing else, and the work it starts logs from
        // places several layers deep that have no idea whose bytes they
        // are fetching. The track being resolved here is often *not* the one
        // playing, which is exactly why the lines have to say. See
        // [TrackLog.about].
        val about = TrackLog.about(mediaId)
        // Direct Source Stream: a row is held until it is about to play — see
        // [DirectSourceGate].
        mediaId?.let { id -> runBlocking(about) { DirectSourceGate.awaitOpen(id) } }
        val title = uri.getQueryParameter("n")
        // Resolved by whichever source can serve it, which is not necessarily
        // the one it was queued from — see [SourceResolver.resolve].
        val stream = try {
            runBlocking(about) { withTimeout(RESOLVE_TIMEOUT_MS) { SourceResolver.resolve(uri) } }
        } catch (e: TimeoutCancellationException) {
            throw IOException("Stream resolution timed out for $title", e)
        } ?: throw IOException("No enabled source could serve $title")
        val sourceName = stream.sourceConfigId?.let { SourceRegistry.config(it)?.displayName }
            ?: uri.getQueryParameter("s")?.let { SourceRegistry.config(it)?.displayName }
            ?: "Source"
        val trackParam = uri.getQueryParameter("t")
        NerdStats.onSourceStream(mediaId ?: trackParam, stream.format, sourceName)
        if (mediaId != null) NerdStats.recordSource(mediaId, sourceName)
        NerdStats.recordSource(trackParam, sourceName)
        dataSpec.buildUpon()
            .setUri(Uri.parse(stream.url))
            .setHttpRequestHeaders(stream.headers)
            .build()
    }

    private companion object {
        /**
         * Outer cap on stream resolution. Individual addon calls have their own
         * timeouts, but a track asked for by several of them in turn can add up
         * to far more than any one. Long rather than tight: a cap shorter than
         * the walk cancels a resolve just as it is about to succeed, and the
         * retry that follows starts the same slow walk again from zero.
         */
        const val RESOLVE_TIMEOUT_MS = 120_000L
    }
}
