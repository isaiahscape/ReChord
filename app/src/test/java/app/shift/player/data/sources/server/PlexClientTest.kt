package app.shift.player.data.sources.server

import app.shift.player.data.sources.BrowseNode
import app.shift.player.data.sources.PageRequest
import app.shift.player.data.sources.SourceConfig
import app.shift.player.data.sources.SourceKind
import app.shift.player.data.sources.StreamRequest
import app.shift.player.data.sources.server.plex.PlexAuth
import app.shift.player.data.sources.server.plex.PlexClient
import app.shift.player.data.sources.server.plex.PlexConnections
import app.shift.player.data.sources.server.plex.PxResource
import app.shift.player.data.sources.server.plex.PxConnection
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The Plex source against a server whose answers are shaped like a Plex Media
 * Server's JSON: where the token goes, what is asked for, and what comes back.
 */
class PlexClientTest {

    private lateinit var server: MockWebServer
    private val routes = mutableMapOf<String, (RecordedRequest) -> MockResponse>()
    private val seen = mutableListOf<RecordedRequest>()

    private fun session(connections: List<ServerConnection> = emptyList()) = ServerSession(
        token = "secret-token",
        userId = "account-1",
        userName = "anna",
        serverId = "machine-1",
        deviceId = "client-1",
        connections = connections,
    )

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                synchronized(seen) { seen += request }
                return routes[request.requestUrl?.encodedPath.orEmpty()]?.invoke(request)
                    ?: MockResponse().setResponseCode(404)
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun base() = server.url("/").toString().trimEnd('/')

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private fun route(path: String, body: String) { routes[path] = { json(body) } }

    private fun client(connections: List<ServerConnection> = emptyList(), url: String = base()) =
        PlexClient(url, session(connections), "1.0", allowRelay = true)

    private fun source() = MediaServerSource(SourceConfig(id = "px-test", kind = SourceKind.PLEX, baseUrl = base()), client())

    private fun requests(path: String) = synchronized(seen) { seen.filter { it.requestUrl?.encodedPath == path } }

    private val sections = """{"MediaContainer":{"Directory":[
        {"key":"1","type":"artist","title":"Music"},{"key":"2","type":"movie","title":"Films"}]}}"""

    private fun track(id: String, codec: String = "flac", container: String = "flac") = """
        {"ratingKey":"$id","type":"track","title":"Song $id","parentTitle":"Album","parentRatingKey":"al-1",
         "grandparentTitle":"Album Artist","originalTitle":"Track Artist","duration":215000,
         "thumb":"/library/metadata/al-1/thumb/1",
         "Media":[{"bitrate":1411,"audioCodec":"$codec","container":"$container",
           "Part":[{"key":"/library/parts/9$id/1600/file.$container","container":"$container",
             "Stream":[{"streamType":2,"codec":"$codec","bitDepth":24,"samplingRate":96000}]}]}]}
    """.trimIndent()

    // ── Tracks and streams ──────────────────────────────────────────────

    @Test
    fun `a Plex track becomes a song, with the token only in a header`() = runBlocking {
        route("/library/sections", sections)
        route("/library/sections/1/search", """{"MediaContainer":{"Metadata":[${track("t1")}]}}""")
        val song = source().search("song", 10).single()

        assertEquals("src:px-test::t1", song.videoId)
        assertEquals("Track Artist", song.artist)
        assertEquals("Album", song.albumName)
        assertEquals("3:35", song.durationText)
        assertTrue(song.sourceHiRes)
        assertEquals(ServerArtwork.uri("px-test", "/library/metadata/al-1/thumb/1"), song.thumbnailUrl)
        val search = requests("/library/sections/1/search").single()
        assertEquals("10", search.requestUrl?.queryParameter("type"))
        assertEquals("secret-token", search.getHeader("X-Plex-Token"))
        assertEquals("client-1", search.getHeader("X-Plex-Client-Identifier"))
        assertFalse(search.requestUrl.toString().contains("secret-token"))
        // The film library is never searched.
        assertTrue(requests("/library/sections/2/search").isEmpty())
    }

    @Test
    fun `lossless plays the stored file at its part key`() = runBlocking {
        route("/library/metadata/t1", """{"MediaContainer":{"Metadata":[${track("t1")}]}}""")
        val stream = source().stream("t1", StreamRequest.Lossless)!!
        assertTrue(stream.url.endsWith("/library/parts/9t1/1600/file.flac"))
        assertFalse(stream.url.contains("secret-token"))
        assertEquals("secret-token", stream.headers["X-Plex-Token"])
        assertEquals("flac", stream.format.codec)
        assertEquals(24, stream.format.bitDepth)
    }

    @Test
    fun `a cap plays the stored file too, its format said as it is`() = runBlocking {
        route("/library/metadata/t1", """{"MediaContainer":{"Metadata":[${track("t1")}]}}""")
        val stream = source().stream("t1", StreamRequest.Capped(160))!!
        assertTrue(stream.url.endsWith("/file.flac"))
        assertEquals("flac", stream.format.codec)
    }

    @Test
    fun `ALAC in an m4a is lossless and AAC lossy, as on Jellyfin`() {
        val alac = PlexClient.trackOf(
            app.shift.player.data.sources.server.plex.PxMetadata(
                ratingKey = "a", type = "track", title = "A",
                media = listOf(app.shift.player.data.sources.server.plex.PxMedia(audioCodec = "alac", container = "mp4")),
            ),
        )!!
        val aac = PlexClient.trackOf(
            app.shift.player.data.sources.server.plex.PxMetadata(
                ratingKey = "b", type = "track", title = "B",
                media = listOf(app.shift.player.data.sources.server.plex.PxMedia(audioCodec = null, container = "m4a")),
            ),
        )!!
        assertEquals("alac", alac.media?.codec)
        assertTrue(alac.media!!.format.isLossless == true)
        assertEquals("m4a", aac.media?.codec)
        assertFalse(aac.media!!.format.isLossless == true)
    }

    @Test
    fun `the Cast URL is the only one with the token`() {
        val track = ServerTrack("t1", "T", "A", null, null, null, null, null, streamKey = "/library/parts/1/2/file.flac")
        assertEquals("secret-token", client().castUrl(track).toHttpUrl().queryParameter("X-Plex-Token"))
        assertFalse(client().artworkUrl("/library/metadata/1/thumb/2", 500).contains("secret-token"))
    }

    // ── Browsing ────────────────────────────────────────────────────────

    @Test
    fun `every song is paged across all music libraries as one list`() = runBlocking {
        route(
            "/library/sections",
            """{"MediaContainer":{"Directory":[{"key":"1","type":"artist"},{"key":"3","type":"artist"}]}}""",
        )
        routes["/library/sections/1/all"] = { req ->
            val start = req.getHeader("X-Plex-Container-Start")!!.toInt()
            val size = req.getHeader("X-Plex-Container-Size")!!.toInt()
            val items = (start until minOf(start + size, 3)).joinToString(",") { track("a$it") }
            json("""{"MediaContainer":{"totalSize":3,"Metadata":[$items]}}""")
        }
        routes["/library/sections/3/all"] = { req ->
            val start = req.getHeader("X-Plex-Container-Start")!!.toInt()
            val size = req.getHeader("X-Plex-Container-Size")!!.toInt()
            val items = (start until minOf(start + size, 2)).joinToString(",") { track("b$it") }
            json("""{"MediaContainer":{"totalSize":2,"Metadata":[$items]}}""")
        }
        val page = client().browse(BrowseNode.AllSongs, PageRequest(start = 2, size = 2))
        assertEquals(listOf("a2", "b0"), page.tracks.map { it.id })
        assertEquals(5, page.total)
        assertTrue(requests("/library/sections/1/all").all { it.requestUrl?.queryParameter("type") == "10" })
    }

    @Test
    fun `an artist answers with its songs and its albums`() = runBlocking {
        route("/library/metadata/ar-1/allLeaves", """{"MediaContainer":{"totalSize":1,"Metadata":[${track("t1")}]}}""")
        route(
            "/library/metadata/ar-1/children",
            """{"MediaContainer":{"Metadata":[{"ratingKey":"al-1","type":"album","title":"First","parentTitle":"Artist","year":2001,"thumb":"/t"}]}}""",
        )
        val page = client().browse(BrowseNode.Artist("ar-1"), PageRequest(0))
        assertEquals(1, page.tracks.size)
        val album = page.folders.single()
        assertEquals(BrowseNode.Album("al-1"), album.node)
        assertEquals("Artist • 2001", album.subtitle)
    }

    @Test
    fun `only audio playlists are listed`() = runBlocking {
        route(
            "/playlists",
            """{"MediaContainer":{"size":2,"Metadata":[
                {"ratingKey":"p1","type":"playlist","title":"Road trip","playlistType":"audio","composite":"/c"},
                {"ratingKey":"p2","type":"playlist","title":"Films","playlistType":"video"}]}}""",
        )
        val page = client().browse(BrowseNode.Playlists, PageRequest(0))
        assertEquals(listOf("Road trip"), page.folders.map { it.title })
        assertEquals("audio", requests("/playlists").single().requestUrl?.queryParameter("playlistType"))
    }

    // ── Play reports ────────────────────────────────────────────────────

    @Test
    fun `a finished track is reported stopped, then scrobbled`() = runBlocking {
        routes["/:/timeline"] = { MockResponse() }
        routes["/:/scrobble"] = { MockResponse() }
        client().report(PlayReport("t1", PlayState.STOPPED, 200_000, 215_000, finished = true))

        val timeline = requests("/:/timeline").single().requestUrl!!
        assertEquals("stopped", timeline.queryParameter("state"))
        assertEquals("200000", timeline.queryParameter("time"))
        assertEquals("215000", timeline.queryParameter("duration"))
        assertEquals("t1", requests("/:/scrobble").single().requestUrl?.queryParameter("key"))
    }

    @Test
    fun `a skipped track is not scrobbled`() = runBlocking {
        routes["/:/timeline"] = { MockResponse() }
        client().report(PlayReport("t1", PlayState.STOPPED, 10_000, 215_000, finished = false))
        assertTrue(requests("/:/scrobble").isEmpty())
    }

    // ── Addresses ───────────────────────────────────────────────────────

    @Test
    fun `addresses are tried home first, the relay last and only when allowed`() {
        val all = listOf(
            ServerConnection("https://relay.example", relay = true),
            ServerConnection("http://203.0.113.5:32400"),
            ServerConnection("https://203-0-113-5.abc.plex.direct:32400"),
            ServerConnection("http://192.168.1.10:32400", local = true),
            ServerConnection("https://192-168-1-10.abc.plex.direct:32400", local = true),
        )
        assertEquals(
            listOf(
                "https://192-168-1-10.abc.plex.direct:32400",
                "http://192.168.1.10:32400",
                "https://203-0-113-5.abc.plex.direct:32400",
                "http://203.0.113.5:32400",
                "https://relay.example",
            ),
            PlexConnections.order(all, allowRelay = true) { true }.map { it.uri },
        )
        assertTrue(PlexConnections.order(all, allowRelay = false) { true }.none { it.relay })
        assertTrue(PlexConnections.order(all, allowRelay = true) { false }.all { it.uri.startsWith("https://") })
    }

    @Test
    fun `when the address in use stops answering, the next one that does is used`() = runBlocking {
        route("/identity", """{"MediaContainer":{"machineIdentifier":"machine-1"}}""")
        route("/library/sections", sections)
        // Nothing listens on port 9 of localhost: the stored address is dead.
        val dead = "http://127.0.0.1:9"
        val connections = listOf(ServerConnection(dead, local = true), ServerConnection(base()))
        val client = client(connections, url = dead)
        client.checkSession()
        assertEquals(MediaServerHttp.normalizeBase(base()), client.baseUrl)
    }

    @Test(expected = MediaServerException::class)
    fun `a refused token is not retried on other addresses`(): Unit = runBlocking {
        routes["/library/sections"] = { MockResponse().setResponseCode(401) }
        client(listOf(ServerConnection(base()), ServerConnection("http://127.0.0.1:9"))).checkSession()
    }

    // ── Account ─────────────────────────────────────────────────────────

    @Test
    fun `only servers with an address are offered, owned ones first`() {
        val shared = PlexAuth.serverOf(
            PxResource(
                name = "Friend", clientIdentifier = "m2", provides = "server", accessToken = "x",
                connections = listOf(PxConnection(uri = "https://a.plex.direct:32400")),
            ),
        )!!
        assertFalse(shared.owned)
        assertNull(PlexAuth.serverOf(PxResource(name = "Phone", clientIdentifier = "m3", provides = "player,client")))
        assertNull(PlexAuth.serverOf(PxResource(name = "Nowhere", clientIdentifier = "m4", provides = "server")))
    }

    @Test
    fun `a typed token gets the same account id every time, without holding the token`() {
        val id = MediaServerIds.tokenAccountId("abc")
        assertEquals(id, MediaServerIds.tokenAccountId("abc"))
        assertFalse(id.contains("abc"))
        assertEquals("open", MediaServerIds.tokenAccountId(""))
    }
}
