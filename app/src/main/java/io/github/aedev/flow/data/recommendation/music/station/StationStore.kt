package io.github.aedev.flow.data.recommendation.music.station

import android.util.Log
import io.github.aedev.flow.data.local.dao.MusicStationDao
import io.github.aedev.flow.data.local.entity.MusicStationEntity
import io.github.aedev.flow.data.local.entity.MusicStationFeedbackEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

internal class StationStorageException(
    cause: Exception,
) : Exception("Station storage unavailable", cause)

/**
 * Room owns station state in the running profile. This store is the only writer. Hold the lock
 * across cold reads and writes so an older read cannot replace a newer commit. A failed read may
 * look idle to an observer, but may never serve as the starting point for a write.
 */
@Singleton
class StationStore
    @Inject
    constructor(
        private val dao: MusicStationDao,
    ) {
        /** Whether a station is running, as the row says; false when there is no row or it cannot be read. */
        val active: Flow<Boolean>
            get() = dao.activeFlow().map { it == true }.catch { emit(false) }

        private val mutex = Mutex()
        private var cached: StationState? = null

        private suspend fun readLocked(): StationState =
            cached ?: required { dao.station()?.toState() ?: StationState() }.also { cached = it }

        suspend fun current(): StationState =
            try {
                mutex.withLock { readLocked() }
            } catch (_: StationStorageException) {
                StationState()
            }

        suspend fun update(transform: (StationState) -> StationState): StationState =
            mutex.withLock {
                val previous = readLocked()
                val next = transform(previous)
                if (next !== previous) commitLocked(next) { dao.upsertStation(it) }
                next
            }

        /** The feedback and reserve must agree even if the second write fails. */
        internal suspend fun ban(
            key: String,
            videoId: String,
        ): Boolean =
            try {
                mutex.withLock {
                    val state = readLocked()
                    if (!state.active || key !in state.emitted) return@withLock false
                    val next = state.copy(pending = state.pending.filterNot { it.songKey() == key })
                    commitLocked(next) { dao.banAndSave(key, videoId, System.currentTimeMillis(), it) }
                    true
                }
            } catch (_: StationStorageException) {
                false
            }

        private suspend fun commitLocked(
            next: StationState,
            write: suspend (MusicStationEntity) -> Unit,
        ) {
            // Room may commit just before cancellation reaches the caller. Re-read on any uncertain outcome.
            cached = null
            required { write(next.toEntity()) }
            cached = next
        }

        /** A failed lookup cannot safely be treated as an empty list of bans. */
        suspend fun bannedKeys(): Set<String> = required { dao.bannedKeys().toHashSet() }

        suspend fun feedback(keys: Collection<String>): Map<String, MusicStationFeedbackEntity> =
            stationRead { dao.feedback(keys).associateBy { it.songKey } }.getOrDefault(emptyMap())

        suspend fun record(
            songKey: String,
            videoId: String,
            skip: Int = 0,
            like: Int = 0,
            ban: Boolean = false,
        ): Boolean =
            try {
                required { dao.record(songKey, videoId, skip, like, ban, System.currentTimeMillis()) }
                true
            } catch (_: StationStorageException) {
                false
            }

        private suspend fun <T> required(block: suspend () -> T): T {
            val context = currentCoroutineContext()
            context.ensureActive()
            try {
                return block().also { context.ensureActive() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                context.ensureActive()
                Log.w(TAG, "Station storage unavailable: ${failure.javaClass.simpleName}")
                throw StationStorageException(failure)
            }
        }

        private companion object {
            const val TAG = "StationStore"
        }
    }

internal val StationJson = Json { ignoreUnknownKeys = true }

private val SeedList = ListSerializer(StationSeed.serializer())
private val TrackList = ListSerializer(StationTrack.serializer())
private val KeyList = ListSerializer(String.serializer())

/** One column read back; a column that no longer parses reads as its empty value, not as a lost row. */
private fun <T> decode(
    serializer: KSerializer<T>,
    raw: String,
    empty: T,
): T =
    try {
        StationJson.decodeFromString(serializer, raw)
    } catch (_: SerializationException) {
        empty
    } catch (_: IllegalArgumentException) {
        empty
    }

internal fun MusicStationEntity.toState(): StationState =
    StationState(
        seeds = decode(SeedList, seeds, emptyList()),
        depth = depth,
        weights = decode(StationWeights.serializer(), weights, StationWeights()),
        filledDepth = filledDepth,
        pending = decode(TrackList, pending, emptyList()),
        emitted = decode(KeyList, emitted, emptyList()),
        recentArtists = decode(KeyList, recentArtists, emptyList()),
        active = active,
        startedAt = startedAt,
        updatedAt = updatedAt,
    )

internal fun StationState.toEntity(): MusicStationEntity =
    MusicStationEntity(
        seeds = StationJson.encodeToString(SeedList, seeds),
        depth = depth,
        weights = StationJson.encodeToString(StationWeights.serializer(), weights),
        filledDepth = filledDepth,
        pending = StationJson.encodeToString(TrackList, pending),
        emitted = StationJson.encodeToString(KeyList, emitted),
        recentArtists = StationJson.encodeToString(KeyList, recentArtists),
        active = active,
        startedAt = startedAt,
        updatedAt = updatedAt,
    )
