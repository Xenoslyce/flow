/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException

/** One bounded route request. [referer] carries a provider's documented public page contract. */
data class EpisodeRouteRequest(
    val url: String,
    val referer: String? = null,
    val rangeBytes: Int? = null,
)

/** One bounded route response. [body] is never larger than the route body cap. */
class EpisodeRouteResponse(
    val statusCode: Int,
    val contentType: String?,
    val body: ByteArray,
) {
    val bodyText: String get() = String(body, Charsets.UTF_8)
}

class EpisodeRouteRefusedException : IOException()

class EpisodeRouteNotFoundException : IOException()

class EpisodeRouteInvalidException : IOException()

class EpisodeRouteBlockedException : IOException()

/**
 * Transport boundary for a provider episode route. Implementations perform bounded GETs,
 * honor coroutine cancellation, never attach cookies, credentials or ambient state, and
 * reject URLs outside the route's allowlist before any request reaches the network.
 */
fun interface EpisodeRouteFetcher {
    suspend fun fetch(request: EpisodeRouteRequest): EpisodeRouteResponse
}

/**
 * The exact public hosts one episode route may reach, expressed through the house
 * [VideoRecipeProviderPolicy]: its page rules govern the episode grant API and its playback
 * rules govern every media URL, so the route fetcher and the strict playback data source
 * share one allowlist instead of two.
 */
internal class EpisodeRoutePolicy(
    private val provider: VideoRecipeProviderPolicy,
) {
    /** Whether [url] may be fetched as part of this route, page or media side alike. */
    fun allowsRouteUrl(url: okhttp3.HttpUrl): Boolean = provider.allowsPageUrl(url) || provider.allowsPlaybackUrl(url)

    /** The route's grant API host rules. */
    fun allowsPageUrl(url: okhttp3.HttpUrl): Boolean = provider.allowsPageUrl(url)

    /** The route's media (playback) host rules. */
    fun allowsMediaUrl(url: okhttp3.HttpUrl): Boolean = provider.allowsPlaybackUrl(url)

    /** Whether [raw] is an allowed URL of this route's media side. */
    fun allowsMediaUrl(raw: String): Boolean = parseEpisodeRouteUrl(raw)?.let(provider::allowsPlaybackUrl) == true

    /** Whether [raw] is an allowed URL of this route's page side. */
    fun allowsPageUrl(raw: String): Boolean = parseEpisodeRouteUrl(raw)?.let(provider::allowsPageUrl) == true

    companion object {
        /** The ArrowTV episode route (recipe b40c00b8). */
        val ArrowTv: EpisodeRoutePolicy =
            EpisodeRoutePolicy(
                requireNotNull(VideoRecipeRequestPolicies.forRecipe(ArrowTvEpisodeRoute.RECIPE_ID)) {
                    "the ArrowTV episode route policy must be registered"
                },
            )

        /** The Reelix episode route (host-side evaluation record d4c2f0a9). */
        val Reelix: EpisodeRoutePolicy =
            EpisodeRoutePolicy(
                requireNotNull(VideoRecipeRequestPolicies.forRecipe(ProviderRouteEvaluationRecords.REELIX_ROUTE_ID)) {
                    "the Reelix episode route policy must be registered"
                },
            )
    }
}

/** Parses [raw] with the house URL parser; null when it is not an absolute HTTP URL. */
internal fun parseEpisodeRouteUrl(raw: String): okhttp3.HttpUrl? = raw.trim().toHttpUrlOrNull()
