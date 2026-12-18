package io.github.aedev.flow.ui.components.music.sheet

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * A collection's one-tap Start radio: a device, SoundCloud or Bandcamp collection seeds the
 * on-device station from its first song, since no YouTube radio knows its id; a YouTube
 * playlist seeds YouTube's radio by playlist id and a YouTube album by its first song.
 */
class CollectionRadioRouteTest {
    private fun item(
        id: String,
        isAlbum: Boolean,
    ) = MusicCollectionActionItem(id = id, title = "Title", subtitle = "", thumbnailUrl = null, isAlbum = isAlbum)

    @Test
    fun sourceCollectionsRouteToTheStation() {
        assertThat(collectionRadioRoute(item("flow:device-album:artist_key_album_key", isAlbum = true)))
            .isEqualTo(CollectionRadioRoute.STATION)
        assertThat(collectionRadioRoute(item("flow:soundcloud-set:42", isAlbum = false)))
            .isEqualTo(CollectionRadioRoute.STATION)
        assertThat(collectionRadioRoute(item("flow:soundcloud-set:42", isAlbum = true)))
            .isEqualTo(CollectionRadioRoute.STATION)
        assertThat(collectionRadioRoute(item("flow:bandcamp-release:1_2_a", isAlbum = true)))
            .isEqualTo(CollectionRadioRoute.STATION)
        assertThat(collectionRadioRoute(item("flow:bandcamp-release:1_2_t", isAlbum = false)))
            .isEqualTo(CollectionRadioRoute.STATION)
    }

    @Test
    fun youtubeCollectionsKeepTheirRadio() {
        assertThat(collectionRadioRoute(item("MPREbExample", isAlbum = true)))
            .isEqualTo(CollectionRadioRoute.YOUTUBE)
        assertThat(collectionRadioRoute(item("PLExample", isAlbum = false)))
            .isEqualTo(CollectionRadioRoute.YOUTUBE)
    }

    @Test
    fun onlyAYoutubePlaylistSeedsByPlaylistId() {
        assertThat(collectionRadioPlaylistId(item("PLExample", isAlbum = false))).isEqualTo("PLExample")
        assertThat(collectionRadioPlaylistId(item("MPREbExample", isAlbum = true))).isNull()
        assertThat(collectionRadioPlaylistId(item("flow:soundcloud-set:42", isAlbum = false))).isNull()
        assertThat(collectionRadioPlaylistId(item("flow:bandcamp-release:1_2_t", isAlbum = false))).isNull()
        assertThat(collectionRadioPlaylistId(item("flow:device-album:artist_key_album_key", isAlbum = true))).isNull()
    }
}
