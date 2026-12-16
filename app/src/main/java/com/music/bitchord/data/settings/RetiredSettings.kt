package com.music.bitchord.data.settings

import android.content.SharedPreferences

/**
 * Settings of the online platforms the app no longer has.
 *
 * Named so they can be refused wherever an old copy might come back from: the
 * preference file itself, an Auto Backup restore, and an exported backup.
 */
internal object RetiredSettings {

    val KEYS = setOf(
        // A login, not a preference: never restored and never moved to the encrypted store.
        "spotify_spdc_token",
        "disable_spotify_canvas",
        "prioritize_spotify_canvas",
        "spotify_canvas_auto_hide",
        "animated_canvas",
        "canvas_over_cellular",
        "sync_downloaded_playlists",
        "download_liked_songs",
        "app_mode",
        "autoplay_mode",
        "dont_repeat_suggestions",
        "prefer_music_only",
        "smart_version_alignment",
        "square_video_thumbnails",
        "seamless_quality_upgrade",
        "upgrade_length_slack_seconds",
        "loudness_normalization",
        "loudness_off_on_speaker",
        // The Discord button that opened the song on YouTube Music.
        "discord_button_1_text",
        "discord_button_1_visible",
        // The online home page.
        "hide_recents",
        "hide_home_videos",
        "hide_top_picks",
        "hide_home_moods",
        "home_section_overrides",
        "home_shelf_catalog",
        "home_shelf_category_catalog",
    )

    fun removeFrom(prefs: SharedPreferences) {
        val stale = KEYS.filter { prefs.contains(it) }
        if (stale.isEmpty()) return
        prefs.edit().apply { stale.forEach { remove(it) } }.apply()
    }
}
