package app.shift.player.data.sources.server

import app.shift.player.data.sources.SourceKind
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/**
 * The config id of a media server, made from the server and the account
 * rather than drawn at random.
 *
 * A track from a server is saved as `src:<configId>::<itemId>` in playlists,
 * likes and history. With a random id, removing and re-adding the server, or
 * restoring a backup on a new phone, would leave every saved row pointing at an
 * id nothing answers to. Derived this way, the same account on the same server
 * always gets the same id back, on any phone running Shift, which also lets two
 * listeners on one server share exact tracks in Listen Together.
 */
object MediaServerIds {

    fun configId(kind: SourceKind, serverId: String, userId: String): String {
        if (serverId.isBlank() || userId.isBlank()) return UUID.randomUUID().toString()
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("${kind.name}:$serverId:$userId".toByteArray())
        val hex = digest.take(8).joinToString("") { "%02x".format(Locale.ROOT, it) }
        return "${prefix(kind)}-$hex"
    }

    /**
     * The account id for a Plex server reached with a typed-in token, which
     * has no account to name: the token's own fingerprint, so the same token
     * gives the same config id again. Never the token itself.
     */
    fun tokenAccountId(token: String): String {
        if (token.isBlank()) return "open"
        val digest = MessageDigest.getInstance("SHA-256").digest("plex-token:$token".toByteArray())
        return "t-" + digest.take(8).joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    private fun prefix(kind: SourceKind) = when (kind) {
        SourceKind.JELLYFIN -> "jf"
        SourceKind.PLEX -> "px"
        SourceKind.ADDON -> "ad"
    }
}
