/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import io.github.aedev.flow.utils.LoadErrorKind
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Prepends the approved AnantPlay picks to generic YouTube results, and keeps those picks visible
 * with an explicit generic failure notice when YouTube search or explore fails.
 */
@Singleton
class CombinedVideoCatalogProvider
    @Inject
    constructor(
        private val youTube: YouTubeVideoCatalogProvider,
        private val anantPlay: AnantPlayVideoCatalogProvider,
    ) : VideoCatalogProvider {
        override suspend fun load(input: VideoProviderInput): ProviderCatalogPage =
            when (input) {
                is VideoProviderInput.AnantPlayRecipe -> {
                    anantPlay.load(input)
                }

                is VideoProviderInput.Search, is VideoProviderInput.Explore -> {
                    loadWithPicks(input)
                }
            }

        private suspend fun loadWithPicks(input: VideoProviderInput): ProviderCatalogPage {
            val category =
                VideoBrowseCatalog.categoryFor(input)
                    ?: return youTube.load(input)
            val picks = picksFor(category, input)
            return try {
                when (val generic = youTube.load(input)) {
                    is ProviderCatalogPage.Loaded -> {
                        generic.copy(
                            entries = (picks + generic.entries).distinctBy(VideoCatalogEntry::key),
                        )
                    }

                    is ProviderCatalogPage.Unsupported -> {
                        if (picks.isEmpty()) {
                            generic
                        } else {
                            ProviderCatalogPage.Loaded(
                                source = VideoCatalogSource.ANANTPLAY_RECIPE,
                                entries = picks,
                                genericFailure = LoadErrorKind.OTHER,
                            )
                        }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (picks.isEmpty()) throw error
                ProviderCatalogPage.Loaded(
                    source = VideoCatalogSource.ANANTPLAY_RECIPE,
                    entries = picks,
                    genericFailure = LoadErrorKind.of(error),
                )
            }
        }

        private suspend fun picksFor(
            category: VideoBrowseCategory,
            input: VideoProviderInput,
        ): List<VideoCatalogEntry> {
            val query = (input as? VideoProviderInput.Search)?.query.orEmpty()
            return AnantPlayRecipeCatalog
                .recipeIdsFor(category)
                .flatMap { recipeId ->
                    val recipeInput =
                        VideoProviderInput.AnantPlayRecipe(
                            recipeId = recipeId,
                            input = VideoRecipeInput.Browse(category = category, query = query),
                        )
                    (anantPlay.load(recipeInput) as? ProviderCatalogPage.Loaded)?.entries.orEmpty()
                }
        }
    }
