package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.toMusicTrack
import org.junit.Test
import kotlin.random.Random

class FileRadioTest {
    private var nextId = 1L

    private fun file(
        title: String,
        artist: String,
        album: String = "",
        genre: String = "",
    ) = LocalMediaItem(
        id = nextId++,
        isVideo = false,
        contentUri = "",
        title = title,
        durationMs = 200_000,
        sizeBytes = 1,
        dateAddedMs = 0,
        artist = artist,
        album = album,
        genre = genre,
    )

    private val seed = file("Seed", "Artist X", album = "Album A", genre = "Rock")
    private val albumTracks = (1..3).map { file("Album song $it", "Artist X", album = "Album A", genre = "Rock") }
    private val artistTracks = (1..3).map { file("Other song $it", "Artist X", album = "Album B") }
    private val rockTracks = (1..3).map { file("Rock song $it", "Band $it", album = "Elsewhere", genre = "Rock; Alternative") }
    private val jazz = (1..2).map { file("Jazz song $it", "Trio $it", genre = "Jazz") }
    private val library = listOf(seed) + albumTracks + artistTracks + rockTracks + jazz

    private fun around(limit: Int = 50) = FileRadio.around(seed.toMusicTrack(), library, limit, Random(7))

    @Test
    fun `radio from a file stays with its album, its artist and its genres`() {
        val picks = around()

        assertThat(picks.map { it.track.title }).containsExactlyElementsIn((albumTracks + artistTracks + rockTracks).map { it.title })
        assertThat(picks.all { it.why.lane == RadioLane.FILES }).isTrue()
    }

    @Test
    fun `each pick says which tie picked it`() {
        val why = around().associate { it.track.title to it.why }

        assertThat(why.getValue("Album song 1").signal).isEqualTo(RadioSignal.SAME_ALBUM)
        assertThat(why.getValue("Album song 1").about).isEqualTo("Album A")
        assertThat(why.getValue("Other song 1").signal).isEqualTo(RadioSignal.SAME_ARTIST)
        assertThat(why.getValue("Other song 1").about).isEqualTo("Artist X")
        assertThat(why.getValue("Rock song 1").signal).isEqualTo(RadioSignal.SAME_GENRE)
        assertThat(why.getValue("Rock song 1").about).isEqualTo("Rock")
    }

    @Test
    fun `the album leads but takes turns, and genre songs come one to two`() {
        val signals = around().map { it.why.signal }

        assertThat(signals.first()).isEqualTo(RadioSignal.SAME_ALBUM)
        assertThat(signals.take(3)).containsExactly(RadioSignal.SAME_ALBUM, RadioSignal.SAME_ARTIST, RadioSignal.SAME_GENRE).inOrder()
        // Never two genre songs together while the artist's songs last.
        val lastNear = signals.indexOfLast { it != RadioSignal.SAME_GENRE }
        assertThat(
            signals.take(lastNear).zipWithNext().none { (a, b) ->
                a == RadioSignal.SAME_GENRE && b == RadioSignal.SAME_GENRE
            },
        ).isTrue()
    }

    @Test
    fun `a song from elsewhere borrows the genres of its artist's files`() {
        val streamed = seed.toMusicTrack().copy(videoId = "yt", album = "")
        val picks = FileRadio.around(streamed, library, 50, Random(7))

        assertThat(picks.map { it.track.title }).containsAtLeast("Seed", "Rock song 1")
        assertThat(picks.none { it.track.title.startsWith("Jazz") }).isTrue()
    }

    @Test
    fun `no files, no picks`() {
        assertThat(FileRadio.around(seed.toMusicTrack(), emptyList(), 10)).isEmpty()
        assertThat(around(limit = 4)).hasSize(4)
    }
}
