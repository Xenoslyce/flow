package io.github.aedev.flow.data.recommendation.music

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

/** Milestone 2, A8: a replay is one more listen, a queue add leans its artist, and neither piles up in one session. */
class MusicIntentLearnTest {
    private val now = 1_800_000_000_000L

    private fun song(
        id: String,
        channel: String,
    ) = MusicTrack(videoId = id, title = "Song $id", artist = "Artist $channel", thumbnailUrl = "", duration = 200, channelId = channel)

    @Test
    fun `a replay counts once a session and queue adds lean their artist once`() {
        val brain = MusicBrain()
        val replayed = song("intent-replay", "UCintentA")
        MusicIntentLearn.apply(brain, PlayerIntent.Replayed(replayed), replayed, now)
        MusicIntentLearn.apply(brain, PlayerIntent.Replayed(replayed), replayed, now + 60_000L)

        val first = song("intent-q1", "UCintentB")
        val second = song("intent-q2", "UCintentB")
        MusicIntentLearn.apply(brain, PlayerIntent.Queued(first, after = "intent-replay"), first, now)
        val leaned = brain.artistAffinity.getValue(first.primaryArtistKey()).score
        MusicIntentLearn.apply(brain, PlayerIntent.Queued(second, after = "intent-replay"), second, now)

        assertThat(brain.trackPlays["intent-replay"]).hasSize(1)
        assertThat(leaned).isGreaterThan(0.0)
        assertThat(brain.artistAffinity.getValue(second.primaryArtistKey()).score).isEqualTo(leaned)
        assertThat(brain.trackCooc[musicPairKey("intent-replay", "intent-q2")]).isEqualTo(1.0)
    }
}
