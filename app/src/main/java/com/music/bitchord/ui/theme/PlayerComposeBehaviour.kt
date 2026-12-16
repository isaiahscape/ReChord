package com.music.bitchord.ui.theme

import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.ComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.text.AndroidComposeUiTextFlags
import androidx.compose.ui.text.ExperimentalTextApi

/**
 * Holds Compose to how it handled touch, borders and line height in 1.10, the
 * version Now Playing was built and tuned on. [PlayerTheme] can pin colours and
 * type, but these are switches for the whole process, so every screen gets them.
 *
 * Compose removes such switches after a few releases: when one stops compiling,
 * read what it guarded before deleting it, and try the player by hand.
 */
object PlayerComposeBehaviour {

    /** Before anything is composed: Compose reads these as it goes. */
    @OptIn(
        ExperimentalFoundationApi::class,
        ExperimentalComposeUiApi::class,
        ExperimentalTextApi::class,
    )
    fun pin() {
        // A drag that began on the down takes every later move before the content
        // sees it. guardSheetFromContentTouches relies on the content going
        // first; without this the player collapses mid-scroll in lyrics and queue.
        ComposeFoundationFlags.isDraggableInitialPassConsumptionFixEnabled = false
        ComposeFoundationFlags.isDraggableZeroDeltaConsumptionEnabled = false

        // How fast a swipe is judged to be. The player's own swipes and the
        // mini player's pull were measured against these sums.
        ComposeFoundationFlags.isDraggableVelocityTrackerFixEnabled = false
        ComposeFoundationFlags.isDragNodeOffsetDoubleCountingFixEnabled = false
        ComposeUiFlags.isVelocityTrackerMinSampleSizeFixEnabled = false
        ComposeUiFlags.isTriggerMoveEventsWhenLocationHasNotChangedEnabled = false

        // Hairline rims around the glass, and the height of one-line text.
        ComposeFoundationFlags.isNewBorderImplementationEnabled = false
        AndroidComposeUiTextFlags.isSingleLineLineHeightOptimizationEnabled = false
    }
}
