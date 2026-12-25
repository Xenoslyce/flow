/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import java.util.concurrent.CopyOnWriteArrayList

/** Recording route transport so adapter behavior is tested without any network access. */
internal class RecordingRouteFetcher(
    private val responder: suspend (EpisodeRouteRequest) -> EpisodeRouteResponse,
) : EpisodeRouteFetcher {
    val requests = CopyOnWriteArrayList<EpisodeRouteRequest>()

    override suspend fun fetch(request: EpisodeRouteRequest): EpisodeRouteResponse {
        requests += request
        return responder(request)
    }
}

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

/** One episode grant in the route's observed shape, with fixture stream tokens. */
internal fun routeGrantJson(
    title: String,
    durationMs: Int,
    season: Int = 1,
    episode: Int = 1,
    directPlayable: Boolean = true,
    streamToken: String = "fixture-token",
): String =
    """
    {"id":"fixture-grant-id","title":"$title","type":"Episode",
     "direct_playable":$directPlayable,"duration_ms":$durationMs,
     "container":"mov","quality":{"resolution":"1280x720","video_codec":"h264"},
     "stream":{"original":null,"remux":null,
       "hls":"https://media.punkflix.net/s/fixture-$streamToken/index.m3u8?t=1700000000&s=fixture-signature"},
     "remux_playable":true,"expires_in_sec":14400,
     "audio":[{"codec":"aac","channels":2,"default":true}],"subtitles":[],
     "series":"fixture-series","season":$season,"episode":$episode}
    """.trimIndent()

/** One HLS master in the route's observed shape: an audio group plus a single 720p variant. */
internal fun routeMasterPlaylist(streamToken: String = "fixture-token"): String =
    """
    #EXTM3U
    #EXT-X-VERSION:7
    #EXT-X-INDEPENDENT-SEGMENTS
    #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="Original",DEFAULT=YES,CHANNELS="2",URI="audio-$streamToken.m3u8?t=1700000000"
    #EXT-X-STREAM-INF:BANDWIDTH=1291701,RESOLUTION=1280x720,CODECS="avc1.64001f,mp4a.40.2",AUDIO="audio"
    variant-$streamToken.m3u8?t=1700000000
    """.trimIndent()

/** One completed VOD media playlist: an fMP4 init map plus [segments] equal segments. */
internal fun routeChildPlaylist(
    segments: Int,
    segmentSeconds: Double,
    initToken: String = "fixture-init",
): String {
    val builder = StringBuilder()
    builder.append("#EXTM3U\n")
    builder.append("#EXT-X-VERSION:7\n")
    builder.append("#EXT-X-TARGETDURATION:10\n")
    builder.append("#EXT-X-MAP:URI=\"$initToken/init.jpg?k=fixture-key\"\n")
    repeat(segments) { index ->
        builder.append("#EXTINF:$segmentSeconds,\n")
        builder.append("$initToken/seg_${"%04d".format(index + 1)}.jpg?k=fixture-key\n")
    }
    builder.append("#EXT-X-ENDLIST\n")
    return builder.toString()
}

/** The first bytes of a real fMP4 media segment: a valid `styp` box header. */
internal val SEGMENT_PROBE_BYTES =
    byteArrayOf(
        0x00,
        0x00,
        0x00,
        0x18,
        's'.code.toByte(),
        't'.code.toByte(),
        'y'.code.toByte(),
        'p'.code.toByte(),
        0x00,
        0x00,
        0x00,
        0x00,
        'm'.code.toByte(),
        'f'.code.toByte(),
        'h'.code.toByte(),
        'd'.code.toByte(),
        0x00,
        0x00,
        0x00,
        0x20,
        'm'.code.toByte(),
        'o'.code.toByte(),
        'o'.code.toByte(),
        'f'.code.toByte(),
    )

internal const val DISNEY_JR_CHANNEL_ID = "UCNcdbMyA59zE-Vk668bKWOg"
internal const val ALF_CHANNEL_ID = "UC8yb7b0EzaZnQMJq3xb5Fqg"
internal const val ADULT_SWIM_CHANNEL_ID = "UCgPClNr5VSYC3syrDUIlzLw"
internal const val CARTOON_NETWORK_CHANNEL_ID = "UCMsgXPD3wzzt8RxHJmXH7hQ"
