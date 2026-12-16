package com.music.bitchord.data.listentogether

import com.music.bitchord.data.model.Song
import com.music.bitchord.data.sources.TrackMatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

/**
 * Finds this device's own copy of a party track: the same add-on, then the
 * other add-ons, then each library in turn.
 *
 * Add-on and library answers are matched on title, artist and length. An id
 * this version did not write is matched the same way and never fetched.
 */
internal class PartyTrackResolver(
    private val map: PartyTrackMap,
    private val lookups: Lookups,
) {
    /** Where copies come from. Separate so the order can be tested without a network. */
    interface Lookups {
        /** The row for [wireId] on the very add-on it names, or null without that add-on. */
        fun sameAddon(track: PartyTrack): Song?

        /** Rows of the enabled add-ons that are [target], best first. */
        suspend fun addons(target: TrackMatcher.Target): List<Song>

        /** The device library, then SMB, then WebDAV. Each is listed once per party at most. */
        val libraries: List<PartyLibrary>
    }

    /** What is known without asking anybody: an earlier answer, or the same add-on. */
    fun known(track: PartyTrack): Song? {
        map.resolvedSong(track.videoId)?.let { return it }
        val song = lookups.sameAddon(track) ?: return null
        if (song.videoId in map.rejectedFor(track.videoId)) return null
        map.remember(track.videoId, song)
        return song
    }

    /** This device's copy of [track], or null when it has none for now. */
    suspend fun resolve(track: PartyTrack): Song? {
        known(track)?.let { return it }
        if (map.isMissing(track.videoId)) return null
        val generation = map.generation
        val found = search(track)
        if (found != null) {
            map.remember(track.videoId, found, generation)
        } else {
            map.markMissing(track.videoId, generation)
        }
        return found
    }

    private suspend fun search(track: PartyTrack): Song? {
        if (track.title.isBlank()) return null
        val target = targetOf(track)
        val rejected = map.rejectedFor(track.videoId)
        lookups.addons(target).firstOrNull { it.videoId !in rejected }?.let { return it }
        for (library in lookups.libraries) {
            bestIn(library.songs(), target, rejected)?.let { return it }
        }
        return null
    }

    companion object {
        /** How far two copies of one recording may differ in length. */
        private const val SAME_LENGTH_SEC = 3

        fun targetOf(track: PartyTrack) = TrackMatcher.Target(
            title = track.title,
            artist = track.artist,
            durationSec = track.durationMs?.takeIf { it > 0L }?.let { (it / 1000L).toInt() },
        )

        /**
         * The rows of [songs] that are [target]. Where both lengths are known
         * they must agree; a file whose length was never read is taken on title
         * and artist.
         */
        fun matching(songs: List<Song>, target: TrackMatcher.Target): List<Song> =
            TrackMatcher.ranked(songs, target).filter { song ->
                val artistAgrees = target.artist.isBlank() || TrackMatcher.sharesArtist(target.artist, song.artist)
                val lengthUnknown = target.durationSec == null || TrackMatcher.secondsOf(song.durationText) == null
                artistAgrees && (lengthUnknown || TrackMatcher.withinSeconds(song, target, SAME_LENGTH_SEC))
            }

        private fun bestIn(songs: List<Song>, target: TrackMatcher.Target, rejected: Set<String>): Song? =
            matching(songs, target).firstOrNull { it.videoId !in rejected }
    }
}

/**
 * One library's songs, listed the first time a party track needs them and then
 * kept until [clear]. Every track after that is matched against the same list.
 * A listing that fails or takes too long is not asked for again for a while.
 */
internal class PartyLibrary(
    private val scope: CoroutineScope,
    private val nowMs: () -> Long,
    private val load: suspend () -> List<Song>,
) {
    private var listing: Deferred<List<Song>>? = null
    private var retryAtMs = 0L

    suspend fun songs(): List<Song> {
        val running = synchronized(this) {
            listing ?: if (nowMs() < retryAtMs) {
                return emptyList()
            } else {
                // In its own scope: the party moving on cancels the lookup that
                // asked, and must not throw away a listing half done.
                scope.async { withTimeout(TIMEOUT_MS) { load() } }.also { listing = it }
            }
        }
        val result = runCatching { running.await() }
        result.exceptionOrNull()?.let { failure ->
            // The lookup was cancelled rather than the listing, which carries on.
            if (failure is CancellationException) currentCoroutineContext().ensureActive()
            synchronized(this) {
                if (listing === running) {
                    listing = null
                    retryAtMs = nowMs() + PartyTrackMap.RETRY_AFTER_MS
                }
            }
        }
        return result.getOrDefault(emptyList())
    }

    /** Drops a finished listing. One still running is left to answer whoever waits for it. */
    fun trim() = synchronized(this) {
        if (listing?.isCompleted == true) listing = null
    }

    fun clear() = synchronized(this) {
        listing?.cancel()
        listing = null
        retryAtMs = 0L
    }

    private companion object {
        const val TIMEOUT_MS = 45_000L
    }
}
