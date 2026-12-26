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
class NativeExpandedProviderStrictPlaybackTest {
    @Test
    fun `expanded providers enforce strict playback allowlist and reject cross provider urls`() {
        val samples =
            mapOf(
                NativeVideoProvider.INTERNET_ARCHIVE.recipeId to IA_MEDIA_URL,
                NativeVideoProvider.NASA.recipeId to NASA_MEDIA_URL,
                NativeVideoProvider.NFB.recipeId to NFB_HLS_URL,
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
    }

    private class FakeTransport(
        private val body: String = "{}",
    ) : Interceptor {
        val urls = Collections.synchronizedList(mutableListOf<String>())

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            urls += request.url.toString()
            val bytes = body.toByteArray()
            return Response
                .Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("fake")
                .header("Content-Length", bytes.size.toString())
                .body(body.toResponseBody("text/html".toMediaType()))
                .build()
        }
    }
}
