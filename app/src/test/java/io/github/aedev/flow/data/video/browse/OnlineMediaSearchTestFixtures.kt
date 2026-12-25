/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import java.util.concurrent.CopyOnWriteArrayList

internal fun provider(
    id: String,
    host: String,
    moviePath: String? = null,
    seriesPath: String? = null,
    episodePath: String? = null,
): OnlineProviderDefinition =
    OnlineProviderDefinition(
        id = id,
        name = id.replaceFirstChar(Char::uppercaseChar),
        host = host,
        moviePath = moviePath,
        seriesPath = seriesPath,
        episodePath = episodePath,
    )

internal fun movieTitle(tmdbId: Int?): OnlineTitle =
    OnlineTitle(
        imdbId = "tt1375666",
        kind = OnlineMediaKind.MOVIE,
        title = "Inception",
        year = 2010,
        tmdbId = tmdbId,
    )

internal fun seriesTitle(tmdbId: Int?): OnlineTitle =
    OnlineTitle(
        imdbId = "tt11280740",
        kind = OnlineMediaKind.SERIES,
        title = "Severance",
        year = 2022,
        tmdbId = tmdbId,
    )

internal fun page(title: String): String = """<html><head><title>$title</title></head><body></body></html>"""

internal class RecordingHttpClient(
    private val responder: suspend (String) -> OnlineHttpResponse,
) : OnlineHttpClient {
    val requests = CopyOnWriteArrayList<String>()

    override suspend fun get(url: String): OnlineHttpResponse {
        requests += url
        return responder(url)
    }
}

internal const val MOVIE_SEARCH_JSON =
    """
    {"metas":[
      {"id":"tt5581256","type":"movie","name":"The Crack: Inception","releaseInfo":"2019"},
      {"id":"tt1375666","imdb_id":"tt1375666","type":"movie","name":"Inception","releaseInfo":"2010","poster":"https://images.metahub.space/poster/small/tt1375666/img"},
      {"id":"tt6793710","type":"movie","name":"Inception","releaseInfo":"2019"},
      {"id":"tt1375666","type":"movie","name":"Inception","releaseInfo":"2010"}
    ]}
    """

internal const val SERIES_SEARCH_JSON =
    """
    {"metas":[{"id":"tt11280740","imdb_id":"tt11280740","type":"series","name":"Severance","releaseInfo":"2022–"}]}
    """

internal const val MOVIE_DETAIL_JSON =
    """
    {"meta":{"id":"tt1375666","imdb_id":"tt1375666","moviedb_id":27205,"name":"Inception","year":"2010","type":"movie","genres":["Action"],"description":"Dreams"}}
    """
