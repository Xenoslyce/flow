package io.github.aedev.flow.data.recommendation.models

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Fork (Milestone 2): the match check scores a method by same-artist closest songs, against chance. */
class MatchCheckTest {
    private data class Song(
        val artist: Int,
        val x: Double,
    )

    private val songs = (0 until 40).map { Song(artist = it / 4, x = it / 4 + 0.01 * (it % 4)) }

    @Test
    fun aMethodThatGroupsArtistsScoresFullMarks() {
        val score = MatchCheck.score(songs, { a, b -> a.artist == b.artist }) { a, b -> -kotlin.math.abs(a.x - b.x) }!!
        assertThat(score.rate).isEqualTo(1.0)
        assertThat(score.chance).isWithin(1e-9).of(3.0 / 39)
        assertThat(score.songs).isEqualTo(40)
    }

    @Test
    fun tooFewSongsGiveNoScore() {
        assertThat(MatchCheck.score(songs.take(10), { a, b -> a.artist == b.artist }) { _, _ -> 0.0 }).isNull()
    }
}
