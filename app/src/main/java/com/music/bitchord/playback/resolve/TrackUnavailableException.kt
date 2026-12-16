package com.music.bitchord.playback.resolve

import java.io.IOException

/**
 * This track can never be played, however often it is asked for: it belongs to
 * a music service the app no longer streams from, and no copy of it is saved.
 *
 * A type of its own so that the load policy does not retry it and recovery
 * moves past the track at once, where any other failure is worth another go.
 *
 * [mediaId] says which track. The player opens the next one while the current is
 * still playing, so the two are not always the same.
 */
internal class TrackUnavailableException(val mediaId: String?) :
    IOException("No saved copy of ${mediaId ?: "this track"}, and no source it can be streamed from")

/**
 * The [TrackUnavailableException] somewhere in [error]'s causes, or null.
 *
 * Unwrapped by hand because the exception has been through Media3's loader by
 * the time anyone asks: `ExoPlaybackException` wrapping
 * `Loader.UnexpectedLoaderException` wrapping what the resolver threw. The
 * coroutine machinery may add one; nothing nests deeper than the limit here.
 */
internal fun trackUnavailableIn(error: Throwable?): TrackUnavailableException? =
    generateSequence(error) { it.cause }.take(8).firstNotNullOfOrNull { it as? TrackUnavailableException }

/** Whether [error] rules out some other track than [currentId], the one the player is on. */
internal fun unavailableAhead(error: Throwable?, currentId: String?): Boolean =
    trackUnavailableIn(error)?.mediaId.let { it != null && it != currentId }
