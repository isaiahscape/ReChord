package app.shift.player.data.sources.server.jellyfin

import app.shift.player.data.sources.server.MediaServerException
import app.shift.player.data.sources.server.MediaServerHttp
import app.shift.player.data.sources.server.ServerInfo
import app.shift.player.data.sources.server.ServerSession
import java.security.MessageDigest
import java.util.Locale

/**
 * Signing in to a Jellyfin server, before there is a source to hold the session.
 *
 * Endpoints, from Jellyfin's OpenAPI document: `GET /System/Info/Public`,
 * `POST /Users/AuthenticateByName` (`{"Username","Pw"}`), and Quick Connect:
 * `GET /QuickConnect/Enabled`, `POST /QuickConnect/Initiate`,
 * `GET /QuickConnect/Connect?secret=`, `POST /Users/AuthenticateWithQuickConnect`.
 *
 * The password goes to the server once, in the request body, and is not kept.
 */
object JellyfinAuth {

    private const val CLIENT = "Shift"

    /** The `Authorization` header value Jellyfin reads; [token] is null before sign-in. */
    fun header(deviceId: String, appVersion: String, token: String? = null): String = buildString {
        append("MediaBrowser Client=\"").append(CLIENT)
        append("\", Device=\"").append(quoteSafe(deviceName()))
        append("\", DeviceId=\"").append(quoteSafe(deviceId))
        append("\", Version=\"").append(quoteSafe(appVersion)).append('"')
        if (token != null) append(", Token=\"").append(quoteSafe(token)).append('"')
    }

    /**
     * A device id for a new sign-in: this install's id mixed with a fresh
     * value, so two accounts on one phone each keep their own session.
     */
    fun newDeviceId(installId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$installId:${java.util.UUID.randomUUID()}".toByteArray())
        return digest.take(16).joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    suspend fun serverInfo(baseUrl: String, deviceId: String, appVersion: String): ServerInfo {
        val base = MediaServerHttp.normalizeBase(baseUrl)
        val body = MediaServerHttp.get(MediaServerHttp.url(base, "System/Info/Public"), anonymous(deviceId, appVersion))
        val info = decode(body, JfPublicSystemInfo.serializer())
        val id = info.id?.takeIf { it.isNotBlank() } ?: throw MediaServerException("That address is not a Jellyfin server")
        return ServerInfo(id = id, name = info.serverName?.ifBlank { null } ?: base, version = info.version)
    }

    suspend fun signIn(baseUrl: String, deviceId: String, appVersion: String, username: String, password: String): ServerSession {
        val base = MediaServerHttp.normalizeBase(baseUrl)
        val payload = MediaServerHttp.json.encodeToString(JfAuthenticateByName.serializer(), JfAuthenticateByName(username, password))
        val body = MediaServerHttp.post(MediaServerHttp.url(base, "Users/AuthenticateByName"), anonymous(deviceId, appVersion), payload)
        return sessionOf(decode(body, JfAuthenticationResult.serializer()), deviceId)
    }

    suspend fun quickConnectEnabled(baseUrl: String, deviceId: String, appVersion: String): Boolean {
        val base = MediaServerHttp.normalizeBase(baseUrl)
        return runCatching {
            MediaServerHttp.get(MediaServerHttp.url(base, "QuickConnect/Enabled"), anonymous(deviceId, appVersion))
                .trim().equals("true", ignoreCase = true)
        }.getOrDefault(false)
    }

    /** Starts Quick Connect: the code to show and the secret to poll with. */
    suspend fun quickConnectStart(baseUrl: String, deviceId: String, appVersion: String): Pair<String, String> {
        val base = MediaServerHttp.normalizeBase(baseUrl)
        val body = MediaServerHttp.post(MediaServerHttp.url(base, "QuickConnect/Initiate"), anonymous(deviceId, appVersion))
        val result = decode(body, JfQuickConnectResult.serializer())
        val code = result.code?.takeIf { it.isNotBlank() } ?: throw MediaServerException("Quick Connect did not start")
        val secret = result.secret?.takeIf { it.isNotBlank() } ?: throw MediaServerException("Quick Connect did not start")
        return code to secret
    }

    /** Whether the code has been approved on the server yet. */
    suspend fun quickConnectApproved(baseUrl: String, deviceId: String, appVersion: String, secret: String): Boolean {
        val base = MediaServerHttp.normalizeBase(baseUrl)
        val body = MediaServerHttp.get(
            MediaServerHttp.url(base, "QuickConnect/Connect", mapOf("secret" to secret)),
            anonymous(deviceId, appVersion),
        )
        return decode(body, JfQuickConnectResult.serializer()).authenticated
    }

    suspend fun quickConnectFinish(baseUrl: String, deviceId: String, appVersion: String, secret: String): ServerSession {
        val base = MediaServerHttp.normalizeBase(baseUrl)
        val payload = MediaServerHttp.json.encodeToString(JfQuickConnectSecret.serializer(), JfQuickConnectSecret(secret))
        val body = MediaServerHttp.post(MediaServerHttp.url(base, "Users/AuthenticateWithQuickConnect"), anonymous(deviceId, appVersion), payload)
        return sessionOf(decode(body, JfAuthenticationResult.serializer()), deviceId)
    }

    private fun sessionOf(result: JfAuthenticationResult, deviceId: String): ServerSession {
        val token = result.accessToken?.takeIf { it.isNotBlank() } ?: throw MediaServerException("Sign-in refused", rejected = true)
        val user = result.user ?: throw MediaServerException("Sign-in refused", rejected = true)
        val userId = user.id?.takeIf { it.isNotBlank() } ?: throw MediaServerException("Sign-in refused", rejected = true)
        return ServerSession(
            token = token,
            userId = userId,
            userName = user.name.orEmpty(),
            serverId = result.serverId.orEmpty(),
            allowDownloads = user.policy?.enableContentDownloading ?: true,
            deviceId = deviceId,
        )
    }

    private fun anonymous(deviceId: String, appVersion: String) = mapOf("Authorization" to header(deviceId, appVersion))

    private fun <T> decode(body: String, serializer: kotlinx.serialization.KSerializer<T>): T = try {
        MediaServerHttp.json.decodeFromString(serializer, body)
    } catch (e: Exception) {
        throw MediaServerException("The server's answer could not be read")
    }

    private fun deviceName(): String =
        runCatching { android.os.Build.MODEL }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Android"

    /** Header values are quoted; a quote or line break inside one would end it early. */
    private fun quoteSafe(value: String) = value.replace("\"", "").replace("\r", "").replace("\n", "")
}
