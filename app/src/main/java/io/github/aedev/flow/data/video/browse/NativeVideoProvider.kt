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
 * A public native source with a recovered catalog and media route.
 *
 * [recipeId] is the stable external provider id from the recovery inventory; it is also the
 * provider namespace used in catalog keys and metadata identities. [rightsReviewRequired] marks
 * a recovered route that must stay metadata-only until the owner explicitly approves it.
 *
 * [entries] is the single authoritative inventory of all fourteen supported providers in stable
 * order; [allProviders] is kept as an alias of the same list.
 */
class NativeVideoProvider private constructor(
    val recipeId: String,
    val namespace: String,
    val displayName: String,
    val primaryCategory: VideoBrowseCategory,
    val categories: Set<VideoBrowseCategory>,
    val formats: Set<NativeVideoFormat>,
    val liveOnly: Boolean = false,
    val rightsReviewRequired: Boolean = false,
) {
    val supportsLive: Boolean
        get() = VideoBrowseCategory.LIVE_TV in categories

    companion object {
        val UBU =
            NativeVideoProvider(
                recipeId = "e0f55a231399",
                namespace = "ubu",
                displayName = "UbuWeb Film & Video",
                primaryCategory = VideoBrowseCategory.MOVIES,
                categories = setOf(VideoBrowseCategory.MOVIES),
                formats = setOf(NativeVideoFormat.HLS_TS),
            )
        val DVIDS =
            NativeVideoProvider(
                recipeId = "fb354ce4e77d",
                namespace = "dvids",
                displayName = "DVIDS",
                primaryCategory = VideoBrowseCategory.MOVIES,
                categories = setOf(VideoBrowseCategory.MOVIES),
                formats = setOf(NativeVideoFormat.HLS_TS, NativeVideoFormat.PROGRESSIVE_MP4),
            )
        val NFAJ =
            NativeVideoProvider(
                recipeId = "7a7f3aefc7c1",
                namespace = "nfaj",
                displayName = "National Film Archive of Japan",
                primaryCategory = VideoBrowseCategory.MOVIES,
                categories = setOf(VideoBrowseCategory.MOVIES),
                formats = setOf(NativeVideoFormat.HLS_TS),
            )
        val CINEMATA =
            NativeVideoProvider(
                recipeId = "d134ede5d7fe",
                namespace = "cinemata",
                displayName = "Cinemata",
                primaryCategory = VideoBrowseCategory.MOVIES,
                categories = setOf(VideoBrowseCategory.MOVIES),
                formats = setOf(NativeVideoFormat.HLS_TS),
            )
        val ARTE =
            NativeVideoProvider(
                recipeId = "56d6d8e88a8b",
                namespace = "arte",
                displayName = "ARTE",
                primaryCategory = VideoBrowseCategory.MOVIES,
                categories = setOf(VideoBrowseCategory.MOVIES),
                formats = setOf(NativeVideoFormat.HLS_FMP4),
            )
        val OK_RU =
            NativeVideoProvider(
                recipeId = "eeb24c1b3959",
                namespace = "okru",
                displayName = "OK.ru",
                primaryCategory = VideoBrowseCategory.MOVIES,
                categories = setOf(VideoBrowseCategory.MOVIES, VideoBrowseCategory.LIVE_TV),
                formats = setOf(NativeVideoFormat.HLS_TS),
            )
        val TOKYVIDEO =
            NativeVideoProvider(
                recipeId = "a0211ee4093a",
                namespace = "tokyvideo",
                displayName = "TokyVideo",
                primaryCategory = VideoBrowseCategory.MOVIES,
                categories = setOf(VideoBrowseCategory.MOVIES),
                formats = setOf(NativeVideoFormat.PROGRESSIVE_MP4),
            )
        val B98 =
            NativeVideoProvider(
                recipeId = "e9019bee9e27",
                namespace = "b98",
                displayName = "B98.TV",
                primaryCategory = VideoBrowseCategory.TV_SERIES,
                categories = setOf(VideoBrowseCategory.TV_SERIES),
                formats = setOf(NativeVideoFormat.PROGRESSIVE_MP4),
            )
        val EASTERN_EUROPEAN_MOVIES =
            NativeVideoProvider(
                recipeId = "37453dd9e1d0",
                namespace = "eem",
                displayName = "Eastern European Movies",
                primaryCategory = VideoBrowseCategory.MOVIES,
                categories = setOf(VideoBrowseCategory.MOVIES),
                formats = setOf(NativeVideoFormat.HLS_TS),
                rightsReviewRequired = true,
            )
        val OTCS =
            NativeVideoProvider(
                recipeId = "883e01ea71ec",
                namespace = "otcs",
                displayName = "The Old Timey Computer Show",
                primaryCategory = VideoBrowseCategory.LIVE_TV,
                categories = setOf(VideoBrowseCategory.LIVE_TV),
                formats = setOf(NativeVideoFormat.HLS_TS),
                liveOnly = true,
            )
        val INTERNET_ARCHIVE =
            NativeVideoProvider(
                recipeId = "7f3a9c2e5b41",
                namespace = "archive",
                displayName = "Internet Archive",
                primaryCategory = VideoBrowseCategory.MOVIES,
                categories = setOf(VideoBrowseCategory.MOVIES),
                formats = setOf(NativeVideoFormat.PROGRESSIVE_MP4),
            )
        val NASA =
            NativeVideoProvider(
                recipeId = "2c8e4d9a6f13",
                namespace = "nasa",
                displayName = "NASA Image and Video Library",
                primaryCategory = VideoBrowseCategory.MOVIES,
                categories = setOf(VideoBrowseCategory.MOVIES),
                formats = setOf(NativeVideoFormat.PROGRESSIVE_MP4),
            )
        val NFB =
            NativeVideoProvider(
                recipeId = "a6d9f3c2e814",
                namespace = "nfb",
                displayName = "National Film Board of Canada",
                primaryCategory = VideoBrowseCategory.MOVIES,
                categories = setOf(VideoBrowseCategory.MOVIES),
                formats = setOf(NativeVideoFormat.HLS_TS),
            )
        val FRAMATUBE =
            NativeVideoProvider(
                recipeId = "c4a1f6b2d93e",
                namespace = "framatube",
                displayName = "FramaTube (PeerTube)",
                primaryCategory = VideoBrowseCategory.MOVIES,
                categories = setOf(VideoBrowseCategory.MOVIES),
                formats = setOf(NativeVideoFormat.HLS_TS, NativeVideoFormat.PROGRESSIVE_MP4),
            )

        val entries: List<NativeVideoProvider> =
            listOf(
                UBU,
                DVIDS,
                NFAJ,
                CINEMATA,
                ARTE,
                OK_RU,
                TOKYVIDEO,
                B98,
                EASTERN_EUROPEAN_MOVIES,
                OTCS,
                INTERNET_ARCHIVE,
                NASA,
                NFB,
                FRAMATUBE,
            )

        val allProviders: List<NativeVideoProvider> = entries
    }
}
