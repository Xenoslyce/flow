/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.video.browse.VerifiedPlaybackPlan
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.ui.components.layout.LocalFlowBottomInsets
import io.github.aedev.flow.ui.components.layout.floatAboveBottomChrome
import io.github.aedev.flow.ui.components.layout.topbar.FlowTopBar
import io.github.aedev.flow.ui.components.shared.FlowEmptyState
import io.github.aedev.flow.ui.components.shared.FlowErrorState
import io.github.aedev.flow.ui.components.shared.FlowFilterChip
import io.github.aedev.flow.ui.components.shared.FlowLoadingIndicator
import io.github.aedev.flow.ui.screens.live.liveRecipeRoute
import io.github.aedev.flow.utils.LoadErrorKind
import kotlinx.coroutines.launch

internal const val VIDEO_BROWSE_ROUTE = "videoBrowse"

@Composable
fun VideoBrowseScreen(
    onVideoClick: (Video) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onRecipePlay: ((VideoRecipePlaybackRequest) -> Unit)? = null,
    onRecipePlayPlan: ((VerifiedPlaybackPlan) -> Unit)? = null,
    viewModel: VideoBrowseViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val notPlayable = stringResource(R.string.live_stream_recipe_unavailable)
    val recipePlaybackHandler: ((VideoRecipePlaybackRequest) -> Unit)? =
        if (onRecipePlay == null && onRecipePlayPlan == null) {
            null
        } else {
            { request ->
                val current = viewModel.uiState.value
                val loaded = current.onlineDiscoveryState as? OnlineProviderLookupUiState.Loaded
                val playback =
                    loaded
                        ?.takeIf {
                            it.result.title.catalogKey == current.selectedOnlineTitleKey &&
                                it.episode == current.selectedOnlineEpisode
                        }?.playback
                val plan = viewModel.prepareRecipePlaybackPlan(request, playback)
                // A tap that does nothing reads as a broken screen; say why instead. A request the
                // playback page has no route for is one too.
                if (plan != null && liveRecipeRoute(plan) != null) {
                    onRecipePlayPlan?.invoke(plan) ?: onRecipePlay?.invoke(plan.primary)
                } else {
                    scope.launch { snackbarHostState.showSnackbar(notPlayable) }
                }
            }
        }
    val hasOnlineSelection =
        uiState.selectedOnlineTitleKey != null &&
            uiState.onlineSearchState !is OnlineTitleSearchUiState.Idle
    // Top-bar back and system back share one path: leave a selected title to its results,
    // otherwise clear an active search query, otherwise leave the screen.
    val handleBack: () -> Unit = {
        when {
            hasOnlineSelection -> viewModel.clearOnlineSelection()
            uiState.query.isNotEmpty() -> viewModel.clearQuery()
            else -> onBack()
        }
    }
    BackHandler(enabled = hasOnlineSelection || uiState.query.isNotEmpty(), onBack = handleBack)
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState, Modifier.floatAboveBottomChrome(LocalFlowBottomInsets.current)) },
        topBar = {
            FlowTopBar(
                title = stringResource(R.string.video_browse_title),
                onBack = handleBack,
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0.dp),
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding),
        ) {
            VideoBrowseSearchField(
                query = uiState.query,
                onQueryChange = viewModel::updateQuery,
                onClear = viewModel::clearQuery,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                onSearch = viewModel::submitSearch,
            )
            if (uiState.isSearching) {
                if (uiState.onlineSearchState !is OnlineTitleSearchUiState.Idle) {
                    VideoBrowseOnlineSearchBody(
                        state = uiState.onlineSearchState,
                        selectedTitleKey = uiState.selectedOnlineTitleKey,
                        selectedEpisode = uiState.selectedOnlineEpisode,
                        discovery = uiState.onlineDiscoveryState,
                        onTitleClick = viewModel::selectOnlineTitle,
                        onEpisodeClick = viewModel::selectOnlineEpisode,
                        onRetrySearch = viewModel::retryOnlineSearch,
                        onRetryDiscovery = viewModel::retryOnlineDiscovery,
                        onVideoClick = onVideoClick,
                        onRecipePlay = recipePlaybackHandler,
                        onBackToResults = viewModel::clearOnlineSelection,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .weight(1f),
                    )
                } else {
                    VideoBrowseSearchFilterBar(
                        selected = uiState.searchCategory,
                        onSelect = viewModel::setSearchCategory,
                    )
                    VideoBrowseSearchBody(
                        results = uiState.searchResults,
                        onVideoClick = onVideoClick,
                        onPlaylistClick = onPlaylistClick,
                        onRecipePlay = recipePlaybackHandler,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .weight(1f),
                        source = uiState.searchSource,
                        partialFailure = uiState.searchPartialFailure,
                        onRetry = viewModel::retrySearchDiscovery,
                        loadingMore = uiState.searchLoadingMore,
                        resetKey = uiState.query to uiState.searchCategory,
                    )
                }
            } else {
                VideoBrowseCategoryBar(
                    selected = uiState.selected,
                    onSelect = viewModel::select,
                )
                VideoBrowseBody(
                    category = uiState.selected,
                    content = uiState.content,
                    shelves = uiState.shelves,
                    onShowShelves = viewModel::showShelves,
                    onRetry = viewModel::retry,
                    onVideoClick = onVideoClick,
                    onPlaylistClick = onPlaylistClick,
                    onRecipePlay = recipePlaybackHandler,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f),
                )
            }
        }
    }
}

@Composable
private fun VideoBrowseCategoryBar(
    selected: VideoBrowseCategory,
    onSelect: (VideoBrowseCategory) -> Unit,
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(VideoBrowseCategory.entries, key = VideoBrowseCategory::name) { category ->
            FlowFilterChip(
                label = stringResource(category.labelRes()),
                selected = selected == category,
                onClick = { onSelect(category) },
            )
        }
    }
}

@Composable
private fun VideoBrowseBody(
    category: VideoBrowseCategory,
    content: VideoBrowseContent,
    shelves: VideoBrowseShelves,
    onShowShelves: () -> Unit,
    onRetry: () -> Unit,
    onVideoClick: (Video) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onRecipePlay: ((VideoRecipePlaybackRequest) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    when (content) {
        VideoBrowseContent.Loading -> {
            FlowLoadingIndicator(modifier)
        }

        is VideoBrowseContent.Error -> {
            FlowErrorState(
                error = stringResource(content.kind.messageRes(R.string.video_browse_load_error)),
                onRetry = onRetry,
                modifier = modifier,
            )
        }

        is VideoBrowseContent.Unavailable -> {
            FlowEmptyState(
                title = stringResource(R.string.video_browse_unavailable_title),
                subtitle = stringResource(content.reason.labelRes()),
                icon = Icons.Outlined.VideoLibrary,
                modifier = modifier,
            )
        }

        is VideoBrowseContent.Available -> {
            if (content.groups.isEmpty() && shelves.items.isEmpty() && !shelves.offered) {
                FlowEmptyState(
                    title = stringResource(R.string.video_browse_empty_title),
                    subtitle = stringResource(R.string.video_browse_empty_subtitle),
                    icon = Icons.Outlined.VideoLibrary,
                    modifier = modifier,
                )
            } else {
                // A fresh list per category, so Anime does not open halfway down where Movies was left.
                key(category) {
                    VideoGroupList(
                        content = content,
                        shelves = shelves,
                        onShowShelves = onShowShelves,
                        onVideoClick = onVideoClick,
                        onPlaylistClick = onPlaylistClick,
                        onRecipePlay = onRecipePlay,
                        modifier = modifier,
                    )
                }
            }
        }
    }
}

@Composable
private fun VideoGroupList(
    content: VideoBrowseContent.Available,
    shelves: VideoBrowseShelves,
    onShowShelves: () -> Unit,
    onVideoClick: (Video) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onRecipePlay: ((VideoRecipePlaybackRequest) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp + LocalFlowBottomInsets.current.contentBottom),
    ) {
        item(key = "source", contentType = "status") {
            Text(
                text =
                    stringResource(
                        R.string.video_browse_source_status,
                        stringResource(content.source.labelRes()),
                    ),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        content.genericFailure?.let { failure ->
            item(key = "generic-failure", contentType = "notice") {
                VideoGroupNotice(
                    text =
                        stringResource(
                            R.string.video_browse_generic_failure,
                            stringResource(failure.messageRes(R.string.video_browse_load_error)),
                        ),
                )
            }
        }
        content.partialFailure?.let { failure ->
            item(key = "partial-failure", contentType = "notice") {
                VideoGroupNotice(
                    text =
                        stringResource(
                            R.string.video_browse_partial_failure,
                            stringResource(failure.messageRes(R.string.video_browse_load_error)),
                        ),
                )
            }
        }
        itemsIndexed(
            items = content.groups,
            key = { index, group -> group.stableListKey(index) },
            contentType = { _, _ -> "group" },
        ) { _, group ->
            VideoBrowseGroupRow(
                group = group,
                onVideoClick = onVideoClick,
                onPlaylistClick = onPlaylistClick,
                onRecipePlay = onRecipePlay,
            )
        }
        if (shelves.offered) {
            item(key = "shelves-offer", contentType = "shelves-offer") { VideoShelvesOffer(onShowShelves) }
        } else if (shelves.loading && shelves.items.isEmpty()) {
            item(key = "shelves-loading", contentType = "notice") { VideoShelvesLoading() }
        }
        shelves.items.forEach { shelf ->
            item(key = "shelf:${shelf.provider.recipeId}", contentType = "shelf-heading") {
                Text(
                    text = shelf.provider.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
                )
            }
            itemsIndexed(
                items = shelf.groups,
                key = { index, group -> "shelf:${shelf.provider.recipeId}:${group.stableListKey(index)}" },
                contentType = { _, _ -> "group" },
            ) { _, group ->
                VideoBrowseGroupRow(
                    group = group,
                    onVideoClick = onVideoClick,
                    onPlaylistClick = onPlaylistClick,
                    onRecipePlay = onRecipePlay,
                )
            }
        }
    }
}

@Composable
internal fun VideoGroupNotice(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
