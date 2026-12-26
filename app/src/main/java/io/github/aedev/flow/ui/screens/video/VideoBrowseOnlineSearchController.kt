/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import io.github.aedev.flow.data.video.browse.ArrowTvEpisodeRoute
import io.github.aedev.flow.data.video.browse.EpisodePlaybackFacade
import io.github.aedev.flow.data.video.browse.EpisodePlaybackKind
import io.github.aedev.flow.data.video.browse.EpisodePlaybackPlan
import io.github.aedev.flow.data.video.browse.EpisodePlaybackSourceKind
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogDiscovery
import io.github.aedev.flow.data.video.browse.OnlineEpisodeRequest
import io.github.aedev.flow.data.video.browse.OnlineMediaKind
import io.github.aedev.flow.data.video.browse.OnlineMediaSearch
import io.github.aedev.flow.data.video.browse.OnlineNativePlaybackResolver
import io.github.aedev.flow.data.video.browse.OnlineNativePlaybackResult
import io.github.aedev.flow.data.video.browse.OnlinePlaybackAssessment
import io.github.aedev.flow.data.video.browse.OnlinePlaybackGapReason
import io.github.aedev.flow.data.video.browse.OnlinePlaybackGapSource
import io.github.aedev.flow.data.video.browse.OnlineProviderCapabilityGap
import io.github.aedev.flow.data.video.browse.OnlineProviderDiscoveryResult
import io.github.aedev.flow.data.video.browse.OnlineSearchFailure
import io.github.aedev.flow.data.video.browse.OnlineTitle
import io.github.aedev.flow.data.video.browse.OnlineTitleSearchResult
import io.github.aedev.flow.data.video.browse.ProviderMatchStatus
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.data.video.browse.arrowTvEpisodePlaybackRequest
import io.github.aedev.flow.data.video.browse.assessOnlinePlayback
import io.github.aedev.flow.data.video.browse.implementedProviderIds
import io.github.aedev.flow.data.video.browse.isArrowTvEpisodePosition
import io.github.aedev.flow.data.video.browse.isSafeArrowTvEpisodeName
import io.github.aedev.flow.data.video.browse.isSafeArrowTvTmdbId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Owns submitted online catalog search and lazy provider-page lookup for [VideoBrowseViewModel].
 * Search and lookup jobs are cancelled and generation-guarded so a slow response cannot replace a
 * newer query, title or episode; successful provider lookups are cached by title and episode.
 * A selected series episode is also planned through [EpisodePlaybackFacade] on demand: the
 * provider-native tier first, the official fallback only when no provider resolved.
 */
internal class VideoBrowseOnlineSearchController(
    private val search: OnlineMediaSearch?,
    private val nativeDiscovery: NativeProviderCatalogDiscovery? = null,
    private val episodePlayback: EpisodePlaybackFacade? = null,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<VideoBrowseUiState>,
) {
    private var activeQuery: String? = null
    private var selectedTitle: OnlineTitle? = null
    private var searchJob: Job? = null
    private var lookupJob: Job? = null
    private var searchGeneration = 0L
    private var lookupGeneration = 0L
    private val nativePlayback = OnlineNativePlaybackResolver(nativeDiscovery)
    private val lookupCache = HashMap<String, CachedOnlineLookup>()

    fun onQueryChanged(query: String) {
        val normalized = normalize(query)
        if (normalized.isEmpty() || normalized != activeQuery) {
            cancelWork()
            activeQuery = null
            selectedTitle = null
            state.update { current ->
                current.copy(
                    onlineSearchState = OnlineTitleSearchUiState.Idle,
                    selectedOnlineTitleKey = null,
                    selectedOnlineEpisode = null,
                    onlineDiscoveryState = OnlineProviderLookupUiState.Idle,
                )
            }
        }
    }

    fun submitSearch() {
        val normalized = normalize(state.value.query)
        if (normalized.isEmpty()) return
        val current = state.value.onlineSearchState
        if (activeQuery == normalized && (current is OnlineTitleSearchUiState.Loading || current is OnlineTitleSearchUiState.Loaded)) {
            return
        }
        runSearch(normalized)
    }

    fun retrySearch() {
        val normalized = normalize(state.value.query)
        if (normalized.isEmpty()) return
        runSearch(normalized)
    }

    fun selectTitle(title: OnlineTitle) {
        val current = state.value
        val sameSelection =
            current.selectedOnlineTitleKey == title.catalogKey &&
                current.selectedOnlineEpisode == null &&
                current.onlineDiscoveryState is OnlineProviderLookupUiState.Loading
        if (sameSelection) return
        val alreadyLoaded =
            current.selectedOnlineTitleKey == title.catalogKey &&
                current.selectedOnlineEpisode == null &&
                current.onlineDiscoveryState is OnlineProviderLookupUiState.Loaded
        if (alreadyLoaded) return
        lookupJob?.cancel()
        lookupGeneration++
        selectedTitle = title
        state.update { currentState ->
            currentState.copy(
                selectedOnlineTitleKey = title.catalogKey,
                selectedOnlineEpisode = null,
                onlineDiscoveryState = OnlineProviderLookupUiState.Loading(title, episode = null),
            )
        }
        runLookup(title, episode = null, force = false)
    }

    fun selectEpisode(request: OnlineEpisodeRequest) {
        val title = currentTitle() ?: return
        val episodes = title.episodes
        if (episodes.isNotEmpty() && episodes.none { it.season == request.season && it.episode == request.episode }) {
            return
        }
        val current = state.value
        if (current.selectedOnlineEpisode == request && current.onlineDiscoveryState.titleKey() == title.catalogKey) {
            val lookup = current.onlineDiscoveryState
            if (lookup is OnlineProviderLookupUiState.Loading || lookup is OnlineProviderLookupUiState.Loaded) return
        }
        lookupJob?.cancel()
        lookupGeneration++
        selectedTitle = title
        state.update { currentState ->
            currentState.copy(
                selectedOnlineTitleKey = title.catalogKey,
                selectedOnlineEpisode = request,
                onlineDiscoveryState = OnlineProviderLookupUiState.Loading(title, request),
            )
        }
        runLookup(title, request, force = false)
    }

    fun retryLookup() {
        val title = currentTitle() ?: return
        val episode = state.value.selectedOnlineEpisode
        lookupCache.remove(cacheKey(title, episode))
        lookupJob?.cancel()
        lookupGeneration++
        state.update { current ->
            current.copy(
                onlineDiscoveryState = OnlineProviderLookupUiState.Loading(title, episode),
            )
        }
        runLookup(title, episode, force = true)
    }

    fun clearSelection() {
        if (state.value.selectedOnlineTitleKey == null) return
        lookupJob?.cancel()
        lookupJob = null
        lookupGeneration++
        selectedTitle = null
        state.update { current ->
            current.copy(
                selectedOnlineTitleKey = null,
                selectedOnlineEpisode = null,
                onlineDiscoveryState = OnlineProviderLookupUiState.Idle,
            )
        }
    }

    fun cancel() {
        cancelWork()
        activeQuery = null
        selectedTitle = null
        state.update { current ->
            current.copy(
                onlineSearchState = OnlineTitleSearchUiState.Idle,
                selectedOnlineTitleKey = null,
                selectedOnlineEpisode = null,
                onlineDiscoveryState = OnlineProviderLookupUiState.Idle,
            )
        }
    }

    private fun runSearch(normalized: String) {
        searchJob?.cancel()
        lookupJob?.cancel()
        searchGeneration++
        lookupGeneration++
        val generation = searchGeneration
        activeQuery = normalized
        selectedTitle = null
        state.update { current ->
            current.copy(
                onlineSearchState = OnlineTitleSearchUiState.Loading(normalized),
                selectedOnlineTitleKey = null,
                selectedOnlineEpisode = null,
                onlineDiscoveryState = OnlineProviderLookupUiState.Idle,
                searchResults = emptyList(),
                searchPartialFailure = null,
            )
        }
        val activeSearch = search
        if (activeSearch == null) {
            state.update { current ->
                current.copy(
                    onlineSearchState =
                        OnlineTitleSearchUiState.Loaded(
                            OnlineTitleSearchResult(
                                query = normalized,
                                kinds = ONLINE_KINDS,
                                failures =
                                    listOf(
                                        OnlineSearchFailure(
                                            operation = "search:configuration",
                                            message = "Online title search is not configured",
                                        ),
                                    ),
                            ),
                        ),
                )
            }
            return
        }
        searchJob =
            scope.launch {
                val result =
                    try {
                        activeSearch.searchTitles(normalized, ONLINE_KINDS)
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (error: Exception) {
                        OnlineTitleSearchResult(
                            query = normalized,
                            kinds = ONLINE_KINDS,
                            failures =
                                listOf(
                                    OnlineSearchFailure(
                                        operation = "search:exception",
                                        message = error.message ?: error.javaClass.simpleName,
                                    ),
                                ),
                        )
                    }
                if (generation == searchGeneration && activeQuery == normalized) {
                    state.update { current ->
                        if (normalize(current.query) == normalized) {
                            current.copy(onlineSearchState = OnlineTitleSearchUiState.Loaded(result))
                        } else {
                            current
                        }
                    }
                }
            }
    }

    private fun runLookup(
        title: OnlineTitle,
        episode: OnlineEpisodeRequest?,
        force: Boolean,
    ) {
        val key = cacheKey(title, episode)
        if (!force) {
            val cached = lookupCache[key]
            if (cached != null) {
                selectedTitle = cached.providerResult.title
                state.update { current ->
                    current.copy(
                        onlineDiscoveryState =
                            OnlineProviderLookupUiState.Loaded(cached.providerResult, episode, cached.playback),
                    )
                }
                return
            }
        }
        val generation = lookupGeneration
        val activeSearch = search
        if (activeSearch == null) {
            val failed =
                OnlineProviderDiscoveryResult(
                    title = title,
                    failures =
                        listOf(
                            OnlineSearchFailure(
                                operation = "provider:configuration",
                                message = "Online provider lookup is not configured",
                            ),
                        ),
                )
            lookupJob =
                scope.launch {
                    val native = resolveNativeSafe(title, episode)
                    val playback = assessOnlinePlayback(title, episode, failed, native)
                    if (
                        generation == lookupGeneration &&
                        state.value.selectedOnlineTitleKey == title.catalogKey &&
                        state.value.selectedOnlineEpisode == episode
                    ) {
                        lookupCache[key] = CachedOnlineLookup(failed, playback)
                        selectedTitle = failed.title
                        state.update { current ->
                            current.copy(
                                onlineDiscoveryState =
                                    OnlineProviderLookupUiState.Loaded(failed, episode, playback),
                            )
                        }
                    }
                }
            return
        }
        lookupJob =
            scope.launch {
                val providerDeferred =
                    async {
                        try {
                            activeSearch.discoverProviders(title, episode) { enriched ->
                                if (isCurrentLookup(generation, title, episode)) {
                                    state.update { current ->
                                        if (
                                            current.selectedOnlineTitleKey == title.catalogKey &&
                                            current.selectedOnlineEpisode == episode
                                        ) {
                                            current.copy(
                                                onlineDiscoveryState =
                                                    OnlineProviderLookupUiState.Loading(enriched, episode),
                                            )
                                        } else {
                                            current
                                        }
                                    }
                                }
                            }
                        } catch (cancellation: CancellationException) {
                            throw cancellation
                        } catch (error: Exception) {
                            OnlineProviderDiscoveryResult(
                                title = title,
                                failures =
                                    listOf(
                                        OnlineSearchFailure(
                                            operation = "provider:exception",
                                            message = error.message ?: error.javaClass.simpleName,
                                        ),
                                    ),
                            )
                        }
                    }
                val nativeDeferred = async { resolveNativeSafe(title, episode) }
                val result = providerDeferred.await()
                if (!isCurrentLookup(generation, title, episode)) return@launch
                selectedTitle = result.title
                state.update { current ->
                    current.copy(
                        onlineDiscoveryState =
                            OnlineProviderLookupUiState.Loaded(
                                result = result,
                                episode = episode,
                                isPlaybackResolving = true,
                            ),
                    )
                }
                val episodePlanDeferred = async { planEpisodePlaybackSafe(result, episode) }
                val episodePlan = episodePlanDeferred.await()
                val native = nativeDeferred.await()
                val episodeRequest = episodeRouteRequestFor(result.title, episode, episodePlan)
                val playback =
                    assessOnlinePlayback(
                        title = result.title,
                        episode = episode,
                        providerResult = result,
                        native = native,
                        adaptedProviderIds = episodePlayback?.adaptedProviderIds ?: emptySet(),
                        tierProviderIds = episodePlan?.providerNative?.implementedProviderIds() ?: emptySet(),
                    ).let { assessment ->
                        assessment.copy(episodePlan = episodePlan, episodeRequest = episodeRequest)
                    }
                if (isCurrentLookup(generation, title, episode)) {
                    lookupCache[key] = CachedOnlineLookup(result, playback)
                    selectedTitle = result.title
                    state.update { current ->
                        current.copy(
                            onlineDiscoveryState =
                                OnlineProviderLookupUiState.Loaded(result, episode, playback),
                        )
                    }
                }
            }
    }

    /**
     * Plans episode playback for the selected episode, on demand. The provider-native tier runs
     * only for providers whose page matched; the official fallback runs only when no provider
     * adapter resolved, so a YouTube source is never offered while a native one holds.
     */
    private suspend fun planEpisodePlaybackSafe(
        result: OnlineProviderDiscoveryResult,
        episode: OnlineEpisodeRequest?,
    ): EpisodePlaybackPlan? {
        val facade = episodePlayback ?: return null
        val title = result.title
        if (episode == null || title.kind != OnlineMediaKind.SERIES) return null
        val matchedProviders =
            result.providers.filter {
                it.status == ProviderMatchStatus.CONFIRMED || it.status == ProviderMatchStatus.UNVERIFIED_TEMPLATE
            }
        return try {
            facade.planEpisodePlayback(title, episode, matchedProviders)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            null
        }
    }

    /**
     * The typed episode-route request for a provider-native plan, or null when the plan is not
     * playable that way. The request carries catalog references only, never a resolved URL.
     */
    private fun episodeRouteRequestFor(
        title: OnlineTitle,
        episode: OnlineEpisodeRequest?,
        plan: EpisodePlaybackPlan?,
    ): VideoRecipePlaybackRequest? {
        if (plan == null || episode == null) return null
        val playable = plan.playable ?: return null
        if (playable.source != EpisodePlaybackSourceKind.PROVIDER_NATIVE) return null
        if (playable.playbackKind != EpisodePlaybackKind.HLS_MASTER) return null
        return arrowTvEpisodePlaybackRequest(title, episode)
    }

    /**
     * Accepts an episode-route play request only when it is exactly the one a cached plan
     * produced; the live route revalidates episode identity from its own typed args on tap.
     */
    fun prepareEpisodeRouteRequest(request: VideoRecipePlaybackRequest): VideoRecipePlaybackRequest? {
        if (request.recipeId != ArrowTvEpisodeRoute.RECIPE_ID) return null
        val input = request.input as? VideoRecipeInput.Episode ?: return null
        if (input.category != VideoBrowseCategory.TV_SERIES) return null
        if (!isSafeArrowTvTmdbId(input.titleId)) return null
        if (!isArrowTvEpisodePosition(input.episodeId)) return null
        val name = input.episodeName ?: return null
        if (!isSafeArrowTvEpisodeName(name)) return null
        val known = lookupCache.values.any { cached -> cached.playback.episodeRequest == request }
        return if (known) request else null
    }

    private suspend fun resolveNativeSafe(
        title: OnlineTitle,
        episode: OnlineEpisodeRequest?,
    ): OnlineNativePlaybackResult =
        try {
            nativePlayback.resolve(title, episode)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            OnlineNativePlaybackResult(
                gaps =
                    listOf(
                        OnlineProviderCapabilityGap(
                            providerName = "",
                            reason = OnlinePlaybackGapReason.NATIVE_PLAYBACK_UNAVAILABLE,
                            source = OnlinePlaybackGapSource.NATIVE_CATALOG,
                        ),
                    ),
            )
        }

    private data class CachedOnlineLookup(
        val providerResult: OnlineProviderDiscoveryResult,
        val playback: OnlinePlaybackAssessment,
    )

    private fun isCurrentLookup(
        generation: Long,
        title: OnlineTitle,
        episode: OnlineEpisodeRequest?,
    ): Boolean =
        generation == lookupGeneration &&
            state.value.selectedOnlineTitleKey == title.catalogKey &&
            state.value.selectedOnlineEpisode == episode

    private fun currentTitle(): OnlineTitle? =
        when (val lookup = state.value.onlineDiscoveryState) {
            is OnlineProviderLookupUiState.Loading -> lookup.title
            is OnlineProviderLookupUiState.Loaded -> lookup.result.title
            else -> selectedTitle
        }

    private fun cancelWork() {
        searchJob?.cancel()
        lookupJob?.cancel()
        searchJob = null
        lookupJob = null
        searchGeneration++
        lookupGeneration++
    }

    private fun cacheKey(
        title: OnlineTitle,
        episode: OnlineEpisodeRequest?,
    ): String =
        if (episode == null) {
            title.catalogKey
        } else {
            "${title.catalogKey}:s${episode.season}e${episode.episode}"
        }

    private fun OnlineProviderLookupUiState.titleKey(): String? =
        when (this) {
            is OnlineProviderLookupUiState.Loading -> title.catalogKey
            is OnlineProviderLookupUiState.Loaded -> result.title.catalogKey
            else -> null
        }

    private fun normalize(query: String): String = Whitespace.replace(query.trim(), " ")

    private companion object {
        val ONLINE_KINDS: Set<OnlineMediaKind> = OnlineMediaKind.entries.toSet()
        val Whitespace = Regex("""\s+""")
    }
}
