/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient

/**
 * Online movie/TV title search and per-title provider discovery.
 *
 * Search calls the keyless Cinemeta catalog for catalog metadata candidates. Discovery resolves
 * the title's catalog detail (for its TMDB id) and probes the configured provider page templates.
 * Results keep catalog metadata, provider-confirmed pages, unverified templates, episodes, errors
 * and unresolved playback as separate states; this class never resolves streams or opens a WebView.
 */
class OnlineMediaSearch(
    private val http: OnlineHttpClient,
    private val directory: OnlineProviderDirectory = OnlineProviderDirectory.Default,
    private val maxConcurrency: Int = DEFAULT_CONCURRENCY,
    private val maxTitlesPerKind: Int = DEFAULT_MAX_TITLES_PER_KIND,
    baseUrl: String = DEFAULT_METADATA_BASE_URL,
) {
    init {
        require(maxConcurrency >= 1) { "maxConcurrency must be >= 1" }
        require(maxTitlesPerKind >= 1) { "maxTitlesPerKind must be >= 1" }
    }

    private val metadata = CinemetaMetadataClient(http, baseUrl)
    private val prober = OnlineProviderProber(http, directory, maxConcurrency)

    /**
     * Searches catalog metadata for [query]. A blank query returns immediately without a request;
     * per-kind network or parsing failures are reported in [OnlineTitleSearchResult.failures].
     */
    suspend fun searchTitles(
        query: String,
        kinds: Set<OnlineMediaKind> = OnlineMediaKind.entries.toSet(),
    ): OnlineTitleSearchResult {
        val normalizedQuery = Whitespace.replace(query.trim(), " ")
        val requestedKinds = if (kinds.isEmpty()) OnlineMediaKind.entries.toSet() else kinds.toSet()
        if (normalizedQuery.isEmpty()) {
            return OnlineTitleSearchResult(query = normalizedQuery, kinds = requestedKinds)
        }
        val orderedKinds = OnlineMediaKind.entries.filter { it in requestedKinds }
        val parts =
            coroutineScope {
                orderedKinds
                    .map { kind ->
                        async {
                            when (val response = metadata.search(kind, normalizedQuery, maxTitlesPerKind)) {
                                is MetadataResponse.Success -> SearchPart(response.value, null)
                                is MetadataResponse.Failure -> SearchPart(emptyList(), response.failure)
                            }
                        }
                    }.awaitAll()
            }
        val titles = parts.flatMap { it.titles }.distinctBy { it.catalogKey }
        val failures = parts.mapNotNull { it.failure }
        return OnlineTitleSearchResult(
            query = normalizedQuery,
            kinds = requestedKinds,
            titles = titles,
            failures = failures,
        )
    }

    /**
     * Resolves [title]'s catalog detail when its TMDB id is missing, then probes every provider that
     * supports its kind. [episode] is only used for series and is reported separately from the
     * series page status. The returned [OnlineProviderDiscoveryResult.title] carries the enriched
     * title; passing it back avoids a second detail lookup.
     */
    suspend fun discoverProviders(
        title: OnlineTitle,
        episode: OnlineEpisodeRequest? = null,
        onTitleResolved: ((OnlineTitle) -> Unit)? = null,
    ): OnlineProviderDiscoveryResult {
        val failures = ArrayList<OnlineSearchFailure>()
        var resolved = title
        if (resolved.tmdbId == null) {
            if (resolved.imdbId.isBlank()) {
                failures +=
                    OnlineSearchFailure(
                        operation = "detail:${title.kind.catalogType}",
                        message = "Title has no IMDb id for catalog detail lookup",
                    )
                return OnlineProviderDiscoveryResult(resolved, emptyList(), failures)
            }
            when (val detail = metadata.detail(title.kind, title.imdbId)) {
                is MetadataResponse.Success -> {
                    val fetched = detail.value
                    resolved =
                        fetched.copy(
                            posterUrl = fetched.posterUrl ?: title.posterUrl,
                            backdropUrl = fetched.backdropUrl ?: title.backdropUrl,
                            overview = fetched.overview ?: title.overview,
                            genres = fetched.genres.ifEmpty { title.genres },
                            year = fetched.year ?: title.year,
                        )
                }

                is MetadataResponse.Failure -> {
                    failures += detail.failure
                }
            }
            if (resolved != title) {
                onTitleResolved?.invoke(resolved)
            }
        }
        if (resolved.tmdbId == null) {
            if (failures.isEmpty()) {
                failures +=
                    OnlineSearchFailure(
                        operation = "detail:${title.kind.catalogType}",
                        url = metadata.detailUrl(title.kind, title.imdbId),
                        message = "Catalog detail did not include a TMDB id; provider templates require one",
                    )
            }
            return OnlineProviderDiscoveryResult(resolved, emptyList(), failures)
        }
        val probe = prober.discover(resolved, episode)
        return OnlineProviderDiscoveryResult(
            title = resolved,
            providers = probe.providers,
            failures = failures + probe.failures,
        )
    }

    /** Searches titles and discovers providers for the top [maxTitles] results in order. */
    suspend fun searchAndDiscover(
        query: String,
        kinds: Set<OnlineMediaKind> = OnlineMediaKind.entries.toSet(),
        episode: OnlineEpisodeRequest? = null,
        maxTitles: Int = 1,
    ): OnlineMediaDiscoveryPage {
        val search = searchTitles(query, kinds)
        val discoveries =
            search.titles
                .take(maxTitles.coerceAtLeast(0))
                .map { discoverProviders(it, episode) }
        return OnlineMediaDiscoveryPage(search, discoveries)
    }

    private data class SearchPart(
        val titles: List<OnlineTitle>,
        val failure: OnlineSearchFailure?,
    )

    companion object {
        const val DEFAULT_CONCURRENCY = 4
        const val DEFAULT_MAX_TITLES_PER_KIND = 8

        /** Creates a search backed by the shared OkHttp client and the curated provider directory. */
        fun fromOkHttp(
            client: OkHttpClient,
            directory: OnlineProviderDirectory = OnlineProviderDirectory.Default,
            maxConcurrency: Int = DEFAULT_CONCURRENCY,
            maxTitlesPerKind: Int = DEFAULT_MAX_TITLES_PER_KIND,
        ): OnlineMediaSearch =
            OnlineMediaSearch(
                http = OkHttpOnlineHttpClient(client),
                directory = directory,
                maxConcurrency = maxConcurrency,
                maxTitlesPerKind = maxTitlesPerKind,
            )

        private val Whitespace = Regex("""\s+""")
    }
}
