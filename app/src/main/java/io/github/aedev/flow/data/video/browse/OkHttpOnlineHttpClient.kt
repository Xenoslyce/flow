/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import io.github.aedev.flow.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Plain public-page GETs on the shared OkHttp connection pool. No cookies, credentials or custom
 * headers are attached; the response body is bounded and the call is cancelled with its coroutine.
 */
class OkHttpOnlineHttpClient(
    client: OkHttpClient,
    userAgent: String = "Flow/${BuildConfig.VERSION_NAME}",
) : OnlineHttpClient {
    private val client =
        client
            .newBuilder()
            .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    private val userAgent = userAgent

    override suspend fun get(url: String): OnlineHttpResponse =
        withContext(Dispatchers.IO) {
            val request =
                Request
                    .Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Accept", "text/html,application/json;q=0.9,*/*;q=0.8")
                    .cacheControl(CacheControl.Builder().noStore().build())
                    .build()
            val call = client.newCall(request)
            val handle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause -> if (cause != null) call.cancel() }
            try {
                call.execute().use { response ->
                    OnlineHttpResponse(
                        statusCode = response.code,
                        body = response.body.readBoundedText(MAX_BODY_BYTES),
                        finalUrl = response.request.url.toString(),
                        contentType = response.header("Content-Type"),
                    )
                }
            } catch (error: IOException) {
                currentCoroutineContext().ensureActive()
                throw error
            } catch (error: CancellationException) {
                call.cancel()
                throw error
            } finally {
                handle?.dispose()
            }
        }

    private fun okhttp3.ResponseBody.readBoundedText(limitBytes: Long): String {
        val source = source()
        val buffer = Buffer()
        while (buffer.size < limitBytes) {
            val remaining = limitBytes - buffer.size
            val read = source.read(buffer, minOf(READ_CHUNK_BYTES, remaining))
            if (read == -1L) break
        }
        return buffer.readUtf8()
    }

    private companion object {
        const val CALL_TIMEOUT_SECONDS = 15L
        const val MAX_BODY_BYTES = 2L * 1024L * 1024L
        const val READ_CHUNK_BYTES = 8L * 1024L
    }
}
