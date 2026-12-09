package io.github.aedev.flow.ui.screens.music

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.innertube.models.RadioSeed
import io.github.aedev.flow.innertube.models.RadioSeedKind
import org.junit.Test

class MusicRadioSeedsTest {
    private fun seed(
        title: String,
        kind: RadioSeedKind,
        subtitle: String? = null,
    ) = RadioSeed(title = title, thumbnail = null, token = "RDAT$title", kind = kind, subtitle = subtitle)

    private val seeds =
        listOf(
            seed("Beyoncé", RadioSeedKind.ARTIST),
            seed("Blinding Lights", RadioSeedKind.SONG, subtitle = "The Weeknd"),
            seed("The Weeknd", RadioSeedKind.ARTIST),
            seed("Halo", RadioSeedKind.SONG, subtitle = "Beyoncé"),
        )

    @Test
    fun `one kind shows at a time, the first sent when none is picked`() {
        assertThat(visibleRadioSeeds(seeds, kind = null, query = "").map { it.title }).containsExactly("Beyoncé", "The Weeknd").inOrder()
        assertThat(visibleRadioSeeds(seeds, RadioSeedKind.SONG, "").map { it.title }).containsExactly("Blinding Lights", "Halo").inOrder()
    }

    @Test
    fun `search filters in place, folding accents and reading the subtitle`() {
        assertThat(visibleRadioSeeds(seeds, RadioSeedKind.ARTIST, "beyonce").map { it.title }).containsExactly("Beyoncé")
        assertThat(visibleRadioSeeds(seeds, RadioSeedKind.SONG, "weeknd").map { it.title }).containsExactly("Blinding Lights")
        assertThat(visibleRadioSeeds(seeds, RadioSeedKind.SONG, "zzz")).isEmpty()
    }

    @Test
    fun `the pill lists only kinds the builder sent, in a fixed order`() {
        assertThat(radioSeedKinds(seeds.reversed())).containsExactly(RadioSeedKind.ARTIST, RadioSeedKind.SONG).inOrder()
        assertThat(radioSeedKinds(emptyList())).isEmpty()
    }

    @Test
    fun `a pick past the cap is ignored and an unpick always lands`() {
        val full = (1..3).map { "t$it" }

        assertThat(full.toggledSeed("t4", cap = 3)).isEqualTo(full)
        assertThat(full.toggledSeed("t2", cap = 3)).containsExactly("t1", "t3").inOrder()
        assertThat(listOf("t1").toggledSeed("t2", cap = 3)).containsExactly("t1", "t2").inOrder()
    }
}
