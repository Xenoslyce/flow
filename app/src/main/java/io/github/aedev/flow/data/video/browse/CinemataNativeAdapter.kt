/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.Instant

internal class CinemataNativeAdapter : NativeVideoProviderAdapter {
    override val provider: NativeVideoProvider = NativeVideoProvider.CINEMATA
    private val policy = NativeProviderPolicies.forProvider(provider)

    override suspend fun loadCatalog(
        fetcher: RecipePageFetcher,
        now: Instant,
    ): NativeCatalogResult =
        catalogCall {
            val raw = fetcher.fetchSuspending(provider.recipeId, LISTING_URL)
            NativeCatalogResult.Loaded(parseCinemataCatalogPage(raw))
        }

    override suspend fun resolvePlayback(
        fetcher: RecipePageFetcher,
        input: VideoRecipeInput,
        now: Instant,
    ): NativePlaybackResolution =
        playbackCall {
            val title = input as? VideoRecipeInput.Title ?: return@playbackCall unsupported()
            if (title.category != VideoBrowseCategory.MOVIES) return@playbackCall unsupported()
            val target =
                parseCinemataTarget(title.titleId)
                    ?: return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            val detailUrl =
                policy.allowedPageUrl("https://cinemata.org/api/v1/media/${target.routeId}")
                    ?: return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            val body = fetcher.fetchSuspending(provider.recipeId, detailUrl)
            val detail =
                parseNativeJsonObject(body)
                    ?: return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE)
            val detailUid = detail.stringField("uid")?.lowercase()
            if (detailUid == null || !UID_PATTERN.matches(detailUid)) return@playbackCall invalid()
            if (target.expectedUid != null && detailUid != target.expectedUid) return@playbackCall invalid()
            if (detail.stringField("state") != "public" ||
                detail.stringField("media_type") != "video"
            ) {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.NOT_PUBLIC)
            }
            val license = detail.objectField("license_info")
            if (!isOpenCinemataLicense(license?.stringField("url"))) {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.LICENSE_NOT_ALLOWED)
            }
            val masterFile =
                detail.objectField("hls_info")?.stringField("master_file")
                    ?: return@playbackCall invalid()
            if (!masterFile.startsWith("/media/hls/") || masterFile.contains("..")) return@playbackCall invalid()
            val uidHex = detailUid.replace("-", "")
            if (!masterFile.startsWith("/media/hls/$uidHex/")) return@playbackCall invalid()
            val absolute =
                policy.allowedPlaybackUrl("https://cinemata.org$masterFile")
                    ?: return@playbackCall invalid()
            NativePlaybackResolution.Ready(
                provider = provider,
                input = title,
                mediaUrl = absolute,
                format = NativeVideoFormat.HLS_TS,
                isLive = false,
                ephemeralUrl = true,
            )
        }

    private fun unsupported() = NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT)

    private fun invalid() = NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE)

    private fun parseCinemataTarget(raw: String): CinemataTarget? {
        val separator = raw.indexOf('~')
        if (separator >= 0) {
            if (raw.indexOf('~', separator + 1) >= 0) return null
            val friendly = raw.substring(0, separator)
            val uid = raw.substring(separator + 1).lowercase()
            if (!FRIENDLY_TOKEN.matches(friendly)) return null
            if (!UID_PATTERN.matches(uid)) return null
            return CinemataTarget(routeId = friendly, expectedUid = uid)
        }
        val lower = raw.lowercase()
        if (UID_PATTERN.matches(lower)) {
            return CinemataTarget(routeId = lower, expectedUid = lower)
        }
        if (FRIENDLY_TOKEN.matches(raw)) {
            return CinemataTarget(routeId = raw, expectedUid = null)
        }
        return null
    }

    private data class CinemataTarget(
        val routeId: String,
        val expectedUid: String?,
    )

    private companion object {
        const val LISTING_URL = "https://cinemata.org/api/v1/media?page=1&page_size=24"
        const val CHANNEL_NAME = "Cinemata"
        val UID_PATTERN =
            Regex("""[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}""")
        val FRIENDLY_TOKEN = Regex("""[A-Za-z0-9]{6,64}""")
    }
}

internal fun parseCinemataCatalogPage(raw: String): NativeCatalogPage {
    val provider = NativeVideoProvider.CINEMATA
    if (raw.isBlank() || raw.length > MAX_NATIVE_PAGE_CHARS) {
        return NativeCatalogPage(provider, emptyList(), NativeVideoFormat.HLS_TS)
    }
    val root =
        parseNativeJsonObject(raw)
            ?: throw RecipePageInvalidException()
    val results =
        root.arrayField("results")
            ?: throw RecipePageInvalidException()
    val records = LinkedHashMap<String, ProviderCatalogRecord>()
    val thumbnails = HashMap<String, String>()
    results.forEach { element ->
        val item = element as? JsonObject ?: return@forEach
        if (item.stringField("state") != "public" || item.stringField("media_type") != "video") return@forEach
        val uid = item.stringField("uid")?.lowercase() ?: return@forEach
        if (!CinemataPatterns.UID.matches(uid)) return@forEach
        val friendlyToken = item.stringField("friendly_token")
        if (friendlyToken != null && !CinemataPatterns.FRIENDLY_TOKEN.matches(friendlyToken)) return@forEach
        val stableId =
            if (friendlyToken != null) {
                "$friendlyToken~$uid"
            } else {
                uid
            }
        val title = cleanText(item.stringField("title").orEmpty())
        if (title.isBlank() || stableId in records) return@forEach
        val author = cleanText(item.stringField("author_name").orEmpty()).ifBlank { CinemataPatterns.CHANNEL_NAME }
        val duration = item.numberIntField("duration")?.coerceAtLeast(0) ?: 0
        val record =
            ProviderCatalogRecord(
                recipeId = provider.recipeId,
                stableId = stableId,
                providerContentId = uid,
                kind = ProviderMediaKind.FILM,
                title = title,
                channelName = author,
                durationSeconds = duration,
                availability = VideoEntryAvailability.PLAYABLE,
                format = VideoEntryFormat.ORIGINAL_VOD,
            )
        records[stableId] = record
        NativeArtwork
            .httpsImage(item.stringField("thumbnail_url"), CinemataPatterns.IMAGE_HOSTS)
            ?.let { thumbnails[record.key] = it }
    }
    return NativeCatalogPage(
        provider = provider,
        records = records.values.toList(),
        mediaFormat = NativeVideoFormat.HLS_TS,
        thumbnails = thumbnails,
    )
}

internal fun isOpenCinemataLicense(raw: String?): Boolean {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return false
    val url = text.toHttpUrlOrNull() ?: return false
    if (url.scheme != "https" || url.port != 443 || !url.username.isEmpty() || !url.password.isEmpty()) {
        return false
    }
    if (url.host != "creativecommons.org" && url.host != "www.creativecommons.org") return false
    if (url.query != null) return false
    val path = url.encodedPath.lowercase()
    return CinemataPatterns.OPEN_LICENSE_PREFIXES.any { prefix -> path.startsWith(prefix) }
}

private object CinemataPatterns {
    const val CHANNEL_NAME = "Cinemata"
    val IMAGE_HOSTS = setOf("cinemata.org")
    val UID = Regex("""[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}""")
    val FRIENDLY_TOKEN = Regex("""[A-Za-z0-9]{6,64}""")
    val OPEN_LICENSE_PREFIXES =
        setOf(
            "/licenses/by/",
            "/licenses/by-sa/",
            "/licenses/by-nd/",
            "/licenses/by-nc/",
            "/licenses/by-nc-sa/",
            "/licenses/by-nc-nd/",
            "/publicdomain/zero/",
            "/publicdomain/mark/",
        )
}
