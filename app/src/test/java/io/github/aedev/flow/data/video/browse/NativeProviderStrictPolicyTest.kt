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
import okhttp3.OkHttpClient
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
class NativeProviderStrictPolicyTest {
    @Test
    fun `native policies allow hls ts and mp4 subresources only on approved hosts and shapes`() {
        val allowed =
            mapOf(
                NativeVideoProvider.UBU to
                    listOf(
                        UBU_SOURCE_URL,
                        "https://ubu-mirror.ch/hls/123456/segment-00001.ts",
                    ),
                NativeVideoProvider.DVIDS to
                    listOf(
                        DVIDS_HLS_URL,
                        DVIDS_MP4_URL,
                        "https://d34w7g4gy10iej.cloudfront.net/video/2612/DOD_1/segment.ts",
                    ),
                NativeVideoProvider.NFAJ to
                    listOf(
                        NFAJ_MASTER_URL,
                        "https://h10.cs.nii.ac.jp/stream/nfc/$NFAJ_HASH/hls/auto/seg-1.ts",
                    ),
                NativeVideoProvider.CINEMATA to
                    listOf(
                        CINEMATA_MASTER_URL,
                        "https://cinemata.org/media/hls/1111/fixture/seg-1.ts?v=fixture",
                    ),
                NativeVideoProvider.ARTE to
                    listOf(
                        ARTE_STREAM_URL,
                        "https://arte-cmafhls.akamaized.net/am/cmaf/fixture/index.m3u8?token=1",
                        "https://arte-cmafhls.akamaized.net/am/cmaf/fixture/init.mp4?token=1",
                        "https://arte-cmafhls.akamaized.net/am/cmaf/fixture/seg.ts?token=1",
                    ),
                NativeVideoProvider.OK_RU to
                    listOf(
                        OKRU_MANIFEST_URL,
                        "https://ok6-3.vkuser.net/123/abc/video.m3u8?token=1",
                        "https://ok6-3.vkuser.net/123/abc/seg-1.ts?token=1",
                    ),
                NativeVideoProvider.TOKYVIDEO to
                    listOf(
                        TOKY_MP4_URL,
                        "https://cdnst96.tokyvideo.com/videos/862/862920/mp4/other.mp4?token=1",
                    ),
                NativeVideoProvider.B98 to
                    listOf(
                        B98_MP4_URL,
                        "https://www.b98.tv/video/another.mp4",
                    ),
                NativeVideoProvider.EASTERN_EUROPEAN_MOVIES to
                    listOf(
                        EEM_MEDIA_URL,
                        "https://vcdn.easterneuropeanmovies.com/media=hlsA/EEM/753.mp4",
                    ),
                NativeVideoProvider.OTCS to
                    listOf(
                        OTCS_STREAM_URL,
                        "https://otcs.minuspoint.com/hls/0/segment-1.ts",
                    ),
                NativeVideoProvider.INTERNET_ARCHIVE to
                    listOf(
                        IA_MEDIA_URL,
                        "https://dn790007.ca.archive.org/7/items/another_film/another_film.mp4",
                    ),
                NativeVideoProvider.NASA to
                    listOf(
                        NASA_MEDIA_URL,
                        "https://images-assets.nasa.gov/video/$NASA_ID/${NASA_ID}~orig.mp4",
                    ),
                NativeVideoProvider.NFB to
                    listOf(
                        NFB_HLS_URL,
                        NFB_VARIANT_URL,
                        NFB_SEGMENT_URL,
                    ),
                NativeVideoProvider.FRAMATUBE to
                    listOf(
                        FRAMATUBE_HLS_URL,
                        FRAMATUBE_MP4_URL,
                        FRAMATUBE_MP4_HD_URL,
                        "https://media.tube.tchncs.de/streaming-playlists/hls/$FRAMATUBE_VIDEO_ID/seg-1.ts",
                    ),
            )
        val denied =
            mapOf(
                NativeVideoProvider.UBU to
                    listOf(
                        "https://ubu-mirror.ch/hls/123456/master.m3u8?token=1",
                        "https://evil.example/hls/123456/master.m3u8",
                    ),
                NativeVideoProvider.DVIDS to
                    listOf(
                        "https://d34w7g4gy10iej.cloudfront.net/video/2612/DOD_1/x.m3u8?token=1",
                        "https://evil.example/video/x.mp4",
                    ),
                NativeVideoProvider.NFAJ to
                    listOf(
                        "https://h10.cs.nii.ac.jp/stream/nfc/$NFAJ_HASH/hls/auto/master.m3u8?token=1",
                        "https://h10.cs.nii.ac.jp/other/master.m3u8",
                    ),
                NativeVideoProvider.CINEMATA to
                    listOf(
                        "https://evil.example/media/hls/1111/fixture/master.m3u8",
                        "https://cinemata.org/other/master.m3u8",
                    ),
                NativeVideoProvider.ARTE to
                    listOf(
                        "https://manifest-arte.akamaized.net/api/manifest/v1/Generate/x/en/x.m3u8?token=1",
                        "https://arte-cmafhls.akamaized.net/other/x.m3u8",
                    ),
                NativeVideoProvider.OK_RU to
                    listOf(
                        "https://vd526.okcdn.ru/x.m3u8?token=1",
                        "https://ok6-3.vkuser.net/video",
                        "https://login.vk.ru/?act=autologin",
                    ),
                NativeVideoProvider.TOKYVIDEO to
                    listOf(
                        "https://cdnst96.tokyvideo.com/other/x.mp4",
                        "https://evil.example/videos/x.mp4?token=1",
                    ),
                NativeVideoProvider.B98 to
                    listOf(
                        "https://www.b98.tv/video/x.mp4?token=1",
                        "https://evil.example/video/x.mp4",
                    ),
                NativeVideoProvider.EASTERN_EUROPEAN_MOVIES to
                    listOf(
                        "https://ip396431322.ahcdn.com/hls/token/seg.ts",
                        "https://vcdn2.easterneuropeanmovies.com/media=hlsA/EEM/753.mp4",
                    ),
                NativeVideoProvider.OTCS to
                    listOf(
                        "https://otcs.minuspoint.com/hls/1/stream.m3u8",
                        "http://otcs.minuspoint.com/hls/0/stream.m3u8",
                    ),
                NativeVideoProvider.INTERNET_ARCHIVE to
                    listOf(
                        "https://archive.org/download/$IA_ID/$IA_FILE_NAME",
                        "https://ia801604.us.archive.org/12/items/$IA_ID/$IA_FILE_NAME?token=1",
                    ),
                NativeVideoProvider.NASA to
                    listOf(
                        "https://images-assets.nasa.gov/image/$NASA_ID/${NASA_ID}~medium.mp4",
                        "https://evil.example/video/$NASA_ID/${NASA_ID}~medium.mp4",
                    ),
                NativeVideoProvider.NFB to
                    listOf(
                        "https://evil.example/hls/$NFB_HLS_DIR/$NFB_HLS_DIR.m3u8",
                        "http://d3acx5b8mnvbua.cloudfront.net/hls/$NFB_HLS_DIR/$NFB_HLS_DIR.m3u8",
                        "https://user:pass@d3acx5b8mnvbua.cloudfront.net/hls/$NFB_HLS_DIR/$NFB_HLS_DIR.m3u8",
                        "https://d3acx5b8mnvbua.cloudfront.net/other/$NFB_HLS_DIR.m3u8",
                        "https://d3acx5b8mnvbua.cloudfront.net/hls/$NFB_HLS_DIR/$NFB_HLS_DIR.mp4",
                    ),
                NativeVideoProvider.FRAMATUBE to
                    listOf(
                        "https://evil.example/streaming-playlists/hls/$FRAMATUBE_VIDEO_ID/master.m3u8",
                        "https://media.tube.tchncs.de/streaming-playlists/hls/$FRAMATUBE_VIDEO_ID/master.m3u8?token=1",
                        "https://media.tube.tchncs.de/other/$FRAMATUBE_VIDEO_ID.mp4",
                        "http://media.tube.tchncs.de/videos/$FRAMATUBE_VIDEO_ID-480.mp4",
                    ),
            )
        for (provider in NativeVideoProvider.entries) {
            val policy = NativeVideoProviderRegistry.policy(provider)
            assertThat(policy.allowsPageUrl("http://example.invalid/")).isFalse()
            for (url in allowed.getValue(provider)) {
                assertThat(NativeProviderPolicies.forRecipeId(provider.recipeId)).isEqualTo(policy)
                assertThat(runCatching { require(policy.allowsPlaybackUrl(url)) }.isSuccess)
                    .isTrue()
            }
            for (url in denied.getValue(provider)) {
                assertThat(runCatching { require(policy.allowsPlaybackUrl(url)) }.isSuccess)
                    .isFalse()
            }
        }
    }

    @Test
    fun `native strict playback data source enforces every provider allowlist and rejects cross provider urls`() {
        val samples =
            mapOf(
                NativeVideoProvider.UBU.recipeId to UBU_SOURCE_URL,
                NativeVideoProvider.DVIDS.recipeId to DVIDS_HLS_URL,
                NativeVideoProvider.NFAJ.recipeId to NFAJ_MASTER_URL,
                NativeVideoProvider.CINEMATA.recipeId to CINEMATA_MASTER_URL,
                NativeVideoProvider.ARTE.recipeId to ARTE_STREAM_URL,
                NativeVideoProvider.OK_RU.recipeId to OKRU_MANIFEST_URL,
                NativeVideoProvider.TOKYVIDEO.recipeId to TOKY_MP4_URL,
                NativeVideoProvider.B98.recipeId to B98_MP4_URL,
                NativeVideoProvider.EASTERN_EUROPEAN_MOVIES.recipeId to EEM_MEDIA_URL,
                NativeVideoProvider.OTCS.recipeId to OTCS_STREAM_URL,
                NativeVideoProvider.NFB.recipeId to NFB_HLS_URL,
                NativeVideoProvider.FRAMATUBE.recipeId to FRAMATUBE_HLS_URL,
            )
        for ((recipeId, allowedUrl) in samples) {
            val fake = FakeTransport(body = "bytes")
            val factory = strictRecipePlaybackDataSourceFactory(recipeId) { addInterceptor(fake) }
            val allowed = factory.createDataSource()
            try {
                assertThat(allowed.open(DataSpec(Uri.parse(allowedUrl)))).isEqualTo(5L)
            } finally {
                allowed.close()
            }
            assertThat(fake.urls).containsExactly(allowedUrl)

            val foreignUrl = samples.entries.first { it.key != recipeId }.value
            val blocked = factory.createDataSource()
            val error =
                runCatching {
                    blocked.open(DataSpec(Uri.parse(foreignUrl)))
                }.exceptionOrNull()
            assertThat(error).isInstanceOf(IOException::class.java)
            runCatching { blocked.close() }
            assertThat(fake.urls).containsExactly(allowedUrl)
        }
        val unknown = runCatching { strictRecipePlaybackDataSourceFactory("unknown") }.exceptionOrNull()
        assertThat(unknown).isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `native page policy rejects login redirects ambient credentials and unapproved fetches`() {
        val okPolicy = NativeProviderPolicies.forProvider(NativeVideoProvider.OK_RU)
        assertThat(okPolicy.allowsPageUrl(OKRU_PAGE_URL)).isTrue()
        assertThat(okPolicy.allowsPageUrl("https://login.vk.ru/?act=autologin")).isFalse()

        val redirectFake = FakeTransport(code = 302, location = "https://login.vk.ru/?act=autologin")
        val pageClient =
            strictVideoRecipeHttpClientBuilder()
                .addInterceptor(StrictRecipeRequestInterceptor(okPolicy::allowsPageUrl))
                .addInterceptor(redirectFake)
                .build()
        val redirectError =
            runCatching {
                pageClient.newCall(Request.Builder().url(OKRU_PAGE_URL).build()).execute().close()
            }.exceptionOrNull()
        assertThat(redirectError).isInstanceOf(VideoRecipeRequestBlockedException::class.java)
        assertThat(redirectFake.urls).containsExactly(OKRU_PAGE_URL)

        val credentialFake = FakeTransport()
        val credentialClient: OkHttpClient =
            strictVideoRecipeHttpClientBuilder()
                .addInterceptor(StrictRecipeRequestInterceptor(okPolicy::allowsPageUrl))
                .addInterceptor(credentialFake)
                .build()
        val credentialed =
            listOf(
                "Authorization" to "Bearer secret",
                "Proxy-Authorization" to "Basic secret",
                "Cookie" to "session=secret",
            )
        for ((name, value) in credentialed) {
            val request =
                Request
                    .Builder()
                    .url(OKRU_PAGE_URL)
                    .header(name, value)
                    .build()
            val error =
                runCatching {
                    credentialClient.newCall(request).execute().close()
                }.exceptionOrNull()
            assertThat(error).isInstanceOf(VideoRecipeRequestBlockedException::class.java)
        }
        assertThat(credentialFake.urls).isEmpty()

        val playbackRedirectFake = FakeTransport(code = 302, location = "https://login.vk.ru/")
        val factory =
            strictRecipePlaybackDataSourceFactory(NativeVideoProvider.OK_RU.recipeId) {
                addInterceptor(playbackRedirectFake)
            }
        val source = factory.createDataSource()
        val playbackError =
            runCatching {
                source.open(DataSpec(Uri.parse(OKRU_MANIFEST_URL)))
            }.exceptionOrNull()
        runCatching { source.close() }
        assertThat(playbackError).isInstanceOf(IOException::class.java)
        assertThat(playbackRedirectFake.urls).containsExactly(OKRU_MANIFEST_URL)

        val fetcher = NativeVideoProviderRegistry.strictPageFetcher
        assertThat(
            runCatching { fetcher.fetch(UBU_CATALOG_URL) }.exceptionOrNull(),
        ).isInstanceOf(RecipePageInvalidException::class.java)
        assertThat(
            runCatching { fetcher.fetch("unknown", UBU_CATALOG_URL) }.exceptionOrNull(),
        ).isInstanceOf(RecipePageInvalidException::class.java)
        assertThat(
            runCatching { fetcher.fetch(NativeVideoProvider.UBU.recipeId, "https://evil.example/film/") }
                .exceptionOrNull(),
        ).isInstanceOf(RecipePageInvalidException::class.java)
        assertThat(
            runCatching { fetcher.fetch(NativeVideoProvider.OK_RU.recipeId, "https://login.vk.ru/") }
                .exceptionOrNull(),
        ).isInstanceOf(RecipePageInvalidException::class.java)
    }

    private class FakeTransport(
        private val code: Int = 200,
        private val location: String? = null,
        private val body: String = "{}",
    ) : Interceptor {
        val urls = Collections.synchronizedList(mutableListOf<String>())

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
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
                    .body(body.toResponseBody("text/html".toMediaType()))
            if (location != null) builder.header("Location", location)
            return builder.build()
        }
    }
}
