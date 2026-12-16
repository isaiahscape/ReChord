package com.music.bitchord.data.listentogether

import com.music.bitchord.data.model.Song

/**
 * Says whether a song on this device and a track in the party are the same one.
 *
 * Every comparison between the two goes through here. Their ids are never equal
 * by themselves (see [PartyTrackKeys]), and a comparison made on the raw ids
 * would reload the playing track or republish the queue for ever.
 *
 * Also holds what each party track was resolved to, what could not be found and
 * what would not play. Bounded, and emptied on leaving the party.
 */
internal class PartyTrackMap(
    private val encode: (Song) -> String,
    private val nowMs: () -> Long,
) {
    private val resolved = lru<String, Song>()
    private val encoded = lru<String, String>()
    private val missingUntil = lru<String, Long>()

    /** Local ids that would not play for a party track, and when they may be tried again. */
    private val rejected = lru<String, Map<String, Long>>()

    /** Moves on when the party is left, so an answer still on its way is dropped. */
    @get:Synchronized
    var generation = 0
        private set

    @Synchronized
    fun resolvedSong(wireId: String): Song? = resolved[wireId]

    /**
     * Records that [song] is what this device plays for [wireId]. A stand-in is
     * not an answer; a download that shares its id, from an older version, is.
     */
    @Synchronized
    fun remember(wireId: String, song: Song, forGeneration: Int = generation) {
        if (forGeneration != generation || isStandIn(song.videoId, wireId) && song.localUri == null) return
        resolved[wireId] = song
        missingUntil.remove(wireId)
    }

    @Synchronized
    fun markMissing(wireId: String, forGeneration: Int = generation) {
        if (forGeneration == generation) missingUntil[wireId] = nowMs() + RETRY_AFTER_MS
    }

    @Synchronized
    fun isMissing(wireId: String): Boolean = (missingUntil[wireId] ?: return false) > nowMs()

    /** [localId] would not play for [wireId], so the next lookup passes it over for a while. */
    @Synchronized
    fun reject(wireId: String, localId: String) {
        resolved.remove(wireId)
        val now = nowMs()
        rejected[wireId] = rejected[wireId].orEmpty().filterValues { it > now } + (localId to now + RETRY_AFTER_MS)
    }

    @Synchronized
    fun rejectedFor(wireId: String): Set<String> =
        rejected[wireId].orEmpty().filterValues { it > nowMs() }.keys

    /** Whether the item [mediaId], described by [song] when it has to be, is the party's [wireId]. */
    @Synchronized
    fun isSame(mediaId: String, wireId: String, song: () -> Song): Boolean =
        isStandIn(mediaId, wireId) || resolved[wireId]?.videoId == mediaId || encodedId(mediaId, song) == wireId

    /**
     * The party's name for the item [mediaId].
     *
     * [candidates] are the ids the party already uses, most likely first. One
     * of those is kept when it is the same song, so a track somebody else
     * queued is never renamed by passing through this device.
     */
    @Synchronized
    fun wireIdOf(mediaId: String, candidates: Iterable<String>, song: () -> Song): String {
        candidates.firstOrNull { isStandIn(mediaId, it) || resolved[it]?.videoId == mediaId }?.let { return it }
        if (PartyTrackKeys.decode(mediaId) != null) return mediaId
        return encodedId(mediaId, song)
    }

    /**
     * [wireIdOf] for a whole running order. An item is first compared with the
     * party's track in the same place, so one copy standing in for two party
     * tracks keeps both names.
     */
    @Synchronized
    fun wireIds(items: List<Item>, party: List<String>): List<String> = items.mapIndexed { index, item ->
        party.getOrNull(index)?.takeIf { isSame(item.mediaId, it, item.song) }
            ?: wireIdOf(item.mediaId, party, item.song)
    }

    /** A queue item: its id, and its details for when the id alone does not settle it. */
    class Item(val mediaId: String, val song: () -> Song)

    private fun isStandIn(mediaId: String, wireId: String) = mediaId == PartyTrackKeys.standInId(wireId)

    /** Whether [mediaId] only names the party's [wireId] and has nothing to play. */
    @Synchronized
    fun isUnresolved(mediaId: String, wireId: String): Boolean =
        isStandIn(mediaId, wireId) && resolved[wireId]?.videoId != mediaId

    /** Kept per id, so a length that arrives later does not rename a track already in the party. */
    private fun encodedId(mediaId: String, song: () -> Song): String =
        encoded.getOrPut(mediaId) { encode(song()) }

    @Synchronized
    fun clear() {
        generation++
        resolved.clear()
        encoded.clear()
        missingUntil.clear()
        rejected.clear()
    }

    private fun <K, V> lru(): LinkedHashMap<K, V> = object : LinkedHashMap<K, V>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > MAX_ENTRIES
    }

    companion object {
        /** Several times a full party queue with its history. */
        const val MAX_ENTRIES = 512

        /** An add-on that failed looks the same as one without the track, so "not found" expires. */
        const val RETRY_AFTER_MS = 120_000L
    }
}
