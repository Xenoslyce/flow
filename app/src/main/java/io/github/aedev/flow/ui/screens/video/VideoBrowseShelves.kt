/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import io.github.aedev.flow.data.video.browse.NativeCatalogResult
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogDiscovery
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogMapping
import io.github.aedev.flow.data.video.browse.NativeVideoProvider
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoCatalogGroup
import io.github.aedev.flow.data.video.browse.VideoEntryAvailability
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One open source's playable titles under a browse tab, below the hand-picked rows. */
data class VideoBrowseShelf(
    val provider: NativeVideoProvider,
    val groups: List<VideoCatalogGroup>,
)

/** A tab's open-source shelves: [offered] until asked for, then [loading] while the sources answer. */
data class VideoBrowseShelves(
    val offered: Boolean = false,
    val loading: Boolean = false,
    val items: List<VideoBrowseShelf> = emptyList(),
)

/**
 * Fills a browse tab with shelves from the open, freely licensed sources, so Movies is more than a
 * handful of picks (Milestone 2 B1). Opening a tab contacts no source: the shelves are offered,
 * and only a tap asks the sources, after which other tabs fill on their own for the rest of the
 * visit. Each source shows as soon as it answers; one that fails or has nothing playable is left
 * out rather than shown as an empty heading. Pages come from the same discovery cache search
 * uses, so a later search asks no source twice.
 */
internal class VideoBrowseShelfLoader(
    private val discovery: NativeProviderCatalogDiscovery?,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<VideoBrowseUiState>,
) {
    private var job: Job? = null
    private var wanted = false

    /** Shelves for [category], leaving out titles already among the hand-picked rows ([shownKeys]). */
    fun load(
        category: VideoBrowseCategory,
        shownKeys: Set<String>,
    ) {
        job?.cancel()
        val catalog = discovery
        val providers = OPEN_SOURCES.filter { category in it.categories && !it.rightsReviewRequired }
        val canFill = catalog != null && providers.isNotEmpty()
        state.update { it.copy(shelves = VideoBrowseShelves(offered = canFill && !wanted, loading = canFill && wanted)) }
        if (catalog == null || !canFill || !wanted) return
        val shelves = LinkedHashMap<NativeVideoProvider, VideoBrowseShelf>()
        job =
            scope.launch {
                coroutineScope {
                    providers.forEach { provider ->
                        launch {
                            val shelf = shelfFor(catalog, provider, category, shownKeys) ?: return@launch
                            shelves[provider] = shelf
                            val ordered = providers.mapNotNull(shelves::get)
                            update(category) { it.copy(items = ordered) }
                        }
                    }
                }
                update(category) { it.copy(loading = false) }
            }
    }

    /** The viewer asked for the open sources: fill [category] now and every tab after it. */
    fun request(
        category: VideoBrowseCategory,
        shownKeys: Set<String>,
    ) {
        wanted = true
        load(category, shownKeys)
    }

    private fun update(
        category: VideoBrowseCategory,
        change: (VideoBrowseShelves) -> VideoBrowseShelves,
    ) {
        state.update { if (it.selected == category) it.copy(shelves = change(it.shelves)) else it }
    }

    private suspend fun shelfFor(
        catalog: NativeProviderCatalogDiscovery,
        provider: NativeVideoProvider,
        category: VideoBrowseCategory,
        shownKeys: Set<String>,
    ): VideoBrowseShelf? {
        val result =
            try {
                catalog.discover(provider)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                return null
            }
        val page = (result as? NativeCatalogResult.Loaded)?.page ?: return null
        val entries =
            NativeProviderCatalogMapping
                .mediaCatalogItems(page, category)
                .map { it.entry }
                .filter { it.key !in shownKeys && it.availability in PLAYABLE }
        val groups = groupVideoBrowseEntries(entries).take(SHELF_SIZE)
        return groups.takeIf { it.isNotEmpty() }?.let { VideoBrowseShelf(provider, it) }
    }

    companion object {
        const val SHELF_SIZE = 8
        private val PLAYABLE = setOf(VideoEntryAvailability.PLAYABLE, VideoEntryAvailability.LIVE)

        /** Public archives, broadcasters and free-software hosts, in the order their shelves show. */
        val OPEN_SOURCES: List<NativeVideoProvider> =
            listOf(
                NativeVideoProvider.NFB,
                NativeVideoProvider.INTERNET_ARCHIVE,
                NativeVideoProvider.CINEMATA,
                NativeVideoProvider.ARTE,
                NativeVideoProvider.UBU,
                NativeVideoProvider.NFAJ,
                NativeVideoProvider.NASA,
                NativeVideoProvider.DVIDS,
                NativeVideoProvider.FRAMATUBE,
                NativeVideoProvider.OTCS,
            )
    }
}
