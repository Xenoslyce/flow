/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NativeCatalogQuerySearchTest {
    private val dispatcher = StandardTestDispatcher()

    @Test
    fun `nfb query search reaches a film beyond the first two hundred films`() =
        runTest(dispatcher) {
            val url = nfbSearchUrl(NativeCatalogSearchRequest("Neighbours"))!!
            val fetcher = nativeFakeFetcher(url to NFB_NEIGHBOURS_JSON)
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }
            val request = NativeCatalogSearchRequest(query = "  Neighbours  ", region = "ca")

            val result = discovery.searchCatalog(NativeVideoProvider.NFB, request)
            assertThat(result).isInstanceOf(NativeCatalogResult.Loaded::class.java)
            val page = (result as NativeCatalogResult.Loaded).page
            assertThat(page.records.map { it.stableId }).containsExactly(NFB_NEIGHBOURS_SLUG)
            val record = page.records.single()
            assertThat(record.title).isEqualTo("Neighbours")
            assertThat(record.kind).isEqualTo(ProviderMediaKind.FILM)
            assertThat(record.format).isEqualTo(VideoEntryFormat.OFFICIAL_FILM)
            assertThat(fetcher.requests)
                .containsExactly(NativeVideoProvider.NFB.recipeId to url)
            val parsed =
                fetcher.requests
                    .single()
                    .second
                    .toHttpUrl()
            assertThat(parsed.queryParameter("query")).isEqualTo("Neighbours")
            assertThat(parsed.queryParameter("subset")).isEqualTo("nfb/published")
            assertThat(parsed.queryParameter("locale")).isEqualTo("en")
            assertThat(parsed.queryParameter("size")).isEqualTo("10")
            assertThat(parsed.queryParameter("page")).isEqualTo("1")

            val matches = NativeProviderCatalogMapping.searchIndex(page).search("Neighbours")
            assertThat(matches.map { it.primary.key })
                .containsExactly("${NativeVideoProvider.NFB.recipeId}:$NFB_NEIGHBOURS_SLUG")
            assertThat(discovery.cachedSearchPage(NativeVideoProvider.NFB, request)).isEqualTo(page)
            assertThat(discovery.isSearchFresh(NativeVideoProvider.NFB, request)).isTrue()

            val input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, NFB_NEIGHBOURS_SLUG)
            assertThat(
                discovery
                    .cachedRecord(
                        recipeId = NativeVideoProvider.NFB.recipeId,
                        input = input,
                        expectedContentId = NFB_NEIGHBOURS_SLUG,
                    )?.title,
            ).isEqualTo("Neighbours")
            val verified = discovery.revalidate(NativeVideoProvider.NFB.recipeId, input, NFB_NEIGHBOURS_SLUG)
            assertThat(verified).isInstanceOf(NativeCatalogRevalidation.Verified::class.java)
        }

    @Test
    fun `nfb query search handles empty negative control and escapes the query`() =
        runTest(dispatcher) {
            val negativeUrl = nfbSearchUrl(NativeCatalogSearchRequest("zzqxjsk"))!!
            val fetcher = nativeFakeFetcher(negativeUrl to NFB_EMPTY_SEARCH_JSON)
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }

            val result =
                discovery.searchCatalog(
                    NativeVideoProvider.NFB,
                    NativeCatalogSearchRequest("zzqxjsk"),
                ) as NativeCatalogResult.Loaded
            assertThat(result.page.records).isEmpty()
            assertThat(fetcher.requests).hasSize(1)

            val tricky = "A & B = c/d?x+y #z"
            val url = nfbSearchUrl(NativeCatalogSearchRequest(tricky))!!
            val parsed = url.toHttpUrl()
            assertThat(parsed.queryParameter("query")).isEqualTo(tricky)
            assertThat(parsed.queryParameterNames)
                .containsExactly("query", "subset", "locale", "size", "page")
            val policy = NativeProviderPolicies.forProvider(NativeVideoProvider.NFB)
            assertThat(policy.allowsPageUrl(url)).isTrue()
            assertThat(policy.allowsPageUrl("$url&extra=1")).isFalse()
            assertThat(
                policy.allowsPageUrl(
                    "https://publicapi.nfb.ca/api/v5/films?query=Neighbours&subset=nfb/published&locale=en&size=10&page=1&page=2",
                ),
            ).isFalse()
            assertThat(
                policy.allowsPageUrl(
                    "https://evil.example/api/v5/films?query=Neighbours&subset=nfb/published&locale=en&size=10&page=1",
                ),
            ).isFalse()
            assertThat(
                policy.allowsPageUrl(
                    "http://publicapi.nfb.ca/api/v5/films?query=Neighbours&subset=nfb/published&locale=en&size=10&page=1",
                ),
            ).isFalse()

            assertThat(nfbSearchUrl(NativeCatalogSearchRequest(""))).isNull()
            assertThat(nfbSearchUrl(NativeCatalogSearchRequest("   "))).isNull()
            assertThat(nfbSearchUrl(NativeCatalogSearchRequest("a".repeat(201)))).isNull()
            assertThat(nfbSearchUrl(NativeCatalogSearchRequest("line\u0000break"))).isNull()
            assertThat(nfbSearchUrl(NativeCatalogSearchRequest("line\nbreak"))!!.toHttpUrl().queryParameter("query"))
                .isEqualTo("line break")
            assertThat(nfbSearchUrl(NativeCatalogSearchRequest("Neighbours", page = 0))).isNull()
            assertThat(nfbSearchUrl(NativeCatalogSearchRequest("Neighbours", page = 101))).isNull()
            assertThat(nfbSearchUrl(NativeCatalogSearchRequest("Neighbours", locale = "fr"))).isNull()
        }

    @Test
    fun `nfb search cache separates query locale page and region and dedupes identical requests`() =
        runTest(dispatcher) {
            val fetcher =
                NativeFakeFetcher { _, url ->
                    val parsed = url.toHttpUrl()
                    when {
                        parsed.queryParameter("query") == "Neighbours" &&
                            parsed.queryParameter("page") == "2" -> NFB_NEIGHBOURS_JSON

                        parsed.queryParameter("query") == "Neighbours" -> NFB_NEIGHBOURS_JSON

                        parsed.queryParameter("query") == "zzqxjsk" -> NFB_EMPTY_SEARCH_JSON

                        else -> null
                    }
                }
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }

            val canada = NativeCatalogSearchRequest("Neighbours", region = "CA")
            val same = NativeCatalogSearchRequest(" neighbours ", region = "ca")
            val results =
                listOf(
                    async { discovery.searchCatalog(NativeVideoProvider.NFB, canada) },
                    async { discovery.searchCatalog(NativeVideoProvider.NFB, same) },
                ).awaitAll()
            assertThat(results.filterIsInstance<NativeCatalogResult.Loaded>()).hasSize(2)
            assertThat(fetcher.requests).hasSize(1)

            discovery.searchCatalog(NativeVideoProvider.NFB, canada)
            assertThat(fetcher.requests).hasSize(1)

            val pageTwo = canada.copy(page = 2)
            discovery.searchCatalog(NativeVideoProvider.NFB, pageTwo)
            assertThat(fetcher.requests).hasSize(2)
            assertThat(
                fetcher.requests
                    .last()
                    .second
                    .toHttpUrl()
                    .queryParameter("page"),
            ).isEqualTo("2")

            val unitedStates = canada.copy(region = "us")
            discovery.searchCatalog(NativeVideoProvider.NFB, unitedStates)
            assertThat(fetcher.requests).hasSize(3)

            val otherQuery = canada.copy(query = "zzqxjsk")
            discovery.searchCatalog(NativeVideoProvider.NFB, otherQuery)
            assertThat(fetcher.requests).hasSize(4)

            val french = canada.copy(locale = "fr")
            val frenchResult = discovery.searchCatalog(NativeVideoProvider.NFB, french)
            assertThat((frenchResult as NativeCatalogResult.Loaded).page.records).isEmpty()
            assertThat(fetcher.requests).hasSize(4)
            assertThat(discovery.cachedSearchPage(NativeVideoProvider.NFB, french)).isNotNull()
            assertThat(discovery.cachedSearchPage(NativeVideoProvider.NFB, canada)?.records)
                .hasSize(1)
        }

    @Test
    fun `nfb query search keeps identity and drops geoblocked records`() =
        runTest(dispatcher) {
            val url = nfbSearchUrl(NativeCatalogSearchRequest("Neighbours"))!!
            val discovery =
                NativeProviderCatalogDiscovery(
                    nativeFakeFetcher(url to NFB_NEIGHBOURS_JSON),
                    dispatcher,
                ) { NATIVE_FIXED_NOW }
            val canada = NativeCatalogSearchRequest("Neighbours", region = "ca")
            val page =
                (discovery.searchCatalog(NativeVideoProvider.NFB, canada) as NativeCatalogResult.Loaded)
                    .page
            assertThat(page.records.map { it.stableId }).containsExactly(NFB_NEIGHBOURS_SLUG)
            assertThat(page.records.map { it.providerContentId }).containsExactly(NFB_NEIGHBOURS_SLUG)
            assertThat(page.records.map { it.title }).doesNotContain("Les histoires qu'on raconte")
            val record = page.records.single()
            assertThat(record.key).isEqualTo("${NativeVideoProvider.NFB.recipeId}:$NFB_NEIGHBOURS_SLUG")
            val playbackInput = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, record.providerContentId)
            assertThat(NativeVideoProviderRegistry.playbackRequest(NativeVideoProvider.NFB, playbackInput))
                .isEqualTo(
                    VideoRecipePlaybackRequest(
                        recipeId = NativeVideoProvider.NFB.recipeId,
                        input = playbackInput,
                    ),
                )
        }

    @Test
    fun `framatube direct media uses its own host policy and clips are not movie substitutes`() =
        runTest(dispatcher) {
            val policy = NativeProviderPolicies.forProvider(NativeVideoProvider.FRAMATUBE)
            assertThat(policy.allowsPageUrl(FRAMATUBE_CATALOG_URL)).isTrue()
            assertThat(policy.allowsPageUrl(FRAMATUBE_DETAIL_URL)).isTrue()
            assertThat(policy.allowsPageUrl("https://framatube.org/api/v1/videos/$FRAMATUBE_VIDEO_ID?x=1"))
                .isFalse()
            assertThat(policy.allowsPageUrl("https://framatube.org/api/v1/users/me")).isFalse()
            assertThat(
                policy.allowsPageUrl(
                    "https://framatube.org/api/v1/search/videos?search=other&count=25&sort=-publishedAt",
                ),
            ).isFalse()
            assertThat(policy.allowsPageUrl(FRAMATUBE_HLS_URL)).isFalse()
            assertThat(policy.allowsPageUrl("https://evil.example/api/v1/search/videos?search=peertube&count=25&sort=-publishedAt"))
                .isFalse()
            assertThat(policy.allowsPlaybackUrl(FRAMATUBE_HLS_URL)).isTrue()
            assertThat(policy.allowsPlaybackUrl(FRAMATUBE_MP4_URL)).isTrue()
            assertThat(policy.allowsPlaybackUrl("$FRAMATUBE_HLS_URL?token=1")).isFalse()
            assertThat(policy.allowsPlaybackUrl("https://framatube.org/api/v1/videos/$FRAMATUBE_VIDEO_ID"))
                .isFalse()
            assertThat(policy.allowsPlaybackUrl("https://evil.example/videos/$FRAMATUBE_VIDEO_ID.mp4"))
                .isFalse()
            val strict = StrictNativeProviderPageFetcher()
            assertThat(
                runCatching {
                    strict.fetch(
                        NativeVideoProvider.FRAMATUBE.recipeId,
                        "https://evil.example/api/v1/search/videos?search=peertube&count=25&sort=-publishedAt",
                    )
                }.exceptionOrNull(),
            ).isInstanceOf(RecipePageInvalidException::class.java)
            assertThat(
                runCatching {
                    strict.fetch(NativeVideoProvider.FRAMATUBE.recipeId, NFB_CATALOG_URL)
                }.exceptionOrNull(),
            ).isInstanceOf(RecipePageInvalidException::class.java)

            val hlsFetcher =
                NativeFakeFetcher { _, url ->
                    when (url) {
                        FRAMATUBE_CATALOG_URL -> FRAMATUBE_CATALOG_JSON
                        FRAMATUBE_DETAIL_URL -> framatubeDetailJson()
                        else -> null
                    }
                }
            val discovery = NativeProviderCatalogDiscovery(hlsFetcher, dispatcher) { NATIVE_FIXED_NOW }
            val catalog =
                discovery.discover(NativeVideoProvider.FRAMATUBE) as NativeCatalogResult.Loaded
            assertThat(catalog.page.records.map { it.kind }).containsExactly(ProviderMediaKind.CLIP)
            assertThat(catalog.page.records.map { it.format }).containsExactly(VideoEntryFormat.SHORT_CLIP)
            assertThat(catalog.page.records.map { it.title }).containsExactly("Open Web Documentary")
            val input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, FRAMATUBE_VIDEO_ID)
            val hls = discovery.resolvePlayback(NativeVideoProvider.FRAMATUBE, input)
            assertThat(hls)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.FRAMATUBE,
                        input = input,
                        mediaUrl = FRAMATUBE_HLS_URL,
                        format = NativeVideoFormat.HLS_TS,
                        isLive = false,
                    ),
                )

            val mp4Discovery =
                NativeProviderCatalogDiscovery(
                    NativeFakeFetcher { _, url ->
                        when (url) {
                            FRAMATUBE_DETAIL_URL -> framatubeDetailJson(withHls = false)
                            else -> null
                        }
                    },
                    dispatcher,
                ) { NATIVE_FIXED_NOW }
            assertThat(mp4Discovery.resolvePlayback(NativeVideoProvider.FRAMATUBE, input))
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.FRAMATUBE,
                        input = input,
                        mediaUrl = FRAMATUBE_MP4_HD_URL,
                        format = NativeVideoFormat.PROGRESSIVE_MP4,
                        isLive = false,
                    ),
                )

            val privateDiscovery =
                NativeProviderCatalogDiscovery(
                    NativeFakeFetcher { _, url ->
                        when (url) {
                            FRAMATUBE_DETAIL_URL -> framatubeDetailJson(privacyId = 2)
                            else -> null
                        }
                    },
                    dispatcher,
                ) { NATIVE_FIXED_NOW }
            assertThat(privateDiscovery.resolvePlayback(NativeVideoProvider.FRAMATUBE, input))
                .isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.NOT_PUBLIC))

            val noFetch = NativeFakeFetcher { _, _ -> throw AssertionError("no fetch expected") }
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.FRAMATUBE,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "../bad"),
                    fetcher = noFetch,
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID))
            assertThat(noFetch.requests).isEmpty()

            val online = OnlineNativePlaybackResolver(discovery)
            val matched =
                online.resolve(
                    OnlineTitle("framatube-fixture", OnlineMediaKind.MOVIE, "Open Web Documentary"),
                    episode = null,
                )
            assertThat(matched.candidates).isEmpty()
            assertThat(matched.gaps.map { it.providerId }).contains(NativeVideoProvider.FRAMATUBE.recipeId)
            assertThat(matched.gaps.map { it.reason }).contains(OnlinePlaybackGapReason.CLIP_NOT_FULL_TITLE)
        }

    @Test
    fun `invalid nfb search requests make no fetch`() =
        runTest(dispatcher) {
            val noFetch = NativeFakeFetcher { _, _ -> throw AssertionError("no fetch expected") }
            val discovery = NativeProviderCatalogDiscovery(noFetch, dispatcher) { NATIVE_FIXED_NOW }
            val invalid =
                listOf(
                    NativeCatalogSearchRequest(" "),
                    NativeCatalogSearchRequest("a".repeat(201)),
                    NativeCatalogSearchRequest("line\u0000break"),
                    NativeCatalogSearchRequest("Neighbours", page = 0),
                    NativeCatalogSearchRequest("Neighbours", page = 101),
                    NativeCatalogSearchRequest("Neighbours", locale = "fr"),
                )
            for (request in invalid) {
                val result = discovery.searchCatalog(NativeVideoProvider.NFB, request)
                assertThat(result).isInstanceOf(NativeCatalogResult.Loaded::class.java)
                assertThat((result as NativeCatalogResult.Loaded).page.records).isEmpty()
            }
            assertThat(noFetch.requests).isEmpty()
        }
}
