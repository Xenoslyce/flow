/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.video.browse.OnlineEpisodeRequest
import io.github.aedev.flow.data.video.browse.OnlineTitle
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.ui.components.shared.FlowEmptyState
import io.github.aedev.flow.ui.components.shared.FlowErrorState
import io.github.aedev.flow.ui.components.shared.FlowLoadingIndicator
import io.github.aedev.flow.ui.components.shared.FlowSidePanes
import io.github.aedev.flow.ui.components.shared.MediaRow
import io.github.aedev.flow.ui.components.shared.MediaThumbnail
import io.github.aedev.flow.ui.components.shared.MediaThumbnailDefaults
import io.github.aedev.flow.ui.components.shared.rememberFlowPaneState

private val OnlineListPaneWidth = 360.dp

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
    onBackToResults: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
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
                OnlineSearchPanes(
                    state = state,
                    selectedTitleKey = selectedTitleKey,
                    selectedEpisode = selectedEpisode,
                    discovery = discovery,
                    listState = listState,
                    onTitleClick = onTitleClick,
                    onEpisodeClick = onEpisodeClick,
                    onRetrySearch = onRetrySearch,
                    onRetryDiscovery = onRetryDiscovery,
                    onVideoClick = onVideoClick,
                    onRecipePlay = onRecipePlay,
                    onBackToResults = onBackToResults,
                    modifier = modifier,
                )
            }
        }
    }
}

@Composable
private fun OnlineSearchPanes(
    state: OnlineTitleSearchUiState.Loaded,
    selectedTitleKey: String?,
    selectedEpisode: OnlineEpisodeRequest?,
    discovery: OnlineProviderLookupUiState,
    listState: LazyListState,
    onTitleClick: (OnlineTitle) -> Unit,
    onEpisodeClick: (OnlineEpisodeRequest) -> Unit,
    onRetrySearch: () -> Unit,
    onRetryDiscovery: () -> Unit,
    onVideoClick: ((Video) -> Unit)?,
    onRecipePlay: ((VideoRecipePlaybackRequest) -> Unit)?,
    onBackToResults: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val panes = rememberFlowPaneState()
    val twoPane = panes.showsSidePane
    val selectedTitle = state.titles.firstOrNull { it.catalogKey == selectedTitleKey }
    Box(modifier = modifier.fillMaxSize()) {
        FlowSidePanes(
            panes = panes,
            sidePaneWidth = OnlineListPaneWidth,
            sidePane = {
                OnlineTitleList(
                    state = state,
                    selectedTitleKey = selectedTitleKey,
                    listState = listState,
                    onTitleClick = onTitleClick,
                    onRetrySearch = onRetrySearch,
                )
            },
            mainPane = {
                when {
                    twoPane -> {
                        OnlineDetailPane(
                            selectedTitle = selectedTitle,
                            selectedEpisode = selectedEpisode,
                            discovery = discovery,
                            onEpisodeClick = onEpisodeClick,
                            onRetryDiscovery = onRetryDiscovery,
                            onVideoClick = onVideoClick,
                            onRecipePlay = onRecipePlay,
                            onBackToResults = onBackToResults,
                            showBackToResults = false,
                            showSearchPartialFailure = false,
                            onRetrySearch = onRetrySearch,
                        )
                    }

                    selectedTitle != null -> {
                        key(selectedTitle.catalogKey) {
                            OnlineDetailPane(
                                selectedTitle = selectedTitle,
                                selectedEpisode = selectedEpisode,
                                discovery = discovery,
                                onEpisodeClick = onEpisodeClick,
                                onRetryDiscovery = onRetryDiscovery,
                                onVideoClick = onVideoClick,
                                onRecipePlay = onRecipePlay,
                                onBackToResults = onBackToResults,
                                showBackToResults = true,
                                showSearchPartialFailure = state.isPartialFailure,
                                onRetrySearch = onRetrySearch,
                            )
                        }
                    }

                    else -> {
                        OnlineTitleList(
                            state = state,
                            selectedTitleKey = selectedTitleKey,
                            listState = listState,
                            onTitleClick = onTitleClick,
                            onRetrySearch = onRetrySearch,
                        )
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun OnlineDetailPane(
    selectedTitle: OnlineTitle?,
    selectedEpisode: OnlineEpisodeRequest?,
    discovery: OnlineProviderLookupUiState,
    onEpisodeClick: (OnlineEpisodeRequest) -> Unit,
    onRetryDiscovery: () -> Unit,
    onVideoClick: ((Video) -> Unit)?,
    onRecipePlay: ((VideoRecipePlaybackRequest) -> Unit)?,
    onBackToResults: (() -> Unit)?,
    showBackToResults: Boolean,
    showSearchPartialFailure: Boolean,
    onRetrySearch: () -> Unit,
) {
    if (selectedTitle == null) {
        FlowEmptyState(
            title = stringResource(R.string.video_browse_online_pick_title),
            icon = Icons.Outlined.VideoLibrary,
            modifier = Modifier.fillMaxSize(),
        )
    } else {
        OnlineTitleDetail(
            title = selectedTitle,
            selectedEpisode = selectedEpisode,
            discovery = discovery,
            onEpisodeClick = onEpisodeClick,
            onRetryDiscovery = onRetryDiscovery,
            onVideoClick = onVideoClick,
            onRecipePlay = onRecipePlay,
            onBackToResults = onBackToResults,
            showBackToResults = showBackToResults,
            showSearchPartialFailure = showSearchPartialFailure,
            onRetrySearch = onRetrySearch,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun OnlineTitleList(
    state: OnlineTitleSearchUiState.Loaded,
    selectedTitleKey: String?,
    listState: LazyListState,
    onTitleClick: (OnlineTitle) -> Unit,
    onRetrySearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        state = listState,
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
                OnlineSearchPartialFailure(onRetrySearch)
            }
        }
        itemsIndexed(
            items = state.titles,
            key = { _, title -> title.catalogKey },
            contentType = { _, _ -> "online-title" },
        ) { _, title ->
            OnlineTitleRow(
                title = title,
                selected = title.catalogKey == selectedTitleKey,
                onClick = { onTitleClick(title) },
            )
        }
    }
}

@Composable
internal fun OnlineSearchPartialFailure(onRetrySearch: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        VideoGroupNotice(
            text = stringResource(R.string.video_browse_online_search_partial_failure),
        )
        TextButton(
            onClick = onRetrySearch,
            modifier = Modifier.padding(horizontal = 8.dp),
        ) {
            Text(stringResource(R.string.retry))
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
        onlineTitleListSubtitle(
            kindLabel = stringResource(title.kind.labelRes()),
            year = title.year,
        )
    val supporting = onlineTitleSupporting(title)?.takeIf(String::isNotBlank)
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
