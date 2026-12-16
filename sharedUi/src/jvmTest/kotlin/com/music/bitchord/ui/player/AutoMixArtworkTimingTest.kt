package com.music.bitchord.ui.player

import com.music.bitchord.data.model.QueueEntryIdentity
import com.music.bitchord.playback.AutoMixArtworkTuning
import com.music.bitchord.playback.AutoMixArtworkWindow
import com.music.bitchord.playback.AutoMixVisualPhase
import com.music.bitchord.playback.AutoMixVisualState
import com.music.bitchord.playback.AutoMixVisualTrack
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AutoMixArtworkTimingTest {
    private val outgoing = QueueEntryIdentity("a", null, 0)
    private val incoming = QueueEntryIdentity("b", null, 0)
    private val visual = AutoMixVisualState(
        1L,
        AutoMixVisualTrack(outgoing, 0, null),
        AutoMixVisualTrack(incoming, 1, null),
    )

    @Test
    fun disablingArtworkRejectsTheHeldGenerationButNotTheNextMix() {
        val disabled = AutoMixArtworkGate(enabled = false, skipThrough = visual.generation)
        assertFalse(disabled.allows(visual.generation))
        val enabled = disabled.copy(enabled = true)
        assertFalse(enabled.allows(visual.generation))
        assertTrue(enabled.allows(visual.generation + 1))
    }

    @Test
    fun revealProgressMovesBetweenControllerSamplesButIsCappedAhead() {
        val sampled = visual.copy(
            phase = AutoMixVisualPhase.MIXING,
            audioSeconds = 1.0,
            artworkWindow = AutoMixArtworkWindow(0.0, 2.0),
            artworkProgress = 0.5f,
            sampledAtNanos = 1_000_000_000L,
        )
        assertEquals(0.5f, sampled.artworkProgressAt(1_000_000_000L))
        // 10ms after the sample: 0.01s of a 2s window further on.
        assertEquals(0.505f, sampled.artworkProgressAt(1_010_000_000L), 1e-4f)
        // A stalled controller cannot carry it more than the cap ahead.
        val capped = 0.5f + (AutoMixArtworkTuning.MAX_PROGRESS_EXTRAPOLATION_SECONDS / 2.0).toFloat()
        assertEquals(capped, sampled.artworkProgressAt(5_000_000_000L), 1e-4f)
        // Never behind the sample, and untouched without a window or once cancelled.
        assertEquals(0.5f, sampled.artworkProgressAt(500_000_000L))
        assertEquals(0.5f, sampled.copy(phase = AutoMixVisualPhase.CANCELLED).artworkProgressAt(1_010_000_000L))
    }

    @Test
    fun skippingOntoTheMixShortensThePrepareLeadInsteadOfDroppingTheDissolve() {
        val t = AutoMixArtworkTuning
        // Armed long ago: the usual lag and full window.
        val settled = requireNotNull(t.windowAfter(10.0, 20.0, preparedForSeconds = 5.0))
        assertEquals(10.0 + t.START_LAG_AFTER_SWAP, settled.startSeconds, 1e-9)
        assertEquals(t.WINDOW_SECONDS, settled.endSeconds - settled.startSeconds, 1e-9)
        // Just armed with room: waits out the whole prepare lead.
        val lead = requireNotNull(t.windowAfter(10.0, 20.0, preparedForSeconds = 0.0))
        assertEquals(10.0 + t.MIN_PREPARE_LEAD_SECONDS, lead.startSeconds, 1e-9)
        // Just armed by a skip with little overlap left: the lead gives way, the dissolve stays.
        val skipped = requireNotNull(t.windowAfter(10.0, 11.5, preparedForSeconds = 0.0))
        assertEquals(11.5, skipped.endSeconds, 1e-9)
        assertEquals(t.MIN_WINDOW_SECONDS, skipped.endSeconds - skipped.startSeconds, 1e-9)
        assertTrue(skipped.startSeconds >= 10.0)
        // Only an overlap shorter than a minimum window cuts.
        assertNull(t.windowAfter(10.0, 10.0 + t.MIN_WINDOW_SECONDS - 0.01, preparedForSeconds = 0.0))
    }
}
