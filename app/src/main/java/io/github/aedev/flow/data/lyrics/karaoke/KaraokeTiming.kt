package io.github.aedev.flow.data.lyrics.karaoke

import io.github.aedev.flow.data.lyrics.WordTimestamp
import kotlin.math.roundToLong

/** A timed text fragment. [endMs] stays null until the next start or the line end supplies it. */
internal data class TimedText(
    val text: String,
    val startMs: Long,
    val endMs: Long? = null,
    val trailingSpace: Boolean = false,
)

internal val LRC_TIME_TAG = Regex("\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?\\]")
internal val LRC_WORD_TAG = Regex("<(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?>")
internal val LRC_OFFSET_TAG = Regex("(?i)\\[offset:\\s*([+-]?\\d+)\\]")

private val WHITE_SPACE = Regex("\\s+")
private val LRC_PUNCTUATION = Regex("\\s+([,.;:!?%])")
private const val DEFAULT_WORD_MS = 500L

internal fun lrcTime(
    minutes: String,
    seconds: String,
    fraction: String?,
): Long {
    val millis =
        when {
            fraction.isNullOrEmpty() -> 0L
            fraction.length == 3 -> fraction.toLongOrNull() ?: 0L
            else -> (fraction.toLongOrNull() ?: 0L) * 10L
        }
    val mins = minutes.toLongOrNull() ?: 0L
    val secs = seconds.toLongOrNull() ?: 0L
    return mins * 60_000L + secs * 1_000L + millis
}

internal fun lrcTime(groups: List<String>): Long = lrcTime(groups[1], groups[2], groups.getOrNull(3))

internal fun secondsToMillis(value: String): Long? = value.toDoubleOrNull()?.let { (it * 1000).roundToLong() }

/** Ordered word spans with every end filled in, clamped so neighbouring spans never overlap. */
internal fun inferWordSpans(
    fragments: List<TimedText>,
    lineEndMs: Long? = null,
): List<WordTimestamp> {
    val ordered = fragments.filter { it.text.isNotBlank() }.sortedBy { it.startMs }
    return ordered.mapIndexed { index, fragment ->
        val start = fragment.startMs.coerceAtLeast(0L)
        val nextStart = ordered.getOrNull(index + 1)?.startMs?.takeIf { it > start }
        val inferred =
            fragment.endMs
                ?: nextStart
                ?: lineEndMs?.takeIf { it > start }
                ?: (start + DEFAULT_WORD_MS)
        val end = minOf(inferred, nextStart ?: inferred).coerceAtLeast(start + 1L)
        WordTimestamp(text = fragment.text.trim(), startTime = start, endTime = end)
    }
}

/** Splits a timed chunk into words, sharing its duration evenly when several words carry one stamp. */
internal fun distributeWords(
    text: String,
    startMs: Long,
    endMs: Long?,
): List<TimedText> {
    val tokens = text.split(WHITE_SPACE).filter(String::isNotBlank)
    if (tokens.isEmpty()) return emptyList()
    if (tokens.size == 1) return listOf(TimedText(tokens.first(), startMs, endMs))
    val duration = (endMs ?: (startMs + DEFAULT_WORD_MS * tokens.size)) - startMs
    val total = if (duration >= tokens.size.toLong()) duration else tokens.size * DEFAULT_WORD_MS
    val slot = total / tokens.size
    return tokens.mapIndexed { index, token ->
        TimedText(token, startMs + index * slot, startMs + (index + 1) * slot)
    }
}

/** TTML often stamps syllables rather than words; a trailing space ends a word, a hyphen does not. */
internal fun mergeSyllables(syllables: List<TimedText>): List<TimedText> {
    if (syllables.isEmpty()) return emptyList()
    val merged = mutableListOf<TimedText>()
    var text = StringBuilder()
    var start = 0L
    var end: Long? = null
    var trailing = false

    fun flush() {
        val value = text.toString().trim()
        if (value.isNotEmpty()) merged += TimedText(value, start, end, trailing)
        text = StringBuilder()
        end = null
    }

    syllables.forEach { syllable ->
        if (text.isEmpty()) start = syllable.startMs
        text.append(syllable.text)
        end = syllable.endMs
        trailing = syllable.trailingSpace
        if (trailing && !syllable.text.trimEnd().endsWith("-")) flush()
    }
    flush()
    return merged
}

internal fun joinWordText(words: List<WordTimestamp>): String =
    buildString {
        words.forEachIndexed { index, word ->
            append(word.text)
            if (index < words.lastIndex && !word.text.endsWith("-")) append(' ')
        }
    }.trim()

internal fun stripLrcTags(content: String): String =
    LRC_WORD_TAG
        .replace(content, "")
        .replace(WHITE_SPACE, " ")
        .replace(LRC_PUNCTUATION, "$1")
        .trim()
