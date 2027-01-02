package io.github.aedev.flow.player.queue

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.R
import io.github.aedev.flow.data.local.NamedMusicQueueStore
import io.github.aedev.flow.data.local.NamedMusicQueues
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.di.ApplicationScope
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import io.github.aedev.flow.player.radio.KeptRadioPool
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** What the player holds now, as a queue to keep: its songs, the song playing and where, its name, and whether a radio runs on it. */
internal data class LiveQueue(
    val tracks: List<MusicTrack>,
    val currentId: String,
    val positionMs: Long,
    val source: String,
    val radio: Boolean,
    val pool: List<MusicTrack> = emptyList(),
)

/**
 * Whether the queue playing is still this saved one: it holds the song the saved queue was on and at least half of the saved
 * songs. A radio that grew, a skip or an edit keep it; another playlist, album or radio started over it does not.
 */
internal fun NamedMusicQueues.NamedMusicQueue.isLive(live: LiveQueue): Boolean {
    if (live.tracks.isEmpty() || tracks.isEmpty()) return false
    val ids = live.tracks.mapTo(HashSet()) { it.videoId }
    if (currentId.isNotBlank() && currentId !in ids) return false
    return tracks.count { it.videoId in ids } * 2 >= tracks.size
}

/**
 * Keeps [live] among [queues]: as the saved queue it still is, moved on to where it stands, or else as a new one named
 * [name], or after what it plays from when [name] is null (kept for you on a switch, not named by you). [activate] makes it
 * the queue playing, as a save does; a switch away leaves the queue it goes to active instead.
 */
internal fun NamedMusicQueues.keeping(
    live: LiveQueue,
    name: String?,
    fallbackName: String,
    activate: Boolean,
    now: Long,
    newId: () -> String,
): NamedMusicQueues {
    if (live.tracks.isEmpty()) return this
    val current = active?.takeIf { it.isLive(live) }
    if (current != null) {
        val moved = withPlace(current.id, live.tracks, live.currentId, live.positionMs, live.radio, now, live.pool)
        if (name == null) return moved
        val named = moved.queue(current.id)?.copy(name = name, kept = true) ?: return moved
        return moved.withQueue(named, activate = activate)
    }
    val queue =
        NamedMusicQueues.NamedMusicQueue(
            id = newId(),
            name = name ?: live.source.ifBlank { fallbackName },
            tracks = live.tracks,
            currentId = live.currentId,
            positionMs = live.positionMs,
            source = live.source,
            radio = live.radio,
            kept = name != null,
            touchedAt = now,
            pool = live.pool,
        )
    return withQueue(queue, activate = activate)
}

/**
 * Fork (Jan 2), owner: "I should be able to choose to have multiple radios or playlists or queues going, saved, so if I
 * feel like switching over to one I can pick back up." Several queues kept at once, each where it was left: switching keeps
 * the queue playing (named or not) at its song and place, and the saved queue playing moves on with you as you listen, so a
 * playlist started over it still leaves it where you were. The queues live in [NamedMusicQueueStore]; the one playing
 * resumes after a relaunch as before, from its own store.
 */
@Singleton
class SavedQueues
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val store: NamedMusicQueueStore,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        /** Every saved queue with the id of the one playing now ("" for none), which the switcher marks. */
        val withPlaying: Flow<Pair<NamedMusicQueues, String>> =
            combine(store.queues, EnhancedMusicPlayerManager.queue, EnhancedMusicPlayerManager.currentTrack) { saved, _, _ ->
                val playing = saved.active?.takeIf { it.isLive(live()) }
                saved to playing?.id.orEmpty()
            }.distinctUntilChanged()

        init {
            scope.launch { follow() }
        }

        /** Keeps the queue playing under [name], or renames it when it is already kept. */
        suspend fun keep(name: String) {
            val live = live()
            store.update { it.keeping(live, name.trim(), fallbackName(it), activate = true, now(), ::newId) }
        }

        /**
         * Switches to the saved queue [id]: the queue playing is kept where it is first. Null when there is nothing to switch
         * to, or it is the queue playing already; otherwise the queue to play, picked up at its song and place.
         */
        suspend fun switchTo(id: String): NamedMusicQueues.NamedMusicQueue? {
            val live = live()
            var target: NamedMusicQueues.NamedMusicQueue? = null
            store.update { saved ->
                val wanted = saved.queue(id)?.takeIf { it.tracks.isNotEmpty() } ?: return@update saved
                if (wanted.isLive(live)) return@update saved.withActiveId(id)
                target = wanted
                val kept = saved.keeping(live, name = null, fallbackName(saved), activate = false, now(), ::newId)
                kept.queue(id)?.let { kept.withQueue(it.copy(touchedAt = now()), activate = true) } ?: kept
            }
            // The radio's songs wait for the queue to start at its song, where the radio takes them as its pool.
            target?.let { queue -> queue.resumeTrack?.let { KeptRadioPool.leave(it.videoId, queue.pool, queue.radio) } }
            return target
        }

        suspend fun remove(id: String) {
            store.remove(id)
        }

        /** While a saved queue plays, its song and songs follow each song change, so any way out of it leaves it where you were. */
        @OptIn(FlowPreview::class)
        private suspend fun follow() {
            combine(
                EnhancedMusicPlayerManager.queue,
                EnhancedMusicPlayerManager.currentTrack,
                EnhancedMusicPlayerManager.automixItems,
            ) { tracks, track, pool -> Triple(tracks, track?.videoId, pool) }
                .distinctUntilChanged()
                .debounce(FOLLOW_MS)
                .collect {
                    val live = live()
                    store.update { saved ->
                        val playing = saved.active?.takeIf { it.isLive(live) } ?: return@update saved
                        saved.withPlace(playing.id, live.tracks, live.currentId, live.positionMs, live.radio, now(), live.pool)
                    }
                }
        }

        private fun live(): LiveQueue =
            LiveQueue(
                tracks = EnhancedMusicPlayerManager.queue.value,
                currentId = EnhancedMusicPlayerManager.currentTrack.value?.videoId ?: "",
                positionMs = EnhancedMusicPlayerManager.currentPosition.value,
                source = EnhancedMusicPlayerManager.playingFrom.value,
                radio = EnhancedMusicPlayerManager.radioStationActive.value,
                pool = EnhancedMusicPlayerManager.automixItems.value,
            )

        private fun fallbackName(saved: NamedMusicQueues): String = context.getString(R.string.queue_default_name, saved.queues.size + 1)

        private fun now(): Long = System.currentTimeMillis()

        private fun newId(): String = UUID.randomUUID().toString()

        private companion object {
            const val FOLLOW_MS = 2_000L
        }
    }
