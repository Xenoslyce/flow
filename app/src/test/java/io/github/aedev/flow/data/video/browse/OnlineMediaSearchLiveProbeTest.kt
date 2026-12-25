/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Runs the real online title search and provider discovery against live public endpoints. Skipped
 * unless `FLOW_LIVE_PROBE=1` is set, so CI and ordinary test runs never touch the network.
 */
class OnlineMediaSearchLiveProbeTest {
    @Test
    fun `live search and provider discovery work for ordinary movie show and nonsense`() {
        assumeTrue("set FLOW_LIVE_PROBE=1 to run", System.getenv("FLOW_LIVE_PROBE") == "1")
        val search = OnlineMediaSearch.fromOkHttp(OkHttpClient())

        runBlocking {
            val movieSearch = search.searchTitles("The Matrix", setOf(OnlineMediaKind.MOVIE))
            val movie = movieSearch.titles.firstOrNull { it.title == "The Matrix" && it.year == 1999 }
            println(
                "movie search: titles=${movieSearch.titles.size} failures=${movieSearch.failures.size} top=${movieSearch.titles.take(3)}",
            )
            assertThat(movieSearch.failures).isEmpty()
            assertThat(movie).isNotNull()

            val showSearch = search.searchTitles("Severance", setOf(OnlineMediaKind.SERIES))
            val show = showSearch.titles.firstOrNull { it.title == "Severance" && it.year == 2022 }
            println("show search: titles=${showSearch.titles.size} failures=${showSearch.failures.size} top=${showSearch.titles.take(3)}")
            assertThat(showSearch.failures).isEmpty()
            assertThat(show).isNotNull()

            val nonsense = search.searchTitles("zzzzqqqxxyy12345")
            println("nonsense search: ${nonsense.titles.size} titles, ${nonsense.failures.size} failures")
            assertThat(nonsense.titles).isEmpty()

            val movieDiscovery = search.discoverProviders(movie!!)
            println(
                "movie discovery: tmdb=${movieDiscovery.title.tmdbId} " +
                    movieDiscovery.providers.joinToString(", ") {
                        "${it.providerId}=${it.status}${it.httpStatus?.let { code -> "($code)" }.orEmpty()}"
                    },
            )
            assertThat(movieDiscovery.title.tmdbId != null).isTrue()
            assertThat(movieDiscovery.confirmedProviders).isNotEmpty()
            assertThat(movieDiscovery.providers.all { it.playback == OnlinePlaybackState.NOT_RESOLVED }).isTrue()

            val episode = OnlineEpisodeRequest(season = 1, episode = 1)
            val showDiscovery = search.discoverProviders(show!!, episode)
            println(
                "show discovery: tmdb=${showDiscovery.title.tmdbId} " +
                    showDiscovery.providers.joinToString(", ") {
                        "${it.providerId}=${it.status}/${it.episode?.status}"
                    },
            )
            assertThat(showDiscovery.title.tmdbId != null).isTrue()
            assertThat(showDiscovery.confirmedProviders).isNotEmpty()
            assertThat(showDiscovery.providers.mapNotNull { it.episode?.status }).contains(EpisodeMatchStatus.CONFIRMED)
            assertThat(showDiscovery.providers.all { it.playback == OnlinePlaybackState.NOT_RESOLVED }).isTrue()
        }
    }
}
