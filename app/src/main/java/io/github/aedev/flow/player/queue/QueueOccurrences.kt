package io.github.aedev.flow.player.queue

import io.github.aedev.flow.data.music.model.MusicTrack

/** One queue epoch and playback session; a station claim adds its durable id + generation. */
data class QueueLease(
    val profileId: String,
    val queueId: String,
    val sessionId: String,
    val stationClaim: StationClaim? = null,
)

data class StationClaim(
    val stationId: String,
    val generation: Long,
)

/** The authority a radio/station request was issued under; stale tickets are rejected at commit. */
data class QueueTicket(
    val lease: QueueLease,
    val laneGeneration: Long,
    val request: Long,
)

enum class OccurrenceMode { MANUAL, RADIO, STATION }

/**
 * One queue entry. [occurrenceId] is the stable identity every edit and play accounting uses;
 * identical tracks appended twice keep separate occurrences. [owner] is null for listener entries;
 * radio/station occurrences carry the lease that admitted them.
 */
data class QueueOccurrence(
    val occurrenceId: Long,
    val track: MusicTrack,
    val playable: MusicTrack = track,
    val owner: QueueLease? = null,
    val pickId: Long? = null,
    val mode: OccurrenceMode = OccurrenceMode.MANUAL,
)

data class QueueReceipt(
    val pickId: Long,
    val occurrenceId: Long,
    val indexAtCommit: Int,
)

enum class AdmissionReject {
    WRONG_LEASE,
    STALE_LANE,
    STALE_REVISION,
    DUPLICATE_PICK,
    EXPIRED_PICK,
    INVALID_OFFER,
}

data class QueueAdmission(
    val revision: Long,
    val admitted: List<QueueReceipt>,
    val rejected: Map<Long, AdmissionReject>,
    val changed: Boolean,
)

data class QueueRemoval(
    val revision: Long,
    val removed: Set<Long>,
    val rejected: Set<Long>,
    val changed: Boolean,
)

data class QueuePick(
    val pickId: Long,
    val track: MusicTrack,
    val playable: MusicTrack = track,
)

data class QueueSnapshot(
    val lease: QueueLease,
    val revision: Long,
    val laneGeneration: Long,
    val entries: List<QueueOccurrence>,
    val occurrenceOfCurrent: Long?,
)

/**
 * Pure occurrence/ownership model for the queue (ULTRA-024 Q1; Astra §1). It is intentionally not
 * wired into the player yet: this pins the identity, admission receipt, ownership-trim and shuffle
 * contracts first, so the manager can adopt it without guessing. All mutations are synchronous,
 * revision-fenced and return receipts/rejections; mutable state is never exposed.
 */
class QueueOccurrenceModel private constructor(
    lease: QueueLease,
    private val idSource: (() -> Long)?,
    private var nextId: Long,
) {
    private var activeLease: QueueLease = lease
    private var currentRevision: Long = 0L
    private var currentLaneGeneration: Long = 0L
    private val items = ArrayList<QueueOccurrence>()
    private val receipts = HashMap<Long, QueueReceipt>()
    private val retiredPicks = HashSet<Long>()
    private var currentOccurrence: Long? = null

    private fun mint(): Long = idSource?.invoke()?.also { nextId = maxOf(nextId, it + 1) } ?: nextId++

    val lease: QueueLease get() = activeLease
    val revision: Long get() = currentRevision
    val laneGeneration: Long get() = currentLaneGeneration

    fun entries(): List<QueueOccurrence> = items.toList()

    fun current(): Long? = currentOccurrence

    fun snapshot(): QueueSnapshot =
        QueueSnapshot(
            lease = activeLease,
            revision = currentRevision,
            laneGeneration = currentLaneGeneration,
            entries = items.toList(),
            occurrenceOfCurrent = currentOccurrence,
        )

    /** Invalidates in-flight requests (a tune chip): old tickets fail with STALE_LANE. */
    fun bumpLane(): Long {
        currentLaneGeneration++
        return currentLaneGeneration
    }

    /** A fresh ticket for the current lease and lane, as a caller would mint before fetching. */
    fun ticket(request: Long): QueueTicket = QueueTicket(activeLease, currentLaneGeneration, request)

    /** Manual append or play-next: always a new unowned occurrence, even for the same bytes. */
    fun insertManual(
        track: MusicTrack,
        afterOccurrenceId: Long? = null,
    ): Long {
        require(track.videoId.isNotBlank()) { "manual track must have a videoId" }
        val index =
            if (afterOccurrenceId == null) {
                items.size
            } else {
                val found = items.indexOfFirst { it.occurrenceId == afterOccurrenceId }
                require(found >= 0) { "anchor occurrence $afterOccurrenceId not in queue" }
                found + 1
            }
        val id = mint()
        items.add(index, QueueOccurrence(occurrenceId = id, track = track, mode = OccurrenceMode.MANUAL))
        currentRevision++
        return id
    }

    /**
     * Admits radio/station [picks] under [ticket]. Stale lease/lane/revision tickets are rejected
     * without mutation; a replayed pickId returns its original receipt (or EXPIRED if removed), never
     * a second entry. Receipts carry the committed occurrence id and index.
     */
    fun admit(
        ticket: QueueTicket,
        picks: List<QueuePick>,
        expectedRevision: Long? = null,
    ): QueueAdmission {
        fun rejectAll(reason: AdmissionReject) =
            QueueAdmission(currentRevision, emptyList(), picks.associate { it.pickId to reason }, changed = false)

        if (ticket.lease != activeLease) return rejectAll(AdmissionReject.WRONG_LEASE)
        if (ticket.laneGeneration != currentLaneGeneration) return rejectAll(AdmissionReject.STALE_LANE)
        if (expectedRevision != null && expectedRevision != currentRevision) return rejectAll(AdmissionReject.STALE_REVISION)

        val admitted = ArrayList<QueueReceipt>()
        val rejected = LinkedHashMap<Long, AdmissionReject>()
        val newEntries = ArrayList<Pair<QueuePick, OccurrenceMode>>()
        val seenNewPicks = HashSet<Long>()
        for (pick in picks) {
            val existing = receipts[pick.pickId]
            when {
                existing != null && items.any { it.occurrenceId == existing.occurrenceId } -> {
                    admitted += existing
                }

                pick.pickId in retiredPicks || existing != null -> {
                    rejected[pick.pickId] = AdmissionReject.EXPIRED_PICK
                }

                !seenNewPicks.add(pick.pickId) -> {
                    rejected[pick.pickId] = AdmissionReject.DUPLICATE_PICK
                }

                pick.track.videoId.isBlank() -> {
                    rejected[pick.pickId] = AdmissionReject.INVALID_OFFER
                }

                else -> {
                    newEntries += pick to modeFor(ticket)
                }
            }
        }
        if (newEntries.isEmpty()) {
            return QueueAdmission(currentRevision, admitted, rejected, changed = false)
        }
        for ((pick, mode) in newEntries) {
            val id = mint()
            items +=
                QueueOccurrence(
                    occurrenceId = id,
                    track = pick.track,
                    playable = pick.playable,
                    owner = activeLease,
                    pickId = pick.pickId,
                    mode = mode,
                )
            val receipt = QueueReceipt(pick.pickId, id, items.lastIndex)
            receipts[pick.pickId] = receipt
            admitted += receipt
        }
        currentRevision++
        return QueueAdmission(currentRevision, admitted, rejected, changed = true)
    }

    private fun modeFor(ticket: QueueTicket): OccurrenceMode =
        if (ticket.lease.stationClaim !=
            null
        ) {
            OccurrenceMode.STATION
        } else {
            OccurrenceMode.RADIO
        }

    /**
     * Removes only occurrences owned by [owner]; manual entries and another lease's entries are
     * rejected even if their ids are named. Stale expectedRevision removes nothing.
     */
    fun removeOwned(
        owner: QueueLease,
        occurrenceIds: Set<Long>,
        expectedRevision: Long? = null,
    ): QueueRemoval {
        if (expectedRevision != null && expectedRevision != currentRevision) {
            return QueueRemoval(currentRevision, emptySet(), occurrenceIds, changed = false)
        }
        val removed = LinkedHashSet<Long>()
        val rejected = LinkedHashSet<Long>()
        for (id in occurrenceIds) {
            val entry = items.firstOrNull { it.occurrenceId == id }
            if (entry == null || entry.owner != owner || entry.owner == null) {
                rejected += id
                continue
            }
            items.remove(entry)
            removed += id
            entry.pickId?.let {
                receipts.remove(it)
                retiredPicks += it
            }
            if (currentOccurrence == id) currentOccurrence = null
        }
        if (removed.isNotEmpty()) currentRevision++
        return QueueRemoval(currentRevision, removed, rejected, changed = removed.isNotEmpty())
    }

    /** Removes an explicit listener entry; an owned automatic entry is refused here. */
    fun removeManual(
        occurrenceId: Long,
        expectedRevision: Long? = null,
    ): QueueRemoval {
        if (expectedRevision != null && expectedRevision != currentRevision) {
            return QueueRemoval(currentRevision, emptySet(), setOf(occurrenceId), changed = false)
        }
        val entry = items.firstOrNull { it.occurrenceId == occurrenceId }
        if (entry == null || entry.owner != null || entry.mode != OccurrenceMode.MANUAL) {
            return QueueRemoval(currentRevision, emptySet(), setOf(occurrenceId), changed = false)
        }
        items.remove(entry)
        if (currentOccurrence == occurrenceId) currentOccurrence = null
        currentRevision++
        return QueueRemoval(currentRevision, setOf(occurrenceId), emptySet(), changed = true)
    }

    /**
     * Trims upcoming automatic occurrences owned by [owner] that are not in [keepIds]. History at or
     * before the current occurrence, listener entries and foreign owners are never touched.
     */
    fun trimUpcoming(
        owner: QueueLease,
        keepIds: Set<Long>,
        expectedRevision: Long? = null,
    ): QueueRemoval {
        if (expectedRevision != null && expectedRevision != currentRevision) {
            return QueueRemoval(currentRevision, emptySet(), emptySet(), changed = false)
        }
        val currentIndex = currentOccurrence?.let { id -> items.indexOfFirst { it.occurrenceId == id } } ?: -1
        val removed = LinkedHashSet<Long>()
        for (index in items.indices.reversed()) {
            if (index <= currentIndex) continue
            val entry = items[index]
            if (entry.owner == owner && entry.owner != null && entry.occurrenceId !in keepIds) {
                items.removeAt(index)
                removed += entry.occurrenceId
                entry.pickId?.let {
                    receipts.remove(it)
                    retiredPicks += it
                }
            }
        }
        if (removed.isNotEmpty()) currentRevision++
        return QueueRemoval(currentRevision, removed, emptySet(), changed = removed.isNotEmpty())
    }

    /** Shuffle only permutes tokens; no entry loses identity, ownership or current position. */
    fun shuffle(order: List<Long>) {
        require(order.size == items.size) { "shuffle must list every occurrence once" }
        require(order.toSet().size == items.size) { "shuffle order has duplicate occurrence ids" }
        val byId = items.associateBy { it.occurrenceId }
        require(order.all { it in byId }) { "shuffle names an occurrence not in the queue" }
        val reordered = order.map { byId.getValue(it) }
        items.clear()
        items.addAll(reordered)
        currentRevision++
    }

    fun setCurrent(occurrenceId: Long) {
        require(items.any { it.occurrenceId == occurrenceId }) { "current occurrence $occurrenceId not in queue" }
        currentOccurrence = occurrenceId
        currentRevision++
    }

    /** Records a result for an occurrence without changing order (e.g. accepted copy substitution). */
    fun substantiate(
        occurrenceId: Long,
        expectedRevision: Long,
        playable: MusicTrack,
    ): QueueRemoval {
        if (expectedRevision != currentRevision) {
            return QueueRemoval(currentRevision, emptySet(), setOf(occurrenceId), changed = false)
        }
        val index = items.indexOfFirst { it.occurrenceId == occurrenceId }
        if (index < 0) return QueueRemoval(currentRevision, emptySet(), setOf(occurrenceId), changed = false)
        items[index] = items[index].copy(playable = playable)
        currentRevision++
        return QueueRemoval(currentRevision, setOf(occurrenceId), emptySet(), changed = true)
    }

    companion object {
        fun create(lease: QueueLease): QueueOccurrenceModel = QueueOccurrenceModel(lease, null, 1L)

        fun create(
            lease: QueueLease,
            idSource: () -> Long,
        ): QueueOccurrenceModel = QueueOccurrenceModel(lease, idSource, 1L)

        /** Restores a validated snapshot keeping every occurrence id, lease and receipt identity. */
        fun restore(snapshot: QueueSnapshot): QueueOccurrenceModel {
            val ids = snapshot.entries.map { it.occurrenceId }
            require(ids.size == ids.toSet().size) { "snapshot has duplicate occurrence ids" }
            snapshot.occurrenceOfCurrent?.let { require(it in ids) { "snapshot current is not in entries" } }
            val model = QueueOccurrenceModel(snapshot.lease, null, (ids.maxOrNull() ?: 0L) + 1L)
            model.currentRevision = snapshot.revision
            model.currentLaneGeneration = snapshot.laneGeneration
            model.items.addAll(snapshot.entries)
            model.currentOccurrence = snapshot.occurrenceOfCurrent
            for (entry in snapshot.entries) {
                val pickId = entry.pickId ?: continue
                model.receipts[pickId] = QueueReceipt(pickId, entry.occurrenceId, snapshot.entries.indexOf(entry))
            }
            return model
        }
    }
}
