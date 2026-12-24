/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.Instant

internal class TokyVideoNativeAdapter : NativeVideoProviderAdapter {
    override val provider: NativeVideoProvider = NativeVideoProvider.TOKYVIDEO
    private val policy = NativeProviderPolicies.forProvider(provider)

    override suspend fun loadCatalog(
        fetcher: RecipePageFetcher,
        now: Instant,
    ): NativeCatalogResult =
        catalogCall {
            val html = fetcher.fetchSuspending(provider.recipeId, INDEX_URL)
            NativeCatalogResult.Loaded(parseTokyVideoCatalogPage(html))
        }

    override suspend fun resolvePlayback(
        fetcher: RecipePageFetcher,
        input: VideoRecipeInput,
        now: Instant,
    ): NativePlaybackResolution =
        playbackCall {
            val title = input as? VideoRecipeInput.Title ?: return@playbackCall unsupported()
            if (title.category != VideoBrowseCategory.MOVIES) return@playbackCall unsupported()
            if (!SLUG.matches(title.titleId)) {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            }
            val pageUrl =
                policy.allowedPageUrl("https://www.tokyvideo.com/video/${title.titleId}")
                    ?: return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            val videoHtml = fetcher.fetchSuspending(provider.recipeId, pageUrl)
            if (parseTokyVideoVideoTitle(videoHtml).isBlank()) return@playbackCall invalid()
            val embedRaw = extractTokyVideoEmbedUrl(videoHtml) ?: return@playbackCall invalid()
            val embedUrl = policy.allowedPageUrl(embedRaw) ?: return@playbackCall invalid()
            val embedHtml = fetcher.fetchSuspending(provider.recipeId, embedUrl)
            val sourceUrl = extractTokyVideoSourceUrl(embedHtml, policy) ?: return@playbackCall invalid()
            NativePlaybackResolution.Ready(
                provider = provider,
                input = title,
                mediaUrl = sourceUrl,
                format = NativeVideoFormat.PROGRESSIVE_MP4,
                isLive = false,
                ephemeralUrl = true,
            )
        }

    private fun unsupported() = NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT)

    private fun invalid() = NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE)

    private companion object {
        const val INDEX_URL = "https://www.tokyvideo.com/"
        const val CHANNEL_NAME = "TokyVideo"
        val SLUG = Regex("""[a-z0-9][a-z0-9-]{1,160}""")
    }
}

internal fun parseTokyVideoCatalogPage(html: String): NativeCatalogPage {
    val provider = NativeVideoProvider.TOKYVIDEO
    if (html.isBlank() || html.length > MAX_NATIVE_PAGE_CHARS) {
        return NativeCatalogPage(provider, emptyList(), NativeVideoFormat.PROGRESSIVE_MP4)
    }
    val matches = TokyVideoPatterns.CARD.findAll(html).toList()
    val records = LinkedHashMap<String, ProviderCatalogRecord>()
    matches.forEachIndexed { index, match ->
        val end = if (index + 1 < matches.size) matches[index + 1].range.first else html.length
        val block = html.substring(match.range.first, end)
        val href =
            TokyVideoPatterns.VIDEO_HREF
                .find(block)
                ?.groupValues
                ?.get(1) ?: return@forEachIndexed
        val parsed = resolveHttpsUrl(href, "www.tokyvideo.com")?.toHttpUrlOrNull() ?: return@forEachIndexed
        if (parsed.host != "www.tokyvideo.com") return@forEachIndexed
        val slug =
            TokyVideoPatterns.VIDEO_PATH
                .find(parsed.encodedPath)
                ?.groupValues
                ?.get(1)
                ?: return@forEachIndexed
        if (slug == "view-later" || slug in records) return@forEachIndexed
        val title =
            cleanText(
                TokyVideoPatterns.INFO_TITLE
                    .find(block)
                    ?.groupValues
                    ?.get(1)
                    ?: TokyVideoPatterns.H3_TITLE
                        .find(block)
                        ?.groupValues
                        ?.get(1)
                    ?: TokyVideoPatterns.ALT
                        .find(block)
                        ?.groupValues
                        ?.get(1)
                        .orEmpty(),
            )
        if (title.isBlank()) return@forEachIndexed
        val durationText =
            TokyVideoPatterns.DURATION
                .find(block)
                ?.groupValues
                ?.drop(1)
                ?.firstOrNull { it.isNotBlank() }
                .orEmpty()
        val duration = parseCoarseDurationSeconds(durationText)?.takeIf { it > 0 } ?: 0
        records[slug] =
            ProviderCatalogRecord(
                recipeId = provider.recipeId,
                stableId = slug,
                providerContentId = slug,
                kind = ProviderMediaKind.FILM,
                title = title,
                channelName = TokyVideoPatterns.CHANNEL_NAME,
                durationSeconds = duration,
                availability = VideoEntryAvailability.PLAYABLE,
                format = VideoEntryFormat.ORIGINAL_VOD,
            )
    }
    return NativeCatalogPage(
        provider = provider,
        records = records.values.toList(),
        mediaFormat = NativeVideoFormat.PROGRESSIVE_MP4,
    )
}

internal fun parseTokyVideoVideoTitle(videoHtml: String): String {
    if (videoHtml.isBlank() || videoHtml.length > MAX_NATIVE_PAGE_CHARS) return ""
    return cleanText(
        TokyVideoPatterns.H1
            .find(videoHtml)
            ?.groupValues
            ?.get(1)
            .orEmpty(),
    )
}

internal fun extractTokyVideoEmbedUrl(videoHtml: String): String? {
    if (videoHtml.isBlank() || videoHtml.length > MAX_NATIVE_PAGE_CHARS) return null
    val raw =
        TokyVideoPatterns.EMBED_SRC
            .find(videoHtml)
            ?.groupValues
            ?.get(1) ?: return null
    val resolved = resolveHttpsUrl(raw, "www.tokyvideo.com") ?: return null
    val parsed = resolved.toHttpUrlOrNull() ?: return null
    if (parsed.host != "www.tokyvideo.com") return null
    if (!TokyVideoPatterns.EMBED_PATH.matches(parsed.encodedPath)) return null
    return resolved
}

internal fun extractTokyVideoSourceUrl(
    embedHtml: String,
    policy: NativeProviderRequestPolicy,
): String? {
    if (embedHtml.isBlank() || embedHtml.length > MAX_NATIVE_PAGE_CHARS) return null
    TokyVideoPatterns.SOURCE.findAll(embedHtml).forEach { match ->
        val tag = match.groupValues[1]
        if (!tag.contains("video/mp4", ignoreCase = true)) return@forEach
        val rawSrc =
            TokyVideoPatterns.ATTR_SRC
                .find(tag)
                ?.groupValues
                ?.get(1)
                ?.trim() ?: return@forEach
        val resolved = resolveHttpsUrl(rawSrc, "www.tokyvideo.com") ?: return@forEach
        val allowed = policy.allowedPlaybackUrl(resolved) ?: return@forEach
        val parsed = allowed.toHttpUrlOrNull() ?: return@forEach
        if (!parsed.encodedPath.endsWith(".mp4")) return@forEach
        return allowed
    }
    return null
}

private object TokyVideoPatterns {
    const val CHANNEL_NAME = "TokyVideo"
    val CARD = Regex("""<div\b[^>]*class\s*=\s*["']thumb-video(?:\s+thumb-film)?\s*["'][^>]*>""", RegexOption.IGNORE_CASE)
    val VIDEO_HREF = Regex("""\bhref\s*=\s*["']((?:https://www\.tokyvideo\.com)?/video/[a-z0-9-]+)["']""", RegexOption.IGNORE_CASE)
    val VIDEO_PATH = Regex("""^/video/([a-z0-9][a-z0-9-]{1,160})/?$""")
    val INFO_TITLE =
        Regex(
            """<p\b[^>]*class\s*=\s*["'][^"']*info__title[^"']*["'][^>]*>(.*?)</p>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    val H3_TITLE = Regex("""<h3\b[^>]*>.*?<a\b[^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    val ALT = Regex("""\balt\s*=\s*$QUOTED_ATTRIBUTE_VALUE""", RegexOption.IGNORE_CASE)
    val DURATION =
        Regex(
            """<p\b[^>]*class\s*=\s*["'][^"']*info__data[^"']*["'][^>]*>(.*?)</p>|<span\b[^>]*class\s*=\s*["'][^"']*duracion[^"']*["'][^>]*>(.*?)</span>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    val H1 = Regex("""<h1\b[^>]*>(.*?)</h1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    val EMBED_SRC = Regex("""<iframe\b[^>]*\bsrc\s*=\s*["']([^"']+)["']""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    val EMBED_PATH = Regex("""/embed/[0-9]{1,12}/?""")
    val SOURCE = Regex("""<source\b([^>]*)>""", RegexOption.IGNORE_CASE)
    val ATTR_SRC = Regex("""\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
}
