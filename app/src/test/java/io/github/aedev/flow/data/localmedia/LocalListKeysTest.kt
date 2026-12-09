package io.github.aedev.flow.data.localmedia

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LocalListKeysTest {
    @Test
    fun `a song key follows the file, not its title or artist`() {
        val before = song(id = 7L, title = "x98oRNQ8YAY", artist = "Yazida - Topic")
        val after = song(id = 7L, title = "Sunset", artist = "Yazida")

        assertThat(LocalListKeys.song(LocalListSection.BROWSE, after))
            .isEqualTo(LocalListKeys.song(LocalListSection.BROWSE, before))
    }

    @Test
    fun `no key carries a title or display name`() {
        val library =
            LocalMusicLibrary.fromSongs(
                listOf(song(id = 1L, title = "Zebra Crossing", artist = "Quartz Moon", album = "Velvet Hours", genre = "Shoegaze")),
            )
        val keys =
            listOf(
                LocalListKeys.song(LocalListSection.BROWSE, library.songs.single()),
                LocalListKeys.artist(LocalListSection.BROWSE, library.artists.single().copy(name = "Display Only")),
                LocalListKeys.album(LocalListSection.BROWSE, library.albums.single().copy(title = "Display Only")),
                LocalListKeys.genre(LocalListSection.BROWSE, library.genres.single().copy(name = "Display Only")),
                LocalListKeys.folder(LocalListSection.BROWSE, library.folders.single().copy(name = "Display Only")),
            )

        keys.forEach { key ->
            assertThat(key).doesNotContain("Zebra Crossing")
            assertThat(key).doesNotContain("Display Only")
        }
    }

    @Test
    fun `an artist keeps its key when only the display name changes`() {
        val topic = LocalMusicLibrary.fromSongs(listOf(song(id = 1L, title = "One", artist = "Yazida - Topic"))).artists.single()
        val plain = LocalMusicLibrary.fromSongs(listOf(song(id = 2L, title = "Two", artist = "Yazida"))).artists.single()

        assertThat(LocalListKeys.artist(LocalListSection.BROWSE, topic))
            .isEqualTo(LocalListKeys.artist(LocalListSection.BROWSE, plain))
    }

    @Test
    fun `one entity in two places on the same list gets two keys`() {
        val artist = LocalMusicLibrary.fromSongs(listOf(song(id = 1L, title = "One", artist = "Yazida"))).artists.single()

        assertThat(LocalListKeys.topResult(LocalSearchTopResult.Artist(artist)))
            .isNotEqualTo(LocalListKeys.artist(LocalListSection.SEARCH, artist))
        assertThat(LocalListKeys.artist(LocalListSection.SEARCH, artist))
            .isNotEqualTo(LocalListKeys.artist(LocalListSection.BROWSE, artist))
    }

    @Test
    fun `rows of different kinds that share an identity get different keys`() {
        val shared = "same"
        val artist = LocalArtist(key = shared, name = "A", songs = emptyList())
        val genre = LocalGenre(key = shared, name = "G", songs = emptyList())
        val folder = LocalFolder(key = shared, name = "F", songs = emptyList())

        val keys =
            setOf(
                LocalListKeys.artist(LocalListSection.BROWSE, artist),
                LocalListKeys.genre(LocalListSection.BROWSE, genre),
                LocalListKeys.folder(LocalListSection.BROWSE, folder),
            )

        assertThat(keys).hasSize(3)
    }

    @Test
    fun `every row of a search result page has its own key`() {
        val library =
            LocalMusicLibrary.fromSongs(
                listOf(
                    song(id = 1L, title = "Yazida Intro", artist = "Yazida", album = "Yazida"),
                    song(id = 2L, title = "Night", artist = "Yazida", album = "Yazida"),
                    song(id = 3L, title = "Yazida Outro", artist = "Yazida - Topic", album = "Yazida"),
                ),
            )
        val results = searchLocalMusic(library, "yazida")
        val keys =
            listOfNotNull(results.topResult?.let(LocalListKeys::topResult)) +
                results.artists.map { LocalListKeys.artist(LocalListSection.SEARCH, it) } +
                results.albums.map { LocalListKeys.album(LocalListSection.SEARCH, it) } +
                results.songs.map { LocalListKeys.song(LocalListSection.SEARCH, it) }

        assertThat(results.topResult).isNotNull()
        assertThat(keys).containsNoDuplicates()
    }

    private fun song(
        id: Long,
        title: String,
        artist: String = "",
        album: String = "",
        genre: String = "",
    ): LocalSong =
        LocalSong(
            item =
                LocalMediaItem(
                    id = id,
                    isVideo = false,
                    contentUri = "",
                    title = title,
                    fileName = "$title.opus",
                    durationMs = 1_000L,
                    sizeBytes = 1L,
                    dateAddedMs = 0L,
                    folderName = "Folder",
                    path = "Music/Folder/",
                    artist = artist,
                    album = album,
                ),
            metadata = LocalSongMetadata(genre = genre),
        )
}
