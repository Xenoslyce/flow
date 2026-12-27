package io.github.aedev.flow.player.radio

import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.station.stationBaseKey
import io.github.aedev.flow.data.recommendation.music.station.stationSongKey
import java.util.IdentityHashMap

/**
 * Where radio finds songs. Each lane is one source's own idea of what comes next; [copyRank] says
 * which copy plays when two lanes find the same song (lower plays): a file needs no network,
 * YouTube Music's song is the clean audio, a video upload may carry an intro, and Bandcamp and
 * SoundCloud depend on clients Flow keeps for sites that change without notice. [LISTENING] is the
 * listener's own history (see [WildRadio]): the copy they played, unless another lane found one too.
 */
enum class RadioLane(
    val copyRank: Int,
) {
    YOUTUBE_MUSIC(1),
    YOUTUBE_VIDEO(2),
    FILES(0),
    SOUNDCLOUD(4),
    BANDCAMP(3),
    LISTENING(5),
}

/** What made a lane pick a song, shown as the song's "why is this playing" line. */
enum class RadioSignal {
    /** YouTube Music's own radio for a song. */
    RADIO,

    /** A Flow station: Flow's own engine over YouTube Music. */
    STATION,

    /** YouTube's up next list beside a video. */
    UP_NEXT,
    SAME_ARTIST,
    SAME_ALBUM,
    SAME_GENRE,

    /** SoundCloud's related tracks. */
    RELATED,

    /** Bandcamp's "you may also like". */
    RECOMMENDED,

    /** A search for the artist, where a source had no list of its own for the song. */
    ARTIST,

    /** Your listening: a song you often play right after this one. */
    PLAYED_AFTER,

    /** Your listening: a song you play in the same sittings as this one. */
    PLAYED_WITH,

    /** Your listening: another artist's song from the same year ([RadioWhy.about] is the year). */
    SAME_YEAR,

    /** Your listening: a song whose name or album shares a word with this one's ([RadioWhy.about] is the word). */
    TITLE_ECHO,

    /** Your listening: a song whose cover is in this one's colours. */
    COVER_COLOUR,

    /** Your listening: a song you keep playing at this time of day. */
    THIS_HOUR,

    /** Fork: your listening: a month's most played song ([RadioWhy.about] is the month, "2026-03"). */
    MONTH_TOP,

    /** Fork: your listening: a song you played in this month last year ([RadioWhy.about] is that month). */
    LAST_YEAR,

    /** Fork: your listening: a song you played often and haven't for a couple of months. */
    FADED,

    /** Fork: your listening: another artist's song from the seed's decade, not its year ([RadioWhy.about] is "1990s"). */
    SAME_DECADE,
}

/**
 * Why a radio song is playing: the [lane] and [signal] that picked it and what they started from
 * ([about]: a song title, an artist or a genre). [playedFrom] names another lane when a better
 * copy of the same song plays in its place. [fromDownload] marks a files pick that is one of Flow's
 * own downloads, which plays as the YouTube song it came from and is named as a download.
 */
data class RadioWhy(
    val lane: RadioLane,
    val signal: RadioSignal,
    val about: String = "",
    val playedFrom: RadioLane? = null,
    val fromDownload: Boolean = false,
    /** What Flow knows of the song beside the reason ([RadioNotes]), with [noteAbout] its detail. */
    val note: RadioNote? = null,
    val noteAbout: String = "",
    /**
     * The displaced copy the lane found, where a better copy plays in its place ([playedFrom]):
     * the song menu can switch to it. A song switched to it keeps the copy it replaced here, to switch back.
     */
    val original: MusicTrack? = null,
    /** Fork: the song follows one the listener chose themself ([about] names it), queued or played again ([RadioLeans]). */
    val leanedOn: RadioLeanKind? = null,
    /** Fork: a [RadioSignal.TITLE_ECHO] whose word is in the song's album rather than its name. */
    val echoInAlbum: Boolean = false,
)

/** A radio song, why it plays, and [tags]: its genre and tags where the source gave them, for tune chips. */
data class RadioPick(
    val track: MusicTrack,
    val why: RadioWhy,
    val tags: String = "",
)

/**
 * How big a share of radio each lane gets, 0 (off) to [MAX] each. Shares are weights: 6 and 2
 * mean three songs from the first lane for each one from the second. Saved as one line, so
 * adding a lane later keeps every saved dial.
 */
data class RadioShares(
    val youTubeMusic: Int = 6,
    val youTubeVideo: Int = 1,
    val files: Int = 2,
    val soundCloud: Int = 1,
    val bandcamp: Int = 1,
    val listening: Int = 1,
) {
    fun of(lane: RadioLane): Int =
        when (lane) {
            RadioLane.YOUTUBE_MUSIC -> youTubeMusic
            RadioLane.YOUTUBE_VIDEO -> youTubeVideo
            RadioLane.FILES -> files
            RadioLane.SOUNDCLOUD -> soundCloud
            RadioLane.BANDCAMP -> bandcamp
            RadioLane.LISTENING -> listening
        }

    fun with(
        lane: RadioLane,
        share: Int,
    ): RadioShares {
        val value = share.coerceIn(0, MAX)
        return when (lane) {
            RadioLane.YOUTUBE_MUSIC -> copy(youTubeMusic = value)
            RadioLane.YOUTUBE_VIDEO -> copy(youTubeVideo = value)
            RadioLane.FILES -> copy(files = value)
            RadioLane.SOUNDCLOUD -> copy(soundCloud = value)
            RadioLane.BANDCAMP -> copy(bandcamp = value)
            RadioLane.LISTENING -> copy(listening = value)
        }
    }

    /** The lanes that are on. */
    val active: List<RadioLane> get() = RadioLane.entries.filter { of(it) > 0 }

    /**
     * How many of [batch] songs [lane] should bring, at least one when it is on. The sources split
     * the batch; your listening reads only the phone, so it takes its share on top of theirs.
     */
    fun quota(
        lane: RadioLane,
        batch: Int,
    ): Int {
        val total = RadioLane.entries.filter { it == lane || it != RadioLane.LISTENING }.sumOf(::of)
        if (total == 0 || of(lane) == 0) return 0
        return ((batch * of(lane) + total - 1) / total).coerceAtLeast(1)
    }

    fun encode(): String = RadioLane.entries.joinToString(",") { "${it.name.lowercase()}=${of(it)}" }

    companion object {
        const val MAX = 10

        /** Reads [encode]'s line; a lane the line does not name keeps its default. */
        fun decode(line: String?): RadioShares =
            line.orEmpty().split(',').fold(RadioShares()) { shares, part ->
                val name = part.substringBefore('=').trim()
                val lane = RadioLane.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                val share = part.substringAfter('=', "").trim().toIntOrNull()
                if (lane == null || share == null) shares else shares.with(lane, share)
            }
    }
}

/**
 * Mixes the lanes' picks into one radio batch: lanes take turns by their shares (a smooth
 * weighted round robin, so a 6 to 1 split spreads the one through the six rather than bunching
 * it), a song two lanes found comes once, and the best copy of it plays (see [RadioLane.copyRank]).
 * A lane that runs dry gives its turns to the rest. Each lane's own order is kept: Flow's taste
 * ranking has already ordered it.
 */
internal object RadioBlend {
    /**
     * Per-batch accounting (ULTRA-041): every offered pick lands in exactly one bucket, so
     * [balanced] holds by construction and removals never vanish silently.
     */
    data class BlendLedger(
        val offered: Int = 0,
        val skippedServed: Int = 0,
        val duplicate: Int = 0,
        val emittedSkipped: Int = 0,
        val substituted: Int = 0,
        val emitted: Int = 0,
    ) {
        val balanced: Boolean get() = offered == emitted + skippedServed + duplicate + emittedSkipped
    }

    /** A mixed batch, and what each lane had left once the batch was full, for the next one. */
    data class Mixed(
        val picks: List<RadioPick>,
        val rest: Map<RadioLane, List<RadioPick>>,
        val ledger: BlendLedger = BlendLedger(),
    )

    fun mix(
        lanes: Map<RadioLane, List<RadioPick>>,
        shares: RadioShares,
        limit: Int,
        skip: (MusicTrack) -> Boolean = { false },
    ): Mixed {
        val queues = lanes.filterKeys { shares.of(it) > 0 }.mapValues { (_, picks) -> ArrayDeque(picks) }
        if (queues.isEmpty() || limit <= 0) return Mixed(emptyList(), lanes)
        val readings = Readings()
        val songs = SongIndex(readings)
        // Every lane's copies first, so a pick can play the best copy any lane holds; a pick that already plays another copy ranks as it.
        queues.forEach { (lane, picks) -> picks.forEach { songs.offer(it.track, it.why.playedFrom ?: lane) } }
        val credit = HashMap<RadioLane, Int>()
        val out = ArrayList<RadioPick>(limit)
        val taken = SongIndex(readings)
        // Fork (Dec 27): each song's version key under its versionless key, so one batch plays one version of a song.
        val versions = HashMap<String, String>()
        var offered = 0
        var skippedServed = 0
        var duplicate = 0
        var emittedSkipped = 0
        var substituted = 0
        while (out.size < limit) {
            val open = queues.filterValues { it.isNotEmpty() }.keys
            if (open.isEmpty()) break
            val weight = open.sumOf(shares::of)
            open.forEach { credit[it] = (credit[it] ?: 0) + shares.of(it) }
            val turn = open.maxWith(compareBy<RadioLane> { credit[it] ?: 0 }.thenBy { -it.ordinal })
            credit[turn] = (credit[turn] ?: 0) - weight
            val pick = queues.getValue(turn).removeFirst()
            offered++
            if (skip(pick.track)) {
                skippedServed++
                continue
            }
            if (!taken.offer(pick.track, turn)) {
                duplicate++
                continue
            }
            val best = songs.best(pick.track)
            // The same song id is no other copy: a download the files lane found plays as itself.
            val emitted =
                if (best == null || best.second == turn || best.first.videoId == pick.track.videoId) {
                    pick
                } else {
                    RadioPick(
                        best.first,
                        pick.why.copy(
                            playedFrom = best.second,
                            original =
                                pick.why.original ?: pick.track,
                        ),
                    )
                }
            // Admission re-checks the copy that will actually play: the lane's own track passing
            // says nothing about a substituted best copy another lane holds (ULTRA-041, B03).
            if (skip(emitted.track)) {
                emittedSkipped++
                continue
            }
            val key = emitted.track.stationSongKey()
            if (versions.getOrPut(stationBaseKey(key)) { key } != key) {
                duplicate++
                continue
            }
            if (emitted.track.videoId != pick.track.videoId) substituted++
            out += emitted
        }
        val ledger =
            BlendLedger(
                offered = offered,
                skippedServed = skippedServed,
                duplicate = duplicate,
                emittedSkipped = emittedSkipped,
                substituted = substituted,
                emitted = out.size,
            )
        return Mixed(out, queues.mapValues { (_, rest) -> rest.toList() }.filterValues { it.isNotEmpty() }, ledger)
    }

    /**
     * Songs by [SongIdentity]: a title key leads to the copies filed under it, and two copies are
     * one song when their credits share an artist. Each copy is filed under every reading of it,
     * so a SoundCloud "Artist - Song" upload meets the song YouTube Music credits properly.
     */
    private class SongIndex(
        private val readings: Readings,
    ) {
        private class Copy(
            val track: MusicTrack,
            val lane: RadioLane,
            val credit: SongIdentity.Credit,
        )

        private val byTitle = HashMap<String, MutableList<Copy>>()

        /** Files [track]; false when the same song is already filed. */
        fun offer(
            track: MusicTrack,
            lane: RadioLane,
        ): Boolean {
            val read = readings.of(track)
            if (find(read) != null) {
                keepBetter(track, lane, read)
                return false
            }
            read.forEach { byTitle.getOrPut(it.key) { ArrayList(2) }.add(Copy(track, lane, it.credit)) }
            return true
        }

        /** The best copy filed under any reading of [track]: an upload's own title may only meet a better copy through its other reading. */
        fun best(track: MusicTrack): Pair<MusicTrack, RadioLane>? =
            readings
                .of(track)
                .mapNotNull { reading -> byTitle[reading.key]?.firstOrNull { SongIdentity.sameArtist(it.credit, reading.credit) } }
                .minByOrNull { it.lane.copyRank }
                ?.let { it.track to it.lane }

        private fun keepBetter(
            track: MusicTrack,
            lane: RadioLane,
            read: List<Reading>,
        ) {
            read.forEach { reading ->
                val copies = byTitle[reading.key] ?: return@forEach
                val index = copies.indexOfFirst { SongIdentity.sameArtist(it.credit, reading.credit) }
                if (index >= 0 && lane.copyRank < copies[index].lane.copyRank) copies[index] = Copy(track, lane, reading.credit)
            }
        }

        private fun find(read: List<Reading>): Copy? =
            read.firstNotNullOfOrNull { reading ->
                byTitle[reading.key]?.firstOrNull { SongIdentity.sameArtist(it.credit, reading.credit) }
            }
    }

    private class Reading(
        val key: String,
        val credit: SongIdentity.Credit,
    )

    /** Each track's readings, worked out once per mix: both indexes and every lookup share them. */
    private class Readings {
        private val byTrack = IdentityHashMap<MusicTrack, List<Reading>>()
        private val batch = SongIdentity.Batch()

        fun of(track: MusicTrack): List<Reading> =
            byTrack.getOrPut(track) {
                batch.readings(track.title, track.artist).map { (title, artist) ->
                    Reading(batch.titleKey(title, artist), batch.credit(artist))
                }
            }
    }
}
