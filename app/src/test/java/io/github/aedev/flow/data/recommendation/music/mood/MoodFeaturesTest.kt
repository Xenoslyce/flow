package io.github.aedev.flow.data.recommendation.music.mood

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Fork (Milestone 2): the mood model hears what YAMNet's own Python front end hears. */
class MoodFeaturesTest {
    private fun tone(
        rate: Int,
        seconds: Int,
        vararg hz: Pair<Double, Double>,
    ) = FloatArray(rate * seconds) { n -> hz.sumOf { (f, a) -> a * sin(2 * PI * f * n / rate) }.toFloat() }

    @Test
    fun logMelMatchesYamnetsOwnNumbers() {
        // Reference values from YAMNet's features.py (via its numpy port) for the same two tones, one second at 16 kHz.
        val frames = MoodFeatures.logMel(tone(MoodFeatures.RATE, 1, 440.0 to 0.3, 660.0 to 0.2))

        assertThat(frames.size).isEqualTo(98)
        assertThat(frames[0][0].toDouble()).isWithin(1e-3).of(-4.600374698638916)
        assertThat(frames[0][1].toDouble()).isWithin(1e-3).of(-3.3895065784454346)
        assertThat(frames[50][10].toDouble()).isWithin(1e-3).of(1.282052993774414)
        assertThat(frames[50][20].toDouble()).isWithin(1e-3).of(-4.3046088218688965)
        assertThat(frames[90][63].toDouble()).isWithin(1e-3).of(-6.899728775024414)
    }

    @Test
    fun patchesAreNinetySixFramesOfSixtyFourBands() {
        val frames = MoodFeatures.logMel(FloatArray(MoodFeatures.RATE * 3))
        val patches = MoodFeatures.patches(frames, MoodFeatures.PATCH_FRAMES)

        assertThat(frames.size).isEqualTo(298)
        assertThat(patches).hasSize(3)
        assertThat(patches.first().size).isEqualTo(MoodFeatures.PATCH_FRAMES * MoodFeatures.BANDS)
    }

    @Test
    fun resamplingKeepsTheMusicAndDropsWhatWouldFoldBack() {
        val kept = MoodFeatures.resample(tone(48_000, 1, 1_000.0 to 0.5), 48_000)
        val dropped = MoodFeatures.resample(tone(48_000, 1, 12_000.0 to 0.5), 48_000)

        assertThat(kept.size).isWithin(1).of(MoodFeatures.RATE)
        assertThat(kept.drop(100).maxOf { abs(it) }).isGreaterThan(0.4f)
        assertThat(dropped.drop(100).dropLast(100).maxOf { abs(it) }).isLessThan(0.05f)
    }
}
