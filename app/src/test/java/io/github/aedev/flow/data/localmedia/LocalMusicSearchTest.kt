package io.github.aedev.flow.data.localmedia

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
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

    @Test
    fun `a later word start beats a substring found earlier in the same field`() {
        assertThat(localMatchRank("ban", listOf("Urban Band"))).isEqualTo(2)
        assertThat(localMatchRank("ban", listOf("Urban"))).isEqualTo(3)
        assertThat(localMatchRank("remix", listOf("Song (Remix)"))).isEqualTo(2)
        assertThat(localMatchRank("feat", listOf("Song-feat. Someone"))).isEqualTo(2)
    }

    @Test
    fun `songs rank by match, then album year with undated last, then title`() {
        val songs =
            LocalMusicLibrary.fromSongs(
                listOf(
                    song(title = "Glove", artist = "Ann", album = "Hands", year = 1950),
                    song(title = "Love Story", artist = "Gus", album = "Nineties Two", year = 1990),
                    song(title = "Love Again", artist = "Cal", album = "Undated"),
                    song(title = "Love Song", artist = "Bea", album = "Nineties", year = 1990),
                    song(title = "Big Love", artist = "Fay", album = "Eighties", year = 1987),
                    song(title = "Love Me Do", artist = "Dee", album = "Sixties", year = 1963),
                    song(title = "Love", artist = "Eve", album = "Recent", year = 2020),
                ),
            )

        assertThat(searchLocalMusic(songs, "love").songs.map { it.title })
            .containsExactly("Love", "Love Me Do", "Love Song", "Love Story", "Love Again", "Big Love", "Glove")
            .inOrder()
    }

    @Test
    fun `several words match across fields only when no field holds the whole query`() {
        val acrossFields = searchLocalMusic(library, "queen bohemian")
        assertThat(acrossFields.songs.map { it.title }).containsExactly("Bohemian Rhapsody")
        assertThat(acrossFields.topResult).isNull()

        assertThat(searchLocalMusic(library, "beatles something").songs.map { it.title }).containsExactly("Something")
        assertThat(searchLocalMusic(library, "queen nothing").isEmpty).isTrue()
    }

    @Test
    fun `each section is capped until the viewer opens it in full`() {
        val big =
            LocalMusicLibrary.fromSongs(
                (1..25).map { n -> song(title = "Cap Song $n", artist = "Cap Artist $n", album = "Cap Album $n") },
            )

        val results = searchLocalMusic(big, "cap")

        LocalSearchGroup.entries.forEach { group ->
            assertThat(results.total(group)).isEqualTo(25)
            assertThat(results.hasMore(group)).isTrue()
        }
        assertThat(results.shownArtists(expanded = false)).hasSize(5)
        assertThat(results.shownAlbums(expanded = false)).hasSize(5)
        assertThat(results.shownSongs(expanded = false)).hasSize(20)
        assertThat(results.shownSongs(expanded = true)).hasSize(25)
        assertThat(searchLocalMusic(library, "queen").hasMore(LocalSearchGroup.SONGS)).isFalse()
    }

    @Test
    fun `phase covers idle, loading, empty, populated and error`() {
        val queen = LocalSearchState("queen", searchLocalMusic(library, "queen"))
        val none = LocalSearchState("zzz", LocalMusicSearchResults.none("zzz"))

        assertThat(LocalSearchState().phase("", libraryFailed = false)).isEqualTo(LocalSearchPhase.IDLE)
        assertThat(LocalSearchState().phase("q", libraryFailed = false)).isEqualTo(LocalSearchPhase.LOADING)
        assertThat(queen.phase("queen", libraryFailed = true)).isEqualTo(LocalSearchPhase.ERROR)
        assertThat(queen.phase("queen ", libraryFailed = false)).isEqualTo(LocalSearchPhase.POPULATED)
        // Rows already showing stay up while the next query settles.
        assertThat(queen.phase("queens", libraryFailed = false)).isEqualTo(LocalSearchPhase.POPULATED)
        assertThat(none.phase("zzz", libraryFailed = false)).isEqualTo(LocalSearchPhase.EMPTY)
        assertThat(none.phase("zzzz", libraryFailed = false)).isEqualTo(LocalSearchPhase.LOADING)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `typing settles once, drops repeats and clears at once`() =
        runTest {
            val queries = MutableStateFlow("")
            localSearchStates(flowOf(library), queries, debounceMs = 280L).test {
                assertThat(awaitItem()).isEqualTo(LocalSearchState())

                queries.value = "q"
                queries.value = "qu"
                queries.value = "que"
                advanceTimeBy(279L)
                expectNoEvents()
                advanceTimeBy(2L)
                val settled = awaitItem()
                assertThat(settled.query).isEqualTo("que")
                assertThat(settled.results?.artists?.map { it.name }).containsExactly("Queen")

                queries.value = "que "
                advanceTimeBy(1_000L)
                expectNoEvents()

                queries.value = ""
                assertThat(awaitItem()).isEqualTo(LocalSearchState())
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `a new library reruns the settled query`() =
        runTest {
            val libraries = MutableStateFlow(library)
            val queries = MutableStateFlow("queen")
            localSearchStates(libraries, queries, debounceMs = 280L).test {
                assertThat(awaitItem().results?.artists?.map { it.name }).containsExactly("Queen")

                libraries.value =
                    LocalMusicLibrary.fromSongs(listOf(song(title = "Killer Queen", artist = "Queen", album = "Sheer Heart Attack")))
                assertThat(awaitItem().results?.songs?.map { it.title }).containsExactly("Killer Queen")
            }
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
