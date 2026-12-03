package io.github.aedev.flow.ui.screens.replay

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.aedev.flow.R
import io.github.aedev.flow.data.stats.replay.ReplayItem
import io.github.aedev.flow.data.stats.replay.ReplaySummary
import io.github.aedev.flow.ui.components.shared.FlowSegmentedGap
import io.github.aedev.flow.ui.components.shared.flowArtistShape
import io.github.aedev.flow.ui.components.shared.flowRowGroupShape
import io.github.aedev.flow.ui.components.stats.StatCard
import io.github.aedev.flow.ui.components.stats.StatRankRow
import io.github.aedev.flow.ui.components.stats.spentTimeLabel

@Composable
internal fun ReplayListeningTimeCard(summary: ReplaySummary) {
    StatCard(title = stringResource(R.string.replay_listening_time)) {
        Text(
            text = spentTimeLabel(summary.listenedMs),
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.primary,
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
