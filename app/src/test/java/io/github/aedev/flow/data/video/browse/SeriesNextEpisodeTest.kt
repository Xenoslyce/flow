package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Milestone 2 B2: finish an episode and the next one starts, in season order, with specials kept to themselves. */
class SeriesNextEpisodeTest {
    private val episodes =
        listOf(
            OnlineEpisode(season = 2, episode = 1, title = "S2E1"),
            OnlineEpisode(season = 1, episode = 2, title = "S1E2"),
            OnlineEpisode(season = 0, episode = 1, title = "Special 1"),
            OnlineEpisode(season = 1, episode = 1, title = "S1E1"),
            OnlineEpisode(season = 0, episode = 2, title = "Special 2"),
        )

    @Test
    fun `the next episode follows by season and number, across a season's end`() {
        assertThat(nextEpisode(episodes, OnlineEpisodeRequest(1, 1))).isEqualTo(OnlineEpisodeRequest(1, 2))
        assertThat(nextEpisode(episodes, OnlineEpisodeRequest(1, 2))).isEqualTo(OnlineEpisodeRequest(2, 1))
        assertThat(nextEpisode(episodes, OnlineEpisodeRequest(2, 1))).isNull()
    }

    @Test
    fun `a special leads to the next special, never into the first season`() {
        assertThat(nextEpisode(episodes, OnlineEpisodeRequest(0, 1))).isEqualTo(OnlineEpisodeRequest(0, 2))
        assertThat(nextEpisode(episodes, OnlineEpisodeRequest(0, 2))).isNull()
    }

    @Test
    fun `only an official YouTube upload becomes a video the player queues`() {
        val watch =
            ResolvedEpisodePlayback(
                source = EpisodePlaybackSourceKind.OFFICIAL_FALLBACK,
                playbackKind = EpisodePlaybackKind.YOUTUBE_WATCH,
                playbackUrl = "https://www.youtube.com/watch?v=abc",
                videoId = "abc",
                title = "Dr. STONE Episode 2",
                attribution = "TMS",
                attributionId = "UC1",
                durationSeconds = 1440,
                evidence = "official channel",
            )
        assertThat(watch.watchVideo()?.id).isEqualTo("abc")
        assertThat(watch.copy(playbackKind = EpisodePlaybackKind.HLS_MASTER).watchVideo()).isNull()
    }
}
