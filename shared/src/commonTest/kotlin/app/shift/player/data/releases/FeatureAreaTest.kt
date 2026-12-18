package app.shift.player.data.releases

import kotlin.test.Test
import kotlin.test.assertEquals

class FeatureAreaTest {

    private fun area(title: String, where: String? = null, text: String = "") =
        FeatureArea.of(ReleaseFeature(title = title, text = text, whereToFind = where))

    @Test
    fun theTitleSaysWhatAnEntryIsAbout() {
        assertEquals(FeatureArea.HOME, area("Home", "Home, the first tab"))
        assertEquals(FeatureArea.LIBRARY, area("Library", "Library → the sort button → Customize categories"))
        assertEquals(FeatureArea.AUDIO_OUTPUT, area("Your DAC at a glance", "Home, with a DAC plugged in"))
        assertEquals(FeatureArea.SORT, area("Sorting that moves", "the sort button at the top of Library"))
        assertEquals(FeatureArea.APPEARANCE, area("Albums keep their colour", "Settings → Appearance → Background"))
        assertEquals(FeatureArea.SERVERS, area("Jellyfin and Plex", "Settings → Sources"))
        assertEquals(FeatureArea.LISTEN_TOGETHER, area("Listen Together, in sync"))
    }

    @Test
    fun aFeatureOfItsOwnWinsOverTheServerItComesFrom() {
        assertEquals(FeatureArea.LYRICS, area("Lyrics from your server"))
        assertEquals(FeatureArea.SEARCH, area("Search your servers", "Search → Servers"))
        assertEquals(FeatureArea.LISTEN_TOGETHER, area("Listen Together on one server"))
        assertEquals(FeatureArea.WHATS_NEW, area("What's new, at a glance", "your profile → What's new"))
        assertEquals(FeatureArea.MENU, area("Song menu pages", "press and hold any song"))
        assertEquals(FeatureArea.PROFILE, area("Your profile"))
        assertEquals(FeatureArea.SERVERS, area("Play counts that stay true", "Settings → Sources → your server → Report plays to server"))
    }

    @Test
    fun whereToFindItDecidesWhenTheTitleSaysNothing() {
        assertEquals(FeatureArea.GESTURES, area("See where Back takes you", "swipe in from the side of the screen"))
        assertEquals(FeatureArea.SERVERS, area("Sign in once", "Settings → Sources"))
    }

    @Test
    fun theTextDecidesLast() {
        assertEquals(FeatureArea.APPEARANCE, area("One look for every list", text = "Songs sit on neat joined cards."))
        assertEquals(FeatureArea.LYRICS, area("Words in time", text = "Lyrics follow the song word by word."))
    }

    @Test
    fun onlyWholeWordsCount() {
        // "card" is not "car", "discovery" is not "cover", "watching" is not "watch".
        assertEquals(FeatureArea.OTHER, area("Cards everywhere", text = "Neat discovery while watching."))
    }

    @Test
    fun anEntryThatNamesNothingKnownIsOther() {
        assertEquals(FeatureArea.OTHER, area("", text = "A plain line about something new."))
    }
}
