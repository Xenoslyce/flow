package io.github.aedev.flow.data.recommendation.music

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test
import java.time.ZoneOffset

class MusicRadioMemoryTest {
    @Test
    fun `a SoundCloud copy counts the plays of the YouTube song`() {
        val ledger = ledger("2026-03", "ytPowerTrip", "Power Trip (feat. Miguel)", "J. Cole", plays = 6)
        val copy = track("soundcloud_1", "Power Trip [Feat. Miguel]", "J Cole")

        val memory = MusicRadioMemory.read(MusicBrain(), ledger, listOf(copy), ZoneOffset.UTC).getValue("soundcloud_1")

        assertThat(memory.plays).isEqualTo(6)
        assertThat(memory.lastPlayedAt).isEqualTo(
            java.time.Instant
                .parse("2026-04-01T00:00:00Z")
                .toEpochMilli(),
        )
        assertThat(memory.knownArtist).isTrue()
    }

    @Test
    fun `the ring's newest play wins over the month`() {
        val brain = MusicBrain().apply { trackPlays["yt1"] = mutableListOf(10L, 20L, 30L) }

        val memory =
            MusicRadioMemory
                .read(
                    brain,
                    MusicStatsLedger(),
                    listOf(track("yt1", "Song", "Artist")),
                    ZoneOffset.UTC,
                ).getValue("yt1")

        assertThat(memory.plays).isEqualTo(3)
        assertThat(memory.lastPlayedAt).isEqualTo(30L)
    }

    @Test
    fun `an artist is known and liked by name, whatever its punctuation`() {
        val brain = MusicBrain().apply { artistAffinity["j. cole"] = MusicAffinity(plays = 3, liked = true, display = "J. Cole") }

        val memory = MusicRadioMemory.read(brain, MusicStatsLedger(), listOf(track("x", "New One", "J Cole")), ZoneOffset.UTC).getValue("x")

        assertThat(memory.plays).isEqualTo(0)
        assertThat(memory.knownArtist).isTrue()
        assertThat(memory.likedArtist).isTrue()
    }

    @Test
    fun `a stranger is neither known nor played`() {
        val memory =
            MusicRadioMemory
                .read(
                    MusicBrain(),
                    MusicStatsLedger(),
                    listOf(track("x", "Song", "Nobody")),
                    ZoneOffset.UTC,
                ).getValue("x")

        assertThat(memory).isEqualTo(RadioSongMemory())
    }

    private fun ledger(
        month: String,
        id: String,
        title: String,
        artist: String,
        plays: Int,
    ) = MusicStatsLedger().apply {
        months[month] =
            MonthListening().apply {
                trackPlays[id] = plays
                trackArtists[id] = artist
                trackSongs[id] = SongIdentity.titleKey(title, artist)
                artistPlays[artist.lowercase()] = plays
                artistNames[artist.lowercase()] = artist
            }
    }

    private fun track(
        id: String,
        title: String,
        artist: String,
    ) = MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = 0)
}
