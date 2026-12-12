package io.github.aedev.flow.player.stats

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.R
import io.github.aedev.flow.player.analytics.VideoStartupTrace
import org.junit.Test

class PlayerStatsStartupLineTest {
    private val snapshot =
        PlayerStatsSnapshot(
            device = "phone",
            videoId = "Wn5_cnz04KA",
            kind = "vod",
            client = null,
            video = null,
            decoder = null,
            audio = null,
            volume = 1f,
            gainDb = null,
            speed = 1f,
            skipSilence = false,
            bandwidthBitsPerSecond = 0L,
            bufferedMs = 0L,
            viewportWidth = 0,
            viewportHeight = 0,
            droppedFrames = 0,
            renderedFrames = 0,
        )

    private fun startup(legs: VideoStartupTrace.Legs?) =
        PlayerStatsFormatter.lines(snapshot.copy(startup = legs)).single { it.label == R.string.stats_startup }.value

    @Test
    fun `every leg shows, with setup as what the other two leave`() {
        assertThat(startup(VideoStartupTrace.Legs("Wn5_cnz04KA", 1_840L, 1_210L, 600L)))
            .isEqualTo("1.84 s: streams 1.21 s, setup 0.03 s, picture 0.60 s")
    }

    @Test
    fun `a leg that wasn't seen is left out`() {
        assertThat(startup(VideoStartupTrace.Legs("Wn5_cnz04KA", 900L, 400L, null))).isEqualTo("0.90 s: streams 0.40 s")
        assertThat(startup(VideoStartupTrace.Legs("Wn5_cnz04KA", 900L, null, null))).isEqualTo("0.90 s")
    }

    @Test
    fun `a video with no tap reads as unknown`() {
        assertThat(startup(null)).isEqualTo("-")
    }
}
