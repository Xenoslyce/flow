package io.github.aedev.flow.data.localmedia

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LocalMusicLibraryTest {
    @Test
    fun `missing tags use unknown buckets and never the folder name`() {
        val song =
            song(
                title = "",
                fileName = "mystery.flac",
                artist = "",
                album = "",
                folderName = "Drake",
                path = "Music/Drake/",
            )

        val library = LocalMusicLibrary.fromSongs(listOf(song))
        val derived = library.songs.single()

        assertThat(derived.title).isEqualTo("mystery")
        assertThat(derived.displayArtist).isEqualTo("Unknown artist")
        assertThat(derived.album).isEqualTo("Unknown album")
        assertThat(derived.displaySubtitle).isEqualTo("Unknown artist • Unknown album")
        assertThat(library.artists.single().name).isEqualTo("Unknown artist")
        assertThat(library.albums.single().title).isEqualTo("Unknown album")
        assertThat(library.folders.single().name).isEqualTo("Drake")
    }

    @Test
    fun `two untagged folders still make one unknown artist and one unknown album`() {
        val library =
            LocalMusicLibrary.fromSongs(
                listOf(
                    song(title = "One", fileName = "one.flac", folderName = "Folder A", path = "A/"),
                    song(title = "Two", fileName = "two.flac", folderName = "Folder B", path = "B/"),
                ),
            )

        assertThat(library.artists).hasSize(1)
        assertThat(library.albums).hasSize(1)
        assertThat(library.artists.single().songCount).isEqualTo(2)
    }

    @Test
    fun `identical artist and album render once`() {
        val derived = song(title = "Song", artist = "Same", album = "Same")

        assertThat(derived.displaySubtitle).isEqualTo("Same")
    }

    @Test
    fun `raw video stream and copy identifiers never become titles`() {
        val youtube = song(title = "dQw4w9WgXcQ", fileName = "dQw4w9WgXcQ.mp3")
        val stream = song(title = "stream-12345", fileName = "stream-12345.mp3", track = 2)
        val copy = song(title = "copy_deadbeef", fileName = "copy_deadbeef.mp3")

        assertThat(youtube.title).isEqualTo("Unknown title")
        assertThat(youtube.rawIdentifier).isEqualTo("dQw4w9WgXcQ")
        assertThat(stream.title).isEqualTo("Track 2")
        assertThat(stream.rawIdentifier).isEqualTo("stream-12345")
        assertThat(copy.title).isEqualTo("Unknown title")
        assertThat(copy.rawIdentifier).isEqualTo("copy_deadbeef")
        assertThat(isRawLocalIdentifier("Normal Song")).isFalse()
    }

    @Test
    fun `a human file name beats an id-shaped embedded title`() {
        val resolved =
            localSongTitle(
                song(
                    title = "dQw4w9WgXcQ",
                    fileName = "Artist - Real Song.mp3",
                    track = 3,
                ).item,
            )

        assertThat(resolved.title).isEqualTo("Real Song")
        assertThat(resolved.rawIdentifier).isEqualTo("dQw4w9WgXcQ")
    }

    @Test
    fun `title chain uses Artist - Title and then the file stem`() {
        assertThat(localSongTitle(song(title = "", fileName = "Artist - Filename Song.mp3").item).title)
            .isEqualTo("Filename Song")
        assertThat(localSongTitle(song(title = "", fileName = "Only A Stem.flac").item).title)
            .isEqualTo("Only A Stem")
        assertThat(localSongTitle(song(title = "", fileName = ".mp3").item).title)
            .isEqualTo("Unknown title")
    }

    @Test
    fun `a compilation groups under its album artist and keeps each track artist`() {
        val songs =
            listOf(
                song(title = "A1", artist = "Artist A", album = "Now", track = 1001, albumArtist = "Various Artists"),
                song(title = "A2", artist = "Artist B", album = "Now", track = 1002, albumArtist = "Various Artists"),
                song(title = "A3", artist = "Artist C", album = "Now", track = 2001, albumArtist = "Various Artists"),
            )

        val library = LocalMusicLibrary.fromSongs(songs)
        val album = library.albums.single()

        assertThat(album.isCompilation).isTrue()
        assertThat(album.artist).isEqualTo("Various Artists")
        assertThat(album.songCount).isEqualTo(3)
        assertThat(album.songs.map { it.displayArtist }).containsExactly("Artist A", "Artist B", "Artist C")
        assertThat(library.songsByArtist(localArtistKey("Various Artists"))).hasSize(3)
        assertThat(library.songsByArtist(localArtistKey("Artist A"))).hasSize(1)
    }

    @Test
    fun `two albums with the same title stay separate by album artist`() {
        val library =
            LocalMusicLibrary.fromSongs(
                listOf(
                    song(title = "One", artist = "A", album = "Greatest Hits", albumArtist = "A"),
                    song(title = "Two", artist = "B", album = "Greatest Hits", albumArtist = "B"),
                ),
            )

        assertThat(library.albums).hasSize(2)
        assertThat(library.albums.map { it.artist }).containsExactly("A", "B")
        assertThat(localAlbumKey("A", "Greatest Hits")).isNotEqualTo(localAlbumKey("B", "Greatest Hits"))
    }

    @Test
    fun `album order is disc then track then untagged by file name`() {
        val tracks =
            listOf(
                song(title = "Tagged 2", fileName = "b.flac", track = 1002),
                song(title = "Untagged Z", fileName = "z.flac"),
                song(title = "Disc 2", fileName = "c.flac", track = 2001),
                song(title = "Tagged 1", fileName = "a.flac", track = 1001),
                song(title = "Untagged A", fileName = "a.flac"),
            )

        val album = LocalMusicLibrary.fromSongs(tracks).albums.single()

        assertThat(album.songs.map { it.title })
            .containsExactly("Tagged 1", "Tagged 2", "Disc 2", "Untagged A", "Untagged Z")
            .inOrder()
    }

    @Test
    fun `artist sorting folds accents articles and non Latin names`() {
        val library =
            LocalMusicLibrary.fromSongs(
                listOf(
                    song(title = "1", artist = "Zebra", albumArtist = "Zebra", album = "One"),
                    song(title = "2", artist = "The Beatles", albumArtist = "The Beatles", album = "Two"),
                    song(title = "3", artist = "Ábaco", albumArtist = "Ábaco", album = "Three"),
                    song(title = "4", artist = "日本", albumArtist = "日本", album = "Four"),
                ),
            )

        assertThat(library.artists.map { it.name })
            .containsExactly("Ábaco", "The Beatles", "Zebra", "日本")
            .inOrder()
    }

    @Test
    fun `album artist is the identity while the track keeps its display artist`() {
        val song =
            song(
                title = "Track",
                artist = "Featured Artist",
                album = "Album",
                albumArtist = "Album Artist",
            )

        assertThat(song.displayArtist).isEqualTo("Featured Artist")
        assertThat(song.effectiveArtist).isEqualTo("Album Artist")
        assertThat(song.artistKey).isEqualTo(localArtistKey("Album Artist"))
        assertThat(song.displayArtistKey).isEqualTo(localArtistKey("Featured Artist"))
    }

    @Test
    fun `lookups return songs and albums by their keys`() {
        val library =
            LocalMusicLibrary.fromSongs(
                listOf(
                    song(title = "One", artist = "A", album = "First", albumArtist = "A"),
                    song(title = "Two", artist = "A", album = "Second", albumArtist = "A"),
                    song(title = "Three", artist = "B", album = "First", albumArtist = "B"),
                ),
            )

        assertThat(library.songsByArtist(localArtistKey("A"))).hasSize(2)
        assertThat(library.albumsByArtist(localArtistKey("A"))).hasSize(2)
        assertThat(library.songsByAlbum(localAlbumKey("A", "First"))).hasSize(1)
        assertThat(library.artist(localArtistKey("B"))).isNotNull()
    }

    @Test
    fun `genre and folder counts are derived without changing artist identity`() {
        val library =
            LocalMusicLibrary.fromSongs(
                listOf(
                    song(title = "One", artist = "", album = "", genre = "Jazz", folderName = "Folder"),
                    song(title = "Two", artist = "", album = "", genre = "Jazz", folderName = "Folder"),
                    song(title = "Three", artist = "", album = "", genre = "", folderName = "Other", path = "Music/Other/"),
                ),
            )

        assertThat(library.genres.first { it.name == "Jazz" }.songCount).isEqualTo(2)
        assertThat(library.genres.last().name).isEqualTo("Unknown genre")
        assertThat(library.folders.first { it.name == "Folder" }.songCount).isEqualTo(2)
        assertThat(library.artists).hasSize(1)
    }

    @Test
    fun `file extensions map to their audio containers`() {
        val expected =
            mapOf(
                "a.mp3" to LocalAudioContainer.MP3,
                "a.m4a" to LocalAudioContainer.M4A,
                "a.mp4" to LocalAudioContainer.MP4,
                "a.flac" to LocalAudioContainer.FLAC,
                "a.ogg" to LocalAudioContainer.OGG,
                "a.opus" to LocalAudioContainer.OPUS,
                "a.wav" to LocalAudioContainer.WAV,
                "a.webm" to LocalAudioContainer.WEBM,
                "a.aiff" to LocalAudioContainer.AIFF,
                "a.bin" to LocalAudioContainer.UNKNOWN,
            )

        expected.forEach { (name, container) ->
            assertThat(localAudioContainer(name)).isEqualTo(container)
        }
    }

    private fun song(
        title: String,
        fileName: String = "song.flac",
        artist: String = "",
        album: String = "",
        track: Int = 0,
        folderName: String = "Folder",
        path: String = "Music/Folder/",
        albumArtist: String = "",
        genre: String = "",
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
                    folderName = folderName,
                    path = path,
                    artist = artist,
                    album = album,
                    track = track,
                ),
            metadata = LocalSongMetadata(albumArtist = albumArtist, genre = genre, year = year),
        )

    private companion object {
        val IDS =
            java.util.concurrent.atomic
                .AtomicLong(1L)
    }
}
