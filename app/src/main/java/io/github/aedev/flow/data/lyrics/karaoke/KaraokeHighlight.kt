package io.github.aedev.flow.data.lyrics.karaoke

import io.github.aedev.flow.data.lyrics.LyricsEntry
import io.github.aedev.flow.data.lyrics.WordTimestamp

/** The word being sung at a position, with [progress] through it from 0 to 1. */
data class KaraokeWordHighlight(
    val index: Int,
    val word: WordTimestamp,
    val progress: Float,
)

/** Word-level state of the active line; [activeWord] is null when that line has no word timings. */
data class KaraokeHighlightState(
    val lineIndex: Int,
    val activeWord: KaraokeWordHighlight?,
    val sungWords: Int,
)

/** Pure mapping from a playback position to the active word; [wordIndex] keeps the last sung word in gaps. */
object KaraokeHighlighter {
    fun at(
        entries: List<LyricsEntry>,
        positionMs: Long,
    ): KaraokeHighlightState? {
        var bestIndex = -1
        var bestStart = Long.MIN_VALUE
        entries.forEachIndexed { index, entry ->
            if (entry.time > positionMs || positionMs > lineEndMs(entries, index)) return@forEachIndexed
            if (entry.time > bestStart || (entry.time == bestStart && !entry.isBackground)) {
                bestIndex = index
                bestStart = entry.time
            }
        }
        if (bestIndex == -1) return null

        val words = entries[bestIndex].words.orEmpty()
        val index = wordIndex(words, positionMs)
        return KaraokeHighlightState(
            lineIndex = bestIndex,
            activeWord = words.getOrNull(index)?.let { word -> KaraokeWordHighlight(index, word, progress(word, positionMs)) },
            sungWords = words.count { it.endTime <= positionMs },
        )
    }

    fun wordIndex(
        words: List<WordTimestamp>,
        positionMs: Long,
    ): Int {
        if (words.isEmpty() || positionMs < words.first().startTime) return -1
        var index = -1
        for (i in words.indices) {
            if (words[i].startTime > positionMs) break
            index = i
        }
        return index
    }

    fun progress(
        word: WordTimestamp,
        positionMs: Long,
    ): Float = ((positionMs - word.startTime).toFloat() / (word.endTime - word.startTime).coerceAtLeast(1L)).coerceIn(0f, 1f)

    private fun lineEndMs(
        entries: List<LyricsEntry>,
        index: Int,
    ): Long {
        val entry = entries[index]
        entry.words
            ?.lastOrNull()
            ?.endTime
            ?.let { return maxOf(it, entry.time) }
        return (index + 1 until entries.size)
            .asSequence()
            .map { entries[it].time }
            .firstOrNull { it > entry.time }
            ?: Long.MAX_VALUE
    }
}
