package io.github.aedev.flow.player

import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.MusicBlend
import io.github.aedev.flow.data.recommendation.music.MusicBlendMix
import io.github.aedev.flow.data.recommendation.music.MusicBrain
import io.github.aedev.flow.data.recommendation.music.MusicBrainParams
import io.github.aedev.flow.data.recommendation.music.MusicBrainRanker
import io.github.aedev.flow.data.recommendation.music.MusicPickKind
import io.github.aedev.flow.data.recommendation.music.MusicRankInput
import io.github.aedev.flow.data.recommendation.music.musicPairKey
import io.github.aedev.flow.data.recommendation.music.primaryArtistKey
import io.github.aedev.flow.data.recommendation.music.userBlend

/**
 * Read-side taste data for one blend. [of] copies the maps under the engine's lock, so [orderForBlend]
 * stays pure and can run off the player thread without ever reading live brain state.
 */
data class MusicBlendSnapshot(
    val artistCooc: Map<String, Double> = emptyMap(),
    val genreAffinity: Map<String, Double> = emptyMap(),
    /** Per-track genre from surfaces that know it; a track's own genre tag wins when present. */
    val genreByTrackId: Map<String, String> = emptyMap(),
    val anchors: List<String> = emptyList(),
    /** Artists the listener has actually played, so the blend can tell known from new. */
    val knownArtists: Set<String> = emptySet(),
    /** Null means Auto: the player keeps its score order and ignores the blend dials. */
    val blend: MusicBlend? = null,
) {
    companion object {
        fun of(brain: MusicBrain): MusicBlendSnapshot =
            MusicBlendSnapshot(
                artistCooc = HashMap(brain.artistCooc),
                genreAffinity = HashMap(brain.genreAffinity),
                anchors = brain.topArtists(MusicBrainParams.COOC_ANCHOR_ARTISTS).map { it.first },
                knownArtists = HashSet(brain.seenArtists),
                blend = brain.userBlend(),
            )
    }
}

fun MusicBrain.asBlendSnapshot(): MusicBlendSnapshot = MusicBlendSnapshot.of(this)

/**
 * Orders [tracks] as the next stretch of playback after [currentTrack]: co-listening and genre fit
 * decide the order, then the brain's artist spread breaks long same-artist runs (including the seam
 * at [currentTrack]). Duplicate ids collapse to their first entry; a cold brain is a pass-through.
 */
fun orderForBlend(
    tracks: List<MusicTrack>,
    currentTrack: MusicTrack?,
    brainSnapshot: MusicBlendSnapshot = MusicBlendSnapshot(),
): List<MusicTrack> {
    if (tracks.size <= 1) return tracks
    val distinct = tracks.distinctBy(MusicTrack::videoId)
    val cold = brainSnapshot.artistCooc.isEmpty() && brainSnapshot.genreAffinity.isEmpty()
    if (distinct.size <= 1 || (cold && brainSnapshot.blend == null)) return distinct

    val inputs =
        distinct.map {
            MusicRankInput(
                trackId = it.videoId,
                artistKey = it.primaryArtistKey(),
                genre = MusicBrainRanker.rankGenre(brainSnapshot.genreByTrackId[it.videoId] ?: it.genre),
                views = it.views,
            )
        }
    val currentArtist = currentTrack?.primaryArtistKey()
    val anchors =
        buildList {
            addAll(brainSnapshot.anchors)
            if (currentArtist != null) add(currentArtist)
        }.distinct()
    val kinds =
        brainSnapshot.blend?.let {
            distinct.indices.associateWith { idx ->
                val input = inputs[idx]
                when {
                    input.artistKey.isEmpty() || input.artistKey in brainSnapshot.knownArtists -> MusicPickKind.KNOWN
                    isAdjacent(brainSnapshot, input, anchors) -> MusicPickKind.FRESH
                    else -> MusicPickKind.WILD
                }
            }
        }
    val scores =
        inputs.mapIndexed { idx, input ->
            val cooc = coocScore(brainSnapshot, input.artistKey, anchors)
            val wildReach =
                if (kinds?.get(idx) == MusicPickKind.WILD) {
                    MusicBrainRanker.reach(input.views) * MusicBrainParams.WILD_REACH_WEIGHT
                } else {
                    0.0
                }
            COOC_WEIGHT * cooc + GENRE_WEIGHT * genreFit(brainSnapshot, input) + wildReach
        }
    val scored =
        distinct.indices
            .sortedWith(compareByDescending<Int> { scores[it] }.thenBy { it })
    val order =
        brainSnapshot.blend?.let { blend ->
            MusicBlendMix.composeBlend(scored, kinds.orEmpty(), MusicBlendMix.blendRatios(blend.discovery, blend.wild))
        } ?: scored
    val spread =
        MusicBrainRanker.spreadArtists(
            order = order,
            inputs = inputs,
            maxRun = MusicBrainParams.MAX_CONSECUTIVE_ARTIST,
            previousArtist = currentArtist,
        )
    return spread.map { distinct[it] }
}

/** Convenience for wiring from a caller that already holds the brain under its lock. */
fun orderForBlend(
    tracks: List<MusicTrack>,
    currentTrack: MusicTrack?,
    brain: MusicBrain,
): List<MusicTrack> = orderForBlend(tracks, currentTrack, MusicBlendSnapshot.of(brain))

private fun genreFit(
    snapshot: MusicBlendSnapshot,
    input: MusicRankInput,
): Double =
    input.genre
        ?.let { snapshot.genreAffinity[it] }
        ?.coerceIn(0.0, 1.0) ?: 0.0

private fun isAdjacent(
    snapshot: MusicBlendSnapshot,
    input: MusicRankInput,
    anchors: List<String>,
): Boolean =
    coocScore(snapshot, input.artistKey, anchors) > 0.0 ||
        genreFit(snapshot, input) > MusicBrainParams.ADJACENT_GENRE_THRESHOLD

private fun coocScore(
    snapshot: MusicBlendSnapshot,
    artistKey: String,
    anchors: List<String>,
): Double {
    if (artistKey.isEmpty()) return 0.0
    var best = 0.0
    for (anchor in anchors) {
        if (anchor.isEmpty() || anchor == artistKey) continue
        val weight = snapshot.artistCooc[musicPairKey(artistKey, anchor)] ?: continue
        best = maxOf(best, MusicBrainRanker.squash(weight))
    }
    return best
}

private const val COOC_WEIGHT = 0.75
private const val GENRE_WEIGHT = 0.25
