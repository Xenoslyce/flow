package io.github.aedev.flow.ui.components.music.sheet

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.station.StationSeedKind
import org.junit.Test

/**
 * The tuning dial belongs to albums of every source: a station can start from a device,
 * SoundCloud or Bandcamp album's songs as well as a YouTube one. A playlist never gets one.
 */
class CollectionTuningDialTest {
    private fun item(
        id: String,
        isAlbum: Boolean,
    ) = MusicCollectionActionItem(id = id, title = "Title", subtitle = "", thumbnailUrl = null, isAlbum = isAlbum)

    @Test
    fun everyAlbumShowsTheDial() {
        assertThat(showsCollectionTuningDial(item("MPREbExample", isAlbum = true))).isTrue()
        assertThat(showsCollectionTuningDial(item("flow:device-album:artist_key_album_key", isAlbum = true))).isTrue()
        assertThat(showsCollectionTuningDial(item("flow:soundcloud-set:42", isAlbum = true))).isTrue()
        assertThat(showsCollectionTuningDial(item("flow:bandcamp-release:1_2_a", isAlbum = true))).isTrue()
    }

    @Test
    fun noPlaylistShowsTheDial() {
        assertThat(showsCollectionTuningDial(item("PLExample", isAlbum = false))).isFalse()
        assertThat(showsCollectionTuningDial(item("flow:soundcloud-set:42", isAlbum = false))).isFalse()
        assertThat(showsCollectionTuningDial(item("flow:bandcamp-release:1_2_t", isAlbum = false))).isFalse()
    }

    private fun firstTrack(
        artist: String = "The Artist",
        album: String = "The Album",
    ) = MusicTrack(
        videoId = "local_1",
        title = "First Song",
        artist = artist,
        thumbnailUrl = "",
        duration = 180,
        album = album,
    )

    @Test
    fun aSourceAlbumsSeedsStartFromItsFirstSong() {
        val seeds = sourceAlbumStationSeeds(firstTrack())

        assertThat(seeds.map { it.kind })
            .containsExactly(
                StationSeedKind.TRACK,
                StationSeedKind.ARTIST,
                StationSeedKind.ALBUM,
                StationSeedKind.LIKED,
            ).inOrder()
        assertThat(seeds[0].id).isEqualTo("local_1")
        assertThat(seeds[1].name).isEqualTo("The Artist")
        assertThat(seeds[2].album).isEqualTo("The Album")
    }

    @Test
    fun seedsTheAlbumCannotNameAreLeftOut() {
        val seeds = sourceAlbumStationSeeds(firstTrack(artist = "", album = ""))

        assertThat(seeds.map { it.kind }).containsExactly(StationSeedKind.TRACK, StationSeedKind.LIKED).inOrder()
    }
}
