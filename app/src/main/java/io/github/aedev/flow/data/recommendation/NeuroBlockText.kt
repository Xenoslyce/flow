package io.github.aedev.flow.data.recommendation

/**
 * Fork: what [NeuroScoring.isBlockedByText] matches beyond whole tokens. A blocked phrase matches on word
 * boundaries ("car crash" never hides "Oscar Crashes"), and a blocked word in Chinese, Japanese or Korean, whose
 * titles have no spaces to split on, matches anywhere in the text. Both texts arrive folded to lower case.
 */
internal fun NeuroScoring.BlockedMatchers.phraseHit(
    title: String,
    channel: String,
): Boolean =
    phrases.any { title.containsWhole(it) || channel.containsWhole(it) } ||
        tokens.any { token -> token.any(::isCjk) && (title.contains(token) || channel.contains(token)) }

/** [phrase] in this text with no letter or digit of a spaced script glued to either end. */
private fun String.containsWhole(phrase: String): Boolean {
    if (phrase.isEmpty()) return false
    var from = indexOf(phrase)
    while (from >= 0) {
        val before = getOrNull(from - 1)
        val after = getOrNull(from + phrase.length)
        val gluedBefore = before != null && before.isWordChar() && phrase.first().isWordChar()
        val gluedAfter = after != null && after.isWordChar() && phrase.last().isWordChar()
        if (!gluedBefore && !gluedAfter) return true
        from = indexOf(phrase, from + 1)
    }
    return false
}

private fun Char.isWordChar(): Boolean = isLetterOrDigit() && !isCjk(this)

private fun isCjk(c: Char): Boolean =
    when (Character.UnicodeScript.of(c.code)) {
        Character.UnicodeScript.HAN,
        Character.UnicodeScript.HIRAGANA,
        Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.HANGUL,
        -> true

        else -> false
    }
