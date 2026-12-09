package io.github.aedev.flow.ui.screens.settings.localmedia

import io.github.aedev.flow.data.video.downloader.work.RepairSkip

/** What the Local media page shows about repairing old downloads. Every value is a plain count or enum. */
data class TagRepairUiState(
    val scanning: Boolean = false,
    val scanned: Boolean = false,
    /** The last check could not read the downloads at all, which is not the same as finding nothing. */
    val scanFailed: Boolean = false,
    /** The downloads a confirmed run writes. */
    val candidates: Int = 0,
    val kept: Int = 0,
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val finished: Boolean = false,
    /** Repairs that wrote their tags. */
    val repaired: Int = 0,
    /** Repairs that found the file already carried every value. */
    val unchanged: Int = 0,
    /** Repairs for files the repair cannot write, such as a picked folder's document. */
    val unsupported: Int = 0,
    /** Repairs that stopped, ever: an unreadable or unwritable file. */
    val failed: Int = 0,
    /** Records the check left out, by reason, so a zero always has an explanation beside it. */
    val skipped: Map<RepairSkip, Int> = emptyMap(),
    /** The viewer already agreed to this dry run, so the dialog stays down. */
    val confirmed: Boolean = false,
) {
    val hasFailure: Boolean get() = failed > 0
}
