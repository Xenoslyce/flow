/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.recommendation.music

/** A Daily Mix is only seeds — the UI expands them into a shelf via related recall. */
data class DailyMixSeed(
    val label: String,
    val seedTrackIds: List<String>,
)

/**
 * Daily Mixes — Spotify-style auto-playlists built WITHOUT any genre taxonomy:
 * the structure is the user's own co-listening graph. Ported from the desktop
 * `music_brain/mixes.rs`.
 *
 * A real co-listening graph clusters by session. A brain that has plays but no
 * graph yet (a new install, or one that always plays single tracks) would get no
 * mixes at all, so it falls back to one mix per strong artist: the shelf appears
 * on day one and upgrades itself once sessions start chaining artists.
 */
internal object MusicBrainMixes {
    const val MAX_CANDIDATE_ARTISTS = 25
    const val CLUSTER_MAX_ARTISTS = 5
    const val MIN_COOC_WEIGHT = 1.0
    const val SEEDS_PER_MIX = 4
    const val MAX_MIXES_CAP = 8

    fun dailyMixes(
        brain: MusicBrain,
        nowMs: Long,
        maxMixes: Int,
        seedsPerMix: Int = SEEDS_PER_MIX,
    ): List<DailyMixSeed> {
        val cap = maxMixes.coerceIn(1, MAX_MIXES_CAP)
        if (brain.trackMeta.isEmpty()) return emptyList()

        val artistsWithTracks =
            brain.trackMeta.values.mapNotNullTo(HashSet()) { meta ->
                meta.artistKey.takeIf { it.isNotEmpty() }
            }
        val candidates =
            brain
                .topArtists(MAX_CANDIDATE_ARTISTS)
                .map { it.first }
                .filter { it in artistsWithTracks && !brain.isArtistBlocked(it) }

        val assigned = HashSet<String>()
        val mixes = ArrayList<DailyMixSeed>()
        for (anchor in candidates) {
            if (mixes.size >= cap) break
            if (anchor in assigned) continue
            assigned.add(anchor)

            val neighbors =
                candidates
                    .filter { it != anchor && it !in assigned }
                    .mapNotNull { c ->
                        brain.artistCooc[musicPairKey(anchor, c)]
                            ?.takeIf { it >= MIN_COOC_WEIGHT }
                            ?.let { c to it }
                    }.sortedByDescending { it.second }
                    .take(CLUSTER_MAX_ARTISTS - 1)
                    .map { it.first }
            neighbors.forEach { assigned.add(it) }

            val cluster = listOf(anchor) + neighbors
            if (cluster.size < 2) continue

            val pools = cluster.map { artist -> topTracksForArtist(brain, artist, nowMs, seedsPerMix) }
            val label =
                pools
                    .asSequence()
                    .mapNotNull { it.firstOrNull()?.second }
                    .firstOrNull()
                    .orEmpty()
            val seeds = roundRobinSeeds(pools, seedsPerMix)
            if (seeds.isEmpty()) continue
            mixes.add(DailyMixSeed(label.ifEmpty { "Daily" }, seeds))
        }
        if (mixes.isNotEmpty()) return mixes

        // Cold start: no graph yet, so one mix per artist the user actually plays.
        for (anchor in candidates) {
            if (mixes.size >= cap) break
            val top = topTracksForArtist(brain, anchor, nowMs, seedsPerMix)
            if (top.isEmpty()) continue
            mixes.add(DailyMixSeed(top.first().second.ifEmpty { "Daily" }, top.map { it.first }))
        }
        return mixes
    }

    /**
     * One seed per artist before any artist gets a second: a mix that opens with
     * four songs by the anchor is a discography, not a mix.
     */
    private fun roundRobinSeeds(
        pools: List<List<Pair<String, String>>>,
        limit: Int,
    ): List<String> {
        val seeds = ArrayList<String>(limit)
        var round = 0
        while (seeds.size < limit) {
            var added = false
            for (pool in pools) {
                if (seeds.size >= limit) break
                pool.getOrNull(round)?.let {
                    seeds.add(it.first)
                    added = true
                }
            }
            if (!added) break
            round++
        }
        return seeds
    }

    /**
     * The artist's best-rested tracks, highest ACT-R activation first, as
     * (trackId, display name). Rested tracks are excluded: a song skipped to rest
     * must not come straight back inside a mix.
     */
    private fun topTracksForArtist(
        brain: MusicBrain,
        artistKey: String,
        nowMs: Long,
        limit: Int,
    ): List<Pair<String, String>> {
        if (limit <= 0) return emptyList()
        return brain.trackMeta.entries
            .asSequence()
            .filter { it.value.artistKey == artistKey }
            .filterNot { MusicBrainSkips.isRested(brain, it.key, nowMs) }
            .map { it.key to it.value.artist }
            .sortedByDescending { (trackId, _) -> MusicBrainRanker.baseLevelActivation(brain, trackId, nowMs) }
            .take(limit)
            .toList()
    }
}
