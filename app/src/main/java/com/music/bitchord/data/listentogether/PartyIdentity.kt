package com.music.bitchord.data.listentogether

/**
 * Who this install is to one party server: a chosen name and two pseudonyms.
 *
 * There is no account behind it. Both ids come from a random id made at
 * install and the install's own secret, so they stay the same on one server,
 * which is what lets a device rejoin, and cannot be matched between servers.
 */
internal data class PartyIdentity(
    val userId: String,
    val deviceId: String,
    val name: String,
) {
    companion object {
        const val MAX_NAME_LENGTH = 80

        fun of(secret: String, serverBase: String, installId: String, nickname: String): PartyIdentity {
            val deviceId = PartyPseudonyms.derive(secret, serverBase, "device:$installId")
            return PartyIdentity(
                userId = PartyPseudonyms.derive(secret, serverBase, "user:install:$installId"),
                deviceId = deviceId,
                name = nickname.trim().take(MAX_NAME_LENGTH).ifBlank { defaultName(deviceId) },
            )
        }

        /**
         * The name for somebody who chose none. It says nothing about the phone
         * or its owner, and the few characters tell two such listeners apart.
         */
        private fun defaultName(deviceId: String): String = "Listener ${deviceId.take(4).uppercase()}"
    }
}
