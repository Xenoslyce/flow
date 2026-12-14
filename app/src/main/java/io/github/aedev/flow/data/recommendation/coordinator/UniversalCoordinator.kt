package io.github.aedev.flow.data.recommendation.coordinator

/**
 * Cross-format slate selection (ULTRA-059, cases V38/V39).
 *
 * Specialized engines rank inside their own domains; this coordinator allocates slate
 * slots across formats by declarative preset quotas, then ranks within each format by
 * calibrated satisfaction. Raw engine scores are never compared across formats: their
 * scales are incomparable, and catalog volume alone (thousands of YouTube candidates
 * against a handful of films) would otherwise take ~95% of every slate — measured in
 * the flood simulation on relay #59. Quotas encode user intent (representation,
 * opportunity cost); satisfaction decides inside each format's share.
 *
 * Pure and deterministic. Availability is rechecked here (unavailable items are
 * dropped), but playback resolution stays with the existing player owners.
 */
internal object UniversalCoordinator {
    data class CoordItem(
        val id: String,
        val format: String,
        /** Owning engine's score. Used only within-format, never across formats. */
        val engineScore: Double,
        /**
         * Calibrated probability this item satisfies the current intent, fit on the
         * owning domain's own outcomes. Null means unknown: treated as neutral, so an
         * uncalibrated format gains no advantage from raw score scale.
         */
        val satisfaction: Double? = null,
        val remainingMs: Long = 0L,
        val available: Boolean = true,
        /** 0..1 urgency for expiring/live items; only ever a near-tie breaker. */
        val liveUrgency: Double = 0.0,
    )

    data class CoordRequest(
        val slateSize: Int,
        /** Format -> share of the slate (0.0..1.0). Unlisted formats share the remainder. */
        val quotaByFormat: Map<String, Double> = emptyMap(),
        /** Live urgency may break near-ties only when the viewer enables it (V39). */
        val liveTieBreakEnabled: Boolean = false,
    )

    private const val NEUTRAL_SATISFACTION = 0.5
    private const val LIVE_TIE_BREAK_BONUS = 0.02

    fun select(
        items: List<CoordItem>,
        request: CoordRequest,
    ): List<CoordItem> {
        if (request.slateSize <= 0) return emptyList()
        val eligible = items.filter { it.available }
        if (eligible.isEmpty()) return emptyList()

        val byFormat = eligible.groupBy { it.format }
        val allocation = allocate(request.slateSize, byFormat.keys, request.quotaByFormat)

        val out = mutableListOf<CoordItem>()
        for ((format, slots) in allocation) {
            if (slots <= 0) continue
            val pool = byFormat[format].orEmpty()
            out += pool.sortedWith(ranking(request.liveTieBreakEnabled)).take(slots)
        }
        // Quota leftovers (formats that ran dry) refill from the best remaining items
        // across formats by calibrated satisfaction, deterministic id tie-break.
        if (out.size < request.slateSize) {
            val chosen = out.mapTo(HashSet()) { it.id }
            val rest =
                eligible
                    .filter { it.id !in chosen }
                    .sortedWith(ranking(request.liveTieBreakEnabled))
            out += rest.take(request.slateSize - out.size)
        }
        // Invalid presets (shares summing past 1) can over-allocate; never exceed the slate.
        return out.take(request.slateSize)
    }

    /**
     * Slot allocation by largest remainder. Formats with an explicit quota get their
     * share first; the unquota'd remainder is split by eligible-pool presence (each
     * unquota'd format with items gets at least the leftover rotation), deterministically.
     */
    private fun allocate(
        slateSize: Int,
        formats: Set<String>,
        quota: Map<String, Double>,
    ): Map<String, Int> {
        val result = mutableMapOf<String, Int>()
        var assigned = 0
        val fractions = mutableListOf<Pair<String, Double>>()
        for (format in formats) {
            val share = quota[format]
            if (share == null) continue
            val exact = share.coerceIn(0.0, 1.0) * slateSize
            val whole = kotlin.math.floor(exact).toInt()
            result[format] = whole
            assigned += whole
            fractions += format to (exact - whole)
        }
        var leftover = (slateSize - assigned).coerceAtLeast(0)
        // Largest-remainder passes (genuine fractions only); any remaining slots go to
        // the cross-format refill ranking in select(), so unquota'd formats compete on
        // calibrated satisfaction instead of winning slots by name order.
        for ((format, fraction) in fractions.sortedWith(compareByDescending<Pair<String, Double>> { it.second }.thenBy { it.first })) {
            if (leftover <= 0 || fraction <= 0.0) break
            result[format] = result.getOrDefault(format, 0) + 1
            leftover--
        }
        return result
    }

    private fun ranking(liveTieBreakEnabled: Boolean): Comparator<CoordItem> =
        compareByDescending<CoordItem> { effectiveSatisfaction(it, liveTieBreakEnabled) }
            .thenByDescending { it.engineScore }
            .thenBy { it.id }

    private fun effectiveSatisfaction(
        item: CoordItem,
        liveTieBreakEnabled: Boolean,
    ): Double {
        val base = item.satisfaction ?: NEUTRAL_SATISFACTION
        if (!liveTieBreakEnabled) return base
        return base + LIVE_TIE_BREAK_BONUS * item.liveUrgency.coerceIn(0.0, 1.0)
    }
}
