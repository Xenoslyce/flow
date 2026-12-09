/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.recommendation.music

import io.github.aedev.flow.data.recommendation.music.MusicBrainRanker.SURFACE_DAILY_DISCOVER
import io.github.aedev.flow.data.recommendation.music.MusicBrainRanker.SURFACE_DISCOVER
import io.github.aedev.flow.data.recommendation.music.MusicBrainRanker.SURFACE_HEAVY_ROTATION
import io.github.aedev.flow.data.recommendation.music.MusicBrainRanker.SURFACE_QUICK_PICKS
import io.github.aedev.flow.data.recommendation.music.MusicBrainRanker.SURFACE_RADIO
import io.github.aedev.flow.data.recommendation.music.MusicBrainRanker.SURFACE_SIMILAR

/** How much of a shelf is new, and the known / fresh / wild mix that spends that budget. */
internal object MusicBlendMix {
    fun surfaceTargetNovelty(
        surface: String,
        appetite: Double,
    ): Double {
        val base =
            when (surface) {
                SURFACE_QUICK_PICKS, SURFACE_HEAVY_ROTATION -> 0.15
                SURFACE_RADIO -> 0.35
                SURFACE_SIMILAR -> 0.55
                SURFACE_DISCOVER, SURFACE_DAILY_DISCOVER -> 0.75
                else -> 0.30
            }
        val flex =
            when (surface) {
                SURFACE_RADIO, SURFACE_SIMILAR, SURFACE_DISCOVER, SURFACE_DAILY_DISCOVER -> {
                    (appetite - MusicBrainParams.DISCOVERY_NEUTRAL) * 0.5
                }

                else -> {
                    0.0
                }
            }
        return (base + flex).coerceIn(MusicBrainParams.NOVELTY_MIN, MusicBrainParams.NOVELTY_MAX)
    }

    /**
     * Radio's novelty target: a skip streak widens the station (SoundCloud), while a lane that
     * keeps missing narrows it again. Bounded so a bad run cannot turn radio into pure noise.
     */
    fun radioNoveltyTarget(
        appetite: Double,
        skipStreak: Int,
        laneMiss: Double,
    ): Double =
        (
            surfaceTargetNovelty(SURFACE_RADIO, appetite) -
                laneMiss.coerceIn(0.0, MusicBrainParams.LANE_MISS_CAP) * 0.5 +
                skipStreak.coerceIn(0, MusicBrainParams.RADIO_SKIP_STREAK_CAP) * MusicBrainParams.RADIO_SKIP_NOVELTY_STEP
        ).coerceIn(MusicBrainParams.NOVELTY_MIN, MusicBrainParams.NOVELTY_MAX)

    /** Known / fresh / wild shares for one discovery budget. The three always sum to one. */
    fun blendRatios(
        discovery: Double,
        wild: Double,
    ): DoubleArray {
        val d = discovery.coerceIn(0.0, 1.0)
        val w = wild.coerceIn(0.0, 1.0)
        return doubleArrayOf(1.0 - d, d * (1.0 - w), d * w)
    }

    /**
     * Smooth weighted round robin over the three buckets: each share is spent evenly
     * across the shelf instead of being front-loaded, and an empty bucket simply
     * drops out. Every candidate is returned exactly once.
     */
    fun composeBlend(
        order: List<Int>,
        kinds: Map<Int, MusicPickKind>,
        ratios: DoubleArray,
    ): List<Int> {
        val buckets = Array(3) { ArrayDeque<Int>() }
        for (idx in order) buckets[kinds.getValue(idx).ordinal].addLast(idx)
        val credit = DoubleArray(3)
        val result = ArrayList<Int>(order.size)
        repeat(order.size) {
            val nonEmpty = (0..2).filter { buckets[it].isNotEmpty() }
            if (nonEmpty.isEmpty()) return result
            // A zero-share bucket is filler only: it never takes a slot from a
            // bucket the listener actually asked for.
            val weighted = nonEmpty.filter { ratios[it] > 0.0 }
            val candidates = weighted.ifEmpty { nonEmpty }
            var choice = candidates.first()
            var best = Double.NEGATIVE_INFINITY
            for (bucket in candidates) {
                credit[bucket] += ratios[bucket]
                if (credit[bucket] > best) {
                    best = credit[bucket]
                    choice = bucket
                }
            }
            credit[choice] -= 1.0
            result.add(buckets[choice].removeFirst())
        }
        return result
    }
}
