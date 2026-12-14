package io.github.aedev.flow.data.recommendation

/**
 * Watched-interval algebra for "only what I missed" (ULTRA-058, blueprint Ch04).
 *
 * Watched state is a set of timeline intervals per edition, never a single percentage:
 * a percentage cannot say *which* minutes of an edit were already seen in the source
 * stream. All functions here are pure and operate on merged interval lists.
 */
data class WatchInterval(
    val startMs: Long,
    val endMs: Long,
) {
    init {
        require(startMs >= 0L && endMs > startMs) { "invalid interval [$startMs, $endMs]" }
    }

    val durationMs: Long get() = endMs - startMs

    fun overlaps(other: WatchInterval): Boolean = startMs < other.endMs && other.startMs < endMs

    fun intersection(other: WatchInterval): WatchInterval? {
        val start = maxOf(startMs, other.startMs)
        val end = minOf(endMs, other.endMs)
        return if (end > start) WatchInterval(start, end) else null
    }
}

object IntervalSets {
    /** Canonical form: sorted, with overlapping or touching intervals coalesced. */
    fun merge(intervals: List<WatchInterval>): List<WatchInterval> {
        if (intervals.isEmpty()) return emptyList()
        val sorted = intervals.sortedBy { it.startMs }
        val out = mutableListOf<WatchInterval>()
        var current = sorted.first()
        for (next in sorted.drop(1)) {
            if (next.startMs <= current.endMs) {
                if (next.endMs > current.endMs) current = WatchInterval(current.startMs, next.endMs)
            } else {
                out += current
                current = next
            }
        }
        out += current
        return out
    }

    fun add(
        intervals: List<WatchInterval>,
        interval: WatchInterval,
    ): List<WatchInterval> = merge(intervals + interval)

    /** Parts of [0, totalMs] not covered by [covered] (expected merged). */
    fun complement(
        totalMs: Long,
        covered: List<WatchInterval>,
    ): List<WatchInterval> {
        if (totalMs <= 0L) return emptyList()
        val out = mutableListOf<WatchInterval>()
        var cursor = 0L
        for (interval in covered) {
            val start = interval.startMs.coerceIn(0L, totalMs)
            val end = interval.endMs.coerceIn(0L, totalMs)
            if (start > cursor) out += WatchInterval(cursor, start)
            if (end > cursor) cursor = end
        }
        if (cursor < totalMs) out += WatchInterval(cursor, totalMs)
        return out
    }

    /** [a] minus [b], both expected merged. */
    fun subtract(
        a: List<WatchInterval>,
        b: List<WatchInterval>,
    ): List<WatchInterval> {
        val out = mutableListOf<WatchInterval>()
        for (interval in a) {
            var pieces = listOf(interval)
            for (cut in b) {
                pieces =
                    pieces.flatMap { piece ->
                        val hit = piece.intersection(cut) ?: return@flatMap listOf(piece)
                        val parts = mutableListOf<WatchInterval>()
                        if (piece.startMs < hit.startMs) parts += WatchInterval(piece.startMs, hit.startMs)
                        if (hit.endMs < piece.endMs) parts += WatchInterval(hit.endMs, piece.endMs)
                        parts
                    }
                if (pieces.isEmpty()) break
            }
            out += pieces
        }
        return merge(out)
    }
}

enum class SpanBasis {
    /** Creator-declared chapters/credits/timestamps. Only these may hide watched material. */
    VERIFIED,

    /** Alignment guess (fingerprint/drift-prone). Reported as uncertainty, never trusted. */
    INFERRED,
}

/**
 * One mapped source range onto a target range. A zero-length source range is an
 * insertion (new commentary material with no source counterpart).
 */
data class SpanMapping(
    val srcStartMs: Long,
    val srcEndMs: Long,
    val dstStartMs: Long,
    val dstEndMs: Long,
    val basis: SpanBasis,
    /** Null means audio-agnostic (same recording). A mismatched edition never counts as watched. */
    val audioEdition: String? = null,
) {
    init {
        require(srcStartMs >= 0L && srcEndMs >= srcStartMs && dstEndMs > dstStartMs) {
            "invalid span src=[$srcStartMs,$srcEndMs] dst=[$dstStartMs,$dstEndMs]"
        }
        require((srcEndMs - srcStartMs) == (dstEndMs - dstStartMs) || srcEndMs == srcStartMs) {
            "span lengths must match unless the source range is an insertion"
        }
    }
}

data class RemainingResult(
    /** Target minutes never watched, inside verified coverage. Safe to offer as unseen. */
    val eligible: List<WatchInterval>,
    /** Target minutes with no verified mapping: unknown, retain the item, show uncertainty. */
    val uncertain: List<WatchInterval>,
) {
    val coverageComplete: Boolean get() = uncertain.isEmpty()
    val eligibleMs: Long get() = eligible.sumOf { it.durationMs }
}

object SpanMaps {
    /**
     * Maps [watchedSource] intervals from a source edition onto a target edition of
     * [targetDurationMs] through [spans]. Only VERIFIED spans with a matching
     * [targetAudioEdition] may mark target minutes as watched; everything else stays
     * uncertain and the item is retained (blueprint V08/V09: never auto-hide new material).
     */
    fun remaining(
        targetDurationMs: Long,
        targetAudioEdition: String?,
        watchedSource: List<WatchInterval>,
        spans: List<SpanMapping>,
    ): RemainingResult {
        val verified =
            spans.filter {
                it.basis == SpanBasis.VERIFIED &&
                    (it.audioEdition == null || it.audioEdition == targetAudioEdition)
            }
        val coveredDst =
            IntervalSets.merge(verified.map { WatchInterval(it.dstStartMs, it.dstEndMs) })
        val mappedWatched = mutableListOf<WatchInterval>()
        for (span in verified) {
            if (span.srcEndMs == span.srcStartMs) continue // insertion: nothing watched there
            for (watched in watchedSource) {
                val hit =
                    watched.intersection(WatchInterval(span.srcStartMs, span.srcEndMs)) ?: continue
                mappedWatched +=
                    WatchInterval(
                        span.dstStartMs + (hit.startMs - span.srcStartMs),
                        span.dstStartMs + (hit.endMs - span.srcStartMs),
                    )
            }
        }
        val watchedDst = IntervalSets.merge(mappedWatched)
        return RemainingResult(
            eligible = IntervalSets.subtract(coveredDst, watchedDst),
            uncertain = IntervalSets.complement(targetDurationMs, coveredDst),
        )
    }
}
