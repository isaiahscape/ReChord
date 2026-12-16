package com.music.bitchord.data

import android.content.SharedPreferences
import com.music.bitchord.auth.RetiredWebSessions
import com.music.bitchord.auth.removeRetiredLogins
import com.music.bitchord.data.settings.RetiredSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The one-time clear-out of the removed online platforms: it takes their logins
 * and snapshots, leaves everything else, and finishes later if cut short.
 */
class RetiredPlatformCleanupTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val state = FakePrefs()
    private val auth = FakePrefs()
    private var webClears = 0
    private var workCancels = 0

    private val keptAuth = mapOf<String, Any?>(
        "discord_token" to "discord",
        "setting.listenbrainz_token" to "lb",
        "webdav_password" to "dav",
        "smb_password" to "smb",
        // Named by nobody, so it must be left alone too.
        "something_else" to "x",
    )

    private val keptFiles = listOf(
        "artist_facts.json",
        "listening/2026-01.json",
        "downloads/song.flac",
        "playlist-snapshots/VLPL1.json",
        "top_picks_notes.txt",
    )

    @Before
    fun setUp() {
        auth.data.putAll(keptAuth)
        auth.data["cookie"] = "SID=1"
        auth.data["google_account_sessions_v2"] = "[]"
        auth.data["active_google_account_id_v2"] = "a"
        auth.data["channel_page_id"] = "p"
        auth.data["setting.spotify_spdc_token"] = "dc"
        (keptFiles + RETIRED_FILES).forEach { name ->
            File(folder.root, name).apply { parentFile?.mkdirs(); writeText("data") }
        }
    }

    private fun cleanup(
        web: () -> Unit = { webClears++ },
        work: () -> Unit = { workCancels++ },
    ) = RetiredPlatformCleanup(
        state = state,
        filesDir = folder.root,
        clearLogins = { removeRetiredLogins(auth) },
        clearWebSessions = web,
        cancelBackgroundWork = work,
    )

    private fun assertOnlyRetiredDataIsGone() {
        assertEquals(keptAuth, auth.data)
        RETIRED_FILES.forEach { assertFalse("$it is still there", File(folder.root, it).exists()) }
        keptFiles.forEach { assertEquals("$it was touched", "data", File(folder.root, it).readText()) }
    }

    @Test
    fun `it removes the retired data and nothing else`() {
        assertTrue(cleanup().run())
        assertOnlyRetiredDataIsGone()
        assertEquals(1, webClears)
        assertEquals(1, workCancels)
    }

    @Test
    fun `running it twice changes nothing more`() {
        assertTrue(cleanup().run())
        assertTrue(cleanup().run())
        assertOnlyRetiredDataIsGone()
        assertEquals(1, webClears)
        assertEquals(1, workCancels)
    }

    @Test
    fun `a step that fails does not stop the others and is finished on the next start`() {
        assertFalse(cleanup(web = { error("no WebView") }).run())
        assertFalse(state.contains(RetiredPlatformCleanup.KEY_DONE))
        assertOnlyRetiredDataIsGone()
        assertEquals(1, workCancels)

        assertTrue(cleanup().run())
        assertTrue(state.contains(RetiredPlatformCleanup.KEY_DONE))
        assertEquals(1, webClears)
    }

    @Test
    fun `a run killed part way starts over safely`() {
        // Some of it already gone, with no record of having finished.
        auth.data.remove("cookie")
        File(folder.root, "top_picks_v3.json").delete()

        assertTrue(cleanup().run())
        assertOnlyRetiredDataIsGone()
    }

    @Test
    fun `a record that could not be saved means it runs again`() {
        state.commits = false
        assertFalse(cleanup().run())
        state.commits = true
        assertTrue(cleanup().run())
        assertOnlyRetiredDataIsGone()
        assertEquals(2, webClears)
    }

    @Test
    fun `a login that reappears later is removed even after the rest is done`() {
        assertTrue(cleanup().run())
        auth.data["cookie"] = "SID=1"
        assertTrue(cleanup().run())
        assertEquals(keptAuth, auth.data)
    }

    @Test
    fun `a login that cannot be removed is reported as not done`() {
        auth.commits = false
        assertFalse(cleanup().run())
        assertFalse(state.contains(RetiredPlatformCleanup.KEY_DONE))
    }

    @Test
    fun `a new install has nothing to clear`() {
        auth.data.clear()
        folder.root.listFiles()?.forEach { it.deleteRecursively() }
        assertTrue(cleanup().run())
        assertTrue(auth.data.isEmpty())
    }

    @Test
    fun `cookies are expired by name for the site they belong to only`() {
        val expired = RetiredWebSessions.expiredCookies(
            origin = "https://music.youtube.com",
            domain = "youtube.com",
            header = "SID=secret; __Secure-3PAPISID=a=b",
        )
        assertEquals(6, expired.size)
        assertEquals(setOf("SID", "__Secure-3PAPISID"), expired.map { it.substringBefore('=') }.toSet())
        assertTrue(expired.all { "Max-Age=0" in it && "; Secure" in it })
        assertTrue(expired.none { "secret" in it })
        assertEquals(
            setOf("music.youtube.com", "youtube.com"),
            expired.filter { "Domain=" in it }.map { it.substringAfter("Domain=") }.toSet(),
        )
    }

    @Test
    fun `no cookies means nothing to expire`() {
        assertTrue(RetiredWebSessions.expiredCookies("https://spotify.com", "spotify.com", null).isEmpty())
        assertTrue(RetiredWebSessions.expiredCookies("https://spotify.com", "spotify.com", "").isEmpty())
    }

    @Test
    fun `retired settings leave the preference file and the rest stays`() {
        val settings = FakePrefs()
        RetiredSettings.KEYS.forEach { settings.data[it] = true }
        settings.data["theme_mode"] = "DARK"
        settings.data["saved_downloads"] = "{}"

        RetiredSettings.removeFrom(settings)
        RetiredSettings.removeFrom(settings)

        assertEquals(mapOf<String, Any?>("theme_mode" to "DARK", "saved_downloads" to "{}"), settings.data)
    }

    private companion object {
        val RETIRED_FILES = listOf(
            "spotify_snapshots/library.json",
            "top_picks_v3.json",
            "top_picks_v12.json",
            "replay_heatmaps.json",
            "taste_memory/signed-out.json",
            "time_of_day_taste.json",
        )
    }

    private class FakePrefs : SharedPreferences {
        val data = mutableMapOf<String, Any?>()

        /** False stands for a disk that refuses the write. */
        var commits = true

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = key in data
        override fun edit(): SharedPreferences.Editor = Editor()
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        private inner class Editor : SharedPreferences.Editor {
            private val changes = mutableListOf<() -> Unit>()

            private fun put(key: String?, value: Any?): SharedPreferences.Editor {
                if (key != null) changes.add { data[key] = value }
                return this
            }

            override fun putString(key: String?, value: String?) = put(key, value)
            override fun putStringSet(key: String?, values: MutableSet<String>?) = put(key, values)
            override fun putInt(key: String?, value: Int) = put(key, value)
            override fun putLong(key: String?, value: Long) = put(key, value)
            override fun putFloat(key: String?, value: Float) = put(key, value)
            override fun putBoolean(key: String?, value: Boolean) = put(key, value)

            override fun remove(key: String?): SharedPreferences.Editor {
                if (key != null) changes.add { data.remove(key) }
                return this
            }

            override fun clear(): SharedPreferences.Editor {
                changes.add { data.clear() }
                return this
            }

            override fun commit(): Boolean {
                if (commits) changes.forEach { it() }
                return commits
            }

            override fun apply() = changes.forEach { it() }
        }
    }
}
