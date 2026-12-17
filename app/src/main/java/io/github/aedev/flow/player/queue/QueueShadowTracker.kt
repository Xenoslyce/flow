package io.github.aedev.flow.player.queue

import io.github.aedev.flow.data.music.model.MusicTrack

/** One shadow-mode disagreement between the occurrence model and the manager's legacy queue. */
data class QueueShadowDrift(
    val operation: String,
    val mismatch: QueueProjectionMismatch? = null,
    val detail: String? = null,
) {
    val classification: String? get() = mismatch?.let(QueueProjection::classification)
}

/**
 * Shadow-mode queue occurrence wiring (ULTRA-024 Q1, Astra §1).
 *
 * Mirrors each manager queue mutation onto a private [QueueOccurrenceModel] and compares the
 * ordered video-id projection with the manager's real queue afterwards. Nothing in the manager
 * reads back from this tracker and drift never changes playback: disagreements are recorded for
 * telemetry only. After a disagreement the model is resynced from the real queue so one drift does
 * not cascade into every later operation.
 */
class QueueShadowTracker(
    private val onDrift: (QueueShadowDrift) -> Unit = {},
) {
    private var model: QueueOccurrenceModel? = null
    private var epoch: Long = 0L
    private val recorded = ArrayList<QueueShadowDrift>()

    val drifts: List<QueueShadowDrift>
        @Synchronized get() = recorded.toList()

    val driftCount: Int
        @Synchronized get() = recorded.size

    @Synchronized
    fun clearDrifts() {
        recorded.clear()
    }

    /** Baseline for a wholesale queue replacement: a fresh lease with one manual occurrence per track. */
    @Synchronized
    fun replaceAll(
        tracks: List<MusicTrack>,
        operation: String = "replace",
    ) {
        runOp(operation, tracks) {
            install(tracks)
            compareAndSync(operation, tracks)
        }
    }

    @Synchronized
    fun append(
        track: MusicTrack,
        actual: List<MusicTrack>,
        operation: String = "append",
    ) {
        runOp(operation, actual) {
            val current = currentOrInstall(actual) ?: return@runOp
            current.insertManual(track)
            compareAndSync(operation, actual)
        }
    }

    @Synchronized
    fun insert(
        index: Int,
        track: MusicTrack,
        actual: List<MusicTrack>,
        operation: String = "insert",
    ) {
        runOp(operation, actual) {
            val current = currentOrInstall(actual) ?: return@runOp
            val newId = current.insertManual(track)
            val ids = current.entries().map { it.occurrenceId }.toMutableList()
            ids.remove(newId)
            ids.add(index.coerceIn(0, ids.size), newId)
            current.shuffle(ids)
            compareAndSync(operation, actual)
        }
    }

    @Synchronized
    fun remove(
        index: Int,
        actual: List<MusicTrack>,
        operation: String = "remove",
    ) {
        runOp(operation, actual) {
            val current = currentOrInstall(actual) ?: return@runOp
            val entry = current.entries().getOrNull(index)
            if (entry == null) {
                record(QueueShadowDrift(operation, detail = "no occurrence at index $index"))
                install(actual)
                return@runOp
            }
            val removal = current.removeManual(entry.occurrenceId)
            if (!removal.changed) {
                record(QueueShadowDrift(operation, detail = "occurrence ${entry.occurrenceId} at index $index is not a manual entry"))
                install(actual)
                return@runOp
            }
            compareAndSync(operation, actual)
        }
    }

    @Synchronized
    fun move(
        fromIndex: Int,
        toIndex: Int,
        actual: List<MusicTrack>,
        operation: String = "move",
    ) {
        runOp(operation, actual) {
            val current = currentOrInstall(actual) ?: return@runOp
            val ids = current.entries().map { it.occurrenceId }.toMutableList()
            if (fromIndex !in ids.indices || toIndex !in ids.indices || fromIndex == toIndex) {
                compareAndSync(operation, actual)
                return@runOp
            }
            val moved = ids.removeAt(fromIndex)
            ids.add(toIndex, moved)
            current.shuffle(ids)
            compareAndSync(operation, actual)
        }
    }

    @Synchronized
    fun shuffled(
        actual: List<MusicTrack>,
        operation: String = "shuffle",
        permutation: List<Int>? = null,
    ) {
        runOp(operation, actual) {
            val current = currentOrInstall(actual) ?: return@runOp
            val entries = current.entries()
            if (entries.size != actual.size) {
                compareAndSync(operation, actual)
                return@runOp
            }
            val mapped = ArrayList<QueueOccurrence>(actual.size)
            val order = permutation
            if (order != null &&
                order.size == entries.size &&
                order.toSet().size == entries.size &&
                order.all { it in entries.indices } &&
                order.indices.all { index -> entries[order[index]].track.videoId == actual[index].videoId }
            ) {
                for (index in actual.indices) {
                    val old = entries[order[index]]
                    mapped +=
                        old.copy(
                            track = actual[index],
                            playable = if (old.playable == old.track) actual[index] else old.playable,
                        )
                }
            } else {
                val remaining = entries.toMutableList()
                for (track in actual) {
                    var match = remaining.indexOfFirst { it.track === track }
                    if (match < 0) match = remaining.indexOfFirst { it.track == track }
                    if (match < 0) match = remaining.indexOfFirst { it.track.videoId == track.videoId }
                    if (match < 0) {
                        record(QueueShadowDrift(operation, detail = "manager shuffle introduced ${track.videoId}"))
                        install(actual)
                        return@runOp
                    }
                    val old = remaining.removeAt(match)
                    mapped +=
                        if (old.track === track || old.track == track) {
                            old
                        } else {
                            old.copy(track = track, playable = if (old.playable == old.track) track else old.playable)
                        }
                }
            }
            val snapshot = current.snapshot()
            model = QueueOccurrenceModel.restore(snapshot.copy(revision = snapshot.revision + 1, entries = mapped))
            compareAndSync(operation, actual)
        }
    }

    @Synchronized
    fun replaceTrack(
        index: Int,
        track: MusicTrack,
        actual: List<MusicTrack>,
        operation: String = "replaceTrack",
    ) {
        runOp(operation, actual) {
            val current = currentOrInstall(actual) ?: return@runOp
            val snapshot = current.snapshot()
            val entries = snapshot.entries.toMutableList()
            if (index !in entries.indices) {
                record(QueueShadowDrift(operation, detail = "no occurrence at index $index"))
                install(actual)
                return@runOp
            }
            entries[index] = entries[index].copy(track = track, playable = track)
            model = QueueOccurrenceModel.restore(snapshot.copy(revision = snapshot.revision + 1, entries = entries))
            compareAndSync(operation, actual)
        }
    }

    @Synchronized
    fun clear(operation: String = "clear") {
        runOp(operation, emptyList()) {
            install(emptyList())
            compareAndSync(operation, emptyList())
        }
    }

    private fun currentOrInstall(actual: List<MusicTrack>): QueueOccurrenceModel? {
        model?.let { return it }
        install(actual)
        return null
    }

    private fun install(tracks: List<MusicTrack>) {
        epoch++
        val lease = QueueLease(profileId = SHADOW_PROFILE, queueId = "shadow-queue-$epoch", sessionId = "shadow-session-$epoch")
        val fresh = QueueOccurrenceModel.create(lease)
        for (track in tracks) {
            if (track.videoId.isNotBlank()) fresh.insertManual(track)
        }
        model = fresh
    }

    private fun compareAndSync(
        operation: String,
        actual: List<MusicTrack>,
    ) {
        val current = model ?: return
        val comparison = QueueProjection.compare(current.entries(), actual)
        if (!comparison.matches) {
            record(QueueShadowDrift(operation, comparison.mismatch))
            install(actual)
        }
    }

    private fun record(drift: QueueShadowDrift) {
        recorded += drift
        runCatching { onDrift(drift) }
    }

    private inline fun runOp(
        operation: String,
        actual: List<MusicTrack>,
        block: () -> Unit,
    ) {
        try {
            block()
        } catch (t: Throwable) {
            record(QueueShadowDrift(operation, detail = t.message ?: t::class.java.simpleName))
            runCatching { install(actual) }
        }
    }

    private companion object {
        const val SHADOW_PROFILE = "shadow"
    }
}
