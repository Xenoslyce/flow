package io.github.aedev.flow.player.stats

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.R
import io.github.aedev.flow.player.analytics.AutoplayPictureTrace
import io.github.aedev.flow.player.analytics.AutoplayPictureTrace.Outcome
import io.github.aedev.flow.player.surface.FrameCounts
import org.junit.Test

/** The Autoplay picture line names the window its decoder counts cover, now that the watch ends at 1.5 s. */
class PlayerStatsAutoplayWindowTest {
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

    private fun line(windowMs: Long): String {
        val evidence =
            AutoplayPictureTrace.Evidence(
                FrameCounts(fed = 30),
                videoSelected = true,
                surfaceValid = true,
                markOnAnotherVideo = false,
                windowMs = windowMs,
            )
        val report = AutoplayPictureTrace.Report("Wn5_cnz04KA", "gapless", 1_620L, Outcome.RESYNC, evidence)
        return PlayerStatsFormatter
            .lines(
                snapshot.copy(autoplayPicture = report),
            ).single { it.label == R.string.stats_autoplay_picture }
            .value
    }

    @Test
    fun `the window is named as the watch read it`() {
        assertThat(line(1_500L)).isEqualTo(
            "1.62 s, gapless, resync; first 1.5 s: drawn 0, fed 30, skipped 0, dropped 0, to keyframe 0, decoder starts 0, video on, surface ok",
        )
        assertThat(line(3_000L)).contains("; first 3 s: ")
    }
}
