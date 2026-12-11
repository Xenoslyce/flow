package io.github.aedev.flow.ui.components.music.sheet

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.LocalMusicLibrary
import io.github.aedev.flow.data.localmedia.LocalSong
import io.github.aedev.flow.data.localmedia.LocalSongMetadata
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.pages.SourcePage
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import org.junit.Test

class SongSourcePagesTest {
    @Test
    fun `a Bandcamp song goes to its band and its release`() {
        val song = track(ExternalMusicIds.bandcamp(11L, 22L), artist = "Band", album = "Record")

        val pages = webSongPages(song)

        assertThat(pages?.artists?.map { it.id }).containsExactly(SourcePage.BandcampArtist(11L).id)
        assertThat(SourcePage.parse(pages?.albumId)).isEqualTo(SourcePage.BandcampSongRelease(song.videoId))
        assertThat(pages?.albumTitle).isEqualTo("Record")
    }

    @Test
    fun `a Bandcamp track released on its own has no album to go to`() {
        val pages = webSongPages(track(ExternalMusicIds.bandcamp(11L, 22L), artist = "Band"))

        assertThat(pages?.artists).hasSize(1)
        assertThat(pages?.albumId).isNull()
    }

    @Test
    fun `a SoundCloud song goes to the account in its address`() {
        val song = track(ExternalMusicIds.soundCloud(5L), artist = "Someone", url = "https://soundcloud.com/someone/a-song")

        val pages = webSongPages(song)

        assertThat(pages?.artists?.map { it.id })
            .containsExactly(SourcePage.SoundCloudArtist("https://soundcloud.com/someone").id)
    }

    @Test
    fun `a YouTube song has no source pages`() {
        assertThat(webSongPages(track("dQw4w9WgXcQ", artist = "Artist"))).isNull()
    }

    @Test
    fun `a device file goes to its artist and its tagged album`() {
        val library = LocalMusicLibrary.fromSongs(listOf(song(id = 7L, artist = "Artist", album = "Record")))

        val pages = deviceSongPages(library, 7L)

        assertThat(pages?.artists?.map { it.name }).containsExactly("Artist")
        assertThat(pages?.artists?.map { SourcePage.parse(it.id) is SourcePage.DeviceArtist }).containsExactly(true)
        assertThat(SourcePage.parse(pages?.albumId)).isInstanceOf(SourcePage.DeviceAlbum::class.java)
        assertThat(pages?.albumTitle).isEqualTo("Record")
    }

    @Test
    fun `a device file with no album tag has no album to go to`() {
        val library = LocalMusicLibrary.fromSongs(listOf(song(id = 7L, artist = "Artist", album = "")))

        assertThat(deviceSongPages(library, 7L)?.albumId).isNull()
    }

    @Test
    fun `a file missing from the library has no pages`() {
        val library = LocalMusicLibrary.fromSongs(listOf(song(id = 7L, artist = "Artist", album = "Record")))

        assertThat(deviceSongPages(library, 8L)).isNull()
    }

    private fun track(
        id: String,
        artist: String,
        album: String = "",
        url: String = "",
    ) = MusicTrack(videoId = id, title = "Song", artist = artist, thumbnailUrl = "", duration = 0, sourceUrl = url, album = album)

    private fun song(
        id: Long,
        artist: String,
        album: String,
    ): LocalSong =
        LocalSong(
            item =
                LocalMediaItem(
                    id = id,
                    isVideo = false,
                    contentUri = "",
                    title = "Song",
                    fileName = "Song.flac",
                    durationMs = 1_000L,
                    sizeBytes = 1L,
                    dateAddedMs = 0L,
                    folderName = "Folder",
                    path = "Music/Folder/",
                    artist = artist,
                    album = album,
                ),
            metadata = LocalSongMetadata(albumArtist = artist),
        )
}
