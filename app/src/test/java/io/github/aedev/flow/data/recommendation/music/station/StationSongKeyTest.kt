package io.github.aedev.flow.data.recommendation.music.station

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.entity.MusicStationFeedbackEntity
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

class StationSongKeyTest {
    private fun candidate(track: MusicTrack) =
        StationCandidate(track, track.stationSongKey(), 1, setOf(StationSource.RELATED_GRAPH), 0, emptySet())

    @Test
    fun recordingsOfOneSongKeyApart() {
        val plain = song("p1", "Artist", title = "Song")
        val live = song("l1", "Artist", title = "Song (Live)")
        val remix = song("r1", "Artist", title = "Song (Zed Remix)")

        assertThat(plain.stationSongKey()).isEqualTo("song|artist")
        assertThat(live.stationSongKey()).isNotEqualTo(plain.stationSongKey())
        assertThat(remix.stationSongKey()).isNotEqualTo(plain.stationSongKey())
        assertThat(remix.stationSongKey()).isNotEqualTo(live.stationSongKey())
    }

    @Test
    fun uploadLabelsDoNotSplitTheKey() {
        val plain = song("p1", "Artist", title = "Song")
        val video = song("v1", "Artist", title = "Song (Official Video)")
        val remaster = song("m1", "Artist", title = "Song (Remastered 2011)")

        assertThat(video.stationSongKey()).isEqualTo(plain.stationSongKey())
        assertThat(remaster.stationSongKey()).isEqualTo(plain.stationSongKey())
    }

    @Test
    fun aPlainSongKeepsItsLegacyKey() {
        val plain = song("p1", "Artist", title = "Song")
        val live = song("l1", "Artist", title = "Song (Live)")

        assertThat(plain.stationSongKey()).isEqualTo(plain.legacyStationSongKey())
        assertThat(plain.stationSongKeys()).hasSize(1)
        assertThat(live.legacyStationSongKey()).isEqualTo(plain.stationSongKey())
        assertThat(live.stationSongKeys()).hasSize(2)
    }

    @Test
    fun namesakesWithTheSameNameShareAKey() {
        // The key is a name, so another channel's track under the same name still collides.
        val one = song("n1", "Artist", title = "Song", channelId = "UC1")
        val two = song("n2", "Artist", title = "Song", channelId = "UC2")

        assertThat(two.stationSongKey()).isEqualTo(one.stationSongKey())
    }

    @Test
    fun aBanStoredUnderTheLegacyKeyStillExcludesTheLiveCandidate() {
        val live = song("l1", "Artist", title = "Song (Live)")
        val banned = setOf(live.legacyStationSongKey())
        val candidate = candidate(live)

        assertThat(banned).doesNotContain(candidate.key)
        val signals = StationSignals(bannedSongs = bannedStationSongs(listOf(candidate), banned))

        assertThat(StationScoring.excluded(candidate, signals, brainKept = null)).isTrue()
    }

    @Test
    fun legacyFeedbackReadsOntoTheCurrentKeyAndRowsMerge() {
        val live = song("l1", "Artist", title = "Song (Live)")
        val legacy =
            MusicStationFeedbackEntity(
                songKey = live.legacyStationSongKey(),
                videoId = "old-upload",
                skips = 2,
                likes = 1,
                updatedAt = 0,
            )
        val current =
            MusicStationFeedbackEntity(
                songKey = live.stationSongKey(),
                videoId = "l1",
                skips = 1,
                updatedAt = 0,
            )
        val rows = mapOf(legacy.songKey to legacy, current.songKey to current)

        val (skips, likes) = stationFeedback(listOf(candidate(live)), rows)

        assertThat(skips).containsExactly(live.stationSongKey(), 3)
        assertThat(likes).containsExactly(live.stationSongKey())
    }
}
