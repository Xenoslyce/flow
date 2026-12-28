package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.player.MusicRadioPlanner
import org.junit.Test

/** Fork (Dec 27): one radio plays one version of a song, and a source is judged against YouTube Music's own radio. */
class RadioOneVersionTest {
    private fun track(
        id: String,
        title: String,
        artist: String = "blackbear",
    ) = MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = 200)

    private fun pick(track: MusicTrack) = RadioPick(track, RadioWhy(RadioLane.YOUTUBE_MUSIC, RadioSignal.RADIO))

    @Test
    fun `a sped up version shares a radio key with the song`() {
        val song = track("a", "fashion week")
        val sped = track("b", "fashion week (sped up)")

        assertThat(MusicRadioPlanner.keysOf(sped)).contains(MusicRadioPlanner.keyOf(song))
    }

    @Test
    fun `one batch keeps the first version of a song only`() {
        val shares = RadioShares(youTubeMusic = 1, youTubeVideo = 0, files = 0, soundCloud = 0, bandcamp = 0, listening = 0)
        val page =
            listOf(
                track("a", "fashion week"),
                track("b", "fashion week (slowed)"),
                track("c", "do re mi"),
                track("d", "fashion week (sped up)"),
            ).map(::pick)

        val mixed = RadioBlend.mix(mapOf(RadioLane.YOUTUBE_MUSIC to page), shares, limit = 4)

        assertThat(mixed.picks.map { it.track.videoId }).containsExactly("a", "c").inOrder()
    }

    @Test
    fun `a source loses only when skipped clearly more than YouTube Music, with enough songs on both sides`() {
        val youTube = RadioScore(RadioSource.YOUTUBE_MUSIC, played = 30.0, skipped = 10.0)
        val board = { other: RadioScore -> mapOf(youTube.source to youTube, other.source to other) }

        assertThat(RadioScoreboard.loses(board(RadioScore(RadioSource.LISTENING, 12.0, 12.0)), RadioSource.LISTENING)).isTrue()
        assertThat(RadioScoreboard.loses(board(RadioScore(RadioSource.LISTENING, 16.0, 8.0)), RadioSource.LISTENING)).isFalse()
        assertThat(RadioScoreboard.loses(board(RadioScore(RadioSource.LISTENING, 5.0, 10.0)), RadioSource.LISTENING)).isFalse()
    }
}
