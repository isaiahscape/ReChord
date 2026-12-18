package app.shift.player.data.sources

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import app.shift.player.BuildConfig
import app.shift.player.auth.EncryptedPrefs
import app.shift.player.data.sources.server.MediaServerHttp
import app.shift.player.data.sources.server.MediaServerIds
import app.shift.player.data.sources.server.MediaServerSource
import app.shift.player.data.sources.server.MediaServerTokens
import app.shift.player.data.sources.server.ServerSession
import app.shift.player.data.sources.server.jellyfin.JellyfinClient
import app.shift.player.data.sources.server.plex.PlexClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import app.shift.player.data.TrackLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

/**
 * One configured source: which protocol, which server.
 *
 * Stored in encrypted prefs — [baseUrl] can carry the user's own token, and is
 * not something to leave sitting in plain-text SharedPreferences on a device
 * someone else might get into.
 */
@Serializable
data class SourceConfig(
    val id: String = UUID.randomUUID().toString(),
    val kind: SourceKind,
    /** What the user called it. Blank falls back to the server's host, or the kind's own label. */
    val label: String = "",
    val baseUrl: String = "",
    val enabled: Boolean = true,
    /**
     * Whether the server lets this account download files (Jellyfin's user
     * policy). A download walks only the sources that allow it.
     *
     * Entries stored by older versions may also carry an addon's manifest
     * policy (`checkValidLossless`, `qualityOptions`, `pickedQuality`); those
     * keys are ignored on reading.
     */
    val allowDownloads: Boolean = true,
    /** A media server's own id (Jellyfin `Id`, Plex `machineIdentifier`). */
    val serverId: String? = null,
    /** The account signed in on a media server, shown on the sources screen. Never a password. */
    val userName: String? = null,
    /** Whether plays are reported back to a media server, so its play counts stay right. */
    val reportPlays: Boolean = true,
    /** Whether a Plex server may be reached through Plex's relay when nothing direct answers. */
    val allowRelay: Boolean = true,
) {
    /** This config without the switches a source reads live, which change nothing about where it points. */
    internal fun withPolicyOf(other: SourceConfig) =
        copy(
            allowDownloads = other.allowDownloads,
            // Read live by the play reporter; switching it is no reason to drop a warm source.
            reportPlays = other.reportPlays,
        )

    /** What the sources screen and the player show. Never blank. */
    val displayName: String
        get() = label.ifBlank {
            baseUrl.takeIf { it.isNotBlank() }
                ?.let { runCatching { Uri.parse(it).host }.getOrNull() }
                ?: kind.label
        }

    /**
     * Whether this has enough filled in to be worth contacting at all. A media
     * server also needs a stored sign-in; one signed out of is left out of
     * playback and downloads until it is signed in to again.
     */
    val isComplete: Boolean
        get() = (!kind.needsServer || baseUrl.isNotBlank()) &&
            (!kind.isMediaServer || MediaServerTokens.session(id) != null)
}

/**
 * The user's own sources, asked in the order they put them in. None ships with
 * the app: with no server configured the list is empty and only local files,
 * network shares and downloads play.
 */
object SourceRegistry {

    private const val TAG = "Shift"

    private lateinit var prefs: SharedPreferences

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** Every configured source, enabled or not. */
    val configs = MutableStateFlow<List<SourceConfig>>(emptyList())

    /**
     * Built instances, keyed by config id, rebuilt whenever [configs] changes.
     *
     * Held rather than constructed per call so that a source keeps its manifest
     * and recent answers across tracks instead of asking again on every resolve.
     */
    private var instances: Map<String, MusicSource> = emptyMap()

    fun init(context: Context) {
        // Same repair and degradation as AuthStore; see EncryptedPrefs.
        prefs = EncryptedPrefs.open(context, "shift_sources", "shift_sources_plain")
        MediaServerTokens.init(context)

        val raw = prefs.getString(KEY_SOURCES, null) ?: return publish(emptyList(), persist = false)
        withoutRetired(raw)?.let { cleaned ->
            TrackLog.d(TAG, "removing stored sources of a kind this build no longer has")
            prefs.edit().putString(KEY_SOURCES, cleaned).apply()
        }
        publish(decodeStored(raw), persist = false)
    }

    /**
     * [raw] without the entries whose kind is in [RETIRED_KINDS], or null when
     * it holds none and nothing needs rewriting.
     *
     * Works on the JSON itself, so every other entry is written back exactly as
     * it was stored, including one this build cannot read for another reason.
     */
    internal fun withoutRetired(raw: String): String? {
        val elements = runCatching { json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return null
        val kept = elements.filterNot { element ->
            val kind = (element as? JsonObject)?.get("kind")
            runCatching { kind?.jsonPrimitive?.contentOrNull }.getOrNull() in RETIRED_KINDS
        }
        return if (kept.size == elements.size) null else JsonArray(kept).toString()
    }

    /**
     * Decodes a stored source list one entry at a time rather than as a
     * single list, so one entry naming a kind this build no longer has doesn't
     * take every other entry down with it. A strict `List<SourceConfig>` decode
     * fails whole: one bad enum value and the user's real, working sources are
     * silently gone along with it.
     */
    internal fun decodeStored(raw: String): List<SourceConfig> {
        val elements = runCatching { json.parseToJsonElement(raw).jsonArray }
            .getOrElse { return emptyList() }
        return elements.mapNotNull { element ->
            runCatching { json.decodeFromJsonElement(SourceConfig.serializer(), element) }
                // The type only: the message can quote the entry, address and all.
                .onFailure { TrackLog.w(TAG, "dropping unreadable stored source: ${it.javaClass.simpleName}") }
                .getOrNull()
        }
    }

    /**
     * The enabled, signed-in sources, in the user's order. Both playback and
     * downloads start here, so turning a server off excludes it from both.
     *
     * The connection's quality ceiling does not appear here: it decides which
     * *tier* a source is asked for — see [SourceResolver.requestForNow].
     */
    fun active(): List<MusicSource> =
        enabledConfigs(configs.value).mapNotNull { instances[it.id] }

    /**
     * [active], minus the servers whose account may not download. A download
     * walks this instead, so the next source in line serves it.
     */
    fun activeForDownload(): List<MusicSource> =
        active().filter { config(it.configId)?.allowDownloads != false }

    /** The common eligibility gate used by playback and download source walks. */
    internal fun enabledConfigs(configs: List<SourceConfig>): List<SourceConfig> =
        configs.filter { it.enabled && it.isComplete }

    fun instance(configId: String): MusicSource? = instances[configId]

    fun config(configId: String): SourceConfig? = configs.value.firstOrNull { it.id == configId }

    // ── Editing ─────────────────────────────────────────────────────────

    fun add(config: SourceConfig) = publish(configs.value + config.tidied())

    fun update(config: SourceConfig) =
        config.tidied().let { tidied ->
            publish(configs.value.map { if (it.id == tidied.id) tidied else it })
        }

    /**
     * The config as it should be stored, rather than as it was typed.
     *
     * Only the address has anything to tidy: a server typed as `host:8096`,
     * with a trailing slash or pasted from a browser's address bar is one
     * server, and storing it as typed would make two equal configs compare
     * unequal in [configuredBy], rebuilding a warm source over a cosmetic edit.
     */
    private fun SourceConfig.tidied(): SourceConfig =
        copy(
            baseUrl = MediaServerHttp.normalizeBase(baseUrl),
        )

    fun remove(configId: String) {
        val removed = instances[configId] as? MediaServerSource
        publish(configs.value.filterNot { it.id == configId })
        // Signed out on the server too, so the session doesn't linger in its
        // device list, then forgotten here. The token is gone either way.
        if (removed != null) background.launch { removed.logout() }
        MediaServerTokens.remove(configId)
    }

    /**
     * Stores a media server the user just signed in to, with its session.
     *
     * The config's id is derived from the server and the account (see
     * [MediaServerIds]), so signing in to the same account again, on this
     * phone or after a restore, lands on the same id and every saved
     * `src:` track of it keeps working. Returns false when the session could
     * not be stored (null), in which case nothing is added; otherwise the id
     * it was stored under.
     */
    fun addMediaServer(config: SourceConfig, session: ServerSession): String? {
        val id = MediaServerIds.configId(config.kind, session.serverId.ifBlank { config.serverId.orEmpty() }, session.userId)
        if (!MediaServerTokens.put(id, session)) return null
        val stored = config.copy(
            id = id,
            serverId = session.serverId.ifBlank { config.serverId },
            userName = session.userName.ifBlank { null },
            allowDownloads = session.allowDownloads,
        ).tidied()
        val existing = configs.value.any { it.id == id }
        publish(
            if (existing) {
                configs.value.map { if (it.id == id) stored.copy(enabled = it.enabled, label = it.label) else it }
            } else {
                configs.value + stored
            },
            rebuild = setOf(id),
        )
        return id
    }

    /** Drops what every source holds in memory. Called from [ShiftApplication.trimUiCaches][app.shift.player.ShiftApplication]. */
    fun trimMemory() {
        instances.values.filterIsInstance<MediaServerSource>().forEach { it.release() }
    }

    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Turns one source on or off. */
    fun setEnabled(configId: String, enabled: Boolean) {
        publish(configs.value.map { if (it.id == configId) it.copy(enabled = enabled) else it })
    }

    /**
     * Puts the sources in [orderedIds], which is the order they will be asked in.
     *
     * The stored list *is* the priority order and needs no rank field to carry
     * it: [active] walks it as it is held here.
     *
     * Ids that name nothing are dropped and sources the caller forgot to mention
     * are appended, so a list that has moved on since the drag started — a
     * server removed on another screen, say — reorders what it can rather than
     * deleting the rest.
     */
    fun reorder(orderedIds: List<String>) {
        val stored = configs.value
        if (stored.size < 2) return
        val byId = stored.associateBy { it.id }
        val moved = orderedIds.mapNotNull(byId::get)
        val missed = stored.filterNot { config -> moved.any { it.id == config.id } }
        val reordered = moved + missed
        if (reordered.map { it.id } == stored.map { it.id }) return
        publish(reordered)
    }

    private fun publish(next: List<SourceConfig>, persist: Boolean = true, rebuild: Set<String> = emptySet()) {
        configs.value = next
        // Rebuilt against the previous map so that an untouched source keeps
        // the instance it already had, rather than being replaced by an
        // identical-but-cold one every time an unrelated row is toggled.
        val previous = instances
        instances = next.associate { config ->
            // [rebuild] names configs whose session changed under an unchanged
            // config: a new sign-in must not keep the old token's client.
            val existing = previous[config.id]?.takeIf { config.id !in rebuild && it.configuredBy(config) }
            config.id to (existing ?: build(config))
        }
        // Whatever the rebuild above left behind, told so: a server that was
        // edited or removed is holding tracks and lyrics that describe where it
        // used to point.
        previous.values.filterNot { it in instances.values }.forEach { dropped ->
            (dropped as? MediaServerSource)?.release()
        }
        if (persist && ::prefs.isInitialized) {
            prefs.edit()
                .putString(KEY_SOURCES, json.encodeToString(ListSerializer(SourceConfig.serializer()), next))
                .apply()
        }
    }

    private fun build(config: SourceConfig): MusicSource = when (config.kind) {
        SourceKind.JELLYFIN -> MediaServerSource(
            config,
            JellyfinClient(
                config.baseUrl,
                // Signed out: an empty session, which every call answers with a
                // refusal, so the screen offers to sign in again.
                MediaServerTokens.session(config.id) ?: ServerSession("", "", "", config.serverId.orEmpty()),
                BuildConfig.VERSION_NAME,
            ),
        )
        SourceKind.PLEX -> MediaServerSource(
            config,
            PlexClient(
                config.baseUrl,
                // Signed out, or a server that lets this network in without one:
                // no token, so the server decides.
                MediaServerTokens.session(config.id)
                    ?: ServerSession("", "", "", config.serverId.orEmpty(), deviceId = MediaServerTokens.installId),
                BuildConfig.VERSION_NAME,
                allowRelay = config.allowRelay,
            ),
        )
    }

    /**
     * Whether an already-built instance still matches its stored config —
     * false after an edit that changes where it points, which is exactly when
     * the warm instance must be thrown away. The manifest switches are left
     * out: they change no address, and a source reads them live from here.
     */
    private fun MusicSource.configuredBy(config: SourceConfig): Boolean =
        this is ConfigBacked && this.config.withPolicyOf(config) == config

    /** Implemented by sources that carry their [SourceConfig], so [publish] can tell a real edit from a no-op. */
    internal interface ConfigBacked {
        val config: SourceConfig
    }

    // ── Track identity ──────────────────────────────────────────────────

    /**
     * A source-backed track's id, as it travels through the queue.
     *
     * Packed into the existing [Song.videoId][app.shift.player.data.model.Song.videoId]
     * rather than added beside it: that field is the app's media id everywhere —
     * the queue, the notification, the history, the like state — and a second
     * identity field would have to be threaded through every one of them, with
     * each place that forgot silently failing to find the track.
     */
    fun trackKey(configId: String, trackId: String) = "$PREFIX$configId$SEPARATOR$trackId"

    /** The `(configId, trackId)` inside a [trackKey], or null if this is any other id. */
    fun parseTrackKey(key: String): Pair<String, String>? = SourceTrackKeys.parse(key)

    /** The playback URI for a source-backed track; [PlaybackService] resolves it at open time. */
    fun trackUri(configId: String, trackId: String): String =
        Uri.Builder()
            .scheme("shift")
            .authority("source")
            .appendQueryParameter("s", configId)
            .appendQueryParameter("t", trackId)
            .build()
            .toString()

    /** Kinds earlier versions stored and this one has no [SourceKind] for. */
    private val RETIRED_KINDS = setOf("YOUTUBE", "JIOSAAVN", "MODULE", "CUSTOM_MODULE", "ADDON")

    private const val KEY_SOURCES = "sources"
    private const val PREFIX = "src:"
    private const val SEPARATOR = "::"
}
