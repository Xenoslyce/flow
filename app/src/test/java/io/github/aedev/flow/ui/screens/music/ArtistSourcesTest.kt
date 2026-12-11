package io.github.aedev.flow.ui.screens.music

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.LocalMusicLibrary
import io.github.aedev.flow.data.localmedia.LocalSong
import io.github.aedev.flow.data.localmedia.LocalSongMetadata
import io.github.aedev.flow.data.localmedia.localArtistKey
import io.github.aedev.flow.data.music.sources.SourceSong
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

class ArtistSourcesTest {
    @Test
    fun `an artist's device albums lead, released or not, and their features follow as songs`() {
        val library =
            LocalMusicLibrary.fromSongs(
                listOf(
                    song("Rather Lie", artist = "Playboi Carti", album = "MUSIC", albumArtist = "Playboi Carti", year = 2025, path = "a/"),
                    song("Leak One", artist = "Playboi Carti", album = "Narcissist Sessions", path = "b/"),
                    song("Leak Two", artist = "Playboi Carti", album = "Narcissist Sessions", path = "b/"),
                    song(
                        "Carnival",
                        artist = "Kanye West",
                        album = "Vultures 1",
                        albumArtist = "Kanye West",
                        credits = listOf("Kanye West", "Playboi Carti"),
                        path = "c/",
                    ),
                    song("Solo", artist = "Someone Else", album = "Other", path = "d/"),
                ),
            )

        val carti = deviceArtist(library, localArtistKey("Playboi Carti"))

        assertThat(carti.key).isEqualTo(localArtistKey("Playboi Carti"))
        assertThat(carti.albums.map { it.title }).containsExactly("MUSIC", "Narcissist Sessions").inOrder()
        assertThat(carti.albums[1].songCount).isEqualTo(2)
        assertThat(carti.songs.map { it.title }).containsExactly("Carnival")
        assertThat(deviceArtist(library, localArtistKey("PLAYBOI CARTI")).albums).hasSize(2)
        assertThat(deviceArtist(library, localArtistKey("Nobody")).isEmpty).isTrue()
    }

    @Test
    fun `web songs stay only when their credit names the artist`() {
        val found =
            listOf(
                web("1", "Playboi Carti"),
                web("2", "playboi carti"),
                web("3", "Kanye West & Playboi Carti"),
                web("4", "Carti Fan Uploads"),
                web("5", "Playboi"),
            )

        assertThat(credited("Playboi Carti", found).map { it.id }).containsExactly("1", "2", "3").inOrder()
        assertThat(credited("Playboi Carti", emptyList())).isEmpty()
    }

    @Test
    fun `a streaming album finds its device copies, edition aside, by the same artist`() {
        val albums =
            LocalMusicLibrary
                .fromSongs(
                    listOf(
                        song("A", artist = "Playboi Carti", album = "Whole Lotta Red (Deluxe)", albumArtist = "Playboi Carti", path = "a/"),
                        song("B", artist = "Playboi Carti", album = "Whole Lotta Red", path = "b/"),
                        song("C", artist = "Someone Else", album = "Whole Lotta Red", path = "c/"),
                        song("D", artist = "Playboi Carti", album = "Die Lit", path = "d/"),
                    ),
                ).albums

        val copies = deviceCopies(albums, "Whole Lotta Red", "Playboi Carti")

        assertThat(copies.map { it.title }).containsExactly("Whole Lotta Red (Deluxe)", "Whole Lotta Red")
        assertThat(deviceCopies(albums, "Narcissist", "Playboi Carti")).isEmpty()
        assertThat(deviceCopies(albums, "", "Playboi Carti")).isEmpty()
        assertThat(deviceCopies(albums, "Die Lit", "").map { it.title }).containsExactly("Die Lit")
    }

    private fun web(
        id: String,
        artist: String,
    ) = SourceSong(id = id, title = "Song $id", artist = artist, artworkUrl = "", durationSeconds = 0, pageUrl = "")

    private fun song(
        title: String,
        artist: String,
        album: String,
        path: String,
        albumArtist: String = "",
        year: Int? = null,
        credits: List<String> = emptyList(),
    ): LocalSong =
        LocalSong(
            item =
                LocalMediaItem(
                    id = IDS.getAndIncrement(),
                    isVideo = false,
                    contentUri = "",
                    title = title,
                    fileName = "$title.flac",
                    durationMs = 1_000L,
                    sizeBytes = 1L,
                    dateAddedMs = 0L,
                    folderName = path.trimEnd('/'),
                    path = path,
                    artist = artist,
                    album = album,
                    track = 0,
                ),
            metadata = LocalSongMetadata(albumArtist = albumArtist, year = year, credits = credits),
        )

    private companion object {
        val IDS = AtomicLong(1)
    }
}
