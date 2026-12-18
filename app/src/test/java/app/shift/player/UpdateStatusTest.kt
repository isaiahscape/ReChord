package app.shift.player

import app.shift.player.data.AppUpdateChecker
import app.shift.player.data.AppUpdateChecker.UpdateStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

class UpdateStatusTest {

    @Before
    fun reset() = AppUpdateChecker.resetForTest()

    private fun release(tag: String) = """
        {"tag_name":"$tag","html_url":"https://example.invalid/release","body":"# Shift $tag",
         "assets":[{"name":"Shift-$tag.apk","browser_download_url":"https://example.invalid/apk","state":"uploaded"}]}
    """.trimIndent()

    private fun check(fetch: suspend () -> String?) = runBlocking {
        AppUpdateChecker.checkWith(
            currentVersion = "1.1.0",
            supportedAbis = listOf("arm64-v8a"),
            prefix = "Shift-",
            fetch = fetch,
        )
        AppUpdateChecker.status.value
    }

    @Test
    fun `a newer release is available and carries its details`() {
        val status = check { release("v1.2.0") }
        assertTrue(status is UpdateStatus.Available)
        status as UpdateStatus.Available
        assertEquals("1.2.0", status.info.version)
        assertEquals("https://example.invalid/apk", status.info.apkUrl)
        assertEquals("1.2.0", AppUpdateChecker.available.value?.version)
    }

    @Test
    fun `the same release is up to date`() {
        assertEquals(UpdateStatus.UpToDate, check { release("v1.1.0") })
    }

    @Test
    fun `an older release is up to date`() {
        assertEquals(UpdateStatus.UpToDate, check { release("v1.0.0") })
    }

    @Test
    fun `no answer from the server is a failed check`() {
        assertEquals(UpdateStatus.Failed, check { null })
    }

    @Test
    fun `a network error is a failed check, not a crash`() {
        assertEquals(UpdateStatus.Failed, check { throw IOException("offline") })
    }

    @Test
    fun `a reply that is not a release is a failed check`() {
        assertEquals(UpdateStatus.Failed, check { "<html>rate limited</html>" })
        assertEquals(UpdateStatus.Failed, check { "{}" })
    }

    @Test
    fun `a failure is not kept once a later check succeeds`() {
        check { null }
        assertEquals(UpdateStatus.UpToDate, check { release("v1.1.0") })
    }
}
