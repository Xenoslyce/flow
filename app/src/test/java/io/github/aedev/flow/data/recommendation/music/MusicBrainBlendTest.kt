/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.recommendation.music

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MusicBrainBlendTest {
    private val now = 1_700_000_000_000L

    private fun input(
        trackId: String,
        artistKey: String,
    ) = MusicRankInput(trackId = trackId, artistKey = artistKey)

    @Test
    fun `blend ratios always sum to one and wild is a slice of discovery`() {
        val ratios = MusicBrainRanker.blendRatios(discovery = 0.5, wild = 0.4)

        assertThat(ratios.sum()).isWithin(1e-9).of(1.0)
        assertThat(ratios[0]).isWithin(1e-9).of(0.5)
        assertThat(ratios[1]).isWithin(1e-9).of(0.3)
        assertThat(ratios[2]).isWithin(1e-9).of(0.2)
        assertThat(MusicBrainRanker.blendRatios(-1.0, 2.0).sum()).isWithin(1e-9).of(1.0)
    }

    @Test
    fun `blend returns every pick once and spaces the three kinds`() {
        val order = (0 until 40).toList()
        val kinds =
            order.associateWith { idx ->
                when (idx) {
                    in 0 until 20 -> MusicPickKind.KNOWN
                    in 20 until 30 -> MusicPickKind.FRESH
                    else -> MusicPickKind.WILD
                }
            }

        val blended = MusicBrainRanker.composeBlend(order, kinds, MusicBrainRanker.blendRatios(0.5, 0.5))

        assertThat(blended).containsExactlyElementsIn(order)
        assertThat(blended.count { kinds[it] == MusicPickKind.KNOWN }).isEqualTo(20)
        assertThat(blended.count { kinds[it] == MusicPickKind.FRESH }).isEqualTo(10)
        assertThat(blended.count { kinds[it] == MusicPickKind.WILD }).isEqualTo(10)
        assertThat(blended.take(10).map { kinds.getValue(it) }.toSet()).hasSize(3)
    }

    @Test
    fun `an empty bucket drops out without losing a pick`() {
        val order = (0 until 10).toList()
        val kinds = order.associateWith { MusicPickKind.KNOWN }

        val blended = MusicBrainRanker.composeBlend(order, kinds, MusicBrainRanker.blendRatios(0.8, 1.0))

        assertThat(blended).containsExactlyElementsIn(order)
    }

    @Test
    fun `auto is the absence of a blend`() {
        val brain = MusicBrain()

        assertThat(brain.userBlend()).isNull()
        assertThat(brain.blendDiscovery).isEqualTo(MusicBrainParams.BLEND_AUTO)
    }

    @Test
    fun `curveballs surface a wild artist on discovery`() {
        val brain = MusicBrain()
        brain.artistAffinity["UCknown"] = MusicAffinity(plays = 10, score = 0.9, lastPlayed = now)
        brain.seenArtists.add("UCknown")
        brain.blendDiscovery = 0.9
        brain.blendWild = 1.0
        val inputs = listOf(input("known", "UCknown")) + (0 until 5).map { input("wild$it", "UCwild$it") }

        val order = MusicBrainRanker.rank(brain, inputs, MusicBrainRanker.SURFACE_DISCOVER, now)

        assertThat(order.take(3).count { inputs[it].artistKey.startsWith("UCwild") }).isAtLeast(1)
    }

    @Test
    fun `zero curveballs keep the wild bucket out of the shelf`() {
        val brain = MusicBrain()
        (0 until 5).forEach { i ->
            brain.artistAffinity["UCknown$i"] = MusicAffinity(plays = 10, score = 0.9, lastPlayed = now)
            brain.seenArtists.add("UCknown$i")
        }
        (0 until 5).forEach { i ->
            brain.artistCooc[musicPairKey("UCknown0", "UCfresh$i")] = 3.0
        }
        brain.blendDiscovery = 0.9
        brain.blendWild = 0.0
        val inputs =
            (0 until 5).map { input("known$it", "UCknown$it") } +
                (0 until 5).map { input("fresh$it", "UCfresh$it") } +
                (0 until 5).map { input("wild$it", "UCwild$it") }

        val order = MusicBrainRanker.rank(brain, inputs, MusicBrainRanker.SURFACE_DISCOVER, now)

        assertThat(order.take(5).map { inputs[it].artistKey }).doesNotContain("UCwild0")
    }
}
