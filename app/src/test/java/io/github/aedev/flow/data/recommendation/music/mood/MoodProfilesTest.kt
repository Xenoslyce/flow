package io.github.aedev.flow.data.recommendation.music.mood

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File

/** Fork (Milestone 2): what the mood model heard per song, kept small, and how alike two songs sound. */
class MoodProfilesTest {
    private val size = MoodProfiles.CLASSES.size

    private fun scores(vararg hot: Pair<Int, Float>) =
        FloatArray(size) { 0.1f }.also { s -> for ((cls, v) in hot) s[MoodProfiles.CLASSES.indexOf(cls)] = v }

    @Test
    fun songsThatSoundAlikeScoreHigherThanStrangers() {
        val profiles = MoodProfiles()
        profiles.put(1, scores(234 to 0.9f, 271 to 0.6f)) // electronic, happy
        profiles.put(2, scores(234 to 0.8f, 271 to 0.7f)) // electronic, happy
        profiles.put(3, scores(214 to 0.9f, 275 to 0.6f)) // rock, angry

        assertThat(profiles.alike(1, 2)).isGreaterThan(profiles.alike(1, 3))
        assertThat(profiles.alike(1, 1)).isWithin(1e-6).of(1.0)
        assertThat(profiles.alike(1, 99)).isEqualTo(0.0)
        assertThat(profiles.mood(1)).isEqualTo(271)
        assertThat(profiles.mood(3)).isEqualTo(275)
    }

    @Test
    fun profilesSurviveTheFileAtOneByteAScore() {
        val file = File.createTempFile("mood", ".bin").apply { deleteOnExit() }
        MoodProfiles().apply { put(7, scores(271 to 0.5f)) }.write(file)

        val back = MoodProfiles().apply { read(file) }

        assertThat(back.size).isEqualTo(1)
        assertThat(back.of(7)!![MoodProfiles.CLASSES.indexOf(271)].toDouble()).isWithin(1.0 / 255).of(0.5)
    }
}
