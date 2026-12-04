package io.github.aedev.flow.data.playlist.importcsv

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicArtist
import io.github.aedev.flow.data.music.model.MusicItemType
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

class CsvTrackMatcherTest {
    private fun result(
        id: String,
        title: String,
        artist: String,
        videoSong: Boolean = false,
        type: MusicItemType = MusicItemType.SONG,
    ) = MusicTrack(
        videoId = id,
        title = title,
        artist = artist,
        thumbnailUrl = "",
        duration = 200,
        isVideoSong = videoSong,
        artists = listOf(MusicArtist(artist)),
        itemType = type,
    )

    @Test
    fun `the album track wins over its video and a cover`() {
        val row = ImportedPlaylistTrack("Café Noir", "Fictional Band, Guest", "Album")
        val picked =
            CsvTrackMatcher.bestMatch(
                row,
                listOf(
                    result("cover", "Cafe Noir", "Someone Else"),
                    result("video", "Café Noir (Official Video)", "Fictional Band", videoSong = true),
                    result("track", "Cafe Noir", "Fictional Band"),
                ),
            )
        assertThat(picked?.videoId).isEqualTo("track")
    }

    @Test
    fun `no result is taken when neither title nor artist line up`() {
        val row = ImportedPlaylistTrack("Quiet Hours", "Example Artist", "")
        val picked =
            CsvTrackMatcher.bestMatch(
                row,
                listOf(
                    result("a", "Loud Hours", "Example Artist"),
                    result("b", "Quiet Hours", "Other Artist"),
                    result("c", "Quiet Hours", "Example Artist", type = MusicItemType.ALBUM),
                ),
            )
        assertThat(picked).isNull()
    }

    @Test
    fun `a match becomes a playable music row`() {
        val video = result("abc123", "Song", "Artist").toImportedVideo()
        assertThat(video.id).isEqualTo("abc123")
        assertThat(video.isMusic).isTrue()
    }
}
