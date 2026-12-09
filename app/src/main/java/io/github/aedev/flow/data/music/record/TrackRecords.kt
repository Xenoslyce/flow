package io.github.aedev.flow.data.music.record

import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.data.music.model.MusicTrack
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * The one place a song's learned title, artist and length live for the whole process. Every
 * surface (rows, mini and full player, queue, Details, the session behind the notification) reads
 * [observe] for its id and merges in what its own song carried, so one [write] is one emission
 * that every surface agrees on. Only learned values are kept here: what a list carried stays on its
 * song and outranks nothing it should not.
 *
 * A surface showing a song that is not complete calls [request], and [release] when it leaves; the
 * ids with someone waiting and something missing are [pending], which [TrackRecordCompleter] fills.
 */
object TrackRecords {
    private val records = MutableStateFlow<Map<String, TrackRecord>>(emptyMap())
    private val interest = HashMap<String, Interest>()
    private val _pending = MutableStateFlow<Set<String>>(emptySet())

    /** Ids a surface is showing whose record is not complete and not settled. */
    val pending: StateFlow<Set<String>> = _pending.asStateFlow()

    val all: StateFlow<Map<String, TrackRecord>> = records.asStateFlow()

    fun current(videoId: String): TrackRecord? = records.value[videoId]

    fun observe(videoId: String): Flow<TrackRecord?> = records.map { it[videoId] }.distinctUntilChanged()

    /** What one source says about one song. */
    fun write(update: TrackRecord) = write(listOf(update))

    /** What one source says about several songs, as one emission. */
    fun write(updates: Collection<TrackRecord>) {
        if (updates.isEmpty()) return
        records.update { map ->
            val next = HashMap(map)
            var changed = false
            for (update in updates) {
                val held = next[update.videoId]
                val merged = (held ?: TrackRecord(update.videoId)).merge(update)
                if (held == null || merged !== held) {
                    next[update.videoId] = merged
                    changed = true
                }
            }
            if (changed) next else map
        }
        refreshPending()
    }

    /** Marks [videoIds] as having nothing more coming, so what they lack shows as absent. */
    fun settle(videoIds: Collection<String>) = write(videoIds.map { TrackRecord(it, settled = true) })

    /** A surface is showing [track] and something about it is missing. A file on the device settles at once. */
    fun request(track: MusicTrack) {
        if (LocalMediaIds.isLocal(track.videoId)) {
            if (current(track.videoId)?.settled != true) settle(listOf(track.videoId))
            return
        }
        synchronized(interest) {
            val held = interest[track.videoId]
            interest[track.videoId] = Interest(track, (held?.count ?: 0) + 1)
        }
        refreshPending()
    }

    fun release(videoId: String) {
        synchronized(interest) {
            val held = interest[videoId] ?: return
            if (held.count <= 1) interest.remove(videoId) else interest[videoId] = held.copy(count = held.count - 1)
        }
        refreshPending()
    }

    /** The song a surface asked about, for what it already carried. */
    fun requested(videoId: String): MusicTrack? = synchronized(interest) { interest[videoId]?.track }

    private fun refreshPending() {
        synchronized(interest) {
            val known = records.value
            _pending.value =
                interest.values
                    .filter { (track) ->
                        val facts = track.factsWith(known[track.videoId])
                        facts.state != TrackRecordState.COMPLETE && !facts.settled
                    }.mapTo(LinkedHashSet()) { it.track.videoId }
        }
    }

    private data class Interest(
        val track: MusicTrack,
        val count: Int,
    )
}
