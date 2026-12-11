package io.github.aedev.flow.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RestoredSessionOwnerTest {
    private fun yields(
        videoRestored: Boolean = true,
        hasMusic: Boolean = true,
        musicSettingRead: Boolean = true,
        musicHidden: Boolean = false,
    ) = restoredVideoYieldsToMusic(videoRestored, hasMusic, musicSettingRead, musicHidden)

    @Test
    fun `a restored video card gives way to the song from last time`() {
        assertThat(yields()).isTrue()
    }

    @Test
    fun `a video the viewer is watching stays`() {
        assertThat(yields(videoRestored = false)).isFalse()
    }

    @Test
    fun `with no music the restored video card stays`() {
        assertThat(yields(hasMusic = false)).isFalse()
    }

    @Test
    fun `music the restored mini player setting hides leaves the card alone`() {
        assertThat(yields(musicHidden = true)).isFalse()
        assertThat(yields(musicSettingRead = false)).isFalse()
    }
}
