package io.github.aedev.flow.data.recommendation.music

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

/** Milestone 2: the player's thumbs-down rests the song until it's taken back and gives its artist only one strike. */
class SongDislikeTest {
    private val now = 1_800_000_000_000L

    @Test
    fun `a thumbs-down rests the song for good, spares the artist, and a second tap lifts it`() {
        val brain = MusicBrain()
        val song =
            MusicTrack(videoId = "dislike-1", title = "Song", artist = "Artist", thumbnailUrl = "", duration = 200, channelId = "UCdis")
        val artist = song.primaryArtistKey()

        MusicIntentLearn.apply(brain, PlayerIntent.Disliked(song, on = true), song, now)
        val tenYears = now + 10L * 365 * 24 * 3_600_000L
        val rested = MusicBrainSkips.isRested(brain, "dislike-1", tenYears)
        val cooled = artist in brain.dislikedArtists
        MusicIntentLearn.apply(brain, PlayerIntent.Disliked(song, on = false), song, now + 1_000L)

        assertThat(rested).isTrue()
        assertThat(cooled).isFalse()
        assertThat(MusicBrainSkips.isRested(brain, "dislike-1", now + 2_000L)).isFalse()
    }
}
