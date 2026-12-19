/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.time.Instant

class ArteNativeAdapterCompatibilityTest {
    @Test
    fun `direct provider episode validates data id language suffix and link`() =
        runBlocking<Unit> {
            val title = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, ARTE_COMPAT_PID)
            val body =
                arteCompatConfig(
                    dataId = "${ARTE_COMPAT_PID}_en",
                    providerId = ARTE_COMPAT_PID,
                    linkUrl = "https://www.arte.tv/en/videos/$ARTE_COMPAT_PID/machocracy-making-the-male/",
                )
            val fetcher = nativeFakeFetcher(arteCompatConfigUrl(ARTE_COMPAT_PID) to body)
            val resolved =
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.ARTE,
                    title,
                    fetcher,
                    now = arteCompatNow,
                )
            assertThat(resolved)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.ARTE,
                        input = title,
                        mediaUrl = ARTE_COMPAT_STREAM_URL,
                        format = NativeVideoFormat.HLS_FMP4,
                        isLive = false,
                        ephemeralUrl = true,
                    ),
                )
            assertThat(fetcher.requests)
                .containsExactly(NativeVideoProvider.ARTE.recipeId to arteCompatConfigUrl(ARTE_COMPAT_PID))
        }

    @Test
    fun `documented collection mapping resolves episode and keeps geo restriction`() =
        runBlocking {
            val title = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, ARTE_COMPAT_RC)
            val blockedBody =
                arteCompatConfig(
                    dataId = "${ARTE_COMPAT_EPISODE}_en",
                    providerId = ARTE_COMPAT_EPISODE,
                    linkUrl = "https://www.arte.tv/en/videos/$ARTE_COMPAT_EPISODE/dj-mehdi-made-in-france-1-6/",
                    collections = listOf(ARTE_COMPAT_RC, "RC-019508"),
                    restrictedArea = true,
                )
            val blockedFetcher = nativeFakeFetcher(arteCompatConfigUrl(ARTE_COMPAT_RC) to blockedBody)
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.ARTE,
                    title,
                    blockedFetcher,
                    now = arteCompatNow,
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.GEO_RESTRICTED))
            assertThat(blockedFetcher.requests)
                .containsExactly(NativeVideoProvider.ARTE.recipeId to arteCompatConfigUrl(ARTE_COMPAT_RC))

            val allowedBody =
                arteCompatConfig(
                    dataId = "${ARTE_COMPAT_EPISODE}_en",
                    providerId = ARTE_COMPAT_EPISODE,
                    linkUrl = "https://www.arte.tv/en/videos/$ARTE_COMPAT_EPISODE/dj-mehdi-made-in-france-1-6/",
                    collections = listOf(ARTE_COMPAT_RC, "RC-019508"),
                )
            val resolved =
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.ARTE,
                    title,
                    nativeFakeFetcher(arteCompatConfigUrl(ARTE_COMPAT_RC) to allowedBody),
                    now = arteCompatNow,
                )
            assertThat(resolved)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.ARTE,
                        input = title,
                        mediaUrl = ARTE_COMPAT_STREAM_URL,
                        format = NativeVideoFormat.HLS_FMP4,
                        isLive = false,
                        ephemeralUrl = true,
                    ),
                )
        }

    @Test
    fun `arbitrary episode identity mismatch is rejected`() =
        runBlocking {
            val collectionTitle = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, ARTE_COMPAT_RC)
            val providerTitle = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, ARTE_COMPAT_PID)
            val link =
                "https://www.arte.tv/en/videos/$ARTE_COMPAT_EPISODE/dj-mehdi-made-in-france-1-6/"
            val cases =
                listOf(
                    collectionTitle to
                        arteCompatConfig(
                            dataId = "${ARTE_COMPAT_EPISODE}_en",
                            providerId = ARTE_COMPAT_EPISODE,
                            linkUrl = link,
                            collections = listOf("RC-019508"),
                        ),
                    collectionTitle to
                        arteCompatConfig(
                            dataId = "${ARTE_COMPAT_EPISODE}_en",
                            providerId = ARTE_COMPAT_EPISODE,
                            linkUrl = link,
                        ),
                    providerTitle to
                        arteCompatConfig(
                            dataId = "${ARTE_COMPAT_EPISODE}_en",
                            providerId = ARTE_COMPAT_EPISODE,
                            linkUrl = link,
                            collections = listOf(ARTE_COMPAT_RC),
                        ),
                    collectionTitle to
                        arteCompatConfig(
                            dataId = "999999-000-A_en",
                            providerId = ARTE_COMPAT_EPISODE,
                            linkUrl = link,
                            collections = listOf(ARTE_COMPAT_RC),
                        ),
                    collectionTitle to
                        arteCompatConfig(
                            dataId = "${ARTE_COMPAT_EPISODE}_fr",
                            providerId = ARTE_COMPAT_EPISODE,
                            language = "en",
                            linkUrl = link,
                            collections = listOf(ARTE_COMPAT_RC),
                        ),
                    collectionTitle to
                        arteCompatConfig(
                            dataId = "${ARTE_COMPAT_EPISODE}_en",
                            providerId = ARTE_COMPAT_EPISODE,
                            linkUrl = "https://www.arte.tv/en/videos/999999-000-A/dj-mehdi-made-in-france-1-6/",
                            collections = listOf(ARTE_COMPAT_RC),
                        ),
                    collectionTitle to
                        arteCompatConfig(
                            dataId = "${ARTE_COMPAT_EPISODE}_en",
                            providerId = ARTE_COMPAT_EPISODE,
                            linkUrl = "https://evil.example/en/videos/$ARTE_COMPAT_EPISODE/dj-mehdi-made-in-france-1-6/",
                            collections = listOf(ARTE_COMPAT_RC),
                        ),
                )
            for ((title, body) in cases) {
                val routeId = (title as VideoRecipeInput.Title).titleId
                val fetcher = nativeFakeFetcher(arteCompatConfigUrl(routeId) to body)
                assertThat(
                    NativeVideoProviderRegistry.resolvePlayback(
                        NativeVideoProvider.ARTE,
                        title,
                        fetcher,
                        now = arteCompatNow,
                    ),
                ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))
                assertThat(fetcher.requests)
                    .containsExactly(NativeVideoProvider.ARTE.recipeId to arteCompatConfigUrl(routeId))
            }
        }

    @Test
    fun `mapped collection episode keeps embed age rights and host restrictions`() =
        runBlocking {
            val title = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, ARTE_COMPAT_RC)
            val validConfig = { copy: ArteCompatOverrides ->
                arteCompatConfig(
                    dataId = "${ARTE_COMPAT_EPISODE}_en",
                    providerId = ARTE_COMPAT_EPISODE,
                    linkUrl = "https://www.arte.tv/en/videos/$ARTE_COMPAT_EPISODE/dj-mehdi-made-in-france-1-6/",
                    collections = listOf(ARTE_COMPAT_RC),
                    allowEmbed = copy.allowEmbed,
                    restrictedArea = copy.restrictedArea,
                    ageRestriction = copy.ageRestriction,
                    rightsBegin = copy.rightsBegin,
                    rightsEnd = copy.rightsEnd,
                    streamUrl = copy.streamUrl,
                )
            }
            val cases =
                listOf(
                    ArteCompatOverrides(allowEmbed = false) to NativePlaybackFailure.EMBED_NOT_ALLOWED,
                    ArteCompatOverrides(restrictedArea = true) to NativePlaybackFailure.GEO_RESTRICTED,
                    ArteCompatOverrides(ageRestriction = "12") to NativePlaybackFailure.AGE_RESTRICTED,
                    ArteCompatOverrides(rightsBegin = "2026-12-01T00:00:00+00:00") to
                        NativePlaybackFailure.RIGHTS_WINDOW_CLOSED,
                    ArteCompatOverrides(rightsEnd = "2026-01-01T00:00:00+00:00") to
                        NativePlaybackFailure.RIGHTS_WINDOW_CLOSED,
                    ArteCompatOverrides(streamUrl = "https://evil.example/x.m3u8") to
                        NativePlaybackFailure.INVALID_RESPONSE,
                )
            for ((overrides, expected) in cases) {
                val fetcher = nativeFakeFetcher(arteCompatConfigUrl(ARTE_COMPAT_RC) to validConfig(overrides))
                assertThat(
                    NativeVideoProviderRegistry.resolvePlayback(
                        NativeVideoProvider.ARTE,
                        title,
                        fetcher,
                        now = arteCompatNow,
                    ),
                ).isEqualTo(NativePlaybackResolution.Failed(expected))
            }
        }

    private data class ArteCompatOverrides(
        val allowEmbed: Boolean = true,
        val restrictedArea: Boolean = false,
        val ageRestriction: String = "NONE",
        val rightsBegin: String = "2026-01-01T00:00:00+00:00",
        val rightsEnd: String = "2027-01-01T00:00:00+00:00",
        val streamUrl: String = ARTE_COMPAT_STREAM_URL,
    )

    private companion object {
        val arteCompatNow: Instant = Instant.parse("2026-06-01T00:00:00Z")
        const val ARTE_COMPAT_PID = "115532-000-A"
        const val ARTE_COMPAT_RC = "RC-025704"
        const val ARTE_COMPAT_EPISODE = "119468-001-A"
        const val ARTE_COMPAT_STREAM_URL =
            "https://manifest-arte.akamaized.net/api/manifest/v1/Generate/00000000-0000-0000-0000-000000000000/en/XQ/fixture.m3u8"

        fun arteCompatConfigUrl(routeId: String): String = "https://api.arte.tv/api/player/v2/config/en/$routeId"

        fun arteCompatConfig(
            dataId: String,
            providerId: String,
            title: String = "Synthetic ARTE Film",
            language: String? = "en",
            linkUrl: String? = null,
            collections: List<String>? = null,
            allowEmbed: Boolean = true,
            restrictedArea: Boolean = false,
            ageRestriction: String = "NONE",
            rightsBegin: String = "2026-01-01T00:00:00+00:00",
            rightsEnd: String = "2027-01-01T00:00:00+00:00",
            streamUrl: String = ARTE_COMPAT_STREAM_URL,
        ): String {
            val languageField = language?.let { ""","language":"$it"""" }.orEmpty()
            val linkField = linkUrl?.let { ""","link":{"url":"$it"}""" }.orEmpty()
            val collectionsField =
                collections
                    ?.let { values ->
                        val encoded = values.joinToString(",") { "\"$it\"" }
                        ""","stat":{"push":{"associatedCollections":[$encoded]}},""" +
                            """"serverSideTracking":{"associatedCollections":[$encoded]}"""
                    }.orEmpty()
            return """
                {"data":{"id":"$dataId","type":"ConfigPlayer","attributes":{
                  "metadata":{"providerId":"$providerId","title":"$title"$languageField$linkField},
                  "restriction":{"allowEmbed":$allowEmbed,"ageRestriction":"$ageRestriction",
                    "geoblocking":{"restrictedArea":$restrictedArea}},
                  "rights":{"begin":"$rightsBegin","end":"$rightsEnd"},
                  "streams":[{"url":"$streamUrl","mainQuality":true}]$collectionsField
                }}}
                """.trimIndent()
        }
    }
}
