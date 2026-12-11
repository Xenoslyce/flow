package io.github.aedev.flow.player.audio

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/** The tones of EBU Tech 3341's minimum requirements, which every BS.1770 meter must read within 0.1 LU. */
class LoudnessMeterTest {
    private fun LoudnessMeter.tone(
        sampleRate: Int,
        dbfs: Double,
        seconds: Double,
        channels: Int = 2,
    ) {
        val amplitude = 10.0.pow(dbfs / 20.0)
        val frames = (sampleRate * seconds).toInt()
        val chunk = 4_096
        val buffer = FloatArray(chunk * channels)
        var done = 0
        while (done < frames) {
            val count = minOf(chunk, frames - done)
            for (frame in 0 until count) {
                val sample = (amplitude * sin(2 * PI * 1_000.0 * (done + frame) / sampleRate)).toFloat()
                for (channel in 0 until channels) buffer[frame * channels + channel] = sample
            }
            add(buffer, count)
            done += count
        }
    }

    private fun LoudnessMeter.silence(
        sampleRate: Int,
        seconds: Double,
        channels: Int = 2,
    ) = tone(sampleRate, Double.NEGATIVE_INFINITY, seconds, channels)

    @Test
    fun `a stereo sine at -23 dBFS reads -23 LKFS`() {
        val meter = LoudnessMeter(48_000, 2).apply { tone(48_000, -23.0, 20.0) }
        assertThat(meter.integratedLkfs()).isWithin(0.1).of(-23.0)
    }

    @Test
    fun `the filters are designed for the file's own sample rate`() {
        val meter = LoudnessMeter(44_100, 2).apply { tone(44_100, -23.0, 20.0) }
        assertThat(meter.integratedLkfs()).isWithin(0.1).of(-23.0)
    }

    @Test
    fun `quiet passages around the song are gated out`() {
        val meter =
            LoudnessMeter(48_000, 2).apply {
                tone(48_000, -36.0, 10.0)
                tone(48_000, -23.0, 60.0)
                tone(48_000, -36.0, 10.0)
            }
        assertThat(meter.integratedLkfs()).isWithin(0.1).of(-23.0)
    }

    @Test
    fun `silence before and after doesn't pull the song down`() {
        val meter =
            LoudnessMeter(48_000, 2).apply {
                silence(48_000, 5.0)
                tone(48_000, -20.0, 30.0)
                silence(48_000, 5.0)
            }
        assertThat(meter.integratedLkfs()).isWithin(0.1).of(-20.0)
    }

    @Test
    fun `a mono file counts its one channel`() {
        val meter = LoudnessMeter(48_000, 1).apply { tone(48_000, -23.0, 20.0, channels = 1) }
        assertThat(meter.integratedLkfs()).isWithin(0.1).of(-26.0)
    }

    @Test
    fun `windows of a long file add up as one song`() {
        val meter =
            LoudnessMeter(48_000, 2).apply {
                tone(48_000, -18.0, 5.0)
                restart()
                tone(48_000, -18.0, 5.0)
            }
        assertThat(meter.integratedLkfs()).isWithin(0.1).of(-18.0)
    }

    @Test
    fun `nothing but silence has no level`() {
        val meter = LoudnessMeter(48_000, 2).apply { silence(48_000, 3.0) }
        assertThat(meter.integratedLkfs()).isNull()
        assertThat(LoudnessMeter(48_000, 2).integratedLkfs()).isNull()
    }
}
