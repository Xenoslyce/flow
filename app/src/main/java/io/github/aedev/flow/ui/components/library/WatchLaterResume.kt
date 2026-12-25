package io.github.aedev.flow.ui.components.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.local.dao.WatchProgress
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.ui.components.shared.card.LocalVideoCardPreferences
import io.github.aedev.flow.ui.components.shared.card.cardProgress
import io.github.aedev.flow.ui.components.shared.card.isWatchedProgress

private const val MIN_REMAINING_MS = 30_000L

internal data class WatchLaterResume(
    val video: Video,
    val progress: Float,
    val remainingMs: Long,
)

@Immutable
internal data class PlaylistResumeState(
    val title: String,
    val progress: Float,
    val remainingMs: Long,
)

/** The most recently watched unfinished Watch Later video, or null when none has usable progress. */
internal fun pickWatchLaterResume(
    videos: List<Video>,
    progressRows: Map<String, WatchProgress>,
): WatchLaterResume? {
    var best: WatchLaterResume? = null
    var bestTimestamp = Long.MIN_VALUE
    for (video in videos) {
        val row = progressRows[video.id] ?: continue
        val resume = watchLaterResumeFor(video, row) ?: continue
        if (row.timestamp > bestTimestamp) {
            best = resume
            bestTimestamp = row.timestamp
        }
    }
    return best
}

/** A saved video's in-progress resume state, or null when it should not be offered for resuming. */
internal fun watchLaterResumeFor(
    video: Video,
    row: WatchProgress?,
): WatchLaterResume? {
    if (row == null) return null
    if (
        video.id.isBlank() ||
        !video.isPlayable ||
        video.isLive ||
        video.isShort ||
        video.isUpcoming ||
        video.isScheduledLive ||
        video.membersOnlyText != null ||
        video.duration <= 0 ||
        row.videoId != video.id ||
        row.isMusic ||
        row.isLocal ||
        row.isShort ||
        row.position <= 0L ||
        row.duration <= 0L
    ) {
        return null
    }
    val progress = row.cardProgress() ?: return null
    if (isWatchedProgress(progress)) return null
    val remainingMs = row.duration - row.position
    if (remainingMs <= MIN_REMAINING_MS) return null
    return WatchLaterResume(video = video, progress = progress, remainingMs = remainingMs)
}

@Composable
internal fun watchLaterRemainingLabel(remainingMs: Long): String {
    val totalMinutes = (remainingMs.coerceAtLeast(0L) / 60_000L).coerceAtLeast(1L).toInt()
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> stringResource(R.string.watch_later_resume_hours_minutes_left, hours, minutes)
        hours > 0 -> pluralStringResource(R.plurals.watch_later_resume_hours_left, hours, hours)
        else -> pluralStringResource(R.plurals.watch_later_resume_minutes_left, totalMinutes, totalMinutes)
    }
}

@Composable
internal fun WatchLaterResumeCard(
    resume: PlaylistResumeState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showProgress: Boolean = LocalVideoCardPreferences.current.showWatchProgress,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier.padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(CardSpacing),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CardSpacing),
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(CardIconSize),
                )
                Text(
                    text = stringResource(R.string.watch_later_continue_watching),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = resume.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (showProgress) {
                LinearProgressIndicator(
                    progress = { resume.progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = watchLaterRemainingLabel(resume.remainingMs),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = stringResource(R.string.watch_later_resume_action),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

private val CardPadding = 16.dp
private val CardSpacing = 8.dp
private val CardIconSize = 20.dp
