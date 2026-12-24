package io.github.aedev.flow.player

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

/** Fork (#66 R.2): a reupload titled "Artist - Song" is known as the song it copies. */
class MusicRadioServedKeysTest {
    private fun track(
        id: String,
        title: String,
        artist: String,
    ) = MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = 200)

    @Test
    fun `an Artist - Song reupload shares a key with the song`() {
        val song = track("yt1", "Midnight City", "M83")
        val reupload = track("sc1", "M83 - Midnight City", "somefan")

        assertThat(MusicRadioPlanner.keysOf(reupload)).contains(MusicRadioPlanner.keyOf(song))
    }

    @Test
    fun `a plain title has just its own key`() {
        val song = track("yt1", "Midnight City", "M83")

        assertThat(MusicRadioPlanner.keysOf(song)).containsExactly(MusicRadioPlanner.keyOf(song))
    }
}
