package io.github.aedev.flow.player.quality

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.player.config.VideoSizeCap
import io.github.aedev.flow.player.state.EnhancedPlayerState
import io.github.aedev.flow.player.stream.PlaybackTestStreams.h264
import io.github.aedev.flow.player.stream.testHeight
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Test

/** Fork (#66 1.2): a refresh of the same video keeps the quality the viewer picked; a new video starts on Auto. */
@UnstableApi
class QualityPinRefreshTest {
    private val ladder = listOf(h264(360, 700_000), h264(480, 1_200_000), h264(720, 2_500_000), h264(1080, 4_500_000))

    private fun manager() =
        QualityManager(
            bandwidthMeter = mockk<DefaultBandwidthMeter> { every { bitrateEstimate } returns 20_000_000L },
            trackSelector = null,
            videoSizeCap = VideoSizeCap.UHD,
            stateFlow = MutableStateFlow(EnhancedPlayerState()),
            onQualitySwitch = { _, _ -> },
        ).also { it.setAvailableStreams(ladder) }

    @Test
    fun `a refresh keeps the picked quality`() {
        val qm = manager().apply { setManualMode(480) }

        qm.resetForNewVideo(keepPin = true)
        qm.setAvailableStreams(ladder)

        assertThat(qm.isAdaptiveQualityEnabled).isFalse()
        assertThat(qm.selectSmartInitialQuality()!!.testHeight).isEqualTo(480)
    }

    @Test
    fun `a new video goes back to Auto`() {
        val qm = manager().apply { setManualMode(480) }

        qm.resetForNewVideo()

        assertThat(qm.isAdaptiveQualityEnabled).isTrue()
        assertThat(qm.selectSmartInitialQuality()!!.testHeight).isEqualTo(1080)
    }

    @Test
    fun `a refresh on Auto stays on Auto`() {
        val qm = manager()

        qm.resetForNewVideo(keepPin = true)

        assertThat(qm.isAdaptiveQualityEnabled).isTrue()
    }
}
