package app.shift.player.data.sources.server

import app.shift.player.data.model.BrowseType
import app.shift.player.data.model.HomeShelf
import app.shift.player.data.model.ShelfItem
import app.shift.player.data.model.Song
import app.shift.player.data.sources.BrowsableSource
import app.shift.player.data.sources.BrowseFolder
import app.shift.player.data.sources.BrowseNode
import app.shift.player.data.sources.PageRequest
import app.shift.player.data.sources.SourceRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * The pages a media server's library opens as: its front page, and each
 * album, artist and playlist under it.
 *
 * Page ids: `server:<configId>` for the front page,
 * `server:<configId>:album:<id>`, `:artist:<id>` and `:playlist:<id>` for the
 * rest. Config ids never hold a colon (`jf-…`, `px-…`, or a UUID), so the
 * first two parts always split cleanly; a server's own item id is taken whole
 * from what is left.
 *
 * Every page is read fresh on each visit and never cached: a listing is only
 * as good as the server's answer right now, and an error is not kept.
 */
object ServerPages {

    const val PREFIX = "server:"

    /** Songs asked for per page. */
    const val SONG_PAGE = PageRequest.DEFAULT_SIZE

    /**
     * Folders asked for on the front page. The carousels show a handful and
     * "Show all" the rest of what was read.
     */
    const val FOLDER_PAGE = 500

    /** The most songs one page reads in, page by page, before it stops. */
    const val MAX_SONGS = 5_000

    fun isServerPage(browseId: String) = browseId.startsWith(PREFIX)

    fun rootId(configId: String) = PREFIX + configId

    fun idOf(configId: String, node: BrowseNode): String = when (node) {
        is BrowseNode.Album -> "$PREFIX$configId:album:${node.id}"
        is BrowseNode.Artist -> "$PREFIX$configId:artist:${node.id}"
        is BrowseNode.Playlist -> "$PREFIX$configId:playlist:${node.id}"
        else -> rootId(configId)
    }

    /** The `(configId, node)` a page id names, or null for any other id. */
    fun parse(browseId: String): Pair<String, BrowseNode>? {
        if (!browseId.startsWith(PREFIX)) return null
        val parts = browseId.removePrefix(PREFIX).split(':', limit = 3)
        val configId = parts[0].takeIf { it.isNotBlank() } ?: return null
        if (parts.size == 1) return configId to BrowseNode.Root
        if (parts.size < 3 || parts[2].isBlank()) return null
        val id = parts[2]
        val node = when (parts[1]) {
            "album" -> BrowseNode.Album(id)
            "artist" -> BrowseNode.Artist(id)
            "playlist" -> BrowseNode.Playlist(id)
            else -> return null
        }
        return configId to node
    }

    /** How the page is laid out: an album numbers its tracks, the rest are lists. */
    fun typeOf(browseId: String): BrowseType = when (parse(browseId)?.second) {
        is BrowseNode.Album -> BrowseType.ALBUM
        else -> BrowseType.PLAYLIST
    }

    /**
     * The first page of [browseId]: its songs, the carousels above them, and
     * the server's count of all its songs. Null when [browseId] is not a
     * server page or its server is no longer set up.
     *
     * @param sectionTitle the carousel heading for [BrowseNode.Albums],
     *   [BrowseNode.Artists] or [BrowseNode.Playlists].
     */
    suspend fun first(browseId: String, sectionTitle: (BrowseNode) -> String): Result<Listing>? {
        val (configId, node) = parse(browseId) ?: return null
        val source = SourceRegistry.instance(configId) as? BrowsableSource ?: return null
        return try {
            Result.success(
                if (node == BrowseNode.Root) front(configId, source, sectionTitle) else page(configId, node, source, sectionTitle),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** The songs of [browseId] from [start] on, for a page already open. Empty when there are no more. */
    suspend fun more(browseId: String, start: Int): Result<List<Song>> {
        val (configId, node) = parse(browseId) ?: return Result.success(emptyList())
        val source = SourceRegistry.instance(configId) as? BrowsableSource ?: return Result.success(emptyList())
        val songsNode = if (node == BrowseNode.Root) BrowseNode.AllSongs else node
        return try {
            Result.success(source.browse(songsNode, PageRequest(start, SONG_PAGE)).songs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Every song of [browseId], page by page up to [MAX_SONGS], without the
     * carousels: what Play, Shuffle or Add to queue on a card act on. Null when
     * it is not a server page or its server is gone. A page that fails after
     * the first ends the list where it is.
     */
    suspend fun all(browseId: String): Result<List<Song>>? {
        val (configId, _) = parse(browseId) ?: return null
        if (SourceRegistry.instance(configId) !is BrowsableSource) return null
        val songs = mutableListOf<Song>()
        while (songs.size < MAX_SONGS) {
            val page = more(browseId, songs.size)
            val next = page.getOrNull()
            if (next == null) {
                if (songs.isEmpty()) return Result.failure(page.exceptionOrNull() ?: IllegalStateException())
                break
            }
            if (next.isEmpty()) break
            songs += next
            if (next.size < SONG_PAGE) break
        }
        return Result.success(songs.take(MAX_SONGS))
    }

    /**
     * The front page: albums, artists and playlists as carousels, then every
     * song. Asked side by side; a carousel the server can't list is left out,
     * but the songs are the page, so their failure is the page's.
     */
    private suspend fun front(
        configId: String,
        source: BrowsableSource,
        sectionTitle: (BrowseNode) -> String,
    ): Listing = coroutineScope {
        val folderNodes = listOf(BrowseNode.Albums, BrowseNode.Artists, BrowseNode.Playlists)
        val shelves = folderNodes.map { node ->
            async {
                val folders = try {
                    source.browse(node, PageRequest(0, FOLDER_PAGE)).folders
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyList()
                }
                shelfOf(configId, sectionTitle(node), folders)
            }
        }
        val songs = source.browse(BrowseNode.AllSongs, PageRequest(0, SONG_PAGE))
        Listing(
            songs = songs.songs,
            total = songs.total,
            sections = shelves.mapNotNull { it.await() },
            title = source.displayName,
            subtitle = null,
        )
    }

    private suspend fun page(
        configId: String,
        node: BrowseNode,
        source: BrowsableSource,
        sectionTitle: (BrowseNode) -> String,
    ): Listing {
        val answer = source.browse(node, PageRequest(0, SONG_PAGE))
        return Listing(
            songs = answer.songs,
            total = answer.total,
            sections = listOfNotNull(shelfOf(configId, sectionTitle(BrowseNode.Albums), answer.folders)),
            title = null,
            subtitle = (node as? BrowseNode.Album)?.let { answer.songs.firstOrNull()?.artist?.ifBlank { null } },
            artwork = answer.songs.firstNotNullOfOrNull { it.thumbnailUrl },
        )
    }

    private fun shelfOf(configId: String, title: String, folders: List<BrowseFolder>): HomeShelf? =
        folders.takeIf { it.isNotEmpty() }?.let { list ->
            HomeShelf(
                title = title,
                items = list.map { folder ->
                    ShelfItem(
                        title = folder.title,
                        subtitle = folder.subtitle.orEmpty(),
                        thumbnailUrl = folder.artwork,
                        videoId = null,
                        browseId = idOf(configId, folder.node),
                    )
                },
            )
        }

    /** What a server page opens on. */
    data class Listing(
        val songs: List<Song>,
        /** All of the page's songs, as the server counts them; more pages follow while fewer are in hand. */
        val total: Int?,
        val sections: List<HomeShelf>,
        /** The page's own name, when the page id alone doesn't give it. */
        val title: String?,
        val subtitle: String?,
        val artwork: String? = null,
    )
}
