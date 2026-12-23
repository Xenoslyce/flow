package io.github.aedev.flow.data.scrobble

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.scrobble.normalize.NormalizationConfidence
import io.github.aedev.flow.data.scrobble.normalize.ScrobbleNormalizer
import org.junit.Test

/** A bad signature or an odd reply keeps the listens; a credited band and a smiley title reach Last.fm as they are. */
class ScrobbleKeepsListensTest {
    @Test
    fun `a bad signature and an unreadable reply retry instead of dropping the batch`() {
        assertThat(outcomeOf(13)).isEqualTo(SendOutcome.Retry)
        assertThat(outcomeOf(AudioscrobblerClient.UNREADABLE_ERROR)).isEqualTo(SendOutcome.Retry)
        assertThat(outcomeOf(9)).isEqualTo(SendOutcome.SignedOut)
    }

    @Test
    fun `a credited band whose name ends in Music keeps its song whole`() {
        val credited = ScrobbleNormalizer.normalize("Roxy Music", "Virginia Plain - Single Version", credited = true)
        assertThat(credited.artist).isEqualTo("Roxy Music")
        assertThat(credited.title).isEqualTo("Virginia Plain - Single Version")

        // An uploader's channel still splits as before.
        val uploaded = ScrobbleNormalizer.normalize("Chill Music", "Tycho - Awake")
        assertThat(uploaded.artist).isEqualTo("Tycho")
        assertThat(uploaded.title).isEqualTo("Awake")
    }

    @Test
    fun `a smiley in a title is the title's own`() {
        assertThat(ScrobbleNormalizer.normalize("Artist", "Hi :-)").title).isEqualTo("Hi :-)")
        val smiley = ScrobbleNormalizer.normalize("Artist", ":)")
        assertThat(smiley.confidence).isNotEqualTo(NormalizationConfidence.NONE)
        assertThat(smiley.title).isEqualTo(":)")
        assertThat(ScrobbleNormalizer.normalize("Artist", "Song)").title).isEqualTo("Song")
    }
}
