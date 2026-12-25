/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.video.browse.DVIDS_ID
import io.github.aedev.flow.data.video.browse.DVIDS_RSS_URL
import io.github.aedev.flow.data.video.browse.NATIVE_FIXED_NOW
import io.github.aedev.flow.data.video.browse.NativeFakeFetcher
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogDiscovery
import io.github.aedev.flow.data.video.browse.NativeVideoProvider
import io.github.aedev.flow.data.video.browse.OnlinePlaybackAssessment
import io.github.aedev.flow.data.video.browse.OnlinePlaybackCandidate
import io.github.aedev.flow.data.video.browse.ProviderCatalogPage
import io.github.aedev.flow.data.video.browse.UBU_CATALOG_URL
import io.github.aedev.flow.data.video.browse.VerifiedPlaybackPlan
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoCatalogProvider
import io.github.aedev.flow.data.video.browse.VideoCatalogSource
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnlinePlaybackFallbackViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val ubuCatalog =
        """
        <html><body>
          <a href="shared-film.html">Shared Film</a>
        </body></html>
        """
    private val dvidsRss =
        """
        <rss><channel><title>DVIDS RSS Feed: Video</title>
          <item>
            <title>Shared Film</title>
            <link>https://www.dvidshub.net/video/$DVIDS_ID/shared-film</link>
            <author>U.S. Army</author>
          </item>
        </channel></rss>
        """

    private fun request(
        provider: NativeVideoProvider,
        stableId: String,
        expected: String = stableId,
    ): VideoRecipePlaybackRequest =
        VideoRecipePlaybackRequest(
            recipeId = provider.recipeId,
            input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, stableId),
            expectedContentId = expected,
        )

    @Test
    fun `prepared plan keeps verified ordered fallbacks and drops mismatches`() =
        runTest(dispatcher) {
            val fetcher =
                NativeFakeFetcher { _, url ->
                    when (url) {
                        UBU_CATALOG_URL -> ubuCatalog
                        DVIDS_RSS_URL -> dvidsRss
                        else -> null
                    }
                }
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }
            val viewModel =
                VideoBrowseViewModel(
                    provider =
                        VideoCatalogProvider {
                            ProviderCatalogPage.Loaded(
                                source = VideoCatalogSource.ANANTPLAY_RECIPE,
                                entries = emptyList(),
                            )
                        },
                    nativeDiscovery = discovery,
                )
            advanceUntilIdle()
            discovery.discover(NativeVideoProvider.UBU)
            discovery.discover(NativeVideoProvider.DVIDS)
            advanceUntilIdle()

            val ubuRequest = request(NativeVideoProvider.UBU, "shared-film")
            val dvidsRequest = request(NativeVideoProvider.DVIDS, DVIDS_ID)
            val ubuRecord =
                discovery.cachedRecord(NativeVideoProvider.UBU.recipeId, ubuRequest.input, "shared-film")!!
            val dvidsRecord =
                discovery.cachedRecord(NativeVideoProvider.DVIDS.recipeId, dvidsRequest.input, DVIDS_ID)!!
            val playback =
                OnlinePlaybackAssessment(
                    candidates =
                        listOf(
                            OnlinePlaybackCandidate(
                                provider = NativeVideoProvider.UBU,
                                record = ubuRecord,
                                request = ubuRequest,
                                category = VideoBrowseCategory.MOVIES,
                            ),
                            OnlinePlaybackCandidate(
                                provider = NativeVideoProvider.DVIDS,
                                record = dvidsRecord,
                                request = dvidsRequest,
                                category = VideoBrowseCategory.MOVIES,
                            ),
                        ),
                )

            assertThat(viewModel.prepareRecipePlaybackPlan(ubuRequest, playback))
                .isEqualTo(VerifiedPlaybackPlan(listOf(ubuRequest, dvidsRequest)))
            assertThat(viewModel.prepareRecipePlaybackPlan(dvidsRequest, playback))
                .isEqualTo(VerifiedPlaybackPlan(listOf(dvidsRequest)))

            val forgedFallback = request(NativeVideoProvider.DVIDS, DVIDS_ID, expected = "different-id")
            val forgedPlayback =
                OnlinePlaybackAssessment(
                    candidates =
                        listOf(
                            OnlinePlaybackCandidate(
                                provider = NativeVideoProvider.UBU,
                                record = ubuRecord,
                                request = ubuRequest,
                                category = VideoBrowseCategory.MOVIES,
                            ),
                            OnlinePlaybackCandidate(
                                provider = NativeVideoProvider.DVIDS,
                                record = dvidsRecord,
                                request = forgedFallback,
                                category = VideoBrowseCategory.MOVIES,
                            ),
                        ),
                )
            assertThat(viewModel.prepareRecipePlaybackPlan(ubuRequest, forgedPlayback))
                .isEqualTo(VerifiedPlaybackPlan(listOf(ubuRequest)))

            val unknown = request(NativeVideoProvider.DVIDS, "99999")
            assertThat(viewModel.prepareRecipePlaybackPlan(unknown, playback)).isNull()
        }
}
