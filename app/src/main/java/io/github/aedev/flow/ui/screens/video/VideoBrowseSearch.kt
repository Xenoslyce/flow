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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.video.browse.MediaCatalogSearchResult
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoCatalogSource
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.ui.components.layout.LocalFlowBottomInsets
import io.github.aedev.flow.ui.components.shared.FlowEmptyState
import io.github.aedev.flow.ui.components.shared.FlowFeedProgress
import io.github.aedev.flow.ui.components.shared.FlowFilterChip
import io.github.aedev.flow.ui.components.shared.FlowSearchField
import io.github.aedev.flow.utils.LoadErrorKind

@Composable
internal fun VideoBrowseSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    onSearch: () -> Unit = {},
) {
    FlowSearchField(
        query = query,
        onQueryChange = onQueryChange,
        placeholder = stringResource(R.string.video_browse_search_placeholder),
        modifier = modifier,
        onSearch = onSearch,
        onClear = onClear,
        leadingIcon = {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
            )
        },
        releaseFocusWithKeyboard = true,
    )
}

@Composable
internal fun VideoBrowseSearchFilterBar(
    selected: VideoBrowseCategory?,
    onSelect: (VideoBrowseCategory?) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all-categories") {
            FlowFilterChip(
                label = stringResource(R.string.video_browse_search_all_categories),
                selected = selected == null,
                onClick = { onSelect(null) },
            )
        }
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
internal fun VideoBrowseSearchBody(
    results: List<MediaCatalogSearchResult>,
    onVideoClick: (Video) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onRecipePlay: ((VideoRecipePlaybackRequest) -> Unit)?,
    modifier: Modifier = Modifier,
    source: VideoCatalogSource = VideoCatalogSource.ANANTPLAY_RECIPE,
    partialFailure: LoadErrorKind? = null,
    onRetry: (() -> Unit)? = null,
    loadingMore: Boolean = false,
    resetKey: Any? = null,
) {
    // A new query or filter starts at the top; the old list's scroll would open the new one mid-way.
    val listState = rememberLazyListState()
    LaunchedEffect(resetKey) { listState.scrollToItem(0) }
    Column(modifier = modifier.fillMaxSize()) {
        if (loadingMore && results.isNotEmpty()) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        }
        if (partialFailure != null) {
            val failureMessage =
                stringResource(
                    R.string.video_browse_partial_failure,
                    stringResource(partialFailure.messageRes(R.string.video_browse_load_error)),
                )
            VideoGroupNotice(text = failureMessage)
            if (onRetry != null) {
                TextButton(
                    onClick = onRetry,
                    modifier = Modifier.padding(horizontal = 8.dp),
                ) {
                    Text(stringResource(R.string.retry))
                }
            }
        }
        if (results.isEmpty() && loadingMore) {
            // Provider catalogs answer seconds after the instant matches; "no results" before they
            // do would send people away from a title that is about to appear.
            Column(
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                FlowFeedProgress()
                Text(
                    text = stringResource(R.string.video_browse_search_loading_more),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (results.isEmpty()) {
            FlowEmptyState(
                title = stringResource(R.string.video_browse_search_no_results_title),
                subtitle = stringResource(R.string.video_browse_search_no_results_subtitle),
                icon = Icons.Outlined.Search,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                state = listState,
                contentPadding = PaddingValues(bottom = 24.dp + LocalFlowBottomInsets.current.contentBottom),
            ) {
                item(key = "search-source", contentType = "status") {
                    Text(
                        text =
                            stringResource(
                                R.string.video_browse_source_status,
                                stringResource(source.labelRes()),
                            ),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                itemsIndexed(
                    items = results,
                    key = { index, result -> result.group.stableListKey(index) },
                    contentType = { _, _ -> "group" },
                ) { _, result ->
                    VideoBrowseGroupRow(
                        group = result.group,
                        onVideoClick = onVideoClick,
                        onPlaylistClick = onPlaylistClick,
                        onRecipePlay = onRecipePlay,
                    )
                }
            }
        }
    }
}
