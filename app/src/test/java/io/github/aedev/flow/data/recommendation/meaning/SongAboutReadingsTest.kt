package io.github.aedev.flow.data.recommendation.meaning

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.recommendation.music.mood.MoodProfiles
import org.junit.Test
import kotlin.math.sqrt

/** Fork (Milestone 2): the song About section's readings: lyrics closest to a song, and the sounds the mood model heard. */
class SongAboutReadingsTest {
    private fun unit(vararg values: Float): FloatArray {
        val length = sqrt(values.sumOf { (it * it).toDouble() }).toFloat()
        return FloatArray(values.size) { values[it] / length }
    }

    @Test
    fun lyricsNearLeaveOutTheSongItselfAndFarSongs() {
        val index = MeaningIndex(3)
        index.put("a", "Leaving", "X", unit(1f, 0f, 0f))
        index.put("b", "Gone", "Y", unit(0.9f, 0.1f, 0f))
        index.put("c", "Party", "Z", unit(0f, 0f, 1f))

        val near = index.near("a", limit = 3, floor = 0.4)

        assertThat(near.map { it.videoId }).containsExactly("b")
        assertThat(index.near("unread", limit = 3, floor = 0.4)).isEmpty()
    }

    @Test
    fun soundsSkipTheCatchAllSongClassAndMoods() {
        val profiles = MoodProfiles()
        val scores = FloatArray(MoodProfiles.CLASSES.size)

        fun set(
            id: Int,
            value: Float,
        ) {
            scores[MoodProfiles.CLASSES.indexOf(id)] = value
        }
        set(261, 0.9f) // Song
        set(271, 0.8f) // Happy music
        set(234, 0.6f) // Electronic music
        set(211, 0.4f) // Pop music
        set(214, 0.1f) // Rock music, under the floor
        profiles.put(1L, scores)

        assertThat(profiles.sounds(1L, 3)).containsExactly(234, 211).inOrder()
        assertThat(profiles.mood(1L)).isEqualTo(271)
        assertThat(profiles.sounds(2L, 3)).isEmpty()
    }
}
