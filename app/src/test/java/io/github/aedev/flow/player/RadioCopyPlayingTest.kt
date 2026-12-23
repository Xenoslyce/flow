package io.github.aedev.flow.player

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.player.radio.RadioLane
import io.github.aedev.flow.player.radio.RadioSignal
import io.github.aedev.flow.player.radio.RadioWhy
import org.junit.Test

/** A song queued twice: the copy switch acts on the entry playing, not the first one in the queue. */
class RadioCopyPlayingTest {
    private fun track(id: String) = MusicTrack(videoId = id, title = "Sky", artist = "Playboi Carti", thumbnailUrl = "", duration = 193)

    private val first = RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED, "CRUSH")
    private val second = RadioWhy(RadioLane.BANDCAMP, RadioSignal.RELATED, "Magnolia")

    private fun store(): RadioReasonOccurrences =
        RadioReasonOccurrences().apply {
            replaceQueue(listOf(track("sky"), track("other"), track("sky")), preserve = false)
            val slots = queueSlots()
            setReason(slots[0].id, first)
            setReason(slots[2].id, second)
        }

    @Test
    fun `the playing entry is the one switched`() {
        val occurrences = store()

        assertThat(occurrences.copyOccurrence("sky", playingIndex = 2)?.why).isEqualTo(second)
        assertThat(occurrences.copyOccurrence("sky", playingIndex = 2)?.occurrenceId).isEqualTo(occurrences.queueSlots()[2].id)
    }

    @Test
    fun `with another song playing the first entry is still found`() {
        val occurrences = store()

        assertThat(occurrences.copyOccurrence("sky", playingIndex = 1)?.why).isEqualTo(first)
        assertThat(occurrences.copyOccurrence("sky")?.why).isEqualTo(first)
    }
}
