/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.video.browse.OnlineEpisodeRequest
import io.github.aedev.flow.data.video.browse.OnlineMediaKind
import io.github.aedev.flow.data.video.browse.OnlineTitle
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.ui.components.shared.FlowFeedProgress
import io.github.aedev.flow.ui.components.shared.FlowFilterChip
import io.github.aedev.flow.ui.components.shared.FlowSelectionRow
import io.github.aedev.flow.ui.components.shared.MediaThumbnail
import io.github.aedev.flow.ui.components.shared.flowRowGroupShape

private val DetailPosterWidth = 96.dp

@Composable
internal fun OnlineTitleDetail(
    title: OnlineTitle,
    selectedEpisode: OnlineEpisodeRequest?,
    discovery: OnlineProviderLookupUiState,
    onEpisodeClick: (OnlineEpisodeRequest) -> Unit,
    onRetryDiscovery: () -> Unit,
    onVideoClick: ((Video) -> Unit)?,
    onRecipePlay: ((VideoRecipePlaybackRequest) -> Unit)?,
    onBackToResults: (() -> Unit)?,
    showBackToResults: Boolean,
    showSearchPartialFailure: Boolean,
    onRetrySearch: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val activeTitle =
        when (discovery) {
            is OnlineProviderLookupUiState.Loading -> discovery.title
            is OnlineProviderLookupUiState.Loaded -> discovery.result.title
            OnlineProviderLookupUiState.Idle -> title
        }
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (showBackToResults && onBackToResults != null) {
            TextButton(
                onClick = onBackToResults,
                modifier = Modifier.padding(start = 4.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.video_browse_online_back_to_results))
            }
        }
        if (showSearchPartialFailure && onRetrySearch != null) {
            OnlineSearchPartialFailure(onRetrySearch)
        }
        OnlineTitleHeader(
            title = activeTitle,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        if (activeTitle.episodes.isNotEmpty()) {
            OnlineEpisodeSection(
                title = activeTitle,
                selectedEpisode = selectedEpisode,
                onEpisodeClick = onEpisodeClick,
            )
        } else if (activeTitle.kind == OnlineMediaKind.SERIES) {
            Text(
                text = stringResource(R.string.video_browse_online_series_no_episodes),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
        }
        if (discovery is OnlineProviderLookupUiState.Loaded && !discovery.isPlaybackResolving) {
            OnlinePlaybackSection(
                playback = discovery.playback,
                onRecipePlay = onRecipePlay,
                onVideoClick = onVideoClick,
                hasProviderEvidence = discovery.providers.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
        }
        OnlineProvidersSection(
            titleKey = activeTitle.catalogKey,
            discovery = discovery,
            onRetryDiscovery = onRetryDiscovery,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
    }
}

@Composable
private fun OnlineTitleHeader(
    title: OnlineTitle,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MediaThumbnail(
                videoId = "online:${title.kind.catalogType}:${title.imdbId}",
                thumbnailUrl = title.posterUrl,
                width = DetailPosterWidth,
                placeholder = Icons.Outlined.VideoLibrary,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = stringResource(title.kind.labelRes()),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                Text(
                    text = title.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                onlineTitleMetaLine(title)?.let { meta ->
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        onlineTitleGenresLine(title)?.let { genres ->
            Text(
                text = genres,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        title.overview?.trim()?.takeIf(String::isNotEmpty)?.let { overview ->
            Text(
                text = overview,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun OnlineEpisodeSection(
    title: OnlineTitle,
    selectedEpisode: OnlineEpisodeRequest?,
    onEpisodeClick: (OnlineEpisodeRequest) -> Unit,
    modifier: Modifier = Modifier,
) {
    val seasons = remember(title.episodes) { onlineSeasons(title.episodes) }
    var chosenSeason by rememberSaveable(title.catalogKey) {
        mutableStateOf(onlineInitialSeason(seasons, selectedEpisode))
    }
    LaunchedEffect(selectedEpisode, seasons) {
        val selectedSeason = selectedEpisode?.season?.takeIf { it in seasons }
        if (selectedSeason != null) chosenSeason = selectedSeason
    }
    val activeSeason = chosenSeason?.takeIf { it in seasons } ?: seasons.first()
    val episodes = remember(title.episodes, activeSeason) { onlineEpisodesForSeason(title.episodes, activeSeason) }
    val selectedEpisodeMeta =
        selectedEpisode?.let { request ->
            title.episodes.firstOrNull { it.season == request.season && it.episode == request.episode }
        }
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.video_browse_online_episodes_header),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.video_browse_online_episode_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            seasons.forEach { season ->
                FlowFilterChip(
                    label = stringResource(R.string.video_browse_online_season, season),
                    selected = season == activeSeason,
                    onClick = { chosenSeason = season },
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            episodes.forEachIndexed { index, episode ->
                val seasonPrefix = stringResource(R.string.video_browse_episode_season, episode.season, episode.episode)
                val label =
                    if (episode.title.isBlank()) {
                        seasonPrefix
                    } else {
                        listOf(seasonPrefix, episode.title).joinToString(" · ")
                    }
                FlowSelectionRow(
                    title = label,
                    selected =
                        selectedEpisode?.season == episode.season &&
                            selectedEpisode.episode == episode.episode,
                    onClick = {
                        onEpisodeClick(OnlineEpisodeRequest(season = episode.season, episode = episode.episode))
                    },
                    supportingText = episode.released?.trim()?.takeIf(String::isNotEmpty),
                    shape = flowRowGroupShape(index, episodes.size),
                )
            }
        }
        selectedEpisodeMeta?.overview?.trim()?.takeIf(String::isNotEmpty)?.let { overview ->
            Text(
                text = overview,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun OnlineProvidersSection(
    titleKey: String,
    discovery: OnlineProviderLookupUiState,
    onRetryDiscovery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showProviderDetails by rememberSaveable(titleKey) { mutableStateOf(true) }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.video_browse_online_providers_header),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (discovery is OnlineProviderLookupUiState.Loaded) {
                TextButton(onClick = { showProviderDetails = !showProviderDetails }) {
                    Text(
                        stringResource(
                            if (showProviderDetails) {
                                R.string.video_browse_online_provider_details_hide
                            } else {
                                R.string.video_browse_online_provider_details_show
                            },
                        ),
                    )
                }
            }
        }
        when (discovery) {
            OnlineProviderLookupUiState.Idle -> {}

            is OnlineProviderLookupUiState.Loading -> {
                Text(
                    text =
                        stringResource(
                            R.string.video_browse_online_lookup_loading,
                            discovery.title.title,
                        ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowFeedProgress()
            }

            is OnlineProviderLookupUiState.Loaded -> {
                if (showProviderDetails) {
                    if (discovery.isPartialFailure) {
                        VideoGroupNotice(
                            text = stringResource(R.string.video_browse_online_lookup_partial_failure),
                        )
                        OnlineRetryButton(onRetryDiscovery)
                    }
                    if (discovery.isFailureOnly) {
                        OnlineFailureNotice(
                            message = stringResource(R.string.video_browse_online_lookup_failed),
                            detail = discovery.failures.firstOrNull()?.message,
                            onRetry = onRetryDiscovery,
                        )
                    } else if (discovery.isEmpty) {
                        Text(
                            text = stringResource(R.string.video_browse_online_lookup_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    discovery.providers.forEach { match ->
                        key(match.providerId, match.url) {
                            OnlineProviderMatchRow(match)
                        }
                    }
                }
            }
        }
    }
}
