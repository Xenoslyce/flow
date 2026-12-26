/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

/**
 * Fixtures mirror the public page and route shapes observed on 2026-12-19 (search result
 * titles, channel names, durations, watch metadata, grant fields, HLS master/media playlist
 * structure, fMP4 segment box headers) with fixture values for every token, id and hash, so
 * the gates are exercised against realistic publisher and route phrasing, not invented
 * shapes.
 */
internal fun searchVideoRenderer(
    videoId: String,
    title: String,
    channel: String,
    length: String?,
): String =
    """
    {"videoRenderer":{"videoId":"$videoId",
      "title":{"runs":[{"text":"${
        title.replace("\\", "\\\\").replace("\"", "\\\"")
    }"}]},
      "ownerText":{"runs":[{"text":"${
        channel.replace("\\", "\\\\").replace("\"", "\\\"")
    }","navigationEndpoint":{"browseEndpoint":{"browseId":"UCfixture"}}}]},
      ${if (length != null) """"lengthText":{"simpleText":"$length"},""" else """"lengthText":null,"""}
      "publishedTimeText":{"simpleText":"3 years ago"},
      "viewCountText":{"simpleText":"1M views"}}}
    """.trimIndent()

internal fun searchPage(vararg renderers: String): String {
    val joined = renderers.joinToString(",") { renderer -> """{"itemSectionRenderer":{"contents":[$renderer]}}""" }
    return """<html><head><title>results</title></head><body>
        <script>var ytInitialData = {"contents":{"twoColumnSearchResultsRenderer":{
        "primaryContents":{"sectionListRenderer":{"contents":[$joined]}}}}};</script>
        </body></html>"""
}

internal fun watchPage(playerResponse: String): String =
    """<html><head></head><body><script>var ytInitialPlayerResponse = $playerResponse;</script></body></html>"""

internal fun watchPlayerResponse(
    videoId: String,
    title: String,
    author: String,
    channelId: String,
    lengthSeconds: Int,
    playability: String = "OK",
    isLiveContent: Boolean = false,
    isUnlisted: Boolean = false,
    ownerChannelName: String = author,
    uploadDate: String = "2022-11-01",
    availableCountries: List<String> = listOf("US", "GB", "CA"),
): String =
    """
    {"responseContext":{},"playabilityStatus":{"status":"$playability"},
     "videoDetails":{"videoId":"$videoId","title":"$title","author":"$author",
       "channelId":"$channelId","lengthSeconds":"$lengthSeconds","isLiveContent":"$isLiveContent"},
     "microformat":{"playerMicroformatRenderer":{
       "ownerChannelName":"$ownerChannelName","uploadDate":"${uploadDate}T04:45:10-07:00",
       "isUnlisted":"$isUnlisted",
       "availableCountries":[${availableCountries.joinToString(",") { """"$it"""" }}]}}}
    """.trimIndent()

/** A series title with catalog episode names, the shape the resolver and adapter consume. */
internal fun catalogSeries(
    imdbId: String,
    title: String,
    tmdbId: Int,
    vararg episodes: Pair<Int, String>,
): OnlineTitle =
    OnlineTitle(
        imdbId = imdbId,
        kind = OnlineMediaKind.SERIES,
        title = title,
        tmdbId = tmdbId,
        episodes =
            episodes.mapIndexed { index, (episode, name) ->
                OnlineEpisode(season = 1, episode = episode, title = name, released = "2026-01-0${index % 9 + 1}")
            },
    )

internal const val DISNEY_JR_CHANNEL_ID = "UCNcdbMyA59zE-Vk668bKWOg"
internal const val ALF_CHANNEL_ID = "UC8yb7b0EzaZnQMJq3xb5Fqg"
internal const val ADULT_SWIM_CHANNEL_ID = "UCgPClNr5VSYC3syrDUIlzLw"
internal const val CARTOON_NETWORK_CHANNEL_ID = "UCMsgXPD3wzzt8RxHJmXH7hQ"
