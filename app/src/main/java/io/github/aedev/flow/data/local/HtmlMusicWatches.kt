package io.github.aedev.flow.data.local

/**
 * Stamps the music watches read from a Takeout activity HTML file (ULTRA-038). Those files carry no
 * readable date, so entries cannot keep a real listening time. Instead of stamping them relative to
 * the import clock, every watch gets a deterministic synthetic time counted back from a fixed
 * anchor at [SPACING_MS] spacing:
 * - reimporting the same export on a later day produces the same stamps, so history fingerprints
 *   match and the plays are not learned twice;
 * - the anchor lies far in the past, so estimated times never read as recent listening or land in
 *   today's listening totals;
 * - the spacing is wider than the dedupe window, so genuine consecutive repeats in one export stay
 *   distinct plays.
 */
internal class HtmlMusicWatches(
    private val anchorMs: Long = UNDATED_ANCHOR_MS,
) {
    private var count = 0

    fun stamp(watches: List<TakeoutWatch>): List<TakeoutWatch> =
        watches
            .filter { it.isMusic }
            .map { watch ->
                val stamped = anchorMs - count * SPACING_MS
                count++
                watch.copy(watchedAt = stamped)
            }

    companion object {
        const val SPACING_MS = 120_000L

        /** 2008-01-01T00:00:00Z: after scrobbling existed (2002), far outside any recency window. */
        const val UNDATED_ANCHOR_MS = 1_199_145_600_000L
    }
}
