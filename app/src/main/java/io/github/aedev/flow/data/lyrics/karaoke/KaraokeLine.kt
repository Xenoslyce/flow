package io.github.aedev.flow.data.lyrics.karaoke

import io.github.aedev.flow.data.lyrics.WordTimestamp

/**
 * One lyric line with word-level timings on the same millisecond clock as the player.
 *
 * [endMs] is kept here because LyricsEntry has no line end; the mapper drops it and the highlighter
 * derives the line end from the last word when it can.
 */
data class KaraokeLine(
    val startMs: Long,
    val text: String,
    val words: List<WordTimestamp> = emptyList(),
    val endMs: Long? = null,
    val isBackground: Boolean = false,
    val agent: String? = null,
    val translation: String? = null,
    val romanization: String? = null,
)
