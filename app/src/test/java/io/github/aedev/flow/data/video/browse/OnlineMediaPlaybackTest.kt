/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnlineMediaPlaybackTest {
    @Test
    fun `exact normalized movie title produces a verified native request`() {
        val title = OnlineTitle("tt0133093", OnlineMediaKind.MOVIE, "The Matrix", year = 1999)
        val page =
            nativePage(
                NativeVideoProvider.UBU,
                listOf(
                    nativeRecord(NativeVideoProvider.UBU, "the-matrix", "The Matrix"),
                    nativeRecord(NativeVideoProvider.UBU, "matrix-reloaded", "The Matrix Reloaded"),
                    nativeRecord(
                        NativeVideoProvider.UBU,
                        "matrix-clip",
                        "The Matrix",
                        kind = ProviderMediaKind.CLIP,
                        format = VideoEntryFormat.STANDARD,
                    ),
                ),
            )

        val match = matchNativePlaybackPage(title, null, NativeVideoProvider.UBU, page)

        assertThat(match.reason).isNull()
        val candidate = match.candidates.single()
        assertThat(candidate.provider).isEqualTo(NativeVideoProvider.UBU)
        assertThat(candidate.record.stableId).isEqualTo("the-matrix")
        assertThat(candidate.request.recipeId).isEqualTo(NativeVideoProvider.UBU.recipeId)
        assertThat(candidate.request.input)
            .isEqualTo(VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "the-matrix"))
        assertThat(candidate.request.expectedContentId).isEqualTo("the-matrix")
    }

    @Test
    fun `alias and punctuation folding require exact identity and ignore year`() {
        val title =
            OnlineTitle(
                imdbId = "tt0092149",
                kind = OnlineMediaKind.MOVIE,
                title = "ALF",
                year = 1986,
            )
        val page =
            nativePage(
                NativeVideoProvider.UBU,
                listOf(
                    nativeRecord(
                        NativeVideoProvider.UBU,
                        "alien-life-form",
                        "Alien Life Form",
                        aliases = listOf("A.L.F."),
                    ),
                ),
            )

        val match = matchNativePlaybackPage(title, null, NativeVideoProvider.UBU, page)

        assertThat(
            match.candidates
                .single()
                .record.stableId,
        ).isEqualTo("alien-life-form")
        assertThat(normalizePlaybackIdentity("A.L.F.")).isEqualTo(normalizePlaybackIdentity("ALF"))
        assertThat(normalizePlaybackIdentity("  Amélie  ")).isEqualTo("amelie")
        assertThat(normalizePlaybackIdentity("A L F")).isEqualTo("a l f")

        val mismatch =
            matchNativePlaybackPage(
                title.copy(title = "ALF: The Movie"),
                null,
                NativeVideoProvider.UBU,
                page,
            )
        assertThat(mismatch.candidates).isEmpty()
        assertThat(mismatch.reason).isEqualTo(OnlinePlaybackGapReason.TITLE_NOT_MATCHED)
    }

    @Test
    fun `clip-only movie matches are not offered as movies`() {
        val title = OnlineTitle("tt0133093", OnlineMediaKind.MOVIE, "Inception")
        val page =
            nativePage(
                NativeVideoProvider.DVIDS,
                listOf(
                    nativeRecord(
                        NativeVideoProvider.DVIDS,
                        "12345",
                        "Inception",
                        kind = ProviderMediaKind.CLIP,
                        format = VideoEntryFormat.STANDARD,
                    ),
                ),
            )

        val match = matchNativePlaybackPage(title, null, NativeVideoProvider.DVIDS, page)

        assertThat(match.candidates).isEmpty()
        assertThat(match.reason).isEqualTo(OnlinePlaybackGapReason.CLIP_NOT_FULL_TITLE)
    }

    @Test
    fun `unplayable and unsafe movie records are rejected with explicit gaps`() {
        val title = OnlineTitle("tt0133093", OnlineMediaKind.MOVIE, "Inception")
        val unavailable =
            nativePage(
                NativeVideoProvider.UBU,
                listOf(
                    nativeRecord(
                        NativeVideoProvider.UBU,
                        "inception",
                        "Inception",
                        availability = VideoEntryAvailability.UNAVAILABLE,
                    ),
                ),
            )
        assertThat(matchNativePlaybackPage(title, null, NativeVideoProvider.UBU, unavailable).reason)
            .isEqualTo(OnlinePlaybackGapReason.TITLE_NOT_PLAYABLE)

        val unsafe =
            nativePage(
                NativeVideoProvider.UBU,
                listOf(nativeRecord(NativeVideoProvider.UBU, "../inception", "Inception")),
            )
        val unsafeMatch = matchNativePlaybackPage(title, null, NativeVideoProvider.UBU, unsafe)
        assertThat(unsafeMatch.candidates).isEmpty()
        assertThat(unsafeMatch.reason).isEqualTo(OnlinePlaybackGapReason.TITLE_NOT_PLAYABLE)
    }

    @Test
    fun `episode matching requires exact show season and episode and requests typed episode record`() {
        val episode = OnlineEpisodeRequest(season = 1, episode = 1)
        val title =
            OnlineTitle(
                imdbId = "tt11280740",
                kind = OnlineMediaKind.SERIES,
                title = "Severance",
                year = 2022,
                episodes =
                    listOf(
                        OnlineEpisode(season = 1, episode = 1, title = "Good News About Hell"),
                        OnlineEpisode(season = 1, episode = 2, title = "Half Loop"),
                    ),
            )
        val page =
            nativePage(
                NativeVideoProvider.B98,
                listOf(
                    nativeRecord(
                        NativeVideoProvider.B98,
                        "severance-s1e1",
                        "Good News About Hell",
                        kind = ProviderMediaKind.EPISODE,
                        format = VideoEntryFormat.ORIGINAL_VOD,
                        showTitle = "Severance",
                        seasonNumber = 1,
                        episodeNumber = 1,
                    ),
                    nativeRecord(
                        NativeVideoProvider.B98,
                        "severance-s1e2",
                        "Half Loop",
                        kind = ProviderMediaKind.EPISODE,
                        format = VideoEntryFormat.ORIGINAL_VOD,
                        showTitle = "Severance",
                        seasonNumber = 1,
                        episodeNumber = 2,
                    ),
                ),
            )

        val match = matchNativePlaybackPage(title, episode, NativeVideoProvider.B98, page)

        val candidate = match.candidates.single()
        assertThat(candidate.record.stableId).isEqualTo("severance-s1e1")
        assertThat(candidate.request.input)
            .isEqualTo(VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "severance-s1e1"))
        assertThat(candidate.request.expectedContentId).isEqualTo("severance-s1e1")

        assertThat(
            matchNativePlaybackPage(
                title,
                OnlineEpisodeRequest(season = 2, episode = 1),
                NativeVideoProvider.B98,
                page,
            ).reason,
        ).isEqualTo(OnlinePlaybackGapReason.EPISODE_NOT_MATCHED)
        assertThat(
            matchNativePlaybackPage(
                title.copy(title = "Severance: Lost"),
                episode,
                NativeVideoProvider.B98,
                page,
            ).reason,
        ).isEqualTo(OnlinePlaybackGapReason.TITLE_NOT_MATCHED)
        assertThat(
            matchNativePlaybackPage(
                title.copy(episodes = listOf(OnlineEpisode(1, 1, "Different Title"))),
                episode,
                NativeVideoProvider.B98,
                page,
            ).reason,
        ).isEqualTo(OnlinePlaybackGapReason.EPISODE_NOT_MATCHED)
    }

    @Test
    fun `b98 episode records without season numbers report missing identity`() {
        val page = parseB98CatalogPage(B98_CATALOG_HTML)
        val title =
            OnlineTitle(
                imdbId = "tt0397301",
                kind = OnlineMediaKind.SERIES,
                title = "What's New, Scooby-Doo?",
                episodes = listOf(OnlineEpisode(1, 1, "A Scooby Fixture")),
            )

        val match = matchNativePlaybackPage(title, OnlineEpisodeRequest(1, 1), NativeVideoProvider.B98, page)

        assertThat(match.candidates).isEmpty()
        assertThat(match.reason).isEqualTo(OnlinePlaybackGapReason.EPISODE_IDENTITY_MISSING)
        assertThat(matchNativePlaybackPage(title, null, NativeVideoProvider.B98, page).reason)
            .isEqualTo(OnlinePlaybackGapReason.EPISODE_SELECTION_REQUIRED)
    }

    @Test
    fun `rights review live only and unsupported providers never produce candidates`() {
        val title = OnlineTitle("tt0133093", OnlineMediaKind.MOVIE, "Inception")
        val eem =
            nativePage(
                NativeVideoProvider.EASTERN_EUROPEAN_MOVIES,
                listOf(
                    nativeRecord(
                        NativeVideoProvider.EASTERN_EUROPEAN_MOVIES,
                        "inception",
                        "Inception",
                        format = VideoEntryFormat.ORIGINAL_VOD,
                    ),
                ),
            )
        assertThat(
            matchNativePlaybackPage(title, null, NativeVideoProvider.EASTERN_EUROPEAN_MOVIES, eem),
        ).isEqualTo(
            NativePagePlaybackMatch(emptyList(), OnlinePlaybackGapReason.RIGHTS_REVIEW_REQUIRED),
        )

        val otcs =
            nativePage(
                NativeVideoProvider.OTCS,
                listOf(
                    nativeRecord(
                        NativeVideoProvider.OTCS,
                        "live",
                        "Inception",
                        kind = ProviderMediaKind.LIVE_PROGRAM,
                        format = VideoEntryFormat.ORIGINAL_LIVE,
                        availability = VideoEntryAvailability.LIVE,
                    ),
                ),
            )
        assertThat(matchNativePlaybackPage(title, null, NativeVideoProvider.OTCS, otcs)).isEqualTo(
            NativePagePlaybackMatch(emptyList(), OnlinePlaybackGapReason.LIVE_ONLY),
        )

        val b98Movie = nativePage(NativeVideoProvider.B98, emptyList())
        assertThat(matchNativePlaybackPage(title, null, NativeVideoProvider.B98, b98Movie)).isEqualTo(
            NativePagePlaybackMatch(emptyList(), OnlinePlaybackGapReason.CONTENT_KIND_UNSUPPORTED),
        )
    }

    @Test
    fun `resolver loads only eligible catalogs and reports native capability gaps`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val fetcher =
                NativeFakeFetcher { recipeId, url ->
                    when {
                        recipeId == NativeVideoProvider.UBU.recipeId && url == UBU_CATALOG_URL -> {
                            """<html><body><a href="inception.html">Inception</a></body></html>"""
                        }

                        else -> {
                            null
                        }
                    }
                }
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }
            val title =
                OnlineTitle(
                    imdbId = "tt1375666",
                    kind = OnlineMediaKind.MOVIE,
                    title = "Inception",
                    year = 2010,
                    tmdbId = 27205,
                )

            val result = OnlineNativePlaybackResolver(discovery).resolve(title, null)

            assertThat(result.candidates.map { it.record.stableId }).containsExactly("inception")
            assertThat(result.limitations)
                .containsExactly(OnlinePlaybackLimitation.RELEASE_YEAR_NOT_IN_PROVIDER_CATALOG)
            assertThat(result.gaps)
                .contains(
                    OnlineProviderCapabilityGap(
                        providerName = NativeVideoProvider.EASTERN_EUROPEAN_MOVIES.displayName,
                        reason = OnlinePlaybackGapReason.RIGHTS_REVIEW_REQUIRED,
                        source = OnlinePlaybackGapSource.NATIVE_CATALOG,
                        providerId = NativeVideoProvider.EASTERN_EUROPEAN_MOVIES.recipeId,
                    ),
                )
            assertThat(result.gaps)
                .contains(
                    OnlineProviderCapabilityGap(
                        providerName = NativeVideoProvider.OTCS.displayName,
                        reason = OnlinePlaybackGapReason.LIVE_ONLY,
                        source = OnlinePlaybackGapSource.NATIVE_CATALOG,
                        providerId = NativeVideoProvider.OTCS.recipeId,
                    ),
                )
            assertThat(result.gaps)
                .contains(
                    OnlineProviderCapabilityGap(
                        providerName = NativeVideoProvider.B98.displayName,
                        reason = OnlinePlaybackGapReason.CONTENT_KIND_UNSUPPORTED,
                        source = OnlinePlaybackGapSource.NATIVE_CATALOG,
                        providerId = NativeVideoProvider.B98.recipeId,
                    ),
                )
            assertThat(result.gaps.map { it.reason }).contains(OnlinePlaybackGapReason.CATALOG_UNAVAILABLE)
            val requestedRecipes = fetcher.requests.map { it.first }.toSet()
            assertThat(requestedRecipes).contains(NativeVideoProvider.UBU.recipeId)
            assertThat(requestedRecipes).doesNotContain(NativeVideoProvider.EASTERN_EUROPEAN_MOVIES.recipeId)
            assertThat(requestedRecipes).doesNotContain(NativeVideoProvider.OTCS.recipeId)
            assertThat(requestedRecipes).doesNotContain(NativeVideoProvider.B98.recipeId)
        }

    @Test
    fun `resolver without native discovery reports unavailable catalog service`() =
        runTest {
            val title = OnlineTitle("tt1375666", OnlineMediaKind.MOVIE, "Inception", year = 2010)

            val result = OnlineNativePlaybackResolver(null).resolve(title, null)

            assertThat(result.candidates).isEmpty()
            assertThat(result.gaps.map { it.reason })
                .contains(OnlinePlaybackGapReason.NATIVE_PLAYBACK_UNAVAILABLE)
            assertThat(result.limitations)
                .containsExactly(OnlinePlaybackLimitation.RELEASE_YEAR_NOT_IN_PROVIDER_CATALOG)
        }

    @Test
    fun `online provider matches report missing native adapters and episode specific gaps`() {
        val title =
            OnlineTitle(
                imdbId = "tt11280740",
                kind = OnlineMediaKind.SERIES,
                title = "Severance",
                episodes = listOf(OnlineEpisode(1, 1, "Good News About Hell")),
            )
        val episode = OnlineEpisodeRequest(1, 1)
        val result =
            OnlineProviderDiscoveryResult(
                title = title,
                providers =
                    listOf(
                        providerMatch("cno", "Cno", EpisodeMatchStatus.CONFIRMED, episode),
                        providerMatch("kaizoku", "Kaizoku", EpisodeMatchStatus.UNVERIFIED_TEMPLATE, episode),
                        providerMatch("reelix", "Reelix", EpisodeMatchStatus.UNSUPPORTED, episode),
                        providerMatch("lightflix", "Lightflix", EpisodeMatchStatus.NOT_FOUND, episode),
                        providerMatch("stellar", "Stellar", EpisodeMatchStatus.ERROR, episode),
                    ),
            )

        val gaps = onlineProviderCapabilityGaps(title, episode, result)

        assertThat(gaps.count { it.reason == OnlinePlaybackGapReason.NO_NATIVE_PLAYBACK_ADAPTER })
            .isEqualTo(5)
        assertThat(gaps)
            .contains(
                OnlineProviderCapabilityGap(
                    providerName = "Kaizoku",
                    reason = OnlinePlaybackGapReason.EPISODE_NOT_CONFIRMED,
                    source = OnlinePlaybackGapSource.ONLINE_PROVIDER_PAGE,
                    providerId = "kaizoku",
                ),
            )
        assertThat(gaps)
            .contains(
                OnlineProviderCapabilityGap(
                    providerName = "Reelix",
                    reason = OnlinePlaybackGapReason.EPISODE_TEMPLATE_MISSING,
                    source = OnlinePlaybackGapSource.ONLINE_PROVIDER_PAGE,
                    providerId = "reelix",
                ),
            )
        assertThat(gaps.map { it.reason }).contains(OnlinePlaybackGapReason.EPISODE_PAGE_MISSING)
        assertThat(gaps.map { it.reason }).contains(OnlinePlaybackGapReason.EPISODE_LOOKUP_FAILED)
        assertThat(
            gaps.none { gap ->
                gap.providerId == "cno" && gap.reason != OnlinePlaybackGapReason.NO_NATIVE_PLAYBACK_ADAPTER
            },
        ).isTrue()
    }

    @Test
    fun `assessment combines verified candidates with provider and native gaps`() {
        val title = OnlineTitle("tt0133093", OnlineMediaKind.MOVIE, "Inception")
        val page =
            nativePage(
                NativeVideoProvider.UBU,
                listOf(nativeRecord(NativeVideoProvider.UBU, "inception", "Inception")),
            )
        val candidate = matchNativePlaybackPage(title, null, NativeVideoProvider.UBU, page).candidates.single()
        val providerResult =
            OnlineProviderDiscoveryResult(
                title = title,
                providers =
                    listOf(
                        OnlineProviderMatch(
                            providerId = "arrowtv",
                            providerName = "ArrowTV",
                            host = "arrowtv.net",
                            url = "https://arrowtv.net/watch/movie/27205",
                            status = ProviderMatchStatus.CONFIRMED,
                        ),
                        OnlineProviderMatch(
                            providerId = "7movies",
                            providerName = "7Movies",
                            host = "7movies.mn",
                            url = "https://7movies.mn/movie/27205/watch",
                            status = ProviderMatchStatus.CONFIRMED,
                        ),
                    ),
            )
        val native =
            OnlineNativePlaybackResult(
                candidates = listOf(candidate),
                gaps =
                    listOf(
                        OnlineProviderCapabilityGap(
                            providerName = "DVIDS",
                            reason = OnlinePlaybackGapReason.CATALOG_UNAVAILABLE,
                            source = OnlinePlaybackGapSource.NATIVE_CATALOG,
                            providerId = NativeVideoProvider.DVIDS.recipeId,
                        ),
                    ),
                limitations = setOf(OnlinePlaybackLimitation.RELEASE_YEAR_NOT_IN_PROVIDER_CATALOG),
            )

        val assessment = assessOnlinePlayback(title, null, providerResult, native)

        assertThat(assessment.hasVerifiedPlayback).isTrue()
        assertThat(assessment.candidates).containsExactly(candidate)
        assertThat(assessment.capabilityGaps).hasSize(3)
        assertThat(assessment.capabilityGaps.map { it.providerName })
            .containsExactly("ArrowTV", "7Movies", "DVIDS")
            .inOrder()
        assertThat(assessment.limitations)
            .containsExactly(OnlinePlaybackLimitation.RELEASE_YEAR_NOT_IN_PROVIDER_CATALOG)
    }

    @Test
    fun `default online directory includes arrowtv and 7movies page patterns`() {
        val directory = OnlineProviderDirectory.Default
        val title = OnlineTitle("tt0133093", OnlineMediaKind.MOVIE, "The Matrix", tmdbId = 603)
        val episode = OnlineEpisodeRequest(season = 2, episode = 3)
        val series = OnlineTitle("tt0903747", OnlineMediaKind.SERIES, "Breaking Bad", tmdbId = 1396)

        val arrowTv = directory.definitions.single { it.id == "arrowtv" }
        assertThat(arrowTv.host).isEqualTo("arrowtv.net")
        assertThat(arrowTv.supports(OnlineMediaKind.MOVIE)).isFalse()
        assertThat(arrowTv.supports(OnlineMediaKind.SERIES)).isTrue()
        assertThat(OnlineProviderUrls.pageUrl(arrowTv, OnlineMediaKind.SERIES, series))
            .isEqualTo("https://arrowtv.net/tv/1396")
        assertThat(OnlineProviderUrls.episodeUrl(arrowTv, series, episode))
            .isEqualTo("https://arrowtv.net/watch/tv/1396?season=2&episode=3")

        val sevenMovies = directory.definitions.single { it.id == "7movies" }
        assertThat(sevenMovies.supports(OnlineMediaKind.MOVIE)).isTrue()
        assertThat(sevenMovies.supports(OnlineMediaKind.SERIES)).isTrue()
        assertThat(OnlineProviderUrls.pageUrl(sevenMovies, OnlineMediaKind.MOVIE, title))
            .isEqualTo("https://7movies.mn/movie/603/watch")
    }

    @Test
    fun `providers whose adapter ran are reported by the episode tier instead of page gaps`() {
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

        val gaps =
            onlineProviderCapabilityGaps(
                title = title,
                episode = episode,
                result = providerResult,
                adaptedProviderIds = setOf("arrowtv"),
                tierProviderIds = setOf("arrowtv", "7movies"),
            )

        assertThat(gaps.map { it.providerId to it.reason }).isEmpty()
    }

    @Test
    fun `an adapted provider whose page did not match keeps its page evidence gap only`() {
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
                            status = ProviderMatchStatus.NOT_FOUND,
                            episode =
                                OnlineEpisodeMatch(
                                    request = episode,
                                    status = EpisodeMatchStatus.NOT_FOUND,
                                ),
                        ),
                    ),
            )

        val gaps =
            onlineProviderCapabilityGaps(
                title = title,
                episode = episode,
                result = providerResult,
                adaptedProviderIds = setOf("arrowtv"),
                tierProviderIds = emptySet(),
            )

        assertThat(gaps.map { it.reason }).containsExactly(OnlinePlaybackGapReason.EPISODE_PAGE_MISSING)
    }

    @Test
    fun `an assessment carries the episode plan and its typed play request`() {
        val title = OnlineTitle("tt7678620", OnlineMediaKind.SERIES, "Bluey", tmdbId = 82728)
        val episode = OnlineEpisodeRequest(season = 1, episode = 2)
        val plan =
            EpisodePlaybackPlan(
                seriesTitle = title.title,
                request = episode,
                episodeTitle = "Hospital",
                providerNative = ProviderNativeTierResult(emptyList()),
                officialFallback = null,
                playable =
                    ResolvedEpisodePlayback(
                        source = EpisodePlaybackSourceKind.PROVIDER_NATIVE,
                        playbackKind = EpisodePlaybackKind.HLS_MASTER,
                        playbackUrl = "https://media.punkflix.net/s/fixture/index.m3u8",
                        title = "Hospital",
                        attribution = "ArrowTV",
                        attributionId = "arrowtv",
                        durationSeconds = 438,
                        evidence = "grant title 'Hospital' matches catalog episode name",
                    ),
                unresolvedReason = null,
            )
        val request =
            VideoRecipePlaybackRequest(
                recipeId = "b40c00b8",
                input =
                    VideoRecipeInput.Episode(
                        category = VideoBrowseCategory.TV_SERIES,
                        titleId = "82728",
                        episodeId = "s1e2",
                        episodeName = "Hospital",
                    ),
            )

        val assessment =
            OnlinePlaybackAssessment(
                episodePlan = plan,
                episodeRequest = request,
            )

        assertThat(assessment.hasVerifiedPlayback).isTrue()
        assertThat(assessment.episodePlan).isEqualTo(plan)
        assertThat(assessment.episodeRequest).isEqualTo(request)
    }

    private fun providerMatch(
        id: String,
        name: String,
        episodeStatus: EpisodeMatchStatus,
        episode: OnlineEpisodeRequest,
    ): OnlineProviderMatch =
        OnlineProviderMatch(
            providerId = id,
            providerName = name,
            host = "$id.test",
            url = "https://$id.test/tv/1",
            status = ProviderMatchStatus.CONFIRMED,
            episode =
                OnlineEpisodeMatch(
                    request = episode,
                    url = "https://$id.test/tv/1/1/1",
                    status = episodeStatus,
                ),
        )

    private fun nativePage(
        provider: NativeVideoProvider,
        records: List<ProviderCatalogRecord>,
    ): NativeCatalogPage =
        NativeCatalogPage(
            provider = provider,
            records = records,
            mediaFormat = provider.formats.first(),
            category = provider.primaryCategory,
        )

    private fun nativeRecord(
        provider: NativeVideoProvider,
        stableId: String,
        title: String,
        kind: ProviderMediaKind = ProviderMediaKind.FILM,
        format: VideoEntryFormat = VideoEntryFormat.OFFICIAL_FILM,
        availability: VideoEntryAvailability = VideoEntryAvailability.PLAYABLE,
        showTitle: String? = null,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
        aliases: List<String> = emptyList(),
    ): ProviderCatalogRecord =
        ProviderCatalogRecord(
            recipeId = provider.recipeId,
            stableId = stableId,
            providerContentId = stableId,
            kind = kind,
            title = title,
            channelName = provider.displayName,
            durationSeconds = 3600,
            availability = availability,
            format = format,
            showTitle = showTitle,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            aliases = aliases,
        )
}
