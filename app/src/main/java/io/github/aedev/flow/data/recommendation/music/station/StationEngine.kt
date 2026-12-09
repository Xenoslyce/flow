package io.github.aedev.flow.data.recommendation.music.station

import android.util.Log
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.musicArtistKey
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.MusicBrainRanker
import io.github.aedev.flow.data.recommendation.music.primaryArtistKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** What the sheet can promise before a station starts: each step, and why one cannot be filled. */
data class StationReach(
    val gaps: Map<Int, StationGap> = emptyMap(),
) {
    fun reaches(depth: StationDepth): Boolean = depth.hop !in gaps

    /** The deepest step at or under [depth] that can be filled; where a station asked for [depth] stops. */
    fun stopsAt(depth: StationDepth): StationDepth = StationDepth.ofHop((0..depth.hop).last { it !in gaps || it == 0 })
}

sealed interface StationStart {
    data class Started(
        val queue: List<MusicTrack>,
        val depth: StationDepth,
        val filledDepth: StationDepth,
        val gaps: Map<Int, StationGap>,
        val poolSize: Int,
    ) : StationStart

    /** Fewer songs than one diversity window: the station would break its own rules in its first minute. */
    data class TooSmall(
        val found: Int,
        val gaps: Map<Int, StationGap>,
    ) : StationStart
}

/**
 * Stations without an account (OMEGA Part 14). This wraps the music brain rather than standing
 * beside it: the brain ranks the pool on its radio surface and drops what it refuses (blocked
 * artists, songs hidden by the AI filter), and its plays, skips and rests feed the score. What the
 * station adds is where candidates come from (graph hops from the seed), its own signals (co-listen,
 * same artist, album, channel and genre), the diversity window and a row that survives a relaunch.
 *
 * Playback is untouched: a station hands its first batch to the existing play path and later
 * batches to the radio pool the service already drains.
 */
@Singleton
class StationEngine
    @Inject
    constructor(
        private val brain: MusicBrainEngine,
        private val store: StationStore,
        private val sources: AppStationSources,
    ) {
        private val mutex = Mutex()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val builder by lazy { StationPoolBuilder(sources) }

        /** What each depth can reach for [seeds], read from disk and the connection only. */
        suspend fun reach(seeds: List<StationSeed>): StationReach {
            val local = runCatching { sources.localMusic() }.getOrDefault(emptyList()).filterNot { it.isVideo }
            val liked = runCatching { sources.liked() }.getOrDefault(emptyList())
            val online = sources.online()
            val plan = builder.plan(seeds, local, liked, online = false)
            return StationReach(reachGaps(plan, online, storedGraph = sources.hasStoredGraph(plan.anchors, plan.channelIds)))
        }

        /**
         * The genre a song's station can start from: the file's own tag, else the tag the library
         * files most of the artist's songs under. Null when the library knows none, so the sheet
         * offers no genre seed.
         */
        suspend fun genreFor(track: MusicTrack): String? {
            val local = runCatching { sources.localMusic() }.getOrDefault(emptyList()).filterNot { it.isVideo }
            val own = local.firstOrNull { it.mediaId == track.videoId }?.genre
            if (own != null && genreKeys(own).isNotEmpty()) return own
            val artist = track.stationArtistKey()
            return local
                .asSequence()
                .filter { item -> listOf(item.artist, item.albumArtist).any { it.isNotBlank() && musicArtistKey(it) == artist } }
                .map { it.genre }
                .filter { genreKeys(it).isNotEmpty() }
                .groupingBy { it }
                .eachCount()
                .maxByOrNull { it.value }
                ?.key
        }

        suspend fun start(
            seeds: List<StationSeed>,
            depth: StationDepth,
            lead: MusicTrack?,
        ): StationStart =
            mutex.withLock {
                val weights = StationWeights()
                val pool = builder.gather(seeds, depth)
                val ranked = rank(pool, depth, weights)
                if (ranked.size < StationParams.MIN_VIABLE_POOL) {
                    Log.d(TAG, "Station too small: ${ranked.size} songs, gaps=${pool.gaps}")
                    return@withLock StationStart.TooSmall(ranked.size, pool.gaps)
                }
                val leadKey = lead?.let { StationTrack.of(it, 0).songKey() }
                val reserve = ranked.filterNot { it.songKey() == leadKey }
                val exempt = stationExemptArtists(pool.seeds.ifEmpty { seeds }, depth)
                val leadArtist = listOfNotNull(lead?.let { StationTrack.of(it, 0).artistKey() })
                val first = StationSequencer.takeBatch(reserve, leadArtist, setOfNotNull(leadKey), FIRST_BATCH, exempt)
                val now = System.currentTimeMillis()
                val filled = pool.filledDepth(depth)
                store.update {
                    StationState(
                        seeds = pool.seeds.ifEmpty { seeds },
                        depth = depth.hop,
                        weights = weights,
                        filledDepth = filled,
                        pending = first.rest.take(StationParams.MAX_PENDING),
                        emitted = (listOfNotNull(leadKey) + first.picked.map { it.songKey() }).takeLast(StationParams.MAX_EMITTED),
                        recentArtists = first.recentArtists,
                        active = true,
                        startedAt = now,
                        updatedAt = now,
                    )
                }
                Log.d(
                    TAG,
                    "Station started at depth ${depth.hop} (filled $filled): pool=${ranked.size} rings=${pool.ringCounts} gaps=${pool.gaps}",
                )
                StationStart.Started(
                    queue = listOfNotNull(lead) + first.picked.map { it.toMusicTrack() },
                    depth = depth,
                    filledDepth = StationDepth.ofHop(filled),
                    gaps = pool.gaps,
                    poolSize = ranked.size,
                )
            }

        /**
         * The next [limit] songs of the running station, from its reserve. The pool is gathered
         * again only once the reserve runs short, and only for songs it has not played; when even
         * that finds nothing new, the pool is exhausted and older songs may come back.
         */
        suspend fun refill(limit: Int = StationParams.BATCH): List<MusicTrack> =
            mutex.withLock {
                val state = store.current()
                if (!state.active || !state.hasStation) return@withLock emptyList()
                val depth = StationDepth.ofHop(state.depth)
                var reserve = state.pending
                var emitted = state.emitted
                if (reserve.size < limit) {
                    val pool = builder.gather(state.seeds, depth)
                    val played = emitted.toHashSet()
                    val ranked = rank(pool, depth, state.weights)
                    val fresh = ranked.filterNot { it.songKey() in played }
                    val held = reserve.mapTo(HashSet()) { it.songKey() }
                    reserve = reserve + fresh.filterNot { it.songKey() in held }
                    if (reserve.isEmpty() && fresh.isEmpty()) {
                        // Exhausted: everything reachable has played. Keep only the last window out.
                        emitted = emitted.takeLast(StationParams.WINDOW)
                        val recent = emitted.toHashSet()
                        reserve = ranked.filterNot { it.songKey() in recent }
                        Log.d(TAG, "Station pool exhausted; repeats allowed outside the last ${StationParams.WINDOW}")
                    }
                }
                val exempt = stationExemptArtists(state.seeds, depth)
                val batch = StationSequencer.takeBatch(reserve, state.recentArtists, emitted.toHashSet(), limit, exempt)
                store.update {
                    it.copy(
                        pending = batch.rest.take(StationParams.MAX_PENDING),
                        emitted = (emitted + batch.picked.map { track -> track.songKey() }).takeLast(StationParams.MAX_EMITTED),
                        recentArtists = batch.recentArtists,
                        updatedAt = System.currentTimeMillis(),
                    )
                }
                batch.picked.map { it.toMusicTrack() }
            }

        /** The persisted row, for the service to know whether a station may own a restored queue. */
        val state: Flow<StationState> get() = store.state

        /**
         * Whether the queue playing [current] is the running station's, so it stays the station's
         * after a relaunch: the song is one the station emitted and so is most of the queue. A
         * station song tapped from history inside another queue does not claim that queue.
         */
        suspend fun owns(
            current: MusicTrack?,
            queue: List<MusicTrack>,
        ): Boolean {
            current ?: return false
            val state = store.current()
            if (!state.active) return false
            val emitted = state.emitted.toHashSet()
            if (current.stationSongKey() !in emitted) return false
            val songs = queue.ifEmpty { listOf(current) }
            return songs.count { it.stationSongKey() in emitted } * 2 >= songs.size
        }

        /** The listener moved on to something else: the row stays, the station stops refilling. */
        suspend fun stop() {
            mutex.withLock { store.update { if (it.active) it.copy(active = false, updatedAt = System.currentTimeMillis()) else it } }
        }

        /**
         * "Not interested" on a song the running station played bans it from every station for good
         * (OMEGA 10.5). Elsewhere the same tap keeps its month-long rest, which the score already
         * reads as a skip. True when the song was banned.
         */
        suspend fun banIfStationSong(track: MusicTrack): Boolean {
            val key = track.stationSongKey()
            return mutex.withLock {
                val state = store.current()
                if (!state.active || key !in state.emitted) return@withLock false
                store.record(key, track.videoId, ban = true)
                store.update { it.copy(pending = it.pending.filterNot { pending -> pending.songKey() == key }) }
                true
            }
        }

        /**
         * A finished listen of [track]: one the running station played and the listener left under
         * [StationParams.SKIP_THRESHOLD] counts against it in the station's feedback. Runs on the
         * engine's own scope, since the service may be shutting down when its last listen lands.
         */
        fun recordListenAsync(
            track: MusicTrack,
            playedFraction: Double,
        ) {
            if (playedFraction >= StationParams.SKIP_THRESHOLD) return
            scope.launch {
                val key = track.stationSongKey()
                if (isStationSong(key)) store.record(key, track.videoId, skip = 1)
            }
        }

        /** A like or unlike of [track] while the running station played it. */
        suspend fun recordLike(
            track: MusicTrack,
            liked: Boolean,
        ) {
            val key = track.stationSongKey()
            if (isStationSong(key)) store.record(key, track.videoId, like = if (liked) 1 else -1)
        }

        private suspend fun isStationSong(key: String): Boolean {
            val state = store.current()
            return state.active && key in state.emitted
        }

        private suspend fun rank(
            pool: StationPool,
            depth: StationDepth,
            weights: StationWeights,
        ): List<StationTrack> {
            val candidates = StationScoring.merge(pool.sightings, pool.facts, pool.localOnly)
            if (candidates.isEmpty()) return emptyList()
            val banned = store.bannedKeys()
            val feedback = store.feedback(candidates.map { it.key })
            val tracks = candidates.map { it.track }
            val brainOrder = runCatching { brain.rankTracks(tracks, MusicBrainRanker.SURFACE_RADIO).map { it.videoId } }.getOrNull()
            val read = runCatching { brain.trackSignals(tracks) }.getOrNull()
            val likedIds = runCatching { sources.liked().mapTo(HashSet()) { it.videoId } }.getOrDefault(emptySet())
            val artistSkips = HashMap<String, Int>()
            if (read != null) {
                for (track in tracks) {
                    read.artistSkips[track.primaryArtistKey()]?.let { artistSkips[track.stationArtistKey()] = it }
                }
            }
            val signals =
                StationSignals(
                    plays = read?.plays.orEmpty(),
                    lastPlayedAt = read?.lastPlayedAt.orEmpty(),
                    artistSkips = artistSkips,
                    restedTracks = read?.restedTracks.orEmpty(),
                    likedTracks = likedIds,
                    hiddenArtists = brain.hiddenArtists.value,
                    bannedSongs = banned,
                    stationSkips = feedback.mapValues { it.value.skips }.filterValues { it > 0 },
                    stationLikes = feedback.filterValues { it.likes > 0 }.keys,
                )
            return StationScoring
                .rank(candidates, pool.facts, signals, weights, depth, brainOrder, System.currentTimeMillis())
                .map { StationTrack.of(it.track, it.ring) }
        }

        private companion object {
            const val TAG = "StationEngine"
            const val FIRST_BATCH = StationParams.WINDOW
        }
    }

/**
 * The artists a station may play back to back. Only a "This artist" station named after one
 * artist (a song, an artist or an album seed) is one artist by design; a genre or liked cluster
 * spans several, so the diversity window still holds for it. Start and refill read the same seeds,
 * so a batch after a relaunch spaces artists exactly as the first one did.
 */
internal fun stationExemptArtists(
    seeds: List<StationSeed>,
    depth: StationDepth,
): Set<String> {
    if (depth != StationDepth.THIS_ARTIST) return emptySet()
    return seeds
        .filter { it.kind == StationSeedKind.TRACK || it.kind == StationSeedKind.ARTIST || it.kind == StationSeedKind.ALBUM }
        .map { seed -> seed.artist.ifBlank { if (seed.kind == StationSeedKind.ARTIST) seed.name else "" } }
        .filter { it.isNotBlank() }
        .mapTo(HashSet()) { musicArtistKey(it) }
}

/**
 * Which steps a plan cannot fill (OMEGA 10.8), before anything is fetched: a local-only seed has no
 * related graph, nothing past the seed's own songs is reachable offline unless the graph was stored,
 * and Explore needs a genre tag.
 */
internal fun reachGaps(
    plan: StationPlan,
    online: Boolean,
    storedGraph: Boolean,
): Map<Int, StationGap> {
    val gaps = HashMap<Int, StationGap>()
    when {
        plan.localOnly -> {
            gaps[1] = StationGap.NO_VIDEO_ID
            gaps[2] = StationGap.NO_VIDEO_ID
        }

        !online && !storedGraph -> {
            gaps[1] = StationGap.OFFLINE
            gaps[2] = StationGap.OFFLINE
        }
    }
    if (plan.facts.genres.isEmpty()) gaps[3] = StationGap.NO_GENRE
    return gaps
}
