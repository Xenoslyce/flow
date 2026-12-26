/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.video.browse.IA_CATALOG_JSON
import io.github.aedev.flow.data.video.browse.IA_SEARCH_URL
import io.github.aedev.flow.data.video.browse.NASA_CATALOG_JSON
import io.github.aedev.flow.data.video.browse.NASA_SEARCH_URL
import io.github.aedev.flow.data.video.browse.NATIVE_FIXED_NOW
import io.github.aedev.flow.data.video.browse.NFB_CATALOG_JSON
import io.github.aedev.flow.data.video.browse.NFB_CATALOG_URL
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogDiscovery
import io.github.aedev.flow.data.video.browse.NativeVideoProvider
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.nativeFakeFetcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VideoBrowseShelvesTest {
    private val dispatcher = StandardTestDispatcher()
    private val fetcher =
        nativeFakeFetcher(
            NFB_CATALOG_URL to NFB_CATALOG_JSON,
            IA_SEARCH_URL to IA_CATALOG_JSON,
            NASA_SEARCH_URL to NASA_CATALOG_JSON,
        )

    @Test
    fun `opening a tab only offers the shelves and asks no source`() =
        runTest(dispatcher) {
            val state = MutableStateFlow(VideoBrowseUiState(selected = VideoBrowseCategory.MOVIES))
            val loader = VideoBrowseShelfLoader(NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }, this, state)

            loader.load(VideoBrowseCategory.MOVIES, shownKeys = emptySet())
            advanceUntilIdle()

            assertThat(fetcher.requests).isEmpty()
            assertThat(state.value.shelves).isEqualTo(VideoBrowseShelves(offered = true))
        }

    @Test
    fun `movies gets a shelf per open source that answered, in shelf order`() =
        runTest(dispatcher) {
            val state = MutableStateFlow(VideoBrowseUiState(selected = VideoBrowseCategory.MOVIES))
            val loader = VideoBrowseShelfLoader(NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }, this, state)

            loader.request(VideoBrowseCategory.MOVIES, shownKeys = emptySet())
            advanceUntilIdle()

            assertThat(state.value.shelves.offered).isFalse()
            assertThat(state.value.shelves.loading).isFalse()
            val shelves = state.value.shelves.items
            assertThat(shelves.map { it.provider })
                .containsExactly(NativeVideoProvider.NFB, NativeVideoProvider.INTERNET_ARCHIVE, NativeVideoProvider.NASA)
                .inOrder()
            assertThat(shelves.all { it.groups.size in 1..VideoBrowseShelfLoader.SHELF_SIZE }).isTrue()
            assertThat(shelves.first().groups.map { it.primary.title }).contains("The Longhouse People")
        }

    @Test
    fun `a hand-picked title is not shown again and another tab drops the shelves`() =
        runTest(dispatcher) {
            val state = MutableStateFlow(VideoBrowseUiState(selected = VideoBrowseCategory.MOVIES))
            val loader = VideoBrowseShelfLoader(NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }, this, state)
            loader.request(VideoBrowseCategory.MOVIES, shownKeys = emptySet())
            advanceUntilIdle()
            val nasaKeys =
                state.value.shelves.items
                    .single { it.provider == NativeVideoProvider.NASA }
                    .groups
                    .map { it.primary.key }
                    .toSet()

            loader.load(VideoBrowseCategory.MOVIES, shownKeys = nasaKeys)
            advanceUntilIdle()
            assertThat(
                state.value.shelves.items
                    .map { it.provider },
            ).doesNotContain(NativeVideoProvider.NASA)

            state.update { it.copy(selected = VideoBrowseCategory.ANIME) }
            loader.load(VideoBrowseCategory.ANIME, shownKeys = emptySet())
            advanceUntilIdle()
            assertThat(state.value.shelves).isEqualTo(VideoBrowseShelves())
        }
}
