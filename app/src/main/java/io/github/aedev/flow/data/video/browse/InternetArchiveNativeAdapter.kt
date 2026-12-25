/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import java.time.Instant

internal class InternetArchiveNativeAdapter : NativeVideoProviderAdapter {
    override val provider: NativeVideoProvider = NativeVideoProvider.INTERNET_ARCHIVE
    private val policy = NativeProviderPolicies.forProvider(provider)

    override suspend fun loadCatalog(
        fetcher: RecipePageFetcher,
        now: Instant,
    ): NativeCatalogResult =
        catalogCall {
            val raw = fetcher.fetchSuspending(provider.recipeId, SEARCH_URL)
            NativeCatalogResult.Loaded(parseInternetArchiveCatalogPage(raw))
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
            if (!isValidInternetArchiveId(id)) {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            }
            val metadataUrl =
                policy.allowedPageUrl("https://archive.org/metadata/$id")
                    ?: return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            val raw = fetcher.fetchSuspending(provider.recipeId, metadataUrl)
            val root = parseNativeJsonObject(raw) ?: return@playbackCall invalid()
            val metadata = root.objectField("metadata") ?: return@playbackCall invalid()
            if (metadata.stringField("identifier") != id) return@playbackCall invalid()
            val mediaType = metadata.stringField("mediatype") ?: return@playbackCall invalid()
            if (mediaType != "movies") {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.NOT_PUBLIC)
            }
            if (archiveText(metadata["access-restricted-item"]).equals("true", ignoreCase = true)) {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.NOT_PUBLIC)
            }
            val collections = archiveTextList(metadata["collection"])
            if (PUBLIC_COLLECTION !in collections) {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.LICENSE_NOT_ALLOWED)
            }
            val host = archiveServerHost(root) ?: return@playbackCall invalid()
            val dir = root.stringField("dir") ?: return@playbackCall invalid()
            if (!isValidInternetArchiveDir(dir, id)) return@playbackCall invalid()
            val files = root.arrayField("files") ?: return@playbackCall invalid()
            val name =
                files
                    .asSequence()
                    .mapNotNull { it as? JsonObject }
                    .filter(::isPlayableInternetArchiveMp4)
                    .mapNotNull { it.stringField("name") }
                    .firstOrNull()
                    ?: return@playbackCall invalid()
            val url = archiveFileUrl(host, dir, name) ?: return@playbackCall invalid()
            val allowed = policy.allowedPlaybackUrl(url) ?: return@playbackCall invalid()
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
        const val SEARCH_URL =
            "https://archive.org/advancedsearch.php?q=collection%3Afeature_films+AND+mediatype%3Amovies" +
                "&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=year&fl%5B%5D=creator&rows=50&page=1&output=json"
        const val PUBLIC_COLLECTION = "feature_films"
    }
}

internal fun parseInternetArchiveCatalogPage(raw: String): NativeCatalogPage {
    val provider = NativeVideoProvider.INTERNET_ARCHIVE
    if (raw.isBlank() || raw.length > MAX_NATIVE_PAGE_CHARS) {
        return NativeCatalogPage(provider, emptyList(), NativeVideoFormat.PROGRESSIVE_MP4)
    }
    val root = parseNativeJsonObject(raw) ?: throw RecipePageInvalidException()
    val docs =
        root.objectField("response")?.arrayField("docs")
            ?: throw RecipePageInvalidException()
    val records = LinkedHashMap<String, ProviderCatalogRecord>()
    docs.forEach { element ->
        val doc = element as? JsonObject ?: return@forEach
        val id = doc.stringField("identifier")?.takeIf(::isValidInternetArchiveId) ?: return@forEach
        if (id in records) return@forEach
        val title = cleanText(archiveText(doc["title"]))
        if (title.isBlank()) return@forEach
        val creator = cleanText(archiveText(doc["creator"], ", "))
        val year = cleanText(archiveText(doc["year"]))
        records[id] =
            ProviderCatalogRecord(
                recipeId = provider.recipeId,
                stableId = id,
                providerContentId = id,
                kind = ProviderMediaKind.FILM,
                title = title,
                channelName = creator.ifBlank { CHANNEL_NAME },
                durationSeconds = 0,
                availability = VideoEntryAvailability.PLAYABLE,
                format = VideoEntryFormat.OFFICIAL_FILM,
                aliases = listOfNotNull(year.takeIf { it.isNotBlank() }),
            )
    }
    return NativeCatalogPage(
        provider = provider,
        records = records.values.toList(),
        mediaFormat = NativeVideoFormat.PROGRESSIVE_MP4,
    )
}

private const val CHANNEL_NAME = "Internet Archive"

private val IA_ID_PATTERN = Regex("""[A-Za-z0-9][A-Za-z0-9._-]{0,199}""")
private val IA_SERVER =
    Regex("""(?:ia|dn)[0-9]{1,8}\.(?:us|ca)\.archive\.org""")
private val IA_DIR = Regex("""/[0-9]{1,6}/items/([A-Za-z0-9][A-Za-z0-9._-]{0,199})""")
private val IA_MP4_FORMAT = Regex("""(?i)(mpeg-?4|h\.?264)""")

internal fun isValidInternetArchiveId(raw: String): Boolean =
    raw.length in 1..200 &&
        IA_ID_PATTERN.matches(raw) &&
        !raw.contains("..") &&
        !raw.endsWith(".")

private fun isValidInternetArchiveDir(
    dir: String,
    id: String,
): Boolean {
    val match = IA_DIR.matchEntire(dir) ?: return false
    return match.groupValues[1] == id
}

private fun isValidInternetArchiveFileName(name: String): Boolean {
    if (name.length !in 5..240) return false
    if (!name.endsWith(".mp4", ignoreCase = true)) return false
    if (name.contains("..") || name.contains('/') || name.contains('\\')) return false
    if (name.contains('?') || name.contains('#')) return false
    return name.all { it.isLetterOrDigit() || it in " ._()'!,+&~-" }
}

private fun isPlayableInternetArchiveMp4(file: JsonObject): Boolean {
    val name = file.stringField("name") ?: return false
    if (!isValidInternetArchiveFileName(name)) return false
    if (file.stringField("private")?.equals("true", ignoreCase = true) == true) return false
    val format = file.stringField("format")
    if (!format.isNullOrBlank() && !IA_MP4_FORMAT.containsMatchIn(format)) return false
    return true
}

private fun archiveServerHost(root: JsonObject): String? {
    root.stringField("server")?.takeIf(IA_SERVER::matches)?.let { return it }
    val d1 = root.stringField("d1") ?: return null
    val d2 = root.stringField("d2") ?: return null
    return "$d1.$d2".takeIf(IA_SERVER::matches)
}

private fun archiveFileUrl(
    host: String,
    dir: String,
    name: String,
): String? =
    runCatching {
        HttpUrl
            .Builder()
            .scheme("https")
            .host(host)
            .addPathSegments(dir.trim('/'))
            .addPathSegment(name)
            .build()
            .toString()
    }.getOrNull()

private fun archiveText(
    element: JsonElement?,
    separator: String = " ",
): String =
    when (element) {
        is JsonPrimitive -> {
            if (element is JsonNull) "" else element.content
        }

        is JsonArray -> {
            element
                .mapNotNull { child ->
                    archiveText(child, separator).takeIf { it.isNotBlank() }
                }.joinToString(separator)
        }

        else -> {
            ""
        }
    }

private fun archiveTextList(element: JsonElement?): List<String> =
    when (element) {
        is JsonPrimitive -> {
            if (element is JsonNull) emptyList() else listOf(element.content)
        }

        is JsonArray -> {
            element.flatMap(::archiveTextList)
        }

        else -> {
            emptyList()
        }
    }
