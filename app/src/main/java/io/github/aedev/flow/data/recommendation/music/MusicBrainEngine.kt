/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.recommendation.music

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.contentfilter.aislist.AiListRepository
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.local.entity.ImportLedgerOperationEntity
import io.github.aedev.flow.data.local.entity.ImportedListenEntity
import io.github.aedev.flow.data.music.model.ArtistDetails
import io.github.aedev.flow.data.music.model.MusicArtist
import io.github.aedev.flow.data.music.model.MusicPlaylist
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.data.recommendation.music.graph.MusicGraphStore
import io.github.aedev.flow.data.recommendation.musictitles.ForkMusicTitleSeeding
import io.github.aedev.flow.data.recommendation.musictitles.MusicTitleTopicOverlay
import io.github.aedev.flow.player.MusicBlendSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The music taste engine facade: owns the resident [MusicBrain], serializes all access through one mutex, and debounces persistence.
 * Constructor does no I/O — state loads lazily on first use, never on the app cold-start path.
 *
 * Unlike the video engine's legacy statics, this is plain Hilt constructor injection: no getInstance, no companion forwarding.
 */
@Singleton
class MusicBrainEngine
    @Inject
    constructor(
        @ApplicationContext private val appContext: Context,
        private val backfill: MusicBrainBackfill,
        private val aiList: AiListRepository,
        private val titleSeeding: ForkMusicTitleSeeding,
        private val graph: MusicGraphStore,
        private val listenLedger: NativeListenLedger,
        private val importedSongs: ImportedSongRecall,
    ) {
        companion object {
            private const val TAG = "MusicBrainEngine"
            private const val SAVE_DEBOUNCE_MS = 5000L
            private const val SERVED_SURFACES_MAX = 1000
            private const val OCCURRENCE_RING_MAX = 128
        }

        private val storage = MusicBrainStorage(appContext)
        private val statsStorage = MusicStatsStorage(appContext)
        private val titleOverlay by lazy { MusicTitleTopicOverlay() }
        private val playerPreferences by lazy { PlayerPreferences(appContext) }

        private val mutex = Mutex()
        private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private var pendingSaveJob: Job? = null

        private var brain = MusicBrain()

        /** Monthly listening aggregates for the recap surfaces — device-local, never synced. */
        private var ledger = MusicStatsLedger()
        private var isInitialized = false

        private val _hiddenArtists = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())

        /**
         * Blocked + dislike-cooldown artists in every matchable key form, kept current across feedback, unblock, import and sync. Shelf
         * composers combine this so feedback removes an artist from every section at once.
         */
        val hiddenArtists: kotlinx.coroutines.flow.StateFlow<Set<String>> = _hiddenArtists

        /**
         * Ledger write for an event about to apply (ULTRA-044 v2). Must run with the mutex held, before the apply: the first event ever
         * pins the pre-apply snapshot as the rebuild base. Failures are logged, never allowed to break learning — a missing row
         * degrades removal to the pre-lineage path, which refuses rather than guessing.
         */
        private suspend fun recordLedgerLocked(event: ImportedListenEntity) {
            runCatching {
                if (listenLedger.isEmpty()) listenLedger.saveBaseSnapshot(storage.serializeBrain(brain))
                listenLedger.record(event)
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                Log.w(TAG, "listen ledger write failed", it)
            }
        }

        private fun ledgerEvent(
            kind: String,
            signal: MusicSignal,
            now: Long,
        ) = ImportedListenEntity(
            batchId = NativeListenLedger.NATIVE_BATCH,
            source = NativeListenLedger.NATIVE_SOURCE,
            kind = kind,
            artist = signal.artistDisplay,
            title = signal.title,
            atMs = now,
            videoId = signal.trackId,
            artistKey = signal.artistKey,
            pctPermille = (signal.percentPlayed * 1000).toInt(),
            genre = signal.genre,
            thumbnail = signal.thumbnail.takeIf { it.isNotEmpty() },
            album = signal.album.takeIf { it.isNotEmpty() },
        )

        /** Must run with the mutex held (or during single-threaded init). */
        private fun refreshHiddenArtistsLocked() {
            _hiddenArtists.value = MusicBrainLearn.hiddenArtistKeys(brain, System.currentTimeMillis())
        }

        /** Previous counted session, for artist and song co-occurrence. Ephemeral, never persisted. */
        private var lastCounted: CountedSession? = null

        /** Rank inputs built without a known genre, this run. Diagnostics only; never persisted. */
        private val missingGenreInputs =
            java.util.concurrent.atomic
                .AtomicLong(0)

        internal fun missingGenreInputCount(): Long = missingGenreInputs.get()

        /**
         * Which ranking surface last served a track, so a skip can be blamed on the lane instead of the artist. Device-local and never
         * persisted: a stale lane attribution is worse than none.
         */
        private val servedSurfaces = HashMap<String, String>()

        /** Recent listen occurrence ids, so a retried finalize learns once (ULTRA-039, L04). */
        private val recentOccurrences = HashSet<String>()
        private val recentOccurrenceOrder = ArrayDeque<String>()

        /** Must run with the mutex held. False when [id] was already learned this run. */
        private fun rememberOccurrenceLocked(id: String): Boolean {
            if (!recentOccurrences.add(id)) return false
            recentOccurrenceOrder.addLast(id)
            while (recentOccurrenceOrder.size > OCCURRENCE_RING_MAX) {
                recentOccurrences.remove(recentOccurrenceOrder.removeFirst())
            }
            return true
        }

        /** Best-effort lane attribution; on overflow it resets rather than growing a jar. */
        private fun rememberServed(
            trackId: String,
            surface: String,
        ) {
            if (trackId.isEmpty()) return
            if (servedSurfaces.size >= SERVED_SURFACES_MAX && trackId !in servedSurfaces) servedSurfaces.clear()
            servedSurfaces[trackId] = surface
        }

        suspend fun ensureInitialized() {
            if (isInitialized) return
            // CPU-bound init (backfill replay) runs on Default so it never occupies the app's limited disk/network dispatcher threads.
            withContext(Dispatchers.Default) {
                mutex.withLock {
                    if (isInitialized) return@withLock
                    brain = storage.load() ?: MusicBrain()
                    ledger = statsStorage.load() ?: MusicStatsLedger()
                    if (!brain.backfilled) {
                        backfill.run(brain, System.currentTimeMillis())
                        brain.backfilled = true
                        storage.save(brain)
                    }
                    isInitialized = true
                    refreshHiddenArtistsLocked()
                    Log.i(TAG, "Initialized: plays=${brain.totalPlays} artists=${brain.artistAffinity.size}")
                }
            }
        }

        /**
         * One completed playback session for [track], with [playedFraction] = actualPlayedTime / duration (wall-clock while playing, so
         * seek-immune). Milestones are crossed once from zero — a relisten is simply a new session.
         */
        suspend fun onListenSession(
            played: MusicTrack,
            playedFraction: Double,
            genre: String? = null,
            playedMs: Long = 0L,
            cause: ListenEndCause = ListenEndCause.SKIP,
            occurrenceId: String? = null,
        ) {
            if (played.videoId.isBlank()) return
            val pct = playedFraction.coerceIn(0.0, 1.0)
            if (playerPreferences.isDeepFlowCurrentlyActive()) return
            ensureInitialized()
            val track = sameSong(played)
            // A song known only off YouTube still counts in the recap; the brain learns YouTube songs.
            val learns = !MusicIds.isOffYouTube(track.videoId)

            val signal =
                track
                    .toMusicSignal(pct)
                    .copy(genre = genre?.trim()?.lowercase()?.takeIf { it.isNotEmpty() })
            if (signal.artistKey.isEmpty()) {
                Log.w(TAG, "listen ${track.videoId} has no artist key")
                return
            }
            // Sub-milestone sessions teach the brain nothing, but their listening time still belongs in the recap ledger's minutes.
            val crossed = MusicBrainLearn.newlyCrossed(0.0, pct)
            val now = System.currentTimeMillis()
            mutex.withLock {
                // A retried finalize of the same session must not learn (or log minutes) twice.
                if (occurrenceId != null && !rememberOccurrenceLocked(occurrenceId)) {
                    Log.i(TAG, "duplicate listen occurrence suppressed: $occurrenceId")
                    return@withLock
                }
                val wasNewArtist = learns && signal.artistKey !in brain.seenArtists
                var counted = false
                if (!learns) {
                    // Fork (Milestone 2 A8): a song with no YouTube copy still teaches its artist, by name.
                    counted = MusicBrainLearn.applyMusicSignal(brain, signal.copy(trackId = ""), crossed, now, coArtist = null)
                } else if (crossed.isNotEmpty()) {
                    val previous = lastCounted?.takeIf { now - it.atMs < MusicBrainParams.SESSION_GAP_MS }
                    if (isRepeatOneRecount(cause, previous?.trackId, signal.trackId, previous != null)) {
                        // A repeat-one loop left running is not a fresh deliberate return: minutes still log below, but no new stamp or
                        // affinity is earned (ULTRA-039, P15).
                        Log.i(TAG, "repeat-one recount suppressed: ${track.videoId}")
                    } else {
                        val coArtist = previous?.artistKey?.takeIf { it != signal.artistKey }
                        val coTrack = previous?.trackId?.takeIf { it != signal.trackId }
                        recordLedgerLocked(ledgerEvent(NativeListenLedger.KIND_LISTEN, signal, now))
                        counted = MusicBrainLearn.applyMusicSignal(brain, signal, crossed, now, coArtist, coTrack)
                        if (counted) lastCounted = CountedSession(signal.artistKey, signal.trackId, now)
                        Log.i(
                            TAG,
                            "listen ${track.videoId} pct=${"%.2f".format(pct)} counted=$counted artist=${signal.artistKey} cause=$cause",
                        )
                    }
                } else {
                    // A deliberate listen that ended before the first milestone. Under five seconds it is a mis-tap and teaches
                    // nothing; a censored or replaced end teaches no skip verdict at all (ULTRA-039, L02).
                    if (playedMs >= MusicStatsParams.MIN_SKIP_LISTEN_MS && !suppressesSkipVerdict(cause)) {
                        recordLedgerLocked(ledgerEvent(NativeListenLedger.KIND_SKIP, signal, now))
                        val outcome =
                            MusicBrainSkips.apply(
                                brain,
                                signal.trackId,
                                signal.artistKey,
                                pct,
                                servedSurfaces[track.videoId],
                                now,
                            )
                        Log.i(
                            TAG,
                            "skip ${track.videoId} verdict=${outcome.verdict} " +
                                "confidence=${"%.2f".format(outcome.confidence)} artist=${signal.artistKey}",
                        )
                    }
                }
                MusicStatsLedgerOps.record(
                    ledger,
                    now,
                    artistKey = signal.artistKey,
                    artistName = signal.artistDisplay,
                    trackId = signal.trackId,
                    trackTitle = signal.title,
                    genre = signal.genre,
                    listenedMs = playedMs,
                    counted = counted,
                    newArtist = counted && wasNewArtist,
                    skipped = crossed.isEmpty(),
                    artworkUrl = track.thumbnailUrl,
                )
            }
            scheduleDebouncedSave()
        }

        /** [track] itself, or for a SoundCloud, Bandcamp or device play the YouTube copy the app has seen. */
        private suspend fun sameSong(track: MusicTrack): MusicTrack =
            if (MusicIds.isOffYouTube(track.videoId)) graph.youTubeCopy(track) ?: track else track

        /** A queue add or a replay by hand (fork, Milestone 2 A8), learned on the engine's own scope. */
        fun onIntentAsync(intent: PlayerIntent) {
            saveScope.launch {
                try {
                    if (intent !is PlayerIntent.Disliked && playerPreferences.isDeepFlowCurrentlyActive()) return@launch
                    ensureInitialized()
                    val track = sameSong(intent.track)
                    mutex.withLock { MusicIntentLearn.apply(brain, intent, track, System.currentTimeMillis()) }
                    scheduleDebouncedSave()
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    Log.w(TAG, "Player intent failed: ${e.message}")
                }
            }
        }

        /**
         * Fire-and-forget wrapper for callers whose own scope may already be dead (e.g. a Service's lifecycleScope during onDestroy).
         * Runs on the engine's process-scoped scope so teardown-time sessions are never dropped.
         */
        fun onListenSessionAsync(
            track: MusicTrack,
            playedFraction: Double,
            genre: String? = null,
            playedMs: Long = 0L,
            cause: ListenEndCause = ListenEndCause.SKIP,
            occurrenceId: String? = null,
        ) {
            saveScope.launch {
                try {
                    onListenSession(track, playedFraction, genre, playedMs, cause, occurrenceId)
                } catch (e: Exception) {
                    Log.w(TAG, "Listen session failed: ${e.message}")
                }
            }
        }

        /** An explicit like counts as a full play regardless of progress and floors the score at 0.8. */
        suspend fun onExplicitLike(liked: MusicTrack) {
            if (liked.videoId.isBlank()) return
            if (playerPreferences.isDeepFlowCurrentlyActive()) return
            ensureInitialized()
            val track = sameSong(liked)
            if (MusicIds.isOffYouTube(track.videoId)) return

            val signal = track.toMusicSignal(0.0).copy(isExplicitLike = true)
            if (signal.artistKey.isEmpty()) return
            val now = System.currentTimeMillis()
            mutex.withLock {
                val wasNewArtist = signal.artistKey !in brain.seenArtists
                recordLedgerLocked(ledgerEvent(NativeListenLedger.KIND_LIKE, signal, now))
                val counted = MusicBrainLearn.applyMusicSignal(brain, signal, emptyList(), now, coArtist = null)
                if (counted) {
                    lastCounted = CountedSession(signal.artistKey, signal.trackId, now)
                    MusicStatsLedgerOps.record(
                        ledger,
                        now,
                        artistKey = signal.artistKey,
                        artistName = signal.artistDisplay,
                        trackId = signal.trackId,
                        trackTitle = signal.title,
                        genre = null,
                        listenedMs = 0L,
                        counted = true,
                        newArtist = wasNewArtist,
                    )
                }
            }
            scheduleDebouncedSave()
        }

        /**
         * Reorder candidates for a surface ("quick_picks", "radio", "similar", "discover", …). A cold brain returns the input order
         * unchanged; blocked artists and tracks the AI filter hides are removed even from single-item lists.
         */
        suspend fun rankTracks(
            candidates: List<MusicTrack>,
            surface: String,
        ): List<MusicTrack> {
            val ai = aiList.currentMatcher()
            val tracks = if (ai.isMusicActive) candidates.filterNot(ai::hides) else candidates
            if (tracks.isEmpty()) return tracks
            ensureInitialized()
            val titleBoost = titleSeeding.isEnabled()
            return withContext(Dispatchers.Default) {
                mutex.withLock {
                    if (tracks.size == 1) {
                        val key = tracks[0].primaryArtistKey()
                        val rested = MusicBrainSkips.isRested(brain, tracks[0].videoId, System.currentTimeMillis())
                        if (brain.isArtistBlocked(key) || rested) {
                            emptyList()
                        } else {
                            rememberServed(tracks[0].videoId, surface)
                            tracks
                        }
                    } else {
                        val now = System.currentTimeMillis()
                        val previous = lastCounted?.takeIf { now - it.atMs < MusicBrainParams.SESSION_GAP_MS }
                        val inputs = tracks.map { it.rankInput { missingGenreInputs.incrementAndGet() } }
                        val ranked =
                            MusicBrainRanker.rank(
                                brain,
                                inputs,
                                surface,
                                now,
                                listOfNotNull(previous?.trackId),
                                importedSongs.recall(brain, previous?.trackId),
                            )
                        val ordered =
                            if (titleBoost) {
                                // Words the most played songs share, e.g. a scene or a language, lift matching titles a little.
                                val profile = titleOverlay.topicsFromTitles(mostPlayedTitles())
                                titleOverlay.reorder(ranked.map { tracks[it].title }, profile).map { ranked[it] }
                            } else {
                                ranked
                            }
                        val result = ordered.map { tracks[it] }
                        result.forEach { rememberServed(it.videoId, surface) }
                        result
                    }
                }
            }
        }

        /**
         * Order a radio append batch so adjacent tracks never share an artist (when an alternative exists), seeded with the current
         * queue tail so the seam between the queue and the appended batch is covered too. Pure sequencing — candidates are already
         * ranked and block/cooldown-filtered by [rankTracks] on the radio surface. Pass more candidates than [limit] so the spread has
         * real alternatives.
         */
        fun sequenceRadioBatch(
            candidates: List<MusicTrack>,
            previousTrack: MusicTrack?,
            limit: Int,
        ): List<MusicTrack> {
            if (candidates.isEmpty() || limit <= 0) return emptyList()
            val inputs =
                candidates.map {
                    MusicRankInput(
                        trackId = it.videoId,
                        views = it.views,
                        artistKey = it.primaryArtistKey(),
                        genre = MusicBrainRanker.rankGenre(it.genre),
                        albumKey = musicAlbumKey(it.albumId, it.album).takeIf { key -> key.isNotEmpty() },
                    )
                }
            val order =
                MusicBrainRanker.spreadArtists(
                    order = inputs.indices.toList(),
                    inputs = inputs,
                    maxRun = MusicBrainParams.RADIO_MAX_CONSECUTIVE_ARTIST,
                    previousArtist = previousTrack?.primaryArtistKey(),
                )
            return order.take(limit).map { candidates[it] }
        }

        /**
         * Fork: what a station reads about [tracks], never written back: counted plays and the latest one, skips under the skip window
         * by the brain's own artist key in its aversion window, and songs resting after a skip or a "Not interested". The station
         * scores with these instead of keeping a second memory of the same listening.
         */
        internal suspend fun trackSignals(tracks: List<MusicTrack>): MusicTrackSignals {
            if (tracks.isEmpty()) return MusicTrackSignals()
            ensureInitialized()
            val now = System.currentTimeMillis()
            return mutex.withLock {
                val plays = HashMap<String, Int>()
                val last = HashMap<String, Long>()
                val skips = HashMap<String, Int>()
                val rested = HashSet<String>()
                for (track in tracks) {
                    brain.trackPlays[track.videoId]?.takeIf { it.isNotEmpty() }?.let {
                        plays[track.videoId] = it.size
                        last[track.videoId] = it.max()
                    }
                    val artist = track.primaryArtistKey()
                    brain.artistSkipEvents[artist]
                        ?.count { now - it <= MusicBrainParams.AVERSION_WINDOW_MS }
                        ?.takeIf { it > 0 }
                        ?.let { skips[artist] = it }
                    if (MusicBrainSkips.isRested(brain, track.videoId, now)) rested += track.videoId
                }
                MusicTrackSignals(plays, last, skips, rested)
            }
        }

        /** Fork: what Flow remembers of each of [tracks] and its artists, for the radio's notes. No network. */
        internal suspend fun radioMemory(tracks: List<MusicTrack>): Map<String, RadioSongMemory> {
            if (tracks.isEmpty()) return emptyMap()
            ensureInitialized()
            return mutex.withLock { MusicRadioMemory.read(brain, ledger, tracks, java.time.ZoneId.systemDefault()) }
        }

        /**
         * Highest-affinity artists with routable browseIds — the seeds for artist
         * and fans-also-like lanes. Blocked artists never surface.
         */
        suspend fun topArtistKeys(limit: Int): List<String> {
            ensureInitialized()
            return mutex.withLock {
                brain
                    .topArtists(limit * 4)
                    .map { it.first }
                    .filter { isIdKeyedArtist(it) && !brain.isArtistBlocked(it) }
                    .take(limit)
            }
        }

        /** Store the "fans also like" edges fetched for [artistKey] — platform knowledge for lanes and mixes. */
        suspend fun recordArtistRelated(
            artistKey: String,
            relatedKeys: List<String>,
        ) {
            ensureInitialized()
            mutex.withLock { MusicBrainLearn.recordArtistRelated(brain, artistKey, relatedKeys) }
            scheduleDebouncedSave()
        }

        /** Co-occurrence-clustered Daily Mix seeds; empty until real multi-artist sessions exist. */
        suspend fun dailyMixes(maxMixes: Int): List<DailyMixSeed> {
            ensureInitialized()
            return mutex.withLock { MusicBrainMixes.dailyMixes(brain, System.currentTimeMillis(), maxMixes) }
        }

        /** The display-ready taste projection for stats/recap surfaces. */
        suspend fun tasteProfile(): MusicTasteProfile {
            ensureInitialized()
            return mutex.withLock { MusicBrainProfile.tasteProfile(brain, System.currentTimeMillis()) }
        }

        /** On Repeat, rendered entirely from local meta — zero network. */
        suspend fun heavyRotationTracks(limit: Int): List<MusicTrack> =
            localShelf(limit) { now, cap -> MusicLocalShelves.heavyRotation(brain, now, cap) }

        /** Loved-but-quiet artists' best tracks — zero network. */
        suspend fun rediscoverTracks(limit: Int): List<MusicTrack> =
            localShelf(limit) { now, cap -> MusicLocalShelves.rediscover(brain, now, cap) }

        /** Tracks the user actually plays at this time of day — zero network. */
        suspend fun timeOfDayTracks(limit: Int): List<MusicTrack> =
            localShelf(limit) { now, cap -> MusicLocalShelves.timeOfDayRotation(brain, now, cap) }

        /** Read-only snapshot of blocked and dislike-cooldown keys for discovery filters. */
        suspend fun hiddenArtistKeysNow(): Set<String> {
            ensureInitialized()
            return mutex.withLock { MusicBrainLearn.hiddenArtistKeys(brain, System.currentTimeMillis()) }
        }

        /** Read-only: which of [trackIds] are resting from skips or "Not interested" at [nowMs]. */
        suspend fun restedTrackIds(
            trackIds: Collection<String>,
            nowMs: Long = System.currentTimeMillis(),
        ): Set<String> {
            if (trackIds.isEmpty()) return emptySet()
            ensureInitialized()
            return mutex.withLock { trackIds.filterTo(HashSet()) { MusicBrainSkips.isRested(brain, it, nowMs) } }
        }

        /** Imported tracks that were once replayed heavily and have been dormant for a while. */
        suspend fun forgottenObsessionTracks(limit: Int): List<ForgottenObsessionTrack> {
            if (limit <= 0) return emptyList()
            ensureInitialized()
            return withContext(Dispatchers.Default) {
                mutex.withLock {
                    val now = System.currentTimeMillis()
                    MusicBrainDiscovery
                        .forgottenObsessions(brain, now, limit.coerceAtMost(50))
                        .mapNotNull { pick ->
                            trackFromMeta(pick.trackId)?.let { ForgottenObsessionTrack(it, pick.history) }
                        }
                }
            }
        }

        /** One unexpected, relevant resident track while avoiding the recent surprise picks. */
        suspend fun surpriseTrack(avoidIds: Set<String>): MusicTrack? {
            ensureInitialized()
            return withContext(Dispatchers.Default) {
                mutex.withLock {
                    val now = System.currentTimeMillis()
                    MusicBrainDiscovery
                        .surprisePick(brain, now, avoidIds, kotlin.random.Random.Default)
                        ?.let(::trackFromMeta)
                }
            }
        }

        /**
         * The brain's history with one artist, matched across both key forms.
         * Null when the brain has never counted a play for them.
         */
        suspend fun artistInsights(
            artistId: String?,
            artistName: String,
        ): MusicArtistInsights? {
            ensureInitialized()
            return mutex.withLock {
                val keys =
                    buildSet {
                        add(musicArtistKey(artistId, artistName))
                        artistName
                            .trim()
                            .lowercase()
                            .takeIf { it.isNotEmpty() }
                            ?.let { add(it) }
                    }
                val affinity = keys.mapNotNull { brain.artistAffinity[it] }.maxByOrNull { it.plays }
                if (affinity == null || affinity.plays <= 0) return@withLock null
                val topTracks =
                    brain.trackMeta.entries
                        .filter { it.value.artistKey in keys }
                        .mapNotNull { (id, _) ->
                            brain.trackPlays[id]?.takeIf { it.isNotEmpty() }?.let { Triple(id, it.size, it.max()) }
                        }.sortedWith(
                            compareByDescending<Triple<String, Int, Long>> { it.second }.thenByDescending { it.third },
                        ).take(10)
                        .mapNotNull { trackFromMeta(it.first) }
                MusicArtistInsights(plays = affinity.plays, liked = affinity.liked, topTracks = topTracks)
            }
        }

        /** Read-only copy of the learned genre/mood affinities (lowercased keys). */
        suspend fun genreAffinitySnapshot(): Map<String, Double> {
            ensureInitialized()
            return mutex.withLock { HashMap(brain.genreAffinity) }
        }

        /** Titles of the most played songs, most played first. Call under [mutex]. */
        private fun mostPlayedTitles(): List<String> =
            brain.trackPlays.entries
                .sortedByDescending { it.value.size }
                .asSequence()
                .mapNotNull { brain.trackMeta[it.key]?.title }
                .take(MusicTitleTopicOverlay.MAX_TITLES)
                .toList()

        /** Copies the taste data for DJ-ordering under the lock so ordering never reads live brain state. */
        suspend fun blendSnapshot(): MusicBlendSnapshot {
            ensureInitialized()
            return mutex.withLock { MusicBlendSnapshot.of(brain) }
        }

        /**
         * Sets the listening blend. A negative [discovery] means Auto: the learned
         * appetite takes over again and the ranker behaves exactly as it did before.
         */
        suspend fun setBlend(
            discovery: Double,
            wild: Double,
        ) {
            ensureInitialized()
            mutex.withLock {
                brain.blendDiscovery =
                    if (discovery < 0.0) MusicBrainParams.BLEND_AUTO else discovery.coerceIn(0.0, 1.0)
                brain.blendWild = wild.coerceIn(0.0, 1.0)
            }
            scheduleDebouncedSave()
        }

        /** Every key form of every artist with counted plays — badge lookups on artist pages. */
        suspend fun listenedArtistKeys(): Set<String> {
            ensureInitialized()
            return mutex.withLock {
                val out = HashSet<String>()
                for ((key, affinity) in brain.artistAffinity) {
                    if (affinity.plays <= 0 || brain.isArtistBlocked(key)) continue
                    out.add(key)
                    affinity.display.takeIf { it.isNotBlank() }?.let { out.add(it.trim().lowercase()) }
                }
                out
            }
        }

        private suspend fun localShelf(
            limit: Int,
            pick: (nowMs: Long, cap: Int) -> List<String>,
        ): List<MusicTrack> {
            ensureInitialized()
            return mutex.withLock {
                pick(System.currentTimeMillis(), limit.coerceIn(1, 100))
                    .mapNotNull { trackId -> trackFromMeta(trackId) }
            }
        }

        /**
         * Remembered tracks for the given ids, in order — no network. Used by the home
         * to fill a Daily Mix from its own seeds when related recall is thin or offline.
         */
        suspend fun rememberedTracks(trackIds: List<String>): List<MusicTrack> {
            if (trackIds.isEmpty()) return emptyList()
            ensureInitialized()
            return mutex.withLock { trackIds.mapNotNull { trackFromMeta(it) } }
        }

        /**
         * Fork: the brain's memory around [seed] for the radio's "your listening" lane, no network.
         * Null when the brain has nothing to draw on.
         */
        suspend fun wildPool(
            seed: MusicTrack,
            limit: Int,
        ): MusicWildPool? {
            if (seed.videoId.isBlank()) return null
            ensureInitialized()
            val known = sameSong(seed)
            return mutex.withLock {
                val ids = MusicBrainWild.ids(brain, known.videoId, System.currentTimeMillis(), limit)
                if (ids.songs.isEmpty()) return@withLock null
                val remembered = trackFromMeta(known.videoId)
                val filled =
                    seed.copy(
                        album = seed.album.ifBlank { remembered?.album.orEmpty() },
                        year = seed.year ?: remembered?.year,
                    )
                MusicWildPool(filled, ids.songs.mapNotNull(::trackFromMeta), ids.after, ids.with, ids.thisHour)
            }
        }

        /** Must run with the mutex held. */
        private fun trackFromMeta(trackId: String): MusicTrack? {
            val meta = brain.trackMeta[trackId] ?: brain.historyMeta[trackId] ?: return null
            return MusicTrack(
                videoId = trackId,
                title = meta.title,
                artist = meta.artist,
                thumbnailUrl = meta.thumbnail,
                duration = 0,
                album = meta.album,
                albumId = meta.albumId.takeIf { it.isNotEmpty() },
                year = meta.year.takeIf { it > 0 },
                channelId = if (isIdKeyedArtist(meta.artistKey)) meta.artistKey else "",
                artists =
                    listOf(
                        MusicArtist(
                            name = meta.artist,
                            id = meta.artistKey.takeIf { isIdKeyedArtist(it) },
                        ),
                    ),
            )
        }

        /**
         * "Not interested" on a song: the track rests for a month (Pandora's thumb-down ban) and the artist takes the usual reversible
         * cooldown. A second tap escalates in [MusicBrainLearn.applyDislike], exactly as before.
         */
        suspend fun notInterestedInTrack(rejected: MusicTrack) {
            if (rejected.videoId.isBlank()) return
            ensureInitialized()
            val track = sameSong(rejected)
            if (MusicIds.isOffYouTube(track.videoId)) return
            val primary = track.artists.firstOrNull()
            val artistName = primary?.name ?: track.artist
            val key = musicArtistKey(primary?.id ?: track.channelId.takeIf { it.isNotBlank() }, artistName)
            val now = System.currentTimeMillis()
            mutex.withLock {
                MusicBrainSkips.restOnNotInterested(brain, track.videoId, now)
                stampDisplayLocked(key, artistName)
                MusicBrainLearn.applyDislike(brain, key, now)
                MusicStatsLedgerOps.recordSaidNo(ledger, now, key, artistName.trim(), blocked = false)
                refreshHiddenArtistsLocked()
            }
            scheduleDebouncedSave()
        }

        /**
         * Fork: "Not this" on a radio pick. The song rests for a month wherever Flow ranks songs, the radio's other sources included,
         * and its artist is left alone: a wrong pick says nothing about the artist. A file or web song rests under its own id and its
         * YouTube copy's.
         */
        suspend fun restRadioPick(rejected: MusicTrack) {
            if (rejected.videoId.isBlank()) return
            ensureInitialized()
            val ids = listOf(rejected.videoId, sameSong(rejected).videoId).distinct()
            val now = System.currentTimeMillis()
            mutex.withLock { ids.forEach { MusicBrainSkips.restOnNotInterested(brain, it, now) } }
            scheduleDebouncedSave()
        }

        suspend fun dislikeArtist(
            artistId: String?,
            artistName: String,
        ) {
            ensureInitialized()
            mutex.withLock {
                val key = musicArtistKey(artistId, artistName)
                stampDisplayLocked(key, artistName)
                MusicBrainLearn.applyDislike(brain, key, System.currentTimeMillis())
                MusicStatsLedgerOps.recordSaidNo(ledger, System.currentTimeMillis(), key, artistName.trim(), blocked = false)
                refreshHiddenArtistsLocked()
            }
            scheduleDebouncedSave()
        }

        suspend fun blockArtist(
            artistId: String?,
            artistName: String,
        ) {
            ensureInitialized()
            mutex.withLock {
                val key = musicArtistKey(artistId, artistName)
                stampDisplayLocked(key, artistName)
                MusicBrainLearn.blockArtist(brain, key)
                MusicStatsLedgerOps.recordSaidNo(ledger, System.currentTimeMillis(), key, artistName.trim(), blocked = true)
                refreshHiddenArtistsLocked()
            }
            scheduleDebouncedSave()
        }

        /**
         * Feedback on a never-listened artist has no affinity row yet; without a
         * display name an id key could never match name-keyed shelf tracks.
         */
        private fun stampDisplayLocked(
            key: String,
            artistName: String,
        ) {
            if (key.isEmpty() || artistName.isBlank()) return
            val affinity = brain.artistAffinity.getOrPut(key) { MusicAffinity() }
            if (affinity.display.isBlank()) affinity.display = artistName.trim()
        }

        suspend fun setFavouriteArtist(
            artistId: String?,
            artistName: String,
            favourite: Boolean,
        ) {
            ensureInitialized()
            mutex.withLock {
                MusicBrainLearn.setFavouriteArtist(brain, musicArtistKey(artistId, artistName), artistName.trim(), favourite)
                refreshHiddenArtistsLocked()
            }
            scheduleDebouncedSave()
        }

        suspend fun unblockArtist(artistKey: String) {
            ensureInitialized()
            mutex.withLock {
                MusicBrainLearn.unblockArtist(brain, artistKey.trim())
                refreshHiddenArtistsLocked()
            }
            scheduleDebouncedSave()
        }

        suspend fun getBlockedArtists(): List<String> {
            ensureInitialized()
            return mutex.withLock { brain.blockedArtists.sorted() }
        }

        /** Blocked artists as (key, display name) — id keys are opaque, the UI needs names. */
        suspend fun getBlockedArtistsWithNames(): List<Pair<String, String>> {
            ensureInitialized()
            return mutex.withLock {
                brain.blockedArtists
                    .map { key ->
                        val display =
                            brain.artistAffinity[key]?.display?.takeIf { it.isNotBlank() }
                                ?: brain.trackMeta.values
                                    .firstOrNull { it.artistKey == key }
                                    ?.artist
                                ?: key
                        key to display
                    }.sortedBy { it.second.lowercase() }
            }
        }

        /** Fork: counted plays in total, so a history import can tell whether its earlier plays are still here. */
        internal suspend fun totalPlays(): Int {
            ensureInitialized()
            return mutex.withLock { brain.totalPlays }
        }

        // Brain bytes for an import journal snapshot; pairing restore makes interrupted imports atomic.
        internal suspend fun brainSnapshotBytes(): ByteArray = mutex.withLock { storage.serializeBrain(brain) }

        // Replaces the brain from a journal snapshot; false when the bytes do not parse.
        internal suspend fun restoreBrainSnapshot(bytes: ByteArray): Boolean {
            ensureInitialized()
            val restored =
                mutex.withLock {
                    val parsed = storage.deserializeBrain(bytes) ?: return@withLock null
                    brain = parsed
                    refreshHiddenArtistsLocked()
                    parsed
                } ?: return false
            pendingSaveJob?.cancel()
            saveNow()
            Log.i(TAG, "restored brain from import journal snapshot (${restored.totalPlays} plays)")
            return true
        }

        // Rebuilds the brain from [baseBytes] by replaying surviving ledger rows and versioned import operations in apply order
        // (ULTRA-044 generation writer): imports replay through the same detached-brain reducer and merge as live learning, native rows
        // through the same apply calls that recorded them. Unsupported payloads fail closed.
        internal suspend fun rebuildFromLedger(
            baseBytes: ByteArray,
            events: List<ImportedListenEntity>,
            operations: List<ImportLedgerOperationEntity>,
        ): Boolean {
            ensureInitialized()
            val rebuiltBytes = replayLedgerToBytes(baseBytes, events, operations) ?: return false
            val restored = storage.deserializeBrain(rebuiltBytes) ?: return false
            mutex.withLock {
                brain = restored
                refreshHiddenArtistsLocked()
            }
            pendingSaveJob?.cancel()
            saveNow()
            Log.i(TAG, "brain rebuilt from ledger base + ${events.size} events / ${operations.size} imports")
            return true
        }

        /** Replays a ledger generation off the live brain, returning serialized bytes or null. */
        internal fun replayLedgerToBytes(
            baseBytes: ByteArray,
            events: List<ImportedListenEntity>,
            operations: List<ImportLedgerOperationEntity>,
        ): ByteArray? {
            val restored = storage.deserializeBrain(baseBytes) ?: return null
            val rebuilt =
                runCatching { LedgerReplay.replayLedger(restored, events, operations) }.getOrNull()
                    ?: return null
            return storage.serializeBrain(rebuilt)
        }

        /** Publishes already-validated generation bytes as the live brain and persists them. */
        internal suspend fun adoptBrainBytes(bytes: ByteArray): Boolean {
            ensureInitialized()
            val parsed = storage.deserializeBrain(bytes) ?: return false
            mutex.withLock {
                brain = parsed
                refreshHiddenArtistsLocked()
            }
            pendingSaveJob?.cancel()
            saveNow()
            return true
        }

        /**
         * Fork: folds listening history from other apps, replayed by [MusicBrainImport.replay], into the
         * brain and saves at once. An import is the user's own request, so Deep Flow doesn't hold it back.
         */
        internal suspend fun mergeImportedHistory(
            imported: MusicBrain,
            nowMs: Long = System.currentTimeMillis(),
        ): MusicImportMerge {
            ensureInitialized()
            val merge =
                mutex.withLock {
                    MusicBrainImport.mergeInto(brain, imported, nowMs).also { refreshHiddenArtistsLocked() }
                }
            pendingSaveJob?.cancel()
            saveNow()
            return merge
        }

        /** Fork: each song's latest counted plays, so a history import can leave out the plays Flow counted itself. */
        internal suspend fun ownTrackPlays(): List<OwnTrackPlays> {
            ensureInitialized()
            return mutex.withLock {
                brain.trackPlays.map { (trackId, stamps) ->
                    val meta = brain.trackMeta[trackId]
                    OwnTrackPlays(trackId, meta?.title.orEmpty(), meta?.artist.orEmpty(), stamps.toLongArray())
                }
            }
        }

        suspend fun exportBrainToStream(out: OutputStream) {
            ensureInitialized()
            mutex.withLock { storage.save(brain) }
            storage.exportToStream(out)
        }

        suspend fun importBrainFromStream(input: InputStream) {
            mutex.withLock {
                brain = storage.importFromStream(input)
                lastCounted = null
                isInitialized = true
                refreshHiddenArtistsLocked()
            }
        }

        suspend fun resetBrain() {
            mutex.withLock {
                brain = MusicBrain()
                // Leave backfilled=false so the warm start can run again, matching desktop reset.
                lastCounted = null
                isInitialized = true
                refreshHiddenArtistsLocked()
                storage.save(brain)
            }
        }

        /** Artwork per artist from the tracks the engine remembers, for recap portraits with no network. */
        internal suspend fun artistArtwork(): Map<String, String> {
            ensureInitialized()
            return mutex.withLock {
                brain.trackMeta.values
                    .filter { it.artistKey.isNotEmpty() && it.thumbnail.isNotBlank() }
                    .associate { it.artistKey to it.thumbnail }
            }
        }

        /** Counted plays in one month, without copying the ledger. */
        suspend fun monthPlays(monthKey: String): Int {
            ensureInitialized()
            return mutex.withLock { ledger.months[monthKey]?.plays ?: 0 }
        }

        /** Replaces the listening ledger with a restored one; the brain is untouched. */
        internal suspend fun restoreListeningStats(stats: MusicStatsStorage.SerializableStats) {
            ensureInitialized()
            mutex.withLock {
                ledger = stats.toLedger()
                statsStorage.replace(stats)
            }
        }

        /** Immutable snapshot of the listening ledger for the stats/recap surfaces. */
        internal suspend fun listeningStats(): MusicStatsStorage.SerializableStats {
            ensureInitialized()
            return mutex.withLock { ledger.toSerializable() }
        }

        private fun scheduleDebouncedSave() {
            pendingSaveJob?.cancel()
            pendingSaveJob =
                saveScope.launch {
                    delay(SAVE_DEBOUNCE_MS)
                    saveNow()
                }
        }

        /**
         * Waits for listen sessions still being learned, then writes a pending save now, before a profile switch
         * restarts the process. Sessions are learned first because each one schedules its own save.
         */
        suspend fun awaitWrites() {
            saveScope.coroutineContext.job.children
                .filter { it !== pendingSaveJob }
                .toList()
                .joinAll()
            val pending = pendingSaveJob ?: return
            if (!pending.isActive) return
            pending.cancel()
            saveNow()
        }

        private suspend fun saveNow() =
            mutex.withLock {
                storage.save(brain)
                statsStorage.save(ledger)
            }
    }

/** Primary-artist key for a UI track: browseId when known, lowercased name otherwise. */
internal fun MusicTrack.primaryArtistKey(): String {
    val primary = artists.firstOrNull()
    return musicArtistKey(primary?.id ?: channelId.takeIf { it.isNotBlank() }, primary?.name ?: artist)
}

/**
 * Matches on both key forms because [hidden] carries both: a track's id key when it has one, and always its lowercased display name.
 * EVERY credited artist is tested, not just the primary — a blocked artist's collabs and album cards are still that artist's output to
 * the user.
 */
internal fun MusicTrack.isHiddenArtist(hidden: Set<String>): Boolean {
    if (hidden.isEmpty()) return false
    if (primaryArtistKey() in hidden) return true
    for (credited in artists) {
        if (musicArtistKey(credited.id, credited.name) in hidden) return true
        val creditedName = credited.name.trim().lowercase()
        if (creditedName.isNotEmpty() && creditedName in hidden) return true
    }
    val name = (artists.firstOrNull()?.name ?: artist).trim().lowercase()
    return name.isNotEmpty() && name in hidden
}

/**
 * Feedback filter for album/playlist cards. Their [MusicPlaylist.author] is a display subtitle (album cards carry the release year
 * there), so matching uses the structured [MusicPlaylist.authorId]/[MusicPlaylist.authorName] first and falls back to the subtitle only
 * when it is all we have.
 */
internal fun MusicPlaylist.isHiddenAuthor(hidden: Set<String>): Boolean {
    if (hidden.isEmpty()) return false
    if (musicArtistKey(authorId, authorName ?: author) in hidden) return true
    return listOf(authorName, author).any { !it.isNullOrBlank() && it.trim().lowercase() in hidden }
}

internal fun ArtistDetails.isHiddenArtist(hidden: Set<String>): Boolean {
    if (hidden.isEmpty()) return false
    if (musicArtistKey(channelId.takeIf { it.isNotBlank() }, name) in hidden) return true
    val lowered = name.trim().lowercase()
    return lowered.isNotEmpty() && lowered in hidden
}

internal fun MusicTrack.toMusicSignal(pct: Double): MusicSignal {
    val primary = artists.firstOrNull()
    return MusicSignal(
        trackId = videoId,
        artistKey = primaryArtistKey(),
        artistDisplay = (primary?.name ?: artist).trim(),
        percentPlayed = pct,
        title = title,
        thumbnail = thumbnailUrl,
        album = album,
        albumId = albumId.orEmpty(),
        year = year ?: 0,
    )
}

/** Fork: the brain's read-only answer to [MusicBrainEngine.trackSignals]. */
internal data class MusicTrackSignals(
    val plays: Map<String, Int> = emptyMap(),
    val lastPlayedAt: Map<String, Long> = emptyMap(),
    val artistSkips: Map<String, Int> = emptyMap(),
    val restedTracks: Set<String> = emptySet(),
)
