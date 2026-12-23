/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

/** Media container/flavor each native provider adapter can hand to strict playback. */
enum class NativeVideoFormat {
    HLS_TS,
    HLS_FMP4,
    PROGRESSIVE_MP4,
}

/**
 * The ten additional public native sources that have a recovered catalog and media route.
 *
 * [recipeId] is the stable external provider id from the recovery inventory; it is also the
 * provider namespace used in catalog keys and metadata identities. [rightsReviewRequired] marks
 * a recovered route that must stay metadata-only until the owner explicitly approves it.
 */
enum class NativeVideoProvider(
    val recipeId: String,
    val namespace: String,
    val displayName: String,
    val primaryCategory: VideoBrowseCategory,
    val categories: Set<VideoBrowseCategory>,
    val formats: Set<NativeVideoFormat>,
    val liveOnly: Boolean = false,
    val rightsReviewRequired: Boolean = false,
) {
    UBU(
        recipeId = "e0f55a231399",
        namespace = "ubu",
        displayName = "UbuWeb Film & Video",
        primaryCategory = VideoBrowseCategory.MOVIES,
        categories = setOf(VideoBrowseCategory.MOVIES),
        formats = setOf(NativeVideoFormat.HLS_TS),
    ),
    DVIDS(
        recipeId = "fb354ce4e77d",
        namespace = "dvids",
        displayName = "DVIDS",
        primaryCategory = VideoBrowseCategory.MOVIES,
        categories = setOf(VideoBrowseCategory.MOVIES),
        formats = setOf(NativeVideoFormat.HLS_TS, NativeVideoFormat.PROGRESSIVE_MP4),
    ),
    NFAJ(
        recipeId = "7a7f3aefc7c1",
        namespace = "nfaj",
        displayName = "National Film Archive of Japan",
        primaryCategory = VideoBrowseCategory.MOVIES,
        categories = setOf(VideoBrowseCategory.MOVIES),
        formats = setOf(NativeVideoFormat.HLS_TS),
    ),
    CINEMATA(
        recipeId = "d134ede5d7fe",
        namespace = "cinemata",
        displayName = "Cinemata",
        primaryCategory = VideoBrowseCategory.MOVIES,
        categories = setOf(VideoBrowseCategory.MOVIES),
        formats = setOf(NativeVideoFormat.HLS_TS),
    ),
    ARTE(
        recipeId = "56d6d8e88a8b",
        namespace = "arte",
        displayName = "ARTE",
        primaryCategory = VideoBrowseCategory.MOVIES,
        categories = setOf(VideoBrowseCategory.MOVIES),
        formats = setOf(NativeVideoFormat.HLS_FMP4),
    ),
    OK_RU(
        recipeId = "eeb24c1b3959",
        namespace = "okru",
        displayName = "OK.ru",
        primaryCategory = VideoBrowseCategory.MOVIES,
        categories = setOf(VideoBrowseCategory.MOVIES, VideoBrowseCategory.LIVE_TV),
        formats = setOf(NativeVideoFormat.HLS_TS),
    ),
    TOKYVIDEO(
        recipeId = "a0211ee4093a",
        namespace = "tokyvideo",
        displayName = "TokyVideo",
        primaryCategory = VideoBrowseCategory.MOVIES,
        categories = setOf(VideoBrowseCategory.MOVIES),
        formats = setOf(NativeVideoFormat.PROGRESSIVE_MP4),
    ),
    B98(
        recipeId = "e9019bee9e27",
        namespace = "b98",
        displayName = "B98.TV",
        primaryCategory = VideoBrowseCategory.TV_SERIES,
        categories = setOf(VideoBrowseCategory.TV_SERIES),
        formats = setOf(NativeVideoFormat.PROGRESSIVE_MP4),
    ),
    EASTERN_EUROPEAN_MOVIES(
        recipeId = "37453dd9e1d0",
        namespace = "eem",
        displayName = "Eastern European Movies",
        primaryCategory = VideoBrowseCategory.MOVIES,
        categories = setOf(VideoBrowseCategory.MOVIES),
        formats = setOf(NativeVideoFormat.HLS_TS),
        rightsReviewRequired = true,
    ),
    OTCS(
        recipeId = "883e01ea71ec",
        namespace = "otcs",
        displayName = "The Old Timey Computer Show",
        primaryCategory = VideoBrowseCategory.LIVE_TV,
        categories = setOf(VideoBrowseCategory.LIVE_TV),
        formats = setOf(NativeVideoFormat.HLS_TS),
        liveOnly = true,
    ),
    ;

    val supportsLive: Boolean
        get() = VideoBrowseCategory.LIVE_TV in categories
}
