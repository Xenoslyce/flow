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
    fun `two untagged folders make one unknown artist and two unknown albums`() {
        val library =
            LocalMusicLibrary.fromSongs(
                listOf(
                    song(title = "One", fileName = "one.flac", folderName = "Folder A", path = "A/"),
                    song(title = "Two", fileName = "two.flac", folderName = "Folder B", path = "B/"),
                ),
            )

        assertThat(library.artists).hasSize(1)
        assertThat(library.albums).hasSize(2)
        assertThat(library.albums.map { it.title }).containsExactly("Unknown album", "Unknown album")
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
        assertThat(localAlbumIdentity("A", "Greatest Hits", "Music/Folder/"))
            .isNotEqualTo(localAlbumIdentity("B", "Greatest Hits", "Music/Folder/"))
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
        assertThat(library.songsByAlbum(localAlbumIdentity("A", "First", "Music/Folder/"))).hasSize(1)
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
    fun `an album with no album artist stays one album however many guests each track credits`() {
        val folder = "Music/Mach Hommy/RICHAXX/"
        val library =
            LocalMusicLibrary.fromSongs(
                listOf(
                    song(title = "One", album = "#RICHAXXHAITIAN", path = folder, credits = listOf("Mach Hommy")),
                    song(title = "Two", album = "#RICHAXXHAITIAN", path = folder, credits = listOf("Mach Hommy", "Westside Gunn")),
                    song(title = "Three", album = "#RICHAXXHAITIAN", path = folder, artist = "Mach Hommy, Tha God Fahim"),
                ),
            )

        val album = library.albums.single()
        assertThat(album.title).isEqualTo("#RICHAXXHAITIAN")
        assertThat(album.artist).isEqualTo("Mach Hommy")
        assertThat(album.songs.map { it.displayArtist }).contains("Mach Hommy, Westside Gunn")
        assertThat(library.songsByArtist(localArtistKey("Mach Hommy"))).hasSize(2)
        assertThat(library.songsByArtist(localArtistKey("Westside Gunn"))).hasSize(1)
        assertThat(library.multiCreditSongs).isEqualTo(1)
    }

    @Test
    fun `the same album title in two folders stays two albums without an album artist`() {
        val library =
            LocalMusicLibrary.fromSongs(
                listOf(
                    song(title = "One", artist = "A", album = "Demo", path = "Music/A/"),
                    song(title = "Two", artist = "B", album = "Demo", path = "Music/B/"),
                ),
            )

        assertThat(library.albums).hasSize(2)
    }

    @Test
    fun `the same album in two folders is one album when its album artist matches`() {
        val library =
            LocalMusicLibrary.fromSongs(
                listOf(
                    song(title = "One", artist = "A", album = "Demo", albumArtist = "A", path = "Music/A/"),
                    song(title = "Two", artist = "A feat. B", album = "Demo", albumArtist = "a", path = "Downloads/"),
                ),
            )

        assertThat(library.albums.single().songCount).isEqualTo(2)
    }

    @Test
    fun `a track missing its album artist joins the album its folder mates name`() {
        val library =
            LocalMusicLibrary.fromSongs(
                listOf(
                    song(title = "One", artist = "X", album = "Album", albumArtist = "X", track = 1),
                    song(title = "Two", artist = "Guest", album = "Album", track = 2),
                ),
            )

        assertThat(
            library.albums
                .single()
                .songs
                .map { it.title },
        ).containsExactly("One", "Two").inOrder()
        assertThat(library.joinedAlbumSongs).isEqualTo(1)
    }

    @Test
    fun `two spellings of one artist show one name everywhere`() {
        val library =
            LocalMusicLibrary.fromSongs(
                listOf(
                    song(title = "One", artist = "Tyler the Creator", album = "Igor", path = "Music/Igor/"),
                    song(title = "Two", artist = "Tyler the Creator", album = "Igor", path = "Music/Igor/"),
                    song(title = "Three", artist = "Tyler, The Creator", album = "Flower Boy", path = "Music/Flower Boy/"),
                ),
            )

        assertThat(library.artists.single().name).isEqualTo("Tyler, The Creator")
        assertThat(library.songs.map { it.displayArtist }.distinct()).containsExactly("Tyler, The Creator")
        assertThat(library.albums.map { it.artist }.distinct()).containsExactly("Tyler, The Creator")
        assertThat(
            library.names.conflicts
                .single()
                .key,
        ).isEqualTo(localArtistKey("Tyler the Creator"))
    }

    @Test
    fun `a pinned spelling replaces the proposed one`() {
        val songs =
            listOf(
                song(title = "One", artist = "Tyler the Creator", album = "Igor"),
                song(title = "Two", artist = "Tyler, The Creator", album = "Igor"),
            )

        val library = LocalMusicLibrary.fromSongs(songs, mapOf(localArtistKey("Tyler the Creator") to "Tyler the Creator"))

        assertThat(library.artists.single().name).isEqualTo("Tyler the Creator")
        assertThat(library.songs.map { it.displayArtist }.distinct()).containsExactly("Tyler the Creator")
    }

    @Test
    fun `a topic channel artist joins the artist and is counted as an artist channel`() {
        val library =
            LocalMusicLibrary.fromSongs(
                listOf(
                    song(title = "One", artist = "Mach Hommy - Topic", album = "A"),
                    song(title = "Two", artist = "Mach Hommy", album = "A"),
                ),
            )

        assertThat(library.artists.single().name).isEqualTo("Mach Hommy")
        assertThat(library.songs.map { it.displayArtist }.distinct()).containsExactly("Mach Hommy")
        assertThat(library.artistSourceCounts)
            .containsExactly(LocalArtistSource.TAG, 1, LocalArtistSource.ARTIST_CHANNEL, 1)
        assertThat(library.names.conflicts).isEmpty()
    }

    @Test
    fun `a fan channel standing in for an artist is marked unverified`() {
        val song = song(title = "One", album = "A", credits = listOf("Lyrics Vault"), artistSource = LocalArtistSource.CHANNEL)

        assertThat(song.artistSource).isEqualTo(LocalArtistSource.CHANNEL)
        assertThat(song.displayArtist).isEqualTo("Lyrics Vault")
    }

    @Test
    fun `a file name title keeps a dot that is not an audio extension`() {
        assertThat(localSongTitle(song(title = "", fileName = "Mr. Brightside").item).title).isEqualTo("Mr. Brightside")
        assertThat(localSongTitle(song(title = "", fileName = "Mr. Brightside.flac").item).title).isEqualTo("Mr. Brightside")
        assertThat(localSongTitle(song(title = "Live.mp3", fileName = "x.mp3").item).title).isEqualTo("Live.mp3")
    }

    @Test
    fun `an eleven letter word stays a title`() {
        assertThat(song(title = "Butterflies").title).isEqualTo("Butterflies")
        assertThat(song(title = "Butterflies").rawIdentifier).isNull()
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

    @Test
    fun `songs on a tagged album share the album's artwork`() {
        val library =
            LocalMusicLibrary.fromSongs(
                listOf(
                    song(title = "One", artist = "Abba", album = "Arrival", track = 1, artworkUri = "content://a/1"),
                    song(title = "Two", artist = "Abba", album = "Arrival", track = 2, artworkUri = "content://a/2"),
                ),
            )

        val keys = library.songs.map { it.artwork?.key }.distinct()

        assertThat(keys).hasSize(1)
        assertThat(library.songs.first().artwork).isEqualTo(library.albums.single().artwork)
        assertThat(
            library.albums
                .single()
                .artwork
                ?.uris,
        ).containsExactly("content://a/1", "content://a/2").inOrder()
    }

    @Test
    fun `untagged songs filed under their folder's name keep their own artwork`() {
        val library =
            LocalMusicLibrary.fromSongs(
                listOf(
                    song(title = "One", album = "Folder", artworkUri = "content://a/1"),
                    song(title = "Two", album = "Folder", artworkUri = "content://a/2"),
                ),
            )

        val artworks = library.songs.map { it.artwork }

        assertThat(artworks.map { it?.key }.distinct()).hasSize(2)
        assertThat(artworks.map { it?.uris }).containsExactly(listOf("content://a/1"), listOf("content://a/2"))
    }

    @Test
    fun `an artist shows its first song's artwork`() {
        val library =
            LocalMusicLibrary.fromSongs(
                listOf(
                    song(title = "Bare", artist = "Abba", album = "Folder"),
                    song(title = "Covered", artist = "Abba", album = "Arrival", artworkUri = "content://a/2"),
                ),
            )

        val artist = library.artists.single()

        assertThat(artist.artwork).isEqualTo(artist.songs.firstNotNullOf { it.artwork })
        assertThat(
            library
                .artworkOf(
                    library.songs
                        .single { it.title == "Covered" }
                        .item.id,
                )?.uris,
        ).containsExactly("content://a/2")
    }

    @Test
    fun `a song's track is the one its file maps to, made once`() {
        val song = LocalMusicLibrary.fromSongs(listOf(song(title = "", fileName = "Abba - Waterloo.flac", artist = "Abba"))).songs.single()

        assertThat(song.track).isEqualTo(song.item.toMusicTrack())
        assertThat(song.track.title).isEqualTo("Waterloo")
        assertThat(song.track).isSameInstanceAs(song.track)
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
        credits: List<String> = emptyList(),
        artistSource: LocalArtistSource? = null,
        artworkUri: String? = null,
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
                    artworkUri = artworkUri,
                ),
            metadata =
                LocalSongMetadata(
                    albumArtist = albumArtist,
                    genre = genre,
                    year = year,
                    credits = credits,
                    artistSource = artistSource,
                ),
        )

    private companion object {
        val IDS =
            java.util.concurrent.atomic
                .AtomicLong(1L)
    }
}
