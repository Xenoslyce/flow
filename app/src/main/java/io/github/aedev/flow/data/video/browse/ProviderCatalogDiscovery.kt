/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private const val RED_BULL_CATALOG_URL = "https://www.redbull.tv/en"
private const val RED_BULL_PROVIDER_NAMESPACE = "redbull"

enum class ProviderMediaKind {
    CLIP,
    EPISODE,
    FILM,
    LIVE_PROGRAM,
}

/** One typed media record discovered from public provider page metadata. */
data class ProviderCatalogRecord(
    val recipeId: String,
    val stableId: String,
    val providerContentId: String,
    val kind: ProviderMediaKind,
    val title: String,
    val channelName: String,
    val durationSeconds: Int,
    val availability: VideoEntryAvailability,
    val format: VideoEntryFormat,
    val showTitle: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val aliases: List<String> = emptyList(),
) {
    val key: String get() = "$recipeId:$stableId"

    val isPlayable: Boolean
        get() =
            availability == VideoEntryAvailability.PLAYABLE ||
                availability == VideoEntryAvailability.LIVE

    internal fun isVerifiedPlayableRedBullRecord(): Boolean =
        recipeId == AnantPlayRecipeCatalog.RECIPE_RED_BULL &&
            isSafeRedBullStableId(stableId) &&
            isRedBullContentId(providerContentId) &&
            isPlayable

    fun toVideoCatalogEntry(category: VideoBrowseCategory): VideoCatalogEntry {
        val playable = isPlayable
        val playback =
            if (playable) {
                VideoCatalogPlayback.AnantPlayRecipeStream(
                    recipeId = recipeId,
                    input = VideoRecipeInput.Title(category = category, titleId = stableId),
                )
            } else {
                VideoCatalogPlayback.Unavailable
            }
        return VideoCatalogEntry(
            key = key,
            thumbnailId = stableId,
            title = title,
            channelName = channelName,
            thumbnailUrl = "",
            durationSeconds = durationSeconds,
            availability = availability,
            playback = playback,
            origin = VideoEntryOrigin.ORIGINAL_PROVIDER,
            format = if (playable) format else VideoEntryFormat.METADATA_ONLY,
        )
    }

    fun toMediaCatalogItem(category: VideoBrowseCategory): MediaCatalogItem =
        MediaCatalogItem(
            category = category,
            entry = toVideoCatalogEntry(category),
            source = VideoCatalogSource.ANANTPLAY_RECIPE,
        )

    fun toMetadataEntry(): MediaCatalogEntryMetadata =
        MediaCatalogEntryMetadata(
            identity =
                VideoCatalogIdentity(
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    providerIds = mapOf(RED_BULL_PROVIDER_NAMESPACE to providerContentId),
                ),
            seriesTitle = showTitle,
            channelName = channelName,
            providerNames = listOf(channelName),
            aliases = aliases,
        )
}

/** Safe mapping from discovered provider records into the local media search index. */
object ProviderCatalogMapping {
    fun mediaCatalogItems(
        records: List<ProviderCatalogRecord>,
        category: VideoBrowseCategory,
    ): List<MediaCatalogItem> = records.map { it.toMediaCatalogItem(category) }

    fun metadata(records: List<ProviderCatalogRecord>): MediaCatalogMetadata =
        MediaCatalogMetadata(entries = records.associate { it.key to it.toMetadataEntry() })

    fun searchIndex(
        records: List<ProviderCatalogRecord>,
        category: VideoBrowseCategory = VideoBrowseCategory.TV_SERIES,
    ): MediaCatalogSearchIndex =
        MediaCatalogSearch.index(
            items = mediaCatalogItems(records, category),
            metadata = metadata(records),
        )
}

sealed interface ProviderCatalogDiscoveryResult {
    data class Loaded(
        val records: List<ProviderCatalogRecord>,
    ) : ProviderCatalogDiscoveryResult

    data class Failed(
        val reason: ProviderCatalogFailure,
    ) : ProviderCatalogDiscoveryResult
}

enum class ProviderCatalogFailure {
    REFUSED,
    NETWORK,
    INVALID_RESPONSE,
}

sealed interface ProviderCatalogRevalidation {
    data class Verified(
        val record: ProviderCatalogRecord,
        val manifestUrl: String,
    ) : ProviderCatalogRevalidation

    data class Failed(
        val reason: ProviderRevalidationFailure,
    ) : ProviderCatalogRevalidation
}

enum class ProviderRevalidationFailure {
    UNKNOWN_RECIPE,
    UNSUPPORTED,
    INVALID_ID,
    NOT_FOUND,
    METADATA_MISMATCH,
    NOT_PLAYABLE,
    REFUSED,
    NETWORK,
    INVALID_RESPONSE,
}

/**
 * Discovers public Red Bull TV page metadata through the existing fixed allowlisted page fetcher.
 * Search queries stay local; no query, URL, token or session value crosses this boundary.
 */
@Singleton
class RedBullCatalogDiscovery
    internal constructor(
        private val fetcher: RecipePageFetcher,
        private val ioDispatcher: CoroutineDispatcher,
    ) {
        @Inject
        constructor(
            fetcher: RecipePageFetcher,
        ) : this(fetcher, Dispatchers.IO)

        private val discoverMutex = Mutex()

        @Volatile
        private var cachedRecords: List<ProviderCatalogRecord>? = null

        suspend fun discover(): ProviderCatalogDiscoveryResult {
            cachedRecords?.let { records ->
                return ProviderCatalogDiscoveryResult.Loaded(records)
            }
            return discoverMutex.withLock {
                cachedRecords?.let { records ->
                    return@withLock ProviderCatalogDiscoveryResult.Loaded(records)
                }
                val result =
                    withContext(ioDispatcher) {
                        when (val fetched = fetchPage()) {
                            is PageFetch.Failed -> {
                                ProviderCatalogDiscoveryResult.Failed(fetched.failure)
                            }

                            is PageFetch.Loaded -> {
                                val page = parseRedBullCatalogPage(fetched.html)
                                if (!page.pageRecognized) {
                                    ProviderCatalogDiscoveryResult.Failed(ProviderCatalogFailure.INVALID_RESPONSE)
                                } else {
                                    ProviderCatalogDiscoveryResult.Loaded(page.records)
                                }
                            }
                        }
                    }
                if (result is ProviderCatalogDiscoveryResult.Loaded) {
                    cachedRecords = result.records
                }
                result
            }
        }

        suspend fun revalidate(
            recipeId: String,
            category: VideoBrowseCategory,
            stableId: String,
            expectedContentId: String? = null,
        ): ProviderCatalogRevalidation =
            withContext(ioDispatcher) {
                val failure = validateRevalidationInput(recipeId, category, stableId, expectedContentId)
                if (failure != null) return@withContext ProviderCatalogRevalidation.Failed(failure)
                when (val fetched = fetchPage()) {
                    is PageFetch.Failed -> {
                        ProviderCatalogRevalidation.Failed(fetched.failure.toRevalidationFailure())
                    }

                    is PageFetch.Loaded -> {
                        revalidateRedBullCatalogPage(
                            html = fetched.html,
                            recipeId = recipeId,
                            category = category,
                            stableId = stableId,
                            expectedContentId = expectedContentId,
                        )
                    }
                }
            }

        fun cachedPlayableRecord(
            recipeId: String,
            input: VideoRecipeInput,
            expectedContentId: String,
        ): ProviderCatalogRecord? {
            if (recipeId != AnantPlayRecipeCatalog.RECIPE_RED_BULL) return null
            val title = input as? VideoRecipeInput.Title ?: return null
            if (!isSupportedRedBullCategory(title.category)) return null
            if (!isSafeRedBullStableId(title.titleId) || !isRedBullContentId(expectedContentId)) return null
            val record =
                cachedRecords
                    ?.firstOrNull { it.recipeId == recipeId && it.stableId == title.titleId }
                    ?: return null
            if (record.providerContentId != expectedContentId) return null
            if (!record.isVerifiedPlayableRedBullRecord()) return null
            return record
        }

        suspend fun revalidate(
            recipeId: String,
            input: VideoRecipeInput,
            expectedContentId: String? = null,
        ): ProviderCatalogRevalidation =
            when {
                recipeId != AnantPlayRecipeCatalog.RECIPE_RED_BULL -> {
                    ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.UNKNOWN_RECIPE)
                }

                input !is VideoRecipeInput.Title -> {
                    ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.UNSUPPORTED)
                }

                else -> {
                    revalidate(recipeId, input.category, input.titleId, expectedContentId)
                }
            }

        // Fork: the suspending fetch, so leaving search or a stream stops the request instead of letting it run out.
        private suspend fun fetchPage(): PageFetch =
            try {
                PageFetch.Loaded(fetcher.fetchSuspending(AnantPlayRecipeCatalog.RECIPE_RED_BULL, RED_BULL_CATALOG_URL))
            } catch (error: CancellationException) {
                throw error
            } catch (error: RecipePageRefusedException) {
                PageFetch.Failed(ProviderCatalogFailure.REFUSED)
            } catch (error: RecipePageNotFoundException) {
                PageFetch.Failed(ProviderCatalogFailure.INVALID_RESPONSE)
            } catch (error: RecipePageHttpException) {
                PageFetch.Failed(ProviderCatalogFailure.INVALID_RESPONSE)
            } catch (error: RecipePageInvalidException) {
                PageFetch.Failed(ProviderCatalogFailure.INVALID_RESPONSE)
            } catch (error: IOException) {
                PageFetch.Failed(ProviderCatalogFailure.NETWORK)
            } catch (error: Exception) {
                PageFetch.Failed(ProviderCatalogFailure.NETWORK)
            }

        private fun validateRevalidationInput(
            recipeId: String,
            category: VideoBrowseCategory,
            stableId: String,
            expectedContentId: String?,
        ): ProviderRevalidationFailure? {
            if (recipeId != AnantPlayRecipeCatalog.RECIPE_RED_BULL) {
                return ProviderRevalidationFailure.UNKNOWN_RECIPE
            }
            if (!isSupportedRedBullCategory(category)) {
                return ProviderRevalidationFailure.UNSUPPORTED
            }
            if (!isSafeRedBullStableId(stableId)) {
                return ProviderRevalidationFailure.INVALID_ID
            }
            val expected = normalizeExpectedRedBullContentId(expectedContentId)
            if (expected != null && !isRedBullContentId(expected)) {
                return ProviderRevalidationFailure.INVALID_ID
            }
            return null
        }
    }

private sealed interface PageFetch {
    data class Loaded(
        val html: String,
    ) : PageFetch

    data class Failed(
        val failure: ProviderCatalogFailure,
    ) : PageFetch
}

private fun ProviderCatalogFailure.toRevalidationFailure(): ProviderRevalidationFailure =
    when (this) {
        ProviderCatalogFailure.REFUSED -> ProviderRevalidationFailure.REFUSED
        ProviderCatalogFailure.NETWORK -> ProviderRevalidationFailure.NETWORK
        ProviderCatalogFailure.INVALID_RESPONSE -> ProviderRevalidationFailure.INVALID_RESPONSE
    }

internal fun revalidateRedBullCatalogPage(
    html: String,
    recipeId: String,
    category: VideoBrowseCategory,
    stableId: String,
    expectedContentId: String? = null,
): ProviderCatalogRevalidation {
    if (recipeId != AnantPlayRecipeCatalog.RECIPE_RED_BULL) {
        return ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.UNKNOWN_RECIPE)
    }
    if (!isSupportedRedBullCategory(category)) {
        return ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.UNSUPPORTED)
    }
    if (!isSafeRedBullStableId(stableId)) {
        return ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.INVALID_ID)
    }
    val expected = normalizeExpectedRedBullContentId(expectedContentId)
    if (expected != null && !isRedBullContentId(expected)) {
        return ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.INVALID_ID)
    }
    val page = parseRedBullCatalogPage(html)
    if (!page.pageRecognized) {
        return ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.INVALID_RESPONSE)
    }
    val record =
        page.records.firstOrNull { it.stableId == stableId }
            ?: return ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.NOT_FOUND)
    if (expected != null && record.providerContentId != expected) {
        return ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.METADATA_MISMATCH)
    }
    if (!record.isPlayable) {
        return ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.NOT_PLAYABLE)
    }
    val manifest =
        page.manifestUrls[record.providerContentId]
            ?: return ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.NOT_PLAYABLE)
    val manifestContentId = redBullManifestContentId(manifest)
    if (manifestContentId != record.providerContentId) {
        return ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.INVALID_RESPONSE)
    }
    return ProviderCatalogRevalidation.Verified(record = record, manifestUrl = manifest)
}
