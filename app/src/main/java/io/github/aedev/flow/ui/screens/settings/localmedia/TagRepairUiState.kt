package io.github.aedev.flow.ui.screens.settings.localmedia

import io.github.aedev.flow.data.video.downloader.tags.DownloadTagField
import io.github.aedev.flow.data.video.downloader.tags.DownloadTagRepairPlan
import io.github.aedev.flow.data.video.downloader.tags.DownloadTagRepairSource

/** What the Local media page shows about repairing old downloads. Every value is a plain count or enum. */
data class TagRepairUiState(
    val scanning: Boolean = false,
    val scanned: Boolean = false,
    val candidates: Int = 0,
    val writes: Int = 0,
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
    /** The viewer already agreed to this dry run, so the dialog stays down. */
    val confirmed: Boolean = false,
) {
    val hasFailure: Boolean get() = failed > 0
}

/** One repair, as a row: what it changes, in field order, and how sure each value is. */
data class RepairPreview(
    val videoId: String,
    val title: String,
    val writes: List<RepairField>,
    val kept: List<DownloadTagField>,
)

data class RepairField(
    val field: DownloadTagField,
    val value: String,
    val fromFilename: Boolean,
)

/**
 * The plans whose writes are worth the confirmation: one title taken only from a filename could
 * replace a better title another player wrote, so it is held back. Everything is pure, for tests.
 */
fun repairPreviews(plans: List<DownloadTagRepairPlan>): List<RepairPreview> {
    val order = DownloadTagField.entries
    return plans
        .filterNot { it.isEmpty || it.needsNetwork }
        .filterNot { plan ->
            plan.writes.keys.all { it == DownloadTagField.TITLE } &&
                plan.sources[DownloadTagField.TITLE] == DownloadTagRepairSource.FILENAME
        }.map { plan ->
            RepairPreview(
                videoId = plan.videoId,
                title = plan.writes[DownloadTagField.TITLE] ?: plan.filePath.substringAfterLast('/'),
                writes =
                    order
                        .filter { it in plan.writes }
                        .map { field ->
                            RepairField(
                                field = field,
                                value = plan.writes.getValue(field),
                                fromFilename = plan.sources[field] == DownloadTagRepairSource.FILENAME,
                            )
                        },
                kept = order.filter { it in plan.conflicts },
            )
        }
}
