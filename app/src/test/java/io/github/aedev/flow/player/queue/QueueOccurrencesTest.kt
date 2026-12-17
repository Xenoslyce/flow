package io.github.aedev.flow.player.queue

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test
import kotlin.random.Random

/**
 * Pure occurrence/ownership contract (ULTRA-024 Q1, Astra §1): [manual X, radio X, manual X]
 * survives reorder/retune/owned removal, stale tickets never mutate, receipts replay idempotently,
 * and a seeded oracle matches inserts, owned trims and shuffle permutations.
 */
class QueueOccurrencesTest {
    private fun track(
        id: String,
        title: String = id,
    ) = MusicTrack(videoId = id, title = title, artist = "Artist", thumbnailUrl = "", duration = 180)

    private val lease = QueueLease("profile", "queue", "session")

    @Test
    fun `manual X radio X manual X keeps every occurrence through shuffle and owned removal`() {
        val model = QueueOccurrenceModel.create(lease)
        val manualFirst = model.insertManual(track("X", "manual first"))
        model.setCurrent(manualFirst)
        val ticket = model.ticket(request = 1)
        val admitted =
            model.admit(
                ticket,
                listOf(QueuePick(pickId = 11, track = track("X", "radio copy"))),
                expectedRevision = model.revision,
            )
        val radioId = admitted.admitted.single().occurrenceId
        val manualLast = model.insertManual(track("X", "manual last"), afterOccurrenceId = radioId)

        assertThat(model.entries().map { it.occurrenceId }).containsExactly(manualFirst, radioId, manualLast).inOrder()
        assertThat(model.entries().map { it.track.title })
            .containsExactly("manual first", "radio copy", "manual last")
            .inOrder()
        assertThat(model.entries().map { it.mode })
            .containsExactly(OccurrenceMode.MANUAL, OccurrenceMode.RADIO, OccurrenceMode.MANUAL)
            .inOrder()

        model.shuffle(listOf(manualLast, manualFirst, radioId))
        assertThat(model.entries().map { it.occurrenceId }).containsExactly(manualLast, manualFirst, radioId).inOrder()
        assertThat(model.current()).isEqualTo(manualFirst)

        val removed = model.removeOwned(lease, setOf(manualFirst, radioId, manualLast))
        assertThat(removed.removed).containsExactly(radioId)
        assertThat(removed.rejected).containsExactly(manualFirst, manualLast)
        assertThat(model.entries().map { it.occurrenceId }).containsExactly(manualLast, manualFirst).inOrder()
    }

    @Test
    fun `stale lease, lane and revision tickets reject without mutation`() {
        val model = QueueOccurrenceModel.create(lease)
        val ticket = model.ticket(request = 1)
        val before = model.snapshot()

        val wrongLease = model.admit(ticket.copy(lease = lease.copy(sessionId = "other")), listOf(QueuePick(1, track("a"))))
        assertThat(wrongLease.rejected[1L]).isEqualTo(AdmissionReject.WRONG_LEASE)
        assertThat(model.snapshot()).isEqualTo(before)

        model.bumpLane()
        val staleLane = model.admit(ticket, listOf(QueuePick(1, track("a"))))
        assertThat(staleLane.rejected[1L]).isEqualTo(AdmissionReject.STALE_LANE)
        assertThat(model.entries()).isEmpty()
        assertThat(model.revision).isEqualTo(before.revision)

        val fresh = model.ticket(request = 2)
        val staleRevision = model.admit(fresh, listOf(QueuePick(1, track("a"))), expectedRevision = model.revision - 1)
        assertThat(staleRevision.rejected[1L]).isEqualTo(AdmissionReject.STALE_REVISION)
        assertThat(model.entries()).isEmpty()

        val accepted = model.admit(fresh, listOf(QueuePick(1, track("a")), QueuePick(2, track("b"))), expectedRevision = model.revision)
        assertThat(accepted.changed).isTrue()
        assertThat(accepted.admitted).hasSize(2)
        val replay = model.admit(fresh, listOf(QueuePick(1, track("a"))), expectedRevision = model.revision)
        assertThat(replay.changed).isFalse()
        assertThat(replay.admitted.map { it.occurrenceId }).containsExactly(accepted.admitted.first().occurrenceId)
        assertThat(model.entries()).hasSize(2)

        val radioId = accepted.admitted.first().occurrenceId
        model.removeOwned(lease, setOf(radioId), expectedRevision = model.revision)
        val expired = model.admit(fresh, listOf(QueuePick(1, track("a"))))
        assertThat(expired.rejected[1L]).isEqualTo(AdmissionReject.EXPIRED_PICK)
        assertThat(model.entries().map { it.track.videoId }).containsExactly("b")
    }

    @Test
    fun `trim upcoming keeps history, manual entries and foreign owners`() {
        val stationLease = lease.copy(stationClaim = StationClaim("station-1", 7))
        val model = QueueOccurrenceModel.create(stationLease)
        val history = model.insertManual(track("history"))
        model.setCurrent(history)
        val keep =
            model.admit(
                model.ticket(1),
                listOf(QueuePick(1, track("keep")), QueuePick(2, track("drop"))),
                expectedRevision = model.revision,
            )
        val keepId = keep.admitted[0].occurrenceId
        val dropId = keep.admitted[1].occurrenceId
        val manualTail = model.insertManual(track("manual-tail"))
        val owner = model.lease
        val removed = model.trimUpcoming(owner, keepIds = setOf(keepId))

        assertThat(removed.removed).containsExactly(dropId)
        assertThat(model.entries().map { it.occurrenceId }).containsExactly(history, keepId, manualTail).inOrder()
        assertThat(model.entries().first { it.occurrenceId == keepId }.mode).isEqualTo(OccurrenceMode.STATION)
    }

    @Test
    fun `snapshot restore keeps occurrence identities, receipts and ownership`() {
        val model = QueueOccurrenceModel.create(lease)
        val manual = model.insertManual(track("m"))
        model.admit(model.ticket(1), listOf(QueuePick(5, track("r"))), expectedRevision = model.revision)
        model.setCurrent(manual)
        val snapshot = model.snapshot()

        val restored = QueueOccurrenceModel.restore(snapshot)
        assertThat(restored.snapshot()).isEqualTo(snapshot)
        val replay = restored.admit(restored.ticket(2), listOf(QueuePick(5, track("r"))))
        val removed = restored.removeOwned(restored.lease, snapshot.entries.map { it.occurrenceId }.toSet())

        assertThat(replay.changed).isFalse()
        assertThat(replay.admitted.single().occurrenceId).isEqualTo(snapshot.entries.first { it.pickId == 5L }.occurrenceId)
        assertThat(removed.removed).hasSize(1)
        assertThat(restored.entries().map { it.occurrenceId }).containsExactly(manual)
    }

    @Test
    fun `seeded oracle matches inserts, admissions, owned trims and shuffles`() {
        for (seed in 1..20) {
            val random = Random(seed)
            val model = QueueOccurrenceModel.create(lease)
            val oracle = ArrayList<Pair<Long, Boolean>>() // occurrence id to isManual
            var pickId = 1_000L
            var request = 1L
            repeat(120) {
                when (random.nextInt(5)) {
                    0 -> {
                        val anchor = if (oracle.isEmpty() || random.nextBoolean()) null else oracle[random.nextInt(oracle.size)].first
                        val index = if (anchor == null) oracle.size else oracle.indexOfFirst { it.first == anchor } + 1
                        val id = model.insertManual(track("m${random.nextInt(50)}"), afterOccurrenceId = anchor)
                        oracle.add(index, id to true)
                    }

                    1 -> {
                        val picks =
                            List(1 + random.nextInt(3)) {
                                QueuePick(pickId++, track("p${random.nextInt(50)}"))
                            }
                        val result = model.admit(model.ticket(request++), picks, expectedRevision = model.revision)
                        assertThat(result.changed).isTrue()
                        result.admitted.forEach { oracle += it.occurrenceId to false }
                    }

                    2 -> {
                        if (oracle.isNotEmpty()) {
                            val ids = oracle.map { it.first }.filter { random.nextBoolean() }.toSet()
                            val result = model.removeOwned(lease, ids, expectedRevision = model.revision)
                            val expectedRemoved = oracle.filter { !it.second && it.first in ids }.map { it.first }.toSet()
                            assertThat(result.removed).isEqualTo(expectedRemoved)
                            oracle.removeAll { !it.second && it.first in ids }
                        }
                    }

                    3 -> {
                        if (oracle.size > 1) {
                            val order = oracle.map { it.first }.shuffled(random)
                            model.shuffle(order)
                            val byId = oracle.associateBy { it.first }
                            oracle.clear()
                            oracle.addAll(order.map { byId.getValue(it) })
                        }
                    }

                    else -> {
                        if (oracle.isNotEmpty()) {
                            val keep = oracle.map { it.first }.filter { random.nextBoolean() }.toSet()
                            val before = oracle.toList()
                            model.trimUpcoming(lease, keep, expectedRevision = model.revision)
                            // No current is set: every entry is upcoming, so unkept non-manual entries go.
                            oracle.removeAll { !it.second && it.first !in keep }
                            assertThat(oracle.size).isAtMost(before.size)
                        }
                    }
                }
                assertThat(model.entries().map { it.occurrenceId to (it.mode == OccurrenceMode.MANUAL) })
                    .isEqualTo(oracle)
            }
            assertThat(model.entries().map { it.occurrenceId }.toSet()).hasSize(model.entries().size)
        }
    }
}
