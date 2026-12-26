/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 *
 * FramaTube (framatube.org), the reference PeerTube instance of the free-software federation,
 * as an additional native provider. Distinct coverage from every existing native provider:
 * an open, self-hosted catalog of freely licensed documentary/tech video with direct HLS
 * (TS) and progressive MP4 delivery on its own media host, no accounts, no tokens, no
 * credentials, no WebView, plain public JSON over HTTPS.
 *
 * Contracts consumed (observed on live transport 2026-12-25, receipt 11ebefcec-native-adapters):
 *  - search:   GET /api/v1/search/videos?search=<q>&count=<n>   -> { data: [ { uuid, shortUuid,
 *               name, duration, channel: { name } } ] }
 *  - detail:   GET /api/v1/videos/<uuid>                        -> { privacy: { id }, duration,
 *               streamingPlaylists: [ { type: 1, playlistUrl } ], files: [ { resolution: { id },
 *               fileUrl, mimeType } ] }
 *  - media:    playlistUrl and fileUrl on the instance's media host; the mp4 answer was
 *               byte-verified (HTTP 206, ftyp box, 65536 bytes).
 * No third-party code is copied; only the public API/field contract is consumed.
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.serialization.json.JsonObject
import java.time.Instant

internal class FramatubeNativeAdapter : NativeVideoProviderAdapter {
    override val provider: NativeVideoProvider = NativeVideoProvider.FRAMATUBE
    private val policy = NativeProviderPolicies.forProvider(provider)

    override suspend fun loadCatalog(
        fetcher: RecipePageFetcher,
        now: Instant,
    ): NativeCatalogResult =
        catalogCall {
            val raw =
                fetcher.fetchSuspending(
                    provider.recipeId,
                    policy.allowedPageUrl(CATALOG_URL) ?: throw RecipePageInvalidException(),
                )
            NativeCatalogResult.Loaded(parseFramatubeCatalogPage(raw))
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
            if (!isValidFramatubeUuid(id)) {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            }
            val detailUrl =
                policy.allowedPageUrl("$API_BASE/videos/$id")
                    ?: return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            val raw = fetcher.fetchSuspending(provider.recipeId, detailUrl)
            val root = parseNativeJsonObject(raw) ?: return@playbackCall invalid()
            if (root.stringField("uuid") != id) return@playbackCall invalid()
            val privacy = (root["privacy"] as? JsonObject)?.numberIntField("id") ?: return@playbackCall invalid()
            if (privacy != PUBLIC_PRIVACY_ID) {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.NOT_PUBLIC)
            }
            val playlists = root.arrayField("streamingPlaylists").orEmpty()
            val playlistUrl =
                playlists
                    .asSequence()
                    .mapNotNull { it as? JsonObject }
                    .filter { (it.numberIntField("type") ?: -1) == HLS_PLAYLIST_TYPE }
                    .mapNotNull { it.stringField("playlistUrl") }
                    .firstOrNull { playlist -> policy.allowedPlaybackUrl(playlist) != null }
            if (playlistUrl != null) {
                return@playbackCall NativePlaybackResolution.Ready(
                    provider = provider,
                    input = title,
                    mediaUrl = playlistUrl,
                    format = NativeVideoFormat.HLS_TS,
                    isLive = false,
                )
            }
            val fileUrl =
                root
                    .arrayField("files")
                    .orEmpty()
                    .asSequence()
                    .mapNotNull { it as? JsonObject }
                    .mapNotNull { file ->
                        val url = file.stringField("fileUrl") ?: return@mapNotNull null
                        val resolution = (file["resolution"] as? JsonObject)?.numberIntField("id") ?: -1
                        url to resolution
                    }.filter { (url, _) -> policy.allowedPlaybackUrl(url) != null && url.substringBefore('?').endsWith(".mp4") }
                    .maxByOrNull { (_, resolution) -> resolution }
                    ?.first
            if (fileUrl == null) {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE)
            }
            NativePlaybackResolution.Ready(
                provider = provider,
                input = title,
                mediaUrl = fileUrl,
                format = NativeVideoFormat.PROGRESSIVE_MP4,
                isLive = false,
            )
        }

    private fun unsupported() = NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT)

    private fun invalid() = NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE)

    private companion object {
        const val API_BASE = "https://framatube.org/api/v1"
        const val CATALOG_QUERY = "search=peertube"
        const val CATALOG_COUNT = 25
        const val CATALOG_URL = "$API_BASE/search/videos?$CATALOG_QUERY&count=$CATALOG_COUNT&sort=-publishedAt"
        const val PUBLIC_PRIVACY_ID = 1
        const val HLS_PLAYLIST_TYPE = 1
    }
}

internal fun parseFramatubeCatalogPage(raw: String): NativeCatalogPage {
    val provider = NativeVideoProvider.FRAMATUBE
    if (raw.isBlank() || raw.length > MAX_NATIVE_PAGE_CHARS) {
        return NativeCatalogPage(provider, emptyList(), NativeVideoFormat.HLS_TS)
    }
    val root = parseNativeJsonObject(raw) ?: throw RecipePageInvalidException()
    val docs = root.arrayField("data") ?: throw RecipePageInvalidException()
    val records = LinkedHashMap<String, ProviderCatalogRecord>()
    val thumbnails = HashMap<String, String>()
    docs.forEach { element ->
        val doc = element as? JsonObject ?: return@forEach
        val id = doc.stringField("uuid")?.takeIf(::isValidFramatubeUuid) ?: return@forEach
        if (id in records) return@forEach
        val title = cleanText(doc.stringField("name") ?: return@forEach)
        if (title.isBlank()) return@forEach
        val channel = (doc["channel"] as? JsonObject)?.stringField("name").orEmpty()
        val duration = doc.numberIntField("duration") ?: 0
        val record =
            ProviderCatalogRecord(
                recipeId = provider.recipeId,
                stableId = id,
                providerContentId = id,
                kind = ProviderMediaKind.CLIP,
                title = title,
                channelName = channel.ifBlank { CHANNEL_NAME },
                durationSeconds = duration,
                availability = VideoEntryAvailability.PLAYABLE,
                format = VideoEntryFormat.SHORT_CLIP,
            )
        records[id] = record
        NativeArtwork.peerTube(doc, FRAMATUBE_HOST)?.let { thumbnails[record.key] = it }
    }
    return NativeCatalogPage(
        provider = provider,
        records = records.values.toList(),
        mediaFormat = NativeVideoFormat.HLS_TS,
        thumbnails = thumbnails,
    )
}

private const val FRAMATUBE_HOST = "framatube.org"

private const val CHANNEL_NAME = "FramaTube"

private val FRAMATUBE_UUID =
    Regex("""[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}""")

/** A PeerTube video uuid, exactly 36 hex-and-dash characters. */
internal fun isValidFramatubeUuid(raw: String): Boolean = raw.length == 36 && FRAMATUBE_UUID.matches(raw)

internal const val FRAMATUBE_CATALOG_URL =
    "https://framatube.org/api/v1/search/videos?search=peertube&count=25&sort=-publishedAt"
