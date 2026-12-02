package io.github.aedev.flow.player

import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.MusicBrain
import io.github.aedev.flow.data.recommendation.music.MusicBrainParams
import io.github.aedev.flow.data.recommendation.music.MusicBrainRanker
import io.github.aedev.flow.data.recommendation.music.MusicRankInput
import io.github.aedev.flow.data.recommendation.music.musicPairKey
import io.github.aedev.flow.data.recommendation.music.primaryArtistKey

/**
 * Read-side taste data for one blend. [of] copies the maps under the engine's lock, so [orderForBlend]
 * stays pure and can run off the player thread without ever reading live brain state.
 */
data class MusicBlendSnapshot(
    val artistCooc: Map<String, Double> = emptyMap(),
    val genreAffinity: Map<String, Double> = emptyMap(),
    /** Genre provenance is not a field on [MusicTrack]; surfaces that have it pass it here. */
    val genreByTrackId: Map<String, String> = emptyMap(),
    val anchors: List<String> = emptyList(),
) {
    companion object {
        fun of(brain: MusicBrain): MusicBlendSnapshot =
            MusicBlendSnapshot(
                artistCooc = HashMap(brain.artistCooc),
                genreAffinity = HashMap(brain.genreAffinity),
                anchors = brain.topArtists(MusicBrainParams.COOC_ANCHOR_ARTISTS).map { it.first },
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
    if (distinct.size <= 1 || (brainSnapshot.artistCooc.isEmpty() && brainSnapshot.genreAffinity.isEmpty())) return distinct

    val inputs = distinct.map { MusicRankInput(trackId = it.videoId, artistKey = it.primaryArtistKey()) }
    val currentArtist = currentTrack?.primaryArtistKey()
    val anchors =
        buildList {
            addAll(brainSnapshot.anchors)
            if (currentArtist != null) add(currentArtist)
        }.distinct()
    val scores =
        inputs.map { input ->
            val cooc = coocScore(brainSnapshot, input.artistKey, anchors)
            val genre = brainSnapshot.genreByTrackId[input.trackId]?.trim()?.lowercase()
            val genreFit = genre?.let { brainSnapshot.genreAffinity[it] }?.coerceIn(0.0, 1.0) ?: 0.0
            COOC_WEIGHT * cooc + GENRE_WEIGHT * genreFit
        }
    val order =
        distinct.indices
            .sortedWith(compareByDescending<Int> { scores[it] }.thenBy { it })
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
