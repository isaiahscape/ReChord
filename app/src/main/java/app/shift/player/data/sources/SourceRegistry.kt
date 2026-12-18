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
import app.shift.player.data.sources.addon.AddonClient
import app.shift.player.data.sources.addon.AddonException
import app.shift.player.data.sources.addon.AddonQualityOption
import app.shift.player.data.sources.addon.DetectedFormat
import app.shift.player.data.sources.addon.SourceFormats
import app.shift.player.playback.audio.LosslessOutput
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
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
     * The addon's `allowDownloads`, as its manifest last said. Stored rather
     * than asked each time so the answer is there without a request — see
     * [checkValidLossless] for why that matters.
     */
    val allowDownloads: Boolean = true,
    /**
     * The addon's `checkValidLossless`, as its manifest last said. Has to be
     * stored: the promise is that a gated addon is not contacted at all while
     * no lossless output is connected, and asking it for its manifest would
     * already break that. Refreshed whenever the manifest is next read.
     */
    val checkValidLossless: Boolean = false,
    /**
     * The addon's `quality` choices, as its manifest last said. Stored for the
     * same reason as [checkValidLossless]: the editor has to be able to list
     * them for a gated addon without contacting it.
     */
    val qualityOptions: List<AddonQualityOption> = emptyList(),
    /** Which of [qualityOptions] the user chose, or null for the first one listed. */
    val pickedQuality: String? = null,
    /** A media server's own id (Jellyfin `Id`, Plex `machineIdentifier`). Null for addons. */
    val serverId: String? = null,
    /** The account signed in on a media server, shown on the sources screen. Never a password. */
    val userName: String? = null,
    /** Whether plays are reported back to a media server, so its play counts stay right. */
    val reportPlays: Boolean = true,
    /** Whether a Plex server may be reached through Plex's relay when nothing direct answers. */
    val allowRelay: Boolean = true,
) {
    /** The entry of [qualityOptions] in force: the pick while the addon still lists it, else its first. */
    val activeQuality: AddonQualityOption?
        get() = qualityOptions.firstOrNull { it.value == pickedQuality } ?: qualityOptions.firstOrNull()

    /** Whether this source is shut out right now because it needs an output that isn't connected. */
    val awaitsLosslessOutput: Boolean
        get() = checkValidLossless && !LosslessOutput.capable

    /** What the manifest last said, without the parts of the config the user set. */
    internal fun withPolicyOf(other: SourceConfig) =
        copy(
            allowDownloads = other.allowDownloads,
            checkValidLossless = other.checkValidLossless,
            qualityOptions = other.qualityOptions,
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
 * the app: with no addon configured the list is empty and only local files,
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
     * fails whole: one bad enum value and the user's real, working addons are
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
     * The enabled sources, in the user's order. Both playback and downloads
     * start here, so turning an addon off excludes it from both.
     *
     * The connection's quality ceiling does not appear here: it decides which
     * *tier* a source is asked for — see [SourceResolver.requestForNow] — and an
     * addon can serve the lower ones as well as lossless.
     */
    fun active(): List<MusicSource> {
        return enabledConfigs(configs.value)
            .filterNot { it.awaitsLosslessOutput }
            .mapNotNull { instances[it.id] }
    }

    /**
     * [active], minus the addons whose manifest said `allowDownloads: 0`. A
     * download walks this instead, so the next source in line serves it.
     */
    fun activeForDownload(): List<MusicSource> =
        active().filter { config(it.configId)?.allowDownloads != false }

    /** Why an enabled addon has no part in downloads right now — see [addonsLeftOutOfDownloads]. */
    enum class DownloadExclusion {
        /** Its manifest says `allowDownloads: 0`. */
        DOWNLOADS_NOT_ALLOWED,

        /** It asks for a lossless output (`checkValidLossless`) and none is connected. */
        NEEDS_LOSSLESS_OUTPUT,
    }

    /**
     * The enabled addons [activeForDownload] leaves out, and why.
     *
     * Both are the addon's own rules. The second is the one that catches people out — the phone speaker and
     * ordinary Bluetooth don't count as lossless outputs.
     */
    fun addonsLeftOutOfDownloads(): List<Pair<SourceConfig, DownloadExclusion>> =
        enabledConfigs(configs.value)
            .mapNotNull { config ->
                when {
                    !config.allowDownloads -> config to DownloadExclusion.DOWNLOADS_NOT_ALLOWED
                    config.awaitsLosslessOutput -> config to DownloadExclusion.NEEDS_LOSSLESS_OUTPUT
                    else -> null
                }
            }

    /**
     * Records what an addon's manifest said about downloads, lossless output
     * and its quality choices, if it changed.
     *
     * Does not rebuild the source the way an edit does — see [configuredBy] —
     * because nothing about where it points has changed, and this is called
     * from inside that source's own requests.
     */
    fun updatePolicy(
        configId: String,
        allowDownloads: Boolean,
        checkValidLossless: Boolean,
        qualityOptions: List<AddonQualityOption>,
    ) {
        val current = config(configId) ?: return
        if (current.allowDownloads == allowDownloads &&
            current.checkValidLossless == checkValidLossless &&
            current.qualityOptions == qualityOptions
        ) return
        TrackLog.d(
            TAG,
            "${current.displayName}: manifest allowDownloads=$allowDownloads " +
                "checkValidLossless=$checkValidLossless qualityOptions=${qualityOptions.map { it.value }}",
        )
        publish(
            configs.value.map { item ->
                if (item.id == configId) item.copy(
                    allowDownloads = allowDownloads,
                    checkValidLossless = checkValidLossless,
                    qualityOptions = qualityOptions,
                ) else item
            },
        )
    }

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
     * Only the URL has anything to tidy: the two forms
     * people paste — the addon's root and its `manifest.json` — address the
     * same server, and storing them as typed makes two configs that behave
     * identically look different on screen and compare unequal in
     * [configuredBy], which would rebuild a warm source over a cosmetic edit.
     * Normalising here rather than in the editor keeps it true for every caller
     * and not just the one with a text field.
     */
    private fun SourceConfig.tidied(): SourceConfig =
        copy(
            baseUrl = if (kind.isMediaServer) {
                MediaServerHttp.normalizeBase(baseUrl)
            } else {
                AddonClient.normalizeBase(baseUrl)
            },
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
     * Puts the addons in [orderedIds], which is the order they will be asked in.
     *
     * The stored list *is* the priority order and needs no rank field to carry
     * it: [active] walks it as it is held here.
     *
     * Ids that name nothing are dropped and addons the caller forgot to mention
     * are appended, so a list that has moved on since the drag started — an
     * addon removed on another screen, say — reorders what it can rather than
     * deleting the rest.
     */
    fun reorderAddons(orderedIds: List<String>) {
        val addons = configs.value
        if (addons.size < 2) return
        val byId = addons.associateBy { it.id }
        val moved = orderedIds.mapNotNull(byId::get)
        val missed = addons.filterNot { config -> moved.any { it.id == config.id } }
        val reordered = moved + missed
        if (reordered.map { it.id } == addons.map { it.id }) return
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
        // Whatever the rebuild above left behind, told so. An addon that was
        // edited or removed is holding a manifest, a set of search answers and
        // a handful of stream URLs that all describe the server it used to
        // point at, and its client's own scope keeps them alive whether or not
        // anything still references the source. Serving one of those afterwards
        // would be answering a question about the old address with the new one
        // selected.
        previous.values.filterNot { it in instances.values }.forEach { dropped ->
            when (dropped) {
                is AddonSource -> dropped.release()
                is MediaServerSource -> dropped.release()
            }
        }
        if (persist && ::prefs.isInitialized) {
            prefs.edit()
                .putString(KEY_SOURCES, json.encodeToString(ListSerializer(SourceConfig.serializer()), next))
                .apply()
        }
    }

    /**
     * Works out what is at [url] and returns a config that speaks to it, or a
     * refusal saying what was found instead.
     *
     * Pasting an addon's root or its `manifest.json` both end here. Anything
     * recognised but unplayable — a module index, an extension registry, a
     * manifest that cannot search — comes back as a failure carrying a line
     * written for the person reading it.
     *
     * [existing] is carried through so editing a saved source keeps its id and
     * its on/off state; a new source gets a fresh config.
     */
    suspend fun identify(url: String, existing: SourceConfig? = null): Result<SourceConfig> {
        val detected = SourceFormats.identify(url).getOrElse { return Result.failure(it) }
        return when (detected) {
            is DetectedFormat.Addon -> Result.success(
                (existing ?: SourceConfig(kind = SourceKind.ADDON)).copy(
                    kind = SourceKind.ADDON,
                    baseUrl = detected.baseUrl,
                    label = detected.manifest.displayName,
                    allowDownloads = detected.manifest.downloadsAllowed,
                    checkValidLossless = detected.manifest.requiresLosslessOutput,
                    qualityOptions = detected.manifest.qualityOptions,
                    // The address may now name a different addon, whose list
                    // this pick was never on.
                    pickedQuality = existing?.pickedQuality?.takeIf { picked ->
                        detected.manifest.qualityOptions.any { it.value == picked }
                    },
                ),
            )
            is DetectedFormat.Unsupported -> Result.failure(AddonException(detected.reason))
        }
    }

    /**
     * The already-configured source pointing at [url], if there is one.
     *
     * Compared after [identify] has run rather than on the raw text, which is
     * what makes this catch the cases worth catching: an addon's root and its
     * `manifest.json` are the same server typed two ways, and both normalise to
     * one base before they reach here. A trailing slash, a `MANIFEST.JSON`, and
     * a host in a different case are all the same source too.
     *
     * [exceptId] is the source being edited, which is not its own duplicate —
     * without it, saving an existing addon without touching its URL would
     * refuse itself.
     */
    fun duplicateOf(url: String, exceptId: String? = null): SourceConfig? {
        val wanted = canonicalUrl(url)
        if (wanted.isEmpty()) return null
        return configs.value.firstOrNull { it.id != exceptId && canonicalUrl(it.baseUrl) == wanted }
    }

    /**
     * A URL reduced to the form two spellings of the same address share.
     *
     * Scheme and host are lowercased because they are case-insensitive; the
     * path deliberately is not, because on this protocol the path can carry a
     * user's token and two tokens differing only in case are two different
     * credentials. Falls back to the trimmed text when the URL will not parse,
     * so a malformed entry still compares equal to itself.
     */
    private fun canonicalUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        val parsed = trimmed.toHttpUrlOrNull() ?: return trimmed
        val path = parsed.encodedPath.trimEnd('/')
        val query = parsed.encodedQuery?.let { "?$it" }.orEmpty()
        return "${parsed.scheme}://${parsed.host}${if (parsed.port != defaultPort(parsed.scheme)) ":${parsed.port}" else ""}$path$query"
    }

    private fun defaultPort(scheme: String) = if (scheme == "https") 443 else 80

    /**
     * Health-checks a config that hasn't been saved — what the editor's Test
     * button asks.
     *
     * Built fresh and thrown away rather than routed through [instances],
     * which hold the *stored* config: testing one of those would report on the
     * old address, which is precisely the state the user is in the middle of
     * correcting.
     */
    suspend fun probeCandidate(config: SourceConfig): SourceHealth = build(config).health()

    private fun build(config: SourceConfig): MusicSource = when (config.kind) {
        SourceKind.ADDON -> AddonSource(config)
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
    private val RETIRED_KINDS = setOf("YOUTUBE", "JIOSAAVN", "MODULE", "CUSTOM_MODULE")

    private const val KEY_SOURCES = "sources"
    private const val PREFIX = "src:"
    private const val SEPARATOR = "::"
}
