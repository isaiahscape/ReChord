package app.shift.player.data.sources.server

import app.shift.player.data.sources.SourceConfig
import app.shift.player.data.sources.SourceHealth
import app.shift.player.data.sources.SourceKind
import app.shift.player.data.sources.SourceRegistry
import app.shift.player.data.sources.StreamRequest
import app.shift.player.data.sources.server.jellyfin.JellyfinAuth
import app.shift.player.data.sources.server.jellyfin.JellyfinClient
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
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * The Jellyfin source against a real HTTP server whose answers are shaped like
 * Jellyfin's (field names from its OpenAPI document). What is checked is the
 * wire: where the token goes, what is asked for, and what comes back out.
 */
class JellyfinSourceTest {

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
        MediaServerTokens.clearForTest()
    }

    private fun base() = server.url("/").toString().trimEnd('/')

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private fun config() = SourceConfig(id = "jf-test", kind = SourceKind.JELLYFIN, baseUrl = base())

    private fun client() = JellyfinClient(base(), session, "1.0")

    private fun source() = MediaServerSource(config(), client())

    private fun requestFor(path: String) = synchronized(seen) { seen.first { it.requestUrl?.encodedPath == path } }

    private val flacItem = """
        {"Id":"track-1","Name":"Song","Type":"Audio","Album":"Album","AlbumId":"album-1",
         "Artists":["Artist A","Artist B"],"RunTimeTicks":2150000000,
         "ImageTags":{"Primary":"tag"},
         "MediaSources":[{"Id":"track-1","Container":"flac","Bitrate":2304000,
           "MediaStreams":[{"Type":"Audio","Codec":"flac","SampleRate":96000,"BitDepth":24}]}]}
    """.trimIndent()

    // ── Sign-in ─────────────────────────────────────────────────────────

    @Test
    fun `sign-in sends the password in the body only and keeps the token it gets back`() = runBlocking {
        routes["/Users/AuthenticateByName"] = json(
            """{"AccessToken":"new-token","ServerId":"server-9",
               "User":{"Id":"user-9","Name":"anna","Policy":{"EnableContentDownloading":false}}}""",
        )
        val result = JellyfinAuth.signIn(base(), "device-1", "1.0", "anna", "hunter2")

        val request = requestFor("/Users/AuthenticateByName")
        assertEquals("POST", request.method)
        assertTrue(request.body.readUtf8().contains("\"Pw\":\"hunter2\""))
        assertFalse(request.requestUrl.toString().contains("hunter2"))
        val auth = request.getHeader("Authorization").orEmpty()
        assertTrue(auth.startsWith("MediaBrowser Client=\"Shift\""))
        assertTrue(auth.contains("DeviceId=\"device-1\""))
        assertFalse(auth.contains("Token="))
        assertEquals("new-token", result.token)
        assertEquals("user-9", result.userId)
        assertEquals("server-9", result.serverId)
        assertFalse(result.allowDownloads)
    }

    @Test
    fun `a refused sign-in reads as rejected, not as a server that is down`() = runBlocking {
        routes["/Users/AuthenticateByName"] = MockResponse().setResponseCode(401)
        try {
            JellyfinAuth.signIn(base(), "device-1", "1.0", "anna", "wrong")
            fail("expected a refusal")
        } catch (e: MediaServerException) {
            assertTrue(e.rejected)
        }
    }

    @Test
    fun `the public server info names the server`() = runBlocking {
        routes["/System/Info/Public"] = json("""{"ServerName":"Home","Version":"10.10.7","Id":"server-1"}""")
        val info = JellyfinAuth.serverInfo(base(), "device-1", "1.0")
        assertEquals("server-1", info.id)
        assertEquals("Home", info.name)
        assertEquals("10.10.7", info.version)
    }

    // ── Search and tracks ───────────────────────────────────────────────

    @Test
    fun `search carries the token in the header and never in the URL`() = runBlocking {
        routes["/Items"] = json("""{"Items":[$flacItem]}""")
        source().search("song", limit = 10)

        val request = requestFor("/Items")
        assertTrue(request.getHeader("Authorization").orEmpty().contains("Token=\"secret-token\""))
        assertFalse(request.requestUrl.toString().contains("secret-token"))
        assertEquals("song", request.requestUrl?.queryParameter("searchTerm"))
        assertEquals("Audio", request.requestUrl?.queryParameter("includeItemTypes"))
        assertEquals("user-1", request.requestUrl?.queryParameter("userId"))
    }

    @Test
    fun `a Jellyfin track becomes a song tagged with this source`() = runBlocking {
        routes["/Items"] = json("""{"Items":[$flacItem]}""")
        val song = source().search("song", limit = 10).single()

        assertEquals(SourceRegistry.trackKey("jf-test", "track-1"), song.videoId)
        assertEquals("Song", song.title)
        assertEquals("Artist A, Artist B", song.artist)
        assertEquals("Album", song.albumName)
        assertEquals("3:35", song.durationText)
        assertEquals("LOSSLESS", song.sourceQuality)
        assertTrue(song.sourceHiRes)
        assertEquals(ServerArtwork.uri("jf-test", "track-1"), song.thumbnailUrl)
        assertFalse(song.thumbnailUrl.orEmpty().contains("secret-token"))
    }

    @Test
    fun `a failing search is an empty answer, not a crash`() = runBlocking {
        routes["/Items"] = MockResponse().setResponseCode(500)
        assertTrue(source().search("song", limit = 10).isEmpty())
    }

    @Test
    fun `a track the server no longer has is a miss`() = runBlocking {
        routes["/Items"] = json("""{"Items":[]}""")
        assertNull(source().stream("gone", StreamRequest.Lossless))
    }

    // ── Streams ─────────────────────────────────────────────────────────

    @Test
    fun `lossless plays the stored file with the token in a header`() = runBlocking {
        routes["/Items"] = json("""{"Items":[$flacItem]}""")
        val stream = source().stream("track-1", StreamRequest.Lossless)!!

        assertTrue(stream.url.contains("/Audio/track-1/stream"))
        assertTrue(stream.url.contains("static=true"))
        assertFalse(stream.url.contains("secret-token"))
        assertTrue(stream.headers["Authorization"].orEmpty().contains("Token=\"secret-token\""))
        assertEquals("flac", stream.format.codec)
        assertEquals(96000, stream.format.sampleRateHz)
        assertEquals(24, stream.format.bitDepth)
        assertEquals(215, stream.durationSec)
    }

    @Test
    fun `a capped request transcodes a lossless file to the cap`() {
        val track = ServerTrack("track-1", "T", "A", null, null, null, null, ServerMedia("flac", 2304, 96000, 24))
        val plan = source().planFor(track, StreamRequest.Capped(160))
        assertTrue(plan.url.contains("/Audio/track-1/universal"))
        assertEquals("160000", plan.url.toHttpUrl().queryParameter("maxStreamingBitrate"))
        assertEquals("mp3", plan.format.codec)
        assertEquals(160, plan.format.kbps)
        assertFalse(plan.url.contains("secret-token"))
    }

    @Test
    fun `a lossy file within the cap is played as stored`() {
        val track = ServerTrack("t", "T", "A", null, null, null, null, ServerMedia("mp3", 128, 44100, null))
        assertTrue(source().planFor(track, StreamRequest.Capped(160)).url.contains("/stream"))
        assertTrue(source().planFor(track, StreamRequest.Best).url.contains("/stream"))
    }

    @Test
    fun `best turns a lossless file into a 320 transcode`() {
        val track = ServerTrack("t", "T", "A", null, null, null, null, ServerMedia("flac", 900, 44100, 16))
        val plan = source().planFor(track, StreamRequest.Best)
        assertTrue(plan.url.contains("/universal"))
        assertEquals(320, plan.format.kbps)
    }

    @Test
    fun `only the Cast URL carries the token`() {
        val track = ServerTrack("t", "T", "A", null, null, null, null, null)
        assertTrue(client().castUrl(track).contains("api_key=secret-token"))
        assertFalse(client().originalStream(track).url.contains("secret-token"))
    }

    // ── ALAC and AAC in M4A ─────────────────────────────────────────────

    private val alacItem = """
        {"Id":"track-2","Name":"Apple Lossless","Type":"Audio","RunTimeTicks":1800000000,
         "MediaSources":[{"Id":"track-2","Container":"mov,mp4,m4a,3gp,3g2,mj2","Bitrate":1411000,
           "MediaStreams":[{"Type":"Audio","Codec":"alac","SampleRate":44100,"BitDepth":16}]}]}
    """.trimIndent()

    @Test
    fun `an ALAC file in an m4a is lossless and plays as stored`() = runBlocking {
        routes["/Items"] = json("""{"Items":[$alacItem]}""")
        val song = source().search("apple", limit = 10).single()
        assertEquals("LOSSLESS", song.sourceQuality)

        val stream = source().stream("track-2", StreamRequest.Lossless)!!
        assertEquals("alac", stream.format.codec)
        assertEquals(true, stream.format.isLossless)
        assertTrue(stream.url.contains("/Audio/track-2/stream"))
    }

    @Test
    fun `an ALAC file is transcoded under a cap, an AAC one within it is not`() {
        val alac = ServerTrack("a", "T", "A", null, null, null, null, ServerMedia("alac", 1411, 44100, 16))
        assertTrue(source().planFor(alac, StreamRequest.Capped(256)).url.contains("/universal"))
        val aac = ServerTrack("b", "T", "A", null, null, null, null, ServerMedia("aac", 256, 44100, null))
        assertTrue(source().planFor(aac, StreamRequest.Capped(256)).url.contains("/stream"))
    }

    @Test
    fun `the codec comes from the audio stream, and an MP4 container alone reads as m4a`() {
        assertEquals("alac", JellyfinClient.codecOf("ALAC", "mov,mp4,m4a"))
        assertEquals("aac", JellyfinClient.codecOf("mp4a", "m4a"))
        assertEquals("m4a", JellyfinClient.codecOf(null, "mov,mp4,m4a,3gp,3g2,mj2"))
        assertEquals("flac", JellyfinClient.codecOf(null, "flac"))
        assertNull(JellyfinClient.codecOf(null, null))
    }

    @Test
    fun `a Cast URL for an m4a names it as one`() {
        val alac = ServerTrack("a", "T", "A", null, null, null, null, ServerMedia("alac", 1411, 44100, 16))
        assertTrue(client().castUrl(alac).contains("/Audio/a/stream.m4a"))
    }

    // ── Health ──────────────────────────────────────────────────────────

    @Test
    fun `a refused token is a rejected source and a dead server is an unreachable one`() = runBlocking {
        routes["/Users/Me"] = MockResponse().setResponseCode(401)
        val refused = source()
        assertTrue(refused.health() is SourceHealth.Rejected)
        val gone = source()
        server.shutdown()
        assertTrue(gone.health() is SourceHealth.Unreachable)
    }

    @Test
    fun `an unreachable server is skipped for a while instead of timing out on every query`() = runBlocking {
        val gone = source()
        server.shutdown()
        assertTrue(gone.search("song", limit = 10).isEmpty())
        val started = System.currentTimeMillis()
        try {
            gone.searchForMatch(app.shift.player.data.sources.TrackSearchQuery("song"), 10, StreamRequest.Lossless)
            fail("expected the server to be skipped")
        } catch (e: MediaServerException) {
            assertTrue(System.currentTimeMillis() - started < 1_000)
        }
    }
}
