/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.Instant

internal class ArteNativeAdapter : NativeVideoProviderAdapter {
    override val provider: NativeVideoProvider = NativeVideoProvider.ARTE
    private val policy = NativeProviderPolicies.forProvider(provider)

    override suspend fun loadCatalog(
        fetcher: RecipePageFetcher,
        now: Instant,
    ): NativeCatalogResult =
        catalogCall {
            val html = fetcher.fetchSuspending(provider.recipeId, INDEX_URL)
            NativeCatalogResult.Loaded(parseArteCatalogPage(html))
        }

    override suspend fun resolvePlayback(
        fetcher: RecipePageFetcher,
        input: VideoRecipeInput,
        now: Instant,
    ): NativePlaybackResolution =
        playbackCall {
            val title = input as? VideoRecipeInput.Title ?: return@playbackCall unsupported()
            if (title.category != VideoBrowseCategory.MOVIES) return@playbackCall unsupported()
            val programId = title.titleId
            if (!PROGRAM_ID.matches(programId)) {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            }
            val configUrl =
                policy.allowedPageUrl("https://api.arte.tv/api/player/v2/config/en/$programId")
                    ?: return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID)
            val body = fetcher.fetchSuspending(provider.recipeId, configUrl)
            val root =
                parseNativeJsonObject(body)
                    ?: return@playbackCall invalid()
            val data = root.objectField("data") ?: return@playbackCall invalid()
            val attributes = data.objectField("attributes") ?: return@playbackCall invalid()
            val metadata = attributes.objectField("metadata") ?: return@playbackCall invalid()
            val providerId = metadata.stringField("providerId")?.trim().orEmpty()
            if (!PROGRAM_ID.matches(providerId)) return@playbackCall invalid()
            if (!arteIdentityMatches(programId, providerId, data, metadata, attributes)) {
                return@playbackCall invalid()
            }

            val restriction = attributes.objectField("restriction") ?: return@playbackCall invalid()
            if (restriction.boolField("allowEmbed") != true) {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.EMBED_NOT_ALLOWED)
            }
            val geoblocking = restriction.objectField("geoblocking")
            if (geoblocking?.boolField("restrictedArea") != false) {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.GEO_RESTRICTED)
            }
            val age =
                restriction
                    .stringField("ageRestriction")
                    ?.trim()
                    ?.uppercase()
                    .orEmpty()
            if (age.isNotEmpty() && age != "NONE") {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.AGE_RESTRICTED)
            }

            val rights = attributes.objectField("rights")
            val begin = parseOffsetInstant(rights?.stringField("begin"))
            val end = parseOffsetInstant(rights?.stringField("end"))
            if (begin == null || end == null || now.isBefore(begin) || now.isAfter(end)) {
                return@playbackCall NativePlaybackResolution.Failed(NativePlaybackFailure.RIGHTS_WINDOW_CLOSED)
            }

            val streamUrl =
                attributes
                    .arrayField("streams")
                    ?.asSequence()
                    ?.mapNotNull { element -> (element as? JsonObject)?.stringField("url") }
                    ?.mapNotNull(policy::allowedPlaybackUrl)
                    ?.firstOrNull { allowed -> allowed.substringBefore('?').endsWith(".m3u8") }
                    ?: return@playbackCall invalid()
            NativePlaybackResolution.Ready(
                provider = provider,
                input = title,
                mediaUrl = streamUrl,
                format = NativeVideoFormat.HLS_FMP4,
                isLive = false,
                ephemeralUrl = true,
            )
        }

    private fun arteIdentityMatches(
        requestedId: String,
        providerId: String,
        data: JsonObject,
        metadata: JsonObject,
        attributes: JsonObject,
    ): Boolean {
        val dataId = data.stringField("id")?.trim().orEmpty()
        val language = metadata.stringField("language")?.trim()
        val dataIdMatches =
            dataId == providerId ||
                (language != null && LANGUAGE.matches(language) && dataId == "${providerId}_$language")
        if (!dataIdMatches) return false
        val linkUrl = metadata.objectField("link")?.stringField("url")
        if (linkUrl != null && !isConsistentArteLink(linkUrl, providerId)) return false
        if (requestedId == providerId) return true
        if (!COLLECTION_ID.matches(requestedId)) return false
        val collections =
            listOfNotNull(
                associatedCollections(
                    attributes.objectField("stat")?.objectField("push")?.arrayField("associatedCollections"),
                ),
                associatedCollections(
                    attributes.objectField("serverSideTracking")?.arrayField("associatedCollections"),
                ),
            )
        return collections.isNotEmpty() && collections.all { requestedId in it }
    }

    private fun associatedCollections(array: JsonArray?): Set<String>? =
        array
            ?.mapNotNull { element ->
                val primitive = element as? JsonPrimitive ?: return@mapNotNull null
                if (primitive is JsonNull || !primitive.isString) null else primitive.content
            }?.toSet()

    private fun isConsistentArteLink(
        rawUrl: String,
        providerId: String,
    ): Boolean {
        val url = rawUrl.toHttpUrlOrNull() ?: return false
        if (url.scheme != "https" || url.port != 443 || !url.username.isEmpty() || !url.password.isEmpty()) {
            return false
        }
        if (url.host != "www.arte.tv" || url.query != null) return false
        val match = PROGRAM_LINK_PATH.matchEntire(url.encodedPath) ?: return false
        if (match.groupValues[1] != providerId) return false
        return ArtePatterns.ALLOWED_PROGRAM_PATH.matches(match.groupValues[2])
    }

    private fun unsupported() = NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT)

    private fun invalid() = NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE)

    private companion object {
        const val INDEX_URL = "https://www.arte.tv/en/"
        const val CHANNEL_NAME = "ARTE"
        val PROGRAM_ID = Regex("""[A-Za-z0-9]{2,12}(?:-[A-Za-z0-9]{1,12}){1,2}""")
        val COLLECTION_ID = Regex("""RC-[0-9]{4,8}""")
        val LANGUAGE = Regex("""[a-z]{2}""")
        val PROGRAM_LINK_PATH = Regex("""/en/videos/([A-Za-z0-9-]{3,40})/([a-z0-9-]{2,120})/""")
    }
}

internal fun parseArteCatalogPage(html: String): NativeCatalogPage {
    val provider = NativeVideoProvider.ARTE
    if (html.isBlank() || html.length > MAX_NATIVE_PAGE_CHARS) {
        return NativeCatalogPage(provider, emptyList(), NativeVideoFormat.HLS_FMP4)
    }
    val policy = NativeProviderPolicies.forProvider(provider)
    val candidates = LinkedHashMap<String, ArteCatalogCandidate>()
    ArtePatterns.ANCHOR.findAll(html).forEach { match ->
        val attrs = match.groupValues[1]
        val inner = match.groupValues[2]
        val hrefMatch = ArtePatterns.VIDEO_HREF.find(attrs) ?: return@forEach
        val path = hrefMatch.groupValues[1]
        val programId = hrefMatch.groupValues[2]
        val slug = hrefMatch.groupValues[3]
        if (!ArtePatterns.PROGRAM_ID.matches(programId)) return@forEach
        if (!ArtePatterns.ALLOWED_PROGRAM_PATH.matches(slug)) return@forEach
        if (policy.allowedPageUrl("https://www.arte.tv$path") == null) return@forEach
        val candidate = extractArteTitle(attrs, inner) ?: return@forEach
        val duration =
            ArtePatterns.DURATION
                .find(cleanText(inner))
                ?.groupValues
                ?.get(1)
                ?.toIntOrNull()
                ?.let { minutes -> minutes * 60 }
                ?: 0
        val previous = candidates[programId]
        if (previous == null || candidate.second > previous.priority) {
            candidates[programId] =
                ArteCatalogCandidate(
                    title = candidate.first,
                    priority = candidate.second,
                    durationSeconds = duration,
                )
        } else if (previous.durationSeconds == 0 && duration > 0) {
            candidates[programId] = previous.copy(durationSeconds = duration)
        }
    }
    val records =
        candidates.map { (programId, candidate) ->
            ProviderCatalogRecord(
                recipeId = provider.recipeId,
                stableId = programId,
                providerContentId = programId,
                kind = ProviderMediaKind.FILM,
                title = candidate.title,
                channelName = ArtePatterns.CHANNEL_NAME,
                durationSeconds = candidate.durationSeconds,
                availability = VideoEntryAvailability.PLAYABLE,
                format = VideoEntryFormat.ORIGINAL_VOD,
            )
        }
    return NativeCatalogPage(
        provider = provider,
        records = records,
        mediaFormat = NativeVideoFormat.HLS_FMP4,
    )
}

private data class ArteCatalogCandidate(
    val title: String,
    val priority: Int,
    val durationSeconds: Int,
)

private fun extractArteTitle(
    attrs: String,
    inner: String,
): Pair<String, Int>? {
    ArtePatterns.HEADING.find(inner)?.groupValues?.get(1)?.let { heading ->
        val title = cleanText(heading)
        if (isUsableArteTitle(title)) return title to 3
    }
    ArtePatterns.ARIA.find(attrs)?.groupValues?.get(1)?.let { aria ->
        val title = cleanText(aria).removePrefix("Watch ").removeSuffix(".").trim()
        if (isUsableArteTitle(title)) return title to 2
    }
    val text = cleanText(inner)
    if (isUsableArteTitle(text) && text.length <= 120) return text to 1
    return null
}

private fun isUsableArteTitle(title: String): Boolean {
    if (title.isBlank() || title.length > 160) return false
    val normalized = title.trim().lowercase()
    if (normalized == "watch" || normalized in ARTE_GENERIC_LABELS) return false
    return !ArtePatterns.GENERIC_LABEL.matches(title)
}

private val ARTE_GENERIC_LABELS =
    setOf(
        "documentary",
        "documentaries",
        "series",
        "concert",
        "concerts",
        "film",
        "films",
        "movie",
        "movies",
        "episode",
        "episodes",
        "clip",
        "clips",
        "show",
        "shows",
        "magazine",
        "report",
        "feature",
        "short",
        "shorts",
        "live",
        "trailer",
        "watch",
        "watch now",
    )

private object ArtePatterns {
    const val CHANNEL_NAME = "ARTE"
    val PROGRAM_ID = Regex("""[A-Za-z0-9]{2,12}(?:-[A-Za-z0-9]{1,12}){1,2}""")
    val ANCHOR =
        Regex("""<a\b([^>]*)>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    val VIDEO_HREF =
        Regex(
            """\bhref\s*=\s*["'](/en/videos/([A-Za-z0-9-]{3,40})/([a-z0-9-]{2,120})/)["']""",
            RegexOption.IGNORE_CASE,
        )
    val ALLOWED_PROGRAM_PATH = Regex("""[a-z0-9][a-z0-9-]{1,119}""")
    val HEADING =
        Regex("""<h[1-4]\b[^>]*>(.*?)</h[1-4]>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    val ARIA = Regex("""\baria-label\s*=\s*$QUOTED_ATTRIBUTE_VALUE""", RegexOption.IGNORE_CASE)
    val DURATION = Regex("""\b([0-9]{1,3})\s*min\b""", RegexOption.IGNORE_CASE)
    val GENERIC_LABEL =
        Regex(
            """(?:documentary|series|concert|film|movie|episode|clip|show|magazine|report|feature|short|live|trailer|watch)\s*(?:[-|:]\s*[0-9]{1,3}\s*min)?|[0-9]{1,3}\s*min""",
            RegexOption.IGNORE_CASE,
        )
}
