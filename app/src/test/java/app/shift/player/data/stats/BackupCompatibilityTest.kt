package app.shift.player.data.stats

import app.shift.player.data.OfflinePlaylist
import app.shift.player.data.OfflinePlaylists
import app.shift.player.data.model.Song
import app.shift.player.data.spotify.LocalPlaylist
import app.shift.player.data.settings.AppAccent
import app.shift.player.data.settings.accentOrDefault
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCompatibilityTest {

    @Test
    fun `shift backup round-trips new settings and local view prefs`() {
        val original = Backup.BackupFile(
            versionName = "1.20.0",
            exportedAt = "2026-12-12T00:00:00Z",
            settings = mapOf(
                "replaygain_mode" to Backup.PrefValue.of("SMART")!!,
                "replaygain_preamp_db" to Backup.PrefValue.of(2.5f)!!,
                "playback_fade_ms" to Backup.PrefValue.of(350)!!,
                "continue_next_album" to Backup.PrefValue.of(true)!!,
                "app_mode" to Backup.PrefValue.of("LOCAL_ONLY")!!,
                "local_music_layout" to Backup.PrefValue.of("HUB")!!,
                "equalizer_limiter" to Backup.PrefValue.of(true)!!,
                "local_hub_hidden_categories" to Backup.PrefValue.of(setOf("FOLDERS", "GENRES"))!!,
            ),
            localViewPrefs = mapOf(
                "scroll_style" to Backup.PrefValue.of("BAR")!!,
            ),
        )
        val encoded = Backup.encodeBackup(original)
        val decoded = Backup.decodeBackup(encoded)

        assertEquals("shift", decoded.app)
        assertEquals(1, decoded.version)
        assertEquals("SMART", decoded.settings["replaygain_mode"]?.decoded())
        assertEquals(2.5f, decoded.settings["replaygain_preamp_db"]?.decoded())
        assertEquals(350, decoded.settings["playback_fade_ms"]?.decoded())
        assertEquals(true, decoded.settings["continue_next_album"]?.decoded())
        assertEquals("LOCAL_ONLY", decoded.settings["app_mode"]?.decoded())
        assertEquals(setOf("FOLDERS", "GENRES"), decoded.settings["local_hub_hidden_categories"]?.decoded())
        assertEquals("BAR", decoded.localViewPrefs["scroll_style"]?.decoded())
    }

    /** As ReChord 1.21.3 writes it, with one setting of every type. */
    private val rechordFile = """
        {
            "app": "rechord",
            "version": 1,
            "versionName": "1.21.3",
            "exportedAt": "2026-12-14T09:30:00Z",
            "settings": {
                "theme_mode": { "type": "string", "value": "DARK", "values": [] },
                "app_accent": { "type": "string", "value": "RECHORD", "values": [] },
                "continue_next_album": { "type": "bool", "value": "true", "values": [] },
                "playback_fade_ms": { "type": "int", "value": "350", "values": [] },
                "audio_cache_limit": { "type": "long", "value": "1073741824", "values": [] },
                "replaygain_preamp_db": { "type": "float", "value": "2.5", "values": [] },
                "local_hub_hidden_categories": { "type": "stringSet", "value": null, "values": ["FOLDERS", "GENRES"] }
            },
            "listening": [LISTENING],
            "localViewPrefs": {
                "scroll_style": { "type": "string", "value": "BAR", "values": [] }
            }
        }
    """.trimIndent().replace("LISTENING", Json.encodeToString(StoredBucket.serializer(), StoredBucket(month = "2026-12")))

    @Test
    fun `restores a backup made by ReChord`() {
        val file = Backup.decodeBackup(rechordFile)
        assertEquals("rechord", file.app)
        assertEquals(
            mapOf(
                "theme_mode" to "DARK",
                "app_accent" to "RECHORD",
                "continue_next_album" to true,
                "playback_fade_ms" to 350,
                "audio_cache_limit" to 1_073_741_824L,
                "replaygain_preamp_db" to 2.5f,
                "local_hub_hidden_categories" to setOf("FOLDERS", "GENRES"),
            ),
            file.settings.mapValues { it.value.decoded() },
        )
        assertEquals(1, file.listening.size)
        assertEquals("BAR", file.localViewPrefs["scroll_style"]?.decoded())
        assertTrue(file.playlists.isEmpty() && file.importedPlaylists.isEmpty())
        // The colour that carried the old app's name is this app's own one now.
        assertEquals(AppAccent.SHIFT, accentOrDefault("RECHORD", hasWallpaperColours = true))
    }

    /** As the last Preview under the old name writes it. */
    @Test
    fun `restores likes and playlists from the last ReChord Preview`() {
        val file = Backup.decodeBackup(
            """
            {
              "app": "rechord", "version": 1, "versionName": "1.21.3", "settings": {}, "listening": [], "localViewPrefs": {},
              "playlists": [
                {
                  "id": "liked", "title": "Liked songs",
                  "songs": [{
                    "videoId": "content://media/external/audio/media/7", "title": "Seven", "artist": "Artist",
                    "thumbnailUrl": null, "durationText": "3:20", "isVideo": false,
                    "localUri": "content://media/external/audio/media/7", "localPath": "/storage/emulated/0/Music/ReChord/Seven.flac",
                    "dateAddedSeconds": 1700000000, "trackNumber": 2
                  }],
                  "sourceKey": null, "sourceModifiedMs": null, "userModified": false
                },
                { "id": "pabc", "title": "Road", "songs": [], "sourceKey": null, "sourceModifiedMs": null, "userModified": true }
              ],
              "importedPlaylists": [
                { "id": "sp_local_1", "title": "Imported", "songs": [{ "videoId": "abc", "title": "A", "artist": "B" }] }
              ]
            }
            """.trimIndent(),
        )
        val own = mergeOffline(listOf(OfflinePlaylist(OfflinePlaylists.LIKED_ID, "Liked songs", emptyList())), file.playlists.map { it.toOffline() })
        assertEquals(listOf("liked", "pabc"), own.map { it.id })
        val song = own[0].songs.single()
        assertEquals("Seven", song.title)
        assertEquals("content://media/external/audio/media/7", song.localUri)
        assertEquals(1_700_000_000L, song.localDateAddedSeconds)
        assertEquals("A", file.importedPlaylists.single().toImported().songs.single().title)
    }

    @Test
    fun `restores backups made by BitChord and other forks`() {
        val bitchordJson = """
            {
              "app": "bitchord",
              "version": 1,
              "versionName": "1.10.1",
              "exportedAt": "2026-10-01T12:00:00Z",
              "settings": {
                "theme_mode": { "type": "string", "value": "AMOLED" },
                "equalizer_enabled": { "type": "bool", "value": "true" }
              },
              "listening": []
            }
        """.trimIndent()
        val bitchord = Backup.decodeBackup(bitchordJson)
        assertEquals("bitchord", bitchord.app)
        assertEquals("AMOLED", bitchord.settings["theme_mode"]?.decoded())
        assertTrue(bitchord.localViewPrefs.isEmpty())
        // An empty one is still known by its name; the same from a stranger is not.
        assertTrue(runCatching { Backup.decodeBackup("""{"app": "BitChord", "version": 1}""") }.isSuccess)
        assertTrue(runCatching { Backup.decodeBackup("""{"app": "stranger", "version": 1}""") }.isFailure)

        val forkJson = """
            {
              "app": "auris",
              "version": 1,
              "versionName": "1.12.0",
              "settings": {
                "crossfade_seconds": { "type": "int", "value": "4" }
              },
              "unknownForkField": true
            }
        """.trimIndent()
        val fork = Backup.decodeBackup(forkJson)
        assertEquals("auris", fork.app)
        assertEquals(4, fork.settings["crossfade_seconds"]?.decoded())
    }

    private fun song(uri: String, title: String = uri, cover: String? = null) =
        Song(videoId = uri, title = title, artist = "Artist", thumbnailUrl = cover, localUri = uri, trackNumber = 3)

    @Test
    fun `playlists survive the file`() {
        val own = OfflinePlaylist(
            id = "p1",
            title = "Road",
            songs = listOf(song("content://media/external/audio/media/7", "Seven")),
            sourceKey = "/Music/road.m3u",
            sourceModifiedMs = 42L,
            userModified = true,
            customCoverPath = "/data/user/0/x/files/custom_art/p1.jpg",
        )
        val imported = LocalPlaylist(
            id = "sp_local_1",
            title = "Imported",
            songs = listOf(Song(videoId = "abc", title = "A", artist = "B", thumbnailUrl = "https://example.com/a.jpg", isVideo = true)),
        )
        val decoded = Backup.decodeBackup(
            Backup.encodeBackup(
                Backup.BackupFile(
                    playlists = listOf(BackupPlaylist.of(own)),
                    importedPlaylists = listOf(BackupPlaylist.of(imported)),
                ),
            ),
        )
        assertEquals(listOf(own.copy(customCoverPath = null)), decoded.playlists.map { it.toOffline() })
        assertEquals(listOf(imported), decoded.importedPlaylists.map { it.toImported() })
    }

    @Test
    fun `a cover inside the old app is not carried over`() {
        assertEquals(null, BackupSong.of(song("a", cover = "file:///data/user/0/x/files/a.jpg")).thumbnailUrl)
        assertEquals("content://art/1", BackupSong.of(song("a", cover = "content://art/1")).thumbnailUrl)
    }

    @Test
    fun `restoring joins likes and keeps what only this device has`() {
        fun liked(vararg uris: String) = OfflinePlaylist(OfflinePlaylists.LIKED_ID, "Liked", uris.map { song(it) })
        val here = listOf(
            liked("a", "b"),
            OfflinePlaylist("mine", "Mine", listOf(song("x"))),
            OfflinePlaylist("both", "Here", listOf(song("x")), customCoverPath = "/cover.jpg"),
            OfflinePlaylist("scan2", "Scanned", listOf(song("x")), sourceKey = "/Music/a.m3u"),
        )
        val file = listOf(
            liked("b", "c"),
            OfflinePlaylist("both", "File", listOf(song("y"))),
            OfflinePlaylist("scan1", "Edited", listOf(song("y")), sourceKey = "/Music/a.m3u", userModified = true),
            OfflinePlaylist("new", "New", listOf(song("z"))),
        )
        val merged = mergeOffline(here, file)

        assertEquals(listOf("liked", "mine", "both", "scan1", "new"), merged.map { it.id })
        assertEquals(listOf("a", "b", "c"), merged[0].songs.map { it.localUri })
        assertEquals("File", merged[2].title)
        assertEquals("/cover.jpg", merged[2].customCoverPath)
        assertEquals("Edited", merged[3].title)
        assertEquals(here, mergeOffline(here, emptyList()))
    }

    @Test
    fun `restoring keeps every liked track of a one-file album`() {
        fun clip(from: Long, to: Long) = song("content://media/external/audio/media/9", "Part $from").copy(clipStartMs = from, clipEndMs = to)
        val file = OfflinePlaylist(OfflinePlaylists.LIKED_ID, "Liked", listOf(clip(0, 10), clip(10, 20), clip(20, 30)))
        val merged = mergeOffline(listOf(OfflinePlaylist(OfflinePlaylists.LIKED_ID, "Liked", listOf(clip(10, 20)))), listOf(file))
        assertEquals(listOf(10L, 0L, 20L), merged.single().songs.map { it.clipStartMs })
    }

    @Test
    fun `on another phone a song is found by its place or its name, never by its number`() {
        fun id(n: Int) = "content://media/external/audio/media/$n"
        fun saved(n: Int, title: String, path: String?) = BackupSong(videoId = id(n), title = title, artist = "Artist", localUri = id(n), localPath = path, thumbnailUrl = "content://media/external/audio/albumart/1")
        fun here(n: Int, title: String, path: String) = DeviceFile(id(n), path, title, "Artist", "content://media/external/audio/albumart/$n")
        val files = listOf(
            here(1, "Same", "/m/same.flac"),
            here(2, "Retagged", "/m/place.flac"),
            here(3, "Renamed", "/m/new name.flac"),
            here(7, "Somebody else", "/m/other.flac"),
            here(8, "Twice", "/a/twice.flac"),
            here(9, "Twice", "/b/twice 2.flac"),
        )
        val songs = listOf(
            saved(1, "Same", "/m/same.flac"),
            saved(7, "Old title", "/m/place.flac"),
            saved(7, "renamed", "/m/old name.flac"),
            saved(7, "Not here", "/m/not here.flac"),
            saved(7, "Twice", "/x/twice 2.flac"),
            saved(7, "Twice", "/x/unknown.flac"),
            saved(7, "No place", null),
        )
        val relinked = listOf(BackupPlaylist("p", "P", songs)).relinked(files).single().songs

        assertEquals(songs[0], relinked[0])
        assertEquals(
            listOf(id(2), id(3), "file:///m/not%20here.flac", id(9), "file:///x/unknown.flac", "file:///No%20place"),
            relinked.drop(1).map { it.localUri },
        )
        assertEquals(relinked.map { it.localUri }, relinked.map { it.videoId })
        assertEquals("content://media/external/audio/albumart/2", relinked[1].thumbnailUrl)
        assertEquals(null, relinked[3].thumbnailUrl)
    }

    @Test
    fun `restoring imported playlists replaces by id and adds the rest`() {
        val here = listOf(LocalPlaylist("1", "Here", emptyList()), LocalPlaylist("2", "Only here", emptyList()))
        val file = listOf(LocalPlaylist("1", "File", emptyList()), LocalPlaylist("3", "Only file", emptyList()))
        assertEquals(listOf("File", "Only here", "Only file"), mergeImported(here, file).map { it.title })
    }

    @Test
    fun `a file whose playlists are broken is refused whole`() {
        val broken = """{"app": "shift", "version": 1, "settings": {}, "playlists": [{"title": "no id"}]}"""
        assertTrue(runCatching { Backup.decodeBackup(broken) }.isFailure)
    }

    @Test
    fun `rejects unrelated json and future schema versions`() {
        val unrelated = runCatching { Backup.decodeBackup("""{"hello": "world"}""") }
        assertTrue(unrelated.isFailure)

        val future = runCatching {
            Backup.decodeBackup("""{"app": "shift", "version": 99, "settings": {"a": {"type": "bool", "value": "true"}}}""")
        }
        assertTrue(future.isFailure)
    }
}
