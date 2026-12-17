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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Collections

/**
 * What plays when the queue runs out: one owner for endless radio and stations.
 *
 * Every queue is seeded once, when it is new. The seed decides the main feed: a station the
 * listener started, a station a relaunch restored, or YouTube Music's own mix for the song or
 * playlist. The other sources' own radios ([RadioLanes]: YouTube's up next, the files on the
 * device, SoundCloud, Bandcamp) join it by the shares on the radio dials ([RadioShares]), mixed
 * by [RadioBlend] so a song comes once and its best copy plays. Each song carries why it was
 * picked. Everything fills the same up-next pool, which the queue takes from the head as it runs
 * short, so the queue only ever grows and nothing the listener sees is replaced. Songs the radio
 * already served never come back, matched by song rather than upload.
 *
 * The service hands this its player events; nothing here touches playback except appending to
 * the queue and resuming a queue that ended while songs were on their way.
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
    private var startJob: Job? = null
    private var topUpJob: Job? = null
    private var tuneJob: Job? = null

    /** The queue as the radio last knew it, to tell a new queue from an edit of this one. */
    private var lastQueueIds: List<String>? = null

    /** Songs this radio already served, so a refill cannot loop them back in. */
    private val served: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())

    /**
     * Queue entries the radio put there itself, so a tune chip can swap its own picks out.
     * A multiset (ULTRA-024): one entry per appended occurrence, so a manual duplicate of the
     * same song is not mistaken for the radio's copy.
     */
    private val addedIds = ArrayList<String>()

    @Volatile private var shares = RadioShares()

    /** Picks the lanes fetched that the pool has not taken yet: a lane is asked again only when its share runs short. */
    private val backlog = HashMap<RadioLane, List<RadioPick>>()

    // Guarded by [backlog]: the lane fetches in flight, and which radio they are for.
    private val laneJobs = HashMap<RadioLane, Job>()
    private var laneGeneration = 0

    /** The tune chip the listener picked, which the radio's other sources follow too. */
    @Volatile private var tuning = RadioTune.ALL

    /** The song the radio started from, named in its songs' reasons. */
    @Volatile private var seedTitle = ""

    // A queue that ended while songs were on their way resumes once they land.
    private var resumeWhenAppended = false
    private var endedItemCount = 0

    // ── Stations (OMEGA Part 14): the same pool, fed by the station engine instead of YouTube ──
    private var stationMode = false
    private var stationClaimJob: Job? = null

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
     * Decides whether this queue is new (seed the radio) or the same one rebuilt by a skip
     * (extend only). [newQueue] is a swap the player marked as a new queue around the song playing.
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
        stationClaimJob?.cancel()
        feed.reset(currentId)
        tuning = RadioTune.ALL
        manager.setRadioFilters(emptyList())
        addedIds.clear()
        served.clear()
        clearBacklog()
        leans.reset()
        manager.currentTrack.value
            ?.takeIf { it.videoId == currentId }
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
                start(currentId, explicitPlaylistId)
            }

            // A saved queue loaded around the song playing: never the station's, whatever it holds.
            newQueue -> {
                endStation()
                start(currentId, explicitPlaylistId)
            }

            stationRowActive != false -> {
                // A restored queue may be the station's (a relaunch): ask its row before seeding.
                stationClaimJob =
                    scope.launch {
                        // Capture the generation this claim belongs to (ULTRA-024): any reseed
                        // bumps it, so a late owns() answer for a replaced queue claims nothing.
                        // Cancellation is never swallowed into a default answer here.
                        val generation = synchronized(backlog) { laneGeneration }
                        val owns =
                            try {
                                stations.owns(manager.currentTrack.value, manager.queue.value)
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                false
                            }
                        if (synchronized(backlog) { generation != laneGeneration }) {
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
     * Next on the last radio entry. The player cannot advance by itself there, so the next pool
     * picks go into the queue first and the timeline listener starts the first of them.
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
     * Retunes the radio from a tune chip. The songs the radio queued are swapped for the tuned
     * ones, so the change shows in Up Next; everything else in the queue stays. YouTube Music
     * tunes its own songs; the other sources follow the chip's idea ([RadioTune], read from
     * [title]) and are mixed in by the dials, the same on every tap as on the radio's first load.
     */
    fun tune(
        playlistId: String,
        params: String?,
        title: String? = null,
    ) {
        tuneJob?.cancel()
        topUpJob?.cancel()
        // Invalidate any in-flight refill's generation, so its late publish cannot append
        // pre-tune picks into the tuned pool (ULTRA-041; cancellation alone misses blocking fetches).
        synchronized(backlog) { laneGeneration++ }
        tuning = RadioTune.of(title)
        manager.setRadioLoading(true)
        tuneJob =
            scope.launch(Dispatchers.IO) {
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
                    if (!answered && mixed.picks.isEmpty()) return@launch
                    val picks = spread(mixed.picks, current)
                    manager.setRadioFilters(
                        filters
                            .ifEmpty { manager.radioFilters.value }
                            .map { it.copy(selected = it.playlistId == playlistId) },
                    )
                    manager.setRadioStationActive(true)
                    if (picks.isNotEmpty()) {
                        manager.updateAutomixItems(picks.map { it.track })
                        manager.addRadioReasons(brain.radioReasons(picks, current))
                        remember(picks.map { it.track })
                        withContext(Dispatchers.Main) {
                            applyTunedPool()
                            maybeExtend()
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Radio tune failed: ${e.message}")
                } finally {
                    clearLoadingIfCurrent(tuneJob)
                }
            }
    }

    /** Takes [batch] from the pool into the queue; how many went in. */
    private fun append(batch: List<MusicTrack>): Int {
        if (batch.isEmpty()) return 0
        batch.forEach { track ->
            manager.addToQueue(track)
            manager.removeAutomixItem(track.videoId)
            addedIds.add(track.videoId)
        }
        remember(batch)
        // The radio's own growth must not read as a new queue on the next skip.
        lastQueueIds = manager.queue.value.map { host.listenId(it.videoId) }
        return batch.size
    }

    /** The tuned order in front of the listener at once: the radio's unplayed picks leave, a first tuned batch goes in. */
    private fun applyTunedPool() {
        val queue = manager.queue.value
        val currentIndex = manager.currentQueueIndex.value
        // FIFO occurrence match (ULTRA-024): the earliest queued copy of each radio-appended id
        // is the radio's; a manual duplicate appended later keeps its place.
        val owned = addedIds.toMutableList()
        val toRemove =
            queue.indices.filter { index ->
                index > currentIndex && owned.remove(queue[index].videoId)
            }
        addedIds.clear()
        addedIds.addAll(owned)
        toRemove.asReversed().forEach { manager.removeFromQueue(it) }
        val batch = MusicRadioPlanner.nextBatch(manager.automixItems.value, manager.queue.value, APPEND_BATCH)
        if (append(batch) > 0) Log.d(TAG, "Tune chip queued ${batch.size} tracks")
    }

    /** A radio for the song [seedId], or for [playlistId]'s mix: YouTube Music's own, with the other lanes mixed in. */
    private fun start(
        seedId: String,
        playlistId: String? = null,
    ) {
        startJob?.cancel()
        topUpJob?.cancel()
        tuneJob?.cancel()
        manager.setRadioLoading(true)
        startJob =
            scope.launch(Dispatchers.IO) {
                try {
                    val seed = manager.currentTrack.value?.takeIf { host.listenId(it.videoId) == seedId }
                    seedTitle = seed?.title.orEmpty()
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
                } finally {
                    clearLoadingIfCurrent(startJob)
                }
            }
    }

    /** The next batch into the pool, appended, never replacing it. */
    private fun refillPool() {
        if (topUpJob?.isActive == true) return
        manager.setRadioLoading(true)
        topUpJob =
            scope.launch(Dispatchers.IO) {
                try {
                    val tail = manager.automixItems.value.lastOrNull() ?: manager.queue.value.lastOrNull()
                    val station = stationMode
                    val gathered =
                        gather(tail, REFILL_BATCH) { count ->
                            if (station) stationPicks(count) else youTubeMusic(feed.more(tail, served).orEmpty())
                        }
                    Log.d(TAG, "Radio pool topped up with ${gathered.picks.size} songs (station=$station)")
                    // A station's own window already spread its artists.
                    if (station) {
                        publish(
                            gathered.picks,
                            replace = false,
                            artistCap = MusicRadioPlanner.NO_ARTIST_CAP,
                            generation = gathered.generation,
                        )
                    } else {
                        publish(
                            spread(gathered.picks, tail),
                            replace = false,
                            artistCap = MusicRadioPlanner.MAX_TRACKS_PER_ARTIST,
                            generation = gathered.generation,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Radio top-up failed: ${e.message}")
                } finally {
                    clearLoadingIfCurrent(topUpJob)
                }
            }
    }

    // One gather's picks with the generation they were mixed under, for the publish recheck.
    private data class GatheredPicks(
        val picks: List<RadioPick>,
        val generation: Int,
    )

    /**
     * One batch for the pool. Each lane on the dials tops up its backlog when it holds less than its
     * share of [batch], the lanes asking in parallel, then [RadioBlend] mixes the backlogs. [primary]
     * is the YouTube Music lane: YouTube's radio or the station. The other lanes start from [seed]
     * and get [LANE_WAIT_MS] past it; a slower one still fills its backlog for the next batch, so a
     * slow site never holds the radio up.
     */
    private suspend fun gather(
        seed: MusicTrack?,
        batch: Int,
        primary: suspend (Int) -> List<RadioPick>,
    ): GatheredPicks {
        val dials = currentShares()
        val generation = synchronized(backlog) { laneGeneration }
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
            if (generation != laneGeneration) return GatheredPicks(emptyList(), generation)
            // YouTube Music tuned its own songs already; the other sources follow the same chip here.
            val tuned =
                backlog.mapValues { (lane, picks) ->
                    if (lane ==
                        RadioLane.YOUTUBE_MUSIC
                    ) {
                        picks
                    } else {
                        RadioTuning.order(tune, picks, taste)
                    }
                }
            val mixed = RadioBlend.mix(tuned, dials, batch, skip = { MusicRadioPlanner.keyOf(it) in served })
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
        generation: Int,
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
        generation: Int,
    ) {
        synchronized(backlog) {
            if (generation == laneGeneration && picks.isNotEmpty()) backlog[lane] = backlog[lane].orEmpty() + picks
        }
    }

    /** A new radio: the old one's backlog and lane fetches go. */
    private fun clearBacklog() =
        synchronized(backlog) {
            laneGeneration++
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

    /** A YouTube Music radio page in Flow's taste order. */
    private suspend fun youTubeMusic(tracks: List<MusicTrack>): List<RadioPick> =
        tasteOrder(tracks.map { RadioPick(it, RadioWhy(RadioLane.YOUTUBE_MUSIC, RadioSignal.RADIO, seedTitle)) })

    private suspend fun stationPicks(count: Int): List<RadioPick> =
        stations.refill(count).map { RadioPick(it, RadioWhy(RadioLane.YOUTUBE_MUSIC, RadioSignal.STATION, seedTitle)) }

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

    // Loading state belongs to the job that raised it (ULTRA-024): a superseded job's finally
    // must not clear the replacement job's loading indicator.
    private suspend fun clearLoadingIfCurrent(job: Job?) {
        if (job != null && job === currentCoroutineContext()[Job]) manager.setRadioLoading(false)
    }

    /** Puts [picks] in the pool with their reasons: [replace] starts a new pool, else it grows. */
    private suspend fun publish(
        picks: List<RadioPick>,
        replace: Boolean,
        artistCap: Int,
        generation: Int,
    ) {
        if (picks.isEmpty()) return
        // Rechecked at the mutation point (ULTRA-041): a tune or reseed that landed while this
        // batch gathered owns the pool now, and its picks must not append into the new radio.
        val stale = synchronized(backlog) { generation != laneGeneration }
        if (stale) {
            Log.d(TAG, "publish dropped: stale radio generation")
            return
        }
        val tracks = picks.map { it.track }
        if (replace) manager.updateAutomixItems(tracks, artistCap) else manager.appendAutomixItems(tracks, artistCap)
        // Pooled picks are served from here on, so a later refill cannot re-mix them (ULTRA-041).
        remember(tracks)
        manager.addRadioReasons(brain.radioReasons(picks, manager.currentTrack.value))
        // The queue may already be short, or ended, by the time the songs arrive.
        withContext(Dispatchers.Main) { maybeExtend() }
    }

    /**
     * The queue is a station's: no YouTube radio, no tune chips, and the pool fed from the
     * station's reserve. A fresh station replaces the previous radio's pool; a restored one keeps
     * the pool the queue came back with, which the station already handed to that queue.
     */
    private fun claimStation(resumed: Boolean) {
        startJob?.cancel()
        topUpJob?.cancel()
        tuneJob?.cancel()
        stationMode = true
        tuning = RadioTune.ALL
        manager.setRadioStationActive(true)
        manager.setRadioFilters(emptyList())
        manager.setRadioLoading(true)
        clearBacklog()
        startJob =
            scope.launch(Dispatchers.IO) {
                try {
                    val seed = manager.currentTrack.value
                    seedTitle = seed?.title.orEmpty()
                    val gathered = gather(seed, StationParams.BATCH, ::stationPicks)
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
                } finally {
                    clearLoadingIfCurrent(startJob)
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
            tracks.forEach { served.add(MusicRadioPlanner.keyOf(it)) }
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
        override val generation: Int get() = synchronized(backlog) { laneGeneration }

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
            val waiting = RadioLeaning.waiting(ids, addedIds, after = maxOf(current, RadioLeaning.anchor(ids, current, anchorId)))
            waiting.asReversed().forEach { index ->
                addedIds.remove(ids[index])
                manager.removeFromQueue(index)
            }
            manager.leadAutomixItems(tracks + waiting.map(queue::get))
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
        const val LANE_SLACK = 4
        const val LANE_WAIT_MS = 1_500L
        val YOUTUBE_MUSIC_ONLY = RadioShares(youTubeMusic = 1, youTubeVideo = 0, files = 0, soundCloud = 0, bandcamp = 0, listening = 0)
    }
}
