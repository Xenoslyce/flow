package io.github.aedev.flow.ui.screens.music.collection

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.LikedVideoInfo
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

class LikedMusicTracksTest {
    @Test
    fun `songs keep the like order and use the richer favorite when there is one`() {
        val liked =
            listOf(
                LikedVideoInfo("b", "Song B", "tb", "Artist B", likedAt = 2L, isMusic = true, durationSeconds = 180),
                LikedVideoInfo("a", "Song A", "ta", "Artist A", likedAt = 1L, isMusic = true),
            )
        val favorite =
            MusicTrack(videoId = "a", title = "Song A", artist = "Artist A", thumbnailUrl = "ta", duration = 200, album = "Album")

        val tracks = likedMusicTracks(liked, listOf(favorite))

        assertThat(tracks.map { it.videoId }).containsExactly("b", "a").inOrder()
        assertThat(tracks[0].duration).isEqualTo(180)
        assertThat(tracks[1].album).isEqualTo("Album")
    }

    @Test
    fun `a favorite with no title does not hide the like's title`() {
        val liked = listOf(LikedVideoInfo("a", "Song A", "ta", "Artist A", likedAt = 1L, isMusic = true))
        val favorite = MusicTrack(videoId = "a", title = "", artist = "Artist A", thumbnailUrl = "ta", duration = 200, album = "Album")

        val tracks = likedMusicTracks(liked, listOf(favorite))

        assertThat(tracks.single().title).isEqualTo("Song A")
    }

    @Test
    fun `a downloaded song fills what its like lacks and keeps what it has`() {
        val liked =
            listOf(
                LikedVideoInfo("a", "Unknown Title", "ta", "Unknown Channel", likedAt = 2L, isMusic = true),
                LikedVideoInfo("b", "Song B", "tb", "Artist B", likedAt = 1L, isMusic = true),
            )
        val downloaded =
            mapOf(
                "a" to MusicTrack(videoId = "a", title = "Real A", artist = "Real Artist", thumbnailUrl = "", duration = 210),
                "b" to MusicTrack(videoId = "b", title = "Other B", artist = "Other Artist", thumbnailUrl = "", duration = 99),
            )

        val tracks = likedMusicTracks(liked, emptyList(), downloaded)

        assertThat(tracks[0].title).isEqualTo("Real A")
        assertThat(tracks[0].artist).isEqualTo("Real Artist")
        assertThat(tracks[0].duration).isEqualTo(210)
        assertThat(tracks[1].title).isEqualTo("Song B")
        assertThat(tracks[1].artist).isEqualTo("Artist B")
    }
}
