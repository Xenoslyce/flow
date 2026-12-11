package io.github.aedev.flow.data.music.identity

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.text.Normalizer
import kotlin.random.Random

/**
 * Song keys are stored (play history, stations), so a faster [SongIdentity] has to give the same
 * keys as before. [ReferenceSongIdentity] is a frozen copy of the version every stored key came
 * from; these tests hold the live one to it on generated titles and credits.
 */
class SongIdentityKeysTest {
    @Test
    fun `keys match the stored form on generated titles`() {
        val random = Random(11)
        repeat(20_000) {
            val artist = artistName(random)
            val title = title(random, artist)
            val other = if (random.nextBoolean()) artistName(random) else artist
            assertThat(SongIdentity.titleKey(title, artist)).isEqualTo(ReferenceSongIdentity.titleKey(title, artist))
            assertThat(SongIdentity.titleKey(title)).isEqualTo(ReferenceSongIdentity.titleKey(title))
            assertThat(SongIdentity.readings(title, other)).isEqualTo(ReferenceSongIdentity.readings(title, other))
            assertThat(SongIdentity.titleCredit(title, other)).isEqualTo(ReferenceSongIdentity.titleCredit(title, other))
            assertThat(SongIdentity.credits(artist)).isEqualTo(ReferenceSongIdentity.credits(artist))
            assertThat(SongIdentity.nameKey(artist)).isEqualTo(ReferenceSongIdentity.nameKey(artist))
            assertThat(SongIdentity.sameArtist(artist, other)).isEqualTo(ReferenceSongIdentity.sameArtist(artist, other))
            assertThat(SongIdentity.searchWord(title, artist)).isEqualTo(ReferenceSongIdentity.searchWord(title, artist))
            assertThat(SongIdentity.creditWord(artist)).isEqualTo(ReferenceSongIdentity.creditWord(artist))
        }
    }

    @Test
    fun `every character folds and splits as before`() {
        for (code in 0 until 0x10000) {
            val c = code.toChar()
            val text = "Ab${c}C 1$c-$c x"
            assertThat(SongIdentity.nameKey(text)).isEqualTo(ReferenceSongIdentity.nameKey(text))
            assertThat(SongIdentity.titleKey("$text - Song $c (Live$c)", text))
                .isEqualTo(ReferenceSongIdentity.titleKey("$text - Song $c (Live$c)", text))
        }
    }

    private fun artistName(random: Random): String {
        val first = NAMES.random(random)
        return when (random.nextInt(8)) {
            0 -> first
            1 -> "$first ${JOINS.random(random)} ${NAMES.random(random)}"
            2 -> "$first - Topic"
            3 -> first.uppercase()
            4 -> "$first, ${NAMES.random(random)} & ${NAMES.random(random)}"
            5 -> "  $first  "
            6 -> ""
            else -> "$first ${JOINS.random(random)} ${NAMES.random(random)} ${JOINS.random(random)} ${NAMES.random(random)}"
        }
    }

    private fun title(
        random: Random,
        artist: String,
    ): String {
        val song = SONGS.random(random)
        val lead =
            when (random.nextInt(4)) {
                0 -> "$artist ${DASHES.random(random)} "
                1 -> "${NAMES.random(random)} ${DASHES.random(random)} "
                else -> ""
            }
        val tags = (0 until random.nextInt(3)).joinToString("") { " " + TAGS.random(random) }
        val tail = if (random.nextInt(4) == 0) " ${DASHES.random(random)} ${TAILS.random(random)}" else ""
        val guest =
            if (random.nextInt(6) ==
                0
            ) {
                " ${listOf("feat.", "ft", "featuring", "Feat").random(random)} ${NAMES.random(random)}"
            } else {
                ""
            }
        return lead + song + guest + tags + tail
    }

    private companion object {
        val NAMES =
            listOf(
                "The Weeknd",
                "Ariana Grande",
                "Simon & Garfunkel",
                "Beyoncé",
                "Sigur Rós",
                "Röyksopp",
                "Mötley Crüe",
                "宇多田ヒカル",
                "Кино",
                "Dua Lipa",
                "AC/DC",
                "Earth, Wind & Fire",
                "Max",
                "Alex",
                "Brandon",
                "Band of Horses",
                "Lil Nas X",
                "X Ambassadors",
                "Florence + the Machine",
                "Twenty One Pilots",
                "Panic! at the Disco",
                "deadmau5",
                "BTS (방탄소년단)",
                "Zoë",
                "with confidence",
                "Ftrs",
                "Featherweight",
                "Swedish House Mafia",
                "Ｆｕｌｌ Ｗｉｄｔｈ",
                "Mr. Oizo",
                "N.E.R.D",
                "Vs Self",
                "Andrew",
                "And One",
            )
        val JOINS = listOf("&", "and", "x", "X", "feat.", "ft.", "featuring", "with", "vs.", "vs", ",", ";", "/", "+")
        val DASHES = listOf("-", "–", "—", "-", "~")
        val SONGS =
            listOf(
                "Blinding Lights",
                "Rosé",
                "Fast Car",
                "Mixtape",
                "Liveforever",
                "Árvore",
                "東京",
                "Человек",
                "Song 2",
                "Version",
                "Live",
                "The Fix",
                "Waves",
                "X Gon' Give It to Ya",
                "Feather",
                "With or Without You",
                "And So It Goes",
                "From the Start",
                "Prodigy",
                "Vs. Everyone",
                "1999",
                "HD",
                "...",
                "",
            )
        val TAGS =
            listOf(
                "(Official Video)",
                "[Official Music Video]",
                "(Lyrics)",
                "{Lyric Video}",
                "(feat. Drake)",
                "[ft. Someone]",
                "(Remastered 2011)",
                "(Live at Wembley)",
                "(Acoustic)",
                "(Chromatics Remix)",
                "[Sped Up]",
                "(Slowed + Reverb)",
                "(Taylor's Version)",
                "(4K)",
                "[HD]",
                "(Prod. by Metro Boomin)",
                "(From \"Barbie\")",
                "(Visualizer)",
                "(Audio)",
                "(Explicit)",
                "(Radio Edit)",
                "(Extended Mix)",
                "(Instrumental)",
                "(Original Mix)",
                "(Demo)",
                "(Clean Version)",
                "(Mono)",
                "(VIP)",
                "(Nightcore)",
                "(8D Audio)",
                "(Album Version)",
                "(with Lewis Capaldi)",
                "(Live)",
                "()",
                "(",
            )
        val TAILS =
            listOf(
                "Remastered 2011",
                "Live",
                "Chromatics Remix",
                "Radio Edit",
                "Single Version",
                "feat. Guest",
                "Official Audio",
                "Acoustic Session",
                "Topic",
                "Part 2",
                "2019 Remaster",
                "Lyrics",
            )
    }
}

private val ReferenceDiacritics = Regex("\\p{Mn}+")

private fun String.referenceFold(): String = Normalizer.normalize(this, Normalizer.Form.NFD).replace(ReferenceDiacritics, "").lowercase()

private object ReferenceSongIdentity {
    private val Dashes = Regex("""\s+[–—-]\s+""")
    private val Bracketed = Regex("""[(\[{]([^)\]}]*)[)\]}]""")
    private val BareFeaturing = Regex("""\s+(?:feat\.?|ft\.?|featuring)\s.*$""")
    private val GuestQualifier = Regex("""^\s*(?:feat\.?|ft\.?|featuring|with|prod\.?|produced by|from)\s""")
    private val NonWord = Regex("""[^\p{L}\p{N}]+""")
    private val CreditSplit = Regex("""\s*(?:,|;|/|&|\+|\bx\b|\band\b|\bfeat\.?|\bft\.?|\bfeaturing\b|\bwith\b|\bvs\.?)\s*""")
    private const val TOPIC_SUFFIX = " - topic"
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

    fun same(
        titleA: String,
        artistA: String,
        titleB: String,
        artistB: String,
    ): Boolean = titleKey(titleA, artistA) == titleKey(titleB, artistB) && sameArtist(artistA, artistB)

    fun sameSong(
        titleA: String,
        artistA: String,
        titleB: String,
        artistB: String,
    ): Boolean {
        val other = readings(titleB, artistB)
        return readings(titleA, artistA).any { (title, artist) -> other.any { same(title, artist, it.first, it.second) } }
    }

    fun readings(
        title: String,
        artist: String,
    ): List<Pair<String, String>> = listOfNotNull(title to artist, titleCredit(title, artist)?.let { (credit, song) -> song to credit })

    fun searchWord(
        title: String,
        artist: String = "",
    ): String? = longestSpelled(titleKey(title, artist).substringBefore(" | "), title)

    fun creditWord(artist: String): String? = longestSpelled(nameKey(artist.referenceFold().split(CreditSplit).first()), artist)

    fun titleKey(
        title: String,
        artist: String = "",
    ): String {
        var text = title.referenceFold().replace(Dashes, " - ").trim()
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
        val base = words(text.replace(BareFeaturing, "")).ifEmpty { words(title.referenceFold()) }
        return if (versions.isEmpty()) base else base + " | " + versions.sorted().joinToString(" ")
    }

    fun sameArtist(
        a: String,
        b: String,
    ): Boolean {
        val left = credits(a)
        val right = credits(b)
        if (left.isEmpty() || right.isEmpty()) return false
        return nameKey(a) == nameKey(b) || left.any { it in right }
    }

    fun titleCredit(
        title: String,
        uploader: String,
    ): Pair<String, String>? {
        val parts = title.split(Dashes, limit = 2)
        if (parts.size != 2) return null
        val (lead, song) = parts.map(String::trim)
        if (lead.isEmpty() || song.isEmpty() || sameArtist(lead, uploader)) return null
        if (onlyLabels(song)) return null
        if (recording(song) != null && words(song.referenceFold().replace(RecordingWords, " ")).isEmpty()) return null
        return lead to song
    }

    fun nameKey(name: String): String =
        words(
            name
                .referenceFold()
                .trim()
                .removeSuffix(TOPIC_SUFFIX)
                .replace("&", " and "),
        )

    fun credits(artist: String): Set<String> {
        val folded = artist.referenceFold().trim().removeSuffix(TOPIC_SUFFIX)
        if (folded.isBlank()) return emptySet()
        return buildSet {
            add(nameKey(folded))
            folded.split(CreditSplit).map(::words).filterTo(this) { it.isNotEmpty() }
        }
    }

    private fun recording(qualifier: String): String? {
        val text = qualifier.referenceFold().trim()
        if (text.isEmpty() || GuestQualifier.containsMatchIn(text)) return null
        if (!RecordingWords.containsMatchIn(text)) return null
        return words(text.replace(UploadLabels, " ")).takeIf { RecordingWords.containsMatchIn(it) }
    }

    private fun onlyLabels(qualifier: String): Boolean {
        val text = qualifier.referenceFold().trim()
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
