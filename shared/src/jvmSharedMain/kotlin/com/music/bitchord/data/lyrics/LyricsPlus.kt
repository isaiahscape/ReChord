package com.music.bitchord.data.lyrics

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Syllable-timed lyrics from LyricsPlus, the open backend behind the YouLy+
 * extension. It aggregates Apple Music, QQ Music and Musixmatch, and its v2
 * response is the finest-grained of the providers here — Apple's own syllable
 * splits, not just word boundaries.
 *
 * The catch is hosting: it runs on volunteer mirrors, and at any given moment
 * most of them are down. So all of them are asked at once and the first real
 * answer is taken, and one that turned out to be down is left alone for a while
 * ([RESTS_FOR_MS]) instead of being asked again for every song.
 *
 * It matches on names, and a file's own tags are often more than the name: a
 * track number, who else sings, which remaster. Asked with those it finds
 * nothing, so what it doesn't know under the tag's title it is asked for again
 * under the plain one ([titlesToTry]).
 */
object LyricsPlus {

    /** The servers the project's own extension uses. */
    private val MIRRORS = listOf(
        "https://lyricsplus.binimum.org",
        "https://lyricsplus.prjktla.my.id",
        "https://lyricsplus.prjktla.workers.dev",
    )

    /** How long a mirror that was down is passed over while another one is up. */
    private const val RESTS_FOR_MS = 10 * 60 * 1000L

    /** A server that is only busy gets one more try, this much later. */
    private const val RETRY_MS = 1_200L
    private const val LONGEST_WAIT_MS = 3_000L

    /** When each mirror that was down may be asked again. Never more entries than [MIRRORS]. */
    private val resting = ConcurrentHashMap<String, Long>()

    internal sealed interface Outcome {
        class Found(val lines: List<LyricLine>) : Outcome

        /** The server works and has no lyrics for this. */
        data object Missing : Outcome

        /** The server didn't work; [waitMs] when trying again shortly is worth it. */
        class Failed(val waitMs: Long?) : Outcome
    }

    /** Null when there are none to be had. Throws when no server could be asked, which says nothing about the song. */
    suspend fun lyrics(
        title: String,
        artist: String,
        durationMs: Long,
        album: String? = null,
        isrc: String? = null,
        videoId: String? = null,
    ): List<LyricLine>? {
        val code = isrc?.takeIf { it.isNotBlank() }
        val titles = titlesToTry(title)
        val searches = buildList {
            // With nobody to go by it answers with some other artist's song.
            if (title.isNotBlank() && artist.isKnownArtist()) titles.forEach { add(it to null) }
            if (code != null) add(titles.last() to code)
        }
        var answered = false
        for ((name, recording) in searches) {
            when (val outcome = search(name, artist, durationMs, album, recording, videoId)) {
                is Outcome.Found -> return outcome.lines
                Outcome.Missing -> answered = true
                // The next search would go to the same servers.
                is Outcome.Failed -> break
            }
        }
        if (searches.isNotEmpty() && !answered) throw IOException("No LyricsPlus server answered")
        return null
    }

    private suspend fun search(
        title: String,
        artist: String,
        durationMs: Long,
        album: String?,
        isrc: String?,
        videoId: String?,
    ): Outcome {
        val first = askMirrors(title, artist, durationMs, album, isrc, videoId)
        val wait = (first as? Outcome.Failed)?.waitMs ?: return first
        delay(wait)
        return askMirrors(title, artist, durationMs, album, isrc, videoId)
    }

    private suspend fun askMirrors(
        title: String,
        artist: String,
        durationMs: Long,
        album: String?,
        isrc: String?,
        videoId: String?,
    ): Outcome = coroutineScope {
        val now = System.currentTimeMillis()
        val hosts = MIRRORS.filter { (resting[it] ?: 0L) <= now }.ifEmpty { MIRRORS }
        val pending = hosts.map { host ->
            host to async(Dispatchers.IO) {
                outcomeOf(lyricsAsk(requestUrl(host, title, artist, durationMs, album, isrc, videoId).toString()))
            }
        }.toMutableList()

        // Take the first mirror to answer with something usable rather than
        // the first to answer at all — a mirror that doesn't know this track
        // shouldn't beat one that has it.
        var missing = false
        var wait: Long? = null
        val down = ArrayList<String>()
        try {
            while (pending.isNotEmpty()) {
                val (host, outcome) = select {
                    pending.forEach { (host, job) -> job.onAwait { host to it } }
                }
                pending.removeAll { it.first == host }
                when (outcome) {
                    is Outcome.Found -> {
                        rest(down)
                        return@coroutineScope outcome
                    }
                    Outcome.Missing -> missing = true
                    is Outcome.Failed -> {
                        outcome.waitMs?.let { wait = maxOf(wait ?: 0L, it) } ?: down.add(host)
                    }
                }
            }
        } finally {
            pending.forEach { it.second.cancel() }
        }
        // Only while another one works: with all of them down it may well be us.
        if (missing) rest(down)
        if (missing) Outcome.Missing else Outcome.Failed(wait)
    }

    private fun rest(hosts: List<String>) {
        val until = System.currentTimeMillis() + RESTS_FOR_MS
        hosts.forEach { resting[it] = until }
    }

    /** What a reply means. A dead mirror answers 404 as well, from whatever stands in front of it. */
    internal fun outcomeOf(reply: LyricsReply?): Outcome = when {
        reply == null -> Outcome.Failed(null)
        reply.code in 200..299 -> decode(reply.body)?.takeIf { it.isNotEmpty() }?.let { Outcome.Found(it) }
            ?: if (reply.body.isJsonObject()) Outcome.Missing else Outcome.Failed(null)
        reply.code == 404 && reply.body.isJsonObject("error") -> Outcome.Missing
        reply.code == 429 || reply.code == 503 ->
            Outcome.Failed(((reply.retryAfterSeconds ?: 0L) * 1000).coerceIn(RETRY_MS, LONGEST_WAIT_MS))
        else -> Outcome.Failed(null)
    }

    private fun String.isJsonObject(with: String? = null): Boolean =
        (runCatching { lyricsJson.parseToJsonElement(this) }.getOrNull() as? JsonObject)
            ?.let { with == null || with in it } == true

    /** [title] as it is tagged, then, where that is different, without what isn't the song's name. */
    internal fun titlesToTry(title: String): List<String> {
        val plain = title.forLyricsSearch().replace(TRACK_NUMBER, "").replace(REMASTER, "").trim()
        return listOf(title, plain.ifBlank { title }).distinct()
    }

    /** "05 ", "05. ", "5 - ": a number that can't be the start of a name such as "7 Years" or "99 Problems". */
    private val TRACK_NUMBER = Regex("""^(?:\d{1,3}\s*[.\-_)]\s+|0\d\s+)(?=\S)""")

    /** "- 2011 Remaster", "(Remastered 2011)": the same recording with the same words at the same times. */
    private val REMASTER = Regex(
        """\s*[-–(\[]\s*(?:\d{4}\s*)?(?:digital(?:ly)?\s*)?remaster(?:ed)?(?:\s*\d{4})?(?:\s*version)?\s*[)\]]?\s*$""",
        RegexOption.IGNORE_CASE,
    )

    private fun String.isKnownArtist(): Boolean {
        val name = trim().trim('<', '>', '(', ')', '[', ']').lowercase()
        return name.isNotEmpty() && name != "unknown" && name != "unknown artist"
    }

    internal fun requestUrl(
        host: String, title: String, artist: String, durationMs: Long, album: String?, isrc: String?, videoId: String?,
    ): okhttp3.HttpUrl =
        "$host/v2/lyrics/get".toHttpUrl().newBuilder()
            .addQueryParameter("title", title)
            .addQueryParameter("artist", artist)
            .apply {
                val seconds = durationMs / 1000
                addQueryParameter("duration", (seconds.takeIf { it > 0 } ?: -1L).toString())
                if (!album.isNullOrBlank()) addQueryParameter("album", album)
                // Sent alongside the name rather than instead of it: unlike
                // [BiniLyrics] this backend aggregates several catalogues, and
                // the ones with no ISRC index still need something to match on.
                if (videoId != null && YOUTUBE_ID.matches(videoId)) addQueryParameter("id", videoId)
                if (!isrc.isNullOrBlank()) addQueryParameter("isrc", isrc)
            }
            .build()

    internal fun decode(body: String): List<LyricLine>? {
        val envelope = runCatching { lyricsJson.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: return null
        val synced = envelope["syncedLyrics"].lyricString()
        synced?.let(::parseTimedLyrics)?.let { return it }
        val structured = runCatching { lyricsJson.decodeFromString<Response>(body) }.getOrNull()
        structured?.let(::parse)?.takeIf { it.isNotEmpty() }?.let { return it }
        return envelope["plainLyrics"].lyricString()?.let(::plainLyricLines)
    }

    private fun JsonElement?.lyricString(): String? =
        (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    fun parse(response: Response): List<LyricLine> {
        val sung = response.lyrics.orEmpty().mapNotNull { line ->
            val start = line.time ?: return@mapNotNull null
            val words = mergeSyllables(line.syllabus.orEmpty())
            val built = when {
                words.isNotEmpty() -> LyricLine(
                    timeMs = minOf(start, words.first().startMs),
                    text = words.joinToString(" ") { it.text },
                    words = words,
                )
                // Some sources are only line-synced; still worth showing.
                // The line's duration is the only end it gets, and without it
                // an interlude can't be told from a slowly sung line.
                !line.text.isNullOrBlank() -> LyricLine(
                    timeMs = start,
                    text = line.text.trim(),
                    sungUntilMs = line.duration?.takeIf { it > 0 }?.let { start + it },
                )
                else -> null
            }
            built?.to(line.element)
        }.sortedBy { it.first.timeMs }

        val sides = lineAlignments(sung.map { singerOf(it.second) }, response.agentTypes())
        return sung.mapIndexed { index, (line, element) ->
            // A payload that names no voices at all can still mark a line as the
            // answering side, which is how the older shape of this API said the
            // same thing. Taken only where the walk found nothing, so a song
            // that does name its voices is laid out from those.
            val side = if (sides[index] == LyricAlignment.End || element.saysOpposite()) {
                LyricAlignment.End
            } else {
                LyricAlignment.Start
            }
            line.copy(alignment = side)
        }.withInstrumentalGaps()
    }

    /**
     * Who sang a line. `element` is an object carrying a `singer` on the current
     * shape of the API and a bare array of tags on the older one, so it is read
     * as raw JSON: declared as either concrete type, a payload using the other
     * would fail to decode and take the whole track's lyrics down with it.
     */
    private fun singerOf(element: JsonElement?): String? =
        (element as? JsonObject)?.get("singer")?.let { it as? JsonPrimitive }?.contentOrNull

    /** The older shape: `element` as a list of tags, one of which is the side. */
    private fun cleanContent(primitive: JsonPrimitive): String? =
        if (primitive.isString) primitive.content else null

    private fun JsonElement?.saysOpposite(): Boolean {
        val array = runCatching { this?.jsonArray }.getOrNull() ?: return false
        return array.any { entry ->
            val tag = runCatching { entry.jsonPrimitive }.getOrNull()?.let(::cleanContent)
            tag == "opposite" || tag == "right"
        }
    }

    /**
     * Glues syllables back into words.
     *
     * The API's own spacing is the word boundary — it emits `"e"` then
     * `"nough "`, and the trailing space is the only thing saying those are
     * one word. Splitting on the syllable instead would render "e nough".
     * Each syllable's own timing stays on the word for the sweep to follow.
     */
    private fun mergeSyllables(syllables: List<Syllable>): List<LyricWord> = wordsFromRuns(
        syllables.mapNotNull { syllable ->
            val text = syllable.text ?: return@mapNotNull null
            val time = syllable.time ?: return@mapNotNull null
            TimedRun(time, time + (syllable.duration ?: 0L), text)
        },
        spacingIsExplicit = true,
    )

    @Serializable
    data class Response(
        val type: String? = null,
        val lyrics: List<Line>? = null,
        val metadata: Metadata? = null,
    ) {
        /**
         * The declared voices, keyed the way the lines refer to them — by alias
         * where one is given, which is what a line's `singer` actually holds.
         */
        fun agentTypes(): Map<String, String> = buildMap {
            metadata?.agents?.forEach { (id, agent) ->
                val type = agent.type ?: return@forEach
                put(agent.alias ?: id, type)
            }
        }
    }

    @Serializable
    data class Metadata(
        val agents: Map<String, Agent>? = null,
    )

    @Serializable
    data class Agent(
        val type: String? = null,
        val alias: String? = null,
    )

    @Serializable
    data class Line(
        val time: Long? = null,
        val duration: Long? = null,
        val text: String? = null,
        @SerialName("syllabus") val syllabus: List<Syllable>? = null,
        /** Raw: its shape differs between API versions. See [singerOf]. */
        val element: JsonElement? = null,
    )

    @Serializable
    data class Syllable(
        val time: Long? = null,
        val duration: Long? = null,
        val text: String? = null,
    )
}
