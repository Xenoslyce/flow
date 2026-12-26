/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException

class EpisodePlaybackFacadeTest {
    private fun officialHttpResolving(): RecordingHttpClient =
        RecordingHttpClient { url ->
            when {
                url.startsWith("https://www.youtube.com/results?") -> {
                    OnlineHttpResponse(
                        200,
                        searchPage(
                            searchVideoRenderer(
                                "P1nydF443xM",
                                "Magic Xylophone | S1 E1 | Full Episode | Bluey | Disney Jr.",
                                "Disney Jr. ",
                                "7:28",
                            ),
                        ),
                    )
                }

                url == "https://www.youtube.com/watch?v=P1nydF443xM" -> {
                    OnlineHttpResponse(
                        200,
                        watchPage(
                            watchPlayerResponse(
                                videoId = "P1nydF443xM",
                                title = "Magic Xylophone | S1 E1 | Full Episode | Bluey | Disney Jr.",
                                author = "Disney Jr.",
                                channelId = DISNEY_JR_CHANNEL_ID,
                                lengthSeconds = 448,
                            ),
                        ),
                    )
                }

                else -> {
                    error("unexpected $url")
                }
            }
        }

    private fun officialHttpFailing(): RecordingHttpClient =
        RecordingHttpClient { url ->
            if (url.startsWith("https://www.youtube.com/results?")) throw IOException("timeout")
            error("unexpected $url")
        }

    @Test
    fun `a matched provider without an adapter is an implementation gap, reported as such`() =
        runTest {
            val facade = EpisodePlaybackFacade(http = officialHttpFailing(), nativeAdapters = ProviderNativeAdapterRegistry.Empty)
            val alf = catalogSeries("tt0090390", "ALF", 4658, 1 to "A.L.F.")

            val plan =
                facade.planEpisodePlayback(
                    alf,
                    OnlineEpisodeRequest(1, 1),
                    listOf(
                        OnlineProviderMatch(
                            providerId = "kaizoku",
                            providerName = "Kaizoku",
                            host = "kaizoku.site",
                            url = "https://kaizoku.site/show/4658",
                            status = ProviderMatchStatus.CONFIRMED,
                        ),
                    ),
                )

            assertThat(
                plan.providerNative.adapters
                    .single()
                    .implemented,
            ).isFalse()
            assertThat(
                plan.providerNative.adapters
                    .single()
                    .adapterName,
            ).isNull()
            assertThat(plan.unresolvedReason).contains("no implemented adapter")
            assertThat(plan.unresolvedReason).contains("Kaizoku")
        }

    @Test
    fun `without matched providers the provider tier records that and the fallback still runs`() =
        runTest {
            val facade =
                EpisodePlaybackFacade(
                    http = officialHttpResolving(),
                    nativeAdapters = ProviderNativeAdapterRegistry.Empty,
                )
            val bluey = catalogSeries("tt7678620", "Bluey", 82728, 1 to "Magic Xylophone")

            val plan = facade.planEpisodePlayback(bluey, OnlineEpisodeRequest(1, 1))

            assertThat(plan.providerNative.adapters).isEmpty()
            assertThat(plan.playable!!.source).isEqualTo(EpisodePlaybackSourceKind.OFFICIAL_FALLBACK)
            assertThat(plan.unresolvedReason).isNull()
        }

    @Test
    fun `episode playback requires a series title`() =
        runTest {
            val facade = EpisodePlaybackFacade(http = officialHttpFailing())
            val movie = OnlineTitle(imdbId = "tt1375666", kind = OnlineMediaKind.MOVIE, title = "Inception", tmdbId = 27205)

            var thrown: IllegalArgumentException? = null
            try {
                facade.planEpisodePlayback(movie, OnlineEpisodeRequest(1, 1))
            } catch (error: IllegalArgumentException) {
                thrown = error
            }
            assertThat(thrown).isNotNull()
        }
}
