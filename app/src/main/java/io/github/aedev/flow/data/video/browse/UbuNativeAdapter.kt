/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.Instant

internal class UbuNativeAdapter : NativeVideoProviderAdapter {
    override val provider: NativeVideoProvider = NativeVideoProvider.UBU
    private val policy = NativeProviderPolicies.forProvider(provider)

    override suspend fun loadCatalog(
        fetcher: RecipePageFetcher,
        now: Instant,
    ): NativeCatalogResult =
        catalogCall {
            val html = fetcher.fetchSuspending(provider.recipeId, INDEX_URL)
            NativeCatalogResult.Loaded(parseUbuCatalogPage(html))
        }

    override suspend fun resolvePlayback(
        fetcher: RecipePageFetcher,
        input: VideoRecipeInput,
        now: Instant,
    ): NativePlaybackResolution =
        playbackCall {
            val title = input as? VideoRecipeInput.Title ?: return@playbackCall unsupported()
            if (title.category != VideoBrowseCategory.MOVIES) return@playbackCall unsupported()
            val slug = title.titleId
            if (!SLUG.matches(slug)) return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            val pageUrl =
                policy.allowedPageUrl("https://ubu.com/film/$slug.html")
                    ?: return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            val html = fetcher.fetchSuspending(provider.recipeId, pageUrl)
            val directSource = parseUbuFilmSource(html)
            val rawSource =
                if (directSource != null) {
                    directSource
                } else {
                    val detailUrl =
                        parseUbuFilmDetailUrl(html, slug, policy)
                            ?: return@playbackCall invalid()
                    val detailHtml = fetcher.fetchSuspending(provider.recipeId, detailUrl)
                    parseUbuFilmSource(detailHtml) ?: return@playbackCall invalid()
                }
            val allowedUrl = policy.allowedPlaybackUrl(rawSource) ?: return@playbackCall invalid()
            val path = allowedUrl.toHttpUrlOrNull()?.encodedPath ?: return@playbackCall invalid()
            if (!MASTER_PATH.matches(path)) return@playbackCall invalid()
            NativePlaybackResolution.Ready(
                provider = provider,
                input = title,
                mediaUrl = allowedUrl,
                format = NativeVideoFormat.HLS_TS,
                isLive = false,
            )
        }

    private fun unsupported() = NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT)

    private fun invalid() = NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE)

    private companion object {
        const val INDEX_URL = "https://ubu.com/film/"
        val SLUG = Regex("""[a-z0-9][a-z0-9_-]{0,80}""")
        val MASTER_PATH = Regex("""/hls/[0-9]{1,12}/master\.m3u8""")
    }
}

internal fun parseUbuCatalogPage(html: String): NativeCatalogPage {
    val provider = NativeVideoProvider.UBU
    if (html.isBlank() || html.length > MAX_NATIVE_PAGE_CHARS) {
        return NativeCatalogPage(provider, emptyList(), NativeVideoFormat.HLS_TS)
    }
    val visible = UbuPatterns.COMMENT.replace(html, "")
    val records = LinkedHashMap<String, ProviderCatalogRecord>()
    UbuPatterns.FILM_LINK.findAll(visible).forEach { match ->
        val slug = match.groupValues[1]
        val title = cleanText(match.groupValues[2])
        if (title.isNotBlank() && slug !in records) {
            records[slug] =
                ProviderCatalogRecord(
                    recipeId = provider.recipeId,
                    stableId = slug,
                    providerContentId = slug,
                    kind = ProviderMediaKind.FILM,
                    title = title,
                    channelName = UbuPatterns.CHANNEL_NAME,
                    durationSeconds = 0,
                    availability = VideoEntryAvailability.PLAYABLE,
                    format = VideoEntryFormat.OFFICIAL_FILM,
                )
        }
    }
    return NativeCatalogPage(
        provider = provider,
        records = records.values.toList(),
        mediaFormat = NativeVideoFormat.HLS_TS,
    )
}

internal fun parseUbuFilmSource(html: String): String? {
    if (html.isBlank() || html.length > MAX_NATIVE_PAGE_CHARS) return null
    val raw =
        UbuPatterns.SOURCE
            .find(html)
            ?.groupValues
            ?.get(1) ?: return null
    return resolveHttpsUrl(raw, "ubu.com")
}

internal fun parseUbuFilmDetailUrl(
    html: String,
    slug: String,
    policy: NativeProviderRequestPolicy,
): String? {
    if (html.isBlank() || html.length > MAX_NATIVE_PAGE_CHARS) return null
    val visible = UbuPatterns.COMMENT.replace(html, "")
    val candidates = LinkedHashSet<String>()
    UbuPatterns.LINK.findAll(visible).forEach { match ->
        val href = decodeHtmlEntities(match.groupValues[1].trim())
        val candidateUrl =
            when {
                UbuPatterns.RELATIVE_DETAIL.matches(href) -> "https://ubu.com/film/$href"
                UbuPatterns.ROOT_DETAIL.matches(href) -> "https://ubu.com$href"
                UbuPatterns.ABSOLUTE_DETAIL.matches(href) -> href
                else -> return@forEach
            }
        val detailSlug = href.substringAfterLast('/').removeSuffix(".html")
        if (!detailSlug.startsWith("${slug}_") && !detailSlug.startsWith("$slug-")) return@forEach
        val allowed = policy.allowedPageUrl(candidateUrl) ?: return@forEach
        candidates += allowed
    }
    return candidates.singleOrNull()
}

private object UbuPatterns {
    const val CHANNEL_NAME = "UbuWeb Film & Video"
    val COMMENT = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
    val FILM_LINK =
        Regex(
            """<a\b[^>]*href\s*=\s*["'](?-i:([a-z0-9][a-z0-9_-]{0,80}))\.html["'][^>]*>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    val SOURCE = Regex("""<source\b[^>]*\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    val LINK = Regex("""<a\b[^>]*\bhref\s*=\s*["']([^"']+)["'][^>]*>""", RegexOption.IGNORE_CASE)
    val RELATIVE_DETAIL = Regex("""[a-z0-9][a-z0-9_-]{0,80}\.html""")
    val ROOT_DETAIL = Regex("""/film/[a-z0-9][a-z0-9_-]{0,80}\.html""")
    val ABSOLUTE_DETAIL = Regex("""https://ubu\.com/film/[a-z0-9][a-z0-9_-]{0,80}\.html""")
}
