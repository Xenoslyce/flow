package io.github.aedev.flow.data.recommendation.music

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Milestone 2, A2: on radio, the song you usually play after the last one beats a merely familiar artist. */
class RadioTransitionRankTest {
    private val now = 1_700_000_000_000L

    @Test
    fun `the usual next song leads radio over a favourite artist's song`() {
        val brain = MusicBrain()
        brain.artistAffinity["UCfav"] = MusicAffinity(plays = 20, score = 0.9, lastPlayed = now)
        brain.artistAffinity["UCknown"] = MusicAffinity(plays = 2, score = 0.1, lastPlayed = now)
        brain.seenArtists.addAll(listOf("UCfav", "UCknown"))
        brain.totalPlays = 22
        brain.trackTransitions[musicTransitionKey("anchor", "usual-next")] = 3.0
        val inputs =
            listOf(
                MusicRankInput(trackId = "favourite", artistKey = "UCfav"),
                MusicRankInput(trackId = "usual-next", artistKey = "UCknown"),
            )

        val order = MusicBrainRanker.rank(brain, inputs, MusicBrainRanker.SURFACE_RADIO, now, listOf("anchor"))

        assertThat(inputs[order.first()].trackId).isEqualTo("usual-next")
    }
}
