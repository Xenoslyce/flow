/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.video.browse.OnlineMediaKind
import io.github.aedev.flow.data.video.browse.OnlineTitle
import io.github.aedev.flow.data.video.browse.OnlineTitleSearchResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VideoBrowseOnlineSearchControllerSelectionTest {
    @Test
    fun `clearSelection keeps loaded search results and clears the selected title`() =
        runTest {
            val title =
                OnlineTitle(
                    imdbId = "tt11280740",
                    kind = OnlineMediaKind.SERIES,
                    title = "Severance",
                )
            val loaded =
                OnlineTitleSearchUiState.Loaded(
                    OnlineTitleSearchResult(
                        query = "Severance",
                        kinds = setOf(OnlineMediaKind.SERIES),
                        titles = listOf(title),
                    ),
                )
            val state =
                MutableStateFlow(
                    VideoBrowseUiState(
                        query = "Severance",
                        onlineSearchState = loaded,
                    ),
                )
            val controller =
                VideoBrowseOnlineSearchController(
                    search = null,
                    scope = this,
                    state = state,
                )

            controller.selectTitle(title)
            advanceUntilIdle()
            assertThat(state.value.selectedOnlineTitleKey).isEqualTo(title.catalogKey)
            assertThat(state.value.onlineDiscoveryState)
                .isInstanceOf(OnlineProviderLookupUiState.Loaded::class.java)

            controller.clearSelection()

            assertThat(state.value.selectedOnlineTitleKey).isNull()
            assertThat(state.value.selectedOnlineEpisode).isNull()
            assertThat(state.value.onlineDiscoveryState).isEqualTo(OnlineProviderLookupUiState.Idle)
            assertThat(state.value.onlineSearchState).isEqualTo(loaded)
            assertThat(state.value.query).isEqualTo("Severance")
        }

    @Test
    fun `clearSelection without a selected title leaves state untouched`() =
        runTest {
            val state = MutableStateFlow(VideoBrowseUiState(query = "Severance"))
            val controller =
                VideoBrowseOnlineSearchController(
                    search = null,
                    scope = this,
                    state = state,
                )

            controller.clearSelection()

            assertThat(state.value).isEqualTo(VideoBrowseUiState(query = "Severance"))
        }
}
