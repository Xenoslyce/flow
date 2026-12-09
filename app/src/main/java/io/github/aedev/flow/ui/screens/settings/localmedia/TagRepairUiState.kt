package io.github.aedev.flow.ui.screens.settings.localmedia

import io.github.aedev.flow.data.video.downloader.work.RepairFileResult
import io.github.aedev.flow.data.video.downloader.work.RepairPlan
import io.github.aedev.flow.data.video.downloader.work.RepairSkip
import io.github.aedev.flow.data.video.downloader.work.RepairTier

/** The six states of the repair page (OMEGA 9.13), each drawn from the same shared parts. */
enum class RepairPhase {
    /** Not checked yet, or the last check could not read the downloads. */
    IDLE,
    SCANNING,

    /** Checked, and every tier came to zero. */
    NOTHING,

    /** Checked, with something in at least one tier. */
    FOUND,
    RUNNING,
    FINISHED,
}

/** What one check counted, as plain numbers for the page. */
data class RepairCounts(
    val records: Int = 0,
    val markedFiles: Int = 0,
    val describedFiles: Int = 0,
    val orphans: Int = 0,
    val unresolved: Int = 0,
    val notOwned: Int = 0,
    val adopt: Int = 0,
    val joined: Int = 0,
    val lookups: Int = 0,
    val lookupRequests: Int = 0,
    val retag: Int = 0,
    val kept: Int = 0,
    val redownload: Int = 0,
    val redownloadBytes: Long = 0L,
    val redownloadSeconds: Long = 0L,
    val untitledLikes: Int = 0,
    /** Records the tag tier left out, by reason, so a zero always has an explanation beside it. */
    val skipped: Map<RepairSkip, Int> = emptyMap(),
) {
    val free: Int get() = adopt + joined

    val found: Int get() = free + lookups + retag

    companion object {
        fun of(plan: RepairPlan): RepairCounts =
            RepairCounts(
                records = plan.inventory.records,
                markedFiles = plan.inventory.markedFiles,
                describedFiles = plan.inventory.describedFiles,
                orphans = plan.inventory.orphans,
                unresolved = plan.inventory.unresolved,
                notOwned = plan.inventory.notOwned,
                adopt = plan.adopt,
                joined = plan.joined.size,
                lookups = plan.lookups.size,
                lookupRequests = plan.lookupRequests,
                retag = plan.retag.size,
                kept = plan.kept,
                redownload = plan.redownload.size,
                redownloadBytes = plan.redownloadBytes,
                redownloadSeconds = plan.redownloadSeconds,
                untitledLikes = plan.untitledLikes,
                skipped = plan.skipped.filterValues { it > 0 },
            )
    }
}

/** What a finished run did, tier by tier. */
data class RepairResult(
    val adopted: Int = 0,
    val joined: Int = 0,
    val answered: Int = 0,
    val unanswered: Int = 0,
    val requests: Int = 0,
    val tagged: Int = 0,
    val unchanged: Int = 0,
    val unsupported: Int = 0,
    val failed: Int = 0,
    val queued: Int = 0,
    val files: List<RepairFileResult> = emptyList(),
    val dryRun: Boolean = false,
    /** The viewer cancelled it; what was written before stays written. */
    val cancelled: Boolean = false,
    /** The run stopped on an error before it finished. */
    val stopped: Boolean = false,
)

data class TagRepairUiState(
    val phase: RepairPhase = RepairPhase.IDLE,
    /** The last check could not read the downloads at all, which is not the same as finding nothing. */
    val scanFailed: Boolean = false,
    val counts: RepairCounts = RepairCounts(),
    /** The confirmation is open. */
    val confirming: Boolean = false,
    /** The viewer ticked the expensive tier in the confirmation; off every time it opens. */
    val redownload: Boolean = false,
    /** Debug builds only: run everything but the final move. */
    val dryRun: Boolean = false,
    val tier: RepairTier = RepairTier.ADOPT,
    val done: Int = 0,
    val total: Int = 0,
    val result: RepairResult = RepairResult(),
)
