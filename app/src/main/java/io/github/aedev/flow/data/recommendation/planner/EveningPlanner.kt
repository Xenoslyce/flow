package io.github.aedev.flow.data.recommendation.planner

/**
 * Finite-evening planning over eligible references (ULTRA-056, blueprint Ch06).
 *
 * Pure and deterministic: all times come from [PlanRequest], no clock reads. The planner
 * never silently overruns: optional items that do not fit are trimmed and named, and any
 * overrun forced by fixed slots or must-include items is reported as [Plan.shortfallMinutes].
 * Flexible items are placed gap-aware: they fill gaps before/between reserved fixed live
 * slots (earliest-fit), and trimmed items get a backfill pass for leftover gaps. Backfilled
 * items are inserted without a new break (breaks are placed by the main pass).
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
    ) {
        init {
            require(budgetMinutes >= 0) { "budgetMinutes must not be negative" }
            require(breakMinutes >= 0) { "breakMinutes must not be negative" }
            require(breakEveryMinutes == null || breakEveryMinutes > 0) {
                "breakEveryMinutes must be positive when set"
            }
            quotaByFormat.forEach { (format, share) ->
                require(format.isNotBlank()) { "quota format must be non-blank" }
                require(share.isFinite() && share in 0.0..1.0) { "quota for $format must be within 0..1" }
            }
        }
    }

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
        val windowEndMs = request.startEpochMs + budgetMs
        val unavailable = mutableListOf<Unavailable>()
        val eligible = mutableListOf<PlanItem>()
        for (item in request.items) {
            val duration = item.effectiveDurationMs
            when {
                item.kind == Kind.BREAK -> {
                    unavailable += Unavailable(item.id, "invalid item kind")
                }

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
        // Fixed live slots inside the evening window are reserved at their absolute
        // times first; overlapping fixed slots and slots outside the window are reported.
        val fixed = mutableListOf<PlanItem>()
        for (item in eligible.filter { it.kind == Kind.LIVE_FIXED }.sortedWith(compareBy({ it.fixedStartEpochMs }, { it.id }))) {
            val start = item.fixedStartEpochMs!!
            val end = start + item.effectiveDurationMs!!
            when {
                start < request.startEpochMs || end > windowEndMs -> {
                    unavailable += Unavailable(item.id, "outside the evening window")
                }

                fixed.any { other ->
                    val otherStart = other.fixedStartEpochMs!!
                    val otherEnd = otherStart + other.effectiveDurationMs!!
                    start < otherEnd && otherStart < end
                } -> {
                    unavailable += Unavailable(item.id, "overlaps another fixed slot")
                }

                else -> {
                    fixed += item
                }
            }
        }
        for (item in fixed) {
            val start = item.fixedStartEpochMs!!
            slots += PlannedSlot(item.id, item.kind, start, start + item.effectiveDurationMs!!)
        }
        val fixedIds = fixed.mapTo(HashSet()) { it.id }

        val flexible =
            eligible
                .filter { it.kind != Kind.LIVE_FIXED && it.id !in fixedIds }
                .sortedWith(
                    compareByDescending<PlanItem> { it.id in request.mustIncludeIds }
                        .thenByDescending { it.priority }
                        .thenBy { it.id },
                )

        // Quota targets are shares of the in-window media budget; formats without a quota
        // share whatever remains after must-include items.
        val mediaBudgetMs = (budgetMs - fixed.sumOf { it.effectiveDurationMs!! }).coerceAtLeast(0L)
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
        val pending =
            flexible.filterNot { it.id in request.mustIncludeIds }.toMutableList()
        var cursor = request.startEpochMs
        var mediaSinceBreakMs = 0L

        fun occupied(): List<WatchPair> = slots.map { WatchPair(it.startEpochMs, it.endEpochMs) }.sortedBy { it.start }

        /**
         * Earliest start >= [earliest] at which a block of [breakMs] + [durationMs] does not
         * overlap any reserved block. Returns null when it would end past the window.
         */
        fun earliestFit(
            earliest: Long,
            breakMs: Long,
            durationMs: Long,
            allowOverrun: Boolean,
        ): Long? {
            val blocks = occupied()
            var start = earliest
            while (true) {
                val end = start + breakMs + durationMs
                val hit = blocks.firstOrNull { start < it.end && end > it.start } ?: break
                start = hit.end
            }
            val end = start + breakMs + durationMs
            if (!allowOverrun && end > windowEndMs) return null
            return start
        }

        fun place(
            item: PlanItem,
            breakMs: Long,
            start: Long,
        ) {
            val duration = item.effectiveDurationMs!!
            if (breakMs > 0) {
                slots += PlannedSlot(BREAK_ID, Kind.BREAK, start, start + breakMs)
            }
            val itemStart = start + breakMs
            slots += PlannedSlot(item.id, item.kind, itemStart, itemStart + duration)
            plannedByFormat.merge(item.format, duration, Long::plus)
            cursor = maxOf(cursor, itemStart + duration)
            mediaSinceBreakMs = if (breakMs > 0) duration else mediaSinceBreakMs + duration
        }

        /**
         * A break is only meaningful between media: when gap-filling would place the
         * break before every existing media slot (out-of-order start), drop the break.
         */
        fun resolveStart(
            earliest: Long,
            rawBreakMs: Long,
            durationMs: Long,
            allowOverrun: Boolean,
        ): Pair<Long, Long>? {
            var breakMs = rawBreakMs
            var start = earliestFit(earliest, breakMs, durationMs, allowOverrun) ?: return null
            if (breakMs > 0 && slots.none { it.kind != Kind.BREAK && it.endEpochMs <= start }) {
                breakMs = 0L
                start = earliestFit(earliest, 0L, durationMs, allowOverrun) ?: return null
            }
            return start to breakMs
        }

        // Must-include items first (never trimmed; overrun surfaces as shortfall).
        for (item in flexible) {
            if (item.id !in request.mustIncludeIds) continue
            val duration = item.effectiveDurationMs!!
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
            val resolved = resolveStart(cursor, breakMs, duration, allowOverrun = true) ?: (cursor to 0L)
            place(item, resolved.second, resolved.first)
        }

        // Quota-greedy flexible pass, then backfill any trimmed item into leftover gaps
        // (e.g. before a reserved live slot) in the same deterministic priority order.
        val dropped = mutableListOf<PlanItem>()
        while (pending.isNotEmpty()) {
            val next =
                pending.minWithOrNull(
                    compareBy<PlanItem> { quotaStanding(it.format) }
                        .thenByDescending { it.priority }
                        .thenBy { it.id },
                )!!
            pending.remove(next)
            val duration = next.effectiveDurationMs!!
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
            // Start from the window opening, not the cursor: gaps before reserved fixed
            // slots are filled too, not only by the backfill of trimmed items.
            val resolved = resolveStart(request.startEpochMs, breakMs, duration, allowOverrun = false)
            if (resolved != null) {
                place(next, resolved.second, resolved.first)
            } else {
                dropped += next
            }
        }
        // Backfill passes fill remaining gaps before/between reserved slots, no new break.
        for (item in dropped) {
            val start = earliestFit(request.startEpochMs, 0L, item.effectiveDurationMs!!, allowOverrun = false)
            if (start != null) place(item, 0L, start) else trimmed += item.id
        }
        trimmed.sortWith(compareBy({ flexible.indexOfFirst { f -> f.id == it } }))

        slots.sortWith(compareBy({ it.startEpochMs }, { it.endEpochMs }, { it.itemId }))
        val plannedEnd = slots.maxOfOrNull { it.endEpochMs } ?: request.startEpochMs
        val overrunMs = plannedEnd - windowEndMs
        val shortfallMinutes =
            if (overrunMs > 0) ((overrunMs + MINUTE_MS - 1) / MINUTE_MS).toInt() else 0
        return Plan(slots, shortfallMinutes, trimmed, unavailable)
    }

    private data class WatchPair(
        val start: Long,
        val end: Long,
    )
}
