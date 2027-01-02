package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * Jan 2, eddison's "bee sex" on nightly 360: YouTube Music had no radio for the SoundCloud song, so Flow's station opened
 * it and served nursery rhymes and New Year's songs. The artist's own YouTube Music song seeds it now, and the song's own
 * sources come ahead of the station.
 */
class RadioOffYouTubeOpeningTest {
    private fun track(
        id: String,
        title: String,
        artist: String,
    ) = MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = 90)

    private val beeSex = track("soundcloud_577141377", "bee sex", "eddison")

    private fun pick(
        id: String,
        signal: RadioSignal = RadioSignal.RELATED,
    ) = RadioPick(track(id, id, "eddison"), RadioWhy(RadioLane.SOUNDCLOUD, signal, "bee sex"))

    @Test
    fun `the artist's own song stands in, never a namesake's or an edit first`() {
        val hits =
            listOf(
                track("a", "Electric Light", "Thomas Edison Band"),
                track("b", "my back hurts from sleeping on the ground (8D)", "eddison"),
                track("c", "my back hurts from sleeping on the ground", "eddison"),
            )
        assertThat(artistStandIn(hits, "eddison")?.videoId).isEqualTo("c")
        assertThat(artistStandIn(hits.take(1), "eddison")).isNull()
    }

    @Test
    fun `a SoundCloud song opens on its own sources, and the station only when they found nothing`() {
        runBlocking {
            val found = GatheredPicks(listOf(pick("x")), generation = 1)
            val nothing = GatheredPicks(emptyList(), generation = 1)
            assertThat(openingSources(beeSex, found) { error("no wait needed") }).isEqualTo(found)
            assertThat(openingSources(beeSex, nothing) { found }).isEqualTo(found)
            assertThat(openingSources(beeSex, nothing) { nothing }).isNull()
            assertThat(openingSources(track("dQw4w9WgXcQ", "song", "artist"), found) { found }).isNull()
        }
    }

    @Test
    fun `the log counts each source's share of a batch, the station apart`() {
        val batch = listOf(pick("x"), pick("y"), RadioPick(track("z", "z", "a"), RadioWhy(RadioLane.YOUTUBE_MUSIC, RadioSignal.STATION)))
        assertThat(servedMix(batch)).containsExactly("SOUNDCLOUD", 2, "STATION", 1)
    }
}
