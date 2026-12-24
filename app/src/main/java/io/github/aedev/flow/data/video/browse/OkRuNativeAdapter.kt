/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.Instant

internal class OkRuNativeAdapter : NativeVideoProviderAdapter {
    override val provider: NativeVideoProvider = NativeVideoProvider.OK_RU
    private val policy = NativeProviderPolicies.forProvider(provider)

    override suspend fun loadCatalog(
        fetcher: RecipePageFetcher,
        now: Instant,
    ): NativeCatalogResult =
        catalogCall {
            val html = fetcher.fetchSuspending(provider.recipeId, LISTING_URL)
            NativeCatalogResult.Loaded(parseOkRuCatalogPage(html))
        }

    override suspend fun resolvePlayback(
        fetcher: RecipePageFetcher,
        input: VideoRecipeInput,
        now: Instant,
    ): NativePlaybackResolution =
        playbackCall {
            val target =
                when (val request = input) {
                    is VideoRecipeInput.Title -> {
                        if (request.category != VideoBrowseCategory.MOVIES) {
                            return@playbackCall unsupported()
                        }
                        request.titleId to false
                    }

                    is VideoRecipeInput.Live -> {
                        if (request.category !in provider.categories) return@playbackCall unsupported()
                        request.eventId to true
                    }

                    else -> {
                        return@playbackCall unsupported()
                    }
                }
            val targetId = target.first
            if (!VIDEO_ID.matches(targetId)) {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            }
            val pageUrl =
                policy.allowedPageUrl("https://ok.ru/video/$targetId")
                    ?: return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            val html = fetcher.fetchSuspending(provider.recipeId, pageUrl)
            val rawUrl = extractOkRuManifestUrl(html) ?: return@playbackCall invalid()
            val allowed = policy.allowedPlaybackUrl(rawUrl) ?: return@playbackCall invalid()
            val parsed = allowed.toHttpUrlOrNull() ?: return@playbackCall invalid()
            if (parsed.encodedPath != "/video.m3u8") return@playbackCall invalid()
            NativePlaybackResolution.Ready(
                provider = provider,
                input = input,
                mediaUrl = allowed,
                format = NativeVideoFormat.HLS_TS,
                isLive = target.second,
                ephemeralUrl = true,
            )
        }

    private fun unsupported() = NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT)

    private fun invalid() = NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE)

    private companion object {
        const val LISTING_URL = "https://ok.ru/video"
        const val CHANNEL_NAME = "OK.ru"
        val VIDEO_ID = Regex("""[0-9]{1,20}""")
    }
}

internal fun parseOkRuCatalogPage(html: String): NativeCatalogPage {
    val provider = NativeVideoProvider.OK_RU
    if (html.isBlank() || html.length > MAX_NATIVE_PAGE_CHARS) {
        return NativeCatalogPage(provider, emptyList(), NativeVideoFormat.HLS_TS)
    }
    val matches = OkRuPatterns.CARD.findAll(html).toList()
    val records = LinkedHashMap<String, ProviderCatalogRecord>()
    matches.forEachIndexed { index, match ->
        val id = match.groupValues[1]
        if (id in records) return@forEachIndexed
        val end = if (index + 1 < matches.size) matches[index + 1].range.first else html.length
        val block = html.substring(match.range.first, end)
        val title =
            cleanText(
                OkRuPatterns.ALT
                    .find(block)
                    ?.groupValues
                    ?.get(1)
                    ?: OkRuPatterns.OG_TITLE
                        .find(block)
                        ?.groupValues
                        ?.get(1)
                        .orEmpty(),
            )
        if (title.isBlank()) return@forEachIndexed
        val isLive = block.contains("vid-card_live")
        val durationText =
            OkRuPatterns.DURATION
                .find(block)
                ?.groupValues
                ?.get(1)
                .orEmpty()
        val duration = if (isLive) 0 else parseColonDurationSeconds(durationText) ?: 0
        records[id] =
            ProviderCatalogRecord(
                recipeId = provider.recipeId,
                stableId = id,
                providerContentId = id,
                kind = if (isLive) ProviderMediaKind.LIVE_PROGRAM else ProviderMediaKind.FILM,
                title = title,
                channelName = OkRuPatterns.CHANNEL_NAME,
                durationSeconds = duration,
                availability = if (isLive) VideoEntryAvailability.LIVE else VideoEntryAvailability.PLAYABLE,
                format = if (isLive) VideoEntryFormat.ORIGINAL_LIVE else VideoEntryFormat.ORIGINAL_VOD,
            )
    }
    return NativeCatalogPage(
        provider = provider,
        records = records.values.toList(),
        mediaFormat = NativeVideoFormat.HLS_TS,
    )
}

internal fun extractOkRuManifestUrl(html: String): String? {
    if (html.isBlank() || html.length > MAX_NATIVE_PAGE_CHARS) return null
    var searchFrom = 0
    var scanned = 0
    while (searchFrom < html.length && scanned < MANIFEST_SCAN_LIMIT) {
        val marker = html.indexOf(MANIFEST_MARKER, searchFrom)
        if (marker < 0) return null
        scanned++
        val start = (marker - MANIFEST_CONTEXT_CHARS).coerceAtLeast(0)
        val end = (marker + MANIFEST_WINDOW_CHARS).coerceAtMost(html.length)
        val unescaped = unescapeEmbedded(html.substring(start, end))
        val match = OkRuPatterns.MANIFEST.find(unescaped)
        if (match != null) {
            val raw = decodeHtmlEntities(match.groupValues[1]).trim()
            // A broken one (a stray space, an escaped scheme) is passed over for the next marker, not taken as the page's answer.
            if (raw.startsWith("https://") && raw.none { it.isWhitespace() }) return raw
        }
        searchFrom = marker + MANIFEST_MARKER.length
    }
    return null
}

private const val MANIFEST_MARKER = "hlsManifestUrl"
private const val MANIFEST_CONTEXT_CHARS = 64
private const val MANIFEST_WINDOW_CHARS = 8192
private const val MANIFEST_SCAN_LIMIT = 32

private object OkRuPatterns {
    const val CHANNEL_NAME = "OK.ru"
    val CARD =
        Regex(
            """<div\b[^>]*class\s*=\s*["']video-card js-movie-card[^"']*["'][^>]*data-id\s*=\s*["']([0-9]{1,20})["']""",
            RegexOption.IGNORE_CASE,
        )
    val ALT = Regex("""\balt\s*=\s*$QUOTED_ATTRIBUTE_VALUE""", RegexOption.IGNORE_CASE)
    val OG_TITLE = Regex("""property\s*=\s*["']og:title["'][^>]*content\s*=\s*$QUOTED_ATTRIBUTE_VALUE""", RegexOption.IGNORE_CASE)
    val DURATION = Regex("""class\s*=\s*["']vid-card_duration["'][^>]*>([^<]+)<""", RegexOption.IGNORE_CASE)
    val MANIFEST = Regex(""""hlsManifestUrl"\s*:\s*"(https://[^"]+)"""")
}
