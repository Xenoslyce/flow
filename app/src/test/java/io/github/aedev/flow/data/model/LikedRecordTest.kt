package io.github.aedev.flow.data.model

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.LikedVideoInfo
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

class LikedRecordTest {
    @Test
    fun `YouTube Music's artist replaces a Topic channel standing in on a like`() {
        val like = liked(channel = "Yazida - Topic")

        assertThat(like.withDetailsOf(track(artist = "Yazida")).channelName).isEqualTo("Yazida")
        assertThat(like.withDetailsOf(track(artist = "")).channelName).isEqualTo("Yazida - Topic")
        assertThat(like.withDetailsOf(track(artist = "Yazida - Topic")).channelName).isEqualTo("Yazida - Topic")
    }

    @Test
    fun `a re-applied like never knows less than the stored one`() {
        val stored = liked(title = "talk it out", channel = "Yazida", duration = 141)
        val reapplied = liked(title = "", channel = "Yazida - Topic", duration = 0)

        val kept = reapplied.keepingDetailsOf(stored)

        assertThat(kept.title).isEqualTo("talk it out")
        assertThat(kept.channelName).isEqualTo("Yazida")
        assertThat(kept.durationSeconds).isEqualTo(141)
    }

    @Test
    fun `a re-applied like fills what the stored one lacked`() {
        val stored = liked(title = "", channel = "Yazida - Topic")
        val reapplied = liked(title = "talk it out", channel = "Yazida", duration = 141)

        val kept = reapplied.keepingDetailsOf(stored)

        assertThat(kept.title).isEqualTo("talk it out")
        assertThat(kept.channelName).isEqualTo("Yazida")
        assertThat(kept.durationSeconds).isEqualTo(141)
    }

    private fun liked(
        title: String = "",
        channel: String = "",
        duration: Int = 0,
    ) = LikedVideoInfo(
        videoId = "x98oRNQ8YAY",
        title = title,
        thumbnail = "",
        channelName = channel,
        likedAt = 1L,
        isMusic = true,
        durationSeconds = duration,
    )

    private fun track(artist: String) =
        MusicTrack(videoId = "x98oRNQ8YAY", title = "talk it out", artist = artist, thumbnailUrl = "", duration = 141)
}
