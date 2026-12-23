/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import androidx.annotation.StringRes
import io.github.aedev.flow.R
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoCatalogEntry
import io.github.aedev.flow.data.video.browse.VideoCatalogSource
import io.github.aedev.flow.data.video.browse.VideoEntryAvailability
import io.github.aedev.flow.data.video.browse.VideoEntryFormat
import io.github.aedev.flow.data.video.browse.VideoEntryNote
import io.github.aedev.flow.data.video.browse.VideoEntryOrigin
import io.github.aedev.flow.data.video.browse.VideoProviderUnavailable

@StringRes
internal fun VideoBrowseCategory.labelRes(): Int =
    when (this) {
        VideoBrowseCategory.MOVIES -> R.string.video_browse_category_movies
        VideoBrowseCategory.ANIME -> R.string.video_browse_category_anime
        VideoBrowseCategory.TV_SERIES -> R.string.video_browse_category_tv_series
        VideoBrowseCategory.LIVE_TV -> R.string.video_browse_category_live_tv
        VideoBrowseCategory.SPORTS -> R.string.video_browse_category_sports
    }

@StringRes
internal fun VideoCatalogSource.labelRes(): Int =
    when (this) {
        VideoCatalogSource.YOUTUBE_SEARCH -> R.string.video_browse_source_youtube_search
        VideoCatalogSource.YOUTUBE_EXPLORE -> R.string.video_browse_source_youtube_explore
        VideoCatalogSource.ANANTPLAY_RECIPE -> R.string.video_browse_source_anantplay_recipe
        VideoCatalogSource.PROVIDER_CATALOG -> R.string.video_browse_source_provider_catalogs
    }

@StringRes
internal fun VideoEntryAvailability.labelRes(): Int =
    when (this) {
        VideoEntryAvailability.PLAYABLE -> R.string.video_browse_availability_playable
        VideoEntryAvailability.LIVE -> R.string.video_browse_availability_live
        VideoEntryAvailability.UPCOMING -> R.string.video_browse_availability_upcoming
        VideoEntryAvailability.PLAYLIST -> R.string.video_browse_availability_playlist
        VideoEntryAvailability.UNAVAILABLE -> R.string.video_browse_availability_unavailable
    }

@StringRes
internal fun VideoProviderUnavailable.labelRes(): Int =
    when (this) {
        VideoProviderUnavailable.PROVIDER_NOT_CONFIGURED -> R.string.video_browse_unavailable_not_configured
    }

@StringRes
internal fun VideoEntryFormat.labelRes(): Int? =
    when (this) {
        VideoEntryFormat.STANDARD -> null
        VideoEntryFormat.OFFICIAL_FULL_EPISODE -> R.string.video_format_official_full_episode
        VideoEntryFormat.OFFICIAL_FILM -> R.string.video_format_official_film
        VideoEntryFormat.OFFICIAL_REPLAY -> R.string.video_format_official_replay
        VideoEntryFormat.OFFICIAL_LIVE -> R.string.video_format_official_live
        VideoEntryFormat.ORIGINAL_VOD -> R.string.video_format_original_vod
        VideoEntryFormat.ORIGINAL_REPLAY -> R.string.video_format_original_replay
        VideoEntryFormat.ORIGINAL_LIVE -> R.string.video_format_original_live
        VideoEntryFormat.SHORT_FILM -> R.string.video_format_short_film
        VideoEntryFormat.SHORT_CLIP -> R.string.video_format_short_clip
        VideoEntryFormat.METADATA_ONLY -> R.string.video_format_metadata_only
    }

@StringRes
internal fun VideoEntryOrigin.labelRes(): Int? =
    when (this) {
        VideoEntryOrigin.GENERIC -> null
        VideoEntryOrigin.ORIGINAL_PROVIDER -> R.string.video_origin_original_provider
        VideoEntryOrigin.ALTERNATIVE_OFFICIAL -> R.string.video_origin_alternative_official
    }

@StringRes
internal fun VideoEntryNote.labelRes(): Int =
    when (this) {
        VideoEntryNote.CAMPAIGN_LIMITED -> R.string.video_note_campaign_limited
        VideoEntryNote.DYNAMIC_LIVE_ID -> R.string.video_note_dynamic_live_id
    }
