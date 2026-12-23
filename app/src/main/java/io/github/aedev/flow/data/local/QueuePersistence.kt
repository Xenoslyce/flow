package io.github.aedev.flow.data.local

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.withTypedArtists
import io.github.aedev.flow.data.music.model.withoutIdTitle
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val QUEUE_STORE_NAME = "music_queue"

private val Context.queueDataStore: DataStore<Preferences> by safePreferencesDataStore(
    name = QUEUE_STORE_NAME,
    scope = StoreScope.PROFILE_PRIVATE,
)

/** Where the queue stands, kept apart so the many saves that only move it rewrite a few bytes, not the queue. */
private val Context.queueSpotDataStore: DataStore<Preferences> by safePreferencesDataStore(
    name = "music_queue_spot",
    scope = StoreScope.PROFILE_PRIVATE,
)

class QueuePersistence private constructor(
    private val context: Context,
) {
    companion object {
        private const val TAG = "QueuePersistence"
        private const val SAVE_DEBOUNCE_MS = 5_000L // Debounce saves to every 5 seconds

        private val QUEUE_KEY = stringPreferencesKey("queue_json")
        private val CURRENT_INDEX_KEY = intPreferencesKey("current_index")
        private val CURRENT_POSITION_KEY = longPreferencesKey("current_position")
        private val CURRENT_TRACK_ID_KEY = stringPreferencesKey("current_track_id")
        private val SHUFFLE_ENABLED_KEY = stringPreferencesKey("shuffle_enabled")
        private val REPEAT_MODE_KEY = intPreferencesKey("repeat_mode")
        private val SAVED_AT_KEY = longPreferencesKey("saved_at")
        private val AUTOMIX_KEY = stringPreferencesKey("automix_json")
        private val RADIO_COPIES_KEY = stringPreferencesKey("radio_copies_json")

        private val SPOT_INDEX_KEY = intPreferencesKey("index")
        private val SPOT_POSITION_KEY = longPreferencesKey("position")
        private val SPOT_TRACK_ID_KEY = stringPreferencesKey("track_id")

        /** The [SAVED_AT_KEY] of the queue a spot belongs to; a spot for any other queue is ignored. */
        private val SPOT_QUEUE_KEY = longPreferencesKey("queue_saved_at")

        @Volatile
        private var instance: QueuePersistence? = null

        fun getInstance(context: Context): QueuePersistence =
            instance ?: synchronized(this) {
                instance ?: QueuePersistence(context.applicationContext).also { instance = it }
            }
    }

    private val gson = Gson()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val saveMutex = Mutex()

    private var saveJob: Job? = null
    private var lastSaveTime = 0L
    private var lastSaved: SavedState? = null
    private var lastQueueSavedAt = 0L
    private val queueJson = JsonMemo()
    private val automixJson = JsonMemo()

    /** What one save wrote; an identical save is skipped and one that only moved writes [QueueWrite.SPOT]. */
    internal data class SavedState(
        val queue: List<MusicTrack>,
        val index: Int,
        val position: Long,
        val trackId: String?,
        val shuffle: Boolean,
        val repeat: Int,
        val automix: List<MusicTrack>,
        val radioCopies: Map<String, SavedRadioCopy> = emptyMap(),
    )

    /** The JSON of the last list it was given, reused while that same list comes back: a position-only save reserialises nothing. */
    private inner class JsonMemo {
        private var list: List<MusicTrack>? = null
        private var json = ""

        fun of(tracks: List<MusicTrack>): String {
            if (tracks !== list) {
                json = gson.toJson(tracks)
                list = tracks
            }
            return json
        }
    }

    private val resumable by lazy {
        ResumableQueueFile(ProfileFiles.preferences(context, StoreScope.PROFILE_PRIVATE, QUEUE_STORE_NAME))
    }

    /**
     * One substituted pick's switch state: the [original] copy it can switch back to and where the
     * playing copy came from ([playedFrom]), with the reason's [lane] and [signal] as saved names.
     * Plain strings keep this store free of the radio types; a save from before this field existed
     * simply has no entries.
     */
    data class SavedRadioCopy(
        val original: MusicTrack? = null,
        val playedFrom: String? = null,
        val lane: String? = null,
        val signal: String? = null,
    )

    /**
     * Data class holding all queue state for persistence
     */
    data class QueueState(
        val queue: List<MusicTrack>,
        val currentIndex: Int,
        val currentPosition: Long,
        val currentTrackId: String?,
        val shuffleEnabled: Boolean,
        val repeatMode: Int, // 0=OFF, 1=ALL, 2=ONE
        val savedAt: Long,
        val automix: List<MusicTrack> = emptyList(),
        val radioCopies: Map<String, SavedRadioCopy> = emptyMap(),
    )

    /**
     * Save queue state with debouncing to prevent excessive disk writes
     */
    fun saveQueueDebounced(
        queue: List<MusicTrack>,
        currentIndex: Int,
        currentPosition: Long,
        currentTrackId: String?,
        shuffleEnabled: Boolean = false,
        repeatMode: Int = 0,
        automix: List<MusicTrack> = emptyList(),
        radioCopies: Map<String, SavedRadioCopy> = emptyMap(),
    ) {
        saveJob?.cancel()
        saveJob =
            scope.launch {
                delay(SAVE_DEBOUNCE_MS)
                // Fork: once the write starts it finishes, so what is on disk and what this class last wrote agree;
                // a cancel mid-write left an older queue on record and the next save skipped as "unchanged".
                withContext(NonCancellable) {
                    saveQueueImmediate(
                        queue,
                        currentIndex,
                        currentPosition,
                        currentTrackId,
                        shuffleEnabled,
                        repeatMode,
                        automix,
                        radioCopies,
                    )
                }
            }
    }

    /** Drops a debounced save that an immediate save is about to supersede; it would write older state. */
    fun cancelPendingSave() {
        saveJob?.cancel()
    }

    /**
     * Immediately save queue state (use for critical moments like app pause)
     */
    suspend fun saveQueueImmediate(
        queue: List<MusicTrack>,
        currentIndex: Int,
        currentPosition: Long,
        currentTrackId: String?,
        shuffleEnabled: Boolean = false,
        repeatMode: Int = 0,
        automix: List<MusicTrack> = emptyList(),
        radioCopies: Map<String, SavedRadioCopy> = emptyMap(),
    ) {
        if (queue.isEmpty()) return

        saveMutex.withLock {
            val saved =
                SavedState(queue, currentIndex, currentPosition, currentTrackId, shuffleEnabled, repeatMode, automix, radioCopies)
            when (queueWrite(lastSaved, saved)) {
                QueueWrite.NOTHING -> {
                    return
                }

                QueueWrite.SPOT -> {
                    writeSpot(saved, lastQueueSavedAt)
                    return
                }

                QueueWrite.ALL -> {
                    Unit
                }
            }
            try {
                val now = System.currentTimeMillis()
                val queueJson = queueJson.of(queue)
                val automixJson = automixJson.of(automix)
                context.queueDataStore.edit { prefs ->
                    prefs[QUEUE_KEY] = queueJson
                    prefs[CURRENT_INDEX_KEY] = currentIndex
                    prefs[CURRENT_POSITION_KEY] = currentPosition
                    prefs[CURRENT_TRACK_ID_KEY] = currentTrackId ?: ""
                    prefs[SHUFFLE_ENABLED_KEY] = shuffleEnabled.toString()
                    prefs[REPEAT_MODE_KEY] = repeatMode
                    prefs[SAVED_AT_KEY] = now
                    prefs[AUTOMIX_KEY] = automixJson
                    prefs[RADIO_COPIES_KEY] = encodeRadioCopiesJson(gson, radioCopies)
                }
                lastQueueSavedAt = now
                writeSpot(saved, now)
                lastSaveTime = now
                withContext(Dispatchers.IO) { resumable.markReadable() }
                Log.d(TAG, "Queue saved: ${queue.size} tracks, index=$currentIndex, pos=$currentPosition, automix=${automix.size}")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to save queue", e)
            }
        }
    }

    private suspend fun writeSpot(
        saved: SavedState,
        queueSavedAt: Long,
    ) {
        try {
            context.queueSpotDataStore.edit { prefs ->
                prefs[SPOT_INDEX_KEY] = saved.index
                prefs[SPOT_POSITION_KEY] = saved.position
                prefs[SPOT_TRACK_ID_KEY] = saved.trackId ?: ""
                prefs[SPOT_QUEUE_KEY] = queueSavedAt
            }
            lastSaved = saved
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save the queue position", e)
        }
    }

    /**
     * Restore queue state from persistent storage
     */
    suspend fun restoreQueue(): QueueState? {
        val restored = readQueue()
        withContext(Dispatchers.IO) { if (restored == null) resumable.markUnreadable() else resumable.markReadable() }
        return restored
    }

    private suspend fun readQueue(): QueueState? {
        return try {
            val prefs = context.queueDataStore.data.first()

            val queueJson = prefs[QUEUE_KEY] ?: return null
            val type = object : TypeToken<List<MusicTrack>>() {}.type
            val queue: List<MusicTrack> =
                gson.fromJson<List<MusicTrack>>(queueJson, type)?.map { it.withTypedArtists().withoutIdTitle() } ?: return null

            if (queue.isEmpty()) return null

            val automixJson = prefs[AUTOMIX_KEY]
            val automix: List<MusicTrack> =
                if (!automixJson.isNullOrBlank()) {
                    gson.fromJson<List<MusicTrack>>(automixJson, type)?.map { it.withTypedArtists().withoutIdTitle() } ?: emptyList()
                } else {
                    emptyList()
                }

            val savedAt = prefs[SAVED_AT_KEY] ?: 0L
            // The spot store holds the newer position, unless it was written for an older queue.
            val spot = runCatching { context.queueSpotDataStore.data.first() }.getOrNull()?.takeIf { it[SPOT_QUEUE_KEY] == savedAt }
            val state =
                QueueState(
                    queue = queue,
                    currentIndex = spot?.get(SPOT_INDEX_KEY) ?: prefs[CURRENT_INDEX_KEY] ?: 0,
                    currentPosition = spot?.get(SPOT_POSITION_KEY) ?: prefs[CURRENT_POSITION_KEY] ?: 0L,
                    currentTrackId = (spot?.get(SPOT_TRACK_ID_KEY) ?: prefs[CURRENT_TRACK_ID_KEY])?.takeIf { it.isNotBlank() },
                    shuffleEnabled = prefs[SHUFFLE_ENABLED_KEY]?.toBooleanStrictOrNull() ?: false,
                    repeatMode = prefs[REPEAT_MODE_KEY] ?: 0,
                    savedAt = savedAt,
                    automix = automix,
                    radioCopies = decodeRadioCopiesJson(gson, prefs[RADIO_COPIES_KEY]),
                )

            Log.d(TAG, "Queue restored: ${queue.size} tracks, saved ${(System.currentTimeMillis() - state.savedAt) / 1000}s ago")
            state
        } catch (e: Exception) {
            Log.e(TAG, "Failed to restore queue", e)
            null
        }
    }

    /** Whether a Play button may resume the saved queue; see [ResumableQueueFile]. */
    fun hasResumableQueue(): Boolean = resumable.canResume()
}

/** What a queue save has to write. */
internal enum class QueueWrite { NOTHING, SPOT, ALL }

/**
 * Nothing when nothing changed, only the spot when only the index, position or song moved, else the
 * whole queue. The first save of a run writes everything, since nothing says what is on disk.
 */
internal fun queueWrite(
    last: QueuePersistence.SavedState?,
    next: QueuePersistence.SavedState,
): QueueWrite =
    when {
        last == next -> QueueWrite.NOTHING

        last != null &&
            last.queue == next.queue &&
            last.automix == next.automix &&
            last.radioCopies == next.radioCopies &&
            last.shuffle == next.shuffle &&
            last.repeat == next.repeat -> QueueWrite.SPOT

        else -> QueueWrite.ALL
    }

/** [QueuePersistence.SavedRadioCopy]s by video id, as stored under the queue's radio copies key. */
internal fun encodeRadioCopiesJson(
    gson: Gson,
    copies: Map<String, QueuePersistence.SavedRadioCopy>,
): String = gson.toJson(copies)

/**
 * Reads [encodeRadioCopiesJson]'s JSON back, its copies normalised like the queue's own songs. A
 * save from before copy-switch state was kept has no JSON at all, and anything unreadable reads as
 * no copies: the queue itself is unaffected.
 */
internal fun decodeRadioCopiesJson(
    gson: Gson,
    json: String?,
): Map<String, QueuePersistence.SavedRadioCopy> {
    if (json.isNullOrBlank()) return emptyMap()
    val type = object : TypeToken<Map<String, QueuePersistence.SavedRadioCopy>>() {}.type
    val copies =
        runCatching { gson.fromJson<Map<String, QueuePersistence.SavedRadioCopy>>(json, type) }.getOrNull()
            ?: return emptyMap()
    return copies.mapValues { (_, copy) -> copy.copy(original = copy.original?.withTypedArtists()?.withoutIdTitle()) }
}
