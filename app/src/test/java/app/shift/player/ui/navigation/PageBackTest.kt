package app.shift.player.ui.navigation

import app.shift.player.data.model.HomeShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What a back gesture shows under the page has to be what going back then opens. */
class PageBackTest {

    private val start = 1
    private val library = 2
    private fun route(id: Long, route: AppRoute, over: Int = 0) = RouteEntry(id, route, over)

    private fun under(entries: List<RouteEntry> = emptyList(), details: List<String> = emptyList(), tab: Int = library) =
        pageUnder(entries, details, tab, start)

    @Test
    fun `from the start tab it leaves the app, from another it goes to the start tab`() {
        assertNull(under(tab = start))
        assertEquals(AppDestination.Tab(start), under(tab = library))
    }

    @Test
    fun `an album shows what it was opened from`() {
        assertEquals(AppDestination.Tab(library), under(details = listOf("album")))
        assertEquals(AppDestination.Release("artist"), under(details = listOf("artist", "album")))
    }

    @Test
    fun `a settings page shows Settings, and Settings the page under it`() {
        val settings = route(1, AppRoute.Settings, over = 1)
        val sources = route(2, AppRoute.Sources, over = 1)
        assertEquals(AppDestination.Route(settings), under(listOf(settings, sources), listOf("album")))
        assertEquals(AppDestination.Release("album"), under(listOf(settings), listOf("album")))
    }

    @Test
    fun `an album opened from a route shows the route`() {
        val history = route(1, AppRoute.History)
        assertEquals(AppDestination.Route(history), under(listOf(history), listOf("album")))
        assertEquals(AppDestination.Release("album"), pageOnTop(listOf(history), listOf("album"), library))
    }

    @Test
    fun `an artist's shelf is not a page to show`() {
        val shelf = route(1, AppRoute.ArtistShelf("artist", HomeShelf(title = "Albums", items = emptyList())), over = 1)
        assertNull(under(listOf(shelf), listOf("artist", "album")))
        assertEquals(AppDestination.Release("artist"), pageOnTop(listOf(shelf), listOf("artist"), library))
    }
}
