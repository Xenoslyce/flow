package io.github.aedev.flow.ui.screens.library

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.innertube.models.AlbumItem
import io.github.aedev.flow.innertube.models.Artist
import org.junit.Test

class LocalAlbumLinksTest {
    @Test
    fun `a release links when its title and artist match the device album`() {
        val results =
            listOf(
                album("MPREb_other", "Whole Lotta Red", "Someone Else"),
                album("MPREb_real", "Whole Lotta Red", "Playboi Carti"),
            )

        val found = streamingAlbum(results, "whole lotta red!", "Playboi Carti")

        assertThat(found?.id).isEqualTo("MPREb_real")
        assertThat(found?.artist).isEqualTo("Playboi Carti")
    }

    @Test
    fun `an unreleased album or a namesake's finds nothing`() {
        val results = listOf(album("MPREb_wlr", "Whole Lotta Red", "Playboi Carti"))

        assertThat(streamingAlbum(results, "Narcissist Sessions", "Playboi Carti")).isNull()
        assertThat(streamingAlbum(results, "Whole Lotta Red", "Another Artist")).isNull()
        assertThat(streamingAlbum(emptyList(), "Whole Lotta Red", "Playboi Carti")).isNull()
    }

    private fun album(
        id: String,
        title: String,
        artist: String,
    ) = AlbumItem(browseId = id, playlistId = "OLAK_$id", title = title, artists = listOf(Artist(artist, null)), thumbnail = "")
}
