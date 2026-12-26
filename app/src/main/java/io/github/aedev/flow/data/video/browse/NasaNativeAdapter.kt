/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.Instant

internal class NasaNativeAdapter : NativeVideoProviderAdapter {
    override val provider: NativeVideoProvider = NativeVideoProvider.NASA
    private val policy = NativeProviderPolicies.forProvider(provider)

    override suspend fun loadCatalog(
        fetcher: RecipePageFetcher,
        now: Instant,
    ): NativeCatalogResult =
        catalogCall {
            val raw = fetcher.fetchSuspending(provider.recipeId, SEARCH_URL)
            NativeCatalogResult.Loaded(parseNasaCatalogPage(raw))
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
            if (!isValidNasaId(id)) {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            }
            val assetUrl =
                policy.allowedPageUrl("https://images-api.nasa.gov/asset/$id")
                    ?: return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            val raw = fetcher.fetchSuspending(provider.recipeId, assetUrl)
            val root = parseNativeJsonObject(raw) ?: return@playbackCall invalid()
            val items =
                root.objectField("collection")?.arrayField("items")
                    ?: return@playbackCall invalid()
            val candidates =
                items
                    .asSequence()
                    .mapNotNull { it as? JsonObject }
                    .mapNotNull { it.stringField("href") }
                    .mapNotNull { resolveHttpsUrl(it, ASSET_HOST) }
                    .mapNotNull(policy::allowedPlaybackUrl)
                    .filter { url ->
                        url.toHttpUrlOrNull()?.encodedPath?.startsWith("/video/$id/") == true
                    }.toList()
            val mediaUrl =
                candidates.minByOrNull(::nasaFilePriority)
                    ?: return@playbackCall invalid()
            NativePlaybackResolution.Ready(
                provider = provider,
                input = title,
                mediaUrl = mediaUrl,
                format = NativeVideoFormat.PROGRESSIVE_MP4,
                isLive = false,
            )
        }

    private fun unsupported() = NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT)

    private fun invalid() = NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE)

    private companion object {
        const val SEARCH_URL = "https://images-api.nasa.gov/search?media_type=video&q=NASA"
        const val ASSET_HOST = "images-assets.nasa.gov"
    }
}

internal fun parseNasaCatalogPage(raw: String): NativeCatalogPage {
    val provider = NativeVideoProvider.NASA
    if (raw.isBlank() || raw.length > MAX_NATIVE_PAGE_CHARS) {
        return NativeCatalogPage(provider, emptyList(), NativeVideoFormat.PROGRESSIVE_MP4)
    }
    val root = parseNativeJsonObject(raw) ?: throw RecipePageInvalidException()
    val items =
        root.objectField("collection")?.arrayField("items")
            ?: throw RecipePageInvalidException()
    val records = LinkedHashMap<String, ProviderCatalogRecord>()
    val thumbnails = HashMap<String, String>()
    items.forEach { element ->
        val item = element as? JsonObject ?: return@forEach
        val data = item.arrayField("data")?.firstOrNull() as? JsonObject ?: return@forEach
        if (data.stringField("media_type") != "video") return@forEach
        val id = data.stringField("nasa_id")?.takeIf(::isValidNasaId) ?: return@forEach
        if (id in records) return@forEach
        val title = cleanText(data.stringField("title").orEmpty())
        if (title.isBlank()) return@forEach
        val center = cleanText(data.stringField("center").orEmpty())
        val record =
            ProviderCatalogRecord(
                recipeId = provider.recipeId,
                stableId = id,
                providerContentId = id,
                kind = ProviderMediaKind.CLIP,
                title = title,
                channelName = center.ifBlank { CHANNEL_NAME },
                durationSeconds = 0,
                availability = VideoEntryAvailability.PLAYABLE,
                format = VideoEntryFormat.STANDARD,
            )
        records[id] = record
        NativeArtwork.nasaPreview(item, NASA_ASSET_HOST)?.let { thumbnails[record.key] = it }
    }
    return NativeCatalogPage(
        provider = provider,
        records = records.values.toList(),
        mediaFormat = NativeVideoFormat.PROGRESSIVE_MP4,
        thumbnails = thumbnails,
    )
}

private const val CHANNEL_NAME = "NASA"
private const val NASA_ASSET_HOST = "images-assets.nasa.gov"

private val NASA_ID_PATTERN = Regex("""[A-Za-z0-9][A-Za-z0-9._-]{0,199}""")

internal fun isValidNasaId(raw: String): Boolean =
    raw.length in 1..200 &&
        NASA_ID_PATTERN.matches(raw) &&
        !raw.contains("..") &&
        !raw.endsWith(".")

private fun nasaFilePriority(url: String): Int {
    val path = url.substringBefore('?').lowercase()
    return when {
        path.endsWith("~medium.mp4") -> 0
        path.endsWith("~large.mp4") -> 1
        path.endsWith("~small.mp4") -> 2
        path.endsWith("~orig.mp4") -> 3
        else -> 4
    }
}
