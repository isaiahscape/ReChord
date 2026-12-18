package app.shift.player.data.sources.server

import app.shift.player.data.sources.BrowseNode
import app.shift.player.data.sources.PageRequest
import app.shift.player.data.sources.SourceConfig
import app.shift.player.data.sources.SourceKind
import app.shift.player.data.sources.server.jellyfin.JellyfinClient
import kotlinx.coroutines.runBlocking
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
 * Browsing, play reports and lyrics against a server shaped like Jellyfin
 * (field names from its OpenAPI document): what is asked for, where the token
 * goes, and what comes back out.
 */
class JellyfinBrowseTest {

    private lateinit var server: MockWebServer
    private val routes = mutableMapOf<String, MockResponse>()
    private val seen = mutableListOf<RecordedRequest>()

    private val session = ServerSession(
        token = "secret-token",
        userId = "user-1",
        userName = "anna",
        serverId = "server-1",
        deviceId = "device-1",
    )

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                synchronized(seen) { seen += request }
                return routes[request.requestUrl?.encodedPath.orEmpty()] ?: MockResponse().setResponseCode(404)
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

    private fun source() = MediaServerSource(
        SourceConfig(id = "jf-test", kind = SourceKind.JELLYFIN, baseUrl = base()),
        JellyfinClient(base(), session, "1.0"),
    )

    private fun requests(path: String) = synchronized(seen) { seen.filter { it.requestUrl?.encodedPath == path } }

    private fun track(id: String) = """
        {"Id":"$id","Name":"Song $id","Type":"Audio","Album":"Album","AlbumId":"album-1","Artists":["Artist"],
         "RunTimeTicks":1800000000,"MediaSources":[{"Container":"mp3","Bitrate":320000,
           "MediaStreams":[{"Type":"Audio","Codec":"mp3","SampleRate":44100}]}]}
    """.trimIndent()

    // ── Browsing ────────────────────────────────────────────────────────

    @Test
    fun `an album page asks for its tracks in disc order, a page at a time, with the total`() = runBlocking {
        routes["/Items"] = json("""{"Items":[${track("t1")},${track("t2")}],"TotalRecordCount":42}""")
        val page = source().browse(BrowseNode.Album("album-1"), PageRequest(start = 200, size = 200))

        val url = requests("/Items").single().requestUrl!!
        assertEquals("album-1", url.queryParameter("parentId"))
        assertEquals("Audio", url.queryParameter("includeItemTypes"))
        assertEquals("200", url.queryParameter("startIndex"))
        assertEquals("200", url.queryParameter("limit"))
        assertEquals("true", url.queryParameter("enableTotalRecordCount"))
        assertTrue(url.queryParameter("sortBy").orEmpty().startsWith("ParentIndexNumber"))
        assertFalse(url.toString().contains("secret-token"))
        assertEquals(42, page.total)
        assertEquals(listOf("Song t1", "Song t2"), page.songs.map { it.title })
        assertEquals("src:jf-test::t1", page.songs.first().videoId)
    }

    @Test
    fun `a playlist's tracks come from its own endpoint`() = runBlocking {
        routes["/Playlists/pl-1/Items"] = json("""{"Items":[${track("t1")}],"TotalRecordCount":1}""")
        val page = source().browse(BrowseNode.Playlist("pl-1"), PageRequest(0))
        assertEquals(1, page.songs.size)
        assertEquals("user-1", requests("/Playlists/pl-1/Items").single().requestUrl?.queryParameter("userId"))
    }

    @Test
    fun `an artist answers with its songs and, on the first page only, its albums`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                synchronized(seen) { seen += request }
                val url = request.requestUrl!!
                return when (url.queryParameter("includeItemTypes")) {
                    "Audio" -> json("""{"Items":[${track("t1")}],"TotalRecordCount":1}""")
                    "MusicAlbum" -> json(
                        """{"Items":[{"Id":"album-1","Name":"First","Type":"MusicAlbum","AlbumArtist":"Artist",
                           "ProductionYear":2001,"ImageTags":{"Primary":"x"}}]}""",
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val first = source().browse(BrowseNode.Artist("ar-1"), PageRequest(0))
        assertEquals(1, first.songs.size)
        val album = first.folders.single()
        assertEquals(BrowseNode.Album("album-1"), album.node)
        assertEquals("Artist • 2001", album.subtitle)
        assertEquals(ServerArtwork.uri("jf-test", "album-1"), album.artwork)
        val audio = requests("/Items").first { it.requestUrl?.queryParameter("includeItemTypes") == "Audio" }
        assertEquals("ar-1", audio.requestUrl?.queryParameter("artistIds"))

        synchronized(seen) { seen.clear() }
        val later = source().browse(BrowseNode.Artist("ar-1"), PageRequest(200))
        assertTrue(later.folders.isEmpty())
        assertTrue(requests("/Items").none { it.requestUrl?.queryParameter("includeItemTypes") == "MusicAlbum" })
    }

    @Test
    fun `the playlist list keeps music playlists only`() = runBlocking {
        routes["/Items"] = json(
            """{"Items":[
                {"Id":"p1","Name":"Road trip","Type":"Playlist","MediaType":"Audio"},
                {"Id":"p2","Name":"Films","Type":"Playlist","MediaType":"Video"}
            ],"TotalRecordCount":2}""",
        )
        val page = source().browse(BrowseNode.Playlists, PageRequest(0))
        assertEquals(listOf("Road trip"), page.folders.map { it.title })
        assertNull(page.folders.single().artwork)
        assertEquals("Playlist", requests("/Items").single().requestUrl?.queryParameter("includeItemTypes"))
    }

    @Test
    fun `artists come from the album artists list`() = runBlocking {
        routes["/Artists/AlbumArtists"] = json(
            """{"Items":[{"Id":"ar-1","Name":"Artist","Type":"MusicArtist","ImageTags":{"Primary":"x"}}],"TotalRecordCount":1}""",
        )
        val page = source().browse(BrowseNode.Artists, PageRequest(0))
        assertEquals(BrowseNode.Artist("ar-1"), page.folders.single().node)
        assertEquals("user-1", requests("/Artists/AlbumArtists").single().requestUrl?.queryParameter("userId"))
    }

    @Test(expected = MediaServerException::class)
    fun `a listing the server refuses is thrown, so the page can say why`(): Unit = runBlocking {
        routes["/Items"] = MockResponse().setResponseCode(401)
        source().browse(BrowseNode.Albums, PageRequest(0))
    }

    // ── Play reports ────────────────────────────────────────────────────

    @Test
    fun `a play start is posted with the position in ticks and the token in the header`() = runBlocking {
        routes["/Sessions/Playing"] = MockResponse().setResponseCode(204)
        source().reportStart("t1", positionMs = 1_500)

        val request = requests("/Sessions/Playing").single()
        assertEquals("POST", request.method)
        val body = request.body.readUtf8()
        assertTrue(body.contains("\"ItemId\":\"t1\""))
        assertTrue(body.contains("\"PositionTicks\":15000000"))
        assertTrue(request.getHeader("Authorization").orEmpty().contains("Token=\"secret-token\""))
        assertFalse(request.requestUrl.toString().contains("secret-token"))
    }

    @Test
    fun `pause and stop go to their own endpoints`() = runBlocking {
        routes["/Sessions/Playing/Progress"] = MockResponse().setResponseCode(204)
        routes["/Sessions/Playing/Stopped"] = MockResponse().setResponseCode(204)
        source().reportProgress("t1", 10_000, paused = true)
        source().reportStop("t1", 20_000, finished = true)

        val progress = requests("/Sessions/Playing/Progress").single().body.readUtf8()
        assertTrue(progress.contains("\"IsPaused\":true"))
        assertTrue(progress.contains("\"EventName\":\"pause\""))
        assertTrue(requests("/Sessions/Playing/Stopped").single().body.readUtf8().contains("\"PositionTicks\":200000000"))
    }

    @Test
    fun `a report the server fails is swallowed`() = runBlocking {
        routes["/Sessions/Playing"] = MockResponse().setResponseCode(500)
        source().reportStart("t1", 0)
    }

    // ── Lyrics ──────────────────────────────────────────────────────────

    @Test
    fun `timed lyrics come back with their starts in milliseconds`() = runBlocking {
        routes["/Audio/t1/Lyrics"] = json(
            """{"Metadata":{},"Lyrics":[{"Text":"First","Start":12000000},{"Text":"Second","Start":45000000}]}""",
        )
        val lines = source().lyrics("t1")!!
        assertEquals(listOf(1_200L, 4_500L), lines.map { it.timeMs })
        assertEquals("First", lines.first().text)
    }

    @Test
    fun `untimed lyrics come back with no times`() = runBlocking {
        routes["/Audio/t1/Lyrics"] = json("""{"Lyrics":[{"Text":"Only words"}]}""")
        assertEquals(0L, source().lyrics("t1")!!.single().timeMs)
    }

    @Test
    fun `a track without lyrics is null, and asked once`() = runBlocking {
        val source = source()
        assertNull(source.lyrics("t1"))
        assertNull(source.lyrics("t1"))
        assertEquals(1, requests("/Audio/t1/Lyrics").size)
    }

    @Test
    fun `a lyrics failure is null and not remembered`() = runBlocking {
        routes["/Audio/t1/Lyrics"] = MockResponse().setResponseCode(500)
        val source = source()
        assertNull(source.lyrics("t1"))
        routes["/Audio/t1/Lyrics"] = json("""{"Lyrics":[{"Text":"Back"}]}""")
        // Nothing was kept, so the next ask goes to the server again.
        assertEquals("Back", source.lyrics("t1")!!.single().text)
    }
}
