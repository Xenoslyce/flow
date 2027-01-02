package io.github.aedev.flow.ui.components.musicplayer.queue

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.local.NamedMusicQueues
import io.github.aedev.flow.ui.components.shared.FlowAlertDialog
import io.github.aedev.flow.ui.theme.FlowNextDimensions

/**
 * One saved queue as the switcher shows it: stable id, name and how many songs it holds. Fork (Jan 2): also the song it was
 * left on ([leftOn]), whether it is the queue [playing] now, whether a [radio] runs on it, and [named] false for one kept for
 * you when you switched away from it.
 */
@Immutable
data class SavedQueueChoice(
    val id: String,
    val name: String,
    val trackCount: Int,
    val leftOn: String = "",
    val playing: Boolean = false,
    val radio: Boolean = false,
    val named: Boolean = true,
) {
    companion object {
        /** [queues] as the switcher lists them: the one playing ([playingId]) first, then the one you were on last. */
        fun of(
            queues: NamedMusicQueues,
            playingId: String,
        ): List<SavedQueueChoice> =
            queues.queues
                .sortedWith(compareByDescending<NamedMusicQueues.NamedMusicQueue> { it.id == playingId }.thenByDescending { it.touchedAt })
                .map { queue ->
                    SavedQueueChoice(
                        id = queue.id,
                        name = queue.name,
                        trackCount = queue.tracks.size,
                        leftOn = queue.resumeTrack?.title.orEmpty(),
                        playing = queue.id == playingId,
                        radio = queue.radio,
                        named = queue.kept,
                    )
                }
    }
}

/**
 * Your queues: keep the one playing, then switch to any other, which picks up at the song and place it was left. The queue
 * playing is kept where it is on every switch, so nothing is lost by switching. DJ order stays here, on the queue playing.
 */
@Composable
internal fun QueueSwitcherDialog(
    queues: List<SavedQueueChoice>,
    canKeepCurrent: Boolean,
    onKeepCurrent: () -> Unit,
    canDjOrder: Boolean,
    onDjOrder: () -> Unit,
    onSwitch: (String) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    FlowAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.queue_switcher_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onKeepCurrent, enabled = canKeepCurrent, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Bookmark, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.queue_keep_current))
                }
                TextButton(onClick = onDjOrder, enabled = canDjOrder, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.queue_dj_order))
                }
                HorizontalDivider()
                if (queues.isEmpty()) {
                    Text(
                        text = stringResource(R.string.queue_switcher_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = FlowNextDimensions.ListRowMaxHeight * 6),
                    ) {
                        items(queues, key = { it.id }) { queue ->
                            QueueSwitcherRow(queue = queue, onSwitch = onSwitch, onDelete = onDelete)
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

@Composable
private fun QueueSwitcherRow(
    queue: SavedQueueChoice,
    onSwitch: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    val canSwitch = !queue.playing && queue.trackCount > 0
    val count = pluralStringResource(R.plurals.queue_track_count, queue.trackCount, queue.trackCount)
    val where =
        when {
            queue.playing -> stringResource(R.string.queue_playing_now)
            queue.leftOn.isNotBlank() -> stringResource(R.string.queue_left_on, queue.leftOn)
            else -> ""
        }
    ListItem(
        leadingContent = {
            Icon(
                imageVector =
                    when {
                        queue.playing -> Icons.Rounded.Equalizer
                        queue.radio -> Icons.Rounded.Radio
                        else -> Icons.AutoMirrored.Rounded.QueueMusic
                    },
                contentDescription = null,
                tint = if (queue.playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        headlineContent = { Text(text = queue.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                text = listOf(where, count).filter(String::isNotBlank).joinToString(" · "),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            IconButton(onClick = { onDelete(queue.id) }) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.queue_delete, queue.name))
            }
        },
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(enabled = canSwitch, onClickLabel = stringResource(R.string.queue_switch_to, queue.name)) {
                    onSwitch(queue.id)
                },
    )
}

/** Names the queue playing to keep it; the next free default name, or its own when it is kept already, is filled in. */
@Composable
internal fun SaveQueueDialog(
    defaultName: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(defaultName) }
    FlowAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.queue_keep_current)) },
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
