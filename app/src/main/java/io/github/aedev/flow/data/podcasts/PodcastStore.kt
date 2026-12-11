package io.github.aedev.flow.data.podcasts

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "PodcastStore"
private const val FILE_NAME = "flow_podcasts_v1.json"
private const val MAX_SUBSCRIPTIONS = 200
private const val MAX_POSITIONS = 500

/** The stored shape. Kept internal: it is a private cache, never a sync or export format. */
@Serializable
internal data class StoredPodcastLibrary(
    val schemaVersion: Int = 1,
    val subscriptions: List<PodcastSubscription> = emptyList(),
    val positions: Map<String, PlaybackPosition> = emptyMap(),
)

/**
 * Followed feeds and their resume positions in one profile-private JSON DataStore. This deliberately
 * avoids a Room schema change: the type is small, read as a whole, and never queried or synced.
 *
 * An episode has a position from the moment it starts playing, so the player can tell an episode
 * from a song by its id ([isEpisode]) and keep its place on its own events, wherever the listener is.
 */
@Singleton
class PodcastStore
    @Inject
    constructor(
        @ApplicationContext private val appContext: Context,
    ) {
        /** Episode ids this run has seen a place for; only grows, so a finished episode stays an episode. */
        private val episodes: MutableSet<String> = ConcurrentHashMap.newKeySet()

        /** Whether [mediaId] is a podcast episode rather than a song: no history, taste or scrobble as music. */
        fun isEpisode(mediaId: String): Boolean = mediaId in episodes

        /** [episode] starts playing from [startPositionMs]: from now on the player keeps its place. */
        suspend fun startEpisode(
            episode: PodcastEpisode,
            startPositionMs: Long,
        ) {
            episodes += episode.id
            savePosition(PlaybackPosition(episode.id, startPositionMs, episode.durationMs, System.currentTimeMillis()))
        }

        /** Where an episode stopped, from the player; played to the end, its place goes so it starts over. */
        suspend fun keepPlace(
            episodeId: String,
            positionMs: Long,
            durationMs: Long,
        ) {
            val position = PodcastResumePolicy.capture(episodeId, durationMs, positionMs, System.currentTimeMillis())
            when {
                position != null -> savePosition(position)
                positionMs > 0L && durationMs > 0L -> clearPosition(episodeId)
            }
        }

        fun subscriptions(): Flow<List<PodcastSubscription>> =
            store.data
                .map { it.subscriptions }
                .catch { error ->
                    Log.e(TAG, "Failed to read podcast subscriptions", error)
                    emit(emptyList())
                }

        fun positions(): Flow<Map<String, PlaybackPosition>> =
            store.data
                .map { it.positions }
                .catch { error ->
                    Log.e(TAG, "Failed to read podcast positions", error)
                    emit(emptyMap())
                }

        suspend fun position(episodeId: String): PlaybackPosition? =
            withContext(Dispatchers.IO) {
                runCatching { store.data.first().positions[episodeId] }
                    .onFailure { Log.e(TAG, "Failed to read podcast position", it) }
                    .getOrNull()
            }

        suspend fun subscribe(subscription: PodcastSubscription) =
            update { current ->
                val key = subscription.feedUrl.trim()
                if (key.isEmpty()) {
                    current
                } else {
                    current.copy(
                        subscriptions =
                            current.subscriptions
                                .filterNot { it.feedUrl.equals(key, ignoreCase = true) }
                                .plus(subscription.copy(feedUrl = key))
                                .take(MAX_SUBSCRIPTIONS),
                    )
                }
            }

        suspend fun unsubscribe(feedUrl: String) =
            update { current ->
                val key = feedUrl.trim()
                current.copy(subscriptions = current.subscriptions.filterNot { it.feedUrl.equals(key, ignoreCase = true) })
            }

        suspend fun savePosition(position: PlaybackPosition) =
            update { current ->
                val id = position.episodeId.trim()
                if (id.isEmpty() || position.positionMs < 0L) {
                    current
                } else {
                    current.copy(positions = capPositions(current.positions + (id to normalizedPosition(id, position))))
                }
            }

        suspend fun clearPosition(episodeId: String) = update { current -> current.copy(positions = current.positions - episodeId) }

        private val store: DataStore<StoredPodcastLibrary> by lazy {
            DataStoreFactory.create(
                serializer = LibrarySerializer,
                corruptionHandler = ReplaceFileCorruptionHandler { StoredPodcastLibrary() },
                produceFile = { ProfileFiles.dataStore(appContext, StoreScope.PROFILE_PRIVATE, FILE_NAME) },
            )
        }

        init {
            // After [store] exists: one read, so a queue restored after a relaunch knows its episodes before the first listen ends.
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                runCatching {
                    episodes +=
                        store.data
                            .first()
                            .positions.keys
                }
            }
        }

        private suspend fun update(transform: (StoredPodcastLibrary) -> StoredPodcastLibrary) {
            withContext(Dispatchers.IO) {
                runCatching { store.updateData { current -> transform(current) } }
                    .onFailure { Log.e(TAG, "Failed to update podcast store", it) }
            }
        }
    }

private object LibrarySerializer : Serializer<StoredPodcastLibrary> {
    private val json =
        Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            isLenient = true
            encodeDefaults = true
        }

    override val defaultValue: StoredPodcastLibrary = StoredPodcastLibrary()

    override suspend fun readFrom(input: InputStream): StoredPodcastLibrary {
        val text = input.bufferedReader().use { it.readText() }
        if (text.isBlank()) return defaultValue
        return try {
            capLibrary(json.decodeFromString<StoredPodcastLibrary>(text))
        } catch (e: SerializationException) {
            Log.e(TAG, "Unreadable podcast store, starting empty", e)
            defaultValue
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "Invalid podcast store, starting empty", e)
            defaultValue
        }
    }

    override suspend fun writeTo(
        t: StoredPodcastLibrary,
        output: OutputStream,
    ) {
        output.write(json.encodeToString<StoredPodcastLibrary>(capLibrary(t)).encodeToByteArray())
    }
}

/** Tolerant decode is not enough on its own: a hand-edited file can hold unbounded or malformed rows. */
private fun capLibrary(library: StoredPodcastLibrary): StoredPodcastLibrary =
    library.copy(
        subscriptions =
            library.subscriptions
                .map { it.copy(feedUrl = it.feedUrl.trim()) }
                .filter { it.feedUrl.isNotEmpty() }
                .distinctBy { it.feedUrl.lowercase() }
                .take(MAX_SUBSCRIPTIONS),
        positions =
            library.positions
                .filterKeys { it.isNotBlank() }
                .mapValues { (id, position) -> normalizedPosition(id, position) }
                .let(::capPositions),
    )

private fun capPositions(positions: Map<String, PlaybackPosition>): Map<String, PlaybackPosition> =
    positions.entries
        .asSequence()
        .filter { it.key.isNotBlank() && it.value.positionMs >= 0L }
        .sortedByDescending { it.value.updatedAtMillis }
        .take(MAX_POSITIONS)
        .associate { it.key to it.value }

private fun normalizedPosition(
    id: String,
    position: PlaybackPosition,
): PlaybackPosition {
    val durationMs = position.durationMs.coerceAtLeast(0L)
    val savedMs = position.positionMs.coerceAtLeast(0L).let { if (durationMs > 0L) it.coerceAtMost(durationMs) else it }
    return position.copy(episodeId = id, positionMs = savedMs, durationMs = durationMs)
}
