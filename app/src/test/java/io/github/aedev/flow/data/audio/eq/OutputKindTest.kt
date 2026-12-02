package io.github.aedev.flow.data.audio.eq

import android.media.AudioDeviceInfo
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class OutputKindTest {
    @Test
    fun `outputs people listen on map to a kind and the rest are not followed`() {
        assertThat(outputKindOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)).isEqualTo(OutputKind.SPEAKER)
        assertThat(outputKindOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)).isEqualTo(OutputKind.WIRED)
        assertThat(outputKindOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)).isEqualTo(OutputKind.BLUETOOTH)
        assertThat(outputKindOf(AudioDeviceInfo.TYPE_BLE_HEADSET)).isEqualTo(OutputKind.BLUETOOTH)
        assertThat(outputKindOf(AudioDeviceInfo.TYPE_USB_HEADSET)).isEqualTo(OutputKind.USB)
        assertThat(outputKindOf(AudioDeviceInfo.TYPE_HDMI)).isEqualTo(OutputKind.HDMI)
        assertThat(outputKindOf(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE)).isNull()
        assertThat(outputKindOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)).isNull()
    }
}
