package com.music.bitchord.playback

import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.listentogether.PartyMember
import com.music.bitchord.data.listentogether.PartyPlayback
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Whether AutoPlay is on, alone and in a party. The playback service and the
 * player that draws the toggle must get the same answer.
 */
class PartyAutoplayTest {

    private fun member(id: String, host: Boolean = false, connected: Boolean = true) = PartyMember(
        memberId = id,
        displayName = id,
        isHost = host,
        connected = connected,
    )

    private fun party(
        members: List<PartyMember>,
        you: PartyMember? = members.firstOrNull(),
        partyAutoplay: Boolean = true,
        hostOnly: Boolean = false,
        code: String? = "ABC123",
    ) = ListenTogether.State(
        code = code,
        you = you,
        members = members,
        hostOnlyControl = hostOnly,
        playback = PartyPlayback(autoplayEnabled = partyAutoplay),
    )

    @Test
    fun `alone, AutoPlay is this phone's own setting`() {
        val solo = ListenTogether.State()
        assertTrue(autoplayEnabledFor(solo, localPreference = true))
        assertFalse(autoplayEnabledFor(solo, localPreference = false))
    }

    @Test
    fun `in a party, the party's setting wins over the phone's`() {
        // The bug this pins: a listener whose own switch is on, in a party that
        // has AutoPlay off. The service queues nothing, so the player must not
        // draw the toggle as on — which is what reading the preference did.
        val off = party(listOf(member("a", host = true)), partyAutoplay = false)
        assertFalse(autoplayEnabledFor(off, localPreference = true))

        // And the other direction, which is the same bug wearing a hat: tracks
        // keep appending for a listener whose own switch is off.
        val on = party(listOf(member("a", host = true)), partyAutoplay = true)
        assertTrue(autoplayEnabledFor(on, localPreference = false))
    }
}
