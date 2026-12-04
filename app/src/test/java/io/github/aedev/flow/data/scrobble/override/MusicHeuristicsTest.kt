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
        description: String = "",
        duration: Int = 180,
        tags: List<String> = emptyList(),
    ) = Video(
        id = id,
        title = title,
        channelName = channel,
        channelId = "c1",
        thumbnailUrl = "",
        duration = duration,
        viewCount = 100,
        uploadDate = "1 week ago",
        isMusic = isMusic,
        category = category,
        isShort = isShort,
        isLive = isLive,
        description = description,
        tags = tags,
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

    @Test
    fun `the artist badge on the channel is enough to ask`() {
        assertThat(MusicHeuristics.looksLikeMusicVideo(video(title = "E85", channel = "Don Toliver"), artistChannel = true)).isTrue()
    }

    @Test
    fun `an official video title is enough to ask`() {
        assertThat(MusicHeuristics.looksLikeMusicVideo(video(title = "Destroy Lonely - NOSTYLIST (Official Video)"))).isTrue()
    }

    @Test
    fun `a distributor line in the description is enough to ask`() {
        val video = video(title = "E85", channel = "Don Toliver", description = "Provided to YouTube by Atlantic Records\n\nE85")
        assertThat(MusicHeuristics.looksLikeMusicVideo(video)).isTrue()
    }

    @Test
    fun `two weak hints together ask, one alone does not`() {
        val oneHint = video(title = "Song (feat. Someone)")
        assertThat(MusicHeuristics.looksLikeMusicVideo(oneHint)).isFalse()
        val twoHints = video(title = "Song (feat. Someone)", description = "Stream now: https://ffm.to/song")
        assertThat(MusicHeuristics.looksLikeMusicVideo(twoHints)).isTrue()
    }

    @Test
    fun `weak hints never ask for something far longer than a song`() {
        val long = video(title = "Song (feat. Someone)", description = "Out now on open.spotify.com", duration = 3600)
        assertThat(MusicHeuristics.looksLikeMusicVideo(long)).isFalse()
    }

    @Test
    fun `an interview on an artist channel is not a song`() {
        val video = video(title = "Don Toliver Interview", channel = "Don Toliver")
        assertThat(MusicHeuristics.looksLikeMusicVideo(video, artistChannel = true)).isFalse()
    }
}
