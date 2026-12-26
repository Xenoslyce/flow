/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.junit.Test

/**
 * The Reelix episode route's strict contract: only the provider's own HTTPS watch pages may be
 * fetched, no media URL passes the route's empty playback allowlist, and the route adapter is
 * registered only when a caller supplies its transport.
 */
class ReelixEpisodeRoutePolicyTest {
    private val policy = EpisodeRoutePolicy.Reelix

    @Test
    fun `exact watch page url is allowed`() {
        assertThat(
            policy.allowsPageUrl(
                checkNotNull("https://reelix.ac/watch/tv/4658?season=1&episode=2".toHttpUrlOrNull()),
            ),
        ).isTrue()
    }

    @Test
    fun `other schemes hosts and paths are refused`() {
        assertThat(
            policy.allowsPageUrl(checkNotNull("http://reelix.ac/watch/tv/4658?season=1&episode=2".toHttpUrlOrNull())),
        ).isFalse()
        assertThat(
            policy.allowsPageUrl(checkNotNull("https://evil.example/watch/tv/4658?season=1&episode=2".toHttpUrlOrNull())),
        ).isFalse()
        assertThat(
            policy.allowsPageUrl(checkNotNull("https://reelix.ac/tv/4658".toHttpUrlOrNull())),
        ).isFalse()
        assertThat(
            policy.allowsPageUrl(checkNotNull("https://reelix.ac/watch/movie/4658".toHttpUrlOrNull())),
        ).isFalse()
    }

    @Test
    fun `no media url passes the route while its playback allowlist is empty`() {
        assertThat(
            policy.allowsMediaUrl(checkNotNull("https://vidrock.net/tv/4658/1/2/index.m3u8".toHttpUrlOrNull())),
        ).isFalse()
        assertThat(
            policy.allowsMediaUrl("https://media.punkflix.net/s/fixture/index.m3u8"),
        ).isFalse()
    }

    @Test
    fun `route url check covers page and media sides alike`() {
        assertThat(
            policy.allowsRouteUrl(checkNotNull("https://reelix.ac/watch/tv/4658?season=1&episode=2".toHttpUrlOrNull())),
        ).isTrue()
        assertThat(
            policy.allowsRouteUrl(checkNotNull("https://vidlink.pro/tv/4658/1/2".toHttpUrlOrNull())),
        ).isFalse()
    }

    @Test
    fun `transport refuses every url outside the route before any request`() =
        runTest {
            val fetcher = OkHttpReelixRouteFetcher()
            try {
                fetcher.fetch(EpisodeRouteRequest(url = "https://vidrock.net/tv/4658/1/2"))
                org.junit.Assert.fail("expected EpisodeRouteInvalidException")
            } catch (expected: EpisodeRouteInvalidException) {
                assertThat(expected).isNotNull()
            }
        }

    @Test
    fun `default registry without a reelix transport stays arrowtv-only`() {
        val registry = ProviderNativeAdapterRegistry.default(RecordingRouteFetcher { error("unused") })

        assertThat(registry.adapterFor(ProviderNativeAdapterRegistry.PROVIDER_REELIX)).isNull()
        assertThat(registry.adapterNameFor(ProviderNativeAdapterRegistry.PROVIDER_REELIX)).isNull()
        assertThat(registry.adapterFor(ProviderNativeAdapterRegistry.PROVIDER_ARROWTV)).isNotNull()
    }

    @Test
    fun `automatic episode selection registry never registers the reelix adapter`() {
        val registry = ProviderNativeAdapterRegistry.forEpisodeSelection(RecordingRouteFetcher { error("unused") })

        assertThat(registry.adapterFor(ProviderNativeAdapterRegistry.PROVIDER_REELIX)).isNull()
        assertThat(registry.adapterNameFor(ProviderNativeAdapterRegistry.PROVIDER_REELIX)).isNull()
        assertThat(registry.adaptedProviderIds).containsExactly(ProviderNativeAdapterRegistry.PROVIDER_ARROWTV)
    }

    @Test
    fun `default registry with a reelix transport registers the reelix adapter`() {
        val registry =
            ProviderNativeAdapterRegistry.default(
                RecordingRouteFetcher { error("unused") },
                RecordingRouteFetcher { error("unused") },
            )

        assertThat(registry.adapterFor(ProviderNativeAdapterRegistry.PROVIDER_REELIX)).isNotNull()
        assertThat(registry.adapterNameFor(ProviderNativeAdapterRegistry.PROVIDER_REELIX)).isEqualTo("ReelixEpisodeAdapter")
        assertThat(registry.adaptedProviderIds).containsExactly(
            ProviderNativeAdapterRegistry.PROVIDER_ARROWTV,
            ProviderNativeAdapterRegistry.PROVIDER_REELIX,
        )
    }

    @Test
    fun `watch page parser reads captured shapes and decodes entities`() {
        val page = checkNotNull(ReelixWatchPage.parse(ReelixWatchPageFixtures.alfExactS1e2()))

        assertThat(page.tvPage).isTrue()
        assertThat(page.titleId).isEqualTo("4658")
        assertThat(page.season).isEqualTo(1)
        assertThat(page.episode).isEqualTo(2)
        assertThat(page.episodeTitle).isEqualTo("Strangers in the Night")
        assertThat(page.embedOptions).hasSize(6)
        assertThat(page.embedOptions.map { it.serverId }).containsAtLeast("vidrock", "vidlink", "superembed")
        val multiembed = page.embedOptions.first { it.serverId == "superembed" }
        assertThat(multiembed.url).isEqualTo("https://multiembed.mov/?video_id=4658&tmdb=1&s=1&e=2")
        assertThat(multiembed.addresses(4658, 1, 2)).isTrue()
        // Recommendation-card noise must not attach to the watch node.
        assertThat(page.titleId).isNotEqualTo("17463")
    }

    @Test
    fun `embed option address check rejects uncheckable and foreign addresses`() {
        val pathOption = ReelixEmbedOption(serverId = "vidrock", url = "https://vidrock.net/tv/4658/1/2")
        val stalePathOption = ReelixEmbedOption(serverId = "vidrock", url = "https://vidrock.net/tv/4658/1/1")
        val staleQueryOption =
            ReelixEmbedOption(serverId = "superembed", url = "https://multiembed.mov/?video_id=4658&tmdb=1&s=1&e=1")
        val uncheckable = ReelixEmbedOption(serverId = "zxc", url = "https://zxc.example/player")

        assertThat(pathOption.addresses(4658, 1, 2)).isTrue()
        assertThat(stalePathOption.addresses(4658, 1, 2)).isFalse()
        assertThat(staleQueryOption.addresses(4658, 1, 2)).isFalse()
        assertThat(uncheckable.addresses(4658, 1, 2)).isFalse()
    }

    @Test
    fun `parser fails closed on unreadable markup`() {
        assertThat(ReelixWatchPage.parse("")).isNull()
        assertThat(ReelixWatchPage.parse("<html><body>no attributes</body></html>")).isNull()
    }
}
