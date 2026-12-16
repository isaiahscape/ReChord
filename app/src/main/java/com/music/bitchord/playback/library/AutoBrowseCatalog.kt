package com.music.bitchord.playback.library

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.util.LruCache
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.music.bitchord.data.LocalMediaRepository
import com.music.bitchord.data.model.NOTIFICATION_ART_PX
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.artworkAt
import com.music.bitchord.download.Downloads
import com.music.bitchord.data.OfflinePlaylists
import com.music.bitchord.data.sources.SourceRegistry
import com.music.bitchord.playback.LastPlayed
import com.music.bitchord.playback.toMediaItem
import com.music.bitchord.playback.toSong
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import com.music.bitchord.playback.QueueSource

/**
 * What Android Auto and other browsers are shown: the folders, search results
 * and the items built from them.
 */
internal class AutoBrowseCatalog(
    private val context: Context,
    private val songCache: LruCache<String, Song>,
) {
    val searchResults = ConcurrentHashMap<String, List<Song>>()

    /** The last queue this device played, newest first: what it had reached, not what was still to come. */
    fun recentSongs(): List<Song> {
        val last = LastPlayed.load() ?: return emptyList()
        return last.songs.take(last.index + 1).asReversed().distinctBy { it.videoId }
    }

    /** The device's own playlist under [browseId], without the files deleted since they were added. */
    suspend fun playlistSongs(browseId: String): List<Song> =
        OfflinePlaylists.get(browseId)?.let { LocalMediaRepository.present(context, it.songs) }.orEmpty()

    suspend fun likedSongs(): List<Song> = playlistSongs(OfflinePlaylists.PREFIX + OfflinePlaylists.LIKED_ID)

    /** Every playlist but the liked songs, which have a folder of their own. */
    fun playlistItems(): List<MediaItem> =
        OfflinePlaylists.playlists.value.filterNot { it.isLiked }.map { playlist ->
            createGridPlaylistItem(
                mediaId = "playlist:${playlist.browseId}",
                title = playlist.title,
                artworkUrl = playlist.customCoverUrl() ?: playlist.songs.firstNotNullOfOrNull { it.thumbnailUrl },
            )
        }

    class ExpiredBrowseContextException :
        IllegalArgumentException("Browse context expired; reopen the folder")

    data class AutoBrowseContext(
        val songs: List<Song>,
        val source: QueueSource,
    )

    // Each browse response retains its own order, even if another client browses later.
    val autoBrowseContexts = LinkedHashMap<String, AutoBrowseContext>()

    fun autoBrowseItems(songs: List<Song>, source: QueueSource): List<MediaItem> {
        if (songs.isEmpty()) return emptyList()
        val context = AutoBrowseContext(songs, source)
        val token = synchronized(autoBrowseContexts) {
            val existing = autoBrowseContexts.entries.firstOrNull { it.value == context }
            if (existing != null) {
                // Re-insert to refresh MRU order in LinkedHashMap
                autoBrowseContexts.remove(existing.key)
                autoBrowseContexts[existing.key] = context
                existing.key
            } else {
                UUID.randomUUID().toString().also { key ->
                    if (autoBrowseContexts.size >= 32) autoBrowseContexts.remove(autoBrowseContexts.keys.first())
                    autoBrowseContexts[key] = context
                }
            }
        }
        return songs.mapIndexed { index, song ->
            song.toMediaItem().buildUpon()
                .setMediaId("auto-browse:$token:$index")
                .build()
        }
    }

    fun buildContentStyleBundle(browsableHint: Int, playableHint: Int): Bundle =
        Bundle().apply {
            putInt(EXTRA_CONTENT_STYLE_BROWSABLE_HINT, browsableHint)
            putInt(EXTRA_CONTENT_STYLE_PLAYABLE_HINT, playableHint)
            putInt(EXTRA_CONTENT_STYLE_BROWSABLE_HINT_AX, browsableHint)
            putInt(EXTRA_CONTENT_STYLE_PLAYABLE_HINT_AX, playableHint)
            putInt(EXTRA_CONTENT_STYLE_BROWSABLE_HINT_LEGACY, browsableHint)
            putInt(EXTRA_CONTENT_STYLE_PLAYABLE_HINT_LEGACY, playableHint)
            putInt("android.media.extras.CONTENT_STYLE_BROWSABLE_HINT", browsableHint)
            putInt("android.media.extras.CONTENT_STYLE_PLAYABLE_HINT", playableHint)
            putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", browsableHint)
            putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", playableHint)
            putBoolean(EXTRA_CONTENT_STYLE_SUPPORTED, true)
            putBoolean(EXTRA_CONTENT_STYLE_SUPPORTED_AX, true)
        }

    fun rememberBrowsePage(items: List<MediaItem>) {
        for (item in items) {
            if (item.mediaMetadata.isPlayable == true && item.mediaMetadata.isBrowsable != true &&
                songCache[item.mediaId] == null
            ) {
                songCache.put(item.mediaId, item.toSong())
            }
        }
    }

    /** Android Auto may ask for a previously browsed ID long after its page was evicted. */
    suspend fun findBrowseSong(id: String): Song? {
        songCache[id]?.let { return it }
        for (songs in searchResults.values) {
            songs.firstOrNull { it.videoId == id }?.let { return it }
        }

        val localUri = Downloads.verifiedSavedUri(id) ?: id.takeIf { AUTO_MEDIA_STORE_AUDIO_ID.matches(it) }
        if (localUri != null) {
            return LocalMediaRepository.songFromUri(context, Uri.parse(localUri)).copy(videoId = id)
        }
        return null
    }

    fun <T> paginate(items: List<T>, page: Int, pageSize: Int): List<T> {
        if (page < 0 || pageSize <= 0 || items.isEmpty()) return emptyList()
        val safePageSize = pageSize.coerceAtMost(MAX_AUTO_PAGE_SIZE)
        val fromLong = page.toLong() * safePageSize.toLong()
        if (fromLong >= items.size.toLong()) return emptyList()
        val from = fromLong.toInt()
        val to = (fromLong + safePageSize).coerceAtMost(items.size.toLong()).toInt()
        return items.subList(from, to)
    }

    fun createGridPlaylistItem(
        mediaId: String,
        title: String,
        subtitle: String? = null,
        artworkUrl: String? = null,
        folderType: Int = MediaMetadata.FOLDER_TYPE_PLAYLISTS,
    ): MediaItem = MediaItem.Builder()
        .setMediaId(mediaId)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setArtworkUri(artworkUrl?.artworkAt(NOTIFICATION_ART_PX)?.let(Uri::parse))
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setFolderType(folderType)
                .setExtras(buildContentStyleBundle(CONTENT_STYLE_GRID_ITEM_HINT_VALUE, CONTENT_STYLE_LIST_ITEM_HINT_VALUE))
                .build(),
        )
        .build()

    /** What on the device and at the enabled add-ons answers [query], the device's own first. */
    suspend fun searchAll(query: String): List<Song> {
        val safeQuery = query.trim().take(MAX_AUTO_SEARCH_QUERY_CHARS)
        if (safeQuery.isEmpty()) return emptyList()
        return coroutineScope {
            val device = async { searchDevice(safeQuery) }
            val addons = SourceRegistry.active().map { addon ->
                async {
                    withTimeoutOrNull(ADDON_SEARCH_TIMEOUT_MS) {
                        try {
                            addon.search(safeQuery)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            emptyList()
                        }
                    }.orEmpty()
                }
            }
            (device.await() + addons.awaitAll().flatten()).distinctBy { it.videoId }
        }
    }

    private suspend fun searchDevice(query: String): List<Song> {
        val songs = Downloads.getDownloadedSongs(context) + LocalMediaRepository.getLocalMusic(context)
        return songsMatching(songs, query)
    }

    fun storeSearchResults(query: String, songs: List<Song>) {
        while (searchResults.size >= MAX_AUTO_SEARCH_CACHE_ENTRIES) {
            val key = searchResults.keys.firstOrNull() ?: break
            searchResults.remove(key)
        }
        searchResults[query] = songs
        songs.forEach { songCache.put(it.videoId, it) }
    }

    fun createFolderItem(
        mediaId: String,
        title: String,
        subtitle: String? = null,
        folderType: Int = MediaMetadata.FOLDER_TYPE_MIXED,
        isGrid: Boolean = false,
    ): MediaItem {
        val style = if (isGrid) CONTENT_STYLE_GRID_ITEM_HINT_VALUE else CONTENT_STYLE_LIST_ITEM_HINT_VALUE
        val extras = buildContentStyleBundle(style, CONTENT_STYLE_LIST_ITEM_HINT_VALUE)
        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setFolderType(if (isGrid && folderType == MediaMetadata.FOLDER_TYPE_MIXED) MediaMetadata.FOLDER_TYPE_ALBUMS else folderType)
                    .setExtras(extras)
                    .build(),
            )
            .build()
    }

    fun createInfoItem(mediaId: String, title: String, subtitle: String? = null): MediaItem =
        MediaItem.Builder()
            .setMediaId(mediaId)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setIsBrowsable(false)
                    .setIsPlayable(false)
                    .setExtras(buildContentStyleBundle(CONTENT_STYLE_LIST_ITEM_HINT_VALUE, CONTENT_STYLE_LIST_ITEM_HINT_VALUE))
                    .build(),
            )
            .build()

    private companion object {
        /** How long a car's search waits for one add-on before answering without it. */
        const val ADDON_SEARCH_TIMEOUT_MS = 3_500L
    }
}

/** The [songs] with every word of [query] somewhere in their title, artist or album. */
internal fun songsMatching(songs: List<Song>, query: String): List<Song> {
    val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    return songs.filter { song ->
        words.all { word ->
            song.title.contains(word, ignoreCase = true) ||
                song.artist.contains(word, ignoreCase = true) ||
                song.albumName?.contains(word, ignoreCase = true) == true
        }
    }
}
