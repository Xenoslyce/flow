package io.github.aedev.flow.ui.screens.library

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.localmedia.LocalAlbum
import io.github.aedev.flow.data.localmedia.LocalArtist
import io.github.aedev.flow.data.localmedia.LocalGenre
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.LocalMusicSearchResults
import io.github.aedev.flow.data.localmedia.LocalSong
import io.github.aedev.flow.data.localmedia.LocalSongMetadata
import org.junit.Test
import kotlin.random.Random

class LocalPlayAllListsTest {
    @Test
    fun `search play all queues every match, not the capped rows, expanded or not`() {
        val songs = (1..25).map { song(title = "Love Song $it") }
        val results =
            LocalMusicSearchResults(
                query = "love",
                topResult = null,
                artists = emptyList(),
                albums = emptyList(),
                songs = songs,
            )

        assertThat(results.shownSongs(expanded = false)).hasSize(20)
        assertThat(results.shownSongs(expanded = true)).containsExactlyElementsIn(songs).inOrder()
        assertThat(searchPlayAllList(results)).containsExactlyElementsIn(songs).inOrder()
        assertThat(searchPlayAllList(results)).hasSize(25)
    }

    @Test
    fun `search play all is empty when no song matched`() {
        val results = LocalMusicSearchResults.none("nothing")

        assertThat(searchPlayAllList(results)).isEmpty()
    }

    @Test
    fun `shuffle start index stays within bounds for seeded randoms`() {
        for (seed in 0..50) {
            assertThat(shuffleStartIndex(25, Random(seed)) in 0..24).isTrue()
        }
        assertThat(shuffleStartIndex(1, Random(42))).isEqualTo(0)
    }

    @Test
    fun `shuffle start index of an empty list is zero`() {
        assertThat(shuffleStartIndex(0, Random(42))).isEqualTo(0)
    }

    @Test
    fun `artist play all queues the artist songs verbatim`() {
        val songs = listOf(song("Come Together"), song("Something"))
        val artist = LocalArtist(key = "artist:the-beatles", name = "The Beatles", songs = songs)

        assertThat(detailPlayAllList(artist.songs)).containsExactlyElementsIn(songs).inOrder()
    }

    @Test
    fun `album play all queues the album songs verbatim`() {
        val songs = listOf(song("Come Together"), song("Something"), song("Here Comes the Sun"))
        val album =
            LocalAlbum(
                key = "album:abbey-road",
                title = "Abbey Road",
                artist = "The Beatles",
                artistKey = "artist:the-beatles",
                year = 1969,
                songs = songs,
            )

        assertThat(detailPlayAllList(album.songs)).containsExactlyElementsIn(songs).inOrder()
    }

    @Test
    fun `genre play all queues the genre songs verbatim`() {
        val songs = listOf(song("Bohemian Rhapsody"), song("Somebody to Love"))
        val genre = LocalGenre(key = "genre:rock", name = "Rock", songs = songs)

        assertThat(detailPlayAllList(genre.songs)).containsExactlyElementsIn(songs).inOrder()
        assertThat(detailPlayAllList(emptyList())).isEmpty()
    }

    private fun song(title: String): LocalSong =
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
                    folderName = "Folder",
                    path = "Music/Folder/",
                    artist = "The Beatles",
                    album = "Abbey Road",
                ),
            metadata = LocalSongMetadata(albumArtist = "The Beatles"),
        )

    private companion object {
        val IDS =
            java.util.concurrent.atomic
                .AtomicLong(1L)
    }
}
