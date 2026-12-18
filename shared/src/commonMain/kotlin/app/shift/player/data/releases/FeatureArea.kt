package app.shift.player.data.releases

/**
 * The part of the app a What's new entry is about, so the page can show it
 * with that part's icon rather than one sparkle for everything.
 *
 * Read from the words the release notes already use: the entry's title
 * first ("Library.", "Your DAC at a glance."), then its "Where to find it"
 * path ("Settings → Sources"), then its text. Within each, the more specific
 * areas are tried before the general ones, so "Settings → Sources" is the
 * servers, not Settings, and "the sort button at the top of Library" is
 * sorting, not Library. An entry that names nothing known is [OTHER].
 *
 * Pure, so the phone's What's new page and its tests share one reading.
 */
enum class FeatureArea(private val words: List<String>) {
    // Features of their own first: "Lyrics from your server" is lyrics,
    // "Search your servers" is search.
    LISTEN_TOGETHER(listOf("listen together", "party")),
    LYRICS(listOf("lyric", "lyrics")),
    SEARCH(listOf("search")),
    WHATS_NEW(listOf("what's new", "whats new", "what’s new")),
    MENU(listOf("menu", "menus")),
    SERVERS(listOf("jellyfin", "plex", "server", "servers", "sources")),
    AUDIO_OUTPUT(listOf("dac", "usb", "bit-perfect", "bit perfect", "audio output", "hi-res")),
    CAR(listOf("android auto", "car")),
    WATCH(listOf("wear os", "watch")),
    TV(listOf("android tv", "tv")),
    DOWNLOADS(listOf("download", "downloads", "offline")),
    REPLAY(listOf("replay", "stats")),
    SORT(listOf("sort", "sorting")),
    GESTURES(listOf("swipe", "gesture", "gestures")),
    APPEARANCE(listOf("appearance", "theme", "colour", "color", "background", "design", "look")),
    SOUND(listOf("equalizer", "equaliser", "eq", "sound", "volume", "crossfade", "automix")),
    PLAYER(listOf("now playing", "player", "queue", "vinyl")),
    PROFILE(listOf("profile")),
    // The general places last: a feature that names one of the above is about that.
    HOME(listOf("home")),
    LIBRARY(listOf("library", "playlist", "playlists", "album", "albums", "artist", "artists", "songs")),
    SETTINGS(listOf("settings")),
    OTHER(emptyList()),
    ;

    /** Any of [words], as a whole word or phrase ("card" is not "car"). */
    private val pattern: Regex? by lazy {
        words.takeIf { it.isNotEmpty() }?.let { list ->
            Regex("""(?<![\p{L}\p{N}])(${list.joinToString("|") { Regex.escape(it) }})(?![\p{L}\p{N}])""")
        }
    }

    /** Whether lower-cased [text] names this area. */
    internal fun isNamedIn(text: String): Boolean = pattern?.containsMatchIn(text) == true

    companion object {
        /** The area [feature] is about; see [FeatureArea]. */
        fun of(feature: ReleaseFeature): FeatureArea {
            for (part in listOf(feature.title, feature.whereToFind, feature.text)) {
                val text = part?.lowercase()?.takeIf { it.isNotBlank() } ?: continue
                entries.firstOrNull { it != OTHER && it.isNamedIn(text) }?.let { return it }
            }
            return OTHER
        }
    }
}
