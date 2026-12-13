package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicArtist
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.MonthListening
import io.github.aedev.flow.data.recommendation.music.MusicAffinity
import io.github.aedev.flow.data.recommendation.music.MusicBrain
import io.github.aedev.flow.data.recommendation.music.MusicRadioMemory
import io.github.aedev.flow.data.recommendation.music.MusicStatsLedger
import io.github.aedev.flow.data.recommendation.music.RadioSongMemory
import org.junit.Test
import java.time.ZoneOffset

class RadioNotesHonestyTest {
    private val now = 1_700_000_000_000L
    private val seed = track("seed", "Seed Song", "Seed Artist")

    @Test
    fun `a like under an impersonator channel id is not the real artist's`() {
        val brain = MusicBrain().apply { artistAffinity["UC_fake"] = MusicAffinity(plays = 3, liked = true, display = "J. Cole") }
        val real = track("real1", "New One", "J. Cole", artists = listOf(MusicArtist("J. Cole", "UC_real")), channelId = "UC_real")

        val memory = memory(brain, MusicStatsLedger(), real)

        assertThat(memory.likedArtist).isTrue()
        assertThat(memory.likedArtistById).isFalse()
        assertThat(note(real, memory)?.first).isEqualTo(RadioNote.NEW_TO_YOU)
    }

    @Test
    fun `a name-only like does not make an id-backed artist liked`() {
        val brain = MusicBrain().apply { artistAffinity["j. cole"] = MusicAffinity(plays = 3, liked = true, display = "J. Cole") }
        val real = track("real1", "New One", "J. Cole", artists = listOf(MusicArtist("J. Cole", "UC_real")), channelId = "UC_real")

        val memory = memory(brain, MusicStatsLedger(), real)

        assertThat(memory.likedArtistById).isFalse()
        assertThat(note(real, memory)?.first).isEqualTo(RadioNote.NEW_TO_YOU)
    }

    @Test
    fun `a like under the artist's own channel id is claimed`() {
        val brain = MusicBrain().apply { artistAffinity["UC_real"] = MusicAffinity(plays = 3, liked = true, display = "J. Cole") }
        val real = track("real1", "New One", "J. Cole", artists = listOf(MusicArtist("J. Cole", "UC_real")))

        val memory = memory(brain, MusicStatsLedger(), real)

        assertThat(memory.likedArtistById).isTrue()
        assertThat(note(real, memory)?.first).isEqualTo(RadioNote.NEW_FROM_LIKED)
    }

    @Test
    fun `the channel id alone carries the like when credits carry none`() {
        val brain = MusicBrain().apply { artistAffinity["UC_real"] = MusicAffinity(plays = 3, liked = true, display = "J. Cole") }
        val real = track("real1", "New One", "J. Cole", channelId = "UC_real")

        val memory = memory(brain, MusicStatsLedger(), real)

        assertThat(memory.likedArtistById).isTrue()
        assertThat(note(real, memory)?.first).isEqualTo(RadioNote.NEW_FROM_LIKED)
    }

    @Test
    fun `an id-less song gets no liked note from a name-keyed like`() {
        val brain = MusicBrain().apply { artistAffinity["j. cole"] = MusicAffinity(plays = 3, liked = true, display = "J. Cole") }
        val song = track("x", "New One", "J Cole")

        val memory = memory(brain, MusicStatsLedger(), song)

        assertThat(memory.likedArtist).isTrue()
        assertThat(memory.likedArtistById).isFalse()
        assertThat(note(song, memory)?.first).isEqualTo(RadioNote.NEW_TO_YOU)
    }

    @Test
    fun `plays under an impersonator copy do not raise the real song's count`() {
        val brain = MusicBrain()
        val ledger = ledger("fake1", "Power Trip", "J. Cole", plays = 12)
        val real = track("real1", "Power Trip", "J. Cole", artists = listOf(MusicArtist("J. Cole", "UC_real")), channelId = "UC_real")

        val memory = memory(brain, ledger, real)

        assertThat(memory.plays).isEqualTo(12)
        assertThat(memory.playsById).isEqualTo(0)
        assertThat(note(real, memory)).isNull()
    }

    @Test
    fun `plays under the song's own id are counted`() {
        val brain = MusicBrain().apply { trackPlays["real1"] = MutableList(12) { now - 1_000L } }
        val song = track("real1", "Power Trip", "J. Cole")

        val memory = memory(brain, MusicStatsLedger(), song)

        assertThat(memory.playsById).isEqualTo(12)
        assertThat(note(song, memory)).isEqualTo(RadioNote.ON_REPEAT to "12")
    }

    private fun memory(
        brain: MusicBrain,
        ledger: MusicStatsLedger,
        song: MusicTrack,
    ): RadioSongMemory = MusicRadioMemory.read(brain, ledger, listOf(song), ZoneOffset.UTC).getValue(song.videoId)

    private fun note(
        song: MusicTrack,
        memory: RadioSongMemory,
    ) = RadioNotes.note(RadioPick(song, RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED, "Seed Song")), seed, memory, now)

    private fun ledger(
        id: String,
        title: String,
        artist: String,
        plays: Int,
    ) = MusicStatsLedger().apply {
        months["2026-03"] =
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
        artists: List<MusicArtist> = emptyList(),
        channelId: String = "",
    ) = MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = 0, channelId = channelId, artists = artists)
}
