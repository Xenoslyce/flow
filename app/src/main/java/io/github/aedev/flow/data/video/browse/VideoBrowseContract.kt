/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import io.github.aedev.flow.data.local.SearchFilter
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.innertube.pages.explore.ExploreDestination
import io.github.aedev.flow.utils.LoadErrorKind

/** The five browse categories in the first Movies, Anime, TV, Live TV and Sports slice. */
enum class VideoBrowseCategory {
    MOVIES,
    ANIME,
    TV_SERIES,
    LIVE_TV,
    SPORTS,
}

/**
 * The narrow input a catalog provider may receive. No URLs, scripts, headers, credentials or
 * provider payloads cross this boundary; a future AnantPlay non-WebView recipe consumes only
 * [VideoRecipeInput].
 */
sealed interface VideoProviderInput {
    data class Search(
        val query: String,
        val filter: SearchFilter,
    ) : VideoProviderInput

    data class Explore(
        val destination: ExploreDestination,
    ) : VideoProviderInput

    data class AnantPlayRecipe(
        val recipeId: String,
        val input: VideoRecipeInput,
    ) : VideoProviderInput
}

/** Typed, bounded inputs a future non-WebView recipe can accept from Flow. */
sealed interface VideoRecipeInput {
    val category: VideoBrowseCategory

    data class Browse(
        override val category: VideoBrowseCategory,
        val query: String,
    ) : VideoRecipeInput

    data class Title(
        override val category: VideoBrowseCategory,
        val titleId: String,
    ) : VideoRecipeInput

    data class Episode(
        override val category: VideoBrowseCategory,
        val titleId: String,
        val episodeId: String,
        /** The catalog episode name, carried so a tap can re-confirm the exact episode identity. */
        val episodeName: String? = null,
    ) : VideoRecipeInput

    data class Live(
        override val category: VideoBrowseCategory,
        val eventId: String,
    ) : VideoRecipeInput
}

enum class VideoCatalogSource {
    YOUTUBE_SEARCH,
    YOUTUBE_EXPLORE,
    ANANTPLAY_RECIPE,
    PROVIDER_CATALOG,
}

/** What the row can honestly say about playback right now. */
enum class VideoEntryAvailability {
    PLAYABLE,
    LIVE,
    UPCOMING,
    PLAYLIST,
    UNAVAILABLE,
}

enum class VideoEntryOrigin {
    GENERIC,
    ORIGINAL_PROVIDER,
    ALTERNATIVE_OFFICIAL,
}

enum class VideoEntryFormat {
    STANDARD,
    OFFICIAL_FULL_EPISODE,
    OFFICIAL_FILM,
    OFFICIAL_REPLAY,
    OFFICIAL_LIVE,
    ORIGINAL_VOD,
    ORIGINAL_REPLAY,
    ORIGINAL_LIVE,
    SHORT_FILM,
    SHORT_CLIP,
    METADATA_ONLY,
}

enum class VideoEntryNote {
    CAMPAIGN_LIMITED,
    DYNAMIC_LIVE_ID,
}

/** The only playback targets a row may expose; unavailable rows expose no target. */
sealed interface VideoCatalogPlayback {
    data class YouTubeVideo(
        val video: Video,
    ) : VideoCatalogPlayback

    data class YouTubePlaylist(
        val playlistId: String,
    ) : VideoCatalogPlayback

    data class AnantPlayRecipeStream(
        val recipeId: String,
        val input: VideoRecipeInput,
    ) : VideoCatalogPlayback

    data object Unavailable : VideoCatalogPlayback
}

data class VideoCatalogEntry(
    val key: String,
    val thumbnailId: String,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String,
    val durationSeconds: Int,
    val availability: VideoEntryAvailability,
    val playback: VideoCatalogPlayback,
    val origin: VideoEntryOrigin = VideoEntryOrigin.GENERIC,
    val format: VideoEntryFormat = VideoEntryFormat.STANDARD,
    val note: VideoEntryNote? = null,
)

enum class VideoProviderUnavailable {
    PROVIDER_NOT_CONFIGURED,
}

sealed interface ProviderCatalogPage {
    data class Loaded(
        val source: VideoCatalogSource,
        val entries: List<VideoCatalogEntry>,
        val genericFailure: LoadErrorKind? = null,
    ) : ProviderCatalogPage

    data class Unsupported(
        val reason: VideoProviderUnavailable,
    ) : ProviderCatalogPage
}

/** The integration point for existing and future providers: typed input, catalog-only output. */
fun interface VideoCatalogProvider {
    suspend fun load(input: VideoProviderInput): ProviderCatalogPage
}
