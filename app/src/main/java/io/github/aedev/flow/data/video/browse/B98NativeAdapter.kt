/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.time.Instant

internal class B98NativeAdapter : NativeVideoProviderAdapter {
    override val provider: NativeVideoProvider = NativeVideoProvider.B98
    private val policy = NativeProviderPolicies.forProvider(provider)

    override suspend fun loadCatalog(
        fetcher: RecipePageFetcher,
        now: Instant,
    ): NativeCatalogResult =
        catalogCall {
            val html = fetcher.fetchSuspending(provider.recipeId, INDEX_URL)
            NativeCatalogResult.Loaded(parseB98CatalogPage(html))
        }

    override suspend fun resolvePlayback(
        fetcher: RecipePageFetcher,
        input: VideoRecipeInput,
        now: Instant,
    ): NativePlaybackResolution =
        playbackCall {
            val title = input as? VideoRecipeInput.Title ?: return@playbackCall unsupported()
            if (title.category != VideoBrowseCategory.TV_SERIES) return@playbackCall unsupported()
            if (!SLUG.matches(title.titleId)) {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            }
            val pageUrl =
                policy.allowedPageUrl("https://www.b98.tv/video/${title.titleId}/")
                    ?: return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            val html = fetcher.fetchSuspending(provider.recipeId, pageUrl)
            // Fork: a JSON-LD URL on a host the policy refuses falls through to the page's own <video src>.
            val allowed = b98MediaUrls(html).firstNotNullOfOrNull(policy::allowedPlaybackUrl) ?: return@playbackCall invalid()
            NativePlaybackResolution.Ready(
                provider = provider,
                input = title,
                mediaUrl = allowed,
                format = NativeVideoFormat.PROGRESSIVE_MP4,
                isLive = false,
            )
        }

    private fun unsupported() = NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT)

    private fun invalid() = NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE)

    private companion object {
        const val INDEX_URL = "https://www.b98.tv/"
        const val CHANNEL_NAME = "B98.TV"
        val SLUG = Regex("""[a-z0-9][a-z0-9-]{1,160}""")
    }
}

internal fun parseB98CatalogPage(html: String): NativeCatalogPage {
    val provider = NativeVideoProvider.B98
    if (html.isBlank() || html.length > MAX_NATIVE_PAGE_CHARS) {
        return NativeCatalogPage(provider, emptyList(), NativeVideoFormat.PROGRESSIVE_MP4)
    }
    val records = LinkedHashMap<String, ProviderCatalogRecord>()
    B98Patterns.CARD.findAll(html).forEach { match ->
        val slug = match.groupValues[1]
        if (slug in records) return@forEach
        val block = match.groupValues[2]
        val title =
            cleanText(
                B98Patterns.TITLE
                    .find(block)
                    ?.groupValues
                    ?.get(1)
                    ?: B98Patterns.ALT
                        .find(block)
                        ?.groupValues
                        ?.get(1)
                        .orEmpty(),
            )
        if (title.isBlank()) return@forEach
        val series =
            cleanText(
                B98Patterns.SERIES
                    .find(block)
                    ?.groupValues
                    ?.get(1)
                    .orEmpty(),
            )
        val durationText =
            B98Patterns.LENGTH
                .find(block)
                ?.groupValues
                ?.get(1)
                .orEmpty()
        val duration = parseColonDurationSeconds(durationText) ?: 0
        records[slug] =
            ProviderCatalogRecord(
                recipeId = provider.recipeId,
                stableId = slug,
                providerContentId = slug,
                kind = if (series.isBlank()) ProviderMediaKind.CLIP else ProviderMediaKind.EPISODE,
                title = title,
                channelName = series.ifBlank { B98Patterns.CHANNEL_NAME },
                durationSeconds = duration,
                availability = VideoEntryAvailability.PLAYABLE,
                format = VideoEntryFormat.ORIGINAL_VOD,
                showTitle = series.takeIf { it.isNotBlank() },
            )
    }
    return NativeCatalogPage(
        provider = provider,
        records = records.values.toList(),
        mediaFormat = NativeVideoFormat.PROGRESSIVE_MP4,
    )
}

internal fun extractB98MediaUrl(html: String): String? = b98MediaUrls(html).firstOrNull()

/** Every stream URL the page names, JSON-LD contentUrl first, then its <video src>. */
internal fun b98MediaUrls(html: String): List<String> {
    if (html.isBlank() || html.length > MAX_NATIVE_PAGE_CHARS) return emptyList()
    val fromJsonLd =
        B98Patterns.JSON_LD.findAll(html).mapNotNull { script ->
            val element = parseNativeJsonElement(script.groupValues[1]) ?: return@mapNotNull null
            findB98ContentUrl(element)?.let { resolveHttpsUrl(it, "www.b98.tv") }
        }
    val fromVideo =
        B98Patterns.VIDEO_SRC
            .find(html)
            ?.groupValues
            ?.get(1)
            ?.let { resolveHttpsUrl(it, "www.b98.tv") }
    return (fromJsonLd + listOfNotNull(fromVideo)).distinct().toList()
}

private fun findB98ContentUrl(element: JsonElement): String? =
    when (element) {
        is JsonObject -> {
            val type = element.stringField("@type")
            if (type == "VideoObject") {
                element.stringField("contentUrl")?.takeIf { it.isNotBlank() }
            } else {
                element.values
                    .asSequence()
                    .mapNotNull(::findB98ContentUrl)
                    .firstOrNull()
            }
        }

        is JsonArray -> {
            element.asSequence().mapNotNull(::findB98ContentUrl).firstOrNull()
        }

        else -> {
            null
        }
    }

private object B98Patterns {
    const val CHANNEL_NAME = "B98.TV"
    val CARD =
        Regex(
            """<a\b[^>]*class\s*=\s*["']card["'][^>]*href\s*=\s*["']/video/(?-i:([a-z0-9][a-z0-9-]{1,160}))/["'][^>]*>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    val TITLE =
        Regex("""<span\b[^>]*class\s*=\s*["']t["'][^>]*>(.*?)</span>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    val SERIES =
        Regex("""<span\b[^>]*class\s*=\s*["']s["'][^>]*>(.*?)</span>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    val LENGTH =
        Regex("""<span\b[^>]*class\s*=\s*["']len["'][^>]*>(.*?)</span>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    val ALT = Regex("""\balt\s*=\s*$QUOTED_ATTRIBUTE_VALUE""", RegexOption.IGNORE_CASE)
    val JSON_LD =
        Regex(
            """<script\b[^>]*type\s*=\s*["']application/ld\+json["'][^>]*>(.*?)</script>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    val VIDEO_SRC =
        Regex("""<video\b[^>]*\bsrc\s*=\s*["']([^"']+)["']""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
}
