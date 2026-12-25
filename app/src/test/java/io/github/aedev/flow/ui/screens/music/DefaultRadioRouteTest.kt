package io.github.aedev.flow.ui.screens.music

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

/** Milestone 2, A1: Start radio is Flow's own station for every song; only a YouTube song has a mix to fall back to. */
class DefaultRadioRouteTest {
    private fun track(id: String) = MusicTrack(videoId = id, title = "Song", artist = "Artist", thumbnailUrl = "", duration = 0)

    @Test
    fun `every song with an id starts Flow's station, a YouTube song keeps its mix as the fallback`() {
        assertThat(defaultRadioRouteFor(track("dQw4w9WgXcQ"))).isEqualTo(RadioRoute.STATION)
        assertThat(defaultRadioRouteFor(track("local_42"))).isEqualTo(RadioRoute.STATION)
        assertThat(defaultRadioRouteFor(track(""))).isEqualTo(RadioRoute.PLAIN_YOUTUBE)
        assertThat(hasYouTubeMix(track("dQw4w9WgXcQ"))).isTrue()
        assertThat(hasYouTubeMix(track("local_42"))).isFalse()
    }
}
