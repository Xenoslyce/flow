package io.github.aedev.flow.data.localmedia.covers

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PickedCoverKeysTest {
    @Test
    fun `an album's key ignores case, accents and MediaStore's placeholder`() {
        assertThat(PickedCoverKeys.album("Music/Café/", "Résolution ")).isEqualTo(PickedCoverKeys.album("Music/Café/", "resolution"))
        assertThat(PickedCoverKeys.album("Music/Loose/", "<unknown>")).isEqualTo(PickedCoverKeys.album("Music/Loose/", ""))
    }

    @Test
    fun `the same album in another folder is another album`() {
        assertThat(PickedCoverKeys.album("Music/A/", "Greatest Hits")).isNotEqualTo(PickedCoverKeys.album("Music/B/", "Greatest Hits"))
    }

    @Test
    fun `song and album picks are told apart and keep no tag in the name`() {
        val song = PickedCoverKeys.song(42)
        val album = PickedCoverKeys.album("Music/Daft Punk/", "Discovery")
        assertThat(PickedCoverKeys.isAlbum(song)).isFalse()
        assertThat(PickedCoverKeys.isAlbum(album)).isTrue()
        assertThat(PickedCoverKeys.isPick(song)).isTrue()
        assertThat(PickedCoverKeys.isPick(album)).isTrue()
        assertThat(PickedCoverKeys.isPick("$album.tmp")).isFalse()
        assertThat(album.lowercase()).doesNotContain("discovery")
        assertThat(song).matches("s_[0-9a-f]{32}\\.jpg")
    }
}
