/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

private const val FRAMATUBE_API_HOST = "framatube.org"
private const val FRAMATUBE_MEDIA_HOST = "media.tube.tchncs.de"

internal fun framatubeRequestPolicy(): NativeProviderRequestPolicy =
    NativeProviderRequestPolicy(
        provider = NativeVideoProvider.FRAMATUBE,
        pageHosts = setOf(FRAMATUBE_API_HOST),
        exactPagePaths = mapOf(FRAMATUBE_API_HOST to setOf("/api/v1/search/videos")),
        pagePathPrefixes = mapOf(FRAMATUBE_API_HOST to setOf("/api/v1/")),
        pagePathPatterns =
            mapOf(
                FRAMATUBE_API_HOST to
                    "/api/v1/(?:search/videos|videos/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-" +
                    "[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})",
            ),
        playbackRules =
            listOf(
                NativePlaybackUrlRule(
                    host = NativePlaybackHost.Exact(FRAMATUBE_MEDIA_HOST),
                    pathPrefixes = setOf("/streaming-playlists/hls/", "/videos/"),
                    pathSuffixes = setOf(".m3u8", ".ts", ".mp4", ".m4s"),
                    allowQuery = false,
                ),
            ),
        pageQueryRules = mapOf(FRAMATUBE_API_HOST to emptyMap()),
        pageSearchQueryRules =
            mapOf(
                FRAMATUBE_API_HOST to
                    NativePageSearchQueryRule(
                        fixedParameters =
                            mapOf(
                                "search" to "peertube",
                                "count" to "25",
                                "sort" to "-publishedAt",
                            ),
                        queryParameter = null,
                        pageParameter = null,
                    ),
            ),
    )
