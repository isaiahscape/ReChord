package app.shift.player.playback

// The session commands the app, its widgets and the watch send to PlaybackService.

/** Session command used by album/playlist playback to install a bounded context. */
const val ACTION_START_BOUNDED_CONTEXT = "app.shift.player.action.START_BOUNDED_CONTEXT"

const val ACTION_CLEAR_BOUNDED_CONTEXT = "app.shift.player.action.CLEAR_BOUNDED_CONTEXT"

const val EXTRA_BOUNDED_CONTEXT_SONGS = "shift.boundedContext.songs"

const val EXTRA_BOUNDED_CONTEXT_START_INDEX = "shift.boundedContext.startIndex"

const val EXTRA_BOUNDED_CONTEXT_SOURCE_TITLE = "shift.boundedContext.sourceTitle"

const val EXTRA_BOUNDED_CONTEXT_SOURCE_TYPE = "shift.boundedContext.sourceType"

const val EXTRA_BOUNDED_CONTEXT_SOURCE_ID = "shift.boundedContext.sourceId"

const val EXTRA_BOUNDED_CONTEXT_CONTINUATION = "shift.boundedContext.continuation"

const val ACTION_TOGGLE_FAVORITE = "app.shift.player.action.TOGGLE_FAVORITE"

/** Session command used by the media notification's and the 4×1 widget's Shuffle button. */
const val ACTION_TOGGLE_SHUFFLE = "app.shift.player.action.TOGGLE_SHUFFLE"

/**
 * Session command marking the span of a queue drag in the UI — see
 * [PartySync.beginQueueDrag]. Dragging a queue row sends a [Player.moveMediaItem]
 * per neighbour it crosses, same as before; what this brackets is only the
 * party publish those moves would otherwise trigger one at a time, so a jam
 * hears about the reorder once, when the row is dropped, not mid-drag.
 */
const val ACTION_QUEUE_DRAG = "app.shift.player.action.QUEUE_DRAG"

const val EXTRA_QUEUE_DRAG_ACTIVE = "shift.queueDrag.active"

/** Move an existing queue occurrence without resolving or copying its media source. */
const val ACTION_QUEUE_MOVE_TO_USER = "app.shift.player.action.QUEUE_MOVE_TO_USER"

const val EXTRA_QUEUE_MOVE_INDEX = "shift.queueMove.index"

const val EXTRA_QUEUE_MOVE_ENTRY = "shift.queueMove.entry"

const val EXTRA_QUEUE_MOVE_MEDIA = "shift.queueMove.media"

/**
 * Play a history row again from the queue screen, keeping later history as
 * history. Takes the same index/entry/media extras as [ACTION_QUEUE_MOVE_TO_USER].
 */
const val ACTION_QUEUE_REPLAY_HISTORY = "app.shift.player.action.QUEUE_REPLAY_HISTORY"
