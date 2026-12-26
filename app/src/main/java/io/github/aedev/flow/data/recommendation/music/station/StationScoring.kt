package io.github.aedev.flow.data.recommendation.music.station

import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.isHiddenArtist
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min

/** What a station knows about its seeds, so it can tell the same artist from a stranger. */
data class StationSeedFacts(
    val songKeys: Set<String> = emptySet(),
    val artistKeys: Set<String> = emptySet(),
    val channelIds: Set<String> = emptySet(),
    val albumKeys: Set<String> = emptySet(),
    val genres: Set<String> = emptySet(),
)

/** One song in the pool, every sighting of it folded together. */
data class StationCandidate(
    val track: MusicTrack,
    val key: String,
    val ring: Int,
    val sources: Set<StationSource>,
    /** Distinct related-graph listings that named this song: how often it is heard alongside them. */
    val coListens: Int,
    val genres: Set<String>,
)

/** What the music brain and the station's own row say about the listener (read-only). */
data class StationSignals(
    val plays: Map<String, Int> = emptyMap(),
    val lastPlayedAt: Map<String, Long> = emptyMap(),
    /** Skips under [StationParams.SKIP_THRESHOLD] in the brain's aversion window, per artist key. */
    val artistSkips: Map<String, Int> = emptyMap(),
    /** Songs resting after a skip under the threshold or a "Not interested". */
    val restedTracks: Set<String> = emptySet(),
    val likedTracks: Set<String> = emptySet(),
    /** Blocked and cooling artists, in every key form the brain matches. */
    val hiddenArtists: Set<String> = emptySet(),
    /** Song keys banned from every station, for good. */
    val bannedSongs: Set<String> = emptySet(),
    /** The station's own feedback (OMEGA 10.5): skips under the threshold per song key. */
    val stationSkips: Map<String, Int> = emptyMap(),
    /** Song keys liked while a station played them. */
    val stationLikes: Set<String> = emptySet(),
    /** Fork (Milestone 2): how alike each song sounds to the seed, 0..1, by video id; empty while the mood model is off. */
    val soundAlike: Map<String, Double> = emptyMap(),
)

/** A station's split of one candidate's score, for tests and the audit. */
data class StationScore(
    val candidate: StationCandidate,
    val total: Double,
)

/** Genre tags as the station compares them: one tag may carry several ("Rock; Indie"). */
internal fun genreKeys(raw: String): Set<String> =
    raw
        .split(';', '/', ',', '|')
        .map { it.trim().lowercase() }
        .filter { it.isNotEmpty() && it != "unknown" && it != "other" }
        .toSet()

internal object StationScoring {
    private const val CO_LISTEN_SATURATION = 4
    private const val PLAY_COUNT_SATURATION = 50

    /**
     * Folds every sighting of a song into one candidate. A song by a seed artist sits in ring 0
     * wherever it was seen: the ring is distance from the seed, not the listing that found it.
     * The seeds' own songs leave the pool, since a station plays its seed first.
     */
    fun merge(
        sightings: List<StationSighting>,
        facts: StationSeedFacts,
        preferLocal: Boolean,
    ): List<StationCandidate> {
        val byKey = LinkedHashMap<String, MutableList<StationSighting>>()
        for (sighting in sightings) {
            if (sighting.track.videoId.isBlank() || sighting.track.title.isBlank()) continue
            val key = sighting.track.stationSongKey()
            if (key in facts.songKeys) continue
            byKey.getOrPut(key) { ArrayList() }.add(sighting)
        }
        return byKey.map { (key, seen) ->
            val chosen =
                seen.firstOrNull { it.track.isLocalFile == preferLocal }?.track
                    ?: seen.first().track
            val seedArtist =
                chosen.stationArtistKey() in facts.artistKeys ||
                    (chosen.channelId.isNotBlank() && chosen.channelId in facts.channelIds)
            StationCandidate(
                track = chosen,
                key = key,
                ring = if (seedArtist) 0 else seen.minOf { it.ring },
                sources = seen.mapTo(LinkedHashSet()) { it.source },
                coListens =
                    seen
                        .filter { it.source == StationSource.RELATED_GRAPH && it.via.isNotEmpty() }
                        .mapTo(HashSet()) { it.via }
                        .size,
                genres = seen.flatMapTo(HashSet()) { genreKeys(it.genre) },
            )
        }
    }

    /** Banned songs, hidden artists and anything the music brain itself refused never reach a station. */
    fun excluded(
        candidate: StationCandidate,
        signals: StationSignals,
        brainKept: Set<String>?,
    ): Boolean =
        candidate.key in signals.bannedSongs ||
            candidate.track.isHiddenArtist(signals.hiddenArtists) ||
            (brainKept != null && candidate.track.videoId !in brainKept)

    fun score(
        candidate: StationCandidate,
        facts: StationSeedFacts,
        signals: StationSignals,
        weights: StationWeights,
        brainPosition: Double?,
        nowMs: Long,
    ): Double {
        val track = candidate.track
        var total = 0.0
        total += weights.coListen * min(candidate.coListens, CO_LISTEN_SATURATION) / CO_LISTEN_SATURATION.toDouble()
        if (track.channelId.isNotBlank() && track.channelId in facts.channelIds) total += weights.sameChannel
        if (track.stationArtistKey() in facts.artistKeys) total += weights.sameArtist
        val album = track.stationAlbumKey()
        if (album.isNotEmpty() && album in facts.albumKeys) total += weights.sameAlbum
        if (candidate.genres.any { it in facts.genres }) total += weights.sameGenre
        total += StationParams.SOUND_WEIGHT * (signals.soundAlike[track.videoId] ?: 0.0)
        signals.lastPlayedAt[track.videoId]?.let { at ->
            val days = ((nowMs - at).coerceAtLeast(0L)) / DAY_MS
            total += weights.recency * exp(-ln(2.0) * days / StationParams.RECENCY_HALF_LIFE_DAYS)
        }
        val plays = signals.plays[track.videoId] ?: 0
        if (plays > 0) total += weights.playCount * min(1.0, ln(1.0 + plays) / ln(1.0 + PLAY_COUNT_SATURATION))
        if (track.videoId in signals.likedTracks || candidate.key in signals.stationLikes) total += weights.liked
        if (brainPosition != null) total += weights.brain * (1.0 - brainPosition)
        // The brain rests a song on the same skip the station counts, so the song's own count is the larger of the two.
        val songSkips = maxOf(if (track.videoId in signals.restedTracks) 1 else 0, signals.stationSkips[candidate.key] ?: 0)
        val skips = songSkips + (signals.artistSkips[track.stationArtistKey()] ?: 0)
        total -= min(weights.skipPenaltyCap, weights.skipPenalty * skips)
        return total
    }

    /**
     * Scores and orders the pool: each ring best first, rings interleaved by the depth's shares.
     * [brainOrder] is the music brain's own ranking of the pool; its absence means the brain was
     * cold or unreachable, never that it refused everything.
     */
    fun rank(
        candidates: List<StationCandidate>,
        facts: StationSeedFacts,
        signals: StationSignals,
        weights: StationWeights,
        depth: StationDepth,
        brainOrder: List<String>?,
        nowMs: Long,
    ): List<StationCandidate> {
        val brainKept = brainOrder?.toHashSet()
        val positions =
            brainOrder
                ?.takeIf { it.size > 1 }
                ?.withIndex()
                ?.associate { (index, id) -> id to index / (brainOrder.size - 1).toDouble() }
        val kept = candidates.filter { it.ring <= depth.hop && !excluded(it, signals, brainKept) }
        val byRing =
            (0..depth.hop).map { ring ->
                kept
                    .filter { it.ring == ring }
                    .map { StationScore(it, score(it, facts, signals, weights, positions?.get(it.track.videoId), nowMs)) }
                    .sortedByDescending { it.total }
                    .map { it.candidate }
            }
        return StationSequencer.interleave(byRing, StationParams.ringShares(depth))
    }

    private const val DAY_MS = 24.0 * 60 * 60 * 1000
}
