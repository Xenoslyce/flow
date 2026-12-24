package io.github.aedev.flow.data.music.identity

import io.github.aedev.flow.player.radio.RadioEdits
import io.github.aedev.flow.utils.foldForSearch
import kotlin.math.abs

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
    private val GuestStarts = listOf("feat", "ft", "with", "prod", "from")
    private val NonWord = Regex("""[^\p{L}\p{N}]+""")
    private val CreditSplit = Regex("""\s*(?:,|;|/|&|\+|\bx\b|\band\b|\bfeat\.?|\bft\.?|\bfeaturing\b|\bwith\b|\bvs\.?)\s*""")
    private const val TOPIC_SUFFIX = " - topic"

    // Lengths within this many seconds, or a tenth of the longer, are one recording's.
    private const val LENGTH_SLACK_SECONDS = 15
    private const val LENGTH_SLACK_SHARE = 10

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
            // Fork (Bandit's call, Dec 23): "(Sped-Up)", "(spedup)" and "(Reverbed)" are versions too, not the original.
            """\b(?:remix(?:es)?|mix|live|acoustic|instrumental|karaoke|cover|demo|edit|sped[\s-]*up|speed[\s-]*up|""" +
                """slowed|reverb(?:ed)?|nightcore|8d|vip|rework|bootleg|flip|version|extended|dub|unplugged|""" +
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

    /** How sure two plays are one recording; see [equivalence]. */
    enum class Equivalence { STRONG, MEDIUM, WEAK }

    /**
     * How sure the two plays are one recording, tiered by what their lengths say: [sameSong]
     * decides whether the strings name one song at all, and the lengths, in seconds as in
     * `MusicTrack.duration` (0 or less when unknown), tier it from there. Both lengths known and
     * close, within [LENGTH_SLACK_SECONDS] seconds or a tenth of the longer as radio copies are
     * judged, is [Equivalence.STRONG]; one song with a length unknown on a side is
     * [Equivalence.MEDIUM], because nothing contradicts it; one song whose known lengths are far
     * apart, or strings naming different songs, is [Equivalence.WEAK]. An unlabelled cover with
     * the same strings and a close length reads STRONG under these rules; that residual is
     * accepted, since strings and length alone cannot tell it from the song itself.
     */
    fun equivalence(
        aTitle: String,
        aArtist: String,
        aDurationSec: Int,
        bTitle: String,
        bArtist: String,
        bDurationSec: Int,
    ): Equivalence {
        if (!sameSong(aTitle, aArtist, bTitle, bArtist)) return Equivalence.WEAK
        // Fork: a fan edit ("Fixed", "with intro", "Bass Boosted") isn't the song it edits, however close its length.
        if (RadioEdits.markers(aTitle) != RadioEdits.markers(bTitle)) return Equivalence.WEAK
        if (aDurationSec <= 0 || bDurationSec <= 0) return Equivalence.MEDIUM
        val slack = maxOf(LENGTH_SLACK_SECONDS, maxOf(aDurationSec, bDurationSec) / LENGTH_SLACK_SHARE)
        return if (abs(aDurationSec - bDurationSec) <= slack) Equivalence.STRONG else Equivalence.WEAK
    }

    /** A song's title and credit as given, then as its title names them ([titleCredit]). */
    fun readings(
        title: String,
        artist: String,
    ): List<Pair<String, String>> = readings(title, artist, null)

    private fun readings(
        title: String,
        artist: String,
        batch: Batch?,
    ): List<Pair<String, String>> =
        listOfNotNull(
            title to artist,
            titleCredit(title, artist, batch)?.let { (credit, song) ->
                song to credit
            },
        )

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
    ): String = titleKey(title, artist, null)

    private fun titleKey(
        title: String,
        artist: String,
        batch: Batch?,
    ): String {
        val folded = title.foldForSearch()
        var text = (if (hasDash(folded)) folded.replace(Dashes, " - ") else folded).trim()
        val dash = text.indexOf(" - ")
        if (dash > 0 && sameArtist(credit(text.substring(0, dash), batch), credit(artist, batch))) text = text.substring(dash + 3)
        val versions = ArrayList<String>()
        if (text.any { it == '(' || it == '[' || it == '{' }) {
            text =
                Bracketed.replace(text) { match ->
                    recording(match.groupValues[1], batch)?.let(versions::add)
                    " "
                }
        }
        val tail = text.indexOf(" - ")
        if (tail > 0) {
            val qualifier = text.substring(tail + 3)
            val version = recording(qualifier, batch)
            if (version != null || onlyLabels(qualifier, batch)) {
                version?.let(versions::add)
                text = text.substring(0, tail)
            }
        }
        val song = if ("feat" in text || "ft" in text) text.replace(BareFeaturing, "") else text
        val base = words(song).ifEmpty { words(folded) }
        return if (versions.isEmpty()) base else base + " | " + versions.sorted().joinToString(" ")
    }

    /** Whether two credits name an artist in common. */
    fun sameArtist(
        a: String,
        b: String,
    ): Boolean = sameArtist(credit(a), credit(b))

    /** [sameArtist] for credits already read with [credit], when one is compared with many. */
    fun sameArtist(
        a: Credit,
        b: Credit,
    ): Boolean = a.artists.isNotEmpty() && b.artists.isNotEmpty() && (a.name == b.name || a.artists.any { it in b.artists })

    /** A credit read once: its [nameKey] and its [credits]. */
    class Credit internal constructor(
        internal val name: String,
        internal val artists: Set<String>,
    )

    fun credit(artist: String): Credit = Credit(nameKey(artist), credits(artist))

    /**
     * Reads many songs at once, such as a radio batch: each credit and each bracketed qualifier
     * is worked out once for the batch instead of once per song. Same answers as [titleKey],
     * [readings] and [credit]; one per batch, as it is not thread safe and keeps what it read.
     */
    class Batch {
        private val credits = HashMap<String, Credit>()
        private val recordings = HashMap<String, String>()
        private val labels = HashMap<String, Boolean>()

        fun credit(artist: String): Credit = credits.getOrPut(artist) { SongIdentity.credit(artist) }

        fun titleKey(
            title: String,
            artist: String = "",
        ): String = titleKey(title, artist, this)

        fun readings(
            title: String,
            artist: String,
        ): List<Pair<String, String>> = readings(title, artist, this)

        internal fun recording(qualifier: String): String? =
            recordings[qualifier] ?: recording(qualifier, null).also { recordings[qualifier] = it ?: NO_RECORDING }

        internal fun onlyLabels(qualifier: String): Boolean = labels.getOrPut(qualifier) { onlyLabels(qualifier, null) }
    }

    private const val NO_RECORDING = ""

    private fun credit(
        artist: String,
        batch: Batch?,
    ): Credit = batch?.credit(artist) ?: credit(artist)

    private fun recording(
        qualifier: String,
        batch: Batch?,
    ): String? = if (batch != null) batch.recording(qualifier)?.takeIf { it != NO_RECORDING } else recording(qualifier)

    private fun onlyLabels(
        qualifier: String,
        batch: Batch?,
    ): Boolean = batch?.onlyLabels(qualifier) ?: onlyLabels(qualifier)

    /**
     * The other reading of an upload titled "Artist - Song" by someone it does not credit, such
     * as a label: the artist and song the title names. Null when the title holds no such split.
     */
    fun titleCredit(
        title: String,
        uploader: String,
    ): Pair<String, String>? = titleCredit(title, uploader, null)

    private fun titleCredit(
        title: String,
        uploader: String,
        batch: Batch?,
    ): Pair<String, String>? {
        if (!hasDash(title)) return null
        val parts = title.split(Dashes, limit = 2)
        if (parts.size != 2) return null
        val (lead, song) = parts.map(String::trim)
        if (lead.isEmpty() || song.isEmpty() || sameArtist(credit(lead, batch), credit(uploader, batch))) return null
        if (onlyLabels(song, batch)) return null
        if (recording(song, batch) != null && words(song.foldForSearch().replace(RecordingWords, " ")).isEmpty()) return null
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
            if (mayList(folded)) {
                folded.split(CreditSplit).map(::words).filterTo(this) { it.isNotEmpty() }
            } else {
                words(folded).takeIf { it.isNotEmpty() }?.let(::add)
            }
        }
    }

    /** The recording a qualifier names, or null when it only labels the upload or credits a guest. */
    private fun recording(qualifier: String): String? {
        val text = qualifier.foldForSearch().trim()
        if (text.isEmpty() || guest(text)) return null
        if (!RecordingWords.containsMatchIn(text)) return null
        return words(text.replace(UploadLabels, " ")).takeIf { RecordingWords.containsMatchIn(it) }
    }

    /** A dashed tail that only labels the upload ("- Remastered 2011") or credits a guest. */
    private fun onlyLabels(qualifier: String): Boolean {
        val text = qualifier.foldForSearch().trim()
        return text.isNotEmpty() && (guest(text) || words(text.replace(UploadLabels, " ")).isEmpty())
    }

    /**
     * The regexes below only run on text that can match them: these checks look for the
     * characters every match needs, so a plain title skips the work and gets the same result.
     */
    private fun hasDash(text: String): Boolean = text.any { it == '-' || it == '–' || it == '—' }

    /** Whether [CreditSplit] can match lowercase [text]. */
    private fun mayList(text: String): Boolean =
        text.any { it == ',' || it == ';' || it == '/' || it == '&' || it == '+' || it == 'x' } ||
            "and" in text ||
            "feat" in text ||
            "ft" in text ||
            "with" in text ||
            "vs" in text

    /** [GuestQualifier] on trimmed lowercase [text]: every match starts with one of these words. */
    private fun guest(text: String): Boolean = GuestStarts.any { text.startsWith(it) } && GuestQualifier.containsMatchIn(text)

    /** [text]'s letters and digits, each run of anything else one space; ASCII without the regex. */
    private fun words(text: String): String {
        if (text.any { it.code >= 0x80 }) return text.replace(NonWord, " ").trim()
        val out = StringBuilder(text.length)
        var gap = false
        for (c in text) {
            if (c in 'a'..'z' || c in '0'..'9' || c in 'A'..'Z') {
                if (gap && out.isNotEmpty()) out.append(' ')
                gap = false
                out.append(c)
            } else {
                gap = true
            }
        }
        return out.toString()
    }

    private fun longestSpelled(
        key: String,
        raw: String,
    ): String? {
        val lower = raw.lowercase()
        return key.split(' ').filter { it.length >= 2 && it in lower }.maxByOrNull { it.length }
    }
}
