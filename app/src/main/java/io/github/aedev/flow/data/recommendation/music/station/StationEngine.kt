package io.github.aedev.flow.data.recommendation.music.station

import android.util.Log
import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.musicArtistKey
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.MusicBrainRanker
import io.github.aedev.flow.data.recommendation.music.primaryArtistKey
import io.github.aedev.flow.player.radio.RadioEdits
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

    /**
     * [found] songs fit one diversity window, fewer than it holds: the station would break its own
     * rules, or stall, in its first minute.
     */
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
            val local = runSuspendCatching { sources.localMusic() }.getOrDefault(emptyList()).filterNot { it.isVideo }
            val liked = runSuspendCatching { sources.liked() }.getOrDefault(emptyList())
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
            val local = runSuspendCatching { sources.localMusic() }.getOrDefault(emptyList()).filterNot { it.isVideo }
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
                val filled = pool.filledDepth(depth)
                val read = pool.seeds.ifEmpty { seeds }
                // A station that could only fill its first step is a "This artist" station, and spaces artists like one.
                val exempt = stationExemptArtists(read, StationDepth.ofHop(filled), ranked)
                val capacity = StationSequencer.windowCapacity(ranked, exempt)
                if (capacity < StationParams.MIN_VIABLE_POOL) {
                    Log.d(TAG, "Station too small: ${ranked.size} songs, $capacity fit one window, gaps=${pool.gaps}")
                    return@withLock StationStart.TooSmall(capacity, pool.gaps)
                }
                val leadKey = lead?.let { StationTrack.of(it, 0).songKey() }
                val reserve = ranked.filterNot { it.songKey() == leadKey }
                val leadArtist = listOfNotNull(lead?.let { StationTrack.of(it, 0).artistKey() })
                val first = StationSequencer.takeBatch(reserve, leadArtist, setOfNotNull(leadKey), FIRST_BATCH, exempt)
                val now = System.currentTimeMillis()
                store.update {
                    StationState(
                        seeds = read,
                        depth = depth.hop,
                        weights = weights,
                        filledDepth = filled,
                        pending = first.rest.take(StationParams.MAX_PENDING),
                        offered =
                            (listOfNotNull(lead?.let { StationTrack.of(it, 0) }) + first.picked)
                                .distinctBy { it.songKey() }
                                .take(StationParams.MAX_PENDING),
                        emitted = emptyList(),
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
         * again only once the reserve runs short, or once nothing unplayed fits the window; then
         * the pool is exhausted and a played song may come back once it has left the window.
         */
        suspend fun refill(limit: Int = StationParams.BATCH): List<MusicTrack> =
            mutex.withLock {
                val state = store.current()
                if (!state.active || !state.hasStation) return@withLock emptyList()
                val depth = StationDepth.ofHop(state.depth)
                var filled = state.filledDepth
                val exempt = stationExemptArtists(state.seeds, StationDepth.ofHop(filled), state.pending)
                val next =
                    StationSequencer.refill(
                        visibleReserve(state.pending),
                        state.emitted,
                        state.recentArtists,
                        limit,
                        exempt,
                        offeredKeys = state.offered.mapTo(HashSet()) { it.songKey() },
                    ) {
                        val pool = builder.gather(state.seeds, depth)
                        filled = maxOf(filled, pool.filledDepth(depth))
                        rank(pool, depth, state.weights)
                    }
                if (next.exhausted) {
                    Log.d(
                        TAG,
                        "Station pool exhausted; songs return once they leave the ${StationParams.WINDOW} song window",
                    )
                }
                val batch = next.batch
                store.update {
                    it.copy(
                        filledDepth = filled,
                        pending = batch.rest.take(StationParams.MAX_PENDING),
                        // This batch is offered, not played (ULTRA-025): it joins the waiting
                        // songs and leaves for emitted only when the listener hears it.
                        offered =
                            (it.offered + batch.picked)
                                .distinctBy { pending -> pending.songKey() }
                                .takeLast(StationParams.MAX_PENDING),
                        emitted = next.emitted,
                        recentArtists = batch.recentArtists,
                        updatedAt = System.currentTimeMillis(),
                    )
                }
                batch.picked.map { it.toMusicTrack() }
            }

        /**
         * The saved reserve without device files the library no longer shows: a folder hidden, a
         * file deleted or under the length limit since the reserve was saved (ULTRA-022). Kept as
         * saved when it holds no device file, or the device list reads empty (not loaded yet).
         */
        private suspend fun visibleReserve(reserve: List<StationTrack>): List<StationTrack> {
            // Fork: fan edits ("with intro", "fixed", mashups) stay out of stations as they do out of radio; sped up stays.
            val pending = reserve.filterNot { RadioEdits.isEdit(it.title, seedTitle = "") }
            if (pending.none { LocalMediaIds.isLocal(it.videoId) }) return pending
            val shown = runSuspendCatching { sources.localMusic() }.getOrNull()?.mapTo(HashSet()) { it.mediaId }
            if (shown.isNullOrEmpty()) return pending
            return pending.filter { !LocalMediaIds.isLocal(it.videoId) || it.videoId in shown }
        }

        /** Whether the stored row says a station is running, for the service to know whether one may own a restored queue. */
        val active: Flow<Boolean> get() = store.active

        /**
         * Whether the queue playing [current] is the running station's, so it stays the station's
         * after a relaunch: the song is one the station played or handed to this queue, and so
         * is most of the queue. A station song tapped from history inside another queue does not
         * claim that queue.
         */
        suspend fun owns(
            current: MusicTrack?,
            queue: List<MusicTrack>,
        ): Boolean {
            current ?: return false
            val state = store.current()
            if (!state.active) return false
            if (!state.ownsKey(current)) return false
            val songs = queue.ifEmpty { listOf(current) }
            return songs.count { state.ownsKey(it) } * 2 >= songs.size
        }

        /**
         * Whether [track] belongs to this station's session: already played (emitted) or handed
         * to the queue and still waiting (offered). Generation alone no longer marks songs
         * emitted (ULTRA-025 B), so ownership must read both lists; the reserve does not count,
         * as the station never handed those songs to this queue.
         */
        private fun StationState.ownsKey(track: MusicTrack): Boolean {
            val keys = track.stationSongKeys()
            return keys.any { it in emitted } || offered.any { it.songKey() in keys }
        }

        /** The listener moved on to something else: the row stays, the station stops refilling. */
        suspend fun stop() {
            mutex.withLock { store.update { if (it.active) it.copy(active = false, updatedAt = System.currentTimeMillis()) else it } }
        }

        /** The stored row's last-write stamp; a claim token for targeted stops (ULTRA-024). */
        suspend fun generation(): Long = store.current().updatedAt

        /** The last known row stamp without suspension, for capturing before a delayed stop is queued. */
        fun cachedGenerationOrNull(): Long? = store.cachedUpdatedAtOrNull()

        /**
         * Stops the station only if its row is still the one the caller saw: a delayed stop from
         * a replaced queue must not deactivate a fresh claim that landed in between.
         */
        suspend fun stopIfUnchanged(expectedUpdatedAt: Long) {
            mutex.withLock {
                store.update {
                    if (it.active && it.updatedAt == expectedUpdatedAt) {
                        it.copy(active = false, updatedAt = System.currentTimeMillis())
                    } else {
                        it
                    }
                }
            }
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
                if (!state.active || !state.ownsKey(track)) return@withLock false
                store.ban(key, track.videoId) {
                    it.copy(
                        pending = it.pending.filterNot { pending -> pending.songKey() == key },
                        offered = it.offered.filterNot { offered -> offered.songKey() == key },
                    )
                }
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
                mutex.withLock {
                    if (isStationSong(track)) store.record(track.stationSongKey(), track.videoId, skip = 1)
                }
            }
        }

        /**
         * A station song the listener actually heard past the skip threshold: it leaves the
         * offered waiting list and counts as emitted, so the sequencer will not offer it again
         * this session (ULTRA-025 B). A song the station never offered consumes no history.
         */
        fun recordPlayedAsync(track: MusicTrack) {
            scope.launch {
                mutex.withLock {
                    val state = store.current()
                    if (!state.active) return@withLock
                    val keys = track.stationSongKeys()
                    val played = keys.any { it in state.emitted }
                    val stillOffered = state.offered.filterNot { it.songKey() in keys }
                    if (!played && stillOffered.size == state.offered.size) return@withLock
                    store.update {
                        it.copy(
                            // Move-to-tail: emitted stays the played songs in last-play order,
                            // so the exhausted replay window reads the true recent songs.
                            emitted =
                                (it.emitted.filterNot { key -> key in keys } + track.stationSongKey())
                                    .takeLast(StationParams.MAX_EMITTED),
                            offered = stillOffered,
                            updatedAt = System.currentTimeMillis(),
                        )
                    }
                }
            }
        }

        /** A like or unlike of [track] while the running station played it. */
        suspend fun recordLike(
            track: MusicTrack,
            liked: Boolean,
        ) {
            mutex.withLock {
                if (isStationSong(track)) store.record(track.stationSongKey(), track.videoId, like = if (liked) 1 else -1)
            }
        }

        private suspend fun isStationSong(track: MusicTrack): Boolean {
            val state = store.current()
            return state.active && state.ownsKey(track)
        }

        private suspend fun rank(
            pool: StationPool,
            depth: StationDepth,
            weights: StationWeights,
        ): List<StationTrack> {
            val candidates = StationScoring.merge(pool.sightings, pool.facts, pool.localOnly)
            if (candidates.isEmpty()) return emptyList()
            val banned = store.bannedKeys()
            val feedback = store.feedback(candidates.flatMap { it.track.stationSongKeys() })
            val tracks = candidates.map { it.track }
            val brainOrder = runSuspendCatching { brain.rankTracks(tracks, MusicBrainRanker.SURFACE_RADIO).map { it.videoId } }.getOrNull()
            val read = runSuspendCatching { brain.trackSignals(tracks) }.getOrNull()
            val likedIds = runSuspendCatching { sources.liked().mapTo(HashSet()) { it.videoId } }.getOrDefault(emptySet())
            val artistSkips = HashMap<String, Int>()
            if (read != null) {
                for (track in tracks) {
                    read.artistSkips[track.primaryArtistKey()]?.let { artistSkips[track.stationArtistKey()] = it }
                }
            }
            val (stationSkips, stationLikes) = stationFeedback(candidates, feedback)
            val alike = runSuspendCatching { sources.soundAlike(pool.seedTracks.firstOrNull()) }.getOrNull()
            val signals =
                StationSignals(
                    plays = read?.plays.orEmpty(),
                    lastPlayedAt = read?.lastPlayedAt.orEmpty(),
                    artistSkips = artistSkips,
                    restedTracks = read?.restedTracks.orEmpty(),
                    likedTracks = likedIds,
                    hiddenArtists = brain.hiddenArtists.value,
                    bannedSongs = bannedStationSongs(candidates, banned),
                    stationSkips = stationSkips,
                    stationLikes = stationLikes,
                    soundAlike = alike?.let { score -> tracks.associate { it.videoId to score(it) }.filterValues { it > 0.0 } }.orEmpty(),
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
    tracks: Collection<StationTrack> = emptyList(),
): Set<String> {
    if (depth != StationDepth.THIS_ARTIST) return emptySet()
    val names =
        seeds
            .filter { it.kind == StationSeedKind.TRACK || it.kind == StationSeedKind.ARTIST || it.kind == StationSeedKind.ALBUM }
            .map { seed -> seed.artist.ifBlank { if (seed.kind == StationSeedKind.ARTIST) seed.name else "" } }
            .filter { it.isNotBlank() }
    val keys = names.mapTo(HashSet()) { musicArtistKey(it) }
    // Fork: a song the artist shares ("X, Y", "X & Y", "X feat. Y") is still theirs, so it isn't held to two either.
    val credits = names.map(SongIdentity::credit)
    tracks
        .filter { track -> SongIdentity.credit(track.artist).let { credit -> credits.any { SongIdentity.sameArtist(it, credit) } } }
        .mapTo(keys) { it.artistKey() }
    return keys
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
