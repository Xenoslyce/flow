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
class NativeVideoProviderInventoryTest {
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
    fun `entries and registry expose the same fourteen unique providers in stable order`() {
        val expected =
            listOf(
                NativeVideoProvider.UBU,
                NativeVideoProvider.DVIDS,
                NativeVideoProvider.NFAJ,
                NativeVideoProvider.CINEMATA,
                NativeVideoProvider.ARTE,
                NativeVideoProvider.OK_RU,
                NativeVideoProvider.TOKYVIDEO,
                NativeVideoProvider.B98,
                NativeVideoProvider.EASTERN_EUROPEAN_MOVIES,
                NativeVideoProvider.OTCS,
                NativeVideoProvider.INTERNET_ARCHIVE,
                NativeVideoProvider.NASA,
                NativeVideoProvider.NFB,
                NativeVideoProvider.FRAMATUBE,
            )
        assertThat(NativeVideoProvider.entries).isEqualTo(expected)
        assertThat(NativeVideoProvider.allProviders).isEqualTo(expected)
        assertThat(NativeVideoProviderRegistry.providers).isEqualTo(expected)
        assertThat(NativeVideoProviderRegistry.allProviders).isEqualTo(expected)
        assertThat(NativeVideoProviderRegistry.recipeIds.toList())
            .containsExactlyElementsIn(expected.map { it.recipeId })
            .inOrder()
        assertThat(expected).containsNoDuplicates()
        assertThat(expected.map { it.recipeId }).containsNoDuplicates()
        assertThat(expected.map { it.namespace }).containsNoDuplicates()
    }

    @Test
    fun `default discovery requests each provider once and refresh refetches only that provider`() =
        runTest(dispatcher) {
            val fetcher = NativeFakeFetcher { _, url -> catalogFixtures[url] }
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }

            val results = discovery.discoverAll()
            assertThat(results.keys).containsExactlyElementsIn(NativeVideoProvider.entries).inOrder()
            assertThat(fetcher.requests.map { it.first })
                .containsExactlyElementsIn(NativeVideoProvider.entries.map { it.recipeId })
            for (provider in NativeVideoProvider.entries) {
                assertThat(fetcher.requests.count { it.first == provider.recipeId }).isEqualTo(1)
                assertThat(discovery.cachedPage(provider)?.provider).isEqualTo(provider)
            }

            val requestsAfterInitial = fetcher.requests.size
            assertThat(discovery.discoverAll().keys)
                .containsExactlyElementsIn(NativeVideoProvider.entries)
                .inOrder()
            assertThat(fetcher.requests).hasSize(requestsAfterInitial)

            assertThat(discovery.refresh(NativeVideoProvider.INTERNET_ARCHIVE))
                .isInstanceOf(NativeCatalogResult.Loaded::class.java)
            assertThat(fetcher.requests).hasSize(requestsAfterInitial + 1)
            for (provider in NativeVideoProvider.entries) {
                val expectedCount = if (provider == NativeVideoProvider.INTERNET_ARCHIVE) 2 else 1
                assertThat(fetcher.requests.count { it.first == provider.recipeId }).isEqualTo(expectedCount)
            }
        }
}
