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

/** Fork (#66 1.1): Android's Data Saver keeps Auto at 480p or below; a manual pick is the viewer's own. */
@UnstableApi
class QualityDataSaverTest {
    private val ladder = listOf(h264(360, 700_000), h264(480, 1_200_000), h264(720, 2_500_000), h264(1080, 4_500_000))

    private fun manager(saving: Boolean) =
        QualityManager(
            bandwidthMeter = mockk<DefaultBandwidthMeter> { every { bitrateEstimate } returns 20_000_000L },
            trackSelector = null,
            videoSizeCap = VideoSizeCap.UHD,
            stateFlow = MutableStateFlow(EnhancedPlayerState()),
            dataSaverOn = { saving },
            onQualitySwitch = { _, _ -> },
        ).also { it.setAvailableStreams(ladder) }

    @Test
    fun `Auto stays at 480p or below under Data Saver`() {
        assertThat(manager(saving = true).selectSmartInitialQuality()!!.testHeight).isAtMost(480)
    }

    @Test
    fun `without Data Saver Auto climbs as before`() {
        assertThat(manager(saving = false).selectSmartInitialQuality()!!.testHeight).isEqualTo(1080)
    }
}
