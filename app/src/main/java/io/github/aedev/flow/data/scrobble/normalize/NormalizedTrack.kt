package io.github.aedev.flow.data.scrobble.normalize

/** How much of a normalized triple can be trusted. */
enum class NormalizationConfidence {
    /** Safe to send: only formatting rules were needed, or nothing needed changing. */
    HIGH,

    /** Reserved for rules that need supporting evidence; not produced by the high-confidence pass. */
    MEDIUM,

    /** Not scrobbleable: missing metadata or an obvious non-song. */
    NONE,
}

enum class NormalizedField {
    ARTIST,
    TITLE,
    ALBUM,
}

enum class NormalizationRule {
    CURLY_QUOTES,
    WHITESPACE,
    TRAILING_PUNCTUATION,
    TOPIC_SUFFIX,
    YOUTUBE_TAG,
    VIEW_COUNT_TAG,
    LEADING_DASH,
    VERSION_BRACKET,
    DASH_SPLIT,
    NON_SONG_VIEW_COUNT,
    NON_SONG_EPISODE,
    NOT_ARTIST,
    MISSING_ARTIST,
    MISSING_TITLE,

    /** The artist matched the left side of one of Bandit's canon lines. */
    CANON_ARTIST,

    /** A medium-confidence edit was noticed but deliberately left for a later pass. */
    MEDIUM_RULE_SKIPPED,
}

/** One applied edit or one reason a track cannot be sent. */
data class NormalizationReason(
    val rule: NormalizationRule,
    val field: NormalizedField? = null,
    val detail: String = "",
) {
    override fun toString(): String =
        buildString {
            append(rule.name)
            field?.let { append("(${it.name.lowercase()})") }
            if (detail.isNotEmpty()) append(": $detail")
        }
}

data class NormalizedTrack(
    val artist: String,
    val title: String,
    val album: String,
    val confidence: NormalizationConfidence,
    val reasons: List<NormalizationReason> = emptyList(),
)
