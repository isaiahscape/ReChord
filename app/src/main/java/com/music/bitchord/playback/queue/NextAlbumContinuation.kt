package com.music.bitchord.playback.queue

import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.music.bitchord.data.LocalAlphabet
import com.music.bitchord.data.LocalGroup
import com.music.bitchord.data.LocalGroups
import com.music.bitchord.data.LocalLibraryIndex
import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.model.PlaybackSourceType
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.sortedLocalGroups
import com.music.bitchord.download.Downloads
import com.music.bitchord.playback.QueueBuilder
import com.music.bitchord.playback.fromAutoplay
import com.music.bitchord.playback.shouldResumeAutoplay
import com.music.bitchord.playback.toMediaItem
import com.music.bitchord.playback.toSong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private const val TAG = "NextAlbum"

/** Whether [browseId] identifies an album page in the local library. */
internal fun isAlbumBrowseId(browseId: String?): Boolean =
    !browseId.isNullOrBlank() && LocalGroups.isAlbum(browseId)

/**
 * Picks the next unvisited local album after [currentBrowseId] in [albums].
 * Returns `null` once all albums after [currentBrowseId] have been played (no infinite wrap).
 */
internal fun pickNextLocalAlbum(
    currentBrowseId: String,
    albums: List<LocalGroup>,
    visitedIds: Set<String>,
): LocalGroup? {
    if (albums.isEmpty()) return null
    val currentIndex = albums.indexOfFirst { it.browseId == currentBrowseId }
    val candidates = if (currentIndex >= 0) {
        albums.subList(currentIndex + 1, albums.size)
    } else {
        albums
    }
    return candidates.firstOrNull { it.browseId !in visitedIds && it.songs.isNotEmpty() }
}

/** Whether a completed next-album lookup still belongs to the active playback context. */
internal fun shouldApplyNextAlbumResult(
    enabled: Boolean,
    repeatMode: Int,
    inParty: Boolean,
    contextMatches: Boolean,
    activeAlbumNow: String?,
    startedAlbumId: String,
): Boolean = enabled &&
    repeatMode == Player.REPEAT_MODE_OFF &&
    !inParty &&
    contextMatches &&
    activeAlbumNow == startedAlbumId

/** Resets in-flight and visited album continuation state when a new queue replaces the player. */
internal fun SessionQueue.resetNextAlbumContinuation() {
    nextAlbumJob?.cancel()
    nextAlbumJob = null
    visitedNextAlbums.clear()
    nextAlbumExhaustedFor = null
}

/**
 * Appends the library's next album once the current one is about to run out.
 * Does nothing when the setting is off, in Repeat All/One, or when what is
 * playing is not an album.
 */
internal fun SessionQueue.continueToNextAlbum(exoPlayer: ExoPlayer) {
    if (!AppSettings.continueNextAlbum.value) return
    if (exoPlayer.repeatMode != Player.REPEAT_MODE_OFF) return
    if (ListenTogether.state.value.inParty) return

    val currentItem = exoPlayer.currentMediaItem ?: return
    val current = currentItem.toSong()
    val activeAlbumId: String? = current.playbackSourceId?.takeIf(::isAlbumBrowseId)
        ?: boundedContextSource?.id?.takeIf(::isAlbumBrowseId)

    if (activeAlbumId == null) {
        nextAlbumJob?.cancel()
        nextAlbumJob = null
        visitedNextAlbums.clear()
        nextAlbumExhaustedFor = null
        return
    }

    if (activeAlbumId !in visitedNextAlbums) {
        nextAlbumJob?.cancel()
        nextAlbumJob = null
        visitedNextAlbums.clear()
        visitedNextAlbums.add(activeAlbumId)
        nextAlbumExhaustedFor = null
    }

    if (nextAlbumExhaustedFor == activeAlbumId) return

    // Not while the current album still has unplayed tracks ahead.
    if (boundedContextWindow != null && !boundedAutoplayEligible(exoPlayer)) return
    val remainingNonAutoplayAhead = (exoPlayer.currentMediaItemIndex + 1 until exoPlayer.mediaItemCount)
        .count { !exoPlayer.getMediaItemAt(it).fromAutoplay }
    if (remainingNonAutoplayAhead > 1 || nextAlbumJob?.isActive == true) return

    val visitedSnapshot = visitedNextAlbums.toSet()
    val contextAtStart = boundedContextToken

    nextAlbumJob = scope.launch {
        try {
            val lookupResult: Result<LocalGroup?> = runCatching {
                withContext(Dispatchers.Default) {
                    val folderId = LocalGroups.folderOf(activeAlbumId) ?: "local:all"
                    val (allSongs, sort) = when (folderId) {
                        "local:downloads" -> Downloads.getDownloadedSongs(context) to AppSettings.downloadedMusicSort.value
                        else -> LocalLibraryIndex.songs.value to AppSettings.localMusicSort.value
                    }
                    val alphabet = LocalAlphabet(Locale.getDefault(), ignoreThe = true)
                    val albums = LocalGroups.albumsOf(folderId, allSongs, emptyList())
                        .sortedLocalGroups(sort, alphabet)
                    pickNextLocalAlbum(activeAlbumId, albums, visitedSnapshot)
                }
            }
            // A new queue cancels this lookup, and runCatching holds on to that.
            ensureActive()

            val activePlayer = player ?: return@launch
            val currentNow = activePlayer.currentMediaItem?.toSong()
            val activeAlbumNow = currentNow?.playbackSourceId?.takeIf(::isAlbumBrowseId)
                ?: boundedContextSource?.id?.takeIf(::isAlbumBrowseId)
            if (!shouldApplyNextAlbumResult(
                    enabled = AppSettings.continueNextAlbum.value,
                    repeatMode = activePlayer.repeatMode,
                    inParty = ListenTogether.state.value.inParty,
                    contextMatches = boundedContextToken == contextAtStart,
                    activeAlbumNow = activeAlbumNow,
                    startedAlbumId = activeAlbumId,
                )
            ) {
                return@launch
            }

            lookupResult.exceptionOrNull()?.let {
                TrackLog.w(TAG, "next album lookup failed for $activeAlbumId: ${it.message}")
            }
            val nextAlbum = lookupResult.getOrNull()
            if (nextAlbum == null) {
                nextAlbumExhaustedFor = activeAlbumId
                return@launch
            }
            val queuedNow = (0 until activePlayer.mediaItemCount).map { activePlayer.getMediaItemAt(it).toSong() }
            val fresh = nextAlbum.songs
                .filterNot { song -> queuedNow.any { QueueBuilder.isSameRecording(it, song) } }
                .map { song ->
                    song.copy(
                        queueTier = com.music.bitchord.data.model.QueueTier.CONTEXT,
                        playbackSourceType = PlaybackSourceType.BROWSE,
                        playbackSource = nextAlbum.title,
                        playbackSourceId = nextAlbum.browseId,
                    )
                }

            visitedNextAlbums.add(nextAlbum.browseId)
            if (fresh.isEmpty()) {
                nextAlbumExhaustedFor = activeAlbumId
                return@launch
            }

            // Remove any stale Autoplay tail before appending the next album cleanly.
            dropAutoplayTracksFromQueue()
            val ended = activePlayer.playbackState == Player.STATE_ENDED
            activePlayer.addMediaItems(fresh.map { it.toMediaItem() })
            if (shouldResumeAutoplay(ended, activePlayer.playWhenReady, activePlayer.hasNextMediaItem())) {
                activePlayer.seekToNextMediaItem()
                if (activePlayer.playbackState == Player.STATE_IDLE) activePlayer.prepare()
            }
            TrackLog.i(TAG, "queued next album '${nextAlbum.title}' (${nextAlbum.browseId}, ${fresh.size} tracks)")
        } finally {
            if (nextAlbumJob === coroutineContext[Job]) {
                nextAlbumJob = null
            }
        }
    }
}
