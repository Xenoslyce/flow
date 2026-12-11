package io.github.aedev.flow.player.radio

import io.github.aedev.flow.data.recommendation.music.musicArtistKey
import io.github.aedev.flow.utils.foldForSearch
import kotlin.math.log10

/**
 * A radio tune chip's idea, read from its title, so every source follows the chip and not only
 * YouTube Music. YouTube Music tunes its own songs on its server; Flow tunes the other sources the
 * same way on the phone, from what it knows about you and about each song:
 * - Familiar: songs you played, then artists you know and your own files
 * - Discover: artists you never played, and nothing you played often
 * - Popular: the most played and liked songs on their sites
 * - Deep cuts: the quieter songs of artists you know
 * - Energy (workout, pump up, party, upbeat): songs whose genre, tags or title read as high energy
 * - Calm (chill, relax, sleep, focus, downbeat): songs that read as calm
 *
 * Any other chip, All included, keeps each source's own order. The chips' titles are YouTube's,
 * in the app's language; a title no word here matches is treated as All.
 */
internal enum class RadioTune(
    private val words: List<String>,
) {
    ALL(emptyList()),
    FAMILIAR(listOf("familiar")),
    DISCOVER(listOf("discover", "new to you", "fresh")),
    POPULAR(listOf("popular", "hits", "top ")),
    DEEP_CUTS(listOf("deep")),
    ENERGY(listOf("workout", "pump", "energ", "party", "upbeat", "hype", "gym", "dance")),
    CALM(listOf("chill", "relax", "calm", "sleep", "focus", "downbeat", "mellow", "unwind")),
    ;

    companion object {
        fun of(title: String?): RadioTune {
            val folded = " " + title.orEmpty().foldForSearch().trim() + " "
            return entries.firstOrNull { tune -> tune.words.any(folded::contains) } ?: ALL
        }
    }
}

/** What a tune knows about you: plays per song id, and the artists you play (keys and names, lowercase). */
internal class RadioTaste(
    val plays: Map<String, Int> = emptyMap(),
    val knownArtists: Set<String> = emptySet(),
)

internal object RadioTuning {
    /**
     * One source's picks in [tune]'s order, the best fits first and each source's own order kept
     * between equals. Picks that go against the tune leave: a calm song under Energy, an energetic
     * one under Calm, a song you played often under Discover.
     */
    fun order(
        tune: RadioTune,
        picks: List<RadioPick>,
        taste: RadioTaste,
    ): List<RadioPick> {
        if (tune == RadioTune.ALL || picks.isEmpty()) return picks
        return picks
            .map { it to score(tune, it, taste) }
            .filter { (_, score) -> score > AGAINST }
            .withIndex()
            .sortedWith(compareByDescending<IndexedValue<Pair<RadioPick, Double>>> { it.value.second }.thenBy { it.index })
            .map { it.value.first }
    }

    internal fun score(
        tune: RadioTune,
        pick: RadioPick,
        taste: RadioTaste,
    ): Double {
        val played = (taste.plays[pick.track.videoId] ?: 0).coerceAtMost(PLAYS_CAP)
        // Your own files are yours whether or not the engine has met their artist yet.
        val known = pick.why.lane == RadioLane.FILES || knows(taste, pick)
        val reach = log10(1.0 + pick.track.views + pick.track.likes * LIKE_WEIGHT)
        return when (tune) {
            RadioTune.ALL -> 0.0
            RadioTune.FAMILIAR -> played + (if (known) KNOWN else 0.0)
            RadioTune.DISCOVER -> if (played >= OFTEN) AGAINST else (if (known) 0.0 else KNOWN) + (if (played == 0) 1.0 else 0.0)
            RadioTune.POPULAR -> reach + played * OWN_PLAY
            RadioTune.DEEP_CUTS -> (if (known) KNOWN else 0.0) + (if (played == 0) 1.0 else 0.0) - reach * DEEP_REACH
            RadioTune.ENERGY -> mood(pick, ENERGY_WORDS, CALM_WORDS)
            RadioTune.CALM -> mood(pick, CALM_WORDS, ENERGY_WORDS)
        }
    }

    /** How much [pick] reads as [toward] rather than [away]; reading as [away] alone puts it against the tune. */
    private fun mood(
        pick: RadioPick,
        toward: List<String>,
        away: List<String>,
    ): Double {
        val text = wordsOf(listOf(pick.tags, pick.track.title, pick.track.album, pick.why.about).joinToString(" "))
        val yes = toward.count(text::contains)
        val no = away.count(text::contains)
        return if (yes == 0 && no > 0) AGAINST else (yes - no).toDouble()
    }

    /** [text] as whole words between spaces, so "house" never matches "household". */
    private fun wordsOf(text: String): String = " " + text.foldForSearch().replace(NOT_WORD, " ").trim() + " "

    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

    private fun knows(
        taste: RadioTaste,
        pick: RadioPick,
    ): Boolean {
        if (taste.knownArtists.isEmpty()) return false
        val credits =
            pick.track.artists
                .map { it.id to it.name }
                .ifEmpty { listOf(null to pick.track.artist) }
        return credits.any { (id, name) ->
            val byName = name.trim().lowercase()
            musicArtistKey(id, name) in taste.knownArtists || (byName.isNotEmpty() && byName in taste.knownArtists)
        }
    }

    /** Words that read as high energy in a genre, a tag line or a title. */
    private val ENERGY_WORDS =
        listOf(
            "drill",
            "trap",
            "hardstyle",
            "phonk",
            "edm",
            "house",
            "techno",
            "dubstep",
            "drum and bass",
            "dnb",
            "metal",
            "punk",
            "rock",
            "hyperpop",
            "rage",
            "workout",
            "gym",
            "hype",
            "bass boosted",
            "sped up",
            "nightcore",
            "club",
            "dance",
            "party",
            "banger",
            "crunk",
            "grime",
            "jersey",
            "breakcore",
            "hardcore",
        ).map { " $it " }

    /** Words that read as calm. */
    private val CALM_WORDS =
        listOf(
            "lofi",
            "lo fi",
            "ambient",
            "chill",
            "acoustic",
            "piano",
            "jazz",
            "soul",
            "downtempo",
            "sleep",
            "relax",
            "calm",
            "slowed",
            "unplugged",
            "instrumental",
            "classical",
            "folk",
            "bossa",
            "mellow",
            "study",
            "meditation",
            "dream pop",
            "shoegaze",
            "ballad",
            "lullaby",
            "reverb",
        ).map { " $it " }

    private const val AGAINST = -1_000.0
    private const val KNOWN = 5.0
    private const val OFTEN = 3
    private const val PLAYS_CAP = 10
    private const val LIKE_WEIGHT = 10
    private const val OWN_PLAY = 0.2
    private const val DEEP_REACH = 0.5
}
