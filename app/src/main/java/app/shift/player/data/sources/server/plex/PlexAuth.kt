package app.shift.player.data.sources.server.plex

import app.shift.player.data.sources.server.MediaServerException
import app.shift.player.data.sources.server.MediaServerHttp
import app.shift.player.data.sources.server.ServerConnection
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * Signing in with a Plex account, and finding the account's servers.
 *
 * The only code in the app that talks to plex.tv, and only for these two
 * things (project rule; `RemovedPlatformsTest` keeps the name in this file).
 * Music never comes from plex.tv: once a server is chosen, everything goes to
 * that server's own address. Someone who wants no plex.tv contact at all uses
 * "Use a server token" instead, which never calls this.
 *
 * The PIN flow, from Plex's forum guide "Authenticating with Plex":
 * `POST https://plex.tv/api/v2/pins?strong=true` gives an id and a code; the
 * listener opens `https://app.plex.tv/auth#?clientID=…&code=…` and signs in
 * there; `GET https://plex.tv/api/v2/pins/{id}` answers with the account token
 * once they have. `GET /api/v2/user` names the account and
 * `GET /api/v2/resources` lists its servers, each with its own access token
 * and addresses. Shift never sees the Plex password.
 */
object PlexAuth {

    private const val PLEX_TV = "https://plex.tv"
    private const val AUTH_PAGE = "https://app.plex.tv/auth"

    /** A PIN waiting to be approved: [code] goes in the sign-in page, [id] is polled. */
    data class Pin(val id: Long, val code: String)

    data class Account(val id: String, val name: String)

    /** One Plex Media Server the account can use. */
    data class Server(
        val name: String,
        val machineId: String,
        /** The token for this server, which is not the account's own. */
        val accessToken: String,
        val connections: List<ServerConnection>,
        val owned: Boolean,
    )

    suspend fun startPin(clientId: String, appVersion: String): Pin {
        val body = MediaServerHttp.post(
            MediaServerHttp.url(PLEX_TV, "api/v2/pins", mapOf("strong" to "true")),
            PlexClient.headers(clientId, appVersion, token = null),
        )
        val pin = decode(body, PxPin.serializer())
        val id = pin.id ?: throw MediaServerException("Plex sign-in did not start")
        val code = pin.code?.takeIf { it.isNotBlank() } ?: throw MediaServerException("Plex sign-in did not start")
        return Pin(id, code)
    }

    /** The page the listener signs in on, in their browser. */
    fun signInPage(clientId: String, pin: Pin): String =
        // Plex reads these from the fragment, so they are built by hand and
        // each value encoded on its own.
        AUTH_PAGE + "#?clientID=" + encode(clientId) +
            "&code=" + encode(pin.code) +
            "&context%5Bdevice%5D%5Bproduct%5D=" + encode(PlexClient.PRODUCT)

    /** The account token once the PIN is approved, null while it is still waiting. Throws once it has expired. */
    suspend fun pinToken(clientId: String, appVersion: String, pin: Pin): String? {
        val body = MediaServerHttp.get(
            MediaServerHttp.url(PLEX_TV, "api/v2/pins/${pin.id}"),
            PlexClient.headers(clientId, appVersion, token = null),
        )
        return decode(body, PxPin.serializer()).authToken?.takeIf { it.isNotBlank() }
    }

    suspend fun account(clientId: String, appVersion: String, token: String): Account {
        val body = MediaServerHttp.get(MediaServerHttp.url(PLEX_TV, "api/v2/user"), PlexClient.headers(clientId, appVersion, token))
        val user = decode(body, PxAccount.serializer())
        val id = user.uuid?.takeIf { it.isNotBlank() } ?: user.id?.toString()
            ?: throw MediaServerException("Sign-in refused", rejected = true)
        return Account(id, user.username?.ifBlank { null } ?: user.title.orEmpty())
    }

    /** The account's Plex Media Servers, owned ones first. */
    suspend fun servers(clientId: String, appVersion: String, token: String): List<Server> {
        val body = MediaServerHttp.get(
            MediaServerHttp.url(PLEX_TV, "api/v2/resources", mapOf("includeHttps" to "1", "includeRelay" to "1")),
            PlexClient.headers(clientId, appVersion, token),
        )
        return decode(body, ListSerializer(PxResource.serializer())).mapNotNull(::serverOf)
            .sortedByDescending { it.owned }
    }

    internal fun serverOf(resource: PxResource): Server? {
        if (resource.provides?.split(',')?.any { it.trim() == "server" } != true) return null
        val machineId = resource.clientIdentifier?.takeIf { it.isNotBlank() } ?: return null
        val connections = resource.connections.mapNotNull { connection ->
            val uri = connection.uri?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return@mapNotNull null
            ServerConnection(uri = MediaServerHttp.normalizeBase(uri), local = connection.local, relay = connection.relay)
        }
        if (connections.isEmpty()) return null
        return Server(
            name = resource.name?.ifBlank { null } ?: machineId,
            machineId = machineId,
            accessToken = resource.accessToken.orEmpty(),
            connections = connections,
            owned = resource.owned,
        )
    }

    private fun encode(value: String): String =
        "https://x/".toHttpUrl().newBuilder().addQueryParameter("v", value).build().encodedQuery!!.removePrefix("v=")

    private fun <T> decode(body: String, serializer: KSerializer<T>): T = try {
        MediaServerHttp.json.decodeFromString(serializer, body)
    } catch (e: Exception) {
        throw MediaServerException("Plex's answer could not be read")
    }
}
