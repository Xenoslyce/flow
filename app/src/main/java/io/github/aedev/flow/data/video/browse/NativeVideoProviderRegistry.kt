/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import java.time.Instant

sealed interface NativeProviderSearchResult {
    data class Loaded(
        val provider: NativeVideoProvider,
        val page: NativeCatalogPage,
        val matches: List<MediaCatalogSearchResult>,
    ) : NativeProviderSearchResult

    data class Failed(
        val reason: ProviderCatalogFailure,
    ) : NativeProviderSearchResult
}

/**
 * One typed entry point for the supported public native providers: catalog loading,
 * local catalog search, playback-request construction and on-tap playback resolution.
 *
 * Every provider exposes its exact HTTPS page and playback allowlist through [policy], and the
 * strict fetcher validates every URL before transport. Catalog pages never contain resolved stream
 * URLs; [resolvePlayback] derives a fresh URL only for the tapped typed input and marks expiring
 * routes ephemeral.
 */
object NativeVideoProviderRegistry {
    val strictPageFetcher: RecipePageFetcher = StrictNativeProviderPageFetcher()

    private val adapters: Map<NativeVideoProvider, NativeVideoProviderAdapter> =
        NativeVideoProvider.entries.associateWith(::createAdapter)

    /** The fourteen supported native providers in authoritative order. */
    val providers: List<NativeVideoProvider> = NativeVideoProvider.entries
    val allProviders: List<NativeVideoProvider> = NativeVideoProvider.allProviders
    val recipeIds: Set<String> = providers.mapTo(LinkedHashSet()) { it.recipeId }

    fun providerForRecipeId(recipeId: String): NativeVideoProvider? = providers.firstOrNull { it.recipeId == recipeId }

    fun policy(provider: NativeVideoProvider): NativeProviderRequestPolicy = NativeProviderPolicies.forProvider(provider)

    fun policyForRecipeId(recipeId: String): NativeProviderRequestPolicy? = NativeProviderPolicies.forRecipeId(recipeId)

    fun adapter(provider: NativeVideoProvider): NativeVideoProviderAdapter = adapters.getValue(provider)

    fun supportsQuerySearch(provider: NativeVideoProvider): Boolean = adapter(provider).supportsQuerySearch

    /**
     * Returns the adapter for [provider]. [rightsApproved] is only meaningful for a provider
     * flagged [NativeVideoProvider.rightsReviewRequired]: it stays disabled unless the owner
     * explicitly passes `true` after completing the rights/eligibility review.
     */
    fun adapter(
        provider: NativeVideoProvider,
        rightsApproved: Boolean,
    ): NativeVideoProviderAdapter =
        when {
            !provider.rightsReviewRequired || !rightsApproved -> {
                adapters.getValue(provider)
            }

            provider == NativeVideoProvider.EASTERN_EUROPEAN_MOVIES -> {
                EasternEuropeanMoviesNativeAdapter(rightsApproved = true)
            }

            else -> {
                adapters.getValue(provider)
            }
        }

    fun adapterForRecipeId(recipeId: String): NativeVideoProviderAdapter? = providerForRecipeId(recipeId)?.let(adapters::getValue)

    fun supports(
        provider: NativeVideoProvider,
        input: VideoRecipeInput,
    ): Boolean =
        when (provider) {
            NativeVideoProvider.OTCS -> {
                input is VideoRecipeInput.Live && input.category == VideoBrowseCategory.LIVE_TV
            }

            NativeVideoProvider.OK_RU -> {
                when (input) {
                    is VideoRecipeInput.Title -> input.category == VideoBrowseCategory.MOVIES
                    is VideoRecipeInput.Live -> input.category in provider.categories
                    else -> false
                }
            }

            NativeVideoProvider.B98 -> {
                input is VideoRecipeInput.Title && input.category == VideoBrowseCategory.TV_SERIES
            }

            NativeVideoProvider.UBU,
            NativeVideoProvider.DVIDS,
            NativeVideoProvider.NFAJ,
            NativeVideoProvider.CINEMATA,
            NativeVideoProvider.ARTE,
            NativeVideoProvider.TOKYVIDEO,
            NativeVideoProvider.EASTERN_EUROPEAN_MOVIES,
            NativeVideoProvider.INTERNET_ARCHIVE,
            NativeVideoProvider.NASA,
            NativeVideoProvider.NFB,
            NativeVideoProvider.FRAMATUBE,
            -> {
                input is VideoRecipeInput.Title && input.category == VideoBrowseCategory.MOVIES
            }

            else -> {
                false
            }
        }

    fun playbackRequest(
        provider: NativeVideoProvider,
        input: VideoRecipeInput,
    ): VideoRecipePlaybackRequest? =
        if (supports(provider, input)) {
            VideoRecipePlaybackRequest(recipeId = provider.recipeId, input = input)
        } else {
            null
        }

    fun playbackRequestForRecipeId(
        recipeId: String,
        input: VideoRecipeInput,
    ): VideoRecipePlaybackRequest? = providerForRecipeId(recipeId)?.let { provider -> playbackRequest(provider, input) }

    suspend fun loadCatalog(
        provider: NativeVideoProvider,
        fetcher: RecipePageFetcher = strictPageFetcher,
        now: Instant = Instant.now(),
    ): NativeCatalogResult = adapter(provider).loadCatalog(fetcher, now)

    suspend fun search(
        provider: NativeVideoProvider,
        query: String,
        category: VideoBrowseCategory? = null,
        fetcher: RecipePageFetcher = strictPageFetcher,
        now: Instant = Instant.now(),
        rightsApproved: Boolean = false,
    ): NativeProviderSearchResult =
        when (val loaded = loadCatalog(provider, fetcher, now)) {
            is NativeCatalogResult.Failed -> {
                NativeProviderSearchResult.Failed(loaded.reason)
            }

            is NativeCatalogResult.Loaded -> {
                val playbackEnabled = !provider.rightsReviewRequired || rightsApproved
                val index =
                    NativeProviderCatalogMapping.searchIndex(
                        page = loaded.page,
                        playbackEnabled = playbackEnabled,
                    )
                NativeProviderSearchResult.Loaded(
                    provider = provider,
                    page = loaded.page,
                    matches = index.search(query, category),
                )
            }
        }

    suspend fun searchCatalog(
        provider: NativeVideoProvider,
        request: NativeCatalogSearchRequest,
        category: VideoBrowseCategory? = null,
        fetcher: RecipePageFetcher = strictPageFetcher,
        now: Instant = Instant.now(),
        rightsApproved: Boolean = false,
    ): NativeProviderSearchResult =
        when (
            val loaded =
                adapter(provider, rightsApproved).searchCatalog(
                    fetcher = fetcher,
                    now = now,
                    request = request,
                )
        ) {
            is NativeCatalogResult.Failed -> {
                NativeProviderSearchResult.Failed(loaded.reason)
            }

            is NativeCatalogResult.Loaded -> {
                val playbackEnabled = !provider.rightsReviewRequired || rightsApproved
                val index =
                    NativeProviderCatalogMapping.searchIndex(
                        page = loaded.page,
                        playbackEnabled = playbackEnabled,
                    )
                NativeProviderSearchResult.Loaded(
                    provider = provider,
                    page = loaded.page,
                    matches = index.search(request.normalizedQuery, category),
                )
            }
        }

    suspend fun resolvePlayback(
        provider: NativeVideoProvider,
        input: VideoRecipeInput,
        fetcher: RecipePageFetcher = strictPageFetcher,
        now: Instant = Instant.now(),
        rightsApproved: Boolean = false,
    ): NativePlaybackResolution =
        if (!supports(provider, input)) {
            NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT)
        } else {
            adapter(provider, rightsApproved).resolvePlayback(fetcher, input, now)
        }

    suspend fun resolvePlayback(
        request: VideoRecipePlaybackRequest,
        fetcher: RecipePageFetcher = strictPageFetcher,
        now: Instant = Instant.now(),
        rightsApproved: Boolean = false,
    ): NativePlaybackResolution {
        val provider =
            providerForRecipeId(request.recipeId)
                ?: return NativePlaybackResolution.Failed(NativePlaybackFailure.UNKNOWN_PROVIDER)
        return resolvePlayback(provider, request.input, fetcher, now, rightsApproved)
    }

    suspend fun resolvePlaybackForRecipeId(
        recipeId: String,
        input: VideoRecipeInput,
        fetcher: RecipePageFetcher = strictPageFetcher,
        now: Instant = Instant.now(),
        rightsApproved: Boolean = false,
    ): NativePlaybackResolution {
        val provider =
            providerForRecipeId(recipeId)
                ?: return NativePlaybackResolution.Failed(NativePlaybackFailure.UNKNOWN_PROVIDER)
        return resolvePlayback(provider, input, fetcher, now, rightsApproved)
    }

    private fun createAdapter(provider: NativeVideoProvider): NativeVideoProviderAdapter =
        when (provider) {
            NativeVideoProvider.UBU -> UbuNativeAdapter()
            NativeVideoProvider.DVIDS -> DvidsNativeAdapter()
            NativeVideoProvider.NFAJ -> NfajNativeAdapter()
            NativeVideoProvider.CINEMATA -> CinemataNativeAdapter()
            NativeVideoProvider.ARTE -> ArteNativeAdapter()
            NativeVideoProvider.OK_RU -> OkRuNativeAdapter()
            NativeVideoProvider.TOKYVIDEO -> TokyVideoNativeAdapter()
            NativeVideoProvider.B98 -> B98NativeAdapter()
            NativeVideoProvider.EASTERN_EUROPEAN_MOVIES -> EasternEuropeanMoviesNativeAdapter()
            NativeVideoProvider.OTCS -> OtcsNativeAdapter()
            NativeVideoProvider.INTERNET_ARCHIVE -> InternetArchiveNativeAdapter()
            NativeVideoProvider.NASA -> NasaNativeAdapter()
            NativeVideoProvider.NFB -> NfbNativeAdapter()
            NativeVideoProvider.FRAMATUBE -> FramatubeNativeAdapter()
            else -> error("Unknown native provider: ${provider.recipeId}")
        }
}
