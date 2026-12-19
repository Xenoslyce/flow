/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Test

class UbuNativeAdapterCompatibilityTest {
    @Test
    fun `artist page follows one exact same site film detail link`() =
        runBlocking {
            val title = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "aalto")
            val fetcher =
                nativeFakeFetcher(
                    UBU_COMPAT_PAGE_URL to ubuCompatArtistHtml,
                    UBU_COMPAT_DETAIL_URL to ubuCompatDetailHtml,
                )
            val resolved = NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.UBU, title, fetcher)
            assertThat(resolved)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.UBU,
                        input = title,
                        mediaUrl = UBU_COMPAT_SOURCE_URL,
                        format = NativeVideoFormat.HLS_TS,
                        isLive = false,
                    ),
                )
            assertThat(fetcher.requests)
                .containsExactly(
                    NativeVideoProvider.UBU.recipeId to UBU_COMPAT_PAGE_URL,
                    NativeVideoProvider.UBU.recipeId to UBU_COMPAT_DETAIL_URL,
                ).inOrder()
        }

    @Test
    fun `ambiguous or off identity detail links are rejected without guessing`() =
        runBlocking {
            val title = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "aalto")
            val cases =
                listOf(
                    """
                    <html><body>
                      <a href="aalto_part_one.html">Part One</a>
                      <a href="aalto_part_two.html">Part Two</a>
                    </body></html>
                    """.trimIndent(),
                    """<html><body><a href="other_film.html">Other Film</a></body></html>""",
                    """<html><body><a href="https://evil.example/film/aalto_technology.html">Off Site</a></body></html>""",
                )
            for (html in cases) {
                val fetcher = nativeFakeFetcher(UBU_COMPAT_PAGE_URL to html)
                assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.UBU, title, fetcher))
                    .isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))
                assertThat(fetcher.requests)
                    .containsExactly(NativeVideoProvider.UBU.recipeId to UBU_COMPAT_PAGE_URL)
            }

            val noSecondHop =
                nativeFakeFetcher(
                    UBU_COMPAT_PAGE_URL to ubuCompatArtistHtml,
                    UBU_COMPAT_DETAIL_URL to """<html><body><a href="aalto_technology_part2.html">Next</a></body></html>""",
                )
            assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.UBU, title, noSecondHop))
                .isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))
            assertThat(noSecondHop.requests)
                .containsExactly(
                    NativeVideoProvider.UBU.recipeId to UBU_COMPAT_PAGE_URL,
                    NativeVideoProvider.UBU.recipeId to UBU_COMPAT_DETAIL_URL,
                ).inOrder()
        }

    @Test
    fun `ubu policy allows verified hls segments only on the exact approved origin`() {
        val policy = NativeVideoProviderRegistry.policy(NativeVideoProvider.UBU)
        assertThat(policy.allowsPlaybackUrl("https://ubu-mirror.ch/hls/900001/master.m3u8")).isTrue()
        assertThat(policy.allowsPlaybackUrl("https://ubu-mirror.ch/hls/900001/seg-00001.ts")).isTrue()
        assertThat(policy.allowsPlaybackUrl("https://ubu-mirror.ch/hls/900001/init.mp4")).isFalse()
        assertThat(policy.allowsPlaybackUrl("https://evil.example/hls/900001/seg-00001.ts")).isFalse()
        assertThat(policy.allowsPlaybackUrl("https://ubu-mirror.ch/hls/900001/seg-00001.ts?token=1")).isFalse()
        assertThat(policy.allowsPlaybackUrl("https://user:pass@ubu-mirror.ch/hls/900001/seg-00001.ts")).isFalse()
    }

    private companion object {
        const val UBU_COMPAT_PAGE_URL = "https://ubu.com/film/aalto.html"
        const val UBU_COMPAT_DETAIL_URL = "https://ubu.com/film/aalto_technology.html"
        const val UBU_COMPAT_SOURCE_URL = "https://ubu-mirror.ch/hls/900001/master.m3u8"
        val ubuCompatArtistHtml =
            """
            <html><body>
              <a href="../film/index.html">Film</a>
              <a href="aalto.html">Alvar Aalto</a>
              <a href="aalto_technology.html">Alvar Aalto - Technology and Nature</a>
              <a href="other_film.html">Other</a>
            </body></html>
            """.trimIndent()
        val ubuCompatDetailHtml =
            """
            <html><body>
              <video controls><source src="$UBU_COMPAT_SOURCE_URL" type="application/x-mpegURL"></video>
            </body></html>
            """.trimIndent()
    }
}
