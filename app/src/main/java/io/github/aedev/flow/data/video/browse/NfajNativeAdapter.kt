/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.Instant

internal class NfajNativeAdapter : NativeVideoProviderAdapter {
    override val provider: NativeVideoProvider = NativeVideoProvider.NFAJ
    private val policy = NativeProviderPolicies.forProvider(provider)

    override suspend fun loadCatalog(
        fetcher: RecipePageFetcher,
        now: Instant,
    ): NativeCatalogResult =
        catalogCall {
            val html = fetcher.fetchSuspending(provider.recipeId, INDEX_URL)
            NativeCatalogResult.Loaded(parseNfajCatalogPage(html))
        }

    override suspend fun resolvePlayback(
        fetcher: RecipePageFetcher,
        input: VideoRecipeInput,
        now: Instant,
    ): NativePlaybackResolution =
        playbackCall {
            val title = input as? VideoRecipeInput.Title ?: return@playbackCall unsupported()
            if (title.category != VideoBrowseCategory.MOVIES) return@playbackCall unsupported()
            val id = title.titleId
            if (!WORK_ID.matches(id)) {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            }
            val workUrl =
                policy.allowedPageUrl("https://meiji.filmarchives.jp/works/$id.html")
                    ?: return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            val workHtml = fetcher.fetchSuspending(provider.recipeId, workUrl)
            val playPath = parseNfajPlayPath(workHtml, id) ?: return@playbackCall invalid()
            val playUrl =
                policy.allowedPageUrl("https://meiji.filmarchives.jp$playPath")
                    ?: return@playbackCall invalid()
            val playHtml = fetcher.fetchSuspending(provider.recipeId, playUrl)
            val iframeUrl = parseNfajIframeUrl(playHtml) ?: return@playbackCall invalid()
            val allowedIframe = policy.allowedPageUrl(iframeUrl) ?: return@playbackCall invalid()
            val iframeBody = fetcher.fetchSuspending(provider.recipeId, allowedIframe)
            val hash = parseNfajHash(allowedIframe) ?: return@playbackCall invalid()
            if (!iframeBody.contains("/stream/nfc/$hash/")) return@playbackCall invalid()
            val master = "https://h10.cs.nii.ac.jp/stream/nfc/$hash/hls/auto/master.m3u8"
            val allowedMaster = policy.allowedPlaybackUrl(master) ?: return@playbackCall invalid()
            NativePlaybackResolution.Ready(
                provider = provider,
                input = title,
                mediaUrl = allowedMaster,
                format = NativeVideoFormat.HLS_TS,
                isLive = false,
            )
        }

    private fun unsupported() = NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT)

    private fun invalid() = NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE)

    private companion object {
        const val INDEX_URL = "https://meiji.filmarchives.jp/works/"
        const val CHANNEL_NAME = "National Film Archive of Japan"
        val WORK_ID = Regex("""[0-9]{1,6}""")
    }
}

internal fun parseNfajCatalogPage(html: String): NativeCatalogPage {
    val provider = NativeVideoProvider.NFAJ
    if (html.isBlank() || html.length > MAX_NATIVE_PAGE_CHARS) {
        return NativeCatalogPage(provider, emptyList(), NativeVideoFormat.HLS_TS)
    }
    val records = LinkedHashMap<String, ProviderCatalogRecord>()
    NfajPatterns.WORK_TITLE.findAll(html).forEach { match ->
        val id = match.groupValues[1]
        val title = cleanText(match.groupValues[2])
        if (title.isNotBlank() && id !in records) {
            records[id] =
                ProviderCatalogRecord(
                    recipeId = provider.recipeId,
                    stableId = id,
                    providerContentId = id,
                    kind = ProviderMediaKind.FILM,
                    title = title,
                    channelName = NfajPatterns.CHANNEL_NAME,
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

internal fun parseNfajPlayPath(
    workHtml: String,
    workId: String,
): String? {
    if (workHtml.isBlank() || workHtml.length > MAX_NATIVE_PAGE_CHARS) return null
    val match = NfajPatterns.PLAY_HREF.find(workHtml) ?: return null
    val path = match.groupValues[1]
    if (path != "/works/${workId}_play.html") return null
    return path
}

internal fun parseNfajIframeUrl(playHtml: String): String? {
    if (playHtml.isBlank() || playHtml.length > MAX_NATIVE_PAGE_CHARS) return null
    val raw =
        NfajPatterns.IFRAME_SRC
            .find(playHtml)
            ?.groupValues
            ?.get(1) ?: return null
    return resolveHttpsUrl(raw, "meiji.filmarchives.jp")
}

internal fun parseNfajHash(iframeUrl: String): String? {
    val parsed = iframeUrl.toHttpUrlOrNull() ?: return null
    if (parsed.host != "h10.cs.nii.ac.jp" || parsed.encodedPath != "/view/video_view.php") return null
    if (parsed.querySize != 1) return null
    val hash = parsed.queryParameter("fileName") ?: return null
    if (!NfajPatterns.HASH.matches(hash)) return null
    return hash
}

private object NfajPatterns {
    const val CHANNEL_NAME = "National Film Archive of Japan"
    val WORK_TITLE =
        Regex(
            """<h3\b[^>]*class\s*=\s*["'][^"']*work-title[^"']*["'][^>]*>\s*<a\b[^>]*href\s*=\s*["']/works/([0-9]{1,6})\.html["'][^>]*>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    val PLAY_HREF =
        Regex(
            """href\s*=\s*["'](/works/[0-9]{1,6}_play\.html)["']""",
            RegexOption.IGNORE_CASE,
        )
    val IFRAME_SRC =
        Regex(
            """<iframe\b[^>]*\bsrc\s*=\s*["']([^"']+)["']""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    val HASH = Regex("""[0-9a-f]{32}""")
}
