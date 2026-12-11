package io.github.aedev.flow.data.music.identity

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** One song across YouTube Music, its video upload, SoundCloud, Bandcamp and a device file. */
class SongIdentityTest {
    @Test
    fun `upload labels and guests fall away`() {
        val song = SongIdentity.titleKey("Blinding Lights", "The Weeknd")
        assertThat(SongIdentity.titleKey("The Weeknd - Blinding Lights (Official Video)", "The Weeknd")).isEqualTo(song)
        assertThat(SongIdentity.titleKey("Blinding Lights [Lyrics]", "The Weeknd")).isEqualTo(song)
        assertThat(SongIdentity.titleKey("Blinding Lights - Remastered 2021", "The Weeknd")).isEqualTo(song)
        assertThat(SongIdentity.titleKey("Blinding Lights (feat. Somebody)", "The Weeknd")).isEqualTo(song)
        assertThat(SongIdentity.titleKey("Blinding Lights ft. Somebody", "The Weeknd")).isEqualTo(song)
        assertThat(SongIdentity.titleKey("BLINDING LIGHTS (Official Audio) [HD]", "The Weeknd")).isEqualTo(song)
        assertThat(SongIdentity.titleKey("Blinding Lights (Original Mix)", "The Weeknd")).isEqualTo(song)
        assertThat(SongIdentity.titleKey("Blinding Lights (Radio Edit)", "The Weeknd")).isEqualTo(song)
        assertThat(SongIdentity.titleKey("Blinding Lights (Album Version)", "The Weeknd")).isEqualTo(song)
        assertThat(song).isEqualTo("blinding lights")
    }

    @Test
    fun `another recording stays its own song`() {
        val song = SongIdentity.titleKey("Blinding Lights", "The Weeknd")
        val remix = SongIdentity.titleKey("Blinding Lights (Chromatics Remix)", "The Weeknd")
        assertThat(remix).isNotEqualTo(song)
        assertThat(SongIdentity.titleKey("Blinding Lights (Official Chromatics Remix Video)", "The Weeknd")).isEqualTo(remix)
        assertThat(SongIdentity.titleKey("Blinding Lights - Chromatics Remix", "The Weeknd")).isEqualTo(remix)
        assertThat(SongIdentity.titleKey("Blinding Lights (Live)", "The Weeknd")).isNotEqualTo(song)
        assertThat(SongIdentity.titleKey("Blinding Lights (Sped Up)", "The Weeknd")).isNotEqualTo(song)
        assertThat(SongIdentity.titleKey("Love Story (Taylor's Version)", "Taylor Swift"))
            .isNotEqualTo(SongIdentity.titleKey("Love Story", "Taylor Swift"))
    }

    @Test
    fun `credits meet on any artist they share`() {
        assertThat(SongIdentity.sameArtist("The Weeknd & Ariana Grande", "The Weeknd")).isTrue()
        assertThat(SongIdentity.sameArtist("The Weeknd - Topic", "the weeknd")).isTrue()
        assertThat(SongIdentity.sameArtist("Simon & Garfunkel", "Simon and Garfunkel")).isTrue()
        assertThat(SongIdentity.sameArtist("Tyler, The Creator", "Tyler the Creator")).isTrue()
        assertThat(SongIdentity.sameArtist("Beyoncé", "Beyonce")).isTrue()
        assertThat(SongIdentity.sameArtist("XO Records", "The Weeknd")).isFalse()
        assertThat(SongIdentity.sameArtist("", "The Weeknd")).isFalse()
    }

    @Test
    fun `one song across sources`() {
        assertThat(
            SongIdentity.same("Blinding Lights", "The Weeknd", "The Weeknd - Blinding Lights (Official Video)", "The Weeknd - Topic"),
        ).isTrue()
        assertThat(SongIdentity.same("Save Your Tears", "The Weeknd & Ariana Grande", "Save Your Tears (Remix)", "The Weeknd")).isFalse()
        assertThat(SongIdentity.same("Intro", "The xx", "Intro", "M83")).isFalse()
    }

    @Test
    fun `a label's upload names its artist in the title`() {
        assertThat(SongIdentity.titleCredit("The Weeknd - Blinding Lights", "XO Records")).isEqualTo("The Weeknd" to "Blinding Lights")
        assertThat(SongIdentity.titleCredit("Porter Robinson - Shelter", "Porter Robinson")).isNull()
        assertThat(SongIdentity.titleCredit("Shelter - Live", "Porter Robinson")).isNull()
        assertThat(SongIdentity.titleCredit("Shelter", "Some Label")).isNull()
        assertThat(SongIdentity.titleCredit("Shelter - Remastered 2011", "Some Label")).isNull()
        assertThat(SongIdentity.titleCredit("Shelter - Radio Edit", "Some Label")).isNull()
    }

    @Test
    fun `a song finds its copy uploaded by a channel`() {
        // A VEVO-style channel credits itself; the title names the artist.
        assertThat(
            SongIdentity.sameSong("The Weeknd - Blinding Lights (Official Video)", "TheWeekndVEVO", "Blinding Lights", "The Weeknd"),
        ).isTrue()
        assertThat(SongIdentity.sameSong("Blinding Lights", "The Weeknd", "Blinding Lights", "XO Records")).isFalse()
        assertThat(SongIdentity.readings("Blinding Lights", "The Weeknd")).containsExactly("Blinding Lights" to "The Weeknd")
    }

    @Test
    fun `search words are spelled as the database holds them`() {
        assertThat(SongIdentity.searchWord("The Weeknd - Blinding Lights (Official Video)", "The Weeknd")).isEqualTo("blinding")
        // A folded word that the title spells with an accent is no use to a substring search.
        assertThat(SongIdentity.searchWord("Café Del Mar", "Energy 52")).isEqualTo("del")
        assertThat(SongIdentity.searchWord("夜に駆ける", "YOASOBI")).isEqualTo("夜に駆ける")
        assertThat(SongIdentity.creditWord("The Weeknd & Ariana Grande")).isEqualTo("weeknd")
        assertThat(SongIdentity.creditWord("")).isNull()
    }
}
