package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

class RadioLeaningTest {
    private fun song(
        id: String,
        title: String,
    ) = MusicTrack(videoId = id, title = title, artist = "Artist", thumbnailUrl = "", duration = 200)

    @Test
    fun `going back to an earlier song plays it again`() {
        assertThat(RadioLeaning.isReplay(oldIndex = 4, oldPositionMs = 1_000, newIndex = 2, newPositionMs = 0)).isTrue()
    }

    @Test
    fun `starting a song over counts once a good part of it played`() {
        assertThat(RadioLeaning.isReplay(3, 95_000, 3, 0)).isTrue()
        assertThat(RadioLeaning.isReplay(3, RadioLeaning.REPLAY_AFTER_MS, 3, RadioLeaning.RESTART_WITHIN_MS)).isTrue()
        // A few seconds in, going back to the start is still the first listen.
        assertThat(RadioLeaning.isReplay(3, 10_000, 3, 0)).isFalse()
    }

    @Test
    fun `a seek within the song or forward is no replay`() {
        assertThat(RadioLeaning.isReplay(3, 95_000, 3, 40_000)).isFalse()
        assertThat(RadioLeaning.isReplay(3, 95_000, 4, 0)).isFalse()
    }

    @Test
    fun `only the radio's own picks after the song make way`() {
        val queue = listOf("a", "now", "added", "r1", "mine", "r2")
        val radio = setOf("a", "r1", "r2")
        assertThat(RadioLeaning.waiting(queue, radio, after = 2)).containsExactly(3, 5).inOrder()
        // Radio's picks that already played stay where they are.
        assertThat(RadioLeaning.waiting(queue, radio, after = 1)).containsExactly(3, 5).inOrder()
    }

    @Test
    fun `a lean's song is its entry after the song playing`() {
        val queue = listOf("x", "now", "y", "x")
        assertThat(RadioLeaning.anchor(queue, currentIndex = 1, songId = "x")).isEqualTo(3)
        assertThat(RadioLeaning.anchor(queue, currentIndex = 1, songId = "gone")).isEqualTo(1)
        assertThat(RadioLeaning.anchor(queue, currentIndex = 1, songId = "now")).isEqualTo(1)
    }

    @Test
    fun `the picks name the song they follow and keep their own reason`() {
        val chosen = song("yt1", "Hold Tight")
        val pick =
            RadioPick(song("yt2", "Other"), RadioWhy(RadioLane.FILES, RadioSignal.SAME_ARTIST, "Artist", playedFrom = RadioLane.FILES))
        val marked = RadioLeaning.marked(listOf(pick), RadioLean(chosen, RadioLeanKind.REPLAYED)).single()
        assertThat(marked.track).isEqualTo(pick.track)
        assertThat(marked.why.about).isEqualTo("Hold Tight")
        assertThat(marked.why.leanedOn).isEqualTo(RadioLeanKind.REPLAYED)
        assertThat(marked.why.signal).isEqualTo(RadioSignal.SAME_ARTIST)
        assertThat(marked.why.playedFrom).isEqualTo(RadioLane.FILES)
    }
}
