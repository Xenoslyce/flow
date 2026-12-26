/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class OnlinePlaybackFallbackTest {
    private fun request(
        provider: NativeVideoProvider,
        stableId: String,
        category: VideoBrowseCategory = VideoBrowseCategory.MOVIES,
    ): VideoRecipePlaybackRequest =
        VideoRecipePlaybackRequest(
            recipeId = provider.recipeId,
            input = VideoRecipeInput.Title(category = category, titleId = stableId),
            expectedContentId = stableId,
        )

    private fun candidate(
        provider: NativeVideoProvider,
        stableId: String,
        category: VideoBrowseCategory = VideoBrowseCategory.MOVIES,
    ): OnlinePlaybackCandidate =
        OnlinePlaybackCandidate(
            provider = provider,
            record =
                ProviderCatalogRecord(
                    recipeId = provider.recipeId,
                    stableId = stableId,
                    providerContentId = stableId,
                    kind = ProviderMediaKind.FILM,
                    title = "Shared Film",
                    channelName = provider.displayName,
                    durationSeconds = 600,
                    availability = VideoEntryAvailability.PLAYABLE,
                    format = VideoEntryFormat.OFFICIAL_FILM,
                ),
            request = request(provider, stableId, category),
            category = category,
        )

    @Test
    fun `candidate primary owns fallback only when it is the first candidate`() {
        val first = candidate(NativeVideoProvider.UBU, "aalto")
        val second = candidate(NativeVideoProvider.DVIDS, "12345")
        val third = candidate(NativeVideoProvider.NFAJ, "01")
        val playback = OnlinePlaybackAssessment(candidates = listOf(first, second, third))

        assertThat(verifiedPlaybackRequestOrder(first.request, playback))
            .isEqualTo(listOf(first.request, second.request, third.request))
        assertThat(verifiedPlaybackRequestOrder(second.request, playback)).isEqualTo(listOf(second.request))
        assertThat(verifiedPlaybackRequestOrder(third.request, playback)).isEqualTo(listOf(third.request))

        val unknown = request(NativeVideoProvider.CINEMATA, "island-voices")
        assertThat(verifiedPlaybackRequestOrder(unknown, playback)).isEqualTo(listOf(unknown))
        assertThat(verifiedPlaybackRequestOrder(first.request, null)).isEqualTo(listOf(first.request))
    }

    @Test
    fun `fallback order is distinct and bounded to the attempt limit`() {
        val primary = candidate(NativeVideoProvider.UBU, "one")
        val duplicate = candidate(NativeVideoProvider.UBU, "one")
        val candidates =
            listOf(
                primary,
                duplicate,
                candidate(NativeVideoProvider.DVIDS, "two"),
                candidate(NativeVideoProvider.NFAJ, "three"),
                candidate(NativeVideoProvider.CINEMATA, "four"),
                candidate(NativeVideoProvider.ARTE, "five"),
            )
        val playback = OnlinePlaybackAssessment(candidates = candidates)

        val ordered = verifiedPlaybackRequestOrder(primary.request, playback)
        assertThat(ordered).hasSize(MAX_VERIFIED_PLAYBACK_ATTEMPTS)
        assertThat(ordered).containsNoDuplicates()
        assertThat(ordered.first()).isEqualTo(primary.request)
        assertThat(ordered.last().recipeId).isEqualTo(NativeVideoProvider.CINEMATA.recipeId)
        assertThat(ordered.map { it.recipeId })
            .doesNotContain(NativeVideoProvider.ARTE.recipeId)
    }

    @Test
    fun `verified playback plan exposes its primary and fallbacks`() {
        val primary = request(NativeVideoProvider.UBU, "aalto")
        val fallback = request(NativeVideoProvider.DVIDS, "12345")
        val plan = VerifiedPlaybackPlan(listOf(primary, fallback))

        assertThat(plan.primary).isEqualTo(primary)
        assertThat(plan.fallbacks).isEqualTo(listOf(fallback))
    }
}
