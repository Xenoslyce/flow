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
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.CookieJar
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
class VideoRecipeRequestPolicyTest {
    @Test
    fun `strict page client blocks unapproved urls and ambient credentials before transport`() {
        val fake = FakeTransport()
        val client =
            buildRecipePageHttpClient(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA) {
                addInterceptor(fake)
            }

        assertThat(client.cache).isNull()
        assertThat(client.cookieJar).isSameInstanceAs(CookieJar.NO_COOKIES)
        assertThat(client.authenticator).isSameInstanceAs(Authenticator.NONE)
        assertThat(client.proxyAuthenticator).isSameInstanceAs(Authenticator.NONE)
        assertThat(client.followRedirects).isFalse()
        assertThat(client.followSslRedirects).isFalse()
        assertThat(client.retryOnConnectionFailure).isFalse()

        val allowed = request("https://watch.versusmedia.com/live-channel")
        client.newCall(allowed).execute().use { response ->
            assertThat(response.code).isEqualTo(200)
        }
        assertThat(fake.urls).containsExactly("https://watch.versusmedia.com/live-channel")

        val blocked =
            listOf(
                "http://watch.versusmedia.com/live-channel",
                "https://watch.versusmedia.com:8443/live-channel",
                "https://user:pass@watch.versusmedia.com/live-channel",
                "https://evil.example/live-channel",
                "https://play.redbull.com/main/v1/rbtv/en/us/http/x.m3u8",
                "https://watch.versusmedia.com/not-the-approved-page",
                "https://www.ultimedia.com/deliver/generic/iframe/x",
            )
        for (url in blocked) {
            val error = runCatching { client.newCall(request(url)).execute().close() }.exceptionOrNull()
            assertThat(error).isInstanceOf(VideoRecipeRequestBlockedException::class.java)
            assertThat(error?.message).isNull()
        }
        assertThat(fake.urls).hasSize(1)

        val authorized =
            request("https://watch.versusmedia.com/live-channel")
                .newBuilder()
                .header("Authorization", "Bearer secret")
                .build()
        val cookie =
            request("https://watch.versusmedia.com/live-channel")
                .newBuilder()
                .header("Cookie", "session=secret")
                .build()
        for (credentialed in listOf(authorized, cookie)) {
            val error = runCatching { client.newCall(credentialed).execute().close() }.exceptionOrNull()
            assertThat(error).isInstanceOf(VideoRecipeRequestBlockedException::class.java)
        }
        assertThat(fake.urls).hasSize(1)
    }

    @Test
    fun `redirect responses are rejected without following either http or ssl redirects`() {
        for (code in listOf(301, 302, 307, 308)) {
            val fake = FakeTransport(code = code, location = "https://evil.example/next")
            val client =
                buildRecipePageHttpClient(AnantPlayRecipeCatalog.RECIPE_RED_BULL) {
                    addInterceptor(fake)
                }

            val error =
                runCatching {
                    client.newCall(request("https://www.redbull.tv/en")).execute().close()
                }.exceptionOrNull()

            assertThat(error).isInstanceOf(VideoRecipeRequestBlockedException::class.java)
            assertThat(fake.urls).containsExactly("https://www.redbull.tv/en")
        }

        val sslFake = FakeTransport(code = 301, location = "http://watch.versusmedia.com/live-channel")
        val sslClient =
            buildRecipePageHttpClient(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA) {
                addInterceptor(sslFake)
            }
        val error =
            runCatching {
                sslClient.newCall(request("https://watch.versusmedia.com/live-channel")).execute().close()
            }.exceptionOrNull()
        assertThat(error).isInstanceOf(VideoRecipeRequestBlockedException::class.java)
        assertThat(sslFake.urls).containsExactly("https://watch.versusmedia.com/live-channel")
    }

    @Test
    fun `page fetcher enforces recipe host and path policy before any request`() {
        val fake = FakeTransport(body = "<html>david</html>")
        val fetcher =
            OkHttpRecipePageFetcher(
                RecipePageClientProvider { recipeId ->
                    buildRecipePageHttpClient(recipeId) { addInterceptor(fake) }
                },
            )

        assertThat(
            fetcher.fetch(
                AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                "https://watch.versusmedia.com/live-channel",
            ),
        ).isEqualTo("<html>david</html>")
        assertThat(fake.urls).containsExactly("https://watch.versusmedia.com/live-channel")

        val blocked =
            listOf(
                AnantPlayRecipeCatalog.RECIPE_RED_BULL to "https://watch.versusmedia.com/live-channel",
                AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA to "https://play.redbull.com/main/v1/rbtv/en/us/http/x.m3u8",
                AnantPlayRecipeCatalog.RECIPE_RED_BULL to "https://www.redbull.tv/evil",
                AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA to
                    "https://www.ultimedia.com/default/index/videogeneric/id/other",
                "unknown" to "https://watch.versusmedia.com/live-channel",
            )
        for ((recipeId, url) in blocked) {
            val error = runCatching { fetcher.fetch(recipeId, url) }.exceptionOrNull()
            assertThat(error).isInstanceOf(RecipePageInvalidException::class.java)
        }
        assertThat(runCatching { fetcher.fetch("https://watch.versusmedia.com/live-channel") }.exceptionOrNull())
            .isInstanceOf(RecipePageInvalidException::class.java)
        assertThat(fake.urls).hasSize(1)

        val redirectFake = FakeTransport(code = 302, location = "https://evil.example/next")
        val redirectFetcher =
            OkHttpRecipePageFetcher(
                RecipePageClientProvider { recipeId ->
                    buildRecipePageHttpClient(recipeId) { addInterceptor(redirectFake) }
                },
            )
        val redirectError =
            runCatching {
                redirectFetcher.fetch(
                    AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                    "https://watch.versusmedia.com/live-channel",
                )
            }.exceptionOrNull()
        assertThat(redirectError).isInstanceOf(IOException::class.java)
        assertThat(redirectFake.urls).containsExactly("https://watch.versusmedia.com/live-channel")
    }

    @Test
    fun `resolver validates typed recipe and catalog ids before fetching`() =
        runBlocking {
            var calls = 0
            val resolver =
                AnantPlayRecipeResolver(
                    RecipePageFetcher {
                        calls++
                        error("must not fetch")
                    },
                )

            val cases =
                listOf(
                    AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA to
                        VideoRecipeInput.Title(VideoBrowseCategory.ANIME, "david"),
                    AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA to
                        VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "other"),
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL to
                        VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "bad/slug"),
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL to
                        VideoRecipeInput.Title(
                            VideoBrowseCategory.MOVIES,
                            "red-bull-setlist-2026-chicago-feat-lil-yachty",
                        ),
                    AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE to
                        VideoRecipeInput.Live(VideoBrowseCategory.LIVE_TV, "other"),
                    AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA to
                        VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "../3m50u3f"),
                )
            for ((recipeId, input) in cases) {
                assertThat(resolver.resolve(recipeId, input))
                    .isEqualTo(VideoRecipeResolution.Failed(VideoRecipeFailure.NOT_FOUND))
            }
            assertThat(
                resolver.resolve(
                    AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                    VideoRecipeInput.Live(VideoBrowseCategory.MOVIES, "david"),
                ),
            ).isEqualTo(VideoRecipeResolution.Failed(VideoRecipeFailure.UNSUPPORTED))
            assertThat(
                resolver.resolve(
                    AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                    VideoRecipeInput.Browse(VideoBrowseCategory.MOVIES, ""),
                ),
            ).isEqualTo(VideoRecipeResolution.Failed(VideoRecipeFailure.UNSUPPORTED))
            assertThat(
                resolver.resolve(
                    "unknown",
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "david"),
                ),
            ).isEqualTo(VideoRecipeResolution.Failed(VideoRecipeFailure.UNKNOWN_RECIPE))
            assertThat(calls).isEqualTo(0)
        }

    @Test
    fun `media3 playback data source enforces every child key and segment request`() {
        val fake = FakeTransport(body = "segment-bytes")
        val factory =
            strictRecipePlaybackDataSourceFactory(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA) {
                addInterceptor(fake)
            }
        val allowed =
            listOf(
                "https://vz-6aea00de-b2b.b-cdn.net/87b3a5c6/playlist.m3u8",
                "https://vz-6aea00de-b2b.b-cdn.net/87b3a5c6/chunklist.m3u8",
                "https://vz-6aea00de-b2b.b-cdn.net/87b3a5c6/key.bin",
                "https://vz-6aea00de-b2b.b-cdn.net/87b3a5c6/segment.ts",
            )
        for (url in allowed) {
            val source = factory.createDataSource()
            try {
                val length = source.open(DataSpec(Uri.parse(url)))
                assertThat(length).isEqualTo("segment-bytes".length.toLong())
            } finally {
                source.close()
            }
        }
        assertThat(fake.urls).containsExactlyElementsIn(allowed).inOrder()

        val beforeBlocked = fake.urls.size
        val blocked =
            listOf(
                "https://play.redbull.com/main/v1/rbtv/en/us/http/segment.ts",
                "https://evil.example/segment.ts",
                "http://vz-6aea00de-b2b.b-cdn.net/87b3a5c6/segment.ts",
                "https://vz-6aea00de-b2b.b-cdn.net:8443/87b3a5c6/segment.ts",
                "https://user:pass@vz-6aea00de-b2b.b-cdn.net/87b3a5c6/segment.ts",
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
                    .setUri(Uri.parse("https://vz-6aea00de-b2b.b-cdn.net/87b3a5c6/segment.ts"))
                    .setHttpRequestHeaders(mapOf(header))
                    .build()
            val error = runCatching { source.open(credentialed) }.exceptionOrNull()
            assertThat(error).isInstanceOf(IOException::class.java)
            runCatching { source.close() }
        }
        assertThat(fake.urls).hasSize(beforeBlocked)

        val redirectFake = FakeTransport(code = 302, location = "https://evil.example/segment.ts")
        val redirectFactory =
            strictRecipePlaybackDataSourceFactory(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA) {
                addInterceptor(redirectFake)
            }
        val redirectSource = redirectFactory.createDataSource()
        val redirectError =
            runCatching {
                redirectSource.open(
                    DataSpec(Uri.parse("https://vz-6aea00de-b2b.b-cdn.net/87b3a5c6/segment.ts")),
                )
            }.exceptionOrNull()
        assertThat(redirectError).isInstanceOf(IOException::class.java)
        runCatching { redirectSource.close() }
        assertThat(redirectFake.urls).containsExactly("https://vz-6aea00de-b2b.b-cdn.net/87b3a5c6/segment.ts")
    }

    @Test
    fun `each recipe playback factory accepts only its own approved playback host`() {
        val approvedHosts =
            mapOf(
                AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA to "vz-6aea00de-b2b.b-cdn.net",
                AnantPlayRecipeCatalog.RECIPE_RED_BULL to "play.redbull.com",
                AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE to "live.retrostrange.com",
                AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA to "assets.digiteka.com",
            )
        for ((recipeId, host) in approvedHosts) {
            val fake = FakeTransport(body = "bytes")
            val factory = strictRecipePlaybackDataSourceFactory(recipeId) { addInterceptor(fake) }
            val allowed = factory.createDataSource()
            try {
                assertThat(allowed.open(DataSpec(Uri.parse("https://$host/hls/segment.ts"))))
                    .isEqualTo("bytes".length.toLong())
            } finally {
                allowed.close()
            }
            assertThat(fake.urls).containsExactly("https://$host/hls/segment.ts")

            val foreignHost = approvedHosts.values.first { it != host }
            val blocked = factory.createDataSource()
            val error =
                runCatching {
                    blocked.open(DataSpec(Uri.parse("https://$foreignHost/hls/segment.ts")))
                }.exceptionOrNull()
            assertThat(error).isInstanceOf(IOException::class.java)
            runCatching { blocked.close() }
            assertThat(fake.urls).containsExactly("https://$host/hls/segment.ts")
        }
    }

    private fun request(url: String): Request = Request.Builder().url(url).build()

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
