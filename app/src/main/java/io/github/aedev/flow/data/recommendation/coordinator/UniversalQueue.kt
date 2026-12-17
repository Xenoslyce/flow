package io.github.aedev.flow.data.recommendation.coordinator

/**
 * One ordered queue across formats (ULTRA-059, unification/crossover.md).
 *
 * Occurrences are the unit: the same work/edition can legitimately appear twice
 * (manual repeats are preserved verbatim), progress belongs to the edition, and
 * replanning may only touch automatic slots — manual entries stay visible even
 * when expired or unavailable, with the reason attached (V40).
 */
internal data class QueueOccurrence(
    val occurrenceId: String,
    val workId: String,
    val editionId: String,
    val origin: Origin,
    /** Resume position in ms for this edition; null means ordinary resume rules apply. */
    val resumeMs: Long? = null,
    /** Live slots carry an explicit budget and end behaviour; null = unbounded. */
    val budgetMs: Long? = null,
    /** Availability validity; null = no known expiry. */
    val validUntilEpochMs: Long? = null,
) {
    enum class Origin { EXPLICIT_MANUAL, GENERATED }

    fun isExpired(nowEpochMs: Long): Boolean = validUntilEpochMs != null && nowEpochMs > validUntilEpochMs
}

internal data class QueuePlan(
    val occurrences: List<QueueOccurrence>,
    /** Manual occurrences past validity, kept visible with their reason (never dropped). */
    val unavailableManual: List<QueueOccurrence> = emptyList(),
)

internal object UniversalQueue {
    /** Appends a manual occurrence verbatim. Duplicate works keep distinct occurrence ids. */
    fun enqueueManual(
        queue: List<QueueOccurrence>,
        occurrence: QueueOccurrence,
    ): List<QueueOccurrence> {
        require(occurrence.origin == QueueOccurrence.Origin.EXPLICIT_MANUAL)
        return queue + occurrence
    }

    /** Generated slots belong after manual ones unless explicitly positioned by the caller. */
    fun appendGenerated(
        queue: List<QueueOccurrence>,
        occurrence: QueueOccurrence,
    ): List<QueueOccurrence> {
        require(occurrence.origin == QueueOccurrence.Origin.GENERATED)
        return queue + occurrence
    }

    /** Removes exactly one occurrence by id; duplicates of the same work are unaffected. */
    fun remove(
        queue: List<QueueOccurrence>,
        occurrenceId: String,
    ): List<QueueOccurrence> = queue.filterNot { it.occurrenceId == occurrenceId }

    fun move(
        queue: List<QueueOccurrence>,
        occurrenceId: String,
        toIndex: Int,
    ): List<QueueOccurrence> {
        val from = queue.indexOfFirst { it.occurrenceId == occurrenceId }
        if (from < 0) return queue
        val item = queue[from]
        val rest = queue.filterIndexed { index, _ -> index != from }
        val target = toIndex.coerceIn(0, rest.size)
        return rest.take(target) + item + rest.drop(target)
    }

    /**
     * Replans automatic slots only: expired GENERATED occurrences drop out, expired
     * MANUAL occurrences stay in place and are also reported as unavailable.
     * [nowEpochMs] is injected so planning stays deterministic and testable.
     */
    fun replan(
        queue: List<QueueOccurrence>,
        nowEpochMs: Long,
    ): QueuePlan {
        val kept = mutableListOf<QueueOccurrence>()
        val unavailableManual = mutableListOf<QueueOccurrence>()
        for (occurrence in queue) {
            when {
                occurrence.origin == QueueOccurrence.Origin.EXPLICIT_MANUAL -> {
                    kept += occurrence
                    if (occurrence.isExpired(nowEpochMs)) unavailableManual += occurrence
                }

                !occurrence.isExpired(nowEpochMs) -> {
                    kept += occurrence
                }
            }
        }
        return QueuePlan(kept, unavailableManual)
    }
}
