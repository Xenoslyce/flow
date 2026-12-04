package io.github.aedev.flow.ui.screens.podcasts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.podcasts.PodcastEpisode
import io.github.aedev.flow.data.podcasts.PodcastSubscription
import io.github.aedev.flow.ui.components.shared.ArtworkThumbnail
import io.github.aedev.flow.ui.components.shared.FlowFilterChip
import io.github.aedev.flow.ui.components.shared.MediaRow
import io.github.aedev.flow.ui.components.shared.MediaRowAction

@Composable
internal fun PodcastAddFeedField(
    url: String,
    source: PodcastSource,
    onSourceChange: (PodcastSource) -> Unit,
    onUrlChange: (String) -> Unit,
    onSubmit: () -> Unit,
    subscribing: Boolean,
    failed: Boolean,
) {
    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.podcast_add_feed),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowFilterChip(
                label = stringResource(R.string.podcast_source_rss),
                selected = source == PodcastSource.RSS,
                onClick = { onSourceChange(PodcastSource.RSS) },
            )
            FlowFilterChip(
                label = stringResource(R.string.podcast_source_youtube),
                selected = source == PodcastSource.YOUTUBE,
                onClick = { onSourceChange(PodcastSource.YOUTUBE) },
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = url,
                onValueChange = onUrlChange,
                label = { Text(stringResource(R.string.podcast_feed_url)) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                enabled = !subscribing,
                isError = failed,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            )
            Button(
                onClick = onSubmit,
                enabled = url.isNotBlank() && !subscribing,
            ) {
                Text(stringResource(R.string.podcast_subscribe))
            }
        }
        if (failed) {
            Text(
                text = stringResource(R.string.error_failed_to_load_feed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
internal fun PodcastSubscriptionRow(
    subscription: PodcastSubscription,
    selected: Boolean,
    onSelect: () -> Unit,
    onUnsubscribe: () -> Unit,
) {
    MediaRow(
        title = subscription.title.ifBlank { subscription.feedUrl },
        subtitle = subscription.description.takeIf { it.isNotBlank() },
        selected = selected,
        onClick = onSelect,
        thumbnail = {
            ArtworkThumbnail(
                thumbnailUrl = subscription.artworkUrl,
                placeholder = Icons.Filled.Mic,
            )
        },
        trailing = {
            MediaRowAction(
                icon = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.podcast_unsubscribe),
                onClick = onUnsubscribe,
            )
        },
    )
}

@Composable
internal fun PodcastEpisodeRow(
    episode: PodcastEpisode,
    startPositionMs: Long,
    onPlay: () -> Unit,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    onTogglePlayback: () -> Unit = onPlay,
    onOpenPlayer: () -> Unit = onPlay,
) {
    val playing = isCurrent && isPlaying
    MediaRow(
        title = episode.title,
        subtitle = episode.durationLabel(),
        supporting =
            when {
                playing -> stringResource(R.string.podcast_now_playing)
                startPositionMs > 0L -> stringResource(R.string.podcast_resume)
                else -> null
            },
        onClick = if (isCurrent) onOpenPlayer else onPlay,
        thumbnail = {
            ArtworkThumbnail(
                thumbnailUrl = episode.artworkUrl,
                placeholder = Icons.Filled.Mic,
            )
        },
        trailing = {
            MediaRowAction(
                icon = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = stringResource(if (playing) R.string.cd_pause else R.string.cd_play),
                onClick = if (isCurrent) onTogglePlayback else onPlay,
            )
        },
    )
}
