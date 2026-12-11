package io.github.aedev.flow.player.radio

import android.util.Log
import androidx.media3.common.Player
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.MusicBrainRanker
import io.github.aedev.flow.data.recommendation.music.station.StationEngine
import io.github.aedev.flow.data.recommendation.music.station.StationParams
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import io.github.aedev.flow.player.MusicRadioPlanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Collections

/**
 * What plays when the queue runs out: one owner for endless radio and stations.
 *
 * Every queue is seeded once, when it is new. The seed decides the feed: a station the listener
 * started, a station a relaunch restored, or YouTube Music's own mix for the song or playlist.
 * Either feed fills the same up-next pool, which the queue takes from the head as it runs short,
 * so the queue only ever grows and nothing the listener sees is replaced. Songs the radio already
 * served never come back, matched by song rather than upload.
 *
 * The service hands this its player events; nothing here touches playback except appending to
 * the queue and resuming a queue that ended while songs were on their way.
 */
internal class MusicRadioSession(
    private val scope: CoroutineScope,
    private val feed: YouTubeRadioFeed,
    private val brain: MusicBrainEngine,
    private val stations: StationEngine,
    private val host: Host,
) {
    interface Host {
        /** The player, once the service built it. */
        val player: Player?

        /** The song a queue entry plays, the same across the Song/Video switch. */
        fun listenId(mediaId: String): String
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

    /** Queue entries the radio put there itself, so a tune chip can swap its own picks out. */
    private val addedIds = HashSet<String>()

    // A queue that ended while songs were on their way resumes once they land.
    private var resumeWhenAppended = false
    private var endedItemCount = 0

    // ── Stations (OMEGA Part 14): the same pool, fed by the station engine instead of YouTube ──
    private var stationMode = false
    private var stationClaimJob: Job? = null

    /** The station row's active flag; null until first read, which a relaunch must not mistake for "none". */
    @Volatile private var stationRowActive: Boolean? = null

    init {
        scope.launch { stations.active.collect { stationRowActive = it } }
    }

    /** The endless radio setting. Switching it on mid-song takes effect at once. */
    fun setAutoplay(enabled: Boolean) {
        val was = autoplay
        autoplay = enabled
        if (enabled && !was) maybeExtend()
    }

    /** A new item is playing. [playlistChanged] is a rebuilt or replaced queue rather than an advance. */
    fun onTransition(
        mediaId: String?,
        playlistChanged: Boolean,
    ) {
        if (mediaId.isNullOrBlank()) return
        // Songs with no YouTube id never seeded a radio; a station started from one is the exception.
        val offYouTube = MusicIds.isOffYouTube(mediaId)
        if (offYouTube && !stationMayOwn(mediaId)) return
        // Only a genuinely new queue seeds a fresh radio. Queue taps and skips that had to rebuild
        // also arrive as a playlist change, so what decides is whether the queue's contents changed.
        if (playlistChanged) {
            onQueueContextChanged(mediaId)
        } else if (!offYouTube || stationMode) {
            maybeExtend()
        }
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
    ) {
        if (stationMode) stations.recordListenAsync(track, playedFraction)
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
            if (!MusicIds.isOffYouTube(currentId) || stationMode) maybeExtend()
            return
        }
        // Consumed only by a real new queue: an advance during the station's lookup must not eat it.
        manager.pendingStationSeedId = null
        stationMode = false
        stationClaimJob?.cancel()
        feed.reset(currentId)
        manager.setRadioFilters(emptyList())
        addedIds.clear()
        served.clear()
        manager.currentTrack.value
            ?.takeIf { it.videoId == currentId }
            ?.let { remember(listOf(it)) }
        resumeWhenAppended = false
        manager.setRadioStationActive(context.explicit)
        val offYouTube = MusicIds.isOffYouTube(currentId)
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
                if (!offYouTube) start(currentId, explicitPlaylistId)
            }

            stationRowActive != false -> {
                // A restored queue may be the station's (a relaunch): ask its row before seeding.
                stationClaimJob =
                    scope.launch {
                        val owns = runCatching { stations.owns(manager.currentTrack.value, manager.queue.value) }.getOrDefault(false)
                        if (owns) {
                            claimStation(resumed = true)
                        } else {
                            endStation()
                            if (!offYouTube) start(currentId, explicitPlaylistId)
                        }
                    }
            }

            // Local queues never seeded a radio of their own.
            !offYouTube -> {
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
        // Repeat already makes the queue endless.
        if (player.repeatMode != Player.REPEAT_MODE_OFF) return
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
     * ones, so the change shows in Up Next; everything else in the queue stays.
     */
    fun tune(
        playlistId: String,
        params: String?,
    ) {
        tuneJob?.cancel()
        topUpJob?.cancel()
        manager.setRadioLoading(true)
        tuneJob =
            scope.launch(Dispatchers.IO) {
                try {
                    val current = manager.currentTrack.value
                    val queueIds = manager.queue.value.mapTo(HashSet()) { it.videoId }
                    val page = feed.tune(playlistId, params, current?.videoId, queueIds, served) ?: return@launch
                    val ranked = rank(page.tracks, current)
                    val filters =
                        page.filters
                            .ifEmpty { manager.radioFilters.value }
                            .map { it.copy(selected = it.playlistId == playlistId) }
                    manager.setRadioFilters(filters)
                    manager.setRadioStationActive(true)
                    if (ranked.isNotEmpty()) {
                        manager.updateAutomixItems(ranked)
                        remember(ranked)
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
                    manager.setRadioLoading(false)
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
        for (index in queue.indices.reversed()) {
            if (index <= currentIndex) continue
            if (addedIds.remove(queue[index].videoId)) manager.removeFromQueue(index)
        }
        val batch = MusicRadioPlanner.nextBatch(manager.automixItems.value, manager.queue.value, APPEND_BATCH)
        if (append(batch) > 0) Log.d(TAG, "Tune chip queued ${batch.size} tracks")
    }

    /** A YouTube radio for the song [seedId], or for [playlistId]'s mix. */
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
                    val page = feed.start(seedId, playlistId, manager.currentTrack.value, served)
                    if (page == null) {
                        Log.d(TAG, "No streaming match for seed $seedId")
                        return@launch
                    }
                    // Ordered once, here: the pool is the up-next list the listener reads, taken from the head.
                    val ranked = rank(page.tracks, manager.currentTrack.value)
                    Log.d(TAG, "Radio seeded from $seedId: ${ranked.size} tracks, continuation=${feed.continues}")
                    manager.setRadioFilters(page.filters)
                    if (ranked.isNotEmpty()) {
                        manager.updateAutomixItems(ranked)
                        // The queue may already be short, or ended, by the time the seed arrives.
                        withContext(Dispatchers.Main) { maybeExtend() }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Error seeding radio", e)
                } finally {
                    manager.setRadioLoading(false)
                }
            }
    }

    /** The next page into the pool, appended, never replacing it. */
    private fun refillPool() {
        if (topUpJob?.isActive == true) return
        manager.setRadioLoading(true)
        topUpJob =
            scope.launch(Dispatchers.IO) {
                try {
                    val picks = if (stationMode) stations.refill(StationParams.BATCH) else morePicks() ?: return@launch
                    Log.d(TAG, "Radio pool topped up with ${picks.size} tracks (station=$stationMode)")
                    if (picks.isNotEmpty()) {
                        // A station's own window already spread its artists.
                        manager.appendAutomixItems(
                            picks,
                            if (stationMode) MusicRadioPlanner.NO_ARTIST_CAP else MusicRadioPlanner.MAX_TRACKS_PER_ARTIST,
                        )
                        // The queue may have ended while this was in flight; no later transition would feed it.
                        withContext(Dispatchers.Main) { maybeExtend() }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Radio top-up failed: ${e.message}")
                } finally {
                    manager.setRadioLoading(false)
                }
            }
    }

    private suspend fun morePicks(): List<MusicTrack>? {
        val tail = manager.automixItems.value.lastOrNull() ?: manager.queue.value.lastOrNull()
        val page = feed.more(tail, served) ?: return null
        return rank(page, tail)
    }

    /** The music brain's order for a radio page, spread so no artist bunches up after [after]. */
    private suspend fun rank(
        tracks: List<MusicTrack>,
        after: MusicTrack?,
    ): List<MusicTrack> =
        brain.sequenceRadioBatch(brain.rankTracks(tracks, MusicBrainRanker.SURFACE_RADIO), after, MusicRadioPlanner.MAX_POOL_SIZE)

    /** Whether a local file's transitions belong to a station: one running, starting, or possibly restored. */
    private fun stationMayOwn(mediaId: String): Boolean =
        stationMode || stationRowActive != false || manager.pendingStationSeedId == mediaId

    /**
     * The queue is a station's: no YouTube radio, no tune chips, and the pool fed from the
     * station's reserve. A fresh station replaces the previous radio's pool; a restored one keeps
     * the pool the queue came back with, which the station already emitted.
     */
    private fun claimStation(resumed: Boolean) {
        startJob?.cancel()
        topUpJob?.cancel()
        tuneJob?.cancel()
        stationMode = true
        manager.setRadioStationActive(true)
        manager.setRadioFilters(emptyList())
        manager.setRadioLoading(true)
        startJob =
            scope.launch(Dispatchers.IO) {
                try {
                    val picks = stations.refill(StationParams.BATCH)
                    if (resumed) {
                        manager.appendAutomixItems(picks, MusicRadioPlanner.NO_ARTIST_CAP)
                    } else {
                        manager.updateAutomixItems(picks, MusicRadioPlanner.NO_ARTIST_CAP)
                    }
                    Log.d(TAG, "Station claimed the queue (resumed=$resumed): ${picks.size} songs in the pool")
                    withContext(Dispatchers.Main) { maybeExtend() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Station refill failed: ${e.message}")
                } finally {
                    manager.setRadioLoading(false)
                }
            }
    }

    /** Another queue took over: the station stops refilling and its row says so. */
    private fun endStation() {
        stationMode = false
        if (stationRowActive == false) return
        scope.launch { runCatching { stations.stop() } }
    }

    /** Keeps the no-repeat memory bounded, oldest first out. */
    private fun remember(tracks: List<MusicTrack>) {
        if (tracks.isEmpty()) return
        synchronized(served) {
            tracks.forEach { served.add(MusicRadioPlanner.keyOf(it)) }
            val overflow = served.size - MusicRadioPlanner.MAX_STATION_HISTORY
            if (overflow > 0) {
                val iterator = served.iterator()
                repeat(overflow) {
                    if (!iterator.hasNext()) return@repeat
                    iterator.next()
                    iterator.remove()
                }
            }
        }
    }

    private companion object {
        const val TAG = "MusicRadio"

        // Append to the real queue when this few songs remain, this many at a time; refill the pool under the low water.
        const val MIN_UPCOMING = 3
        const val APPEND_BATCH = 10
        const val POOL_LOW_WATER = 15
    }
}
