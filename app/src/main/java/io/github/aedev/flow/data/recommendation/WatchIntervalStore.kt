package io.github.aedev.flow.data.recommendation

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

/**
 * Per-edition watched intervals (ULTRA-058). Profile-scoped and device-local: which
 * minutes of which edition were seen is viewing history, never exported or synced.
 * Intervals are stored merged, so repeated recording cannot grow the set without bound.
 */
internal class WatchIntervalStore(
    private val appContext: Context,
    private val injectedDataStore: DataStore<WatchIndex>? = null,
) {
    // Serializes load/record/clear/clearAll including persist: unlocked RMW lost updates
    // and let an older snapshot land on disk after a newer one (ULTRA-058 review).
    private val mutex = Mutex()

    companion object {
        private const val TAG = "FlowNeuroEngine"
        const val MAX_EDITIONS = 2_000
        const val MAX_INTERVALS_PER_EDITION = 512
    }

    @Serializable
    data class StoredInterval(
        val startMs: Long,
        val endMs: Long,
    )

    @Serializable
    data class WatchIndex(
        val editions: Map<String, List<StoredInterval>> = emptyMap(),
    )

    internal object WatchSerializer : Serializer<WatchIndex> {
        override val defaultValue: WatchIndex = WatchIndex()

        override suspend fun readFrom(input: InputStream): WatchIndex =
            try {
                val text = input.bufferedReader().readText()
                if (text.isBlank()) defaultValue else Json { ignoreUnknownKeys = true }.decodeFromString<WatchIndex>(text)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to read watch interval index", e)
                defaultValue
            }

        override suspend fun writeTo(
            t: WatchIndex,
            output: OutputStream,
        ) {
            output.write(Json.encodeToString(t).toByteArray())
        }
    }

    private val watchDataStore: DataStore<WatchIndex> by lazy {
        injectedDataStore ?: DataStoreFactory.create(
            serializer = WatchSerializer,
            produceFile = { ProfileFiles.dataStore(appContext, StoreScope.PROFILE_PRIVATE, "flow_neuro_watch_intervals_v1.json") },
        )
    }

    @Volatile
    private var editions: Map<String, List<WatchInterval>> = emptyMap()

    suspend fun load() {
        mutex.withLock {
            withContext(Dispatchers.IO) {
                try {
                    editions =
                        watchDataStore.data.first().editions.mapValues { (_, stored) ->
                            val valid = stored.mapNotNull { runCatching { WatchInterval(it.startMs, it.endMs) }.getOrNull() }
                            IntervalSets.merge(valid)
                        }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to load watch intervals", e)
                }
            }
        }
    }

    /** Records watched [interval]; false when blank edition or the write did not persist. */
    suspend fun record(
        editionId: String,
        interval: WatchInterval,
    ): Boolean {
        if (editionId.isBlank()) return false
        return mutex.withLock {
            val merged =
                IntervalSets
                    .add(editions[editionId].orEmpty(), interval)
                    .takeLast(MAX_INTERVALS_PER_EDITION)
            val updated = (editions - editionId) + (editionId to merged)
            val capped =
                if (updated.size > MAX_EDITIONS) {
                    updated.entries
                        .toList()
                        .takeLast(MAX_EDITIONS)
                        .associate { it.key to it.value }
                } else {
                    updated
                }
            val previous = editions
            editions = capped
            if (persist(capped)) {
                true
            } else {
                editions = previous
                false
            }
        }
    }

    fun intervals(editionId: String): List<WatchInterval> = editions[editionId].orEmpty()

    suspend fun clear(editionId: String): Boolean {
        return mutex.withLock {
            if (editionId !in editions) return@withLock true
            val updated = editions - editionId
            val previous = editions
            editions = updated
            if (persist(updated)) {
                true
            } else {
                editions = previous
                false
            }
        }
    }

    /** Drops every edition's intervals (used by resetBrain). */
    suspend fun clearAll(): Boolean =
        mutex.withLock {
            val previous = editions
            editions = emptyMap()
            if (persist(emptyMap())) {
                true
            } else {
                editions = previous
                false
            }
        }

    private suspend fun persist(updated: Map<String, List<WatchInterval>>): Boolean {
        val stored =
            WatchIndex(
                updated.mapValues { (_, intervals) ->
                    intervals.map { StoredInterval(it.startMs, it.endMs) }
                },
            )
        return withContext(Dispatchers.IO) {
            try {
                watchDataStore.updateData { stored }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to save watch intervals", e)
                false
            }
        }
    }
}
