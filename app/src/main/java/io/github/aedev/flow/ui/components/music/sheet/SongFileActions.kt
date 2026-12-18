package io.github.aedev.flow.ui.components.music.sheet

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.res.stringResource
import io.github.aedev.flow.R
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionRow
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsSheetController
import io.github.aedev.flow.ui.components.shared.quickactions.actionRow

/**
 * What a song sheet can do to the device file behind a song: hide its folder, find its cover or
 * delete it. Only a screen that holds the file's item can build one; the player passes none.
 */
@Immutable
class SongFileActions(
    val folderName: String,
    val onHideFolder: () -> Unit,
    val onDelete: () -> Unit,
    /** Null when cover search does not apply, as for a video file. */
    val onFindCover: (() -> Unit)? = null,
    val deleteMovesToTrash: Boolean = false,
)

/** Which of a device file's rows a song sheet shows. */
internal data class SongFileActionVisibility(
    val findCover: Boolean,
    val hideFolder: Boolean,
    val delete: Boolean,
) {
    val any: Boolean get() = findCover || hideFolder || delete
}

/** The file rows appear only for a device file whose presenter handed the sheet a bundle. */
internal fun songFileActionVisibility(
    isLocal: Boolean,
    bundle: SongFileActions?,
): SongFileActionVisibility =
    if (!isLocal || bundle == null) {
        SongFileActionVisibility(findCover = false, hideFolder = false, delete = false)
    } else {
        SongFileActionVisibility(
            findCover = bundle.onFindCover != null,
            hideFolder = bundle.folderName.isNotBlank(),
            delete = true,
        )
    }

/** Find cover, hide its folder, then delete: the file menu's rows, in the sheet's own dress. */
@Composable
internal fun songFileActionRows(
    bundle: SongFileActions?,
    visibility: SongFileActionVisibility,
    sheet: QuickActionsSheetController,
): List<QuickActionRow> {
    if (bundle == null || !visibility.any) return emptyList()
    return listOfNotNull(
        if (visibility.findCover) {
            actionRow("file_cover", Icons.Outlined.Image, stringResource(R.string.local_cover_find)) {
                sheet.hideThen { bundle.onFindCover?.invoke() }
            }
        } else {
            null
        },
        if (visibility.hideFolder) {
            actionRow(
                key = "file_hide_folder",
                icon = Icons.Outlined.FolderOff,
                title = stringResource(R.string.local_menu_hide_folder),
                supporting = bundle.folderName,
            ) { sheet.hideThen(bundle.onHideFolder) }
        } else {
            null
        },
        if (visibility.delete) {
            actionRow(
                key = "file_delete",
                icon = Icons.Outlined.Delete,
                title = stringResource(R.string.action_delete),
                supporting =
                    stringResource(
                        if (bundle.deleteMovesToTrash) R.string.local_menu_delete_trash else R.string.local_menu_delete_permanent,
                    ),
                destructive = true,
            ) { sheet.hideThen(bundle.onDelete) }
        } else {
            null
        },
    )
}
