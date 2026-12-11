package io.github.aedev.flow.data.music.identity

import io.github.aedev.flow.utils.foldForSearch

/**
 * One song wherever Flow plays it from: a YouTube Music song, its video upload, a SoundCloud or
 * Bandcamp track or a file on the device. Two plays are the same song when their [titleKey]s match
 * and their credits share an artist ([sameArtist]).
 *
 * The title key keeps what makes a different recording (a remix and its remixer, live, acoustic,
 * instrumental, sped up, a re-recorded "Taylor's Version") and drops what only labels an upload
 * (official video, lyrics, visualizer, remastered, explicit, radio edit, a featured guest).
 * Credits are compared by every artist they name, because one source writes "Simon & Garfunkel"
 * as one artist and another writes "The Weeknd & Ariana Grande" as two.
 *
 * Scrobble imports keep their own `HistoryKeys`: its keys are hashed into stored fingerprints, so
 * changing them would teach an imported play twice.
 */
object SongIdentity {
    private val Dashes = Regex("""\s+[–—-]\s+""")
    private val Bracketed = Regex("""[(\[{]([^)\]}]*)[)\]}]""")
    private val BareFeaturing = Regex("""\s+(?:feat\.?|ft\.?|featuring)\s.*$""")
    private val GuestQualifier = Regex("""^\s*(?:feat\.?|ft\.?|featuring|with|prod\.?|produced by|from)\s""")
    private val NonWord = Regex("""[^\p{L}\p{N}]+""")
    private val CreditSplit = Regex("""\s*(?:,|;|/|&|\+|\bx\b|\band\b|\bfeat\.?|\bft\.?|\bfeaturing\b|\bwith\b|\bvs\.?)\s*""")
    private const val TOPIC_SUFFIX = " - topic"

    // Order matters: longer phrases first, so "album version" goes before "version" is looked at.
    private val UploadLabels =
        Regex(
            listOf(
                """official\s+(?:music\s+)?(?:video|audio|visuali[sz]er|lyric\s+video)""",
                """(?:music|lyric|lyrics)\s+video""",
                """album\s+version""",
                """single\s+version""",
                """original\s+(?:mix|version)""",
                """radio\s+edit""",
                """(?:\d{4}\s+)?remaster(?:ed)?(?:\s+\d{4})?(?:\s+version)?""",
                """explicit(?:\s+version)?""",
                """clean(?:\s+version)?""",
                """audio\s+only""",
                """full\s+song""",
                """(?:stereo|mono)(?:\s+mix)?""",
                """visuali[sz]er""",
                """lyrics?""",
                """official""",
                """video""",
                """audio""",
                """4k""",
                """hd""",
                """hq""",
                """m\s*v""",
                """\d{4}""",
            ).joinToString("|", prefix = """\b(?:""", postfix = """)\b"""),
        )
    private val RecordingWords =
        Regex(
            """\b(?:remix(?:es)?|mix|live|acoustic|instrumental|karaoke|cover|demo|edit|sped\s+up|speed\s+up|""" +
                """slowed|reverb|nightcore|8d|vip|rework|bootleg|flip|version|extended|dub|unplugged|""" +
                """orchestral|piano|a\s*cappella|acapella|session|reprise|interlude)\b""",
        )

    /** Whether two plays are one song. */
    fun same(
        titleA: String,
        artistA: String,
        titleB: String,
        artistB: String,
    ): Boolean = titleKey(titleA, artistA) == titleKey(titleB, artistB) && sameArtist(artistA, artistB)

    /** [same], also reading an "Artist - Song" title on either side as the credit it names. */
    fun sameSong(
        titleA: String,
        artistA: String,
        titleB: String,
        artistB: String,
    ): Boolean {
        val other = readings(titleB, artistB)
        return readings(titleA, artistA).any { (title, artist) -> other.any { same(title, artist, it.first, it.second) } }
    }

    /** A song's title and credit as given, then as its title names them ([titleCredit]). */
    fun readings(
        title: String,
        artist: String,
    ): List<Pair<String, String>> = listOfNotNull(title to artist, titleCredit(title, artist)?.let { (credit, song) -> song to credit })

    /** The longest word of [title]'s song part spelled as in the title, for a substring search. */
    fun searchWord(
        title: String,
        artist: String = "",
    ): String? = longestSpelled(titleKey(title, artist).substringBefore(" | "), title)

    /** The longest word of the first artist [artist] credits, spelled as there, for a substring search. */
    fun creditWord(artist: String): String? = longestSpelled(nameKey(artist.foldForSearch().split(CreditSplit).first()), artist)

    /**
     * The song part of [title]: an "Artist - " lead naming [artist] and every featured guest are
     * dropped, and of the bracketed or dashed qualifiers only those naming another recording stay.
     */
    fun titleKey(
        title: String,
        artist: String = "",
    ): String {
        var text = title.foldForSearch().replace(Dashes, " - ").trim()
        val dash = text.indexOf(" - ")
        if (dash > 0 && sameArtist(text.substring(0, dash), artist)) text = text.substring(dash + 3)
        val versions = ArrayList<String>()
        text =
            Bracketed.replace(text) { match ->
                recording(match.groupValues[1])?.let(versions::add)
                " "
            }
        val tail = text.indexOf(" - ")
        if (tail > 0) {
            val qualifier = text.substring(tail + 3)
            val version = recording(qualifier)
            if (version != null || onlyLabels(qualifier)) {
                version?.let(versions::add)
                text = text.substring(0, tail)
            }
        }
        val base = words(text.replace(BareFeaturing, "")).ifEmpty { words(title.foldForSearch()) }
        return if (versions.isEmpty()) base else base + " | " + versions.sorted().joinToString(" ")
    }

    /** Whether two credits name an artist in common. */
    fun sameArtist(
        a: String,
        b: String,
    ): Boolean {
        val left = credits(a)
        val right = credits(b)
        if (left.isEmpty() || right.isEmpty()) return false
        return nameKey(a) == nameKey(b) || left.any { it in right }
    }

    /**
     * The other reading of an upload titled "Artist - Song" by someone it does not credit, such
     * as a label: the artist and song the title names. Null when the title holds no such split.
     */
    fun titleCredit(
        title: String,
        uploader: String,
    ): Pair<String, String>? {
        val parts = title.split(Dashes, limit = 2)
        if (parts.size != 2) return null
        val (lead, song) = parts.map(String::trim)
        if (lead.isEmpty() || song.isEmpty() || sameArtist(lead, uploader)) return null
        if (onlyLabels(song)) return null
        if (recording(song) != null && words(song.foldForSearch().replace(RecordingWords, " ")).isEmpty()) return null
        return lead to song
    }

    /** An artist name compared without case, accents, punctuation or YouTube's " - Topic". */
    fun nameKey(name: String): String =
        words(
            name
                .foldForSearch()
                .trim()
                .removeSuffix(TOPIC_SUFFIX)
                .replace("&", " and "),
        )

    /** Every artist [artist] credits, as [nameKey]s, with the whole credit as one more; [sameArtist] intersects these. */
    fun credits(artist: String): Set<String> {
        val folded = artist.foldForSearch().trim().removeSuffix(TOPIC_SUFFIX)
        if (folded.isBlank()) return emptySet()
        return buildSet {
            add(nameKey(folded))
            folded.split(CreditSplit).map(::words).filterTo(this) { it.isNotEmpty() }
        }
    }

    /** The recording a qualifier names, or null when it only labels the upload or credits a guest. */
    private fun recording(qualifier: String): String? {
        val text = qualifier.foldForSearch().trim()
        if (text.isEmpty() || GuestQualifier.containsMatchIn(text)) return null
        if (!RecordingWords.containsMatchIn(text)) return null
        return words(text.replace(UploadLabels, " ")).takeIf { RecordingWords.containsMatchIn(it) }
    }

    /** A dashed tail that only labels the upload ("- Remastered 2011") or credits a guest. */
    private fun onlyLabels(qualifier: String): Boolean {
        val text = qualifier.foldForSearch().trim()
        return text.isNotEmpty() && (GuestQualifier.containsMatchIn(text) || words(text.replace(UploadLabels, " ")).isEmpty())
    }

    private fun words(text: String): String = text.replace(NonWord, " ").trim()

    private fun longestSpelled(
        key: String,
        raw: String,
    ): String? {
        val lower = raw.lowercase()
        return key.split(' ').filter { it.length >= 2 && it in lower }.maxByOrNull { it.length }
    }
}
