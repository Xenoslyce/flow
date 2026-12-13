package io.github.aedev.flow.ui.screens.music

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.station.StationSeed
import io.github.aedev.flow.data.recommendation.music.station.StationSeedKind
import org.junit.Test

/**
 * A one-tap radio from a device file or a web song cannot seed YouTube Music's radio, so it goes
 * to the station instead; a YouTube song keeps the plain radio it always had.
 */
class RadioRouteTest {
    private fun track(videoId: String) = MusicTrack(videoId = videoId, title = "Song", artist = "Artist", thumbnailUrl = "", duration = 180)

    @Test
    fun offYouTubeSeedsRouteToTheStation() {
        assertThat(radioRouteFor(track("local_42"))).isEqualTo(RadioRoute.STATION)
        assertThat(radioRouteFor(track("soundcloud_123"))).isEqualTo(RadioRoute.STATION)
        assertThat(radioRouteFor(track("bandcamp_7_99"))).isEqualTo(RadioRoute.STATION)
    }

    @Test
    fun youTubeSeedsKeepThePlainRadio() {
        assertThat(radioRouteFor(track("dQw4w9WgXcQ"))).isEqualTo(RadioRoute.PLAIN_YOUTUBE)
        assertThat(radioRouteFor(track(""))).isEqualTo(RadioRoute.PLAIN_YOUTUBE)
    }

    @Test
    fun theStationSeedCarriesTheOffYouTubeSongAsATrackSeed() {
        val seed = StationSeed.track(track("local_42"))

        assertThat(seed.kind).isEqualTo(StationSeedKind.TRACK)
        assertThat(seed.id).isEqualTo("local_42")
        assertThat(seed.name).isEqualTo("Song")
        assertThat(seed.artist).isEqualTo("Artist")
    }
}
