package io.github.aedev.flow.ui.components.musicplayer.queue

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.aedev.flow.R
import io.github.aedev.flow.player.RepeatMode
import io.github.aedev.flow.ui.components.shared.FlowAlertDialog
import io.github.aedev.flow.ui.components.shared.FlowConfirmDialog

/** Title, track count, Select, and the shuffle and repeat pair shared by the sheet and the side pane. */
@Composable
internal fun QueueHeader(
    trackCount: Int,
    shuffleEnabled: Boolean,
    repeatMode: RepeatMode,
    namedQueues: List<Pair<String, String>>,
    onSaveQueue: () -> Unit,
    onLoadQueue: (String) -> Unit,
    onRenameQueue: (String, String) -> Unit,
    onDeleteQueue: (String) -> Unit,
    onDjOrder: () -> Unit,
    onShuffleQueue: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    var queueMenuOpen by remember { mutableStateOf(false) }
    var queueToRename by remember { mutableStateOf<Pair<String, String>?>(null) }
    var queueToDelete by remember { mutableStateOf<Pair<String, String>?>(null) }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(start = 22.dp, end = 16.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.up_next),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = pluralStringResource(R.plurals.queue_track_count, trackCount, trackCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box {
            IconButton(onClick = { queueMenuOpen = true }) {
                Icon(Icons.Rounded.Bookmark, contentDescription = stringResource(R.string.queue_save))
            }
            DropdownMenu(expanded = queueMenuOpen, onDismissRequest = { queueMenuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.queue_save)) },
                    onClick = {
                        queueMenuOpen = false
                        onSaveQueue()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.queue_dj_order)) },
                    onClick = {
                        queueMenuOpen = false
                        onDjOrder()
                    },
                )
                HorizontalDivider()
                namedQueues.forEach { (id, name) ->
                    DropdownMenuItem(
                        text = { Text(name) },
                        onClick = {
                            queueMenuOpen = false
                            onLoadQueue(id)
                        },
                        trailingIcon = {
                            Row {
                                IconButton(
                                    onClick = {
                                        queueMenuOpen = false
                                        queueToRename = id to name
                                    },
                                ) {
                                    Icon(
                                        Icons.Rounded.Edit,
                                        contentDescription = stringResource(R.string.queue_rename),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        queueMenuOpen = false
                                        queueToDelete = id to name
                                    },
                                    colors =
                                        IconButtonDefaults.iconButtonColors(
                                            contentColor = MaterialTheme.colorScheme.error,
                                        ),
                                ) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = stringResource(R.string.queue_delete),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        },
                    )
                }
                if (namedQueues.isEmpty()) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.queue_no_saved)) },
                        onClick = { queueMenuOpen = false },
                        enabled = false,
                    )
                }
            }
        }
        IconButton(onClick = onSelect) {
            Icon(Icons.Rounded.Checklist, contentDescription = stringResource(R.string.select_songs))
        }
        queueToRename?.let { (id, currentName) ->
            FlowAlertDialog(
                title = { Text(stringResource(R.string.queue_rename)) },
                text = {
                    OutlinedTextField(
                        value = currentName,
                        onValueChange = { queueToRename = id to it },
                        modifier = Modifier.fillMaxWidth(),
                        leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                        placeholder = { Text(stringResource(R.string.queue_rename_hint)) },
                        singleLine = true,
                        maxLines = 1,
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        queueMenuOpen = false
                        queueToRename = null
                        onRenameQueue(id, currentName)
                    }) {
                        Text(stringResource(R.string.queue_rename))
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        queueMenuOpen = false
                        queueToRename = null
                    }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }
        queueToDelete?.let { (id, name) ->
            FlowAlertDialog(
                title = { Text(stringResource(R.string.queue_delete)) },
                text = { Text(stringResource(R.string.queue_delete_confirm, name)) },
                confirmButton = {
                    TextButton(onClick = {
                        queueMenuOpen = false
                        queueToDelete = null
                        onDeleteQueue(id)
                    }) {
                        Text(stringResource(R.string.queue_delete))
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        queueMenuOpen = false
                        queueToDelete = null
                    }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FilledTonalIconButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    onShuffleQueue()
                },
                modifier = Modifier.size(width = 52.dp, height = 42.dp),
                shape =
                    RoundedCornerShape(
                        topStart = 21.dp,
                        bottomStart = 21.dp,
                        topEnd = 6.dp,
                        bottomEnd = 6.dp,
                    ),
                colors =
                    IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor =
                            if (shuffleEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                        contentColor =
                            if (shuffleEnabled) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                    ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = stringResource(R.string.shuffle),
                    modifier = Modifier.size(20.dp),
                )
            }
            val repeatActive = repeatMode != RepeatMode.OFF
            FilledTonalIconButton(
                onClick = onCycleRepeat,
                modifier = Modifier.size(width = 52.dp, height = 42.dp),
                shape =
                    RoundedCornerShape(
                        topStart = 6.dp,
                        bottomStart = 6.dp,
                        topEnd = 21.dp,
                        bottomEnd = 21.dp,
                    ),
                colors =
                    IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor =
                            if (repeatActive) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                        contentColor =
                            if (repeatActive) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.6f)
                            },
                    ),
            ) {
                Icon(
                    imageVector =
                        if (repeatMode == RepeatMode.ONE) {
                            Icons.Rounded.RepeatOne
                        } else {
                            Icons.Rounded.Repeat
                        },
                    contentDescription = stringResource(R.string.repeat),
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        queueToRename?.let { (id, currentName) ->
            FlowAlertDialog(
                onDismissRequest = { queueToRename = null },
                title = stringResource(R.string.queue_rename),
                text = {
                    OutlinedTextField(
                        value = currentName,
                        onValueChange = { queueToRename = id to it },
                        modifier = Modifier.fillMaxWidth(),
                        leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                        placeholder = { Text(stringResource(R.string.queue_rename_hint)) },
                        singleLine = true,
                        maxLines = 1,
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        queueToRename = null
                        onRenameQueue(id, currentName)
                    }) {
                        Text(stringResource(R.string.queue_rename))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { queueToRename = null }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }
        queueToDelete?.let { (id, name) ->
            FlowConfirmDialog(
                title = stringResource(R.string.queue_delete),
                text = stringResource(R.string.queue_delete_confirm, name),
                confirmLabel = stringResource(R.string.queue_delete),
                onConfirm = {
                    queueToDelete = null
                    onDeleteQueue(id)
                },
                onDismiss = { queueToDelete = null },
            )
        }
    }
}
