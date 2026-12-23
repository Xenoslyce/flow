package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RadioEditsTest {
    @Test
    fun `fan edits SoundCloud lists as related are left out`() {
        val edits =
            listOf(
                "POP OUT But beis actually fixed and got an intro (Ultimate)",
                "CARTI (Narcissist intro)",
                "HOODBYAIR - I Am Music intro",
                "Ken Car\$on (EXTENDED INTRO)",
                "Sky (sped up)",
                "Sky - Slowed + Reverb",
                "Magnolia x Shoota mashup",
                "Stop Breathing (Speed Up)",
                "EVILJORDAN snippet",
                "Long Time v2",
                "R.I.P. Fredo (Nightcore Edit)",
            )

        edits.forEach { title -> assertThat(RadioEdits.isEdit(title, seedTitle = "CRUSH")).isTrue() }
    }

    @Test
    fun `songs, remixes, live takes and label edits stay`() {
        val keepers =
            listOf(
                "Sky",
                "TUNDRA/H00DBYAIR (Official Music Video)",
                "FE!N (feat. Playboi Carti)",
                "Sky (Remix)",
                "Magnolia (Live)",
                "Long Time (Radio Edit)",
                "Shoota (Clean Edit)",
                "Intro",
                "Outro",
                "Pinkprint",
            )

        keepers.forEach { title -> assertThat(RadioEdits.isEdit(title, seedTitle = "CRUSH")).isFalse() }
    }

    @Test
    fun `radio from an edit keeps edits of the same kind`() {
        assertThat(RadioEdits.isEdit("Sky (Sped Up)", seedTitle = "Stop Breathing (speed up)")).isFalse()
        assertThat(RadioEdits.isEdit("Sky (Sped Up + Reverb)", seedTitle = "Stop Breathing (sped up)")).isTrue()
    }

    @Test
    fun `markers are settled to one spelling`() {
        assertThat(RadioEdits.markers("Song (Speed Up) [Mash Up]")).containsExactly("spedup", "mashup")
        assertThat(RadioEdits.markers("Song (edited)")).containsExactly("edit")
    }
}
