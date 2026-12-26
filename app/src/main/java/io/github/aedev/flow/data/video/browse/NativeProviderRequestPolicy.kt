/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import io.github.aedev.flow.data.music.sources.BROWSER_AGENT
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** A strict host selector: exact public hostnames, or a narrow family for rotating CDN shards. */
sealed interface NativePlaybackHost {
    data class Exact(
        val host: String,
    ) : NativePlaybackHost

    data class RegexHost(
        val pattern: String,
    ) : NativePlaybackHost {
        private val compiled = Regex(pattern)

        fun matches(host: String): Boolean = compiled.matches(host)
    }
}

/**
 * One approved playback URL shape. Scheme, port and userinfo are always validated before these
 * host/path rules; signed query parameters are only allowed on providers whose route requires a
 * freshly re-derived URL and are never stored in a catalog record.
 */
data class NativePlaybackUrlRule(
    val host: NativePlaybackHost,
    val pathPrefixes: Set<String> = emptySet(),
    val pathSuffixes: Set<String> = emptySet(),
    val allowQuery: Boolean = true,
    val pathPattern: String? = null,
) {
    private val compiledPathPattern: Regex? = pathPattern?.let(::Regex)

    fun allows(url: HttpUrl): Boolean {
        val hostAllowed =
            when (host) {
                is NativePlaybackHost.Exact -> url.host == host.host
                is NativePlaybackHost.RegexHost -> host.matches(url.host)
            }
        if (!hostAllowed) return false
        val path = url.encodedPath
        if (pathPrefixes.isNotEmpty() && pathPrefixes.none { path.startsWith(it) }) return false
        if (pathSuffixes.isNotEmpty() && pathSuffixes.none { path.endsWith(it) }) return false
        if (compiledPathPattern != null && !compiledPathPattern.matches(path)) return false
        if (!allowQuery && url.query != null) return false
        return true
    }
}

/**
 * Exact page and playback allowlist for one native provider. No redirect is followed by the
 * strict fetcher; [redirectHosts] only documents an observed final delivery host so a later owner
 * decision can extend playback policy explicitly instead of silently trusting redirects.
 */
data class NativeProviderRequestPolicy(
    val provider: NativeVideoProvider,
    val pageHosts: Set<String>,
    val exactPagePaths: Map<String, Set<String>> = emptyMap(),
    val pagePathPrefixes: Map<String, Set<String>> = emptyMap(),
    val pagePathPatterns: Map<String, String> = emptyMap(),
    val playbackRules: List<NativePlaybackUrlRule>,
    val redirectHosts: Set<String> = emptySet(),
    val pageQueryRules: Map<String, Map<String, String>> = emptyMap(),
    val pageSearchQueryRules: Map<String, NativePageSearchQueryRule> = emptyMap(),
) {
    val formats: Set<NativeVideoFormat> get() = provider.formats

    fun allowsPageUrl(url: HttpUrl): Boolean {
        if (!VideoRecipeUrlPolicy.isAllowed(url, pageHosts)) return false
        val path = url.encodedPath
        val pathAllowed =
            exactPagePaths[url.host].orEmpty().contains(path) ||
                pagePathPrefixes[url.host].orEmpty().any { prefix -> path.startsWith(prefix) }
        if (!pathAllowed) return false
        val pathPattern = pagePathPatterns[url.host]
        if (pathPattern != null && !Regex(pathPattern).matches(path)) return false
        val exactRule = pageQueryRules[url.host]
        val searchRule = pageSearchQueryRules[url.host]
        if (exactRule == null && searchRule == null) return true
        if (exactRule != null && queryMatches(url, exactRule)) return true
        if (searchRule != null && searchRule.allows(url)) return true
        return false
    }

    private fun queryMatches(
        url: HttpUrl,
        expected: Map<String, String>,
    ): Boolean {
        if (expected.isEmpty()) return url.query == null
        if (url.queryParameterNames.size != expected.size) return false
        return expected.all { (name, value) -> url.queryParameterValues(name) == listOf(value) }
    }

    fun allowsPlaybackUrl(url: HttpUrl): Boolean {
        if (!isStrictHttps(url)) return false
        return playbackRules.any { rule -> rule.allows(url) }
    }

    fun allowedPageUrl(rawUrl: String): String? {
        val url = rawUrl.toHttpUrlOrNull() ?: return null
        return if (allowsPageUrl(url)) url.toString() else null
    }

    fun allowedPlaybackUrl(rawUrl: String): String? {
        val url = rawUrl.toHttpUrlOrNull() ?: return null
        return if (allowsPlaybackUrl(url)) url.toString() else null
    }

    fun allowsPageUrl(rawUrl: String): Boolean {
        val url = rawUrl.toHttpUrlOrNull() ?: return false
        return allowsPageUrl(url)
    }

    fun allowsPlaybackUrl(rawUrl: String): Boolean {
        val url = rawUrl.toHttpUrlOrNull() ?: return false
        return allowsPlaybackUrl(url)
    }

    private fun isStrictHttps(url: HttpUrl): Boolean =
        url.scheme == "https" &&
            url.port == 443 &&
            url.username.isEmpty() &&
            url.password.isEmpty()
}

/** Exact approved hosts, paths and media formats for every additional native provider. */
object NativeProviderPolicies {
    private val exactUbuPlayback =
        NativePlaybackUrlRule(
            host = NativePlaybackHost.Exact("ubu-mirror.ch"),
            pathPrefixes = setOf("/hls/"),
            pathSuffixes = setOf(".m3u8", ".ts"),
            allowQuery = false,
        )

    private val dvidsPageHost = "www.dvidshub.net"
    private val dvidsCloudfrontHost = "d34w7g4gy10iej.cloudfront.net"
    private val nfajPageHost = "meiji.filmarchives.jp"
    private val nfajEmbedHost = "h10.cs.nii.ac.jp"
    private val cinemataHost = "cinemata.org"
    private val arteWebHost = "www.arte.tv"
    private val arteApiHost = "api.arte.tv"
    private val arteManifestHost = "manifest-arte.akamaized.net"
    private val arteDeliveryHost = "arte-cmafhls.akamaized.net"
    private val okRuHost = "ok.ru"
    private val tokyVideoHost = "www.tokyvideo.com"
    private val b98Host = "www.b98.tv"
    private val eemHost = "easterneuropeanmovies.com"
    private val eemSourceHost = "vcdn.easterneuropeanmovies.com"
    private val otcsHost = "otcs.minuspoint.com"
    private val archivePageHost = "archive.org"
    private val nasaApiHost = "images-api.nasa.gov"
    private val nasaAssetHost = "images-assets.nasa.gov"
    private val nfbApiHost = "publicapi.nfb.ca"
    private val nfbWebHost = "www.nfb.ca"
    private val nfbMediaHost = "d3acx5b8mnvbua.cloudfront.net"

    private val eemCategoryPrefixes =
        setOf(
            "/action-movies/",
            "/adventure/",
            "/animation/",
            "/comedy/",
            "/crime-movies/",
            "/drama/",
            "/fairy-tale-movies/",
            "/family-movies/",
            "/fantasy/",
            "/historical-movies/",
            "/horror/",
            "/melodrama/",
            "/mystery/",
            "/sci-fi/",
            "/short/",
            "/thrillers/",
            "/tv-series/",
            "/war-movies/",
        )

    private val policies: Map<NativeVideoProvider, NativeProviderRequestPolicy> =
        mapOf(
            NativeVideoProvider.UBU to
                NativeProviderRequestPolicy(
                    provider = NativeVideoProvider.UBU,
                    pageHosts = setOf("ubu.com"),
                    exactPagePaths = mapOf("ubu.com" to setOf("/film/")),
                    pagePathPrefixes = mapOf("ubu.com" to setOf("/film/")),
                    playbackRules = listOf(exactUbuPlayback),
                ),
            NativeVideoProvider.DVIDS to
                NativeProviderRequestPolicy(
                    provider = NativeVideoProvider.DVIDS,
                    pageHosts = setOf(dvidsPageHost),
                    exactPagePaths = mapOf(dvidsPageHost to setOf("/rss/video")),
                    pagePathPrefixes = mapOf(dvidsPageHost to setOf("/video/")),
                    playbackRules =
                        listOf(
                            NativePlaybackUrlRule(
                                host = NativePlaybackHost.Exact(dvidsPageHost),
                                pathPrefixes = setOf("/video/"),
                                pathSuffixes = setOf(".m3u8"),
                                allowQuery = false,
                            ),
                            NativePlaybackUrlRule(
                                host = NativePlaybackHost.Exact(dvidsCloudfrontHost),
                                pathPrefixes = setOf("/video/"),
                                pathSuffixes = setOf(".m3u8", ".mp4", ".ts"),
                                allowQuery = false,
                            ),
                        ),
                ),
            NativeVideoProvider.NFAJ to
                NativeProviderRequestPolicy(
                    provider = NativeVideoProvider.NFAJ,
                    pageHosts = setOf(nfajPageHost, nfajEmbedHost),
                    exactPagePaths =
                        mapOf(
                            nfajPageHost to setOf("/works/"),
                            nfajEmbedHost to setOf("/view/video_view.php"),
                        ),
                    pagePathPrefixes = mapOf(nfajPageHost to setOf("/works/")),
                    playbackRules =
                        listOf(
                            NativePlaybackUrlRule(
                                host = NativePlaybackHost.Exact(nfajEmbedHost),
                                pathPrefixes = setOf("/stream/nfc/"),
                                pathSuffixes = setOf(".m3u8", ".ts"),
                                allowQuery = false,
                            ),
                        ),
                ),
            NativeVideoProvider.CINEMATA to
                NativeProviderRequestPolicy(
                    provider = NativeVideoProvider.CINEMATA,
                    pageHosts = setOf(cinemataHost),
                    exactPagePaths = mapOf(cinemataHost to setOf("/api/v1/media")),
                    pagePathPrefixes = mapOf(cinemataHost to setOf("/api/v1/media/")),
                    playbackRules =
                        listOf(
                            NativePlaybackUrlRule(
                                host = NativePlaybackHost.Exact(cinemataHost),
                                pathPrefixes = setOf("/media/hls/"),
                                pathSuffixes = setOf(".m3u8", ".ts"),
                                allowQuery = true,
                            ),
                        ),
                ),
            NativeVideoProvider.ARTE to
                NativeProviderRequestPolicy(
                    provider = NativeVideoProvider.ARTE,
                    pageHosts = setOf(arteWebHost, arteApiHost),
                    exactPagePaths = mapOf(arteWebHost to setOf("/en", "/en/")),
                    pagePathPrefixes =
                        mapOf(
                            arteWebHost to setOf("/en/videos/"),
                            arteApiHost to setOf("/api/player/v2/config/en/"),
                        ),
                    playbackRules =
                        listOf(
                            NativePlaybackUrlRule(
                                host = NativePlaybackHost.Exact(arteManifestHost),
                                pathPrefixes = setOf("/api/manifest/v1/Generate/"),
                                pathSuffixes = setOf(".m3u8"),
                                allowQuery = false,
                            ),
                            NativePlaybackUrlRule(
                                host = NativePlaybackHost.Exact(arteDeliveryHost),
                                pathPrefixes = setOf("/am/cmaf/"),
                                pathSuffixes = setOf(".m3u8", ".mp4", ".ts"),
                                allowQuery = true,
                            ),
                        ),
                ),
            NativeVideoProvider.OK_RU to
                NativeProviderRequestPolicy(
                    provider = NativeVideoProvider.OK_RU,
                    pageHosts = setOf(okRuHost),
                    exactPagePaths = mapOf(okRuHost to setOf("/video")),
                    pagePathPrefixes = mapOf(okRuHost to setOf("/video/")),
                    playbackRules =
                        listOf(
                            NativePlaybackUrlRule(
                                host = NativePlaybackHost.RegexHost("ok[0-9]+-[0-9]+\\.vkuser\\.net"),
                                pathSuffixes = setOf(".m3u8", ".ts", ".mp4"),
                                allowQuery = true,
                            ),
                        ),
                ),
            NativeVideoProvider.TOKYVIDEO to
                NativeProviderRequestPolicy(
                    provider = NativeVideoProvider.TOKYVIDEO,
                    pageHosts = setOf(tokyVideoHost),
                    exactPagePaths = mapOf(tokyVideoHost to setOf("/")),
                    pagePathPrefixes =
                        mapOf(
                            tokyVideoHost to setOf("/video/", "/embed/"),
                        ),
                    playbackRules =
                        listOf(
                            NativePlaybackUrlRule(
                                host = NativePlaybackHost.RegexHost("cdnst[0-9]+\\.tokyvideo\\.com"),
                                pathPrefixes = setOf("/videos/"),
                                pathSuffixes = setOf(".mp4"),
                                allowQuery = true,
                            ),
                        ),
                ),
            NativeVideoProvider.B98 to
                NativeProviderRequestPolicy(
                    provider = NativeVideoProvider.B98,
                    pageHosts = setOf(b98Host),
                    exactPagePaths = mapOf(b98Host to setOf("/", "/home/")),
                    pagePathPrefixes = mapOf(b98Host to setOf("/video/")),
                    playbackRules =
                        listOf(
                            NativePlaybackUrlRule(
                                host = NativePlaybackHost.Exact(b98Host),
                                pathSuffixes = setOf(".mp4"),
                                allowQuery = false,
                                pathPattern = """/[A-Za-z0-9][A-Za-z0-9-]{0,80}/[A-Za-z0-9][A-Za-z0-9._-]{0,160}\.mp4""",
                            ),
                        ),
                ),
            NativeVideoProvider.EASTERN_EUROPEAN_MOVIES to
                NativeProviderRequestPolicy(
                    provider = NativeVideoProvider.EASTERN_EUROPEAN_MOVIES,
                    pageHosts = setOf(eemHost),
                    exactPagePaths = mapOf(eemHost to setOf("/")),
                    pagePathPrefixes = mapOf(eemHost to eemCategoryPrefixes),
                    playbackRules =
                        listOf(
                            NativePlaybackUrlRule(
                                host = NativePlaybackHost.Exact(eemSourceHost),
                                pathPrefixes = setOf("/media=hlsA/EEM/"),
                                pathSuffixes = setOf(".mp4"),
                                allowQuery = false,
                            ),
                        ),
                    redirectHosts = setOf("ip396431322.ahcdn.com"),
                ),
            NativeVideoProvider.OTCS to
                NativeProviderRequestPolicy(
                    provider = NativeVideoProvider.OTCS,
                    pageHosts = setOf(otcsHost),
                    exactPagePaths = mapOf(otcsHost to setOf("/", "/schedule.json")),
                    playbackRules =
                        listOf(
                            NativePlaybackUrlRule(
                                host = NativePlaybackHost.Exact(otcsHost),
                                pathPrefixes = setOf("/hls/0/"),
                                pathSuffixes = setOf(".m3u8", ".ts"),
                                allowQuery = false,
                            ),
                        ),
                ),
            NativeVideoProvider.INTERNET_ARCHIVE to
                NativeProviderRequestPolicy(
                    provider = NativeVideoProvider.INTERNET_ARCHIVE,
                    pageHosts = setOf(archivePageHost),
                    exactPagePaths = mapOf(archivePageHost to setOf("/advancedsearch.php")),
                    pagePathPrefixes = mapOf(archivePageHost to setOf("/metadata/")),
                    playbackRules =
                        listOf(
                            NativePlaybackUrlRule(
                                host =
                                    NativePlaybackHost.RegexHost(
                                        "((?:ia|dn)[0-9]{1,8}\\.(?:us|ca)\\.archive\\.org)",
                                    ),
                                pathPattern = "(?i)/[0-9]{1,6}/items/[A-Za-z0-9][A-Za-z0-9._-]{0,199}/[^/]+\\.mp4",
                                allowQuery = false,
                            ),
                        ),
                ),
            NativeVideoProvider.NASA to
                NativeProviderRequestPolicy(
                    provider = NativeVideoProvider.NASA,
                    pageHosts = setOf(nasaApiHost),
                    exactPagePaths = mapOf(nasaApiHost to setOf("/search")),
                    pagePathPrefixes = mapOf(nasaApiHost to setOf("/asset/")),
                    playbackRules =
                        listOf(
                            NativePlaybackUrlRule(
                                host = NativePlaybackHost.Exact(nasaAssetHost),
                                pathPrefixes = setOf("/video/"),
                                pathPattern = "(?i)/video/[A-Za-z0-9][A-Za-z0-9._-]{0,199}/[^/]+\\.mp4",
                                allowQuery = false,
                            ),
                        ),
                ),
            NativeVideoProvider.NFB to
                NativeProviderRequestPolicy(
                    provider = NativeVideoProvider.NFB,
                    pageHosts = setOf(nfbApiHost, nfbWebHost),
                    exactPagePaths = mapOf(nfbApiHost to setOf("/api/v5/films")),
                    pagePathPrefixes = mapOf(nfbWebHost to setOf("/api/v4/films/")),
                    pagePathPatterns =
                        mapOf(
                            nfbWebHost to "/api/v4/films/[a-z0-9][a-z0-9_-]{0,159}/stream",
                        ),
                    playbackRules =
                        listOf(
                            NativePlaybackUrlRule(
                                host = NativePlaybackHost.Exact(nfbMediaHost),
                                pathPrefixes = setOf("/hls/"),
                                pathSuffixes = setOf(".m3u8", ".ts"),
                                allowQuery = true,
                                pathPattern =
                                    "/hls/[A-Za-z0-9][A-Za-z0-9._-]{0,159}" +
                                        "(?:/[A-Za-z0-9][A-Za-z0-9._-]{0,199}){1,3}\\.(?:m3u8|ts)",
                            ),
                        ),
                    pageQueryRules =
                        mapOf(
                            nfbApiHost to
                                mapOf(
                                    "locale" to "en",
                                    "subset" to "nfb/public",
                                    "size" to "200",
                                    "page" to "1",
                                ),
                            nfbWebHost to emptyMap(),
                        ),
                    pageSearchQueryRules =
                        mapOf(
                            nfbApiHost to
                                NativePageSearchQueryRule(
                                    fixedParameters =
                                        mapOf(
                                            "locale" to NFB_SEARCH_LOCALE,
                                            "subset" to NFB_SEARCH_SUBSET,
                                            "size" to NFB_SEARCH_SIZE.toString(),
                                        ),
                                ),
                        ),
                ),
            NativeVideoProvider.FRAMATUBE to framatubeRequestPolicy(),
        )

    fun forProvider(provider: NativeVideoProvider): NativeProviderRequestPolicy = policies.getValue(provider)

    fun forRecipeId(recipeId: String): NativeProviderRequestPolicy? =
        NativeVideoProvider.entries.firstOrNull { it.recipeId == recipeId }?.let { policies[it] }
}

/**
 * Strict [RecipePageFetcher] for the additional providers. It resolves the typed provider from the
 * recipe id, validates every page URL against that provider's allowlist before any request reaches
 * the network, does not follow redirects and carries no cookies or ambient credentials.
 */
class StrictNativeProviderPageFetcher : RecipePageFetcher {
    private val clients = ConcurrentHashMap<NativeVideoProvider, OkHttpClient>()

    override fun fetch(url: String): String = throw RecipePageInvalidException()

    override fun fetch(
        recipeId: String,
        url: String,
    ): String {
        val (client, request) = prepare(recipeId, url)
        return client.newCall(request).execute().use(::readResponse)
    }

    override suspend fun fetchSuspending(
        recipeId: String,
        url: String,
    ): String {
        val (client, request) = prepare(recipeId, url)
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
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
                        val result = runCatching { response.use(::readResponse) }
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

    private fun prepare(
        recipeId: String,
        url: String,
    ): Pair<OkHttpClient, Request> {
        val provider =
            NativeVideoProvider.entries.firstOrNull { it.recipeId == recipeId }
                ?: throw RecipePageInvalidException()
        val policy = NativeProviderPolicies.forProvider(provider)
        val parsed = url.toHttpUrlOrNull() ?: throw RecipePageInvalidException()
        if (!policy.allowsPageUrl(parsed)) throw RecipePageInvalidException()
        val request =
            Request
                .Builder()
                .url(parsed)
                .header("User-Agent", BROWSER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
                .build()
        return clients.computeIfAbsent(provider) { buildClient(policy) } to request
    }

    private fun readResponse(response: Response): String {
        if (response.isRedirect || response.code in 300..399) throw RecipePageInvalidException()
        when {
            response.code == 401 || response.code == 403 -> throw RecipePageRefusedException()
            response.code == 404 || response.code == 410 -> throw RecipePageNotFoundException()
            !response.isSuccessful -> throw RecipePageHttpException()
        }
        if (response.body.contentLength() > MAX_PAGE_BYTES) throw RecipePageInvalidException()
        // Counted in bytes before decoding: a page of multi-byte text has fewer characters than bytes.
        val peeked = response.peekBody(MAX_PAGE_BYTES + 1)
        if (peeked.contentLength() > MAX_PAGE_BYTES) throw RecipePageInvalidException()
        return peeked.string()
    }

    private fun buildClient(policy: NativeProviderRequestPolicy): OkHttpClient =
        strictVideoRecipeHttpClientBuilder()
            .addInterceptor(StrictRecipeRequestInterceptor(policy::allowsPageUrl))
            .connectTimeout(PAGE_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(PAGE_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(PAGE_WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(PAGE_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()

    private companion object {
        const val MAX_PAGE_BYTES = 2L * 1024L * 1024L
        const val PAGE_CONNECT_TIMEOUT_SECONDS = 5L
        const val PAGE_READ_TIMEOUT_SECONDS = 8L
        const val PAGE_WRITE_TIMEOUT_SECONDS = 5L
        const val PAGE_CALL_TIMEOUT_SECONDS = 10L
    }
}

internal fun Throwable.isBlockedNativePageFailure(): Boolean =
    this is RecipePageInvalidException ||
        this is RecipePageRefusedException ||
        this is RecipePageNotFoundException ||
        this is RecipePageHttpException ||
        this is VideoRecipeRequestBlockedException ||
        this is IOException
