package io.github.aedev.flow.data.video.resolution

import java.net.URI

private data class HtmlTag(
    val name: String,
    val attrs: Map<String, String>,
)

private class BoundedFixtureHtmlScanner(
    private val text: String,
) {
    private val tags = ArrayList<HtmlTag>()
    private var index = 0

    fun scan(): List<HtmlTag> {
        while (index < text.length) {
            val lt = text.indexOf('<', index)
            if (lt < 0) break
            if (text.startsWith("<!--", lt)) {
                val end = text.indexOf("-->", lt + 4)
                index = if (end < 0) text.length else end + 3
                continue
            }
            if (lt + 1 >= text.length) break
            val next = text[lt + 1]
            if (next == '!' || next == '?') {
                val end = text.indexOf('>', lt + 2)
                index = if (end < 0) text.length else end + 1
                continue
            }
            if (next == '/') {
                val end = text.indexOf('>', lt + 2)
                index = if (end < 0) text.length else end + 1
                continue
            }
            if (!next.isLetter()) {
                index = lt + 1
                continue
            }
            val parsed = parseTag(lt) ?: break
            tags.add(parsed.first)
            index = parsed.second
            if (parsed.first.name == "script" || parsed.first.name == "style") {
                val close = findClosingTag(parsed.first.name, index)
                if (close < 0) {
                    index = text.length
                } else {
                    index = close
                }
            }
        }
        return tags
    }

    private fun findClosingTag(
        name: String,
        from: Int,
    ): Int {
        var i = from
        while (i < text.length) {
            val lt = text.indexOf('<', i)
            if (lt < 0) return -1
            if (text.regionMatches(lt, "</$name", 0, name.length + 2, ignoreCase = true)) {
                val end = text.indexOf('>', lt + name.length + 2)
                return if (end < 0) -1 else end + 1
            }
            i = lt + 1
        }
        return -1
    }

    private fun parseTag(start: Int): Pair<HtmlTag, Int>? {
        var i = start + 1
        val nameStart = i
        while (i < text.length && (text[i].isLetterOrDigit() || text[i] == '-' || text[i] == '_' || text[i] == ':')) i++
        if (i == nameStart) return null
        val name = text.substring(nameStart, i).lowercase()
        val attrs = LinkedHashMap<String, String>()
        while (i < text.length) {
            while (i < text.length && text[i].isWhitespace()) i++
            if (i >= text.length) break
            if (text[i] == '>') {
                i++
                break
            }
            if (text[i] == '/' && i + 1 < text.length && text[i + 1] == '>') {
                i += 2
                break
            }
            val attrStart = i
            while (i < text.length && !text[i].isWhitespace() && text[i] != '=' && text[i] != '>' && text[i] != '/') i++
            if (i == attrStart) {
                i++
                continue
            }
            val attrName = text.substring(attrStart, i).lowercase()
            while (i < text.length && text[i].isWhitespace()) i++
            var value = ""
            if (i < text.length && text[i] == '=') {
                i++
                while (i < text.length && text[i].isWhitespace()) i++
                if (i < text.length && (text[i] == '"' || text[i] == '\'')) {
                    val quote = text[i++]
                    val valueStart = i
                    while (i < text.length && text[i] != quote) i++
                    value = text.substring(valueStart, minOf(i, text.length))
                    if (i < text.length) i++
                } else {
                    val valueStart = i
                    while (i < text.length && !text[i].isWhitespace() && text[i] != '>') i++
                    value = text.substring(valueStart, i)
                }
            }
            attrs[attrName] = decodeEntities(value)
        }
        return HtmlTag(name, attrs) to i
    }

    private fun decodeEntities(value: String): String {
        if (!value.contains('&')) return value
        return value
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
    }
}

class StaticHtmlAdapter : ProviderAdapter {
    override val version: String = "static-html-v1"

    override suspend fun propose(
        request: Ticket,
        budget: RequestBudget,
        document: FixtureDocument,
        mediaRegistry: OwnedMediaRegistry,
    ): ProviderProposal {
        if (document.utf8Bytes > budget.maxMetadataBytes) return stop(request, Reason.BUDGET)
        val tags = BoundedFixtureHtmlScanner(document.text).scan()
        var challenge = false
        var scriptSeen = false
        var anchorHref = false
        var videoAttrs: Map<String, String>? = null
        val elements = ArrayList<Map<String, String>>()
        for (tag in tags) {
            when (tag.name) {
                "meta" -> {
                    if (tag.attrs["name"]?.lowercase() == "fixture-challenge" && tag.attrs["content"] == "true") {
                        challenge = true
                    }
                }

                "script" -> {
                    scriptSeen = true
                }

                "a" -> {
                    if (!tag.attrs["href"].isNullOrBlank()) anchorHref = true
                }

                "video" -> {
                    videoAttrs = tag.attrs
                    if (tag.attrs.containsKey("src")) elements.add(tag.attrs)
                }

                "source" -> {
                    val parent = videoAttrs ?: continue
                    if (tag.attrs.containsKey("src")) {
                        val merged = LinkedHashMap<String, String>()
                        merged.putAll(parent)
                        merged.putAll(tag.attrs)
                        elements.add(merged)
                    }
                }
            }
        }
        if (challenge) return stop(request, Reason.CHALLENGE, ProposalKind.CHALLENGE)
        if (elements.isEmpty()) {
            if (scriptSeen) return stop(request, Reason.UNSUPPORTED)
            if (anchorHref) {
                return ProviderProposal.interaction(version, request, ProviderAction("provider-page", "interaction"))
            }
            return stop(request, Reason.UNSUPPORTED)
        }
        if (elements.size != 1) return stop(request, Reason.AMBIGUOUS)
        val attrs = elements.first()
        val src = attrs["src"].orEmpty().trim()
        if (src.isBlank()) return stop(request, Reason.MALFORMED)
        val mediaUri = resolveUri(src) ?: return stop(request, Reason.MALFORMED)
        val asset = mediaRegistry.asset(mediaUri) ?: return stop(request, Reason.UNSUPPORTED)
        val mime = attrs["type"]?.takeIf { it.isNotBlank() } ?: asset.mime
        if (mime.isBlank() || mime != asset.mime) return stop(request, Reason.MALFORMED)
        val cutDurationMs =
            if (attrs.containsKey("data-cut-duration-ms")) {
                attrs["data-cut-duration-ms"]?.toLongOrNull() ?: return stop(request, Reason.MALFORMED)
            } else {
                0L
            }
        val candidate =
            Candidate(
                workId = request.workId,
                episodeId = attrs["data-episode"],
                editionId = attrs["data-edition"],
                audioEdition = attrs["data-audio"],
                subtitleLanguage = attrs["data-subtitle"],
                language = "en",
                mediaUri = mediaUri,
                mime = mime,
                capabilities = asset.capabilities,
                authorized = true,
                expiresElapsedExclusiveMs = null,
                eventEndExclusiveUtcMs = null,
                drm = attrs["data-drm"],
                subtitleUris = emptyList(),
                cutDurationMs = cutDurationMs,
            )
        return ProviderProposal.candidate(version, request, candidate, Evidence.VERIFIED_PAGE)
    }

    private fun stop(
        request: Ticket,
        reason: Reason,
        kind: ProposalKind = ProposalKind.STOP,
    ): ProviderProposal =
        if (kind == ProposalKind.STOP) {
            ProviderProposal.stop(version, request, reason)
        } else {
            ProviderProposal.stop(version, request, kind, reason)
        }

    private fun resolveUri(src: String): String? =
        try {
            URI("https://fixture.invalid/").resolve(src).toString()
        } catch (_: Exception) {
            null
        }
}
