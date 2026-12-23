package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

/** ULTRA-023: radio from a device file starts from its own song or not at all, never the first search hit. */
class RadioSeedMatchTest {
    private fun track(
        id: String,
        title: String,
        artist: String,
        duration: Int = 210,
    ) = MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = duration)

    private val seed = track("local:1", "Midnight City", "M83")

    @Test
    fun `the same song by the same artist is the seed`() {
        val hits = listOf(track("a", "Wait", "M83"), track("b", "Midnight City", "M83", duration = 244))
        assertThat(credibleSeedCopy(hits, seed.copy(duration = 243), "Midnight City", "M83")?.videoId).isEqualTo("b")
    }

    @Test
    fun `an unrelated first hit is never the seed`() {
        val hits = listOf(track("a", "Something Else", "Someone"), track("b", "Another Song", "Another Artist"))
        assertThat(credibleSeedCopy(hits, seed, "Midnight City", "M83")).isNull()
    }

    @Test
    fun `a same-titled song by another artist is not the seed when the artist is known`() {
        val hits = listOf(track("a", "Midnight City", "Cover Band"))
        assertThat(credibleSeedCopy(hits, seed, "Midnight City", "M83")).isNull()
    }

    @Test
    fun `with no artist an exact title is enough`() {
        val hits = listOf(track("a", "Other", "X"), track("b", "Midnight City", "M83"))
        assertThat(credibleSeedCopy(hits, seed, "Midnight City", null)?.videoId).isEqualTo("b")
    }

    @Test
    fun `a much longer live take is not the studio song`() {
        val hits = listOf(track("a", "Midnight City", "M83", duration = 600))
        assertThat(credibleSeedCopy(hits, seed, "Midnight City", "M83")).isNull()
    }

    @Test
    fun `an unknown length does not block a match`() {
        val hits = listOf(track("a", "Midnight City", "M83", duration = 0))
        assertThat(credibleSeedCopy(hits, seed, "Midnight City", "M83")?.videoId).isEqualTo("a")
    }
}
