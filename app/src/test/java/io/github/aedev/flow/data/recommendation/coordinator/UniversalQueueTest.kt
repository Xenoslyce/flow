package io.github.aedev.flow.data.recommendation.coordinator

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** ULTRA-059 (V40): universal queue occurrences, manual preservation, replan rules. */
class UniversalQueueTest {
    private fun occ(
        id: String,
        work: String = id,
        origin: QueueOccurrence.Origin = QueueOccurrence.Origin.EXPLICIT_MANUAL,
        validUntil: Long? = null,
    ) = QueueOccurrence(
        occurrenceId = id,
        workId = work,
        editionId = "ed-$work",
        origin = origin,
        validUntilEpochMs = validUntil,
    )

    @Test
    fun `manual duplicates survive verbatim with distinct occurrence ids`() {
        var queue = emptyList<QueueOccurrence>()
        queue = UniversalQueue.enqueueManual(queue, occ("o1", work = "song-a"))
        queue = UniversalQueue.enqueueManual(queue, occ("o2", work = "film-b"))
        queue = UniversalQueue.enqueueManual(queue, occ("o3", work = "song-a"))

        assertThat(queue.map { it.occurrenceId }).containsExactly("o1", "o2", "o3").inOrder()
        assertThat(queue.map { it.workId }).containsExactly("song-a", "film-b", "song-a").inOrder()
    }

    @Test
    fun `remove by occurrence id leaves the duplicate untouched`() {
        val queue = listOf(occ("o1", "a"), occ("o2", "b"), occ("o3", "a"))
        val after = UniversalQueue.remove(queue, "o1")
        assertThat(after.map { it.occurrenceId }).containsExactly("o2", "o3").inOrder()
    }

    @Test
    fun `V40 replan drops expired generated but keeps expired manual visible`() {
        val now = 1_000_000L
        val queue =
            listOf(
                occ("manual-expired", validUntil = now - 1),
                occ("gen-expired", origin = QueueOccurrence.Origin.GENERATED, validUntil = now - 1),
                occ("manual-ok"),
                occ("gen-ok", origin = QueueOccurrence.Origin.GENERATED),
            )
        val plan = UniversalQueue.replan(queue, now)
        assertThat(plan.occurrences.map { it.occurrenceId })
            .containsExactly("manual-expired", "manual-ok", "gen-ok")
            .inOrder()
        assertThat(plan.unavailableManual.map { it.occurrenceId })
            .containsExactly("manual-expired")
    }

    @Test
    fun `move reorders by occurrence id`() {
        val queue = listOf(occ("o1"), occ("o2"), occ("o3"))
        val moved = UniversalQueue.move(queue, "o3", 0)
        assertThat(moved.map { it.occurrenceId }).containsExactly("o3", "o1", "o2").inOrder()
        assertThat(UniversalQueue.move(queue, "missing", 0)).isEqualTo(queue)
    }
}
