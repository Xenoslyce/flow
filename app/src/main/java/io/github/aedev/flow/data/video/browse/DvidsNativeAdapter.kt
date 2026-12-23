/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.Instant

internal class DvidsNativeAdapter : NativeVideoProviderAdapter {
    override val provider: NativeVideoProvider = NativeVideoProvider.DVIDS
    private val policy = NativeProviderPolicies.forProvider(provider)

    override suspend fun loadCatalog(
        fetcher: RecipePageFetcher,
        now: Instant,
    ): NativeCatalogResult =
        catalogCall {
            val xml = fetcher.fetchSuspending(provider.recipeId, RSS_URL)
            NativeCatalogResult.Loaded(parseDvidsCatalogPage(xml))
        }

    override suspend fun resolvePlayback(
        fetcher: RecipePageFetcher,
        input: VideoRecipeInput,
        now: Instant,
    ): NativePlaybackResolution =
        playbackCall {
            val title = input as? VideoRecipeInput.Title ?: return@playbackCall unsupported()
            if (title.category != VideoBrowseCategory.MOVIES) return@playbackCall unsupported()
            if (!VIDEO_ID.matches(title.titleId)) {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            }
            val pageUrl =
                findDvidsPageUrl(
                    fetcher = fetcher,
                    videoId = title.titleId,
                ) ?: return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.NOT_FOUND)
            val html = fetcher.fetchSuspending(provider.recipeId, pageUrl)
            val source = parseDvidsPlaybackSource(html, policy) ?: return@playbackCall invalid()
            NativePlaybackResolution.Ready(
                provider = provider,
                input = title,
                mediaUrl = source.first,
                format = source.second,
                isLive = false,
            )
        }

    private suspend fun findDvidsPageUrl(
        fetcher: RecipePageFetcher,
        videoId: String,
    ): String? {
        val xml = fetcher.fetchSuspending(provider.recipeId, RSS_URL)
        val item =
            DvidsPatterns.ITEM.findAll(xml).firstOrNull { match ->
                val link =
                    DvidsPatterns
                        .tag(DvidsPatterns.LINK)
                        .find(match.groupValues[1])
                        ?.groupValues
                        ?.get(1)
                        ?.let(::cleanText)
                val parsed = link?.toHttpUrlOrNull()
                parsed != null &&
                    parsed.host == "www.dvidshub.net" &&
                    VIDEO_PAGE_PATH.matches(parsed.encodedPath) &&
                    parsed.encodedPath.split('/').getOrNull(2) == videoId
            } ?: return null
        val rawLink =
            DvidsPatterns
                .tag(DvidsPatterns.LINK)
                .find(item.groupValues[1])
                ?.groupValues
                ?.get(1)
                ?: return null
        val resolved = resolveHttpsUrl(rawLink, "www.dvidshub.net") ?: return null
        return policy.allowedPageUrl(resolved)
    }

    private fun unsupported() = NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT)

    private fun invalid() = NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE)

    private companion object {
        const val RSS_URL = "https://www.dvidshub.net/rss/video"
        const val CHANNEL_NAME = "DVIDS"
        val VIDEO_ID = Regex("""[0-9]{1,15}""")
        val VIDEO_PAGE_PATH = Regex("""/video/[0-9]{1,15}/[a-z0-9-]{1,160}""")
    }
}

internal fun parseDvidsCatalogPage(xml: String): NativeCatalogPage {
    val provider = NativeVideoProvider.DVIDS
    if (xml.isBlank() || xml.length > MAX_NATIVE_PAGE_CHARS) {
        return NativeCatalogPage(provider, emptyList(), NativeVideoFormat.HLS_TS)
    }
    val records = LinkedHashMap<String, ProviderCatalogRecord>()
    DvidsPatterns.ITEM.findAll(xml).forEach { item ->
        val body = item.groupValues[1]
        val title =
            cleanText(
                DvidsPatterns
                    .tag(DvidsPatterns.TITLE)
                    .find(body)
                    ?.groupValues
                    ?.get(1)
                    .orEmpty(),
            )
        val link =
            DvidsPatterns
                .tag(DvidsPatterns.LINK)
                .find(body)
                ?.groupValues
                ?.get(1)
                ?.let { cleanText(decodeHtmlEntities(it)) }
                ?.let { resolveHttpsUrl(it, "www.dvidshub.net") }
                ?: return@forEach
        val parsed = link.toHttpUrlOrNull() ?: return@forEach
        if (parsed.host != "www.dvidshub.net" || !DvidsPatterns.VIDEO_PAGE_PATH.matches(parsed.encodedPath)) {
            return@forEach
        }
        val id = parsed.encodedPath.split('/').getOrNull(2) ?: return@forEach
        if (title.isBlank() || id in records) return@forEach
        val author =
            cleanText(
                DvidsPatterns
                    .tag(DvidsPatterns.AUTHOR)
                    .find(body)
                    ?.groupValues
                    ?.get(1)
                    ?: DvidsPatterns
                        .tag(DvidsPatterns.DC_CREATOR)
                        .find(body)
                        ?.groupValues
                        ?.get(1)
                        .orEmpty(),
            )
        records[id] =
            ProviderCatalogRecord(
                recipeId = provider.recipeId,
                stableId = id,
                providerContentId = id,
                kind = ProviderMediaKind.CLIP,
                title = title,
                channelName = author.ifBlank { DvidsPatterns.CHANNEL_NAME },
                durationSeconds = 0,
                availability = VideoEntryAvailability.PLAYABLE,
                format = VideoEntryFormat.STANDARD,
            )
    }
    return NativeCatalogPage(
        provider = provider,
        records = records.values.toList(),
        mediaFormat = NativeVideoFormat.HLS_TS,
    )
}

internal fun parseDvidsPlaybackSource(
    html: String,
    policy: NativeProviderRequestPolicy,
): Pair<String, NativeVideoFormat>? {
    if (html.isBlank() || html.length > MAX_NATIVE_PAGE_CHARS) return null
    var fallbackMp4: String? = null
    DvidsPatterns.SOURCE.findAll(html).forEach { match ->
        val tag = match.groupValues[1]
        val rawSrc =
            DvidsPatterns.ATTR_SRC
                .find(tag)
                ?.groupValues
                ?.get(1)
                ?.trim() ?: return@forEach
        val resolved = resolveHttpsUrl(rawSrc, "www.dvidshub.net") ?: return@forEach
        val allowed = policy.allowedPlaybackUrl(resolved) ?: return@forEach
        val path = allowed.toHttpUrlOrNull()?.encodedPath ?: return@forEach
        if (path.endsWith(".m3u8")) {
            return allowed to NativeVideoFormat.HLS_TS
        }
        if (path.endsWith(".mp4") && fallbackMp4 == null) {
            fallbackMp4 = allowed
        }
    }
    return fallbackMp4?.let { it to NativeVideoFormat.PROGRESSIVE_MP4 }
}

private object DvidsPatterns {
    const val CHANNEL_NAME = "DVIDS"
    const val TITLE = "title"
    const val LINK = "link"
    const val AUTHOR = "author"
    const val DC_CREATOR = "dc:creator"
    val ITEM = Regex("""<item\b[^>]*>(.*?)</item>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    fun tag(name: String) = Regex("""<$name\b[^>]*>(.*?)</$name>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    val VIDEO_PAGE_PATH = Regex("""/video/[0-9]{1,15}/[a-z0-9-]{1,160}""")
    val SOURCE = Regex("""<source\b([^>]*)>""", RegexOption.IGNORE_CASE)
    val ATTR_SRC = Regex("""\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
}
