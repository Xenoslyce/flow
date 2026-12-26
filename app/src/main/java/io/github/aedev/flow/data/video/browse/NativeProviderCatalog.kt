/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import java.time.Instant
import java.util.Locale

/** Resource-bearing provider catalog snapshot. Catalog pages never carry resolved stream URLs. */
data class NativeCatalogPage(
    val provider: NativeVideoProvider,
    val records: List<ProviderCatalogRecord>,
    val mediaFormat: NativeVideoFormat,
    val category: VideoBrowseCategory = provider.primaryCategory,
    val thumbnails: Map<String, String> = emptyMap(),
)

sealed interface NativeCatalogResult {
    data class Loaded(
        val page: NativeCatalogPage,
    ) : NativeCatalogResult

    data class Failed(
        val reason: ProviderCatalogFailure,
    ) : NativeCatalogResult
}

/**
 * Catalog-to-search mapping for the additional native providers. It deliberately does not call
 * [ProviderCatalogRecord.toVideoCatalogEntry] or [ProviderCatalogRecord.toMetadataEntry], because
 * those mappings hardcode Title input and the Red Bull namespace.
 */
object NativeProviderCatalogMapping {
    fun toVideoCatalogEntry(
        record: ProviderCatalogRecord,
        page: NativeCatalogPage,
        category: VideoBrowseCategory? = null,
        playbackEnabled: Boolean = !page.provider.rightsReviewRequired,
    ): VideoCatalogEntry {
        val resolvedCategory = category ?: page.categoryFor(record)
        val playable = playbackEnabled && record.isPlayable
        val playbackInput =
            when {
                !playable -> {
                    null
                }

                record.kind == ProviderMediaKind.LIVE_PROGRAM ||
                    page.provider.liveOnly ||
                    record.availability == VideoEntryAvailability.LIVE -> {
                    VideoRecipeInput.Live(category = resolvedCategory, eventId = record.stableId)
                }

                else -> {
                    VideoRecipeInput.Title(category = resolvedCategory, titleId = record.stableId)
                }
            }
        val playback =
            if (playbackInput == null) {
                VideoCatalogPlayback.Unavailable
            } else {
                VideoCatalogPlayback.AnantPlayRecipeStream(
                    recipeId = record.recipeId,
                    input = playbackInput,
                )
            }
        val availability =
            when {
                playable -> record.availability
                record.availability == VideoEntryAvailability.UPCOMING -> VideoEntryAvailability.UPCOMING
                else -> VideoEntryAvailability.UNAVAILABLE
            }
        return VideoCatalogEntry(
            key = record.key,
            thumbnailId = record.stableId,
            title = record.title,
            channelName = record.channelName,
            thumbnailUrl = page.thumbnails[record.key].orEmpty(),
            durationSeconds = record.durationSeconds,
            availability = availability,
            playback = playback,
            origin = VideoEntryOrigin.ORIGINAL_PROVIDER,
            format = if (playable) record.format else VideoEntryFormat.METADATA_ONLY,
        )
    }

    fun toMediaCatalogItem(
        record: ProviderCatalogRecord,
        page: NativeCatalogPage,
        category: VideoBrowseCategory? = null,
        playbackEnabled: Boolean = !page.provider.rightsReviewRequired,
    ): MediaCatalogItem {
        val resolvedCategory = category ?: page.categoryFor(record)
        return MediaCatalogItem(
            category = resolvedCategory,
            entry = toVideoCatalogEntry(record, page, resolvedCategory, playbackEnabled),
            source = VideoCatalogSource.PROVIDER_CATALOG,
        )
    }

    fun mediaCatalogItems(
        page: NativeCatalogPage,
        category: VideoBrowseCategory? = null,
        playbackEnabled: Boolean = !page.provider.rightsReviewRequired,
    ): List<MediaCatalogItem> =
        page.records.map { record ->
            toMediaCatalogItem(record, page, category, playbackEnabled)
        }

    fun metadata(page: NativeCatalogPage): MediaCatalogMetadata =
        MediaCatalogMetadata(
            entries =
                page.records.associate { record ->
                    val liveLike =
                        record.kind == ProviderMediaKind.LIVE_PROGRAM ||
                            record.availability == VideoEntryAvailability.LIVE ||
                            record.availability == VideoEntryAvailability.UPCOMING
                    record.key to
                        MediaCatalogEntryMetadata(
                            identity =
                                VideoCatalogIdentity(
                                    providerIds = mapOf(page.provider.namespace to record.providerContentId),
                                ),
                            seriesTitle = record.showTitle,
                            channelName = record.channelName,
                            eventTitle = record.title.takeIf { liveLike },
                            providerNames =
                                listOf(page.provider.displayName, record.channelName)
                                    .filter { it.isNotBlank() }
                                    .distinct(),
                            aliases = record.aliases,
                        )
                },
        )

    fun searchIndex(
        page: NativeCatalogPage,
        category: VideoBrowseCategory? = null,
        playbackEnabled: Boolean = !page.provider.rightsReviewRequired,
    ): MediaCatalogSearchIndex =
        MediaCatalogSearch.index(
            items = mediaCatalogItems(page, category, playbackEnabled),
            metadata = metadata(page),
        )

    fun index(
        pages: List<NativeCatalogPage>,
        playbackEnabledFor: (NativeVideoProvider) -> Boolean = { !it.rightsReviewRequired },
    ): MediaCatalogSearchIndex {
        val items = ArrayList<MediaCatalogItem>()
        val entries = HashMap<String, MediaCatalogEntryMetadata>()
        pages.forEach { page ->
            val enabled = playbackEnabledFor(page.provider)
            items += mediaCatalogItems(page, playbackEnabled = enabled)
            entries += metadata(page).entries
        }
        return MediaCatalogSearch.index(items = items, metadata = MediaCatalogMetadata(entries))
    }

    private fun NativeCatalogPage.categoryFor(record: ProviderCatalogRecord): VideoBrowseCategory {
        val liveRecord =
            record.kind == ProviderMediaKind.LIVE_PROGRAM ||
                record.availability == VideoEntryAvailability.LIVE ||
                provider.liveOnly
        return if (liveRecord && provider.categories.contains(VideoBrowseCategory.LIVE_TV)) {
            VideoBrowseCategory.LIVE_TV
        } else {
            category
        }
    }
}

/** One typed native catalog query. [region] labels the geo vantage used for client-side exclusions. */
data class NativeCatalogSearchRequest(
    val query: String,
    val locale: String = "en",
    val page: Int = 1,
    val region: String = DEFAULT_NATIVE_REGION,
) {
    val normalizedQuery: String get() = normalizeNativeCatalogQuery(query)
}

internal const val DEFAULT_NATIVE_REGION = "default"

private val NATIVE_QUERY_WHITESPACE = Regex("""\s+""")

internal fun normalizeNativeCatalogQuery(raw: String): String = raw.trim().replace(NATIVE_QUERY_WHITESPACE, " ")

internal fun nativeCatalogQueryCacheKey(raw: String): String = normalizeNativeCatalogQuery(raw).lowercase(Locale.ROOT)

/** One provider adapter for catalog listing/discovery and on-tap playback resolution. */
interface NativeVideoProviderAdapter {
    val provider: NativeVideoProvider

    /** Whether [searchCatalog] honours a typed query instead of loading an unfiltered page. */
    val supportsQuerySearch: Boolean get() = false

    suspend fun loadCatalog(
        fetcher: RecipePageFetcher,
        now: Instant,
    ): NativeCatalogResult

    suspend fun searchCatalog(
        fetcher: RecipePageFetcher,
        now: Instant,
        request: NativeCatalogSearchRequest,
    ): NativeCatalogResult = loadCatalog(fetcher, now)

    suspend fun resolvePlayback(
        fetcher: RecipePageFetcher,
        input: VideoRecipeInput,
        now: Instant,
    ): NativePlaybackResolution
}
