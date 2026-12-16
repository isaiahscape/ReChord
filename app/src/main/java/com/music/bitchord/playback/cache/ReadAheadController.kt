package com.music.bitchord.playback.cache

import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import com.music.bitchord.playback.AudioCache
import com.music.bitchord.playback.DirectSourceGate
import com.music.bitchord.playback.diagnostics.NerdStatsPublisher
import com.music.bitchord.playback.toSong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * When a queued track may be fetched, and what is let go once the queue has
 * moved on: the Direct Source window, and the cache entries nothing can finish.
 */
internal class ReadAheadController(
    private val scope: CoroutineScope,
    private val nerdStats: NerdStatsPublisher,
    private val host: Host,
) {
    /** What read-ahead needs from the player's owner, on the main thread. */
    interface Host {
        val player: ExoPlayer?
        val spare: ExoPlayer?
        fun isBlending(): Boolean
    }

    private val player: ExoPlayer?
        get() = host.player
    private val spare: ExoPlayer?
        get() = host.spare

    private var foreignCachePurgeJob: Job? = null

    /**
     * Lets go of what an addon served that cannot be kept — a partial file, a
     * manifest — for tracks the queue has moved past. A whole file stays; see
     * [AudioCache.dropForeignEntries].
     *
     * Delayed so a crossfade has finished with the outgoing track, and a
     * run of skips collapses into one pass. The tracks around the playhead
     * are kept: they may still be read, seeked through or analysed.
     */
    fun scheduleForeignCachePurge() {
        foreignCachePurgeJob?.cancel()
        foreignCachePurgeJob = scope.launch {
            delay(FOREIGN_CACHE_PURGE_DELAY_MS)
            val exoPlayer = player ?: return@launch
            val keep = buildSet {
                exoPlayer.currentMediaItem?.mediaId?.let(::add)
                val current = exoPlayer.currentMediaItemIndex
                if (current != C.INDEX_UNSET) {
                    val window = (current - 1)..(current + FOREIGN_CACHE_KEEP_AHEAD)
                    for (index in window) {
                        if (index in 0 until exoPlayer.mediaItemCount) add(exoPlayer.getMediaItemAt(index).mediaId)
                    }
                }
                spare?.currentMediaItem?.mediaId?.let(::add)
            }
            AudioCache.dropForeignEntries(keep)
        }
    }

    /** Ticks [driveDirectWindow] for as long as the service runs. */
    fun watchDirectWindow() {
        scope.launch {
            while (isActive) {
                driveDirectWindow()
                delay(DIRECT_WINDOW_STEP_MS)
            }
        }
    }

    /**
     * Tells [DirectSourceGate] what is audible, and opens it for the next track
     * while music plays, so the player's own preparation can fetch that one.
     */
    fun driveDirectWindow() {
        val exoPlayer = player ?: return
        DirectSourceGate.onPlaying(
            buildSet {
                exoPlayer.currentMediaItem?.mediaId?.let(::add)
                if (host.isBlending()) spare?.currentMediaItem?.mediaId?.let(::add)
            },
        )
        val next = exoPlayer.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let(exoPlayer::getMediaItemAt)
        if (!DirectSourceGate.isActive() || !exoPlayer.isPlaying || AudioCache.isOffline() || next == null) return
        if (nerdStats.isLocalPlayback(next.mediaId, next)) return
        if (DirectSourceGate.openNext(next.mediaId)) AudioCache.noteSongs(listOf(next.toSong()))
    }

    private companion object {
        /** See [scheduleForeignCachePurge]: comfortably past the longest crossfade. */
        const val FOREIGN_CACHE_PURGE_DELAY_MS = 30_000L

        /** How many upcoming tracks [scheduleForeignCachePurge] leaves alone for the player and Automix. */
        const val FOREIGN_CACHE_KEEP_AHEAD = 3

        /** How often [driveDirectWindow] looks at what is playing and what is next. */
        const val DIRECT_WINDOW_STEP_MS = 500L
    }
}
