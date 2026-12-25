/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test

class ArrowTvEpisodeAdapterTest {
    private fun alfTitle() = catalogSeries("tt0090390", "ALF", 4658, 1 to "A.L.F.", 2 to "Strangers in the Night")

    private fun blueyTitle() = catalogSeries("tt7678620", "Bluey", 82728, 1 to "Magic Xylophone", 2 to "Hospital", 3 to "Keepy Uppy")

    private fun routeFixtureFetcher(
        grantTmdb: Int,
        grantTitle: String,
        grantDurationMs: Int,
        childSegments: Int,
    ): RecordingRouteFetcher =
        RecordingRouteFetcher { request ->
            val path = request.url.substringBefore('?')
            when {
                path == "https://punkflix.net/tv/$grantTmdb/1/1.json" -> {
                    EpisodeRouteResponse(200, "application/json;charset=utf-8", routeGrantJson(grantTitle, grantDurationMs).toByteArray())
                }

                path.endsWith("/index.m3u8") -> {
                    EpisodeRouteResponse(200, "application/vnd.apple.mpegurl", routeMasterPlaylist().toByteArray())
                }

                path.endsWith(".m3u8") -> {
                    EpisodeRouteResponse(
                        200,
                        "application/json",
                        routeChildPlaylist(childSegments, grantDurationMs / 1000.0 / childSegments).toByteArray(),
                    )
                }

                request.rangeBytes != null -> {
                    EpisodeRouteResponse(206, "image/jpeg", SEGMENT_PROBE_BYTES)
                }

                else -> {
                    error("unexpected " + request.url)
                }
            }
        }

    @Test
    fun `resolves the episode grant by its own marker`() =
        runTest {
            val fetcher = routeFixtureFetcher(grantTmdb = 4658, grantTitle = "S01E01", grantDurationMs = 1452_000, childSegments = 178)
            val result = ArrowTvEpisodeAdapter(fetcher).resolveEpisodePlayback(alfTitle(), OnlineEpisodeRequest(1, 1))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.RESOLVED)
            val resolved = (result as ProviderNativeResolution.Resolved).episode
            assertThat(resolved.providerId).isEqualTo("arrowtv")
            assertThat(resolved.episodeTitle).isEqualTo("S01E01")
            assertThat(resolved.durationSeconds).isEqualTo(1452)
            assertThat(resolved.playbackUrl).startsWith("https://media.punkflix.net/s/")
            assertThat(resolved.identityEvidence).contains("episode marker")
            assertThat(resolved.expiresInSec).isEqualTo(14400)
            assertThat(fetcher.requests.map { it.referer }.distinct()).containsExactly("https://player.cinezo.live/")
            assertThat(fetcher.requests).hasSize(4)
        }

    @Test
    fun `resolves the episode grant by the catalog episode name`() =
        runTest {
            val fetcher =
                routeFixtureFetcher(grantTmdb = 82728, grantTitle = "The Magic Xylophone", grantDurationMs = 438_000, childSegments = 44)
            val result = ArrowTvEpisodeAdapter(fetcher).resolveEpisodePlayback(blueyTitle(), OnlineEpisodeRequest(1, 1))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.RESOLVED)
            val resolved = (result as ProviderNativeResolution.Resolved).episode
            assertThat(resolved.episodeTitle).isEqualTo("The Magic Xylophone")
            assertThat(resolved.identityEvidence).contains("matches catalog episode name")
            assertThat(resolved.identityEvidence).contains("44 segments")
        }

    @Test
    fun `a missing episode answers missing and never substitutes a neighbor`() =
        runTest {
            val fetcher =
                RecordingRouteFetcher { request ->
                    if (request.url.substringBefore('?') == "https://punkflix.net/tv/4658/1/99.json") throw EpisodeRouteNotFoundException()
                    error("unexpected ${request.url}")
                }
            val result = ArrowTvEpisodeAdapter(fetcher).resolveEpisodePlayback(alfTitle(), OnlineEpisodeRequest(1, 99))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.MISSING_EPISODE)
            assertThat((result as ProviderNativeResolution.Missing).detail).contains("404")
            assertThat(fetcher.requests).hasSize(1)
        }

    @Test
    fun `a grant naming a different episode is rejected`() =
        runTest {
            val fetcher =
                RecordingRouteFetcher { request ->
                    EpisodeRouteResponse(200, "application/json;charset=utf-8", routeGrantJson("S01E01", 1452_000).toByteArray())
                }
            val result = ArrowTvEpisodeAdapter(fetcher).resolveEpisodePlayback(alfTitle(), OnlineEpisodeRequest(1, 2))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.PROVIDER_REJECTED)
            assertThat((result as ProviderNativeResolution.Rejected).detail).contains("different episode")
        }

    @Test
    fun `a grant that is not direct playable is rejected`() =
        runTest {
            val notPlayable = routeGrantJson("S01E01", 1452_000, directPlayable = false)
            val fetcher =
                RecordingRouteFetcher { request ->
                    EpisodeRouteResponse(200, "application/json", notPlayable.toByteArray())
                }
            val result = ArrowTvEpisodeAdapter(fetcher).resolveEpisodePlayback(alfTitle(), OnlineEpisodeRequest(1, 1))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.PROVIDER_REJECTED)
            assertThat((result as ProviderNativeResolution.Rejected).detail).contains("not direct playable")
        }

    @Test
    fun `a template playlist whose duration contradicts the grant is rejected`() =
        runTest {
            val oneSegment =
                """
                #EXTM3U
                #EXT-X-TARGETDURATION:6
                #EXT-X-MAP:URI="init.jpg"
                #EXTINF:6.0,
                seg1.jpg
                #EXT-X-ENDLIST
                """.trimIndent()
            val fetcher =
                RecordingRouteFetcher { request ->
                    when {
                        request.url.substringBefore('?').endsWith(".json") -> {
                            EpisodeRouteResponse(200, "application/json", routeGrantJson("The Magic Xylophone", 438_000).toByteArray())
                        }

                        request.url.substringBefore('?').endsWith("/index.m3u8") -> {
                            EpisodeRouteResponse(200, "application/vnd.apple.mpegurl", routeMasterPlaylist().toByteArray())
                        }

                        else -> {
                            EpisodeRouteResponse(200, "application/json", oneSegment.toByteArray())
                        }
                    }
                }
            val result = ArrowTvEpisodeAdapter(fetcher).resolveEpisodePlayback(blueyTitle(), OnlineEpisodeRequest(1, 1))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.PROVIDER_REJECTED)
            assertThat((result as ProviderNativeResolution.Rejected).detail).contains("does not match grant duration")
        }

    @Test
    fun `segment bytes that are not media are rejected`() =
        runTest {
            val fetcher =
                RecordingRouteFetcher { request ->
                    when {
                        request.url.substringBefore('?').endsWith(".json") -> {
                            EpisodeRouteResponse(200, "application/json", routeGrantJson("The Magic Xylophone", 438_000).toByteArray())
                        }

                        request.url.substringBefore('?').endsWith("/index.m3u8") -> {
                            EpisodeRouteResponse(200, "application/vnd.apple.mpegurl", routeMasterPlaylist().toByteArray())
                        }

                        request.url.substringBefore('?').endsWith(".m3u8") -> {
                            EpisodeRouteResponse(200, "application/json", routeChildPlaylist(44, 438.0 / 44).toByteArray())
                        }

                        else -> {
                            EpisodeRouteResponse(200, "text/html", "<html>not media</html>".toByteArray())
                        }
                    }
                }
            val result = ArrowTvEpisodeAdapter(fetcher).resolveEpisodePlayback(blueyTitle(), OnlineEpisodeRequest(1, 1))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.PROVIDER_REJECTED)
            assertThat((result as ProviderNativeResolution.Rejected).detail).contains("not MPEG-TS or fMP4")
        }

    @Test
    fun `a stream host outside the route allowlist is rejected before any media fetch`() =
        runTest {
            val offsite = routeGrantJson("The Magic Xylophone", 438_000).replace("https://media.punkflix.net", "https://other.example")
            val fetcher =
                RecordingRouteFetcher { request ->
                    EpisodeRouteResponse(200, "application/json", offsite.toByteArray())
                }
            val result = ArrowTvEpisodeAdapter(fetcher).resolveEpisodePlayback(blueyTitle(), OnlineEpisodeRequest(1, 1))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.PROVIDER_REJECTED)
            assertThat((result as ProviderNativeResolution.Rejected).detail).contains("outside the route allowlist")
            assertThat(fetcher.requests).hasSize(1)
        }

    @Test
    fun `an unreadable grant reports a failed lookup`() =
        runTest {
            val fetcher =
                RecordingRouteFetcher { request ->
                    EpisodeRouteResponse(200, "text/html", "<html>challenge</html>".toByteArray())
                }
            val result = ArrowTvEpisodeAdapter(fetcher).resolveEpisodePlayback(alfTitle(), OnlineEpisodeRequest(1, 1))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.PLAYBACK_FAILED)
            assertThat((result as ProviderNativeResolution.Failed).detail).contains("unreadable")
        }

    @Test
    fun `a title without a TMDB id reports a failed lookup without any request`() =
        runTest {
            val fetcher = RecordingRouteFetcher { request -> error("unexpected ${request.url}") }
            val noTmdb = OnlineTitle(imdbId = "tt0090390", kind = OnlineMediaKind.SERIES, title = "ALF", tmdbId = null)

            val result = ArrowTvEpisodeAdapter(fetcher).resolveEpisodePlayback(noTmdb, OnlineEpisodeRequest(1, 1))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.PLAYBACK_FAILED)
            assertThat((result as ProviderNativeResolution.Failed).detail).contains("no TMDB id")
            assertThat(fetcher.requests).isEmpty()
        }

    @Test
    fun `a refused route reports the failed referer contract`() =
        runTest {
            val fetcher =
                RecordingRouteFetcher { request -> throw EpisodeRouteRefusedException() }
            val result = ArrowTvEpisodeAdapter(fetcher).resolveEpisodePlayback(alfTitle(), OnlineEpisodeRequest(1, 1))

            assertThat(result.outcome).isEqualTo(ProviderAdapterOutcome.PLAYBACK_FAILED)
            assertThat((result as ProviderNativeResolution.Failed).detail).contains("referer contract")
        }
}
