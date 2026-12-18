package app.shift.player

import app.shift.player.data.NerdStats
import app.shift.player.data.model.Song
import app.shift.player.data.settings.AppSettings
import app.shift.player.data.sources.DeviceCodecs
import app.shift.player.data.sources.SourceTiers
import app.shift.player.data.sources.MusicSource
import app.shift.player.data.sources.SourceConfig
import app.shift.player.data.sources.SourceHealth
import app.shift.player.data.sources.SourceKind
import app.shift.player.data.sources.SourceRegistry
import app.shift.player.data.sources.SourceResolver
import app.shift.player.data.sources.SourceStream
import app.shift.player.data.sources.StreamFormat
import app.shift.player.data.sources.StreamRequest
import app.shift.player.data.sources.TrackMatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.system.measureTimeMillis

/**
 * The parts of the source layer that can be wrong quietly.
 *
 * The cross-source matcher gets most of the attention because it is the one
 * piece here whose failure isn't visible: a bad match doesn't crash or show an
 * error, it plays a different recording under the right title.
 */
class SourcesTest {

    private companion object {
        /** What the raced fakes below all claim to hold, so the matcher accepts them. */
        const val RACE_TITLE = "Paniyon Sa"
        const val RACE_ARTIST = "Atif Aslam"
    }

    // ---- Track identity -----------------------------------------------------

    @Test
    fun `track key round-trips`() {
        val key = SourceRegistry.trackKey("cfg-1", "track-42")
        assertEquals("cfg-1" to "track-42", SourceRegistry.parseTrackKey(key))
    }

    /** A module's own track ids are opaque and some issue ones containing colons. */
    @Test
    fun `track key survives separators inside the track id`() {
        val key = SourceRegistry.trackKey("cfg-1", "al::bum::7")
        assertEquals("cfg-1" to "al::bum::7", SourceRegistry.parseTrackKey(key))
    }

    /** A bare YouTube video id must not be mistaken for a source-backed one. */
    @Test
    fun `plain video ids are not source keys`() {
        assertNull(SourceRegistry.parseTrackKey("dQw4w9WgXcQ"))
        assertNull(SourceRegistry.parseTrackKey(""))
    }

    // ---- Format reporting ---------------------------------------------------

    @Test
    fun `lossless is decided by codec, not bitrate`() {
        assertEquals(true, StreamFormat(codec = "flac", kbps = 900).isLossless)
        assertEquals(true, StreamFormat(codec = "alac").isLossless)
        // A high sample rate does not rescue a lossy codec.
        assertEquals(false, StreamFormat(codec = "opus", sampleRateHz = 192_000).isLossless)
        // Unknown stays unknown rather than defaulting to "no".
        assertNull(StreamFormat().isLossless)
    }

    @Test
    fun `summary states depth and rate and drops bitrate when lossless`() {
        val hiRes = StreamFormat(codec = "flac", kbps = 4608, sampleRateHz = 192_000, bitDepth = 24)
        assertEquals("FLAC · 24-bit · 192 kHz", hiRes.summary)

        val lossy = StreamFormat(codec = "mp3", kbps = 320, sampleRateHz = 44_100)
        assertEquals("MP3 · 44.1 kHz · 320 kbps", lossy.summary)

        assertEquals("Unknown format", StreamFormat().summary)
    }

    @Test
    fun `Dolby Atmos is a distinct premium codec`() {
        val atmos = StreamFormat(codec = "eac3-joc")
        assertTrue(atmos.isDolbyAtmos)
        assertEquals(false, atmos.isLossless)
        assertEquals("Dolby Atmos", atmos.summary)
        assertTrue(SourceResolver.isBetter(atmos, StreamFormat(codec = "aac", kbps = 332)))
    }

    /**
     * ...and premium only where it is allowed to play. E-AC-3 ships with the
     * vendor image, not with Android, and a module that answers every request
     * with its Atmos master — the Tidal one does — hands a device without that
     * decoder a stream that cannot be selected, let alone played. Refusing it
     * at the source is what sends the track to somebody who can serve it;
     * nothing downstream gets a second chance to notice.
     *
     * The listener's own switch enters by the same door, because refusing for
     * taste and refusing for hardware have to leave the resolver in the same
     * state — anything else is a second code path for the rarer case.
     */
    @Test
    fun `an Atmos rendition is refused when it is not allowed to play`() {
        val atmos = StreamFormat(codec = "eac3-joc")
        assertTrue(SourceTiers.unplayable(atmos, atmosAllowed = false))
        assertFalse(SourceTiers.unplayable(atmos, atmosAllowed = true))

        // Nothing else is affected either way: a FLAC is a FLAC on every phone,
        // and an undescribed stream is still worth handing to the decoder.
        val flac = StreamFormat(codec = "flac", bitDepth = 16, sampleRateHz = 44_100)
        assertFalse(SourceTiers.unplayable(flac, atmosAllowed = false))
        assertFalse(SourceTiers.unplayable(StreamFormat(), atmosAllowed = false))
    }

    /**
     * The badge tiers. "Hi-Quality" exists to separate a module's 320kbps
     * stream from YouTube's 160kbps Opus, which the screen otherwise renders
     * identically — as nothing at all.
     */
    @Test
    fun `names a high-bitrate lossy stream without calling it lossless`() {
        val aac320 = NerdStats.Snapshot(mimeType = "audio/mp4a-latm", bitrateKbps = 320, sampleRateHz = 44_100, channels = 2)
        assertFalse(aac320.isLossless)
        assertTrue(aac320.isHiQuality)

        val opus160 = NerdStats.Snapshot(mimeType = "audio/opus", bitrateKbps = 160, sampleRateHz = 48_000, channels = 2)
        assertFalse(opus160.isHiQuality)

        // Lossless is its own badge and never doubles as this one, however
        // large the bitrate a FLAC reports.
        val flac = NerdStats.Snapshot(mimeType = "audio/flac", bitrateKbps = 1411, sampleRateHz = 44_100, channels = 2)
        assertTrue(flac.isLossless)
        assertFalse(flac.isHiQuality)
    }

    /**
     * A tier is earned by the stream, never by the offer. A module that
     * advertises LOSSLESS and then serves a 128kbps SoundCloud transcode is
     * the ordinary case, so nothing in [claimed] promotes a badge on its own.
     */
    @Test
    fun `the declared format never earns a quality tier by itself`() {
        val claimedHiQuality = NerdStats.Snapshot(
            mimeType = "audio/mp4a-latm",
            bitrateKbps = null,
            sampleRateHz = 44_100,
            channels = 2,
            claimed = StreamFormat(codec = "aac", kbps = 320),
        )
        assertFalse(claimedHiQuality.isHiQuality)

        val claimedLossless = NerdStats.Snapshot(
            mimeType = "audio/opus",
            bitrateKbps = 128,
            sampleRateHz = 48_000,
            channels = 2,
            claimed = StreamFormat(codec = "flac", sampleRateHz = 96_000, bitDepth = 24),
        )
        assertFalse(claimedLossless.isLossless)
        assertFalse(claimedLossless.isHiRes)

        val silent = NerdStats.Snapshot(mimeType = "audio/mp4a-latm", bitrateKbps = null, sampleRateHz = null, channels = null)
        assertFalse(silent.isHiQuality)
    }

    /**
     * Hi-Res is drawn off the measured depth and rate, which for a FLAC in MP4
     * only exist because the stream's own STREAMINFO was read — the container
     * states the rate as zero. See `PlaybackService.measure`.
     */
    @Test
    fun `hi-res is decided on measured depth and rate`() {
        val cd = NerdStats.Snapshot(
            mimeType = "audio/flac",
            bitrateKbps = 1411,
            sampleRateHz = 44_100,
            channels = 2,
            bitDepth = 16,
        )
        assertTrue(cd.isLossless)
        assertFalse(cd.isHiRes)

        val hiRes = NerdStats.Snapshot(
            mimeType = "audio/flac",
            bitrateKbps = 4608,
            sampleRateHz = 96_000,
            channels = 2,
            bitDepth = 24,
        )
        assertTrue(hiRes.isHiRes)

        // Nothing measured yet: no badge, however loud the claim.
        val unmeasured = NerdStats.Snapshot(
            mimeType = null,
            bitrateKbps = null,
            sampleRateHz = null,
            channels = null,
            claimed = StreamFormat(codec = "flac", sampleRateHz = 192_000, bitDepth = 24),
        )
        assertFalse(unmeasured.isLossless)
        assertFalse(unmeasured.isHiRes)
    }

    // ---- Cross-source matching ---------------------------------------------

    private fun song(title: String, artist: String, duration: String? = null, album: String? = null) =
        Song(videoId = "x", title = title, artist = artist, thumbnailUrl = null, durationText = duration, albumName = album)

    private fun matches(candidate: Song, title: String, artist: String, durationSec: Int? = null) =
        TrackMatcher.matches(candidate, title, artist, durationSec)

    @Test
    fun `matches the same recording across differing catalogue titles`() {
        assertTrue(
            matches(
                song("Bohemian Rhapsody (Remastered 2011)", "Queen"),
                title = "Bohemian Rhapsody",
                artist = "Queen",
            ),
        )
        assertTrue(
            matches(
                song("Sunflower", "Post Malone, Swae Lee"),
                title = "Sunflower (feat. Swae Lee)",
                artist = "Post Malone",
            ),
        )
        // Punctuation and case are not identity.
        assertTrue(
            matches(
                song("Don't Stop Me Now", "QUEEN"),
                title = "Dont Stop Me Now",
                artist = "Queen",
            ),
        )
    }

    @Test
    fun `matches CJK titles across punctuation and spacing differences`() {
        assertTrue(
            matches(
                song("夜に駆ける", "YOASOBI", duration = "4:20"),
                title = "夜 に 駆ける！",
                artist = "YOASOBI",
                durationSec = 261,
            ),
        )
        assertTrue(matches(song("좋은 날", "IU"), "좋은날", "IU"))
    }

    @Test
    fun `keeps substring matching strict for short Unicode titles`() {
        assertFalse(matches(song("愛情", "Artist"), "愛", "Artist"))
        assertFalse(matches(song("봄날", "Artist"), "봄", "Artist"))
    }

    /**
     * The one that sent this back for a rewrite. YouTube files the track under
     * the film it is from and credits the lead singer; the module holds the
     * same audio under the bare title and credits the duet. Every part of that
     * disagreement is packaging.
     */
    @Test
    fun `matches a film credit against a bare catalogue listing`() {
        assertTrue(
            matches(
                song("Paniyon Sa", "Atif Aslam, Tulsi Kumar", duration = "4:07"),
                title = "Paniyon Sa (From \"Satyameva Jayate\")",
                artist = "Atif Aslam",
                durationSec = 247,
            ),
        )
        // And the other way round, which is how a module-queued track finds
        // its YouTube seed for radio.
        assertTrue(
            matches(
                song("Paniyon Sa (From \"Satyameva Jayate\")", "Atif Aslam"),
                title = "Paniyon Sa",
                artist = "Atif Aslam, Tulsi Kumar",
            ),
        )
    }

    /** The trailing labels an upload hangs on a title with no brackets to hold them. */
    @Test
    fun `strips upload labelling from either side`() {
        assertTrue(matches(song("Tum Hi Ho", "Arijit Singh"), "Tum Hi Ho Full Song", "Arijit Singh"))
        assertTrue(
            matches(
                song("Kesariya", "Arijit Singh"),
                title = "Kesariya - Brahmastra | Official Video",
                artist = "Arijit Singh",
            ),
        )
        // "Artist - Title" uploads: the head is the credit, not the song.
        assertTrue(
            matches(
                song("Believer", "Imagine Dragons"),
                title = "Imagine Dragons - Believer",
                artist = "Imagine Dragons",
            ),
        )
    }

    @Test
    fun `refuses a different song by the same artist`() {
        assertFalse(
            matches(
                song("The Show Must Go On", "Queen"),
                title = "Bohemian Rhapsody",
                artist = "Queen",
            ),
        )
    }

    /**
     * The dangerous case: same title, different artist. A cover, a tribute
     * album, or a completely unrelated song that happens to share a name — all
     * of which a loose matcher would happily play instead.
     */
    @Test
    fun `refuses a cover by a different artist`() {
        assertFalse(
            matches(
                song("Hurt", "Johnny Cash"),
                title = "Hurt",
                artist = "Nine Inch Nails",
            ),
        )
    }

    @Test
    fun `accepts a shared artist when catalogues credit differently`() {
        assertTrue(
            matches(
                song("Numb / Encore", "Jay-Z & Linkin Park"),
                title = "Numb / Encore",
                artist = "Linkin Park",
            ),
        )
    }

    /**
     * Film catalogues credit from opposite ends: YouTube Music files this
     * under the composer, every store under the singer, and the two credits
     * share nothing at all. An exact runtime is what says they are the same
     * master anyway.
     */
    @Test
    fun `accepts a composer credit against a singer credit on an exact runtime`() {
        assertTrue(
            matches(
                song("Jhak Maar Ke", "Neeraj Shridhar", duration = "3:53"),
                title = "Jhak Maar Ke",
                artist = "Pritam",
                durationSec = 233,
            ),
        )
        // The remix and the acoustic cover from the same result set are the
        // reason this is safe: neither agrees on length.
        assertFalse(
            matches(
                song("Jhak Maar Ke", "Leo Lz Mix", duration = "4:01"),
                title = "Jhak Maar Ke",
                artist = "Pritam",
                durationSec = 233,
            ),
        )
    }

    /**
     * The runtime may only stand in for a credit when there *is* a runtime.
     * Without one there is nothing corroborating anything, and an unrelated
     * song sharing a title must still lose.
     */
    @Test
    fun `will not waive the credit check without a runtime to back it`() {
        assertFalse(matches(song("Jhak Maar Ke", "Neeraj Shridhar"), "Jhak Maar Ke", "Pritam"))
        assertFalse(
            matches(
                song("Jhak Maar Ke", "Neeraj Shridhar", duration = "3:53"),
                title = "Jhak Maar Ke",
                artist = "Pritam",
                durationSec = null,
            ),
        )
    }

    /** A properly credited copy always outranks one the runtime merely vouched for. */
    @Test
    fun `prefers a credited match over a runtime-vouched one`() {
        val target = TrackMatcher.Target("Jhak Maar Ke", "Pritam, Neeraj Shridhar", durationSec = 233)
        val vouched = song("Jhak Maar Ke", "Some Uploader", duration = "3:53")
        val credited = song("Jhak Maar Ke", "Neeraj Shridhar", duration = "3:53")
        assertEquals(credited, TrackMatcher.best(listOf(vouched, credited), target))
    }

    /** A name inside another name is not a shared credit. */
    @Test
    fun `refuses an artist whose name merely contains the one asked for`() {
        assertFalse(matches(song("No One Knows", "Queens of the Stone Age"), "No One Knows", "Queen"))
    }

    /**
     * A different take is a different recording, and the direction it is asked
     * for in doesn't change that.
     */
    @Test
    fun `refuses a different take of the same song`() {
        assertFalse(matches(song("Shape of You (Acoustic)", "Ed Sheeran"), "Shape of You", "Ed Sheeran"))
        assertFalse(matches(song("Shape of You", "Ed Sheeran"), "Shape of You (Acoustic)", "Ed Sheeran"))
        assertFalse(matches(song("Creep (Live)", "Radiohead"), "Creep", "Radiohead"))
        assertFalse(matches(song("Faded", "Alan Walker"), "Faded (Slowed + Reverb)", "Alan Walker"))
        // A stem carries the right title and the right artist and is not the
        // song — this one was one candidate away from playing.
        assertFalse(
            matches(
                song("Apna Bana Le - Arijit Singh Vocals Only", "Arijit Singh, Sachin-Jigar"),
                title = "Apna Bana Le (From \"Bhediya\")",
                artist = "Arijit Singh",
            ),
        )
        assertFalse(matches(song("Kesariya (Instrumental)", "Arijit Singh"), "Kesariya", "Arijit Singh"))
        // Both sides saying the same thing is still a match.
        assertTrue(matches(song("Creep (Live)", "Radiohead"), "Creep [Live]", "Radiohead"))
    }

    /** Version-shaped words that describe the ordinary release, not a new take. */
    @Test
    fun `treats an album or radio version as the plain track`() {
        assertTrue(matches(song("Africa", "Toto"), "Africa (Album Version)", "Toto"))
        assertTrue(matches(song("Clocks", "Coldplay"), "Clocks (Radio Edit)", "Coldplay"))
    }

    /** The signal a title can't give: a loop, a snippet, or a whole album side. */
    @Test
    fun `refuses a candidate whose runtime is nowhere near`() {
        assertFalse(
            matches(
                song("Levitating", "Dua Lipa", duration = "1:00:12"),
                title = "Levitating",
                artist = "Dua Lipa",
                durationSec = 203,
            ),
        )
        // A few seconds of trimmed silence is not a different recording.
        assertTrue(
            matches(
                song("Levitating", "Dua Lipa", duration = "3:25"),
                title = "Levitating",
                artist = "Dua Lipa",
                durationSec = 203,
            ),
        )
    }

    /** With no artist to check against, the title alone has to carry it. */
    @Test
    fun `falls back to title alone when no artist is known`() {
        assertTrue(matches(song("Clair de Lune", "Debussy"), "Clair de Lune", ""))
        assertFalse(matches(song("Reverie", "Debussy"), "Clair de Lune", ""))
    }

    // ---- Choosing between candidates ---------------------------------------

    /**
     * Search backends rank however they like. The right copy is the one whose
     * runtime and credit agree, not the one that came back first.
     */
    @Test
    fun `picks the closest candidate rather than the first acceptable one`() {
        val target = TrackMatcher.Target("Paniyon Sa", "Atif Aslam", durationSec = 247)
        val wrongLength = song("Paniyon Sa", "Atif Aslam", duration = "4:32")
        val right = song("Paniyon Sa", "Atif Aslam, Tulsi Kumar", duration = "4:06")
        assertEquals(right, TrackMatcher.best(listOf(wrongLength, right), target))
    }

    /**
     * JioSaavn currently lists these as the same title and artist even though
     * they are different recordings. The requested release must beat the row
     * whose runtime happens to be closer.
     */
    @Test
    fun `uses the album to separate duplicate JioSaavn recordings`() {
        val target = TrackMatcher.Target(
            "Brown Rang",
            "Yo Yo Honey Singh",
            durationSec = 175,
            album = "International Villager",
        )
        val wanted = song("Brown Rang", "Yo Yo Honey Singh", duration = "2:59")
            .copy(albumName = "International Villager")
        val wrongButCloser = song("Brown Rang", "Yo Yo Honey Singh", duration = "2:54")
            .copy(albumName = "Chaar Ikke")

        assertEquals(wanted, TrackMatcher.best(listOf(wrongButCloser, wanted), target))
    }

    @Test
    fun `target keeps the queued album identity`() {
        val queued = song("Brown Rang", "Yo Yo Honey Singh", "2:59")
            .copy(albumName = "International Villager")
        assertEquals("International Villager", TrackMatcher.targetOf(queued).album)
    }

    @Test
    fun `servers switched off or signed out of are left out of playback and downloads`() {
        val disabled = SourceConfig(kind = SourceKind.JELLYFIN, baseUrl = "https://disabled.example", enabled = false)
        val first = SourceConfig(kind = SourceKind.JELLYFIN, baseUrl = "https://first.example")
        val second = SourceConfig(kind = SourceKind.PLEX, baseUrl = "https://second.example")
        val signedOut = SourceConfig(kind = SourceKind.JELLYFIN, baseUrl = "https://signed-out.example")
        val session = app.shift.player.data.sources.server.ServerSession("t", "u", "anna", "s")
        listOf(disabled, first, second).forEach {
            app.shift.player.data.sources.server.MediaServerTokens.putForTest(it.id, session)
        }
        try {
            assertEquals(
                listOf(first.id, second.id),
                SourceRegistry.enabledConfigs(listOf(disabled, first, second, signedOut)).map { it.id },
            )
        } finally {
            app.shift.player.data.sources.server.MediaServerTokens.clearForTest()
        }
    }

    @Test
    fun `explicit YouTube track cannot match the censored JioSaavn edition`() {
        val target = TrackMatcher.Target(
            "Starboy",
            "The Weeknd",
            durationSec = 230,
            album = "Starboy",
            isExplicit = true,
        )
        val clean = song("Starboy", "The Weeknd", "3:50")
            .copy(albumName = "Starboy", isExplicit = false)
        val uncensored = clean.copy(videoId = "uncensored", isExplicit = true)

        assertEquals(uncensored, TrackMatcher.best(listOf(clean, uncensored), target))
        assertNull(TrackMatcher.score(clean, target))
    }

    @Test
    fun `unknown YouTube explicit state does not reject the credited JioSaavn track`() {
        val target = TrackMatcher.Target(
            "For A Reason",
            "Karan Aujla, IKKY",
            durationSec = 180,
            isExplicit = null,
        )
        val wanted = song(
            "For A Reason",
            "Karan Aujla, IKKY, Ikwinder Sahota, Milan D'Agostini",
            "3:00",
        ).copy(videoId = "vLSaC03b", albumName = "P-POP CULTURE", isExplicit = true)
        val remix = song("For A Reason", "Aye Manny", "3:00")
            .copy(videoId = "sN24LH3L", albumName = "For A Reason (Remix)", isExplicit = false)

        assertEquals(wanted, TrackMatcher.best(listOf(remix, wanted), target))
        assertEquals(listOf(wanted), TrackMatcher.ranked(listOf(remix, wanted), target))
    }

    @Test
    fun `missing YouTube badge does not reject explicit I Really Do`() {
        val target = TrackMatcher.Target(
            "I Really Do...",
            "Karan Aujla",
            durationSec = 193,
            isExplicit = null,
        )
        val wanted = song(
            "I Really Do...",
            "Karan Aujla, IKKY, Ikwinder Sahota, Jamal Europe",
            "3:13",
        ).copy(videoId = "1vja2Ptl", albumName = "P-POP CULTURE", isExplicit = true)
        val otherSong = song("I Really Do...", "Arjun Viraat, Shefali Alvares", "3:02")
            .copy(videoId = "WeCT149y", albumName = "I Really Do...", isExplicit = false)

        assertEquals(wanted, TrackMatcher.best(listOf(otherSong, wanted), target))
    }

    @Test
    fun `unlabelled music video timing cannot make another artist the Brown Rang match`() {
        val target = TrackMatcher.Target(
            "Brown Rang",
            "Yo Yo Honey Singh",
            durationSec = 211,
            // This is the phone's real failure: YouTube presented the official
            // video as a song row, so the explicit video flag was false.
            isVideo = false,
        )
        val wantedAudio = song("Brown Rang", "Yo Yo Honey Singh", "2:59")
            .copy(videoId = "vj2tW1iy", albumName = "International Villager")
        val wrongExactRuntime = song("Brown Rang", "Lovely, Jais Rikhi, Love Sagar", "3:30")
            .copy(videoId = "UgOpg53G", albumName = "Brown Rang")

        assertEquals(wantedAudio, TrackMatcher.best(listOf(wrongExactRuntime, wantedAudio), target))
        assertEquals(
            listOf(wantedAudio),
            TrackMatcher.ranked(listOf(wrongExactRuntime, wantedAudio), target),
        )
    }

    @Test
    fun `a song is not matched to a visual minutes longer than it`() {
        val target = TrackMatcher.Target(
            "Big Dawgs",
            "Hanumankind, Kalmi",
            // A visual short film can be much longer than its song release.
            durationSec = 391,
            isVideo = true,
        )
        val officialAudio = song("Big Dawgs", "Hanumankind, Kalmi", "3:11")
            .copy(videoId = "official-audio")
        val sameTitleCover = song("Big Dawgs", "Unrelated Cover Artist", "6:31")
            .copy(videoId = "cover")

        assertNull(TrackMatcher.best(listOf(officialAudio, sameTitleCover), target))
    }

    /**
     * A declared tier is a reason to prefer one copy of a recording over
     * another. It is not a reason to play a different recording — the DJ edit
     * on a compilation carries the right title and the right artist, and only
     * its runtime gives it away.
     */
    @Test
    fun `refuses to let a lossless label outrank the right runtime`() {
        val target = TrackMatcher.Target("Sakhiyaan", "Maninder Buttar", durationSec = 180)
        val djEdit = song("Sakhiyaan", "Maninder Buttar", duration = "3:05")
            .copy(albumName = "Punjabi Dj Holi songs", sourceQuality = "LOSSLESS")
        val albumCut = song("Sakhiyaan", "Maninder Buttar", duration = "3:00")
            .copy(albumName = "Sakhiyaan")
        // Both are acceptable matches on title and artist alone...
        assertTrue(TrackMatcher.matches(djEdit, target.title, target.artist))
        // ...and the runtime is the only thing that separates them.
        assertEquals(albumCut, TrackMatcher.best(listOf(djEdit, albumCut), target))
        // Including when lossless is being asked for and only the wrong cut
        // claims to have it, which is the case that actually shipped broken.
        assertEquals(
            listOf(albumCut),
            SourceResolver.preferred(listOf(djEdit, albumCut), target, wantsLossless = true),
        )
    }

    /** With no runtime to separate them, the declared tier is the tiebreak again. */
    @Test
    fun `prefers the lossless copy when nothing separates the recordings`() {
        val target = TrackMatcher.Target("Sakhiyaan", "Maninder Buttar", durationSec = 180)
        val plain = song("Sakhiyaan", "Maninder Buttar", duration = "3:00")
        val lossless = song("Sakhiyaan", "Maninder Buttar", duration = "3:00")
            .copy(sourceQuality = "LOSSLESS")
        assertEquals(
            listOf(lossless, plain),
            SourceResolver.preferred(listOf(plain, lossless), target, wantsLossless = true),
        )
    }

    /**
     * The case this whole path exists for, and the one it shipped wrong.
     *
     * Tidal publishes the immersive mix as its own row — same recording, same
     * runtime, different id — and files it under `audioQuality: LOW`. Scored
     * on that label the Atmos mix sorts *below* every stereo row, so
     * [SourceResolver.streamBest] opens the lossless stereo row, gets a
     * perfectly good FLAC and returns; the immersive row is never even asked
     * for. No `?atmos=` hint can rescue that — the mix is not a rendition of
     * the row being asked about.
     */
    @Test
    fun `prefers the immersive row over a lossless one when Atmos is wanted`() {
        DeviceCodecs.forced = true
        AppSettings.dolbyAtmos.value = true
        try {
            val target = TrackMatcher.Target("Gehra Hua", "Shashwat Sachdev", durationSec = 362)
            val stereo = song("Gehra Hua", "Shashwat Sachdev", duration = "6:02")
                .copy(sourceQuality = SourceTiers.LOSSLESS)
            val atmos = song("Gehra Hua", "Shashwat Sachdev", duration = "6:02")
                .copy(sourceQuality = SourceTiers.DOLBY)

            assertEquals(
                listOf(atmos, stereo),
                SourceResolver.preferred(listOf(stereo, atmos), target, wantsLossless = true),
            )
        } finally {
            DeviceCodecs.forced = null
        }
    }

    /** Switched off, the immersive row is just a row and lossless decides again. */
    @Test
    fun `ignores the immersive row when the Atmos setting is off`() {
        DeviceCodecs.forced = true
        AppSettings.dolbyAtmos.value = false
        try {
            val target = TrackMatcher.Target("Gehra Hua", "Shashwat Sachdev", durationSec = 362)
            val stereo = song("Gehra Hua", "Shashwat Sachdev", duration = "6:02")
                .copy(sourceQuality = SourceTiers.LOSSLESS)
            val atmos = song("Gehra Hua", "Shashwat Sachdev", duration = "6:02")
                .copy(sourceQuality = SourceTiers.DOLBY)

            assertEquals(
                listOf(stereo, atmos),
                SourceResolver.preferred(listOf(stereo, atmos), target, wantsLossless = true),
            )
        } finally {
            DeviceCodecs.forced = null
            AppSettings.dolbyAtmos.value = true
        }
    }

    @Test
    fun `Dolby Atmos bypasses device decoder check and overrides Bit-Perfect USB`() {
        DeviceCodecs.forced = false
        AppSettings.dolbyAtmos.value = true
        try {
            assertTrue(DeviceCodecs.playsDolbyAtmos)
            assertTrue(DeviceCodecs.atmosWanted)
            val prevMode = AppSettings.bitPerfectMode.value
            try {
                AppSettings.bitPerfectMode.value = app.shift.player.data.settings.BitPerfectMode.USB_DIRECT
                assertEquals(
                    app.shift.player.data.settings.BitPerfectMode.OFF,
                    AppSettings.effectiveBitPerfectMode(),
                )
            } finally {
                AppSettings.bitPerfectMode.value = prevMode
            }
            val target = TrackMatcher.Target("Gehra Hua", "Shashwat Sachdev", durationSec = 362)
            val stereo = song("Gehra Hua", "Shashwat Sachdev", duration = "6:02")
                .copy(sourceQuality = SourceTiers.LOSSLESS)
            val atmos = song("Gehra Hua", "Shashwat Sachdev", duration = "6:02")
                .copy(sourceQuality = SourceTiers.DOLBY)

            assertEquals(
                listOf(atmos, stereo),
                SourceResolver.preferred(listOf(stereo, atmos), target, wantsLossless = true),
            )
        } finally {
            DeviceCodecs.forced = null
            AppSettings.dolbyAtmos.value = false
        }
    }

    // ---- Ranking two copies of the same recording ---------------------------

    /**
     * One addon offers 128kbps and another holds 320kbps: the walk has to be
     * able to say which of those it would rather have.
     */
    @Test
    fun `ranks a higher-bitrate lossy stream above a lower one`() {
        assertTrue(
            SourceResolver.isBetter(
                StreamFormat(codec = "mp4", kbps = 320),
                StreamFormat(codec = "mp3", kbps = 128),
            ),
        )
        assertFalse(
            SourceResolver.isBetter(
                StreamFormat(codec = "mp3", kbps = 128),
                StreamFormat(codec = "mp4", kbps = 320),
            ),
        )
    }

    /** Codec decides before bitrate: no lossy rendition outranks a lossless one. */
    @Test
    fun `ranks lossless above any lossy bitrate`() {
        assertTrue(
            SourceResolver.isBetter(
                StreamFormat(codec = "flac"),
                StreamFormat(codec = "mp4", kbps = 320),
            ),
        )
        assertFalse(
            SourceResolver.isBetter(
                StreamFormat(codec = "mp4", kbps = 320),
                StreamFormat(codec = "flac"),
            ),
        )
    }

    /**
     * Immersive outranks bit-exact, and the order of the two tests inside
     * [SourceResolver.isBetter] is the whole of it.
     *
     * An Atmos stream is E-AC-3 and so answers `isLossless == false`. With the
     * lossless test first, a FLAC won there and the Atmos test below it could
     * never run — which meant a track offered as both played as the FLAC
     * whatever the setting said, and an upgrade pass would cut a FLAC in over
     * an Atmos stream already playing.
     */
    @Test
    fun `ranks an immersive mix above a lossless copy`() {
        assertTrue(
            SourceResolver.isBetter(
                StreamFormat(codec = "eac3-joc", sampleRateHz = 48000),
                StreamFormat(codec = "flac", bitDepth = 24, sampleRateHz = 96000),
            ),
        )
        assertFalse(
            SourceResolver.isBetter(
                StreamFormat(codec = "flac", bitDepth = 24, sampleRateHz = 96000),
                StreamFormat(codec = "eac3-joc", sampleRateHz = 48000),
            ),
        )
    }

    /**
     * Nothing to compare against is beaten by anything — this is what makes the
     * first source's answer the floor rather than a special case.
     */
    @Test
    fun `anything beats no stream at all`() {
        assertTrue(SourceResolver.isBetter(StreamFormat(codec = "mp3", kbps = 128), null))
    }

    /**
     * An equal stream does not displace the one already held. The walk asks
     * sources in rank order, so a tie has to leave the higher-ranked source's
     * copy in place rather than drifting to whoever answered last.
     */
    @Test
    fun `an equal stream does not displace the one already held`() {
        assertFalse(
            SourceResolver.isBetter(
                StreamFormat(codec = "mp4", kbps = 320),
                StreamFormat(codec = "aac", kbps = 320),
            ),
        )
        assertFalse(
            SourceResolver.isBetter(StreamFormat(codec = "flac"), StreamFormat(codec = "alac")),
        )
    }

    /**
     * An unstated bitrate ranks as nothing rather than as a win. A source that
     * declines to describe its stream should not be able to displace one that
     * has stated a good rate — see [StreamFormat] on why null means "not
     * stated" and is never inferred.
     */
    @Test
    fun `an undescribed lossy stream does not outrank a stated one`() {
        assertFalse(
            SourceResolver.isBetter(StreamFormat(codec = "aac"), StreamFormat(codec = "mp4", kbps = 320)),
        )
        assertTrue(
            SourceResolver.isBetter(StreamFormat(codec = "mp4", kbps = 320), StreamFormat(codec = "aac")),
        )
    }

    @Test
    fun `has nothing to offer when no candidate is the recording`() {
        val target = TrackMatcher.Target("Paniyon Sa", "Atif Aslam")
        assertNull(TrackMatcher.best(listOf(song("Paniyon Sa", "Some Cover Band")), target))
        assertNull(TrackMatcher.best(emptyList(), target))
    }

    // ---- Racing the sources -------------------------------------------------

    /**
     * A source that answers after [answerAfterMs] with a stream of [format], or
     * with nothing at all when [format] is null.
     *
     * [asked] records that it was reached, which is how the tests below tell a
     * source that was beaten from one that was never asked — the distinction
     * the whole '9:45' investigation turned on.
     */
    private class FakeSource(
        override val displayName: String,
        private val answerAfterMs: Long,
        private val format: StreamFormat?,
        override val kind: SourceKind = SourceKind.JELLYFIN,
        private val candidates: List<Song>? = null,
    ) : MusicSource {
        override val configId = displayName
        var searchCalls = 0
            private set
        var streamCalls = 0
            private set
        var asked = false
            private set
        var cancelled = false
            private set

        override suspend fun health() = SourceHealth.Ok()

        override suspend fun search(
            query: String,
            limit: Int,
            request: StreamRequest?,
        ): List<Song> {
            asked = true
            searchCalls++
            try {
                delay(answerAfterMs)
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
            if (format == null) return emptyList()
            return candidates ?: listOf(
                Song(
                    videoId = "$displayName-1",
                    title = RACE_TITLE,
                    artist = RACE_ARTIST,
                    thumbnailUrl = null,
                    durationText = "2:00",
                ),
            )
        }

        override suspend fun stream(trackId: String, request: StreamRequest): SourceStream? {
            streamCalls++
            return format?.let { SourceStream(url = "https://$displayName/$trackId", format = it) }
        }
    }

    private fun raceTarget() = TrackMatcher.Target(RACE_TITLE, RACE_ARTIST, durationSec = 120)

    /** A source holding several rows, each streaming its own format. */
    private class RowSource(
        private val rows: List<Pair<Song, StreamFormat>>,
    ) : MusicSource {
        override val displayName = "Soundlink"
        override val configId = displayName
        override val kind = SourceKind.JELLYFIN

        override suspend fun health() = SourceHealth.Ok()

        override suspend fun search(
            query: String,
            limit: Int,
            request: StreamRequest?,
        ): List<Song> = rows.map { it.first }

        override suspend fun stream(trackId: String, request: StreamRequest): SourceStream? =
            rows.firstOrNull { it.first.videoId == trackId }
                ?.let { (_, format) -> SourceStream(url = "https://soundlink/$trackId", format = format) }
    }

    /**
     * 'Take on Me' at 3:45: the addon holds the 16-bit album cut at 3:45 and a
     * 24-bit/192 kHz remaster at 3:48, listed in that order, neither row
     * saying which is hi-res.
     */
    private fun takeOnMeRows() = RowSource(
        listOf(
            song("Take on Me", "a-ha", "3:45").copy(videoId = "album-cut", sourceQuality = "LOSSLESS") to
                StreamFormat("flac", sampleRateHz = 44_100, bitDepth = 16),
            song("Take on Me", "a-ha", "3:48").copy(videoId = "remaster", sourceQuality = "LOSSLESS") to
                StreamFormat("flac", sampleRateHz = 192_000, bitDepth = 24),
        ),
    )

    private val takeOnMe = TrackMatcher.Target("Take on Me", "a-ha", durationSec = 225)

    /** Three seconds out is a different cut, however good its encoding is. */
    @Test
    fun `a stand-in has to match the runtime before its quality counts`() = runBlocking {
        val (_, stream) = SourceResolver.bestAcross(
            listOf(takeOnMeRows()),
            takeOnMe,
            StreamRequest.Lossless,
            strictLength = true,
            requireSharedArtist = true,
        )!!
        assertEquals(16, stream.format.bitDepth)
    }

    /** Depth, then rate, between two lossless copies — bitrate says nothing there. */
    @Test
    fun `ranks hi-res lossless above CD quality`() {
        val hiRes = StreamFormat("flac", sampleRateHz = 192_000, bitDepth = 24)
        val cd = StreamFormat("flac", sampleRateHz = 44_100, bitDepth = 16)
        assertTrue(SourceResolver.isBetter(hiRes, cd))
        assertFalse(SourceResolver.isBetter(cd, hiRes))
        assertTrue(
            SourceResolver.isBetter(
                StreamFormat("flac", sampleRateHz = 192_000, bitDepth = 24),
                StreamFormat("flac", sampleRateHz = 96_000, bitDepth = 24),
            ),
        )
    }

    /** A row that says it is hi-res is opened ahead of one that only says lossless. */
    @Test
    fun `prefers the hi-res row among lossless ones`() {
        val target = TrackMatcher.Target("Take on Me", "a-ha", durationSec = 225)
        val cd = song("Take on Me", "a-ha", "3:45").copy(sourceQuality = "LOSSLESS")
        val hiRes = song("Take on Me", "a-ha", "3:45").copy(sourceQuality = "LOSSLESS", sourceHiRes = true)
        assertEquals(listOf(hiRes, cd), SourceResolver.preferred(listOf(cd, hiRes), target, wantsLossless = true))
    }

    /**
     * Sources are raced rather than queued: the quick answer starts the track
     * instead of waiting behind a slow one.
     */
    @Test
    fun `takes the quick answer rather than waiting for a slow better one`() = runBlocking {
        val slow = FakeSource("Ricky's Addon", answerAfterMs = 2_000, format = StreamFormat("flac"))
        val quick = FakeSource("Other Addon", answerAfterMs = 5, format = StreamFormat("mp4", kbps = 320))
        val elapsed = measureTimeMillis {
            val (source, stream) = SourceResolver.bestAcross(
                listOf(slow, quick), raceTarget(), StreamRequest.Lossless,
            )!!
            assertEquals("Other Addon", source.displayName)
            assertEquals(320, stream.format.kbps)
        }
        // Nowhere near the slow source's two seconds.
        assertTrue("took ${elapsed}ms, so it waited for the slow source", elapsed < 1_000)
        // Asked, though — being beaten is not the same as being skipped, and
        // skipping is the bug this replaced.
        assertTrue(slow.asked)
    }

    /**
     * A slow source is cancelled once an answer is in hand rather than left
     * running, where it would spend a listener's radio for nothing.
     */
    @Test
    fun `abandons the sources still running once it has an answer`() = runBlocking {
        val slow = FakeSource("Ricky's Addon", answerAfterMs = 2_000, format = StreamFormat("flac"))
        val quick = FakeSource("Other Addon", answerAfterMs = 5, format = StreamFormat("mp4", kbps = 320))
        SourceResolver.bestAcross(listOf(slow, quick), raceTarget(), StreamRequest.Lossless)
        assertTrue("the slow source was left running", slow.cancelled)
    }

    /**
     * Answers that arrive together are still ranked. Racing gives up ordering
     * between a fast source and a slow one; it does not give up ordering
     * between two that answered at the same moment.
     */
    @Test
    fun `prefers the better of two answers that arrive together`() = runBlocking {
        val worse = FakeSource("Ricky's Addon", answerAfterMs = 5, format = StreamFormat("mp3", kbps = 128))
        val better = FakeSource("Other Addon", answerAfterMs = 5, format = StreamFormat("mp4", kbps = 320))
        val (source, stream) = SourceResolver.bestAcross(
            listOf(worse, better), raceTarget(), StreamRequest.Lossless,
        )!!
        assertEquals("Other Addon", source.displayName)
        assertEquals(320, stream.format.kbps)
    }

    /**
     * A source that simply doesn't have the track must not end the race. This
     * is the difference between "nobody has it" and "the first one to answer
     * didn't have it", and returning null on the latter is how a catalogue that
     * held the track went unheard.
     */
    @Test
    fun `keeps waiting when the first source to answer has nothing`() = runBlocking {
        val empty = FakeSource("Ricky's Addon", answerAfterMs = 5, format = null)
        val holder = FakeSource("Other Addon", answerAfterMs = 200, format = StreamFormat("mp4", kbps = 320))
        val (source, _) = SourceResolver.bestAcross(
            listOf(empty, holder), raceTarget(), StreamRequest.Lossless,
        )!!
        assertEquals("Other Addon", source.displayName)
    }

    /** Nobody has it: the race ends when the last source has said so. */
    @Test
    fun `has nothing when no source holds the track`() = runBlocking {
        val a = FakeSource("Ricky's Addon", answerAfterMs = 5, format = null)
        val b = FakeSource("Other Addon", answerAfterMs = 10, format = null)
        assertNull(SourceResolver.bestAcross(listOf(a, b), raceTarget(), StreamRequest.Lossless))
    }

    @Test
    fun `a stand-in refuses the same title and runtime from a different artist`() = runBlocking {
        val wrongMexico = FakeSource(
            displayName = "Ricky's Addon",
            answerAfterMs = 0,
            format = StreamFormat("flac"),
            candidates = listOf(song("Mexico", "CAKE", "3:26")),
        )
        val target = TrackMatcher.Target("Mexico", "Karan Aujla", durationSec = 207)

        assertNull(
            SourceResolver.bestAcross(
                listOf(wrongMexico),
                target,
                StreamRequest.Lossless,
                    strictLength = true,
                requireSharedArtist = true,
            ),
        )
    }

    /**
     * Equal answers that arrive together go to the source the user ranked
     * first, whichever of them finished first.
     */
    @Test
    fun `a tie goes to the higher-ranked source when answers arrive together`() = runBlocking {
        val addon = FakeSource("Ricky's Addon", answerAfterMs = 0, format = StreamFormat("aac", kbps = 320))
        val other = FakeSource("Other Addon", answerAfterMs = 0, format = StreamFormat("mp4", kbps = 320))
        val (source, _) = SourceResolver.bestAcross(
            listOf(addon, other),
            raceTarget(),
            StreamRequest.Best,
        )!!
        assertEquals("Ricky's Addon", source.displayName)
    }

    // ---- Asking ------------------------------------------------------------

    /**
     * What a source is asked for. The raw title is never one of the queries:
     * a catalogue that lists "Paniyon Sa" has never stored the film name
     * YouTube prints alongside it, and scoring against words it doesn't hold
     * is how a source that had the track answered as if it didn't.
     */
    @Test
    fun `asks for the title a catalogue would file the track under`() {
        val queries = TrackMatcher.queries(
            TrackMatcher.Target("Paniyon Sa (From \"Satyameva Jayate\") | Official Video", "Atif Aslam, Tulsi Kumar"),
        )
        assertEquals(listOf("paniyon sa atif aslam", "paniyon sa"), queries)
    }

    /** A version marker is part of what to search for, not packaging to drop. */
    @Test
    fun `keeps the version marker in the query`() {
        assertEquals(
            "shape of you acoustic",
            TrackMatcher.queries(TrackMatcher.Target("Shape of You (Acoustic)", "")).single(),
        )
    }

    @Test
    fun `drops a Portuguese guest credit from the query`() {
        assertEquals(
            listOf("o mundo é mal froid", "o mundo é mal"),
            TrackMatcher.queries(TrackMatcher.Target("O Mundo É Mal (part. Clara Lima)", "Froid")),
        )
        // A numbered part is the title, not a guest credit.
        assertEquals(
            "song part",
            TrackMatcher.queries(TrackMatcher.Target("Song (Part 1)", "")).single(),
        )
        // Neither is an English title that merely starts with the word.
        assertEquals(
            listOf("part of me"),
            TrackMatcher.queries(TrackMatcher.Target("Part of Me", "")),
        )
    }

    @Test
    fun `ignores a YouTube type label in the artist slot`() {
        assertEquals(
            "lud session 2",
            TrackMatcher.queries(TrackMatcher.Target("Lud Session 2", "Música")).single(),
        )
    }

    @Test
    fun `has nothing to ask for without a title`() {
        assertTrue(TrackMatcher.queries(TrackMatcher.Target("", "Atif Aslam")).isEmpty())
    }

    /** A mixed-script upload is filed under its transliteration, not its original script. */
    @Test
    fun `asks for the romaji filing of a mixed-script title`() {
        assertEquals(
            listOf("dai zero kan 10-feet", "dai zero kan"),
            TrackMatcher.queries(TrackMatcher.Target("第ゼロ感 - Dai Zero Kan", "10-FEET")),
        )
    }

    /** A pure CJK title is kept rather than emptied into asking for nothing. */
    @Test
    fun `keeps a pure CJK title instead of asking for nothing`() {
        assertEquals(
            listOf("残響散歌 aimer", "残響散歌"),
            TrackMatcher.queries(TrackMatcher.Target("残響散歌", "Aimer")),
        )
    }

    @Test
    fun `matches the romaji catalogue row for a mixed-script request`() {
        assertTrue(
            matches(
                song("Dai Zero Kan", "10-FEET", "4:48"),
                title = "第ゼロ感 - Dai Zero Kan",
                artist = "10-FEET",
                durationSec = 288,
            ),
        )
    }

    @Test
    fun `rejects the cover take of a CJK recording`() {
        assertFalse(
            matches(
                song("第ゼロ感 (Cover)", "Raise A Suilen", "4:49"),
                title = "第ゼロ感",
                artist = "10-FEET",
                durationSec = 288,
            ),
        )
        assertFalse(
            matches(
                song("残響散歌 (カバー)", "Aimer", "4:49"),
                title = "残響散歌",
                artist = "Aimer",
                durationSec = 288,
            ),
        )
    }

    /** A CJK head with its Latin filing in brackets is the same title, not packaging. */
    @Test
    fun `matches a bracketed CJK translation against its Latin filing`() {
        assertTrue(
            matches(
                song("Love", "Singer", "2:53"),
                title = "愛(Love)",
                artist = "Singer",
                durationSec = 174,
            ),
        )
        assertTrue(
            matches(
                song("Love (愛)", "Singer", "2:53"),
                title = "愛",
                artist = "Singer",
                durationSec = 174,
            ),
        )
        // Same-script packaging must not rescue a different title.
        assertFalse(
            matches(
                song("Film Name", "Some Artist", "4:07"),
                title = "Song Name (From \"Film Name\")",
                artist = "Singer",
                durationSec = 247,
            ),
        )
        // One word of a longer aside is not the whole title.
        assertFalse(
            matches(
                song("Night", "Singer", "4:20"),
                title = "夜に駆ける (Racing Into The Night)",
                artist = "Singer",
                durationSec = 260,
            ),
        )
    }

    /** The take marker may live on the release: title "KALYANI" + album "KALYANI (Remix)". */
    @Test
    fun `accepts the remix single whose marker lives on the album`() {
        assertTrue(
            matches(
                song("KALYANI", "ARJN, KDS, FIFTY4, Shreya Ghoshal", "4:29", album = "KALYANI (Remix)"),
                title = "KALYANI (Remix)",
                artist = "ARJN, KDS, FIFTY4 & Shreya Ghoshal",
                durationSec = 270,
            ),
        )
    }

    @Test
    fun `still rejects the original recording for a remix request`() {
        // Same artists, same length, but neither row nor release names a take.
        assertFalse(
            matches(
                song("KALYANI", "ARJN, KDS, FIFTY4, Shreya Ghoshal", "4:30", album = "KALYANI"),
                title = "KALYANI (Remix)",
                artist = "ARJN, KDS, FIFTY4 & Shreya Ghoshal",
                durationSec = 270,
            ),
        )
    }

    @Test
    fun `a plain request ignores the album when the row needs no marker`() {
        // One-directional rescue: the album only ever completes a wanted
        // marker, so a plain request keeps today's strict behavior here and
        // stays accepted rather than gaining a veto it never had.
        assertTrue(
            matches(
                song("KALYANI", "ARJN, KDS, FIFTY4, Shreya Ghoshal", "4:29", album = "KALYANI (Remix)"),
                title = "KALYANI",
                artist = "ARJN, KDS, FIFTY4 & Shreya Ghoshal",
                durationSec = 269,
            ),
        )
    }

    /** Same title, same length — only the album says this one has no vocals. */
    @Test
    fun `rejects the instrumental twin for a vocal request`() {
        assertFalse(
            matches(
                song(
                    "Am I Dreaming", "Metro Boomin", "4:16",
                    album = "METRO BOOMIN PRESENTS SPIDER-MAN: ACROSS THE SPIDER-VERSE " +
                        "(SOUNDTRACK FROM AND INSPIRED BY THE MOTION PICTURE " +
                        "(METROVERSE INSTRUMENTAL EDITION))",
                ),
                title = "Am I Dreaming",
                artist = "Metro Boomin, A\$AP Rocky & Roisee",
                durationSec = 257,
            ),
        )
    }

    @Test
    fun `accepts the instrumental twin for an instrumental request`() {
        assertTrue(
            matches(
                song(
                    "Am I Dreaming", "Metro Boomin", "4:16",
                    album = "METRO BOOMIN PRESENTS SPIDER-MAN: ACROSS THE SPIDER-VERSE " +
                        "(SOUNDTRACK FROM AND INSPIRED BY THE MOTION PICTURE " +
                        "(METROVERSE INSTRUMENTAL EDITION))",
                ),
                title = "Am I Dreaming (Instrumental)",
                artist = "Metro Boomin",
                durationSec = 257,
            ),
        )
    }

    @Test
    fun `still matches the vocal original from the same soundtrack`() {
        assertTrue(
            matches(
                song(
                    "Am I Dreaming", "Metro Boomin, A\$AP Rocky, Roisee", "4:16",
                    album = "METRO BOOMIN PRESENTS SPIDER-MAN: ACROSS THE SPIDER-VERSE " +
                        "(SOUNDTRACK FROM AND INSPIRED BY THE MOTION PICTURE)",
                ),
                title = "Am I Dreaming",
                artist = "Metro Boomin, A\$AP Rocky & Roisee",
                durationSec = 257,
            ),
        )
    }

    // ---- Non-Latin script accuracy -----------------------------------------

    @Test
    fun `matches the plain Mayonaka row across the wave-dash spellings`() {
        // Mixed kanji+kana titles keep their two as-written queries: the
        // transliteration is partial (kanji has no reading) and is not asked.
        // ("with me" is eaten as a feat. marker on both sides alike; the wave
        // dash is a word break, so the query keeps "stay" a separate word.)
        assertEquals(
            listOf("真夜中のドア stay miki matsubara", "真夜中のドア stay"),
            TrackMatcher.queries(
                TrackMatcher.Target(
                    "真夜中のドア〜stay with me - Mayonaka no Door~stay with me",
                    "Miki Matsubara",
                ),
            ),
        )
        assertTrue(
            matches(
                song("真夜中のドア〜stay with me", "miki matsubara", "5:12", album = "松原みき ベスト・コレクション"),
                title = "真夜中のドア〜stay with me - Mayonaka no Door~stay with me",
                artist = "Miki Matsubara",
                durationSec = 312,
            ),
        )
    }

    @Test
    fun `matches the club mix take for a club mix request`() {
        assertTrue(
            matches(
                song(
                    "真夜中のドア〜stay with me (Original club mix)", "miki matsubara", "5:46",
                    album = "POCKET PARK (Remastered)",
                ),
                title = "真夜中のドア〜stay with me (Original club mix)",
                artist = "Miki Matsubara",
                durationSec = 346,
            ),
        )
        assertFalse(
            matches(
                song("真夜中のドア〜stay with me", "miki matsubara", "5:12"),
                title = "真夜中のドア〜stay with me (Original club mix)",
                artist = "Miki Matsubara",
                durationSec = 346,
            ),
        )
    }

    /** One extra query in the other script, without the artist — never a second pair. */
    @Test
    fun `asks both scripts for a transliterated pair`() {
        assertEquals(
            listOf("koikogare mugi", "koikogare", "コイコガレ"),
            TrackMatcher.queries(TrackMatcher.Target("コイコガレ - koikogare", "MUGI")),
        )
        assertEquals(
            listOf("コイコガレ mugi", "コイコガレ", "koikogare"),
            TrackMatcher.queries(TrackMatcher.Target("コイコガレ", "MUGI")),
        )
    }

    /** "Title - Artist" in two scripts is not a transliteration. */
    @Test
    fun `keeps a CJK title whose dash tail is the artist`() {
        assertEquals(
            listOf("紅蓮華 lisa", "紅蓮華"),
            TrackMatcher.queries(TrackMatcher.Target("紅蓮華 - LiSA", "LiSA")),
        )
    }

    @Test
    fun `matches the katakana row for a romaji-queried Koi Kogare`() {
        assertTrue(
            matches(
                song("コイコガレ", "MUGI", "2:39", album = "LAST KISS"),
                title = "コイコガレ - koikogare",
                artist = "MUGI",
                durationSec = 159,
            ),
        )
        // Same title, different recording (Demon Slayer ED): duration vetoes.
        assertFalse(
            matches(
                song("Koi Kogare", "milet, MAN WITH A MISSION", "3:36"),
                title = "コイコガレ - koikogare",
                artist = "MUGI",
                durationSec = 159,
            ),
        )
    }

    @Test
    fun `matches the instrumental twin for an instrumental Kizuna request`() {
        assertTrue(
            matches(
                song(
                    "Kizuna No Kiseki Instrumental", "MAN WITH A MISSION, milet", "3:43",
                    album = "Kizuna No Kiseki / Koi Kogare",
                ),
                title = "絆ノ奇跡 -Instrumental- - Kizuna No Kiseki Instrumental",
                artist = "MAN WITH A MISSION & milet",
                durationSec = 223,
            ),
        )
        assertFalse(
            matches(
                song("Kizuna No Kiseki", "MAN WITH A MISSION, milet", "3:43", album = "Kizuna No Kiseki"),
                title = "絆ノ奇跡 -Instrumental- - Kizuna No Kiseki Instrumental",
                artist = "MAN WITH A MISSION & milet",
                durationSec = 223,
            ),
        )
    }

    @Test
    fun `separates vocal from instrumental blue`() {
        assertTrue(
            matches(
                song("blue (instrumental)", "yung kai", "3:36", album = "shades of blue (instrumental)"),
                title = "blue (instrumental)",
                artist = "yung kai",
                durationSec = 216,
            ),
        )
        assertFalse(
            matches(
                song("blue", "yung kai", "3:36", album = "shades of blue"),
                title = "blue (instrumental)",
                artist = "yung kai",
                durationSec = 216,
            ),
        )
    }

    @Test
    fun `transliterates kana to romaji`() {
        assertEquals("koikogare", TrackMatcher.romajiOf("コイコガレ"))
        assertEquals("abunaikioku", TrackMatcher.romajiOf("アブナイキオク"))
        assertEquals("kiseki", TrackMatcher.romajiOf("きせき"))
        assertEquals("gakkou", TrackMatcher.romajiOf("がっこう"))
        assertEquals("shimbun", TrackMatcher.romajiOf("しんぶん"))
        assertEquals("kyou", TrackMatcher.romajiOf("きょう"))
        // Kanji passes through (kana around it still resolves); English loans don't.
        assertEquals("第zero感", TrackMatcher.romajiOf("第ゼロ感"))
        assertEquals("doa", TrackMatcher.romajiOf("ドア"))
        // sh/ch/j carry the glide themselves.
        assertEquals("sharuru", TrackMatcher.romajiOf("シャルル"))
        assertEquals("janki", TrackMatcher.romajiOf("ジャンキ"))
        assertEquals("chotto", TrackMatcher.romajiOf("ちょっと"))
        assertEquals("jetto", TrackMatcher.romajiOf("ジェット"))
        // No apostrophe after ん: catalogue romaji doesn't write one.
        assertEquals("renai", TrackMatcher.romajiOf("レンアイ"))
    }

    @Test
    fun `matches the romaji row of a kana title with a syllabic n`() {
        assertTrue(matches(song("Renai", "A", "3:30"), "レンアイ", "A", 210))
    }

    /** The album only ever supplies markers the request asked for, never extra ones. */
    @Test
    fun `album naming beyond the wanted take does not refuse the row`() {
        assertTrue(
            matches(song("Song (Remix)", "Artist", "3:30", album = "Song (Remixes)"), "Song (Remix)", "Artist", 210),
        )
        assertTrue(
            matches(song("Song (Live)", "Artist", "3:30", album = "MTV Unplugged"), "Song (Live)", "Artist", 210),
        )
        assertTrue(
            matches(
                song("Song (Acoustic)", "Artist", "3:30", album = "Acoustic Sessions"),
                "Song (Acoustic)", "Artist", 210,
            ),
        )
    }

    /** A version word that is the title's last word is still the title. */
    @Test
    fun `a title ending in a version word does not take the live recording`() {
        assertFalse(matches(song("Let Me Live (Live)", "Queen", "4:45"), "Let Me Live", "Queen", 285))
        assertTrue(matches(song("Let Me Live", "Queen", "4:45"), "Let Me Live", "Queen", 285))
    }

    /** The katakana middle dot joins a transliterated name; it doesn't separate artists. */
    @Test
    fun `a katakana full name is one artist`() {
        assertFalse(TrackMatcher.sharesArtist("ジョン・レノン", "ジョン・ウィリアムズ"))
        assertTrue(TrackMatcher.sharesArtist("ジョン・レノン", "ジョン・レノン、オノ・ヨーコ"))
    }

    // ---- The mid-track swap guard ------------------------------------------

    /**
     * The check standing between a listener and having their audio cut for a
     * different recording. Stricter than ordinary matching on purpose, and it
     * refuses anything it cannot actually check.
     */
    @Test
    fun `only swaps in a copy of demonstrably the same length`() {
        val playing = TrackMatcher.Target("Jo Tere Sang", "Jeet Gannguli", durationSec = 306)
        assertTrue(TrackMatcher.withinSeconds(song("Jo Tere Sang", "x", "5:06"), playing, 2))
        assertTrue(TrackMatcher.withinSeconds(song("Jo Tere Sang", "x", "5:04"), playing, 2))
        assertFalse(TrackMatcher.withinSeconds(song("Jo Tere Sang", "x", "5:12"), playing, 2))
        // A candidate that never said how long it is cannot be checked, and an
        // unverifiable swap is not worth making.
        assertFalse(TrackMatcher.withinSeconds(song("Jo Tere Sang", "x"), playing, 2))
        // Neither is one where nothing is playing to compare against.
        assertFalse(
            TrackMatcher.withinSeconds(
                song("Jo Tere Sang", "x", "5:06"),
                TrackMatcher.Target("Jo Tere Sang", "Jeet Gannguli"),
                2,
            ),
        )
    }

    // ---- Stream URLs a source should not be trusted with --------------------

    /**
     * The August 2026 Tidal fault: the module pasted its own origin into the
     * path of the URL it was building, and the server 404'd every one. Rejected
     * on sight so the resolver walks on to the next source instead of spending
     * a playback attempt discovering it.
     */
    @Test
    fun `rejects a stream URL carrying a second copy of its own origin`() {
        val blob = "eyJhbGciOiJIUzI1NiJ9"
        assertTrue(
            SourceTiers.malformed(
                "https://sp-ad-fa.audio.tidal.com/mediatracks/$blob/" +
                    "https://sp-ad-fa.audio.tidal.com/mediatracks/$blob/0.mp4?token=1756000000~c2ln",
            ),
        )
        // The URL the module meant to send, which must still be played.
        assertFalse(
            SourceTiers.malformed(
                "https://sp-ad-fa.audio.tidal.com/mediatracks/$blob/0.mp4?token=1756000000~c2ln",
            ),
        )
    }

    /**
     * Two schemes in a URL is not the fault — handing a proxy its target is a
     * legitimate thing for a module to do, in the query or in the path, and
     * refusing those would take working catalogues offline.
     */
    @Test
    fun `accepts a URL that passes another URL along to a proxy`() {
        assertFalse(SourceTiers.malformed("https://cdn.example.com/get?url=https://real.host/f.flac"))
        assertFalse(SourceTiers.malformed("https://cdn.example.com/https://real.host/f.flac"))
    }

    /**
     * The Xiaomi report, which failed a step earlier than the doubled URL: the
     * player threw `HttpDataSourceException: Malformed URL` out of OkHttp's
     * parser without making a request. Anything that parser refuses has to be
     * refused here too, or it becomes an unplayable track.
     */
    @Test
    fun `rejects a stream URL the player's own parser would refuse`() {
        assertTrue(SourceTiers.malformed("/mediatracks/blob/0.mp4"))
        assertTrue(SourceTiers.malformed("sp-ad-fa.audio.tidal.com/mediatracks/blob/0.mp4"))
        assertTrue(SourceTiers.malformed("shift://watch?v=rpemDBaFK0c"))
        assertTrue(SourceTiers.malformed(""))
        // A module returning its error text, or nothing, in the URL field.
        assertTrue(SourceTiers.malformed("undefined"))
        assertTrue(SourceTiers.malformed("null"))
    }

    /**
     * A module gets to name a server, not a file on this device. Anything but
     * http(s) is refused, so a module cannot have the player read local storage
     * on its behalf.
     */
    @Test
    fun `refuses to let a module point the player at anything but http`() {
        assertTrue(SourceTiers.malformed("file:///data/data/app.shift.player/files/x.flac"))
        assertTrue(SourceTiers.malformed("content://media/external/audio/media/42"))
        assertTrue(SourceTiers.malformed("ftp://cdn.example.com/f.mp3"))
    }

    @Test
    fun `accepts an origin with no path of its own`() {
        // Nothing duplicated and the parser is happy; whether a server answers
        // it is for the server to say.
        assertFalse(SourceTiers.malformed("https://sp-ad-fa.audio.tidal.com"))
    }

    // ---- Quality tiers -----------------------------------------------------

    /**
     * Every module spells its quality differently, and the spelling is all
     * there is to go on when choosing which catalogue to open a track from.
     */
    @Test
    fun `reads a tier out of whatever a module calls it`() {
        assertEquals("LOSSLESS", SourceTiers.qualityTier("LOSSLESS"))
        assertEquals("LOSSLESS", SourceTiers.qualityTier("FLAC 16-bit / 44.1kHz"))
        assertEquals("LOSSLESS", SourceTiers.qualityTier("hires-96"))
        assertEquals("HIGH", SourceTiers.qualityTier("HIGH"))
        assertEquals("HIGH", SourceTiers.qualityTier("320kbps"))
        assertEquals("LOW", SourceTiers.qualityTier("128kbps"))
        assertEquals("LOW", SourceTiers.qualityTier("LOW"))
        assertNull(SourceTiers.qualityTier(""))
        assertNull(SourceTiers.qualityTier("Deadbeat"))
    }

    /** The codec wins the tie: a bit depth alongside FLAC is still FLAC. */
    @Test
    fun `does not mistake a bit depth for a bitrate tier`() {
        assertEquals("LOSSLESS", SourceTiers.qualityTier("24-bit / 192 kHz"))
        assertEquals("LOSSLESS", SourceTiers.qualityTier("FLAC 128"))
    }

    // ---- Runtime parsing ---------------------------------------------------

    @Test
    fun `reads a runtime off a queue row`() {
        assertEquals(225, TrackMatcher.secondsOf("3:45"))
        assertEquals(3723, TrackMatcher.secondsOf("1:02:03"))
        assertNull(TrackMatcher.secondsOf(null))
        assertNull(TrackMatcher.secondsOf("live"))
        assertNull(TrackMatcher.secondsOf("0:00"))
    }
}
