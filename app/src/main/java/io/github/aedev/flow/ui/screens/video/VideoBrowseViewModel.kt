/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.video.browse.AnantPlayRecipeCatalog
import io.github.aedev.flow.data.video.browse.ArrowTvEpisodeRoute
import io.github.aedev.flow.data.video.browse.EpisodePlaybackFacade
import io.github.aedev.flow.data.video.browse.MediaCatalogEntryMetadata
import io.github.aedev.flow.data.video.browse.MediaCatalogItem
import io.github.aedev.flow.data.video.browse.MediaCatalogMetadata
import io.github.aedev.flow.data.video.browse.MediaCatalogSearch
import io.github.aedev.flow.data.video.browse.MediaCatalogSearchIndex
import io.github.aedev.flow.data.video.browse.MediaCatalogSearchResult
import io.github.aedev.flow.data.video.browse.NativeCatalogPage
import io.github.aedev.flow.data.video.browse.NativeCatalogResult
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogDiscovery
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogMapping
import io.github.aedev.flow.data.video.browse.NativeVideoProvider
import io.github.aedev.flow.data.video.browse.NativeVideoProviderRegistry
import io.github.aedev.flow.data.video.browse.OnlineEpisodeRequest
import io.github.aedev.flow.data.video.browse.OnlineMediaSearch
import io.github.aedev.flow.data.video.browse.OnlinePlaybackAssessment
import io.github.aedev.flow.data.video.browse.OnlineTitle
import io.github.aedev.flow.data.video.browse.ProviderCatalogDiscoveryResult
import io.github.aedev.flow.data.video.browse.ProviderCatalogFailure
import io.github.aedev.flow.data.video.browse.ProviderCatalogMapping
import io.github.aedev.flow.data.video.browse.ProviderCatalogPage
import io.github.aedev.flow.data.video.browse.ProviderCatalogRecord
import io.github.aedev.flow.data.video.browse.RedBullCatalogDiscovery
import io.github.aedev.flow.data.video.browse.VerifiedPlaybackPlan
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoCatalogEntry
import io.github.aedev.flow.data.video.browse.VideoCatalogGroup
import io.github.aedev.flow.data.video.browse.VideoCatalogProvider
import io.github.aedev.flow.data.video.browse.VideoCatalogSource
import io.github.aedev.flow.data.video.browse.VideoProviderInput
import io.github.aedev.flow.data.video.browse.VideoProviderUnavailable
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.data.video.browse.isRedBullContentId
import io.github.aedev.flow.data.video.browse.isSafeRedBullStableId
import io.github.aedev.flow.data.video.browse.isSupportedRedBullCategory
import io.github.aedev.flow.data.video.browse.ownsPlaybackRequest
import io.github.aedev.flow.data.video.browse.verifiedPlaybackRequestOrder
import io.github.aedev.flow.utils.LoadErrorKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface VideoBrowseContent {
    data object Loading : VideoBrowseContent

    data class Available(
        val source: VideoCatalogSource,
        val groups: List<VideoCatalogGroup>,
        val genericFailure: LoadErrorKind? = null,
        val partialFailure: LoadErrorKind? = null,
    ) : VideoBrowseContent {
        val entries: List<VideoCatalogEntry>
            get() = groups.flatMap(VideoCatalogGroup::selections)
    }

    data class Unavailable(
        val reason: VideoProviderUnavailable,
    ) : VideoBrowseContent

    data class Error(
        val kind: LoadErrorKind,
    ) : VideoBrowseContent
}

data class VideoBrowseUiState(
    val selected: VideoBrowseCategory = VideoBrowseCategory.MOVIES,
    val content: VideoBrowseContent = VideoBrowseContent.Loading,
    val query: String = "",
    val searchCategory: VideoBrowseCategory? = null,
    val searchResults: List<MediaCatalogSearchResult> = emptyList(),
    val searchSource: VideoCatalogSource = VideoCatalogSource.ANANTPLAY_RECIPE,
    val searchPartialFailure: LoadErrorKind? = null,
    /** True while provider catalogs are still being fetched for the current search. */
    val searchLoadingMore: Boolean = false,
    val onlineSearchState: OnlineTitleSearchUiState = OnlineTitleSearchUiState.Idle,
    val selectedOnlineTitleKey: String? = null,
    val selectedOnlineEpisode: OnlineEpisodeRequest? = null,
    val onlineDiscoveryState: OnlineProviderLookupUiState = OnlineProviderLookupUiState.Idle,
) {
    val isSearching: Boolean get() = query.isNotBlank()
}

@HiltViewModel
class VideoBrowseViewModel
    @Inject
    constructor(
        private val provider: VideoCatalogProvider,
        private val discovery: RedBullCatalogDiscovery? = null,
        private val nativeDiscovery: NativeProviderCatalogDiscovery? = null,
        private val onlineSearch: OnlineMediaSearch? = null,
        private val episodePlayback: EpisodePlaybackFacade? = null,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(VideoBrowseUiState())
        val uiState: StateFlow<VideoBrowseUiState> = _uiState.asStateFlow()
        private val onlineSearchController =
            VideoBrowseOnlineSearchController(onlineSearch, nativeDiscovery, episodePlayback, viewModelScope, _uiState)
        private var loadJob: Job? = null
        private var discoveryJob: Job? = null
        private var discoveriesRunning = 0
        private var discoveryAttempted = false
        private var redBullPartialFailure: LoadErrorKind? = null
        private val nativeAttempted = HashSet<NativeVideoProvider>()
        private val nativeRunning = HashSet<NativeVideoProvider>()
        private val nativePages = LinkedHashMap<NativeVideoProvider, NativeCatalogPage>()
        private val nativePartialFailures = LinkedHashMap<NativeVideoProvider, LoadErrorKind>()
        private val discoveredByKey = HashMap<String, ProviderCatalogRecord>()
        private val staticSearchIndex: MediaCatalogSearchIndex by lazy { MediaCatalogSearch.recipeCatalog() }
        private val staticCatalogKeys: Set<String> by lazy {
            VideoBrowseCategory.entries
                .flatMap { category ->
                    AnantPlayRecipeCatalog.recipeIdsFor(category).flatMap { recipeId ->
                        AnantPlayRecipeCatalog.entriesFor(
                            recipeId = recipeId,
                            input = VideoRecipeInput.Browse(category = category, query = ""),
                        )
                    }
                }.map(VideoCatalogEntry::key)
                .toSet()
        }
        private var mergedSearchIndex: MediaCatalogSearchIndex? = null

        init {
            load(VideoBrowseCategory.MOVIES)
        }

        private fun activeSearchIndex(): MediaCatalogSearchIndex = mergedSearchIndex ?: staticSearchIndex

        fun select(category: VideoBrowseCategory) {
            if (_uiState.value.selected == category) return
            load(category)
        }

        fun retry() {
            load(_uiState.value.selected)
        }

        fun updateQuery(query: String) {
            val current = _uiState.value
            if (query.isBlank()) {
                onlineSearchController.cancel()
                _uiState.value =
                    current.copy(
                        query = query,
                        searchCategory = null,
                        searchResults = emptyList(),
                        searchSource = VideoCatalogSource.ANANTPLAY_RECIPE,
                        searchPartialFailure = null,
                        onlineSearchState = OnlineTitleSearchUiState.Idle,
                        selectedOnlineTitleKey = null,
                        selectedOnlineEpisode = null,
                        onlineDiscoveryState = OnlineProviderLookupUiState.Idle,
                    )
                return
            }
            if (current.query == query) return
            onlineSearchController.onQueryChanged(query)
            val updated = _uiState.value
            val results = activeSearchIndex().search(query, updated.searchCategory)
            _uiState.value =
                updated.copy(
                    query = query,
                    searchResults = results,
                    searchSource = searchSourceFor(results),
                    searchPartialFailure = currentSearchFailure(updated.searchCategory),
                )
            maybeLoadDiscovery()
        }

        fun submitSearch() {
            onlineSearchController.submitSearch()
        }

        fun retryOnlineSearch() {
            onlineSearchController.retrySearch()
        }

        fun selectOnlineTitle(title: OnlineTitle) {
            onlineSearchController.selectTitle(title)
        }

        fun selectOnlineEpisode(episode: OnlineEpisodeRequest) {
            onlineSearchController.selectEpisode(episode)
        }

        fun retryOnlineDiscovery() {
            onlineSearchController.retryLookup()
        }

        fun clearOnlineSelection() {
            onlineSearchController.clearSelection()
        }

        fun clearQuery() {
            updateQuery("")
        }

        fun setSearchCategory(category: VideoBrowseCategory?) {
            val current = _uiState.value
            if (current.searchCategory == category) return
            val query = current.query
            val results = if (query.isBlank()) emptyList() else activeSearchIndex().search(query, category)
            _uiState.value =
                current.copy(
                    searchCategory = category,
                    searchResults = results,
                    searchSource = searchSourceFor(results),
                    searchPartialFailure = if (query.isBlank()) null else currentSearchFailure(category),
                )
            maybeLoadDiscovery()
        }

        fun retrySearchDiscovery() {
            if (_uiState.value.query.isBlank()) return
            var retryNeeded = false
            if (redBullPartialFailure != null && discovery != null) {
                redBullPartialFailure = null
                discoveryAttempted = false
                retryNeeded = true
            }
            if (nativePartialFailures.isNotEmpty() && nativeDiscovery != null) {
                val failed = nativePartialFailures.keys.toList()
                failed.forEach { provider ->
                    nativePartialFailures.remove(provider)
                    nativeAttempted.remove(provider)
                }
                retryNeeded = true
            }
            if (!retryNeeded) return
            _uiState.update { state ->
                state.copy(searchPartialFailure = currentSearchFailure(state.searchCategory))
            }
            maybeLoadDiscovery()
        }

        internal fun prepareRecipePlayback(request: VideoRecipePlaybackRequest): VideoRecipePlaybackRequest? {
            val input = request.input
            if (AnantPlayRecipeCatalog.playableStreamFor(request.recipeId, input) != null) return request
            if (request.recipeId == ArrowTvEpisodeRoute.RECIPE_ID) {
                return onlineSearchController.prepareEpisodeRouteRequest(request)
            }
            val nativeProvider = NativeVideoProviderRegistry.providerForRecipeId(request.recipeId)
            if (nativeProvider != null) {
                val catalogDiscovery = nativeDiscovery ?: return null
                if (nativeProvider.rightsReviewRequired) return null
                val expected = request.expectedContentId?.takeIf(String::isNotBlank)
                if (request.expectedContentId != null && expected == null) return null
                val record =
                    catalogDiscovery.cachedRecord(
                        recipeId = request.recipeId,
                        input = input,
                        expectedContentId = expected,
                        allowRightsReview = false,
                    ) ?: return null
                if (record.recipeId != request.recipeId) return null
                return request.copy(expectedContentId = record.providerContentId)
            }
            val title = input as? VideoRecipeInput.Title ?: return null
            if (request.recipeId != AnantPlayRecipeCatalog.RECIPE_RED_BULL) return null
            if (!isSupportedRedBullCategory(title.category)) return null
            if (!isSafeRedBullStableId(title.titleId)) return null
            val record = discoveredByKey["${request.recipeId}:${title.titleId}"] ?: return null
            if (!record.isVerifiedPlayableRedBullRecord() || record.recipeId != request.recipeId) return null
            if (record.stableId != title.titleId) return null
            if (!isRedBullContentId(record.providerContentId)) return null
            val expected = request.expectedContentId?.takeIf(String::isNotBlank)
            if (expected != null && expected != record.providerContentId) return null
            return request.copy(expectedContentId = record.providerContentId)
        }

        internal fun prepareRecipePlaybackPlan(
            request: VideoRecipePlaybackRequest,
            playback: OnlinePlaybackAssessment?,
        ): VerifiedPlaybackPlan? {
            val ordered = verifiedPlaybackRequestOrder(request, playback)
            val primary = prepareRecipePlayback(ordered.first()) ?: return null
            val fallbacks =
                ordered
                    .drop(1)
                    .mapNotNull { candidate ->
                        if (playback == null || !playback.ownsPlaybackRequest(candidate)) {
                            null
                        } else {
                            prepareRecipePlayback(candidate)?.takeIf { it != primary }
                        }
                    }.distinct()
            return VerifiedPlaybackPlan(listOf(primary) + fallbacks)
        }

        private fun maybeLoadDiscovery() {
            val current = _uiState.value
            if (current.query.isBlank()) return
            val catalogDiscovery = discovery?.takeIf { !discoveryAttempted }
            val nativeCatalogDiscovery = nativeDiscovery
            val nativeProviders =
                if (nativeCatalogDiscovery == null) {
                    emptyList()
                } else {
                    neededNativeProviders(current.searchCategory)
                }
            if (catalogDiscovery == null && nativeProviders.isEmpty()) return
            if (catalogDiscovery != null) discoveryAttempted = true
            nativeAttempted += nativeProviders
            nativeRunning += nativeProviders
            // Shown as "searching more sources" so an empty first result is not read as "nothing here".
            discoveriesRunning++
            _uiState.update { it.copy(searchLoadingMore = true) }
            discoveryJob =
                viewModelScope.launch {
                    try {
                        coroutineScope {
                            if (catalogDiscovery != null) {
                                launch { performRedBullDiscovery(catalogDiscovery) }
                            }
                            if (nativeCatalogDiscovery != null && nativeProviders.isNotEmpty()) {
                                launch { performNativeDiscovery(nativeCatalogDiscovery, nativeProviders) }
                            }
                        }
                    } finally {
                        discoveriesRunning--
                        if (discoveriesRunning == 0) _uiState.update { it.copy(searchLoadingMore = false) }
                    }
                }
        }

        private fun neededNativeProviders(category: VideoBrowseCategory?): List<NativeVideoProvider> =
            NativeVideoProviderRegistry.allProviders.filter { provider ->
                (provider !in nativeAttempted || hasAged(provider)) &&
                    (category == null || category in provider.categories)
            }

        // Fork: a source asked earlier on this screen is asked again once its catalog has aged, so a live listing
        // doesn't stay as it was when the screen opened. A failed source still waits for Retry.
        private fun hasAged(provider: NativeVideoProvider): Boolean =
            provider in nativePages &&
                provider !in nativeRunning &&
                provider !in nativePartialFailures &&
                nativeDiscovery?.isFresh(provider) == false

        private suspend fun performRedBullDiscovery(catalogDiscovery: RedBullCatalogDiscovery) {
            val result =
                try {
                    catalogDiscovery.discover()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    null
                }
            when (result) {
                is ProviderCatalogDiscoveryResult.Loaded -> {
                    redBullPartialFailure = null
                    applyDiscoveredRecords(result.records)
                }

                is ProviderCatalogDiscoveryResult.Failed -> {
                    redBullPartialFailure = result.reason.toLoadErrorKind()
                }

                null -> {
                    redBullPartialFailure = LoadErrorKind.OTHER
                }
            }
            publishSearchResults()
        }

        private suspend fun performNativeDiscovery(
            catalogDiscovery: NativeProviderCatalogDiscovery,
            providers: List<NativeVideoProvider>,
        ) {
            // Fork: each source shows as soon as it answers; one slow or blocked source no longer holds back the rest.
            coroutineScope {
                providers.distinct().forEach { provider ->
                    launch {
                        val result =
                            try {
                                catalogDiscovery.discover(provider)
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                null
                            } finally {
                                nativeRunning -= provider
                            }
                        when (result) {
                            is NativeCatalogResult.Loaded -> {
                                nativePages[provider] = result.page
                                nativePartialFailures.remove(provider)
                            }

                            is NativeCatalogResult.Failed -> {
                                nativePartialFailures[provider] = result.reason.toLoadErrorKind()
                            }

                            null -> {
                                nativePartialFailures[provider] = LoadErrorKind.OTHER
                            }
                        }
                        rebuildSearchIndex()
                        publishSearchResults()
                    }
                }
            }
        }

        private fun publishSearchResults() {
            val current = _uiState.value
            if (current.query.isBlank() || current.onlineSearchState !is OnlineTitleSearchUiState.Idle) return
            val results = activeSearchIndex().search(current.query, current.searchCategory)
            _uiState.update { state ->
                if (state.query == current.query && state.searchCategory == current.searchCategory) {
                    state.copy(
                        searchResults = results,
                        searchSource = searchSourceFor(results),
                        searchPartialFailure = currentSearchFailure(current.searchCategory),
                    )
                } else {
                    state
                }
            }
        }

        /**
         * A source that failed and could have answered a search in [category]: one outside it says nothing about
         * these results, and Retry, which refetches only the sources in the category, could never clear it.
         */
        private fun currentSearchFailure(category: VideoBrowseCategory?): LoadErrorKind? =
            redBullPartialFailure?.takeIf { category == null || isSupportedRedBullCategory(category) }
                ?: nativePartialFailures.entries.firstOrNull { category == null || category in it.key.categories }?.value

        private fun searchSourceFor(results: List<MediaCatalogSearchResult>): VideoCatalogSource {
            val sources = results.flatMap(MediaCatalogSearchResult::sources).toSet()
            return if (sources.isNotEmpty() && VideoCatalogSource.PROVIDER_CATALOG in sources &&
                VideoCatalogSource.ANANTPLAY_RECIPE !in sources
            ) {
                VideoCatalogSource.PROVIDER_CATALOG
            } else {
                VideoCatalogSource.ANANTPLAY_RECIPE
            }
        }

        private fun ProviderCatalogFailure.toLoadErrorKind(): LoadErrorKind =
            when (this) {
                ProviderCatalogFailure.REFUSED -> LoadErrorKind.REFUSED
                ProviderCatalogFailure.NETWORK -> LoadErrorKind.OFFLINE
                ProviderCatalogFailure.INVALID_RESPONSE -> LoadErrorKind.OTHER
            }

        private fun applyDiscoveredRecords(records: List<ProviderCatalogRecord>) {
            val discovered =
                records
                    .filter { it.isVerifiedPlayableRedBullRecord() && it.key !in staticCatalogKeys }
                    .distinctBy { it.key }
            discoveredByKey.clear()
            for (record in discovered) {
                discoveredByKey[record.key] = record
            }
            rebuildSearchIndex()
        }

        private fun rebuildSearchIndex() {
            val redBullRecords = discoveredByKey.values.toList()
            val redBullCategories = listOf(VideoBrowseCategory.TV_SERIES, VideoBrowseCategory.SPORTS)
            val redBullItems: List<MediaCatalogItem> =
                redBullCategories.flatMap { category ->
                    ProviderCatalogMapping.mediaCatalogItems(redBullRecords, category)
                }
            val redBullMetadata = ProviderCatalogMapping.metadata(redBullRecords).entries
            val nativeItems = ArrayList<MediaCatalogItem>()
            val nativeMetadata = LinkedHashMap<String, MediaCatalogEntryMetadata>()
            val seenKeys = HashSet<String>(staticCatalogKeys)
            seenKeys += discoveredByKey.keys
            for (provider in NativeVideoProvider.allProviders) {
                val page = nativePages[provider] ?: continue
                val playbackEnabled = !provider.rightsReviewRequired
                val pageMetadata = NativeProviderCatalogMapping.metadata(page).entries
                for (record in page.records) {
                    if (!seenKeys.add(record.key)) continue
                    val item =
                        NativeProviderCatalogMapping.toMediaCatalogItem(
                            record = record,
                            page = page,
                            playbackEnabled = playbackEnabled,
                        )
                    nativeItems += item
                    pageMetadata[record.key]?.let { metadata -> nativeMetadata[record.key] = metadata }
                }
            }
            mergedSearchIndex =
                MediaCatalogSearch.recipeCatalog(
                    metadata = MediaCatalogMetadata(redBullMetadata + nativeMetadata),
                    additionalItems = redBullItems + nativeItems,
                )
        }

        private fun load(category: VideoBrowseCategory) {
            loadJob?.cancel()
            _uiState.update { it.copy(selected = category, content = VideoBrowseContent.Loading) }
            loadJob =
                viewModelScope.launch {
                    try {
                        val content = loadRecipes(category)
                        _uiState.update { it.copy(selected = category, content = content) }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        _uiState.update {
                            it.copy(
                                selected = category,
                                content = VideoBrowseContent.Error(LoadErrorKind.of(error)),
                            )
                        }
                    }
                }
        }

        private suspend fun loadRecipes(category: VideoBrowseCategory): VideoBrowseContent {
            val recipeIds = AnantPlayRecipeCatalog.recipeIdsFor(category)
            if (recipeIds.isEmpty()) {
                return VideoBrowseContent.Unavailable(VideoProviderUnavailable.PROVIDER_NOT_CONFIGURED)
            }
            val entries = ArrayList<VideoCatalogEntry>()
            var loaded = false
            var loadedSource: VideoCatalogSource? = null
            var pageFailure: LoadErrorKind? = null
            var partialFailure: LoadErrorKind? = null
            var loadError: LoadErrorKind? = null
            var unavailable: VideoProviderUnavailable? = null
            for (recipeId in recipeIds) {
                val input =
                    VideoProviderInput.AnantPlayRecipe(
                        recipeId = recipeId,
                        input = VideoRecipeInput.Browse(category = category, query = ""),
                    )
                try {
                    when (val page = provider.load(input)) {
                        is ProviderCatalogPage.Loaded -> {
                            loaded = true
                            if (loadedSource == null) loadedSource = page.source
                            if (pageFailure == null) pageFailure = page.genericFailure
                            entries += page.entries
                        }

                        is ProviderCatalogPage.Unsupported -> {
                            if (unavailable == null) unavailable = page.reason
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if (loadError == null) loadError = LoadErrorKind.of(error)
                    if (partialFailure == null) partialFailure = loadError
                }
            }
            val errorKind = loadError
            val unavailableReason = unavailable
            return when {
                loaded -> {
                    VideoBrowseContent.Available(
                        source = loadedSource ?: VideoCatalogSource.ANANTPLAY_RECIPE,
                        groups = groupVideoBrowseEntries(entries),
                        genericFailure = pageFailure,
                        partialFailure = partialFailure,
                    )
                }

                errorKind != null -> {
                    VideoBrowseContent.Error(errorKind)
                }

                unavailableReason != null -> {
                    VideoBrowseContent.Unavailable(unavailableReason)
                }

                else -> {
                    VideoBrowseContent.Unavailable(VideoProviderUnavailable.PROVIDER_NOT_CONFIGURED)
                }
            }
        }
    }
