package io.github.aedev.flow.data.recommendation.planner

/**
 * Finite-evening planning over eligible references (ULTRA-056, blueprint Ch06).
 *
 * Pure and deterministic: all times come from [PlanRequest], no clock reads. The planner
 * never silently overruns: optional items that do not fit are trimmed and named, and any
 * overrun forced by fixed slots or must-include items is reported as [Plan.shortfallMinutes].
 * Format quotas come from declarative user presets (see [PlanRequest.quotaByFormat]) so the
 * representation-vs-satisfaction tradeoff stays visible and user-owned (flood sim, ULTRA-059).
 */
internal object EveningPlanner {
    enum class Kind { ON_DEMAND, LIVE_FIXED, BREAK }

    data class PlanItem(
        val id: String,
        val format: String,
        val durationMs: Long?,
        val remainingMs: Long? = null,
        val bytesAvailable: Boolean = true,
        val kind: Kind = Kind.ON_DEMAND,
        val fixedStartEpochMs: Long? = null,
        /** Higher plans earlier among flexible items of the same quota standing. */
        val priority: Int = 0,
    ) {
        val effectiveDurationMs: Long? get() = remainingMs ?: durationMs
    }

    data class PlanRequest(
        val startEpochMs: Long,
        val budgetMinutes: Int,
        val breakMinutes: Int = 0,
        val breakEveryMinutes: Int? = null,
        val offlineOnly: Boolean = false,
        /** Format -> share of the media budget (0.0..1.0). Formats absent get no quota target. */
        val quotaByFormat: Map<String, Double> = emptyMap(),
        val mustIncludeIds: Set<String> = emptySet(),
        val items: List<PlanItem>,
    )

    data class PlannedSlot(
        val itemId: String,
        val kind: Kind,
        val startEpochMs: Long,
        val endEpochMs: Long,
    )

    data class Unavailable(
        val itemId: String,
        val reason: String,
    )

    data class Plan(
        val slots: List<PlannedSlot>,
        val shortfallMinutes: Int,
        val trimmedIds: List<String>,
        val unavailable: List<Unavailable>,
    )

    private const val BREAK_ID = "__break__"
    private const val MINUTE_MS = 60_000L

    fun plan(request: PlanRequest): Plan {
        val budgetMs = request.budgetMinutes * MINUTE_MS
        val unavailable = mutableListOf<Unavailable>()
        val eligible = mutableListOf<PlanItem>()
        for (item in request.items) {
            val duration = item.effectiveDurationMs
            when {
                duration == null -> {
                    unavailable += Unavailable(item.id, "unknown duration")
                }

                duration <= 0 -> {
                    unavailable += Unavailable(item.id, "unknown duration")
                }

                request.offlineOnly && !item.bytesAvailable -> {
                    unavailable += Unavailable(item.id, "bytes unavailable offline")
                }

                item.kind == Kind.LIVE_FIXED && item.fixedStartEpochMs == null -> {
                    unavailable += Unavailable(item.id, "missing fixed start")
                }

                else -> {
                    eligible += item
                }
            }
        }

        val slots = mutableListOf<PlannedSlot>()
        // Fixed live slots are reserved at their absolute times first.
        val fixed =
            eligible
                .filter { it.kind == Kind.LIVE_FIXED }
                .sortedBy { it.fixedStartEpochMs }
        for (item in fixed) {
            val start = item.fixedStartEpochMs!!
            slots += PlannedSlot(item.id, item.kind, start, start + item.effectiveDurationMs!!)
        }
        val fixedIds = fixed.mapTo(HashSet()) { it.id }

        val flexible =
            eligible
                .filter { it.id !in fixedIds }
                .sortedWith(
                    compareByDescending<PlanItem> { it.id in request.mustIncludeIds }
                        .thenByDescending { it.priority }
                        .thenBy { it.id },
                )

        // Quota targets are shares of the media budget; formats without a quota share
        // whatever remains after must-include items.
        val mediaBudgetMs = budgetMs - fixed.sumOf { it.effectiveDurationMs!! }
        val quotaTargetMs =
            request.quotaByFormat.mapValues { (_, share) -> (share * mediaBudgetMs).toLong() }
        val plannedByFormat = mutableMapOf<String, Long>()
        fixed.forEach { plannedByFormat.merge(it.format, it.effectiveDurationMs!!, Long::plus) }

        // Smallest standing fills first; unquota'd or quota-exhausted formats go last.
        fun quotaStanding(format: String): Double {
            val target = quotaTargetMs[format] ?: return Double.POSITIVE_INFINITY
            if (target <= 0L) return Double.POSITIVE_INFINITY
            return plannedByFormat[format]?.toDouble()?.div(target) ?: 0.0
        }

        val trimmed = mutableListOf<String>()
        var cursor = request.startEpochMs
        var mediaSinceBreakMs = 0L

        val pending = flexible.toMutableList()
        while (pending.isNotEmpty()) {
            // Must-include first, then furthest below quota, then priority, then id.
            val next =
                pending.minWithOrNull(
                    compareByDescending<PlanItem> { it.id in request.mustIncludeIds }
                        .thenBy { quotaStanding(it.format) }
                        .thenByDescending { it.priority }
                        .thenBy { it.id },
                )!!
            val duration = next.effectiveDurationMs!!
            val must = next.id in request.mustIncludeIds
            val breakMs =
                if (
                    request.breakMinutes > 0 &&
                    request.breakEveryMinutes != null &&
                    mediaSinceBreakMs > 0 &&
                    mediaSinceBreakMs + duration > request.breakEveryMinutes * MINUTE_MS
                ) {
                    request.breakMinutes * MINUTE_MS
                } else {
                    0L
                }
            // Flexible items fill gaps but never overlap a reserved fixed slot:
            // advance past any fixed interval the item would cross.
            var start = cursor
            var end = start + breakMs + duration
            for (slot in slots) {
                if (slot.kind == Kind.LIVE_FIXED && start < slot.endEpochMs && end > slot.startEpochMs) {
                    start = slot.endEpochMs
                    end = start + breakMs + duration
                }
            }
            val overrun = end - (request.startEpochMs + budgetMs)
            if (overrun > 0 && !must) {
                trimmed += next.id
                pending.remove(next)
                continue
            }
            if (breakMs > 0) {
                slots += PlannedSlot(BREAK_ID, Kind.BREAK, start, start + breakMs)
                mediaSinceBreakMs = 0
            }
            slots += PlannedSlot(next.id, next.kind, start + breakMs, end)
            plannedByFormat.merge(next.format, duration, Long::plus)
            cursor = end
            mediaSinceBreakMs += duration
            pending.remove(next)
        }

        slots.sortBy { it.startEpochMs }
        val plannedEnd = slots.maxOfOrNull { it.endEpochMs } ?: request.startEpochMs
        val overrunMs = plannedEnd - (request.startEpochMs + budgetMs)
        val shortfallMinutes =
            if (overrunMs > 0) ((overrunMs + MINUTE_MS - 1) / MINUTE_MS).toInt() else 0
        return Plan(slots, shortfallMinutes, trimmed, unavailable)
    }
}
