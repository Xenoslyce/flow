/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

/** Kind of catalog title the online metadata search and provider lookup support. */
enum class OnlineMediaKind(
    val catalogType: String,
) {
    MOVIE("movie"),
    SERIES("series"),
}

/** One episode listed by the catalog for a series. Episode metadata alone is not availability. */
data class OnlineEpisode(
    val season: Int,
    val episode: Int,
    val title: String,
    val released: String? = null,
    val overview: String? = null,
    val thumbnailUrl: String? = null,
)

/**
 * One title returned by the catalog metadata search. This is catalog metadata only: it does not
 * claim that any provider has the title or that playback is available.
 */
data class OnlineTitle(
    val imdbId: String,
    val kind: OnlineMediaKind,
    val title: String,
    val year: Int? = null,
    val tmdbId: Int? = null,
    val tvdbId: Int? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val overview: String? = null,
    val genres: List<String> = emptyList(),
    val runtime: String? = null,
    val status: String? = null,
    val episodes: List<OnlineEpisode> = emptyList(),
) {
    val catalogKey: String get() = "${kind.catalogType}:$imdbId"
}

/** Season and episode to probe after a series title has been selected. */
data class OnlineEpisodeRequest(
    val season: Int,
    val episode: Int,
) {
    init {
        require(season >= 0) { "season must be >= 0" }
        require(episode >= 1) { "episode must be >= 1" }
    }
}

/** A failed catalog metadata call; per-provider failures live on [OnlineProviderMatch]. */
data class OnlineSearchFailure(
    val operation: String,
    val url: String? = null,
    val message: String,
)

/** Catalog metadata search outcome for one query and kind selection. */
data class OnlineTitleSearchResult(
    val query: String,
    val kinds: Set<OnlineMediaKind>,
    val titles: List<OnlineTitle> = emptyList(),
    val failures: List<OnlineSearchFailure> = emptyList(),
) {
    val isComplete: Boolean get() = failures.isEmpty()
}

/** What a provider lookup observed for one title page. */
enum class ProviderMatchStatus {
    /** The provider page responded and its page metadata confirms this exact title. */
    CONFIRMED,

    /** A URL template exists, but the response did not carry enough identity evidence. */
    UNVERIFIED_TEMPLATE,

    /** The provider explicitly reported the title as missing (HTTP 404/410 or a not-found page). */
    NOT_FOUND,

    /** The lookup failed (network, timeout, challenge page, rate limit or server error). */
    ERROR,
}

/** What an episode lookup observed, kept separate from the series title page status. */
enum class EpisodeMatchStatus {
    /** The provider page confirms both the series and the requested season/episode. */
    CONFIRMED,

    /** The provider responded, but did not confirm the requested episode. */
    UNVERIFIED_TEMPLATE,

    /** The provider explicitly reported the episode as missing. */
    NOT_FOUND,

    /** The provider definition has no episode URL template. */
    UNSUPPORTED,

    /** The episode lookup failed before any evidence could be read. */
    ERROR,
}

/**
 * Playback is deliberately outside this layer: title search and provider discovery never resolve a
 * stream, open a WebView or claim that a confirmed page can play.
 */
enum class OnlinePlaybackState {
    NOT_RESOLVED,
}

/** Episode probe result for a provider whose title page was also probed. */
data class OnlineEpisodeMatch(
    val request: OnlineEpisodeRequest,
    val url: String? = null,
    val status: EpisodeMatchStatus,
    val httpStatus: Int? = null,
    val evidence: String? = null,
    val detail: String? = null,
)

/** One provider lookup for a title, with the observed evidence and explicit unknown playback. */
data class OnlineProviderMatch(
    val providerId: String,
    val providerName: String,
    val host: String,
    val url: String,
    val status: ProviderMatchStatus,
    val httpStatus: Int? = null,
    val evidence: String? = null,
    val episode: OnlineEpisodeMatch? = null,
    val playback: OnlinePlaybackState = OnlinePlaybackState.NOT_RESOLVED,
    val detail: String? = null,
)

/**
 * Provider discovery for one title. [failures] holds catalog detail/identifier failures that
 * stopped provider lookup before probes ran; per-provider failures are on [providers].
 */
data class OnlineProviderDiscoveryResult(
    val title: OnlineTitle,
    val providers: List<OnlineProviderMatch> = emptyList(),
    val failures: List<OnlineSearchFailure> = emptyList(),
) {
    val confirmedProviders: List<OnlineProviderMatch>
        get() = providers.filter { it.status == ProviderMatchStatus.CONFIRMED }

    val unverifiedProviders: List<OnlineProviderMatch>
        get() = providers.filter { it.status == ProviderMatchStatus.UNVERIFIED_TEMPLATE }
}

/** Convenience result combining catalog title search with discovery for the top titles. */
data class OnlineMediaDiscoveryPage(
    val search: OnlineTitleSearchResult,
    val discoveries: List<OnlineProviderDiscoveryResult>,
)

/** One bounded HTTP GET result returned by an [OnlineHttpClient]. */
data class OnlineHttpResponse(
    val statusCode: Int,
    val body: String = "",
    val finalUrl: String? = null,
    val contentType: String? = null,
)

/** Transport boundary so search and provider discovery are testable without network access. */
fun interface OnlineHttpClient {
    /**
     * Performs one GET. Implementations throw on transport failure, honor coroutine cancellation
     * and never add credentials or bypass an access control challenge.
     */
    suspend fun get(url: String): OnlineHttpResponse
}
