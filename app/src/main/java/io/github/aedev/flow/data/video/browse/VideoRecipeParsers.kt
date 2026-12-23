/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

private const val MAX_OBJECT_SEGMENT_CHARS = 4_096

internal fun versusMediaHlsUrl(
    html: String,
    title: String,
): String? {
    val marker = Regex("""name\s*:\s*"${Regex.escape(title)}"""")
    val match = marker.find(html) ?: return null
    val later = html.substring(match.range.last + 1)
    val boundary = later.indexOf("},{id:")
    val end = if (boundary >= 0) minOf(boundary, MAX_OBJECT_SEGMENT_CHARS) else minOf(later.length, MAX_OBJECT_SEGMENT_CHARS)
    val segment = later.substring(0, end)
    val raw = Regex("""hls_link\s*:\s*"([^"]+)"""").find(segment)?.groupValues?.get(1) ?: return null
    return raw.replace("\\/", "/")
}

internal fun redBullManifestUrl(
    html: String,
    slug: String,
): String? {
    val normalized =
        html
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
            .replace("\\/", "/")
    val slugMarker = "\"uri_slug\":\"$slug\""
    val slugIndex = normalized.indexOf(slugMarker)
    if (slugIndex < 0) return null
    val windowStart = maxOf(0, slugIndex - 2_500)
    val preceding = normalized.substring(windowStart, slugIndex)
    val idMatch =
        Regex(""""id":"((?:page:)?rrn:content:[^"]+)"""")
            .findAll(preceding)
            .lastOrNull()
            ?: return null
    val contentId = idMatch.groupValues[1].removePrefix("page:")
    val manifestSuffix = "/http/$contentId.m3u8"
    return Regex(""""manifest_url":"(https://play\.redbull\.com/[^"]+)"""")
        .findAll(normalized)
        .map { it.groupValues[1] }
        .firstOrNull { it.contains(manifestSuffix) }
}

internal fun retroStrangeHlsUrl(html: String): String? =
    Regex("""https://live\.retrostrange\.com/hls/stream\.m3u8""")
        .find(html.replace("\\/", "/"))
        ?.value

internal fun ultimediaIframeUrl(html: String): String? {
    val raw =
        Regex("""<iframe[^>]+src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(html)
            ?.groupValues
            ?.get(1)
            ?.trim()
            ?: return null
    return when {
        raw.startsWith("//") -> "https:$raw"
        raw.startsWith("/") -> "https://www.ultimedia.com$raw"
        else -> raw
    }
}

internal fun ultimediaHlsAutoUrl(iframeHtml: String): String? {
    val normalized =
        iframeHtml
            .replace("\\\"", "\"")
            .replace("\\/", "/")
            .replace("\\u0026", "&")
    return Regex("""["']?hls_auto["']?\s*:\s*["']([^"']+)["']""")
        .find(normalized)
        ?.groupValues
        ?.get(1)
        ?.replace("\\/", "/")
}
