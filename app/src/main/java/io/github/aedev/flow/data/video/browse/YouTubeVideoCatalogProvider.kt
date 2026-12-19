/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import io.github.aedev.flow.data.paging.toSearchParams
import io.github.aedev.flow.data.repository.YouTubeRepository
import io.github.aedev.flow.innertube.YouTube
import kotlinx.coroutines.flow.last
import javax.inject.Inject
import javax.inject.Singleton

/** The prototype provider backed only by already-supported YouTube catalog paths. */
@Singleton
class YouTubeVideoCatalogProvider
    @Inject
    constructor(
        private val repository: YouTubeRepository,
    ) : VideoCatalogProvider {
        override suspend fun load(input: VideoProviderInput): ProviderCatalogPage =
            when (input) {
                is VideoProviderInput.Search -> {
                    loadSearch(input)
                }

                is VideoProviderInput.Explore -> {
                    loadExplore(input)
                }

                is VideoProviderInput.AnantPlayRecipe -> {
                    ProviderCatalogPage.Unsupported(VideoProviderUnavailable.PROVIDER_NOT_CONFIGURED)
                }
            }

        private suspend fun loadSearch(input: VideoProviderInput.Search): ProviderCatalogPage {
            val (videos, _) =
                repository
                    .searchVideoPage(
                        query = input.query,
                        params = input.filter.toSearchParams(),
                    ).getOrThrow()
            return ProviderCatalogPage.Loaded(
                source = VideoCatalogSource.YOUTUBE_SEARCH,
                entries = videos.map(VideoBrowseCatalog::videoEntry),
            )
        }

        private suspend fun loadExplore(input: VideoProviderInput.Explore): ProviderCatalogPage {
            val page = YouTube.exploreDestination(input.destination.browseId, input.destination.params).last()
            return ProviderCatalogPage.Loaded(
                source = VideoCatalogSource.YOUTUBE_EXPLORE,
                entries = VideoBrowseCatalog.entriesFor(page),
            )
        }
    }
