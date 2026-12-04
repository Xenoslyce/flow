package io.github.aedev.flow.ui.screens.replay

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.stats.replay.ReplayItem
import io.github.aedev.flow.data.stats.replay.ReplayRhythm
import io.github.aedev.flow.data.stats.replay.ReplaySummary
import io.github.aedev.flow.ui.components.shared.FlowSegmentedGap
import io.github.aedev.flow.ui.components.shared.flowArtistShape
import io.github.aedev.flow.ui.components.shared.flowRowGroupShape
import io.github.aedev.flow.ui.components.stats.StatBarStrip
import io.github.aedev.flow.ui.components.stats.StatCard
import io.github.aedev.flow.ui.components.stats.StatRankRow
import io.github.aedev.flow.ui.components.stats.rememberStatEntrance
import io.github.aedev.flow.ui.components.stats.spentTimeLabel
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val FigureGap = 12.dp
private val EdgeHours = listOf(0, 12, 23)

/** Listening time with the period's plain counts under it, and the change from the period before. */
@Composable
internal fun ReplayListeningTimeCard(
    summary: ReplaySummary,
    locale: Locale,
) {
    val numbers = NumberFormat.getIntegerInstance(locale)
    StatCard(title = stringResource(R.string.replay_listening_time)) {
        Text(
            text = spentTimeLabel(summary.listenedMs),
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        changeOnPrevious(summary)?.let { line ->
            Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FigureGap)) {
            ReplayFigure(stringResource(R.string.replay_plays), numbers.format(summary.plays), Modifier.weight(1f))
            ReplayFigure(stringResource(R.string.replay_active_days), numbers.format(summary.activeDays), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FigureGap)) {
            ReplayFigure(stringResource(R.string.replay_longest_streak), numbers.format(summary.longestStreak), Modifier.weight(1f))
            ReplayFigure(stringResource(R.string.replay_artists_count), numbers.format(summary.distinctArtists), Modifier.weight(1f))
        }
    }
}

@Composable
private fun changeOnPrevious(summary: ReplaySummary): String? {
    val previous = summary.previousListenedMs?.takeIf { it > 0L } ?: return null
    val percent = ((summary.listenedMs - previous) * 100.0 / previous).roundToInt()
    return when {
        percent > 0 -> stringResource(R.string.replay_up_on_previous, percent)
        percent < 0 -> stringResource(R.string.replay_down_on_previous, abs(percent))
        else -> null
    }
}

@Composable
private fun ReplayFigure(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Plays by hour of day and by weekday, each exactly as counted; the peak bar is highlighted. */
@Composable
internal fun ReplayRhythmCard(
    rhythm: ReplayRhythm,
    locale: Locale,
) {
    val hourFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
    val hourLabel = { hour: Int -> LocalTime.of(hour, 0).format(hourFormat) }
    val weekdays = (1..ReplayRhythm.DAYS).map { DayOfWeek.of(it).getDisplayName(TextStyle.NARROW, locale) }
    val weekdayNames = (1..ReplayRhythm.DAYS).map { DayOfWeek.of(it).getDisplayName(TextStyle.FULL, locale) }
    val byHour = stringResource(R.string.replay_by_hour)
    val byWeekday = stringResource(R.string.replay_by_weekday)
    StatCard(title = stringResource(R.string.replay_heatmap)) {
        Text(byHour, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        StatBarStrip(
            values = rhythm.hourPlays.map(Int::toFloat),
            entrance = rememberStatEntrance("replay_hours"),
            description = rhythm.hourPlays.withIndex().joinToString { (hour, plays) -> "${hourLabel(hour)} $plays" },
            edgeLabels = EdgeHours.map(hourLabel),
            highlight = rhythm.peakHour,
        )
        Text(byWeekday, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        StatBarStrip(
            values = rhythm.weekdayPlays.map(Int::toFloat),
            entrance = rememberStatEntrance("replay_weekdays"),
            description = weekdayNames.zip(rhythm.weekdayPlays).joinToString { (day, plays) -> "$day $plays" },
            labels = weekdays,
            highlight = rhythm.peakWeekday,
        )
    }
}

@Composable
internal fun ReplayRankCard(
    title: String,
    items: List<ReplayItem>,
    artistPortraits: Boolean = false,
) {
    StatCard(title = title) {
        Column(verticalArrangement = Arrangement.spacedBy(FlowSegmentedGap)) {
            items.forEachIndexed { index, item ->
                StatRankRow(
                    rank = index + 1,
                    title = item.name,
                    value = item.count.toString(),
                    detail = item.detail.takeIf(String::isNotBlank),
                    imageUrl = item.imageUrl,
                    imageShape = if (artistPortraits) flowArtistShape() else MaterialTheme.shapes.medium,
                    shape = flowRowGroupShape(index = index, count = items.size),
                )
            }
        }
    }
}
