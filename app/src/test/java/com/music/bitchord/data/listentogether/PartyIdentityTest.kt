package com.music.bitchord.data.listentogether

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PartyIdentityTest {

    private val secret = "a".repeat(64)

    private fun identity(server: String = "https://party.example.org", name: String = "") =
        PartyIdentity.of(secret, server, "install-1", name)

    @Test
    fun `the same install is the same member whatever it is called`() {
        val before = identity(name = "Ada")
        val after = identity(name = "Grace")

        assertEquals(before.userId, after.userId)
        assertEquals(before.deviceId, after.deviceId)
        assertEquals("Grace", after.name)
    }

    @Test
    fun `the device id is the one earlier versions sent`() {
        assertEquals(
            PartyPseudonyms.derive(secret, "https://party.example.org", "device:install-1"),
            identity().deviceId,
        )
    }

    @Test
    fun `two servers cannot match their ids, and the install id is in none of them`() {
        val one = identity()
        val two = identity(server = "https://other.example.org")

        assertNotEquals(one.userId, two.userId)
        assertNotEquals(one.deviceId, two.deviceId)
        assertNotEquals(one.userId, one.deviceId)
        assertFalse(one.toString().contains("install-1"))
    }

    @Test
    fun `no name chosen gives a neutral one that stays the same`() {
        assertTrue(identity(name = "  ").name.matches(Regex("Listener [0-9A-F]{4}")))
        assertEquals(identity().name, identity().name)
    }
}
