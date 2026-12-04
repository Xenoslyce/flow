package io.github.aedev.flow.ui.screens.settings.scrobbling

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.scrobble.normalize.ScrobbleLists
import io.github.aedev.flow.ui.components.settings.SettingEntry
import io.github.aedev.flow.ui.components.settings.SettingsListScope
import io.github.aedev.flow.ui.components.settings.nav
import io.github.aedev.flow.ui.components.shared.FlowAlertDialog
import io.github.aedev.flow.ui.screens.settings.index.ScrobblingIndex

/** The four naming lists the scrobble cleanup reads, one line per entry. */
internal enum class ScrobbleListKind(
    val entry: SettingEntry,
    val hint: Int,
    val icon: ImageVector,
) {
    CANON(ScrobblingIndex.listCanon, R.string.scrobbling_list_canon_hint, Icons.Outlined.SwapHoriz),
    JOINT(ScrobblingIndex.listJoint, R.string.scrobbling_list_joint_hint, Icons.Outlined.Groups),
    PROTECT(ScrobblingIndex.listProtect, R.string.scrobbling_list_protect_hint, Icons.Outlined.Shield),
    NOT_ARTISTS(ScrobblingIndex.listNotArtists, R.string.scrobbling_list_not_artists_hint, Icons.Outlined.Block),
    ;

    fun text(lists: ScrobbleLists): String =
        when (this) {
            CANON -> lists.canon
            JOINT -> lists.joint
            PROTECT -> lists.protect
            NOT_ARTISTS -> lists.notArtists
        }
}

internal fun SettingsListScope.scrobbleListsGroup(
    lists: ScrobbleLists,
    onEdit: (ScrobbleListKind) -> Unit,
) {
    group(key = "scrobbling.lists", header = R.string.scrobbling_lists, footer = R.string.scrobbling_lists_footer) {
        ScrobbleListKind.entries.forEach { kind ->
            val count = kind.text(lists).lines().count { it.isNotBlank() }
            nav(
                kind.entry,
                valueText = { pluralStringResource(R.plurals.scrobbling_list_entries, count, count) },
                icon = kind.icon,
                onClick = { onEdit(kind) },
            )
        }
    }
}

@Composable
internal fun ScrobbleListDialog(
    kind: ScrobbleListKind,
    current: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable(kind) { mutableStateOf(current) }
    FlowAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(kind.entry.title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(kind.hint), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    minLines = 6,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(text)
                onDismiss()
            }) { Text(stringResource(R.string.btn_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) } },
    )
}
