package io.github.aedev.flow.data.recommendation.music.mood

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.exp

/**
 * Fork (Milestone 2): the network's plumbing. Its numbers were checked against Google's TensorFlow YAMNet on the real
 * weights (worst score off by 0.000005), which a unit test can't download; here zero weights must leave only the
 * classifier's bias, and every one of the 110 arrays must be read.
 */
class MoodNetTest {
    @Test
    fun zeroWeightsLeaveTheBiasAndEveryArrayIsRead() {
        var arrays = 0
        val net =
            MoodNet.build { size ->
                arrays++
                // Variance 1 keeps batch norm finite; the classifier's bias is the last array and counts up.
                if (size == MoodNet.CLASSES && arrays == MoodFile.OFFSETS.size) FloatArray(size) { it * 0.01f } else FloatArray(size)
            }
        val scores = net.scores(FloatArray(MoodFeatures.PATCH_FRAMES * MoodFeatures.BANDS) { 1f }, intArrayOf(0, 100, 520))

        assertThat(arrays).isEqualTo(MoodFile.OFFSETS.size)
        assertThat(scores[0].toDouble()).isWithin(1e-6).of(0.5)
        assertThat(scores[1].toDouble()).isWithin(1e-6).of(1 / (1 + exp(-1.0)))
        assertThat(scores[2].toDouble()).isWithin(1e-5).of(1 / (1 + exp(-5.2)))
    }
}
