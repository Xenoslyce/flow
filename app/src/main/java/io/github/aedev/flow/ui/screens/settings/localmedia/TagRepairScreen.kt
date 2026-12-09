package io.github.aedev.flow.ui.screens.settings.localmedia

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Spellcheck
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.video.downloader.work.RepairSkip
import io.github.aedev.flow.ui.components.settings.SettingsPage
import io.github.aedev.flow.ui.components.settings.info
import io.github.aedev.flow.ui.components.settings.notice
import io.github.aedev.flow.ui.components.shared.FlowNavRow

/**
 * The repair page: it checks every download, says what would change, asks before writing, and
 * shows how the pass is going and how it ended.
 */
@Composable
internal fun TagRepairScreen(
    onBack: (() -> Unit)?,
    highlight: String?,
    viewModel: TagRepairViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val candidates =
        when {
            state.scanFailed -> stringResource(R.string.local_repair_check_failed)
            state.scanned -> pluralStringResource(R.plurals.local_repair_found_body, state.candidates, state.candidates)
            else -> stringResource(R.string.local_repair_not_checked)
        }
    val skipped = state.skipped.filterValues { it > 0 }.map { (reason, count) -> Triple(reason.name, stringResource(reason.label), count) }
    val progress = stringResource(R.string.local_repair_progress, state.done, state.total)
    val done = pluralStringResource(R.plurals.local_repair_done_body, state.repaired, state.repaired)
    val failed = pluralStringResource(R.plurals.local_repair_failures_body, state.failed, state.failed)
    val kept = pluralStringResource(R.plurals.local_repair_confirm_kept, state.kept, state.kept)
    val check = stringResource(R.string.local_repair_scan)
    val checking = stringResource(R.string.local_repair_scanning)
    val candidatesTitle = stringResource(R.string.local_repair_found_title)
    val keptTitle = stringResource(R.string.local_repair_kept_title)
    val progressTitle = stringResource(R.string.local_repair_progress_title)
    val runningTitle = stringResource(R.string.local_repair_running_title)
    val doneTitle = stringResource(R.string.local_repair_done_title)
    val failedTitle = stringResource(R.string.local_repair_failures_title)

    SettingsPage(
        title = stringResource(R.string.settings_tag_repair_title),
        onBack = onBack,
        highlight = highlight,
    ) {
        notice(key = "tag_repair.intro", text = { stringResource(R.string.local_repair_intro) })
        group(key = "tag_repair.counts", header = R.string.local_repair_check_header) {
            info(key = "tag_repair.candidates", title = candidatesTitle, value = candidates, icon = Icons.Outlined.Spellcheck)
            if (state.kept > 0) {
                info(key = "tag_repair.kept", title = keptTitle, value = kept)
            }
            skipped.forEach { (reason, label, count) ->
                info(key = "tag_repair.skipped.$reason", title = label, value = count.toString())
            }
            if (!state.running && !state.finished) {
                row("tag_repair.check") { shape ->
                    FlowNavRow(
                        title = if (state.scanning) checking else check,
                        onClick = viewModel::scan,
                        enabled = !state.scanning,
                        showChevron = false,
                        leadingIcon = Icons.Outlined.Spellcheck,
                        shape = shape,
                    )
                }
            }
        }
        if (state.running || state.finished) {
            group(key = "tag_repair.result", header = R.string.local_repair_result_header) {
                info(key = "tag_repair.progress", title = if (state.running) runningTitle else progressTitle, value = progress)
                if (state.finished) {
                    info(key = "tag_repair.done", title = doneTitle, value = done, icon = Icons.Outlined.CheckCircle)
                    if (state.hasFailure) {
                        info(key = "tag_repair.failed", title = failedTitle, value = failed, icon = Icons.Outlined.ErrorOutline)
                    }
                }
            }
        }
    }

    RepairConfirmDialog(
        visible = state.confirmed.not() && !state.running && state.candidates > 0 && state.scanned,
        candidates = state.candidates,
        kept = state.kept,
        onConfirm = viewModel::startRepair,
        onDismiss = viewModel::dismissConfirm,
    )
}

/** The confirmation before anything is written; its counts come from the dry run. */
@Composable
private fun RepairConfirmDialog(
    visible: Boolean,
    candidates: Int,
    kept: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.local_repair_confirm_title)) },
        text = {
            Text(
                text =
                    pluralStringResource(R.plurals.local_repair_confirm_body, candidates, candidates) +
                        "\n\n" +
                        pluralStringResource(R.plurals.local_repair_confirm_kept, kept, kept),
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.local_repair_start)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/** What the page calls each reason a record was left out of the check. */
private val RepairSkip.label: Int
    get() =
        when (this) {
            RepairSkip.UNFINISHED -> R.string.local_repair_skipped_unfinished
            RepairSkip.PICKED_FOLDER -> R.string.local_repair_skipped_picked_folder
            RepairSkip.SEVERAL_FILES -> R.string.local_repair_skipped_several_files
            RepairSkip.FILE_MISSING -> R.string.local_repair_skipped_file_missing
        }
