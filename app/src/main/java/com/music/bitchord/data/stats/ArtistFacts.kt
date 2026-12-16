package com.music.bitchord.data.stats

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * What the Replay knows about an artist beyond their name: their picture and
 * their page.
 *
 * Listening is counted per *name*, because a name is the only thing every track
 * carries — see [ListeningStats]. The pictures here were collected by earlier
 * versions and are kept as they are: nothing is looked up any more, and an
 * artist without an entry is drawn with the track's own sleeve.
 */
object ArtistFacts {

    private val json = Json { ignoreUnknownKeys = true }

    /** artist (lowercased) → what is known about them. */
    private val known = ConcurrentHashMap<String, StoredArtist>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Bumped once the stored entries are in, so a Replay already open rebuilds its charts. */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun init(context: Context) {
        val file = File(context.filesDir, FILE_NAME)
        scope.launch { load(file) }
    }

    /** Whether a genre chart can be drawn at all on this build and these settings. */
    val genresAvailable: Boolean = false

    fun genresFor(artist: String): List<String> {
        if (!genresAvailable) return emptyList()
        return known[key(artist)]?.genres.orEmpty()
    }

    /** A picture of the artist, or null to fall back to whatever the row has. */
    fun imageFor(artist: String): String? = known[key(artist)]?.image

    /** The artist's page, where an earlier version recorded one. */
    fun browseIdFor(artist: String): String? = known[key(artist)]?.browseId

    private fun key(artist: String): String = artist.trim().lowercase(Locale.ROOT)

    internal fun load(file: File) {
        if (!file.exists()) return
        runCatching {
            json.decodeFromString(Stored.serializer(), file.readText())
        }.onSuccess { stored ->
            stored.artists.forEach { known[it.key] = it }
            _revision.value++
        }.onFailure {
            Log.w(TAG, "Could not read the stored artists", it)
        }
    }

    @Serializable
    private data class Stored(val version: Int = 2, val artists: List<StoredArtist> = emptyList())

    @Serializable
    data class StoredArtist(
        val key: String,
        val genres: List<String> = emptyList(),
        val genresAt: Long = 0L,
        val image: String? = null,
        val browseId: String? = null,
        val cardAt: Long = 0L,
    )

    private const val TAG = "BitChordArtists"
    private const val FILE_NAME = "artist_facts.json"
}
