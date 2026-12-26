/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

enum class NativeRevalidationFailure {
    UNKNOWN_RECIPE,
    UNSUPPORTED,
    INVALID_ID,
    NOT_FOUND,
    METADATA_MISMATCH,
    NOT_PLAYABLE,
    RIGHTS_REVIEW_REQUIRED,
    REFUSED,
    NETWORK,
    INVALID_RESPONSE,
}

sealed interface NativeCatalogRevalidation {
    data class Verified(
        val record: ProviderCatalogRecord,
        val page: NativeCatalogPage,
    ) : NativeCatalogRevalidation

    data class Failed(
        val reason: NativeRevalidationFailure,
    ) : NativeCatalogRevalidation
}

/**
 * Lazily fetches and caches the additional public native provider catalogs through the registry's
 * strict per-provider page policy. Catalogs carry metadata only; resolved stream URLs are always
 * derived again on tap by [resolvePlayback] and never cached here.
 */
@Singleton
class NativeProviderCatalogDiscovery
    internal constructor(
        private val fetcher: RecipePageFetcher,
        private val ioDispatcher: CoroutineDispatcher,
        private val nowProvider: () -> Instant,
    ) {
        internal constructor(
            fetcher: RecipePageFetcher,
            ioDispatcher: CoroutineDispatcher,
        ) : this(fetcher, ioDispatcher, { Instant.now() })

        @Inject
        constructor(
            fetcher: RecipePageFetcher,
        ) : this(NativeAwareRecipePageFetcher(fetcher), Dispatchers.IO, { Instant.now() })

        private val cachedPages = ConcurrentHashMap<NativeVideoProvider, NativeCatalogPage>()

        /** Fork: when each page was read; search reads a provider again once its page is stale. */
        private val cachedAt = ConcurrentHashMap<NativeVideoProvider, Instant>()
        private val locks = ConcurrentHashMap<NativeVideoProvider, Mutex>()
        private val searchPages = ConcurrentHashMap<NativeCatalogSearchKey, NativeCatalogPage>()
        private val searchCachedAt = ConcurrentHashMap<NativeCatalogSearchKey, Instant>()
        private val searchLocks = ConcurrentHashMap<NativeCatalogSearchKey, Mutex>()
        private val searchRequests = ConcurrentHashMap<NativeCatalogSearchKey, NativeCatalogSearchRequest>()

        fun cachedPage(provider: NativeVideoProvider): NativeCatalogPage? = cachedPages[provider]

        fun cachedSearchPage(
            provider: NativeVideoProvider,
            request: NativeCatalogSearchRequest,
        ): NativeCatalogPage? = searchPages[searchKey(provider, request)]

        fun isSearchFresh(
            provider: NativeVideoProvider,
            request: NativeCatalogSearchRequest,
        ): Boolean = freshSearchPage(searchKey(provider, request)) != null

        suspend fun discover(provider: NativeVideoProvider): NativeCatalogResult = load(provider, refresh = false)

        /** Fork: whether [provider]'s kept page is young enough to serve without asking the source again. */
        fun isFresh(provider: NativeVideoProvider): Boolean = freshPage(provider) != null

        suspend fun refresh(provider: NativeVideoProvider): NativeCatalogResult = load(provider, refresh = true)

        suspend fun searchCatalog(
            provider: NativeVideoProvider,
            request: NativeCatalogSearchRequest,
            refresh: Boolean = false,
        ): NativeCatalogResult {
            val normalizedQuery = request.normalizedQuery
            if (normalizedQuery.isBlank()) {
                return NativeCatalogResult.Loaded(emptyCatalogPage(provider))
            }
            val key = searchKey(provider, request)
            if (!refresh) {
                freshSearchPage(key)?.let { page -> return NativeCatalogResult.Loaded(page) }
            }
            val lock = searchLocks.computeIfAbsent(key) { Mutex() }
            return lock.withLock {
                if (!refresh) {
                    freshSearchPage(key)?.let { page -> return@withLock NativeCatalogResult.Loaded(page) }
                }
                val storedRequest =
                    request.copy(
                        query = normalizedQuery,
                        locale = request.locale.trim().lowercase(Locale.ROOT),
                        region = normalizedRegion(request.region),
                    )
                val result =
                    withContext(ioDispatcher) {
                        try {
                            when (
                                val searched =
                                    NativeVideoProviderRegistry.searchCatalog(
                                        provider = provider,
                                        request = storedRequest,
                                        fetcher = fetcher,
                                        now = nowProvider(),
                                    )
                            ) {
                                is NativeProviderSearchResult.Loaded -> {
                                    NativeCatalogResult.Loaded(searched.page)
                                }

                                is NativeProviderSearchResult.Failed -> {
                                    NativeCatalogResult.Failed(searched.reason)
                                }
                            }
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            NativeCatalogResult.Failed(ProviderCatalogFailure.NETWORK)
                        }
                    }
                if (result is NativeCatalogResult.Loaded) {
                    searchRequests[key] = storedRequest
                    searchCachedAt[key] = nowProvider()
                    searchPages[key] = result.page
                }
                result
            }
        }

        suspend fun discoverAll(
            providers: List<NativeVideoProvider> = NativeVideoProviderRegistry.providers,
        ): Map<NativeVideoProvider, NativeCatalogResult> =
            coroutineScope {
                providers
                    .distinct()
                    .map { provider -> async { provider to discover(provider) } }
                    .awaitAll()
                    .toMap()
            }

        private suspend fun load(
            provider: NativeVideoProvider,
            refresh: Boolean,
        ): NativeCatalogResult {
            if (!refresh) {
                freshPage(provider)?.let { page ->
                    return NativeCatalogResult.Loaded(page)
                }
            }
            val lock = locks.computeIfAbsent(provider) { Mutex() }
            return lock.withLock {
                if (!refresh) {
                    freshPage(provider)?.let { page ->
                        return@withLock NativeCatalogResult.Loaded(page)
                    }
                }
                val result =
                    withContext(ioDispatcher) {
                        try {
                            NativeVideoProviderRegistry.loadCatalog(
                                provider = provider,
                                fetcher = fetcher,
                                now = nowProvider(),
                            )
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            NativeCatalogResult.Failed(ProviderCatalogFailure.NETWORK)
                        }
                    }
                if (result is NativeCatalogResult.Loaded) {
                    cachedPages[provider] = result.page
                    cachedAt[provider] = nowProvider()
                }
                result
            }
        }

        private fun freshPage(provider: NativeVideoProvider): NativeCatalogPage? {
            val page = cachedPages[provider] ?: return null
            val at = cachedAt[provider] ?: return page
            val maxAge = if (provider.supportsLive) LIVE_CATALOG_MAX_AGE else CATALOG_MAX_AGE
            return page.takeIf { Duration.between(at, nowProvider()) < maxAge }
        }

        private fun freshSearchPage(key: NativeCatalogSearchKey): NativeCatalogPage? {
            val page = searchPages[key] ?: return null
            val at = searchCachedAt[key] ?: return page
            val maxAge = if (key.provider.supportsLive) LIVE_CATALOG_MAX_AGE else CATALOG_MAX_AGE
            return page.takeIf { Duration.between(at, nowProvider()) < maxAge }
        }

        private fun searchKey(
            provider: NativeVideoProvider,
            request: NativeCatalogSearchRequest,
        ): NativeCatalogSearchKey =
            NativeCatalogSearchKey(
                provider = provider,
                queryKey = nativeCatalogQueryCacheKey(request.query),
                locale = request.locale.trim().lowercase(Locale.ROOT),
                page = request.page,
                region = normalizedRegion(request.region),
            )

        fun cachedRecord(
            recipeId: String,
            input: VideoRecipeInput,
            expectedContentId: String? = null,
            allowRightsReview: Boolean = false,
        ): ProviderCatalogRecord? {
            val provider = NativeVideoProviderRegistry.providerForRecipeId(recipeId) ?: return null
            if (!allowRightsReview && provider.rightsReviewRequired) return null
            if (!NativeVideoProviderRegistry.supports(provider, input)) return null
            val target = nativeInputTargetId(input) ?: return null
            if (!isSafeNativeTargetId(target)) return null
            cachedPages[provider]?.let { page ->
                matchingRecord(
                    page = page,
                    provider = provider,
                    recipeId = recipeId,
                    target = target,
                    input = input,
                    expectedContentId = expectedContentId,
                    requirePlayable = !allowRightsReview,
                )?.let { return it }
            }
            for ((key, page) in searchPages) {
                if (key.provider != provider) continue
                matchingRecord(
                    page = page,
                    provider = provider,
                    recipeId = recipeId,
                    target = target,
                    input = input,
                    expectedContentId = expectedContentId,
                    requirePlayable = !allowRightsReview,
                )?.let { return it }
            }
            return null
        }

        /**
         * Revalidates a typed provider target against the provider's freshly fetched catalog before
         * playback. The expected content ID is the verified catalog identity carried by the route.
         */
        suspend fun revalidate(
            recipeId: String,
            input: VideoRecipeInput,
            expectedContentId: String? = null,
        ): NativeCatalogRevalidation {
            val provider =
                NativeVideoProviderRegistry.providerForRecipeId(recipeId)
                    ?: return NativeCatalogRevalidation.Failed(NativeRevalidationFailure.UNKNOWN_RECIPE)
            if (!NativeVideoProviderRegistry.supports(provider, input)) {
                return NativeCatalogRevalidation.Failed(NativeRevalidationFailure.UNSUPPORTED)
            }
            val target =
                nativeInputTargetId(input)
                    ?: return NativeCatalogRevalidation.Failed(NativeRevalidationFailure.UNSUPPORTED)
            if (
                !isSafeNativeTargetId(target) ||
                expectedContentId == null ||
                !isSafeNativeExpectedContentId(expectedContentId)
            ) {
                return NativeCatalogRevalidation.Failed(NativeRevalidationFailure.INVALID_ID)
            }
            if (provider.rightsReviewRequired) {
                return NativeCatalogRevalidation.Failed(NativeRevalidationFailure.RIGHTS_REVIEW_REQUIRED)
            }
            val searchRequest = cachedSearchRequest(provider, recipeId, target)
            val loaded =
                if (searchRequest != null) {
                    searchCatalog(provider, searchRequest, refresh = true)
                } else {
                    load(provider, refresh = true)
                }
            return when (loaded) {
                is NativeCatalogResult.Failed -> {
                    NativeCatalogRevalidation.Failed(loaded.reason.toRevalidationFailure())
                }

                is NativeCatalogResult.Loaded -> {
                    val page = loaded.page
                    val record =
                        matchingRecord(
                            page = page,
                            provider = provider,
                            recipeId = recipeId,
                            target = target,
                            input = input,
                            expectedContentId = expectedContentId,
                            requirePlayable = false,
                        )
                    when {
                        record == null -> {
                            val byTarget = page.records.firstOrNull { it.recipeId == recipeId && it.stableId == target }
                            if (byTarget == null) {
                                NativeCatalogRevalidation.Failed(NativeRevalidationFailure.NOT_FOUND)
                            } else if (byTarget.providerContentId != expectedContentId) {
                                NativeCatalogRevalidation.Failed(NativeRevalidationFailure.METADATA_MISMATCH)
                            } else if (nativeInputExpectedLive(input) != nativeRecordIsLive(provider, byTarget)) {
                                NativeCatalogRevalidation.Failed(NativeRevalidationFailure.METADATA_MISMATCH)
                            } else {
                                NativeCatalogRevalidation.Failed(NativeRevalidationFailure.NOT_PLAYABLE)
                            }
                        }

                        !record.isPlayable -> {
                            NativeCatalogRevalidation.Failed(NativeRevalidationFailure.NOT_PLAYABLE)
                        }

                        else -> {
                            NativeCatalogRevalidation.Verified(record = record, page = page)
                        }
                    }
                }
            }
        }

        suspend fun resolvePlayback(
            provider: NativeVideoProvider,
            input: VideoRecipeInput,
            rightsApproved: Boolean = false,
        ): NativePlaybackResolution =
            withContext(ioDispatcher) {
                try {
                    NativeVideoProviderRegistry.resolvePlayback(
                        provider = provider,
                        input = input,
                        fetcher = fetcher,
                        now = nowProvider(),
                        rightsApproved = rightsApproved,
                    )
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    NativePlaybackResolution.Failed(NativePlaybackFailure.NETWORK)
                }
            }

        private fun cachedSearchRequest(
            provider: NativeVideoProvider,
            recipeId: String,
            target: String,
        ): NativeCatalogSearchRequest? {
            val key =
                searchPages.entries
                    .firstOrNull { (key, page) ->
                        key.provider == provider &&
                            page.records.any { it.recipeId == recipeId && it.stableId == target }
                    }?.key ?: return null
            return searchRequests[key]
        }

        private fun matchingRecord(
            page: NativeCatalogPage,
            provider: NativeVideoProvider,
            recipeId: String,
            target: String,
            input: VideoRecipeInput,
            expectedContentId: String?,
            requirePlayable: Boolean,
        ): ProviderCatalogRecord? {
            val record =
                page.records.firstOrNull { it.recipeId == recipeId && it.stableId == target }
                    ?: return null
            if (record.providerContentId.isBlank()) return null
            if (expectedContentId != null) {
                if (!isSafeNativeExpectedContentId(expectedContentId)) return null
                if (record.providerContentId != expectedContentId) return null
            }
            if (nativeInputExpectedLive(input) != nativeRecordIsLive(provider, record)) return null
            if (requirePlayable && !record.isPlayable) return null
            return record
        }
    }

internal data class NativeCatalogSearchKey(
    val provider: NativeVideoProvider,
    val queryKey: String,
    val locale: String,
    val page: Int,
    val region: String,
)

private fun normalizedRegion(raw: String): String = raw.trim().lowercase(Locale.ROOT).ifBlank { DEFAULT_NATIVE_REGION }

private fun emptyCatalogPage(provider: NativeVideoProvider): NativeCatalogPage =
    NativeCatalogPage(
        provider = provider,
        records = emptyList(),
        mediaFormat = provider.formats.firstOrNull() ?: NativeVideoFormat.HLS_TS,
    )

private class NativeAwareRecipePageFetcher(
    private val delegate: RecipePageFetcher,
) : RecipePageFetcher {
    override fun fetch(url: String): String = delegate.fetch(url)

    override fun fetch(
        recipeId: String,
        url: String,
    ): String =
        if (NativeVideoProviderRegistry.providerForRecipeId(recipeId) != null) {
            NativeVideoProviderRegistry.strictPageFetcher.fetch(recipeId, url)
        } else {
            delegate.fetch(recipeId, url)
        }

    override suspend fun fetchSuspending(
        recipeId: String,
        url: String,
    ): String =
        if (NativeVideoProviderRegistry.providerForRecipeId(recipeId) != null) {
            NativeVideoProviderRegistry.strictPageFetcher.fetchSuspending(recipeId, url)
        } else {
            delegate.fetchSuspending(recipeId, url)
        }
}

private val SAFE_NATIVE_ID = Regex("""[A-Za-z0-9][A-Za-z0-9._~:/-]{0,199}""")

internal fun isSafeNativeTargetId(raw: String): Boolean =
    raw.isNotEmpty() &&
        raw.length <= 200 &&
        SAFE_NATIVE_ID.matches(raw) &&
        !raw.contains("..") &&
        !raw.contains("//") &&
        !raw.endsWith("/")

internal fun isSafeNativeExpectedContentId(raw: String): Boolean = isSafeNativeTargetId(raw)

internal fun nativeInputTargetId(input: VideoRecipeInput): String? =
    when (input) {
        is VideoRecipeInput.Title -> input.titleId
        is VideoRecipeInput.Live -> input.eventId
        is VideoRecipeInput.Episode, is VideoRecipeInput.Browse -> null
    }

internal fun nativeInputExpectedLive(input: VideoRecipeInput): Boolean =
    when (input) {
        is VideoRecipeInput.Live -> true
        is VideoRecipeInput.Title -> false
        is VideoRecipeInput.Episode, is VideoRecipeInput.Browse -> false
    }

internal fun nativeRecordIsLive(
    provider: NativeVideoProvider,
    record: ProviderCatalogRecord,
): Boolean =
    record.kind == ProviderMediaKind.LIVE_PROGRAM ||
        provider.liveOnly ||
        record.availability == VideoEntryAvailability.LIVE

private fun ProviderCatalogFailure.toRevalidationFailure(): NativeRevalidationFailure =
    when (this) {
        ProviderCatalogFailure.REFUSED -> NativeRevalidationFailure.REFUSED
        ProviderCatalogFailure.NETWORK -> NativeRevalidationFailure.NETWORK
        ProviderCatalogFailure.INVALID_RESPONSE -> NativeRevalidationFailure.INVALID_RESPONSE
    }

/** Fork: how long a provider's catalog serves search before it is read again; schedules and live lists change faster. */
private val CATALOG_MAX_AGE: Duration = Duration.ofHours(2)
private val LIVE_CATALOG_MAX_AGE: Duration = Duration.ofMinutes(15)
