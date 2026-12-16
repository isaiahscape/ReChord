package com.music.bitchord.data.lyrics

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class LyricsPlusTest {

    private fun tries(title: String) = LyricsPlus.titlesToTry(title)

    @Test
    fun aTagWithMoreThanTheNameIsTriedWithoutIt() {
        assertEquals(listOf("05 Yellow", "Yellow"), tries("05 Yellow"))
        assertEquals(listOf("05. Yellow", "Yellow"), tries("05. Yellow"))
        assertEquals(listOf("12 - Yellow", "Yellow"), tries("12 - Yellow"))
        assertEquals(listOf("Sining ft. Jay R", "Sining"), tries("Sining ft. Jay R"))
        assertEquals(listOf("Yellow - 2011 Remaster", "Yellow"), tries("Yellow - 2011 Remaster"))
        assertEquals(listOf("Yellow (Remastered 2011)", "Yellow"), tries("Yellow (Remastered 2011)"))
        assertEquals(listOf("03 Yellow (Official Video) [Remastered]", "Yellow"), tries("03 Yellow (Official Video) [Remastered]"))
    }

    @Test
    fun aNameIsLeftAlone() {
        for (name in listOf(
            "Yellow", "7 Years", "99 Problems", "24K Magic", "1979", "22", "1-800-273-8255", "Yellow (Live)",
            "Yellow (Acoustic)", "Remastered Love",
        )) assertEquals(listOf(name), tries(name))
    }

    @Test
    fun onlyTheServiceItselfSaysASongIsMissing() {
        fun outcome(code: Int, body: String, wait: Long? = null) = LyricsPlus.outcomeOf(LyricsReply(code, body, wait))
        assertTrue(outcome(404, """{"error":{"message":"Lyrics not found","status":404}}""") is LyricsPlus.Outcome.Missing)
        assertTrue(outcome(200, """{"type":"None","lyrics":[]}""") is LyricsPlus.Outcome.Missing)
        // What stands in front of a mirror that is gone.
        for (dead in listOf(404 to "error code: 1042", 403 to "<!DOCTYPE html>", 530 to "error code: 1033", 200 to "<html></html>")) {
            assertNull((outcome(dead.first, dead.second) as LyricsPlus.Outcome.Failed).waitMs)
        }
        assertNull((LyricsPlus.outcomeOf(null) as LyricsPlus.Outcome.Failed).waitMs)
    }

    @Test
    fun aBusyServerIsTriedAgainSoon() {
        fun wait(seconds: Long?) =
            (LyricsPlus.outcomeOf(LyricsReply(429, "{}", seconds)) as LyricsPlus.Outcome.Failed).waitMs
        assertEquals(1_200L, wait(null))
        assertEquals(2_000L, wait(2))
        assertEquals(3_000L, wait(600))
    }

    @Test
    fun anAnswerIsFound() {
        val body = """{"type":"Word","metadata":{"source":"Apple"},"lyrics":[{"time":1000,"duration":900,"text":"One day",
            "syllabus":[{"time":1000,"duration":300,"text":"One "},{"time":1300,"duration":600,"text":"day"}],
            "element":{"key":"L1","singer":"v1"}}],"cached":"Database"}"""
        val found = LyricsPlus.outcomeOf(LyricsReply(200, body)) as LyricsPlus.Outcome.Found
        assertEquals(listOf("One", "day"), found.lines.first { !it.isGap }.words.map { it.text })
    }

    @Test
    fun nobodyToGoByIsNotAsked() = runBlocking {
        for (artist in listOf("", " ", "<unknown>", "Unknown Artist", "unknown")) {
            assertNull(LyricsPlus.lyrics("Yellow", artist, 266_000))
        }
    }

    /** Against the real servers, through the app's own client: LYRICS_LIVE=1, from the hand-started check. */
    @Test
    fun theRealServersAnswer() = runBlocking {
        assumeTrue(System.getenv("LYRICS_LIVE") == "1")
        for ((title, artist) in listOf(
            "Yellow" to "Coldplay", "05 Yellow" to "Coldplay", "Sining ft. Jay R" to "Dionela",
            "Yellow - 2011 Remaster" to "Coldplay",
        )) {
            val lines = LyricsPlus.lyrics(title, artist, if (artist == "Coldplay") 266_000 else 221_000)
            assertTrue("$title by $artist: ${lines?.size}", lines.orEmpty().count { it.words.isNotEmpty() } > 10)
        }
    }
}
