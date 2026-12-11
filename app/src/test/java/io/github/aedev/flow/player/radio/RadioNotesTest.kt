package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.RadioSongMemory
import org.junit.Test

class RadioNotesTest {
    private val now = 1_000L * 24 * 60 * 60 * 1000
    private val day = 24L * 60 * 60 * 1000
    private val powerTrip = track("yt1", "Power Trip (feat. Miguel)", "J. Cole")

    @Test
    fun `a song by the seed's guest names the guest`() {
        val note = RadioNotes.note(pick(track("yt2", "Adorn", "Miguel")), powerTrip, RadioSongMemory(plays = 9, lastPlayedAt = now), now)

        assertThat(note).isEqualTo(RadioNote.SHARED_GUEST to "Miguel")
    }

    @Test
    fun `a song featuring the seed's artist names that artist`() {
        val note = RadioNotes.sharedGuest(track("yt3", "Song [Feat. J Cole]", "Someone"), powerTrip)

        assertThat(note).isEqualTo("J Cole")
    }

    @Test
    fun `the same artist's songs share no guest`() {
        assertThat(RadioNotes.sharedGuest(track("yt4", "Crooked Smile (feat. TLC)", "J Cole"), powerTrip)).isNull()
    }

    @Test
    fun `a known song that rested a month is back`() {
        val note = RadioNotes.note(pick(other()), powerTrip, RadioSongMemory(plays = 4, lastPlayedAt = now - 40 * day), now)

        assertThat(note).isEqualTo(RadioNote.BACK_AGAIN to "")
    }

    @Test
    fun `a song played often and lately is on repeat with its count`() {
        val note = RadioNotes.note(pick(other()), powerTrip, RadioSongMemory(plays = 12, lastPlayedAt = now - day), now)

        assertThat(note).isEqualTo(RadioNote.ON_REPEAT to "12")
    }

    @Test
    fun `an unplayed song says whether its artist is new, known or liked`() {
        fun noteFor(memory: RadioSongMemory) = RadioNotes.note(pick(other()), powerTrip, memory, now)?.first

        assertThat(noteFor(RadioSongMemory())).isEqualTo(RadioNote.NEW_ARTIST)
        assertThat(noteFor(RadioSongMemory(knownArtist = true))).isEqualTo(RadioNote.NEW_TO_YOU)
        assertThat(noteFor(RadioSongMemory(knownArtist = true, likedArtist = true))).isEqualTo(RadioNote.NEW_FROM_LIKED)
    }

    @Test
    fun `a song played a little has no note`() {
        assertThat(RadioNotes.note(pick(other()), powerTrip, RadioSongMemory(plays = 2, lastPlayedAt = now - day), now)).isNull()
    }

    @Test
    fun `the listener's own files are never called new`() {
        val file = RadioPick(other(), RadioWhy(RadioLane.FILES, RadioSignal.SAME_ARTIST, "J. Cole"))

        assertThat(RadioNotes.note(file, powerTrip, RadioSongMemory(), now)).isNull()
    }

    @Test
    fun `noted keeps the reason and adds the note`() {
        val picks = listOf(pick(other()))

        val noted = RadioNotes.noted(picks, powerTrip, mapOf("yt9" to RadioSongMemory()), now)

        assertThat(noted.single().why.signal).isEqualTo(RadioSignal.RELATED)
        assertThat(noted.single().why.note).isEqualTo(RadioNote.NEW_ARTIST)
    }

    @Test
    fun `a song Flow has no memory of keeps its reason alone`() {
        val noted = RadioNotes.noted(listOf(pick(other())), powerTrip, emptyMap(), now)

        assertThat(noted.single().why.note).isNull()
    }

    private fun other() = track("yt9", "Some Song", "Another Artist")

    private fun pick(track: MusicTrack) = RadioPick(track, RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED, "Power Trip"))

    private fun track(
        id: String,
        title: String,
        artist: String,
    ) = MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = 0)
}
