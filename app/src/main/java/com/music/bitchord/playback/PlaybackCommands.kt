package com.music.bitchord.playback

// The session commands the app, its widgets and the watch send to PlaybackService.

/** Session command used by both the player UI and the media notification. */
const val ACTION_TOGGLE_AUTOPLAY = "com.music.bitchord.action.TOGGLE_AUTOPLAY"

const val ACTION_PRUNE_ARTIST_AUTOPLAY = "com.music.bitchord.action.PRUNE_ARTIST_AUTOPLAY"

const val EXTRA_PRUNE_ARTIST_KEY = "com.music.bitchord.extra.PRUNE_ARTIST_KEY"

/** Session command used by album/playlist playback to install a bounded context. */
const val ACTION_START_BOUNDED_CONTEXT = "com.music.bitchord.action.START_BOUNDED_CONTEXT"

const val ACTION_CLEAR_BOUNDED_CONTEXT = "com.music.bitchord.action.CLEAR_BOUNDED_CONTEXT"

const val EXTRA_BOUNDED_CONTEXT_SONGS = "bitchord.boundedContext.songs"

const val EXTRA_BOUNDED_CONTEXT_START_INDEX = "bitchord.boundedContext.startIndex"

const val EXTRA_BOUNDED_CONTEXT_SOURCE_TITLE = "bitchord.boundedContext.sourceTitle"

const val EXTRA_BOUNDED_CONTEXT_SOURCE_TYPE = "bitchord.boundedContext.sourceType"

const val EXTRA_BOUNDED_CONTEXT_SOURCE_ID = "bitchord.boundedContext.sourceId"

const val EXTRA_BOUNDED_CONTEXT_CONTINUATION = "bitchord.boundedContext.continuation"

const val ACTION_TOGGLE_FAVORITE = "com.music.bitchord.action.TOGGLE_FAVORITE"

/** Session command used by the media notification's and the 4×1 widget's Shuffle button. */
const val ACTION_TOGGLE_SHUFFLE = "com.music.bitchord.action.TOGGLE_SHUFFLE"

/** Session commands bracketing an explicit radio queue replacement. */
const val ACTION_BEGIN_RADIO_QUEUE = "com.music.bitchord.action.BEGIN_RADIO_QUEUE"

const val ACTION_COMMIT_RADIO_QUEUE = "com.music.bitchord.action.COMMIT_RADIO_QUEUE"

/**
 * Session command marking the span of a queue drag in the UI — see
 * [PartySync.beginQueueDrag]. Dragging a queue row sends a [Player.moveMediaItem]
 * per neighbour it crosses, same as before; what this brackets is only the
 * party publish those moves would otherwise trigger one at a time, so a jam
 * hears about the reorder once, when the row is dropped, not mid-drag.
 */
const val ACTION_QUEUE_DRAG = "com.music.bitchord.action.QUEUE_DRAG"

const val EXTRA_QUEUE_DRAG_ACTIVE = "bitchord.queueDrag.active"

/** Move an existing queue occurrence without resolving or copying its media source. */
const val ACTION_QUEUE_MOVE_TO_USER = "com.music.bitchord.action.QUEUE_MOVE_TO_USER"

const val EXTRA_QUEUE_MOVE_INDEX = "bitchord.queueMove.index"

const val EXTRA_QUEUE_MOVE_ENTRY = "bitchord.queueMove.entry"

const val EXTRA_QUEUE_MOVE_MEDIA = "bitchord.queueMove.media"

/**
 * Play a history row again from the queue screen, keeping later history as
 * history. Takes the same index/entry/media extras as [ACTION_QUEUE_MOVE_TO_USER].
 */
const val ACTION_QUEUE_REPLAY_HISTORY = "com.music.bitchord.action.QUEUE_REPLAY_HISTORY"
