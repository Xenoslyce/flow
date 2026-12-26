package io.github.aedev.flow.data.recommendation.models

import kotlin.random.Random

/**
 * Fork (Milestone 2): how good a "closest song" match is, measured on the owner's own library. For each of up to
 * [SAMPLE] songs that share an artist with at least one other song, it finds the closest other song by the method under
 * test and counts a hit when that song is by the same artist. [MatchScore.chance] is what picking at random would score
 * on the same songs, so a method is only worth anything well above it. Artist is a stand-in for "sounds like" or "is
 * about the same thing", not the truth, but it's one the phone already knows and it moves when a method gets better.
 */
object MatchCheck {
    const val SAMPLE = 300
    private const val MIN_SONGS = 20
    private const val SEED = 26

    fun <T> score(
        items: List<T>,
        sameArtist: (T, T) -> Boolean,
        similarity: (T, T) -> Double,
    ): MatchScore? {
        if (items.size < MIN_SONGS) return null
        var songs = 0
        var hits = 0
        var chance = 0.0
        for (song in items.shuffled(Random(SEED))) {
            if (songs >= SAMPLE) break
            val others = items.filter { it !== song }
            val partners = others.count { sameArtist(song, it) }
            if (partners == 0) continue
            val closest = others.maxByOrNull { similarity(song, it) } ?: continue
            songs++
            if (sameArtist(song, closest)) hits++
            chance += partners.toDouble() / others.size
        }
        return if (songs == 0) null else MatchScore(songs, hits, chance / songs)
    }
}

/** A [MatchCheck] result: of [songs] tested, [hits] had a same-artist closest match; [chance] is the random rate. */
data class MatchScore(
    val songs: Int,
    val hits: Int,
    val chance: Double,
) {
    val rate: Double get() = hits.toDouble() / songs
}
