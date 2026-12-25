/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import io.github.aedev.flow.data.video.browse.OnlineEpisode
import io.github.aedev.flow.data.video.browse.OnlineEpisodeRequest
import io.github.aedev.flow.data.video.browse.OnlineTitle

private const val MAX_ONLINE_GENRES = 3

internal fun onlineTitleListSubtitle(
    kindLabel: String,
    year: Int?,
): String = listOfNotNull(kindLabel, year?.toString()).joinToString(" · ")

internal fun onlineTitleSupporting(title: OnlineTitle): String? =
    listOfNotNull(
        onlineTitleGenresLine(title),
        title.runtime?.trim()?.takeIf(String::isNotEmpty),
        title.status?.trim()?.takeIf(String::isNotEmpty),
    ).joinToString(" · ").takeIf(String::isNotEmpty)

internal fun onlineTitleMetaLine(title: OnlineTitle): String? =
    listOfNotNull(
        title.year?.toString(),
        title.runtime?.trim()?.takeIf(String::isNotEmpty),
        title.status?.trim()?.takeIf(String::isNotEmpty),
    ).joinToString(" · ").takeIf(String::isNotEmpty)

internal fun onlineTitleGenresLine(title: OnlineTitle): String? =
    title.genres
        .asSequence()
        .map(String::trim)
        .filter(String::isNotEmpty)
        .take(MAX_ONLINE_GENRES)
        .joinToString(", ")
        .takeIf(String::isNotEmpty)

internal fun onlineSeasons(episodes: List<OnlineEpisode>): List<Int> =
    episodes
        .map(OnlineEpisode::season)
        .distinct()
        .sorted()

internal fun onlineEpisodesForSeason(
    episodes: List<OnlineEpisode>,
    season: Int,
): List<OnlineEpisode> =
    episodes
        .filter { it.season == season }
        .sortedBy(OnlineEpisode::episode)

internal fun onlineInitialSeason(
    seasons: List<Int>,
    selected: OnlineEpisodeRequest?,
): Int? {
    if (seasons.isEmpty()) return null
    val selectedSeason = selected?.season
    return if (selectedSeason != null && selectedSeason in seasons) selectedSeason else seasons.first()
}
