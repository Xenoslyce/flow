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
    private var projectionDirty = true
    private var cachedProjection: Map<String, RadioWhy> = emptyMap()

    fun reset() {
        if (queue.any { it.why != null } || pool.any { it.why != null }) projectionDirty = true
        queue.clear()
        pool.clear()
        // nextId keeps counting: an undo can still hand back a slot from before the reset, and two live slots must never share an id.
    }

    private fun newSlot(track: MusicTrack): RadioReasonSlot = RadioReasonSlot(nextId++, track)

    fun replaceQueue(
        tracks: List<MusicTrack>,
        preserve: Boolean,
    ) {
        if (!preserve) {
            if (queue.any { it.why != null }) projectionDirty = true
            queue.clear()
            tracks.forEach { queue += newSlot(it) }
            return
        }
        if (queue.any { it.why != null }) projectionDirty = true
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
            if (queue[index].why != null && queue[index].track.videoId != tracks[index].videoId) {
                projectionDirty = true
            }
            queue[index] = queue[index].copy(track = tracks[index])
        }
    }

    fun replacePool(tracks: List<MusicTrack>) {
        if (pool.any { it.why != null }) projectionDirty = true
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
            if (index < existingCount) {
                if (pool[index].why != null && pool[index].track.videoId != tracks[index].videoId) {
                    projectionDirty = true
                }
                next += pool[index].copy(track = tracks[index])
            } else {
                next += newSlot(tracks[index])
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
        if (pool.any { it.why != null } || detached.any { it.why != null }) projectionDirty = true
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

    /** [keepReason]: the same song in another form (the Song/Video switch), so its radio reason and lane stay with it. */
    fun replaceQueueTrackAt(
        index: Int,
        track: MusicTrack,
        keepReason: Boolean = false,
    ): Boolean {
        if (index !in queue.indices) return false
        val old = queue[index]
        val sourceId = old.radioSourceId ?: old.track.videoId.takeIf { old.radioOwned || old.why != null }
        if (old.why != null) projectionDirty = true
        queue[index] =
            old.copy(
                track = track,
                why = old.why.takeIf { keepReason },
                rememberedLane = old.rememberedLane.takeIf { keepReason },
                radioSourceId = sourceId,
            )
        return true
    }

    fun replacePoolTrackAt(
        index: Int,
        track: MusicTrack,
    ): Boolean {
        if (index !in pool.indices) return false
        val old = pool[index]
        if (old.why != null) projectionDirty = true
        pool[index] = old.copy(track = track, why = null, rememberedLane = null, radioSourceId = null)
        return true
    }

    fun removePoolByVideoId(videoId: String): Boolean {
        if (pool.any { it.track.videoId == videoId && it.why != null }) projectionDirty = true
        val before = pool.size
        pool.removeAll { it.track.videoId == videoId }
        return pool.size != before
    }

    fun takePoolForQueue(track: MusicTrack): PoolTake {
        var index = pool.indexOfFirst { it.track === track }
        if (index < 0) index = pool.indexOfFirst { it.track == track }
        if (index >= 0) {
            val slot = pool.removeAt(index)
            if (slot.why != null) projectionDirty = true
            return PoolTake(slot, removed = true)
        }
        index = pool.indexOfFirst { it.track.videoId == track.videoId }
        if (index >= 0) {
            val slot = pool.removeAt(index)
            if (slot.why != null) projectionDirty = true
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
                radioOwned -> {
                    track.videoId
                }

                carried != null -> {
                    carried.radioSourceId
                        ?: carried.track.videoId.takeIf { carried.radioOwned || carried.why != null }
                }

                else -> {
                    null
                }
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
        if (slot.why != null) projectionDirty = true
        if (index == null) queue += slot else queue.add(index.coerceIn(0, queue.size), slot)
        return slot
    }

    fun queueRemove(index: Int): RadioReasonSlot? {
        if (index !in queue.indices) return null
        val slot = queue.removeAt(index)
        if (slot.why != null) projectionDirty = true
        return slot
    }

    fun moveQueue(
        fromIndex: Int,
        toIndex: Int,
    ): Boolean {
        if (fromIndex !in queue.indices || toIndex !in queue.indices) return false
        if (queue.any { it.why != null }) projectionDirty = true
        val slot = queue.removeAt(fromIndex)
        queue.add(toIndex, slot)
        return true
    }

    fun shuffleQueue(permutation: List<Int>): Boolean {
        if (permutation.size != queue.size) return false
        if (permutation.toSet().size != queue.size) return false
        if (permutation.any { it !in queue.indices }) return false
        if (queue.any { it.why != null }) projectionDirty = true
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
            if (queue[index].why != why) projectionDirty = true
            queue[index] = queue[index].copy(why = why)
            return true
        }
        index = pool.indexOfFirst { it.why != null && it.track.videoId == videoId }
        if (index >= 0) {
            if (pool[index].why != why) projectionDirty = true
            pool[index] = pool[index].copy(why = why)
            return true
        }
        index = queue.indexOfFirst { it.track.videoId == videoId }
        if (index >= 0) {
            projectionDirty = true
            queue[index] = queue[index].copy(why = why)
            return true
        }
        index = pool.indexOfFirst { it.track.videoId == videoId }
        if (index >= 0) {
            projectionDirty = true
            pool[index] = pool[index].copy(why = why)
            return true
        }
        return false
    }

    fun setReason(
        occurrenceId: Long,
        why: RadioWhy?,
    ): Boolean {
        var changed = false
        val updated =
            updateSlot(occurrenceId) {
                changed = it.why != why
                it.copy(why = why)
            }
        if (updated && changed) projectionDirty = true
        return updated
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

    /** [videoId]'s radio occurrence, the one at [playingIndex] first: the copy switch acts on the song playing. */
    fun copyOccurrence(
        videoId: String,
        playingIndex: Int = -1,
    ): RadioCopyOccurrence? {
        val slot =
            queue.getOrNull(playingIndex)?.takeIf { it.track.videoId == videoId && it.why != null }
                ?: queue.firstOrNull { it.track.videoId == videoId && it.why != null }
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
        if (!projectionDirty) return cachedProjection
        val result = LinkedHashMap<String, RadioWhy>()
        for (slot in queue) {
            val why = slot.why ?: continue
            result.putIfAbsent(slot.track.videoId, why)
        }
        for (slot in pool) {
            val why = slot.why ?: continue
            result.putIfAbsent(slot.track.videoId, why)
        }
        cachedProjection = result
        projectionDirty = false
        return result
    }
}
