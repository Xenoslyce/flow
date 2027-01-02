package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

/** Jan 2 radio log: a SoundCloud upload whose title carries an uploader's tag still starts from its YouTube Music song. */
class RadioSeedUploadTagTest {
    private fun track(
        id: String,
        title: String,
        artist: String,
        duration: Int = 150,
    ) = MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = duration)

    private val upload = track("sc:1", "magic in my cup 89gbs", "r37ch, ixybxy.999, dirtyymoncler, #draco", duration = 152)

    @Test
    fun `an uploader's tag after the title still finds the song`() {
        val hits = listOf(track("a", "Pour Up", "r37ch"), track("b", "Magic In My Cup", "r37ch"))
        assertThat(credibleSeedCopy(hits, upload, upload.title, upload.artist)?.videoId).isEqualTo("b")
    }

    @Test
    fun `a one-word song or a fan edit is not the tagged upload's song`() {
        val cup = track("sc:2", "cup of tea", "r37ch")
        assertThat(credibleSeedCopy(listOf(track("a", "Cup", "r37ch")), cup, cup.title, cup.artist)).isNull()
        val intro = track("sc:3", "magic in my cup extended intro", "r37ch")
        assertThat(credibleSeedCopy(listOf(track("b", "Magic In My Cup", "r37ch")), intro, intro.title, intro.artist)).isNull()
    }

    @Test
    fun `SoundCloud's name for an account with none is no artist`() {
        assertThat(RadioPlaceholders.isPlaceholder("user 906753258")).isTrue()
        assertThat(RadioPlaceholders.isPlaceholder("user-906753258")).isTrue()
        assertThat(RadioPlaceholders.isPlaceholder("Usher")).isFalse()
    }
}
