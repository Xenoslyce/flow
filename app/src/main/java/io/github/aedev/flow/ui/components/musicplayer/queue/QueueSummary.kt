package io.github.aedev.flow.ui.components.musicplayer.queue

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.aedev.flow.R
import io.github.aedev.flow.data.music.model.MusicTrack

/**
 * The Up Next count with an estimated time left, kept out of the queue scan on position ticks. While the queue
 * [repeats] it never runs out, so the count stands alone.
 */
@Composable
internal fun QueueSummary(
    queue: List<MusicTrack>,
    currentIndex: Int,
    currentDurationMs: Long,
    positionState: State<Long>,
    repeats: Boolean,
    modifier: Modifier = Modifier,
) {
    val timeBase = remember(queue, currentIndex) { queueTimeBase(queue, currentIndex) }
    val timeDisplay by remember(timeBase, currentDurationMs, positionState) {
        derivedStateOf { timeBase.estimate(currentDurationMs, positionState.value).display() }
    }
    val trackCount = pluralStringResource(R.plurals.queue_track_count, queue.size, queue.size)
    val estimate = if (repeats) null else queueTimeEstimateText(timeDisplay)
    Text(
        text = if (estimate == null) trackCount else "$trackCount ${stringResource(R.string.metadata_separator)} $estimate",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
private fun queueTimeEstimateText(display: QueueTimeDisplay): String? {
    if (display.isEmpty) return null
    val knownMinutes = display.knownMinutes ?: return stringResource(R.string.queue_time_length_unknown)
    val separator = stringResource(R.string.metadata_separator)
    val known =
        if (knownMinutes <= 0L) {
            stringResource(R.string.queue_time_left_under_minute)
        } else {
            stringResource(R.string.queue_time_left, compactDuration(knownMinutes))
        }
    if (display.unknownTracks == 0) return known
    val unknown = pluralStringResource(R.plurals.queue_time_unknown_lengths, display.unknownTracks, display.unknownTracks)
    return "$known $separator $unknown"
}

@Composable
private fun compactDuration(totalMinutes: Long): String {
    val hours = totalMinutes / MINUTES_PER_HOUR
    val minutes = totalMinutes % MINUTES_PER_HOUR
    return when {
        hours > 0 && minutes > 0 -> stringResource(R.string.duration_hours_minutes_short, hours, minutes)
        hours > 0 -> stringResource(R.string.duration_hours_short, hours)
        else -> stringResource(R.string.duration_minutes_short, minutes)
    }
}

private const val MINUTES_PER_HOUR = 60L
