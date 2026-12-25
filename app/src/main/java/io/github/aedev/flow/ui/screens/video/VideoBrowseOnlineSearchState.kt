/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import io.github.aedev.flow.data.video.browse.OnlineEpisodeRequest
import io.github.aedev.flow.data.video.browse.OnlinePlaybackAssessment
import io.github.aedev.flow.data.video.browse.OnlineProviderDiscoveryResult
import io.github.aedev.flow.data.video.browse.OnlineTitle
import io.github.aedev.flow.data.video.browse.OnlineTitleSearchResult
import io.github.aedev.flow.data.video.browse.ProviderMatchStatus

/** Submitted-query online catalog search state, kept separate from local recipe search. */
sealed interface OnlineTitleSearchUiState {
    data object Idle : OnlineTitleSearchUiState

    data class Loading(
        val query: String,
    ) : OnlineTitleSearchUiState

    data class Loaded(
        val result: OnlineTitleSearchResult,
    ) : OnlineTitleSearchUiState {
        val query: String get() = result.query

        val titles: List<OnlineTitle> get() = result.titles

        val failures get() = result.failures

        val isEmpty: Boolean get() = titles.isEmpty() && failures.isEmpty()

        val isPartialFailure: Boolean get() = titles.isNotEmpty() && failures.isNotEmpty()

        val isFailureOnly: Boolean get() = titles.isEmpty() && failures.isNotEmpty()
    }
}

/** Provider-page lookup for the selected online title and optional metadata episode. */
sealed interface OnlineProviderLookupUiState {
    data object Idle : OnlineProviderLookupUiState

    data class Loading(
        val title: OnlineTitle,
        val episode: OnlineEpisodeRequest? = null,
    ) : OnlineProviderLookupUiState

    data class Loaded(
        val result: OnlineProviderDiscoveryResult,
        val episode: OnlineEpisodeRequest? = null,
        val playback: OnlinePlaybackAssessment = OnlinePlaybackAssessment(),
        val isPlaybackResolving: Boolean = false,
    ) : OnlineProviderLookupUiState {
        val providers get() = result.providers

        val failures get() = result.failures

        val confirmedCount: Int get() = providers.count { it.status == ProviderMatchStatus.CONFIRMED }

        val isEmpty: Boolean get() = providers.isEmpty() && failures.isEmpty()

        val isPartialFailure: Boolean get() = providers.isNotEmpty() && failures.isNotEmpty()

        val isFailureOnly: Boolean get() = providers.isEmpty() && failures.isNotEmpty()
    }
}
