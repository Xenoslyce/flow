package io.github.aedev.flow.utils

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class StreamingLinkTest {
    @Test
    fun `a Spotify track shared with text loses its share id`() {
        val text = "Listen to See You Again on Spotify https://open.spotify.com/track/2JzZzZUQj3Qff7wapcbKjc?si=abc123"

        assertThat(parseStreamingLink(text)).isEqualTo(StreamingLink("https://open.spotify.com/track/2JzZzZUQj3Qff7wapcbKjc"))
    }

    @Test
    fun `a Spotify album under a language segment`() {
        assertThat(parseStreamingLink("https://open.spotify.com/intl-de/album/4yP0hdKOZPNshxUOjY0cZj"))
            .isEqualTo(StreamingLink("https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj"))
    }

    @Test
    fun `Spotify playlists and artists are not songs`() {
        assertThat(parseStreamingLink("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M")).isNull()
        assertThat(parseStreamingLink("https://open.spotify.com/artist/0TnOYISbd1XYRBk9myaseg")).isNull()
    }

    @Test
    fun `an Apple Music album link keeps the song it points at`() {
        val link = "https://music.apple.com/us/album/see-you-again-feat-charlie-puth/1440833098?i=1440833375&ls=1"

        assertThat(parseStreamingLink(link))
            .isEqualTo(StreamingLink("https://music.apple.com/us/album/see-you-again-feat-charlie-puth/1440833098?i=1440833375"))
    }

    @Test
    fun `an Apple Music song link`() {
        assertThat(parseStreamingLink("https://music.apple.com/gb/song/hello/1544494392"))
            .isEqualTo(StreamingLink("https://music.apple.com/gb/song/hello/1544494392"))
    }

    @Test
    fun `a Deezer track under a language segment`() {
        assertThat(parseStreamingLink("https://www.deezer.com/en/track/3135556?utm_source=share"))
            .isEqualTo(StreamingLink("https://www.deezer.com/track/3135556"))
    }

    @Test
    fun `short links are followed first`() {
        assertThat(
            parseStreamingLink("https://link.deezer.com/s/30ABCdef"),
        ).isEqualTo(StreamingLink("https://link.deezer.com/s/30ABCdef", isShort = true))
        assertThat(
            parseStreamingLink("https://spotify.link/AbCdEf"),
        ).isEqualTo(StreamingLink("https://spotify.link/AbCdEf", isShort = true))
    }

    @Test
    fun `other sites and bare text are not streaming links`() {
        assertThat(parseStreamingLink("https://www.youtube.com/watch?v=RgKAFK5djSk")).isNull()
        assertThat(parseStreamingLink("see you again")).isNull()
    }
}
