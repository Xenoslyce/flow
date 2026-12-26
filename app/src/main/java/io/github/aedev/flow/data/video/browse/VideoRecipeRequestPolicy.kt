/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import io.github.aedev.flow.data.music.sources.BROWSER_AGENT
import okhttp3.Authenticator
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** The exact public hosts one approved recipe may reach for its page and its HLS playback. */
internal data class VideoRecipeProviderPolicy(
    val recipeId: String,
    val pageHosts: Set<String>,
    val exactPagePaths: Map<String, Set<String>>,
    val pagePathPrefixes: Map<String, Set<String>>,
    val playbackHosts: Set<String>,
    val playbackPathPrefixes: Map<String, Set<String>> = emptyMap(),
    /** A documented public referer the provider's playback endpoints require, when they do. */
    val playbackReferer: String? = null,
) {
    fun allowsPageUrl(url: HttpUrl): Boolean {
        if (!VideoRecipeUrlPolicy.isAllowed(url, pageHosts)) return false
        val path = url.encodedPath
        if (exactPagePaths[url.host].orEmpty().contains(path)) return true
        return pagePathPrefixes[url.host].orEmpty().any { prefix -> path.startsWith(prefix) }
    }

    fun allowsPlaybackUrl(url: HttpUrl): Boolean {
        if (!VideoRecipeUrlPolicy.isAllowed(url, playbackHosts)) return false
        val prefixes = playbackPathPrefixes[url.host] ?: return true
        val path = url.encodedPath
        return prefixes.any { prefix -> path.startsWith(prefix) }
    }
}

internal object VideoRecipeRequestPolicies {
    private val policies =
        listOf(
            VideoRecipeProviderPolicy(
                recipeId = AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                pageHosts = setOf("watch.versusmedia.com"),
                exactPagePaths = mapOf("watch.versusmedia.com" to setOf("/live-channel")),
                pagePathPrefixes = emptyMap(),
                playbackHosts = setOf("vz-6aea00de-b2b.b-cdn.net"),
            ),
            VideoRecipeProviderPolicy(
                recipeId = AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                pageHosts = setOf("www.redbull.tv"),
                exactPagePaths = mapOf("www.redbull.tv" to setOf("/en")),
                pagePathPrefixes = emptyMap(),
                playbackHosts = setOf("play.redbull.com", "cs.liiift.io", "rbmn-live.akamaized.net"),
                playbackPathPrefixes =
                    mapOf(
                        "cs.liiift.io" to setOf("/v1/RBMN/pd/playout/"),
                        "rbmn-live.akamaized.net" to setOf("/hls/live/"),
                    ),
            ),
            VideoRecipeProviderPolicy(
                recipeId = AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE,
                pageHosts = setOf("retrostrange.com"),
                exactPagePaths = mapOf("retrostrange.com" to setOf("/")),
                pagePathPrefixes = emptyMap(),
                playbackHosts = setOf("live.retrostrange.com"),
            ),
            VideoRecipeProviderPolicy(
                recipeId = AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA,
                pageHosts = setOf("www.ultimedia.com"),
                exactPagePaths = mapOf("www.ultimedia.com" to setOf("/default/index/videogeneric/id/3m50u3f")),
                pagePathPrefixes = mapOf("www.ultimedia.com" to setOf("/deliver/generic/iframe/")),
                playbackHosts = setOf("assets.digiteka.com"),
            ),
            VideoRecipeProviderPolicy(
                recipeId = ArrowTvEpisodeRoute.RECIPE_ID,
                pageHosts = setOf(ArrowTvEpisodeRoute.API_HOST),
                exactPagePaths = emptyMap(),
                pagePathPrefixes = mapOf(ArrowTvEpisodeRoute.API_HOST to setOf("/tv/")),
                playbackHosts = setOf(ArrowTvEpisodeRoute.MEDIA_HOST),
                playbackReferer = ArrowTvEpisodeRoute.EMBED_REFERER,
            ),
            VideoRecipeProviderPolicy(
                recipeId = ProviderRouteEvaluationRecords.REELIX_ROUTE_ID,
                pageHosts = setOf(ReelixEpisodeRoute.PAGE_HOST),
                exactPagePaths = emptyMap(),
                pagePathPrefixes = mapOf(ReelixEpisodeRoute.PAGE_HOST to setOf("/watch/tv/")),
                // No playback hosts on purpose: the route's embed servers are client-rendered,
                // so no media URL may pass until a verified direct route is registered here.
                playbackHosts = emptySet(),
            ),
        )

    fun forRecipe(recipeId: String): VideoRecipeProviderPolicy? = policies.firstOrNull { it.recipeId == recipeId }
}

internal object VideoRecipeUrlPolicy {
    private const val APPROVED_HTTPS_PORT = 443

    fun isAllowed(
        url: HttpUrl,
        allowedHosts: Set<String>,
    ): Boolean =
        allowedHosts.isNotEmpty() &&
            url.scheme == "https" &&
            url.port == APPROVED_HTTPS_PORT &&
            url.host in allowedHosts &&
            url.username.isEmpty() &&
            url.password.isEmpty()
}

internal open class VideoRecipeRequestBlockedException : IOException()

internal class RecipePageLoginRequiredException : VideoRecipeRequestBlockedException()

/** Rejects every unapproved request before it reaches the network, and never accepts a redirect. */
internal class StrictRecipeRequestInterceptor(
    private val allows: (HttpUrl) -> Boolean,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!allows(request.url) || carriesAmbientCredentials(request)) {
            throw VideoRecipeRequestBlockedException()
        }
        val response = chain.proceed(request)
        if (response.isRedirect || response.code in 300..399) {
            val loginRequired = isLoginRedirect(request.url, response.header("Location"))
            response.close()
            if (loginRequired) throw RecipePageLoginRequiredException()
            throw VideoRecipeRequestBlockedException()
        }
        return response
    }

    private fun isLoginRedirect(
        requestUrl: HttpUrl,
        location: String?,
    ): Boolean {
        val target = location?.takeIf { it.isNotBlank() }?.let(requestUrl::resolve) ?: return false
        return target.host in LOGIN_REDIRECT_HOSTS
    }

    private companion object {
        val LOGIN_REDIRECT_HOSTS = setOf("login.vk.ru", "login.vk.com")
    }

    private fun carriesAmbientCredentials(request: Request): Boolean =
        request.headers.any { (name, _) ->
            name.equals("Authorization", ignoreCase = true) ||
                name.equals("Proxy-Authorization", ignoreCase = true) ||
                name.equals("Cookie", ignoreCase = true)
        }
}

internal fun strictVideoRecipeHttpClientBuilder(): OkHttpClient.Builder =
    OkHttpClient
        .Builder()
        .cache(null)
        .cookieJar(CookieJar.NO_COOKIES)
        .authenticator(Authenticator.NONE)
        .proxyAuthenticator(Authenticator.NONE)
        .proxy(Proxy.NO_PROXY)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)

internal fun buildRecipePageHttpClient(
    recipeId: String,
    configure: OkHttpClient.Builder.() -> Unit = {},
): OkHttpClient {
    val policy = VideoRecipeRequestPolicies.forRecipe(recipeId) ?: throw RecipePageInvalidException()
    return strictVideoRecipeHttpClientBuilder()
        .addInterceptor(StrictRecipeRequestInterceptor(policy::allowsPageUrl))
        .connectTimeout(PAGE_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(PAGE_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(PAGE_WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .callTimeout(PAGE_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .apply(configure)
        .build()
}

private fun recipePlaybackAllows(recipeId: String): ((HttpUrl) -> Boolean)? {
    VideoRecipeRequestPolicies.forRecipe(recipeId)?.let { policy ->
        return policy::allowsPlaybackUrl
    }
    NativeProviderPolicies.forRecipeId(recipeId)?.let { policy ->
        return policy::allowsPlaybackUrl
    }
    return null
}

@OptIn(UnstableApi::class)
internal fun strictRecipePlaybackDataSourceFactory(
    recipeId: String,
    configure: OkHttpClient.Builder.() -> Unit = {},
): DataSource.Factory {
    val allows = recipePlaybackAllows(recipeId) ?: throw IllegalArgumentException("Unknown recipe")
    val client =
        strictVideoRecipeHttpClientBuilder()
            .addInterceptor(StrictRecipeRequestInterceptor(allows))
            .apply(configure)
            .build()
    val factory = OkHttpDataSource.Factory(client).setUserAgent(BROWSER_AGENT)
    // A provider whose media endpoints require their documented public referer gets it on
    // every playback request; no other header or credential is ever attached.
    VideoRecipeRequestPolicies.forRecipe(recipeId)?.playbackReferer?.let { referer ->
        factory.setDefaultRequestProperties(mapOf("Referer" to referer))
    }
    return factory
}

fun interface RecipePageClientProvider {
    fun clientFor(recipeId: String): OkHttpClient
}

internal fun isApprovedRecipePlaybackUrl(
    recipeId: String,
    rawUrl: String,
): Boolean {
    val allows = recipePlaybackAllows(recipeId) ?: return false
    val url = rawUrl.toHttpUrlOrNull() ?: return false
    return allows(url)
}

internal fun defaultRecipePageClientProvider(): RecipePageClientProvider {
    val clients = ConcurrentHashMap<String, OkHttpClient>()
    return RecipePageClientProvider { recipeId ->
        if (VideoRecipeRequestPolicies.forRecipe(recipeId) == null) throw RecipePageInvalidException()
        clients.computeIfAbsent(recipeId) { buildRecipePageHttpClient(it) }
    }
}

private const val PAGE_CONNECT_TIMEOUT_SECONDS = 5L
private const val PAGE_READ_TIMEOUT_SECONDS = 8L
private const val PAGE_WRITE_TIMEOUT_SECONDS = 5L
private const val PAGE_CALL_TIMEOUT_SECONDS = 10L
