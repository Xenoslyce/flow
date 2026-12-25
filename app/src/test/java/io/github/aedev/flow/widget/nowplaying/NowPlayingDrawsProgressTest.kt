package io.github.aedev.flow.widget.nowplaying

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Fork (#66 8.4): the progress ticker only runs for a widget size that draws the bar. */
class NowPlayingDrawsProgressTest {
    @Test
    fun `small and strip widgets draw no bar`() {
        assertThat(NowPlayingLayout.drawsProgress(DpSize(110.dp, 48.dp))).isFalse()
        assertThat(NowPlayingLayout.drawsProgress(DpSize(250.dp, 60.dp))).isFalse()
    }

    @Test
    fun `a short card draws no bar and a roomy one does`() {
        assertThat(NowPlayingLayout.drawsProgress(DpSize(260.dp, 110.dp))).isFalse()
        assertThat(NowPlayingLayout.drawsProgress(DpSize(300.dp, 160.dp))).isTrue()
    }

    @Test
    fun `the poster draws the bar`() {
        assertThat(NowPlayingLayout.drawsProgress(DpSize(200.dp, 260.dp))).isTrue()
    }
}
