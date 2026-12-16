package com.music.bitchord.playback.session

import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import com.music.bitchord.R
import com.music.bitchord.data.OfflinePlaylists
import com.music.bitchord.playback.QueueShuffle
import com.music.bitchord.playback.toSong

/** What [SessionButtons] needs from the player's owner, on the main thread. */
internal interface SessionButtonsHost {
        val player: ExoPlayer?
        val mediaSession: MediaLibrarySession?
}

/**
 * The buttons the notification, the car and other controllers show for the
 * playing track.
 */
internal class SessionButtons(host: SessionButtonsHost) : SessionButtonsHost by host {

    /**
     * Whether Like is offered for [item] — the player's own rule, so no surface
     * shows a heart the player doesn't: a local file or a download is liked
     * into the device's own Liked playlist (see [OfflinePlaylists]), and
     * nothing else has a place to record it.
     */
    fun canLike(item: MediaItem?): Boolean = item != null && item.toSong().localUri != null

    /** Whether [item] is in the device's Liked playlist. */
    fun isLiked(item: MediaItem?): Boolean =
        item?.toSong()?.takeIf { it.localUri != null }?.let(OfflinePlaylists::isLiked) == true

    /** Favorite and Shuffle: the actions every surface shows. */
    private fun buttons(): List<CommandButton> {
        val liked = isLiked(player?.currentMediaItem)
        // The icon constant tells controllers like Android Auto what the button
        // means; the custom drawable swaps Material's sharp star for the
        // player's rounded one on the notification itself.
        val favorite = if (!canLike(player?.currentMediaItem)) null else CommandButton.Builder(
            if (liked) CommandButton.ICON_STAR_FILLED else CommandButton.ICON_STAR_UNFILLED,
        )
            .setCustomIconResId(if (liked) R.drawable.ic_notification_star_filled else R.drawable.ic_notification_star)
            .setSessionCommand(SessionCommands.favoriteCommand)
            .setDisplayName("Favorite")
            .build()
        val shuffleEnabled = QueueShuffle.enabled.value
        val shuffle = CommandButton.Builder(
            if (shuffleEnabled) {
                CommandButton.ICON_SHUFFLE_ON
            } else {
                CommandButton.ICON_SHUFFLE_OFF
            },
        )
            // The player's own crossed strands, as with the star above; Previous
            // and Next follow it through res/drawable-anydpi-v4/media3_icon_*.
            .setCustomIconResId(
                if (shuffleEnabled) R.drawable.ic_notification_shuffle else R.drawable.ic_notification_shuffle_off,
            )
            .setSessionCommand(SessionCommands.shuffleCommand)
            .setDisplayName(if (shuffleEnabled) "Shuffle off" else "Shuffle on")
            .build()
        return listOfNotNull(favorite, shuffle)
    }

    /** Pushes the current button state to every surface. */
    fun refreshCustomLayouts() {
        val session = mediaSession ?: return
        val buttons = buttons()
        session.setCustomLayout(buttons)
        // The broadcast reaches the notification controller and the platform
        // session too, but only this per-controller call republishes the
        // platform playback state straight away.
        session.getMediaNotificationControllerInfo()?.let { session.setCustomLayout(it, buttons) }
    }

    /** Android Auto / Automotive controllers currently connected to the session. */
    val carControllers = mutableSetOf<MediaSession.ControllerInfo>()
}
