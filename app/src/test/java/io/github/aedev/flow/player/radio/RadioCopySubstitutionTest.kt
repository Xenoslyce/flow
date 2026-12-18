package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

class RadioCopySubstitutionTest {
    private fun song(
        id: String,
        title: String = "Power Trip",
        artist: String = "J. Cole",
        duration: Int = 240,
        isVideoSong: Boolean = false,
    ) = MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = duration, isVideoSong = isVideoSong)

    @Test
    fun `a search copy of unknown length never replaces the upload`() {
        val upload = song("soundcloud_1")
        assertThat(youTubeCopyReplaces(upload.copy(duration = 0), song("yt1"))).isFalse()
        assertThat(youTubeCopyReplaces(upload, song("yt1", duration = 0))).isFalse()
        assertThat(youTubeCopyReplaces(upload.copy(duration = 0), song("yt1", duration = 0))).isFalse()
    }

    @Test
    fun `a search copy close in length with both lengths known replaces the upload`() {
        val upload = song("soundcloud_1")
        assertThat(youTubeCopyReplaces(upload, song("yt1", duration = 250))).isTrue()
        assertThat(youTubeCopyReplaces(upload, song("yt1", duration = 420))).isFalse()
    }

    @Test
    fun `your own file of unknown length is still the shelf copy`() {
        val upload = song("soundcloud_1", title = "J. Cole - Power Trip", artist = "uploader")
        val file = song("local_7", duration = 0)
        assertThat(SongShelf(listOf(file)).find(upload)).isEqualTo(file)
    }

    @Test
    fun `the mix keeps the displaced copy whatever lane found it`() {
        val shares = RadioShares(youTubeMusic = 1, youTubeVideo = 10, files = 0, soundCloud = 0, bandcamp = 0)
        val video = song("vid1", isVideoSong = true)
        val music = song("mus1")
        val videoPick = RadioPick(video, RadioWhy(RadioLane.YOUTUBE_VIDEO, RadioSignal.UP_NEXT, "Seed"))
        val musicPick = RadioPick(music, RadioWhy(RadioLane.YOUTUBE_MUSIC, RadioSignal.RADIO, "Seed"))
        val mixed =
            RadioBlend.mix(
                mapOf(RadioLane.YOUTUBE_VIDEO to listOf(videoPick), RadioLane.YOUTUBE_MUSIC to listOf(musicPick)),
                shares,
                limit = 5,
            )

        val played = mixed.picks.single()
        assertThat(played.track).isEqualTo(music)
        assertThat(played.why.lane).isEqualTo(RadioLane.YOUTUBE_VIDEO)
        assertThat(played.why.playedFrom).isEqualTo(RadioLane.YOUTUBE_MUSIC)
        // The video upload the video lane found is kept to switch back to, nothing external about it.
        assertThat(played.why.original).isEqualTo(video)
        val back = RadioCopySwitch.switched(played.why, playing = music, remembered = null)
        assertThat(back.original).isEqualTo(music)
        assertThat(back.playedFrom).isEqualTo(RadioLane.YOUTUBE_VIDEO)
    }
}
