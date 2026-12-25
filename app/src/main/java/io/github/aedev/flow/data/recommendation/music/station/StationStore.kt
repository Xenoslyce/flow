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
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The station row and its feedback, kept in Room (OMEGA 10.5, 10.6) in the running profile's
 * database. A row that fails to read comes back as no station rather than an error, but never as the
 * starting point of a write (ULTRA-003, from the Dec 12 review): an update over an unread row writes
 * nothing. Cold reads and writes hold the store's own lock, so an older read can't replace a newer
 * commit, and a write that failed or was cut short leaves the cache empty so the next read asks Room.
 *
 * This store is the row's only writer, so after the first read it keeps the row in memory: a skip,
 * a like or a refill no longer decodes the row's JSON (about 70 KB for a full reserve) to read it.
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

        @Volatile private var cached: StationState? = null
        private val lock = Mutex()

        /** Fork (ULTRA-003): the row could not be read, so nothing may be written on top of it. */
        private class Unreadable : Exception()

        /** The cached row's update stamp, readable without suspension for delayed-stop targeting. */
        fun cachedUpdatedAtOrNull(): Long? = cached?.updatedAt

        suspend fun current(): StationState {
            cached?.let { return it }
            return try {
                lock.withLock { readLocked() }
            } catch (_: Unreadable) {
                StationState()
            }
        }

        private suspend fun readLocked(): StationState {
            cached?.let { return it }
            val read =
                try {
                    dao.station()?.toState() ?: StationState()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Not kept: a read that failed once may work next time.
                    Log.w(TAG, "Station row was not read: ${e.message}")
                    throw Unreadable()
                }
            // A caller cancelled while the row was read does not get to cache it (ULTRA-002).
            currentCoroutineContext().ensureActive()
            cached = read
            return read
        }

        /**
         * Applies [transform] to the station, caches it and writes it. A caller cancelled before the
         * cache is set changes nothing; one cancelled during or right after the write stops there, so
         * it never goes on to a second mutation (ULTRA-002). What the cache holds after a write that
         * failed or was cut short is ULTRA-003's to settle.
         */
        suspend fun update(transform: (StationState) -> StationState): StationState = commit(transform) { dao.upsertStation(it) }

        /** Fork (ULTRA-003): bans [songKey] and saves [transform]'s station in one transaction. */
        suspend fun ban(
            songKey: String,
            videoId: String,
            transform: (StationState) -> StationState,
        ): StationState = commit(transform) { dao.banAndSave(songKey, videoId, System.currentTimeMillis(), it) }

        private suspend fun commit(
            transform: (StationState) -> StationState,
            write: suspend (MusicStationEntity) -> Unit,
        ): StationState =
            lock.withLock {
                val previous =
                    try {
                        readLocked()
                    } catch (_: Unreadable) {
                        return@withLock StationState()
                    }
                val next = transform(previous)
                currentCoroutineContext().ensureActive()
                // Room may commit just before a cancel reaches here; until the write is known, the next read asks Room.
                cached = null
                try {
                    write(next.toEntity())
                    cached = next
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Station row was not saved: ${e.message}")
                }
                currentCoroutineContext().ensureActive()
                next
            }

        /** Song keys banned from every station. */
        suspend fun bannedKeys(): Set<String> = runSuspendCatching { dao.bannedKeys().toHashSet() }.getOrDefault(emptySet())

        /** The feedback rows for [keys], by song key. */
        suspend fun feedback(keys: Collection<String>): Map<String, MusicStationFeedbackEntity> =
            runSuspendCatching { dao.feedback(keys).associateBy { it.songKey } }.getOrDefault(emptyMap())

        suspend fun record(
            songKey: String,
            videoId: String,
            skip: Int = 0,
            like: Int = 0,
            ban: Boolean = false,
        ) {
            currentCoroutineContext().ensureActive()
            try {
                dao.record(songKey, videoId, skip, like, ban, System.currentTimeMillis())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Station feedback was not saved: ${e.message}")
            }
            // A cancelled ban stops after its first write instead of going on to the next one.
            currentCoroutineContext().ensureActive()
        }

        private companion object {
            const val TAG = "StationStore"
        }
    }

/**
 * [candidates]' stored feedback re-keyed to each candidate's current song key. A candidate's legacy
 * key reads its row too, so feedback written before the key kept recording qualifiers still counts;
 * where both rows exist their skips add and either like lifts the song.
 */
internal fun stationFeedback(
    candidates: List<StationCandidate>,
    rows: Map<String, MusicStationFeedbackEntity>,
): Pair<Map<String, Int>, Set<String>> {
    val skips = HashMap<String, Int>()
    val likes = HashSet<String>()
    for (candidate in candidates) {
        var total = 0
        for (key in candidate.track.stationSongKeys()) {
            val row = rows[key] ?: continue
            total += row.skips
            if (row.likes > 0) likes += candidate.key
        }
        if (total > 0) skips[candidate.key] = total
    }
    return skips to likes
}

internal val StationJson = Json { ignoreUnknownKeys = true }

/** Pending payload writes its schema version explicitly; legacy rows without it read as v1. */
private val PendingJson =
    Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

private const val PENDING_SCHEMA_VERSION = 1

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

/**
 * The pending column's payload: the reserve a refill draws from, plus the songs already handed
 * to the queue that have not played yet (ULTRA-025). The column predates the split and held a
 * bare reserve list; that shape still reads, as a reserve with nothing offered.
 */
@Serializable
private data class PendingRow(
    val reserve: List<StationTrack> = emptyList(),
    val offered: List<StationTrack> = emptyList(),
    val version: Int = PENDING_SCHEMA_VERSION,
)

private fun decodePending(raw: String): PendingRow {
    try {
        val row = PendingJson.decodeFromString(PendingRow.serializer(), raw)
        // A future payload shape is not guessed at; the column reads empty so the station rebuilds.
        return if (row.version == PENDING_SCHEMA_VERSION) row else PendingRow()
    } catch (_: SerializationException) {
    } catch (_: IllegalArgumentException) {
    }
    val reserve =
        try {
            PendingJson.decodeFromString(TrackList, raw)
        } catch (_: SerializationException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    return PendingRow(reserve = reserve)
}

internal fun MusicStationEntity.toState(): StationState {
    val pendingRow = decodePending(pending)
    return StationState(
        seeds = decode(SeedList, seeds, emptyList()),
        depth = depth,
        weights = decode(StationWeights.serializer(), weights, StationWeights()),
        filledDepth = filledDepth,
        pending = pendingRow.reserve,
        offered = pendingRow.offered,
        emitted = decode(KeyList, emitted, emptyList()),
        recentArtists = decode(KeyList, recentArtists, emptyList()),
        active = active,
        startedAt = startedAt,
        updatedAt = updatedAt,
    )
}

internal fun StationState.toEntity(): MusicStationEntity =
    MusicStationEntity(
        seeds = StationJson.encodeToString(SeedList, seeds),
        depth = depth,
        weights = StationJson.encodeToString(StationWeights.serializer(), weights),
        filledDepth = filledDepth,
        pending =
            PendingJson.encodeToString(
                PendingRow.serializer(),
                PendingRow(reserve = pending, offered = offered, version = PENDING_SCHEMA_VERSION),
            ),
        emitted = StationJson.encodeToString(KeyList, emitted),
        recentArtists = StationJson.encodeToString(KeyList, recentArtists),
        active = active,
        startedAt = startedAt,
        updatedAt = updatedAt,
    )
