package io.github.aedev.flow.player.radio

import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import kotlin.math.abs
import kotlin.math.min
import kotlin.random.Random

/**
 * A cover's main colour: [hue] in degrees, [saturation] and [lightness] from 0 to 1. Black, white
 * and grey covers have no hue worth the name, so they only meet each other, by how light they are.
 */
data class CoverColour(
    val hue: Float,
    val saturation: Float,
    val lightness: Float,
) {
    private val grey: Boolean get() = saturation < GREY_SATURATION || lightness < DARKEST || lightness > LIGHTEST

    /** How far apart two covers look, or null when they would not pass for the same colours. */
    fun distance(other: CoverColour): Float? {
        val light = abs(lightness - other.lightness)
        if (grey || other.grey) return light.takeIf { grey && other.grey && it <= GREY_LIGHTNESS }
        val turn = abs(hue - other.hue) % FULL_TURN
        val hueGap = min(turn, FULL_TURN - turn)
        val saturationGap = abs(saturation - other.saturation)
        if (hueGap > HUE_GAP || saturationGap > SATURATION_GAP || light > LIGHTNESS_GAP) return null
        return hueGap / HUE_GAP + saturationGap + light
    }

    private companion object {
        const val FULL_TURN = 360f
        const val HUE_GAP = 18f
        const val SATURATION_GAP = 0.35f
        const val LIGHTNESS_GAP = 0.25f
        const val GREY_SATURATION = 0.15f
        const val GREY_LIGHTNESS = 0.12f
        const val DARKEST = 0.1f
        const val LIGHTEST = 0.92f
    }
}

/** A song the listener has played, and its cover's colour when the cover is on the phone. */
data class WildSong(
    val track: MusicTrack,
    val colour: CoverColour? = null,
)

/**
 * What the listener's own history ties to the seed: songs played right [after] it, [with] it, and at [thisHour].
 * Fork: and what the monthly ledger shows, [monthTops] (a past month's most played song, with the month), [lastYear]
 * (played in this month last year) and [faded] (played often, rested a couple of months).
 */
data class WildLinks(
    val after: List<String> = emptyList(),
    val with: List<String> = emptyList(),
    val thisHour: List<String> = emptyList(),
    val monthTops: Map<String, String> = emptyMap(),
    val lastYear: List<String> = emptyList(),
    val faded: List<String> = emptyList(),
    /** Fork (Dec 27): for a song in [with], the song it keeps company with when that isn't the seed. */
    val withAbout: Map<String, String> = emptyMap(),
)

/**
 * The radio's "your listening" lane: songs from the listener's own history, each tied to the seed
 * by one reason. What they actually do comes first (played right after it, played in the same
 * sittings, played at this hour), then the looser links a big service would never show: another
 * artist's song from the same year, one whose name or album shares a word with the seed's, and
 * one whose cover is in the seed's colours. The reasons take turns, the played-after one first and
 * the rest in a fresh order each time, so two radios from one song differ; no artist comes more
 * than twice in a batch. The year, word, colour and hour links leave the seed's own artist out:
 * they are there to go somewhere else.
 */
internal object WildRadio {
    fun picks(
        seed: WildSong,
        songs: List<WildSong>,
        links: WildLinks,
        limit: Int,
        random: Random = Random.Default,
    ): List<RadioPick> {
        if (limit <= 0) return emptyList()
        val seedTrack = seed.track
        val isSeed = { song: WildSong ->
            song.track.videoId == seedTrack.videoId ||
                SongIdentity.sameSong(seedTrack.title, seedTrack.artist, song.track.title, song.track.artist)
        }
        val byId = songs.filterNot(isSeed).associateBy { it.track.videoId }
        val elsewhere = byId.values.filterNot { SongIdentity.sameArtist(it.track.artist, seedTrack.artist) }
        val reasons = LinkedHashMap<RadioSignal, ArrayDeque<RadioPick>>()

        fun offer(
            signal: RadioSignal,
            found: List<Pair<WildSong, String>>,
        ) {
            if (found.isNotEmpty()) reasons[signal] = ArrayDeque(found.map { (song, about) -> pick(song, signal, about) })
        }

        offer(RadioSignal.PLAYED_AFTER, links.after.mapNotNull(byId::get).map { it to seedTrack.title })
        val others = LinkedHashMap<RadioSignal, List<Pair<WildSong, String>>>()
        others[RadioSignal.PLAYED_WITH] =
            links.with.mapNotNull(byId::get).map { it to (links.withAbout[it.track.videoId] ?: seedTrack.title) }
        val awayIds = elsewhere.mapTo(HashSet()) { it.track.videoId }
        others[RadioSignal.THIS_HOUR] =
            links.thisHour
                .filter { it in awayIds }
                .mapNotNull(byId::get)
                .map { it to "" }
        others[RadioSignal.SAME_YEAR] =
            seedTrack.year
                ?.let { year -> elsewhere.filter { it.track.year == year }.shuffled(random).map { it to year.toString() } }
                .orEmpty()
        // Fork: the decade's songs leave out the seed's own year, which has its own reason.
        others[RadioSignal.SAME_DECADE] =
            seedTrack.year
                ?.let { year ->
                    elsewhere
                        .filter { song -> song.track.year?.let { it != year && it / 10 == year / 10 } == true }
                        .shuffled(random)
                        .map { it to "${year / 10 * 10}s" }
                }.orEmpty()
        others[RadioSignal.MONTH_TOP] =
            links.monthTops.mapNotNull { (id, month) -> byId[id]?.takeIf { id in awayIds }?.let { it to month } }
        others[RadioSignal.LAST_YEAR] =
            links.lastYear
                .filter { it in awayIds }
                .mapNotNull(byId::get)
                .map { it to "" }
        others[RadioSignal.FADED] =
            links.faded
                .filter { it in awayIds }
                .mapNotNull(byId::get)
                .map { it to "" }
        others[RadioSignal.TITLE_ECHO] = echoes(seedTrack, elsewhere).shuffled(random)
        others[RadioSignal.COVER_COLOUR] =
            seed.colour
                ?.let { colour ->
                    elsewhere
                        .mapNotNull { song -> song.colour?.let(colour::distance)?.let { song to it } }
                        .sortedBy { it.second }
                        .map { it.first to seedTrack.title }
                }.orEmpty()
        // Fork (Dec 28): a song your sittings tie to the seed is named for that tie. A looser reason (the hour, a year, a colour)
        // names only songs that fit the seed some other way, so it never reads as the reason a song got in.
        val tied = (links.after + links.with).toHashSet()
        others.keys.shuffled(random).forEach { signal ->
            val found = others.getValue(signal)
            offer(signal, if (signal == RadioSignal.PLAYED_WITH) found else found.filterNot { it.first.track.videoId in tied })
        }
        // Fork: a word the song's album shares, not its name, is said as its album's.
        return takeTurns(reasons, limit).map { pick ->
            val inAlbum = pick.why.signal == RadioSignal.TITLE_ECHO && pick.why.about !in echoWords(pick.track.title)
            if (inAlbum) pick.copy(why = pick.why.copy(echoInAlbum = true)) else pick
        }
    }

    /** Each song that shares a word of its name or album with the seed's, with the longest word they share. */
    private fun echoes(
        seed: MusicTrack,
        songs: List<WildSong>,
    ): List<Pair<WildSong, String>> {
        val seedWords = echoWords(seed.title) + echoWords(seed.album)
        if (seedWords.isEmpty()) return emptyList()
        return songs.mapNotNull { song ->
            (echoWords(song.track.title) + echoWords(song.track.album))
                .filter { it in seedWords }
                .maxWithOrNull(compareBy<String> { it.length }.thenBy { it })
                ?.let { song to it }
        }
    }

    /** The reasons take turns until [limit] songs are in, each song once and no artist more than [PER_ARTIST] times. */
    private fun takeTurns(
        reasons: LinkedHashMap<RadioSignal, ArrayDeque<RadioPick>>,
        limit: Int,
    ): List<RadioPick> {
        val out = ArrayList<RadioPick>(limit)
        val taken = HashSet<String>()
        val artists = ArrayList<String>()
        while (out.size < limit && reasons.isNotEmpty()) {
            val iterator = reasons.values.iterator()
            while (iterator.hasNext() && out.size < limit) {
                val queue = iterator.next()
                val next = generateSequence { queue.removeFirstOrNull() }.firstOrNull { fits(it, taken, artists, out) }
                if (next == null) {
                    iterator.remove()
                    continue
                }
                out += next
                taken += next.track.videoId
                artists += next.track.artist
            }
        }
        return out
    }

    private fun fits(
        pick: RadioPick,
        taken: Set<String>,
        artists: List<String>,
        out: List<RadioPick>,
    ): Boolean {
        val track = pick.track
        if (track.videoId in taken) return false
        if (artists.count { SongIdentity.sameArtist(it, track.artist) } >= PER_ARTIST) return false
        return out.none { SongIdentity.sameSong(it.track.title, it.track.artist, track.title, track.artist) }
    }

    private fun pick(
        song: WildSong,
        signal: RadioSignal,
        about: String,
    ) = RadioPick(song.track, RadioWhy(RadioLane.LISTENING, signal, about))

    /** Fork: [words], and none at all for a placeholder ("Unknown album"), which every untagged file shares. */
    private fun echoWords(text: String): Set<String> = if (RadioPlaceholders.isPlaceholder(text)) emptySet() else words(text)

    /** The words of a name worth echoing: three letters or more, with the words every other song has left out. */
    internal fun words(text: String): Set<String> =
        text
            .lowercase()
            .replace(BRACKETS, " ")
            .split(NOT_A_WORD)
            .filter { it.length >= MIN_WORD && it.any(Char::isLetter) && it !in COMMON }
            .toSet()

    private const val PER_ARTIST = 2
    private const val MIN_WORD = 3
    private val BRACKETS = Regex("""[(\[][^)\]]*[)\]]""")
    private val NOT_A_WORD = Regex("""[^\p{L}\p{N}]+""")

    /** Words that say nothing about a song: the small words, and what labels and uploaders add to names. */
    private val COMMON =
        setOf(
            "the",
            "and",
            "you",
            "your",
            "for",
            "with",
            "from",
            "that",
            "this",
            "are",
            "not",
            "all",
            "but",
            "was",
            "what",
            "when",
            "just",
            "like",
            "don",
            "can",
            "cant",
            "get",
            "got",
            "one",
            "out",
            "now",
            "how",
            "who",
            "why",
            "its",
            "ain",
            "aint",
            "let",
            "yeah",
            "she",
            "her",
            "him",
            "his",
            "they",
            "them",
            "our",
            "off",
            "too",
            "into",
            "feat",
            "featuring",
            "prod",
            "remix",
            "mix",
            "edit",
            "version",
            "live",
            "official",
            "audio",
            "video",
            "lyric",
            "lyrics",
            "visualizer",
            "type",
            "beat",
            "instrumental",
            "explicit",
            "clean",
            "radio",
            "single",
            "album",
            "original",
            "extended",
            "demo",
            "acoustic",
            "intro",
            "outro",
            "interlude",
            "part",
            "remaster",
            "remastered",
            "deluxe",
            "edition",
            "greatest",
            "hits",
            "best",
            "collection",
            "vol",
            "volume",
            "songs",
            "music",
            "song",
            "mixtape",
            "freestyle",
            "slowed",
            "reverb",
            "sped",
            "nightcore",
            "bonus",
            "track",
            "tape",
            "cover",
            // Fork: what an untagged file is called stands for no word of its own.
            "unknown",
            "untitled",
        )
}
