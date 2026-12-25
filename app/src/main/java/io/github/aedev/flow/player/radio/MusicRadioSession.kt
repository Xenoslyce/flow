package io.github.aedev.flow.player.radio

import android.util.Log
import androidx.media3.common.Player
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.ListenEndCause
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.MusicBrainRanker
import io.github.aedev.flow.data.recommendation.music.station.StationEngine
import io.github.aedev.flow.data.recommendation.music.station.StationParams
import io.github.aedev.flow.innertube.models.MusicQueueFilter
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import io.github.aedev.flow.player.MusicRadioPlanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Collections

/**
 * What plays when the queue runs out: one owner for endless radio and stations. Every queue is seeded once, when it is new. The seed
 * decides the main feed: a station the listener started, a station a relaunch restored, Flow's own station for a new queue's autoplay
 * (fork, Milestone 2), or YouTube Music's own mix for the song or playlist. The other sources' own radios ([RadioLanes]: YouTube's up
 * next, the files on the device, SoundCloud, Bandcamp) join it by the shares on the radio dials ([RadioShares]), mixed by [RadioBlend]
 * so a song comes once and its best copy plays. Each song carries why it was picked. Everything fills the same up-next pool, which the
 * queue takes from the head as it runs short, so the queue only ever grows and nothing the listener sees is replaced. Songs the radio
 * already served never come back, matched by song rather than upload. The service hands this its player events; nothing here touches
 * playback except appending to the queue and resuming a queue that ended while songs were on their way.
 */
internal class MusicRadioSession(
    private val scope: CoroutineScope,
    private val feed: YouTubeRadioFeed,
    private val lanes: RadioLanes,
    private val brain: MusicBrainEngine,
    private val stations: StationEngine,
    private val host: Host,
) {
    interface Host {
        /** The player, once the service built it. */
        val player: Player?

        /** The song a queue entry plays, the same across the Song/Video switch. */
        fun listenId(mediaId: String): String

        /** A podcast episode, which no music radio follows. */
        fun isPodcastEpisode(mediaId: String): Boolean = false
    }

    private val manager get() = EnhancedMusicPlayerManager

    private var autoplay = true
    private val runs = RadioRunCoordinator(scope) { active -> manager.setRadioLoading(active) }

    /** The queue as the radio last knew it, to tell a new queue from an edit of this one. */
    private var lastQueueIds: List<String>? = null

    /** Songs this radio already served, so a refill cannot loop them back in. */
    private val served: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())

    /**
     * Queue entries the radio put there itself, so a tune chip can swap its own picks out. A multiset (ULTRA-024): one entry per
     * appended occurrence, so a manual duplicate of the same song is not mistaken for the radio's copy.
     */
    private val addedIds = ArrayList<String>()

    @Volatile private var shares = RadioShares()

    /** Picks the lanes fetched that the pool has not taken yet: a lane is asked again only when its share runs short. */
    private val backlog = HashMap<RadioLane, List<RadioPick>>()

    // Guarded by [backlog]: the lane fetches in flight, and which radio they are for.
    private val laneJobs = HashMap<RadioLane, Job>()

    /** The tune chip the listener picked, which the radio's other sources follow too. */
    @Volatile private var tuning = RadioTune.ALL

    /** The song the radio started from: its songs' reasons name it, and the other lanes refill from it (fork, R.1). */
    @Volatile private var seedTrack: MusicTrack? = null
    private val seedTitle: String get() = seedTrack?.title.orEmpty()

    // A queue that ended while songs were on their way resumes once they land.
    private var resumeWhenAppended = false
    private var endedItemCount = 0

    // ── Stations (OMEGA Part 14): the same pool, fed by the station engine instead of YouTube ──
    private var stationMode = false

    /** The station row's active flag; null until first read, which a relaunch must not mistake for "none". */
    @Volatile private var stationRowActive: Boolean? = null

    /** Fork: songs the listener queued or played again lean the radio toward them. */
    private val leans = RadioLeans(scope, feed, lanes, brain, LeanRadio())

    init {
        scope.launch { stations.active.collect { stationRowActive = it } }
        scope.launch { manager.radioLeans.collect { leans.lean(it) } }
    }

    /** Fork: the listener played the queue's song [mediaId] again; the radio leans toward it. Main thread. */
    fun onReplay(mediaId: String) {
        val track = manager.queue.value.firstOrNull { it.videoId == mediaId } ?: return
        leans.lean(RadioLean(track, RadioLeanKind.REPLAYED))
    }

    /** The endless radio setting. Switching it on mid-song takes effect at once. */
    fun setAutoplay(enabled: Boolean) {
        val was = autoplay.also { autoplay = enabled }
        if (enabled && !was) maybeExtend()
    }

    /** The radio dials; the next refill mixes by them. */
    fun setShares(value: RadioShares) {
        shares = value
    }

    /** A new item is playing. [playlistChanged] is a rebuilt or replaced queue rather than an advance. */
    fun onTransition(
        mediaId: String?,
        playlistChanged: Boolean,
    ) {
        if (mediaId.isNullOrBlank()) return
        // Only a genuinely new queue seeds a fresh radio. Queue taps and skips that had to rebuild
        // also arrive as a playlist change, so what decides is whether the queue's contents changed.
        if (playlistChanged) onQueueContextChanged(mediaId) else maybeExtend()
    }

    /** Songs appended at the end of a queue that had ended arrived: play on. */
    fun onTimelineChanged() {
        val player = host.player ?: return
        if (!resumeWhenAppended) return
        if (player.mediaItemCount <= endedItemCount) return
        resumeWhenAppended = false
        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
        } else {
            // Shuffle can slot the new items before the current position; the appended range starts at the old count.
            player.seekTo(endedItemCount, 0L)
        }
        player.play()
    }

    /** A finished listen: a station counts a skip against the song it played. */
    fun onListenFinished(
        track: MusicTrack,
        playedFraction: Double,
        cause: ListenEndCause = ListenEndCause.SKIP,
    ) {
        // Station-local skip learning honors the same censorship as the music brain (ULTRA-039).
        if (cause == ListenEndCause.CENSORED || cause == ListenEndCause.REPLACED || cause == ListenEndCause.REPEAT_ONE) return
        if (stationMode) {
            stations.recordListenAsync(track, playedFraction)
            // Heard past the skip threshold: the song now counts as emitted (ULTRA-025 B).
            if (playedFraction >= StationParams.SKIP_THRESHOLD) {
                stations.recordPlayedAsync(track)
            }
        }
    }

    /**
     * Decides whether this queue is new (seed the radio) or the same one rebuilt by a skip (extend only). [newQueue] is a swap the
     * player marked as a new queue around the song playing.
     */
    fun onQueueContextChanged(
        playingId: String,
        newQueue: Boolean = false,
    ) {
        // A swapped-in video belongs to its song's queue and seeds the radio as that song.
        val currentId = host.listenId(playingId)
        val queueIds = manager.queue.value.map { host.listenId(it.videoId) }
        val explicitSeedId = manager.pendingRadioSeedId?.let(host::listenId)
        val explicitPlaylistId = manager.pendingRadioPlaylistId
        val stationSeedId = manager.pendingStationSeedId?.let(host::listenId)
        manager.pendingRadioSeedId = null
        manager.pendingRadioPlaylistId = null

        val context =
            MusicRadioPlanner.resolveQueueContext(
                currentId = currentId,
                queueIds = queueIds,
                previousIds = lastQueueIds,
                explicitSeedId = explicitSeedId,
                newQueue = newQueue,
            )
        lastQueueIds = context.knownIds
        if (!context.reseed) {
            maybeExtend()
            return
        }
        // Consumed only by a real new queue: an advance during the station's lookup must not eat it.
        manager.pendingStationSeedId = null
        stationMode = false
        runs.cancel(setOf(RadioRunKind.START, RadioRunKind.REFILL, RadioRunKind.TUNE, RadioRunKind.STATION_CLAIM))
        feed.reset(currentId)
        tuning = RadioTune.ALL
        manager.setRadioFilters(emptyList())
        addedIds.clear()
        served.clear()
        clearBacklog()
        leans.reset()
        manager.currentTrack.value
            ?.takeIf { host.listenId(it.videoId) == currentId }
            ?.let { remember(listOf(it)) }
        resumeWhenAppended = false
        manager.setRadioStationActive(context.explicit)
        if (host.isPodcastEpisode(currentId)) return endStation()
        when {
            context.explicit && stationSeedId == currentId && explicitPlaylistId == null -> {
                claimStation(resumed = false)
            }

            context.explicit -> {
                endStation()
                start(currentId, explicitPlaylistId, own = false)
            }

            // A saved queue loaded around the song playing: never the station's, whatever it holds.
            newQueue -> {
                endStation()
                start(currentId, explicitPlaylistId)
            }

            stationRowActive != false -> {
                // A restored queue may be the station's (a relaunch): ask its row before seeding.
                runs.launch(
                    RadioRunKind.STATION_CLAIM,
                    cancelKinds = setOf(RadioRunKind.START, RadioRunKind.REFILL, RadioRunKind.TUNE, RadioRunKind.STATION_CLAIM),
                    loading = false,
                ) {
                    // Capture the generation this claim belongs to (ULTRA-024): any reseed
                    // bumps it, so a late owns() answer for a replaced queue claims nothing.
                    // Cancellation is never swallowed into a default answer here.
                    val generation = runs.generation()
                    val owns =
                        try {
                            stations.owns(manager.currentTrack.value, manager.queue.value)
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            false
                        }
                    if (runs.generation() != generation) {
                        Log.d(TAG, "station claim superseded; dropping late owns() answer")
                        return@launch
                    }
                    if (owns) {
                        claimStation(resumed = true)
                    } else {
                        endStation()
                        start(currentId, explicitPlaylistId)
                    }
                }
            }

            else -> {
                start(currentId, explicitPlaylistId)
            }
        }
    }

    /**
     * Moves the next few pool songs into the real queue when it runs short, then refills the pool
     * in the background. Main thread: it reads the player.
     */
    fun maybeExtend() {
        if (!autoplay && !manager.radioStationActive.value) return
        val player = host.player ?: return
        // Repeat already makes the queue endless; a podcast episode has no music radio after it.
        if (player.repeatMode != Player.REPEAT_MODE_OFF || player.currentMediaItem?.mediaId?.let(host::isPodcastEpisode) == true) return
        val ended = player.playbackState == Player.STATE_ENDED
        // Shuffle means "shuffle MY queue" while it plays; once the shuffled queue is done the radio carries on.
        if (manager.shuffleEnabled.value && !ended) return
        // At the end every item has played, whatever the timeline says (shuffle).
        val remaining = player.mediaItemCount - player.currentMediaItemIndex - 1
        if (!ended && remaining > MIN_UPCOMING) return

        // By song: the pool may hold the visualizer of a song the queue already plays as its audio upload.
        val batch = MusicRadioPlanner.nextBatch(manager.automixItems.value, manager.queue.value, APPEND_BATCH)
        if (ended && batch.isNotEmpty() && !resumeWhenAppended) {
            resumeWhenAppended = true
            endedItemCount = player.mediaItemCount
        }
        if (append(batch) > 0) Log.d(TAG, "Radio appended ${batch.size} tracks to the queue")
        // A dead-ended queue with nothing to append needs a fetch whatever the pool holds: it may be all repeats.
        if (manager.automixItems.value.size < POOL_LOW_WATER || (ended && batch.isEmpty())) refillPool()
    }

    /**
     * Next on the last radio entry. The player cannot advance by itself there, so the next pool picks go into the queue first and the
     * timeline listener starts the first of them.
     */
    fun next() {
        val player = host.player ?: return
        if (resumeWhenAppended) return
        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
            player.play()
            return
        }
        val batch = MusicRadioPlanner.nextBatch(manager.automixItems.value, manager.queue.value, APPEND_BATCH)
        endedItemCount = player.mediaItemCount
        resumeWhenAppended = true
        if (batch.isEmpty()) {
            maybeExtend()
            return
        }
        append(batch)
        player.play()
    }

    /**
     * Retunes the radio from a tune chip. The songs the radio queued are swapped for the tuned ones, so the change shows in Up Next;
     * everything else in the queue stays. YouTube Music tunes its own songs; the other sources follow the chip's idea ([RadioTune],
     * read from [title]) and are mixed in by the dials, the same on every tap as on the radio's first load.
     */
    fun tune(
        playlistId: String,
        params: String?,
        title: String? = null,
    ) {
        // A late refill must not append pre-tune picks into the tuned pool (ULTRA-041; cancellation alone misses blocking fetches).
        runs.invalidate()
        val before = tuning.also { tuning = RadioTune.of(title) }
        runs.launch(
            RadioRunKind.TUNE,
            Dispatchers.IO,
            cancelKinds = setOf(RadioRunKind.TUNE, RadioRunKind.REFILL),
        ) {
            try {
                val current = manager.currentTrack.value
                val queueIds = manager.queue.value.mapTo(HashSet()) { it.videoId }
                var answered = false
                var filters: List<MusicQueueFilter> = emptyList()
                synchronized(backlog) { backlog.remove(RadioLane.YOUTUBE_MUSIC) }
                val mixed =
                    gather(current, START_BATCH) {
                        val page = feed.tune(playlistId, params, current?.videoId, queueIds, served)
                        answered = page != null
                        filters = page?.filters.orEmpty()
                        youTubeMusic(page?.tracks.orEmpty())
                    }
                if (!answered) return@launch run { if (mixed.generation == runs.generation()) tuning = before } // Up next stays
                val picks = spread(mixed.picks, current)
                manager.setRadioFilters(
                    filters
                        .ifEmpty { manager.radioFilters.value }
                        .map { it.copy(selected = it.playlistId == playlistId) },
                )
                manager.setRadioStationActive(true)
                if (picks.isNotEmpty()) {
                    val reasons = brain.radioReasons(picks, current)
                    remember(picks.map { it.track })
                    withContext(Dispatchers.Main) {
                        manager.updateAutomixItems(picks.map { it.track })
                        manager.addRadioReasons(reasons)
                        applyTunedPool()
                        maybeExtend()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Radio tune failed: ${e.message}")
            }
        }
    }

    /** Takes [batch] from the pool into the queue; how many went in. */
    private fun append(batch: List<MusicTrack>): Int {
        if (batch.isEmpty()) return 0
        batch.forEach { track ->
            manager.addAutomixTrackToQueue(track, radioOwned = true)
            addedIds.add(track.videoId)
        }
        remember(batch)
        // The radio's own growth must not read as a new queue on the next skip.
        lastQueueIds = manager.queue.value.map { host.listenId(it.videoId) }
        return batch.size
    }

    /** The tuned order in front of the listener at once: the radio's unplayed picks leave, a first tuned batch goes in. */
    private fun applyTunedPool() {
        val currentIndex = manager.currentQueueIndex.value
        val remaining = manager.removeQueuedRadioPicks(addedIds, currentIndex)
        addedIds.clear()
        addedIds.addAll(remaining)
        val batch = MusicRadioPlanner.nextBatch(manager.automixItems.value, manager.queue.value, APPEND_BATCH)
        if (append(batch) > 0) Log.d(TAG, "Tune chip queued ${batch.size} tracks")
    }

    /** A radio for [seedId] or [playlistId]'s mix; a song's autoplay tries Flow's own station first unless [own] is off (fork, M2 A1). */
    private fun start(
        seedId: String,
        playlistId: String? = null,
        own: Boolean = true,
    ) {
        runs.launch(
            RadioRunKind.START,
            Dispatchers.IO,
            cancelKinds = setOf(RadioRunKind.START, RadioRunKind.REFILL, RadioRunKind.TUNE),
        ) {
            try {
                val seed = manager.currentTrack.value?.takeIf { host.listenId(it.videoId) == seedId }
                seedTrack = seed
                val opening = if (own && autoplay && playlistId == null && seed != null) stations.ownRadio(seed) else null
                if (opening != null) return@launch withContext(Dispatchers.Main) { claimStation(resumed = false, opening) }
                val gathered =
                    gather(seed, START_BATCH) {
                        val page = feed.start(seedId, playlistId, manager.currentTrack.value, served)
                        if (page == null) Log.d(TAG, "No YouTube Music radio for seed $seedId")
                        manager.setRadioFilters(page?.filters.orEmpty())
                        youTubeMusic(page?.tracks.orEmpty())
                    }
                Log.d(TAG, "Radio seeded from $seedId: ${gathered.picks.size} songs, continuation=${feed.continues}")
                // Ordered once, here: the pool is the up-next list the listener reads, taken from the head.
                publish(
                    spread(gathered.picks, seed),
                    replace = true,
                    artistCap = MusicRadioPlanner.MAX_TRACKS_PER_ARTIST,
                    generation = gathered.generation,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error seeding radio", e)
            }
        }
    }

    /** The next batch into the pool, appended, never replacing it. */
    private fun refillPool() {
        if (runs.isActive(RadioRunKind.REFILL)) return
        runs.launch(RadioRunKind.REFILL, Dispatchers.IO) {
            // Fork (R.3): a refill that leaves an ended queue with nothing new to play asks again, a few times at most.
            repeat(REFILL_TRIES) { if (!topUp() || !withContext(Dispatchers.Main) { deadEnded() }) return@launch }
        }
    }

    // Main thread: the queue played out and the pool holds nothing it hasn't queued.
    private fun deadEnded(): Boolean =
        host.player?.playbackState == Player.STATE_ENDED &&
            MusicRadioPlanner.nextBatch(manager.automixItems.value, manager.queue.value, 1).isEmpty()

    /** One top-up; false when it failed, which a retry wouldn't mend. */
    private suspend fun topUp(): Boolean {
        try {
            val tail = manager.automixItems.value.lastOrNull() ?: manager.queue.value.lastOrNull()
            val station = stationMode
            // Fork (R.1): the other lanes start from the radio's own seed, so a long radio doesn't chain away from it.
            val gathered =
                gather(if (station) tail else seedTrack ?: tail, REFILL_BATCH) { count ->
                    if (station) stationPicks(count) else youTubeMusic(feed.more(tail, served).orEmpty())
                }
            Log.d(TAG, "Radio pool topped up with ${gathered.picks.size} songs (station=$station)")
            // A station's own window already spread its artists.
            publish(
                if (station) gathered.picks else spread(gathered.picks, tail),
                replace = false,
                artistCap = if (station) MusicRadioPlanner.NO_ARTIST_CAP else MusicRadioPlanner.MAX_TRACKS_PER_ARTIST,
                generation = gathered.generation,
            )
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Radio top-up failed: ${e.message}")
            return false
        }
    }

    // One gather's picks with the generation they were mixed under, for the publish recheck.
    private data class GatheredPicks(
        val picks: List<RadioPick>,
        val generation: Long,
    )

    /**
     * One batch for the pool. Each lane on the dials tops up its backlog when it holds less than its share of [batch], the lanes asking
     * in parallel, then [RadioBlend] mixes the backlogs. [primary] is the YouTube Music lane: YouTube's radio or the station. The other
     * lanes start from [seed] and get [LANE_WAIT_MS] past it; a slower one still fills its backlog for the next batch, so a slow site
     * never holds the radio up.
     */
    private suspend fun gather(
        seed: MusicTrack?,
        batch: Int,
        primary: suspend (Int) -> List<RadioPick>,
    ): GatheredPicks {
        val dials = currentShares()
        val generation = synchronized(backlog) { runs.generation() }
        val short = dials.active.filter { lane -> synchronized(backlog) { backlog[lane]?.size ?: 0 } < dials.quota(lane, batch) }
        val others =
            if (seed == null) {
                emptyList()
            } else {
                short.filter { it != RadioLane.YOUTUBE_MUSIC }.map { lane ->
                    fetchLane(lane, seed, dials.quota(lane, batch) + LANE_SLACK, generation)
                }
            }
        val wantsPrimary = RadioLane.YOUTUBE_MUSIC in short
        if (wantsPrimary) stash(RadioLane.YOUTUBE_MUSIC, primary(dials.quota(RadioLane.YOUTUBE_MUSIC, batch)), generation)
        withTimeoutOrNull(LANE_WAIT_MS) { others.joinAll() }
        val tune = tuning
        val taste = if (tune == RadioTune.ALL) RadioTaste() else taste(synchronized(backlog) { backlog.values.flatten() })
        return synchronized(backlog) {
            if (generation != runs.generation()) return GatheredPicks(emptyList(), generation)
            // YouTube Music tuned its own songs already; the other sources follow the same chip here.
            val tuned =
                backlog.mapValues { (lane, picks) -> if (lane == RadioLane.YOUTUBE_MUSIC) picks else RadioTuning.order(tune, picks, taste) }
            val mixed = RadioBlend.mix(tuned, dials, batch, skip = { MusicRadioPlanner.keysOf(it).any(served::contains) })
            Log.d(TAG, "blend ledger: ${mixed.ledger}")
            backlog.clear()
            backlog.putAll(mixed.rest)
            GatheredPicks(mixed.picks, generation)
        }
    }

    /** Starts [lane]'s fetch unless one is already under way; its picks join the backlog whenever they land. */
    private fun fetchLane(
        lane: RadioLane,
        seed: MusicTrack,
        count: Int,
        generation: Long,
    ): Job {
        synchronized(backlog) {
            laneJobs[lane]?.takeIf { it.isActive }?.let { running -> return running }
            val job =
                scope.launch(Dispatchers.IO) {
                    try {
                        val picks = lanes.fetch(lane, seed, feed.youTubeSeedId, count)
                        // Your listening's order is its reasons taking turns; the brain only leaves out what it hides.
                        stash(lane, if (lane == RadioLane.LISTENING) unhidden(picks) else tasteOrder(picks), generation)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Radio lane $lane failed: ${e.message}")
                    }
                }
            laneJobs[lane] = job
            return job
        }
    }

    /** Adds [picks] to [lane]'s backlog, unless the radio they were fetched for is gone. */
    private fun stash(
        lane: RadioLane,
        picks: List<RadioPick>,
        generation: Long,
    ) {
        synchronized(backlog) {
            if (generation == runs.generation() && picks.isNotEmpty()) backlog[lane] = backlog[lane].orEmpty() + picks
        }
    }

    /** A new radio: the old one's backlog and lane fetches go. */
    private fun clearBacklog() =
        synchronized(backlog) {
            runs.invalidate()
            backlog.clear()
            laneJobs.values.forEach { it.cancel() }
            laneJobs.clear()
        }

    /** The dials as they apply now: a station always keeps its lane, and with every dial off YouTube Music plays alone. */
    private fun currentShares(): RadioShares {
        val dials = shares.takeIf { it.active.isNotEmpty() } ?: YOUTUBE_MUSIC_ONLY
        return if (stationMode && dials.youTubeMusic == 0) dials.with(RadioLane.YOUTUBE_MUSIC, 1) else dials
    }

    /** What a tune reads about the listener for [picks]: their plays and the artists they play. */
    private suspend fun taste(picks: List<RadioPick>): RadioTaste =
        RadioTaste(brain.trackSignals(picks.map { it.track }).plays, brain.listenedArtistKeys())

    /** A YouTube Music radio page in Flow's taste order, less fan-edit uploads ([RadioEdits.page]). */
    private suspend fun youTubeMusic(page: List<MusicTrack>): List<RadioPick> =
        tasteOrder(RadioEdits.page(page, seedTitle).map { RadioPick(it, RadioWhy(RadioLane.YOUTUBE_MUSIC, RadioSignal.RADIO, seedTitle)) })

    private suspend fun stationPicks(count: Int): List<RadioPick> = stations.refill(count).map(::stationPick)

    private fun stationPick(track: MusicTrack) = RadioPick(track, RadioWhy(RadioLane.YOUTUBE_MUSIC, RadioSignal.STATION, seedTitle))

    /** A lane's picks in the music brain's order for radio (Flow's taste), the ones it hides left out. */
    private suspend fun tasteOrder(picks: List<RadioPick>): List<RadioPick> {
        if (picks.isEmpty()) return picks
        val byId = picks.associateBy { it.track.videoId }
        return brain.rankTracks(picks.map { it.track }, MusicBrainRanker.SURFACE_RADIO).mapNotNull { byId[it.videoId] }
    }

    /** [picks] in their own order, less the ones the music brain hides from radio. */
    private suspend fun unhidden(picks: List<RadioPick>): List<RadioPick> {
        if (picks.isEmpty()) return picks
        val shown = brain.rankTracks(picks.map { it.track }, MusicBrainRanker.SURFACE_RADIO).mapTo(HashSet()) { it.videoId }
        return picks.filter { it.track.videoId in shown }
    }

    /** The mixed batch spread so no artist bunches up after [after]. */
    private fun spread(
        picks: List<RadioPick>,
        after: MusicTrack?,
    ): List<RadioPick> {
        val byId = picks.associateBy { it.track.videoId }
        return brain.sequenceRadioBatch(picks.map { it.track }, after, MusicRadioPlanner.MAX_POOL_SIZE).mapNotNull { byId[it.videoId] }
    }

    /** Puts [picks] in the pool with their reasons: [replace] starts a new pool, else it grows. */
    private suspend fun publish(
        picks: List<RadioPick>,
        replace: Boolean,
        artistCap: Int,
        generation: Long,
    ) {
        if (picks.isEmpty()) return
        val tracks = picks.map { it.track }
        val reasons = brain.radioReasons(picks, manager.currentTrack.value)
        // On the main thread, where the queue's own edits run: the pool's reason store is not thread-safe.
        withContext(Dispatchers.Main) {
            // Rechecked at the mutation point (ULTRA-041): a tune or reseed that landed meanwhile owns the pool now.
            if (runs.generation() != generation) return@withContext Unit.also { Log.d(TAG, "publish dropped: stale radio generation") }
            if (replace) manager.updateAutomixItems(tracks, artistCap) else manager.appendAutomixItems(tracks, artistCap)
            // Served from here on, so a later refill cannot re-mix them (ULTRA-041); fork: a pick the artist cap turned away was never served.
            manager.automixItems.value
                .mapTo(HashSet()) { it.videoId }
                .let { pooled -> remember(tracks.filter { it.videoId in pooled }) }
            manager.addRadioReasons(reasons)
            maybeExtend() // The queue may already be short, or ended, by the time the songs arrive.
        }
    }

    /**
     * The queue is a station's: no YouTube radio, no tune chips, and the pool fed from the station's reserve. A fresh station replaces
     * the previous radio's pool; a restored one keeps the pool the queue came back with, which the station already handed to that
     * queue.
     */
    private fun claimStation(
        resumed: Boolean,
        opening: List<MusicTrack> = emptyList(),
    ) {
        stationMode = true
        tuning = RadioTune.ALL
        manager.setRadioStationActive(true)
        manager.setRadioFilters(emptyList())
        clearBacklog()
        runs.launch(
            RadioRunKind.START,
            Dispatchers.IO,
            cancelKinds = setOf(RadioRunKind.START, RadioRunKind.REFILL, RadioRunKind.TUNE),
        ) {
            try {
                val seed = manager.currentTrack.value
                seedTrack = seed
                val gathered = gather(seed, StationParams.BATCH) { opening.ifEmpty { null }?.map(::stationPick) ?: stationPicks(it) }
                Log.d(TAG, "Station claimed the queue (resumed=$resumed): ${gathered.picks.size} songs in the pool")
                publish(
                    gathered.picks,
                    replace = !resumed,
                    artistCap = MusicRadioPlanner.NO_ARTIST_CAP,
                    generation = gathered.generation,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Station refill failed: ${e.message}")
            }
        }
    }

    /** Another queue took over: the station stops refilling and its row says so. */
    private fun endStation() {
        stationMode = false
        if (stationRowActive == false) return
        // Capture the row this queue saw NOW, before any coroutine delay: reading the generation
        // inside the launched coroutine could pick up a newer station's claim and stop it (ULTRA-024).
        val expected = stations.cachedGenerationOrNull()
        if (expected == null) {
            Log.w(TAG, "station stop skipped: no cached station row to target")
            return
        }
        scope.launch {
            try {
                stations.stopIfUnchanged(expected)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "station stop failed", e)
            }
        }
    }

    /** Keeps the no-repeat memory bounded, oldest first out. */
    private fun remember(tracks: List<MusicTrack>) {
        if (tracks.isEmpty()) return
        synchronized(served) {
            tracks.forEach { served.addAll(MusicRadioPlanner.keysOf(it)) }
            val iterator = served.iterator()
            repeat(served.size - MusicRadioPlanner.MAX_STATION_HISTORY) {
                if (iterator.hasNext()) {
                    iterator.next()
                    iterator.remove()
                }
            }
        }
    }

    /** Fork: what [RadioLeans] reads and changes of this radio. */
    private inner class LeanRadio : RadioLeans.Radio {
        override fun follows(): Boolean {
            val player = host.player ?: return false
            return (autoplay || manager.radioStationActive.value) &&
                !stationMode &&
                player.repeatMode == Player.REPEAT_MODE_OFF &&
                !manager.shuffleEnabled.value &&
                player.currentMediaItem?.mediaId?.let(host::isPodcastEpisode) != true
        }

        override val shares: RadioShares get() = currentShares()
        override val served: Set<String> get() = this@MusicRadioSession.served
        override val generation: Long get() = runs.generation()

        override suspend fun order(
            lane: RadioLane,
            picks: List<RadioPick>,
        ): List<RadioPick> = if (lane == RadioLane.LISTENING) unhidden(picks) else tasteOrder(picks)

        override fun lead(
            tracks: List<MusicTrack>,
            anchorId: String,
        ) {
            val queue = manager.queue.value
            val ids = queue.map { it.videoId }
            val current = manager.currentQueueIndex.value
            // The radio's waiting picks after the song come out of the queue and go back into the pool behind the new ones.
            val (remaining, detached) =
                manager.detachQueuedRadioPicks(
                    addedIds,
                    afterIndex = maxOf(current, RadioLeaning.anchor(ids, current, anchorId)),
                )
            addedIds.clear()
            addedIds.addAll(remaining)
            manager.leadAutomixItems(tracks + detached.map { it.track }, detached)
            // The radio's own edit must not read as a new queue on the next skip.
            lastQueueIds = manager.queue.value.map { host.listenId(it.videoId) }
            maybeExtend()
        }
    }

    private companion object {
        const val TAG = "MusicRadio"

        // Append to the real queue when this few songs remain, this many at a time; refill the pool under the low water.
        const val MIN_UPCOMING = 3
        const val APPEND_BATCH = 10
        const val POOL_LOW_WATER = 15

        // A new radio's first pool and each refill, across every lane; a lane asks for a few spare.
        const val START_BATCH = 30
        const val REFILL_BATCH = 25
        const val REFILL_TRIES = 3
        const val LANE_SLACK = 4
        const val LANE_WAIT_MS = 1_500L
        val YOUTUBE_MUSIC_ONLY = RadioShares(youTubeMusic = 1, youTubeVideo = 0, files = 0, soundCloud = 0, bandcamp = 0, listening = 0)
    }
}
