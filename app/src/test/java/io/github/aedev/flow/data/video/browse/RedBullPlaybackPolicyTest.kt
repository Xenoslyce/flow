/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import android.app.Application
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import com.google.common.truth.Truth.assertThat
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.Collections

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RedBullPlaybackPolicyTest {
    @Test
    fun `red bull playback policy accepts only verified nested origins and path prefixes`() {
        val allowed =
            listOf(
                "https://play.redbull.com/main/v1/rbtv/en/us/personal_computer/http/rrn:content:videos:abc.m3u8",
                "https://play.redbull.com/hls/segment.ts",
                "https://cs.liiift.io/v1/RBMN/pd/playout/asset/init.mp4",
                "https://cs.liiift.io/v1/RBMN/pd/playout/asset/segment-1.m4s",
                "https://rbmn-live.akamaized.net/hls/live/123/segment-1.ts",
            )
        for (url in allowed) {
            assertThat(isApprovedRecipePlaybackUrl(AnantPlayRecipeCatalog.RECIPE_RED_BULL, url)).isTrue()
        }

        val blocked =
            listOf(
                "http://cs.liiift.io/v1/RBMN/pd/playout/asset/segment-1.m4s",
                "https://cs.liiift.io:8443/v1/RBMN/pd/playout/asset/segment-1.m4s",
                "https://user:pass@cs.liiift.io/v1/RBMN/pd/playout/asset/segment-1.m4s",
                "https://cs.liiift.io/v1/RBMN/pd/other/segment-1.m4s",
                "https://cs.liiift.io/v1/RBMN/pd/playout/../other/segment-1.m4s",
                "https://cs.liiift.io.evil.example/v1/RBMN/pd/playout/asset/segment-1.m4s",
                "https://evil.example/v1/RBMN/pd/playout/asset/segment-1.m4s",
                "https://rbmn-live.akamaized.net/hls/other/segment-1.ts",
                "https://rbmn-live.akamaized.net/hls/live-evil/segment-1.ts",
                "https://rbmn-live.akamaized.net:8443/hls/live/123/segment-1.ts",
                "https://play.redbull.com.evil.example/main/v1/rbtv/en/us/http/segment.ts",
            )
        for (url in blocked) {
            assertThat(isApprovedRecipePlaybackUrl(AnantPlayRecipeCatalog.RECIPE_RED_BULL, url)).isFalse()
        }

        assertThat(
            isApprovedRecipePlaybackUrl(
                AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                "https://cs.liiift.io/v1/RBMN/pd/playout/asset/segment-1.m4s",
            ),
        ).isFalse()
        assertThat(
            isApprovedRecipePlaybackUrl(
                AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE,
                "https://rbmn-live.akamaized.net/hls/live/123/segment-1.ts",
            ),
        ).isFalse()
    }

    @Test
    fun `red bull playback data source opens approved init and media segments and rejects others`() {
        val fake = FakeTransport(body = "media-bytes")
        val factory =
            strictRecipePlaybackDataSourceFactory(AnantPlayRecipeCatalog.RECIPE_RED_BULL) {
                addInterceptor(fake)
            }
        val allowed =
            listOf(
                "https://play.redbull.com/main/v1/rbtv/en/us/personal_computer/http/rrn:content:videos:abc.m3u8",
                "https://cs.liiift.io/v1/RBMN/pd/playout/asset/init.mp4",
                "https://cs.liiift.io/v1/RBMN/pd/playout/asset/segment-1.m4s",
                "https://rbmn-live.akamaized.net/hls/live/123/segment-1.ts",
            )
        for (url in allowed) {
            val source = factory.createDataSource()
            try {
                assertThat(source.open(DataSpec(Uri.parse(url)))).isEqualTo("media-bytes".length.toLong())
            } finally {
                source.close()
            }
        }
        assertThat(fake.urls).containsExactlyElementsIn(allowed).inOrder()

        val beforeBlocked = fake.urls.size
        val blocked =
            listOf(
                "https://cs.liiift.io/v1/RBMN/pd/other/segment-1.m4s",
                "https://rbmn-live.akamaized.net/hls/other/segment-1.ts",
                "https://evil.example/v1/RBMN/pd/playout/asset/init.mp4",
                "http://cs.liiift.io/v1/RBMN/pd/playout/asset/init.mp4",
                "https://cs.liiift.io:8443/v1/RBMN/pd/playout/asset/init.mp4",
                "https://user:pass@cs.liiift.io/v1/RBMN/pd/playout/asset/init.mp4",
            )
        for (url in blocked) {
            val source = factory.createDataSource()
            val error = runCatching { source.open(DataSpec(Uri.parse(url))) }.exceptionOrNull()
            assertThat(error).isInstanceOf(IOException::class.java)
            runCatching { source.close() }
        }
        assertThat(fake.urls).hasSize(beforeBlocked)

        for (header in listOf("Authorization" to "Bearer secret", "Cookie" to "session=secret")) {
            val source = factory.createDataSource()
            val credentialed =
                DataSpec
                    .Builder()
                    .setUri(Uri.parse("https://cs.liiift.io/v1/RBMN/pd/playout/asset/init.mp4"))
                    .setHttpRequestHeaders(mapOf(header))
                    .build()
            val error = runCatching { source.open(credentialed) }.exceptionOrNull()
            assertThat(error).isInstanceOf(IOException::class.java)
            runCatching { source.close() }
        }
        assertThat(fake.urls).hasSize(beforeBlocked)

        val redirectFake = FakeTransport(code = 302, location = "https://evil.example/segment.m4s")
        val redirectFactory =
            strictRecipePlaybackDataSourceFactory(AnantPlayRecipeCatalog.RECIPE_RED_BULL) {
                addInterceptor(redirectFake)
            }
        val redirectSource = redirectFactory.createDataSource()
        val redirectError =
            runCatching {
                redirectSource.open(DataSpec(Uri.parse("https://cs.liiift.io/v1/RBMN/pd/playout/asset/init.mp4")))
            }.exceptionOrNull()
        assertThat(redirectError).isInstanceOf(IOException::class.java)
        runCatching { redirectSource.close() }
        assertThat(redirectFake.urls)
            .containsExactly("https://cs.liiift.io/v1/RBMN/pd/playout/asset/init.mp4")
    }

    private class FakeTransport(
        private val code: Int = 200,
        private val location: String? = null,
        private val body: String = "{}",
    ) : Interceptor {
        val urls = Collections.synchronizedList(mutableListOf<String>())

        override fun intercept(chain: Interceptor.Chain): Response {
            val request: Request = chain.request()
            urls += request.url.toString()
            val bytes = body.toByteArray()
            val builder =
                Response
                    .Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("fake")
                    .header("Content-Length", bytes.size.toString())
                    .body(body.toResponseBody("video/mp4".toMediaType()))
            if (location != null) builder.header("Location", location)
            return builder.build()
        }
    }
}
