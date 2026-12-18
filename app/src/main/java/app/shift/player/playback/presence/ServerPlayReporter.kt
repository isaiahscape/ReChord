package app.shift.player.playback.presence

import app.shift.player.data.model.Song
import app.shift.player.data.sources.PlayReportingSource
import app.shift.player.data.sources.SourceRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Tells a Jellyfin or Plex server what is being played from it, so its own
 * "recently played", resume points and play counts stay true.
 *
 * Driven by [ScrobblePresence] from the same player events ListenBrainz and
 * Discord hear. Only a track whose id names one of this phone's enabled media
 * servers, with "Report plays to server" on, is reported; everything else
 * (local files, SMB, WebDAV, a Listen Together host's track) is ignored.
 *
 * Reports go out one at a time, in order, on their own IO coroutine, so a
 * start can never overtake the previous track's stop. Each is best effort
 * ([PlayReportingSource] never throws); nothing is queued for later, as a
 * "now playing" sent after the fact means nothing.
 *
 * All public calls are made on the main thread; [position] reads the player.
 */
internal class ServerPlayReporter(
    /** The service's main-thread scope, for the progress ticker. */
    private val scope: CoroutineScope,
    /** The player's position now, or null when there is no player. Main thread. */
    private val position: () -> Long?,
    /** Which source and track a song plays from; swapped out by tests. */
    private val target: (Song) -> Target? = ::targetOf,
) {
    /** A track being reported, and the server it is reported to. */
    data class Target(val source: PlayReportingSource, val trackId: String, val mediaId: String)

    private val reports = Channel<suspend () -> Unit>(capacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val sender = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        sender.launch {
            for (report in reports) runCatching { report() }
        }
    }

    private var current: Target? = null
    private var playing = false
    private var ticker: Job? = null

    /** Play or pause on the current track, a start from idle included. */
    fun onPlayingChanged(song: Song?, positionMs: Long, isPlaying: Boolean) {
        val next = song?.let(target)
        if (next?.mediaId != current?.mediaId) {
            // A track the transition didn't announce: close the old one first.
            stop(positionMs = null, finished = false)
            if (next != null && isPlaying) start(next, positionMs)
            return
        }
        val now = current ?: return
        if (isPlaying == playing) return
        playing = isPlaying
        send { now.source.reportProgress(now.trackId, positionMs, paused = !isPlaying) }
        tick()
    }

    /** A seek while a reported track is on. */
    fun onSeek(positionMs: Long) {
        val now = current ?: return
        send { now.source.reportProgress(now.trackId, positionMs, paused = !playing) }
    }

    /**
     * The player moved to [next]. The old track is closed at [previousPositionMs]
     * and counts as listened to when [previousFinished].
     */
    fun onTrackChanged(next: Song?, isPlaying: Boolean, previousPositionMs: Long, previousFinished: Boolean) {
        stop(previousPositionMs, previousFinished)
        val nextTarget = next?.let(this.target) ?: return
        // Paused on arrival, it is started by the play that follows.
        if (isPlaying) start(nextTarget, 0L)
    }

    /** The queue ran out at the end of the current track. */
    fun onQueueEnded(positionMs: Long?) = stop(positionMs, finished = true)

    /** The service is going; the last stop is still sent. */
    fun close() {
        stop(position(), finished = false)
        reports.close()
    }

    private fun start(target: Target, positionMs: Long) {
        current = target
        playing = true
        send { target.source.reportStart(target.trackId, positionMs) }
        tick()
    }

    private fun stop(positionMs: Long?, finished: Boolean) {
        val was = current ?: return
        current = null
        playing = false
        tick()
        val at = positionMs ?: 0L
        send { was.source.reportStop(was.trackId, at, finished) }
    }

    /** Progress every [PROGRESS_MS] while a reported track plays, as both servers expect. */
    private fun tick() {
        ticker?.cancel()
        ticker = null
        if (current == null || !playing) return
        ticker = scope.launch {
            while (isActive) {
                delay(PROGRESS_MS)
                val now = current ?: break
                val at = position() ?: break
                send { now.source.reportProgress(now.trackId, at, paused = false) }
            }
        }
    }

    private fun send(report: suspend () -> Unit) {
        reports.trySend(report)
    }

    companion object {
        /** Jellyfin's clients report every 10 s; Plex asks for at most 10 s. Every 10 s suits both. */
        const val PROGRESS_MS = 10_000L

        /** The server a song plays from, when it is an enabled media server that wants plays reported. */
        fun targetOf(song: Song): Target? {
            val (configId, trackId) = SourceRegistry.parseTrackKey(song.videoId) ?: return null
            val config = SourceRegistry.config(configId) ?: return null
            if (!config.enabled || !config.reportPlays) return null
            val source = SourceRegistry.instance(configId) as? PlayReportingSource ?: return null
            return Target(source, trackId, song.videoId)
        }
    }
}
