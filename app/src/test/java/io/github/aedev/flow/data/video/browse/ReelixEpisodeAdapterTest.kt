/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * The Reelix episode route adapter against captured watch-page shapes: exact identity from
 * the watch node's own data attributes, the observed silent season-one fallback resolved as
 * missing, embed options filtered to the exact requested episode, and no playable claim
 * while no plain-HTTP media route exists.
 */
class ReelixEpisodeAdapterTest {
    private fun alfTitle() = catalogSeries("tt0090390", "ALF", 4658, 1 to "A.L.F.", 2 to "Strangers in the Night")

    private fun pageFetcher(body: String): RecordingRouteFetcher =
        RecordingRouteFetcher { request ->
            assertThat(request.url).isEqualTo("https://reelix.ac/watch/tv/4658?season=1&episode=2")
            EpisodeRouteResponse(200, "text/html", body.toByteArray())
        }

    private fun pageFetcherFor(
        url: String,
        body: String,
    ): RecordingRouteFetcher =
        RecordingRouteFetcher { request ->
            assertThat(request.url).isEqualTo(url)
            EpisodeRouteResponse(200, "text/html", body.toByteArray())
        }

    @Test
    fun `exact episode page confirms identity and never claims playback`() =
        runTest {
            val fetcher = pageFetcher(ReelixWatchPageFixtures.alfExactS1e2())
            val result = ReelixEpisodeAdapter(fetcher).resolveEpisodePlayback(alfTitle(), OnlineEpisodeRequest(1, 2))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.PROVIDER_REJECTED)
            val rejected = result as ProviderNativeResolution.Rejected
            assertThat(rejected.detail).contains("identity confirmed with 6 exact-episode embed options")
            assertThat(rejected.detail).contains("no playback claim")
            assertThat(fetcher.requests).hasSize(1)
            assertThat(fetcher.requests.single().referer).isNull()
        }

    @Test
    fun `silent season one fallback page resolves missing instead of confirming`() =
        runTest {
            val fetcher =
                pageFetcherFor("https://reelix.ac/watch/tv/4658?season=99&episode=99", ReelixWatchPageFixtures.silentFallbackS1e1())
            val result = ReelixEpisodeAdapter(fetcher).resolveEpisodePlayback(alfTitle(), OnlineEpisodeRequest(99, 99))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.MISSING_EPISODE)
            val missing = result as ProviderNativeResolution.Missing
            assertThat(missing.detail).contains("provider answered S1E1 for the requested S99E99")
        }

    @Test
    fun `page for a different title resolves missing`() =
        runTest {
            val fetcher = pageFetcher(ReelixWatchPageFixtures.wrongTitle())
            val result = ReelixEpisodeAdapter(fetcher).resolveEpisodePlayback(alfTitle(), OnlineEpisodeRequest(1, 2))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.MISSING_EPISODE)
            assertThat((result as ProviderNativeResolution.Missing).detail).contains("identifies title 67242")
        }

    @Test
    fun `episode title with a conflicting marker is rejected`() =
        runTest {
            val fetcher = pageFetcher(ReelixWatchPageFixtures.conflictingMarkerTitle())
            val result = ReelixEpisodeAdapter(fetcher).resolveEpisodePlayback(alfTitle(), OnlineEpisodeRequest(1, 2))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.PROVIDER_REJECTED)
            assertThat((result as ProviderNativeResolution.Rejected).detail).contains("names a different episode")
        }

    @Test
    fun `episode title with neither catalog name nor marker is rejected`() =
        runTest {
            val fetcher = pageFetcher(ReelixWatchPageFixtures.unrelatedTitle())
            val result = ReelixEpisodeAdapter(fetcher).resolveEpisodePlayback(alfTitle(), OnlineEpisodeRequest(1, 2))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.PROVIDER_REJECTED)
            assertThat((result as ProviderNativeResolution.Rejected).detail).contains("neither the catalog episode name nor its marker")
        }

    @Test
    fun `catalog episode name confirms identity across entity encoding`() =
        runTest {
            // The watch node title "A.L.F." matches the catalog name for S1E1; entity decoding
            // must not leak markup text into the identity comparison.
            val fetcher =
                pageFetcherFor("https://reelix.ac/watch/tv/4658?season=1&episode=1", ReelixWatchPageFixtures.silentFallbackS1e1())
            val result = ReelixEpisodeAdapter(fetcher).resolveEpisodePlayback(alfTitle(), OnlineEpisodeRequest(1, 1))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.PROVIDER_REJECTED)
            assertThat(
                (result as ProviderNativeResolution.Rejected).detail,
            ).contains("identity confirmed with 6 exact-episode embed options")
        }

    @Test
    fun `embed options addressing a different episode are not confirmed as exact`() =
        runTest {
            val fetcher = pageFetcher(ReelixWatchPageFixtures.exactNodeWithStaleEmbeds())
            val result = ReelixEpisodeAdapter(fetcher).resolveEpisodePlayback(alfTitle(), OnlineEpisodeRequest(1, 2))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.PLAYBACK_FAILED)
            assertThat((result as ProviderNativeResolution.Failed).detail).contains("embed options address a different episode")
        }

    @Test
    fun `page without embed options fails explicitly`() =
        runTest {
            val fetcher =
                pageFetcher(
                    """<html><body><div class="watch" data-type="tv" data-id="4658" data-season="1" data-episode="2" data-episode-title="Strangers in the Night"></div></body></html>""",
                )
            val result = ReelixEpisodeAdapter(fetcher).resolveEpisodePlayback(alfTitle(), OnlineEpisodeRequest(1, 2))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.PLAYBACK_FAILED)
            assertThat((result as ProviderNativeResolution.Failed).detail).contains("no embed server options")
        }

    @Test
    fun `unreadable watch node fails closed`() =
        runTest {
            val fetcher = pageFetcher(ReelixWatchPageFixtures.noWatchNode())
            val result = ReelixEpisodeAdapter(fetcher).resolveEpisodePlayback(alfTitle(), OnlineEpisodeRequest(1, 2))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.PLAYBACK_FAILED)
            assertThat((result as ProviderNativeResolution.Failed).detail).contains("watch node not found")
        }

    @Test
    fun `non-episode watch page resolves missing`() =
        runTest {
            val fetcher = pageFetcher(ReelixWatchPageFixtures.moviePage())
            val result = ReelixEpisodeAdapter(fetcher).resolveEpisodePlayback(alfTitle(), OnlineEpisodeRequest(1, 2))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.MISSING_EPISODE)
            assertThat((result as ProviderNativeResolution.Missing).detail).contains("non-episode page")
        }

    @Test
    fun `route 404 answers missing with the requested position`() =
        runTest {
            val fetcher =
                RecordingRouteFetcher { throw EpisodeRouteNotFoundException() }
            val result = ReelixEpisodeAdapter(fetcher).resolveEpisodePlayback(alfTitle(), OnlineEpisodeRequest(1, 2))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.MISSING_EPISODE)
            assertThat((result as ProviderNativeResolution.Missing).detail).contains("answered 404 for S1 E2")
        }

    @Test
    fun `route refusal and blocks report failed lookups`() =
        runTest {
            val refused =
                RecordingRouteFetcher { throw EpisodeRouteRefusedException() }
            val refusedResult = ReelixEpisodeAdapter(refused).resolveEpisodePlayback(alfTitle(), OnlineEpisodeRequest(1, 2))
            assertThat(refusedResult.outcome).isEqualTo(ProviderAdapterOutcome.PLAYBACK_FAILED)
            assertThat((refusedResult as ProviderNativeResolution.Failed).detail).contains("refused the documented page contract")

            val blocked =
                RecordingRouteFetcher { throw EpisodeRouteBlockedException() }
            val blockedResult = ReelixEpisodeAdapter(blocked).resolveEpisodePlayback(alfTitle(), OnlineEpisodeRequest(1, 2))
            assertThat(blockedResult.outcome).isEqualTo(ProviderAdapterOutcome.PLAYBACK_FAILED)
            assertThat((blockedResult as ProviderNativeResolution.Failed).detail).contains("route returned an HTTP")
        }

    @Test
    fun `request without a tmdb id fails before any fetch`() =
        runTest {
            val fetcher = RecordingRouteFetcher { error("no request expected") }
            val title =
                OnlineTitle(
                    imdbId = "tt0090390",
                    kind = OnlineMediaKind.SERIES,
                    title = "ALF",
                    tmdbId = null,
                    episodes = listOf(OnlineEpisode(season = 1, episode = 2, title = "Strangers in the Night")),
                )
            val result = ReelixEpisodeAdapter(fetcher).resolveEpisodePlayback(title, OnlineEpisodeRequest(1, 2))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.PLAYBACK_FAILED)
            assertThat((result as ProviderNativeResolution.Failed).detail).contains("no TMDB id")
            assertThat(fetcher.requests).isEmpty()
        }
}
