package io.github.aedev.flow.data.recommendation.music.station

import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicArtist
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.musicArtistKey
import io.github.aedev.flow.data.music.model.musicTitleKey
import io.github.aedev.flow.data.recommendation.music.MusicBrainParams
import io.github.aedev.flow.data.recommendation.music.musicAlbumKey
import kotlinx.serialization.Serializable

/**
 * How far a station reaches from its seed, counted in graph hops (OMEGA 10.7), so "how far it
 * goes" names a physical distance instead of a mood.
 */
enum class StationDepth(
    val hop: Int,
) {
    /** Same album, same artist, the local index and the artist's own channel. */
    THIS_ARTIST(0),

    /** The artists and songs the seed's related graph lists directly. */
    RELATED(1),

    /** The artists that co-occur with those: the second ring. */
    WIDER(2),

    /** Genre neighbours, from the local index's tags and a genre search. */
    EXPLORE(3),
    ;

    companion object {
        val DEFAULT = RELATED

        fun ofHop(hop: Int): StationDepth = entries.firstOrNull { it.hop == hop } ?: DEFAULT
    }
}

@Serializable
enum class StationSeedKind { TRACK, ARTIST, ALBUM, GENRE, LIKED }

/**
 * One thing a station starts from (OMEGA 10.1). Ids are empty when the seed has none: a local file
 * has no video id and a tag-only artist no channel, and the station then works from names alone.
 * [duration] is the length, in seconds, of the track the seed was built from (0 when unknown);
 * a track seed's twin is checked against it, which is what lets a seed with no file validate.
 */
@Serializable
data class StationSeed(
    val kind: StationSeedKind,
    val id: String = "",
    val name: String = "",
    val artist: String = "",
    val artistId: String = "",
    val album: String = "",
    val albumId: String = "",
    val genre: String = "",
    val duration: Int = 0,
) {
    companion object {
        fun track(track: MusicTrack): StationSeed {
            val primary = track.artists.firstOrNull()
            val uploader = primary?.name ?: track.artist
            // Fork (Dec 27): a fan's upload titled "Artist - Song", with no album, is the named artist's song. Its uploader
            // is no artist: the uploader's channel page read as the artist's own songs put a fan's other uploads in its station.
            val credited = SongIdentity.titleCredit(track.title, uploader)?.takeIf { track.album.isBlank() }
            return StationSeed(
                kind = StationSeedKind.TRACK,
                id = track.videoId,
                name = credited?.second ?: track.title,
                artist = credited?.first ?: uploader,
                artistId = if (credited != null) "" else primary?.id ?: track.channelId,
                album = track.album,
                albumId = track.albumId.orEmpty(),
                duration = track.duration,
            )
        }

        fun artist(track: MusicTrack): StationSeed {
            val primary = track.artists.firstOrNull()
            return StationSeed(
                kind = StationSeedKind.ARTIST,
                id = primary?.id ?: track.channelId,
                name = primary?.name ?: track.artist,
                artist = primary?.name ?: track.artist,
                artistId = primary?.id ?: track.channelId,
                duration = track.duration,
            )
        }

        fun album(track: MusicTrack): StationSeed =
            StationSeed(
                kind = StationSeedKind.ALBUM,
                id = track.albumId.orEmpty(),
                name = track.album,
                artist = track.artists.firstOrNull()?.name ?: track.artist,
                artistId = track.artists.firstOrNull()?.id ?: track.channelId,
                album = track.album,
                albumId = track.albumId.orEmpty(),
                duration = track.duration,
            )

        fun genre(name: String): StationSeed = StationSeed(kind = StationSeedKind.GENRE, name = name, genre = name)

        val Liked = StationSeed(kind = StationSeedKind.LIKED)
    }
}

/** Where a candidate was seen. Every one is reachable without signing in (OMEGA 10.2). */
enum class StationSource {
    LOCAL_INDEX,
    LIKED,
    HISTORY,
    RELATED_GRAPH,
    CHANNEL,
    ARTIST_SEARCH,
    GENRE_SEARCH,

    /** Fork (Milestone 2, A9): the next-song model's picks from the owner's songs and the rest of their listening history. */
    NEXT_SONG,
}

/**
 * One listing of a track: [source] named it [ring] hops out, under [via] (the node whose listing it
 * was). Several sightings of one song under different nodes are the co-listen signal.
 */
data class StationSighting(
    val track: MusicTrack,
    val ring: Int,
    val source: StationSource,
    val via: String = "",
    val genre: String = "",
)

/**
 * The scoring weights (OMEGA 10.3). They travel with the station row, so a station keeps the
 * balance it started with even after these defaults are retuned.
 */
@Serializable
data class StationWeights(
    val coListen: Double = 3.0,
    val sameChannel: Double = 1.0,
    val sameArtist: Double = 2.0,
    val sameAlbum: Double = 1.5,
    val sameGenre: Double = 1.0,
    val recency: Double = 0.75,
    val playCount: Double = 0.5,
    val liked: Double = 1.5,
    val brain: Double = 1.5,
    val skipPenalty: Double = 2.0,
    val skipPenaltyCap: Double = 6.0,
)

object StationParams {
    /** Fork (Milestone 2, A9): how many of the next-song model's picks join a station's first ring. */
    const val NEXT_SONG_PICKS = 12

    /** Fork (Milestone 2, A9): how many of its picks may come from listening history that Flow has no copy of. */
    const val HISTORY_PICKS = 6

    /** Fork (Milestone 2): a song that sounds just like the seed, to the mood model, gains this much; half as alike, half. */
    const val SOUND_WEIGHT = 1.5

    /**
     * A play that ends before this share of the song is a skip, and a negative signal. It is the
     * music brain's own skip window (its first milestone), so a station and the brain never
     * disagree about what counted as a skip.
     */
    val SKIP_THRESHOLD: Double = MusicBrainParams.milestones[0]

    /** Recent plays lift a candidate on this half-life. */
    const val RECENCY_HALF_LIFE_DAYS = 30.0

    /** The diversity window: at most [ARTIST_CAP] songs by one artist in any [WINDOW] in a row. */
    const val WINDOW = 10
    const val ARTIST_CAP = 2

    /**
     * A station starts only when one full diversity window can be built from its pool, counting at
     * most [ARTIST_CAP] songs per artist: below that it cannot keep its own promise.
     */
    const val MIN_VIABLE_POOL = WINDOW

    /** Songs a station hands the queue at a time, and the most it holds in reserve. */
    const val BATCH = 25
    const val MAX_PENDING = 300

    /** Songs a station remembers having played, to keep them from coming back. */
    const val MAX_EMITTED = 500

    /** How many first-ring nodes the second ring is read from, to bound the fan-out. */
    const val SECOND_RING_ANCHORS = 4

    /**
     * How a station shares its picks between rings at each depth. A deeper station leans on its
     * farthest ring but keeps the seed in sight; a ring that cannot be filled gives its share away.
     */
    fun ringShares(depth: StationDepth): List<Double> =
        when (depth) {
            StationDepth.THIS_ARTIST -> listOf(1.0)
            StationDepth.RELATED -> listOf(0.35, 0.65)
            StationDepth.WIDER -> listOf(0.2, 0.35, 0.45)
            StationDepth.EXPLORE -> listOf(0.15, 0.25, 0.3, 0.3)
        }
}

/** A track as the station row keeps it: enough to queue it again after a relaunch. */
@Serializable
data class StationTrack(
    val videoId: String,
    val title: String,
    val artist: String,
    val artistId: String = "",
    val thumbnailUrl: String = "",
    val duration: Int = 0,
    val album: String = "",
    val albumId: String = "",
    val channelId: String = "",
    val ring: Int = 0,
) {
    // A reserve is scanned many times per batch, so each track works its keys out once.
    @kotlinx.serialization.Transient
    private var songKeyMemo: String? = null

    @kotlinx.serialization.Transient
    private var artistKeyMemo: String? = null

    /** The song as every station compares songs; what the station row stores. */
    fun songKey(): String = songKeyMemo ?: stationSongKey(title, artist).also { songKeyMemo = it }

    /** The artist a station spaces by. */
    fun artistKey(): String = artistKeyMemo ?: musicArtistKey(artist).also { artistKeyMemo = it }

    fun toMusicTrack(): MusicTrack =
        MusicTrack(
            videoId = videoId,
            title = title,
            artist = artist,
            thumbnailUrl = thumbnailUrl,
            duration = duration,
            album = album,
            albumId = albumId.ifBlank { null },
            channelId = channelId,
            artists = listOf(MusicArtist(name = artist, id = artistId.ifBlank { null })),
        )

    companion object {
        fun of(
            track: MusicTrack,
            ring: Int,
        ): StationTrack {
            val primary = track.artists.firstOrNull()
            return StationTrack(
                videoId = track.videoId,
                title = track.title,
                artist = primary?.name ?: track.artist,
                artistId = primary?.id.orEmpty(),
                thumbnailUrl = track.thumbnailUrl,
                duration = track.duration,
                album = track.album,
                albumId = track.albumId.orEmpty(),
                channelId = track.channelId,
                ring = ring,
            )
        }
    }
}

/**
 * The station row (OMEGA 10.6): seed, depth, weights and what it already played, kept across a
 * relaunch in Room. [pending] is the ordered reserve a refill takes its next batch from; it is
 * rebuilt only once it runs dry, never regenerated per refill. [offered] are the songs handed to
 * the queue that have not played yet, so a refill never offers one twice while it is still
 * waiting; a song leaves [offered] for [emitted] only once the listener actually hears it
 * (ULTRA-025). Bans live in the feedback table.
 */
@Serializable
data class StationState(
    val seeds: List<StationSeed> = emptyList(),
    val depth: Int = StationDepth.DEFAULT.hop,
    val weights: StationWeights = StationWeights(),
    val filledDepth: Int = 0,
    val pending: List<StationTrack> = emptyList(),
    val offered: List<StationTrack> = emptyList(),
    val emitted: List<String> = emptyList(),
    val recentArtists: List<String> = emptyList(),
    val active: Boolean = false,
    val startedAt: Long = 0L,
    val updatedAt: Long = 0L,
) {
    val hasStation: Boolean get() = seeds.isNotEmpty()
}

/**
 * The song a track plays, shared by its official video, visualizer and audio upload. Built from the
 * credited artist alone. The title part keeps what makes a different recording (live, a remix) and
 * drops what only labels an upload, so versions of one song no longer share a key.
 */
internal fun stationSongKey(
    title: String,
    artist: String,
): String = SongIdentity.titleKey(title, artist) + "|" + musicArtistKey(artist)

/**
 * Fork (Dec 27): a [stationSongKey] without the version its title part names (sped up, slowed, a remix, live), so every
 * version of one song shares it and a radio can play just one of them.
 */
internal fun stationBaseKey(key: String): String = if (" | " in key) key.substringBefore(" | ") + "|" + key.substringAfterLast('|') else key

/**
 * [stationSongKey] before it kept recording qualifiers: every bracketed part was dropped, so a
 * song's live and remix uploads keyed as the song. Feedback written under this key is still read
 * (see the station engine); only the current key is ever written.
 */
internal fun legacyStationSongKey(
    title: String,
    artist: String,
): String = musicTitleKey(title, listOf(artist)) + "|" + musicArtistKey(artist)

/**
 * The one song key radio and stations share: a song's official video, its visualizer and its
 * audio upload get the same key, so neither plays the song twice. Stations store it, so its form
 * stays fixed; each track works it out once.
 */
internal fun MusicTrack.stationSongKey(): String = songKeyMemo ?: stationSongKey(title, firstCreditName()).also { songKeyMemo = it }

/** [legacyStationSongKey] for this track. */
internal fun MusicTrack.legacyStationSongKey(): String = legacyStationSongKey(title, firstCreditName())

/** Both keys this track's stored station feedback may sit under: its current key and the legacy one. */
internal fun MusicTrack.stationSongKeys(): Set<String> = setOf(stationSongKey(), legacyStationSongKey())

/**
 * [banned] as a station reads it for [candidates]: a ban stored under a candidate's legacy key
 * still bans the candidate, alongside bans already stored under current keys.
 */
internal fun bannedStationSongs(
    candidates: List<StationCandidate>,
    banned: Set<String>,
): Set<String> = banned + candidates.filter { it.track.legacyStationSongKey() in banned }.map { it.key }

/** The first credit's name; only an instanceof check, so safe on a list Gson filled with untyped maps (issue #996). */
private fun MusicTrack.firstCreditName(): String {
    val raw: List<*> = artists
    return (raw.firstOrNull() as? MusicArtist)?.name ?: artist
}

/** The artist a station spaces by: the credited name, folded, so a channel id and a tag agree. */
internal fun MusicTrack.stationArtistKey(): String = musicArtistKey(artists.firstOrNull()?.name ?: artist)

internal fun MusicTrack.stationAlbumKey(): String = musicAlbumKey(albumId, album)

internal val MusicTrack.isLocalFile: Boolean get() = LocalMediaIds.isLocal(videoId)
