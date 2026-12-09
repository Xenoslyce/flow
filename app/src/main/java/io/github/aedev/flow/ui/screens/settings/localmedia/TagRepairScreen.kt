package io.github.aedev.flow.ui.screens.settings.localmedia

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Spellcheck
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.video.downloader.tags.TagWriteOutcome
import io.github.aedev.flow.data.video.downloader.work.RepairSkip
import io.github.aedev.flow.data.video.downloader.work.RepairTier
import io.github.aedev.flow.ui.components.settings.SettingsListScope
import io.github.aedev.flow.ui.components.settings.SettingsPage
import io.github.aedev.flow.ui.components.settings.info
import io.github.aedev.flow.ui.components.settings.notice
import io.github.aedev.flow.ui.components.shared.FlowEmptyState
import io.github.aedev.flow.ui.components.shared.FlowErrorState

/**
 * The repair page, in six states (OMEGA 9.13): not checked, checking, nothing to repair, what was
 * found by tier, running with a Cancel, and what each file came to. Counts are shown as plain
 * rows with no icon and no action; the only things that act are the buttons, so a count never
 * looks tappable (OMEGA 9.10).
 */
@Composable
internal fun TagRepairScreen(
    onBack: (() -> Unit)?,
    highlight: String?,
    viewModel: TagRepairViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    SettingsPage(
        title = stringResource(R.string.settings_tag_repair_title),
        onBack = onBack,
        highlight = highlight,
    ) {
        notice(key = "tag_repair.intro", text = { stringResource(R.string.local_repair_intro) })
        when (state.phase) {
            RepairPhase.IDLE -> idle(state.scanFailed, viewModel::scan)
            RepairPhase.SCANNING -> scanning()
            RepairPhase.NOTHING -> nothing(state.counts, viewModel::scan)
            RepairPhase.FOUND -> found(state.counts, viewModel::askToRepair)
            RepairPhase.RUNNING -> running(state, viewModel::cancel)
            RepairPhase.FINISHED -> finished(state.result, viewModel::scan)
        }
    }

    if (state.confirming) {
        RepairConfirmDialog(
            counts = state.counts,
            redownload = state.redownload,
            dryRun = state.dryRun,
            onRedownloadChange = viewModel::setRedownload,
            onDryRunChange = viewModel::setDryRun,
            onConfirm = viewModel::startRepair,
            onDismiss = viewModel::dismissConfirm,
        )
    }
}

private fun SettingsListScope.idle(
    failed: Boolean,
    onCheck: () -> Unit,
) = item("tag_repair.idle") {
    if (failed) {
        FlowErrorState(error = stringResource(R.string.local_repair_check_failed), onRetry = onCheck, icon = Icons.Outlined.ErrorOutline)
    } else {
        FlowEmptyState(
            title = stringResource(R.string.local_repair_not_checked),
            subtitle = stringResource(R.string.local_repair_idle_body),
            icon = Icons.Outlined.Spellcheck,
            action = { CheckButton(R.string.local_repair_scan, onCheck) },
        )
    }
}

private fun SettingsListScope.scanning() =
    item("tag_repair.scanning") {
        FlowEmptyState(
            title = stringResource(R.string.local_repair_scanning),
            subtitle = stringResource(R.string.local_repair_scanning_body),
            icon = Icons.Outlined.Spellcheck,
            action = { LinearProgressIndicator(modifier = Modifier.fillMaxWidth(PROGRESS_WIDTH)) },
        )
    }

private fun SettingsListScope.nothing(
    counts: RepairCounts,
    onCheck: () -> Unit,
) {
    item("tag_repair.nothing") {
        FlowEmptyState(
            title = stringResource(R.string.local_repair_nothing_title),
            subtitle = stringResource(R.string.local_repair_nothing_body),
            icon = Icons.Outlined.CheckCircle,
            action = { CheckButton(R.string.local_repair_check_again, onCheck) },
        )
    }
    inventory(counts)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun SettingsListScope.found(
    counts: RepairCounts,
    onRepair: () -> Unit,
) {
    header("tag_repair.found") { pluralStringResource(R.plurals.local_repair_found_header, counts.found, counts.found) }
    group(key = "tag_repair.tiers") {
        if (counts.free > 0) {
            info(key = "tag_repair.tier.adopt", title = { stringResource(R.string.local_repair_tier_adopt_title) }, value = {
                stringResource(
                    R.string.local_repair_two_parts,
                    pluralStringResource(R.plurals.local_repair_adopt_files, counts.adopt, counts.adopt),
                    pluralStringResource(R.plurals.local_repair_adopt_likes, counts.joined, counts.joined),
                )
            })
        }
        if (counts.lookups > 0) {
            info(key = "tag_repair.tier.lookup", title = {
                stringResource(R.string.local_repair_tier_lookup_title)
            }, value = { pluralStringResource(R.plurals.local_repair_lookup_value, counts.lookups, counts.lookups, counts.lookupRequests) })
        }
        if (counts.retag > 0) {
            info(key = "tag_repair.tier.retag", title = {
                stringResource(R.string.local_repair_tier_retag_title)
            }, value = { pluralStringResource(R.plurals.local_repair_retag_value, counts.retag, counts.retag) })
        }
        if (counts.redownload > 0) {
            info(key = "tag_repair.tier.redownload", title = { stringResource(R.string.local_repair_tier_redownload_title) }, value = {
                pluralStringResource(
                    R.plurals.local_repair_redownload_value,
                    counts.redownload,
                    counts.redownload,
                    Formatter.formatShortFileSize(LocalContext.current, counts.redownloadBytes),
                )
            })
        }
    }
    item("tag_repair.repair") {
        Button(
            onClick = onRepair,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        ) { Text(stringResource(R.string.local_repair_review)) }
    }
    inventory(counts)
}

private fun SettingsListScope.running(
    state: TagRepairUiState,
    onCancel: () -> Unit,
) = item("tag_repair.running") {
    FlowEmptyState(
        title = stringResource(state.tier.runningTitle),
        subtitle = if (state.total > 0) stringResource(R.string.local_repair_progress, state.done, state.total) else null,
        icon = Icons.Outlined.Spellcheck,
        action = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (state.total > 0) {
                    LinearProgressIndicator(
                        progress = { state.done.toFloat() / state.total },
                        modifier = Modifier.fillMaxWidth(PROGRESS_WIDTH),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(PROGRESS_WIDTH))
                }
                OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}

private fun SettingsListScope.finished(
    result: RepairResult,
    onCheck: () -> Unit,
) {
    item("tag_repair.finished") {
        val (title, body) =
            when {
                result.cancelled -> R.string.local_repair_cancelled_title to R.string.local_repair_cancelled_body
                result.stopped -> R.string.local_repair_stopped_title to R.string.local_repair_stopped_body
                result.dryRun -> R.string.local_repair_dry_run_title to R.string.local_repair_dry_run_body
                else -> R.string.local_repair_finished_title to null
            }
        FlowEmptyState(
            title = stringResource(title),
            subtitle = body?.let { stringResource(it) },
            icon = if (result.failed > 0 || result.stopped) Icons.Outlined.ErrorOutline else Icons.Outlined.CheckCircle,
            action = { CheckButton(R.string.local_repair_check_again, onCheck) },
        )
    }
    if (result.cancelled || result.stopped) return
    group(key = "tag_repair.result", header = R.string.local_repair_result_header) {
        if (result.adopted > 0 || result.joined > 0) {
            info(key = "tag_repair.result.adopt", title = { stringResource(R.string.local_repair_tier_adopt_title) }, value = {
                stringResource(
                    R.string.local_repair_two_parts,
                    pluralStringResource(R.plurals.local_repair_result_adopted, result.adopted, result.adopted),
                    pluralStringResource(R.plurals.local_repair_result_joined, result.joined, result.joined),
                )
            })
        }
        if (result.answered > 0 || result.unanswered > 0) {
            info(key = "tag_repair.result.lookup", title = { stringResource(R.string.local_repair_tier_lookup_title) }, value = {
                stringResource(
                    R.string.local_repair_result_lookup,
                    result.answered,
                    result.answered + result.unanswered,
                    result.requests,
                )
            })
        }
        info(key = "tag_repair.result.retag", title = {
            stringResource(R.string.local_repair_tier_retag_title)
        }, value = { pluralStringResource(R.plurals.local_repair_done_body, result.tagged, result.tagged) })
        if (result.failed > 0) {
            info(key = "tag_repair.result.failed", title = {
                stringResource(R.string.local_repair_failures_title)
            }, value = { pluralStringResource(R.plurals.local_repair_failures_body, result.failed, result.failed) })
        }
        if (result.queued > 0) {
            info(key = "tag_repair.result.queued", title = {
                stringResource(R.string.local_repair_tier_redownload_title)
            }, value = { pluralStringResource(R.plurals.local_repair_result_queued, result.queued, result.queued) })
        }
    }
    group(key = "tag_repair.files", header = R.string.local_repair_files_header, footer = R.string.local_repair_files_footer) {
        result.files.forEachIndexed { index, file ->
            info(key = "tag_repair.file.$index", title = { file.name }, value = { stringResource(file.outcome.label) })
        }
    }
}

/** The counts behind every check, side by side, so a gap between them shows (OMEGA 9.9). */
private fun SettingsListScope.inventory(counts: RepairCounts) {
    group(key = "tag_repair.inventory", header = R.string.local_repair_inventory_header) {
        info(
            key = "tag_repair.records",
            title = { stringResource(R.string.local_repair_records_title) },
            value = { counts.records.toString() },
        )
        info(
            key = "tag_repair.marked",
            title = { stringResource(R.string.local_repair_marked_title) },
            value = { counts.markedFiles.toString() },
        )
        info(key = "tag_repair.described", title = {
            stringResource(R.string.local_repair_described_title)
        }, value = { counts.describedFiles.toString() })
        if (counts.orphans >
            0
        ) {
            info(
                key = "tag_repair.orphans",
                title = { stringResource(R.string.local_repair_orphans_title) },
                value = { counts.orphans.toString() },
            )
        }
        if (counts.unresolved >
            0
        ) {
            info(key = "tag_repair.unresolved", title = {
                stringResource(R.string.local_repair_unresolved_title)
            }, value = { counts.unresolved.toString() })
        }
        if (counts.notOwned >
            0
        ) {
            info(key = "tag_repair.not_owned", title = {
                stringResource(R.string.local_repair_not_owned_title)
            }, value = { counts.notOwned.toString() })
        }
        if (counts.untitledLikes >
            0
        ) {
            info(key = "tag_repair.untitled", title = {
                stringResource(R.string.local_repair_untitled_likes_title)
            }, value = { counts.untitledLikes.toString() })
        }
    }
    if (counts.skipped.isEmpty()) return
    group(key = "tag_repair.skipped", header = R.string.local_repair_skipped_header) {
        counts.skipped.forEach { (reason, count) ->
            info(key = "tag_repair.skipped.${reason.name}", title = { stringResource(reason.label) }, value = { count.toString() })
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CheckButton(
    text: Int,
    onClick: () -> Unit,
) {
    FilledTonalButton(onClick = onClick, shapes = ButtonDefaults.shapes()) { Text(stringResource(text)) }
}

private const val PROGRESS_WIDTH = 0.6f

/** What the page calls each reason a record was left out of tagging. */
private val RepairSkip.label: Int
    get() =
        when (this) {
            RepairSkip.UNFINISHED -> R.string.local_repair_skipped_unfinished
            RepairSkip.PICKED_FOLDER -> R.string.local_repair_skipped_picked_folder
            RepairSkip.SEVERAL_FILES -> R.string.local_repair_skipped_several_files
            RepairSkip.FILE_MISSING -> R.string.local_repair_skipped_file_missing
            RepairSkip.UNREADABLE -> R.string.local_repair_skipped_unreadable
        }

private val RepairTier.runningTitle: Int
    get() =
        when (this) {
            RepairTier.ADOPT -> R.string.local_repair_tier_adopt_running
            RepairTier.LOOKUP -> R.string.local_repair_tier_lookup_running
            RepairTier.RETAG -> R.string.local_repair_tier_retag_running
            RepairTier.REDOWNLOAD -> R.string.local_repair_tier_redownload_running
        }

private val TagWriteOutcome.label: Int
    get() =
        when (this) {
            TagWriteOutcome.TAGGED -> R.string.local_repair_file_tagged
            TagWriteOutcome.NOTHING_TO_DO -> R.string.local_repair_file_unchanged
            TagWriteOutcome.UNSUPPORTED -> R.string.local_repair_file_unsupported
            TagWriteOutcome.FAILED -> R.string.local_repair_file_failed
        }
