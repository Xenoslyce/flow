package io.github.aedev.flow.data.recognition.offline

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.safePreferencesDataStore
import io.github.aedev.flow.data.profile.StoreScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.decodeFromJsonElement
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

private val Context.offlineRecognitionQueueStore: DataStore<Preferences> by safePreferencesDataStore(
    name = "fork_recognition_queue",
    scope = StoreScope.DEVICE,
)

private val QueueKey = stringPreferencesKey("pending_json")
private val QueueJson =
    Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

/** Fork-only queue of offline recognitions. Device scoped: never backed up, synced or profile-bound. */
@Singleton
class OfflineRecognitionQueueStore
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        private val store: DataStore<Preferences>
            get() = context.applicationContext.offlineRecognitionQueueStore

        fun observe(): Flow<List<PendingRecognition>> = store.data.map(::decode)

        suspend fun all(): List<PendingRecognition> = decode(store.data.first())

        /** Oldest usable item, so a queue that survived process death drains in capture order. */
        suspend fun next(): PendingRecognition? = all().firstOrNull { it.attempts < MAX_ATTEMPTS }

        /** Paths must be absolute. Returns false when the item is malformed; a full queue drops its oldest item. */
        suspend fun enqueue(item: PendingRecognition): Boolean {
            if (sanitize(item) == null) return false
            var added = false
            store.edit { prefs ->
                val current = decode(prefs)
                if (current.any { it.id == item.id || it.path == item.path }) return@edit
                prefs[QueueKey] = encode((current + item).takeLast(MAX_ITEMS))
                added = true
            }
            return added
        }

        suspend fun remove(id: String) {
            store.edit { prefs ->
                val kept = decode(prefs).filterNot { it.id == id }
                if (kept.isEmpty()) {
                    prefs.remove(QueueKey)
                } else {
                    prefs[QueueKey] = encode(kept)
                }
            }
        }

        /** Returns the new attempt count, or [MAX_ATTEMPTS] when the item is gone or exhausted. */
        suspend fun recordAttempt(id: String): Int {
            var attempts = MAX_ATTEMPTS
            store.edit { prefs ->
                val updated =
                    decode(prefs)
                        .map { if (it.id == id) it.copy(attempts = it.attempts + 1) else it }
                        .filter { it.id != id || it.attempts < MAX_ATTEMPTS }
                attempts = updated.firstOrNull { it.id == id }?.attempts ?: MAX_ATTEMPTS
                prefs[QueueKey] = encode(updated)
            }
            return attempts
        }

        suspend fun clear() {
            store.edit { it.remove(QueueKey) }
        }

        private fun decode(prefs: Preferences): List<PendingRecognition> {
            val raw = prefs[QueueKey] ?: return emptyList()
            return runCatching {
                val array = QueueJson.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
                array.mapNotNull { element ->
                    runCatching { QueueJson.decodeFromJsonElement<PendingRecognition>(element) }
                        .getOrNull()
                        ?.let(::sanitize)
                }
            }.getOrElse { cause ->
                Log.w(TAG, "Dropping unreadable offline recognition queue", cause)
                emptyList()
            }.distinctBy { it.id }
                .sortedBy { it.createdAt }
                .takeLast(MAX_ITEMS)
        }

        private fun encode(items: List<PendingRecognition>): String =
            QueueJson.encodeToString(ListSerializer(PendingRecognition.serializer()), items)

        private fun sanitize(item: PendingRecognition): PendingRecognition? {
            val now = System.currentTimeMillis()
            val createdAt = item.createdAt.takeIf { it in 1..(now + CLOCK_SKEW_MS) } ?: return null
            if (now - createdAt > MAX_AGE_MS || item.id.isBlank() || item.id.length > MAX_ID_LENGTH) return null
            if (item.attempts !in 0..MAX_ATTEMPTS) return null
            val audio =
                when (val audio = item.audio) {
                    is PendingAudioRef.Wav -> {
                        audio.copy(path = validPath(audio.path) ?: return null)
                    }

                    is PendingAudioRef.Pcm -> {
                        audio.copy(
                            path = validPath(audio.path) ?: return null,
                            sampleRateHz = audio.sampleRateHz.takeIf { it in MIN_SAMPLE_RATE..MAX_SAMPLE_RATE } ?: return null,
                            channelCount = audio.channelCount.takeIf { it in 1..MAX_CHANNELS } ?: return null,
                            bytesPerSample = audio.bytesPerSample.takeIf { it in 1..MAX_BYTES_PER_SAMPLE } ?: return null,
                        )
                    }
                }
            return item.copy(createdAt = createdAt.coerceAtMost(now), audio = audio)
        }

        private fun validPath(path: String): String? =
            path
                .trim()
                .takeIf { it.isNotBlank() && it.length <= MAX_PATH_LENGTH && File(it).isAbsolute }

        companion object {
            const val MAX_ITEMS = 32
            const val MAX_ATTEMPTS = 5
            private const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
            private const val CLOCK_SKEW_MS = 60_000L
            private const val MAX_ID_LENGTH = 128
            private const val MAX_PATH_LENGTH = 512
            private const val MIN_SAMPLE_RATE = 8_000
            private const val MAX_SAMPLE_RATE = 192_000
            private const val MAX_CHANNELS = 8
            private const val MAX_BYTES_PER_SAMPLE = 4
            private const val TAG = "OfflineRecognitionQueue"
        }
    }
