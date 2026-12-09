package io.github.aedev.flow.ui.screens.settings.localmedia

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.BuildConfig
import io.github.aedev.flow.R

/** The one confirmation (OMEGA 9.7): what each tier will do, whose files it touches, and the expensive tier unticked. */
@Composable
internal fun RepairConfirmDialog(
    counts: RepairCounts,
    redownload: Boolean,
    dryRun: Boolean,
    onRedownloadChange: (Boolean) -> Unit,
    onDryRunChange: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.local_repair_confirm_title, counts.found, counts.found)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (counts.adopt > 0) Text(pluralStringResource(R.plurals.local_repair_confirm_adopt, counts.adopt, counts.adopt))
                if (counts.joined > 0) Text(pluralStringResource(R.plurals.local_repair_confirm_joined, counts.joined, counts.joined))
                if (counts.lookups > 0) {
                    Text(pluralStringResource(R.plurals.local_repair_confirm_lookup, counts.lookups, counts.lookups, counts.lookupRequests))
                }
                if (counts.retag > 0) {
                    Text(pluralStringResource(R.plurals.local_repair_confirm_body, counts.retag, counts.retag))
                    if (counts.kept > 0) Text(pluralStringResource(R.plurals.local_repair_confirm_kept, counts.kept, counts.kept))
                }
                Text(stringResource(R.string.local_repair_confirm_ownership), style = MaterialTheme.typography.bodySmall)
                if (counts.redownload > 0) {
                    val minutes = ((counts.redownloadSeconds + SECONDS_PER_MINUTE - 1) / SECONDS_PER_MINUTE).toInt().coerceAtLeast(1)
                    CheckRow(
                        text =
                            pluralStringResource(
                                R.plurals.local_repair_confirm_redownload,
                                counts.redownload,
                                counts.redownload,
                                Formatter.formatShortFileSize(context, counts.redownloadBytes),
                                pluralStringResource(R.plurals.local_repair_minutes, minutes, minutes),
                            ),
                        checked = redownload,
                        onCheckedChange = onRedownloadChange,
                    )
                }
                if (BuildConfig.DEBUG) {
                    CheckRow(
                        text = stringResource(R.string.local_repair_dry_run_option),
                        checked = dryRun,
                        onCheckedChange = onDryRunChange,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.local_repair_start)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun CheckRow(
    text: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(text = text, modifier = Modifier.weight(1f))
    }
}

private const val SECONDS_PER_MINUTE = 60L
