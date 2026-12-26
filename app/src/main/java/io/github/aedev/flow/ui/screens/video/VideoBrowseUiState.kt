/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import io.github.aedev.flow.data.video.browse.MediaCatalogSearchResult
import io.github.aedev.flow.data.video.browse.OnlineEpisodeRequest
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoCatalogEntry
import io.github.aedev.flow.data.video.browse.VideoCatalogGroup
import io.github.aedev.flow.data.video.browse.VideoCatalogSource
import io.github.aedev.flow.data.video.browse.VideoProviderUnavailable
import io.github.aedev.flow.utils.LoadErrorKind

sealed interface VideoBrowseContent {
    data object Loading : VideoBrowseContent

    data class Available(
        val source: VideoCatalogSource,
        val groups: List<VideoCatalogGroup>,
        val genericFailure: LoadErrorKind? = null,
        val partialFailure: LoadErrorKind? = null,
    ) : VideoBrowseContent {
        val entries: List<VideoCatalogEntry>
            get() = groups.flatMap(VideoCatalogGroup::selections)
    }

    data class Unavailable(
        val reason: VideoProviderUnavailable,
    ) : VideoBrowseContent

    data class Error(
        val kind: LoadErrorKind,
    ) : VideoBrowseContent
}

data class VideoBrowseUiState(
    val selected: VideoBrowseCategory = VideoBrowseCategory.MOVIES,
    val content: VideoBrowseContent = VideoBrowseContent.Loading,
    /** Open sources' titles for the selected tab, below [content]'s picks. */
    val shelves: VideoBrowseShelves = VideoBrowseShelves(),
    val query: String = "",
    val searchCategory: VideoBrowseCategory? = null,
    val searchResults: List<MediaCatalogSearchResult> = emptyList(),
    val searchSource: VideoCatalogSource = VideoCatalogSource.ANANTPLAY_RECIPE,
    val searchPartialFailure: LoadErrorKind? = null,
    /** True while provider catalogs are still being fetched for the current search. */
    val searchLoadingMore: Boolean = false,
    val onlineSearchState: OnlineTitleSearchUiState = OnlineTitleSearchUiState.Idle,
    val selectedOnlineTitleKey: String? = null,
    val selectedOnlineEpisode: OnlineEpisodeRequest? = null,
    val onlineDiscoveryState: OnlineProviderLookupUiState = OnlineProviderLookupUiState.Idle,
) {
    val isSearching: Boolean get() = query.isNotBlank()
}
