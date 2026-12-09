package io.github.aedev.flow.data.recommendation.music.station

import io.github.aedev.flow.data.music.model.musicArtistKey

/** A batch taken from the reserve, and what is left behind. */
data class StationBatch(
    val picked: List<StationTrack>,
    val rest: List<StationTrack>,
    val recentArtists: List<String>,
)

internal fun StationTrack.artistKey(): String = musicArtistKey(artist)

internal fun StationTrack.songKey(): String = stationSongKey(title, artist)

internal object StationSequencer {
    /**
     * Interleaves rings by their shares (smooth weighted round robin), keeping each ring's own
     * order. A ring that runs dry stops taking turns, so its share flows to the rings that still
     * have songs: a station never pads a ring it cannot fill.
     */
    fun <T> interleave(
        byRing: List<List<T>>,
        shares: List<Double>,
    ): List<T> {
        val cursors = IntArray(byRing.size)
        val credit = DoubleArray(byRing.size)
        val total = byRing.sumOf { it.size }
        val out = ArrayList<T>(total)
        while (out.size < total) {
            var best = -1
            for (ring in byRing.indices) {
                if (cursors[ring] >= byRing[ring].size) continue
                credit[ring] += shares.getOrElse(ring) { 0.0 }.coerceAtLeast(MIN_SHARE)
                if (best == -1 || credit[ring] > credit[best]) best = ring
            }
            if (best == -1) break
            credit[best] -= 1.0
            out += byRing[best][cursors[best]++]
        }
        return out
    }

    /**
     * Takes up to [limit] songs from the head of [ordered] (OMEGA 10.4): never more than
     * [StationParams.ARTIST_CAP] by one artist in any [StationParams.WINDOW] in a row, counting the
     * songs the station already played ([recentArtists]), and never a song it already played
     * ([emitted]). Songs passed over stay in the reserve, in order, for a later batch.
     * [exemptArtists] are spared the cap: a "This artist" station is one artist by design.
     */
    fun takeBatch(
        ordered: List<StationTrack>,
        recentArtists: List<String>,
        emitted: Set<String>,
        limit: Int,
        exemptArtists: Set<String> = emptySet(),
    ): StationBatch {
        val window = ArrayDeque(recentArtists.takeLast(StationParams.WINDOW - 1))
        val seen = HashSet(emitted)
        val picked = ArrayList<StationTrack>()
        val rest = ordered.toMutableList()
        while (picked.size < limit) {
            val index =
                rest.indexOfFirst { track ->
                    val key = track.songKey()
                    if (key in seen) return@indexOfFirst false
                    val artist = track.artistKey()
                    artist in exemptArtists || window.count { it == artist } < StationParams.ARTIST_CAP
                }
            if (index < 0) break
            val track = rest.removeAt(index)
            picked += track
            seen += track.songKey()
            window.addLast(track.artistKey())
            while (window.size > StationParams.WINDOW - 1) window.removeFirst()
        }
        // A song the station already played can never be picked again from this reserve.
        rest.removeAll { it.songKey() in seen }
        return StationBatch(picked, rest, (recentArtists + picked.map { it.artistKey() }).takeLast(StationParams.WINDOW - 1))
    }

    /** True when no window of [StationParams.WINDOW] holds more than the cap for one artist. */
    fun holdsWindow(
        artists: List<String>,
        exemptArtists: Set<String> = emptySet(),
    ): Boolean =
        artists.windowed(StationParams.WINDOW, partialWindows = true).all { window ->
            window
                .filterNot { it in exemptArtists }
                .groupingBy { it }
                .eachCount()
                .values
                .all { it <= StationParams.ARTIST_CAP }
        }

    private const val MIN_SHARE = 0.01
}
