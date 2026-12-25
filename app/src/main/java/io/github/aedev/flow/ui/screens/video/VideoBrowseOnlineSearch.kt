/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.video.browse.OnlineEpisode
import io.github.aedev.flow.data.video.browse.OnlineEpisodeRequest
import io.github.aedev.flow.data.video.browse.OnlineTitle
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.ui.components.shared.FlowEmptyState
import io.github.aedev.flow.ui.components.shared.FlowErrorState
import io.github.aedev.flow.ui.components.shared.FlowFeedProgress
import io.github.aedev.flow.ui.components.shared.FlowFilterChip
import io.github.aedev.flow.ui.components.shared.FlowLoadingIndicator
import io.github.aedev.flow.ui.components.shared.MediaRow
import io.github.aedev.flow.ui.components.shared.MediaThumbnail
import io.github.aedev.flow.ui.components.shared.MediaThumbnailDefaults

@Composable
internal fun VideoBrowseOnlineSearchBody(
    state: OnlineTitleSearchUiState,
    selectedTitleKey: String?,
    selectedEpisode: OnlineEpisodeRequest?,
    discovery: OnlineProviderLookupUiState,
    onTitleClick: (OnlineTitle) -> Unit,
    onEpisodeClick: (OnlineEpisodeRequest) -> Unit,
    onRetrySearch: () -> Unit,
    onRetryDiscovery: () -> Unit,
    onVideoClick: ((Video) -> Unit)? = null,
    onRecipePlay: ((VideoRecipePlaybackRequest) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    when (state) {
        OnlineTitleSearchUiState.Idle -> {
            FlowEmptyState(
                title = stringResource(R.string.video_browse_online_search_empty_title),
                modifier = modifier,
            )
        }

        is OnlineTitleSearchUiState.Loading -> {
            Column(modifier = modifier.fillMaxSize()) {
                OnlineSourceStatus()
                Text(
                    text = stringResource(R.string.video_browse_online_searching),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                FlowLoadingIndicator(modifier = Modifier.fillMaxWidth().weight(1f))
            }
        }

        is OnlineTitleSearchUiState.Loaded -> {
            if (state.isFailureOnly) {
                Column(modifier = modifier.fillMaxSize()) {
                    OnlineSourceStatus()
                    FlowErrorState(
                        error = stringResource(R.string.video_browse_online_search_error),
                        onRetry = onRetrySearch,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                }
            } else if (state.isEmpty) {
                Column(modifier = modifier.fillMaxSize()) {
                    OnlineSourceStatus()
                    FlowEmptyState(
                        title = stringResource(R.string.video_browse_online_search_empty_title),
                        subtitle =
                            stringResource(
                                R.string.video_browse_online_search_empty_subtitle,
                                state.query,
                            ),
                        icon = Icons.Outlined.Search,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                }
            } else {
                LazyColumn(
                    modifier = modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    item(key = "online-source", contentType = "status") {
                        Column {
                            OnlineSourceStatus()
                            Text(
                                text = stringResource(R.string.video_browse_online_title_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                        }
                    }
                    if (state.isPartialFailure) {
                        item(key = "online-partial-failure", contentType = "notice") {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                VideoGroupNotice(
                                    text =
                                        stringResource(
                                            R.string.video_browse_online_search_partial_failure,
                                        ),
                                )
                                TextButton(
                                    onClick = onRetrySearch,
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                ) {
                                    Text(stringResource(R.string.retry))
                                }
                            }
                        }
                    }
                    itemsIndexed(
                        items = state.titles,
                        key = { _, title -> title.catalogKey },
                        contentType = { _, _ -> "online-title" },
                    ) { _, title ->
                        val selected = title.catalogKey == selectedTitleKey
                        OnlineTitleRow(
                            title = title,
                            selected = selected,
                            onClick = { onTitleClick(title) },
                        )
                        if (selected) {
                            OnlineTitleDetail(
                                title = title,
                                selectedEpisode = selectedEpisode,
                                discovery = discovery,
                                onEpisodeClick = onEpisodeClick,
                                onRetryDiscovery = onRetryDiscovery,
                                onVideoClick = onVideoClick,
                                onRecipePlay = onRecipePlay,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnlineSourceStatus() {
    Text(
        text =
            stringResource(
                R.string.video_browse_source_status,
                stringResource(R.string.video_browse_source_online_catalog),
            ),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun OnlineTitleRow(
    title: OnlineTitle,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val subtitle =
        listOfNotNull(
            stringResource(title.kind.labelRes()),
            title.year?.toString(),
        ).joinToString(" · ")
    val supporting =
        listOfNotNull(
            title.genres
                .take(MAX_GENRES)
                .joinToString(", ")
                .takeIf(String::isNotBlank),
            title.runtime,
            title.status,
        ).joinToString(" · ").takeIf(String::isNotBlank)
    MediaRow(
        title = title.title,
        subtitle = subtitle,
        supporting = supporting,
        selected = selected,
        onClick = onClick,
        thumbnail = {
            MediaThumbnail(
                videoId = "online:${title.kind.catalogType}:${title.imdbId}",
                thumbnailUrl = title.posterUrl,
                width = MediaThumbnailDefaults.CollectionWidth,
                placeholder = Icons.Outlined.VideoLibrary,
            )
        },
    )
}

@Composable
private fun OnlineTitleDetail(
    title: OnlineTitle,
    selectedEpisode: OnlineEpisodeRequest?,
    discovery: OnlineProviderLookupUiState,
    onEpisodeClick: (OnlineEpisodeRequest) -> Unit,
    onRetryDiscovery: () -> Unit,
    onVideoClick: ((Video) -> Unit)?,
    onRecipePlay: ((VideoRecipePlaybackRequest) -> Unit)?,
) {
    val activeTitle =
        when (discovery) {
            is OnlineProviderLookupUiState.Loading -> discovery.title
            is OnlineProviderLookupUiState.Loaded -> discovery.result.title
            OnlineProviderLookupUiState.Idle -> title
        }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (activeTitle.episodes.isNotEmpty()) {
            OnlineEpisodePicker(
                title = activeTitle,
                selectedEpisode = selectedEpisode,
                onEpisodeClick = onEpisodeClick,
            )
        }
        if (discovery is OnlineProviderLookupUiState.Loaded) {
            OnlinePlaybackSection(
                playback = discovery.playback,
                onRecipePlay = onRecipePlay,
                onVideoClick = onVideoClick,
            )
        }
        Text(
            text = stringResource(R.string.video_browse_online_providers_header),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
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
                    OnlineProviderMatchRow(match)
                }
            }
        }
    }
}

@Composable
private fun OnlineEpisodePicker(
    title: OnlineTitle,
    selectedEpisode: OnlineEpisodeRequest?,
    onEpisodeClick: (OnlineEpisodeRequest) -> Unit,
) {
    val seasons =
        title.episodes
            .map(OnlineEpisode::season)
            .distinct()
            .sorted()
    var chosenSeason by rememberSaveable(title.catalogKey) {
        mutableStateOf(selectedEpisode?.season ?: seasons.first())
    }
    LaunchedEffect(selectedEpisode) {
        if (selectedEpisode != null) chosenSeason = selectedEpisode.season
    }
    val episodes = title.episodes.filter { it.season == chosenSeason }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(seasons, key = { it }) { season ->
                FlowFilterChip(
                    label = stringResource(R.string.video_browse_online_season, season),
                    selected = season == chosenSeason,
                    onClick = { chosenSeason = season },
                )
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(episodes, key = { "${it.season}:${it.episode}" }) { episode ->
                val label =
                    listOf(
                        stringResource(R.string.video_browse_episode_season, episode.season, episode.episode),
                        episode.title,
                    ).joinToString(" · ")
                FlowFilterChip(
                    label = label,
                    selected =
                        selectedEpisode?.season == episode.season &&
                            selectedEpisode.episode == episode.episode,
                    onClick = { onEpisodeClick(OnlineEpisodeRequest(episode.season, episode.episode)) },
                )
            }
        }
    }
}

private const val MAX_GENRES = 3
