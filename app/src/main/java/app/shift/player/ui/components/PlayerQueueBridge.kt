package app.shift.player.ui.components

/**
 * Neutral bridge that lets the player screen ask the host app to open the
 * shared pop-up queue sheet without coupling `/ui/player/` to app chrome.
 */
object PlayerQueueBridge {
    @Volatile
    private var openHandler: (() -> Unit)? = null

    @Volatile
    private var closeHandler: (() -> Unit)? = null

    @Volatile
    private var dismissPlayerHandler: (() -> Unit)? = null

    fun attach(
        onOpen: () -> Unit,
        onClose: () -> Unit,
        onDismissPlayer: () -> Unit = {},
    ) {
        openHandler = onOpen
        closeHandler = onClose
        dismissPlayerHandler = onDismissPlayer
    }

    fun detach() {
        openHandler = null
        closeHandler = null
        dismissPlayerHandler = null
    }

    fun open(): Boolean {
        val handler = openHandler ?: return false
        handler()
        return true
    }

    fun close() {
        closeHandler?.invoke()
    }

    fun dismissPlayer() {
        dismissPlayerHandler?.invoke()
    }
}
