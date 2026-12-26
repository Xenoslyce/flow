/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NativeExpandedProviderRegistryTest {
    private val dispatcher = StandardTestDispatcher()

    @Test
    fun `expanded providers expose recipe ids policies formats and support rules`() {
        val registry = NativeVideoProviderRegistry
        assertThat(registry.allProviders).isEqualTo(NativeVideoProvider.allProviders)
        assertThat(registry.allProviders)
            .containsAtLeast(
                NativeVideoProvider.INTERNET_ARCHIVE,
                NativeVideoProvider.NASA,
            ).inOrder()
        assertThat(registry.providerForRecipeId("7f3a9c2e5b41"))
            .isEqualTo(NativeVideoProvider.INTERNET_ARCHIVE)
        assertThat(registry.providerForRecipeId("2c8e4d9a6f13"))
            .isEqualTo(NativeVideoProvider.NASA)

        val movieTitle = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "fixture")
        val tvTitle = VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "fixture")
        for (provider in listOf(NativeVideoProvider.INTERNET_ARCHIVE, NativeVideoProvider.NASA)) {
            val policy = registry.policy(provider)
            assertThat(policy.provider).isEqualTo(provider)
            assertThat(policy.formats).isEqualTo(setOf(NativeVideoFormat.PROGRESSIVE_MP4))
            assertThat(provider.formats).isEqualTo(setOf(NativeVideoFormat.PROGRESSIVE_MP4))
            assertThat(provider.categories).contains(provider.primaryCategory)
            assertThat(registry.policyForRecipeId(provider.recipeId)).isEqualTo(policy)
            assertThat(registry.adapter(provider).provider).isEqualTo(provider)
            assertWithMessage("$provider movie title").that(registry.supports(provider, movieTitle)).isTrue()
            assertWithMessage("$provider rejects tv").that(registry.supports(provider, tvTitle)).isFalse()
            assertWithMessage("$provider playback request")
                .that(registry.playbackRequest(provider, movieTitle))
                .isEqualTo(VideoRecipePlaybackRequest(provider.recipeId, movieTitle))
        }
    }

    @Test
    fun `expanded policies allow approved archive and nasa routes and deny off policy urls`() {
        val archive = NativeProviderPolicies.forProvider(NativeVideoProvider.INTERNET_ARCHIVE)
        assertThat(archive.allowsPageUrl(IA_SEARCH_URL)).isTrue()
        assertThat(archive.allowsPageUrl(IA_METADATA_URL)).isTrue()
        assertThat(archive.allowsPageUrl("https://archive.org/download/$IA_ID/$IA_FILE_NAME")).isFalse()
        assertThat(archive.allowsPlaybackUrl(IA_MEDIA_URL)).isTrue()
        assertThat(archive.allowsPlaybackUrl("https://dn790007.ca.archive.org/7/items/another_film/another_film.mp4"))
            .isTrue()
        assertThat(archive.allowsPlaybackUrl("https://archive.org/download/$IA_ID/$IA_FILE_NAME")).isFalse()
        assertThat(archive.allowsPlaybackUrl("https://ia801604.us.archive.org/12/items/$IA_ID/$IA_FILE_NAME?token=1"))
            .isFalse()
        assertThat(archive.allowsPlaybackUrl("https://evil.example/12/items/$IA_ID/$IA_FILE_NAME")).isFalse()
        assertThat(archive.allowsPlaybackUrl("https://ia801604.us.archive.org/12/items/$IA_ID/$IA_ID.m3u8"))
            .isFalse()

        val nasa = NativeProviderPolicies.forProvider(NativeVideoProvider.NASA)
        assertThat(nasa.allowsPageUrl(NASA_SEARCH_URL)).isTrue()
        assertThat(nasa.allowsPageUrl(NASA_ASSET_URL)).isTrue()
        assertThat(nasa.allowsPageUrl("https://images-api.nasa.gov/search/other")).isFalse()
        assertThat(nasa.allowsPlaybackUrl(NASA_MEDIA_URL)).isTrue()
        assertThat(nasa.allowsPlaybackUrl("https://images-assets.nasa.gov/video/$NASA_ID/${NASA_ID}~orig.mp4"))
            .isTrue()
        assertThat(nasa.allowsPlaybackUrl("https://images-assets.nasa.gov/video/$NASA_ID/${NASA_ID}~orig.mp4?token=1"))
            .isFalse()
        assertThat(nasa.allowsPlaybackUrl("https://images-assets.nasa.gov/image/$NASA_ID/${NASA_ID}~orig.mp4"))
            .isFalse()
        assertThat(nasa.allowsPlaybackUrl("https://evil.example/video/$NASA_ID/${NASA_ID}~medium.mp4"))
            .isFalse()

        assertThat(NativeProviderPolicies.forRecipeId(NativeVideoProvider.INTERNET_ARCHIVE.recipeId))
            .isEqualTo(archive)
        assertThat(NativeProviderPolicies.forRecipeId(NativeVideoProvider.NASA.recipeId))
            .isEqualTo(nasa)
        assertThat(isApprovedRecipePlaybackUrl(NativeVideoProvider.INTERNET_ARCHIVE.recipeId, IA_MEDIA_URL))
            .isTrue()
        assertThat(isApprovedRecipePlaybackUrl(NativeVideoProvider.INTERNET_ARCHIVE.recipeId, NASA_MEDIA_URL))
            .isFalse()
        assertThat(isApprovedRecipePlaybackUrl(NativeVideoProvider.NASA.recipeId, NASA_MEDIA_URL))
            .isTrue()
        assertThat(isApprovedRecipePlaybackUrl(NativeVideoProvider.NASA.recipeId, IA_MEDIA_URL))
            .isFalse()
    }

    @Test
    fun `explicit expanded discovery loads all providers once and caches new catalogs`() =
        runTest(dispatcher) {
            val fixtures =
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
            val fetcher = NativeFakeFetcher { _, url -> fixtures[url] }
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }
            val results = discovery.discoverAll(NativeVideoProviderRegistry.allProviders)

            assertThat(results).hasSize(14)
            assertThat(results.values.filterIsInstance<NativeCatalogResult.Loaded>()).hasSize(14)
            assertThat(fetcher.requests).hasSize(14)
            assertThat(discovery.cachedPage(NativeVideoProvider.INTERNET_ARCHIVE)?.provider)
                .isEqualTo(NativeVideoProvider.INTERNET_ARCHIVE)
            assertThat(discovery.cachedPage(NativeVideoProvider.NASA)?.provider)
                .isEqualTo(NativeVideoProvider.NASA)
            assertThat(discovery.cachedPage(NativeVideoProvider.NFB)?.provider)
                .isEqualTo(NativeVideoProvider.NFB)
            assertThat(discovery.discoverAll(NativeVideoProviderRegistry.allProviders)).hasSize(14)
            assertThat(fetcher.requests).hasSize(14)
        }

    @Test
    fun `online title selection can resolve archive catalog matches`() =
        runTest(dispatcher) {
            val fixtures =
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
            val fetcher = NativeFakeFetcher { _, url -> fixtures[url] }
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }
            val resolver = OnlineNativePlaybackResolver(discovery)

            val archiveTitle = OnlineTitle("ia-fixture", OnlineMediaKind.MOVIE, "Night of the Living Dead")
            val archiveResult = resolver.resolve(archiveTitle, null)
            assertThat(archiveResult.candidates.map { it.provider })
                .contains(NativeVideoProvider.INTERNET_ARCHIVE)
            assertThat(
                archiveResult.candidates
                    .single { it.provider == NativeVideoProvider.INTERNET_ARCHIVE }
                    .request,
            ).isEqualTo(
                VideoRecipePlaybackRequest(
                    recipeId = NativeVideoProvider.INTERNET_ARCHIVE.recipeId,
                    input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, IA_ID),
                    expectedContentId = IA_ID,
                ),
            )

            val nasaTitle = OnlineTitle("nasa-fixture", OnlineMediaKind.MOVIE, "Artemis Launch")
            val nasaResult = resolver.resolve(nasaTitle, null)
            assertThat(nasaResult.candidates.map { it.provider })
                .doesNotContain(NativeVideoProvider.NASA)
            assertThat(nasaResult.gaps.map { it.reason })
                .contains(OnlinePlaybackGapReason.CLIP_NOT_FULL_TITLE)
        }

    @Test
    fun `expanded registry search finds archive and nasa catalog entries`() =
        runTest(dispatcher) {
            val fetcher =
                NativeFakeFetcher { _, url ->
                    when (url) {
                        IA_SEARCH_URL -> IA_CATALOG_JSON
                        NASA_SEARCH_URL -> NASA_CATALOG_JSON
                        else -> null
                    }
                }

            val archive =
                NativeVideoProviderRegistry.search(
                    provider = NativeVideoProvider.INTERNET_ARCHIVE,
                    query = "Living",
                    fetcher = fetcher,
                    now = NATIVE_FIXED_NOW,
                )
            assertThat(archive).isInstanceOf(NativeProviderSearchResult.Loaded::class.java)
            assertThat((archive as NativeProviderSearchResult.Loaded).matches.map { it.primary.key })
                .containsExactly("7f3a9c2e5b41:$IA_ID")

            val nasa =
                NativeVideoProviderRegistry.search(
                    provider = NativeVideoProvider.NASA,
                    query = "Artemis",
                    fetcher = fetcher,
                    now = NATIVE_FIXED_NOW,
                )
            assertThat(nasa).isInstanceOf(NativeProviderSearchResult.Loaded::class.java)
            assertThat((nasa as NativeProviderSearchResult.Loaded).matches.map { it.primary.key })
                .containsExactly("2c8e4d9a6f13:$NASA_ID")
        }
}
