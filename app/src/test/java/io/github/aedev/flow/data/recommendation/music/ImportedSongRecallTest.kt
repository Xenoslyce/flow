package io.github.aedev.flow.data.recommendation.music

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.scrobble.history.HistoryKeys
import org.junit.Test

/** Milestone 2, A0: Last.fm plays with no YouTube id still steer radio, found again by artist and title. */
class ImportedSongRecallTest {
    private val now = 1_700_000_000_000L
    private val minute = 60_000L

    @Test
    fun `a song you always played next on Last fm leads radio from any source`() {
        val builder = ImportedSongIndex.Builder()
        repeat(3) { session ->
            val start = now - (3 - session) * 7_200_000L
            builder.add("Artist A", "Song 1", start)
            builder.add("Artist B", "Song 2", start + 4 * minute)
        }
        val index = builder.build()
        val nextUp = MusicTrack(videoId = "yt-song-2", title = "Song 2", artist = "Artist B - Topic", thumbnailUrl = "", duration = 200)

        val brain = MusicBrain()
        brain.artistAffinity["UCfav"] = MusicAffinity(plays = 20, score = 0.9, lastPlayed = now)
        brain.artistAffinity["UCartistb"] = MusicAffinity(plays = 2, score = 0.1, lastPlayed = now)
        brain.seenArtists.addAll(listOf("UCfav", "UCartistb"))
        brain.totalPlays = 22
        val inputs =
            listOf(
                MusicRankInput(trackId = "favourite", artistKey = "UCfav"),
                MusicRankInput(trackId = nextUp.videoId, artistKey = "UCartistb", songKey = nextUp.songKey()),
            )
        val recall = ImportedRecall(index, HistoryKeys.trackKey("Artist A", "Song 1"))

        val order = MusicBrainRanker.rank(brain, inputs, MusicBrainRanker.SURFACE_RADIO, now, emptyList(), recall)

        assertThat(inputs[order.first()].trackId).isEqualTo("yt-song-2")
        assertThat(index.activation(nextUp.songKey(), now)).isGreaterThan(0.0)
        assertThat(index.transition(nextUp.songKey(), recall.anchorKey)).isEqualTo(0.0)
    }
}
