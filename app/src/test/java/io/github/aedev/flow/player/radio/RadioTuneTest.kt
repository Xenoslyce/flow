package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

class RadioTuneTest {
    private fun pick(
        id: String,
        artist: String = "Someone",
        title: String = id,
        views: Long = 0,
        tags: String = "",
        lane: RadioLane = RadioLane.SOUNDCLOUD,
    ) = RadioPick(
        MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = 200, views = views),
        RadioWhy(lane, RadioSignal.RELATED, "Seed"),
        tags,
    )

    private fun ids(picks: List<RadioPick>) = picks.map { it.track.videoId }

    @Test
    fun `a chip's title picks its tune and anything else is All`() {
        assertThat(RadioTune.of("Familiar")).isEqualTo(RadioTune.FAMILIAR)
        assertThat(RadioTune.of("Discover")).isEqualTo(RadioTune.DISCOVER)
        assertThat(RadioTune.of("Popular")).isEqualTo(RadioTune.POPULAR)
        assertThat(RadioTune.of("Deep cuts")).isEqualTo(RadioTune.DEEP_CUTS)
        assertThat(RadioTune.of("Pump-up")).isEqualTo(RadioTune.ENERGY)
        assertThat(RadioTune.of("Workout")).isEqualTo(RadioTune.ENERGY)
        assertThat(RadioTune.of("Chill")).isEqualTo(RadioTune.CALM)
        assertThat(RadioTune.of("Focus")).isEqualTo(RadioTune.CALM)
        assertThat(RadioTune.of("All")).isEqualTo(RadioTune.ALL)
        assertThat(RadioTune.of("Romance")).isEqualTo(RadioTune.ALL)
        assertThat(RadioTune.of(null)).isEqualTo(RadioTune.ALL)
    }

    @Test
    fun `All keeps each source's own order`() {
        val picks = listOf(pick("a"), pick("b", views = 9_000_000), pick("c"))
        assertThat(RadioTuning.order(RadioTune.ALL, picks, RadioTaste())).isEqualTo(picks)
    }

    @Test
    fun `Familiar puts songs you played and artists you know first`() {
        val picks = listOf(pick("new"), pick("known", artist = "Known Artist"), pick("played"))
        val taste = RadioTaste(plays = mapOf("played" to 4), knownArtists = setOf("known artist"))
        assertThat(ids(RadioTuning.order(RadioTune.FAMILIAR, picks, taste))).containsExactly("known", "played", "new").inOrder()
    }

    @Test
    fun `Discover puts strangers first and drops songs you play often`() {
        val picks = listOf(pick("known", artist = "Known Artist"), pick("often"), pick("stranger"))
        val taste = RadioTaste(plays = mapOf("often" to 5), knownArtists = setOf("known artist"))
        assertThat(ids(RadioTuning.order(RadioTune.DISCOVER, picks, taste))).containsExactly("stranger", "known").inOrder()
    }

    @Test
    fun `Popular goes by plays on the site`() {
        val picks = listOf(pick("small", views = 900), pick("big", views = 4_000_000), pick("mid", views = 60_000))
        assertThat(ids(RadioTuning.order(RadioTune.POPULAR, picks, RadioTaste()))).containsExactly("big", "mid", "small").inOrder()
    }

    @Test
    fun `Deep cuts prefers the quieter songs of artists you know`() {
        val taste = RadioTaste(knownArtists = setOf("known artist"))
        val picks =
            listOf(
                pick("hit", artist = "Known Artist", views = 5_000_000),
                pick("stranger", views = 100),
                pick("cut", artist = "Known Artist", views = 2_000),
            )
        assertThat(ids(RadioTuning.order(RadioTune.DEEP_CUTS, picks, taste))).containsExactly("cut", "hit", "stranger").inOrder()
    }

    @Test
    fun `Energy and Calm read genres, tags and titles as whole words`() {
        val picks =
            listOf(
                pick("plain"),
                pick("drill", tags = "UK Drill"),
                pick("lofi", title = "rainy day (lo-fi)"),
                pick("household", title = "Household chores"),
            )
        assertThat(ids(RadioTuning.order(RadioTune.ENERGY, picks, RadioTaste()))).containsExactly("drill", "plain", "household").inOrder()
        assertThat(ids(RadioTuning.order(RadioTune.CALM, picks, RadioTaste()))).containsExactly("lofi", "plain", "household").inOrder()
    }

    @Test
    fun `your own files count as familiar`() {
        val picks = listOf(pick("web"), pick("file", lane = RadioLane.FILES))
        assertThat(ids(RadioTuning.order(RadioTune.FAMILIAR, picks, RadioTaste()))).containsExactly("file", "web").inOrder()
    }
}
