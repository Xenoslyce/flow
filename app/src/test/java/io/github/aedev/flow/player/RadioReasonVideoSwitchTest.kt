package io.github.aedev.flow.player

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.player.radio.RadioLane
import io.github.aedev.flow.player.radio.RadioSignal
import io.github.aedev.flow.player.radio.RadioWhy
import org.junit.Test

/** The Song/Video switch swaps a radio song for its video and back without losing why it is playing. */
class RadioReasonVideoSwitchTest {
    private fun track(id: String) = MusicTrack(videoId = id, title = "Sky", artist = "Playboi Carti", thumbnailUrl = "", duration = 193)

    private val why = RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED, "CRUSH")

    private fun store(): RadioReasonOccurrences =
        RadioReasonOccurrences().apply {
            replaceQueue(listOf(track("song"), track("next")), preserve = false)
            assignReason("song", why)
        }

    @Test
    fun `the reason follows the song to its video and back`() {
        val occurrences = store()

        occurrences.replaceQueueTrackAt(0, track("video"), keepReason = true)
        assertThat(occurrences.projection()).containsExactly("video", why)

        occurrences.replaceQueueTrackAt(0, track("song"), keepReason = true)
        assertThat(occurrences.projection()).containsExactly("song", why)
    }

    @Test
    fun `any other replacement still clears it`() {
        val occurrences = store()

        occurrences.replaceQueueTrackAt(0, track("other"))
        assertThat(occurrences.projection()).isEmpty()
    }
}
