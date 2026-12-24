/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import io.github.aedev.flow.data.music.sources.BROWSER_AGENT
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface VideoRecipeResolution {
    data class Ready(
        val playlistUrl: String,
    ) : VideoRecipeResolution

    data class Failed(
        val reason: VideoRecipeFailure,
    ) : VideoRecipeResolution
}

enum class VideoRecipeFailure {
    UNKNOWN_RECIPE,
    UNSUPPORTED,
    NOT_FOUND,
    REFUSED,
    NETWORK,
    INVALID_RESPONSE,
    PLAYBACK,
}

fun interface VideoRecipeResolver {
    suspend fun resolve(
        recipeId: String,
        input: VideoRecipeInput,
    ): VideoRecipeResolution
}

fun interface RecipePageFetcher {
    fun fetch(url: String): String

    fun fetch(
        recipeId: String,
        url: String,
    ): String = fetch(url)

    suspend fun fetchSuspending(
        recipeId: String,
        url: String,
    ): String = fetch(recipeId, url)
}

internal class RecipePageRefusedException : IOException()

internal class RecipePageNotFoundException : IOException()

internal class RecipePageHttpException : IOException()

internal class RecipePageInvalidException : IOException()

@Singleton
class OkHttpRecipePageFetcher
    @Inject
    constructor(
        private val clients: RecipePageClientProvider,
    ) : RecipePageFetcher {
        override fun fetch(url: String): String = throw RecipePageInvalidException()

        override fun fetch(
            recipeId: String,
            url: String,
        ): String = newCall(recipeId, url).execute().use(::readPage)

        /** Fork: cancels the request with the caller, so leaving search or a stream stops it (Red Bull, AnantPlay). */
        override suspend fun fetchSuspending(
            recipeId: String,
            url: String,
        ): String {
            val call = newCall(recipeId, url)
            return suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(
                    object : Callback {
                        override fun onFailure(
                            call: Call,
                            e: IOException,
                        ) {
                            if (continuation.isActive) continuation.resumeWithException(e)
                        }

                        override fun onResponse(
                            call: Call,
                            response: Response,
                        ) {
                            val result = runCatching { response.use(::readPage) }
                            if (!continuation.isActive) return
                            result.fold(
                                onSuccess = { continuation.resume(it) },
                                onFailure = { continuation.resumeWithException(it) },
                            )
                        }
                    },
                )
            }
        }

        private fun newCall(
            recipeId: String,
            url: String,
        ): Call {
            val parsed = url.toHttpUrlOrNull() ?: throw RecipePageInvalidException()
            val policy = VideoRecipeRequestPolicies.forRecipe(recipeId) ?: throw RecipePageInvalidException()
            if (!policy.allowsPageUrl(parsed)) throw RecipePageInvalidException()
            val request =
                Request
                    .Builder()
                    .url(parsed)
                    .header("User-Agent", BROWSER_AGENT)
                    .header("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
                    .build()
            return clients.clientFor(recipeId).newCall(request)
        }

        private fun readPage(response: Response): String {
            if (response.isRedirect || response.code in 300..399) throw RecipePageInvalidException()
            when {
                response.code == 401 || response.code == 403 -> throw RecipePageRefusedException()
                response.code == 404 || response.code == 410 -> throw RecipePageNotFoundException()
                !response.isSuccessful -> throw RecipePageHttpException()
            }
            if (response.body.contentLength() > MAX_BODY_BYTES) throw RecipePageInvalidException()
            // Counted in bytes before decoding: a page of multi-byte text has fewer characters than bytes.
            val peeked = response.peekBody(MAX_BODY_BYTES + 1)
            if (peeked.contentLength() > MAX_BODY_BYTES) throw RecipePageInvalidException()
            return peeked.string()
        }

        private companion object {
            const val MAX_BODY_BYTES = 2L * 1024L * 1024L
        }
    }

@Singleton
class AnantPlayRecipeResolver
    @Inject
    constructor(
        private val fetcher: RecipePageFetcher,
    ) : VideoRecipeResolver {
        override suspend fun resolve(
            recipeId: String,
            input: VideoRecipeInput,
        ): VideoRecipeResolution =
            withContext(Dispatchers.IO) {
                if (VideoRecipeRequestPolicies.forRecipe(recipeId) == null) {
                    return@withContext VideoRecipeResolution.Failed(VideoRecipeFailure.UNKNOWN_RECIPE)
                }
                when (recipeId) {
                    AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA -> resolveVersusMedia(input)
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL -> resolveRedBull(input)
                    AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE -> resolveRetroStrange(input)
                    AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA -> resolveUltimedia(input)
                    else -> VideoRecipeResolution.Failed(VideoRecipeFailure.UNKNOWN_RECIPE)
                }
            }

        private suspend fun resolveVersusMedia(input: VideoRecipeInput): VideoRecipeResolution {
            if (input !is VideoRecipeInput.Title) return unsupported()
            val id = input.titleId
            if (input.category != VideoBrowseCategory.MOVIES || !SAFE_ID.matches(id)) return notFound()
            if (!id.equals("david", ignoreCase = true)) return notFound()
            return guarded {
                val html = fetcher.fetchSuspending(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA, VERSUS_MEDIA_PAGE)
                val raw = versusMediaHlsUrl(html, title = "David") ?: return@guarded invalid()
                val playlist =
                    approvedHttpsUrl(
                        raw = raw,
                        allowedHost = VERSUS_MEDIA_HLS_HOST,
                        pathSuffix = ".m3u8",
                    ) ?: return@guarded invalid()
                VideoRecipeResolution.Ready(playlist)
            }
        }

        private suspend fun resolveRedBull(input: VideoRecipeInput): VideoRecipeResolution {
            if (input !is VideoRecipeInput.Title) return unsupported()
            val id = input.titleId
            if (input.category != VideoBrowseCategory.TV_SERIES && input.category != VideoBrowseCategory.SPORTS) {
                return notFound()
            }
            if (!SAFE_ID.matches(id)) return notFound()
            return guarded {
                val html = fetcher.fetchSuspending(AnantPlayRecipeCatalog.RECIPE_RED_BULL, RED_BULL_PAGE)
                val raw = redBullManifestUrl(html, slug = id) ?: return@guarded invalid()
                val playlist =
                    approvedHttpsUrl(
                        raw = raw,
                        allowedHost = RED_BULL_HLS_HOST,
                        pathPrefix = RED_BULL_HLS_PATH_PREFIX,
                        pathContains = "/http/",
                        pathSuffix = ".m3u8",
                    ) ?: return@guarded invalid()
                VideoRecipeResolution.Ready(playlist)
            }
        }

        private suspend fun resolveRetroStrange(input: VideoRecipeInput): VideoRecipeResolution {
            if (input !is VideoRecipeInput.Live) return unsupported()
            val id = input.eventId
            if (input.category != VideoBrowseCategory.LIVE_TV || !SAFE_ID.matches(id)) return notFound()
            if (!id.equals("retrostrange-tv", ignoreCase = true)) return notFound()
            return guarded {
                val html = fetcher.fetchSuspending(AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE, RETROSTRANGE_PAGE)
                val raw = retroStrangeHlsUrl(html) ?: return@guarded invalid()
                val playlist =
                    approvedHttpsUrl(
                        raw = raw,
                        allowedHost = RETROSTRANGE_HLS_HOST,
                        pathPrefix = RETROSTRANGE_HLS_PATH,
                        pathSuffix = ".m3u8",
                    ) ?: return@guarded invalid()
                VideoRecipeResolution.Ready(playlist)
            }
        }

        private suspend fun resolveUltimedia(input: VideoRecipeInput): VideoRecipeResolution {
            if (input !is VideoRecipeInput.Title) return unsupported()
            val id = input.titleId
            if (input.category != VideoBrowseCategory.MOVIES || !SAFE_ID.matches(id)) return notFound()
            if (!id.equals("3m50u3f", ignoreCase = true)) return notFound()
            return guarded {
                val page = fetcher.fetchSuspending(AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA, ULTIMEDIA_PAGE)
                val iframeRaw = ultimediaIframeUrl(page) ?: return@guarded invalid()
                val iframe =
                    approvedHttpsUrl(
                        raw = iframeRaw,
                        allowedHost = ULTIMEDIA_IFRAME_HOST,
                        pathPrefix = ULTIMEDIA_IFRAME_PATH,
                    ) ?: return@guarded invalid()
                val player = fetcher.fetchSuspending(AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA, iframe)
                val hlsRaw = ultimediaHlsAutoUrl(player) ?: return@guarded invalid()
                val playlist =
                    approvedHttpsUrl(
                        raw = hlsRaw,
                        allowedHost = ULTIMEDIA_HLS_HOST,
                        pathPrefix = ULTIMEDIA_HLS_PATH_PREFIX,
                        pathSuffix = ".m3u8",
                    ) ?: return@guarded invalid()
                VideoRecipeResolution.Ready(playlist)
            }
        }

        private inline fun guarded(block: () -> VideoRecipeResolution): VideoRecipeResolution =
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: RecipePageRefusedException) {
                VideoRecipeResolution.Failed(VideoRecipeFailure.REFUSED)
            } catch (error: RecipePageNotFoundException) {
                VideoRecipeResolution.Failed(VideoRecipeFailure.NOT_FOUND)
            } catch (error: RecipePageInvalidException) {
                VideoRecipeResolution.Failed(VideoRecipeFailure.INVALID_RESPONSE)
            } catch (error: IOException) {
                VideoRecipeResolution.Failed(VideoRecipeFailure.NETWORK)
            } catch (error: Exception) {
                VideoRecipeResolution.Failed(VideoRecipeFailure.NETWORK)
            }

        private fun approvedHttpsUrl(
            raw: String,
            allowedHost: String,
            pathPrefix: String? = null,
            pathContains: String? = null,
            pathSuffix: String? = null,
        ): String? {
            val url = raw.trim().toHttpUrlOrNull() ?: return null
            if (!VideoRecipeUrlPolicy.isAllowed(url, setOf(allowedHost))) return null
            val path = url.encodedPath
            if (pathPrefix != null && !path.startsWith(pathPrefix)) return null
            if (pathContains != null && !path.contains(pathContains)) return null
            if (pathSuffix != null && !path.endsWith(pathSuffix)) return null
            return url.toString()
        }

        private fun unsupported() = VideoRecipeResolution.Failed(VideoRecipeFailure.UNSUPPORTED)

        private fun notFound() = VideoRecipeResolution.Failed(VideoRecipeFailure.NOT_FOUND)

        private fun invalid() = VideoRecipeResolution.Failed(VideoRecipeFailure.INVALID_RESPONSE)

        private companion object {
            val SAFE_ID = Regex("""[A-Za-z0-9_-]{1,100}""")
            const val VERSUS_MEDIA_PAGE = "https://watch.versusmedia.com/live-channel"
            const val VERSUS_MEDIA_HLS_HOST = "vz-6aea00de-b2b.b-cdn.net"
            const val RED_BULL_PAGE = "https://www.redbull.tv/en"
            const val RED_BULL_HLS_HOST = "play.redbull.com"
            const val RED_BULL_HLS_PATH_PREFIX = "/main/v1/rbtv/"
            const val RETROSTRANGE_PAGE = "https://retrostrange.com/"
            const val RETROSTRANGE_HLS_HOST = "live.retrostrange.com"
            const val RETROSTRANGE_HLS_PATH = "/hls/stream.m3u8"
            const val ULTIMEDIA_PAGE = "https://www.ultimedia.com/default/index/videogeneric/id/3m50u3f"
            const val ULTIMEDIA_IFRAME_HOST = "www.ultimedia.com"
            const val ULTIMEDIA_IFRAME_PATH = "/deliver/generic/iframe/"
            const val ULTIMEDIA_HLS_HOST = "assets.digiteka.com"
            const val ULTIMEDIA_HLS_PATH_PREFIX = "/encoded/"
        }
    }
