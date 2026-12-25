/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import io.github.aedev.flow.utils.foldForSearch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Text that can carry title identity from one provider HTML page. */
internal data class ProviderPageEvidence(
    val pageTitle: String?,
    val openGraphTitle: String?,
    val headings: List<String>,
    val structuredNames: List<String>,
    val visibleText: String? = null,
    val selectedEpisodeLabels: List<String> = emptyList(),
    val explicitEpisodePairs: Set<Pair<Int, Int>> = emptySet(),
    val declaredKinds: Set<OnlineMediaKind> = emptySet(),
) {
    val identityCandidates: List<String>
        get() = listOfNotNull(pageTitle, openGraphTitle) + headings + structuredNames

    val observedTitle: String?
        get() = pageTitle ?: openGraphTitle ?: headings.firstOrNull() ?: structuredNames.firstOrNull()
}

internal enum class PageProbeStatus {
    CONFIRMED,
    UNVERIFIED_TEMPLATE,
    NOT_FOUND,
    ERROR,
}

internal data class PageProbeResult(
    val status: PageProbeStatus,
    val evidence: String? = null,
    val detail: String? = null,
)

/**
 * Reads title-bearing HTML fields and classifies a provider page. A 2xx response is never enough on
 * its own: confirmation needs the exact title in the page title, OpenGraph title, heading or
 * JSON-LD title object. Episode confirmation additionally needs a season/episode marker.
 */
internal object OnlineProviderPageClassifier {
    private const val HTTP_OK_MIN = 200
    private const val HTTP_OK_MAX = 299
    private const val MAX_HEADINGS = 3
    private const val MAX_JSON_LD_SCRIPTS = 12
    private const val MAX_JSON_LD_CHARS = 80_000
    private const val MAX_STRUCTURED_NAMES = 8
    private const val MAX_EVIDENCE_CHARS = 160
    private const val MAX_VISIBLE_TEXT_CHARS = 20_000
    private const val MAX_SELECTED_OPTIONS = 80
    private const val MAX_OPENING_TAGS = 8_000
    private const val MAX_EMBEDDED_ERRORS = 8

    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }
    private val OptionTag =
        Regex("""<option\b([^>]*)>(.*?)</option>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val OpeningTag = Regex("""<[a-zA-Z][a-zA-Z0-9:-]*\b([^>]*)>""")
    private val QuotedAttributeValue = Regex(""""[^"]*"|'[^']*'""")
    private val BareSelectedAttribute = Regex("""(?:^|\s)selected(?=\s|$)""", RegexOption.IGNORE_CASE)
    private val BareWatchPageAttribute = Regex("""(?:^|\s)data-watch-page(?=\s|$)""", RegexOption.IGNORE_CASE)
    private val EmbeddedError =
        Regex("""(?i)\berror\b\s*[:=]\s*\\?["']([^"'\\]{1,240})\\?["']""")
    private val EpisodeMarkerPatterns =
        listOf(
            Regex("""\bs\s*(\d{1,3})\s*e\s*(\d{1,3})\b"""),
            Regex("""\b(\d{1,3})\s*x\s*(\d{1,3})\b"""),
            Regex("""\bseason\s+(\d{1,3})\s+episode\s+(\d{1,3})\b"""),
        )
    private val SEASON_QUERY_KEYS = setOf("season", "s", "se", "seasonnumber")
    private val EPISODE_QUERY_KEYS = setOf("episode", "e", "ep", "episodenumber")
    private val SERIES_TITLE_TYPES = setOf("tvseries", "tvshow", "tvseason", "tvepisode")
    private val MOVIE_TITLE_TYPES = setOf("movie")
    private val TitleTag =
        Regex("""<title\b[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val MetaTag = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val Attribute = Regex("""([a-zA-Z_:][-a-zA-Z0-9_:.]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""")
    private val HeadingTag =
        Regex("""<h1\b[^>]*>(.*?)</h1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val JsonLdScript =
        Regex(
            """<script\b[^>]*\btype\s*=\s*["']application/ld\+json["'][^>]*>(.*?)</script>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    private val NonVisibleBlocks =
        Regex(
            """<(script|style|noscript|template)\b[^>]*>.*?</\1\s*>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    private val HeadBlock =
        Regex(
            """<head\b[^>]*>.*?</head\s*>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    private val MainBlock =
        Regex(
            """<main\b[^>]*>(.*?)</main\s*>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    private val PageChromeBlock =
        Regex(
            """<(footer|nav|header|aside)\b[^>]*>.*?</\1\s*>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    private val HtmlTag = Regex("""<[^>]+>""")
    private val Whitespace = Regex("""\s+""")
    private val HtmlEntity = Regex("""&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z]+);""")
    private val TITLE_TYPES = setOf("movie", "tvseries", "tvshow", "tvepisode", "tvseason", "creativework")
    private val NAMED_ENTITIES =
        mapOf(
            "amp" to "&",
            "lt" to "<",
            "gt" to ">",
            "quot" to "\"",
            "apos" to "'",
            "nbsp" to " ",
            "ndash" to "-",
            "mdash" to "-",
            "hellip" to "...",
            "lsquo" to "'",
            "rsquo" to "'",
            "ldquo" to "\"",
            "rdquo" to "\"",
        )
    private const val MEDIA_SUBJECT =
        "(?:(?:this|the|that|requested)\\s+){0,2}" +
            "(?:title|movie|film|series|show|episode|video|content|item|media|stream)"
    private const val PAGE_SUBJECT = "(?:(?:this|the|that|requested|error)\\s+){0,2}page"
    private val MEDIA_NOT_FOUND_PATTERNS =
        listOf(
            Regex(
                """\b$MEDIA_SUBJECT\s+""" +
                    """(?:was\s+|is\s+)?(?:not\s+found|not\s+available|unavailable|no\s+longer\s+available|missing)\b""",
            ),
            Regex(
                """\b$MEDIA_SUBJECT\s+""" +
                    """(?:isn\s+t|is\s+not|wasn\s+t|was\s+not)\s+(?:currently\s+)?(?:available|found|listed)\b""",
            ),
            Regex("""\b$MEDIA_SUBJECT\s+(?:does\s+not|doesn\s+t|did\s+not|didn\s+t)\s+exist\b"""),
            Regex(
                """\b$MEDIA_SUBJECT\s+""" +
                    """(?:could\s+not|couldn\s+t|cannot|can\s+t|can\s+not)\s+be\s+(?:found|played|loaded|accessed)\b""",
            ),
            Regex("""\bthis\s+(?:isn\s+t|is\s+not)\s+(?:currently\s+)?available\b"""),
            Regex("""\bthis\s+is\s+(?:currently\s+)?unavailable\b"""),
        )
    private val PAGE_NOT_FOUND_PATTERNS =
        listOf(
            Regex(
                """\b$PAGE_SUBJECT\s+""" +
                    """(?:was\s+|is\s+)?(?:not\s+found|not\s+available|unavailable|no\s+longer\s+available|missing)\b""",
            ),
            Regex(
                """\b$PAGE_SUBJECT\s+""" +
                    """(?:isn\s+t|is\s+not|wasn\s+t|was\s+not)\s+(?:currently\s+)?(?:available|found|listed)\b""",
            ),
            Regex("""\b$PAGE_SUBJECT\s+(?:does\s+not|doesn\s+t)\s+exist\b"""),
            Regex("""\b(?:404|410)\s+(?:not\s+found|error|page\s+not\s+found)\b"""),
            Regex("""\b(?:error|http|status|code)\s+(?:404|410)\b"""),
            Regex("""\bnot\s+found\s+(?:error|page|response)\b"""),
        )
    private val EPISODE_NOT_FOUND_PATTERNS =
        listOf(Regex("""\bno\s+episodes?\s+match(?:es|ing)?\b"""))
    private val STANDALONE_NOT_FOUND_MARKERS = setOf("not found", "404", "410")
    private val CHALLENGE_OR_ERROR_MARKERS =
        listOf(
            "just a moment",
            "checking your browser",
            "making sure you're not a bot",
            "attention required",
            "access denied",
            "forbidden",
            "internal server error",
            "service unavailable",
            "too many requests",
            "captcha",
        )

    fun classifyTitlePage(
        response: OnlineHttpResponse,
        title: String,
        expectedKind: OnlineMediaKind? = null,
    ): PageProbeResult {
        val statusResult = statusVerdict(response.statusCode)
        if (statusResult != null) return statusResult
        if (response.statusCode !in HTTP_OK_MIN..HTTP_OK_MAX) {
            return PageProbeResult(PageProbeStatus.ERROR, detail = "HTTP ${response.statusCode}")
        }
        val evidence = parseEvidence(response.body)
        val observed = evidence.observedTitle
        val markers = markerTexts(evidence)
        val matched = evidence.identityCandidates.firstOrNull { ProviderText.wordsContain(it, title) }
        val errorText = extractErrorText(response.body)
        val embeddedErrors = extractEmbeddedErrors(response.body)
        val notFound =
            markers.any { containsMediaNotFound(it) || containsPageNotFound(it) } ||
                (matched == null && markers.any(::isStandaloneNotFoundMarker)) ||
                containsMediaNotFound(errorText) ||
                containsPageNotFound(errorText) ||
                containsMediaNotFound(embeddedErrors) ||
                containsPageNotFound(embeddedErrors)
        if (notFound) {
            return PageProbeResult(
                PageProbeStatus.NOT_FOUND,
                evidence = display(observed),
                detail = "Provider reported the title missing",
            )
        }
        if (markers.any { ProviderText.containsAnyMarker(it, CHALLENGE_OR_ERROR_MARKERS) }) {
            return PageProbeResult(
                PageProbeStatus.ERROR,
                evidence = display(observed),
                detail = "Provider returned a challenge or error page",
            )
        }
        if (expectedKind != null && evidence.declaredKinds.isNotEmpty() && expectedKind !in evidence.declaredKinds) {
            return PageProbeResult(
                PageProbeStatus.UNVERIFIED_TEMPLATE,
                evidence = display(matched ?: observed),
                detail = "Page describes a different content kind",
            )
        }
        if (matched != null) {
            return PageProbeResult(PageProbeStatus.CONFIRMED, evidence = display(matched))
        }
        return PageProbeResult(
            PageProbeStatus.UNVERIFIED_TEMPLATE,
            evidence = display(observed),
            detail = "Page did not confirm the title identity",
        )
    }

    fun classifyEpisodePage(
        response: OnlineHttpResponse,
        title: String,
        request: OnlineEpisodeRequest,
    ): PageProbeResult {
        val statusResult = statusVerdict(response.statusCode)
        if (statusResult != null) return statusResult
        if (response.statusCode !in HTTP_OK_MIN..HTTP_OK_MAX) {
            return PageProbeResult(PageProbeStatus.ERROR, detail = "HTTP ${response.statusCode}")
        }
        val evidence = parseEvidence(response.body)
        val markers = markerTexts(evidence)
        val titleMatched = evidence.identityCandidates.firstOrNull { ProviderText.wordsContain(it, title) }
        val markerMatched = evidence.identityCandidates.firstOrNull { hasEpisodeMarker(it, request) }
        val selectedMarker = evidence.selectedEpisodeLabels.firstOrNull { hasEpisodeMarker(it, request) }
        val requestPair = request.season to request.episode
        val explicitPairs = evidence.explicitEpisodePairs
        val selectedMismatch = explicitPairs.isNotEmpty() && requestPair !in explicitPairs
        val selectedConfirmed = requestPair in explicitPairs || selectedMarker != null
        val errorText = extractErrorText(response.body)
        val embeddedErrors = extractEmbeddedErrors(response.body)
        val notFound =
            selectedMismatch ||
                markers.any { containsMediaNotFound(it) || containsEpisodePageNotFound(it) } ||
                (titleMatched == null && markers.any(::isStandaloneNotFoundMarker)) ||
                containsMediaNotFound(errorText) ||
                containsEpisodePageNotFound(errorText) ||
                containsMediaNotFound(embeddedErrors) ||
                containsEpisodePageNotFound(embeddedErrors)
        if (notFound) {
            return PageProbeResult(
                PageProbeStatus.NOT_FOUND,
                evidence = display(evidence.observedTitle),
                detail =
                    if (selectedMismatch) {
                        "Provider page shows a different season or episode"
                    } else {
                        "Provider reported the episode missing"
                    },
            )
        }
        if (markers.any { ProviderText.containsAnyMarker(it, CHALLENGE_OR_ERROR_MARKERS) }) {
            return PageProbeResult(
                PageProbeStatus.ERROR,
                evidence = display(evidence.observedTitle),
                detail = "Provider returned a challenge or error page",
            )
        }
        if (evidence.declaredKinds.isNotEmpty() && OnlineMediaKind.SERIES !in evidence.declaredKinds) {
            return PageProbeResult(
                PageProbeStatus.UNVERIFIED_TEMPLATE,
                evidence = display(titleMatched ?: evidence.observedTitle),
                detail = "Page describes a different content kind",
            )
        }
        val confirmedEpisode = titleMatched != null && (markerMatched != null || selectedConfirmed)
        if (confirmedEpisode) {
            val both =
                evidence.identityCandidates.firstOrNull {
                    ProviderText.wordsContain(it, title) && hasEpisodeMarker(it, request)
                } ?: markerMatched
            val confirmedEvidence =
                both ?: selectedMarker ?: "S${request.season}E${request.episode}"
            return PageProbeResult(PageProbeStatus.CONFIRMED, evidence = display(confirmedEvidence))
        }
        return when {
            titleMatched != null -> {
                PageProbeResult(
                    PageProbeStatus.UNVERIFIED_TEMPLATE,
                    evidence = display(titleMatched),
                    detail = "Series page confirmed, but the requested season and episode were not confirmed",
                )
            }

            markerMatched != null || selectedMarker != null -> {
                PageProbeResult(
                    PageProbeStatus.UNVERIFIED_TEMPLATE,
                    evidence = display(markerMatched ?: selectedMarker),
                    detail = "Episode marker found, but the series title was not confirmed",
                )
            }

            else -> {
                PageProbeResult(
                    PageProbeStatus.UNVERIFIED_TEMPLATE,
                    evidence = display(evidence.observedTitle),
                    detail = "Page did not confirm the requested episode",
                )
            }
        }
    }

    fun parseEvidence(html: String): ProviderPageEvidence {
        val pageTitle =
            TitleTag
                .find(html)
                ?.groupValues
                ?.get(1)
                ?.let(::cleanText)
        val openGraphTitle = extractMetaTitle(html, "og:title") ?: extractMetaTitle(html, "twitter:title")
        val headings =
            HeadingTag
                .findAll(html)
                .take(MAX_HEADINGS)
                .mapNotNull { cleanText(it.groupValues[1]) }
                .toList()
        val structured = extractStructuredFacts(html)
        val selection = extractSelectionEvidence(html)
        val visibleText = extractVisibleText(html)
        return ProviderPageEvidence(
            pageTitle = pageTitle,
            openGraphTitle = openGraphTitle,
            headings = headings,
            structuredNames = structured.names,
            visibleText = visibleText,
            selectedEpisodeLabels = selection.labels,
            explicitEpisodePairs = structured.pairs + selection.pairs,
            declaredKinds = structured.kinds + selection.kinds,
        )
    }

    private fun extractSelectionEvidence(html: String): SelectionEvidence {
        val labels = ArrayList<String>()
        val pairs = LinkedHashSet<Pair<Int, Int>>()
        val kinds = LinkedHashSet<OnlineMediaKind>()
        var selectedOptions = 0
        for (match in OptionTag.findAll(html)) {
            if (selectedOptions >= MAX_SELECTED_OPTIONS) break
            val attrsText = match.groupValues[1]
            val attrs = parseAttributes(attrsText)
            if (!hasSelectedFlag(attrsText, attrs)) continue
            val text = cleanText(match.groupValues[2]) ?: continue
            selectedOptions++
            labels += text
            pairs += parseEpisodeMarkers(text)
        }
        var tags = 0
        for (match in OpeningTag.findAll(html)) {
            if (tags >= MAX_OPENING_TAGS) break
            tags++
            val attrsText = match.groupValues[1]
            val attrs = parseAttributes(attrsText)
            val unquotedAttrs = QuotedAttributeValue.replace(attrsText, " ")
            val watchPage =
                attrs.containsKey("data-watch-page") ||
                    BareWatchPageAttribute.containsMatchIn(unquotedAttrs)
            val selected =
                hasSelectedFlag(attrsText, attrs) ||
                    attrs["aria-current"].equals("true", ignoreCase = true) ||
                    attrs["class"]
                        ?.split(Whitespace)
                        ?.any { token ->
                            token.equals("selected", ignoreCase = true) ||
                                token.equals("is-active", ignoreCase = true) ||
                                token.equals("is-selected", ignoreCase = true)
                        } == true
            val season = attrs["data-season"]?.toIntOrNull()
            val episode = attrs["data-episode"]?.toIntOrNull()
            val hasWatchAttrs = season != null && episode != null
            if ((watchPage || selected) && season != null && episode != null && season >= 0 && episode >= 1) {
                pairs += season to episode
                labels += "S${season}E${episode}"
            }
            if (selected) {
                val href = attrs["data-navigation-href"] ?: attrs["href"]
                val pair = href?.let(::pairFromHref)
                if (pair != null) {
                    pairs += pair
                    labels += "S${pair.first}E${pair.second}"
                }
            }
            val dataType = attrs["data-type"]?.lowercase()
            if (dataType != null && (watchPage || hasWatchAttrs)) {
                when (dataType) {
                    "tv", "series", "tvseries", "show" -> kinds += OnlineMediaKind.SERIES
                    "movie", "film" -> kinds += OnlineMediaKind.MOVIE
                }
            }
        }
        return SelectionEvidence(labels.distinct().take(MAX_SELECTED_OPTIONS), pairs, kinds)
    }

    private fun parseAttributes(text: String): Map<String, String> {
        val attrs = LinkedHashMap<String, String>()
        for (attribute in Attribute.findAll(text)) {
            val name = attribute.groupValues[1].lowercase()
            val value =
                attribute.groupValues[2]
                    .ifEmpty { attribute.groupValues[3] }
                    .ifEmpty { attribute.groupValues[4] }
            if (name !in attrs) attrs[name] = value
        }
        return attrs
    }

    private fun hasSelectedFlag(
        attrsText: String,
        attrs: Map<String, String>,
    ): Boolean {
        if (attrs.keys.any { it.equals("selected", ignoreCase = true) }) return true
        val unquoted = QuotedAttributeValue.replace(attrsText, " ")
        return BareSelectedAttribute.containsMatchIn(unquoted)
    }

    private fun pairFromHref(raw: String): Pair<Int, Int>? {
        val decoded = raw.replace("&amp;", "&").replace("&#38;", "&")
        val queryStart = decoded.indexOf('?')
        if (queryStart < 0) return null
        val query = decoded.substring(queryStart + 1).substringBefore('#')
        var season: Int? = null
        var episode: Int? = null
        for (part in query.split('&')) {
            val key = part.substringBefore('=').trim().lowercase()
            val value = part.substringAfter('=', "").trim().toIntOrNull() ?: continue
            when {
                key in SEASON_QUERY_KEYS && season == null -> season = value
                key in EPISODE_QUERY_KEYS && episode == null -> episode = value
            }
        }
        return if (season != null && episode != null && season >= 0 && episode >= 1) season to episode else null
    }

    private fun parseEpisodeMarkers(text: String): Set<Pair<Int, Int>> {
        val normalized = ProviderText.normalized(text)
        if (normalized.isEmpty()) return emptySet()
        val pairs = LinkedHashSet<Pair<Int, Int>>()
        for (pattern in EpisodeMarkerPatterns) {
            for (match in pattern.findAll(normalized)) {
                val season = match.groupValues[1].toIntOrNull() ?: continue
                val episode = match.groupValues[2].toIntOrNull() ?: continue
                if (season >= 0 && episode >= 1) pairs += season to episode
            }
        }
        return pairs
    }

    private fun extractEmbeddedErrors(html: String): String? {
        val errors =
            EmbeddedError
                .findAll(html)
                .mapNotNull { it.groupValues[1].trim().takeIf(String::isNotEmpty) }
                .take(MAX_EMBEDDED_ERRORS)
                .toList()
        return errors.takeIf { it.isNotEmpty() }?.joinToString(" ")
    }

    private fun extractVisibleText(html: String): String? {
        val cleaned = cleanText(NonVisibleBlocks.replace(html, " ")) ?: return null
        return if (cleaned.length <= MAX_VISIBLE_TEXT_CHARS) cleaned else cleaned.take(MAX_VISIBLE_TEXT_CHARS)
    }

    private fun extractErrorText(html: String): String? {
        val withoutHead = HeadBlock.replace(html, " ")
        val mains =
            MainBlock
                .findAll(withoutHead)
                .map { it.groupValues[1] }
                .filter { it.isNotBlank() }
                .toList()
        val content =
            if (mains.isNotEmpty()) {
                mains.joinToString(" ")
            } else {
                PageChromeBlock.replace(withoutHead, " ")
            }
        return extractVisibleText(content)
    }

    private fun statusVerdict(statusCode: Int): PageProbeResult? =
        when {
            statusCode in HTTP_OK_MIN..HTTP_OK_MAX -> {
                null
            }

            statusCode == 404 || statusCode == 410 -> {
                PageProbeResult(PageProbeStatus.NOT_FOUND, detail = "HTTP $statusCode")
            }

            statusCode in 300..399 -> {
                PageProbeResult(PageProbeStatus.UNVERIFIED_TEMPLATE, detail = "HTTP $statusCode redirect not followed")
            }

            else -> {
                PageProbeResult(PageProbeStatus.ERROR, detail = "HTTP $statusCode")
            }
        }

    private fun markerTexts(evidence: ProviderPageEvidence): List<String> =
        (listOfNotNull(evidence.pageTitle, evidence.openGraphTitle) + evidence.headings).distinct()

    private fun containsMediaNotFound(text: String?): Boolean = matchesAnyPattern(text, MEDIA_NOT_FOUND_PATTERNS)

    private fun containsPageNotFound(text: String?): Boolean = matchesAnyPattern(text, PAGE_NOT_FOUND_PATTERNS)

    private fun containsEpisodePageNotFound(text: String?): Boolean =
        containsPageNotFound(text) || matchesAnyPattern(text, EPISODE_NOT_FOUND_PATTERNS)

    private fun matchesAnyPattern(
        text: String?,
        patterns: List<Regex>,
    ): Boolean {
        if (text.isNullOrBlank()) return false
        val normalized = ProviderText.normalized(text)
        if (normalized.isEmpty()) return false
        return patterns.any { it.containsMatchIn(normalized) }
    }

    private fun isStandaloneNotFoundMarker(text: String): Boolean = ProviderText.normalized(text) in STANDALONE_NOT_FOUND_MARKERS

    private fun hasEpisodeMarker(
        text: String,
        request: OnlineEpisodeRequest,
    ): Boolean = parseEpisodeMarkers(text).contains(request.season to request.episode)

    private fun extractMetaTitle(
        html: String,
        wanted: String,
    ): String? {
        for (tag in MetaTag.findAll(html)) {
            var property: String? = null
            var content: String? = null
            for (attribute in Attribute.findAll(tag.value)) {
                val name = attribute.groupValues[1].lowercase()
                val value =
                    attribute.groupValues[2]
                        .ifEmpty { attribute.groupValues[3] }
                        .ifEmpty { attribute.groupValues[4] }
                when (name) {
                    "property", "name", "itemprop" -> property = value.lowercase()
                    "content" -> content = value
                }
            }
            if (property == wanted && !content.isNullOrBlank()) return cleanText(content)
        }
        return null
    }

    private fun extractStructuredFacts(html: String): StructuredFacts {
        val names = ArrayList<String>()
        val pairs = LinkedHashSet<Pair<Int, Int>>()
        val kinds = LinkedHashSet<OnlineMediaKind>()
        JsonLdScript.findAll(html).take(MAX_JSON_LD_SCRIPTS).forEach { match ->
            val raw = match.groupValues[1].trim()
            if (raw.isEmpty() || raw.length > MAX_JSON_LD_CHARS) return@forEach
            val element = runCatching { json.parseToJsonElement(raw) }.getOrNull() ?: return@forEach
            collectStructuredFacts(element, names, pairs, kinds)
        }
        return StructuredFacts(names.distinct().take(MAX_STRUCTURED_NAMES), pairs, kinds)
    }

    private fun collectStructuredFacts(
        element: JsonElement,
        names: MutableList<String>,
        pairs: MutableSet<Pair<Int, Int>>,
        kinds: MutableSet<OnlineMediaKind>,
    ) {
        when (element) {
            is JsonObject -> {
                val types = typeNames(element["@type"])
                val typeSet = types.toSet()
                if (types.any { it in TITLE_TYPES }) {
                    val name = (element["name"] as? JsonPrimitive)?.contentOrNull?.trim()
                    if (!name.isNullOrEmpty()) cleanText(name)?.let(names::add)
                    if (typeSet.any { it in SERIES_TITLE_TYPES }) kinds += OnlineMediaKind.SERIES
                    if (typeSet.any { it in MOVIE_TITLE_TYPES }) kinds += OnlineMediaKind.MOVIE
                    if ("tvepisode" in typeSet) {
                        val episode = jsonInt(element["episodeNumber"])
                        val season =
                            jsonInt(element["seasonNumber"]) ?:
                                jsonInt((element["partOfSeason"] as? JsonObject)?.get("seasonNumber"))
                        if (season != null && episode != null && season >= 0 && episode >= 1) {
                            pairs += season to episode
                        }
                    }
                }
                element.values.forEach { collectStructuredFacts(it, names, pairs, kinds) }
            }

            is JsonArray -> {
                element.forEach { collectStructuredFacts(it, names, pairs, kinds) }
            }

            else -> {}
        }
    }

    private fun jsonInt(element: JsonElement?): Int? =
        when (element) {
            is JsonPrimitive -> element.contentOrNull?.trim()?.toIntOrNull()
            else -> null
        }

    private data class SelectionEvidence(
        val labels: List<String> = emptyList(),
        val pairs: Set<Pair<Int, Int>> = emptySet(),
        val kinds: Set<OnlineMediaKind> = emptySet(),
    )

    private data class StructuredFacts(
        val names: List<String>,
        val pairs: Set<Pair<Int, Int>>,
        val kinds: Set<OnlineMediaKind>,
    )

    private fun typeNames(element: JsonElement?): List<String> =
        when (element) {
            is JsonPrimitive -> {
                listOfNotNull(element.contentOrNull?.lowercase())
            }

            is JsonArray -> {
                element.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.lowercase() }
            }

            else -> {
                emptyList()
            }
        }

    private fun cleanText(raw: String): String? {
        val stripped = HtmlTag.replace(raw, " ")
        val decoded = decodeHtmlEntities(stripped)
        val cleaned = Whitespace.replace(decoded, " ").trim()
        return cleaned.takeIf { it.isNotEmpty() }
    }

    private fun decodeHtmlEntities(text: String): String =
        HtmlEntity.replace(text) { match ->
            val entity = match.groupValues[1]
            when {
                entity.startsWith("#x", ignoreCase = true) -> {
                    entity.substring(2).toIntOrNull(16)?.let(::codePointText) ?: match.value
                }

                entity.startsWith("#") -> {
                    entity.substring(1).toIntOrNull()?.let(::codePointText) ?: match.value
                }

                else -> {
                    NAMED_ENTITIES[entity.lowercase()] ?: match.value
                }
            }
        }

    private fun codePointText(codePoint: Int): String =
        if (codePoint in 0..0x10FFFF && codePoint !in 0xD800..0xDFFF) {
            String(Character.toChars(codePoint))
        } else {
            ""
        }

    private fun display(text: String?): String? {
        val cleaned = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return if (cleaned.length <= MAX_EVIDENCE_CHARS) cleaned else cleaned.take(MAX_EVIDENCE_CHARS - 3) + "..."
    }
}

/** Word-aware matching shared by provider evidence and episode markers. */
internal object ProviderText {
    private val NonAlphanumeric = Regex("""[^\p{L}\p{N}]+""")

    fun normalized(text: String): String = text.foldForSearch().replace(NonAlphanumeric, " ").trim()

    fun wordsContain(
        haystack: String,
        needle: String,
    ): Boolean {
        val hay = normalized(haystack)
        val target = normalized(needle)
        if (hay.isEmpty() || target.isEmpty()) return false
        return " $hay ".contains(" $target ")
    }

    fun containsAnyMarker(
        text: String,
        markers: List<String>,
    ): Boolean = markers.any { wordsContain(text, it) }
}
