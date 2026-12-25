/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.video.browse.OnlineEpisode
import io.github.aedev.flow.data.video.browse.OnlineEpisodeRequest
import io.github.aedev.flow.data.video.browse.OnlineMediaKind
import io.github.aedev.flow.data.video.browse.OnlineTitle
import org.junit.Test

class VideoBrowseOnlineSearchPolicyTest {
    @Test
    fun `list and detail metadata trim blanks and cap genres`() {
        val title =
            OnlineTitle(
                imdbId = "tt11280740",
                kind = OnlineMediaKind.SERIES,
                title = "Severance",
                year = 2022,
                genres = listOf(" Drama ", "", "Mystery", "Sci-Fi", "Thriller"),
                runtime = " 50m ",
                status = " Returning series ",
            )

        assertThat(onlineTitleListSubtitle("Series", 2022)).isEqualTo("Series · 2022")
        assertThat(onlineTitleListSubtitle("Movie", null)).isEqualTo("Movie")
        assertThat(onlineTitleGenresLine(title)).isEqualTo("Drama, Mystery, Sci-Fi")
        assertThat(onlineTitleSupporting(title)).isEqualTo("Drama, Mystery, Sci-Fi · 50m · Returning series")
        assertThat(onlineTitleMetaLine(title)).isEqualTo("2022 · 50m · Returning series")
    }

    @Test
    fun `missing metadata produces no placeholder text`() {
        val title =
            OnlineTitle(
                imdbId = "tt0133093",
                kind = OnlineMediaKind.MOVIE,
                title = "Inception",
                genres = listOf(" ", ""),
                runtime = " ",
                status = "",
            )

        assertThat(onlineTitleGenresLine(title)).isNull()
        assertThat(onlineTitleSupporting(title)).isNull()
        assertThat(onlineTitleMetaLine(title)).isNull()
    }

    @Test
    fun `seasons are distinct and sorted and episodes are sorted within the chosen season`() {
        val episodes =
            listOf(
                OnlineEpisode(season = 2, episode = 2, title = "Two"),
                OnlineEpisode(season = 1, episode = 2, title = "One B"),
                OnlineEpisode(season = 2, episode = 1, title = "One A"),
                OnlineEpisode(season = 1, episode = 1, title = "One A"),
            )

        assertThat(onlineSeasons(episodes)).containsExactly(1, 2).inOrder()
        assertThat(onlineEpisodesForSeason(episodes, 1).map { it.title })
            .containsExactly("One A", "One B")
            .inOrder()
        assertThat(onlineEpisodesForSeason(episodes, 2).map { it.episode })
            .containsExactly(1, 2)
            .inOrder()
    }

    @Test
    fun `initial season prefers the selected season when present`() {
        val seasons = listOf(1, 2, 3)

        assertThat(onlineInitialSeason(seasons, OnlineEpisodeRequest(season = 2, episode = 1))).isEqualTo(2)
        assertThat(onlineInitialSeason(seasons, OnlineEpisodeRequest(season = 9, episode = 1))).isEqualTo(1)
        assertThat(onlineInitialSeason(seasons, selected = null)).isEqualTo(1)
        assertThat(onlineInitialSeason(emptyList(), selected = null)).isNull()
    }
}
