/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import io.github.aedev.flow.data.video.browse.MediaCatalogSearchResult
import io.github.aedev.flow.data.video.browse.ProviderCatalogFailure
import io.github.aedev.flow.data.video.browse.VideoCatalogSource
import io.github.aedev.flow.utils.LoadErrorKind

internal fun searchSourceFor(results: List<MediaCatalogSearchResult>): VideoCatalogSource {
    val sources = results.flatMap(MediaCatalogSearchResult::sources).toSet()
    return if (sources.isNotEmpty() && VideoCatalogSource.PROVIDER_CATALOG in sources &&
        VideoCatalogSource.ANANTPLAY_RECIPE !in sources
    ) {
        VideoCatalogSource.PROVIDER_CATALOG
    } else {
        VideoCatalogSource.ANANTPLAY_RECIPE
    }
}

internal fun ProviderCatalogFailure.toLoadErrorKind(): LoadErrorKind =
    when (this) {
        ProviderCatalogFailure.REFUSED -> LoadErrorKind.REFUSED
        ProviderCatalogFailure.NETWORK -> LoadErrorKind.OFFLINE
        ProviderCatalogFailure.INVALID_RESPONSE -> LoadErrorKind.OTHER
    }
