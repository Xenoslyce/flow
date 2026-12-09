package io.github.aedev.flow.data.localmedia

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LocalMusicSearchTest {
    private val library =
        LocalMusicLibrary.fromSongs(
            listOf(
                song(title = "Come Together", artist = "The Beatles", album = "Abbey Road", year = 1969),
                song(title = "Something", artist = "The Beatles", album = "Abbey Road", year = 1969),
                song(title = "Bohemian Rhapsody", artist = "Queen", album = "Greatest Hits", year = 1981),
                song(title = "Ámbar", artist = "José", album = "Sol", year = 2020),
                song(title = "夜に駆ける", artist = "YOASOBI", album = "The Book", year = 2019),
            ),
        )

    @Test
    fun `rank is exact then prefix then word prefix then substring`() {
        assertThat(localMatchRank("queen", listOf("Queen"))).isEqualTo(0)
        assertThat(localMatchRank("que", listOf("Queen"))).isEqualTo(1)
        assertThat(localMatchRank("beat", listOf("The Beatles"))).isEqualTo(2)
        assertThat(localMatchRank("haps", listOf("Bohemian Rhapsody"))).isEqualTo(3)
        assertThat(localMatchRank("missing", listOf("Queen"))).isNull()
    }

    @Test
    fun `artist results include an album title match`() {
        val results = searchLocalMusic(library, "Abbey")

        assertThat(results.artists.map { it.name }).contains("The Beatles")
        assertThat(results.albums.map { it.title }).contains("Abbey Road")
        assertThat(results.songs.map { it.title }).containsExactly("Come Together", "Something")
    }

    @Test
    fun `an album matches by title or album artist`() {
        val byTitle = searchLocalMusic(library, "Greatest Hits")
        val byArtist = searchLocalMusic(library, "Queen")

        assertThat(byTitle.albums.map { it.title }).contains("Greatest Hits")
        assertThat(byArtist.albums.map { it.title }).contains("Greatest Hits")
        assertThat(byArtist.topResult).isInstanceOf(LocalSearchTopResult.Artist::class.java)
    }

    @Test
    fun `top result is the best artist or album not a song`() {
        val exactArtist = searchLocalMusic(library, "Queen")
        val exactAlbum = searchLocalMusic(library, "Sol")

        assertThat(exactArtist.topResult).isInstanceOf(LocalSearchTopResult.Artist::class.java)
        assertThat((exactArtist.topResult as LocalSearchTopResult.Artist).artist.name).isEqualTo("Queen")
        assertThat(exactAlbum.topResult).isInstanceOf(LocalSearchTopResult.Album::class.java)
        assertThat((exactAlbum.topResult as LocalSearchTopResult.Album).album.title).isEqualTo("Sol")
    }

    @Test
    fun `accented and non Latin queries match folded names`() {
        assertThat(searchLocalMusic(library, "ambar").songs.map { it.title }).contains("Ámbar")
        assertThat(searchLocalMusic(library, "jose").artists.map { it.name }).contains("José")
        assertThat(searchLocalMusic(library, "夜").songs.map { it.title }).contains("夜に駆ける")
    }

    @Test
    fun `a song matches its file name even when its title does not`() {
        val song = song(title = "Display", artist = "Artist", album = "Album", fileName = "hidden-file.flac")
        val results = searchLocalMusic(LocalMusicLibrary.fromSongs(listOf(song)), "hidden")

        assertThat(results.songs.map { it.item }).containsExactly(song.item)
    }

    @Test
    fun `same-title albums tie by year then title`() {
        val older = song(title = "One", artist = "A", album = "Hits", year = 1999)
        val newer = song(title = "Two", artist = "B", album = "Hits", year = 2020)
        val results = searchLocalMusic(LocalMusicLibrary.fromSongs(listOf(newer, older)), "Hits")

        assertThat(results.albums.map { it.year }).containsExactly(1999, 2020).inOrder()
    }

    @Test
    fun `blank query and no matches return no groups`() {
        assertThat(searchLocalMusic(library, "  ").isEmpty).isTrue()
        assertThat(searchLocalMusic(library, "nothing here").isEmpty).isTrue()
    }

    @Test
    fun `songs are grouped after artists and albums`() {
        val results = searchLocalMusic(library, "The Beatles")

        assertThat(results.artists).isNotEmpty()
        assertThat(results.songs).hasSize(2)
        assertThat(results.topResult).isNotNull()
        assertThat(results.isEmpty).isFalse()
    }

    private fun song(
        title: String,
        artist: String,
        album: String,
        fileName: String = "$title.flac",
        year: Int? = null,
    ): LocalSong =
        LocalSong(
            item =
                LocalMediaItem(
                    id = IDS.getAndIncrement(),
                    isVideo = false,
                    contentUri = "",
                    title = title,
                    fileName = fileName,
                    durationMs = 1_000L,
                    sizeBytes = 1L,
                    dateAddedMs = 0L,
                    folderName = "Folder",
                    path = "Music/Folder/",
                    artist = artist,
                    album = album,
                ),
            metadata = LocalSongMetadata(albumArtist = artist, year = year),
        )

    private companion object {
        val IDS =
            java.util.concurrent.atomic
                .AtomicLong(1L)
    }
}
