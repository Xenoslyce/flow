package io.github.aedev.flow.player

import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.player.radio.RadioLane
import io.github.aedev.flow.player.radio.RadioWhy

data class RadioReasonSlot(
    val id: Long,
    val track: MusicTrack,
    val why: RadioWhy? = null,
    val rememberedLane: RadioLane? = null,
    val radioOwned: Boolean = false,
    val radioSourceId: String? = null,
)

internal data class RadioCopyOccurrence(
    val occurrenceId: Long,
    val track: MusicTrack,
    val why: RadioWhy,
    val rememberedLane: RadioLane?,
)

internal class RadioReasonOccurrences {
    internal data class PoolTake(
        val slot: RadioReasonSlot?,
        val removed: Boolean,
    )

    private var nextId = 1L
    private val queue = ArrayList<RadioReasonSlot>()
    private val pool = ArrayList<RadioReasonSlot>()

    fun reset() {
        queue.clear()
        pool.clear()
        nextId = 1L
    }

    private fun newSlot(track: MusicTrack): RadioReasonSlot = RadioReasonSlot(nextId++, track)

    fun replaceQueue(
        tracks: List<MusicTrack>,
        preserve: Boolean,
    ) {
        if (!preserve) {
            queue.clear()
            tracks.forEach { queue += newSlot(it) }
            return
        }
        val unused = queue.toMutableList()
        val next =
            tracks.map { track ->
                var index = unused.indexOfFirst { it.track === track }
                if (index < 0) index = unused.indexOfFirst { it.track == track }
                if (index < 0) index = unused.indexOfFirst { it.track.videoId == track.videoId }
                if (index >= 0) {
                    unused.removeAt(index).copy(track = track)
                } else {
                    newSlot(track)
                }
            }
        queue.clear()
        queue.addAll(next)
    }

    fun updateQueueTracks(tracks: List<MusicTrack>) {
        if (tracks.size != queue.size) {
            replaceQueue(tracks, preserve = true)
            return
        }
        for (index in tracks.indices) {
            queue[index] = queue[index].copy(track = tracks[index])
        }
    }

    fun replacePool(tracks: List<MusicTrack>) {
        pool.clear()
        tracks.forEach { pool += newSlot(it) }
    }

    fun appendPool(tracks: List<MusicTrack>) {
        val existingCount = pool.size
        if (tracks.size < existingCount) {
            replacePool(tracks)
            return
        }
        val next = ArrayList<RadioReasonSlot>(tracks.size)
        for (index in tracks.indices) {
            next +=
                if (index < existingCount) {
                    pool[index].copy(track = tracks[index])
                } else {
                    newSlot(tracks[index])
                }
        }
        pool.clear()
        pool.addAll(next)
    }

    fun leadPool(
        leadItems: List<MusicTrack>,
        keptOld: List<MusicTrack>,
        detached: List<RadioReasonSlot>,
    ) {
        val oldPool = pool.toMutableList()
        val detachedSlots = detached.toMutableList()
        val next = ArrayList<RadioReasonSlot>(leadItems.size + keptOld.size)
        for (track in leadItems) {
            var index = detachedSlots.indexOfFirst { it.track === track }
            if (index < 0) index = detachedSlots.indexOfFirst { it.track == track }
            if (index >= 0) {
                next += detachedSlots.removeAt(index).copy(track = track)
            } else {
                next += newSlot(track)
            }
        }
        for (track in keptOld) {
            var index = oldPool.indexOfFirst { it.track === track }
            if (index < 0) index = oldPool.indexOfFirst { it.track == track }
            if (index >= 0) {
                next += oldPool.removeAt(index).copy(track = track)
            } else {
                next += newSlot(track)
            }
        }
        pool.clear()
        pool.addAll(next)
    }

    fun replaceQueueTrackAt(
        index: Int,
        track: MusicTrack,
    ): Boolean {
        if (index !in queue.indices) return false
        queue[index] = queue[index].copy(track = track, why = null, rememberedLane = null)
        return true
    }

    fun replacePoolTrackAt(
        index: Int,
        track: MusicTrack,
    ): Boolean {
        if (index !in pool.indices) return false
        pool[index] = pool[index].copy(track = track, why = null, rememberedLane = null)
        return true
    }

    fun removePoolByVideoId(videoId: String): Boolean {
        val before = pool.size
        pool.removeAll { it.track.videoId == videoId }
        return pool.size != before
    }

    fun takePoolForQueue(track: MusicTrack): PoolTake {
        var index = pool.indexOfFirst { it.track === track }
        if (index < 0) index = pool.indexOfFirst { it.track == track }
        if (index >= 0) return PoolTake(pool.removeAt(index), removed = true)
        index = pool.indexOfFirst { it.track.videoId == track.videoId }
        if (index >= 0) {
            pool.removeAt(index)
            return PoolTake(null, removed = true)
        }
        return PoolTake(null, removed = false)
    }

    fun queueAdd(
        index: Int?,
        track: MusicTrack,
        carried: RadioReasonSlot?,
        radioOwned: Boolean = false,
    ): RadioReasonSlot {
        val sourceId =
            when {
                carried?.radioSourceId != null -> carried.radioSourceId
                carried != null && carried.radioOwned -> carried.track.videoId
                radioOwned -> track.videoId
                else -> null
            }
        val slot =
            if (carried != null) {
                carried.copy(
                    track = track,
                    radioOwned = carried.radioOwned || radioOwned,
                    radioSourceId = sourceId,
                )
            } else {
                newSlot(track).copy(radioOwned = radioOwned, radioSourceId = sourceId)
            }
        if (index == null) queue += slot else queue.add(index.coerceIn(0, queue.size), slot)
        return slot
    }

    fun queueRemove(index: Int): RadioReasonSlot? = if (index in queue.indices) queue.removeAt(index) else null

    fun moveQueue(
        fromIndex: Int,
        toIndex: Int,
    ): Boolean {
        if (fromIndex !in queue.indices || toIndex !in queue.indices) return false
        val slot = queue.removeAt(fromIndex)
        queue.add(toIndex, slot)
        return true
    }

    fun shuffleQueue(permutation: List<Int>): Boolean {
        if (permutation.size != queue.size) return false
        if (permutation.toSet().size != queue.size) return false
        if (permutation.any { it !in queue.indices }) return false
        val current = queue.toList()
        val next = permutation.map { current[it] }
        queue.clear()
        queue.addAll(next)
        return true
    }

    fun assignReason(
        videoId: String,
        why: RadioWhy,
    ): Boolean {
        var index = queue.indexOfFirst { it.why != null && it.track.videoId == videoId }
        if (index >= 0) {
            queue[index] = queue[index].copy(why = why)
            return true
        }
        index = pool.indexOfFirst { it.why != null && it.track.videoId == videoId }
        if (index >= 0) {
            pool[index] = pool[index].copy(why = why)
            return true
        }
        index = queue.indexOfFirst { it.track.videoId == videoId }
        if (index >= 0) {
            queue[index] = queue[index].copy(why = why)
            return true
        }
        index = pool.indexOfFirst { it.track.videoId == videoId }
        if (index >= 0) {
            pool[index] = pool[index].copy(why = why)
            return true
        }
        return false
    }

    fun setReason(
        occurrenceId: Long,
        why: RadioWhy?,
    ): Boolean =
        updateSlot(occurrenceId) {
            it.copy(why = why)
        }

    fun setRememberedLane(
        occurrenceId: Long,
        lane: RadioLane?,
    ): Boolean =
        updateSlot(occurrenceId) {
            it.copy(rememberedLane = lane)
        }

    private fun updateSlot(
        occurrenceId: Long,
        transform: (RadioReasonSlot) -> RadioReasonSlot,
    ): Boolean {
        var index = queue.indexOfFirst { it.id == occurrenceId }
        if (index >= 0) {
            queue[index] = transform(queue[index])
            return true
        }
        index = pool.indexOfFirst { it.id == occurrenceId }
        if (index >= 0) {
            pool[index] = transform(pool[index])
            return true
        }
        return false
    }

    fun copyOccurrence(videoId: String): RadioCopyOccurrence? {
        val slot =
            queue.firstOrNull { it.track.videoId == videoId && it.why != null }
                ?: pool.firstOrNull { it.track.videoId == videoId && it.why != null }
                ?: return null
        return RadioCopyOccurrence(slot.id, slot.track, slot.why ?: return null, slot.rememberedLane)
    }

    fun queueIndexOf(occurrenceId: Long): Int = queue.indexOfFirst { it.id == occurrenceId }

    fun poolIndexOf(occurrenceId: Long): Int = pool.indexOfFirst { it.id == occurrenceId }

    fun containsOccurrence(occurrenceId: Long): Boolean = queue.any { it.id == occurrenceId } || pool.any { it.id == occurrenceId }

    fun poolTracks(): List<MusicTrack> = pool.map { it.track }

    fun queueSlots(): List<RadioReasonSlot> = queue.toList()

    fun videoIdOccurrenceCount(videoId: String): Int =
        queue.count { it.track.videoId == videoId } + pool.count { it.track.videoId == videoId }

    fun projection(): Map<String, RadioWhy> {
        val result = LinkedHashMap<String, RadioWhy>()
        for (slot in queue) {
            val why = slot.why ?: continue
            result.putIfAbsent(slot.track.videoId, why)
        }
        for (slot in pool) {
            val why = slot.why ?: continue
            result.putIfAbsent(slot.track.videoId, why)
        }
        return result
    }
}
