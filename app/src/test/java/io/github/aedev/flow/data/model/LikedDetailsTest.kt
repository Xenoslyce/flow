package io.github.aedev.flow.data.model

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.LikedVideoInfo
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.withoutIdTitle
import org.junit.Test

class LikedDetailsTest {
    @Test
    fun `a like holding its video id as the title shows no title`() {
        val track = liked(videoId = "Uf8Um9shtVI", title = "Uf8Um9shtVI").toMusicTrack()

        assertThat(track.title).isEmpty()
    }

    @Test
    fun `details fill an empty like`() {
        val filled = liked().withDetailsOf(video())

        assertThat(filled.title).isEqualTo("Song")
        assertThat(filled.channelName).isEqualTo("Artist")
        assertThat(filled.thumbnail).isEqualTo("thumb")
        assertThat(filled.durationSeconds).isEqualTo(200)
        assertThat(filled.channelId).isEqualTo("UC123")
    }

    @Test
    fun `details never replace what a like already knows`() {
        val known = liked(title = "Known", channel = "Known artist", thumbnail = "known.jpg", duration = 90, channelId = "UCKNOWN")

        val filled = known.withDetailsOf(video())

        assertThat(filled.title).isEqualTo("Known")
        assertThat(filled.channelName).isEqualTo("Known artist")
        assertThat(filled.thumbnail).isEqualTo("known.jpg")
        assertThat(filled.durationSeconds).isEqualTo(90)
        assertThat(filled.channelId).isEqualTo("UCKNOWN")
    }

    @Test
    fun `a restored track titled by its id loses that title`() {
        val track = MusicTrack(videoId = "Uf8Um9shtVI", title = "Uf8Um9shtVI", artist = "", thumbnailUrl = "", duration = 0)

        assertThat(track.withoutIdTitle().title).isEmpty()
    }

    @Test
    fun `a real title survives a restore`() {
        val track = MusicTrack(videoId = "Uf8Um9shtVI", title = "Real song", artist = "", thumbnailUrl = "", duration = 0)

        assertThat(track.withoutIdTitle().title).isEqualTo("Real song")
    }

    private fun liked(
        videoId: String = "Uf8Um9shtVI",
        title: String = "",
        channel: String = "",
        thumbnail: String = "",
        duration: Int = 0,
        channelId: String? = null,
    ) = LikedVideoInfo(
        videoId = videoId,
        title = title,
        thumbnail = thumbnail,
        channelName = channel,
        likedAt = 1L,
        isMusic = true,
        channelId = channelId,
        durationSeconds = duration,
    )

    private fun video() =
        Video(
            id = "Uf8Um9shtVI",
            title = "Song",
            channelName = "Artist",
            channelId = "UC123",
            thumbnailUrl = "thumb",
            duration = 200,
            viewCount = 0,
            uploadDate = "",
        )
}
