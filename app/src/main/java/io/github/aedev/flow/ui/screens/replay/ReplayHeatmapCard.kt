package io.github.aedev.flow.ui.screens.replay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.stats.replay.ReplayHeatmap
import io.github.aedev.flow.ui.components.stats.StatCard
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

private val CellGap = 2.dp
private val WeekdayLabelWidth = 34.dp
private const val HOUR_LABEL_STEP = 6
private val HeatSteps = floatArrayOf(0.25f, 0.5f, 0.75f, 1f)

@Composable
internal fun ReplayHeatmapCard(
    heatmap: ReplayHeatmap,
    locale: Locale,
) {
    val peak = remember(heatmap) { heatmap.cells.maxOfOrNull { it.plays }?.takeIf { it > 0 } ?: 1 }
    val title = stringResource(R.string.replay_heatmap)
    StatCard(title = title) {
        Column(
            modifier =
                Modifier.semantics(mergeDescendants = true) {
                    contentDescription = title
                },
            verticalArrangement = Arrangement.spacedBy(CellGap),
        ) {
            (0 until ReplayHeatmap.DAYS).forEach { weekday ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CellGap),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = DayOfWeek.of(weekday + 1).getDisplayName(TextStyle.SHORT, locale),
                        modifier = Modifier.width(WeekdayLabelWidth),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    (0 until ReplayHeatmap.HOURS).forEach { hour ->
                        val share = (heatmap.at(weekday, hour)?.plays ?: 0).toFloat() / peak
                        val color =
                            if (share <= 0f) {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            } else {
                                MaterialTheme.colorScheme.primary.copy(alpha = heatAlpha(share))
                            }
                        Box(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .background(color, MaterialTheme.shapes.extraSmall),
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(CellGap),
            ) {
                Spacer(Modifier.width(WeekdayLabelWidth))
                (0 until ReplayHeatmap.HOURS step HOUR_LABEL_STEP).forEach { hour ->
                    Text(
                        text = hour.toString(),
                        modifier = Modifier.weight(HOUR_LABEL_STEP.toFloat()),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun heatAlpha(share: Float): Float = HeatSteps.firstOrNull { share <= it } ?: 1f
