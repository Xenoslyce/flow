package io.github.aedev.flow.data.scrobble.history

import io.github.aedev.flow.data.music.model.musicArtistKey
import io.github.aedev.flow.data.music.model.musicTitleKey

/** How two plays, or a play and a YouTube Music song, are told to be the same song. */
internal object HistoryKeys {
    private val featuring = Regex("""\s+[(\[]?\s*(?:feat\.?|ft\.?|featuring)\s+.*$""", RegexOption.IGNORE_CASE)
    private const val VERSION_SEPARATOR = " - "
    private const val TOPIC_SUFFIX = " - Topic"

    /** The credit without featured guests, a scrobbler's ";" list of extra artists or YouTube's " - Topic". */
    fun displayArtist(credit: String): String {
        val lead =
            credit
                .substringBefore(';')
                .replace(featuring, "")
                .trim()
                .removeSuffix(TOPIC_SUFFIX)
        return lead.ifEmpty { credit.trim() }
    }

    fun artistKey(credit: String): String = musicArtistKey(displayArtist(credit))

    // Last.fm keeps Spotify's "Song - Remastered 2011" where YouTube Music has "Song" or "Song (Remastered)".
    fun titleKey(
        title: String,
        artist: String = "",
    ): String {
        val lead = displayArtist(artist)
        val prefix = lead + VERSION_SEPARATOR
        val song = if (lead.isNotEmpty() && title.startsWith(prefix, ignoreCase = true)) title.substring(prefix.length) else title
        val base = song.substringBefore(VERSION_SEPARATOR).ifBlank { song }
        return musicTitleKey(base, listOf(lead).filter(String::isNotEmpty))
    }

    fun trackKey(
        artist: String,
        title: String,
    ): String = artistKey(artist) + '\u0001' + titleKey(title, artist)

    /** A 64-bit FNV-1a hash, so a key can be kept as a number. */
    fun hash(key: String): Long {
        var h = -0x340d631b7bdddcdbL
        for (ch in key) {
            h = h xor ch.code.toLong()
            h *= 0x100000001b3L
        }
        return h
    }
}
