package io.github.aedev.flow.player

import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.data.recommendation.music.primaryArtistKey
import io.github.aedev.flow.data.recommendation.music.station.stationBaseKey
import io.github.aedev.flow.data.recommendation.music.station.stationSongKey

/**
 * Decides whether a playlist change opens a new radio session or continues the current one.
 *
 * The queue alone cannot tell the two apart: an in-queue skip and an explicit "Start radio" both
 * arrive as PLAYLIST_CHANGED, and a radio seeded from the playing track always looks like the
 * session it is meant to replace. An explicit request therefore carries its own seed.
 */
internal object MusicRadioPlanner {
    data class QueueContext(
        val reseed: Boolean,
        val explicit: Boolean,
        val knownIds: List<String>,
    )

    /**
     * [newQueue] marks a swap the player knows is a new queue though the song playing is in it, as
     * when a saved queue is loaded around it; the ids alone would read that as an edit.
     */
    fun resolveQueueContext(
        currentId: String,
        queueIds: List<String>,
        previousIds: List<String>?,
        explicitSeedId: String?,
        newQueue: Boolean = false,
    ): QueueContext {
        if (explicitSeedId == currentId) {
            return QueueContext(reseed = true, explicit = true, knownIds = queueIds)
        }
        if (newQueue) return QueueContext(reseed = true, explicit = false, knownIds = queueIds)

        val previous =
            previousIds
                ?: return QueueContext(reseed = true, explicit = false, knownIds = queueIds)

        // Same session when the track was already part of the previous queue: skips and queue
        // jumps rebuild the playlist (sometimes with a pruned list), but the user never left
        // their queue — only a track from OUTSIDE it reseeds.
        val sameContext = previous == queueIds || currentId in previous
        if (!sameContext) {
            return QueueContext(reseed = true, explicit = false, knownIds = queueIds)
        }

        // A pruned rebuild (stale mirror) must not shrink the known context.
        val knownIds = if (queueIds.size < previous.size) (previous + queueIds).distinct() else queueIds
        return QueueContext(reseed = false, explicit = false, knownIds = knownIds)
    }

    /**
     * The list under the toggle is the up-next buffer, so it is ordered once here and consumed
     * from the head. Ordering it for display and re-ordering it again at append time is what made
     * the queue fill with tracks other than the ones on screen.
     */
    const val MAX_POOL_SIZE = 100

    /** How many already-served songs a station remembers to keep from coming back. */
    const val MAX_STATION_HISTORY = 500

    /**
     * Songs one artist may hold in the station at a time.
     *
     * US webcasting's sound recording performance complement allows four songs per artist in any
     * three hours — roughly fifty tracks — and that is the loosest any licensed radio product
     * runs. Artist variety is also the dimension listeners actually register as diversity, so two
     * across a hundred-track pool sits deliberately well inside the legal floor.
     */
    const val MAX_TRACKS_PER_ARTIST = 2

    /** For a feed that spreads artists itself (a station's own window), so the pool keeps what it was handed. */
    const val NO_ARTIST_CAP = Int.MAX_VALUE

    /**
     * The song a track plays rather than the upload it is: a song's official video, its visualizer
     * and its auto-generated audio upload share one key, so a station never holds two of them.
     */
    internal fun MusicTrack.songKey(): String = stationSongKey()

    /**
     * The songs and uploads already taken. A track is new only when neither its upload id nor its
     * song is here: the same upload can arrive under two spellings of its title or artist, and the
     * queue's list keys rows by upload id, so a repeated id crashes it.
     */
    private class Taken(
        tracks: Collection<MusicTrack>,
    ) {
        private val ids = HashSet<String>(tracks.size * 2)
        private val songs = HashSet<String>(tracks.size * 2)

        init {
            tracks.forEach {
                ids += it.videoId
                songs += it.songKey()
            }
        }

        operator fun contains(track: MusicTrack): Boolean = track.videoId in ids || track.songKey() in songs

        /** Takes [track] if it is new, and says whether it was. */
        fun claim(track: MusicTrack): Boolean {
            if (track in this) return false
            ids += track.videoId
            songs += track.songKey()
            return true
        }
    }

    /** Identity a station uses for its no-repeat window. */
    fun keyOf(track: MusicTrack): String = track.songKey()

    /**
     * Fork (R.2): every key [track] goes by, as given and as an "Artist - Song" title names it, so a reupload titled
     * that way is known as the song it copies. Fork (Dec 27): and each without its version ([stationBaseKey]), so a radio
     * that played the song doesn't play its sped up or slowed version too.
     */
    fun keysOf(track: MusicTrack): List<String> {
        val keys =
            listOf(track.songKey()) +
                SongIdentity.readings(track.title, track.artist).drop(1).map { (title, artist) -> stationSongKey(title, artist) }
        return (keys + keys.map(::stationBaseKey)).distinct()
    }

    /** Drops candidates the station already served, so a refill cannot bring a song back. */
    fun unserved(
        candidates: List<MusicTrack>,
        servedKeys: Set<String>,
    ): List<MusicTrack> =
        candidates
            .asSequence()
            .filterNot { it.songKey() in servedKeys }
            .distinctBy { it.songKey() }
            .toList()

    /** The pool a fresh station starts with. */
    fun seedPool(
        candidates: List<MusicTrack>,
        current: MusicTrack?,
        queue: List<MusicTrack>,
        artistCap: Int = MAX_TRACKS_PER_ARTIST,
    ): List<MusicTrack> {
        val taken = Taken(queue + listOfNotNull(current))
        return capArtists(
            candidates.filter(taken::claim),
            emptyMap(),
            artistCap,
        ).take(MAX_POOL_SIZE)
    }

    /**
     * Drops an artist's surplus tracks, keeping the order it was handed. Ranking and artist spread
     * run first, so the survivors are that artist's best-placed entries rather than an arbitrary
     * two.
     */
    private fun capArtists(
        tracks: List<MusicTrack>,
        alreadyHeld: Map<String, Int>,
        artistCap: Int = MAX_TRACKS_PER_ARTIST,
    ): List<MusicTrack> {
        val counts = HashMap(alreadyHeld)
        return tracks.filter { track ->
            val key = track.primaryArtistKey()
            val held = counts.getOrDefault(key, 0)
            if (held >= artistCap) {
                false
            } else {
                counts[key] = held + 1
                true
            }
        }
    }

    fun artistCounts(tracks: List<MusicTrack>): Map<String, Int> = tracks.groupingBy { it.primaryArtistKey() }.eachCount()

    /** Grows the pool without disturbing what is already in it, and without letting it run away. */
    fun growPool(
        existing: List<MusicTrack>,
        incoming: List<MusicTrack>,
        current: MusicTrack?,
        queue: List<MusicTrack>,
        artistCap: Int = MAX_TRACKS_PER_ARTIST,
    ): List<MusicTrack> {
        val room = MAX_POOL_SIZE - existing.size
        if (room <= 0) return existing
        val taken = Taken(existing + queue + listOfNotNull(current))
        val fresh =
            capArtists(
                incoming.filter(taken::claim),
                artistCounts(existing),
                artistCap,
            ).take(room)
        return if (fresh.isEmpty()) existing else existing + fresh
    }

    const val MAX_RADIO_ANCHORS = 8

    /**
     * The tracks a station refills from once YouTube's continuation runs out: the seed and the
     * songs YouTube placed closest to it. Refilling from the newest tail instead chains each mix
     * off the last one, and a few hops later the station has wandered off the seed's genre.
     */
    fun radioAnchors(
        seedId: String,
        firstPage: List<MusicTrack>,
    ): List<String> =
        (listOf(seedId) + firstPage.map { it.videoId })
            .filterNot(MusicIds::isOffYouTube)
            .distinct()
            .take(MAX_RADIO_ANCHORS)

    fun nextAnchor(
        anchors: List<String>,
        used: Set<String>,
    ): String? = anchors.firstOrNull { it !in used }

    /** A saved pool as the planner would have built it: one entry per upload and per song. */
    fun cleanPool(pool: List<MusicTrack>): List<MusicTrack> {
        val taken = Taken(emptyList())
        return pool.filter(taken::claim)
    }

    /** What the queue takes next: the head of the list the user is looking at, in that order. */
    fun nextBatch(
        pool: List<MusicTrack>,
        queue: List<MusicTrack>,
        limit: Int,
    ): List<MusicTrack> {
        val queued = Taken(queue)
        return pool.filterNot { it in queued }.take(limit)
    }
}
