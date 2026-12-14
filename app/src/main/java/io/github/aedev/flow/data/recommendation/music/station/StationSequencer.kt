package io.github.aedev.flow.data.recommendation.music.station

/** A batch taken from the reserve, and what is left behind. */
data class StationBatch(
    val picked: List<StationTrack>,
    val rest: List<StationTrack>,
    val recentArtists: List<String>,
)

/** A refill's batch, the played list to keep, and whether the pool had run dry. */
data class StationRefill(
    val batch: StationBatch,
    val emitted: List<String>,
    val exhausted: Boolean,
)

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

    /**
     * The next batch for a running station. Unplayed songs come first: the reserve, topped up from
     * [pool] when it runs short. When no unplayed song fits the window the pool is exhausted
     * (OMEGA 10.4): a played song may then return once it has left the last
     * [StationParams.WINDOW] songs, never sooner, and unplayed songs still go first whenever the
     * window lets them. The artist cap holds either way. [pool] is read at most once.
     *
     * [offeredKeys] are songs a previous batch already handed to the queue that have not played
     * yet (ULTRA-025): a refill must not offer one twice while it waits, but generation alone
     * never marks it played, so [emitted] still advances only through real plays.
     */
    suspend fun refill(
        reserve: List<StationTrack>,
        emitted: List<String>,
        recentArtists: List<String>,
        limit: Int,
        exemptArtists: Set<String>,
        offeredKeys: Set<String> = emptySet(),
        pool: suspend () -> List<StationTrack>,
    ): StationRefill {
        var cache: List<StationTrack>? = null

        suspend fun ranked(): List<StationTrack> = cache ?: pool().also { cache = it }

        val unavailable = emitted.toHashSet() + offeredKeys
        var held = reserve
        if (held.size < limit) {
            val keys = held.mapTo(HashSet()) { it.songKey() }
            held = held + ranked().filter { it.songKey() !in unavailable && it.songKey() !in keys }
        }
        val batch = takeBatch(held, recentArtists, unavailable, limit, exemptArtists)
        if (batch.picked.isNotEmpty()) {
            // Emitted advances only when a song actually plays (ULTRA-025 B): generation alone
            // must not consume history for picks session admission may drop.
            return StationRefill(
                batch,
                emitted,
                exhausted = false,
            )
        }
        // Each pass may only replay what has left the window, so a small pool takes several passes.
        val picked = ArrayList<StationTrack>()
        var rest = held
        var artists = recentArtists
        var recent = emitted.takeLast(StationParams.WINDOW - 1)
        while (picked.size < limit) {
            // Songs still waiting in the queue (offeredKeys) cannot replay yet either: only
            // played songs that left the window may return.
            val keys = recent.toHashSet() + offeredKeys
            val inRest = rest.mapTo(HashSet()) { it.songKey() }
            val candidates = rest + ranked().filter { it.songKey() !in keys && it.songKey() !in inRest }
            val pass = takeBatch(candidates, artists, keys, limit - picked.size, exemptArtists)
            if (pass.picked.isEmpty()) break
            picked += pass.picked
            rest = pass.rest
            artists = pass.recentArtists
            recent = (recent + pass.picked.map { it.songKey() }).takeLast(StationParams.WINDOW - 1)
        }
        return StationRefill(
            StationBatch(picked, rest, artists),
            emitted,
            exhausted = true,
        )
    }

    /**
     * How many of [tracks] one diversity window could hold: every song by an exempt artist, at most
     * [StationParams.ARTIST_CAP] by any other. Below one full window a station would stall after
     * its first songs, so it does not start.
     */
    fun windowCapacity(
        tracks: List<StationTrack>,
        exemptArtists: Set<String> = emptySet(),
    ): Int =
        tracks
            .distinctBy { it.songKey() }
            .groupingBy { it.artistKey() }
            .eachCount()
            .entries
            .sumOf { (artist, count) -> if (artist in exemptArtists) count else minOf(count, StationParams.ARTIST_CAP) }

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
