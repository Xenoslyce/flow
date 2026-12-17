package io.github.aedev.flow.data.recommendation.coordinator

/**
 * Cross-format slate selection (ULTRA-059, cases V38/V39).
 *
 * Specialized engines rank inside their own domains; this coordinator allocates slate
 * slots across formats by declarative preset quotas, then ranks within each format by
 * calibrated satisfaction. Raw engine scores are never compared across formats — not in
 * pool ranking and not in refill: their scales are incomparable, and catalog volume alone
 * (thousands of YouTube candidates against a handful of films) would otherwise take ~95%
 * of every slate, measured in the relay #59 flood simulation. Quotas encode user intent
 * (representation, opportunity cost); satisfaction decides inside each format's share.
 * Formats without a quota are guaranteed nothing and compete on calibrated satisfaction
 * only in the refill of unfilled slots.
 *
 * Pure and deterministic: independent of item input order; identical inputs produce
 * identical slates. Availability is rechecked here (unavailable items are dropped), but
 * playback resolution stays with the existing player owners.
 */
internal object UniversalCoordinator {
    data class CoordItem(
        val id: String,
        val format: String,
        /** Owning engine's score. Only compared within the same format, never across. */
        val engineScore: Double,
        /**
         * Calibrated probability this item satisfies the current intent, fit on the
         * owning domain's own outcomes. Null means unknown: neutral 0.5, so an
         * uncalibrated format gains no advantage from its raw score scale.
         */
        val satisfaction: Double? = null,
        val available: Boolean = true,
        /** 0..1 urgency for expiring/live items; only ever a near-tie breaker. */
        val liveUrgency: Double = 0.0,
    ) {
        init {
            require(engineScore.isFinite()) { "engineScore must be finite" }
            require(satisfaction == null || (satisfaction.isFinite() && satisfaction in 0.0..1.0)) {
                "satisfaction must be null or within 0..1"
            }
            require(liveUrgency.isFinite() && liveUrgency in 0.0..1.0) { "liveUrgency must be within 0..1" }
        }
    }

    data class CoordRequest(
        val slateSize: Int,
        /** Format -> share of the slate, each within 0..1. Sums above 1 are normalized. */
        val quotaByFormat: Map<String, Double> = emptyMap(),
        /** Live urgency may break near-ties only when the viewer enables it (V39). */
        val liveTieBreakEnabled: Boolean = false,
    ) {
        init {
            quotaByFormat.forEach { (format, share) ->
                require(format.isNotBlank()) { "quota format must be non-blank" }
                require(share.isFinite() && share in 0.0..1.0) { "quota for $format must be within 0..1" }
            }
        }
    }

    private const val NEUTRAL_SATISFACTION = 0.5
    private const val LIVE_TIE_BREAK_BONUS = 0.02

    fun select(
        items: List<CoordItem>,
        request: CoordRequest,
    ): List<CoordItem> {
        if (request.slateSize <= 0) return emptyList()
        // Dedup is deterministic: the canonical row per id is chosen from sorted fields,
        // never from input order.
        val eligible =
            items
                .filter { it.available }
                .sortedWith(
                    compareBy<CoordItem> { it.id }
                        .thenBy { it.format }
                        .thenByDescending { it.satisfaction ?: -1.0 }
                        .thenByDescending { it.engineScore }
                        .thenByDescending { it.liveUrgency },
                ).distinctBy { it.id }
        if (eligible.isEmpty()) return emptyList()

        val byFormat = eligible.groupBy { it.format }
        val allocation = allocate(request.slateSize, byFormat.keys, normalize(request.quotaByFormat))
        val withinFormat = ranking(request.liveTieBreakEnabled)

        val out = mutableListOf<CoordItem>()
        for (format in allocation.keys.sorted()) {
            val slots = allocation[format] ?: 0
            if (slots <= 0) continue
            out += byFormat[format].orEmpty().sortedWith(withinFormat).take(slots)
        }
        if (out.size < request.slateSize) {
            val chosen = out.mapTo(HashSet()) { it.id }
            val rest = eligible.filter { it.id !in chosen }.sortedWith(refillRanking(request.liveTieBreakEnabled))
            out += rest.take(request.slateSize - out.size)
        }
        return out.take(request.slateSize)
    }

    /** Sums above 1 are scaled proportionally so presets stay usable but never over-allocate. */
    private fun normalize(quota: Map<String, Double>): Map<String, Double> {
        // Sum over sorted keys so the floating-point total does not depend on map order.
        val sorted = quota.toSortedMap()
        val total = sorted.values.sum()
        if (total <= 1.0) return sorted
        return sorted.mapValues { (_, share) -> share / total }
    }

    /**
     * Largest-remainder allocation of [slateSize] slots to quoted formats with genuine
     * fractional leftovers. Formats absent from [quota] get nothing here; they compete
     * on calibrated satisfaction in [select]'s refill of unfilled slots.
     */
    private fun allocate(
        slateSize: Int,
        formats: Set<String>,
        quota: Map<String, Double>,
    ): Map<String, Int> {
        val result = mutableMapOf<String, Int>()
        var assigned = 0
        val fractions = mutableListOf<Pair<String, Double>>()
        for (format in formats.sorted()) {
            val share = quota[format] ?: continue
            val exact = share.coerceIn(0.0, 1.0) * slateSize
            val whole = kotlin.math.floor(exact).toInt()
            result[format] = whole
            assigned += whole
            fractions += format to (exact - whole)
        }
        var leftover = (slateSize - assigned).coerceAtLeast(0)
        for ((format, fraction) in fractions.sortedWith(compareByDescending<Pair<String, Double>> { it.second }.thenBy { it.first })) {
            if (leftover <= 0 || fraction <= 0.0) break
            result[format] = result.getOrDefault(format, 0) + 1
            leftover--
        }
        return result
    }

    /** Within-format ordering: calibrated satisfaction, then the owning engine's score. */
    private fun ranking(liveTieBreakEnabled: Boolean): Comparator<CoordItem> =
        compareByDescending<CoordItem> { effectiveSatisfaction(it, liveTieBreakEnabled) }
            .thenByDescending { it.engineScore }
            .thenBy { it.id }

    /**
     * Refill ordering across formats: calibrated satisfaction then id — a transitive
     * total order. Raw engine scores are never consulted here (a conditional
     * same-format score tie-break interleaved with cross-format id ties is
     * non-transitive and violates the Comparator contract).
     */
    private fun refillRanking(liveTieBreakEnabled: Boolean): Comparator<CoordItem> =
        compareByDescending<CoordItem> { effectiveSatisfaction(it, liveTieBreakEnabled) }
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
