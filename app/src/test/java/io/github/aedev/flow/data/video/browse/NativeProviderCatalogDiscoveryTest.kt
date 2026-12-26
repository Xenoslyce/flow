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
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class NativeProviderCatalogDiscoveryTest {
    private val dispatcher = StandardTestDispatcher()

    private val catalogFixtures =
        mapOf(
            UBU_CATALOG_URL to UBU_CATALOG_HTML,
            DVIDS_RSS_URL to DVIDS_RSS_XML,
            NFAJ_CATALOG_URL to NFAJ_CATALOG_HTML,
            CINEMATA_CATALOG_URL to CINEMATA_CATALOG_JSON,
            ARTE_CATALOG_URL to ARTE_CATALOG_HTML,
            OKRU_CATALOG_URL to OKRU_CATALOG_HTML,
            TOKY_CATALOG_URL to TOKY_CATALOG_HTML,
            B98_CATALOG_URL to B98_CATALOG_HTML,
            EEM_CATALOG_URL to EEM_CATALOG_HTML,
            OTCS_CATALOG_URL to OTCS_SCHEDULE_JSON,
            IA_SEARCH_URL to IA_CATALOG_JSON,
            NASA_SEARCH_URL to NASA_CATALOG_JSON,
            NFB_CATALOG_URL to NFB_CATALOG_JSON,
            FRAMATUBE_CATALOG_URL to FRAMATUBE_CATALOG_JSON,
        )

    @Test
    fun `discovery is lazy cached and loads all fourteen providers once`() =
        runTest(dispatcher) {
            val fetcher = NativeFakeFetcher { _, url -> catalogFixtures[url] }
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }
            assertThat(fetcher.requests).isEmpty()

            val results = discovery.discoverAll()
            assertThat(results).hasSize(14)
            assertThat(results.values.filterIsInstance<NativeCatalogResult.Loaded>()).hasSize(14)
            assertThat(fetcher.requests).hasSize(14)
            for (provider in NativeVideoProvider.entries) {
                assertThat(discovery.cachedPage(provider)?.provider).isEqualTo(provider)
            }

            assertThat(discovery.discover(NativeVideoProvider.UBU))
                .isInstanceOf(NativeCatalogResult.Loaded::class.java)
            assertThat(discovery.discoverAll()).hasSize(14)
            assertThat(fetcher.requests).hasSize(14)

            val refreshed = discovery.refresh(NativeVideoProvider.UBU)
            assertThat(refreshed).isInstanceOf(NativeCatalogResult.Loaded::class.java)
            assertThat(fetcher.requests).hasSize(15)
        }

    @Test
    fun `failed discovery is not cached and refresh keeps the last good snapshot`() =
        runTest(dispatcher) {
            val responses = HashMap<String, String>()
            responses[UBU_CATALOG_URL] = UBU_CATALOG_HTML
            val fetcher =
                NativeFakeFetcher { _, url ->
                    responses[url] ?: throw IOException("offline")
                }
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }

            assertThat(discovery.discover(NativeVideoProvider.UBU))
                .isInstanceOf(NativeCatalogResult.Loaded::class.java)
            assertThat(discovery.cachedPage(NativeVideoProvider.UBU)?.records).hasSize(1)

            responses.clear()
            assertThat(discovery.refresh(NativeVideoProvider.UBU))
                .isEqualTo(NativeCatalogResult.Failed(ProviderCatalogFailure.NETWORK))
            assertThat(discovery.cachedPage(NativeVideoProvider.UBU)?.records).hasSize(1)

            assertThat(discovery.discover(NativeVideoProvider.DVIDS))
                .isEqualTo(NativeCatalogResult.Failed(ProviderCatalogFailure.NETWORK))
            assertThat(discovery.cachedPage(NativeVideoProvider.DVIDS)).isNull()
            responses[DVIDS_RSS_URL] = DVIDS_RSS_XML
            assertThat(discovery.discover(NativeVideoProvider.DVIDS))
                .isInstanceOf(NativeCatalogResult.Loaded::class.java)
            assertThat(fetcher.requests.count { it.first == NativeVideoProvider.DVIDS.recipeId }).isEqualTo(2)
        }

    @Test
    fun `revalidation verifies identity against the fresh catalog and gates rights and unsupported ids`() =
        runTest(dispatcher) {
            val fetcher = NativeFakeFetcher { _, url -> catalogFixtures[url] }
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }
            discovery.discover(NativeVideoProvider.UBU)
            discovery.discover(NativeVideoProvider.EASTERN_EUROPEAN_MOVIES)
            discovery.discover(NativeVideoProvider.OK_RU)
            val callsBeforeRevalidate = fetcher.requests.size

            val ubu = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "aalto")
            val verified =
                discovery.revalidate(NativeVideoProvider.UBU.recipeId, ubu, expectedContentId = "aalto")
            assertThat(verified).isInstanceOf(NativeCatalogRevalidation.Verified::class.java)
            assertThat(fetcher.requests).hasSize(callsBeforeRevalidate + 1)

            val mismatch =
                discovery.revalidate(NativeVideoProvider.UBU.recipeId, ubu, expectedContentId = "other")
            assertThat(mismatch)
                .isEqualTo(NativeCatalogRevalidation.Failed(NativeRevalidationFailure.METADATA_MISMATCH))

            val missing =
                discovery.revalidate(
                    NativeVideoProvider.UBU.recipeId,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "missing"),
                    expectedContentId = "missing",
                )
            assertThat(missing)
                .isEqualTo(NativeCatalogRevalidation.Failed(NativeRevalidationFailure.NOT_FOUND))

            val callsBeforeInvalid = fetcher.requests.size
            val invalid =
                discovery.revalidate(
                    NativeVideoProvider.UBU.recipeId,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "../aalto"),
                    expectedContentId = "aalto",
                )
            assertThat(invalid).isEqualTo(NativeCatalogRevalidation.Failed(NativeRevalidationFailure.INVALID_ID))
            assertThat(
                discovery.revalidate(
                    NativeVideoProvider.UBU.recipeId,
                    ubu,
                    expectedContentId = "https://evil.example/id",
                ),
            ).isEqualTo(NativeCatalogRevalidation.Failed(NativeRevalidationFailure.INVALID_ID))
            assertThat(fetcher.requests).hasSize(callsBeforeInvalid)

            val eem = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, EEM_TITLE_ID)
            assertThat(
                discovery.revalidate(
                    NativeVideoProvider.EASTERN_EUROPEAN_MOVIES.recipeId,
                    eem,
                    expectedContentId = EEM_TITLE_ID,
                ),
            ).isEqualTo(
                NativeCatalogRevalidation.Failed(NativeRevalidationFailure.RIGHTS_REVIEW_REQUIRED),
            )
            assertThat(fetcher.requests).hasSize(callsBeforeInvalid)
            assertThat(
                discovery.cachedRecord(
                    NativeVideoProvider.EASTERN_EUROPEAN_MOVIES.recipeId,
                    eem,
                    expectedContentId = EEM_TITLE_ID,
                ),
            ).isNull()
            assertThat(
                discovery
                    .cachedRecord(
                        NativeVideoProvider.EASTERN_EUROPEAN_MOVIES.recipeId,
                        eem,
                        expectedContentId = EEM_TITLE_ID,
                        allowRightsReview = true,
                    )?.title,
            ).isEqualTo("A Happy New Year!")

            val okRu = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, OKRU_ID)
            assertThat(discovery.cachedRecord(NativeVideoProvider.OK_RU.recipeId, okRu)?.title)
                .isEqualTo("Morning Broadcast")
            assertThat(
                discovery.revalidate(
                    NativeVideoProvider.OK_RU.recipeId,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, OKRU_ID),
                    expectedContentId = OKRU_ID,
                ),
            ).isInstanceOf(NativeCatalogRevalidation.Verified::class.java)
        }

    @Test
    fun `playback resolution rederives streams on tap and maps blocked providers`() =
        runTest(dispatcher) {
            val fetcher =
                NativeFakeFetcher { _, url ->
                    when (url) {
                        UBU_PAGE_URL -> UBU_FILM_HTML
                        OKRU_PAGE_URL -> throw RecipePageRefusedException()
                        else -> null
                    }
                }
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }

            val ubu = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "aalto")
            val resolved = discovery.resolvePlayback(NativeVideoProvider.UBU, ubu)
            assertThat(resolved)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.UBU,
                        input = ubu,
                        mediaUrl = UBU_SOURCE_URL,
                        format = NativeVideoFormat.HLS_TS,
                        isLive = false,
                    ),
                )
            assertThat(discovery.resolvePlayback(NativeVideoProvider.UBU, ubu)).isEqualTo(resolved)
            assertThat(fetcher.requests).hasSize(2)

            assertThat(
                discovery.resolvePlayback(
                    NativeVideoProvider.OK_RU,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, OKRU_ID),
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.REFUSED))

            assertThat(
                discovery.resolvePlayback(
                    NativeVideoProvider.EASTERN_EUROPEAN_MOVIES,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, EEM_TITLE_ID),
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.RIGHTS_REVIEW_REQUIRED))
        }
}
