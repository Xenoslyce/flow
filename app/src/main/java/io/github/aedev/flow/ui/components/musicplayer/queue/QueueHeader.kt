package io.github.aedev.flow.ui.components.musicplayer.queue

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.player.RepeatMode
import io.github.aedev.flow.ui.components.shared.FlowAlertDialog
import io.github.aedev.flow.ui.theme.FlowNextDimensions

/** Title, count with estimated time left, the queue picker, Select, and shuffle and repeat shared by sheet and side pane. */
@Composable
internal fun QueueHeader(
    queue: List<MusicTrack>,
    currentIndex: Int,
    currentDurationMs: Long,
    positionState: State<Long>,
    shuffleEnabled: Boolean,
    repeatMode: RepeatMode,
    namedQueues: List<SavedQueueChoice>,
    onSaveQueue: (name: String) -> Unit,
    onLoadQueue: (String) -> Unit,
    onDeleteQueue: (String) -> Unit,
    onDjOrder: () -> Unit,
    onShuffleQueue: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val trackCount = queue.size
    val haptics = LocalHapticFeedback.current
    var queuePickerOpen by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    if (naming) {
        SaveQueueDialog(
            defaultName = stringResource(R.string.queue_default_name, namedQueues.size + 1),
            onSave = onSaveQueue,
            onDismiss = { naming = false },
        )
    }
    if (queuePickerOpen) {
        QueuePickerDialog(
            queues = namedQueues,
            canSaveCurrent = trackCount > 0,
            onSaveCurrent = {
                queuePickerOpen = false
                naming = true
            },
            canDjOrder = trackCount > 1,
            onDjOrder = {
                queuePickerOpen = false
                onDjOrder()
            },
            onStart = { id ->
                queuePickerOpen = false
                onLoadQueue(id)
            },
            onDelete = onDeleteQueue,
            onDismiss = { queuePickerOpen = false },
        )
    }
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
            QueueSummary(
                queue = queue,
                currentIndex = currentIndex,
                currentDurationMs = currentDurationMs,
                positionState = positionState,
                repeats = repeatMode != RepeatMode.OFF,
            )
        }
        IconButton(onClick = { queuePickerOpen = true }) {
            Icon(Icons.Rounded.Bookmark, contentDescription = stringResource(R.string.saved))
        }
        IconButton(onClick = onSelect) {
            Icon(Icons.Rounded.Checklist, contentDescription = stringResource(R.string.select_songs))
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
    }
}

/**
 * Every saved queue with what it holds and a direct Play action. The dialog is the queue picker;
 * choosing a queue starts it without first loading the current queue and hunting for a menu. Above
 * the list sit the two actions on the queue playing that the bookmark menu always held: save it, and
 * DJ order.
 */
@Composable
private fun QueuePickerDialog(
    queues: List<SavedQueueChoice>,
    canSaveCurrent: Boolean,
    onSaveCurrent: () -> Unit,
    canDjOrder: Boolean,
    onDjOrder: () -> Unit,
    onStart: (String) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    FlowAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.queue_saved_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = onSaveCurrent,
                    enabled = canSaveCurrent,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Bookmark, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.queue_save))
                }
                TextButton(
                    onClick = onDjOrder,
                    enabled = canDjOrder,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.queue_dj_order))
                }
                HorizontalDivider()
                if (queues.isEmpty()) {
                    Text(
                        text = stringResource(R.string.queue_no_saved),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                } else {
                    LazyColumn(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = FlowNextDimensions.ListRowMaxHeight * 5),
                    ) {
                        items(queues, key = { it.id }) { queue ->
                            ListItem(
                                headlineContent = {
                                    Text(
                                        text = queue.name,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                supportingContent = {
                                    Text(
                                        text =
                                            pluralStringResource(
                                                R.plurals.queue_track_count,
                                                queue.trackCount,
                                                queue.trackCount,
                                            ),
                                    )
                                },
                                trailingContent = {
                                    Row {
                                        if (queue.trackCount > 0) {
                                            IconButton(onClick = { onStart(queue.id) }) {
                                                Icon(
                                                    Icons.Rounded.PlayArrow,
                                                    contentDescription = stringResource(R.string.play),
                                                )
                                            }
                                        }
                                        IconButton(onClick = { onDelete(queue.id) }) {
                                            Icon(
                                                Icons.Rounded.DeleteOutline,
                                                contentDescription = stringResource(R.string.queue_delete, queue.name),
                                            )
                                        }
                                    }
                                },
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = queue.trackCount > 0) { onStart(queue.id) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        },
    )
}

/** Names a saved queue; the next free default name is filled in so Save works in one tap. */
@Composable
private fun SaveQueueDialog(
    defaultName: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(defaultName) }
    FlowAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.queue_save)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.queue_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = {
                    onSave(name.trim())
                    onDismiss()
                },
            ) { Text(stringResource(R.string.btn_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) } },
    )
}
