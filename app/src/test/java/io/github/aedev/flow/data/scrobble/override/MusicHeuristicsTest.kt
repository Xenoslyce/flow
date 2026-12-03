package io.github.aedev.flow.data.scrobble.override

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import org.junit.Test

class MusicHeuristicsTest {
    private fun video(
        id: String = "v1",
        title: String = "A normal video",
        channel: String = "Some Channel",
        isMusic: Boolean = false,
        category: String? = null,
        isShort: Boolean = false,
        isLive: Boolean = false,
    ) = Video(
        id = id,
        title = title,
        channelName = channel,
        channelId = "c1",
        thumbnailUrl = "",
        duration = 180,
        viewCount = 100,
        uploadDate = "1 week ago",
        isMusic = isMusic,
        category = category,
        isShort = isShort,
        isLive = isLive,
    )

    @Test
    fun `an ordinary video is not detected as music`() {
        assertThat(MusicHeuristics.looksLikeMusicVideo(video())).isFalse()
    }

    @Test
    fun `youtube music designation and category are detected`() {
        assertThat(MusicHeuristics.looksLikeMusicVideo(video(isMusic = true))).isTrue()
        assertThat(MusicHeuristics.looksLikeMusicVideo(video(category = "Music"))).isTrue()
        assertThat(MusicHeuristics.looksLikeMusicVideo(video(category = "music"))).isTrue()
    }

    @Test
    fun `topic and vevo channels are detected`() {
        assertThat(MusicHeuristics.looksLikeMusicVideo(video(channel = "Artist - Topic"))).isTrue()
        assertThat(MusicHeuristics.looksLikeMusicVideo(video(channel = "Artist VEVO"))).isTrue()
        assertThat(MusicHeuristics.looksLikeMusicVideo(video(channel = "Official Music Channel"))).isTrue()
    }

    @Test
    fun `official titles are detected`() {
        assertThat(MusicHeuristics.looksLikeMusicVideo(video(title = "Artist - Song (Official Music Video)"))).isTrue()
        assertThat(MusicHeuristics.looksLikeMusicVideo(video(title = "Song (Official Audio)"))).isTrue()
        assertThat(MusicHeuristics.looksLikeMusicVideo(video(title = "Song - Topic"))).isTrue()
    }

    @Test
    fun `shorts and live streams are never auto detected`() {
        assertThat(MusicHeuristics.looksLikeMusicVideo(video(isMusic = true, isShort = true))).isFalse()
        assertThat(MusicHeuristics.looksLikeMusicVideo(video(isMusic = true, isLive = true))).isFalse()
    }

    @Test
    fun `a generic title on an ordinary channel is not detected`() {
        assertThat(MusicHeuristics.looksLikeMusicVideo(video(title = "How I built a PC", channel = "Tech Tips"))).isFalse()
    }

    @Test
    fun `view count channels and numbered episodes are not songs`() {
        assertThat(MusicHeuristics.looksLikeNonSong(video(channel = "3.9M views"))).isTrue()
        assertThat(MusicHeuristics.looksLikeNonSong(video(title = "Episode 12"))).isTrue()
        assertThat(MusicHeuristics.looksLikeNonSong(video(title = "episode #7"))).isTrue()
    }

    @Test
    fun `podcasts streams vlogs and commentary are not songs`() {
        assertThat(MusicHeuristics.looksLikeNonSong(video(title = "The Weekly Podcast"))).isTrue()
        assertThat(MusicHeuristics.looksLikeNonSong(video(title = "Full Stream of the Concert"))).isTrue()
        assertThat(MusicHeuristics.looksLikeNonSong(video(title = "My vlog in Tokyo"))).isTrue()
        assertThat(MusicHeuristics.looksLikeNonSong(video(title = "Content Cop"))).isTrue()
    }

    @Test
    fun `episode word without a number is not a non-song marker`() {
        assertThat(MusicHeuristics.looksLikeNonSong(video(title = "Epilogue - Song"))).isFalse()
    }

    @Test
    fun `a music-looking video that is a trailer is not prompted`() {
        assertThat(
            MusicHeuristics.looksLikeMusicVideo(video(channel = "Artist VEVO", title = "Song (Official Trailer)")),
        ).isFalse()
    }
}
