package io.github.aedev.flow.ui.components.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.local.dao.WatchProgress
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.ui.components.shared.FlowFilterChip

internal enum class WatchLaterTimeBudget(
    val maxMs: Long?,
) {
    NoLimit(null),
    FiveMinutes(5 * 60_000L),
    FifteenMinutes(15 * 60_000L),
    ThirtyMinutes(30 * 60_000L),
    OneHour(60 * 60_000L),
}

@Composable
internal fun WatchLaterTimeBudget.label(): String =
    when (this) {
        WatchLaterTimeBudget.NoLimit -> stringResource(R.string.watch_later_time_budget_any)
        WatchLaterTimeBudget.FiveMinutes -> pluralStringResource(R.plurals.watch_later_time_budget_minutes, 5, 5)
        WatchLaterTimeBudget.FifteenMinutes -> pluralStringResource(R.plurals.watch_later_time_budget_minutes, 15, 15)
        WatchLaterTimeBudget.ThirtyMinutes -> pluralStringResource(R.plurals.watch_later_time_budget_minutes, 30, 30)
        WatchLaterTimeBudget.OneHour -> stringResource(R.string.watch_later_time_budget_hour)
    }

/** How long the video would take right now: remaining for a resumable video, otherwise its full length. */
internal fun Video.watchLaterFitMs(progress: WatchProgress?): Long? {
    if (
        id.isBlank() ||
        !isPlayable ||
        isLive ||
        isUpcoming ||
        isScheduledLive ||
        membersOnlyText != null ||
        duration <= 0
    ) {
        return null
    }
    return watchLaterResumeFor(this, progress)?.remainingMs ?: (duration.toLong() * 1_000L)
}

internal fun Video.fitsWatchLaterTimeBudget(
    budget: WatchLaterTimeBudget,
    progress: WatchProgress?,
): Boolean {
    val maxMs = budget.maxMs ?: return true
    val fitMs = watchLaterFitMs(progress) ?: return false
    return fitMs <= maxMs
}

@Composable
internal fun WatchLaterTimeBudgetRow(
    selected: WatchLaterTimeBudget,
    onSelected: (WatchLaterTimeBudget) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.watch_later_time_budget_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(WatchLaterTimeBudget.entries, key = { it.name }) { option ->
                FlowFilterChip(
                    label = option.label(),
                    selected = option == selected,
                    onClick = { onSelected(option) },
                )
            }
        }
    }
}
