package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Hyphenated spellings, label edits, featured credits and "Artist - " prefixes read the same as their plain forms. */
class RadioEditsSpellingTest {
    @Test
    fun `hyphenated speed versions stay and hyphenated fan edits leave`() {
        listOf("Sky (Sped-Up)", "Sky (Slowed-Down)", "Sky - Slowed & Reverbed Edit", "Sky (Nightcore Edit)").forEach { title ->
            assertThat(RadioEdits.isEdit(title, seedTitle = "CRUSH")).isFalse()
        }
        listOf("Sky x Magnolia (Mash-Up)", "Sky (Bass-Boosted)", "Sky (Extended-Intro)").forEach { title ->
            assertThat(RadioEdits.isEdit(title, seedTitle = "CRUSH")).isTrue()
        }
    }

    @Test
    fun `a label's club, VIP and original edits stay`() {
        listOf("Strobe (Club Edit)", "Strobe (VIP Edit)", "Strobe (Original Edit)", "Strobe (Short Edit)").forEach { title ->
            assertThat(RadioEdits.isEdit(title, seedTitle = "Sky")).isFalse()
        }
    }

    @Test
    fun `an album's intro with a featured artist or an uploader's artist prefix stays`() {
        listOf("Intro (feat. Future)", "Outro ft. Kid Cudi", "Playboi Carti - Intro", "Travis Scott - The Outro").forEach { title ->
            assertThat(RadioEdits.isEdit(title, seedTitle = "Sky")).isFalse()
        }
    }

    @Test
    fun `a song named after the dash with an added intro still leaves`() {
        listOf("Magnolia - Extended Intro", "HOODBYAIR - I Am Music intro", "Sky - Intro Edit", "Extended Intro").forEach { title ->
            assertThat(RadioEdits.isEdit(title, seedTitle = "CRUSH")).isTrue()
        }
    }
}
