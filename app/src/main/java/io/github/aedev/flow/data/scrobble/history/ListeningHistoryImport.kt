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
import io.github.aedev.flow.data.recommendation.music.FavouriteArtistCatalog
import io.github.aedev.flow.data.recommendation.music.MusicBrain
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.MusicBrainImport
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
    ) {
        private val prints = ListenFingerprintStore(context)
        private val lock = Mutex()
        private val _state = MutableStateFlow<HistoryImportState>(HistoryImportState.Idle)
        val state: StateFlow<HistoryImportState> = _state.asStateFlow()

        /** Runs on past the screen that started it, since matching songs can take minutes. */
        fun startLastFm(uris: List<Uri>) {
            if (uris.isEmpty() || lock.isLocked) return
            scope.launch { importLastFm(uris) }
        }

        private suspend fun importLastFm(uris: List<Uri>) =
            lock.withLock {
                _state.value = HistoryImportState.Reading
                _state.value =
                    try {
                        val batch = withContext(Dispatchers.IO) { readLastFm(uris) }
                        HistoryImportState.Done(learn(batch, searchSongs = true))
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
            val brain = withContext(Dispatchers.Default) { MusicBrainImport.replay(HistoryLearning.plays(history), now) }
            for (like in batch.likes) {
                MusicBrainImport.markLiked(
                    brain,
                    HistoryLearning.engineArtistKey(like.artist, like.artistId),
                    HistoryKeys.displayArtist(like.artist),
                )
            }
            var songs = 0
            var artists = 0
            if (searchSongs) {
                val candidates = HistoryLearning.songCandidates(history, batch.likes, cache)
                val artistNames = HistoryLearning.artistCandidates(brain).size
                val total = candidates.size + artistNames
                songs = findSongs(brain, candidates, total)
                artists = findArtists(brain, done = candidates.size, total = total)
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
                    if (ledgerDao.countAll() == 0) prints.saveBaseSnapshot(snapshot)
                }.onFailure {
                    if (it is CancellationException) throw it
                    Log.w(TAG, "ledger base snapshot not saved", it)
                }
            }
            engine.mergeImportedHistory(brain)
            prints.save(earlier.plus(history.keys, history.listens))
            prints.clearJournal()
            // Ledger rows land after the fingerprint save (ULTRA-044): a crash in between leaves
            // a pre-lineage batch the brain learned but removal cannot see — disclosed, never guessed.
            runCatching {
                if (ledgerRows.isNotEmpty()) ledgerDao.insertAll(ledgerRows)
            }.onFailure {
                if (it is CancellationException) throw it
                Log.w(TAG, "import ledger rows not saved", it)
            }
            return HistoryImportResult(history.listens.size, history.known, songs, artists, batch.likes.size, batch.unreadable)
        }

        /** Imported batches available for review/removal, oldest first (ULTRA-044). */
        suspend fun importedBatches() =
            ledgerDao.batchSummaries().filter {
                it.batchId != io.github.aedev.flow.data.recommendation.music.NativeListenLedger.NATIVE_BATCH
            }

        /**
         * Removes one imported batch by rebuilding from the ledger base snapshot plus every
         * surviving event — imports AND native learning, replayed in ledger order (ULTRA-044 v2),
         * so native taste accrued after the base survives removal.
         *
         * HELD (ULTRA-044 review): destructive removal stays refused until the ledger generation
         * writer ships. Replay from the base currently learns listens as native signals instead of
         * re-running the import merge, so a no-op rebuild does not yet reproduce the original
         * learning semantics, and a failure after row deletion can lose lineage. The UI may still
         * list batches; removal returns false until the rewrite lands.
         */
        suspend fun removeImportedBatch(batchId: String): Boolean =
            lock.withLock {
                if (!LEDGER_DESTRUCTIVE_REMOVAL_ENABLED) {
                    Log.w(TAG, "batch removal is held pending the ledger generation writer (batch $batchId)")
                    return@withLock false
                }
                val base =
                    prints.baseSnapshot() ?: run {
                        Log.w(TAG, "no ledger base snapshot; batch $batchId predates the ledger")
                        return@withLock false
                    }
                if (ledgerDao.countInBatch(batchId) == 0) return@withLock false
                val before = engine.brainSnapshotBytes()
                try {
                    val remaining =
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
                    if (!engine.rebuildFromLedger(base, remaining)) return@withLock false
                    ledgerDao.deleteBatch(batchId)
                    prints.save(ImportedListenLedger.fingerprintsOf(remaining))
                    Log.i(TAG, "removed imported batch $batchId (${remaining.size} events remain)")
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "batch removal failed; restoring brain", e)
                    runCatching { engine.restoreBrainSnapshot(before) }
                    false
                }
            }

        private suspend fun findSongs(
            brain: MusicBrain,
            candidates: List<SongCandidate>,
            total: Int,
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
                    MusicBrainImport.rekeyArtist(
                        brain,
                        HistoryLearning.engineArtistKey(candidate.artist, null),
                        song.artistId,
                        song.artistName,
                    )
                }
            }
            MusicBrainImport.addTracks(brain, tracks)
            return tracks.size
        }

        private suspend fun findArtists(
            brain: MusicBrain,
            done: Int,
            total: Int,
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
                MusicBrainImport.rekeyArtist(brain, HistoryLearning.engineArtistKey(name, null), artist.id, artist.name)
                rekeyed++
            }
            return rekeyed
        }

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
