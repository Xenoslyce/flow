/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.media3.common.MimeTypes
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.R
import io.github.aedev.flow.data.live.LiveChatReader
import io.github.aedev.flow.data.live.LiveSources
import io.github.aedev.flow.data.video.browse.DVIDS_MP4_PAGE_HTML
import io.github.aedev.flow.data.video.browse.DVIDS_MP4_URL
import io.github.aedev.flow.data.video.browse.DVIDS_PAGE_HTML
import io.github.aedev.flow.data.video.browse.DVIDS_PAGE_URL
import io.github.aedev.flow.data.video.browse.DVIDS_RSS_URL
import io.github.aedev.flow.data.video.browse.DVIDS_RSS_XML
import io.github.aedev.flow.data.video.browse.EEM_TITLE_ID
import io.github.aedev.flow.data.video.browse.NATIVE_FIXED_NOW
import io.github.aedev.flow.data.video.browse.NativeFakeFetcher
import io.github.aedev.flow.data.video.browse.NativePlaybackResolution
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogDiscovery
import io.github.aedev.flow.data.video.browse.NativeVideoFormat
import io.github.aedev.flow.data.video.browse.NativeVideoProvider
import io.github.aedev.flow.data.video.browse.NativeVideoProviderRegistry
import io.github.aedev.flow.data.video.browse.OKRU_CATALOG_HTML
import io.github.aedev.flow.data.video.browse.OKRU_CATALOG_URL
import io.github.aedev.flow.data.video.browse.OKRU_ID
import io.github.aedev.flow.data.video.browse.OKRU_PAGE_URL
import io.github.aedev.flow.data.video.browse.RecipePageRefusedException
import io.github.aedev.flow.data.video.browse.UBU_CATALOG_HTML
import io.github.aedev.flow.data.video.browse.UBU_CATALOG_URL
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.data.video.browse.VideoRecipeResolver
import io.github.aedev.flow.data.video.browse.nativeFakeFetcher
import io.github.aedev.flow.data.video.browse.parseVideoRecipePlaybackRequest
import io.mockk.mockk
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NativeProviderLiveIntegrationTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `native recipe routes round trip typed ids and reject rights review or malformed ids`() {
        val ubuRequest =
            VideoRecipePlaybackRequest(
                recipeId = NativeVideoProvider.UBU.recipeId,
                input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "aalto"),
                expectedContentId = "aalto",
            )
        val ubuRoute = checkNotNull(liveRecipeRoute(ubuRequest))
        assertThat(ubuRoute.substringBefore("?")).isEqualTo("live/recipe/e0f55a231399/title/MOVIES/aalto")
        assertThat(parseRoute(ubuRoute)).isEqualTo(ubuRequest)

        val otcsRequest =
            VideoRecipePlaybackRequest(
                recipeId = NativeVideoProvider.OTCS.recipeId,
                input = VideoRecipeInput.Live(VideoBrowseCategory.LIVE_TV, "live"),
                expectedContentId = "live",
            )
        val otcsRoute = checkNotNull(liveRecipeRoute(otcsRequest))
        assertThat(otcsRoute.substringBefore("?")).isEqualTo("live/recipe/883e01ea71ec/live/LIVE_TV/live")
        assertThat(parseRoute(otcsRoute)).isEqualTo(otcsRequest)

        val eemRequest =
            VideoRecipePlaybackRequest(
                recipeId = NativeVideoProvider.EASTERN_EUROPEAN_MOVIES.recipeId,
                input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, EEM_TITLE_ID),
                expectedContentId = EEM_TITLE_ID,
            )
        assertThat(liveRecipeRoute(eemRequest)).isNull()
        assertThat(
            parseVideoRecipePlaybackRequest(
                eemRequest.recipeId,
                "title",
                VideoBrowseCategory.MOVIES.name,
                EEM_TITLE_ID,
                EEM_TITLE_ID,
            ),
        ).isNull()
        assertThat(liveRecipeRoute(ubuRequest.copy(expectedContentId = null))).isNull()
        assertThat(liveRecipeRoute(ubuRequest.copy(expectedContentId = "../other"))).isNull()
        assertThat(liveRecipeRoute(ubuRequest.copy(expectedContentId = "https://evil.example/x"))).isNull()
        assertThat(
            liveRecipeRoute(
                ubuRequest.copy(
                    input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "../aalto"),
                ),
            ),
        ).isNull()
        assertThat(
            liveRecipeRoute(
                ubuRequest.copy(input = VideoRecipeInput.Live(VideoBrowseCategory.MOVIES, "aalto")),
            ),
        ).isNull()
        assertThat(
            parseVideoRecipePlaybackRequest(
                NativeVideoProvider.B98.recipeId,
                "title",
                VideoBrowseCategory.MOVIES.name,
                "a-scooby-fixture",
                "a-scooby-fixture",
            ),
        ).isNull()
    }

    @Test
    fun `native playback mime selection follows resolved format for hls and progressive mp4`() =
        runTest(dispatcher) {
            assertThat(nativePlaybackMimeType(NativeVideoFormat.HLS_TS)).isEqualTo(MimeTypes.APPLICATION_M3U8)
            assertThat(nativePlaybackMimeType(NativeVideoFormat.HLS_FMP4)).isEqualTo(MimeTypes.APPLICATION_M3U8)
            assertThat(nativePlaybackMimeType(NativeVideoFormat.PROGRESSIVE_MP4)).isEqualTo(MimeTypes.VIDEO_MP4)

            val input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "12345")
            val hls =
                NativeVideoProviderRegistry.resolvePlayback(
                    provider = NativeVideoProvider.DVIDS,
                    input = input,
                    fetcher =
                        nativeFakeFetcher(
                            DVIDS_RSS_URL to DVIDS_RSS_XML,
                            DVIDS_PAGE_URL to DVIDS_PAGE_HTML,
                        ),
                    now = NATIVE_FIXED_NOW,
                )
            val mp4 =
                NativeVideoProviderRegistry.resolvePlayback(
                    provider = NativeVideoProvider.DVIDS,
                    input = input,
                    fetcher =
                        nativeFakeFetcher(
                            DVIDS_RSS_URL to DVIDS_RSS_XML,
                            DVIDS_PAGE_URL to DVIDS_MP4_PAGE_HTML,
                        ),
                    now = NATIVE_FIXED_NOW,
                )
            val hlsReady = hls as NativePlaybackResolution.Ready
            val mp4Ready = mp4 as NativePlaybackResolution.Ready
            assertThat(hlsReady.mediaUrl).isNotEqualTo(mp4Ready.mediaUrl)
            assertThat(hlsReady.format).isEqualTo(NativeVideoFormat.HLS_TS)
            assertThat(mp4Ready.format).isEqualTo(NativeVideoFormat.PROGRESSIVE_MP4)
            assertThat(nativePlaybackMimeType(hlsReady.format)).isEqualTo(MimeTypes.APPLICATION_M3U8)
            assertThat(nativePlaybackMimeType(mp4Ready.format)).isEqualTo(MimeTypes.VIDEO_MP4)
            assertThat(mp4Ready.mediaUrl).isEqualTo(DVIDS_MP4_URL)
        }

    @Test
    fun `okru login refusal and eem rights review surface explicit unavailable failures`() =
        runTest(dispatcher) {
            val okFetcher =
                NativeFakeFetcher { _, url ->
                    when (url) {
                        OKRU_CATALOG_URL -> OKRU_CATALOG_HTML
                        OKRU_PAGE_URL -> throw RecipePageRefusedException()
                        else -> null
                    }
                }
            val okDiscovery = NativeProviderCatalogDiscovery(okFetcher, dispatcher) { NATIVE_FIXED_NOW }
            assertThat(okDiscovery.discover(NativeVideoProvider.OK_RU))
                .isInstanceOf(io.github.aedev.flow.data.video.browse.NativeCatalogResult.Loaded::class.java)
            val okViewModel =
                nativeViewModel(
                    recipeId = NativeVideoProvider.OK_RU.recipeId,
                    targetId = OKRU_ID,
                    expectedContentId = OKRU_ID,
                    discovery = okDiscovery,
                )
            advanceUntilIdle()
            assertThat(okViewModel.recipe?.channelName).isEqualTo("OK.ru")
            assertThat(okViewModel.load.value)
                .isEqualTo(LiveLoad.Failed(LiveFailure.LOGIN_REQUIRED, isRecipe = true))
            assertThat(okViewModel.player).isNull()
            assertThat(okFetcher.requests).hasSize(3)

            val eemFetcher = NativeFakeFetcher { _, _ -> error("rights review must not fetch") }
            val eemDiscovery = NativeProviderCatalogDiscovery(eemFetcher, dispatcher) { NATIVE_FIXED_NOW }
            val eemViewModel =
                nativeViewModel(
                    recipeId = NativeVideoProvider.EASTERN_EUROPEAN_MOVIES.recipeId,
                    targetId = EEM_TITLE_ID,
                    expectedContentId = EEM_TITLE_ID,
                    discovery = eemDiscovery,
                )
            advanceUntilIdle()
            assertThat(eemViewModel.recipe).isNull()
            assertThat(eemViewModel.load.value)
                .isEqualTo(LiveLoad.Failed(LiveFailure.RIGHTS_REVIEW_REQUIRED, isRecipe = true))
            assertThat(eemViewModel.player).isNull()
            assertThat(eemFetcher.requests).isEmpty()

            val context = ApplicationProvider.getApplicationContext<Context>()
            assertThat(context.getString(R.string.live_stream_recipe_login_required, "OK.ru"))
                .isEqualTo("OK.ru needs a sign-in that Flow doesn't support.")
            assertThat(context.getString(R.string.live_stream_recipe_rights_review))
                .isEqualTo("This provider stays metadata-only until its rights are reviewed.")
        }

    @Test
    fun `tap revalidation rejects mismatched or missing catalog ids and maps provider failures`() =
        runTest(dispatcher) {
            val mismatchFetcher = nativeFakeFetcher(UBU_CATALOG_URL to UBU_CATALOG_HTML)
            val mismatch =
                nativeViewModel(
                    recipeId = NativeVideoProvider.UBU.recipeId,
                    targetId = "aalto",
                    expectedContentId = "other",
                    discovery = NativeProviderCatalogDiscovery(mismatchFetcher, dispatcher) { NATIVE_FIXED_NOW },
                )
            advanceUntilIdle()
            assertThat(mismatch.load.value)
                .isEqualTo(LiveLoad.Failed(LiveFailure.INVALID_RESPONSE, isRecipe = true))
            assertThat(mismatch.player).isNull()
            assertThat(mismatchFetcher.requests).hasSize(1)

            val missingFetcher = nativeFakeFetcher(UBU_CATALOG_URL to UBU_CATALOG_HTML)
            val missing =
                nativeViewModel(
                    recipeId = NativeVideoProvider.UBU.recipeId,
                    targetId = "missing",
                    expectedContentId = "missing",
                    discovery = NativeProviderCatalogDiscovery(missingFetcher, dispatcher) { NATIVE_FIXED_NOW },
                )
            advanceUntilIdle()
            assertThat(missing.load.value).isEqualTo(LiveLoad.Failed(LiveFailure.NOT_FOUND, isRecipe = true))
            assertThat(missing.player).isNull()
            assertThat(missingFetcher.requests).hasSize(1)

            val offlineFetcher = NativeFakeFetcher { _, _ -> throw IOException("offline") }
            val offline =
                nativeViewModel(
                    recipeId = NativeVideoProvider.UBU.recipeId,
                    targetId = "aalto",
                    expectedContentId = "aalto",
                    discovery = NativeProviderCatalogDiscovery(offlineFetcher, dispatcher) { NATIVE_FIXED_NOW },
                )
            advanceUntilIdle()
            assertThat(offline.load.value).isEqualTo(LiveLoad.Failed(LiveFailure.NETWORK, isRecipe = true))
            assertThat(offline.player).isNull()
            assertThat(offlineFetcher.requests).hasSize(1)
        }

    private fun parseRoute(route: String): VideoRecipePlaybackRequest? {
        val path = route.substringBefore("?")
        val parts = path.removePrefix("live/recipe/").split("/")
        if (parts.size != 4) return null
        val rawQuery = route.substringAfter("?", missingDelimiterValue = "")
        val expected =
            rawQuery
                .substringAfter("${LiveStreamViewModel.ARG_RECIPE_EXPECTED_CONTENT_ID}=", missingDelimiterValue = "")
                .takeIf(String::isNotEmpty)
                ?.let(Uri::decode)
        return parseVideoRecipePlaybackRequest(parts[0], parts[1], parts[2], parts[3], expected)
    }

    private fun nativeViewModel(
        recipeId: String,
        targetId: String,
        expectedContentId: String,
        discovery: NativeProviderCatalogDiscovery,
        kind: String = "title",
        category: VideoBrowseCategory = VideoBrowseCategory.MOVIES,
    ): LiveStreamViewModel =
        LiveStreamViewModel(
            savedStateHandle =
                SavedStateHandle(
                    mapOf(
                        LiveStreamViewModel.ARG_RECIPE_ID to recipeId,
                        LiveStreamViewModel.ARG_RECIPE_KIND to kind,
                        LiveStreamViewModel.ARG_RECIPE_CATEGORY to category.name,
                        LiveStreamViewModel.ARG_RECIPE_TARGET to targetId,
                        LiveStreamViewModel.ARG_RECIPE_EXPECTED_CONTENT_ID to expectedContentId,
                    ),
                ),
            context = ApplicationProvider.getApplicationContext(),
            sources = mockk<LiveSources>(relaxed = true),
            chatReader = mockk<LiveChatReader>(relaxed = true),
            recipeResolver = VideoRecipeResolver { _, _ -> error("native playback must not use the static resolver") },
            nativeDiscovery = discovery,
        )
}
