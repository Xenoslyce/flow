package io.github.aedev.flow.player.stats

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.R
import io.github.aedev.flow.player.analytics.AutoplayPictureTrace
import io.github.aedev.flow.player.analytics.AutoplayPictureTrace.Outcome
import io.github.aedev.flow.player.surface.FrameCounts
import org.junit.Test

class PlayerStatsAutoplayLineTest {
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

    private fun line(report: AutoplayPictureTrace.Report?) =
        PlayerStatsFormatter.lines(snapshot.copy(autoplayPicture = report)).single { it.label == R.string.stats_autoplay_picture }.value

    private fun evidence(
        counts: FrameCounts,
        markOnAnotherVideo: Boolean = false,
    ) = AutoplayPictureTrace.Evidence(counts, videoSelected = true, surfaceValid = true, markOnAnotherVideo = markOnAnotherVideo)

    @Test
    fun `a picture that came by itself shows its time, path and the decoder's first 3 s`() {
        val report =
            AutoplayPictureTrace.Report(
                "Wn5_cnz04KA",
                "gapless",
                40L,
                Outcome.ON_TIME,
                evidence(FrameCounts(fed = 92, drawn = 90)),
            )
        assertThat(line(report)).isEqualTo(
            "0.04 s, gapless; first 3 s: drawn 90, fed 92, skipped 0, dropped 0, to keyframe 0, decoder starts 0, video on, surface ok",
        )
    }

    @Test
    fun `a stall shows what was done about it and whose frame was marked`() {
        val report =
            AutoplayPictureTrace.Report(
                "Wn5_cnz04KA",
                "loaded",
                3_210L,
                Outcome.RESYNC,
                evidence(FrameCounts(fed = 40, skipped = 38, decoderStarts = 1), markOnAnotherVideo = true),
            )
        assertThat(line(report)).isEqualTo(
            "3.21 s, loaded, resync; first 3 s: drawn 0, fed 40, skipped 38, dropped 0, to keyframe 0, decoder starts 1, " +
                "video on, surface ok, frame marked for another video",
        )
    }

    @Test
    fun `a picture still missing says so`() {
        val report = AutoplayPictureTrace.Report("Wn5_cnz04KA", "gapless", null, Outcome.RELOAD, evidence(FrameCounts()))
        assertThat(line(report)).startsWith("no picture yet, gapless, reload; ")
    }

    @Test
    fun `a video the player didn't move to by itself reads as unknown`() {
        assertThat(line(null)).isEqualTo("-")
    }

    @Test
    fun `watch reasons read as the path taken`() {
        assertThat(AutoplayPictureTrace.pathOf("gapless")).isEqualTo("gapless")
        assertThat(AutoplayPictureTrace.pathOf("preloaded")).isEqualTo("preloaded")
        assertThat(AutoplayPictureTrace.pathOf("restore")).isEqualTo("picture back on")
        assertThat(AutoplayPictureTrace.pathOf("related-autoplay")).isEqualTo("loaded")
        assertThat(AutoplayPictureTrace.pathOf("queue-advance")).isEqualTo("loaded")
    }
}
