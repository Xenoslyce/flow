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
class NfbNativeAdapterTest {
    private val dispatcher = StandardTestDispatcher()

    @Test
    fun `catalog parsing keeps public unblocked films and drops unsafe or duplicate records`() {
        val page = parseNfbCatalogPage(NFB_CATALOG_JSON)
        assertThat(page.provider).isEqualTo(NativeVideoProvider.NFB)
        assertThat(page.mediaFormat).isEqualTo(NativeVideoFormat.HLS_TS)
        assertThat(page.records.map { it.stableId })
            .containsExactly(NFB_SLUG, NFB_SECOND_SLUG)
            .inOrder()
        val record = page.records.first()
        assertThat(record.key).isEqualTo("a6d9f3c2e814:$NFB_SLUG")
        assertThat(record.recipeId).isEqualTo(NativeVideoProvider.NFB.recipeId)
        assertThat(record.providerContentId).isEqualTo(NFB_SLUG)
        assertThat(record.title).isEqualTo("The Longhouse People")
        assertThat(record.channelName).isEqualTo("National Film Board of Canada")
        assertThat(record.durationSeconds).isEqualTo(1382)
        assertThat(record.kind).isEqualTo(ProviderMediaKind.FILM)
        assertThat(record.availability).isEqualTo(VideoEntryAvailability.PLAYABLE)
        assertThat(record.format).isEqualTo(VideoEntryFormat.OFFICIAL_FILM)
        assertThat(record.toString()).doesNotContain("http")
        assertThat(parseNfbCatalogPage("").records).isEmpty()
        assertThat(runCatching { parseNfbCatalogPage("{") }.exceptionOrNull())
            .isInstanceOf(RecipePageInvalidException::class.java)
    }

    @Test
    fun `catalog discovery and search reach the National Film Board provider`() =
        runTest(dispatcher) {
            val fetcher = nativeFakeFetcher(NFB_CATALOG_URL to NFB_CATALOG_JSON)
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }

            val result = discovery.discover(NativeVideoProvider.NFB)
            assertThat(result).isInstanceOf(NativeCatalogResult.Loaded::class.java)
            val loaded = result as NativeCatalogResult.Loaded
            assertThat(loaded.page.records.map { it.title })
                .containsExactly("The Longhouse People", "Le paysagiste")
                .inOrder()
            assertThat(discovery.cachedPage(NativeVideoProvider.NFB)).isEqualTo(loaded.page)
            assertThat(fetcher.requests)
                .containsExactly(NativeVideoProvider.NFB.recipeId to NFB_CATALOG_URL)

            val searchFetcher = nativeFakeFetcher(NFB_CATALOG_URL to NFB_CATALOG_JSON)
            val search =
                NativeVideoProviderRegistry.search(
                    provider = NativeVideoProvider.NFB,
                    query = "Longhouse",
                    fetcher = searchFetcher,
                    now = NATIVE_FIXED_NOW,
                )
            assertThat(search).isInstanceOf(NativeProviderSearchResult.Loaded::class.java)
            val matches = (search as NativeProviderSearchResult.Loaded).matches
            assertThat(matches.map { it.primary.key })
                .containsExactly("a6d9f3c2e814:$NFB_SLUG")
            assertThat(matches.single().primary.playback)
                .isEqualTo(
                    VideoCatalogPlayback.AnantPlayRecipeStream(
                        recipeId = NativeVideoProvider.NFB.recipeId,
                        input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, NFB_SLUG),
                    ),
                )

            val blocked =
                NativeVideoProviderRegistry.search(
                    provider = NativeVideoProvider.NFB,
                    query = "histoires",
                    fetcher = nativeFakeFetcher(NFB_CATALOG_URL to NFB_CATALOG_JSON),
                    now = NATIVE_FIXED_NOW,
                ) as NativeProviderSearchResult.Loaded
            assertThat(blocked.matches).isEmpty()
        }

    @Test
    fun `playback resolution derives fresh signed hls url and marks it ephemeral`() =
        runTest(dispatcher) {
            val fetcher = nativeFakeFetcher(NFB_STREAM_API_URL to nfbStreamJson())
            val input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, NFB_SLUG)
            val request =
                VideoRecipePlaybackRequest(
                    recipeId = NativeVideoProvider.NFB.recipeId,
                    input = input,
                    expectedContentId = NFB_SLUG,
                )
            val result =
                NativeVideoProviderRegistry.resolvePlayback(
                    request = request,
                    fetcher = fetcher,
                    now = NATIVE_FIXED_NOW,
                )
            assertThat(result).isInstanceOf(NativePlaybackResolution.Ready::class.java)
            val ready = result as NativePlaybackResolution.Ready
            assertThat(ready.provider).isEqualTo(NativeVideoProvider.NFB)
            assertThat(ready.input).isEqualTo(input)
            assertThat(ready.mediaUrl).isEqualTo(NFB_HLS_URL)
            assertThat(ready.format).isEqualTo(NativeVideoFormat.HLS_TS)
            assertThat(ready.isLive).isFalse()
            assertThat(ready.ephemeralUrl).isTrue()
            assertThat(fetcher.requests)
                .containsExactly(NativeVideoProvider.NFB.recipeId to NFB_STREAM_API_URL)
        }

    @Test
    fun `playback resolution rejects invalid ids unsupported inputs and off policy hls responses`() =
        runTest(dispatcher) {
            val invalidFetcher =
                NativeFakeFetcher { _, _ ->
                    throw AssertionError("no fetch expected")
                }
            val invalidInput = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "../bad")
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    provider = NativeVideoProvider.NFB,
                    input = invalidInput,
                    fetcher = invalidFetcher,
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID))
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    provider = NativeVideoProvider.NFB,
                    input = VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, NFB_SLUG),
                    fetcher = invalidFetcher,
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT))
            assertThat(invalidFetcher.requests).isEmpty()

            val rejectedUrls =
                listOf(
                    "https://evil.example/hls/$NFB_HLS_DIR/$NFB_HLS_DIR.m3u8?Policy=fixture&Signature=fixture",
                    "http://d3acx5b8mnvbua.cloudfront.net/hls/$NFB_HLS_DIR/$NFB_HLS_DIR.m3u8",
                    "https://user:pass@d3acx5b8mnvbua.cloudfront.net/hls/$NFB_HLS_DIR/$NFB_HLS_DIR.m3u8",
                    "https://d3acx5b8mnvbua.cloudfront.net/other/$NFB_HLS_DIR.m3u8",
                    "https://d3acx5b8mnvbua.cloudfront.net/hls/$NFB_HLS_DIR/$NFB_HLS_DIR.mp4",
                )
            for (rejected in rejectedUrls) {
                val fetcher = nativeFakeFetcher(NFB_STREAM_API_URL to nfbStreamJson(rejected))
                val result =
                    NativeVideoProviderRegistry.resolvePlayback(
                        provider = NativeVideoProvider.NFB,
                        input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, NFB_SLUG),
                        fetcher = fetcher,
                    )
                assertThat(result).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))
                assertThat(fetcher.requests).hasSize(1)
            }

            val missingHlsFetcher = nativeFakeFetcher(NFB_STREAM_API_URL to """{"hls":null}""")
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    provider = NativeVideoProvider.NFB,
                    input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, NFB_SLUG),
                    fetcher = missingHlsFetcher,
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))
        }

    @Test
    fun `nfb policy allows only exact catalog stream and signed hls shapes`() {
        val policy = NativeProviderPolicies.forProvider(NativeVideoProvider.NFB)
        assertThat(policy.allowsPageUrl(NFB_CATALOG_URL)).isTrue()
        assertThat(policy.allowsPageUrl("https://publicapi.nfb.ca/api/v5/films?locale=fr&subset=nfb/public&size=200&page=1"))
            .isFalse()
        assertThat(policy.allowsPageUrl("https://publicapi.nfb.ca/api/v5/films?locale=en&subset=nfb/public&size=200"))
            .isFalse()
        assertThat(
            policy.allowsPageUrl(
                "https://publicapi.nfb.ca/api/v5/films/extra?locale=en&subset=nfb/public&size=200&page=1",
            ),
        ).isFalse()
        assertThat(policy.allowsPageUrl(NFB_STREAM_API_URL)).isTrue()
        assertThat(policy.allowsPageUrl("https://www.nfb.ca/api/v4/films/$NFB_SLUG/stream?token=1")).isFalse()
        assertThat(policy.allowsPageUrl("https://www.nfb.ca/api/v4/films/$NFB_SLUG/other")).isFalse()
        assertThat(policy.allowsPageUrl("https://www.nfb.ca/api/v4/films/bad.slug/stream")).isFalse()
        assertThat(policy.allowsPlaybackUrl(NFB_HLS_URL)).isTrue()
        assertThat(policy.allowsPlaybackUrl(NFB_VARIANT_URL)).isTrue()
        assertThat(policy.allowsPlaybackUrl(NFB_SEGMENT_URL)).isTrue()
        assertThat(policy.allowsPlaybackUrl("http://d3acx5b8mnvbua.cloudfront.net/hls/$NFB_HLS_DIR/$NFB_HLS_DIR.m3u8"))
            .isFalse()
        assertThat(
            policy.allowsPlaybackUrl(
                "https://user:pass@d3acx5b8mnvbua.cloudfront.net/hls/$NFB_HLS_DIR/$NFB_HLS_DIR.m3u8",
            ),
        ).isFalse()
        assertThat(policy.allowsPlaybackUrl("https://evil.example/hls/$NFB_HLS_DIR/$NFB_HLS_DIR.m3u8"))
            .isFalse()
    }

    @Test
    fun `online movie matching yields nfb candidate only for exact titles`() {
        val page = parseNfbCatalogPage(NFB_CATALOG_JSON)
        val matched =
            matchNativePlaybackPage(
                title = OnlineTitle("nfb-fixture", OnlineMediaKind.MOVIE, "The Longhouse People"),
                episode = null,
                provider = NativeVideoProvider.NFB,
                page = page,
            )
        assertThat(matched.candidates).hasSize(1)
        val candidate = matched.candidates.single()
        assertThat(candidate.provider).isEqualTo(NativeVideoProvider.NFB)
        assertThat(candidate.request).isEqualTo(
            VideoRecipePlaybackRequest(
                recipeId = NativeVideoProvider.NFB.recipeId,
                input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, NFB_SLUG),
                expectedContentId = NFB_SLUG,
            ),
        )
        val unmatched =
            matchNativePlaybackPage(
                title = OnlineTitle("nfb-fixture", OnlineMediaKind.MOVIE, "Another Film"),
                episode = null,
                provider = NativeVideoProvider.NFB,
                page = page,
            )
        assertThat(unmatched.candidates).isEmpty()
        assertThat(unmatched.reason).isEqualTo(OnlinePlaybackGapReason.TITLE_NOT_MATCHED)
    }
}
