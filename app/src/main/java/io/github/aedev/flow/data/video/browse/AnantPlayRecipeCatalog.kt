/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import io.github.aedev.flow.data.model.Video

/**
 * The approved, bounded AnantPlay recipe picks. Every entry carries a stable public reference and
 * points at either the existing Flow YouTube playback or a bounded on-tap recipe resolver.
 */
object AnantPlayRecipeCatalog {
    const val RECIPE_YOUTUBE = "94a1e42e759c"
    const val RECIPE_ULTIMEDIA = "855557094dd4"
    const val RECIPE_CINEVERSE = "a395b2f1b1ed"
    const val RECIPE_RED_BULL = "486b11526a74"
    const val RECIPE_VERSUS_MEDIA = "3e9f606713ef"
    const val RECIPE_RETROSTRANGE = "831624d77be4"

    private data class ApprovedPick(
        val recipeId: String,
        val category: VideoBrowseCategory,
        val stableId: String,
        val entry: VideoCatalogEntry,
    )

    private val picks: List<ApprovedPick> =
        listOf(
            // Movies: original provider picks first, then the official YouTube film fallback.
            hlsPick(
                recipeId = RECIPE_VERSUS_MEDIA,
                category = VideoBrowseCategory.MOVIES,
                stableId = "david",
                title = "David",
                channelName = "VersusMedia",
                durationSeconds = 358,
                availability = VideoEntryAvailability.PLAYABLE,
                format = VideoEntryFormat.SHORT_FILM,
                isLive = false,
            ),
            hlsPick(
                recipeId = RECIPE_ULTIMEDIA,
                category = VideoBrowseCategory.MOVIES,
                stableId = "3m50u3f",
                title = "Sergio Mattarella's Monaco State Visit Ends With Focus on Healthcare, Air Links and the Mediterranean",
                channelName = "Ultimedia",
                durationSeconds = 43,
                availability = VideoEntryAvailability.PLAYABLE,
                format = VideoEntryFormat.SHORT_CLIP,
                isLive = false,
            ),
            youtubePick(
                category = VideoBrowseCategory.MOVIES,
                videoId = "YYqJMKhaLhk",
                title = "Mobile Suit Gundam MOVIE - Mobile Suit Gundam I (with subtitles)",
                channelName = "GUNDAM CHANNEL INTL",
                durationSeconds = 8393,
                format = VideoEntryFormat.OFFICIAL_FILM,
                note = VideoEntryNote.CAMPAIGN_LIMITED,
            ),
            // Anime: no eligible original-provider recipe; official full episodes are the fallback.
            youtubePick(
                category = VideoBrowseCategory.ANIME,
                videoId = "14jIoizA--c",
                title = "BEYBLADE BURST Episode 1: Let's Go! Valtryek!",
                channelName = "BEYBLADE English - Official Channel",
                durationSeconds = 1320,
                format = VideoEntryFormat.OFFICIAL_FULL_EPISODE,
            ),
            youtubePick(
                category = VideoBrowseCategory.ANIME,
                videoId = "0xbdkTQdhOQ",
                title = "Dr. STONE | Season 1 Episode 1 Full Episode | English Dub",
                channelName = "Anime! on TMS Official Channel",
                durationSeconds = 1446,
                format = VideoEntryFormat.OFFICIAL_FULL_EPISODE,
            ),
            youtubePick(
                category = VideoBrowseCategory.ANIME,
                videoId = "rhOIwmWvWMo",
                title = "CAT'S EYE - EP01 You're a Sexy Thief | English Sub | Full Episode",
                channelName = "Anime! on TMS Official Channel",
                durationSeconds = 1481,
                format = VideoEntryFormat.OFFICIAL_FULL_EPISODE,
            ),
            youtubePick(
                category = VideoBrowseCategory.ANIME,
                videoId = "7jLv_j-m8F4",
                title = "MOBILE SUIT GUNDAM 00 Episode 1: CELESTIAL BEING",
                channelName = "GUNDAM CHANNEL INTL",
                durationSeconds = 1508,
                format = VideoEntryFormat.OFFICIAL_FULL_EPISODE,
                note = VideoEntryNote.CAMPAIGN_LIMITED,
            ),
            // TV series: Red Bull TV VOD programs and Cineverse's promo-only metadata, then YouTube.
            hlsPick(
                recipeId = RECIPE_RED_BULL,
                category = VideoBrowseCategory.TV_SERIES,
                stableId = "red-bull-setlist-2026-chicago-feat-lil-yachty",
                title = "Red Bull Setlist feat. Lil Yachty",
                channelName = "Red Bull TV",
                durationSeconds = 4023,
                availability = VideoEntryAvailability.PLAYABLE,
                format = VideoEntryFormat.ORIGINAL_VOD,
                isLive = false,
            ),
            hlsPick(
                recipeId = RECIPE_RED_BULL,
                category = VideoBrowseCategory.TV_SERIES,
                stableId = "planet-zebulon-mixtape",
                title = "Planet Zebulon Mixtape",
                channelName = "Red Bull TV",
                durationSeconds = 995,
                availability = VideoEntryAvailability.PLAYABLE,
                format = VideoEntryFormat.ORIGINAL_VOD,
                isLive = false,
            ),
            metadataPick(
                recipeId = RECIPE_CINEVERSE,
                category = VideoBrowseCategory.TV_SERIES,
                stableId = "cineverse-tv",
                title = "Cineverse TV channels",
                channelName = "Cineverse",
                format = VideoEntryFormat.METADATA_ONLY,
            ),
            youtubePick(
                category = VideoBrowseCategory.TV_SERIES,
                videoId = "oh5p5f5_-7A",
                title = "Bob Ross - A Walk in the Woods (Season 1 Episode 1)",
                channelName = "Bob Ross",
                durationSeconds = 1681,
                format = VideoEntryFormat.OFFICIAL_FULL_EPISODE,
            ),
            youtubePick(
                category = VideoBrowseCategory.TV_SERIES,
                videoId = "6iSNRU7Yi_M",
                title = "The Road to Corinth | E01 | Full Episode | Power Rangers RPM",
                channelName = "Power Rangers Official",
                durationSeconds = 1357,
                format = VideoEntryFormat.OFFICIAL_FULL_EPISODE,
            ),
            youtubePick(
                category = VideoBrowseCategory.TV_SERIES,
                videoId = "z3koLEOk1Nk",
                title = "Operation Lightspeed | Lightspeed Rescue | Full Episode | S08 | E01",
                channelName = "Power Rangers Official",
                durationSeconds = 1284,
                format = VideoEntryFormat.OFFICIAL_FULL_EPISODE,
            ),
            youtubePick(
                category = VideoBrowseCategory.TV_SERIES,
                videoId = "ZsxSKwrgH3w",
                title = "Legendary RED Ranger Mode | Full Episode | Power Rangers Super Megaforce",
                channelName = "Power Rangers Official",
                durationSeconds = 1382,
                format = VideoEntryFormat.OFFICIAL_FULL_EPISODE,
            ),
            // Live TV: RetroStrange's official channel, then official broadcaster live streams.
            hlsPick(
                recipeId = RECIPE_RETROSTRANGE,
                category = VideoBrowseCategory.LIVE_TV,
                stableId = "retrostrange-tv",
                title = "RetroStrange TV",
                channelName = "RetroStrange",
                durationSeconds = 0,
                availability = VideoEntryAvailability.LIVE,
                format = VideoEntryFormat.ORIGINAL_LIVE,
                isLive = true,
            ),
            youtubePick(
                category = VideoBrowseCategory.LIVE_TV,
                videoId = "LuKwFajn37U",
                title = "DW News livestream | Headline news from around the world",
                channelName = "DW News",
                durationSeconds = 0,
                format = VideoEntryFormat.OFFICIAL_LIVE,
                isLive = true,
                note = VideoEntryNote.DYNAMIC_LIVE_ID,
            ),
            youtubePick(
                category = VideoBrowseCategory.LIVE_TV,
                videoId = "gCNeDWCI0vo",
                title = "Al Jazeera English | Live",
                channelName = "Al Jazeera English",
                durationSeconds = 0,
                format = VideoEntryFormat.OFFICIAL_LIVE,
                isLive = true,
                note = VideoEntryNote.DYNAMIC_LIVE_ID,
            ),
            // Sports: Red Bull TV replay, then official Olympic and World Rugby replays.
            hlsPick(
                recipeId = RECIPE_RED_BULL,
                category = VideoBrowseCategory.SPORTS,
                stableId = "red-bull-bc-one-world-final-2026-toronto",
                title = "Red Bull BC One World Final Toronto",
                channelName = "Red Bull TV",
                durationSeconds = 8610,
                availability = VideoEntryAvailability.PLAYABLE,
                format = VideoEntryFormat.ORIGINAL_REPLAY,
                isLive = false,
            ),
            youtubePick(
                category = VideoBrowseCategory.SPORTS,
                videoId = "uJs693eNfuQ",
                title = "Men's Basketball Gold Medal Match | Full Replay | Paris Replays",
                channelName = "Olympic Games",
                durationSeconds = 8086,
                format = VideoEntryFormat.OFFICIAL_REPLAY,
            ),
            youtubePick(
                category = VideoBrowseCategory.SPORTS,
                videoId = "uR0X43OHe7Y",
                title = "A Showdown for the Olympics! | Men's Final | Sevens Repechage | Full Match Replay",
                channelName = "World Rugby",
                durationSeconds = 1226,
                format = VideoEntryFormat.OFFICIAL_REPLAY,
            ),
        )

    fun recipeIdsFor(category: VideoBrowseCategory): List<String> =
        picks
            .asSequence()
            .filter { it.category == category }
            .map(ApprovedPick::recipeId)
            .distinct()
            .toList()

    fun entriesFor(
        recipeId: String,
        input: VideoRecipeInput,
    ): List<VideoCatalogEntry> =
        picks
            .filter { pick -> pick.matches(recipeId, input) }
            .map(ApprovedPick::entry)

    fun entryFor(
        recipeId: String,
        input: VideoRecipeInput,
    ): VideoCatalogEntry? = entriesFor(recipeId, input).firstOrNull()

    fun playableStreamFor(
        recipeId: String,
        input: VideoRecipeInput,
    ): VideoCatalogEntry? =
        entriesFor(recipeId, input).firstOrNull { entry ->
            val playback = entry.playback as? VideoCatalogPlayback.AnantPlayRecipeStream
            playback?.input == input &&
                entry.availability != VideoEntryAvailability.UNAVAILABLE &&
                entry.availability != VideoEntryAvailability.UPCOMING
        }

    private fun ApprovedPick.matches(
        recipeId: String,
        input: VideoRecipeInput,
    ): Boolean {
        if (this.recipeId != recipeId || category != input.category) return false
        if (input is VideoRecipeInput.Browse) return true
        val canonical = (entry.playback as? VideoCatalogPlayback.AnantPlayRecipeStream)?.input
        if (canonical != null) {
            return when (input) {
                is VideoRecipeInput.Browse -> true
                is VideoRecipeInput.Title -> canonical is VideoRecipeInput.Title && canonical.titleId == input.titleId
                is VideoRecipeInput.Episode -> canonical is VideoRecipeInput.Episode && canonical.episodeId == input.episodeId
                is VideoRecipeInput.Live -> canonical is VideoRecipeInput.Live && canonical.eventId == input.eventId
            }
        }
        return when (input) {
            is VideoRecipeInput.Browse -> true
            is VideoRecipeInput.Title -> stableId == input.titleId
            is VideoRecipeInput.Episode -> stableId == input.episodeId
            is VideoRecipeInput.Live -> stableId == input.eventId
        }
    }

    private fun hlsPick(
        recipeId: String,
        category: VideoBrowseCategory,
        stableId: String,
        title: String,
        channelName: String,
        durationSeconds: Int,
        availability: VideoEntryAvailability,
        format: VideoEntryFormat,
        isLive: Boolean,
    ): ApprovedPick {
        val input =
            if (isLive) {
                VideoRecipeInput.Live(category = category, eventId = stableId)
            } else {
                VideoRecipeInput.Title(category = category, titleId = stableId)
            }
        return ApprovedPick(
            recipeId = recipeId,
            category = category,
            stableId = stableId,
            entry =
                VideoCatalogEntry(
                    key = "$recipeId:$stableId",
                    thumbnailId = stableId,
                    title = title,
                    channelName = channelName,
                    thumbnailUrl = "",
                    durationSeconds = durationSeconds,
                    availability = availability,
                    playback = VideoCatalogPlayback.AnantPlayRecipeStream(recipeId = recipeId, input = input),
                    origin = VideoEntryOrigin.ORIGINAL_PROVIDER,
                    format = format,
                ),
        )
    }

    private fun metadataPick(
        recipeId: String,
        category: VideoBrowseCategory,
        stableId: String,
        title: String,
        channelName: String,
        format: VideoEntryFormat,
    ): ApprovedPick =
        ApprovedPick(
            recipeId = recipeId,
            category = category,
            stableId = stableId,
            entry =
                VideoCatalogEntry(
                    key = "$recipeId:$stableId",
                    thumbnailId = stableId,
                    title = title,
                    channelName = channelName,
                    thumbnailUrl = "",
                    durationSeconds = 0,
                    availability = VideoEntryAvailability.UNAVAILABLE,
                    playback = VideoCatalogPlayback.Unavailable,
                    origin = VideoEntryOrigin.ORIGINAL_PROVIDER,
                    format = format,
                ),
        )

    private fun youtubePick(
        category: VideoBrowseCategory,
        videoId: String,
        title: String,
        channelName: String,
        durationSeconds: Int,
        format: VideoEntryFormat,
        isLive: Boolean = false,
        note: VideoEntryNote? = null,
    ): ApprovedPick {
        val video =
            Video(
                id = videoId,
                title = title,
                channelName = channelName,
                channelId = "",
                thumbnailUrl = "",
                duration = durationSeconds,
                viewCount = 0,
                uploadDate = "",
                isLive = isLive,
            )
        return ApprovedPick(
            recipeId = RECIPE_YOUTUBE,
            category = category,
            stableId = videoId,
            entry =
                VideoCatalogEntry(
                    key = "video:$videoId",
                    thumbnailId = videoId,
                    title = title,
                    channelName = channelName,
                    thumbnailUrl = "",
                    durationSeconds = durationSeconds,
                    availability = if (isLive) VideoEntryAvailability.LIVE else VideoEntryAvailability.PLAYABLE,
                    playback = VideoCatalogPlayback.YouTubeVideo(video),
                    origin = VideoEntryOrigin.ALTERNATIVE_OFFICIAL,
                    format = format,
                    note = note,
                ),
        )
    }
}
