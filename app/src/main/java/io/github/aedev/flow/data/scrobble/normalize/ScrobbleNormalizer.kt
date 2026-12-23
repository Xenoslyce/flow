package io.github.aedev.flow.data.scrobble.normalize

/** Raw metadata, before any cleanup. */
data class RawScrobble(
    val artist: String,
    val title: String,
    val album: String = "",
    /**
     * Fork: the artist is a catalogue's credit (a YouTube Music song), not an uploader's channel name,
     * so a name ending in "Music" or "Records" ("Roxy Music") is never read as an uploader.
     */
    val credited: Boolean = false,
)

/**
 * Pure, high-confidence cleanup for a scrobble. Medium rules are only reported as skipped; they are
 * never applied here. A [NormalizationConfidence.NONE] result means the caller must not scrobble.
 */
object ScrobbleNormalizer {
    private val STRAIGHT_QUOTES = Regex("""[‘’‘]""")
    private val DOUBLE_QUOTES = Regex("""[“”„]""")
    private val EXOTIC_SPACES = Regex("""[\u00A0\u1680\u2000-\u200A\u202F\u205F\u3000]""")
    private val WHITESPACE = Regex("""\s+""")
    private val TOPIC_SUFFIX = Regex("""(?i)\s*[-–—]\s*topic\s*$""")
    private val BRACKET = Regex("""\([^()\[\]]*\)|\[[^\[\]]*\]""")
    private val LEADING_DASH = Regex("""^\s*[-–—]\s+""")
    private val SPACED_DASH = Regex("""\s+[-–—]\s+""")
    private val TIGHT_DASH = Regex("""(?<=\S)[-–—](?=\S)""")
    private val SMILEY_END = Regex("""[:;=]['^-]?[)\]]+$""")
    private val UPLOADER_SUFFIX = Regex("""(?i)(?:^|\s)(?:vevo|official|music|tv|records|channel|archive|leaks|lyrics)\s*$""")
    private val VERSION_SUFFIX =
        Regex("""(?i)^(?:intro|outro|live|acoustic|instrumental|remix|radio\s+edit|extended|twin\s+ver\.?|version|demo|cover|edit)$""")
    private val VERSION_DASH_SUFFIX =
        Regex(
            """(?i)\s+[-–—]\s+(?<v>intro|outro|live|acoustic|instrumental|remix|radio\s+edit|""" +
                """extended|twin\s+ver\.?|version|demo|cover|edit)\s*$""",
        )
    private val VIEW_COUNT = Regex("""(?i)\b\d+(?:[.,]\d+)?\s*[kmb]?\s+views?\b""")

    /** Drop `(Original Mix)`; keep a bare `(Remaster)` on a leak (Last.fm cleanup, §2). */
    private val ORIGINAL_MIX = Regex("""(?i)^original\s+mix$""")
    private val REMASTER = Regex("""(?i)^(?:\d{4}\s+)?remaster(?:ed)?(?:\s+\d{4})?$""")
    private val DASH_REMASTER = Regex("""(?i)\s+[-–—]\s+(?:\d{4}\s+)?remaster(?:ed)?(?:\s+\d{4})?\s*$""")
    private val LEAK_MARKER = Regex("""(?i)\bleak(?:s|ed)?\b""")

    /** "Episode 12" is not a song; the bare word "episode" is not enough (Last.fm cleanup, §4). */
    private val NUMBERED_EPISODE = Regex("""(?i)\bepisodes?\s*#?\s*\d+""")
    private val FEAT_CREDIT = Regex("""(?i)(?:^|[\s(\[])(?:feat\.?|ft\.?|featuring)\s""")
    private val YOUTUBE_TAG =
        Regex(
            "(?i)^(?:" +
                "official(?:\\s+(?:music\\s+)?(?:video|audio|visualizer|lyric(?:\\s+video)?|lyrics|m/v))?|" +
                "(?:music\\s+)?video|audio|lyrics?|lyric\\s+video|visualizer|no\\s+cover\\s+art|" +
                "hd|hq|4k|1080p|720p|" +
                "prod(?:\\.\\s*|\\s+)(?:by\\s+)?.*|produced\\s+by\\s+.*|" +
                "dir(?:\\.\\s*|\\s+).*|directed\\s+by\\s+.*" +
                ")$",
        )

    fun normalize(
        artist: String,
        title: String,
        album: String = "",
        lists: ScrobbleLists = ScrobbleLists.EMPTY,
        credited: Boolean = false,
    ): NormalizedTrack = normalize(RawScrobble(artist, title, album, credited), lists)

    fun normalize(
        raw: RawScrobble,
        lists: ScrobbleLists = ScrobbleLists.EMPTY,
    ): NormalizedTrack {
        val reasons = mutableListOf<NormalizationReason>()
        var cleanedArtist = plainText(raw.artist, NormalizedField.ARTIST, reasons)
        var cleanedTitle = plainText(raw.title, NormalizedField.TITLE, reasons)
        var cleanedAlbum = plainText(raw.album, NormalizedField.ALBUM, reasons)

        val protected = has(lists.protectLines, cleanedArtist)
        val missingArtist = cleanedArtist.isEmpty()
        val missingTitle = cleanedTitle.isEmpty()
        val notArtist = !protected && has(lists.notArtistLines, cleanedArtist)
        val viewCountJunk = !protected && VIEW_COUNT.containsMatchIn(cleanedArtist)
        when {
            missingArtist -> {
                return blocked(NormalizationRule.MISSING_ARTIST, NormalizedField.ARTIST, raw, reasons)
            }

            missingTitle -> {
                return blocked(NormalizationRule.MISSING_TITLE, NormalizedField.TITLE, raw, reasons)
            }

            notArtist -> {
                return blocked(NormalizationRule.NOT_ARTIST, NormalizedField.ARTIST, raw, reasons, cleanedArtist)
            }

            viewCountJunk -> {
                return blocked(NormalizationRule.NON_SONG_VIEW_COUNT, NormalizedField.ARTIST, raw, reasons, cleanedArtist)
            }

            !protected && NUMBERED_EPISODE.containsMatchIn(cleanedTitle) -> {
                return blocked(NormalizationRule.NON_SONG_EPISODE, NormalizedField.TITLE, raw, reasons, cleanedTitle)
            }

            !protected && VIEW_COUNT.containsMatchIn(cleanedTitle) -> {
                return blocked(NormalizationRule.NON_SONG_VIEW_COUNT, NormalizedField.TITLE, raw, reasons, cleanedTitle)
            }
        }

        val noTopic = cleanedArtist.replace(TOPIC_SUFFIX, "").trim()
        if (noTopic != cleanedArtist) {
            reasons += NormalizationReason(NormalizationRule.TOPIC_SUFFIX, NormalizedField.ARTIST, cleanedArtist)
            cleanedArtist = noTopic
        }

        cleanedTitle = stripTags(cleanedTitle, reasons)
        stripLeadingDash(cleanedTitle, reasons)?.let { cleanedTitle = it }
        bracketVersionSuffix(cleanedTitle, reasons)?.let { cleanedTitle = it }
        splitArtistFromTitle(cleanedArtist, cleanedTitle, cleanedAlbum, lists, reasons, raw.credited)?.let { (artist, title) ->
            cleanedArtist = artist
            cleanedTitle = title
        }
        canonArtist(cleanedArtist, lists, reasons)?.let { cleanedArtist = it }
        noteSkippedMediumRules(cleanedTitle, reasons)

        cleanedArtist = stripTrailingPunctuation(cleanedArtist, NormalizedField.ARTIST, reasons)
        cleanedTitle = stripTrailingPunctuation(cleanedTitle, NormalizedField.TITLE, reasons)
        cleanedAlbum = stripTrailingPunctuation(cleanedAlbum, NormalizedField.ALBUM, reasons)
        if (cleanedArtist.isEmpty() || cleanedTitle.isEmpty()) {
            val field = if (cleanedArtist.isEmpty()) NormalizedField.ARTIST else NormalizedField.TITLE
            val rule = if (field == NormalizedField.ARTIST) NormalizationRule.MISSING_ARTIST else NormalizationRule.MISSING_TITLE
            return blocked(rule, field, raw, reasons)
        }
        return NormalizedTrack(cleanedArtist, cleanedTitle, cleanedAlbum, NormalizationConfidence.HIGH, reasons)
    }

    private fun plainText(
        value: String,
        field: NormalizedField,
        reasons: MutableList<NormalizationReason>,
    ): String {
        val straight = value.replace(STRAIGHT_QUOTES, "'").replace(DOUBLE_QUOTES, "\"")
        if (straight != value) reasons += NormalizationReason(NormalizationRule.CURLY_QUOTES, field)
        val collapsed = straight.replace(EXOTIC_SPACES, " ").replace(WHITESPACE, " ").trim()
        if (collapsed != straight) reasons += NormalizationReason(NormalizationRule.WHITESPACE, field)
        return collapsed
    }

    private fun stripTags(
        title: String,
        reasons: MutableList<NormalizationReason>,
    ): String {
        var result = title
        do {
            val before = result
            result =
                BRACKET.replace(result) { match ->
                    val inner = match.value.substring(1, match.value.length - 1).trim()
                    when {
                        VIEW_COUNT.matchEntire(inner) != null -> {
                            reasons += NormalizationReason(NormalizationRule.VIEW_COUNT_TAG, NormalizedField.TITLE, match.value)
                            ""
                        }

                        ORIGINAL_MIX.matchEntire(inner) != null -> {
                            reasons += NormalizationReason(NormalizationRule.YOUTUBE_TAG, NormalizedField.TITLE, match.value)
                            ""
                        }

                        REMASTER.matchEntire(inner) != null && !inner.equals("Remaster", ignoreCase = true) -> {
                            reasons += NormalizationReason(NormalizationRule.YOUTUBE_TAG, NormalizedField.TITLE, match.value)
                            ""
                        }

                        YOUTUBE_TAG.matchEntire(inner) != null -> {
                            reasons += NormalizationReason(NormalizationRule.YOUTUBE_TAG, NormalizedField.TITLE, match.value)
                            ""
                        }

                        else -> {
                            match.value
                        }
                    }
                }
            result = result.replace(WHITESPACE, " ").trim()
        } while (result != before)

        while (true) {
            val pipe = result.lastIndexOf('|')
            if (pipe < 0) break
            val tail = result.substring(pipe + 1).trim()
            if (LEAK_MARKER.containsMatchIn(tail)) {
                reasons += NormalizationReason(NormalizationRule.YOUTUBE_TAG, NormalizedField.TITLE, tail)
                result = result.substring(0, pipe).trimEnd() + " (Leak)"
                break
            }
            if (VIEW_COUNT.matchEntire(tail) == null && YOUTUBE_TAG.matchEntire(tail) == null) break
            val rule = if (VIEW_COUNT.matchEntire(tail) != null) NormalizationRule.VIEW_COUNT_TAG else NormalizationRule.YOUTUBE_TAG
            reasons += NormalizationReason(rule, NormalizedField.TITLE, tail)
            result = result.substring(0, pipe).trim()
        }

        val dashRemaster = DASH_REMASTER.find(result)
        if (dashRemaster != null) {
            reasons += NormalizationReason(NormalizationRule.YOUTUBE_TAG, NormalizedField.TITLE, dashRemaster.value.trim())
            result = result.substring(0, dashRemaster.range.first).trimEnd()
        }
        return result
    }

    private fun stripLeadingDash(
        title: String,
        reasons: MutableList<NormalizationReason>,
    ): String? {
        val stripped = title.replace(LEADING_DASH, "").trim()
        return stripped.takeIf { it != title }?.also {
            reasons += NormalizationReason(NormalizationRule.LEADING_DASH, NormalizedField.TITLE, title)
        }
    }

    /** "Song - Live" is one song with a version, not an artist split (Last.fm cleanup, §2). */
    private fun bracketVersionSuffix(
        title: String,
        reasons: MutableList<NormalizationReason>,
    ): String? {
        val match = VERSION_DASH_SUFFIX.find(title) ?: return null
        val version = match.groups["v"]?.value ?: return null
        val result = title.substring(0, match.range.first).trimEnd() + " ($version)"
        reasons += NormalizationReason(NormalizationRule.VERSION_BRACKET, NormalizedField.TITLE, version)
        return result
    }

    private fun splitArtistFromTitle(
        artist: String,
        title: String,
        album: String,
        lists: ScrobbleLists,
        reasons: MutableList<NormalizationReason>,
        credited: Boolean = false,
    ): Pair<String, String>? {
        val uploader = !credited && UPLOADER_SUFFIX.containsMatchIn(artist)
        for (dash in listOf(SPACED_DASH, TIGHT_DASH)) {
            val match = dash.find(title) ?: continue
            val left = title.substring(0, match.range.first).trim()
            val right = title.substring(match.range.last + 1).trim()
            if (left.isEmpty() || right.isEmpty()) continue
            if (VERSION_SUFFIX.matchEntire(right) != null) continue
            if (left.equals(album, ignoreCase = true)) continue
            val leftIsArtist = left.equals(artist, ignoreCase = true)
            val canSplit =
                when {
                    artist.isEmpty() || leftIsArtist -> true
                    dash == TIGHT_DASH -> isKnownName(left, lists)
                    uploader -> true
                    else -> isKnownName(left, lists)
                }
            if (!canSplit) continue
            val newArtist = if (leftIsArtist) artist else left
            reasons += NormalizationReason(NormalizationRule.DASH_SPLIT, NormalizedField.TITLE, "$left - $right")
            val newTitle = stripLeadingDash(right, reasons) ?: right
            return newArtist to newTitle
        }
        return null
    }

    /** Bandit's own "A => B" lines rename an artist outright: they are an explicit override, not a guess. */
    private fun canonArtist(
        artist: String,
        lists: ScrobbleLists,
        reasons: MutableList<NormalizationReason>,
    ): String? {
        // A protected name is never renamed: the protect list wins over any canon line.
        if (has(lists.protectLines, artist)) return null
        val target = lists.canonPairs.firstOrNull { (from, _) -> from.equals(artist, ignoreCase = true) }?.second
        if (target == null || target == artist) return null
        reasons += NormalizationReason(NormalizationRule.CANON_ARTIST, NormalizedField.ARTIST, "$artist => $target")
        return target
    }

    private fun noteSkippedMediumRules(
        title: String,
        reasons: MutableList<NormalizationReason>,
    ) {
        if (FEAT_CREDIT.containsMatchIn(title)) {
            reasons += NormalizationReason(NormalizationRule.MEDIUM_RULE_SKIPPED, NormalizedField.TITLE, "feature credit")
        }
    }

    private fun stripTrailingPunctuation(
        value: String,
        field: NormalizedField,
        reasons: MutableList<NormalizationReason>,
    ): String {
        var result = value
        var removed = ""
        while (result.isNotEmpty()) {
            val last = result.last()
            // An artist can end in a bracket on purpose ("Sunn O)))"), so only titles and albums lose one.
            val unmatchedClose =
                field != NormalizedField.ARTIST &&
                    (
                        (last == ')' && result.count { it == ')' } > result.count { it == '(' }) ||
                            (last == ']' && result.count { it == ']' } > result.count { it == '[' })
                    )
            if (last !in ",;:-|" && !unmatchedClose) break
            // Fork: a smiley ("Hi :-)", ":)") is the title's own, not stray punctuation.
            if (unmatchedClose && SMILEY_END.containsMatchIn(result)) break
            removed += last
            result = result.dropLast(1).trimEnd()
        }
        if (removed.isNotEmpty()) {
            reasons += NormalizationReason(NormalizationRule.TRAILING_PUNCTUATION, field, removed.reversed())
        }
        return result
    }

    private fun isKnownName(
        value: String,
        lists: ScrobbleLists,
    ): Boolean =
        has(lists.jointLines, value) ||
            has(lists.protectLines, value) ||
            lists.canonPairs.any { (from, to) -> from.equals(value, ignoreCase = true) || to.equals(value, ignoreCase = true) }

    private fun has(
        names: Collection<String>,
        value: String,
    ): Boolean = names.any { it.equals(value, ignoreCase = true) }

    private fun blocked(
        rule: NormalizationRule,
        field: NormalizedField,
        raw: RawScrobble,
        reasons: List<NormalizationReason>,
        detail: String = "",
    ): NormalizedTrack =
        NormalizedTrack(
            artist = raw.artist.trim(),
            title = raw.title.trim(),
            album = raw.album.trim(),
            confidence = NormalizationConfidence.NONE,
            reasons = reasons + NormalizationReason(rule, field, detail),
        )
}
