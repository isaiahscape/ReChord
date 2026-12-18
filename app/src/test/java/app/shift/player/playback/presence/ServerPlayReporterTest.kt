package app.shift.player.playback.presence

import app.shift.player.data.model.Song
import app.shift.player.data.sources.PlayReportingSource
import app.shift.player.data.sources.SourceHealth
import app.shift.player.data.sources.SourceKind
import app.shift.player.data.sources.SourceStream
import app.shift.player.data.sources.StreamRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

class ServerPlayReporterTest {

    private val calls = Collections.synchronizedList(mutableListOf<String>())

    private val server = object : PlayReportingSource {
        override val configId = "jf-1"
        override val kind = SourceKind.JELLYFIN
        override val displayName = "Home"
        override suspend fun health() = SourceHealth.Ok()
        override suspend fun search(query: String, limit: Int, request: StreamRequest?) = emptyList<Song>()
        override suspend fun stream(trackId: String, request: StreamRequest): SourceStream? = null
        override suspend fun reportStart(trackId: String, positionMs: Long) { calls += "start $trackId $positionMs" }
        override suspend fun reportProgress(trackId: String, positionMs: Long, paused: Boolean) {
            calls += "progress $trackId $positionMs ${if (paused) "paused" else "playing"}"
        }
        override suspend fun reportStop(trackId: String, positionMs: Long, finished: Boolean) {
            calls += "stop $trackId $positionMs ${if (finished) "finished" else "skipped"}"
        }
    }

    private val scope = CoroutineScope(Dispatchers.Unconfined + Job())

    /** Server tracks are `src:jf-1::<id>`; anything else (a local file, another phone's server) is not ours. */
    private val reporter = ServerPlayReporter(scope, { 5_000L }) { song ->
        song.videoId.removePrefix("src:jf-1::").takeIf { it != song.videoId }
            ?.let { ServerPlayReporter.Target(server, it, song.videoId) }
    }

    private fun song(id: String) = Song(videoId = id, title = id, artist = "A", thumbnailUrl = null)

    @After
    fun tearDown() = scope.cancel()

    /** Reports go out on their own thread; wait until [count] have arrived. */
    private fun awaitCalls(count: Int): List<String> {
        val deadline = System.currentTimeMillis() + 5_000
        while (calls.size < count && System.currentTimeMillis() < deadline) Thread.sleep(10)
        Thread.sleep(50)
        return synchronized(calls) { calls.toList() }
    }

    @Test
    fun `a server track is started, paused, resumed and closed in order`() {
        val track = song("src:jf-1::t1")
        reporter.onPlayingChanged(track, 0, isPlaying = true)
        reporter.onPlayingChanged(track, 3_000, isPlaying = false)
        reporter.onPlayingChanged(track, 3_000, isPlaying = true)
        reporter.onTrackChanged(song("src:jf-1::t2"), isPlaying = true, previousPositionMs = 200_000, previousFinished = true)
        assertEquals(
            listOf(
                "start t1 0",
                "progress t1 3000 paused",
                "progress t1 3000 playing",
                "stop t1 200000 finished",
                "start t2 0",
            ),
            awaitCalls(5),
        )
    }

    @Test
    fun `tracks that are not this phone's server tracks are never reported`() {
        reporter.onPlayingChanged(song("content://media/1"), 0, isPlaying = true)
        reporter.onSeek(1_000)
        reporter.onTrackChanged(song("src:other::x"), isPlaying = true, previousPositionMs = 0, previousFinished = false)
        reporter.onQueueEnded(0)
        assertTrue(awaitCalls(1).isEmpty())
    }

    @Test
    fun `a track that arrives paused is started by the play that follows`() {
        reporter.onTrackChanged(song("src:jf-1::t1"), isPlaying = false, previousPositionMs = 0, previousFinished = false)
        reporter.onPlayingChanged(song("src:jf-1::t1"), 0, isPlaying = true)
        assertEquals(listOf("start t1 0"), awaitCalls(1))
    }

    @Test
    fun `the end of the queue closes the track as finished, and closing after that sends nothing more`() {
        reporter.onPlayingChanged(song("src:jf-1::t1"), 0, isPlaying = true)
        reporter.onQueueEnded(180_000)
        reporter.close()
        assertEquals(listOf("start t1 0", "stop t1 180000 finished"), awaitCalls(2))
    }

    @Test
    fun `the service going away closes the playing track where the player is`() {
        reporter.onPlayingChanged(song("src:jf-1::t1"), 0, isPlaying = true)
        reporter.close()
        assertEquals(listOf("start t1 0", "stop t1 5000 skipped"), awaitCalls(2))
    }
}
