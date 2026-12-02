package io.github.aedev.flow.player.audio

import androidx.media3.common.C
import androidx.media3.common.Format
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class HiResOutputTest {
    @Test
    fun `only sources finer than 16-bit keep float output`() {
        assertThat(isHiResPcm(C.ENCODING_PCM_24BIT)).isTrue()
        assertThat(isHiResPcm(C.ENCODING_PCM_32BIT)).isTrue()
        assertThat(isHiResPcm(C.ENCODING_PCM_FLOAT)).isTrue()
        assertThat(isHiResPcm(C.ENCODING_PCM_16BIT)).isFalse()
    }

    @Test
    fun `lossy streams, which name no bit depth, stay on the 16-bit path with the equalizer`() {
        assertThat(isHiResPcm(Format.NO_VALUE)).isFalse()
    }
}
