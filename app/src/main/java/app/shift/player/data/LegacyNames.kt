package app.shift.player.data

/**
 * What this app was called before it was Shift, for reading what those versions
 * left behind: their backup files and the music they saved. Nothing is written
 * under these names any more. OldNamesTest keeps them from spreading.
 */
internal object LegacyNames {
    /** The `app` field of a backup written by them. */
    val BACKUP_TAGS = setOf("rechord", "bitchord")

    /** Their folders inside the device's Music folder. */
    val MUSIC_FOLDERS = listOf("ReChord", "BitChord")

    /** The app's own accent colour, as their settings store it. */
    const val ACCENT = "RECHORD"
}
