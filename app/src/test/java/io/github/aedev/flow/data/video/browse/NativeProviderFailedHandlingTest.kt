/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import java.util.Collections

class NativeProviderFailedHandlingTest {
    @Test
    fun `b98 real series-folder mp4 route resolves with catalog title and vod format`() {
        val catalogHtml =
            """
            <html><body>
              <a class="card" href="/video/mystery-mask-mix-up/">
                <span class="art"><span class="len">22:11</span></span>
                <span class="t">Mystery Mask Mix-Up</span>
                <span class="s">Scooby-Doo, Where Are You!</span>
              </a>
            </body></html>
            """
        val page = parseB98CatalogPage(catalogHtml)
        val record = page.records.single()
        assertThat(record.key).isEqualTo("e9019bee9e27:mystery-mask-mix-up")
        assertThat(record.title).isEqualTo("Mystery Mask Mix-Up")
        assertThat(record.channelName).isEqualTo("Scooby-Doo, Where Are You!")
        assertThat(record.showTitle).isEqualTo("Scooby-Doo, Where Are You!")
        assertThat(record.kind).isEqualTo(ProviderMediaKind.EPISODE)
        assertThat(record.format).isEqualTo(VideoEntryFormat.ORIGINAL_VOD)
        assertThat(record.durationSeconds).isEqualTo(1331)

        val pageUrl = "https://www.b98.tv/video/mystery-mask-mix-up/"
        val mediaUrl = "https://www.b98.tv/scooby-doo-where-are-you/mystery-mask-mix-up.mp4"
        val jsonLd =
            """
            <html><body>
              <script type="application/ld+json">{"@context":"https://schema.org","@type":"VideoObject","contentUrl":"$mediaUrl"}</script>
            </body></html>
            """
        val input = VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "mystery-mask-mix-up")
        val resolved =
            runBlocking {
                NativeVideoProviderRegistry.resolvePlayback(
                    provider = NativeVideoProvider.B98,
                    input = input,
                    fetcher = nativeFakeFetcher(pageUrl to jsonLd),
                    now = NATIVE_FIXED_NOW,
                )
            }
        assertThat(resolved)
            .isEqualTo(
                NativePlaybackResolution.Ready(
                    provider = NativeVideoProvider.B98,
                    input = input,
                    mediaUrl = mediaUrl,
                    format = NativeVideoFormat.PROGRESSIVE_MP4,
                    isLive = false,
                ),
            )

        val fallbackHtml = """<html><body><video src="$mediaUrl"></video></body></html>"""
        val fallback =
            runBlocking {
                NativeVideoProviderRegistry.resolvePlayback(
                    provider = NativeVideoProvider.B98,
                    input = input,
                    fetcher = nativeFakeFetcher(pageUrl to fallbackHtml),
                    now = NATIVE_FIXED_NOW,
                )
            }
        assertThat(fallback).isEqualTo(resolved)
    }

    @Test
    fun `b98 playback policy accepts real series folders and rejects queries deeper paths and other hosts`() {
        val policy = NativeProviderPolicies.forProvider(NativeVideoProvider.B98)
        val allowed =
            listOf(
                B98_MP4_URL,
                "https://www.b98.tv/scooby-doo-where-are-you/mystery-mask-mix-up.mp4",
                "https://www.b98.tv/the-scooby-doo-show/the-spooky-case-of-the-grand-prix-race.mp4",
                "https://www.b98.tv/video/Whats-New-Scooby-Doo-A-Scooby-Doo-Christmas.mp4",
            )
        for (url in allowed) {
            assertThat(policy.allowsPlaybackUrl(url)).isTrue()
        }
        assertThat(policy.allowsPageUrl("https://www.b98.tv/video/mystery-mask-mix-up/")).isTrue()

        val denied =
            listOf(
                "https://www.b98.tv/scooby-doo-where-are-you/mystery-mask-mix-up.mp4?token=1",
                "https://www.b98.tv/scooby-doo-where-are-you/extra/mystery-mask-mix-up.mp4",
                "https://www.b98.tv/scooby-doo-where-are-you/mystery-mask-mix-up.m3u8",
                "https://www.b98.tv/mystery-mask-mix-up.mp4",
                "https://evil.example/scooby-doo-where-are-you/mystery-mask-mix-up.mp4",
                "http://www.b98.tv/scooby-doo-where-are-you/mystery-mask-mix-up.mp4",
            )
        for (url in denied) {
            assertThat(policy.allowsPlaybackUrl(url)).isFalse()
        }
    }

    @Test
    fun `okru login redirects are rejected without following and map to login requirement`() {
        val policy = NativeProviderPolicies.forProvider(NativeVideoProvider.OK_RU)
        val redirectFake = FakeTransport(code = 302, location = "https://login.vk.ru/?act=autologin")
        val client =
            strictVideoRecipeHttpClientBuilder()
                .addInterceptor(StrictRecipeRequestInterceptor(policy::allowsPageUrl))
                .addInterceptor(redirectFake)
                .build()
        val error =
            runCatching {
                client.newCall(Request.Builder().url(OKRU_PAGE_URL).build()).execute().close()
            }.exceptionOrNull()
        assertThat(error).isInstanceOf(RecipePageLoginRequiredException::class.java)
        assertThat(error).isInstanceOf(VideoRecipeRequestBlockedException::class.java)
        assertThat(redirectFake.urls).containsExactly(OKRU_PAGE_URL)

        val otherRedirectFake = FakeTransport(code = 302, location = "https://evil.example/login")
        val otherClient =
            strictVideoRecipeHttpClientBuilder()
                .addInterceptor(StrictRecipeRequestInterceptor(policy::allowsPageUrl))
                .addInterceptor(otherRedirectFake)
                .build()
        val otherError =
            runCatching {
                otherClient.newCall(Request.Builder().url(OKRU_PAGE_URL).build()).execute().close()
            }.exceptionOrNull()
        assertThat(otherError).isInstanceOf(VideoRecipeRequestBlockedException::class.java)
        assertThat(otherError).isNotInstanceOf(RecipePageLoginRequiredException::class.java)
        assertThat(otherRedirectFake.urls).containsExactly(OKRU_PAGE_URL)

        val loginFetcher = NativeFakeFetcher { _, _ -> throw RecipePageLoginRequiredException() }
        runBlocking {
            assertThat(NativeVideoProviderRegistry.loadCatalog(NativeVideoProvider.OK_RU, loginFetcher, NATIVE_FIXED_NOW))
                .isEqualTo(NativeCatalogResult.Failed(ProviderCatalogFailure.REFUSED))
            val okRuTitle = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, OKRU_ID)
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.OK_RU,
                    okRuTitle,
                    loginFetcher,
                    NATIVE_FIXED_NOW,
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.REFUSED))
        }
    }

    @Test
    fun `okru manifest scan skips decoy markers and large unrelated page prefixes`() {
        val prefix = "&amp;".repeat(300_000)
        val decoy = """<script>const hlsManifestUrl = buildManifest();</script>"""
        val page = prefix + decoy + okRuPageHtml()
        assertThat(extractOkRuManifestUrl(page)).isEqualTo(OKRU_MANIFEST_URL)
        assertThat(extractOkRuManifestUrl(prefix + decoy)).isNull()
    }

    private class FakeTransport(
        private val code: Int,
        private val location: String? = null,
    ) : Interceptor {
        val urls = Collections.synchronizedList(mutableListOf<String>())

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            urls += request.url.toString()
            val bytes = "{}".toByteArray()
            val builder =
                Response
                    .Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("fake")
                    .header("Content-Length", bytes.size.toString())
                    .body("{}".toResponseBody("text/html".toMediaType()))
            if (location != null) builder.header("Location", location)
            return builder.build()
        }
    }
}
