package io.github.aedev.flow.data.scrobble.history

/** Song keys for the names an import repeats thousands of times, worked out once per name. */
internal class HistoryKeyCache {
    private val keys = HashMap<Pair<String, String>, String>()

    fun trackKey(
        artist: String,
        title: String,
    ): String = keys.getOrPut(artist to title) { HistoryKeys.trackKey(artist, title) }
}

/** Plays the music engine already counted itself, as it keeps them: a song's latest play times. */
internal class OwnPlays(
    private val byTrackId: Map<String, LongArray>,
    private val byKey: Map<String, LongArray>,
) {
    fun contains(
        listen: ImportedListen,
        key: String,
    ): Boolean = near(listen.videoId?.let(byTrackId::get), listen.atMs) || near(byKey[key], listen.atMs)

    private fun near(
        stamps: LongArray?,
        atMs: Long,
    ): Boolean = stamps != null && stamps.any { kotlin.math.abs(it - atMs) <= HistoryDedupe.OWN_PLAY_WINDOW_MS }

    companion object {
        val NONE = OwnPlays(emptyMap(), emptyMap())
    }
}

/** The plays left to learn, oldest first, and how many were left out. */
internal class DedupedHistory(
    val listens: List<ImportedListen>,
    val keys: List<String>,
    /** Plays listed twice, plays an earlier import already taught, and plays Flow counted itself. */
    val known: Int,
    /** Plays dated before scrobbling existed or in the future: a broken clock, not a listen. */
    val badDates: Int,
)

internal object HistoryDedupe {
    /** Two exports that got the same scrobble agree to the second; a play can't repeat inside a minute and a half. */
    const val DUPLICATE_WINDOW_MS = 90_000L

    // Flow stamps a play when it counts, Last.fm when it started, so the same play can be minutes apart.
    const val OWN_PLAY_WINDOW_MS = 10 * 60_000L

    /** 2002-01-01, before Last.fm kept history. */
    const val EARLIEST_MS = 1_009_843_200_000L

    fun dedupe(
        listens: List<ImportedListen>,
        earlier: ListenFingerprints,
        own: OwnPlays,
        nowMs: Long,
        cache: HistoryKeyCache,
    ): DedupedHistory {
        var known = 0
        var badDates = 0
        val dated = listens.filter { (it.atMs in EARLIEST_MS..nowMs).also { ok -> if (!ok) badDates++ } }.sortedBy { it.atMs }
        val kept = ArrayList<ImportedListen>(dated.size)
        val keys = ArrayList<String>(dated.size)
        val lastAt = HashMap<String, Long>()
        for (listen in dated) {
            val key = cache.trackKey(listen.artist, listen.title)
            val repeated = lastAt[key]?.let { listen.atMs - it < DUPLICATE_WINDOW_MS } == true
            if (repeated || earlier.contains(key, listen.atMs) || own.contains(listen, key)) {
                known++
                continue
            }
            kept += listen
            keys += key
            lastAt[key] = listen.atMs
        }
        return DedupedHistory(kept, keys, known, badDates)
    }
}
