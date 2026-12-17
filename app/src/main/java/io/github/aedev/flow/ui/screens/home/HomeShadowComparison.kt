package io.github.aedev.flow.ui.screens.home

import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.recommendation.coordinator.UniversalCoordinator

/**
 * Read-only Home shadow comparison for ULTRA-059 (Astra 2026-12-31 §3).
 *
 * Compares the committed live slate against what [UniversalCoordinator] would choose from
 * the same eligible inventory under two presets:
 *  1. observed shares: quotas matching the live slate's own format mix, and
 *  2. equal shares: a synthetic stress preset giving every available format equal weight.
 *
 * Pure and stateless: no network, no learning, no caches, no impressions. Output is
 * aggregate counters only — never raw IDs, titles, queries or history. Formats come from
 * typed metadata only (never title wording). Scheduled/unplayable and Shorts shelves are
 * excluded from the play-now comparison unless callers include them on both sides.
 */
internal data class ShadowCandidate(
    val video: Video,
    /** Lane provenance of the candidate (subscription, related, discovery...). */
    val source: FeedSource,
    /** Position in the accepted live snapshot (lower = earlier); stable under list permutations. */
    val liveIndex: Int,
    /** Calibrated satisfaction estimate; null = unknown and treated as neutral by the coordinator. */
    val satisfaction: Double? = null,
)

internal data class ShadowVariantReport(
    val name: String,
    val slateSize: Int,
    val slateCount: Int,
    val shortfall: Int,
    /** Fraction of the live top-K also present in the shadow top-K. */
    val overlapAtK: Double,
    /** Mean absolute index displacement of common top-K items. */
    val meanDisplacement: Double,
    val formatInventory: Map<String, Int>,
    val formatExposure: Map<String, Int>,
    val duplicatesDropped: Int,
    val excludedLeaks: Int,
    val unknownCalibrationShare: Double,
    val pinnedIncluded: Int,
    /** Shadow slots beyond guaranteed per-format floors (chosen by ranking/refill ties). */
    val tiedRefillSlots: Int,
    /** Top-K positions where the shadow order differs from the live order (missing slots count). */
    val changedSlotsAtK: Int = 0,
    /** Per-format fraction of live top-K cards that survive in the shadow top-K. */
    val formatRetentionAtK: Map<String, Double> = emptyMap(),
)

internal data class HomeShadowReport(
    val inventoryCount: Int,
    val liveSlateCount: Int,
    val observedShares: ShadowVariantReport,
    val equalShares: ShadowVariantReport,
    /** Aggregate count of live eligible cards per format (typed metadata only). */
    val liveFormatInventory: Map<String, Int> = emptyMap(),
)

internal object HomeShadowComparison {
    fun isPlayableNow(video: Video): Boolean = video.isPlayable && !video.isUpcoming && !video.isScheduledLive

    /** Typed metadata only; unknown duration/kind stays a stable "unknown" bucket. */
    fun formatOf(video: Video): String =
        when {
            video.isShort -> "shorts"
            video.isUpcoming || video.isScheduledLive -> "scheduled"
            video.isLive -> "live"
            video.isMusic || video.category?.equals("Music", ignoreCase = true) == true -> "music"
            video.duration > 0 -> "video"
            else -> "unknown"
        }

    /**
     * [liveFeed] is the committed, visible Home slate; [inventory] is the eligible
     * candidate snapshot it was selected from (pre-truncation/pre-spacing). Items are
     * filtered with the same exclusions on both sides; Shorts and scheduled rows are
     * left out of the initial play-now comparison.
     */
    fun compare(
        liveFeed: List<Video>,
        inventory: List<ShadowCandidate>,
        excludedIds: Set<String> = emptySet(),
        watchedIds: Set<String> = emptySet(),
        blockedIds: Set<String> = emptySet(),
        pinnedIds: Set<String> = emptySet(),
    ): HomeShadowReport {
        val denied = excludedIds + watchedIds + blockedIds

        fun eligible(v: Video): Boolean =
            isPlayableNow(v) &&
                !v.isShort &&
                v.id !in denied &&
                shadowFormatEligible(v)

        val live = liveFeed.filter(::eligible).distinctBy { it.id }
        val deduped =
            inventory
                .filter { eligible(it.video) }
                .sortedWith(compareBy<ShadowCandidate> { it.liveIndex }.thenBy { it.video.id })
                .distinctBy { it.video.id }
        val duplicatesDropped = inventory.count { eligible(it.video) } - deduped.size
        val slateSize = live.size

        val formatInventory = deduped.groupingBy { formatOf(it.video) }.eachCount()
        val availableFormats = formatInventory.keys.sorted()

        val liveFormatInventory = live.groupingBy(::formatOf).eachCount().toSortedMap()
        val observedShares =
            if (live.isEmpty()) {
                emptyMap()
            } else {
                liveFormatInventory.mapValues { (_, n) -> n.toDouble() / live.size }
            }
        val equalShares =
            if (availableFormats.isEmpty()) emptyMap() else availableFormats.associateWith { 1.0 / availableFormats.size }

        return HomeShadowReport(
            inventoryCount = deduped.size,
            liveSlateCount = live.size,
            observedShares =
                variant(
                    name = "observed-shares",
                    slateSize = slateSize,
                    live = live,
                    inventory = deduped,
                    quota = observedShares,
                    denied = denied,
                    pinnedIds = pinnedIds,
                    duplicatesDropped = duplicatesDropped,
                ),
            equalShares =
                variant(
                    name = "equal-shares",
                    slateSize = slateSize,
                    live = live,
                    inventory = deduped,
                    quota = equalShares,
                    denied = denied,
                    pinnedIds = pinnedIds,
                    duplicatesDropped = duplicatesDropped,
                ),
            liveFormatInventory = liveFormatInventory,
        )
    }

    /**
     * Personal opt-in trial slate: applies [UniversalCoordinator.select] to the same eligible
     * inventory using the live slate's observed format shares, preserving the live card count.
     * Pure and stateless; returns [liveFeed] unchanged when there is no eligible live card.
     * Non-eligible live rows (for example upcoming cards) stay after the trial slate in their
     * original order so the trial never silently drops cards.
     */
    fun trialOrder(
        liveFeed: List<Video>,
        inventory: List<ShadowCandidate>,
        excludedIds: Set<String> = emptySet(),
        watchedIds: Set<String> = emptySet(),
        blockedIds: Set<String> = emptySet(),
        pinnedIds: Set<String> = emptySet(),
    ): List<Video> {
        val denied = excludedIds + watchedIds + blockedIds

        fun eligible(v: Video): Boolean =
            isPlayableNow(v) &&
                !v.isShort &&
                v.id !in denied &&
                shadowFormatEligible(v)

        val eligibleLive = liveFeed.filter(::eligible).distinctBy { it.id }
        if (eligibleLive.isEmpty()) return liveFeed

        val dedupedInventory =
            inventory
                .filter { eligible(it.video) }
                .sortedWith(compareBy<ShadowCandidate> { it.liveIndex }.thenBy { it.video.id })
                .distinctBy { it.video.id }
        if (dedupedInventory.isEmpty()) return liveFeed

        val inventoryById = dedupedInventory.associateBy { it.video.id }
        val formInventory = eligibleLive.groupingBy(::formatOf).eachCount()
        val quota = formInventory.mapValues { (_, n) -> n.toDouble() / eligibleLive.size }
        val pinned =
            dedupedInventory
                .filter { it.video.id in pinnedIds }
                .sortedWith(compareBy<ShadowCandidate> { it.liveIndex }.thenBy { it.video.id })
                .take(eligibleLive.size)
        val pinnedChosen = pinned.mapTo(HashSet()) { it.video.id }
        val remainingSize = (eligibleLive.size - pinned.size).coerceAtLeast(0)
        val remaining = dedupedInventory.filter { it.video.id !in pinnedChosen }
        val selectedIds =
            if (remainingSize > 0) {
                UniversalCoordinator
                    .select(
                        remaining.map { candidate ->
                            UniversalCoordinator.CoordItem(
                                id = candidate.video.id,
                                format = formatOf(candidate.video),
                                engineScore = -candidate.liveIndex.toDouble(),
                                satisfaction = candidate.satisfaction,
                                available = true,
                            )
                        },
                        UniversalCoordinator.CoordRequest(
                            slateSize = remainingSize,
                            quotaByFormat = quota,
                            liveTieBreakEnabled = false,
                        ),
                    ).map { it.id }
            } else {
                emptyList()
            }
        val selected =
            (pinned.map { it.video.id } + selectedIds)
                .mapNotNull { inventoryById[it]?.video }
        if (selected.isEmpty()) return liveFeed
        val nonEligible = liveFeed.filter { it.id !in denied }.filterNot(::eligible)
        return selected + nonEligible
    }

    /** Aggregate-only log line for the background shadow diagnostic (no ids/titles). */
    fun summaryLine(
        report: HomeShadowReport,
        trialEnabled: Boolean,
    ): String =
        "trial=$trialEnabled inv=${report.inventoryCount} live=${report.liveSlateCount} " +
            "liveFormats=${report.liveFormatInventory} " +
            "observedOverlap=${report.observedShares.overlapAtK} " +
            "observedChanged=${report.observedShares.changedSlotsAtK} " +
            "observedRetention=${report.observedShares.formatRetentionAtK} " +
            "observedLeaks=${report.observedShares.excludedLeaks} " +
            "observedShortfall=${report.observedShares.shortfall} " +
            "equalOverlap=${report.equalShares.overlapAtK} " +
            "equalChanged=${report.equalShares.changedSlotsAtK} " +
            "equalRetention=${report.equalShares.formatRetentionAtK} " +
            "equalLeaks=${report.equalShares.excludedLeaks} " +
            "equalShortfall=${report.equalShares.shortfall}"

    private fun shadowFormatEligible(video: Video): Boolean = formatOf(video) != "scheduled"

    private fun variant(
        name: String,
        slateSize: Int,
        live: List<Video>,
        inventory: List<ShadowCandidate>,
        quota: Map<String, Double>,
        denied: Set<String>,
        pinnedIds: Set<String>,
        duplicatesDropped: Int,
    ): ShadowVariantReport {
        val inventoryById = inventory.associateBy { it.video.id }
        val pinned =
            inventory
                .filter { it.video.id in pinnedIds }
                .sortedWith(compareBy<ShadowCandidate> { it.liveIndex }.thenBy { it.video.id })
                .take(slateSize)
        val pinnedIdsChosen = pinned.map { it.video.id }.toSet()
        val remainingSize = (slateSize - pinned.size).coerceAtLeast(0)
        val remaining = inventory.filter { it.video.id !in pinnedIdsChosen }

        val coordItems =
            remaining.map { candidate ->
                UniversalCoordinator.CoordItem(
                    id = candidate.video.id,
                    format = formatOf(candidate.video),
                    // Preserve the live within-format order: earlier live position = higher ordinal.
                    engineScore = -candidate.liveIndex.toDouble(),
                    satisfaction = candidate.satisfaction,
                    available = true,
                )
            }
        val selected =
            if (remainingSize > 0) {
                UniversalCoordinator
                    .select(
                        coordItems,
                        UniversalCoordinator.CoordRequest(
                            slateSize = remainingSize,
                            quotaByFormat = quota,
                            liveTieBreakEnabled = false,
                        ),
                    ).map { it.id }
            } else {
                emptyList()
            }
        val selectedIds = pinned.map { it.video.id } + selected
        val shadowVideos = selectedIds.mapNotNull { inventoryById[it] }

        val k = minOf(slateSize, live.size)
        val liveTopVideos = live.take(k)
        val liveTop = liveTopVideos.map { it.id }
        val livePos = liveTop.withIndex().associate { (i, id) -> id to i }
        val shadowTop = selectedIds.take(k)
        val shadowTopSet = shadowTop.toSet()
        val common = liveTop.filter { it in shadowTopSet }
        val changedSlots = liveTop.indices.count { i -> liveTop[i] != shadowTop.getOrNull(i) }
        val formatRetention =
            liveTopVideos
                .groupBy(::formatOf)
                .toSortedMap()
                .mapValues { (_, videos) -> videos.count { it.id in shadowTopSet }.toDouble() / videos.size }
        val overlap = if (k == 0) 1.0 else common.size.toDouble() / k
        val displacement =
            if (common.isEmpty()) {
                0.0
            } else {
                val shadowPos = shadowTop.withIndex().associate { (i, id) -> id to i }
                common.sumOf { id -> kotlin.math.abs((livePos[id] ?: 0) - (shadowPos[id] ?: 0)).toDouble() } / common.size
            }

        val formatExposure = shadowVideos.groupingBy { formatOf(it.video) }.eachCount()
        val unknownShare =
            if (shadowVideos.isEmpty()) 0.0 else shadowVideos.count { it.satisfaction == null }.toDouble() / shadowVideos.size
        val leaks = selectedIds.count { id -> id in denied || inventoryById[id]?.let { !isPlayableNow(it.video) } == true }

        // Slots beyond each quoted format's guaranteed floor are refill/tie driven.
        val guaranteedFloor = quota.values.sumOf { floor(it * remainingSize).toInt() }
        val refillSlots = (selected.size - guaranteedFloor).coerceAtLeast(0)

        return ShadowVariantReport(
            name = name,
            slateSize = slateSize,
            slateCount = shadowVideos.size,
            shortfall = (slateSize - shadowVideos.size).coerceAtLeast(0),
            overlapAtK = overlap,
            meanDisplacement = displacement,
            formatInventory = inventory.groupingBy { formatOf(it.video) }.eachCount(),
            formatExposure = formatExposure,
            duplicatesDropped = duplicatesDropped,
            excludedLeaks = leaks,
            unknownCalibrationShare = unknownShare,
            pinnedIncluded = pinned.size,
            tiedRefillSlots = refillSlots,
            changedSlotsAtK = changedSlots,
            formatRetentionAtK = formatRetention,
        )
    }

    private fun floor(value: Double): Double = kotlin.math.floor(value)
}
