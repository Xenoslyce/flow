package io.github.aedev.flow.ui.screens.home

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import org.junit.Test

/** ULTRA-059 shadow comparison pure-adapter tests (Astra 2026-12-17 §3). */
class HomeShadowComparisonTest {
    private fun video(
        id: String,
        duration: Int = 600,
        isShort: Boolean = false,
        isLive: Boolean = false,
        isUpcoming: Boolean = false,
        isScheduledLive: Boolean = false,
        isMusic: Boolean = false,
        category: String? = null,
    ) = Video(
        id = id,
        title = "Video $id",
        channelName = "Channel",
        channelId = "ch-$id",
        thumbnailUrl = "",
        duration = duration,
        viewCount = 1_000L,
        uploadDate = "",
        isShort = isShort,
        isLive = isLive,
        isUpcoming = isUpcoming,
        isScheduledLive = isScheduledLive,
        isMusic = isMusic,
        category = category,
    )

    private fun inventory(
        n: Int,
        start: Int = 0,
    ) = (start until start + n).map { i ->
        ShadowCandidate(video("v$i"), FeedSource.DISCOVERY, liveIndex = i)
    }

    @Test
    fun `live order passthrough control has perfect overlap and zero displacement`() {
        val inv = inventory(40)
        val live = inv.take(20).map { it.video }
        val report = HomeShadowComparison.compare(live, inv)
        assertThat(report.observedShares.overlapAtK).isEqualTo(1.0)
        assertThat(report.observedShares.meanDisplacement).isEqualTo(0.0)
        assertThat(report.observedShares.excludedLeaks).isEqualTo(0)
        assertThat(report.observedShares.unknownCalibrationShare).isEqualTo(1.0)
    }

    @Test
    fun `permutation of inventory does not change the shadow selection`() {
        val inv = inventory(100)
        val live = inv.take(20).map { it.video }
        val a = HomeShadowComparison.compare(live, inv)
        val b = HomeShadowComparison.compare(live, inv.shuffled(kotlin.random.Random(7)))
        assertThat(b.observedShares).isEqualTo(a.observedShares)
        assertThat(b.equalShares).isEqualTo(a.equalShares)
    }

    @Test
    fun `one versus ten thousand candidates is deterministic and bounded`() {
        val small = inventory(10)
        val large = inventory(10_000)
        val liveSmall = small.take(5).map { it.video }
        val liveLarge = large.take(20).map { it.video }
        val r1 = HomeShadowComparison.compare(liveSmall, small)
        val r2 = HomeShadowComparison.compare(liveLarge, large)
        assertThat(r1.observedShares.slateCount).isEqualTo(5)
        assertThat(r2.observedShares.slateCount).isEqualTo(20)
        assertThat(r2.observedShares.excludedLeaks).isEqualTo(0)
    }

    @Test
    fun `shortfall is reported when inventory is smaller than the live slate`() {
        val inv = inventory(3)
        val live = inventory(10).map { it.video }
        val report = HomeShadowComparison.compare(live, inv)
        assertThat(report.equalShares.slateCount).isEqualTo(3)
        assertThat(report.equalShares.shortfall).isEqualTo(7)
    }

    @Test
    fun `duplicate ids are deduplicated and counted`() {
        val first = ShadowCandidate(video("a"), FeedSource.SUBS, liveIndex = 0)
        val dup = ShadowCandidate(video("a"), FeedSource.RELATED, liveIndex = 5)
        val b = ShadowCandidate(video("b"), FeedSource.DISCOVERY, liveIndex = 1)
        val live = listOf(video("a"), video("b"))
        val report = HomeShadowComparison.compare(live, listOf(first, dup, b))
        assertThat(report.inventoryCount).isEqualTo(2)
        assertThat(report.observedShares.duplicatesDropped).isEqualTo(1)
        assertThat(report.observedShares.slateCount).isEqualTo(2)
    }

    @Test
    fun `watched blocked and excluded candidates never leak into the shadow slate`() {
        val inv = inventory(30)
        val live = inv.take(20).map { it.video }
        val report =
            HomeShadowComparison.compare(
                live,
                inv,
                watchedIds = setOf("v0"),
                blockedIds = setOf("v1"),
                excludedIds = setOf("v2"),
            )
        assertThat(report.observedShares.excludedLeaks).isEqualTo(0)
        assertThat(report.equalShares.excludedLeaks).isEqualTo(0)
    }

    @Test
    fun `shorts and scheduled rows are excluded as separate shelves`() {
        val normal = video("n1")
        val short = video("s1", isShort = true)
        val upcoming = video("u1", isUpcoming = true)
        val scheduled = video("sl1", isScheduledLive = true)
        val inv =
            listOf(
                ShadowCandidate(normal, FeedSource.SUBS, 0),
                ShadowCandidate(short, FeedSource.SUBS, 1),
                ShadowCandidate(upcoming, FeedSource.SUBS, 2),
                ShadowCandidate(scheduled, FeedSource.SUBS, 3),
            )
        val report = HomeShadowComparison.compare(listOf(normal, short, upcoming), inv)
        assertThat(report.inventoryCount).isEqualTo(1)
        assertThat(report.liveSlateCount).isEqualTo(1)
        assertThat(report.equalShares.formatExposure).containsExactly("video", 1)
    }

    @Test
    fun `format mapping uses typed metadata only`() {
        assertThat(HomeShadowComparison.formatOf(video("a", isLive = true))).isEqualTo("live")
        assertThat(HomeShadowComparison.formatOf(video("a", isShort = true))).isEqualTo("shorts")
        assertThat(HomeShadowComparison.formatOf(video("a", isMusic = true))).isEqualTo("music")
        assertThat(HomeShadowComparison.formatOf(video("a", category = "Music"))).isEqualTo("music")
        assertThat(HomeShadowComparison.formatOf(video("a", duration = 0))).isEqualTo("unknown")
        assertThat(HomeShadowComparison.formatOf(video("a", isUpcoming = true))).isEqualTo("scheduled")
    }

    @Test
    fun `equal shares stress preset exposes minority format against volume`() {
        val videoItems = (1..50).map { ShadowCandidate(video("v$it", duration = 600), FeedSource.DISCOVERY, it) }
        val liveItems = (1..4).map { ShadowCandidate(video("live$it", isLive = true), FeedSource.SUBS, 100 + it) }
        val inv = videoItems + liveItems
        val live = inv.take(10).map { it.video }
        val report = HomeShadowComparison.compare(live, inv)
        // Live slate was all regular video: observed preset keeps that mix.
        assertThat(report.observedShares.formatExposure).doesNotContainKey("live")
        // Equal-share stress gives live inventory representation.
        assertThat(report.equalShares.formatExposure).containsKey("live")
    }

    @Test
    fun `pinned items are included and counted`() {
        val inv = inventory(20)
        val live = inv.take(10).map { it.video }
        val report = HomeShadowComparison.compare(live, inv, pinnedIds = setOf("v19"))
        assertThat(report.observedShares.pinnedIncluded).isEqualTo(1)
        assertThat(report.observedShares.slateCount).isEqualTo(10)
    }

    @Test
    fun `changed slots and per-format retention are reported without raw ids`() {
        val inv =
            listOf(
                ShadowCandidate(video("m0", isMusic = true), FeedSource.SUBS, 0),
                ShadowCandidate(video("v0"), FeedSource.DISCOVERY, 1),
                ShadowCandidate(video("v1"), FeedSource.DISCOVERY, 2),
            )
        val live = listOf(video("v0"), video("v1"), video("m0", isMusic = true))
        val report = HomeShadowComparison.compare(live, inv)
        assertThat(report.liveFormatInventory).containsExactly("music", 1, "video", 2)
        assertThat(report.observedShares.changedSlotsAtK).isEqualTo(3)
        assertThat(report.observedShares.formatRetentionAtK).containsExactly("music", 1.0, "video", 1.0)
        val line = HomeShadowComparison.summaryLine(report, trialEnabled = false)
        assertThat(line).contains("liveFormats={music=1, video=2}")
        assertThat(line).contains("trial=false")
        assertThat(line).contains("observedChanged=3")
        assertThat(line).contains("observedRetention={music=1.0, video=1.0}")
        assertThat(line).doesNotContain("m0")
        assertThat(line).doesNotContain("v0")
    }

    @Test
    fun `trial order applies coordinator observed mix and preserves noneligible rows`() {
        val inv =
            listOf(
                ShadowCandidate(video("m0", isMusic = true), FeedSource.SUBS, 0),
                ShadowCandidate(video("v0"), FeedSource.DISCOVERY, 1),
                ShadowCandidate(video("v1"), FeedSource.DISCOVERY, 2),
            )
        val live = listOf(video("v0"), video("v1"), video("m0", isMusic = true))

        val trial = HomeShadowComparison.trialOrder(live, inv)
        assertThat(trial.map { it.id }).containsExactly("m0", "v0", "v1").inOrder()
        assertThat(trial).hasSize(live.size)

        // Watched/excluded candidates never enter the trial slate.
        val filtered = HomeShadowComparison.trialOrder(live, inv, watchedIds = setOf("v0"))
        assertThat(filtered.map { it.id }).containsExactly("m0", "v1").inOrder()
        assertThat(filtered.map { it.id }).doesNotContain("v0")

        // Non-eligible cards stay in original order after the selected eligible slate.
        val upcoming = video("u0", isUpcoming = true)
        val withUpcoming = live + upcoming
        val trialWithUpcoming = HomeShadowComparison.trialOrder(withUpcoming, inv)
        assertThat(trialWithUpcoming.map { it.id })
            .containsExactly("m0", "v0", "v1", "u0")
            .inOrder()
    }

    @Test
    fun `trial order leaves non-playable-only feed untouched and is pure`() {
        val onlyShort = video("s0", isShort = true)
        val live = listOf(onlyShort)
        val inv = listOf(ShadowCandidate(onlyShort, FeedSource.DISCOVERY, 0))
        val before = live.map { it.id }
        val trial = HomeShadowComparison.trialOrder(live, inv)
        assertThat(trial).isEqualTo(live)
        assertThat(live.map { it.id }).isEqualTo(before)
        assertThat(inv.map { it.video.id }).containsExactly("s0").inOrder()
    }

    @Test
    fun `report exposes no raw identifiers`() {
        val inv = inventory(20)
        val report = HomeShadowComparison.compare(inv.take(5).map { it.video }, inv)
        // Structural guarantee: fields are counters/maps of format names only.
        assertThat(report.observedShares.formatExposure.keys).containsExactly("video")
        assertThat(report.toString()).doesNotContain("v12")
    }
}
