package com.music.bitchord.auth

import android.content.SharedPreferences
import android.webkit.CookieManager
import android.webkit.WebStorage

/** Everything [AuthStore] used to hold for the YouTube and Spotify sign-ins. */
private val RETIRED_LOGIN_KEYS = listOf(
    "cookie",
    "google_account_sessions_v2",
    "active_google_account_id_v2",
    "active_youtube_profile_id_v2",
    "channel_page_id",
    "channel_datasync_id",
    "channel_name",
    "channel_auth_user",
    "pending_transition_from",
    "pending_transition_to",
    "transition_started_at",
    "setting.spotify_spdc_token",
)

/**
 * Removes the retired logins from [prefs] by name, so the Discord token, the
 * server passwords and every other secret beside them are never touched.
 *
 * Waits for the disk: a login reported as gone must not come back with the next
 * process.
 */
internal fun removeRetiredLogins(prefs: SharedPreferences): Boolean {
    val stored = RETIRED_LOGIN_KEYS.filter(prefs::contains)
    if (stored.isEmpty()) return true
    return prefs.edit().apply { stored.forEach { remove(it) } }.commit()
}

/**
 * What the app's WebView still holds for YouTube and Spotify.
 *
 * Those two domains only. The same cookie jar carries the Discord sign-in, so
 * it is never cleared whole.
 */
internal object RetiredWebSessions {

    /** Origin to the domain its cookies may be shared across. */
    private val ORIGINS = mapOf(
        "https://music.youtube.com" to "youtube.com",
        "https://www.youtube.com" to "youtube.com",
        "https://m.youtube.com" to "youtube.com",
        "https://accounts.youtube.com" to "youtube.com",
        "https://youtube.com" to "youtube.com",
        "https://open.spotify.com" to "spotify.com",
        "https://accounts.spotify.com" to "spotify.com",
        "https://www.spotify.com" to "spotify.com",
        "https://spotify.com" to "spotify.com",
    )

    fun clear() {
        val cookies = CookieManager.getInstance()
        val storage = WebStorage.getInstance()
        for ((origin, domain) in ORIGINS) {
            expiredCookies(origin, domain, cookies.getCookie(origin)).forEach { cookies.setCookie(origin, it) }
            storage.deleteOrigin(origin)
        }
        cookies.flush()
    }

    /**
     * An expired replacement for each cookie in [header], the only removal the
     * API offers for one site. The header does not say whether a cookie was set
     * for the host or the whole domain, so every form is written. `Secure` is
     * required for the `__Secure-` and `__Host-` names to be accepted at all.
     */
    internal fun expiredCookies(origin: String, domain: String, header: String?): List<String> =
        header.orEmpty().split(';')
            .map { it.substringBefore('=').trim() }
            .filter { it.isNotEmpty() }
            .flatMap { name ->
                val expired = "$name=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Max-Age=0; Path=/; Secure"
                listOf(expired) + setOf(origin.substringAfter("://"), domain).map { "$expired; Domain=$it" }
            }
}
