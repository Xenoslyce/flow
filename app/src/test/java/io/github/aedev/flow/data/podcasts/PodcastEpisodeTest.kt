package io.github.aedev.flow.data.podcasts

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

/** Fork: a SoundCloud or Bandcamp song keeps its page in sourceUrl, which once made it play and scrobble as a podcast. */
class PodcastEpisodeTest {
    private fun track(
        id: String,
        sourceUrl: String,
    ) = MusicTrack(videoId = id, title = "Song", artist = "Artist", thumbnailUrl = "", duration = 200, sourceUrl = sourceUrl)

    @Test
    fun `a feed episode plays its own audio file`() {
        assertThat(PodcastAudio.isFeedEpisode(track("episode_1", "https://feeds.example.com/ep1.mp3"))).isTrue()
    }

    @Test
    fun `a SoundCloud song is a song, not an episode, though its page is on the web`() {
        assertThat(PodcastAudio.isFeedEpisode(track("soundcloud_2250427187", "https://soundcloud.com/someone/a-song"))).isFalse()
    }

    @Test
    fun `a Bandcamp song is a song, not an episode`() {
        val song = track("bandcamp_2632533392_2364303167", "https://someband.bandcamp.com/track/a-song")

        assertThat(PodcastAudio.isFeedEpisode(song)).isFalse()
    }

    @Test
    fun `a YouTube song is never an episode`() {
        assertThat(PodcastAudio.isFeedEpisode(track("dQw4w9WgXcQ", "https://www.youtube.com/watch?v=dQw4w9WgXcQ"))).isFalse()
    }
}
