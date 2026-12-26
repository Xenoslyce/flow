/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import io.github.aedev.flow.data.video.browse.EpisodeRouteFetcher
import io.github.aedev.flow.data.video.browse.EpisodeRouteRequest
import io.github.aedev.flow.data.video.browse.EpisodeRouteResponse
import io.github.aedev.flow.data.video.browse.OnlineHttpClient
import io.github.aedev.flow.data.video.browse.OnlineHttpResponse
import io.github.aedev.flow.data.video.browse.OnlineProviderDefinition
import io.github.aedev.flow.data.video.browse.OnlineProviderDirectory
import io.github.aedev.flow.data.video.browse.OnlineTitle
import io.github.aedev.flow.data.video.browse.RecipePageFetcher
import io.github.aedev.flow.data.video.browse.SEGMENT_PROBE_BYTES
import io.github.aedev.flow.data.video.browse.routeChildPlaylist
import io.github.aedev.flow.data.video.browse.routeGrantJson
import io.github.aedev.flow.data.video.browse.routeMasterPlaylist
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import java.util.concurrent.CopyOnWriteArrayList

@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun TestScope.loadBlueyTitle(
    controller: VideoBrowseOnlineSearchController,
    state: MutableStateFlow<VideoBrowseUiState>,
): OnlineTitle {
    controller.submitSearch()
    advanceUntilIdle()
    val loaded = state.value.onlineSearchState as OnlineTitleSearchUiState.Loaded
    return loaded.titles.single()
}

internal fun arrowTvDirectory(extra: List<OnlineProviderDefinition> = emptyList()): OnlineProviderDirectory =
    OnlineProviderDirectory(
        listOf(
            OnlineProviderDefinition(
                id = "arrowtv",
                name = "ArrowTV",
                host = "arrowtv.test",
                seriesPath = "/tv/{tmdb}",
                episodePath = "/tv/{tmdb}/{season}/{episode}",
            ),
        ) + extra,
    )

internal fun blueyHttpClient(
    detailDelayMs: Long = 20L,
    titlePageDelayMs: Long = 30L,
    episodePageDelayMs: Long = 30L,
    episodePageTitle: (Int, Int) -> String = { season, episode -> "Bluey Season $season Episode $episode" },
): StagedHttpClient =
    StagedHttpClient { url ->
        when {
            url.contains("/catalog/movie/") -> {
                OnlineHttpResponse(200, """{"metas":[]}""")
            }

            url == SEARCH_URL -> {
                OnlineHttpResponse(200, blueySearchJson())
            }

            url == DETAIL_URL -> {
                if (detailDelayMs > 0) delay(detailDelayMs)
                OnlineHttpResponse(200, blueyDetailJson())
            }

            url == TITLE_PAGE_URL -> {
                if (titlePageDelayMs > 0) delay(titlePageDelayMs)
                OnlineHttpResponse(200, page("Bluey"))
            }

            url.startsWith("https://arrowtv.test/tv/82728/") -> {
                val parts = url.substringAfter("/tv/82728/").substringBefore("?").split('/')
                val season = parts.getOrNull(0)?.toIntOrNull() ?: 1
                val episode = parts.getOrNull(1)?.toIntOrNull() ?: 1
                if (episodePageDelayMs > 0) delay(episodePageDelayMs)
                OnlineHttpResponse(200, page(episodePageTitle(season, episode)))
            }

            else -> {
                error("unexpected $url")
            }
        }
    }

internal fun blueySearchJson(): String = """{"metas":[{"id":"tt7678620","type":"series","name":"Bluey","releaseInfo":"2018"}]}"""

internal fun blueyDetailJson(): String =
    """
    {"meta":{"id":"tt7678620","imdb_id":"tt7678620","moviedb_id":82728,"name":"Bluey",
    "year":"2018","type":"series","description":"Family series",
    "videos":[{"season":1,"episode":1,"name":"Magic Xylophone"},
    {"season":1,"episode":2,"name":"Hospital"},
    {"season":2,"episode":1,"name":"Dance Mode"}]}}
    """.trimIndent()

internal fun detailJson(
    imdbId: String,
    tmdbId: Int,
    name: String,
): String =
    """
    {"meta":{"id":"$imdbId","imdb_id":"$imdbId","moviedb_id":$tmdbId,"name":"$name",
    "year":"2018","type":"series","description":"Series",
    "videos":[{"season":1,"episode":1,"name":"Pilot"},
    {"season":1,"episode":2,"name":"Hospital"},
    {"season":2,"episode":1,"name":"Dance Mode"}]}}
    """.trimIndent()

internal fun page(title: String): String = """<html><head><title>$title | ArrowTV</title></head></html>"""

internal class StagedHttpClient(
    private val responder: suspend (String) -> OnlineHttpResponse,
) : OnlineHttpClient {
    val requests = CopyOnWriteArrayList<String>()

    override suspend fun get(url: String): OnlineHttpResponse {
        requests += url
        return responder(url)
    }
}

internal class StagedNativeFetcher(
    private val clock: () -> Long,
    private val delayForRecipeMs: (String) -> Long,
) : RecipePageFetcher {
    val requests = CopyOnWriteArrayList<String>()
    val startTimes = CopyOnWriteArrayList<Long>()
    val finishTimes = CopyOnWriteArrayList<Long>()

    override fun fetch(url: String): String = error("unexpected sync fetch $url")

    override fun fetch(
        recipeId: String,
        url: String,
    ): String = error("unexpected sync fetch $recipeId:$url")

    override suspend fun fetchSuspending(
        recipeId: String,
        url: String,
    ): String {
        requests += "$recipeId:$url"
        startTimes += clock()
        val wait = delayForRecipeMs(recipeId)
        if (wait > 0) delay(wait)
        finishTimes += clock()
        return ""
    }
}

internal class StagedRouteFetcher(
    private val clock: () -> Long,
    private val delayMs: Long,
) : EpisodeRouteFetcher {
    val requests = CopyOnWriteArrayList<EpisodeRouteRequest>()
    val requestTimes = CopyOnWriteArrayList<Long>()

    override suspend fun fetch(request: EpisodeRouteRequest): EpisodeRouteResponse {
        requests += request
        requestTimes += clock()
        if (delayMs > 0) delay(delayMs)
        val path = request.url.substringBefore('?')
        return when {
            path == "https://punkflix.net/tv/82728/1/2.json" -> {
                EpisodeRouteResponse(
                    200,
                    "application/json",
                    routeGrantJson("Hospital", 438_000, season = 1, episode = 2).toByteArray(),
                )
            }

            path == "https://punkflix.net/tv/82728/2/1.json" -> {
                EpisodeRouteResponse(
                    200,
                    "application/json",
                    routeGrantJson("Dance Mode", 438_000, season = 2, episode = 1).toByteArray(),
                )
            }

            path.endsWith("/index.m3u8") -> {
                EpisodeRouteResponse(200, "application/vnd.apple.mpegurl", routeMasterPlaylist().toByteArray())
            }

            path.endsWith(".m3u8") -> {
                EpisodeRouteResponse(200, "application/json", routeChildPlaylist(44, 438.0 / 44).toByteArray())
            }

            else -> {
                EpisodeRouteResponse(206, "image/jpeg", SEGMENT_PROBE_BYTES)
            }
        }
    }
}

internal const val SEARCH_URL = "https://v3-cinemeta.strem.io/catalog/series/top/search=Bluey.json"
internal const val DETAIL_URL = "https://v3-cinemeta.strem.io/meta/series/tt7678620.json"
internal const val TITLE_PAGE_URL = "https://arrowtv.test/tv/82728"
internal const val EPISODE_PAGE_URL = "https://arrowtv.test/tv/82728/1/2"
