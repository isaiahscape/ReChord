package app.shift.player.data.listentogether

import app.shift.player.data.model.Song
import app.shift.player.data.sources.SourceConfig
import app.shift.player.data.sources.SourceTrackKeys
import app.shift.player.data.sources.TrackMatcher
import app.shift.player.data.sources.server.MediaServerHttp
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Base64
import java.util.Locale

/**
 * The name a track goes by in a party, in place of this device's own id for it.
 *
 * A device's id never leaves it. A server row's id holds a config id made
 * from the account, and a network share's holds the server's address and the
 * path of the file. Two kinds of key replace them:
 *
 *  - [SOURCE_PREFIX]: a one-way hash of the server's own id (its address when
 *    it has none), then the server's track id. Two devices on the same Jellyfin
 *    or Plex server build the same key, whichever address or account each uses,
 *    and neither learns an address from it. Its text is still `rcp1a.`, as add-on
 *    keys were, so an older version reads it as a key it does not have.
 *  - [METADATA_PREFIX]: a one-way hash of title, artist and length, for device
 *    files, SMB, WebDAV and everything else. Made from what the party is shown
 *    anyway and never from a path, which could be guessed and checked.
 *
 * Both are plain ASCII safe in a URI, and fit the server's limit on an id:
 * anything longer is cut, and a cut key matches nothing.
 */
internal object PartyTrackKeys {

    const val SOURCE_PREFIX = "rcp1a."
    const val METADATA_PREFIX = "rcp1m."

    private const val UNKNOWN_PREFIX = "rcp1u."

    /** The server cuts a `videoId` at this many bytes. */
    const val MAX_LENGTH = 128

    sealed interface Key {
        data class Source(val sourceHash: String, val trackId: String) : Key
        data class Metadata(val digest: String) : Key
    }

    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()
    private val whitespace = Regex("\\s+")
    private val plainId = Regex("[A-Za-z0-9._-]{1,$MAX_LENGTH}")
    private val address = Regex("[a-z][a-z0-9+.-]*(://|%3A%2F%2F)", RegexOption.IGNORE_CASE)

    /** An absolute path, a query, or a credential: what a server's ids should never carry, but might. */
    private val privateDetail =
        Regex("""^([/\\]|%2F|%5C|[a-z]:[/\\])|\?|(token|key|sig|auth|password)=""", RegexOption.IGNORE_CASE)

    /** The key for [song], given the sources [configs] on this device. */
    fun encode(song: Song, configs: List<SourceConfig>): String {
        val (configId, trackId) = SourceTrackKeys.parse(song.videoId) ?: return metadataKey(song)
        val config = configs.firstOrNull { it.id == configId } ?: return metadataKey(song)
        return sourceKey(identityOf(config), trackId) ?: metadataKey(song)
    }

    /**
     * The key for [trackId] on the source whose identity is [identity] (see
     * [identityOf]), or null when it cannot
     * be sent: too long, or an id that is itself an address or holds a path or a token.
     */
    fun sourceKey(identity: String, trackId: String): String? {
        if (identity.isBlank() || trackId.isBlank()) return null
        if (address.containsMatchIn(trackId) || privateDetail.containsMatchIn(trackId)) return null
        val key = SOURCE_PREFIX + sourceHash(identity) + "." + encoder.encodeToString(trackId.toByteArray())
        return key.takeIf { it.length <= MAX_LENGTH }
    }

    fun metadataKey(song: Song): String =
        metadataKey(song.title, song.artist, TrackMatcher.secondsOf(song.durationText))

    fun metadataKey(title: String, artist: String, durationSec: Int?): String {
        // Length-framed, so moving words between title and artist changes the key.
        val message = listOf(fold(title), fold(artist), durationSec?.toString().orEmpty())
            .joinToString("") { "${it.length}:$it" }
        return METADATA_PREFIX + digest("track", message)
    }

    /** What [key] says, or null for any other id, such as one from an older version. */
    fun decode(key: String): Key? = when {
        key.length > MAX_LENGTH -> null
        key.startsWith(SOURCE_PREFIX) -> {
            val hash = key.removePrefix(SOURCE_PREFIX).substringBefore('.', "")
            val trackId = runCatching {
                String(decoder.decode(key.removePrefix("$SOURCE_PREFIX$hash.")), Charsets.UTF_8)
            }.getOrNull()
            if (hash.isEmpty() || trackId.isNullOrBlank()) null else Key.Source(hash, trackId)
        }
        key.startsWith(METADATA_PREFIX) ->
            key.removePrefix(METADATA_PREFIX).takeIf { it.isNotEmpty() }?.let(Key::Metadata)
        else -> null
    }

    /**
     * The id a party track has in this device's queue until a copy is found.
     *
     * [wireId] itself while it is plain text. Anything else comes from another
     * version or another program and could read as a file, a share or an
     * server row here, so it is replaced by a hash that means nothing.
     */
    fun standInId(wireId: String): String =
        if (plainId.matches(wireId)) wireId else UNKNOWN_PREFIX + digest("unknown", wireId)

    /** The source in [configs] that [key] names, with the track's id on it. */
    fun localServer(key: String, configs: List<SourceConfig>): Pair<SourceConfig, String>? {
        val wanted = decode(key) as? Key.Source ?: return null
        val config = configs.firstOrNull { identityOf(it).isNotBlank() && sourceHash(identityOf(it)) == wanted.sourceHash }
        return config?.let { it to wanted.trackId }
    }

    /**
     * What makes two configs the same source on two phones: a media server's own
     * id (Jellyfin `Id`, Plex `machineIdentifier`), else its address.
     */
    internal fun identityOf(config: SourceConfig): String =
        config.serverId?.takeIf { it.isNotBlank() }?.let { "server:$it" }
            ?: config.baseUrl.takeIf { it.isNotBlank() }?.let(::canonicalAddress).orEmpty()

    // "addon" is the hash's salt from when these keys named add-ons. Kept on
    // purpose: changing it would change every key on the wire.
    private fun sourceHash(identity: String): String = digest("addon", identity)

    /**
     * One spelling per address: scheme and host in lower case, no default port,
     * no trailing slash. The path keeps its case, because it
     * can hold a user's token.
     */
    internal fun canonicalAddress(raw: String): String {
        val trimmed = MediaServerHttp.normalizeBase(raw)
        val url = trimmed.toHttpUrlOrNull() ?: return trimmed
        val defaultPort = if (url.scheme == "https") 443 else 80
        val port = if (url.port == defaultPort) "" else ":${url.port}"
        val query = url.encodedQuery?.let { "?$it" }.orEmpty()
        return "${url.scheme}://${url.host}$port${url.encodedPath.trimEnd('/')}$query"
    }

    private fun fold(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT).replace(whitespace, " ").trim()

    /** 128 bits of SHA-256 as 22 characters. [purpose] keeps the two kinds of hash apart. */
    private fun digest(purpose: String, message: String): String {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest("shift/party/$purpose/v1:$message".toByteArray())
        return encoder.encodeToString(hash.copyOf(16))
    }
}
