/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import io.github.aedev.flow.data.music.sources.BROWSER_AGENT
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Route fetches on the house strict recipe client: no cache, cookies, authenticators or
 * proxy, redirects rejected by the shared [StrictRecipeRequestInterceptor] before the body
 * is read, and every URL checked against the route's own policy again before the call. The
 * only extra headers are the route's documented public referer and, for the segment probe, a
 * bounded Range; responses are truncated to the route body cap so a large answer cannot stall
 * a bounded lookup.
 */
@Singleton
class OkHttpEpisodeRouteFetcher
    @Inject
    constructor() : EpisodeRouteFetcher {
        private val policy = EpisodeRoutePolicy.ArrowTv
        private val client: OkHttpClient =
            strictVideoRecipeHttpClientBuilder()
                .addInterceptor(StrictRecipeRequestInterceptor(policy::allowsRouteUrl))
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .build()

        override suspend fun fetch(request: EpisodeRouteRequest): EpisodeRouteResponse =
            withContext(Dispatchers.IO) {
                val parsed = parseEpisodeRouteUrl(request.url) ?: throw EpisodeRouteInvalidException()
                val media = policy.allowsMediaUrl(parsed)
                val page = policy.allowsPageUrl(parsed)
                if (!media && !page) throw EpisodeRouteInvalidException()
                val builder =
                    Request
                        .Builder()
                        .url(parsed)
                        .header("User-Agent", BROWSER_AGENT)
                        .header("Accept", "application/json,application/vnd.apple.mpegurl,*/*;q=0.8")
                        .cacheControl(CacheControl.Builder().noStore().build())
                if (request.referer != null) {
                    builder.header("Referer", request.referer)
                }
                if (request.rangeBytes != null) {
                    builder.header("Range", "bytes=0-${request.rangeBytes - 1}")
                }
                val call = client.newCall(builder.build())
                val handle =
                    currentCoroutineContext()[kotlinx.coroutines.Job]?.invokeOnCompletion { cause ->
                        if (cause !=
                            null
                        ) {
                            call.cancel()
                        }
                    }
                try {
                    call.execute().use { response ->
                        when {
                            response.code == 404 || response.code == 410 -> throw EpisodeRouteNotFoundException()
                            response.code == 401 || response.code == 403 -> throw EpisodeRouteRefusedException()
                            !response.isSuccessful -> throw EpisodeRouteBlockedException()
                        }
                        val bytes = response.body.bytes().copyOfAtMost(MAX_BODY_BYTES)
                        EpisodeRouteResponse(
                            statusCode = response.code,
                            contentType = response.header("Content-Type"),
                            body = bytes,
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

        private fun ByteArray.copyOfAtMost(limit: Int): ByteArray = if (size <= limit) this else copyOf(limit)

        private companion object {
            const val CONNECT_TIMEOUT_SECONDS = 5L
            const val READ_TIMEOUT_SECONDS = 8L
            const val WRITE_TIMEOUT_SECONDS = 5L
            const val CALL_TIMEOUT_SECONDS = 15L
            const val MAX_BODY_BYTES = 2 * 1024 * 1024
        }
    }
