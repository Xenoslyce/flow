package io.github.aedev.flow.data.scrobble.history

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.aedev.flow.data.local.TakeoutLike
import io.github.aedev.flow.data.local.TakeoutWatch
import io.github.aedev.flow.data.local.dao.LedgerGenerationDao
import io.github.aedev.flow.data.local.entity.ImportLedgerOperationEntity
import io.github.aedev.flow.data.recommendation.music.FavouriteArtistCatalog
import io.github.aedev.flow.data.recommendation.music.ImportedPlay
import io.github.aedev.flow.data.recommendation.music.ImportedSongRecall
import io.github.aedev.flow.data.recommendation.music.ImportedTrack
import io.github.aedev.flow.data.recommendation.music.MusicBrain
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.MusicBrainImport
import io.github.aedev.flow.data.scrobble.AccountHistoryPage
import io.github.aedev.flow.data.scrobble.exactArtist
import io.github.aedev.flow.data.scrobble.findScrobbledSong
import io.github.aedev.flow.data.scrobble.matchKey
import io.github.aedev.flow.data.scrobble.searchInRounds
import io.github.aedev.flow.di.ApplicationScope
import io.github.aedev.flow.utils.PerformanceDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Destructive batch removal gate (ULTRA-044 review): stays false until a no-op ledger rebuild
 * reproduces normal learning exactly and row deletion/fingerprint save commit as one generation.
 */
internal const val LEDGER_DESTRUCTIVE_REMOVAL_ENABLED = false

sealed interface HistoryImportState {
    data object Idle : HistoryImportState

    data object Reading : HistoryImportState

    /** Paging a signed-in account's scrobbles (fork, Milestone 2 A0). */
    data class Fetching(
        val page: Int,
        val pages: Int,
    ) : HistoryImportState

    data class Matching(
        val done: Int,
        val total: Int,
    ) : HistoryImportState

    data class Done(
        val result: HistoryImportResult,
    ) : HistoryImportState

    data object Failed : HistoryImportState
}

/** What one import taught the music engine. */
data class HistoryImportResult(
    val plays: Int,
    val known: Int,
    val songs: Int,
    val artists: Int,
    val loved: Int,
    val unreadable: Int,
    /** Some account pages never arrived; importing again fetches the rest. */
    val partial: Boolean = false,
)

/**
 * Fork: teaches the music engine listening history from Last.fm exports and from a Google Takeout's
 * YouTube Music plays and likes, through [MusicBrainImport].
 */
@Singleton
class ListeningHistoryImport
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @ApplicationScope private val scope: CoroutineScope,
        private val engine: MusicBrainEngine,
        private val catalog: FavouriteArtistCatalog,
        private val ledgerDao: io.github.aedev.flow.data.local.dao.ImportedListenDao,
        private val generationDao: LedgerGenerationDao,
        private val songRecall: ImportedSongRecall? = null,
    ) {
        private val prints = ListenFingerprintStore(context)
        private val generationWriter = LedgerGenerationWriter(generationDao, prints.generationFiles())
        private val lock = Mutex()
        private val _state = MutableStateFlow<HistoryImportState>(HistoryImportState.Idle)
        val state: StateFlow<HistoryImportState> = _state.asStateFlow()

        /** Runs on past the screen that started it, since matching songs can take minutes. */
        fun startLastFm(uris: List<Uri>) {
            if (uris.isEmpty() || lock.isLocked) return
            scope.launch { importLastFm(uris) }
        }

        /** A signed-in account's whole history, paged from the service (fork, Milestone 2 A0). */
        fun startAccount(pageOf: suspend (loved: Boolean, page: Int) -> Result<AccountHistoryPage>) {
            if (lock.isLocked) return
            scope.launch {
                importWith(HistoryImportState.Fetching(0, 0)) {
                    val fetched = fetchAccountHistory(pageOf, { page, pages -> _state.value = HistoryImportState.Fetching(page, pages) })
                    if (fetched.batch.listens.isEmpty() && fetched.batch.likes.isEmpty()) throw IllegalStateException("Nothing read")
                    learn(fetched.batch, searchSongs = true).copy(partial = !fetched.complete)
                }
            }
        }

        private suspend fun importLastFm(uris: List<Uri>) =
            importWith(HistoryImportState.Reading) { learn(withContext(Dispatchers.IO) { readLastFm(uris) }, searchSongs = true) }

        private suspend fun importWith(
            first: HistoryImportState,
            run: suspend () -> HistoryImportResult,
        ) = lock.withLock {
            _state.value = first
            _state.value =
                try {
                    HistoryImportState.Done(run())
                } catch (e: CancellationException) {
                    _state.value = HistoryImportState.Idle
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Last.fm history import failed", e)
                    HistoryImportState.Failed
                }
        }

        /** YouTube Music plays and likes from a Takeout; returns how many plays the engine learned. */
        internal suspend fun learnTakeout(
            watches: List<TakeoutWatch>,
            likes: List<TakeoutLike>,
        ): Int {
            if (watches.isEmpty() && likes.isEmpty()) return 0
            return lock.withLock {
                val batch = HistoryBatch()
                watches.mapTo(batch.listens) {
                    ImportedListen(
                        it.channelName,
                        it.title,
                        it.watchedAt,
                        HistorySource.YOUTUBE_MUSIC,
                        it.videoId,
                        it.channelId.ifBlank { null },
                    )
                }
                likes.mapTo(batch.likes) {
                    ImportedLike(
                        it.channelName,
                        it.title,
                        it.likedAt,
                        HistorySource.YOUTUBE_MUSIC,
                        it.videoId,
                        it.channelId.ifBlank { null },
                    )
                }
                learn(batch, searchSongs = false).plays
            }
        }

        private fun readLastFm(uris: List<Uri>): HistoryBatch {
            val batch = HistoryBatch()
            val reader = LastFmHistoryReader(batch)
            for (uri in uris) {
                val opened = context.contentResolver.openInputStream(uri)
                if (opened == null) {
                    batch.unreadable++
                    continue
                }
                opened.use { reader.read(displayName(uri), it) }
            }
            reader.finish()
            return batch
        }

        /**
         * Settles an interrupted earlier import before anything new is learned (ULTRA-038):
         * a journal whose fingerprints never landed means the merge may be half-applied, so the
         * brain rolls back to the journal snapshot and this batch dedupes from clean state.
         * A corrupt journal or an unreadable snapshot fails closed (ULTRA-044 review): the journal
         * and ledger stay untouched for a later recovery instead of being overwritten by a new learn.
         */
        private suspend fun recoverInterruptedImport(): Boolean {
            val state = prints.readJournalState()
            if (state is ListenFingerprintStore.JournalState.Absent) return true
            if (state is ListenFingerprintStore.JournalState.Corrupt) {
                Log.e(TAG, "import journal unreadable; refusing new learning to preserve recovery")
                return false
            }
            val journal = (state as ListenFingerprintStore.JournalState.Valid).journal
            val current = prints.current()
            return when (importRecovery(journal, current)) {
                ImportRecovery.NONE -> {
                    true
                }

                ImportRecovery.DISCARD_JOURNAL -> {
                    Log.i(TAG, "import journal already applied; discarding")
                    prints.clearJournal()
                    true
                }

                ImportRecovery.RESTORE_SNAPSHOT -> {
                    Log.w(TAG, "interrupted import found; restoring journal snapshot before learning")
                    if (engine.restoreBrainSnapshot(journal.brainSnapshot)) {
                        prints.clearJournal()
                        true
                    } else {
                        Log.e(TAG, "journal snapshot unreadable; keeping journal for the next retry")
                        false
                    }
                }
            }
        }

        private suspend fun learn(
            batch: HistoryBatch,
            searchSongs: Boolean,
        ): HistoryImportResult {
            if (!recoverInterruptedImport()) {
                throw IllegalStateException("interrupted import recovery failed; journal kept")
            }
            val now = System.currentTimeMillis()
            val cache = HistoryKeyCache()
            val earlier = prints.current().takeIf { it.importedPlays <= engine.totalPlays() } ?: ListenFingerprints()
            val own = HistoryLearning.ownPlays(engine.ownTrackPlays(), cache)
            val history = withContext(Dispatchers.Default) { HistoryDedupe.dedupe(batch.listens, earlier, own, now, cache) }
            if (history.listens.isEmpty() && batch.likes.isEmpty()) {
                return HistoryImportResult(0, history.known, 0, 0, 0, batch.unreadable)
            }
            val plays = HistoryLearning.plays(history)
            val brain = withContext(Dispatchers.Default) { MusicBrainImport.replay(plays, now) }
            val steps = ArrayList<ImportStepPayload>()
            val knownTracks = HistoryLearning.knownTracks(history)
            MusicBrainImport.addTracks(brain, knownTracks)
            if (knownTracks.isNotEmpty()) {
                steps += ImportStepPayload(kind = ImportStepPayload.KIND_TRACKS, tracks = knownTracks.map { it.toPayload() })
            }
            for (like in batch.likes) {
                val artistKey = HistoryLearning.engineArtistKey(like.artist, like.artistId)
                val display = HistoryKeys.displayArtist(like.artist)
                MusicBrainImport.markLiked(brain, artistKey, display)
                steps += ImportStepPayload(kind = ImportStepPayload.KIND_LIKE, artistKey = artistKey, display = display)
            }
            var songs = 0
            var artists = 0
            if (searchSongs) {
                val candidates = HistoryLearning.songCandidates(history, batch.likes, cache)
                val artistNames = HistoryLearning.artistCandidates(brain).size
                val total = candidates.size + artistNames
                songs = findSongs(brain, candidates, total, steps)
                artists = findArtists(brain, done = candidates.size, total = total, steps = steps)
            }
            // Write-ahead (ULTRA-038): journal the delta + brain snapshot before merging, so a
            // crash between merge and fingerprint save recovers by restore-and-retry instead of
            // teaching the same plays twice (Last.fm plays carry no videoId for the own-plays check).
            // The same pre-merge snapshot seeds the ledger base on the first ledgered batch,
            // including a likes-only batch (ULTRA-044 review).
            val batchId =
                java.util.UUID
                    .randomUUID()
                    .toString()
            val ledgerRows =
                ImportedListenLedger.listenRows(batchId, history.listens) +
                    ImportedListenLedger.likeRows(batchId, batch.likes)
            val snapshot = engine.brainSnapshotBytes()
            if (history.listens.isNotEmpty()) {
                val delta = LongArray(history.keys.size) { ListenFingerprints.of(history.keys[it], history.listens[it].atMs) }
                prints.writeJournal(ImportJournal(delta, snapshot))
            }
            if (ledgerRows.isNotEmpty()) {
                runCatching {
                    val base = prints.baseSnapshot() ?: snapshot.also { prints.saveBaseSnapshot(it) }
                    generationWriter.ensureEpoch(base, prints.encodePrints(prints.current()))
                }.onFailure {
                    if (it is CancellationException) throw it
                    Log.w(TAG, "ledger epoch not initialized", it)
                }
            }
            val mergeNowMs = System.currentTimeMillis()
            val payload =
                ImportOperationPayload(
                    replayNowMs = now,
                    mergeNowMs = mergeNowMs,
                    listens = plays.map { it.toPayload() },
                    steps = steps,
                )
            engine.mergeImportedHistory(brain, mergeNowMs)
            val newPrints = earlier.plus(history.keys, history.listens)
            prints.save(newPrints)
            prints.clearJournal()
            // Ledger rows and the versioned import operation land after the fingerprint save
            // (ULTRA-044): a crash in between leaves a pre-lineage batch the brain learned but
            // removal cannot see — disclosed, never guessed. Missing operation payloads make
            // removal refuse rather than replay guesses.
            runCatching {
                if (ledgerRows.isNotEmpty()) {
                    ledgerDao.insertAll(ledgerRows)
                    val sequence = generationDao.maxSequence() + 1L
                    generationDao.upsertOperation(
                        ImportLedgerOperationEntity(
                            batchId = batchId,
                            sequence = sequence,
                            schemaVersion = ImportOperationPayload.CURRENT_VERSION,
                            replayNowMs = now,
                            mergeNowMs = mergeNowMs,
                            payloadJson = payload.encode(),
                            committedAtMs = mergeNowMs,
                        ),
                    )
                }
            }.onFailure {
                if (it is CancellationException) throw it
                Log.w(TAG, "import ledger rows not saved", it)
            }
            runCatching {
                val epoch = generationDao.current()?.epoch
                if (epoch != null) {
                    generationWriter.commit(
                        brainBytes = engine.brainSnapshotBytes(),
                        fingerprintsBytes = prints.encodePrints(newPrints),
                        expectedEpoch = epoch,
                    )
                }
            }.onFailure {
                if (it is CancellationException) throw it
                Log.w(TAG, "ledger generation not committed", it)
            }
            songRecall?.rebuild()
            return HistoryImportResult(history.listens.size, history.known, songs, artists, batch.likes.size, batch.unreadable)
        }

        /** Imported batches available for review/removal, oldest first (ULTRA-044). */
        suspend fun importedBatches() =
            ledgerDao.batchSummaries().filter {
                it.batchId != io.github.aedev.flow.data.recommendation.music.NativeListenLedger.NATIVE_BATCH
            }

        /**
         * Removes one imported batch by replaying the surviving ledger from the committed
         * generation base: imports through their stored detached-brain payloads and merge clocks,
         * native events through the live reducers, then committing a new generation pointer with
         * the row deletion and operation tombstone in one transaction (ULTRA-044 generation
         * writer). Missing/unsupported payloads, a corrupt generation or a stale epoch fail closed.
         *
         * HELD: the gate stays off until review of the generation writer and golden replay
         * equivalence; the UI may list batches while removal returns false.
         */
        suspend fun removeImportedBatch(batchId: String): Boolean =
            lock.withLock {
                if (!LEDGER_DESTRUCTIVE_REMOVAL_ENABLED) {
                    Log.w(TAG, "batch removal is held pending review of the ledger generation writer (batch $batchId)")
                    return@withLock false
                }
                removeImportedBatchWithGeneration(batchId)
            }

        internal suspend fun removeImportedBatchWithGeneration(batchId: String): Boolean {
            if (batchId.isBlank() || batchId == io.github.aedev.flow.data.recommendation.music.NativeListenLedger.NATIVE_BATCH) return false
            val inspection = generationWriter.inspect()
            if (inspection !is GenerationInspection.Valid) {
                val reason = (inspection as? GenerationInspection.Corrupt)?.reason ?: "absent"
                Log.w(TAG, "ledger generation unusable ($reason); refusing removal of $batchId")
                return false
            }
            val generation = inspection.entity
            if (ledgerDao.countInBatch(batchId) == 0) return false
            val operation =
                generationDao.operation(batchId) ?: run {
                    Log.w(TAG, "batch $batchId has no replay operation; refusing removal")
                    return false
                }
            if (operation.removedAtMs != null) return false
            val base =
                inspection.baseBytes ?: run {
                    Log.w(TAG, "ledger epoch has no base snapshot; refusing removal")
                    return false
                }
            val beforeBrain = engine.brainSnapshotBytes()
            val beforePrints = prints.decodePrints(inspection.fingerprintsBytes)
            return try {
                val remainingEvents =
                    ledgerDao
                        .allEvents()
                        .filter { it.batchId != batchId }
                        .map { event ->
                            if (event.artistKey == null) {
                                event.copy(artistKey = HistoryLearning.engineArtistKey(event.artist, event.artistId))
                            } else {
                                event
                            }
                        }
                val remainingOps =
                    generationDao
                        .operations()
                        .filter { it.batchId != batchId && it.removedAtMs == null }
                val rebuiltBytes = engine.replayLedgerToBytes(base, remainingEvents, remainingOps) ?: return false
                val newPrints = ImportedListenLedger.fingerprintsOf(remainingEvents)
                if (!engine.adoptBrainBytes(rebuiltBytes)) return false
                try {
                    prints.save(newPrints)
                    generationWriter.commit(
                        brainBytes = rebuiltBytes,
                        fingerprintsBytes = prints.encodePrints(newPrints),
                        expectedEpoch = generation.epoch,
                        removedBatchId = batchId,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    runCatching { engine.adoptBrainBytes(beforeBrain) }
                    beforePrints?.let { runCatching { prints.save(it) } }
                    throw e
                }
                Log.i(TAG, "removed imported batch $batchId (${remainingEvents.size} events remain)")
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "batch removal failed; restoring brain", e)
                runCatching { engine.adoptBrainBytes(beforeBrain) }
                beforePrints?.let { runCatching { prints.save(it) } }
                false
            }
        }

        private suspend fun findSongs(
            brain: MusicBrain,
            candidates: List<SongCandidate>,
            total: Int,
            steps: MutableList<ImportStepPayload>,
        ): Int {
            val done = AtomicInteger()
            val found =
                withContext(PerformanceDispatcher.networkIO) {
                    searchInRounds(candidates) { candidate ->
                        val artist = HistoryKeys.displayArtist(candidate.artist)
                        val track = findScrobbledSong(artist, candidate.title)
                        _state.value = HistoryImportState.Matching(done.incrementAndGet(), total)
                        val credit = track?.artists?.firstOrNull { it.name.matchKey() == artist.matchKey() }
                        track?.let { FoundSong(it.videoId, it.title, credit?.id, credit?.name ?: artist, it.thumbnailUrl) }
                    }
                }
            val tracks = HistoryLearning.tracks(candidates, found)
            candidates.zip(found).forEach { (candidate, song) ->
                if (song?.artistId != null && HistoryLearning.sameSong(candidate, song)) {
                    val from = HistoryLearning.engineArtistKey(candidate.artist, null)
                    MusicBrainImport.rekeyArtist(brain, from, song.artistId, song.artistName)
                    steps +=
                        ImportStepPayload(kind = ImportStepPayload.KIND_REKEY, from = from, to = song.artistId, display = song.artistName)
                }
            }
            MusicBrainImport.addTracks(brain, tracks)
            if (tracks.isNotEmpty()) {
                steps += ImportStepPayload(kind = ImportStepPayload.KIND_TRACKS, tracks = tracks.map { it.toPayload() })
            }
            return tracks.size
        }

        private suspend fun findArtists(
            brain: MusicBrain,
            done: Int,
            total: Int,
            steps: MutableList<ImportStepPayload>,
        ): Int {
            val names = HistoryLearning.artistCandidates(brain)
            val searched = AtomicInteger(done)
            val found =
                withContext(PerformanceDispatcher.networkIO) {
                    searchInRounds(names) { name ->
                        catalog.exactArtist(name).also { _state.value = HistoryImportState.Matching(searched.incrementAndGet(), total) }
                    }
                }
            var rekeyed = 0
            names.zip(found).forEach { (name, artist) ->
                if (artist == null) return@forEach
                val from = HistoryLearning.engineArtistKey(name, null)
                MusicBrainImport.rekeyArtist(brain, from, artist.id, artist.name)
                steps += ImportStepPayload(kind = ImportStepPayload.KIND_REKEY, from = from, to = artist.id, display = artist.name)
                rekeyed++
            }
            return rekeyed
        }

        private fun ImportedPlay.toPayload() =
            ImportPlayPayload(
                artistKey = artistKey,
                artistDisplay = artistDisplay,
                atMs = atMs,
                percent = percent,
                trackId = trackId,
                title = title,
                thumbnail = thumbnail,
            )

        private fun ImportedTrack.toPayload() =
            ImportTrackPayload(
                trackId = trackId,
                title = title,
                artistKey = artistKey,
                artistDisplay = artistDisplay,
                thumbnail = thumbnail,
                stamps = stamps,
                historyPlays = history?.plays ?: 0,
                historyFirstPlayedMs = history?.firstPlayedMs ?: 0L,
                historyLastPlayedMs = history?.lastPlayedMs ?: 0L,
                historyBurstPlays = history?.burstPlays ?: 0,
                historyBurstStartMs = history?.burstStartMs ?: 0L,
            )

        private fun displayName(uri: Uri): String =
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }.getOrNull() ?: uri.lastPathSegment.orEmpty()

        private companion object {
            const val TAG = "ListeningHistoryImport"
        }
    }

/** For BackupRepository, which Hilt does not build. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface ListeningHistoryEntryPoint {
    fun listeningHistoryImport(): ListeningHistoryImport
}
