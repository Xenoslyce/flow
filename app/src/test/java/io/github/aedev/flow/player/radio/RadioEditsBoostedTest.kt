package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** 8D and bass boosted copies leave radio in every spelling, as fan edits do; speed versions and 2D or 3D titles stay. */
class RadioEditsBoostedTest {
    @Test
    fun `bass boost and 8D cousins are fan edits`() {
        val boosted = listOf("Sky (Bass Boost)", "Sky [BASS BOOSTED]", "Sky (bassboosted)", "Sky (16D Audio)", "Sky (9D AUDIO)", "Sky | 8D")
        boosted.forEach { title ->
            assertThat(RadioEdits.isEdit(title, seedTitle = "Sky")).isTrue()
        }
    }

    @Test
    fun `speed versions and titles with 2D or 3D stay`() {
        listOf("Sky (Sped Up)", "Sky (Slowed + Reverb)", "2D", "3D (feat. Jack Harlow)", "Sky (Nightcore)").forEach { title ->
            assertThat(RadioEdits.isEdit(title, seedTitle = "Sky")).isFalse()
        }
    }

    @Test
    fun `a boosted seed keeps boosted picks in any spelling`() {
        assertThat(RadioEdits.isEdit("Sky (Bass Boost)", seedTitle = "Moon (Bass Boosted)")).isFalse()
        assertThat(RadioEdits.isEdit("Sky (16D Audio)", seedTitle = "Moon (8D Audio)")).isFalse()
    }
}
