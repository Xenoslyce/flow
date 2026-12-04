package io.github.aedev.flow.data.scrobble.override

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicArtist
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

class VideoAsSongTest {
    private fun read(
        channel: String,
        title: String,
    ) = VideoAsSong.artistAndTitle(channel, title)

    @Test
    fun `artist and song come from the title, without the upload's description`() {
        assertThat(read("Rick Astley", "Rick Astley - Never Gonna Give You Up (Official Music Video)"))
            .isEqualTo("Rick Astley" to "Never Gonna Give You Up")
        assertThat(read("RickAstleyVEVO", "Rick Astley - Never Gonna Give You Up [Official Video] [4K]"))
            .isEqualTo("Rick Astley" to "Never Gonna Give You Up")
        assertThat(read("Label", "Artist – Song (Lyrics)")).isEqualTo("Artist" to "Song")
        assertThat(read("Label", "Artist — Song | Official Audio")).isEqualTo("Artist" to "Song")
        assertThat(read("Label", "Artist -- Song (Official Visualizer)")).isEqualTo("Artist" to "Song")
    }

    @Test
    fun `a title without a separator keeps the channel as its artist`() {
        assertThat(read("Daft Punk - Topic", "One More Time")).isEqualTo("Daft Punk" to "One More Time")
        assertThat(read("Band", "Song [Official Audio]")).isEqualTo("Band" to "Song")
        assertThat(read("Band", "Song (HD)")).isEqualTo("Band" to "Song")
    }

    @Test
    fun `parts that belong to the song stay`() {
        assertThat(read("Label", "The Beatles - Here Comes The Sun (Remastered 2009)"))
            .isEqualTo("The Beatles" to "Here Comes The Sun (Remastered 2009)")
        assertThat(read("Label", "Artist - Song (feat. Other) [Official Video]")).isEqualTo("Artist" to "Song (feat. Other)")
        assertThat(read("India.Arie", "India.Arie - Video")).isEqualTo("India.Arie" to "Video")
        assertThat(read("Lana Del Rey", "Lana Del Rey - Video Games")).isEqualTo("Lana Del Rey" to "Video Games")
        assertThat(read("Band", "Hyphen-ated Song")).isEqualTo("Band" to "Hyphen-ated Song")
    }

    @Test
    fun `quoted song titles split from the artist`() {
        assertThat(read("Ayase / YOASOBI", "YOASOBI「アイドル」 Official Music Video")).isEqualTo("YOASOBI" to "アイドル")
        assertThat(read("Label", "Artist \"Song\" (Official Video)")).isEqualTo("Artist" to "Song")
    }

    @Test
    fun `a title that is only a description falls back to the raw title`() {
        assertThat(read("Band", "(Official Video)")).isEqualTo("Band" to "(Official Video)")
    }

    @Test
    fun `song credits one artist so the scrobble uses it`() {
        val track =
            MusicTrack(
                videoId = "v",
                title = "Artist - Song (Official Video)",
                artist = "Some Channel",
                thumbnailUrl = "",
                duration = 200,
                channelId = "UC1",
                artists = listOf(MusicArtist("Some Channel")),
            )
        val song = VideoAsSong.song(track)
        assertThat(song.artist).isEqualTo("Artist")
        assertThat(song.title).isEqualTo("Song")
        assertThat(song.artists).isEmpty()
        assertThat(song.videoId).isEqualTo("v")
        assertThat(song.channelId).isEqualTo("UC1")
    }

    @Test
    fun `a quoted song after the separator loses its quotes`() {
        assertThat(read("Freddie Gibbs", "Freddie Gibbs & The Alchemist - \"Ensalada (feat. Anderson .Paak)\""))
            .isEqualTo("Freddie Gibbs & The Alchemist" to "Ensalada (feat. Anderson .Paak)")
        assertThat(read("Yeat", "\"Get Busy\" [Official Music Video]")).isEqualTo("Yeat" to "Get Busy")
    }
}
