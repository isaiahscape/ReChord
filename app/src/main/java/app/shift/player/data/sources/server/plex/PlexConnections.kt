package app.shift.player.data.sources.server.plex

import app.shift.player.data.sources.cleartextPermitted
import app.shift.player.data.sources.server.MediaServerException
import app.shift.player.data.sources.server.MediaServerHttp
import app.shift.player.data.sources.server.ServerConnection
import kotlinx.coroutines.CancellationException

/**
 * Which of a Plex server's addresses to use.
 *
 * Plex's account service lists every way to reach a server: its address on the home
 * network, over https (`*.plex.direct`) and plain http; its public address;
 * and Plex's relay. The first that answers is used, in the order a listener
 * would want: at home the home address, away the public one, the relay last
 * and only when allowed (it is slow and run by Plex). Asked again when the
 * address in use stops answering, as when the phone leaves home Wi-Fi.
 */
object PlexConnections {

    /** [connections] in the order they are tried; relays only when [allowRelay]. */
    fun order(
        connections: List<ServerConnection>,
        allowRelay: Boolean,
        cleartextOk: (String) -> Boolean = ::cleartextPermitted,
    ): List<ServerConnection> {
        fun rank(c: ServerConnection): Int = when {
            c.relay -> 4
            c.local && c.uri.startsWith("https://") -> 0
            c.local -> 1
            c.uri.startsWith("https://") -> 2
            else -> 3
        }
        return connections
            .filter { allowRelay || !it.relay }
            .filter { it.uri.startsWith("https://") || cleartextOk(it.uri) }
            .distinctBy { it.uri }
            .sortedBy(::rank)
    }

    /**
     * The first of [connections] whose server answers as [machineId], or null
     * when none does. Each try is short: a dead address should cost seconds,
     * not the full timeout.
     */
    suspend fun choose(
        connections: List<ServerConnection>,
        allowRelay: Boolean,
        machineId: String,
        headers: Map<String, String>,
    ): ServerConnection? {
        for (connection in order(connections, allowRelay)) {
            val answered = try {
                PlexClient.identity(connection.uri, headers, quick = true) == machineId
            } catch (e: CancellationException) {
                throw e
            } catch (e: MediaServerException) {
                false
            }
            if (answered) return connection
        }
        return null
    }

    /** Whether [uri] is one of [connections]' relays. */
    fun isRelay(connections: List<ServerConnection>, uri: String): Boolean =
        connections.any { it.relay && MediaServerHttp.normalizeBase(it.uri) == MediaServerHttp.normalizeBase(uri) }
}
