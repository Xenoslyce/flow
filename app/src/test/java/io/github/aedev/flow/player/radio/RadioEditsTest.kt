package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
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
                "Magnolia x Shoota mashup",
                "EVILJORDAN snippet",
                "Long Time v2",
                "Shoota (8D Audio)",
                "Rockstar Made transition edit",
            )

        edits.forEach { title -> assertThat(RadioEdits.isEdit(title, seedTitle = "CRUSH")).isTrue() }
    }

    @Test
    fun `songs, sped up and slowed versions, remixes, live takes and label edits stay`() {
        val keepers =
            listOf(
                "Sky",
                "TUNDRA/H00DBYAIR (Official Music Video)",
                "FE!N (feat. Playboi Carti)",
                "Sky (sped up)",
                "Sky - Slowed + Reverb",
                "Stop Breathing (Speed Up)",
                "R.I.P. Fredo (Nightcore Edit)",
                "Vamp Anthem (Slowed + Reverb Edit)",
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
        assertThat(RadioEdits.isEdit("Sky (Extended Mix)", seedTitle = "Stop Breathing (Extended Mix)")).isFalse()
        assertThat(RadioEdits.isEdit("Sky (Extended Intro)", seedTitle = "Stop Breathing (Extended Mix)")).isTrue()
    }

    @Test
    fun `markers are settled to one spelling`() {
        assertThat(RadioEdits.markers("Song (Bass Boosted) [Mash Up]")).containsExactly("bassboosted", "mashup")
        assertThat(RadioEdits.markers("Song (edited)")).containsExactly("edit")
    }

    @Test
    fun `from a song, a mix, set or full album is left out, and from a long seed it stays`() {
        val song = MusicTrack(videoId = "v1", title = "CRUSH", artist = "Playboi Carti", thumbnailUrl = "", duration = 200)
        val longSeed = song.copy(duration = 45 * 60)
        val unknownSeed = song.copy(duration = 0)

        assertThat(RadioEdits.keeps("Carti Mix 2026", seconds = 60 * 60, seed = song)).isFalse()
        assertThat(RadioEdits.keeps("Carti Mix 2026", seconds = 60 * 60, seed = unknownSeed)).isFalse()
        assertThat(RadioEdits.keeps("Carti Mix 2026", seconds = 60 * 60, seed = longSeed)).isTrue()
        assertThat(RadioEdits.keeps("Sky", seconds = 194, seed = song)).isTrue()
        assertThat(RadioEdits.keeps("Sky", seconds = 0, seed = song)).isTrue()
        assertThat(RadioEdits.keeps("Sky (Extended Intro)", seconds = 260, seed = song)).isFalse()
    }
}
