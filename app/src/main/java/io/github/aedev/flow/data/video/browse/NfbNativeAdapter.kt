/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.Instant
import java.util.Locale

internal class NfbNativeAdapter : NativeVideoProviderAdapter {
    override val provider: NativeVideoProvider = NativeVideoProvider.NFB
    override val supportsQuerySearch: Boolean = true
    private val policy = NativeProviderPolicies.forProvider(provider)

    override suspend fun loadCatalog(
        fetcher: RecipePageFetcher,
        now: Instant,
    ): NativeCatalogResult =
        catalogCall {
            val url =
                policy.allowedPageUrl(CATALOG_URL)
                    ?: throw RecipePageInvalidException()
            val raw = fetcher.fetchSuspending(provider.recipeId, url)
            NativeCatalogResult.Loaded(parseNfbCatalogPage(raw))
        }

    override suspend fun searchCatalog(
        fetcher: RecipePageFetcher,
        now: Instant,
        request: NativeCatalogSearchRequest,
    ): NativeCatalogResult =
        catalogCall {
            val url = nfbSearchUrl(request)
            if (url == null) {
                return@catalogCall NativeCatalogResult.Loaded(emptyNfbCatalogPage())
            }
            val allowed = policy.allowedPageUrl(url) ?: throw RecipePageInvalidException()
            val raw = fetcher.fetchSuspending(provider.recipeId, allowed)
            NativeCatalogResult.Loaded(parseNfbCatalogPage(raw))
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
            if (!isValidNfbSlug(slug)) {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            }
            val streamUrl =
                policy.allowedPageUrl("https://www.nfb.ca/api/v4/films/$slug/stream")
                    ?: return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            val raw = fetcher.fetchSuspending(provider.recipeId, streamUrl)
            val root = parseNativeJsonObject(raw) ?: return@playbackCall invalid()
            val hls =
                root.stringField("hls")
                    ?: return@playbackCall invalid()
            val mediaUrl =
                policy.allowedPlaybackUrl(hls)
                    ?: return@playbackCall invalid()
            NativePlaybackResolution.Ready(
                provider = provider,
                input = title,
                mediaUrl = mediaUrl,
                format = NativeVideoFormat.HLS_TS,
                isLive = false,
                ephemeralUrl = true,
            )
        }

    private fun unsupported() = NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT)

    private fun invalid() = NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE)

    private companion object {
        const val CATALOG_URL =
            "https://publicapi.nfb.ca/api/v5/films?locale=en&subset=nfb/public&size=200&page=1"
    }
}

internal const val NFB_SEARCH_BASE_URL = "https://publicapi.nfb.ca/api/v5/films"
internal const val NFB_SEARCH_SUBSET = "nfb/published"
internal const val NFB_SEARCH_SIZE = 10
internal const val NFB_SEARCH_QUERY_MAX_CHARS = 200
internal const val NFB_SEARCH_LOCALE = "en"
internal const val NFB_SEARCH_MAX_PAGE = 100

private fun emptyNfbCatalogPage(): NativeCatalogPage = NativeCatalogPage(NativeVideoProvider.NFB, emptyList(), NativeVideoFormat.HLS_TS)

/**
 * Official v5 films search: encoded `query` (not `q`), published subset, locale, fixed page size
 * and an on-demand page number. Returns null for blank, overlong, out-of-range-page or non-en
 * requests so no speculative request is made.
 */
internal fun nfbSearchUrl(request: NativeCatalogSearchRequest): String? {
    val query = normalizeNativeCatalogQuery(request.query)
    if (query.isBlank() || query.length > NFB_SEARCH_QUERY_MAX_CHARS) return null
    if (query.any { it.isISOControl() }) return null
    if (request.page !in 1..NFB_SEARCH_MAX_PAGE) return null
    val locale = request.locale.trim().lowercase(Locale.ROOT)
    if (locale != NFB_SEARCH_LOCALE) return null
    return NFB_SEARCH_BASE_URL
        .toHttpUrl()
        .newBuilder()
        .addQueryParameter("query", query)
        .addQueryParameter("subset", NFB_SEARCH_SUBSET)
        .addQueryParameter("locale", locale)
        .addQueryParameter("size", NFB_SEARCH_SIZE.toString())
        .addQueryParameter("page", request.page.toString())
        .build()
        .toString()
}

internal fun parseNfbCatalogPage(raw: String): NativeCatalogPage {
    val provider = NativeVideoProvider.NFB
    if (raw.isBlank() || raw.length > MAX_NATIVE_PAGE_CHARS) {
        return NativeCatalogPage(provider, emptyList(), NativeVideoFormat.HLS_TS)
    }
    val root = parseNativeJsonObject(raw) ?: throw RecipePageInvalidException()
    val items = root.arrayField("items") ?: throw RecipePageInvalidException()
    val records = LinkedHashMap<String, ProviderCatalogRecord>()
    items.forEach { element ->
        val item = element as? JsonObject ?: return@forEach
        val slug = item.stringField("slug")?.takeIf(::isValidNfbSlug) ?: return@forEach
        if (slug in records) return@forEach
        if (item.stringField("category") != "film") return@forEach
        if (item.numberLongField("id")?.let { it > 0 } != true) return@forEach
        if (item.boolField("geoblocked") != false) return@forEach
        if (item.boolField("coming_soon") == true) return@forEach
        val availability = item.objectField("availability") ?: return@forEach
        if (availability.boolField("is_public") != true) return@forEach
        val title = cleanText(item.stringField("title").orEmpty())
        if (title.isBlank()) return@forEach
        val duration =
            item
                .numberDoubleField("duration")
                ?.takeIf { it.isFinite() && it >= 0 }
                ?.toInt()
                ?: 0
        records[slug] =
            ProviderCatalogRecord(
                recipeId = provider.recipeId,
                stableId = slug,
                providerContentId = slug,
                kind = ProviderMediaKind.FILM,
                title = title,
                channelName = provider.displayName,
                durationSeconds = duration,
                availability = VideoEntryAvailability.PLAYABLE,
                format = VideoEntryFormat.OFFICIAL_FILM,
            )
    }
    return NativeCatalogPage(
        provider = provider,
        records = records.values.toList(),
        mediaFormat = NativeVideoFormat.HLS_TS,
    )
}

private val NFB_SLUG_PATTERN = Regex("""[a-z0-9][a-z0-9_-]{0,159}""")

internal fun isValidNfbSlug(raw: String): Boolean = NFB_SLUG_PATTERN.matches(raw)
