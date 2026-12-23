/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal const val RED_BULL_MAX_PAGE_CHARS = 2 * 1024 * 1024
internal const val RED_BULL_MAX_RECORDS = 256
internal const val RED_BULL_MAX_OBJECT_CHARS = 32 * 1024
internal const val RED_BULL_MAX_OBJECT_DEPTH = 64
internal const val RED_BULL_MAX_CANDIDATE_OBJECTS = 512

private const val RED_BULL_CHANNEL_NAME = "Red Bull TV"
private const val RED_BULL_HLS_PATH_PREFIX = "/main/v1/rbtv/"
private const val MAX_MANIFEST_URLS = 64
private const val MAX_MANIFEST_URL_CHARS = 1024
private const val MAX_TITLE_CHARS = 300
private const val MAX_ALIAS_CHARS = 200
private const val MAX_BADGES = 16
private const val MIN_RECORD_OBJECT_CHARS = 32

private val catalogJson = Json { ignoreUnknownKeys = true }
private val SAFE_STABLE_ID = Regex("""[A-Za-z0-9_-]{1,100}""")
private val CONTENT_ID = Regex("""rrn:content:[a-z0-9-]{1,40}:[A-Za-z0-9-]{1,80}""")
private val MANIFEST_URL_REGEX =
    Regex(""""manifest_url"\s*:\s*"(https://play\.redbull\.com/[^"\s]{1,1024})"""")
private val MANIFEST_PATH_CONTENT_ID =
    Regex("""/http/(rrn:content:[a-z0-9-]{1,40}:[A-Za-z0-9-]{1,80})\.m3u8""")
private const val NEXT_FLIGHT_PREFIX = "self.__next_f.push([1,\""
private const val MAX_FLIGHT_PAYLOADS = 512

internal data class RedBullCatalogPage(
    val records: List<ProviderCatalogRecord>,
    val manifestUrls: Map<String, String>,
    val pageRecognized: Boolean,
)

internal fun isSupportedRedBullCategory(category: VideoBrowseCategory): Boolean =
    category == VideoBrowseCategory.TV_SERIES || category == VideoBrowseCategory.SPORTS

internal fun isSafeRedBullStableId(value: String): Boolean = SAFE_STABLE_ID.matches(value)

internal fun isRedBullContentId(value: String): Boolean = CONTENT_ID.matches(value)

internal fun normalizeExpectedRedBullContentId(value: String?): String? = value?.removePrefix("page:")

internal fun redBullManifestContentId(manifestUrl: String): String? = MANIFEST_PATH_CONTENT_ID.find(manifestUrl)?.groupValues?.get(1)

internal fun parseRedBullCatalogPage(html: String): RedBullCatalogPage {
    if (html.isBlank() || html.length > RED_BULL_MAX_PAGE_CHARS) {
        return RedBullCatalogPage(emptyList(), emptyMap(), pageRecognized = false)
    }
    val normalized = normalizeRedBullPage(html)
    if (normalized.length > RED_BULL_MAX_PAGE_CHARS) {
        return RedBullCatalogPage(emptyList(), emptyMap(), pageRecognized = false)
    }
    if (!normalized.contains("\"uri_slug\"")) {
        return RedBullCatalogPage(emptyList(), emptyMap(), pageRecognized = false)
    }
    val manifests = parseRedBullManifests(normalized)
    val records = parseRedBullRecords(normalized, manifests)
    return RedBullCatalogPage(
        records = records,
        manifestUrls = manifests,
        pageRecognized = true,
    )
}

private fun normalizeRedBullPage(html: String): String {
    val payloads = ArrayList<String>()
    var searchFrom = 0
    while (payloads.size < MAX_FLIGHT_PAYLOADS) {
        val start = html.indexOf(NEXT_FLIGHT_PREFIX, searchFrom)
        if (start < 0) break
        val contentStart = start + NEXT_FLIGHT_PREFIX.length
        var index = contentStart
        var closed = false
        while (index < html.length) {
            val character = html[index]
            if (character == '\\' && index + 1 < html.length) {
                index += 2
                continue
            }
            if (character == '"') {
                closed = true
                break
            }
            index++
        }
        if (!closed) break
        payloads += unescapeRedBullFlightString(html.substring(contentStart, index))
        searchFrom = index + 1
    }
    if (payloads.isNotEmpty()) return payloads.joinToString("\n")
    return html
        .replace("\\\"", "\"")
        .replace("\\\\", "\\")
        .replace("\\/", "/")
}

private fun unescapeRedBullFlightString(raw: String): String {
    if (raw.indexOf('\\') < 0) return raw
    return buildString(raw.length) {
        var index = 0
        while (index < raw.length) {
            val character = raw[index]
            if (character != '\\' || index + 1 >= raw.length) {
                append(character)
                index++
                continue
            }
            val next = raw[index + 1]
            when (next) {
                'n' -> {
                    append('\n')
                }

                'r' -> {
                    append('\r')
                }

                't' -> {
                    append('\t')
                }

                'u' -> {
                    val hex = if (index + 6 <= raw.length) raw.substring(index + 2, index + 6) else ""
                    val codePoint = hex.toIntOrNull(16)
                    if (codePoint != null && codePoint !in 0xD800..0xDFFF) {
                        append(codePoint.toChar())
                        index += 6
                        continue
                    }
                    append(next)
                }

                else -> {
                    append(next)
                }
            }
            index += 2
        }
    }
}

private fun parseRedBullManifests(normalized: String): Map<String, String> {
    val manifests = LinkedHashMap<String, String>()
    for (match in MANIFEST_URL_REGEX.findAll(normalized)) {
        if (manifests.size >= MAX_MANIFEST_URLS) break
        val approved = approvedRedBullManifestUrl(match.groupValues[1]) ?: continue
        val contentId = redBullManifestContentId(approved) ?: continue
        if (!CONTENT_ID.matches(contentId)) continue
        manifests.putIfAbsent(contentId, approved)
    }
    return manifests
}

private fun approvedRedBullManifestUrl(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.length > MAX_MANIFEST_URL_CHARS) return null
    val url = trimmed.toHttpUrlOrNull() ?: return null
    if (!isApprovedRecipePlaybackUrl(AnantPlayRecipeCatalog.RECIPE_RED_BULL, trimmed)) return null
    val path = url.encodedPath
    if (!path.startsWith(RED_BULL_HLS_PATH_PREFIX) || !path.contains("/http/") || !path.endsWith(".m3u8")) {
        return null
    }
    return url.toString()
}

private fun parseRedBullRecords(
    normalized: String,
    manifests: Map<String, String>,
): List<ProviderCatalogRecord> {
    val bySlug = LinkedHashMap<String, ProviderCatalogRecord>()
    val conflictedSlugs = HashSet<String>()
    val starts = IntArray(RED_BULL_MAX_OBJECT_DEPTH + 1)
    var depth = 0
    var inString = false
    var escaped = false
    var candidateCount = 0
    var overflowed = false
    var index = 0
    while (index < normalized.length) {
        val character = normalized[index]
        if (inString) {
            when {
                escaped -> escaped = false
                character == '\\' -> escaped = true
                character == '"' -> inString = false
            }
        } else {
            when (character) {
                '"' -> {
                    inString = true
                }

                '{' -> {
                    if (depth >= RED_BULL_MAX_OBJECT_DEPTH) {
                        overflowed = true
                        break
                    }
                    starts[depth++] = index
                }

                '}' -> {
                    if (depth > 0) {
                        val start = starts[--depth]
                        val objectLength = index - start + 1
                        if (objectLength in MIN_RECORD_OBJECT_CHARS..RED_BULL_MAX_OBJECT_CHARS) {
                            val raw = normalized.substring(start, index + 1)
                            if (raw.contains("\"uri_slug\"") && raw.contains("\"title\"") && raw.contains("\"id\"")) {
                                if (candidateCount >= RED_BULL_MAX_CANDIDATE_OBJECTS) break
                                candidateCount++
                                val record = parseRedBullRecordObject(raw, manifests)
                                if (record != null) {
                                    addRedBullRecord(bySlug, conflictedSlugs, record)
                                }
                            }
                        }
                    }
                }
            }
        }
        index++
    }
    if (overflowed) return emptyList()
    return bySlug.values.toList()
}

private fun addRedBullRecord(
    bySlug: MutableMap<String, ProviderCatalogRecord>,
    conflictedSlugs: MutableSet<String>,
    record: ProviderCatalogRecord,
) {
    if (record.stableId in conflictedSlugs) return
    val existing = bySlug[record.stableId]
    when {
        existing == null -> {
            if (bySlug.size < RED_BULL_MAX_RECORDS) bySlug[record.stableId] = record
        }

        existing.providerContentId != record.providerContentId -> {
            conflictedSlugs += record.stableId
            bySlug.remove(record.stableId)
        }
    }
}

private fun parseRedBullRecordObject(
    raw: String,
    manifests: Map<String, String>,
): ProviderCatalogRecord? {
    val obj = runCatching { catalogJson.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
    val rawId = obj.redBullStringField("id") ?: return null
    val contentId = rawId.removePrefix("page:")
    if (!CONTENT_ID.matches(contentId)) return null
    val stableId = obj.redBullStringField("uri_slug") ?: return null
    if (!SAFE_STABLE_ID.matches(stableId)) return null
    val title =
        obj
            .redBullStringField("title")
            ?.trim()
            ?.takeIf { it.isNotEmpty() && it.length <= MAX_TITLE_CHARS }
            ?: return null
    val kind =
        when (obj.redBullStringField("content_type")?.lowercase()) {
            "clip" -> ProviderMediaKind.CLIP
            "episode" -> ProviderMediaKind.EPISODE
            "film" -> ProviderMediaKind.FILM
            "live_program" -> ProviderMediaKind.LIVE_PROGRAM
            else -> return null
        }
    val providerPlayable = obj.booleanField("playable")
    val badges = obj.badgeTypes()
    val (availability, format) =
        classifyRedBullRecord(
            kind = kind,
            providerPlayable = providerPlayable,
            badges = badges,
            hasManifest = manifests.containsKey(contentId),
        )
    val showTitle =
        obj
            .redBullStringField("show_name")
            ?.trim()
            ?.takeIf { it.isNotEmpty() && it.length <= MAX_ALIAS_CHARS }
    val subheading =
        obj
            .redBullStringField("subheading")
            ?.trim()
            ?.takeIf { it.isNotEmpty() && it.length <= MAX_ALIAS_CHARS && it != title }
    val durationMs = obj.longField("duration") ?: 0L
    val durationSeconds =
        if (durationMs > 0) {
            (durationMs / 1000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        } else {
            0
        }
    return ProviderCatalogRecord(
        recipeId = AnantPlayRecipeCatalog.RECIPE_RED_BULL,
        stableId = stableId,
        providerContentId = contentId,
        kind = kind,
        title = title,
        channelName = RED_BULL_CHANNEL_NAME,
        durationSeconds = durationSeconds,
        availability = availability,
        format = format,
        showTitle = showTitle,
        seasonNumber = if (kind == ProviderMediaKind.EPISODE) obj.intField("season_number") else null,
        episodeNumber = if (kind == ProviderMediaKind.EPISODE) obj.intField("episode_number") else null,
        aliases = listOfNotNull(subheading),
    )
}

private fun classifyRedBullRecord(
    kind: ProviderMediaKind,
    providerPlayable: Boolean?,
    badges: Set<String>,
    hasManifest: Boolean,
): Pair<VideoEntryAvailability, VideoEntryFormat> {
    if ("upcoming" in badges || "time_tba" in badges) {
        return VideoEntryAvailability.UPCOMING to VideoEntryFormat.METADATA_ONLY
    }
    if (providerPlayable == false) {
        return VideoEntryAvailability.UNAVAILABLE to VideoEntryFormat.METADATA_ONLY
    }
    if (!hasManifest) {
        return VideoEntryAvailability.UNAVAILABLE to VideoEntryFormat.METADATA_ONLY
    }
    val providerAllowsPlayback =
        providerPlayable == true || (kind == ProviderMediaKind.FILM && providerPlayable == null)
    if (!providerAllowsPlayback) {
        return VideoEntryAvailability.UNAVAILABLE to VideoEntryFormat.METADATA_ONLY
    }
    return when {
        kind == ProviderMediaKind.LIVE_PROGRAM && "replay_available" in badges -> {
            VideoEntryAvailability.PLAYABLE to VideoEntryFormat.ORIGINAL_REPLAY
        }

        kind == ProviderMediaKind.LIVE_PROGRAM && "on_now" in badges -> {
            VideoEntryAvailability.LIVE to VideoEntryFormat.ORIGINAL_LIVE
        }

        else -> {
            VideoEntryAvailability.PLAYABLE to VideoEntryFormat.ORIGINAL_VOD
        }
    }
}

private fun JsonObject.redBullStringField(key: String): String? {
    val primitive = this[key] as? JsonPrimitive ?: return null
    if (!primitive.isString) return null
    return primitive.contentOrNull
}

private fun JsonObject.booleanField(key: String): Boolean? {
    val primitive = this[key] as? JsonPrimitive ?: return null
    if (primitive.isString) return null
    return when (primitive.contentOrNull) {
        "true" -> true
        "false" -> false
        else -> null
    }
}

private fun JsonObject.intField(key: String): Int? {
    val primitive = this[key] as? JsonPrimitive ?: return null
    if (primitive.isString) return null
    return primitive.contentOrNull?.toIntOrNull()?.takeIf { it in 0..10_000 }
}

private fun JsonObject.longField(key: String): Long? {
    val primitive = this[key] as? JsonPrimitive ?: return null
    if (primitive.isString) return null
    return primitive.contentOrNull?.toLongOrNull()
}

private fun JsonObject.badgeTypes(): Set<String> {
    val array = this["badges"] as? JsonArray ?: return emptySet()
    val types = LinkedHashSet<String>()
    for (element in array) {
        if (types.size >= MAX_BADGES) break
        val badge = element as? JsonObject ?: continue
        val type = badge.redBullStringField("type")?.lowercase() ?: continue
        if (type.length in 1..40) types += type
    }
    return types
}
