package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** A label's extended versions and an album's own intro tracks are songs, not fan edits. */
class RadioEditsOfficialTest {
    @Test
    fun `official extended mixes and versions stay`() {
        listOf("Strobe (Extended Mix)", "Blinding Lights (Extended Version)", "Levitating - Extended Mix").forEach { title ->
            assertThat(RadioEdits.isEdit(title, seedTitle = "Sky")).isFalse()
        }
    }

    @Test
    fun `an album's intro and outro tracks stay`() {
        listOf("Intro", "The Intro", "Outro (Skit)", "Intro Pt 2").forEach { title ->
            assertThat(RadioEdits.isEdit(title, seedTitle = "Sky")).isFalse()
        }
    }

    @Test
    fun `fan intros credited to the artist still leave`() {
        listOf("Ken Car\$on (EXTENDED INTRO)", "CARTI (Narcissist intro)", "Sky (extended)").forEach { title ->
            assertThat(RadioEdits.isEdit(title, seedTitle = "CRUSH")).isTrue()
        }
    }
}
