package io.github.aedev.flow.ui.screens.music

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

class ArtistSameNameShelvesTest {
    @Test
    fun `no same-name shelf shows when both same-name lists are empty`() {
        assertThat(sameNameShelves(ArtistSources())).isEmpty()
        assertThat(
            sameNameShelves(
                ArtistSources(
                    soundCloud = listOf(track("sc-main")),
                    bandcamp = listOf(track("bc-main")),
                ),
            ),
        ).isEmpty()
    }

    @Test
    fun `only the bandcamp same-name shelf shows when only bandcamp has same-name hits`() {
        val sources = ArtistSources(bandcampSameName = listOf(track("bc-same")))

        assertThat(sameNameShelves(sources)).containsExactly(ArtistSameNameShelf.Bandcamp).inOrder()
    }

    @Test
    fun `only the soundcloud same-name shelf shows when only soundcloud has same-name hits`() {
        val sources = ArtistSources(soundCloudSameName = listOf(track("sc-same")))

        assertThat(sameNameShelves(sources)).containsExactly(ArtistSameNameShelf.SoundCloud).inOrder()
    }

    @Test
    fun `both same-name shelves show, soundcloud first, when both sites have same-name hits`() {
        val sources =
            ArtistSources(
                soundCloudSameName = listOf(track("sc-same")),
                bandcampSameName = listOf(track("bc-same")),
            )

        assertThat(sameNameShelves(sources))
            .containsExactly(ArtistSameNameShelf.SoundCloud, ArtistSameNameShelf.Bandcamp)
            .inOrder()
    }

    private fun track(id: String): MusicTrack = MusicTrack(videoId = id, title = id, artist = "Artist", thumbnailUrl = "", duration = 200)
}
