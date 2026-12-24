package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test
import kotlin.random.Random

/** Fork: untagged files never echo "unknown", and a word from the album is said as the album's. */
class WildRadioPlaceholderTest {
    private fun song(
        id: String,
        title: String,
        album: String = "",
    ) = WildSong(MusicTrack(videoId = id, title = title, artist = "Artist $id", thumbnailUrl = "", duration = 0, album = album), null)

    @Test
    fun `two untagged files share no word`() {
        val seed = song("seed", title = "Unknown title", album = "Unknown album")
        val other = song("other", title = "Track one", album = "Unknown album")

        val picks = WildRadio.picks(seed, listOf(other), WildLinks(), limit = 5, random = Random(1))

        assertThat(picks.filter { it.why.signal == RadioSignal.TITLE_ECHO }).isEmpty()
    }

    @Test
    fun `an echo from the album is marked as one`() {
        val seed = song("seed", title = "Ghost Town")
        val other = song("other", title = "Reborn", album = "Ghost Stories")

        val echo = WildRadio.picks(seed, listOf(other), WildLinks(), limit = 5, random = Random(1)).single()

        assertThat(echo.why.signal).isEqualTo(RadioSignal.TITLE_ECHO)
        assertThat(echo.why.about).isEqualTo("ghost")
        assertThat(echo.why.echoInAlbum).isTrue()
    }

    @Test
    fun `placeholder names are recognised whatever their case`() {
        assertThat(RadioPlaceholders.isPlaceholder("Unknown artist")).isTrue()
        assertThat(RadioPlaceholders.isPlaceholder("<unknown>")).isTrue()
        assertThat(RadioPlaceholders.isPlaceholder("  ")).isTrue()
        assertThat(RadioPlaceholders.isPlaceholder("Unknown Mortal Orchestra")).isFalse()
    }
}
