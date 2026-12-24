/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.Instant

internal class EasternEuropeanMoviesNativeAdapter(
    private val rightsApproved: Boolean = false,
) : NativeVideoProviderAdapter {
    override val provider: NativeVideoProvider = NativeVideoProvider.EASTERN_EUROPEAN_MOVIES
    private val policy = NativeProviderPolicies.forProvider(provider)

    override suspend fun loadCatalog(
        fetcher: RecipePageFetcher,
        now: Instant,
    ): NativeCatalogResult =
        catalogCall {
            val html = fetcher.fetchSuspending(provider.recipeId, INDEX_URL)
            NativeCatalogResult.Loaded(parseEasternEuropeanMoviesCatalogPage(html))
        }

    override suspend fun resolvePlayback(
        fetcher: RecipePageFetcher,
        input: VideoRecipeInput,
        now: Instant,
    ): NativePlaybackResolution =
        playbackCall {
            if (!rightsApproved) {
                return@playbackCall NativePlaybackResolution.Failed(
                    NativePlaybackFailure.RIGHTS_REVIEW_REQUIRED,
                )
            }
            val title = input as? VideoRecipeInput.Title ?: return@playbackCall unsupported()
            if (title.category != VideoBrowseCategory.MOVIES) return@playbackCall unsupported()
            if (!TITLE_ID.matches(title.titleId)) {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            }
            val pageUrl =
                policy.allowedPageUrl("https://easterneuropeanmovies.com/${title.titleId}")
                    ?: return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            val html = fetcher.fetchSuspending(provider.recipeId, pageUrl)
            val rawSource = parseEasternEuropeanMoviesSource(html) ?: return@playbackCall invalid()
            val allowed = policy.allowedPlaybackUrl(rawSource) ?: return@playbackCall invalid()
            val parsed = allowed.toHttpUrlOrNull() ?: return@playbackCall invalid()
            if (!parsed.encodedPath.endsWith(".mp4")) return@playbackCall invalid()
            NativePlaybackResolution.Ready(
                provider = provider,
                input = title,
                mediaUrl = allowed,
                format = NativeVideoFormat.HLS_TS,
                isLive = false,
            )
        }

    private fun unsupported() = NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT)

    private fun invalid() = NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE)

    private companion object {
        const val INDEX_URL = "https://easterneuropeanmovies.com/"
        const val CHANNEL_NAME = "Eastern European Movies"
        val TITLE_ID = Regex("""[a-z0-9-]+/[a-z0-9-]+""")
    }
}

internal fun parseEasternEuropeanMoviesCatalogPage(html: String): NativeCatalogPage {
    val provider = NativeVideoProvider.EASTERN_EUROPEAN_MOVIES
    if (html.isBlank() || html.length > MAX_NATIVE_PAGE_CHARS) {
        return NativeCatalogPage(provider, emptyList(), NativeVideoFormat.HLS_TS)
    }
    val policy = NativeProviderPolicies.forProvider(provider)
    val records = LinkedHashMap<String, ProviderCatalogRecord>()
    EasternEuropeanMoviesPatterns.WATCH_LINK.findAll(html).forEach { match ->
        val path = match.groupValues[1]
        if (!EasternEuropeanMoviesPatterns.TITLE_ID.matches(path)) return@forEach
        if (path in records) return@forEach
        if (!policy.allowsPageUrl("https://easterneuropeanmovies.com/$path")) return@forEach
        val anchorStart = match.range.first
        val window = html.substring((anchorStart - 6000).coerceAtLeast(0), anchorStart)

        fun nearest(pattern: Regex): String? =
            pattern
                .findAll(window)
                .lastOrNull()
                ?.groupValues
                ?.get(1)
        val title =
            cleanText(
                nearest(EasternEuropeanMoviesPatterns.TITLE)
                    ?: nearest(EasternEuropeanMoviesPatterns.POSTER_ALT).orEmpty(),
            )
        if (title.isBlank()) return@forEach
        val originalTitle =
            cleanText(
                nearest(EasternEuropeanMoviesPatterns.ORIGINAL_TITLE).orEmpty(),
            )
        val aliases = listOfNotNull(originalTitle.takeIf { it.isNotBlank() && it != title })
        records[path] =
            ProviderCatalogRecord(
                recipeId = provider.recipeId,
                stableId = path,
                providerContentId = path,
                kind = ProviderMediaKind.FILM,
                title = title,
                channelName = EasternEuropeanMoviesPatterns.CHANNEL_NAME,
                durationSeconds = 0,
                availability = VideoEntryAvailability.PLAYABLE,
                format = VideoEntryFormat.OFFICIAL_FILM,
                aliases = aliases.distinct(),
            )
    }
    return NativeCatalogPage(
        provider = provider,
        records = records.values.toList(),
        mediaFormat = NativeVideoFormat.HLS_TS,
    )
}

internal fun parseEasternEuropeanMoviesSource(html: String): String? {
    if (html.isBlank() || html.length > MAX_NATIVE_PAGE_CHARS) return null
    EasternEuropeanMoviesPatterns.SOURCE.findAll(html).forEach { match ->
        val tag = match.groupValues[1]
        val rawSrc =
            EasternEuropeanMoviesPatterns.ATTR_SRC
                .find(tag)
                ?.groupValues
                ?.get(1)
                ?.trim()
                ?: return@forEach
        val resolved = resolveHttpsUrl(rawSrc, "easterneuropeanmovies.com") ?: return@forEach
        val parsed = resolved.toHttpUrlOrNull() ?: return@forEach
        if (parsed.host != "vcdn.easterneuropeanmovies.com") return@forEach
        if (!parsed.encodedPath.startsWith("/media=hlsA/EEM/")) return@forEach
        return resolved
    }
    return null
}

private object EasternEuropeanMoviesPatterns {
    const val CHANNEL_NAME = "Eastern European Movies"
    val TITLE_ID = Regex("""[a-z0-9-]+/[a-z0-9-]+""")
    val WATCH_LINK =
        Regex(
            """<a\b[^>]*class\s*=\s*["']watch-now-button["'][^>]*href\s*=\s*["']https://easterneuropeanmovies\.com/([a-z0-9-]+/[a-z0-9-]+)["'][^>]*>""",
            RegexOption.IGNORE_CASE,
        )
    val TITLE =
        Regex(
            """<div\b[^>]*class\s*=\s*["']title["'][^>]*>\s*<span\b[^>]*>(.*?)</span>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    val ORIGINAL_TITLE =
        Regex(
            """<div\b[^>]*class\s*=\s*["']original-title[^"']*["'][^>]*>(.*?)</div>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    val POSTER_ALT = Regex("""<img\b[^>]*class\s*=\s*["']post-bg["'][^>]*\balt\s*=\s*$QUOTED_ATTRIBUTE_VALUE""", RegexOption.IGNORE_CASE)
    val SOURCE = Regex("""<source\b([^>]*)>""", RegexOption.IGNORE_CASE)
    val ATTR_SRC = Regex("""\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
}
