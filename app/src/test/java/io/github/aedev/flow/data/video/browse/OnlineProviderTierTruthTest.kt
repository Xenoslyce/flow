/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class OnlineProviderTierTruthTest {
    @Test
    fun `an unimplemented matched tier provider keeps its missing adapter and page gaps`() {
        val title = OnlineTitle("tt7678620", OnlineMediaKind.SERIES, "Bluey", tmdbId = 82728)
        val episode = OnlineEpisodeRequest(season = 1, episode = 2)
        val providerResult =
            OnlineProviderDiscoveryResult(
                title = title,
                providers =
                    listOf(
                        OnlineProviderMatch(
                            providerId = "arrowtv",
                            providerName = "ArrowTV",
                            host = "arrowtv.net",
                            url = "https://arrowtv.net/tv/82728",
                            status = ProviderMatchStatus.CONFIRMED,
                            episode =
                                OnlineEpisodeMatch(
                                    request = episode,
                                    url = "https://arrowtv.net/watch/tv/82728?season=1&episode=2",
                                    status = EpisodeMatchStatus.UNVERIFIED_TEMPLATE,
                                ),
                        ),
                        OnlineProviderMatch(
                            providerId = "7movies",
                            providerName = "7Movies",
                            host = "7movies.mn",
                            url = "https://7movies.mn/tv/82728",
                            status = ProviderMatchStatus.CONFIRMED,
                            episode =
                                OnlineEpisodeMatch(
                                    request = episode,
                                    url = "https://7movies.mn/tv/82728/watch?season=1&episode=2",
                                    status = EpisodeMatchStatus.UNVERIFIED_TEMPLATE,
                                ),
                        ),
                    ),
            )
        val tier =
            ProviderNativeTierResult(
                listOf(
                    ProviderNativeAdapterState(
                        providerId = "arrowtv",
                        providerName = "ArrowTV",
                        adapterName = "ArrowTvEpisodeAdapter",
                        resolution = ProviderNativeResolution.Missing("provider answered 404"),
                    ),
                    ProviderNativeAdapterState(
                        providerId = "7movies",
                        providerName = "7Movies",
                        adapterName = null,
                        resolution = null,
                    ),
                ),
            )

        assertThat(tier.implementedProviderIds()).containsExactly("arrowtv")
        val gaps =
            onlineProviderCapabilityGaps(
                title = title,
                episode = episode,
                result = providerResult,
                adaptedProviderIds = setOf("arrowtv"),
                tierProviderIds = tier.implementedProviderIds(),
            )

        assertThat(gaps.map { it.providerId to it.reason })
            .containsExactly(
                "7movies" to OnlinePlaybackGapReason.NO_NATIVE_PLAYBACK_ADAPTER,
                "7movies" to OnlinePlaybackGapReason.EPISODE_NOT_CONFIRMED,
            ).inOrder()
    }
}
