/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** One video row of a public search results page, in the shape the resolver needs. */
internal data class OfficialSearchVideo(
    val videoId: String,
    val title: String,
    val channelName: String,
    val durationSeconds: Int?,
)

/** The public oEmbed attribution of one video: its own title and channel. */
internal data class OfficialOEmbed(
    val title: String,
    val authorName: String,
    val authorUrl: String,
)

/** The playability metadata of one public watch page. */
internal data class OfficialWatchDetails(
    val playabilityStatus: String?,
    val title: String?,
    val author: String?,
    val channelId: String?,
    val lengthSeconds: Int?,
    val isLiveContent: Boolean,
    val isUnlisted: Boolean?,
    val ownerChannelName: String?,
    val uploadDate: String?,
    val availableCountries: List<String>,
) {
    val usAvailable: Boolean? get() = if (availableCountries.isEmpty()) null else "US" in availableCountries
}

/**
 * Parsers for the public pages of the official upload platform. Only keyless public pages are
 * read: the search results page, the oEmbed endpoint and the watch page metadata. No stream
 * manifest, player request or credential is ever fetched here; playback of a verified video is
 * handed to the app's existing native player path by its watch URL.
 */
internal object YouTubePublicPages {
    private const val SEARCH_URL = "https://www.youtube.com/results"
    private const val WATCH_URL = "https://www.youtube.com/watch"
    private const val OEMBED_URL = "https://www.youtube.com/oembed"
    private const val VIDEO_TYPE_FILTER = "EgIQAQ%253D%253D"

    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

    fun searchUrl(query: String): String = "$SEARCH_URL?search_query=${encode(query)}&sp=$VIDEO_TYPE_FILTER"

    fun watchUrl(videoId: String): String = "$WATCH_URL?v=${encode(videoId)}"

    fun oembedUrl(videoId: String): String = "$OEMBED_URL?url=${encode(watchUrl(videoId))}&format=json"

    /**
     * Extracts the JSON object assigned to a page variable such as ytInitialData. The scan is
     * string-aware so braces inside quoted values never end the object early, and a truncated
     * assignment yields null instead of a half-parsed tree.
     */
    fun extractAssignedJson(
        html: String,
        variableName: String,
    ): String? {
        val needle = variableName
        var searchFrom = 0
        while (true) {
            val nameIndex = html.indexOf(needle, searchFrom)
            if (nameIndex < 0) return null
            var cursor = nameIndex + needle.length
            while (cursor < html.length && html[cursor].isWhitespace()) cursor++
            if (cursor >= html.length || html[cursor] != '=') {
                searchFrom = nameIndex + needle.length
                continue
            }
            cursor++
            while (cursor < html.length && html[cursor].isWhitespace()) cursor++
            if (cursor >= html.length || html[cursor] != '{') {
                searchFrom = nameIndex + needle.length
                continue
            }
            return braceMatchedObject(html, cursor) ?: return null
        }
    }

    private fun braceMatchedObject(
        html: String,
        start: Int,
    ): String? {
        var depth = 0
        var inString = false
        var escaped = false
        for (index in start until html.length) {
            val char = html[index]
            if (inString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
                continue
            }
            when (char) {
                '"' -> {
                    inString = true
                }

                '{' -> {
                    depth++
                }

                '}' -> {
                    depth--
                    if (depth == 0) return html.substring(start, index + 1)
                }
            }
        }
        return null
    }

    /** Videos of a parsed ytInitialData search tree, in result order. */
    fun parseSearchVideos(ytInitialDataJson: String): List<OfficialSearchVideo> {
        val root = parseTree(ytInitialDataJson) ?: return emptyList()
        val videos = ArrayList<OfficialSearchVideo>()
        collectVideoRenderers(root, videos)
        return videos
    }

    private fun collectVideoRenderers(
        element: JsonElement,
        out: MutableList<OfficialSearchVideo>,
    ) {
        when (element) {
            is JsonObject -> {
                val renderer = element["videoRenderer"]
                if (renderer is JsonObject) {
                    parseVideoRenderer(renderer)?.let(out::add)
                }
                for (value in element.values) {
                    collectVideoRenderers(value, out)
                }
            }

            is JsonArray -> {
                for (value in element) {
                    collectVideoRenderers(value, out)
                }
            }

            else -> {}
        }
    }

    private fun parseVideoRenderer(renderer: JsonObject): OfficialSearchVideo? {
        val videoId = renderer.stringOrNull("videoId") ?: return null
        val title = renderer["title"].runsText()
        if (title.isEmpty()) return null
        val channel = renderer["ownerText"].runsText()
        val lengthText = renderer["lengthText"] as? JsonObject
        val duration =
            (lengthText?.stringOrNull("simpleText") ?: lengthText?.runsText())
                ?.let(OfficialEpisodeMarkers::parseDurationSeconds)
        return OfficialSearchVideo(
            videoId = videoId,
            title = title,
            channelName = channel,
            durationSeconds = duration,
        )
    }

    fun parseOEmbed(body: String): OfficialOEmbed? {
        val root = parseTree(body) as? JsonObject ?: return null
        val title = root.stringOrNull("title") ?: return null
        val author = root.stringOrNull("author_name") ?: return null
        return OfficialOEmbed(
            title = title,
            authorName = author,
            authorUrl = root.stringOrNull("author_url").orEmpty(),
        )
    }

    fun parseWatchDetails(ytPlayerResponseJson: String): OfficialWatchDetails? {
        val root = parseTree(ytPlayerResponseJson) as? JsonObject ?: return null
        val playability = root["playabilityStatus"] as? JsonObject
        val videoDetails = root["videoDetails"] as? JsonObject
        val microformat = root["microformat"] as? JsonObject
        val renderer = microformat?.get("playerMicroformatRenderer") as? JsonObject
        val countries =
            (renderer?.get("availableCountries") as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                .orEmpty()
        return OfficialWatchDetails(
            playabilityStatus = playability?.stringOrNull("status"),
            title = videoDetails?.stringOrNull("title"),
            author = videoDetails?.stringOrNull("author"),
            channelId = videoDetails?.stringOrNull("channelId"),
            lengthSeconds = videoDetails?.stringOrNull("lengthSeconds")?.toIntOrNull(),
            isLiveContent = videoDetails?.stringOrNull("isLiveContent") == "true",
            isUnlisted = renderer?.stringOrNull("isUnlisted")?.let { it == "true" },
            ownerChannelName = renderer?.stringOrNull("ownerChannelName"),
            uploadDate = renderer?.stringOrNull("uploadDate")?.take(DATE_PREFIX_LENGTH),
            availableCountries = countries,
        )
    }

    private fun parseTree(text: String): JsonElement? = runCatching { json.parseToJsonElement(text) }.getOrNull()

    private fun JsonElement?.runsText(): String {
        val runs = (this as? JsonObject)?.get("runs") as? JsonArray ?: return ""
        val builder = StringBuilder()
        for (run in runs) {
            builder.append((run as? JsonObject)?.stringOrNull("text").orEmpty())
        }
        return builder.toString()
    }

    private fun JsonObject.stringOrNull(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }

    private fun encode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private const val DATE_PREFIX_LENGTH = 10
}
