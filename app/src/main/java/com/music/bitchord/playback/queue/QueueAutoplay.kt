package com.music.bitchord.playback.queue

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.playback.BoundedQueuePlanner
import com.music.bitchord.playback.autoplayEnabledFor
import com.music.bitchord.playback.autoplayQueueNeedsRefresh
import com.music.bitchord.playback.fromAutoplay

internal fun SessionQueue.toggleAutoplayFromNotification() {
    val party = ListenTogether.state.value
    val enabled = if (party.inParty) !party.playback.autoplayEnabled else !AppSettings.autoplay.value
    if (party.inParty) {
        // The party owns this setting while connected. The state frame
        // wakes whichever connected member currently won the supplier
        // election, including after the host has become unreachable.
        ListenTogether.setAutoplay(enabled)
        refreshCustomLayouts()
        return
    }
    // Party AutoPlay is shared state; changing it must not overwrite the
    // listener's separate local AutoPlay preference for when they leave.
    AppSettings.setAutoplay(enabled)
    if (!enabled) {
        dropAutoplayTracksFromQueue()
        // Switching AutoPlay off is the listener saying they don't want
        // those tracks; leaving a stash behind would put them back the next
        // time repeat-all ended.
        repeatAllStash = emptyList()
        repeatAllStashSeed = null
    }
    refreshCustomLayouts()
}

/**
 * What follows the track that has just become current: with "Continue to next
 * album" on, the library's next album once this one runs out.
 *
 * The party queue is manual, so nothing is added while in one.
 */
internal fun SessionQueue.continueFromCurrentTrack() {
    val exoPlayer = player ?: return
    if (isQueueUndoRestoring(exoPlayer)) return
    if (ListenTogether.state.value.inParty) return
    continueToNextAlbum(exoPlayer)
}

/** Looks for the next album again when a queue edit leaves nothing after the current track. */
internal fun SessionQueue.continueIfQueueEmpty() {
    val exoPlayer = player ?: return
    if (!autoplayQueueNeedsRefresh(
            enabled = AppSettings.continueNextAlbum.value,
            repeatAll = exoPlayer.repeatMode == Player.REPEAT_MODE_ALL,
            currentIndex = exoPlayer.currentMediaItemIndex,
            itemCount = exoPlayer.mediaItemCount,
            loadInProgress = nextAlbumJob?.isActive == true,
        )
    ) {
        return
    }
    continueFromCurrentTrack()
}

/** Whether the bounded context has nothing left to play after the current track. */
internal fun SessionQueue.boundedAutoplayEligible(exoPlayer: ExoPlayer): Boolean {
    val window = boundedContextWindow ?: return true
    val snapshot = boundedContextRegistry.snapshot() ?: return false
    if (snapshot.contextToken != boundedContextToken) return false
    boundedContextAnchor(exoPlayer)?.let { anchor ->
        if (window.currentCanonicalIndex != anchor) window.jumpTo(anchor)
    }
    return BoundedQueuePlanner.autoplayEligible(
        window = window,
        continuationState = snapshot.continuationState,
        repeatAll = exoPlayer.repeatMode == Player.REPEAT_MODE_ALL,
    )
}

/** @see autoplayEnabledFor — shared with the player, which draws the toggle. */
internal fun SessionQueue.autoplayEnabled(party: ListenTogether.State): Boolean =
    autoplayEnabledFor(party, AppSettings.autoplay.value)

/**
 * Takes back what AutoPlay queued and hasn't played yet — what switching
 * AutoPlay off means for a queue it has already been extending. Removed
 * from the bottom up so the indexes ahead of each removal still hold, and
 * handed back in queue order for the one caller that intends to put them
 * in again.
 */
internal fun SessionQueue.dropAutoplayTracksFromQueue(): List<MediaItem> {
    val exoPlayer = player ?: return emptyList()
    val dropped = mutableListOf<MediaItem>()
    for (index in exoPlayer.mediaItemCount - 1 downTo exoPlayer.currentMediaItemIndex + 1) {
        val item = exoPlayer.getMediaItemAt(index)
        if (!item.fromAutoplay) continue
        dropped += item
        exoPlayer.removeMediaItem(index)
    }
    return dropped.reversed()
}

/** Clears the queue's AutoPlay tail for the duration of repeat-all, keeping it to put back. */
internal fun SessionQueue.stashAutoplayTracks() {
    val exoPlayer = player ?: return
    // Only ever taken once per stretch of repeat-all: cycling
    // OFF -> ALL -> ONE -> OFF sets the mode three times, and the second
    // and third of those must not overwrite a full stash with the empty
    // queue tail the first one left behind.
    if (repeatAllStash.isNotEmpty()) return
    val dropped = dropAutoplayTracksFromQueue()
    if (dropped.isEmpty()) return
    repeatAllStash = dropped
    repeatAllStashSeed = exoPlayer.currentMediaItem?.mediaId
}

/**
 * Puts the stashed AutoPlay tracks back when repeat-all ends.
 *
 * Refused, rather than forced, in the cases where the stash no longer
 * describes the queue: AutoPlay switched off while the loop ran, or the
 * loop played on past the track the stash was taken behind.
 */
internal fun SessionQueue.restoreAutoplayTracks() {
    val exoPlayer = player ?: return
    val stashed = repeatAllStash
    val seed = repeatAllStashSeed
    repeatAllStash = emptyList()
    repeatAllStashSeed = null
    if (stashed.isEmpty() || !autoplayEnabled(ListenTogether.state.value)) return
    if (exoPlayer.currentMediaItem?.mediaId != seed) return
    // A track the listener queued by hand during the loop is not queued
    // twice for having been in the mix before it.
    val present = (0 until exoPlayer.mediaItemCount)
        .mapTo(mutableSetOf()) { exoPlayer.getMediaItemAt(it).mediaId }
    val restored = stashed.filter { it.mediaId !in present }
    if (restored.isEmpty()) return
    exoPlayer.addMediaItems(restored)
}
