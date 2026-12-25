/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.video.browse.EpisodeMatchStatus
import io.github.aedev.flow.data.video.browse.OnlineEpisodeMatch
import io.github.aedev.flow.data.video.browse.OnlineProviderMatch
import io.github.aedev.flow.data.video.browse.ProviderMatchStatus

@Composable
internal fun OnlineProviderMatchRow(match: OnlineProviderMatch) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = match.providerName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(match.status.labelRes()),
                    style = MaterialTheme.typography.labelMedium,
                    color = providerStatusColor(match.status),
                )
            }
            Text(
                text = match.host,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            match.evidence?.let { evidence ->
                Text(
                    text = stringResource(R.string.video_browse_online_provider_evidence, evidence),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            match.detail?.let { detail ->
                Text(
                    text = stringResource(R.string.video_browse_online_provider_detail, detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = stringResource(R.string.video_browse_online_playback_unresolved),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            match.episode?.let { episode ->
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 4.dp),
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                OnlineEpisodeEvidence(episode)
            }
        }
    }
}

@Composable
private fun OnlineEpisodeEvidence(episode: OnlineEpisodeMatch) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = stringResource(R.string.video_browse_online_episode_page_header),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(episode.status.labelRes()),
            style = MaterialTheme.typography.labelMedium,
            color = episodeStatusColor(episode.status),
        )
        episode.evidence?.let { evidence ->
            Text(
                text = stringResource(R.string.video_browse_online_provider_evidence, evidence),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        episode.detail?.let { detail ->
            Text(
                text = stringResource(R.string.video_browse_online_provider_detail, detail),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun OnlineFailureNotice(
    message: String,
    detail: String?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        VideoGroupNotice(text = message)
        detail?.takeIf(String::isNotBlank)?.let { text ->
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        OnlineRetryButton(onRetry)
    }
}

@Composable
internal fun OnlineRetryButton(onRetry: () -> Unit) {
    TextButton(
        onClick = onRetry,
        modifier = Modifier.padding(horizontal = 8.dp),
    ) {
        Text(stringResource(R.string.retry))
    }
}

@StringRes
private fun ProviderMatchStatus.labelRes(): Int =
    when (this) {
        ProviderMatchStatus.CONFIRMED -> R.string.video_browse_online_provider_confirmed
        ProviderMatchStatus.UNVERIFIED_TEMPLATE -> R.string.video_browse_online_provider_unverified
        ProviderMatchStatus.NOT_FOUND -> R.string.video_browse_online_provider_not_found
        ProviderMatchStatus.ERROR -> R.string.video_browse_online_provider_error
    }

@StringRes
private fun EpisodeMatchStatus.labelRes(): Int =
    when (this) {
        EpisodeMatchStatus.CONFIRMED -> R.string.video_browse_online_episode_confirmed
        EpisodeMatchStatus.UNVERIFIED_TEMPLATE -> R.string.video_browse_online_episode_unverified
        EpisodeMatchStatus.NOT_FOUND -> R.string.video_browse_online_episode_not_found
        EpisodeMatchStatus.UNSUPPORTED -> R.string.video_browse_online_episode_unsupported
        EpisodeMatchStatus.ERROR -> R.string.video_browse_online_episode_error
    }

@Composable
private fun providerStatusColor(status: ProviderMatchStatus): Color =
    when (status) {
        ProviderMatchStatus.CONFIRMED -> MaterialTheme.colorScheme.primary
        ProviderMatchStatus.UNVERIFIED_TEMPLATE -> MaterialTheme.colorScheme.onSurfaceVariant
        ProviderMatchStatus.NOT_FOUND -> MaterialTheme.colorScheme.onSurfaceVariant
        ProviderMatchStatus.ERROR -> MaterialTheme.colorScheme.error
    }

@Composable
private fun episodeStatusColor(status: EpisodeMatchStatus): Color =
    when (status) {
        EpisodeMatchStatus.CONFIRMED -> MaterialTheme.colorScheme.primary
        EpisodeMatchStatus.UNVERIFIED_TEMPLATE -> MaterialTheme.colorScheme.onSurfaceVariant
        EpisodeMatchStatus.NOT_FOUND -> MaterialTheme.colorScheme.onSurfaceVariant
        EpisodeMatchStatus.UNSUPPORTED -> MaterialTheme.colorScheme.onSurfaceVariant
        EpisodeMatchStatus.ERROR -> MaterialTheme.colorScheme.error
    }
