package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.MonthListening
import io.github.aedev.flow.data.recommendation.music.MusicBrain
import io.github.aedev.flow.data.recommendation.music.MusicRadioMemory
import io.github.aedev.flow.data.recommendation.music.MusicStatsLedger
import io.github.aedev.flow.data.recommendation.music.RadioSongMemory
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

/** Strong-equivalent copies join the exact id in the counts a radio note may quote (ULTRA-036-F2a). */
class RadioStrongCopiesTest {
    private val now = 1_700_000_000_000L
    private val seed = track("seed", "Seed Song", "Seed Artist", duration = DURATION)
    private val real = track("real1", "Power Trip", "J. Cole", duration = DURATION)

    @Test
    fun `strong copy ledger plays count toward the real song and raise on repeat`() {
        val copy = track("copy1", "Power Trip", "J. Cole", duration = DURATION + 3)

        val memory = memory(MusicBrain(), ledger("copy1", plays = 12), listOf(real, copy))

        assertThat(memory.plays).isEqualTo(12)
        assertThat(memory.playsById).isEqualTo(12)
        assertThat(memory.lastPlayedAtById).isEqualTo(Instant.parse("2026-04-01T00:00:00Z").toEpochMilli())
        assertThat(note(real, memory)).isEqualTo(RadioNote.ON_REPEAT to "12")
    }

    @Test
    fun `strong copy brain plays count toward the real song`() {
        val copy = track("copy1", "Power Trip", "J. Cole", duration = DURATION - 3)
        val brain = MusicBrain().apply { trackPlays["copy1"] = MutableList(12) { now - 1_000L } }

        val memory = memory(brain, ledger("copy1", plays = 2, month = "2023-10"), listOf(real, copy))

        assertThat(memory.playsById).isEqualTo(12)
        assertThat(memory.lastPlayedAtById).isEqualTo(now - 1_000L)
        assertThat(note(real, memory)).isEqualTo(RadioNote.ON_REPEAT to "12")
    }

    @Test
    fun `a copy of unknown length does not count toward the real song`() {
        val copy = track("copy1", "Power Trip", "J. Cole", duration = 0)

        val memory = memory(MusicBrain(), ledger("copy1", plays = 12), listOf(real, copy))

        assertThat(memory.plays).isEqualTo(12)
        assertThat(memory.playsById).isEqualTo(0)
        assertThat(note(real, memory)).isNull()
    }

    @Test
    fun `a copy against a song of unknown length does not count`() {
        val unknown = track("real1", "Power Trip", "J. Cole", duration = 0)
        val copy = track("copy1", "Power Trip", "J. Cole", duration = DURATION + 3)

        val memory = memory(MusicBrain(), ledger("copy1", plays = 12), listOf(unknown, copy))

        assertThat(memory.playsById).isEqualTo(0)
        assertThat(note(unknown, memory)).isNull()
    }

    @Test
    fun `a stored copy with no length in the ledger or the brain does not count`() {
        // Ledger and brain plays carry no duration, so a copy outside the batch stays Medium.
        val memory = memory(MusicBrain(), ledger("copy1", plays = 12), listOf(real))

        assertThat(memory.plays).isEqualTo(12)
        assertThat(memory.playsById).isEqualTo(0)
        assertThat(note(real, memory)).isNull()
    }

    @Test
    fun `a copy whose length is far apart does not count toward the real song`() {
        val copy = track("copy1", "Power Trip", "J. Cole", duration = IMPOSTOR_DURATION)

        val memory = memory(MusicBrain(), ledger("copy1", plays = 12), listOf(real, copy))

        assertThat(memory.plays).isEqualTo(12)
        assertThat(memory.playsById).isEqualTo(0)
        assertThat(note(real, memory)).isNull()
    }

    private fun memory(
        brain: MusicBrain,
        ledger: MusicStatsLedger,
        tracks: List<MusicTrack>,
    ): RadioSongMemory = MusicRadioMemory.read(brain, ledger, tracks, ZoneOffset.UTC).getValue("real1")

    private fun note(
        song: MusicTrack,
        memory: RadioSongMemory,
    ) = RadioNotes.note(RadioPick(song, RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED, "Seed Song")), seed, memory, now)

    private fun ledger(
        id: String,
        plays: Int,
        month: String = "2026-03",
    ) = MusicStatsLedger().apply {
        months[month] =
            MonthListening().apply {
                trackPlays[id] = plays
                trackTitles[id] = "Power Trip"
                trackArtists[id] = "J. Cole"
                trackSongs[id] = SongIdentity.titleKey("Power Trip", "J. Cole")
                artistPlays["j. cole"] = plays
                artistNames["j. cole"] = "J. Cole"
            }
    }

    private fun track(
        id: String,
        title: String,
        artist: String,
        duration: Int,
    ) = MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = duration)

    private companion object {
        const val DURATION = 221 // 3:41
        const val IMPOSTOR_DURATION = 312 // 5:12
    }
}
