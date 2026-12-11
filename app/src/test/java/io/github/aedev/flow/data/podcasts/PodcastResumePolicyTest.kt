package io.github.aedev.flow.data.podcasts

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PodcastResumePolicyTest {
    private val hour = 60 * 60 * 1000L

    @Test
    fun `a place partway in is kept with its duration and time`() {
        val kept = PodcastResumePolicy.capture("ep1", durationMs = hour, positionMs = 20 * 60_000L, nowMillis = 7L)

        assertThat(kept).isEqualTo(PlaybackPosition("ep1", 20 * 60_000L, hour, 7L))
    }

    @Test
    fun `the end of an episode keeps no place, so it starts over`() {
        assertThat(PodcastResumePolicy.capture("ep1", durationMs = hour, positionMs = hour - 1_000L, nowMillis = 0L)).isNull()
        assertThat(PodcastResumePolicy.capture("ep1", durationMs = hour, positionMs = hour + 5_000L, nowMillis = 0L)).isNull()
    }

    @Test
    fun `nothing played keeps no place`() {
        assertThat(PodcastResumePolicy.capture("ep1", durationMs = hour, positionMs = 0L, nowMillis = 0L)).isNull()
    }

    @Test
    fun `an episode with no known length still keeps its place`() {
        val kept = PodcastResumePolicy.capture("ep1", durationMs = 0L, positionMs = 90_000L, nowMillis = 0L)

        assertThat(kept?.positionMs).isEqualTo(90_000L)
    }

    @Test
    fun `a kept place is where the episode starts, a fresh one starts at the top`() {
        val episode = PodcastEpisode(id = "ep1", title = "One", audioUrl = "https://example.com/1.mp3", durationMs = hour)

        assertThat(PodcastResumePolicy.startPosition(PlaybackPosition("ep1", 20 * 60_000L, hour), episode)).isEqualTo(20 * 60_000L)
        assertThat(PodcastResumePolicy.startPosition(PlaybackPosition("ep1", 0L, hour), episode)).isEqualTo(0L)
        assertThat(PodcastResumePolicy.startPosition(null, episode)).isEqualTo(0L)
    }
}
