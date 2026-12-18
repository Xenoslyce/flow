package io.github.aedev.flow.ui.screens.music

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.data.music.sources.SourceSong
import io.github.aedev.flow.data.recommendation.music.FavouriteArtist
import org.junit.Test

class ArtistShelfAdmissionTest {
    @Test
    fun `a bandcamp hit from the page's own band reaches the main shelf on a bandcamp page`() {
        val own = hit(ExternalMusicIds.bandcamp(bandId = 42, trackId = 1), artist = "Playboi Carti")

        val admission = shelfAdmission("Playboi Carti", listOf(own), bandcampBandId = 42)

        assertThat(admission.main).containsExactly(own)
        assertThat(admission.sameName).isEmpty()
    }

    @Test
    fun `a bandcamp hit from a different band with the same name stays a same-name hit`() {
        val namesake = hit(ExternalMusicIds.bandcamp(bandId = 7, trackId = 2), artist = "Playboi Carti")

        val admission = shelfAdmission("Playboi Carti", listOf(namesake), bandcampBandId = 42)

        assertThat(admission.main).isEmpty()
        assertThat(admission.sameName).containsExactly(namesake)
    }

    @Test
    fun `a soundcloud hit cannot prove its account on a youtube-backed page`() {
        val upload = hit(ExternalMusicIds.soundCloud(trackId = 9), artist = "Playboi Carti")

        val admission = shelfAdmission("Playboi Carti", listOf(upload), youTubeChannelId = "UCcarti")

        assertThat(admission.main).isEmpty()
        assertThat(admission.sameName).containsExactly(upload)
    }

    @Test
    fun `a soundcloud hit cannot prove its account on a bandcamp-backed page`() {
        val upload = hit(ExternalMusicIds.soundCloud(trackId = 9), artist = "Playboi Carti")

        val admission = shelfAdmission("Playboi Carti", listOf(upload), bandcampBandId = 42)

        assertThat(admission.main).isEmpty()
        assertThat(admission.sameName).containsExactly(upload)
    }

    @Test
    fun `a bandcamp hit on a youtube-backed page cannot prove the page's account`() {
        val upload = hit(ExternalMusicIds.bandcamp(bandId = 42, trackId = 3), artist = "Playboi Carti")

        val admission = shelfAdmission("Playboi Carti", listOf(upload), youTubeChannelId = "UCcarti")

        assertThat(admission.main).isEmpty()
        assertThat(admission.sameName).containsExactly(upload)
    }

    @Test
    fun `on a page with no account id every name-equal hit reaches the main shelf`() {
        val found =
            listOf(
                hit(ExternalMusicIds.soundCloud(trackId = 9), artist = "Playboi Carti"),
                hit(ExternalMusicIds.bandcamp(bandId = 7, trackId = 2), artist = "playboi carti"),
                hit(ExternalMusicIds.bandcamp(bandId = 8, trackId = 4), artist = "Carti Fan Uploads"),
            )

        val admission = shelfAdmission("Playboi Carti", found)

        assertThat(admission.main).containsExactlyElementsIn(credited("Playboi Carti", found)).inOrder()
        assertThat(admission.sameName).isEmpty()
    }

    @Test
    fun `a hit whose name does not match stays out of both shelves on an id-backed page`() {
        val fanUpload = hit(ExternalMusicIds.bandcamp(bandId = 42, trackId = 5), artist = "Carti Fan Uploads")

        val admission = shelfAdmission("Playboi Carti", listOf(fanUpload), bandcampBandId = 42)

        assertThat(admission.main).isEmpty()
        assertThat(admission.sameName).isEmpty()
    }

    @Test
    fun `the youtube link target is the first hit whose name is this artist's`() {
        val hits =
            listOf(
                FavouriteArtist(id = "UCother", name = "Someone Else"),
                FavouriteArtist(id = "UCfirst", name = "Playboi Carti"),
                FavouriteArtist(id = "UCsecond", name = "PLAYBOI CARTI"),
            )

        assertThat(youTubeLinkTarget("playboi carti", hits)?.id).isEqualTo("UCfirst")
        assertThat(youTubeLinkTarget("Nobody", hits)).isNull()
    }

    private fun hit(
        id: String,
        artist: String,
    ) = SourceSong(id = id, title = "Song $id", artist = artist, artworkUrl = "", durationSeconds = 0, pageUrl = "")
}
