package io.github.aedev.flow.ui.screens.library

import android.app.Activity
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.aedev.flow.R
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionUndo
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsViewModel
import io.github.aedev.flow.ui.components.shared.shareMediaFiles

/**
 * Deletes device files the way this Android version allows, through the system's consent prompt
 * where it asks for one, and announces the result with an undo when the files went to the trash.
 * [onDeleted] runs once the consent prompt was accepted.
 */
@Composable
internal fun rememberLocalFileDelete(
    quickActions: QuickActionsViewModel,
    onDeleted: () -> Unit,
): (List<LocalMediaItem>) -> Unit {
    val context = LocalContext.current
    var pendingDelete by remember { mutableStateOf<List<String>>(emptyList()) }
    val deleteLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                onDeleted()
                if (deleteMovesToTrash) {
                    quickActions.announce(
                        context.resources.getQuantityString(R.plurals.local_files_trashed, pendingDelete.size, pendingDelete.size),
                        QuickActionUndo.RestoreFromTrash(pendingDelete),
                    )
                } else {
                    // On Android 10 the prompt only grants access; the delete itself runs again now.
                    val outcome = context.contentResolver.requestDelete(pendingDelete.map(Uri::parse))
                    if (outcome is LocalDeleteOutcome.Deleted) {
                        quickActions.announce(
                            context.resources.getQuantityString(R.plurals.local_files_deleted, outcome.count, outcome.count),
                        )
                    }
                }
            }
            pendingDelete = emptyList()
        }
    return { items: List<LocalMediaItem> ->
        when (val outcome = context.contentResolver.requestDelete(items.map { Uri.parse(it.contentUri) })) {
            is LocalDeleteOutcome.NeedsConsent -> {
                pendingDelete = items.map { it.contentUri }
                deleteLauncher.launch(IntentSenderRequest.Builder(outcome.request).build())
            }

            is LocalDeleteOutcome.Deleted -> {
                quickActions.announce(
                    context.resources.getQuantityString(R.plurals.local_files_deleted, outcome.count, outcome.count),
                )
                // Fork: a delete with no consent prompt (Android 9 and earlier) ends the selection too.
                onDeleted()
            }

            LocalDeleteOutcome.Failed -> {
                quickActions.announce(context.getString(R.string.local_delete_failed))
            }
        }
    }
}

/** Shares device files with the narrowest MIME type that covers all of them. */
internal fun Context.shareLocalFiles(items: List<LocalMediaItem>) {
    val mime =
        if (items.all { it.isVideo }) {
            "video/*"
        } else if (items.none { it.isVideo }) {
            "audio/*"
        } else {
            "*/*"
        }
    shareMediaFiles(items.map { Uri.parse(it.contentUri) }, mime)
}
