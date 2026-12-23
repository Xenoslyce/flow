package io.github.aedev.flow.player.audio.eq

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.audio.eq.EqBand
import io.github.aedev.flow.data.audio.eq.EqProcessingSpec
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** A slider leaving or reaching 0 dB changes how many bands filter; that glides like any other change. */
class EqualizerBandCountGlideTest {
    private val rate = 48_000

    private fun processor(spec: EqProcessingSpec) =
        EqualizerAudioProcessor().apply {
            setSpec(spec)
            configure(AudioProcessor.AudioFormat(rate, 1, C.ENCODING_PCM_16BIT))
            flush(AudioProcessor.StreamMetadata.DEFAULT)
        }

    private fun sine(
        frames: Int,
        start: Int = 0,
    ): ShortArray = ShortArray(frames) { i -> (0.1 * 32767 * sin(2 * PI * 1_000.0 * (start + i) / rate)).toInt().toShort() }

    private fun EqualizerAudioProcessor.run(samples: ShortArray): ShortArray {
        val input = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder())
        samples.forEach(input::putShort)
        input.flip()
        queueInput(input)
        val output = getOutput()
        return ShortArray(output.remaining() / 2) { output.getShort() }
    }

    private fun worstStep(samples: ShortArray) = samples.toList().zipWithNext { a, b -> abs(b - a) }.max()

    private val one = EqProcessingSpec(enabled = true, preampDb = 0.0, bands = listOf(EqBand(1_000.0, 6.0, 1.0)))
    private val two = one.copy(bands = one.bands + EqBand(250.0, 6.0, 1.0))

    @Test
    fun `adding a band mid song glides instead of clicking`() {
        val eq = processor(one)
        val steady = worstStep(eq.run(sine(4_800)))

        eq.setSpec(two)
        val across = worstStep(eq.run(sine(480, start = 4_800)))

        assertThat(across.toDouble()).isLessThan(steady * 2.2)
    }

    @Test
    fun `taking a band away mid song glides instead of clicking`() {
        val eq = processor(two)
        val steady = worstStep(eq.run(sine(4_800)))

        eq.setSpec(one)
        val across = worstStep(eq.run(sine(4_800, start = 4_800)))

        assertThat(across.toDouble()).isLessThan(steady * 2.2)
    }
}
