/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.recommendation.music

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MusicBrainTransitionTest {
    private val now = 1_700_000_000_000L

    private fun signal(
        trackId: String,
        artistKey: String,
    ) = MusicSignal(
        trackId = trackId,
        artistKey = artistKey,
        artistDisplay = artistKey,
        percentPlayed = 1.0,
        title = trackId,
    )

    @Test
    fun `a counted listen records only the forward transition`() {
        val brain = MusicBrain()

        MusicBrainLearn.applyMusicSignal(
            brain,
            signal("next", "UCa"),
            listOf(1.0),
            now,
            coArtist = "UCb",
            coTrack = "previous",
        )

        assertThat(brain.trackTransitions[musicTransitionKey("previous", "next")]).isEqualTo(1.0)
        assertThat(brain.trackTransitions[musicTransitionKey("next", "previous")]).isNull()
    }

    @Test
    fun `transition score is directional and ignores the seeded anchor itself`() {
        val brain = MusicBrain()
        brain.trackTransitions[musicTransitionKey("anchor", "successor")] = 6.0

        assertThat(MusicBrainRanker.transitionScore(brain, "successor", listOf("anchor"))).isGreaterThan(0.0)
        assertThat(MusicBrainRanker.transitionScore(brain, "anchor", listOf("anchor"))).isEqualTo(0.0)
        assertThat(MusicBrainRanker.transitionScore(brain, "stranger", listOf("anchor"))).isEqualTo(0.0)
    }
}
