package com.music.bitchord.data

import android.content.Context
import android.content.SharedPreferences
import androidx.work.WorkManager
import com.music.bitchord.auth.AuthStore
import com.music.bitchord.auth.RetiredWebSessions
import java.io.File
import com.music.bitchord.data.DebugLog as Log

/**
 * Clears what the removed YouTube and Spotify features left on the device.
 *
 * Runs at startup, before the queue is restored or anything reaches the
 * network. Each step can be repeated safely, and the run is marked done only
 * once every step has succeeded, so one cut short by the process dying starts
 * over on the next launch.
 *
 * Deletes by name only. Playlists, history, download records and audio,
 * listening stats, server logins and add-on configs are not named here.
 */
internal class RetiredPlatformCleanup(
    private val state: SharedPreferences,
    private val filesDir: File,
    private val clearLogins: () -> Boolean,
    private val clearWebSessions: () -> Unit,
    private val cancelBackgroundWork: () -> Unit,
) {
    /** @return whether nothing is left to do. */
    fun run(): Boolean {
        // Checked on every start, which costs a lookup in a store already open:
        // a store that had fallen back to its plain file comes back with the
        // encrypted copy of whatever was removed from the fallback.
        val loginsCleared = attempt("stored logins", clearLogins)
        if (state.getInt(KEY_DONE, 0) >= VERSION) return loginsCleared
        val steps = listOf(
            loginsCleared,
            attempt("web sessions") { clearWebSessions(); true },
            attempt("background work") { cancelBackgroundWork(); true },
            attempt("online snapshots", ::deleteSnapshots),
        )
        return steps.all { it } && state.edit().putInt(KEY_DONE, VERSION).commit()
    }

    private fun deleteSnapshots(): Boolean {
        val retired = filesDir.listFiles { file ->
            file.name in SNAPSHOTS || TOP_PICKS.matches(file.name)
        } ?: return !filesDir.exists()
        // Every one is tried, so a single stuck file does not keep the others.
        return retired.map { it.deleteRecursively() }.all { it }
    }

    private fun attempt(what: String, step: () -> Boolean): Boolean =
        runCatching(step)
            .onFailure { Log.w(TAG, "could not clear $what: ${it.javaClass.simpleName}") }
            .getOrDefault(false)

    companion object {
        private const val TAG = "BitChord"
        private const val PREFS = "bitchord_retired_platforms"
        private const val VERSION = 1
        internal const val KEY_DONE = "cleanup_version"

        private val SNAPSHOTS = setOf(
            "spotify_snapshots",
            "replay_heatmaps.json",
            // What the online suggestions learned from listening; nothing reads either.
            "taste_memory",
            "time_of_day_taste.json",
        )
        private val TOP_PICKS = Regex("""top_picks_v\d+\.json""")

        /** Schedules whose workers no longer exist. */
        private val RETIRED_WORK = listOf(
            "playlist_sync",
            "playlist_sync_now",
            "liked_sync_soon",
            "youtube_playlist_snapshot_sync",
        )

        fun run(context: Context, authStore: AuthStore): Boolean = RetiredPlatformCleanup(
            state = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
            filesDir = context.filesDir,
            clearLogins = authStore::clearRetiredLogins,
            clearWebSessions = { if (hasWebViewData(context)) RetiredWebSessions.clear() },
            cancelBackgroundWork = {
                val work = WorkManager.getInstance(context)
                RETIRED_WORK.forEach { work.cancelUniqueWork(it) }
            },
        ).run()

        /** Starting the WebView is slow, so it is left alone where it has never run. */
        private fun hasWebViewData(context: Context): Boolean =
            File(context.applicationInfo.dataDir).list()?.any { it.contains("webview", ignoreCase = true) } ?: true
    }
}
