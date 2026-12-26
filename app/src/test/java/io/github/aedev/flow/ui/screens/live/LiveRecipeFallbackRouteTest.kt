/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.video.browse.AnantPlayRecipeCatalog
import io.github.aedev.flow.data.video.browse.NativeVideoProvider
import io.github.aedev.flow.data.video.browse.VerifiedPlaybackPlan
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveRecipeFallbackRouteTest {
    private fun nativeRequest(
        provider: NativeVideoProvider,
        stableId: String,
        category: VideoBrowseCategory = VideoBrowseCategory.MOVIES,
        expected: String = stableId,
    ): VideoRecipePlaybackRequest =
        VideoRecipePlaybackRequest(
            recipeId = provider.recipeId,
            input = VideoRecipeInput.Title(category = category, titleId = stableId),
            expectedContentId = expected,
        )

    private fun encodedEntry(
        recipeId: String,
        kind: String,
        category: String,
        targetId: String,
        expected: String,
    ): String =
        listOf(recipeId, kind, category, targetId, expected)
            .joinToString(",") { Uri.encode(it) }

    private fun queryValue(route: String): String? =
        Uri.parse("https://flow.test/$route").getQueryParameter(LiveStreamViewModel.ARG_RECIPE_FALLBACKS)

    @Test
    fun `legacy recipe routes keep their exact strings without fallbacks`() {
        val versus =
            VideoRecipePlaybackRequest(
                recipeId = AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "david"),
            )
        val retro =
            VideoRecipePlaybackRequest(
                recipeId = AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE,
                input = VideoRecipeInput.Live(VideoBrowseCategory.LIVE_TV, "retrostrange-tv"),
            )

        assertThat(liveRecipeRoute(versus)).isEqualTo("live/recipe/3e9f606713ef/title/MOVIES/david")
        assertThat(liveRecipeRoute(VerifiedPlaybackPlan(listOf(versus))))
            .isEqualTo("live/recipe/3e9f606713ef/title/MOVIES/david")
        assertThat(liveRecipeRoute(retro))
            .isEqualTo("live/recipe/831624d77be4/live/LIVE_TV/retrostrange-tv")
        assertThat(liveRecipeRoute(versus, emptyList())).isEqualTo(liveRecipeRoute(versus))
    }

    @Test
    fun `native title route round trips verified fallbacks in order`() {
        val primary = nativeRequest(NativeVideoProvider.UBU, "aalto")
        val dvids = nativeRequest(NativeVideoProvider.DVIDS, "12345")
        val nfaj = nativeRequest(NativeVideoProvider.NFAJ, "01")
        val route = liveRecipeRoute(VerifiedPlaybackPlan(listOf(primary, dvids, nfaj)))!!

        assertThat(route.substringBefore('?'))
            .isEqualTo("live/recipe/e0f55a231399/title/MOVIES/aalto")
        val raw = queryValue(route)
        assertThat(raw).isNotNull()
        assertThat(parseLiveRecipeFallbacks(raw, primary)).isEqualTo(listOf(dvids, nfaj))
    }

    @Test
    fun `encoded route preserves field separators inside safe native ids`() {
        val primary = nativeRequest(NativeVideoProvider.UBU, "aalto")
        val colon = nativeRequest(NativeVideoProvider.DVIDS, "abc:123", expected = "abc:123")
        val route = liveRecipeRoute(primary, listOf(colon))!!

        assertThat(parseLiveRecipeFallbacks(queryValue(route), primary)).isEqualTo(listOf(colon))
    }

    @Test
    fun `encoding refuses duplicates primary repetition rights review and invalid targets`() {
        val primary = nativeRequest(NativeVideoProvider.UBU, "aalto")
        val dvids = nativeRequest(NativeVideoProvider.DVIDS, "12345")
        val nfaj = nativeRequest(NativeVideoProvider.NFAJ, "01")
        val cinemata = nativeRequest(NativeVideoProvider.CINEMATA, "island-voices")
        val arte = nativeRequest(NativeVideoProvider.ARTE, "machocracy")
        val eem = nativeRequest(NativeVideoProvider.EASTERN_EUROPEAN_MOVIES, "eem-film")
        val versus =
            VideoRecipePlaybackRequest(
                recipeId = AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "david"),
            )

        assertThat(encodeLiveRecipeFallbacks(primary, listOf(dvids, nfaj, cinemata))).isNotNull()
        assertThat(encodeLiveRecipeFallbacks(primary, listOf(dvids, nfaj, cinemata, arte))).isNull()
        assertThat(encodeLiveRecipeFallbacks(primary, listOf(dvids, dvids))).isNull()
        assertThat(encodeLiveRecipeFallbacks(primary, listOf(primary))).isNull()
        assertThat(encodeLiveRecipeFallbacks(primary, listOf(eem))).isNull()
        assertThat(
            encodeLiveRecipeFallbacks(
                primary,
                listOf(nativeRequest(NativeVideoProvider.DVIDS, "12345", VideoBrowseCategory.TV_SERIES)),
            ),
        ).isNull()
        assertThat(
            encodeLiveRecipeFallbacks(
                primary,
                listOf(
                    VideoRecipePlaybackRequest(
                        recipeId = AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE,
                        input = VideoRecipeInput.Live(VideoBrowseCategory.LIVE_TV, "retrostrange-tv"),
                    ),
                ),
            ),
        ).isNull()
        assertThat(
            encodeLiveRecipeFallbacks(
                primary,
                listOf(nativeRequest(NativeVideoProvider.DVIDS, "12345", expected = "../12345")),
            ),
        ).isNull()
        assertThat(encodeLiveRecipeFallbacks(versus, listOf(dvids))).isNull()
    }

    @Test
    fun `parsing refuses malformed duplicate primary and disallowed fallback entries`() {
        val primary = nativeRequest(NativeVideoProvider.UBU, "aalto")
        val validDvids = encodedEntry("fb354ce4e77d", "title", "MOVIES", "12345", "12345")
        val validNfaj = encodedEntry("7a7f3aefc7c1", "title", "MOVIES", "01", "01")
        val validCinemata = encodedEntry("d134ede5d7fe", "title", "MOVIES", "island-voices", "island-voices")
        val validArte = encodedEntry("56d6d8e88a8b", "title", "MOVIES", "machocracy", "machocracy")

        assertThat(parseLiveRecipeFallbacks(null, primary)).isEmpty()
        assertThat(parseLiveRecipeFallbacks("", primary)).isNull()
        assertThat(parseLiveRecipeFallbacks(validDvids, primary)).hasSize(1)
        assertThat(parseLiveRecipeFallbacks(listOf(validDvids, validNfaj, validCinemata, validArte).joinToString(";"), primary))
            .isNull()
        assertThat(parseLiveRecipeFallbacks("fb354ce4e77d,title,MOVIES,12345", primary)).isNull()
        assertThat(parseLiveRecipeFallbacks(encodedEntry("fb354ce4e77d", "episode", "MOVIES", "12345", "12345"), primary))
            .isNull()
        assertThat(parseLiveRecipeFallbacks(encodedEntry("fb354ce4e77d", "title", "BAD", "12345", "12345"), primary))
            .isNull()
        assertThat(parseLiveRecipeFallbacks(encodedEntry("fb354ce4e77d", "title", "MOVIES", "", "12345"), primary))
            .isNull()
        assertThat(parseLiveRecipeFallbacks(listOf(validDvids, validDvids).joinToString(";"), primary)).isNull()
        assertThat(parseLiveRecipeFallbacks(encodedEntry("e0f55a231399", "title", "MOVIES", "aalto", "aalto"), primary))
            .isNull()
        assertThat(parseLiveRecipeFallbacks(encodedEntry("37453dd9e1d0", "title", "MOVIES", "eem-film", "eem-film"), primary))
            .isNull()
        assertThat(parseLiveRecipeFallbacks(encodedEntry("fb354ce4e77d", "title", "TV_SERIES", "12345", "12345"), primary))
            .isNull()
        assertThat(parseLiveRecipeFallbacks(encodedEntry("fb354ce4e77d", "title", "MOVIES", "12345", "../12345"), primary))
            .isNull()
    }

    private fun routeState(vararg entries: Pair<String, Any?>): LiveRecipeRouteState =
        LiveRecipeRouteState(
            savedStateHandle = SavedStateHandle(mapOf(*entries)),
            nativeDiscovery = null,
            catalogDiscovery = null,
        )

    @Test
    fun `recipe route state reads verified fallbacks and rejects malformed ones`() {
        val primary = nativeRequest(NativeVideoProvider.UBU, "aalto")
        val fallback = nativeRequest(NativeVideoProvider.DVIDS, "12345")
        val route = liveRecipeRoute(primary, listOf(fallback))!!
        val raw = queryValue(route)
        val loaded =
            routeState(
                LiveStreamViewModel.ARG_RECIPE_ID to primary.recipeId,
                LiveStreamViewModel.ARG_RECIPE_KIND to "title",
                LiveStreamViewModel.ARG_RECIPE_CATEGORY to "MOVIES",
                LiveStreamViewModel.ARG_RECIPE_TARGET to "aalto",
                LiveStreamViewModel.ARG_RECIPE_EXPECTED_CONTENT_ID to "aalto",
                LiveStreamViewModel.ARG_RECIPE_FALLBACKS to raw,
            )
        assertThat(loaded.request).isEqualTo(primary)
        assertThat(loaded.fallbackRequests).isEqualTo(listOf(fallback))

        val legacy =
            routeState(
                LiveStreamViewModel.ARG_RECIPE_ID to primary.recipeId,
                LiveStreamViewModel.ARG_RECIPE_KIND to "title",
                LiveStreamViewModel.ARG_RECIPE_CATEGORY to "MOVIES",
                LiveStreamViewModel.ARG_RECIPE_TARGET to "aalto",
                LiveStreamViewModel.ARG_RECIPE_EXPECTED_CONTENT_ID to "aalto",
            )
        assertThat(legacy.request).isEqualTo(primary)
        assertThat(legacy.fallbackRequests).isEmpty()

        val malformed =
            routeState(
                LiveStreamViewModel.ARG_RECIPE_ID to primary.recipeId,
                LiveStreamViewModel.ARG_RECIPE_KIND to "title",
                LiveStreamViewModel.ARG_RECIPE_CATEGORY to "MOVIES",
                LiveStreamViewModel.ARG_RECIPE_TARGET to "aalto",
                LiveStreamViewModel.ARG_RECIPE_EXPECTED_CONTENT_ID to "aalto",
                LiveStreamViewModel.ARG_RECIPE_FALLBACKS to "broken",
            )
        assertThat(malformed.request).isNull()
        assertThat(malformed.fallbackRequests).isEmpty()
        assertThat(malformed.isRecipeMode).isTrue()
    }
}
