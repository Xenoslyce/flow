package io.github.aedev.flow.data.recommendation.coordinator

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * ULTRA-059 fixtures (V38 flood, V39 live tie-break). The flood case mirrors the Python
 * simulation on relay #59: 5,000 YouTube candidates against 20 films — volume merging
 * gives cinema ~0 of 20 slots, the quota coordinator guarantees its share, and refill
 * never resurrects the flood through raw cross-format scores.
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

    private fun floodItems(): List<UniversalCoordinator.CoordItem> =
        (1..5_000).map { item("yt$it", "youtube", 1.0 - it / 10_000.0, satisfaction = 0.3) } +
            (1..20).map { item("film$it", "cinema", it / 100.0, satisfaction = 0.9) }

    @Test
    fun `V38 quota guarantees cinema share against YouTube volume`() {
        val slate =
            UniversalCoordinator.select(
                floodItems(),
                UniversalCoordinator.CoordRequest(
                    slateSize = 20,
                    quotaByFormat = mapOf("cinema" to 0.3, "youtube" to 0.2),
                ),
            )
        assertThat(slate).hasSize(20)
        assertThat(slate.count { it.format == "cinema" }).isAtLeast(6)
        assertThat(slate.count { it.format == "youtube" }).isAtLeast(4)
        assertThat(slate.map { it.id }.toSet()).hasSize(20)
    }

    @Test
    fun `V38 unquota'd formats compete on calibrated satisfaction not catalog volume`() {
        val items =
            (1..5_000).map { item("yt$it", "youtube", 1.0, satisfaction = null) } +
                listOf(item("film1", "cinema", 0.01, satisfaction = null))
        val slate =
            UniversalCoordinator.select(
                items,
                UniversalCoordinator.CoordRequest(slateSize = 2),
            )
        // Both uncalibrated (neutral 0.5): deterministic tie-break by id, not raw score.
        assertThat(slate.map { it.id }).containsExactly("film1", "yt1").inOrder()
    }

    @Test
    fun `slate is independent of input order`() {
        val items = floodItems()
        val request =
            UniversalCoordinator.CoordRequest(
                slateSize = 10,
                quotaByFormat = mapOf("cinema" to 0.3, "youtube" to 0.2),
            )
        val expected = UniversalCoordinator.select(items, request).map { it.id }
        val shuffled = items.reversed() + items.take(17)
        assertThat(UniversalCoordinator.select(shuffled, request).map { it.id }).isEqualTo(expected)
    }

    @Test
    fun `quota sums above one are normalized proportionally`() {
        val items =
            (1..10).map { item("y$it", "youtube", it.toDouble()) } +
                (1..10).map { item("c$it", "cinema", it.toDouble()) }
        val request =
            UniversalCoordinator.CoordRequest(
                slateSize = 5,
                quotaByFormat = mapOf("youtube" to 0.9, "cinema" to 0.9),
            )
        val forward = UniversalCoordinator.select(items, request)
        val reverse = UniversalCoordinator.select(items.reversed(), request)
        assertThat(forward.map { it.id }).isEqualTo(reverse.map { it.id })
        assertThat(forward.count { it.format == "cinema" }).isEqualTo(3)
        assertThat(forward.count { it.format == "youtube" }).isEqualTo(2)
    }

    @Test
    fun `largest remainder distributes leftover at sum one`() {
        val items =
            (1..5).flatMap { n ->
                listOf(item("a$n", "a", n.toDouble()), item("b$n", "b", n.toDouble()), item("c$n", "c", n.toDouble()))
            }
        val slate =
            UniversalCoordinator.select(
                items,
                UniversalCoordinator.CoordRequest(
                    slateSize = 10,
                    quotaByFormat = mapOf("a" to 0.34, "b" to 0.33, "c" to 0.33),
                ),
            )
        // floors 3/3/3 + one leftover to the largest fraction (a: 0.4).
        assertThat(slate).hasSize(10)
        assertThat(slate.count { it.format == "a" }).isEqualTo(4)
        assertThat(slate.count { it.format == "b" }).isEqualTo(3)
        assertThat(slate.count { it.format == "c" }).isEqualTo(3)
    }

    @Test
    fun `unavailable items are never selected and empty requests are safe`() {
        val slate =
            UniversalCoordinator.select(
                listOf(item("a", "youtube", 1.0, available = false), item("b", "youtube", 0.1)),
                UniversalCoordinator.CoordRequest(slateSize = 5),
            )
        assertThat(slate.map { it.id }).containsExactly("b")
        assertThat(UniversalCoordinator.select(emptyList(), UniversalCoordinator.CoordRequest(slateSize = 5))).isEmpty()
        assertThat(UniversalCoordinator.select(listOf(item("b", "y", 0.1)), UniversalCoordinator.CoordRequest(slateSize = 0))).isEmpty()
    }

    @Test
    fun `duplicate ids appear once`() {
        val slate =
            UniversalCoordinator.select(
                listOf(item("same", "youtube", 1.0), item("same", "youtube", 1.0)),
                UniversalCoordinator.CoordRequest(slateSize = 5),
            )
        assertThat(slate.map { it.id }).containsExactly("same")
    }

    @Test
    fun `V39 live urgency only breaks near-ties when enabled`() {
        val nearTie =
            listOf(
                item("film", "cinema", 0.5, satisfaction = 0.80),
                item("live", "youtube", 0.5, satisfaction = 0.79, liveUrgency = 1.0),
            )
        val off =
            UniversalCoordinator.select(
                nearTie,
                UniversalCoordinator.CoordRequest(slateSize = 1, liveTieBreakEnabled = false),
            )
        assertThat(off.map { it.id }).containsExactly("film")
        val on =
            UniversalCoordinator.select(
                nearTie,
                UniversalCoordinator.CoordRequest(slateSize = 1, liveTieBreakEnabled = true),
            )
        assertThat(on.map { it.id }).containsExactly("live")

        val clearGap =
            listOf(
                item("film", "cinema", 0.5, satisfaction = 0.85),
                item("live", "youtube", 0.5, satisfaction = 0.80, liveUrgency = 1.0),
            )
        val clear =
            UniversalCoordinator.select(
                clearGap,
                UniversalCoordinator.CoordRequest(slateSize = 1, liveTieBreakEnabled = true),
            )
        assertThat(clear.map { it.id }).containsExactly("film")
    }

    @Test
    fun `refill is a transitive total order across formats`() {
        // Reviewer cycle case: (a/A/5), (m/B/0), (z/A/10) equal satisfaction.
        val items =
            listOf(
                item("a", "A", 5.0),
                item("m", "B", 0.0),
                item("z", "A", 10.0),
            )
        val expected = listOf("a", "m", "z")
        assertThat(UniversalCoordinator.select(items, UniversalCoordinator.CoordRequest(slateSize = 3)).map { it.id })
            .containsExactlyElementsIn(expected)
            .inOrder()
        assertThat(
            UniversalCoordinator.select(items.reversed(), UniversalCoordinator.CoordRequest(slateSize = 3)).map { it.id },
        ).containsExactlyElementsIn(expected).inOrder()
    }

    @Test
    fun `uncalibrated volume never beats calibrated satisfaction in refill`() {
        val items =
            (1..5_000).map { item("yt$it", "youtube", 999.0, satisfaction = 0.3) } +
                listOf(item("calm-film", "cinema", 0.01, satisfaction = 0.9))
        val slate =
            UniversalCoordinator.select(
                items,
                UniversalCoordinator.CoordRequest(slateSize = 1),
            )
        assertThat(slate.map { it.id }).containsExactly("calm-film")
    }

    @Test
    fun `out-of-range urgency, negative share and blank quota key are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            item("x", "youtube", 1.0, liveUrgency = 1.5)
        }
        assertThrows(IllegalArgumentException::class.java) {
            item("x", "youtube", 1.0, liveUrgency = -0.1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            item("x", "youtube", 1.0, liveUrgency = Double.NaN)
        }
        assertThrows(IllegalArgumentException::class.java) {
            UniversalCoordinator.CoordRequest(slateSize = 5, quotaByFormat = mapOf("youtube" to -0.2))
        }
        assertThrows(IllegalArgumentException::class.java) {
            UniversalCoordinator.CoordRequest(slateSize = 5, quotaByFormat = mapOf(" " to 0.5))
        }
    }

    @Test
    fun `invalid scores and shares are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            item("x", "youtube", 1.0, satisfaction = Double.NaN)
        }
        assertThrows(IllegalArgumentException::class.java) {
            item("x", "youtube", 1.0, satisfaction = 1.5)
        }
        assertThrows(IllegalArgumentException::class.java) {
            item("x", "youtube", Double.NaN)
        }
        assertThrows(IllegalArgumentException::class.java) {
            UniversalCoordinator.CoordRequest(slateSize = 5, quotaByFormat = mapOf("youtube" to Double.NaN))
        }
    }
}
