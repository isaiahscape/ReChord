package com.music.bitchord.auth

import android.content.Context
import android.content.SharedPreferences

/**
 * Encrypted-at-rest storage for credentials.
 *
 * Chiefly the Discord account's bearer token, read out of a completed login
 * session, and the passwords of the servers the listener connected. Each grants
 * full access to what it opens, so none go in the plain prefs.
 *
 * A restored file whose keyset this device can't unwrap is recreated, and a
 * Keystore that can't be used at all degrades to plain prefs rather than
 * crashing on launch; see [EncryptedPrefs]. Kept out of backups for the first
 * reason, in backup_rules.xml and data_extraction_rules.xml.
 */
class AuthStore(context: Context) {

    private val prefs: SharedPreferences =
        EncryptedPrefs.open(context, "bitchord_auth", "bitchord_auth_plain")

    /** The Discord account's bearer token. See DiscordRPC for why a user token. */
    var discordToken: String?
        get() = prefs.getString(KEY_DISCORD_TOKEN, null)
        set(value) = prefs.edit().putString(KEY_DISCORD_TOKEN, value).apply()

    /**
     * A credential that belongs to a setting: a scrobbler session key or a
     * lyrics API key. Kept here, beside the other credentials, rather than in
     * the settings file — that file goes into Android's Auto Backup, and this
     * one never does. Prefixed so a settings key can never collide with one of this store's own.
     */
    fun settingSecret(key: String): String? = prefs.getString(SETTING_PREFIX + key, null)

    fun setSettingSecret(key: String, value: String?) {
        prefs.edit().apply {
            if (value.isNullOrEmpty()) remove(SETTING_PREFIX + key) else putString(SETTING_PREFIX + key, value)
        }.apply()
    }

    fun hasSettingSecret(key: String): Boolean = prefs.contains(SETTING_PREFIX + key)

    /**
     * The WebDAV server password. Encrypted like every other credential here:
     * a backup export carries the server URL and username in plain prefs, but
     * never this.
     */
    var webdavPassword: String?
        get() = prefs.getString(KEY_WEBDAV_PASSWORD, null)
        set(value) = prefs.edit().putString(KEY_WEBDAV_PASSWORD, value).apply()

    /**
     * The SMB share password. Encrypted like every other credential here:
     * exports carry the server, share and username in plain prefs, but never
     * this.
     */
    var smbPassword: String?
        get() = prefs.getString(KEY_SMB_PASSWORD, null)
        set(value) = prefs.edit().putString(KEY_SMB_PASSWORD, value).apply()

    /**
     * Forgets the YouTube and Spotify logins an earlier version stored, and
     * nothing else in this store.
     *
     * @return whether they are gone from disk.
     */
    fun clearRetiredLogins(): Boolean = removeRetiredLogins(prefs)

    companion object {
        private const val KEY_DISCORD_TOKEN = "discord_token"
        private const val KEY_WEBDAV_PASSWORD = "webdav_password"
        private const val KEY_SMB_PASSWORD = "smb_password"
        private const val SETTING_PREFIX = "setting."
    }
}
