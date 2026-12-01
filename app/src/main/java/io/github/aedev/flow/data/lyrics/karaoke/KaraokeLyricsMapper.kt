package io.github.aedev.flow.data.lyrics.karaoke

import io.github.aedev.flow.data.lyrics.LyricsEntry

/** Maps parsed karaoke lines onto the existing lyrics model: word spans land in `LyricsEntry.words`. */
fun KaraokeLine.toLyricsEntry(): LyricsEntry =
    LyricsEntry(
        time = startMs,
        text = text,
        words = words.takeIf { it.isNotEmpty() },
        agent = agent,
        isBackground = isBackground,
        translation = translation,
        romanization = romanization,
    )

fun List<KaraokeLine>.toLyricsEntries(): List<LyricsEntry> = map(KaraokeLine::toLyricsEntry).sorted()
