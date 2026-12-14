package io.github.aedev.flow.data.music.video

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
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
}
