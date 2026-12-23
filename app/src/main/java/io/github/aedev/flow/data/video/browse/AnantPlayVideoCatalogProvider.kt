/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import javax.inject.Inject
import javax.inject.Singleton

/** Serves only the approved AnantPlay recipe catalog for typed recipe inputs. */
@Singleton
class AnantPlayVideoCatalogProvider
    @Inject
    constructor() : VideoCatalogProvider {
        override suspend fun load(input: VideoProviderInput): ProviderCatalogPage {
            val recipe =
                input as? VideoProviderInput.AnantPlayRecipe
                    ?: return ProviderCatalogPage.Unsupported(VideoProviderUnavailable.PROVIDER_NOT_CONFIGURED)
            val entries = AnantPlayRecipeCatalog.entriesFor(recipe.recipeId, recipe.input)
            if (entries.isEmpty()) {
                return ProviderCatalogPage.Unsupported(VideoProviderUnavailable.PROVIDER_NOT_CONFIGURED)
            }
            return ProviderCatalogPage.Loaded(
                source = VideoCatalogSource.ANANTPLAY_RECIPE,
                entries = entries,
            )
        }
    }
