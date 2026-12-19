/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Test

class CinemataNativeAdapterCompatibilityTest {
    @Test
    fun `catalog keeps case preserving friendly slug alongside uid identity`() {
        val page = parseCinemataCatalogPage(cinemataCompatCatalogJson)
        assertThat(page.records.map { it.stableId })
            .containsExactly(
                "$CINEMATA_COMPAT_FRIENDLY~$CINEMATA_COMPAT_UID",
                CINEMATA_COMPAT_FALLBACK_UID,
            ).inOrder()
        val first = page.records.first()
        assertThat(first.key).isEqualTo("d134ede5d7fe:$CINEMATA_COMPAT_FRIENDLY~$CINEMATA_COMPAT_UID")
        assertThat(first.providerContentId).isEqualTo(CINEMATA_COMPAT_UID)
        assertThat(first.stableId).contains(CINEMATA_COMPAT_FRIENDLY)
    }

    @Test
    fun `detail uses exact friendly slug and verifies response uid separately`() =
        runBlocking {
            val detailUrl = "https://cinemata.org/api/v1/media/$CINEMATA_COMPAT_FRIENDLY"
            val title =
                VideoRecipeInput.Title(
                    VideoBrowseCategory.MOVIES,
                    "$CINEMATA_COMPAT_FRIENDLY~$CINEMATA_COMPAT_UID",
                )
            val fetcher =
                nativeFakeFetcher(
                    detailUrl to
                        cinemataCompatDetailJson(
                            uid = CINEMATA_COMPAT_UID,
                            masterFile = "/media/hls/$CINEMATA_COMPAT_UID_HEX/CaseToken/master.m3u8?v=fresh",
                        ),
                )
            val resolved = NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.CINEMATA, title, fetcher)
            assertThat(resolved)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.CINEMATA,
                        input = title,
                        mediaUrl =
                            "https://cinemata.org/media/hls/$CINEMATA_COMPAT_UID_HEX/CaseToken/master.m3u8?v=fresh",
                        format = NativeVideoFormat.HLS_TS,
                        isLive = false,
                        ephemeralUrl = true,
                    ),
                )
            assertThat(fetcher.requests)
                .containsExactly(NativeVideoProvider.CINEMATA.recipeId to detailUrl)

            val friendlyOnly =
                VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, CINEMATA_COMPAT_FRIENDLY)
            val friendlyFetcher =
                nativeFakeFetcher(
                    detailUrl to
                        cinemataCompatDetailJson(
                            uid = CINEMATA_COMPAT_UID,
                            masterFile = "/media/hls/$CINEMATA_COMPAT_UID_HEX/CaseToken/master.m3u8?v=fresh",
                        ),
                )
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.CINEMATA,
                    friendlyOnly,
                    friendlyFetcher,
                ),
            ).isEqualTo(
                NativePlaybackResolution.Ready(
                    provider = NativeVideoProvider.CINEMATA,
                    input = friendlyOnly,
                    mediaUrl =
                        "https://cinemata.org/media/hls/$CINEMATA_COMPAT_UID_HEX/CaseToken/master.m3u8?v=fresh",
                    format = NativeVideoFormat.HLS_TS,
                    isLive = false,
                    ephemeralUrl = true,
                ),
            )

            val mismatchedUid =
                nativeFakeFetcher(
                    detailUrl to
                        cinemataCompatDetailJson(
                            uid = CINEMATA_COMPAT_OTHER_UID,
                            masterFile = "/media/hls/$CINEMATA_COMPAT_OTHER_UID_HEX/Other/master.m3u8?v=fresh",
                        ),
                )
            assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.CINEMATA, title, mismatchedUid))
                .isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))
            val mismatchedMaster =
                nativeFakeFetcher(
                    detailUrl to
                        cinemataCompatDetailJson(
                            uid = CINEMATA_COMPAT_UID,
                            masterFile = "/media/hls/$CINEMATA_COMPAT_OTHER_UID_HEX/Other/master.m3u8?v=fresh",
                        ),
                )
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.CINEMATA,
                    friendlyOnly,
                    mismatchedMaster,
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))
        }

    @Test
    fun `cinemata keeps public access and open license gates`() =
        runBlocking {
            val detailUrl = "https://cinemata.org/api/v1/media/$CINEMATA_COMPAT_FRIENDLY"
            val title =
                VideoRecipeInput.Title(
                    VideoBrowseCategory.MOVIES,
                    "$CINEMATA_COMPAT_FRIENDLY~$CINEMATA_COMPAT_UID",
                )
            val cases =
                listOf(
                    cinemataCompatDetailJson(licenseUrl = null) to NativePlaybackFailure.LICENSE_NOT_ALLOWED,
                    cinemataCompatDetailJson(licenseUrl = "https://example.com/licenses/by/4.0") to
                        NativePlaybackFailure.LICENSE_NOT_ALLOWED,
                    cinemataCompatDetailJson(state = "private") to NativePlaybackFailure.NOT_PUBLIC,
                    cinemataCompatDetailJson(mediaType = "audio") to NativePlaybackFailure.NOT_PUBLIC,
                )
            for ((body, expected) in cases) {
                assertThat(
                    NativeVideoProviderRegistry.resolvePlayback(
                        NativeVideoProvider.CINEMATA,
                        title,
                        nativeFakeFetcher(detailUrl to body),
                    ),
                ).isEqualTo(NativePlaybackResolution.Failed(expected))
            }

            val untouched = NativeFakeFetcher { _, _ -> throw AssertionError("invalid id must not fetch") }
            val invalidIds =
                listOf(
                    "not-a-uid",
                    "$CINEMATA_COMPAT_FRIENDLY~not-a-uid",
                    "$CINEMATA_COMPAT_FRIENDLY~$CINEMATA_COMPAT_UID~extra",
                    "bad/token",
                )
            for (id in invalidIds) {
                assertThat(
                    NativeVideoProviderRegistry.resolvePlayback(
                        NativeVideoProvider.CINEMATA,
                        VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, id),
                        untouched,
                    ),
                ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID))
            }
            assertThat(untouched.requests).isEmpty()
        }

    private companion object {
        const val CINEMATA_COMPAT_UID = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
        const val CINEMATA_COMPAT_UID_HEX = "aaaaaaaabbbbccccddddeeeeeeeeeeee"
        const val CINEMATA_COMPAT_OTHER_UID = "bbbbbbbb-bbbb-cccc-dddd-eeeeeeeeeeee"
        const val CINEMATA_COMPAT_OTHER_UID_HEX = "bbbbbbbbbbbbccccddddeeeeeeeeeeee"
        const val CINEMATA_COMPAT_FALLBACK_UID = "cccccccc-cccc-cccc-cccc-cccccccccccc"
        const val CINEMATA_COMPAT_FRIENDLY = "CaSeToKeN9"
        val cinemataCompatCatalogJson =
            """
            {"results":[
              {"uid":"$CINEMATA_COMPAT_UID","friendly_token":"$CINEMATA_COMPAT_FRIENDLY",
               "title":"Synthetic Public Film","media_type":"video","state":"public",
               "duration":321,"author_name":"Synthetic Author"},
              {"uid":"dddddddd-dddd-dddd-dddd-dddddddddddd","friendly_token":"bad/token",
               "title":"Malformed Token","media_type":"video","state":"public","duration":10},
              {"uid":"$CINEMATA_COMPAT_FALLBACK_UID","title":"No Token Fallback",
               "media_type":"video","state":"public","duration":10}
            ]}
            """.trimIndent()

        fun cinemataCompatDetailJson(
            uid: String = CINEMATA_COMPAT_UID,
            licenseUrl: String? = "https://creativecommons.org/licenses/by-nc-nd/4.0",
            state: String = "public",
            mediaType: String = "video",
            masterFile: String = "/media/hls/$CINEMATA_COMPAT_UID_HEX/CaseToken/master.m3u8?v=fresh",
        ): String {
            val license = if (licenseUrl == null) "null" else """{"url":"$licenseUrl"}"""
            return """
                {"uid":"$uid","title":"Synthetic Public Film","media_type":"$mediaType","state":"$state",
                 "license_info":$license,
                 "hls_info":{"master_file":"$masterFile"}}
                """.trimIndent()
        }
    }
}
