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
