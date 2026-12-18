package io.github.aedev.flow.data.music.video

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.innertube.models.Artist
import io.github.aedev.flow.innertube.models.SongItem
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Manual performance overrides (ULTRA-060): chosen performance wins over search, gated by direction. */
class MusicVideoOverrideTest {
    private val song =
        MusicTrack(
            videoId = "song",
            title = "Blue in Green",
            artist = "Miles Davis",
            thumbnailUrl = "",
            duration = 327,
        )

    @Test
    fun `enabled override plays without searching`() =
        runTest {
            var searches = 0
            val versions =
                MusicVideoVersions(
                    searchVideos = {
                        searches++
                        emptyList()
                    },
                    performanceOverride = { "live-from-tokyo" },
                    musicToVideoEnabled = { true },
                )

            val video = versions.videoFor(song)

            assertThat(video?.videoId).isEqualTo("live-from-tokyo")
            assertThat(video?.isVideoSong).isTrue()
            assertThat(video?.duration).isEqualTo(327)
            assertThat(searches).isEqualTo(0)
        }

    @Test
    fun `disabled direction never consults overrides`() =
        runTest {
            var searches = 0
            var consulted = false
            val versions =
                MusicVideoVersions(
                    searchVideos = { query ->
                        searches++
                        emptyList()
                    },
                    performanceOverride = {
                        consulted = true
                        "live-from-tokyo"
                    },
                    musicToVideoEnabled = { false },
                )

            val video = versions.videoFor(song)

            assertThat(video).isNull()
            assertThat(consulted).isFalse()
            assertThat(searches).isEqualTo(1)
        }

    @Test
    fun `enabled without an override falls back to search`() =
        runTest {
            var searches = 0
            val versions =
                MusicVideoVersions(
                    searchVideos = {
                        searches++
                        emptyList()
                    },
                    performanceOverride = { null },
                    musicToVideoEnabled = { true },
                )

            assertThat(versions.videoFor(song)).isNull()
            assertThat(searches).isEqualTo(1)
        }

    @Test
    fun `a cached miss does not mask a newly chosen performance`() =
        runTest {
            var searches = 0
            var chosen: String? = null
            val versions =
                MusicVideoVersions(
                    searchVideos = {
                        searches++
                        emptyList()
                    },
                    performanceOverride = { chosen },
                    musicToVideoEnabled = { true },
                )

            assertThat(versions.videoFor(song)).isNull()
            chosen = "live-from-tokyo"

            assertThat(versions.videoFor(song)?.videoId).isEqualTo("live-from-tokyo")
            assertThat(searches).isEqualTo(1)
        }

    @Test
    fun `changing the choice switches immediately and clearing falls back`() =
        runTest {
            var searches = 0
            var chosen: String? = "live-from-tokyo"
            val versions =
                MusicVideoVersions(
                    searchVideos = {
                        searches++
                        emptyList()
                    },
                    performanceOverride = { chosen },
                    musicToVideoEnabled = { true },
                )

            assertThat(versions.videoFor(song)?.videoId).isEqualTo("live-from-tokyo")
            chosen = "acoustic-session"
            assertThat(versions.videoFor(song)?.videoId).isEqualTo("acoustic-session")
            chosen = null

            assertThat(versions.videoFor(song)).isNull()
            assertThat(searches).isEqualTo(1)
        }

    @Test
    fun `disabling the direction returns to the automatic video`() =
        runTest {
            var enabled = true
            var consultedWhileDisabled = false
            var searches = 0
            val versions =
                MusicVideoVersions(
                    searchVideos = {
                        searches++
                        listOf(
                            SongItem(
                                id = "official-video",
                                title = "Blue in Green",
                                artists = listOf(Artist("Miles Davis", null)),
                                duration = 330,
                                musicVideoType = "MUSIC_VIDEO_TYPE_OMV",
                                thumbnail = "",
                            ),
                        )
                    },
                    performanceOverride = {
                        if (!enabled) consultedWhileDisabled = true
                        "live-from-tokyo"
                    },
                    musicToVideoEnabled = { enabled },
                )

            assertThat(versions.videoFor(song)?.videoId).isEqualTo("live-from-tokyo")
            enabled = false

            assertThat(versions.videoFor(song)?.videoId).isEqualTo("official-video")
            assertThat(consultedWhileDisabled).isFalse()
            assertThat(searches).isEqualTo(1)
        }

    @Test
    fun `a choice made while the search is in flight still wins`() =
        runTest {
            var chosen: String? = null
            val versions =
                MusicVideoVersions(
                    searchVideos = {
                        chosen = "chosen-mid-search"
                        emptyList()
                    },
                    performanceOverride = { chosen },
                    musicToVideoEnabled = { true },
                )

            assertThat(versions.videoFor(song)?.videoId).isEqualTo("chosen-mid-search")
        }
}
