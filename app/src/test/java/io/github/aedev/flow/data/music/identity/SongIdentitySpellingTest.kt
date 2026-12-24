package io.github.aedev.flow.data.music.identity

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SongIdentitySpellingTest {
    @Test
    fun `hyphenated and joined sped up spellings are versions, not the original`() {
        val original = SongIdentity.titleKey("Sky", "Artist")
        listOf("Sky (Sped-Up)", "Sky (Spedup)", "Sky (Speed-Up)", "Sky (Reverbed)").forEach { title ->
            assertThat(SongIdentity.titleKey(title, "Artist")).isNotEqualTo(original)
        }
    }

    @Test
    fun `the spaced spelling keeps its key`() {
        assertThat(SongIdentity.titleKey("Sky (Sped Up)", "Artist")).isEqualTo("sky | sped up")
    }

    @Test
    fun `an upload label still leaves the original's key`() {
        assertThat(SongIdentity.titleKey("Sky (Official Audio)", "Artist")).isEqualTo(SongIdentity.titleKey("Sky", "Artist"))
    }
}
