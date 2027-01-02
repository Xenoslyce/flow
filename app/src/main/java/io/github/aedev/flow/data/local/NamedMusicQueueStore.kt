package io.github.aedev.flow.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.profile.StoreScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private val Context.forkMusicQueuesDataStore: DataStore<Preferences> by safePreferencesDataStore(
    name = "fork_music_queues",
    scope = StoreScope.PROFILE_PRIVATE,
)

private val queuesKey = stringPreferencesKey(NamedMusicQueues.KEY)

/**
 * Named queues live in their own private store, not in the file [QueuePersistence] restores: the
 * active single queue keeps that format, and writes here can never change what a session resumes.
 */
@Singleton
class NamedMusicQueueStore internal constructor(
    private val store: DataStore<Preferences>,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(context.forkMusicQueuesDataStore)

    val queues: Flow<NamedMusicQueues> =
        store.data
            .map { NamedMusicQueues.decode(it[queuesKey]) }
            .distinctUntilChanged()

    suspend fun load(): NamedMusicQueues = queues.first()

    suspend fun save(value: NamedMusicQueues) {
        store.edit { it[queuesKey] = NamedMusicQueues.encode(value) }
    }

    suspend fun create(
        name: String,
        tracks: List<MusicTrack> = emptyList(),
        activate: Boolean = true,
    ): NamedMusicQueues =
        update { current ->
            if (name.isBlank()) return@update current
            current.withQueue(
                NamedMusicQueues.NamedMusicQueue(id = UUID.randomUUID().toString(), name = name.trim(), tracks = tracks),
                activate = activate,
            )
        }

    suspend fun rename(
        id: String,
        name: String,
    ): NamedMusicQueues =
        update { current ->
            current.queue(id)?.let { current.withQueue(it.copy(name = name)) } ?: current
        }

    suspend fun setTracks(
        id: String,
        tracks: List<MusicTrack>,
    ): NamedMusicQueues = update { it.withTracks(id, tracks) }

    suspend fun setActive(id: String): NamedMusicQueues = update { it.withActiveId(id) }

    suspend fun remove(id: String): NamedMusicQueues = update { it.withoutQueue(id) }

    /** One read-change-write of every queue, as one edit, so a change never drops another that landed meanwhile. */
    suspend fun update(change: (NamedMusicQueues) -> NamedMusicQueues): NamedMusicQueues {
        var result = NamedMusicQueues()
        store.edit { prefs ->
            result = change(NamedMusicQueues.decode(prefs[queuesKey]))
            prefs[queuesKey] = NamedMusicQueues.encode(result)
        }
        return result
    }
}
