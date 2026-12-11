package io.github.aedev.flow.data.stats

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.recommendation.music.MusicStatsLedger
import io.github.aedev.flow.data.recommendation.music.MusicStatsLedgerOps
import io.github.aedev.flow.data.recommendation.music.toSerializable
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

/** One song played from YouTube, SoundCloud and a device file is one row in the recap. */
class RecapSameSongTest {
    private val ledger = MusicStatsLedger()
    private val now =
        LocalDate
            .of(2026, 12, 10)
            .atTime(20, 0)
            .toInstant(ZoneOffset.UTC)
            .toEpochMilli()

    private fun play(
        id: String,
        title: String,
        artist: String,
        times: Int = 1,
    ) = repeat(times) {
        MusicStatsLedgerOps.record(
            ledger,
            now,
            artistKey = artist.lowercase(),
            artistName = artist,
            trackId = id,
            trackTitle = title,
            genre = null,
            listenedMs = 200_000L,
            counted = true,
            newArtist = false,
            zone = ZoneOffset.UTC,
        )
    }

    @Test
    fun `plays from every source count on the song's YouTube row`() {
        play("dQw4w9WgXcQ", "Blinding Lights", "The Weeknd")
        play("soundcloud_42", "Blinding Lights", "The Weeknd", times = 3)
        play("local_7", "Blinding Lights (Official Audio)", "The Weeknd", times = 2)
        play("remix12345a", "Blinding Lights (Chromatics Remix)", "The Weeknd")

        val summary = RecapAggregates.summarize(RecapPeriod.Month(YearMonth.of(2026, 12)), VideoStatsSnapshot(), ledger.toSerializable())

        val tracks = summary.music.topTracks.associate { it.id to it.count }
        assertThat(tracks).containsExactly("dQw4w9WgXcQ", 6, "remix12345a", 1)
        assertThat(summary.music.plays).isEqualTo(7)
    }
}
