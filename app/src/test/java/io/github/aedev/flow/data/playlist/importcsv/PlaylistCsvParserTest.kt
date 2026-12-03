package io.github.aedev.flow.data.playlist.importcsv

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PlaylistCsvParserTest {
    @Test
    fun `spotify export keeps quoted names and ignores blank rows`() {
        val csv =
            "\uFEFF#,Track URI,Track Name,Artist Name(s),Album Name,Duration (ms),Added By,Added At\r\n" +
                "1,spotify:track:aaa,\"Song, With Comma\",\"Fictional Band, The\",Fictional Album,123,listener,2024-01-01\r\n" +
                "\r\n" +
                "2,spotify:track:bbb,Another Song,Solo Artist,Fictional Album,200,listener,2024-01-02\r\n"

        val result = PlaylistCsvParser.parse(csv)
        check(result is PlaylistCsvRead.Read)

        assertThat(result.tracks)
            .containsExactly(
                ImportedPlaylistTrack("Song, With Comma", "Fictional Band, The", "Fictional Album"),
                ImportedPlaylistTrack("Another Song", "Solo Artist", "Fictional Album"),
            ).inOrder()
        assertThat(result.skippedRows).isEqualTo(0)
    }

    @Test
    fun `apple export normalizes isrc and skips unusable rows`() {
        val csv =
            "Name,Artist,Album,ISRC,Time\n" +
                "First Track,Example Artist,Example Album,\" isrc: us-abc-12-34567 \",3:20\n" +
                "First Track,Example Artist,Example Album,USABC1234567,3:20\n" +
                ",No Title,Example Album,,2:30\n" +
                "Second Track,Another Artist,,not-an-isrc,2:10\n"

        val result = PlaylistCsvParser.parse(csv)
        check(result is PlaylistCsvRead.Read)

        assertThat(result.tracks)
            .containsExactly(
                ImportedPlaylistTrack("First Track", "Example Artist", "Example Album", "USABC1234567"),
                ImportedPlaylistTrack("Second Track", "Another Artist", ""),
            ).inOrder()
        assertThat(result.skippedRows).isEqualTo(2)
    }

    @Test
    fun `a file without title and artist columns is not a playlist`() {
        assertThat(PlaylistCsvParser.parse("Video ID,Channel,Views\nabc,Example,10\n"))
            .isEqualTo(PlaylistCsvRead.NotAPlaylist)
    }

    @Test
    fun `a recognized header with no rows is empty`() {
        assertThat(PlaylistCsvParser.parse("Title,Artist,Album\n"))
            .isEqualTo(PlaylistCsvRead.Empty)
    }

    @Test
    fun `an oversized record reports the file as too large`() {
        assertThat(PlaylistCsvParser.parse("Title,Artist,Album\n${"x".repeat(70_000)},Artist,Album\n"))
            .isEqualTo(PlaylistCsvRead.TooLarge)
    }

    @Test
    fun `rows map to music videos with a stable id for the playlist repository`() {
        val isrcTrack = ImportedPlaylistTrack("First Track", "Example Artist", "Example Album", "USABC1234567")
        val video = isrcTrack.toVideo()

        assertThat(video.id).isEqualTo("isrc:USABC1234567")
        assertThat(video.title).isEqualTo("First Track")
        assertThat(video.channelName).isEqualTo("Example Artist")
        assertThat(video.description).isEqualTo("Example Album")
        assertThat(video.isMusic).isTrue()
        assertThat(video.tags).containsExactly("isrc:USABC1234567")

        val withoutIsrc = ImportedPlaylistTrack("Second Track", "Another Artist", "")
        assertThat(withoutIsrc.toVideo().id).isEqualTo(withoutIsrc.toVideo().id)
        assertThat(withoutIsrc.toVideo().id).startsWith("csv:")
        assertThat(listOf(isrcTrack, withoutIsrc).toVideos()).hasSize(2)
    }
}
