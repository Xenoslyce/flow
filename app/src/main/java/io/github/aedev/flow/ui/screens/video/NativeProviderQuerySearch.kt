/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import io.github.aedev.flow.data.video.browse.NativeCatalogResult
import io.github.aedev.flow.data.video.browse.NativeCatalogSearchRequest
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogDiscovery
import io.github.aedev.flow.data.video.browse.NativeVideoProvider
import io.github.aedev.flow.data.video.browse.NativeVideoProviderRegistry
import io.github.aedev.flow.data.video.browse.ProviderCatalogFailure
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.normalizeNativeCatalogQuery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Runs typed server-side queries for providers whose catalog cannot be fetched whole, cancelling
 * and generation-gating an older query so a slow response never replaces newer input.
 */
internal class NativeProviderQuerySearch(
    private val scope: CoroutineScope,
    private val discovery: NativeProviderCatalogDiscovery?,
    private val isBlocked: (NativeVideoProvider) -> Boolean,
    private val onProviderResult: (NativeVideoProvider, NativeCatalogResult) -> Unit,
    private val onLoadingChanged: (Boolean) -> Unit,
) {
    private var job: Job? = null
    private var generation = 0L
    private var loading = false

    fun submit(
        query: String,
        category: VideoBrowseCategory?,
        force: Boolean = false,
    ) {
        cancelJob()
        val normalized = normalizeNativeCatalogQuery(query)
        if (discovery == null || normalized.isEmpty()) {
            setLoading(false)
            return
        }
        val providers =
            NativeVideoProviderRegistry.providers.filter { provider ->
                NativeVideoProviderRegistry.supportsQuerySearch(provider) &&
                    !provider.rightsReviewRequired &&
                    (category == null || category in provider.categories) &&
                    (force || !isBlocked(provider))
            }
        if (providers.isEmpty()) {
            setLoading(false)
            return
        }
        val ticket = ++generation
        setLoading(true)
        job =
            scope.launch {
                try {
                    delay(QUERY_DEBOUNCE_MS)
                    if (ticket != generation) return@launch
                    coroutineScope {
                        providers.forEach { provider ->
                            launch {
                                if (ticket != generation) return@launch
                                val result =
                                    try {
                                        discovery.searchCatalog(
                                            provider = provider,
                                            request =
                                                NativeCatalogSearchRequest(
                                                    query = normalized,
                                                    locale = LOCALE,
                                                    page = 1,
                                                ),
                                        )
                                    } catch (cancellation: CancellationException) {
                                        throw cancellation
                                    } catch (_: Exception) {
                                        NativeCatalogResult.Failed(ProviderCatalogFailure.NETWORK)
                                    }
                                if (ticket == generation) onProviderResult(provider, result)
                            }
                        }
                    }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } finally {
                    if (ticket == generation) setLoading(false)
                }
            }
    }

    fun retry(
        query: String,
        category: VideoBrowseCategory?,
    ) = submit(query, category, force = true)

    fun cancel() {
        cancelJob()
        setLoading(false)
    }

    private fun cancelJob() {
        generation++
        job?.cancel()
        job = null
    }

    private fun setLoading(value: Boolean) {
        if (loading == value) return
        loading = value
        onLoadingChanged(value)
    }

    private companion object {
        const val LOCALE = "en"
        const val QUERY_DEBOUNCE_MS = 250L
    }
}
