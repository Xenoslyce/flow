package io.github.aedev.flow.data.scrobble.override

import io.github.aedev.flow.data.music.model.MusicTrack

/**
 * Reads a YouTube video's channel and title as the artist and song a scrobble expects, the way
 * Web Scrobbler's YouTube connector does: "Artist - Song (Official Video)" on any channel becomes
 * Artist / Song, and a title without a separator keeps the channel as its artist.
 */
object VideoAsSong {
    private const val TOPIC_SUFFIX = " - Topic"

    /** Hyphen, en dash, em dash and a doubled hyphen, each with spaces around it. */
    private val SEPARATOR = Regex("""\s+(?:-{1,2}|–|—)\s+""")

    /** A bracketed part that only describes the upload, never the song. */
    private val NOISE_WORDS =
        Regex(
            """official|music\s*video|lyric|visuali[sz]er|\bvideo\b|\baudio\b|\bm/?v\b|\bhd\b|\bhq\b|\b4k\b|\b8k\b""",
            RegexOption.IGNORE_CASE,
        )
    private val BRACKETED = Regex("""\s*[(\[【〔](?<inner>[^)\]】〕]*)[)\]】〕]""")

    /** The same descriptions without brackets, only where nothing else in the title can mean them. */
    private val TRAILING_NOISE =
        Regex(
            """\s*(?:[|/]\s*)?(?:official\s+(?:music\s+)?(?:video|audio|lyric\s+video|visuali[sz]er|mv)|""" +
                """(?:music|lyric)\s+video|lyrics|m/v|mv)\s*$""",
            RegexOption.IGNORE_CASE,
        )

    /** Artist「Song」, the usual shape for Japanese uploads. */
    private val QUOTED_SONG = Regex("""^(?<artist>.+?)\s*[「『“"](?<song>[^」』”"]+)[」』”"]$""")
    private val SPACES = Regex("""\s+""")

    /** A whole song name wrapped in quotes, as in Artist - "Song". */
    private val WRAPPING_QUOTES = Regex("""^["“「『](?<inner>[^"“”」』]+)["”」』]$""")

    fun artistAndTitle(
        channel: String,
        title: String,
    ): Pair<String, String> {
        val channelArtist = channel.removeSuffix(TOPIC_SUFFIX).squash()
        val cleaned = clean(title)
        if (cleaned.isEmpty()) return channelArtist to title.squash()

        SEPARATOR.find(cleaned)?.let { match ->
            val artist = cleaned.substring(0, match.range.first).squash()
            val song = cleaned.substring(match.range.last + 1).squash().unquoted()
            if (artist.isNotEmpty() && song.isNotEmpty()) return artist to song
        }
        QUOTED_SONG.matchEntire(cleaned)?.let { match ->
            val artist =
                match.groups["artist"]
                    ?.value
                    ?.squash()
                    .orEmpty()
            val song =
                match.groups["song"]
                    ?.value
                    ?.squash()
                    .orEmpty()
            if (artist.isNotEmpty() && song.isNotEmpty()) return artist to song
        }
        return channelArtist to cleaned.unquoted()
    }

    /** [track] as the song to scrobble: one artist, read from the title and channel. */
    fun song(track: MusicTrack): MusicTrack {
        val (artist, title) = artistAndTitle(track.artist, track.title)
        return track.copy(artist = artist, title = title, artists = emptyList())
    }

    private fun clean(title: String): String {
        var out =
            BRACKETED.replace(title) { match ->
                val inner = match.groups["inner"]?.value.orEmpty()
                if (NOISE_WORDS.containsMatchIn(inner)) "" else match.value
            }
        out = TRAILING_NOISE.replace(out.squash(), "")
        return out.squash().trimEnd('-', '|', '/', ' ').squash()
    }

    private fun String.squash(): String = SPACES.replace(this, " ").trim()

    private fun String.unquoted(): String =
        WRAPPING_QUOTES
            .matchEntire(this)
            ?.groups
            ?.get("inner")
            ?.value
            ?.squash()
            ?.takeIf { it.isNotEmpty() } ?: this
}
