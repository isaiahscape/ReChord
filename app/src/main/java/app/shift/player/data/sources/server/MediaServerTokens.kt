package app.shift.player.data.sources.server

import android.content.Context
import android.content.SharedPreferences
import app.shift.player.auth.EncryptedPrefs
import app.shift.player.data.TrackLog
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Signed-in sessions for media servers, one per source config.
 *
 * Kept apart from the source list (`shift_sources`) on purpose: the list is the
 * kind of thing a future export might carry, and a token must never travel
 * with it. Encrypted only, with no plain-text fallback ([EncryptedPrefs.openSecure]):
 * on a device whose Keystore cannot be used, sign-in fails and says so rather
 * than leaving a token in a readable file.
 *
 * Also holds this install's random client id, which servers use to tell this
 * phone's sessions apart from others'.
 */
object MediaServerTokens {

    private const val TAG = "Shift"
    private const val FILE = "shift_media_servers"
    private const val KEY_INSTALL_ID = "install_id"
    private const val SESSION_PREFIX = "session:"

    @Volatile
    private var prefs: SharedPreferences? = null

    /** Read-through copy, so a lookup on the playback path never touches disk. Bounded by the number of configs. */
    private val sessions = ConcurrentHashMap<String, ServerSession>()

    /**
     * Configs known to have no session, so a signed-out server costs no disk
     * read on every [SourceConfig.isComplete][app.shift.player.data.sources.SourceConfig.isComplete]
     * check. Bounded by the number of configs.
     */
    private val missing: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Used when encrypted storage is not available (and in tests): lives for this process only. */
    @Volatile
    private var memoryInstallId: String? = null

    fun init(context: Context) {
        missing.clear()
        prefs = EncryptedPrefs.openSecure(context, FILE)
            // A file restored from another phone carries a keyset this
            // Keystore cannot unwrap, and would refuse every sign-in forever.
            // Nothing in it is readable, so it is started again.
            ?: run {
                context.deleteSharedPreferences(FILE)
                EncryptedPrefs.openSecure(context, FILE)
            }
        if (prefs == null) TrackLog.w(TAG, "media server sign-in storage is unavailable on this device")
    }

    /** Whether a session can be kept at all. False means sign-in must be refused. */
    val canStore: Boolean get() = prefs != null

    fun session(configId: String): ServerSession? {
        sessions[configId]?.let { return it }
        if (configId in missing) return null
        val read = prefs?.getString(SESSION_PREFIX + configId, null)
            ?.let { raw -> runCatching { MediaServerHttp.json.decodeFromString(ServerSession.serializer(), raw) }.getOrNull() }
        if (read != null) sessions[configId] = read else missing += configId
        return read
    }

    /** Stores [session] for [configId]. Returns false when nothing could be stored. */
    fun put(configId: String, session: ServerSession): Boolean {
        val store = prefs ?: return false
        store.edit()
            .putString(SESSION_PREFIX + configId, MediaServerHttp.json.encodeToString(ServerSession.serializer(), session))
            .apply()
        sessions[configId] = session
        missing.remove(configId)
        return true
    }

    fun remove(configId: String) {
        sessions.remove(configId)
        missing += configId
        prefs?.edit()?.remove(SESSION_PREFIX + configId)?.apply()
    }

    /** This install's client id, made once and kept. */
    val installId: String
        get() {
            val store = prefs
            if (store == null) {
                return memoryInstallId ?: UUID.randomUUID().toString().also { memoryInstallId = it }
            }
            store.getString(KEY_INSTALL_ID, null)?.let { return it }
            return UUID.randomUUID().toString().also { store.edit().putString(KEY_INSTALL_ID, it).apply() }
        }

    /** For tests: a session held in memory only. */
    internal fun putForTest(configId: String, session: ServerSession) {
        sessions[configId] = session
        missing.remove(configId)
    }

    internal fun clearForTest() {
        sessions.clear()
        missing.clear()
        prefs = null
        memoryInstallId = null
    }
}
