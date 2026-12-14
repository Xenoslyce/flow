package io.github.aedev.flow.data.recommendation.coordinator

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.random.Random

/**
 * ULTRA-059 fixtures (V38 flood, V39 live tie-break). The flood case mirrors the Python
 * simulation on relay #59: 5,000 YouTube candidates against 20 films. Volume-merged
 * selection gives cinema ~0 of 20 slots; the quota coordinator guarantees its share.
 */
class UniversalCoordinatorTest {
    private fun item(
        id: String,
        format: String,
        score: Double,
        satisfaction: Double? = null,
        available: Boolean = true,
        liveUrgency: Double = 0.0,
    ) = UniversalCoordinator.CoordItem(
        id = id,
        format = format,
        engineScore = score,
        satisfaction = satisfaction,
        available = available,
        liveUrgency = liveUrgency,
    )

    @Test
    fun `V38 quota guarantees cinema share against YouTube volume`() {
        val rng = Random(42)
        val youtube = (1..5_000).map { item("yt$it", "youtube", rng.nextDouble()) }
        val cinema = (1..20).map { item("film$it", "cinema", rng.nextDouble()) }
        val slate =
            UniversalCoordinator.select(
                youtube + cinema,
                UniversalCoordinator.CoordRequest(
                    slateSize = 20,
                    quotaByFormat = mapOf("cinema" to 0.3, "youtube" to 0.2),
                ),
            )
        assertThat(slate).hasSize(20)
        assertThat(slate.count { it.format == "cinema" }).isEqualTo(6)
    }

    @Test
    fun `merged baseline without quotas floods small formats`() {
        val rng = Random(42)
        val youtube = (1..5_000).map { item("yt$it", "youtube", rng.nextDouble()) }
        val cinema = (1..20).map { item("film$it", "cinema", rng.nextDouble()) }
        val merged =
            (youtube + cinema).sortedByDescending { it.engineScore }.take(20)
        assertThat(merged.count { it.format == "cinema" }).isAtMost(2)
    }

    @Test
    fun `unavailable items are never selected`() {
        val slate =
            UniversalCoordinator.select(
                listOf(item("a", "youtube", 1.0, available = false), item("b", "youtube", 0.1)),
                UniversalCoordinator.CoordRequest(slateSize = 5),
            )
        assertThat(slate.map { it.id }).containsExactly("b")
    }

    @Test
    fun `unknown satisfaction is neutral not raw-score advantaged`() {
        // Uncalibrated high raw score must not beat calibrated satisfaction across formats
        // sharing a quota-free refill: both formats unquota'd, slate 1 -> refill ranking
        // by calibrated satisfaction first.
        val slate =
            UniversalCoordinator.select(
                listOf(
                    item("raw", "youtube", 999.0, satisfaction = null),
                    item("calm", "cinema", 0.1, satisfaction = 0.9),
                ),
                UniversalCoordinator.CoordRequest(slateSize = 1, quotaByFormat = mapOf("youtube" to 0.0, "cinema" to 0.0)),
            )
        assertThat(slate.map { it.id }).containsExactly("calm")
    }

    @Test
    fun `V39 live urgency breaks near-ties only when enabled`() {
        val items =
            listOf(
                item("film", "cinema", 0.5, satisfaction = 0.80),
                item("live", "youtube", 0.5, satisfaction = 0.79, liveUrgency = 1.0),
            )
        val off =
            UniversalCoordinator.select(
                items,
                UniversalCoordinator.CoordRequest(slateSize = 1, liveTieBreakEnabled = false),
            )
        assertThat(off.map { it.id }).containsExactly("film")
        val on =
            UniversalCoordinator.select(
                items,
                UniversalCoordinator.CoordRequest(slateSize = 1, liveTieBreakEnabled = true),
            )
        assertThat(on.map { it.id }).containsExactly("live")
    }

    @Test
    fun `selection is deterministic for identical input`() {
        val items = (1..100).map { item("i$it", if (it % 3 == 0) "cinema" else "youtube", it.toDouble()) }
        val request = UniversalCoordinator.CoordRequest(slateSize = 10, quotaByFormat = mapOf("cinema" to 0.4))
        assertThat(UniversalCoordinator.select(items, request))
            .isEqualTo(UniversalCoordinator.select(items, request))
    }

    @Test
    fun `oversized quotas never exceed the slate`() {
        val slate =
            UniversalCoordinator.select(
                (1..50).map { item("i$it", "youtube", it.toDouble()) },
                UniversalCoordinator.CoordRequest(
                    slateSize = 5,
                    quotaByFormat = mapOf("youtube" to 0.9, "cinema" to 0.9),
                ),
            )
        assertThat(slate).hasSize(5)
    }
}
