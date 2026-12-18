package io.github.aedev.flow.data.recommendation.music

import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import java.time.YearMonth
import java.time.ZoneId

/**
 * Fork: what Flow remembers of one radio song and its artists, for the note beside the radio's
 * reason. Plays count the song from any source, so a SoundCloud copy of a song played on YouTube
 * Music is not new to the listener.
 */
data class RadioSongMemory(
    /** Counted plays: the monthly ledger's, or the newest-plays ring's when it holds more. */
    val plays: Int = 0,
    /** Plays under this exact video id, plus copies Strong-equivalent to it: the only count a note may quote. */
    val playsById: Int = plays,
    /** The newest play Flow can date, 0 when none: the ring's own time, else the end of the newest month with a play. */
    val lastPlayedAt: Long = 0L,
    /** [lastPlayedAt] restricted to the plays counted in [playsById]. */
    val lastPlayedAtById: Long = lastPlayedAt,
    /** Whether Flow remembers plays, or a like, of any artist the song credits. */
    val knownArtist: Boolean = false,
    /** Whether the listener likes any artist the song credits, matched by name. */
    val likedArtist: Boolean = false,
    /** Whether the song's primary artist is liked under its exact browse id: the only form a liked-note may claim. */
    val likedArtistById: Boolean = likedArtist,
)

/** Reads [RadioSongMemory] off the brain and the monthly ledger. Pure: called under the engine mutex. */
internal object MusicRadioMemory {
    fun read(
        brain: MusicBrain,
        ledger: MusicStatsLedger,
        tracks: List<MusicTrack>,
        zone: ZoneId,
    ): Map<String, RadioSongMemory> {
        if (tracks.isEmpty()) return emptyMap()
        val history = History.of(ledger)
        val artists = artistsKnown(brain, ledger)
        val tracksById = tracks.associateBy { it.videoId }
        return tracks.associate { it.videoId to song(it, brain, history, artists, zone, tracksById) }
    }

    private fun song(
        track: MusicTrack,
        brain: MusicBrain,
        history: History,
        artists: Map<String, Boolean>,
        zone: ZoneId,
        tracksById: Map<String, MusicTrack>,
    ): RadioSongMemory {
        val ids = HashSet<String>().apply { add(track.videoId) }
        for ((title, artist) in SongIdentity.readings(track.title, track.artist)) {
            history.idsBySong[SongIdentity.titleKey(title, artist)]
                ?.filterTo(ids) { SongIdentity.sameArtist(history.artistOf[it].orEmpty(), artist) }
        }
        val stamps = ids.flatMap { brain.trackPlays[it].orEmpty() }
        val ledgerPlays = ids.sumOf { history.plays[it] ?: 0 }
        val lastMonth = ids.mapNotNull { history.lastMonth[it] }.maxOrNull()
        val monthEnd = lastMonth?.let { monthEnd(it, zone) } ?: 0L
        // The exact id always counts; a folded copy counts only when Strong-equivalent to the
        // candidate. Ledger and brain store no duration for a played copy, so a copy outside
        // this batch has unknown length and reads Medium, never Strong.
        val strongIds = ids.filter { it == track.videoId || isStrongCopy(track, it, brain, history, tracksById) }
        val strongStamps = strongIds.flatMap { brain.trackPlays[it].orEmpty() }
        val strongMonthEnd =
            strongIds.mapNotNull { history.lastMonth[it] }.maxOrNull()?.let { monthEnd(it, zone) } ?: 0L
        val credits =
            buildSet {
                addAll(SongIdentity.credits(track.artist))
                track.artists.forEach { addAll(SongIdentity.credits(it.name)) }
            }
        return RadioSongMemory(
            plays = maxOf(ledgerPlays, stamps.size),
            playsById = maxOf(strongIds.sumOf { history.plays[it] ?: 0 }, strongStamps.size),
            lastPlayedAt = maxOf(stamps.maxOrNull() ?: 0L, monthEnd),
            lastPlayedAtById = maxOf(strongStamps.maxOrNull() ?: 0L, strongMonthEnd),
            knownArtist = credits.any { it in artists },
            likedArtist = credits.any { artists[it] == true },
            likedArtistById = primaryArtistId(track)?.let { brain.artistAffinity[it]?.liked == true } ?: false,
        )
    }

    /** Whether the folded copy [copyId] is [SongIdentity.Equivalence.STRONG] against [track]. */
    private fun isStrongCopy(
        track: MusicTrack,
        copyId: String,
        brain: MusicBrain,
        history: History,
        tracksById: Map<String, MusicTrack>,
    ): Boolean {
        val copy = tracksById[copyId]
        val meta = brain.trackMeta[copyId]
        val title = copy?.title ?: history.titleOf[copyId] ?: meta?.title.orEmpty()
        val artist = copy?.artist ?: history.artistOf[copyId] ?: meta?.artist.orEmpty()
        val duration = copy?.duration ?: 0
        return SongIdentity.equivalence(track.title, track.artist, track.duration, title, artist, duration) ==
            SongIdentity.Equivalence.STRONG
    }

    /** The primary artist's browse id verbatim (its credit id, else the channel), or null when the track carries none. */
    private fun primaryArtistId(track: MusicTrack): String? =
        track.artists
            .firstOrNull()
            ?.id
            ?.trim()
            ?.takeIf(String::isNotEmpty)
            ?: track.channelId.trim().takeIf(String::isNotEmpty)

    /** Every artist Flow remembers by [SongIdentity.nameKey], true for the ones the listener likes. */
    private fun artistsKnown(
        brain: MusicBrain,
        ledger: MusicStatsLedger,
    ): Map<String, Boolean> {
        val known = HashMap<String, Boolean>()
        for ((key, affinity) in brain.artistAffinity) {
            if (affinity.plays <= 0 && !affinity.liked) continue
            val name = SongIdentity.nameKey(affinity.display.ifBlank { key })
            if (name.isNotEmpty()) known[name] = known[name] == true || affinity.liked
        }
        for (month in ledger.months.values) {
            for ((key, plays) in month.artistPlays) {
                if (plays <= 0) continue
                val name = SongIdentity.nameKey(month.artistNames[key].orEmpty().ifBlank { key })
                if (name.isNotEmpty()) known.putIfAbsent(name, false)
            }
        }
        return known
    }

    /** The start of the month after [monthKey]: a play that month was no later than this. */
    private fun monthEnd(
        monthKey: String,
        zone: ZoneId,
    ): Long =
        runCatching {
            YearMonth
                .parse(monthKey)
                .plusMonths(1)
                .atDay(1)
                .atStartOfDay(zone)
                .toInstant()
                .toEpochMilli()
        }.getOrDefault(0L)

    /** The ledger's plays, folded by song: every id filed under a song key, with its credit and newest month. */
    private class History(
        val idsBySong: Map<String, Set<String>>,
        val artistOf: Map<String, String>,
        val titleOf: Map<String, String>,
        val plays: Map<String, Int>,
        val lastMonth: Map<String, String>,
    ) {
        companion object {
            fun of(ledger: MusicStatsLedger): History {
                val idsBySong = HashMap<String, MutableSet<String>>()
                val artistOf = HashMap<String, String>()
                val titleOf = HashMap<String, String>()
                val plays = HashMap<String, Int>()
                val lastMonth = HashMap<String, String>()
                for ((month, listening) in ledger.months) {
                    for ((id, count) in listening.trackPlays) {
                        if (count <= 0) continue
                        plays.merge(id, count, Int::plus)
                        if (lastMonth[id].orEmpty() < month) lastMonth[id] = month
                        listening.trackSongs[id]?.takeIf(String::isNotEmpty)?.let { idsBySong.getOrPut(it) { HashSet(2) }.add(id) }
                        listening.trackArtists[id]?.let { artistOf[id] = it }
                        listening.trackTitles[id]?.let { titleOf[id] = it }
                    }
                }
                return History(idsBySong, artistOf, titleOf, plays, lastMonth)
            }
        }
    }
}
